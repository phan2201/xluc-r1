package vn.r1.troly;

import java.net.HttpURLConnection;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Gọi Claude Messages API bằng HTTP trực tiếp.
 * (SDK Java chính thức cần các API Java 8 mà Android 5.1 không có, nên dùng HttpURLConnection + org.json.)
 */
public final class Claude {
    // Có thể đổi bằng system property khi chạy kiểm thử (máy chủ giả); trên loa luôn là địa chỉ thật
    private static final String URL = System.getProperty("r1.claudeUrl", "https://api.anthropic.com/v1/messages");
    private static final int MAX_SEARCH = 3;                        // số lượt tìm tối đa mỗi câu hỏi
    private final Cfg cfg;
    final ClaudeUsage usage;
    private JSONArray history = new JSONArray();
    private long lastUse = 0;
    /**
     * Phần đầu của cuộc trò chuyện (model, lời dặn, công cụ) giữ nguyên từng chữ tới khi bắt đầu cuộc mới: khối "thinking" Claude trả về
     * chỉ dùng lại được khi mọi thứ đứng trước nó không đổi, đổi là máy chủ có thể báo lỗi 400 và loa quên hết câu trước.
     * Vì vậy giờ hiện tại đi kèm từng câu hỏi, không nằm trong lời dặn.
     */
    private JSONObject head = null;
    private String headKey = "";

    public Claude(Cfg cfg, java.io.File usageFile) { this.cfg = cfg; this.usage = new ClaudeUsage(usageFile); }

    public synchronized void reset() { history = new JSONArray(); head = null; }

    TimeZone tz() {
        String id = cfg.s("timeZone").trim();
        return TimeZone.getTimeZone(id.isEmpty() ? "Asia/Ho_Chi_Minh" : id);
    }

    double dayLimit() { return ClaudeUsage.limit(cfg.s("claudeLimitDay")); }
    double monthLimit() { return ClaudeUsage.limit(cfg.s("claudeLimitMonth")); }

    public synchronized String ask(String text) throws Exception { return ask(text, null); }

    /** sink != null: chữ tới đâu báo tới đó để loa đọc luôn. */
    public synchronized String ask(String text, ClaudeStream.Sink sink) throws Exception {
        if (cfg.s("claudeKey").isEmpty()) throw new Exception("Chưa nhập khóa API Claude");
        String stop = usage.blocked(dayLimit(), monthLimit(), System.currentTimeMillis(), tz());
        if (stop != null) { L.i("Claude: đã chạm giới hạn tiền, không gửi câu hỏi"); return stop; }
        // Cuộc hội thoại mới sau 5 phút im lặng, khi quá dài hoặc khi đổi cài đặt (chỉ nối thêm hoặc làm mới, không cắt giữa chừng).
        if (System.currentTimeMillis() - lastUse > 5 * 60 * 1000 || history.length() > 24 || !headKey.equals(headKey())) reset();
        lastUse = System.currentTimeMillis();
        String a;
        try {
            a = askOnce(text, sink);
        } catch (BadRequest e) {
            if (history.length() == 0 || noMoney(e.getMessage())) throw e;
            L.i("Claude báo lỗi 400, làm mới hội thoại và thử lại");
            reset();
            a = askOnce(text, sink);
        }
        lastUse = System.currentTimeMillis();
        usage.asked(lastUse, tz());
        return a;
    }

    static boolean noMoney(String err) { return err != null && err.toLowerCase(Locale.US).contains("credit balance"); }

    private static final class BadRequest extends Exception { BadRequest(String m) { super(m); } }

