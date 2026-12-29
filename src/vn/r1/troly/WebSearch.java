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
 * Tìm trên mạng cho chế độ AI miễn phí và Claude (Xiaozhi tự tìm được): DuckDuckGo, Bing, không được thì Wikipedia tiếng Việt.
 * Không cần khóa API. Trang tìm kiếm có lúc đòi xác minh người dùng hoặc trả kết quả lạc đề: relevant() bỏ kết quả không dính tới câu hỏi rồi mới thử nơi kế.
 */
public final class WebSearch {
    static String ddgUrl() { return System.getProperty("r1.ddg", "https://html.duckduckgo.com/html/"); }
    static String wikiUrl() { return System.getProperty("r1.wiki", "https://vi.wikipedia.org/w/api.php"); }

    public static final class Hit {
        public final String title, snippet, url;
        Hit(String t, String s, String u) { title = t; snippet = s; url = u; }
    }

    static String bingUrl() { return System.getProperty("r1.bing", "https://www.bing.com/search"); }
    private static final String UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";

    /** Kết quả trong trang HTML của Bing. */
    static List<Hit> parseBing(String html, int max) {
        List<Hit> out = new ArrayList<>();
        Matcher li = Pattern.compile("(?s)<li class=\"b_algo.*?(?=<li class=\"b_|</ol>|$)").matcher(html);
        while (li.find() && out.size() < max) {
            Matcher h = Pattern.compile("(?s)<h2[^>]*>.*?<a[^>]*href=\"([^\"]*)\"[^>]*>(.*?)</a>").matcher(li.group());
            if (!h.find()) continue;
            Matcher p = Pattern.compile("(?s)<p[^>]*>(.*?)</p>").matcher(li.group());
            String url = clean(h.group(1)), snip = p.find() ? clean(p.group(1)).replaceFirst("^.{0,40}? · ", "") : "";
            Matcher u = Pattern.compile("[?&]u=a1([A-Za-z0-9_-]+)").matcher(url);                       // Bing giấu link thật trong tham số u
            if (u.find()) try { url = new String(android_b64(u.group(1)), "UTF-8"); } catch (Exception ignored) { }
            String title = clean(h.group(2));
            if (!title.isEmpty()) out.add(new Hit(title, snip, url));
        }
        return out;
    }
    /** Giải mã base64 kiểu URL (java.util.Base64 không có trên Android 5.1). */
    static byte[] android_b64(String s) {
        String t = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";
        java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
        int v = 0, n = 0;
        for (char c : s.toCharArray()) { int i = t.indexOf(c); if (i < 0) break; v = v << 6 | i; n += 6; if (n >= 8) { n -= 8; o.write(v >> n & 255); v &= (1 << n) - 1; } }
        return o.toByteArray();
    }

    private static final java.util.Set<String> DULL = new java.util.HashSet<>(java.util.Arrays.asList(("la gi cua va cho ve o tai co khong nao the bao nhieu hom nay moi nhat thong tin cau hinh gia chi tiet nhu cac nhung mot cai chiec dien thoai").split(" ")));
    /** Chữ đáng kể trong câu hỏi, không dấu. */
    private static List<String> keywords(String q) {
        List<String> l = new ArrayList<>(), all = new ArrayList<>();
        for (String w : Commands.plain(q).split(" ")) if (!w.isEmpty() && !all.contains(w)) { all.add(w); if (!DULL.contains(w) && (w.length() > 1 || w.matches("\\d"))) l.add(w); }
        return l.isEmpty() ? all : l;
    }
    /** Bỏ kết quả lạc đề: phải có ít nhất một nửa số chữ chính. */
    static List<Hit> relevant(String q, List<Hit> hits) {
        List<String> k = keywords(q);
        List<Hit> out = new ArrayList<>();
        for (Hit h : hits) {
            String t = " " + Commands.plain(h.title + " " + h.snippet) + " ";
            int n = 0;
            for (String w : k) if (t.contains(" " + w + " ")) n++;
            if (n * 2 >= k.size() && n > 0) out.add(h);
        }
        return out;
    }

    /** "chiếc điện thoại samsum galaxy s26 utral" -> bỏ chữ thừa, sửa tên hãng hay nghe nhầm. */
    static String tidy(String q) {
        String[][] f = {{"sam sum|samsum|sam sung|xam xung|sam xung", "samsung"}, {"utral|ultral|un tra|ớt tra|ul tra", "ultra"}, {"ai phôn|ai phone|i phone|ai fôn", "iphone"}, {"ga la xy|galaxi|ga lắc xi|gala xy", "galaxy"}, {"xi ao mi|si ao mi|xiao mi", "xiaomi"}, {"ô pô|óp pô", "oppo"}, {"đt", "điện thoại"}, {"đth|đthoại", "điện thoại"}, {"chiệc", "chiếc"}};
        String s = " " + q.trim() + " ";
        for (String[] x : f) s = s.replaceAll("(?iu)(?<= )(?:" + x[0] + ")(?= )", x[1]);
        s = s.replaceFirst("(?iu)^ (?:(?:kiếm|nâng cao|nâng cáo|thông tin|chi tiết|về|kỹ|giúp tôi|giúp mình|cho tôi|cho mình) )+", " ").replaceAll("(?iu) (?:của |về )?(?:cái|chiếc|con) (?=\\p{L})", " ");
        return s.trim();
    }

