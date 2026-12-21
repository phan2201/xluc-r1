package vn.r1.troly;

import java.net.HttpURLConnection;
import java.net.URLEncoder;
import java.util.HashMap;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Thời tiết từ Open-Meteo (miễn phí, không cần khóa). Trả lời ngay trên loa, không tốn lượt trợ lý AI.
 * "thời tiết hôm nay", "ngày mai có mưa không", "thời tiết ở Đà Nẵng", "bây giờ bao nhiêu độ".
 */
public final class Weather {
    static String geoApi() { return System.getProperty("r1.geoApi", "https://geocoding-api.open-meteo.com/v1/search"); }
    static String forecastApi() { return System.getProperty("r1.weatherApi", "https://api.open-meteo.com/v1/forecast"); }

    private final Cfg cfg;
    private final Map<String, double[]> geoCache = new HashMap<>();
    private final Map<String, String> nameCache = new HashMap<>();

    public Weather(Cfg cfg) { this.cfg = cfg; }

    /** Mô tả mã thời tiết WMO bằng tiếng Việt. */
    static String describe(int code) {
        switch (code) {
            case 0: return "trời quang";
            case 1: return "trời ít mây";
            case 2: return "trời có mây";
            case 3: return "trời nhiều mây";
            case 45: case 48: return "có sương mù";
            case 51: case 53: case 55: return "có mưa phùn";
            case 56: case 57: return "có mưa phùn lạnh";
            case 61: return "có mưa nhỏ";
            case 63: return "có mưa vừa";
            case 65: return "có mưa to";
            case 66: case 67: return "có mưa lạnh";
            case 71: case 73: case 75: case 77: return "có tuyết";
            case 80: return "có mưa rào nhẹ";
            case 81: return "có mưa rào";
            case 82: return "có mưa rào rất to";
            case 85: case 86: return "có mưa tuyết";
            case 95: return "có dông";
            case 96: case 99: return "có dông kèm mưa đá";
            default: return "";
        }
    }

    static String deg(double t) { return Math.round(t) + " độ"; }

    /** Đọc thành câu. day: 0 = hôm nay (kèm bây giờ), 1 = ngày mai. rain = người hỏi về mưa. */
    static String speak(JSONObject f, String place, int day, boolean rain) throws Exception {
        JSONObject d = f.getJSONObject("daily");
        JSONArray codes = d.getJSONArray("weather_code"), hi = d.getJSONArray("temperature_2m_max"), lo = d.getJSONArray("temperature_2m_min");
        JSONArray pr = d.optJSONArray("precipitation_probability_max");
        int i = Math.min(day, codes.length() - 1);
        int p = pr != null && !pr.isNull(i) ? pr.optInt(i, -1) : -1;
        StringBuilder b = new StringBuilder();
        if (day == 0 && f.has("current")) {
            JSONObject c = f.getJSONObject("current");
            String desc = describe(c.optInt("weather_code", -1));
            b.append(place).append(" bây giờ ").append(desc.isEmpty() ? "" : desc + ", ").append(deg(c.getDouble("temperature_2m")));
            if (c.has("apparent_temperature") && Math.abs(c.getDouble("apparent_temperature") - c.getDouble("temperature_2m")) >= 2)
                b.append(", cảm giác như ").append(deg(c.getDouble("apparent_temperature")));
            if (c.has("relative_humidity_2m")) b.append(", độ ẩm ").append(c.getInt("relative_humidity_2m")).append(" phần trăm");
            b.append(". Hôm nay từ ").append(Math.round(lo.getDouble(i))).append(" đến ").append(deg(hi.getDouble(i)));
        } else {
            String desc = describe(codes.optInt(i, -1));
            b.append(day == 0 ? "Hôm nay ở " : "Ngày mai ở ").append(place).append(desc.isEmpty() ? "" : " " + desc)
                    .append(", từ ").append(Math.round(lo.getDouble(i))).append(" đến ").append(deg(hi.getDouble(i)));
        }
        if (p >= 0) {
            b.append(", khả năng mưa ").append(p).append(" phần trăm");
            if (rain) b.append(p >= 60 ? ". Nhớ mang theo áo mưa nhé" : p <= 20 ? ". Chắc là không mưa đâu" : "");
        }
        return b.append('.').toString();
    }

    private static JSONObject get(String url) throws Exception {
        HttpURLConnection c = Net.open(url, "GET");
        Net.Resp r = Net.send(c, null, 6000, 10000);
        if (r.code != 200) throw new Exception("máy chủ thời tiết trả về " + r.code);
        return new JSONObject(r.text());
    }

    /** Tọa độ và tên của nơi cần xem. */
    private synchronized double[] locate(String place) throws Exception {
        String key = Commands.plain(place);
        double[] ll = geoCache.get(key);
        if (ll != null) return ll;
        JSONObject o = get(geoApi() + "?count=5&language=vi&format=json&name=" + URLEncoder.encode(stripPrefix(place), "UTF-8"));
        JSONArray rs = o.optJSONArray("results");
        if (rs == null || rs.length() == 0) throw new Exception("không tìm thấy nơi tên " + place);
        JSONObject best = rs.getJSONObject(0);
        for (int i = 0; i < rs.length(); i++) {                       // ưu tiên địa danh ở Việt Nam
            if ("VN".equals(rs.getJSONObject(i).optString("country_code"))) { best = rs.getJSONObject(i); break; }
        }
        ll = new double[]{best.getDouble("latitude"), best.getDouble("longitude")};
        geoCache.put(key, ll);
        nameCache.put(key, best.optString("name", place));
        return ll;
    }

    /** "thành phố Hồ Chí Minh" -> "Hồ Chí Minh", "tỉnh Nghệ An" -> "Nghệ An"; "Sài Gòn" -> "Ho Chi Minh City". */
    static String stripPrefix(String place) {
        String p = place.trim().replaceFirst("(?i)^(?:thành phố|tp|tỉnh|thị xã|huyện|quận|thủ đô) ", "");
        String plain = Commands.plain(p);
        if (plain.equals("sai gon") || plain.equals("ho chi minh") || plain.equals("hcm") || plain.equals("tphcm")) return "Ho Chi Minh City";
        if (plain.equals("hue")) return "Huế";
        return p;
    }

    /** Câu trả lời thời tiết. place null/rỗng = nơi trong cài đặt. */
    public String answer(String place, int day, boolean rain) {
        String p = place == null || place.trim().isEmpty() ? cfg.s("weatherCity") : place.trim();
        if (p.isEmpty()) p = "Hà Nội";
        try {
            double[] ll = locate(p);
            String url = forecastApi() + "?latitude=" + ll[0] + "&longitude=" + ll[1]
                    + "&current=temperature_2m,relative_humidity_2m,apparent_temperature,weather_code"
                    + "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max"
                    + "&timezone=" + URLEncoder.encode(cfg.s("timeZone"), "UTF-8") + "&forecast_days=3";
            String name;
            synchronized (this) { name = nameCache.get(Commands.plain(p)); }
            return speak(get(url), name == null ? p : name, day, rain);
        } catch (Exception e) {
            L.e("Thời tiết", e);
            return "Xin lỗi, mình chưa xem được thời tiết " + p + ". " + (String.valueOf(e.getMessage()).startsWith("không tìm thấy")
                    ? "Không tìm thấy nơi này." : "Kiểm tra mạng rồi thử lại sau.");
        }
    }
}
