package vn.r1.troly;

import java.net.HttpURLConnection;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * NhacCuaTui qua API nội bộ graph.nhaccuatui.com (không chính thức, có thể đổi bất cứ lúc nào;
 * có vẻ chỉ trả lời cho mạng Việt Nam). Cấu trúc API tham khảo từ R1BOX. Chỉ phát bài miễn phí (không VIP).
 */
public final class NctSource {
    static final String API = System.getProperty("r1.nctApi", "https://graph.nhaccuatui.com/api/v1");

    public static boolean isNct(String s) { return s.toLowerCase(Locale.US).matches("https?://([a-z0-9-]+\\.)*nhaccuatui\\.com/.*"); }

    /** Mã bài/danh sách trong link: .../bai-hat/ten-bai.AbCdEf123.html -> AbCdEf123. */
    static String keyOf(String url) {
        Matcher m = Pattern.compile("\\.([A-Za-z0-9_-]{6,20})\\.html").matcher(url);
        return m.find() ? m.group(1) : null;
    }

    static boolean isList(String url) { return url.toLowerCase(Locale.US).matches(".*/(playlist|album)/.*"); }

    private static okhttp3.OkHttpClient http;

    private static synchronized okhttp3.OkHttpClient http() {
        if (http == null) {
            Tls.install();
            okhttp3.OkHttpClient.Builder b = new okhttp3.OkHttpClient.Builder()
                    .connectTimeout(6, java.util.concurrent.TimeUnit.SECONDS).readTimeout(12, java.util.concurrent.TimeUnit.SECONDS)
                    .retryOnConnectionFailure(true);
            if (Tls.socketFactory != null) b.sslSocketFactory(Tls.socketFactory, Tls.trustManager);
            http = b.build();
        }
        return http;
    }

    /**
     * Gọi API bằng OkHttp (TLS Conscrypt), như R1BOX. HttpURLConnection của Android 5.1 hay báo EOFException khi
     * máy chủ đã đóng kết nối cũ mà máy vẫn dùng lại; thử lại một lần với kết nối mới.
     */
    private static JSONObject get(String path) throws Exception {
        okhttp3.Request rq = new okhttp3.Request.Builder().url(API + path)
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 5.1.1) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36")
                .header("Accept", "application/json, text/plain, */*").build();
        String t = null;
        java.io.IOException last = null;
        for (int i = 0; i < 2 && t == null; i++) {
            try (okhttp3.Response r = http().newCall(rq).execute()) {
                t = r.body() != null ? r.body().string().trim() : "";
                if (!t.startsWith("{")) throw new Exception("NhacCuaTui trả về " + r.code());
            } catch (java.io.IOException e) {
                last = e;
                http().connectionPool().evictAll();
            }
        }
        if (t == null) throw new Exception("Không kết nối được NhacCuaTui (" + last.getClass().getSimpleName() + ")");
        JSONObject o = new JSONObject(t);
        if (o.optInt("code", -1) != 0) throw new Exception("NhacCuaTui: " + o.optString("msg", "lỗi " + o.optInt("code")));
        JSONObject d = o.optJSONObject("data");
        if (d == null) throw new Exception("NhacCuaTui không trả dữ liệu");
        return d;
    }

    private static Music.Item item(JSONObject s) {
        String key = s.optString("key", "");
        if (key.isEmpty() || s.optInt("statusPlay", 1) == 0) return null;
        String artist = s.optString("artistName", "");
        String thumb = s.optString("thumbnail", s.optString("image", s.optString("avatar", "")));
        if (!thumb.startsWith("http")) thumb = "";
        return new Music.Item(s.optString("name", key), "nct:" + key, null).meta(artist, thumb, s.optInt("duration", 0));
    }

    public List<Music.Item> search(String q) throws Exception {
        JSONArray a = get("/search/song?keyword=" + URLEncoder.encode(q, "UTF-8") + "&pageindex=1&pagesize=20").optJSONArray("songs");
        List<Music.Item> out = new ArrayList<>();
        for (int i = 0; a != null && i < a.length(); i++) { Music.Item it = item(a.getJSONObject(i)); if (it != null) out.add(it); }
        if (out.isEmpty()) throw new Exception("NhacCuaTui không tìm thấy bài nào");
        return out;
    }

    public List<Music.Item> playlist(String key) throws Exception {
        JSONArray a = get("/playlist/detail/" + URLEncoder.encode(key, "UTF-8")).optJSONArray("listSong");
        List<Music.Item> out = new ArrayList<>();
        for (int i = 0; a != null && i < a.length(); i++) { Music.Item it = item(a.getJSONObject(i)); if (it != null) out.add(it); }
        if (out.isEmpty()) throw new Exception("Danh sách NhacCuaTui trống");
        return out;
    }

    /** Link mp3 miễn phí của bài (ưu tiên 128 kbps). */
    public String stream(String key) throws Exception {
        JSONArray a = get("/song/detail/" + URLEncoder.encode(key, "UTF-8")).optJSONArray("streamURL");
        String best = null;
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject s = a.getJSONObject(i);
            if (s.optBoolean("onlyVIP", true) || s.optInt("status", 0) != 1) continue;
            String u = s.optString("stream", "");
            if (u.isEmpty()) continue;
            if (best == null || "128".equals(s.optString("type"))) best = u;
        }
        if (best == null) throw new Exception("Bài này chỉ dành cho tài khoản VIP của NhacCuaTui");
        return best;
    }
}