    /** Lấy vài đoạn đáng đọc nhất trong một trang web: có nhiều chữ của câu hỏi và nhiều con số. */
    static String extract(String html, String q, int max) {
        String t = html.replaceAll("(?is)<(script|style|noscript|svg|head|nav|footer|form|iframe)\\b.*?</\\1>", " ").replaceAll("(?i)</(?:td|th|dt|dd)>", ": ").replaceAll("(?i)<(?:br|/p|/div|/li|/tr|/h\\d|/section|/article)[^>]*>", "\n");
        List<String> k = keywords(q);
        List<String[]> l = new ArrayList<>();                          // {điểm, thứ tự, đoạn}
        java.util.Set<String> had = new java.util.HashSet<>();
        int i = 0;
        for (String x : t.split("\n")) {
            String c = clean(x).replaceAll("[\\s:]+$", "").trim();
            if (c.length() < 25 || c.length() > 700 || !had.add(c)) continue;
            String p = " " + Commands.plain(c) + " ";
            int s = 0;
            for (String w : k) if (p.contains(" " + w + " ")) s += 3;
            if (c.matches(".*\\d.*")) s += 2;
            if (c.matches("(?iu).*(?:cookie|đăng nhập|đăng ký|bản quyền|chính sách|javascript|subscribe|sign in).*")) continue;
            if (s >= 3) l.add(new String[]{String.valueOf(s), String.valueOf(i), c});
            i++;
        }
        java.util.Collections.sort(l, new java.util.Comparator<String[]>() { @Override public int compare(String[] a, String[] b) { return Integer.parseInt(b[0]) - Integer.parseInt(a[0]); } });
        List<String[]> pick = new ArrayList<>();
        int n = 0;
        for (String[] x : l) { if (n + x[2].length() > max) continue; pick.add(x); n += x[2].length(); }
        java.util.Collections.sort(pick, new java.util.Comparator<String[]>() { @Override public int compare(String[] a, String[] b) { return Integer.parseInt(a[1]) - Integer.parseInt(b[1]); } });
        StringBuilder b = new StringBuilder();
        for (String[] x : pick) b.append(x[2]).append(x[2].matches(".*[.!?]$") ? " " : ". ");
        return b.toString().trim();
    }

    private static boolean outside(String url) {                       // chỉ mở trang trên Internet, không mở máy trong nhà
        try {
            java.net.URL u = new java.net.URL(url);
            if (!u.getProtocol().matches("https?")) return false;
            if (System.getProperty("r1.bing") != null) return true;
            java.net.InetAddress a = java.net.InetAddress.getByName(u.getHost());
            return !(a.isSiteLocalAddress() || a.isLoopbackAddress() || a.isLinkLocalAddress() || a.isAnyLocalAddress());
        } catch (Exception e) { return false; }
    }

