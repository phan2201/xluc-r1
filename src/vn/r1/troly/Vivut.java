package vn.r1.troly;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import okhttp3.Request;
import okhttp3.Response;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Giọng đọc ViVút tạo ngay trên loa, không cần mạng (tools/vivut): chương trình "doc" chạy ở tiến trình riêng, tải từ nhánh "giong" khi người
 * dùng bấm đo. Đo xem loa làm có kịp không; kịp thì mới cho dùng (`on`). Hỏng hay chậm thì loa đọc bằng giọng Google.
 */
final class Vivut implements Speaker.Source {
    static final String BASE = "https://raw.githubusercontent.com/phan2201/xluc-r1/giong/v1/";
    static final String SHA = "334bb36a7a4aa514aa1a7b3411523ff2726d95695ab53bb7073bfe4dff25a9cb";
    static final int SIZE = 3208504, RATE = 24000;
    static final String[] TRY = {"Dạ, mình nghe đây.", "Hôm nay trời nắng nhẹ, nhiệt độ khoảng hai mươi lăm độ, bạn nhớ mang theo áo khoác mỏng nhé.",
        "Bây giờ là 7h30, thứ 2 ngày 25/12. Mình mở bài Lạc Trôi cho bạn nhé."};
    /** Hai cách tính: số thực 32 bit, số nguyên 16 bit. Tùy chip mà cách nào nhanh hơn, tiếng như nhau. */
    static final String[] WAYS = {"16", "32"};
    static final double MAX = 0.95;                              // giây làm / giây tiếng: hơn thế này là đọc bị ngắt quãng

    interface Env {
        okhttp3.OkHttpClient http();
        /** null = được; khác null = lý do chưa đo được. */
        String busy();
        long[] mem();
        void play(byte[] wav);
    }

    private final File dir, saved;
    private final Cfg cfg;
    private final Env env;
    private volatile boolean working;
    private volatile String step = "", error = "", device = "";
    private volatile int percent = -1;
    private volatile JSONObject result = new JSONObject();                // {way, rtf, ram, load, rows}
    // ---- tiến trình đang chạy
    private volatile Process proc;
    private OutputStream to;
    private DataInputStream from;
    private String way = "";
    private double load;
    private int fails = 0;
    private volatile long offUntil = 0;

    Vivut(File dir, Cfg cfg, Env env) {
        this.dir = dir; this.cfg = cfg; this.env = env;
        saved = new File(dir, "ket-qua.json");
        try (FileInputStream in = new FileInputStream(saved)) { result = new JSONObject(new String(Net.readAll(in), "UTF-8")); } catch (Exception ignored) { }
    }

    private File program() { return new File(dir, "doc-" + SHA.substring(0, 8)); }
    boolean chosen() { return "vivut".equals(cfg.s("ttsMode")); }
    /** Đã tải, đã đo và loa làm kịp. Không khóa: hỏi được cả lúc đang làm dở một câu. */
    boolean good() { return program().exists() && result.optDouble("rtf", 9) <= MAX; }
    @Override public boolean on() { return chosen() && !working && good() && Net.up() >= offUntil; }

    private String voice() { String v = cfg.s("vvVoice"); return v.matches("[a-z]+(-[a-z]+)*") ? v : "kim-thanh"; }
    private String speed() { return String.format(Locale.US, "%.2f", Math.max(.6, Math.min(1.6, 1 + cfg.i("vvRate") / 100.0))); }
    @Override public String tag() { return "vv|" + SHA.substring(0, 8) + "|" + voice() + "|" + speed() + "|"; }

    @Override public byte[] get(String text) throws Exception {
        synchronized (this) {
            try {
                byte[] b = Mic.wav(make(result.optString("way", "16"), voice(), speed(), text, null), RATE);
                fails = 0;
                return b;
            } catch (Exception e) {
                kill();
                if (++fails >= 3) { fails = 0; offUntil = Net.up() + 600000; }
                L.i("Giọng trên loa lỗi, tạm dùng giọng Google: " + e.getMessage());
                throw e;
            }
        }
    }

    /** Mở sẵn chương trình để câu đầu khỏi chờ nạp; không dùng nữa thì tắt cho nhẹ máy. */
    void prepareAsync() {
        if (!chosen() && proc == null) return;
        new Thread(new Runnable() { @Override public void run() {
            synchronized (Vivut.this) {
                if (working) return;
                if (!on()) { kill(); return; }
                try { open(result.optString("way", "16")); } catch (Exception e) { kill(); L.i("Chưa mở được giọng trên loa: " + e.getMessage()); }
            }
        } }, "vivut").start();
    }

