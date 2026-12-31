package vn.r1.troly;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;

/** Đo xem model nào trả lời nhanh: hỏi thử mỗi model một câu, tính lúc chữ đầu tiên tới loa. So dịch vụ của người dùng với Groq nếu có khóa. */
final class OaSpeed {
    static final String GROQ = "https://api.groq.com/openai/v1";
    static final int EACH = 5;
    /** Loại nhẹ, thường nhanh, xếp theo thứ tự nên thử trước. */
    private static final String[] LIGHT = {"gpt-oss-20b", "haiku", "flash-lite", "flash", "(?:^|[-/.])nano", "(?:^|[-/.])mini(?![a-z])", "instant", "gpt-oss-120b", "sonnet", "llama", "qwen", "deepseek"};
    private final Cfg cfg;
    private final OpenAiChat oa;
    private final List<JSONObject> rows = new ArrayList<>();
    private boolean working = false;
    private String step = "";

    OaSpeed(Cfg cfg, OpenAiChat oa) { this.cfg = cfg; this.oa = oa; }

    /** Chọn vài model đáng thử: model đang dùng, rồi mỗi loại nhẹ một model (tên xếp sau cùng thường là đời mới). */
    static List<String> pick(List<String> all, String now, int max) {
        Set<String> out = new LinkedHashSet<>();
        if (!now.isEmpty()) out.add(now);
        List<String> l = new ArrayList<>(all);
        Collections.sort(l);
        Collections.reverse(l);
        for (String p : LIGHT) {
            java.util.regex.Pattern re = java.util.regex.Pattern.compile(p);
            for (String id : l) {
                String low = id.toLowerCase(Locale.US);
                if (out.size() < max && re.matcher(low).find() && !low.matches(OpenAiChat.SKIP) && !out.contains(id)) { out.add(id); break; }
            }
        }
        for (String id : l) if (out.size() < Math.min(max, 3) && !id.toLowerCase(Locale.US).matches(OpenAiChat.SKIP)) out.add(id);
        return new ArrayList<>(out);
    }

    static String name(String base) {
        if (base.contains("api.groq.com")) return "Groq, miễn phí";
        try { return new java.net.URL(base).getHost(); } catch (Exception e) { return base; }
    }

    synchronized void start() throws Exception {
        if (working) return;
        if (oa.key().isEmpty()) throw new Exception("Chưa nhập khóa API");
        working = true;
        rows.clear();
        step = "Đang lấy danh sách model…";
        new Thread(new Runnable() { @Override public void run() {
            try { measure(); } catch (Throwable e) { say("Không đo được: " + e.getMessage()); L.i("Đo tốc độ model: " + e); }
            finally { synchronized (OaSpeed.this) { working = false; } }
        } }, "oa-speed").start();
    }

    private synchronized void say(String s) { step = s; }

    private void measure() throws Exception {
        String base = oa.base(), key = oa.key(), alt = cfg.s("oaAlt");
        List<String[]> jobs = new ArrayList<>();
        boolean groq = base.contains("api.groq.com");
        add(jobs, base, key, cfg.s("oaModel").trim());
        if (groq && !alt.isEmpty() && !cfg.s("oaKey").isEmpty() && !cfg.s("oaKey").startsWith("gsk_")) add(jobs, alt, cfg.s("oaKey"), "");
        if (!groq && cfg.s("sttKey").startsWith("gsk_")) add(jobs, GROQ, cfg.s("sttKey"), "");
        if (jobs.isEmpty()) throw new Exception("không lấy được danh sách model, kiểm tra địa chỉ và khóa API");
        int n = 0;
        for (String[] j : jobs) {
            say("Đang đo " + ++n + "/" + jobs.size() + ": " + j[2]);
            JSONObject r = one(j[0], j[1], j[2]);
            synchronized (this) {
                rows.add(r);
                Collections.sort(rows, new java.util.Comparator<JSONObject>() { @Override public int compare(JSONObject a, JSONObject b) {
                    return Long.valueOf(a.optLong("first", 1L << 40)).compareTo(b.optLong("first", 1L << 40)); } });
            }
        }
        synchronized (this) {
            JSONObject top = rows.get(0);
            step = top.has("error") ? "Đo xong, chưa model nào trả lời được." : "Đo xong. Nhanh nhất: " + top.optString("model") + ". Bấm Dùng để đổi sang model đó.";
            StringBuilder b = new StringBuilder("Đo tốc độ model:");
            for (JSONObject r : rows) b.append(" ").append(r.optString("model")).append(r.has("error") ? " (" + r.optString("error") + ")" : " " + r.optLong("first") + "ms/" + r.optLong("total") + "ms").append(";");
            L.i(b.toString());
        }
    }

    private void add(List<String[]> jobs, String base, String key, String now) {
        List<String> all;
        try { all = OpenAiChat.listModels(base, key); }
        catch (Exception e) { L.i("Danh sách model của " + name(base) + ": " + e.getMessage()); all = new ArrayList<>(); }
        for (String m : pick(all, now, EACH)) jobs.add(new String[]{base, key, m});
    }

    private JSONObject one(String base, String key, String model) throws Exception {
        JSONObject r = new JSONObject().put("base", base).put("name", name(base)).put("model", model);
        final long[] first = {0};
        final long t0 = Net.up();
        try {
            JSONObject body = new JSONObject().put("model", model).put("max_tokens", 1024).put("stream", true).put("messages", new JSONArray()
                    .put(new JSONObject().put("role", "system").put("content", cfg.s("systemPrompt")))
                    .put(new JSONObject().put("role", "user").put("content", "Vì sao bầu trời có màu xanh? Trả lời một câu.")));
            Net.Resp x = new Net.Resp();
            oa.chat(base, key, body, new ClaudeStream.Sink() { @Override public void text(String d) { if (first[0] == 0 && !d.trim().isEmpty()) first[0] = Net.up(); } }, x, 25000);
            if (x.code != 200) return r.put("error", x.code == 429 ? "hết lượt hoặc quá tải" : x.code == 401 || x.code == 403 ? "khóa không dùng được model này" : "lỗi " + x.code);
            if (first[0] == 0) return r.put("error", "không trả lời chữ nào");
            return r.put("first", first[0] - t0).put("total", Net.up() - t0);
        } catch (java.net.SocketTimeoutException e) { return r.put("error", "quá 25 giây chưa trả lời");
        } catch (Exception e) { return r.put("error", "không trả lời được"); }
    }

    /** Chỉ nhận model vừa đo xong. */
    void use(String base, String model) throws Exception {
        boolean ok = false;
        synchronized (this) { for (JSONObject r : rows) if (r.optString("base").equals(base) && r.optString("model").equals(model)) ok = true; }
        if (!ok) throw new Exception("Hãy đo lại rồi chọn");
        JSONObject c = new JSONObject().put("oaModel", model);
        if (!base.equals(oa.base())) {
            if (!oa.base().contains("api.groq.com")) c.put("oaAlt", oa.base());
            c.put("oaUrl", base);
        }
        cfg.update(c);
        oa.reset();
        L.i("Chuyển sang model " + model + " (" + name(base) + ")");
    }

    synchronized JSONObject json() throws Exception {
        return new JSONObject().put("ok", true).put("working", working).put("step", step).put("base", oa.base()).put("rows", new JSONArray(new ArrayList<>(rows)));
    }
}
