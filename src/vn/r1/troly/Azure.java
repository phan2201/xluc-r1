package vn.r1.troly;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.net.HttpURLConnection;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import org.json.JSONObject;

/**
 * Giọng đọc của Microsoft Azure Speech (Hoài My, Nam Minh) bằng key của người dùng. Gói Free (F0): 500.000 ký tự / tháng, hết thì ngừng chứ không
 * tính tiền. Lỗi hay hết lượt thì `get` báo lỗi để loa đọc bằng giọng Google, và nghỉ một lúc rồi mới thử lại (khỏi chờ ở từng câu).
 */
final class Azure implements Speaker.Source {
    static final int FREE = 500000;
    private static final String TEST = System.getProperty("r1.azure");            // máy chủ giả khi kiểm thử
    private final Cfg cfg;
    private final File usage;
    volatile String error = "";                                                  // lỗi gần nhất, "" = đang chạy tốt
    private volatile long offUntil = 0;
    private volatile String offFor = "";
    private int fails = 0;

    Azure(Cfg cfg, File dir) { this.cfg = cfg; usage = new File(dir, "azure-dung.json"); }

    static final class Bad extends Exception {
        final int code;
        Bad(int code, String m) { super(m); this.code = code; }
    }

    boolean chosen() { return "azure".equals(cfg.s("ttsMode")); }

    /** Đang chọn giọng này, có key và không trong lúc nghỉ vì lỗi. */
    @Override public boolean on() { return chosen() && !cfg.s("azKey").trim().isEmpty() && !(offFor.equals(who()) && Net.up() < offUntil); }

    private String who() { return cfg.s("azKey").trim() + "|" + region(cfg.s("azRegion")) + "|" + voice(); }

    private String voice() { String v = cfg.s("azVoice").trim(); return v.matches("vi-VN-[A-Za-z]+Neural") ? v : "vi-VN-HoaiMyNeural"; }

    /** Khu vực người dùng nhập: “southeastasia”, “Southeast Asia” hay cả địa chỉ Endpoint chép từ Azure. Lạ thì trả rỗng. */
    static String region(String s) {
        String t = s.trim().toLowerCase(Locale.US);
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?:https?://)?([a-z0-9]+)\\.(?:api\\.cognitive|tts\\.speech|stt\\.speech)\\.microsoft\\.com.*").matcher(t);
        if (m.matches()) return m.group(1);
        t = t.replaceAll("[\\s\\-_()]+", "");
        return t.isEmpty() ? "southeastasia" : t.matches("[a-z0-9]{4,30}") ? t : "";
    }

    String base() { return TEST != null ? TEST : "https://" + region(cfg.s("azRegion")) + ".tts.speech.microsoft.com"; }

    /** Đổi giọng / tốc độ / cao độ thì phải tải lại, không lấy file cũ trong kho. */
    @Override public String tag() { return "az|" + voice() + "|" + step(cfg.s("azRate")) + "|" + step(cfg.s("azPitch")) + "|"; }

    private static int step(String s) { try { return Math.max(-50, Math.min(50, Integer.parseInt(s.trim()))); } catch (Exception e) { return 0; } }

