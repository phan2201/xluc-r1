package vn.r1.troly;

import java.io.ByteArrayOutputStream;
import java.net.HttpURLConnection;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.json.JSONObject;

/** Chuyển giọng nói thành chữ qua API kiểu Whisper (Groq, OpenAI...). */
public final class Stt {
    private final Cfg cfg;
    public Stt(Cfg cfg) { this.cfg = cfg; }

    /** Hết lượt của dịch vụ nhận dạng; ms = còn bao lâu. */
    static final class Quota extends Exception {
        final long ms;
        Quota(long ms) { super("dịch vụ nhận dạng giọng nói hết lượt, " + left(ms) + " nữa mới có thêm"); this.ms = ms; }
        static String left(long ms) { long m = Math.max(1, (ms + 59999) / 60000); return m < 90 ? "khoảng " + m + " phút" : "khoảng " + (m + 30) / 60 + " tiếng"; }
    }
    private final Map<String, Long> out = new ConcurrentHashMap<>();      // model -> Net.up() lúc dùng lại được
    private volatile long dayOut = 0;                                     // tới lúc này thì đừng phí lượt cho việc canh từ đánh thức

    /** Groq tính lượt riêng cho từng model: model này hết thì thử model kia. */
    static String[] models(String url, String m) {
        if (!url.contains(System.getProperty("r1.groq", "api.groq.com"))) return new String[]{m};
        return m.equals("whisper-large-v3-turbo") ? new String[]{m, "whisper-large-v3"} : m.equals("whisper-large-v3") ? new String[]{m, "whisper-large-v3-turbo"} : new String[]{m};
    }
    /** "Please try again in 14m24s" / "1h2m3.5s" / "7.66s" / "500ms" -> mili-giây; không thấy thì 60 giây. */
    static long retry(String body) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("try again in ((?:[\\d.]+(?:ms|h|m|s))+)").matcher(body);
        if (!m.find()) return 60000;
        double t = 0;
        java.util.regex.Matcher k = java.util.regex.Pattern.compile("([\\d.]+)(ms|h|m|s)").matcher(m.group(1));
        try { while (k.find()) t += Double.parseDouble(k.group(1)) * (k.group(2).equals("h") ? 3600000 : k.group(2).equals("m") ? 60000 : k.group(2).equals("s") ? 1000 : 1); }
        catch (NumberFormatException e) { return 60000; }
        return Math.max(1000, Math.min(86400000L, (long) t));
    }
    /** Đã hết lượt trong ngày: việc canh "loa ơi" nên để loa tự làm, dành lượt ít ỏi cho câu hỏi. */
    boolean tired() { fresh(); return Net.up() < dayOut; }
    private String used = "";
    /** Đổi khóa hay dịch vụ thì tính lại từ đầu. */
    private synchronized void fresh() { String k = cfg.s("sttUrl") + " " + cfg.s("sttKey"); if (!k.equals(used)) { used = k; dayOut = 0; out.clear(); } }

    public String transcribe(byte[] wav) throws Exception {
        if (cfg.s("sttKey").isEmpty()) throw new Exception("Chưa nhập khóa API nhận dạng giọng nói (sttKey)");
        fresh();
        long wait = Long.MAX_VALUE;
        for (String m : models(cfg.s("sttUrl"), cfg.s("sttModel"))) {
            Long u = out.get(m);
            if (u != null && u > Net.up()) { wait = Math.min(wait, u - Net.up()); continue; }
            Net.Resp r = send(wav, m);
            if (r.code == 200) { out.remove(m); return new JSONObject(r.text()).optString("text", "").trim(); }
            if (r.code != 429) throw new Exception("STT lỗi " + r.code + ": " + r.text());
            String b = r.text();
            long w = retry(b);
            out.put(m, Net.up() + w);
            wait = Math.min(wait, w);
            boolean day = b.contains("per day");
            if (day) dayOut = Net.up() + 6 * 3600000L;
            L.i("Nhận dạng giọng nói: " + m + " hết lượt" + (day ? " trong ngày" : "") + ", " + Quota.left(w) + " nữa mới có thêm");
        }
        throw new Quota(wait);
    }

    private Net.Resp send(byte[] wav, String model) throws Exception {
        String key = cfg.s("sttKey");
        String boundary = "----r1troly" + System.currentTimeMillis();
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        field(bo, boundary, "model", model);
        field(bo, boundary, "language", "vi");
        field(bo, boundary, "response_format", "json");
        bo.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"audio.wav\"\r\n"
                + "Content-Type: audio/wav\r\n\r\n").getBytes("UTF-8"));
        bo.write(wav);
        bo.write(("\r\n--" + boundary + "--\r\n").getBytes("UTF-8"));

        Net.Resp r = null;
        for (int k = 0; r == null; k++) {
            long t0 = Net.up();
            HttpURLConnection c = Net.open(cfg.s("sttUrl"), "POST");
            c.setRequestProperty("Authorization", "Bearer " + key);
            c.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);
            try { r = Net.send(c, bo.toByteArray()); }
            catch (java.io.IOException e) { if (k > 0 || Net.up() - t0 > 3000) throw e; }     // kết nối giữ sẵn vừa bị đóng: nối lại một lần
        }
        return r;
    }

    /** Câu Whisper hay tự bịa ra khi chỉ có tiếng ồn (học từ phụ đề YouTube): coi như không nghe thấy gì. */
    static boolean madeUp(String text) {
        String t = Commands.norm(text);
        return t.matches(".*(?:subscribe|đăng ký kênh|đăng kí kênh|ủng hộ kênh|la la school|ghiền mì gõ).*")
                || t.matches("(?:xin )?(?:cảm|cám) ơn (?:các bạn|quý vị)(?: và các bạn)? đã (?:theo dõi|xem|lắng nghe).*")
                || t.matches("(?:xin chào và )?hẹn gặp lại (?:các bạn|quý vị)? ?(?:trong|ở) (?:những |các )?(?:video|tập|clip).*");
    }

    private static void field(ByteArrayOutputStream bo, String b, String name, String val) throws Exception {
        bo.write(("--" + b + "\r\nContent-Disposition: form-data; name=\"" + name + "\"\r\n\r\n" + val + "\r\n").getBytes("UTF-8"));
    }
}
