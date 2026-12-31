package vn.r1.troly;

import java.net.HttpURLConnection;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Chat với các dịch vụ có API kiểu OpenAI và có gói miễn phí: Groq, Google Gemini, OpenRouter...
 * Nếu chưa chọn model, tự lấy danh sách model của dịch vụ và chọn model phù hợp.
 */
public final class OpenAiChat {
    private final Cfg cfg;
    private JSONArray history = new JSONArray();
    private long lastUse = 0;
    private volatile String autoModel = null;
    private volatile String autoModelBase = null;

    // Thứ tự ưu tiên khi tự chọn model (khớp một phần tên)
    private static final String[] PREFER = {
        "gpt-oss-120b", "llama-3.3-70b", "llama-4-maverick", "llama-4-scout", "qwen3", "qwen",
        "gemini-3", "gemini-2.5-flash", "gemini", "deepseek", "llama", "mistral", "gemma",
    };
    static final String SKIP = ".*(whisper|tts|embed|guard|image|audio|live|vision-preview|orpheus|playai|lite-preview|-pro).*";

    public OpenAiChat(Cfg cfg) { this.cfg = cfg; }

    public synchronized void reset() { history = new JSONArray(); }

    String base() {
        String b = cfg.s("oaUrl").trim();
        while (b.endsWith("/")) b = b.substring(0, b.length() - 1);
        if (b.endsWith("/chat/completions")) b = b.substring(0, b.length() - "/chat/completions".length());
        return b;
    }

    String key() {
        String k = cfg.s("oaKey");
        if (base().contains("api.groq.com") && !k.startsWith("gsk_") && !cfg.s("sttKey").isEmpty()) k = cfg.s("sttKey");   // dùng chung khóa Groq; khóa của dịch vụ khác giữ nguyên để quay lại
        return k;
    }

    private HttpURLConnection open(String path, String method) throws Exception { return open(base(), key(), path, method); }

    static HttpURLConnection open(String base, String key, String path, String method) throws Exception {
        HttpURLConnection c = Net.open(base + path, method);
        c.setRequestProperty("Authorization", "Bearer " + key);
        c.setRequestProperty("Content-Type", "application/json");
        if (base.contains("openrouter.ai")) {
            c.setRequestProperty("X-Title", "R1 Tro Ly");
        }
        return c;
    }

    /** Danh sách model dùng được (OpenRouter: chỉ model miễn phí ":free"). */
    public List<String> listModels() throws Exception {
        if (key().isEmpty()) throw new Exception("Chưa nhập khóa API");
        return listModels(base(), key());
    }

    static List<String> listModels(String base, String key) throws Exception {
        Net.Resp r = Net.send(open(base, key, "/models", "GET"), null);
        if (r.code != 200) throw new Exception("Lấy danh sách model lỗi " + r.code + ": " + r.text());
        JSONArray data = new JSONObject(r.text()).optJSONArray("data");
        List<String> out = new ArrayList<>();
        boolean openrouter = base.contains("openrouter.ai");
        for (int i = 0; data != null && i < data.length(); i++) {
            String id = data.getJSONObject(i).optString("id");
            if (id.startsWith("models/")) id = id.substring(7);           // Gemini trả "models/..."
            if (openrouter && !id.endsWith(":free")) continue;
            if (!id.isEmpty()) out.add(id);
        }
        java.util.Collections.sort(out);
        return out;
    }

    private String model() throws Exception {
        String m = cfg.s("oaModel").trim();
        if (!m.isEmpty()) return m;
        if (autoModel != null && base().equals(autoModelBase)) return autoModel;
        List<String> all = listModels();
        String pick = null;
        for (String p : PREFER) {
            for (String id : all) {
                String low = id.toLowerCase(Locale.US);
                if (low.contains(p) && !low.matches(SKIP)) { pick = id; break; }
            }
            if (pick != null) break;
        }
        if (pick == null) {
            for (String id : all) if (!id.toLowerCase(Locale.US).matches(SKIP)) { pick = id; break; }
        }
        if (pick == null) throw new Exception("Không tìm thấy model chat nào");
        autoModel = pick;
        autoModelBase = base();
        L.i("Tự chọn model: " + pick);
        return pick;
    }

    public String currentModel() {
        String m = cfg.s("oaModel").trim();
        return !m.isEmpty() ? m : (autoModel != null ? autoModel + " (tự chọn)" : "(chưa chọn)");
    }

    String ask(String text) throws Exception { return ask(text, null); }

    /** sink != null: AI viết tới đâu báo tới đó để loa đọc luôn, không đợi viết xong cả câu trả lời. */
    public synchronized String ask(String text, ClaudeStream.Sink sink) throws Exception {
        if (key().isEmpty()) throw new Exception("Chưa nhập khóa API cho AI miễn phí");
        if (System.currentTimeMillis() - lastUse > 5 * 60 * 1000) reset();
        lastUse = System.currentTimeMillis();
        try {
            return askOnce(text, sink);
        } catch (ModelGone e) {
            L.i("Model không còn dùng được, chọn lại");
            autoModel = null;
            if (!cfg.s("oaModel").trim().isEmpty()) throw e;
            return askOnce(text, sink);
        }
    }

