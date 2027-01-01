package vn.r1.troly;

import java.io.ByteArrayOutputStream;
import java.net.HttpURLConnection;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.json.JSONArray;
import org.json.JSONObject;

/** Chuyển giọng nói thành chữ: Groq (hay dịch vụ kiểu Whisper khác), Cloudflare Workers AI, Gemini. Nơi này hết lượt hoặc lỗi thì sang nơi kia. */
public final class Stt {
    private final Cfg cfg;
    public Stt(Cfg cfg) { this.cfg = cfg; }

    /** Hết lượt của dịch vụ nhận dạng; ms = còn bao lâu. */
    static final class Quota extends Exception {
        final long ms;
        Quota(long ms) { super("dịch vụ nhận dạng giọng nói hết lượt, " + left(ms) + " nữa mới có thêm"); this.ms = ms; }
        static String left(long ms) { long m = Math.max(1, (ms + 59999) / 60000); return m < 90 ? "khoảng " + m + " phút" : "khoảng " + (m + 30) / 60 + " tiếng"; }
    }
    /** Một nơi nhận dạng: dịch vụ (groq | cf | gem) + model. */
    static final class Route {
        final String svc, model;
        Route(String svc, String model) { this.svc = svc; this.model = model; }
        String id() { return svc + "|" + model; }
        String label() { return svc.equals("cf") ? "Cloudflare" : svc.equals("gem") ? "Gemini" : "Groq"; }
    }
    private static final String CF_MODEL = "@cf/openai/whisper-large-v3-turbo";
    private final Map<String, Long> out = new ConcurrentHashMap<>();      // nơi hết lượt -> Net.up() lúc dùng lại được
    private final Map<String, Long> bad = new ConcurrentHashMap<>();      // nơi vừa lỗi: để sau cùng, khỏi lần nào cũng đợi nó lỗi
    private volatile long dayOut = 0;                                     // tới lúc này thì đừng phí lượt cho việc canh từ đánh thức

    /** Groq tính lượt riêng cho từng model: model này hết thì thử model kia. */
    static String[] models(String url, String m) {
        if (!url.contains(System.getProperty("r1.groq", "api.groq.com"))) return new String[]{m};
        return m.equals("whisper-large-v3-turbo") ? new String[]{m, "whisper-large-v3"} : m.equals("whisper-large-v3") ? new String[]{m, "whisper-large-v3-turbo"} : new String[]{m};
    }
    /** Các nơi dùng được (đã có khóa): nơi người dùng chọn đứng đầu, còn lại để dự phòng. */
    List<Route> routes() {
        List<Route> l = new ArrayList<>();
        String first = cfg.s("sttUse");
        for (String v : new String[]{first, "groq", "cf", "gem"}) {
            boolean had = false;
            for (Route r : l) had |= r.svc.equals(v);
            if (had) continue;
            if (v.equals("groq") && !cfg.s("sttKey").isEmpty()) for (String m : models(cfg.s("sttUrl"), cfg.s("sttModel"))) l.add(new Route(v, m));
            if (v.equals("cf") && !cfg.s("cfToken").trim().isEmpty() && !account(cfg.s("cfAccount")).isEmpty()) l.add(new Route(v, CF_MODEL));
            if (v.equals("gem") && !cfg.s("gemKey").trim().isEmpty()) for (String m : GEM) l.add(new Route(v, m));
        }
        return l;
    }
    static final String[] GEM = {"gemini-transcribe-1", "gemini-3.5-transcribe"};
    boolean any() { return !routes().isEmpty(); }
    /** Mã tài khoản Cloudflare: 32 chữ số hex; người dùng hay dán cả địa chỉ trang. */
    static String account(String t) { java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?i)(?<![0-9a-f])[0-9a-f]{32}(?![0-9a-f])").matcher(t); return m.find() ? m.group().toLowerCase(java.util.Locale.US) : ""; }