    private void open(String w) throws Exception {
        if (proc != null && w.equals(way)) try { proc.exitValue(); } catch (IllegalThreadStateException e) { return; }        // còn chạy
        kill();
        way = w;
        long t0 = Net.up();
        final Process p = proc = new ProcessBuilder(program().getPath(), w).directory(dir).start();
        to = p.getOutputStream();
        from = new DataInputStream(new java.io.BufferedInputStream(p.getInputStream(), 65536));
        final InputStream err = p.getErrorStream();
        new Thread(new Runnable() { @Override public void run() {                                                            // không đọc thì ống đầy, chương trình đứng
            byte[] b = new byte[2048];
            try { for (int n; (n = err.read(b)) > 0; ) if (new String(b, 0, Math.min(n, 4)).startsWith("LOI")) L.i("ViVút: " + new String(b, 0, Math.min(n, 300), "UTF-8").trim()); } catch (IOException ignored) { }
        } }, "vivut-err").start();
        Guard g = new Guard(p, 60000);
        try {
            byte[] b = new byte[4];
            from.readFully(b);
            if (!new String(b, "US-ASCII").equals("SAN\n")) throw new Exception("chương trình đọc không khởi động được");
        } catch (IOException e) { throw new Exception(g.late ? "mở quá lâu" : "chương trình đọc dừng ngang (mã " + code(p) + ")");
        } finally { g.done(); }
        load = (Net.up() - t0) / 1000.0;
        L.i("Giọng trên loa: sẵn sàng sau " + load + " giây");
    }

    private static String code(Process p) { try { return "" + p.waitFor(); } catch (Exception e) { return "?"; } }

    private void kill() { if (proc != null) proc.destroy(); proc = null; }

    /** Quá giờ thì tắt chương trình: lượt đọc đang chờ sẽ báo lỗi. */
    private static final class Guard implements Runnable {
        private final Process p; private final long end; private boolean over; volatile boolean late;
        Guard(Process p, long ms) { this.p = p; end = Net.up() + ms; new Thread(this, "vivut-guard").start(); }
        @Override public synchronized void run() {
            try { for (long left; !over && (left = end - Net.up()) > 0; ) wait(left); } catch (InterruptedException ignored) { }
            if (!over) { late = true; p.destroy(); }
        }
        synchronized void done() { over = true; notifyAll(); }
    }

    private static int le(DataInputStream in) throws IOException { return Integer.reverseBytes(in.readInt()); }

    /** PCM 16 bit 24 kHz của một câu. first[0] = ms tới mẩu tiếng đầu. */
    private byte[] make(String w, String voice, String speed, String text, long[] first) throws Exception {
        open(w);
        long t0 = Net.up();
        Guard g = new Guard(proc, 15000 + 200L * text.length());
        try {
            to.write((voice + "\t" + speed + "\t" + text.replaceAll("[\\t\\r\\n]+", " ") + "\n").getBytes("UTF-8"));
            to.flush();
            ByteArrayOutputStream all = new ByteArrayOutputStream();
            for (int n; (n = le(from)) != 0; ) {
                if (n < 0) { byte[] m = new byte[Math.max(0, Math.min(2000, le(from)))]; from.readFully(m); throw new Exception(new String(m, "UTF-8")); }
                if (n > 10 * RATE * 60) throw new Exception("dữ liệu lạ");
                byte[] b = new byte[2 * n];
                from.readFully(b);
                if (first != null && first[0] == 0) first[0] = Math.max(1, Net.up() - t0);
                all.write(b, 0, b.length);
            }
            if (all.size() < 2000) throw new Exception("không ra tiếng");
            return all.toByteArray();
        } catch (IOException e) { throw new Exception(g.late ? "làm quá lâu" : "chương trình đọc dừng ngang");
        } finally { g.done(); }
    }

    // ---- đo thử
    synchronized void start() throws Exception {
        if (working) throw new Exception("Đang đo, đợi xong đã");
        String b = env.busy();
        if (b != null) throw new Exception(b);
        working = true;
        error = "";
        new Thread(new Runnable() { @Override public void run() {
            try { fetch(); measure(); }
            catch (Throwable e) { error = String.valueOf(e.getMessage()); step = ""; L.i("Đo giọng trên loa: " + error); }
            finally { percent = -1; working = false; if (!chosen()) synchronized (Vivut.this) { kill(); } }
        } }, "vivut-test").start();
    }

    private void fetch() throws Exception {
        dir.mkdirs();
        File to = program();
        if (!to.exists()) {
            step = "Đang tải giọng (3 MB)";
            File[] old = dir.listFiles();
            if (old != null) for (File f : old) f.delete();
            File tmp = new File(dir, "tai.tmp");
            java.security.MessageDigest h = java.security.MessageDigest.getInstance("SHA-256");
            try (Response r = env.http().newCall(new Request.Builder().url(System.getProperty("r1.vivut", BASE) + "doc").header("Accept-Encoding", "identity").build()).execute(); OutputStream o = new FileOutputStream(tmp)) {
                if (!r.isSuccessful() || r.body() == null) throw new Exception("Không tải được (" + r.code() + ")");
                InputStream in = r.body().byteStream();
                byte[] b = new byte[32768];
                long got = 0;
                for (int n; (n = in.read(b)) > 0; ) { o.write(b, 0, n); h.update(b, 0, n); got += n; percent = (int) Math.min(100, got * 100 / SIZE); }
            } catch (IOException e) { tmp.delete(); throw new Exception("Mất mạng khi đang tải, bấm lại để thử tiếp"); }
            StringBuilder x = new StringBuilder();
            for (byte b : h.digest()) x.append(String.format(Locale.US, "%02x", b & 255));
            if (!x.toString().equals(SHA) && !"off".equals(System.getProperty("r1.vivutsha"))) { tmp.delete(); throw new Exception("File tải về bị hỏng, bấm lại để tải lại"); }
            if (!tmp.setExecutable(true, true) || !tmp.renameTo(to)) throw new Exception("Không lưu được file trên loa");
        }
        percent = -1;
    }

