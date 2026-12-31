package vn.r1.troly;

import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Giọng đọc làm trên máy tính trong nhà (VieNeu-TTS, `pc/giong.py`). Máy tính gọi sang loa hỏi việc (`poll`) rồi gửi file tiếng về (`done`):
 * chiều nối này không vướng tường lửa Windows, không cần biết địa chỉ máy tính. Máy tính tắt thì `on()` = false, loa đọc bằng giọng Google.
 */
final class PcVoice implements Speaker.Source {
    static final long ALIVE = 15000;                     // im quá lâu = chương trình trên máy tính đã tắt
    static final int POLL = 5000, MAX = 8 << 20;
    private final Cfg cfg;
    private final Map<String, Job> jobs = new LinkedHashMap<>();
    private final java.security.SecureRandom rnd = new java.security.SecureRandom();
    private long seen = 0;
    private boolean ready = false;                      // mô hình đã nạp xong
    private String name = "", engine = "", note = "";
    private JSONArray voices = new JSONArray();
    volatile long lastMs = 0;

    private static final class Job { String id, text; long taken; byte[] out; String err; }

    PcVoice(Cfg cfg) { this.cfg = cfg; }

    boolean chosen() { return "pc".equals(cfg.s("ttsMode")); }
    @Override public boolean on() { return chosen() && ready && alive(); }
    synchronized boolean alive() { return seen > 0 && (Net.up() - seen < ALIVE || working()); }

    /** Máy tính đang làm dở một câu (lúc đó nó không hỏi việc). */
    private boolean working() { for (Job j : jobs.values()) if (j.taken > 0 && Net.up() - j.taken < limit(j)) return true; return false; }
    private static long limit(Job j) { return Math.min(25000, 6000 + j.text.length() * 90L); }

    @Override public synchronized String tag() { return "pc|" + engine + "|" + cfg.s("pcVoice") + "|"; }

    @Override public synchronized byte[] get(String text) throws Exception {
        Job j = new Job();
        j.id = new java.math.BigInteger(80, rnd).toString(32);
        j.text = text;
        jobs.put(j.id, j);
        notifyAll();
        long t0 = Net.up();
        try {
            while (j.out == null && j.err == null) {
                long now = Net.up();
                if (j.taken > 0 ? now - j.taken > limit(j) : !working() && now - Math.max(t0, seen) > 4000) {
                    seen = 0;                                             // không nhận việc / làm quá lâu: coi như đã tắt tới khi nó hỏi việc lại
                    throw new Exception("máy tính không trả lời");
                }
                wait(200);
            }
            if (j.err != null) throw new Exception(j.err);
            lastMs = Net.up() - t0;
            return j.out;
        } catch (Exception e) {
            if (!(e instanceof InterruptedException)) L.i("Giọng từ máy tính lỗi, tạm dùng giọng Google: " + e.getMessage());
            throw e;
        } finally { jobs.remove(j.id); }
    }

    /** Loa thôi đọc: bỏ các câu đang chờ. */
    synchronized void drop() { for (Job j : jobs.values()) if (j.out == null && j.err == null) j.err = "đã thôi đọc"; notifyAll(); }

    /** Máy tính hỏi việc: có câu thì đưa ngay, không thì giữ máy vài giây. */
    synchronized JSONObject poll(JSONObject in) throws Exception {
        if (!alive()) L.i("Máy tính “" + in.optString("name") + "” đã nối để làm giọng đọc");
        seen = Net.up();
        ready = in.optBoolean("ready", true);
        name = in.optString("name");
        engine = in.optString("engine");
        note = in.optString("note");
        if (in.optJSONArray("voices") != null) voices = in.getJSONArray("voices");
        JSONObject r = new JSONObject().put("ok", true).put("want", cfg.s("pcEngine")).put("voice", cfg.s("pcVoice")).put("used", chosen());
        long end = Net.up() + POLL;
        while (ready) {
            for (Job j : jobs.values()) if (j.taken == 0 && j.err == null) {
                j.taken = seen = Net.up();
                return r.put("job", new JSONObject().put("id", j.id).put("text", j.text));
            }
            long left = end - Net.up();
            if (left <= 0) break;
            wait(left);
        }
        return r;                                        // không ghi `seen` ở đây: máy tính có thể đã tắt trong lúc chờ
    }

    void done(String id, InputStream in, int len) throws Exception {
        if (len < 100 || len > MAX) throw new Exception("file tiếng không hợp lệ");
        byte[] b = new byte[len];
        for (int g = 0, n; g < len; g += n) if ((n = in.read(b, g, len - g)) <= 0) throw new Exception("gửi thiếu");
        synchronized (this) {
            seen = Net.up();
            Job j = jobs.get(id);
            if (j == null) return;                                           // loa đã thôi chờ câu này
            j.out = b;
            notifyAll();
        }
    }

    synchronized void fail(String id, String err) {
        seen = Net.up();
        Job j = jobs.get(id);
        if (j != null) { j.err = err.isEmpty() ? "không tạo được giọng" : err; notifyAll(); }
    }

    synchronized JSONObject json() throws Exception {
        return new JSONObject().put("ok", true).put("alive", alive()).put("ready", ready && alive()).put("name", name).put("engine", engine).put("note", note).put("voices", voices).put("ms", lastMs);
    }

    /** File .bat để tải về máy tính: phần Windows + chương trình Python, ghi sẵn địa chỉ loa. */
    static byte[] bat(String host) throws Exception {
        String s = res("giong.bat").replace("@@LOA@@", host.matches("[A-Za-z0-9.:\\-]{3,60}") ? host : "") + "\n#PHAN" + "PY\n" + res("giong.py");
        return s.replace("\r", "").replace("\n", "\r\n").getBytes("UTF-8");
    }

    private static String res(String n) throws Exception {
        try (InputStream i = PcVoice.class.getResourceAsStream("/vn/r1/troly/pc/" + n)) { return new String(Net.readAll(i), "UTF-8"); }
    }
}