    static String ssml(String text, String voice, int rate, int pitch) {
        StringBuilder b = new StringBuilder("<speak version='1.0' xmlns='http://www.w3.org/2001/10/synthesis' xml:lang='vi-VN'><voice name='").append(voice).append("'>");
        boolean p = rate != 0 || pitch != 0;                                     // thẻ prosody có thể bị tính vào số ký tự: chỉ gửi khi cần
        if (p) b.append("<prosody").append(rate != 0 ? String.format(Locale.US, " rate='%+d%%'", rate) : "")
                .append(pitch != 0 ? String.format(Locale.US, " pitch='%+d%%'", pitch) : "").append('>');
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '&') b.append("&amp;"); else if (c == '<') b.append("&lt;"); else if (c == '>') b.append("&gt;");
            else b.append(c < 32 ? ' ' : c);
        }
        return b.append(p ? "</prosody>" : "").append("</voice></speak>").toString();
    }

    static String explain(int code) {
        switch (code) {
            case 401: case 403: return "Key không đúng hoặc chọn sai khu vực (khu vực phải đúng như ghi cạnh key trên Azure)";
            case 429: return "Azure báo quá nhiều lượt: hỏi dồn dập, hoặc đã hết lượt miễn phí tháng này";
            case 400: return "Azure không nhận giọng hoặc khu vực này";
            case 404: return "Khu vực này không có dịch vụ giọng đọc";
            default: return "Azure lỗi " + code;
        }
    }

    /** Tải giọng đọc (MP3). Lỗi thì ném ra, loa dùng giọng Google. */
    @Override public byte[] get(String text) throws Exception {
        try {
            byte[] b;
            try { b = ask(text); }
            catch (Bad e) {
                if (e.code != 429 && e.code < 500) throw e;
                Thread.sleep(1500);                                              // gói Free giới hạn số lượt mỗi phút: đợi một nhịp rồi hỏi lại
                b = ask(text);
            }
            synchronized (this) { fails = 0; }
            error = "";
            return b;
        } catch (InterruptedException e) { throw e;
        } catch (Exception e) {
            int code = e instanceof Bad ? ((Bad) e).code : 0;
            boolean key = code == 401 || code == 403 || code == 400 || code == 404;
            synchronized (this) {
                fails++;
                if (key || fails >= 2) {
                    offFor = who();
                    offUntil = Net.up() + (key ? 30 : code == 429 ? 10 : 1) * 60000L;
                }
            }
            error = code > 0 ? e.getMessage() : "Không nối được tới Azure (mất mạng hoặc sai khu vực)";
            L.i("Giọng Azure lỗi, tạm dùng giọng Google: " + error + (code > 0 ? "" : " — " + e));
            throw e;
        }
    }

    private byte[] ask(String text) throws Exception {
        if (region(cfg.s("azRegion")).isEmpty()) throw new Bad(404, "Khu vực viết chưa đúng, ví dụ: southeastasia");
        HttpURLConnection c = Net.open(base() + "/cognitiveservices/v1", "POST");
        c.setRequestProperty("Ocp-Apim-Subscription-Key", cfg.s("azKey").trim());
        c.setRequestProperty("Content-Type", "application/ssml+xml; charset=utf-8");
        c.setRequestProperty("X-Microsoft-OutputFormat", "audio-24khz-48kbitrate-mono-mp3");
        c.setRequestProperty("User-Agent", "tts-client");
        Net.Resp r = Net.send(c, ssml(text, voice(), step(cfg.s("azRate")), step(cfg.s("azPitch"))).getBytes("UTF-8"), 5000, 12000);
        if (r.code != 200) throw new Bad(r.code, explain(r.code));
        if (r.body.length < 100) throw new Bad(502, "Azure trả về file rỗng");
        count(text.length());
        return r.body;
    }

    /** Nút Nghe thử: hỏi thẳng Azure, bỏ qua lúc nghỉ. */
    void retry() { synchronized (this) { fails = 0; offUntil = 0; } error = ""; }

    // ---- đếm số ký tự đã đọc trong tháng (loa tự đếm, để biết còn bao nhiêu)
    private static String month() { return new SimpleDateFormat("yyyy-MM", Locale.US).format(new Date()); }

    synchronized int used() {
        try (FileInputStream in = new FileInputStream(usage)) {
            JSONObject o = new JSONObject(new String(Net.readAll(in), "UTF-8"));
            return month().equals(o.optString("month")) ? o.optInt("chars") : 0;
        } catch (Exception e) { return 0; }
    }

    private synchronized void count(int n) {
        try {
            byte[] b = new JSONObject().put("month", month()).put("chars", used() + n).toString().getBytes("UTF-8");
            try (FileOutputStream o = new FileOutputStream(usage)) { o.write(b); }
        } catch (Exception e) { L.i("Không ghi được số ký tự đã đọc: " + e.getMessage()); }
    }

    JSONObject json() throws Exception {
        return new JSONObject().put("ok", true).put("key", !cfg.s("azKey").trim().isEmpty()).put("used", used()).put("free", FREE).put("err", error)
                .put("region", region(cfg.s("azRegion")));
    }
}
