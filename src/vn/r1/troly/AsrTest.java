package vn.r1.troly;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.zip.GZIPInputStream;
import okhttp3.Request;
import okhttp3.Response;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Đo thử TinyASR (nhận giọng nói ngay trên loa, không cần mạng): tải mô hình từ nhánh "asr", chạy chương trình "do" ở tiến trình riêng,
 * báo mỗi câu mất bao lâu. Chỉ chạy khi người dùng bấm, không dính tới phần nghe đang dùng. Mã của "do": tools/asr.
 */
final class AsrTest {
    static final String BASE = "https://raw.githubusercontent.com/phan2201/xluc-r1/asr/v1/";
    /** tên trên loa | tên trên mạng | số byte tải | SHA-256 của file tải về. */
    static final String[] FILES = {
        "do|do|2039112|f61391a04fc874fdde26a95ed368427b7c712bac2d62ddefd12f8c7f5b9dd625",
        "vad.onnx|silero_vad.onnx.gz|1936861|4f4fd094f7d05a852d037c5c190c91fd2c0b87047f4f788da63ad7322e7fbc13",
        "vi.tzf|vi.tzf.gz|36794081|3181dd5e2382c447fb09e204b90dd43f5cf93d44dab32ee20bb2b162cee139bb",
        "mau0.pcm|mau0.pcm|70184|bbee19800c36dae6994f6e9a74b940bb437aa36404eacc8ebd189216f9dd207e",
        "mau1.pcm|mau1.pcm|71670|769f086106c8ab0df3d28fb52d70246d2c1e59feebb9c448af6f86af2a7f4f9e",
        "mau2.pcm|mau2.pcm|64610|0ab4a3bb98864748944e843fbf9c1b61bc2f720859dae52935fc56146880a946",
        "mau3.pcm|mau3.pcm|63496|53997321871bb9362b94ef2f551d4a791b9f74e8df42db7d0b38e45126d778f1"};
    static final String[] SAID = {"Mở bài lạc trôi của Sơn Tùng", "Đặt báo thức sáu giờ sáng mai", "Bật đèn phòng khách giúp mình", "Tăng âm lượng lên một chút"};
    /** {số luồng, beam}: cách nhanh nhất trước. */
    static final int[][] WAYS = {{4, 1}, {4, 4}, {1, 1}};
    static final double TOO_SLOW = 8;                     // giây một câu: chậm hơn thì khỏi thử các cách sau
    static final long DISK = 130L << 20, RAM = 170L << 10; // cần trống: byte, KB

    interface Env {
        okhttp3.OkHttpClient http();
        /** null = được; khác null = lý do chưa đo được. */
        String busy();
        /** Ghi một câu từ mic: PCM 16 kHz; null nếu không nghe thấy. */
        short[] record() throws Exception;
        long[] mem();
    }

    private final File dir;
    private final Env env;
    private volatile boolean working;
    private volatile Process proc;
    private volatile String step = "", error = "", heard = "", device = "";
    private volatile int percent = -1, ram;
    private volatile double heardSec, heardLen;
    private final List<JSONObject> rows = new ArrayList<>();

    AsrTest(File dir, Env env) { this.dir = dir; this.env = env; }

    boolean ready() { for (String f : FILES) if (!new File(dir, f.split("\\|")[0]).exists()) return false; return true; }

    JSONObject json() throws Exception {
        JSONArray a = new JSONArray();
        double best = 0;
        synchronized (rows) { for (JSONObject r : rows) { a.put(r); double s = r.optDouble("avg"); if (best == 0 || s < best) best = s; } }
        return new JSONObject().put("ok", true).put("working", working).put("step", step).put("percent", percent).put("error", error).put("ready", ready())
                .put("rows", a).put("ram", ram).put("best", best).put("heard", heard).put("heardSec", heardSec).put("heardLen", heardLen).put("verdict", verdict(best)).put("device", device);
    }

    /** Lời nhận xét theo số giây một câu lệnh khoảng 2 giây. */
    static String verdict(double s) {
        return s <= 0 ? "" : s <= 1.2 ? "Đủ nhanh để dùng thật." : s <= 2.5 ? "Dùng tạm được, phải chờ một chút." : "Quá chậm để dùng cho câu lệnh.";
    }

    synchronized void start(final boolean mic) throws Exception {
        if (working) throw new Exception("Đang đo, đợi xong đã");
        String b = env.busy();
        if (b != null) throw new Exception(b);
        working = true;
        error = "";
        new Thread(new Runnable() { @Override public void run() {
            try {
                room();
                fetchAll();
                if (mic) speak(); else measure();
                step = "Xong";
            } catch (Throwable e) {
                error = String.valueOf(e.getMessage());
                step = "";
                L.i("Đo nhận giọng nói: " + error);
            } finally { percent = -1; working = false; }
        } }, "asr-test").start();
    }

