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
 * Các tỉnh thành có sẵn tọa độ trong máy (đủ 63 tên cũ, kèm tên mới sau sáp nhập); huyện, xã thì hỏi Open-Meteo rồi nhớ tọa độ đã chọn.
 */
public final class Weather {
    /** Tên | vĩ độ | kinh độ của thành phố chính | từ 7/2025 thuộc tỉnh nào (trống = giữ tên). */
    static final String[] PLACES = {
        "An Giang|10.386|105.435|", "Bà Rịa - Vũng Tàu|10.346|107.084|TP. Hồ Chí Minh", "Bạc Liêu|9.294|105.728|Cà Mau", "Bắc Giang|21.273|106.195|Bắc Ninh",
        "Bắc Kạn|22.147|105.835|Thái Nguyên", "Bắc Ninh|21.186|106.076|", "Bến Tre|10.241|106.376|Vĩnh Long", "Bình Dương|10.98|106.652|TP. Hồ Chí Minh",
        "Bình Định|13.776|109.224|Gia Lai", "Bình Phước|11.535|106.883|Đồng Nai", "Bình Thuận|10.929|108.102|Lâm Đồng", "Cà Mau|9.177|105.152|",
        "Cao Bằng|22.666|106.258|", "Cần Thơ|10.037|105.788|", "Đà Nẵng|16.068|108.221|", "Đắk Lắk|12.667|108.038|",
        "Đắk Nông|12.004|107.691|Lâm Đồng", "Điện Biên|21.386|103.023|", "Đồng Nai|10.945|106.824|", "Đồng Tháp|10.46|105.633|",
        "Gia Lai|13.983|108.0|", "Hà Giang|22.823|104.984|Tuyên Quang", "Hà Nam|20.545|105.912|Ninh Bình", "Hà Nội|21.024|105.841|",
        "Hà Tĩnh|18.343|105.906|", "Hải Dương|20.941|106.333|Hải Phòng", "Hải Phòng|20.865|106.683|", "Hậu Giang|9.784|105.47|Cần Thơ",
        "Hòa Bình|20.817|105.338|Phú Thọ", "Hưng Yên|20.646|106.051|", "Khánh Hòa|12.245|109.194|", "Kiên Giang|10.012|105.081|An Giang",
        "Kon Tum|14.355|108.008|Quảng Ngãi", "Lai Châu|22.396|103.458|", "Lạng Sơn|21.853|106.761|", "Lào Cai|22.486|103.971|",
        "Lâm Đồng|11.946|108.442|", "Long An|10.536|106.414|Tây Ninh", "Nam Định|20.434|106.177|Ninh Bình", "Nghệ An|18.673|105.692|",
        "Ninh Bình|20.253|105.975|", "Ninh Thuận|11.564|108.989|Khánh Hòa", "Phú Thọ|21.323|105.402|", "Phú Yên|13.095|109.321|Đắk Lắk",
        "Quảng Bình|17.469|106.622|Quảng Trị", "Quảng Nam|15.574|108.474|Đà Nẵng", "Quảng Ngãi|15.12|108.792|", "Quảng Ninh|20.95|107.073|",
        "Quảng Trị|16.816|107.1|", "Sóc Trăng|9.6|105.972|Cần Thơ", "Sơn La|21.326|103.919|", "Tây Ninh|11.31|106.098|",
        "Thái Bình|20.45|106.34|Hưng Yên", "Thái Nguyên|21.594|105.848|", "Thanh Hóa|19.8|105.767|", "Huế|16.462|107.595|",
        "Tiền Giang|10.36|106.36|Đồng Tháp", "TP. Hồ Chí Minh|10.823|106.63|", "Trà Vinh|9.947|106.342|Vĩnh Long", "Tuyên Quang|21.824|105.214|",
        "Vĩnh Long|10.254|105.972|", "Vĩnh Phúc|21.309|105.605|Phú Thọ", "Yên Bái|21.723|104.911|Lào Cai",
    };

    static String geoApi() { return System.getProperty("r1.geoApi", "https://geocoding-api.open-meteo.com/v1/search"); }
    static String forecastApi() { return System.getProperty("r1.weatherApi", "https://api.open-meteo.com/v1/forecast"); }