    private String askOnce(String text, ClaudeStream.Sink sink) throws Exception {
        int base = history.length();
        SimpleDateFormat f = new SimpleDateFormat("EEEE, dd/MM/yyyy HH:mm", new Locale("vi", "VN"));
        f.setTimeZone(tz());
        history.put(new JSONObject().put("role", "user").put("content", new JSONArray()
                .put(new JSONObject().put("type", "text").put("text", "[Lúc hỏi: " + f.format(new Date()) + "]"))
                .put(new JSONObject().put("type", "text").put("text", text))));
        try {
            StringBuilder answer = new StringBuilder();
            int searches = 0;
            for (int round = 0; ; round++) {
                JSONObject resp = call(sink);
                String stop = resp.optString("stop_reason");
                JSONArray content = resp.optJSONArray("content");
                if (content == null) content = new JSONArray();
                if ("refusal".equals(stop)) {
                    rollback(base);
                    return "Xin lỗi, mình không thể trả lời câu này.";
                }
                // Nối nguyên văn nội dung trả về (kể cả thinking / kết quả tìm kiếm) vào lịch sử.
                history.put(new JSONObject().put("role", "assistant").put("content", content));
                boolean toolStop = "tool_use".equals(stop);
                JSONArray results = new JSONArray();
                boolean dangling = false;                                 // có lệnh gọi công cụ mà không trả kết quả
                StringBuilder said = new StringBuilder();
                for (int i = 0; i < content.length(); i++) {
                    JSONObject blk = content.getJSONObject(i);
                    if ("text".equals(blk.optString("type"))) said.append(blk.optString("text"));
                    if (!"tool_use".equals(blk.optString("type"))) continue;
                    if (!toolStop) { dangling = true; continue; }
                    JSONObject in = blk.optJSONObject("input");
                    String q = in == null ? "" : in.optString("query").trim(), res;
                    if (q.isEmpty()) q = text;
                    if (searches++ >= MAX_SEARCH) res = "Đã hết lượt tìm cho câu này. Hãy trả lời bằng thông tin đang có.";
                    else { L.i("Tìm trên mạng: " + q); res = WebSearch.asText(WebSearch.search(q, 5)); }
                    results.put(new JSONObject().put("type", "tool_result").put("tool_use_id", blk.optString("id")).put("content", res));
                }
                if (!toolStop) answer.append(said);                       // câu dẫn kiểu "để mình tìm" không đọc lại
                if (results.length() > 0 && round < MAX_SEARCH + 2) {
                    history.put(new JSONObject().put("role", "user").put("content", results));
                    continue;
                }
                if ("pause_turn".equals(stop) && round < 4) continue;     // tìm kiếm web còn dở: gửi lại để Claude làm tiếp
                if (toolStop || dangling) rollback(base);                 // không để lịch sử có lệnh gọi thiếu kết quả
                break;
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

    private String headKey() {
        return cfg.s("claudeModel") + "|" + cfg.s("effort") + "|" + cfg.s("webSearch") + "|" + cfg.s("claudeSearch") + "|" + cfg.s("systemPrompt")
                + "|" + cfg.s("claudeKey").hashCode();
    }

    /** Dự phòng khi bị bộ lọc an toàn từ chối: chỉ các model hỗ trợ mới gửi tham số này. */
    static boolean fallbacks(String model) {
        return model.startsWith("claude-opus-5") || model.startsWith("claude-fable-5") || model.startsWith("claude-mythos-5")
                || model.startsWith("claude-sonnet-5-5") || model.startsWith("claude-sonnet-5-6");
    }

    private JSONObject buildHead() throws Exception {
        String model = cfg.s("claudeModel").trim();
        JSONObject b = new JSONObject();
        b.put("model", model);
        b.put("max_tokens", 4096);
        b.put("system", cfg.s("systemPrompt") + "\n\nMỗi câu hỏi có kèm giờ Việt Nam lúc hỏi trong dấu ngoặc vuông để bạn biết ngày giờ; đừng đọc phần đó ra.");
        if (!model.startsWith("claude-haiku-4") && !model.startsWith("claude-sonnet-4-5"))   // model cũ báo lỗi nếu có effort
            b.put("output_config", new JSONObject().put("effort", cfg.s("effort")));
        if (fallbacks(model)) b.put("fallbacks", "default");
        if (cfg.b("webSearch")) {
            JSONObject t;
            if ("anthropic".equals(cfg.s("claudeSearch"))) {
                t = new JSONObject().put("type", "web_search_20260318").put("name", "web_search").put("max_uses", MAX_SEARCH)
                        .put("user_location", new JSONObject().put("type", "approximate").put("country", "VN")
                                .put("timezone", "Asia/Ho_Chi_Minh"));
            } else {                                                      // loa tự tìm bằng DuckDuckGo: không mất phí mỗi lượt
                t = new JSONObject().put("name", "web_search")
                        .put("description", "Tìm thông tin trên Internet: tin tức, sự kiện mới, giá cả, kết quả thể thao, lịch chiếu, thông tin "
                                + "về người / nơi chốn / sản phẩm. Dùng khi câu hỏi cần thông tin mới hoặc bạn không chắc chắn; "
                                + "câu trò chuyện hay kiến thức phổ thông thì trả lời luôn. Trả về tiêu đề và đoạn trích của vài trang.")
                        .put("input_schema", new JSONObject().put("type", "object")
                                .put("properties", new JSONObject().put("query", new JSONObject().put("type", "string")
                                        .put("description", "Từ khóa tìm kiếm, nên bằng tiếng Việt")))
                                .put("required", new JSONArray().put("query")));
            }
            b.put("tools", new JSONArray().put(t));
        }
        return b;
    }

    private JSONObject call(ClaudeStream.Sink sink) throws Exception {
        if (head == null) { head = buildHead(); headKey = headKey(); }
        String model = head.getString("model");
        JSONObject body = new JSONObject(head.toString()).put("messages", history);
        if (sink != null) body.put("stream", true);
        HttpURLConnection c = Net.open(URL, "POST");
        c.setRequestProperty("x-api-key", cfg.s("claudeKey"));
        c.setRequestProperty("anthropic-version", "2026-10-21");
        if (fallbacks(model)) c.setRequestProperty("anthropic-beta", "server-side-fallback-2026-07-01");
        c.setRequestProperty("content-type", "application/json");
        if (sink != null) c.setRequestProperty("Accept", "text/event-stream");
        Net.Resp r = new Net.Resp();
        JSONObject resp = null;
        if (sink == null) r = Net.send(c, body.toString().getBytes("UTF-8"));
        else {
            byte[] b = body.toString().getBytes("UTF-8");
            c.setConnectTimeout(15000);
            c.setReadTimeout(90000);
            c.setDoOutput(true);
            c.setFixedLengthStreamingMode(b.length);
            c.getOutputStream().write(b);
            c.getOutputStream().close();
            r.code = c.getResponseCode();
            if (r.code == 200 && String.valueOf(c.getContentType()).contains("event-stream")) {
                java.io.InputStream in = c.getInputStream();
                try { resp = ClaudeStream.read(in, sink); } finally { in.close(); }
            } else r.body = Net.readAll(r.code >= 400 ? c.getErrorStream() : c.getInputStream());
            c.disconnect();
        }
        if (r.code == 400) throw new BadRequest("Claude lỗi 400: " + r.text());
        if (r.code != 200) throw new Exception("Claude lỗi " + r.code + ": " + r.text());
        if (resp == null) resp = new JSONObject(r.text());
        usage.add(resp.optString("model", model), resp.optJSONObject("usage"), System.currentTimeMillis(), tz());
        return resp;
    }
}
