package vn.r1.troly;

import java.net.HttpURLConnection;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Gọi Claude Messages API bằng HTTP trực tiếp.
 * (SDK Java chính thức cần các API Java 8 mà Android 5.1 không có, nên dùng HttpURLConnection + org.json.)
 */
public final class Claude {
    // Có thể đổi bằng system property khi chạy kiểm thử (máy chủ giả); trên loa luôn là địa chỉ thật
    private static final String URL = System.getProperty("r1.claudeUrl", "https://api.anthropic.com/v1/messages");
    private final Cfg cfg;
    private JSONArray history = new JSONArray();
    private long lastUse = 0;

    public Claude(Cfg cfg) { this.cfg = cfg; }

    public synchronized void reset() { history = new JSONArray(); }

    public synchronized String ask(String text) throws Exception {
        if (cfg.s("claudeKey").isEmpty()) throw new Exception("Chưa nhập khóa API Claude");
        // Cuộc hội thoại mới sau 5 phút im lặng hoặc khi quá dài (chỉ nối thêm hoặc làm mới, không cắt giữa chừng).
        if (System.currentTimeMillis() - lastUse > 5 * 60 * 1000 || history.length() > 24) reset();
        lastUse = System.currentTimeMillis();
        try {
            return askOnce(text);
        } catch (BadRequest e) {
            if (history.length() == 0) throw e;
            L.i("Claude báo lỗi 400, làm mới hội thoại và thử lại");
            reset();
            return askOnce(text);
        }
    }

    private static final class BadRequest extends Exception { BadRequest(String m) { super(m); } }

    private String askOnce(String text) throws Exception {
        int base = history.length();
        history.put(new JSONObject().put("role", "user").put("content", text));
        try {
            StringBuilder answer = new StringBuilder();
            for (int round = 0; round < 4; round++) {
                JSONObject resp = call();
                String stop = resp.optString("stop_reason");
                JSONArray content = resp.optJSONArray("content");
                if (content == null) content = new JSONArray();
                if ("refusal".equals(stop)) {
                    rollback(base);
                    return "Xin lỗi, mình không thể trả lời câu này.";
                }
                // Nối nguyên văn nội dung trả về (kể cả thinking / kết quả tìm kiếm) vào lịch sử.
                history.put(new JSONObject().put("role", "assistant").put("content", content));
                for (int i = 0; i < content.length(); i++) {
                    JSONObject blk = content.getJSONObject(i);
                    if ("text".equals(blk.optString("type"))) answer.append(blk.optString("text"));
                }
                if (!"pause_turn".equals(stop)) break;   // tìm kiếm web còn dở: gửi lại để Claude làm tiếp
            }
            String a = answer.toString().trim();
            return a.isEmpty() ? "Mình chưa có câu trả lời." : a;
        } catch (Exception e) {
            rollback(base);
            throw e;
        }
    }

    private void rollback(int len) {
        while (history.length() > len) history.remove(history.length() - 1);
    }

    private JSONObject call() throws Exception {
        String now = new SimpleDateFormat("EEEE, dd/MM/yyyy HH:mm", new Locale("vi", "VN")).format(new Date());
        JSONObject body = new JSONObject();
        body.put("model", cfg.s("claudeModel"));
        body.put("max_tokens", 4096);
        body.put("system", cfg.s("systemPrompt") + "\n\nThời gian hiện tại ở Việt Nam: " + now + ".");
        body.put("messages", history);
        body.put("output_config", new JSONObject().put("effort", cfg.s("effort")));
        String model = cfg.s("claudeModel");
        // Dự phòng khi bị bộ lọc an toàn từ chối: chỉ các model hỗ trợ mới gửi tham số này
        boolean fallbacks = model.startsWith("claude-opus-5") || model.startsWith("claude-fable-5")
                || model.startsWith("claude-mythos-5") || model.startsWith("claude-sonnet-5-5");
        if (fallbacks) body.put("fallbacks", "default");
        if (cfg.b("webSearch")) {
            body.put("tools", new JSONArray().put(new JSONObject()
                    .put("type", "web_search_20260318").put("name", "web_search").put("max_uses", 3)
                    .put("user_location", new JSONObject().put("type", "approximate").put("country", "VN")
                            .put("timezone", "Asia/Ho_Chi_Minh"))));
        }
        HttpURLConnection c = Net.open(URL, "POST");
        c.setRequestProperty("x-api-key", cfg.s("claudeKey"));
        c.setRequestProperty("anthropic-version", "2026-10-21");
        if (fallbacks) c.setRequestProperty("anthropic-beta", "server-side-fallback-2026-07-01");
        c.setRequestProperty("content-type", "application/json");
        Net.Resp r = Net.send(c, body.toString().getBytes("UTF-8"));
        if (r.code == 400) throw new BadRequest("Claude lỗi 400: " + r.text());
        if (r.code != 200) throw new Exception("Claude lỗi " + r.code + ": " + r.text());
        return new JSONObject(r.text());
    }
}