    private final Cfg cfg;
    private final Map<String, double[]> geoCache = new HashMap<>();
    private final Map<String, String> nameCache = new HashMap<>();
    private JSONObject last; private String lastKey = ""; private long lastAt;      // dự báo vừa tải, dùng lại trong 15 phút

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
            b.append(day == 0 ? "Hôm nay ở " : day == 1 ? "Ngày mai ở " : day == 2 ? "Ngày kia ở " : dayName(d, i) + " ở ").append(place).append(desc.isEmpty() ? "" : " " + desc)
                    .append(", từ ").append(Math.round(lo.getDouble(i))).append(" đến ").append(deg(hi.getDouble(i)));
        }
        if (p >= 0) {
            b.append(", khả năng mưa ").append(p).append(" phần trăm");
            if (rain) b.append(p >= 60 ? ". Nhớ mang theo áo mưa nhé" : p <= 20 ? ". Chắc là không mưa đâu" : "");
        }
        return b.append('.').toString();
    }

    /** "Thứ bảy" từ ngày trong dự báo. */
    private static String dayName(JSONObject d, int i) {
        try {
            java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US);
            java.util.Calendar c = java.util.Calendar.getInstance();
            c.setTime(f.parse(d.getJSONArray("time").getString(i)));
            return new String[]{"Chủ nhật", "Thứ hai", "Thứ ba", "Thứ tư", "Thứ năm", "Thứ sáu", "Thứ bảy"}[c.get(java.util.Calendar.DAY_OF_WEEK) - 1];
        } catch (Exception e) { return "Mấy ngày tới"; }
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
        String[] own = cfg.s("weatherGeo").split("\\|");                    // nơi đã chọn trên trang: "tên|vĩ độ|kinh độ"
        if (own.length == 3 && Commands.plain(own[0]).equals(key)) { nameCache.put(key, own[0]); return new double[]{Double.parseDouble(own[1]), Double.parseDouble(own[2])}; }
        String[] pl = place(place);
        if (pl != null) { ll = new double[]{Double.parseDouble(pl[1]), Double.parseDouble(pl[2])}; geoCache.put(key, ll); nameCache.put(key, pl[0]); return ll; }
        JSONObject o = get(geoApi() + "?count=5&language=vi&format=json&name=" + URLEncoder.encode(stripPrefix(place), "UTF-8"));
        JSONArray rs = o.optJSONArray("results");
        if (rs == null || rs.length() == 0) throw new Exception("không tìm thấy nơi tên " + place);
        JSONObject best = rs.getJSONObject(0);
        int top = -1;
        for (int i = 0; i < rs.length(); i++) {                       // ưu tiên địa danh ở Việt Nam, nơi lớn trước (có cả xóm trùng tên)
            JSONObject x = rs.getJSONObject(i);
            int v = !"VN".equals(x.optString("country_code")) ? 0 : x.optString("feature_code").startsWith("PPLA") || x.optString("feature_code").equals("PPLC") ? 3 : x.optInt("population") > 0 ? 2 : 1;
            if (v > top) { top = v; best = x; }
        }
        ll = new double[]{best.getDouble("latitude"), best.getDouble("longitude")};
        geoCache.put(key, ll);
        nameCache.put(key, best.optString("name", place));
        return ll;
    }

    /** Tỉnh thành trong bảng có sẵn; null nếu không có. */
    static String[] place(String name) {
        String p = Commands.plain(name.trim().replaceFirst("(?iu)^(?:thành phố|tp|tỉnh|thủ đô)\\.? ", ""));
        if (p.matches("sai gon|ho chi minh|hcm|tphcm|tp hcm|tp ho chi minh")) p = "tp ho chi minh";
        else if (p.equals("thua thien hue")) p = "hue";
        else if (p.matches("vung tau|ba ria")) p = "ba ria vung tau";
        else if (p.equals("dac lac") || p.equals("dak lac") || p.equals("dac lak")) p = "dak lak";
        else if (p.equals("dac nong")) p = "dak nong";
        for (String x : PLACES) { String[] f = x.split("\\|", -1); if (Commands.plain(f[0]).equals(p)) return f; }
        return null;
    }

    static JSONArray places() throws Exception {
        JSONArray a = new JSONArray();
        for (String x : PLACES) { String[] f = x.split("\\|", -1); a.put(new JSONObject().put("n", f[0]).put("g", f[1] + "|" + f[2]).put("m", f[3])); }
        return a;
    }

    /** Tìm huyện, xã, thị trấn để chọn trên trang. */
    static JSONArray find(String q) throws Exception {
        JSONArray rs = get(geoApi() + "?count=10&language=vi&format=json&name=" + URLEncoder.encode(stripPrefix(q), "UTF-8")).optJSONArray("results"), a = new JSONArray();
        for (int pass = 0; pass < 2; pass++) for (int i = 0; rs != null && i < rs.length(); i++) {
            JSONObject x = rs.getJSONObject(i);
            boolean vn = "VN".equals(x.optString("country_code"));
            if (vn != (pass == 0)) continue;
            a.put(new JSONObject().put("n", x.optString("name")).put("g", x.getDouble("latitude") + "|" + x.getDouble("longitude"))
                    .put("m", (x.optString("admin2").isEmpty() || x.optString("admin2").equals(x.optString("name")) ? "" : x.optString("admin2") + ", ") + x.optString("admin1") + (vn ? "" : ", " + x.optString("country"))));
        }
        return a;
    }

    /** "thành phố Hồ Chí Minh" -> "Hồ Chí Minh", "tỉnh Nghệ An" -> "Nghệ An"; "Sài Gòn" -> "Ho Chi Minh City". */
    static String stripPrefix(String place) {
        String p = place.trim().replaceFirst("(?i)^(?:thành phố|tp|tỉnh|thị xã|huyện|quận|thủ đô) ", "");
        String plain = Commands.plain(p);
        if (plain.equals("sai gon") || plain.equals("ho chi minh") || plain.equals("hcm") || plain.equals("tphcm")) return "Ho Chi Minh City";
        if (plain.equals("hue")) return "Huế";
        return p;
    }

    private String where(String place) { String p = place == null || place.trim().isEmpty() ? cfg.s("weatherCity") : place.trim(); return p.isEmpty() ? "Hà Nội" : p; }
    private String nameOf(String p) { synchronized (this) { String n = nameCache.get(Commands.plain(p)); return n == null ? p : n; } }

    private JSONObject forecast(String p) throws Exception {
        double[] ll = locate(p);
        String key = ll[0] + "," + ll[1];
        synchronized (this) { if (last != null && key.equals(lastKey) && Net.up() - lastAt < 15 * 60000L) return last; }
        JSONObject f = get(forecastApi() + "?latitude=" + ll[0] + "&longitude=" + ll[1]
                + "&current=temperature_2m,relative_humidity_2m,apparent_temperature,weather_code,wind_speed_10m,is_day"
                + "&hourly=temperature_2m,weather_code,precipitation_probability"
                + "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max,sunrise,sunset"
                + "&timezone=" + URLEncoder.encode(cfg.s("timeZone"), "UTF-8") + "&forecast_days=7");
        synchronized (this) { last = f; lastKey = key; lastAt = Net.up(); }
        return f;
    }

    /** Dữ liệu cho trang điều khiển: bây giờ, 24 giờ tới, 7 ngày. */
    JSONObject page() throws Exception {
        String p = where(null);
        JSONObject f = forecast(p), r = new JSONObject().put("ok", true).put("place", nameOf(p));
        JSONObject c = f.optJSONObject("current"), d = f.getJSONObject("daily"), h = f.optJSONObject("hourly");
        if (c != null) r.put("now", new JSONObject().put("t", Math.round(c.optDouble("temperature_2m"))).put("feel", Math.round(c.optDouble("apparent_temperature", c.optDouble("temperature_2m")))).put("hum", c.optInt("relative_humidity_2m"))
                .put("wind", Math.round(c.optDouble("wind_speed_10m", 0))).put("code", c.optInt("weather_code", -1)).put("day", c.optInt("is_day", 1)).put("text", Control.cap(describe(c.optInt("weather_code", -1)).replaceFirst("^trời ", ""))));
        JSONArray hs = new JSONArray(), ds = new JSONArray();
        if (h != null) {
            JSONArray t = h.getJSONArray("time");
            String from = c == null ? "" : c.optString("time").replaceAll(":\\d\\d$", ":00");
            for (int i = 0; i < t.length() && hs.length() < 24; i++) if (t.getString(i).compareTo(from) >= 0)
                hs.put(new JSONObject().put("h", t.getString(i).substring(11, 13)).put("t", Math.round(h.getJSONArray("temperature_2m").optDouble(i))).put("code", h.getJSONArray("weather_code").optInt(i)).put("p", h.getJSONArray("precipitation_probability").optInt(i)));
        }
        for (int i = 0; i < d.getJSONArray("weather_code").length(); i++) {
            JSONObject o = new JSONObject().put("code", d.getJSONArray("weather_code").optInt(i)).put("hi", Math.round(d.getJSONArray("temperature_2m_max").optDouble(i))).put("lo", Math.round(d.getJSONArray("temperature_2m_min").optDouble(i)));
            if (d.optJSONArray("precipitation_probability_max") != null) o.put("p", d.getJSONArray("precipitation_probability_max").optInt(i));
            if (d.optJSONArray("time") != null) o.put("d", d.getJSONArray("time").optString(i));
            ds.put(o);
        }
        return r.put("hours", hs).put("days", ds);
    }

    /** Lưu nơi xem thời tiết theo lời nói; trả về câu xác nhận. */
    String save(String name) {
        try {
            locate(name);
            String n = nameOf(name);
            double[] ll = locate(name);
            cfg.update(new JSONObject().put("weatherCity", n).put("weatherGeo", n + "|" + ll[0] + "|" + ll[1]));
            return "Mình đã lưu nơi xem thời tiết là " + n + ". " + answer("", 0, false);
        } catch (Exception e) { return "Mình không tìm thấy nơi tên " + name + "."; }
    }

    /** Câu trả lời thời tiết. place null/rỗng = nơi trong cài đặt. */
    public String answer(String place, int day, boolean rain) {
        String p = where(place);
        try { return speak(forecast(p), nameOf(p), day, rain); }
        catch (Exception e) {
            L.e("Thời tiết", e);
            return "Xin lỗi, mình chưa xem được thời tiết " + p + ". " + (String.valueOf(e.getMessage()).startsWith("không tìm thấy")
                    ? "Không tìm thấy nơi này." : "Kiểm tra mạng rồi thử lại sau.");
        }
    }
}
