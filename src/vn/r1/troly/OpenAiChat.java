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
    private static final String SKIP = ".*(whisper|tts|embed|guard|image|audio|live|vision-preview|orpheus|playai|lite-preview|-pro).*";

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
        if (k.isEmpty() && base().contains("api.groq.com")) k = cfg.s("sttKey");   // dùng chung khóa Groq
        return k;
    }

    private HttpURLConnection open(String path, String method) throws Exception {
        HttpURLConnection c = Net.open(base() + path, method);
        c.setRequestProperty("Authorization", "Bearer " + key());
        c.setRequestProperty("Content-Type", "application/json");
        if (base().contains("openrouter.ai")) {
            c.setRequestProperty("X-Title", "R1 Tro Ly");
        }
        return c;
    }

    /** Danh sách model dùng được (OpenRouter: chỉ model miễn phí ":free"). */
    public List<String> listModels() throws Exception {
        if (key().isEmpty()) throw new Exception("Chưa nhập khóa API");
        Net.Resp r = Net.send(open("/models", "GET"), null);
        if (r.code != 200) throw new Exception("Lấy danh sách model lỗi " + r.code + ": " + r.text());
        JSONArray data = new JSONObject(r.text()).optJSONArray("data");
        List<String> out = new ArrayList<>();
        boolean openrouter = base().contains("openrouter.ai");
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

    public synchronized String ask(String text) throws Exception {
        if (key().isEmpty()) throw new Exception("Chưa nhập khóa API cho AI miễn phí");
        if (System.currentTimeMillis() - lastUse > 5 * 60 * 1000) reset();
        lastUse = System.currentTimeMillis();
        try {
            return askOnce(text);
        } catch (ModelGone e) {
            L.i("Model không còn dùng được, chọn lại");
            autoModel = null;
            if (!cfg.s("oaModel").trim().isEmpty()) throw e;
            return askOnce(text);
        }
    }

    private static final class ModelGone extends Exception { ModelGone(String m) { super(m); } }

    private String askOnce(String text) throws Exception {
        String now = new SimpleDateFormat("EEEE, dd/MM/yyyy HH:mm", new Locale("vi", "VN")).format(new Date());
        JSONArray msgs = new JSONArray();
        msgs.put(new JSONObject().put("role", "system")
                .put("content", cfg.s("systemPrompt") + "\n\nThời gian hiện tại ở Việt Nam: " + now + "."));
        int from = Math.max(0, history.length() - 12);                    // giữ 6 lượt gần nhất
        for (int i = from; i < history.length(); i++) msgs.put(history.get(i));
        JSONObject user = new JSONObject().put("role", "user").put("content", text);
        msgs.put(user);

        JSONObject body = new JSONObject()
                .put("model", model())
                .put("messages", msgs)
                .put("max_tokens", 4096);
        if (base().contains("generativelanguage.googleapis.com")) body.put("reasoning_effort", "low");
        Net.Resp r = Net.send(open("/chat/completions", "POST"), body.toString().getBytes("UTF-8"));
        if (r.code == 404 || (r.code == 400 && r.text().contains("model"))) throw new ModelGone("Model lỗi " + r.code + ": " + r.text());
        if (r.code != 200) throw new Exception("AI lỗi " + r.code + ": " + r.text());
        JSONArray choices = new JSONObject(r.text()).optJSONArray("choices");
        String content = "";
        if (choices != null && choices.length() > 0) {
            JSONObject m = choices.getJSONObject(0).optJSONObject("message");
            if (m != null && !m.isNull("content")) content = m.optString("content", "");
        }
        // Một số model (Qwen, DeepSeek R1...) để phần suy nghĩ trong thẻ <think>
        content = content.replaceAll("(?s)<think>.*?</think>", "").replaceAll("(?s)^.*</think>", "").trim();
        if (content.isEmpty()) content = "Mình chưa có câu trả lời.";
        history.put(user);
        history.put(new JSONObject().put("role", "assistant").put("content", content));
        return content;
    }
}