    private synchronized void measure() throws Exception {
        long[] m = env.mem();
        if (m != null && m[0] > 0) device = (m[1] >> 10) + " / " + (m[0] >> 10) + " MB RAM trống, " + Runtime.getRuntime().availableProcessors() + " nhân, " + android.os.Build.MODEL;
        JSONArray rows = new JSONArray();
        JSONObject best = null;
        for (int i = 0; i < WAYS.length; i++) {
            step = "Đang đo, cách " + (i + 1) + "/" + WAYS.length;
            kill();
            open(WAYS[i]);
            double work = 0, sound = 0;
            long[] first = {0};
            JSONArray items = new JSONArray();
            for (String t : TRY) {
                long t0 = Net.up();
                double len = make(WAYS[i], "kim-thanh", "1", t, first).length / 2.0 / RATE, sec = (Net.up() - t0) / 1000.0;
                work += sec; sound += len;
                items.put(new JSONObject().put("text", t).put("sec", sec).put("len", Math.round(len * 100) / 100.0));
            }
            JSONObject r = new JSONObject().put("way", WAYS[i]).put("rtf", Math.round(work / sound * 1000) / 1000.0).put("load", load).put("first", first[0]).put("ram", ram()).put("items", items);
            rows.put(r);
            L.i("Đo giọng trên loa: " + WAYS[i] + " bit, " + r.getDouble("rtf") + " giây làm một giây tiếng, mẩu đầu " + first[0] + " ms, nạp " + load + " giây, " + r.getInt("ram") + " MB");
            if (best == null || r.getDouble("rtf") < best.getDouble("rtf")) best = r;
        }
        result = new JSONObject().put("way", best.getString("way")).put("rtf", best.getDouble("rtf")).put("device", device).put("rows", rows);
        try (FileOutputStream o = new FileOutputStream(saved)) { o.write(result.toString().getBytes("UTF-8")); }
        fails = 0; offUntil = 0;
        step = "Xong";
    }

    /** RAM nhiều nhất chương trình đã dùng (MB), 0 = không biết. */
    private int ram() {
        try {
            java.lang.reflect.Field f = proc.getClass().getDeclaredField("pid");
            f.setAccessible(true);
            try (FileInputStream in = new FileInputStream("/proc/" + f.getInt(proc) + "/status")) {
                java.util.regex.Matcher m = java.util.regex.Pattern.compile("VmHWM:\\s*(\\d+)").matcher(new String(Net.readAll(in), "US-ASCII"));
                return m.find() ? Integer.parseInt(m.group(1)) / 1024 : 0;
            }
        } catch (Throwable e) { return 0; }
    }

    static String verdict(double rtf) {
        return rtf > 8 ? "" : rtf <= 0.6 ? "Loa làm kịp, dùng được." : rtf <= MAX ? "Loa làm vừa kịp, dùng được nhưng câu đầu phải chờ một chút." : "Loa làm không kịp, nên dùng giọng khác.";
    }

    /** Đọc thử một câu qua loa, kể cả khi chưa chọn giọng này. */
    void hear(final String text) throws Exception {
        if (working) throw new Exception("Đang đo, đợi xong đã");
        if (!program().exists() || !result.has("rtf")) throw new Exception("Bấm Đo thử trước đã");
        String b = env.busy();
        if (b != null) throw new Exception(b);
        new Thread(new Runnable() { @Override public void run() {
            try { byte[] w; synchronized (Vivut.this) { w = Mic.wav(make(result.optString("way", "16"), voice(), speed(), text, null), RATE); if (!chosen()) kill(); } env.play(w); }
            catch (Exception e) { error = "Không đọc thử được: " + e.getMessage(); L.i(error); }
        } }, "vivut-hear").start();
    }

    synchronized void delete() throws Exception {
        if (working) throw new Exception("Đang đo, đợi xong đã");
        kill();
        File[] l = dir.listFiles();
        if (l != null) for (File f : l) f.delete();
        dir.delete();
        result = new JSONObject();
        step = ""; error = "";
    }

    void stop() { Process p = proc; if (p != null) p.destroy(); }

    JSONObject json() throws Exception {
        JSONObject r = result;                                    // không khóa: đang đo thì trang vẫn hỏi được
        double x = r.optDouble("rtf", 9);
        return new JSONObject().put("ok", true).put("working", working).put("step", step).put("percent", percent).put("error", error).put("ready", program().exists())
                .put("good", program().exists() && x <= MAX).put("rtf", x > 8 ? 0 : x).put("verdict", verdict(x)).put("device", r.optString("device", device)).put("rows", r.optJSONArray("rows") == null ? new JSONArray() : r.getJSONArray("rows"));
    }
}