    void delete() throws Exception {
        if (working) throw new Exception("Đang đo, đợi xong đã");
        File[] l = dir.listFiles();
        if (l != null) for (File f : l) f.delete();
        dir.delete();
        synchronized (rows) { rows.clear(); }
        heard = ""; step = ""; error = ""; ram = 0;
    }

    void stop() { Process p = proc; if (p != null) p.destroy(); }

    private void room() throws Exception {
        dir.mkdirs();
        if (!ready() && dir.getUsableSpace() < DISK) throw new Exception("Bộ nhớ loa còn " + (dir.getUsableSpace() >> 20) + " MB, cần trống khoảng " + (DISK >> 20) + " MB");
        long[] m = env.mem();
        if (m != null && m[0] > 0) {
            device = (m[1] >> 10) + " / " + (m[0] >> 10) + " MB RAM trống, " + Runtime.getRuntime().availableProcessors() + " nhân, " + android.os.Build.MODEL;
            if (m[1] < RAM) throw new Exception("RAM còn trống " + (m[1] >> 10) + " MB, cần khoảng " + (RAM >> 10) + " MB. Khởi động lại loa rồi đo");
        }
    }

    private void fetchAll() throws Exception {
        long total = 0, have = 0;
        for (String f : FILES) total += Long.parseLong(f.split("\\|")[2]);
        for (String x : FILES) {
            String[] f = x.split("\\|");
            File to = new File(dir, f[0]);
            long size = Long.parseLong(f[2]);
            if (!to.exists()) fetch(f, to, have, total);
            have += size;
        }
        if (!new File(dir, "do").setExecutable(true, true)) throw new Exception("Loa không cho chạy chương trình đo");
    }

    private void fetch(String[] f, File to, final long have, final long total) throws Exception {
        step = "Đang tải";
        File tmp = new File(to.getPath() + ".tmp");
        final java.security.MessageDigest h = java.security.MessageDigest.getInstance("SHA-256");
        try (Response r = env.http().newCall(new Request.Builder().url(System.getProperty("r1.asr", BASE) + f[1]).header("User-Agent", "XLUC-R1").header("Accept-Encoding", "identity").build()).execute()) {
            if (!r.isSuccessful() || r.body() == null) throw new Exception("Không tải được (" + r.code() + ")");
            final InputStream net = r.body().byteStream();
            InputStream count = new InputStream() {            // băm và đếm phần tải về, trước khi giải nén
                long got = 0;
                @Override public int read() throws java.io.IOException { byte[] b = new byte[1]; int n = read(b, 0, 1); return n < 0 ? -1 : b[0] & 255; }
                @Override public int read(byte[] b, int o, int l) throws java.io.IOException {
                    int n = net.read(b, o, l);
                    if (n > 0) { h.update(b, o, n); got += n; percent = (int) Math.min(100, (have + got) * 100 / total); }
                    return n;
                }
            };
            InputStream in = f[1].endsWith(".gz") ? new GZIPInputStream(count, 65536) : count;
            try (OutputStream o = new FileOutputStream(tmp)) {
                byte[] b = new byte[65536];
                for (int n; (n = in.read(b, 0, b.length)) > 0; ) o.write(b, 0, n);
                while (count.read(b, 0, b.length) > 0) { }     // phần đuôi sau dữ liệu nén cũng phải tính vào mã băm
            }
        } catch (java.io.IOException e) { tmp.delete(); throw new Exception("Mất mạng khi đang tải, bấm lại để thử tiếp"); }
        StringBuilder x = new StringBuilder();
        for (byte b : h.digest()) x.append(String.format(Locale.US, "%02x", b & 255));
        if (!x.toString().equals(f[3]) && !"off".equals(System.getProperty("r1.asrsha"))) { tmp.delete(); throw new Exception("File tải về bị hỏng, bấm lại để tải lại"); }
        if (!tmp.renameTo(to)) throw new Exception("Không lưu được file trên loa");
    }