    /** "Please try again in 14m24s" / "retry in 34.07s" / "retryDelay": "34s" / "500ms" -> mili-giây; không thấy thì 60 giây. */
    static long retry(String body) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?:try again in |retry in |\"retryDelay\"\\s*:\\s*\")((?:[\\d.]+(?:ms|h|m|s))+)").matcher(body);
        if (!m.find()) return 60000;
        double t = 0;
        java.util.regex.Matcher k = java.util.regex.Pattern.compile("([\\d.]+)(ms|h|m|s)").matcher(m.group(1));
        try { while (k.find()) t += Double.parseDouble(k.group(1)) * (k.group(2).equals("h") ? 3600000 : k.group(2).equals("m") ? 60000 : k.group(2).equals("s") ? 1000 : 1); }
        catch (NumberFormatException e) { return 60000; }
        return Math.max(1000, Math.min(86400000L, (long) t));
    }
    /** Hết lượt trong ngày (Groq "per day", Gemini "PerDay", Cloudflare mã 3036, có lúc 4006), không phải chỉ gọi dồn quá nhanh. */
    static boolean daily(String body) { return body.contains("per day") || body.contains("PerDay") || body.matches("(?s).*\"code\"\\s*:\\s*(?:3036|4006)\\b.*") || body.contains("daily free allocation"); }

    /** Đã hết lượt trong ngày: việc canh "loa ơi" nên để loa tự làm, dành lượt ít ỏi cho câu hỏi. */
    boolean tired() { fresh(); return Net.up() < dayOut; }
    private String used = "";
    /** Đổi khóa hay dịch vụ thì tính lại từ đầu. */
    private synchronized void fresh() {
        String k = cfg.s("sttUse") + " " + cfg.s("sttUrl") + " " + cfg.s("sttKey") + " " + cfg.s("cfAccount") + " " + cfg.s("cfToken") + " " + cfg.s("gemKey");
        if (!k.equals(used)) { used = k; dayOut = 0; out.clear(); bad.clear(); }
    }

    public String transcribe(byte[] wav) throws Exception {
        fresh();
        List<Route> all = routes();
        if (all.isEmpty()) throw new Exception("Chưa nhập khóa của dịch vụ nhận dạng giọng nói");
        List<Route> order = new ArrayList<>();
        for (Route r : all) if (!after(bad, r)) order.add(r);
        for (Route r : all) if (after(bad, r)) order.add(r);                       // nơi vừa lỗi: thử sau cùng
        long wait = Long.MAX_VALUE;
        Exception first = null;
        for (Route r : order) {
            if (after(out, r)) { wait = Math.min(wait, out.get(r.id()) - Net.up()); continue; }
            try {
                String t = ask(r, wav, all.size() > 1);
                bad.remove(r.id());
                return t;
            } catch (Quota q) { wait = Math.min(wait, q.ms); }
            catch (Exception e) {
                if (first == null) first = e;
                bad.put(r.id(), Net.up() + 120000);
                if (all.size() > 1) L.i("Nhận dạng giọng nói: " + r.label() + " lỗi, thử nơi khác: " + e.getMessage());
            }
        }
        if (first != null) throw first;
        throw new Quota(wait);
    }
    private static boolean after(Map<String, Long> m, Route r) { Long u = m.get(r.id()); return u != null && u > Net.up(); }
    private static String b64(byte[] b) throws Exception { return new String(Tuya.android64(b), "US-ASCII"); }

    /** Hỏi một nơi. Hết lượt thì ném Quota và nhớ lại. */
    private String ask(Route r, byte[] wav, boolean others) throws Exception {
        Net.Resp a = null;
        for (int k = 0; a == null; k++) {
            long t0 = Net.up();
            try { a = r.svc.equals("cf") ? cloudflare(wav, others) : r.svc.equals("gem") ? gemini(wav, r.model, others) : whisper(wav, r.model, others); }
            catch (java.io.IOException e) { if (k > 0 || Net.up() - t0 > 3000) throw e; }     // kết nối giữ sẵn vừa bị đóng: nối lại một lần
        }
        String b = a.text();
        if (a.code == 200) { out.remove(r.id()); return text(r.svc, new JSONObject(b)); }
        if (a.code != 429) throw new Exception(why(r, a.code, b));
        boolean day = daily(b);
        long w = retry(b);
        if (day && !r.svc.equals("groq")) w = Math.max(w, 3600000);                // hai nơi này không nói đúng lúc có lại: mỗi tiếng thử một lần
        out.put(r.id(), Net.up() + w);
        if (day) dayOut = Net.up() + 6 * 3600000L;
        L.i("Nhận dạng giọng nói: " + r.label() + " (" + r.model + ") hết lượt" + (day ? " trong ngày" : "") + ", " + Quota.left(w) + " nữa mới có thêm");
        throw new Quota(w);
    }

    static String why(Route r, int code, String body) {
        String m = "";
        try {
            String t = body.trim();
            JSONObject o = t.startsWith("[") ? new JSONArray(t).getJSONObject(0) : new JSONObject(t);
            JSONArray es = o.optJSONArray("errors");
            m = es != null && es.length() > 0 ? es.getJSONObject(0).optString("message") : o.optJSONObject("error") != null ? o.getJSONObject("error").optString("message") : "";
        } catch (Exception ignored) { }
        if (m.isEmpty()) m = body.length() > 200 ? body.substring(0, 200) : body;
        String hint = code == 401 || code == 403 || m.toLowerCase(java.util.Locale.US).contains("api key") ? " (khóa sai hoặc chưa được cấp quyền)" : code == 404 && r.svc.equals("cf") ? " (kiểm tra mã tài khoản)" : "";
        return "STT lỗi " + code + hint + ": " + m;
    }

    /** Lấy chữ từ câu trả lời của từng nơi. */
    static String text(String svc, JSONObject o) {
        if (svc.equals("cf")) { JSONObject r = o.optJSONObject("result"); return (r == null ? o : r).optString("text", "").trim(); }
        if (!svc.equals("gem")) return o.optString("text", "").trim();
        StringBuilder b = new StringBuilder();
        JSONArray steps = o.optJSONArray("steps");
        for (int i = 0; steps != null && i < steps.length(); i++) {
            JSONObject s = steps.optJSONObject(i);
            if (s == null || !s.optString("type").equals("model_output")) continue;
            JSONArray c = s.optJSONArray("content");
            for (int k = 0; c != null && k < c.length(); k++) if (c.optJSONObject(k) != null && c.optJSONObject(k).optString("type").equals("text")) b.append(c.optJSONObject(k).optString("text"));
        }
        return b.toString().replaceAll("\\s+", " ").trim();
    }

    private Net.Resp whisper(byte[] wav, String model, boolean others) throws Exception {
        String boundary = "----r1troly" + System.currentTimeMillis();
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        field(bo, boundary, "model", model);
        field(bo, boundary, "language", "vi");
        field(bo, boundary, "response_format", "json");
        bo.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"audio.wav\"\r\n"
                + "Content-Type: audio/wav\r\n\r\n").getBytes("UTF-8"));
        bo.write(wav);
        bo.write(("\r\n--" + boundary + "--\r\n").getBytes("UTF-8"));
        HttpURLConnection c = Net.open(cfg.s("sttUrl"), "POST");
        c.setRequestProperty("Authorization", "Bearer " + cfg.s("sttKey"));
        c.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);
        return Net.send(c, bo.toByteArray(), others ? 8000 : 15000, others ? 12000 : 90000);
    }

    private static String cfUrl() { return System.getProperty("r1.cf", "https://api.cloudflare.com/client/v4"); }
    private static String gemUrl() { return System.getProperty("r1.gem", "https://generativelanguage.googleapis.com/v1beta"); }

    private Net.Resp cloudflare(byte[] wav, boolean others) throws Exception {
        HttpURLConnection c = Net.open(cfUrl() + "/accounts/" + account(cfg.s("cfAccount")) + "/ai/run/" + CF_MODEL, "POST");
        c.setRequestProperty("Authorization", "Bearer " + cfg.s("cfToken").trim());
        c.setRequestProperty("Content-Type", "application/json");
        return Net.send(c, new JSONObject().put("audio", b64(wav)).put("task", "transcribe").put("language", "vi").toString().getBytes("UTF-8"), others ? 8000 : 15000, others ? 12000 : 60000);
    }

    /** Từ hay gặp khi ra lệnh cho loa mà bộ nghe dễ nhầm: Gemini nhận danh sách này làm gợi ý. */
    private static final String[] WORDS = {"Bluetooth", "VOV", "VOV Giao thông", "VOH", "YouTube", "bolero", "lo-fi", "Sơn Tùng M-TP", "Jack", "MONO", "Đen Vâu", "Hoàng Dũng", "Hoàng Thùy Linh", "Như Quỳnh", "Khánh Ly", "Trịnh Công Sơn"};

    private Net.Resp gemini(byte[] wav, String model, boolean others) throws Exception {
        HttpURLConnection c = Net.open(gemUrl() + "/interactions", "POST");
        c.setRequestProperty("x-goog-api-key", cfg.s("gemKey").trim());
        c.setRequestProperty("Content-Type", "application/json");
        JSONObject tc = new JSONObject().put("language_codes", new JSONArray().put("vi-VN")).put("custom_vocabulary", new JSONArray(java.util.Arrays.asList(WORDS)));
        JSONObject q = new JSONObject().put("model", model).put("store", false)
            .put("input", new JSONArray().put(new JSONObject().put("type", "audio").put("mime_type", "audio/wav").put("data", b64(wav))))
            .put("generation_config", new JSONObject().put("transcription_config", tc));
        return Net.send(c, q.toString().getBytes("UTF-8"), others ? 8000 : 15000, others ? 12000 : 60000);
    }

    /** Địa chỉ để nối sẵn trong lúc người dùng đang nói. */
    String host() {
        fresh();
        for (Route r : routes()) { Long u = out.get(r.id()); if (u == null || u < Net.up()) return r.svc.equals("cf") ? cfUrl() : r.svc.equals("gem") ? gemUrl() : cfg.s("sttUrl"); }
        return "";
    }

    /** Cho mọi nơi đã có khóa cùng nghe một câu để người dùng so: mỗi dịch vụ một dòng {svc, name, text | error, ms}. */
    JSONArray compare(final byte[] wav) throws Exception {
        fresh();
        final List<JSONObject> rows = new ArrayList<>();
        List<Thread> ts = new ArrayList<>();
        String seen = "";
        for (final Route r : routes()) {
            if (seen.contains(r.svc + " ")) continue;
            seen += r.svc + " ";
            final JSONObject row = new JSONObject().put("svc", r.svc).put("name", r.label());
            rows.add(row);
            Thread t = new Thread(new Runnable() { @Override public void run() {
                long t0 = Net.up();
                String k = "text", v;
                try { v = ask(r, wav, true); if (madeUp(v)) v = ""; } catch (Exception e) { k = "error"; v = String.valueOf(e.getMessage()); }
                synchronized (rows) { try { row.put(k, v).put("ms", Net.up() - t0); } catch (Exception ignored) { } }
            } }, "stt-so");
            t.start();
            ts.add(t);
        }
        long end = Net.up() + 25000;
        for (Thread t : ts) t.join(Math.max(1, end - Net.up()));
        JSONArray a = new JSONArray();
        synchronized (rows) { for (JSONObject o : rows) a.put(new JSONObject((o.has("ms") ? o : o.put("error", "đợi quá lâu")).toString())); }
        return a;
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