    private static final class ModelGone extends Exception { ModelGone(String m) { super(m); } }

    /** Model đã biết không gọi được công cụ (tìm trên mạng): hỏi thẳng, không gửi công cụ. */
    private final java.util.Set<String> noTools = new java.util.HashSet<>();

    static JSONArray tools() throws Exception {
        return new JSONArray().put(new JSONObject().put("type", "function").put("function", new JSONObject()
                .put("name", "web_search")
                .put("description", "Tìm thông tin trên Internet: tin tức, sự kiện mới, giá cả, kết quả thể thao, lịch chiếu, thông tin "
                        + "về người / nơi chốn / sản phẩm. Dùng khi câu hỏi cần thông tin mới hoặc bạn không chắc chắn.")
                .put("parameters", new JSONObject().put("type", "object")
                        .put("properties", new JSONObject().put("query", new JSONObject().put("type", "string")
                                .put("description", "Từ khóa tìm kiếm, nên bằng tiếng Việt")))
                        .put("required", new JSONArray().put("query")))));
    }

    /** Có khóa để dùng AI miễn phí (Groq dùng chung khóa nhận dạng giọng nói). */
    boolean usable() { return !key().isEmpty(); }

    /** Trả lời một câu dựa trên kết quả tìm trên mạng (không dùng lịch sử, không gọi công cụ). */
    String answerFrom(String question, String results) throws Exception {
        JSONArray msgs = new JSONArray()
                .put(new JSONObject().put("role", "system").put("content", "Bạn là trợ lý giọng nói tiếng Việt trên loa. Dựa vào kết quả tìm kiếm "
                        + "dưới đây, trả lời câu hỏi thật ngắn (1–3 câu), văn nói tự nhiên, không markdown, không đọc đường link. "
                        + "Nếu kết quả không đủ để trả lời thì nói ngắn là chưa tìm thấy thông tin chắc chắn."))
                .put(new JSONObject().put("role", "user").put("content", "Câu hỏi: " + question + "\n\nKết quả tìm kiếm:\n" + results));
        JSONObject body = new JSONObject().put("model", model()).put("messages", msgs).put("max_tokens", 1024);
        if (base().contains("generativelanguage.googleapis.com")) body.put("reasoning_effort", "low");
        Net.Resp r = Net.send(open("/chat/completions", "POST"), body.toString().getBytes("UTF-8"));
        if (r.code != 200) throw new Exception("AI lỗi " + r.code);
        JSONArray ch = new JSONObject(r.text()).optJSONArray("choices");
        JSONObject m = ch != null && ch.length() > 0 ? ch.getJSONObject(0).optJSONObject("message") : null;
        String c = m == null || m.isNull("content") ? "" : m.optString("content", "");
        c = c.replaceAll("(?s)<think>.*?</think>", "").replaceAll("(?s)^.*</think>", "").trim();
        if (c.isEmpty()) throw new Exception("AI không trả lời");
        return c;
    }

    /** Dịch vụ báo không nhận kiểu dòng chảy. */
    private volatile String noStream = "";

