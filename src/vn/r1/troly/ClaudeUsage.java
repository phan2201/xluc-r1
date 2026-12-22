package vn.r1.troly;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Đếm token và ước tính tiền đã dùng của Claude theo ngày / tháng (file claude-usage.json).
 * Tính theo bảng giá niêm yết; số chính xác nằm ở trang Console của Anthropic.
 */
public final class ClaudeUsage {
    /** mã model, tên hiện trên trang, giá đầu vào, giá đầu ra ($ / 1 triệu token). */
    static final Object[][] MODELS = {
        {"claude-haiku-5-5", "Haiku 5.5 — nhanh, rẻ nhất", 0.10, 0.50},
        {"claude-sonnet-5-6", "Sonnet 5.6 — cân bằng", 2.0, 10.0},
        {"claude-opus-5-5", "Opus 5.5 — thông minh", 4.0, 20.0},
        {"claude-opus-5-6", "Opus 5.6 — thông minh, mới nhất", 4.0, 20.0},
        {"claude-fable-5-2", "Fable 5.2 — mạnh nhất, đắt nhất", 8.0, 40.0},
    };
    private static final double SEARCH_USD = 0.01;                 // web_search của Anthropic: 10 $ / 1000 lượt

    private final File file;
    private JSONObject day = new JSONObject(), month = new JSONObject();

    ClaudeUsage(File file) { this.file = file; load(); }

    /** Giá {vào, ra}. Model lạ: tính theo mức cao để không vượt giới hạn mà không biết. */
    static double[] price(String model) {
        String m = model == null ? "" : model;
        for (Object[] r : MODELS) if (m.startsWith((String) r[0])) return new double[]{(Double) r[2], (Double) r[3]};
        if (m.startsWith("claude-haiku-4")) return new double[]{1, 5};
        if (m.startsWith("claude-sonnet-5")) return new double[]{2, 10};
        if (m.startsWith("claude-sonnet")) return new double[]{3, 15};
        if (m.startsWith("claude-opus-4-1") || m.startsWith("claude-opus-4-2025")) return new double[]{15, 75};
        if (m.startsWith("claude-opus")) return new double[]{5, 25};
        return new double[]{10, 50};
    }

    static double cost(String model, JSONObject u) {
        double[] p = price(model);
        JSONObject st = u.optJSONObject("server_tool_use");
        return (u.optLong("input_tokens") * p[0] + u.optLong("cache_creation_input_tokens") * p[0] * 1.25
                + u.optLong("cache_read_input_tokens") * p[0] * 0.1 + u.optLong("output_tokens") * p[1]) / 1e6
                + (st == null ? 0 : st.optInt("web_search_requests") * SEARCH_USD);
    }

    private static String fmt(String pattern, long now, TimeZone tz) {
        SimpleDateFormat f = new SimpleDateFormat(pattern, Locale.US);
        f.setTimeZone(tz);
        return f.format(new Date(now));
    }

    /** Sang ngày / tháng mới thì đếm lại từ 0. */
    private void roll(long now, TimeZone tz) {
        try {
            String d = fmt("yyyy-MM-dd", now, tz), m = fmt("yyyy-MM", now, tz);
            if (!d.equals(day.optString("id"))) day = new JSONObject().put("id", d);
            if (!m.equals(month.optString("id"))) month = new JSONObject().put("id", m);
        } catch (Exception ignored) { }
    }

    private static void bump(JSONObject o, long in, long out, double usd, int asks, int searches) throws Exception {
        o.put("in", o.optLong("in") + in).put("out", o.optLong("out") + out).put("usd", o.optDouble("usd", 0) + usd)
                .put("asks", o.optInt("asks") + asks).put("searches", o.optInt("searches") + searches);
    }

    /** Cộng một lần gọi API. */
    synchronized void add(String model, JSONObject u, long now, TimeZone tz) {
        if (u == null) return;
        roll(now, tz);
        try {
            long in = u.optLong("input_tokens") + u.optLong("cache_creation_input_tokens") + u.optLong("cache_read_input_tokens");
            JSONObject st = u.optJSONObject("server_tool_use");
            int s = st == null ? 0 : st.optInt("web_search_requests");
            double usd = cost(model, u);
            bump(day, in, u.optLong("output_tokens"), usd, 0, s);
            bump(month, in, u.optLong("output_tokens"), usd, 0, s);
        } catch (Exception e) { L.e("Đếm token Claude", e); }
        save();
    }

    /** Cộng một câu hỏi đã trả lời. */
    synchronized void asked(long now, TimeZone tz) {
        roll(now, tz);
        try { bump(day, 0, 0, 0, 1, 0); bump(month, 0, 0, 0, 1, 0); } catch (Exception ignored) { }
        save();
    }

    static double limit(String s) {
        try { double d = Double.parseDouble(s.trim().replace(',', '.')); return d > 0 ? d : 0; } catch (Exception e) { return 0; }
    }

    /** Câu loa nói khi đã chạm giới hạn; null nếu còn dùng được. */
    synchronized String blocked(double dayLimit, double monthLimit, long now, TimeZone tz) {
        roll(now, tz);
        String what = monthLimit > 0 && month.optDouble("usd", 0) >= monthLimit ? "tháng này"
                : dayLimit > 0 && day.optDouble("usd", 0) >= dayLimit ? "hôm nay" : null;
        return what == null ? null : "Đã dùng hết số tiền Claude bạn đặt cho " + what + ". Muốn hỏi tiếp, hãy tăng giới hạn trong phần cài đặt.";
    }

    synchronized JSONObject json(long now, TimeZone tz) throws Exception {
        roll(now, tz);
        JSONArray ms = new JSONArray();
        for (Object[] r : MODELS) ms.put(new JSONObject().put("id", r[0]).put("name", r[1]).put("in", r[2]).put("out", r[3]));
        return new JSONObject().put("day", new JSONObject(day.toString())).put("month", new JSONObject(month.toString())).put("models", ms);
    }

    private void load() {
        if (file == null || !file.exists()) return;
        try {
            FileInputStream in = new FileInputStream(file);
            byte[] b = new byte[(int) Math.min(file.length(), 1 << 16)];
            int n = 0, r;
            while (n < b.length && (r = in.read(b, n, b.length - n)) > 0) n += r;
            in.close();
            JSONObject o = new JSONObject(new String(b, 0, n, "UTF-8"));
            if (o.optJSONObject("day") != null) day = o.optJSONObject("day");
            if (o.optJSONObject("month") != null) month = o.optJSONObject("month");
        } catch (Exception e) { L.e("Không đọc được số token đã dùng", e); }
    }

    private void save() {
        if (file == null) return;
        try {
            File tmp = new File(file.getPath() + ".tmp");
            FileOutputStream o = new FileOutputStream(tmp);
            o.write(new JSONObject().put("day", day).put("month", month).toString().getBytes("UTF-8"));
            o.close();
            if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file); }
        } catch (Exception e) { L.e("Không lưu được số token đã dùng", e); }
    }
}
