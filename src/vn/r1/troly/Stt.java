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

        HttpURLConnection c = Net.open(cfg.s("sttUrl"), "POST");
        c.setRequestProperty("Authorization", "Bearer " + key);
        c.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);
        Net.Resp r = Net.send(c, bo.toByteArray());
        if (r.code != 200) throw new Exception("STT lỗi " + r.code + ": " + r.text());
        return new JSONObject(r.text()).optString("text", "").trim();
    }

    private static void field(ByteArrayOutputStream bo, String b, String name, String val) throws Exception {
        bo.write(("--" + b + "\r\nContent-Disposition: form-data; name=\"" + name + "\"\r\n\r\n" + val + "\r\n").getBytes("UTF-8"));
    }
}