    private String askOnce(String text, ClaudeStream.Sink sink) throws Exception {
        java.text.SimpleDateFormat f = new SimpleDateFormat("EEEE, dd/MM/yyyy HH:mm", new Locale("vi", "VN"));
        String tzId = cfg.s("timeZone").trim();
        f.setTimeZone(java.util.TimeZone.getTimeZone(tzId.isEmpty() ? "Asia/Ho_Chi_Minh" : tzId));
        String now = f.format(new Date());
        JSONArray msgs = new JSONArray();
        msgs.put(new JSONObject().put("role", "system")
                .put("content", cfg.s("systemPrompt") + "\n\nThời gian hiện tại ở Việt Nam: " + now + "."
                        + (cfg.b("webSearch") ? " Bạn có công cụ web_search để tìm thông tin mới trên mạng; tóm tắt kết quả thật ngắn để đọc thành lời." : "")));
        int from = Math.max(0, history.length() - 12);                    // giữ 6 lượt gần nhất
        for (int i = from; i < history.length(); i++) msgs.put(history.get(i));
        JSONObject user = new JSONObject().put("role", "user").put("content", text);
        msgs.put(user);

        String model = model();
        boolean useTools = cfg.b("webSearch") && !noTools.contains(model);
        String content = "";
        for (int round = 0; round < 4; round++) {
            JSONObject body = new JSONObject()
                    .put("model", model)
                    .put("messages", msgs)
                    .put("max_tokens", 4096);
            if (useTools && round < 3) body.put("tools", tools()).put("tool_choice", "auto");
            boolean flow = sink != null && !noStream.equals(base());
            if (flow) body.put("stream", true);
            Net.Resp r = new Net.Resp();
            JSONObject m = chat(base(), key(), body, flow ? sink : null, r, 90000);
            if (flow && r.code == 400 && r.text().toLowerCase(Locale.US).contains("stream")) {
                L.i("Dịch vụ AI không nhận kiểu trả lời dần: đợi cả câu");
                noStream = base();
                round--;
                continue;
            }
            if (useTools && r.code == 400 && r.text().toLowerCase(Locale.US).contains("tool")) {
                L.i("Model " + model + " không dùng được công cụ tìm kiếm: hỏi không tìm");
                noTools.add(model);
                useTools = false;
                continue;
            }
            if (r.code == 404 || (r.code == 400 && r.text().contains("model"))) throw new ModelGone("Model lỗi " + r.code + ": " + r.text());
            if (r.code != 200) throw new Exception("AI lỗi " + r.code + ": " + r.text());
            JSONArray calls = m == null ? null : m.optJSONArray("tool_calls");
            if (calls != null && calls.length() > 0 && useTools) {
                JSONObject asst = new JSONObject().put("role", "assistant").put("tool_calls", calls);
                asst.put("content", m.isNull("content") ? "" : m.optString("content", ""));
                msgs.put(asst);
                if (flow) sink.text("\n");                                // câu nói trước khi tìm ("để mình xem") tách khỏi câu trả lời
                for (int i = 0; i < calls.length(); i++) {
                    JSONObject c = calls.getJSONObject(i);
                    JSONObject fn = c.optJSONObject("function");
                    String q = "";
                    try { q = new JSONObject(fn.optString("arguments", "{}")).optString("query", ""); } catch (Exception ignored) { }
                    if (q.isEmpty()) q = text;
                    L.i("Tìm trên mạng: " + q);
                    String res = WebSearch.asText(WebSearch.searchAny(q, 5));
                    msgs.put(new JSONObject().put("role", "tool").put("tool_call_id", c.optString("id")).put("content", res));
                }
                continue;
            }
            if (m != null && !m.isNull("content")) content = m.optString("content", "");
            break;
        }
        // Một số model (Qwen, DeepSeek R1...) để phần suy nghĩ trong thẻ <think>
        content = content.replaceAll("(?s)<think>.*?</think>", "").replaceAll("(?s)^.*</think>", "").trim();
        if (content.isEmpty()) content = "Mình chưa có câu trả lời.";
        history.put(user);
        history.put(new JSONObject().put("role", "assistant").put("content", content));
        return content;
    }

    /** "địa chỉ|model" đã báo không nhận tham số giảm suy nghĩ. */
    private final java.util.Set<String> noEffort = java.util.Collections.synchronizedSet(new java.util.HashSet<String>());

    /** Gửi một lượt hỏi, dặn model bớt suy nghĩ cho nhanh (`oaEffort`); model không nhận tham số đó thì hỏi lại như thường và nhớ lấy. */
    JSONObject chat(String base, String key, JSONObject body, ClaudeStream.Sink sink, Net.Resp r, int readMs) throws Exception {
        String id = base + "|" + body.optString("model");
        boolean low = !"auto".equals(cfg.s("oaEffort")) && !noEffort.contains(id);
        if (low) body.put("reasoning_effort", "low");
        JSONObject m = send(base, key, body, sink, r, readMs);
        if (!low || (r.code != 400 && r.code != 422) || r.text().toLowerCase(Locale.US).matches("(?s).*\\b(tools?|stream)\\b.*")) return m;
        body.remove("reasoning_effort");
        m = send(base, key, body, sink, r, readMs);
        if (r.code == 200) { noEffort.add(id); L.i("Model " + body.optString("model") + " không chỉnh được mức suy nghĩ"); }
        return m;
    }

    /** Lỗi thì ghi mã và nội dung vào r; được thì trả message. */
    private static JSONObject send(String base, String key, JSONObject body, ClaudeStream.Sink sink, Net.Resp r, int readMs) throws Exception {
        byte[] out = body.toString().getBytes("UTF-8");
        for (int k = 0; ; k++) {
            long t0 = Net.up();
            HttpURLConnection c = open(base, key, "/chat/completions", "POST");
            if (sink != null) {
                c.setRequestProperty("Accept", "text/event-stream");
                c.setRequestProperty("Accept-Encoding", "identity");       // nén lại là chữ bị gom, không tới dần
            }
            try { Net.post(c, out, 15000, readMs); r.code = c.getResponseCode(); }
            catch (java.io.IOException e) {                                 // kết nối giữ sẵn vừa bị máy chủ đóng: nối lại một lần
                if (k > 0 || Net.up() - t0 > 3000) throw e;
                continue;
            }
            if (r.code != 200) { r.body = Net.readAll(c.getErrorStream()); return null; }
            java.io.InputStream in = c.getInputStream();
            try { return OaStream.read(in, sink); } finally { in.close(); }
        }
    }
}