    /** Mở vài trang đầu, lấy đoạn liên quan để trả lời kỹ hơn (chạy song song, tối đa 7 giây). */
    static String deep(final String q, List<Hit> hits, final int each) {
        final List<Hit> top = hits.subList(0, Math.min(3, hits.size()));
        final String[] got = new String[top.size()];
        java.util.concurrent.ExecutorService x = java.util.concurrent.Executors.newFixedThreadPool(3);
        for (int i = 0; i < got.length; i++) { final int k = i; x.execute(new Runnable() { @Override public void run() {
            HttpURLConnection c = null;
            try {
                String u = top.get(k).url;
                for (int hop = 0; hop < 4; hop++) {
                    if (!outside(u)) return;
                    c = Net.open(u, "GET");
                    c.setInstanceFollowRedirects(false); c.setConnectTimeout(4000); c.setReadTimeout(5000);
                    c.setRequestProperty("User-Agent", UA); c.setRequestProperty("Accept-Language", "vi,en;q=0.7");
                    int code = c.getResponseCode();
                    if (code / 100 == 3 && c.getHeaderField("Location") != null) { u = new java.net.URL(new java.net.URL(u), c.getHeaderField("Location")).toString(); c.disconnect(); continue; }
                    if (code != 200 || !String.valueOf(c.getContentType()).contains("html")) return;
                    java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
                    java.io.InputStream in = c.getInputStream();
                    byte[] b = new byte[16384];
                    for (int n; o.size() < 900000 && (n = in.read(b)) > 0; ) o.write(b, 0, n);
                    got[k] = extract(o.toString("UTF-8"), q, each);
                    return;
                }
            } catch (Throwable e) { L.i("Đọc trang " + top.get(k).url + ": " + e.getMessage()); }
            finally { if (c != null) c.disconnect(); }
        } }); }
        x.shutdown();
        try { x.awaitTermination(7, java.util.concurrent.TimeUnit.SECONDS); } catch (InterruptedException ignored) { }
        x.shutdownNow();
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < got.length; i++) if (got[i] != null && got[i].length() > 40) b.append("[").append(top.get(i).title).append("] ").append(got[i]).append("\n");
        return b.toString().trim();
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
        query = tidy(query);
        try {
            HttpURLConnection c = Net.open(ddgUrl(), "POST");
            c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
            c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 5.1) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36");
            Net.Resp r = Net.send(c, ("q=" + URLEncoder.encode(query, "UTF-8") + "&kl=vn-vi").getBytes("UTF-8"), 6000, 10000);
            if (r.code == 200) {
                List<Hit> h = relevant(query, parseDdg(r.text(), max + 3));
                if (h.size() > max) h = h.subList(0, max);
                if (!h.isEmpty()) return h;
            }
            L.i("Tìm DuckDuckGo không ra (" + r.code + "), thử Bing");
        } catch (Exception e) { L.i("Tìm DuckDuckGo lỗi: " + e.getMessage()); }
        List<Hit> b = bing(query, max);
        if (!b.isEmpty()) return b;
        L.i("Tìm Bing không ra, thử Wikipedia");
        try {
            Net.Resp r = Net.send(Net.open(wikiUrl() + "?action=query&list=search&format=json&utf8=1&srlimit=" + max
                    + "&srsearch=" + URLEncoder.encode(query, "UTF-8"), "GET"), null, 6000, 10000);
            if (r.code == 200) return relevant(query, parseWiki(r.text(), max));
        } catch (Exception e) { L.e("Tìm trên mạng", e); }
        return new ArrayList<>();
    }

    private static List<Hit> bing(String query, int max) {
        try {
            HttpURLConnection c = Net.open(bingUrl() + "?q=" + URLEncoder.encode(query, "UTF-8") + "&setlang=vi", "GET");
            c.setRequestProperty("User-Agent", UA);
            c.setRequestProperty("Accept-Language", "vi-VN,vi;q=0.9,en;q=0.6");
            Net.Resp r = Net.send(c, null, 6000, 10000);
            if (r.code == 200) { List<Hit> h = relevant(query, parseBing(r.text(), max + 3)); return h.size() > max ? h.subList(0, max) : h; }
        } catch (Exception e) { L.i("Tìm Bing lỗi: " + e.getMessage()); }
        return new ArrayList<>();
    }

    /** Có AI đọc hiểu kết quả: tìm tiếng Việt không ra thì thử tiếng Anh (cấu hình, giá máy móc thường có nhiều trang tiếng Anh). */
    static List<Hit> searchAny(String query, int max) {
        List<Hit> h = search(query, max);
        String en = english(query);
        if (en == null || !h.isEmpty() && !h.get(0).url.contains("wikipedia.org")) return h;
        List<Hit> e = bing(en, max);
        return e.isEmpty() ? h : e;
    }
    /** null nếu câu còn chữ tiếng Việt chưa đổi được. */
    static String english(String q) {
        String[][] w = {{"cấu hình|thông số(?: kỹ thuật)?|chi tiết", "specs"}, {"đánh giá", "review"}, {"giá(?: bao nhiêu| bán)?", "price"}, {"điện thoại", "phone"}, {"máy tính bảng", "tablet"}, {"máy tính|laptop", "laptop"}, {"tai nghe", "headphones"}, {"đồng hồ", "watch"}, {"so sánh", "compare"}, {"với|và", "vs"}, {"của|về|là bao nhiêu|bao nhiêu|thế nào|mới nhất", ""}};
        String s = " " + java.text.Normalizer.normalize(tidy(q), java.text.Normalizer.Form.NFC).toLowerCase(java.util.Locale.ROOT) + " ";
        for (String[] x : w) s = s.replaceAll("(?<= )(?:" + x[0] + ")(?= )", x[1]);
        s = s.replaceAll("\\s+", " ").trim().replaceFirst("^(specs|price|review) (.+)$", "$2 $1").replaceFirst("^(phone|laptop|tablet|watch) (?=\\S+ \\S)", "");       // "samsung galaxy s26 ultra specs"
        return s.matches("[\\x20-\\x7e]+") && s.length() > 3 ? s : null;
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
