package vn.r1.troly;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Đọc tin mới từ RSS (mặc định VnExpress). */
public final class News {
    private final Cfg cfg;

    public News(Cfg cfg) { this.cfg = cfg; }

    static String unescape(String s) {
        s = s.replaceAll("(?s)<!\\[CDATA\\[(.*?)\\]\\]>", "$1").replaceAll("<[^>]+>", " ");
        s = s.replace("&quot;", "\"").replace("&apos;", "'").replace("&#39;", "'").replace("&lt;", "<").replace("&gt;", ">")
             .replace("&nbsp;", " ").replace("&amp;", "&");
        Matcher m = Pattern.compile("&#(\\d+);").matcher(s);
        StringBuffer b = new StringBuffer();
        while (m.find()) m.appendReplacement(b, Matcher.quoteReplacement(new String(Character.toChars(Integer.parseInt(m.group(1))))));
        m.appendTail(b);
        return b.toString().replaceAll("\\s+", " ").trim();
    }

    /** Tiêu đề các bài trong RSS. */
    static List<String> titles(String rss, int max) {
        List<String> out = new ArrayList<>();
        Matcher it = Pattern.compile("(?s)<item\\b.*?</item>").matcher(rss);
        while (it.find() && out.size() < max) {
            Matcher t = Pattern.compile("(?s)<title>(.*?)</title>").matcher(it.group());
            if (t.find()) { String s = unescape(t.group(1)); if (!s.isEmpty()) out.add(s); }
        }
        return out;
    }

    static String source(String url) {
        String u = url.toLowerCase(java.util.Locale.US);
        if (u.contains("vnexpress")) return "VnExpress";
        if (u.contains("tuoitre")) return "Tuổi Trẻ";
        if (u.contains("thanhnien")) return "Thanh Niên";
        if (u.contains("dantri")) return "Dân trí";
        if (u.contains("vietnamnet")) return "VietNamNet";
        return "báo";
    }

    static String speak(List<String> t, String src) {
        if (t.isEmpty()) return "Không đọc được tin nào.";
        StringBuilder b = new StringBuilder("Tin mới trên ").append(src).append(". ");
        String[] num = {"Một", "Hai", "Ba", "Bốn", "Năm", "Sáu", "Bảy", "Tám"};
        for (int i = 0; i < t.size(); i++) {
            String s = t.get(i);
            b.append(num[Math.min(i, num.length - 1)]).append(": ").append(s).append(s.matches(".*[.!?]$") ? " " : ". ");
        }
        return b.toString().trim();
    }

    public String answer() {
        String url = cfg.s("newsRss").trim();
        if (url.isEmpty()) url = "https://vnexpress.net/rss/tin-moi-nhat.rss";
        try {
            Net.Resp r = Net.send(Net.open(url, "GET"), null, 6000, 12000);
            if (r.code != 200) throw new Exception("máy chủ tin tức trả về " + r.code);
            return speak(titles(r.text(), 5), source(url));
        } catch (Exception e) {
            L.e("Tin tức", e);
            return "Xin lỗi, mình chưa đọc được tin tức. Kiểm tra mạng rồi thử lại sau.";
        }
    }
}
