package vn.r1.troly;

import java.io.ByteArrayOutputStream;
import java.net.HttpURLConnection;
import org.json.JSONObject;

/** Chuyển giọng nói thành chữ qua API kiểu Whisper (Groq, OpenAI...). */
public final class Stt {
    private final Cfg cfg;
    public Stt(Cfg cfg) { this.cfg = cfg; }

    public String transcribe(byte[] wav) throws Exception {
        String key = cfg.s("sttKey");
        if (key.isEmpty()) throw new Exception("Chưa nhập khóa API nhận dạng giọng nói (sttKey)");
        String boundary = "----r1troly" + System.currentTimeMillis();
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        field(bo, boundary, "model", cfg.s("sttModel"));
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
        if (r.code != 200) throw new Exception("STT lỗi " + r.code + ": " + r.text());
        return new JSONObject(r.text()).optString("text", "").trim();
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