    private void measure() throws Exception {
        synchronized (rows) { rows.clear(); }
        for (int w = 0; w < WAYS.length; w++) {
            step = "Đang đo, cách " + (w + 1) + "/" + WAYS.length;
            percent = w * 100 / WAYS.length;
            List<String> files = new ArrayList<>();
            for (int i = 0; i < SAID.length; i++) files.add(new File(dir, "mau" + i + ".pcm").getPath());
            List<JSONObject> r = run(WAYS[w][0], WAYS[w][1], files);
            JSONObject row = new JSONObject().put("threads", WAYS[w][0]).put("beam", WAYS[w][1]);
            JSONArray t = new JSONArray();
            double sum = 0;
            int n = 0;
            for (JSONObject o : r) {
                if (o.has("nap")) row.put("load", o.getDouble("nap"));
                if (o.has("ram")) ram = (int) (o.getLong("ram") / 1024);
                if (o.has("i")) { sum += o.getDouble("giay"); n++; t.put(new JSONObject().put("said", SAID[o.getInt("i")]).put("text", words(o)).put("sec", o.getDouble("giay")).put("len", o.getDouble("dai"))); }
            }
            if (n == 0) throw new Exception("Chương trình đo không trả kết quả");
            row.put("avg", Math.round(sum / n * 100) / 100.0).put("items", t);
            synchronized (rows) { rows.add(row); }
            L.i("Đo nhận giọng nói: " + WAYS[w][0] + " luồng, beam " + WAYS[w][1] + ": " + row.getDouble("avg") + " giây một câu, " + ram + " MB");
            if (sum / n > TOO_SLOW) break;
        }
    }

    private void speak() throws Exception {
        step = "Nói một câu lệnh sau tiếng bíp";
        short[] p = env.record();
        if (p == null) throw new Exception("Không nghe thấy tiếng nói, thử lại gần loa hơn");
        File f = new File(dir, "noi.pcm");
        byte[] b = new byte[p.length * 2];
        for (int i = 0; i < p.length; i++) { b[2 * i] = (byte) p[i]; b[2 * i + 1] = (byte) (p[i] >> 8); }
        try (OutputStream o = new FileOutputStream(f)) { o.write(b); }
        step = "Đang nhận chữ";
        try {
            for (JSONObject o : run(4, 4, Arrays.asList(f.getPath()))) if (o.has("i")) { heard = words(o); heardSec = o.getDouble("giay"); heardLen = o.getDouble("dai"); }
        } finally { f.delete(); }                             // tiếng nói của người dùng: đo xong xóa ngay
        if (heard.isEmpty()) heard = "(không ra chữ nào)";
        L.i("Đo nhận giọng nói: câu vừa nói dài " + heardLen + " giây, xử lý " + heardSec + " giây");
    }

    /** Các chữ trong một dòng kết quả. */
    static String words(JSONObject o) throws Exception {
        StringBuilder b = new StringBuilder();
        JSONArray k = o.getJSONArray("kq");
        for (int i = 0; i < k.length(); i++) { JSONArray p = k.getJSONArray(i); for (int j = 0; j < p.length(); j++) b.append(b.length() > 0 ? " " : "").append(p.getJSONObject(j).getString("text").trim()); }
        return b.toString();
    }

    private List<JSONObject> run(int threads, int beam, List<String> files) throws Exception {
        List<String> c = new ArrayList<>(Arrays.asList(new File(dir, "do").getPath(), new File(dir, "vi.tzf").getPath(), new File(dir, "vad.onnx").getPath(), "" + threads, "" + beam, ""));
        c.addAll(files);
        List<JSONObject> out = new ArrayList<>();
        final Process p = proc = new ProcessBuilder(c).directory(dir).redirectErrorStream(true).start();
        final boolean[] late = {false}, done = {false};
        Thread guard = new Thread(new Runnable() { @Override public void run() {
            try { synchronized (done) { long end = Net.up() + 150000; while (!done[0] && Net.up() < end) done.wait(1000); } } catch (InterruptedException ignored) { }
            if (!done[0]) { late[0] = true; p.destroy(); }
        } }, "asr-guard");
        guard.start();
        String last = "";
        try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), "UTF-8"))) {
            for (String l; (l = r.readLine()) != null; ) {
                last = l;
                if (!l.startsWith("{")) continue;
                JSONObject o = new JSONObject(l);
                if (o.has("loi")) throw new Exception("Chương trình đo báo lỗi: " + o.getString("loi"));
                out.add(o);
            }
            int code = p.waitFor();
            if (late[0] && out.size() > 1) return out;        // chậm quá: lấy phần đã đo được
            if (late[0]) throw new Exception("Quá chậm: hơn 2 phút rưỡi chưa xong một lượt");
            if (code != 0) throw new Exception("Chương trình đo dừng ngang (mã " + code + ") " + (last.length() > 120 ? last.substring(0, 120) : last));
        } catch (java.io.IOException e) {
            if (late[0] && out.size() > 1) return out;
            throw late[0] ? new Exception("Quá chậm: hơn 2 phút rưỡi chưa xong một lượt") : e;
        } finally {
            synchronized (done) { done[0] = true; done.notifyAll(); }
            p.destroy();
            proc = null;
        }
        return out;
    }
}
