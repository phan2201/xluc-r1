package vn.r1.troly;

import java.util.Locale;

/** Câu loa nói khi làm xong việc được nhờ: "Mình đã mở bài Lạc trôi trên YouTube cho bạn rồi nhé. Chúc bạn nghe nhạc vui vẻ!" */
final class Done {
    private Done() { }
    private static int turn = (int) (System.nanoTime() & 1023);
    private static final String[] MUSIC = {"Chúc bạn nghe nhạc vui vẻ!", "Mời bạn thưởng thức!", "Chúc bạn có phút giây thật thư giãn!", "Nghe nhạc cho yêu đời nhé!"};
    private static final String[] RADIO = {"Chúc bạn nghe đài vui vẻ!", "Mời bạn cùng nghe!", "Chúc bạn một ngày thật vui!"};
    private static final String[] CALM = {"Chúc bạn thư giãn thật thoải mái!", "Bạn nghỉ ngơi nhé!", "Chúc bạn có giây phút bình yên!"};
    static synchronized String wish(String kind) { String[] w = kind.equals("radio") ? RADIO : kind.equals("calm") ? CALM : MUSIC; return w[(turn++ & 0x7fffffff) % w.length]; }

    /** Đang trong giờ ngủ: thay câu chúc bằng giờ tự tắt + chúc ngủ ngon. left = ", tự tắt sau 1 tiếng" hoặc "". */
    static String night(String m, String left) {
        int i = m.lastIndexOf("nhé. ");
        String a = i < 0 ? m : m.substring(0, i + 4);
        if (i < 0) { i = m.lastIndexOf(". "); if (i > 0) a = m.substring(0, i + 1); }           // "...bắt đầu là bài X. Chúc bạn…"
        return a + (left.isEmpty() ? "" : " Loa" + left.substring(1) + ".") + " Chúc bạn ngủ ngon!";
    }

    static String source(Music.Item it) { return it.q.startsWith("yt:") || it.q.startsWith("piped:") ? " trên YouTube" : it.q.startsWith("nct:") ? " trên NhacCuaTui" : ""; }

    /** Tên bài để đọc: tên video YouTube dài và đầy chữ thừa, nên lấy đúng chữ người dùng nói nếu có trong tên bài. */
    static String title(Music.Item it, String asked) {
        String t = it.title == null ? "" : it.title;
        if (asked != null && !asked.isEmpty()) {
            String p = " " + Commands.plain(t + " " + it.artist) + " ";
            boolean all = true;
            for (String w : Commands.plain(asked).split(" ")) if (!w.isEmpty() && !p.contains(" " + w + " ")) all = false;
            if (all) return asked;
        }
        String[] part = t.split("\\s*[|｜]\\s*|\\s+[-–—]\\s+");
        StringBuilder b = new StringBuilder();
        for (String x : part) { x = Music.songQuery(x); if (x.isEmpty()) continue; if (b.length() > 0 && b.length() + x.length() > 50) break; b.append(b.length() > 0 ? ", " : "").append(x); }
        String r = b.length() == 0 ? Music.songQuery(t) : b.toString();
        if (r.equals(r.toUpperCase(new Locale("vi")))) r = r.toLowerCase(new Locale("vi"));            // chữ in hoa hết: máy đọc dễ đánh vần
        return r.length() > 70 ? r.substring(0, 70).replaceFirst("\\s\\S*$", "") : r;
    }

    static String song(Music.Item it, String asked) { return "Mình đã mở bài " + title(it, asked) + source(it) + " cho bạn rồi nhé. " + wish("music"); }
    static String found(Music.Item it) { return "Mình tìm thấy bài " + title(it, null) + ", đã mở" + source(it) + " cho bạn rồi nhé. " + wish("music"); }
    static String music(Music.Item it) { return "Mình đã mở nhạc cho bạn rồi nhé, bắt đầu là bài " + title(it, null) + ". " + wish("music"); }
    static String radio(Music.Item it) {
        String t = (it.title == null ? "" : it.title).replaceFirst("(?i)^radio\\s*", "");
        return "Mình đã mở đài " + t + " cho bạn rồi nhé. " + wish("radio");
    }
}
