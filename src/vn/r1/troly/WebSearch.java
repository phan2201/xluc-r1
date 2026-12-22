package vn.r1.troly;

import java.net.HttpURLConnection;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Tìm trên mạng cho chế độ AI miễn phí và Claude (Xiaozhi tự tìm được): DuckDuckGo, không được thì Wikipedia tiếng Việt.
 * Không cần khóa API.
 */
public final class WebSearch {
    static String ddgUrl() { return System.getProperty("r1.ddg", "https://html.duckduckgo.com/html/"); }
    static String wikiUrl() { return System.getProperty("r1.wiki", "https://vi.wikipedia.org/w/api.php"); }

    public static final class Hit {
        public final String title, snippet, url;
        Hit(String t, String s, String u) { title = t; snippet = s; url = u; }
    }

    static String clean(String s) { return News.unescape(s == null ? "" : s); }

    /** Kết quả trong trang HTML của DuckDuckGo. */
    static List<Hit> parseDdg(String html, int max) {
        List<Hit> out = new ArrayList<>();
        Matcher a = Pattern.compile("(?s)<a[^>]*class=\"result__a\"[^>]*href=\"([^\"]*)\"[^>]*>(.*?)</a>").matcher(html);
        Matcher sn = Pattern.compile("(?s)class=\"result__snippet\"[^>]*>(.*?)</(?:a|td|div)>").matcher(html);
        while (a.find() && out.size() < max) {
            String url = a.group(1), title = clean(a.group(2)), snip = "";
            if (sn.find(a.end())) snip = clean(sn.group(1));
            Matcher u = Pattern.compile("uddg=([^&]+)").matcher(url);
            if (u.find()) { try { url = java.net.URLDecoder.decode(u.group(1), "UTF-8"); } catch (Exception ignored) { } }
            if (url.contains("duckduckgo.com/y.js")) continue;              // quảng cáo
            if (!title.isEmpty()) out.add(new Hit(title, snip, url));
        }
        return out;
    }

    static List<Hit> parseWiki(String json, int max) throws Exception {
        List<Hit> out = new ArrayList<>();
        JSONObject q = new JSONObject(json).optJSONObject("query");
        JSONArray a = q == null ? null : q.optJSONArray("search");
        for (int i = 0; a != null && i < a.length() && out.size() < max; i++) {
            JSONObject x = a.getJSONObject(i);
            String t = x.optString("title");
            out.add(new Hit(t, clean(x.optString("snippet")), "https://vi.wikipedia.org/wiki/" + t.replace(' ', '_')));
        }
        return out;
    }

    public static List<Hit> search(String query, int max) {
        try {
            HttpURLConnection c = Net.open(ddgUrl(), "POST");
            c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
            c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 5.1) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36");
            Net.Resp r = Net.send(c, ("q=" + URLEncoder.encode(query, "UTF-8") + "&kl=vn-vi").getBytes("UTF-8"), 6000, 10000);
            if (r.code == 200) {
                List<Hit> h = parseDdg(r.text(), max);
                if (!h.isEmpty()) return h;
            }
            L.i("Tìm DuckDuckGo không ra (" + r.code + "), thử Wikipedia");
        } catch (Exception e) { L.i("Tìm DuckDuckGo lỗi: " + e.getMessage()); }
        try {
            Net.Resp r = Net.send(Net.open(wikiUrl() + "?action=query&list=search&format=json&utf8=1&srlimit=" + max
                    + "&srsearch=" + URLEncoder.encode(query, "UTF-8"), "GET"), null, 6000, 10000);
            if (r.code == 200) return parseWiki(r.text(), max);
        } catch (Exception e) { L.e("Tìm trên mạng", e); }
        return new ArrayList<>();
    }

    /** Kết quả dạng chữ để đưa cho AI. */
    static String asText(List<Hit> hits) {
        if (hits.isEmpty()) return "Không tìm thấy kết quả.";
        StringBuilder b = new StringBuilder();
        int i = 1;
        for (Hit h : hits) b.append(i++).append(". ").append(h.title).append(" — ").append(h.snippet).append(" (").append(h.url).append(")\n");
        return b.toString().trim();
    }
}
