package vn.r1.troly;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Nhận lệnh điều khiển nói ngắn ("to lên", "dừng", "âm lượng 50"...) và từ đánh thức.
 * So khớp CÓ DẤU để không nhầm "nhớ lại" với "nhỏ lại"; chỉ nhận câu ngắn để không nhầm câu hỏi.
 */
public final class Commands {
    public enum Type { STOP, VOLUME_SET, VOLUME_UP, VOLUME_DOWN, RESET, MUSIC, PLAY, NEXT, RADIO }

    public static final class Cmd {
        public final Type type; public final int value; public final String query;
        Cmd(Type t, int v) { this(t, v, null); }
        Cmd(Type t, int v, String q) { type = t; value = v; query = q; }
        @Override public String toString() {
            return type + (type == Type.VOLUME_SET ? "=" + value : "") + (query != null ? ":" + query : "");
        }
    }

    /** Chữ thường, dựng sẵn dấu (NFC), bỏ dấu câu. */
    static String norm(String s) {
        String n = Normalizer.normalize(s, Normalizer.Form.NFC).toLowerCase(new Locale("vi"));
        return n.replaceAll("[^\\p{L}\\p{N}% ]", " ").replaceAll("\\s+", " ").trim();
    }

    /** Bỏ dấu tiếng Việt (dùng cho từ đánh thức). */
    static String plain(String s) {
        String n = Normalizer.normalize(s.toLowerCase(Locale.US), Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        return n.replace('đ', 'd').replaceAll("[^a-z0-9 ]", " ").replaceAll("\\s+", " ").trim();
    }

    private static final String POLITE = "(?:(?:hãy|làm ơn|bạn|loa|cho tôi|cho mình|cho em|giúp tôi|giúp mình) )*";
    private static final String TAIL = "(?: (?:lại|nhạc|đi|nhé|nha|ngay|giúp tôi|giùm|với|một chút|chút|thêm|nữa|lên|nào))*";
    private static final Pattern STOP = Pattern.compile("^" + POLITE
            + "(?:dừng|dừng lại|tạm dừng|ngừng|ngừng lại|tắt|tắt nhạc|tắt đi|im|im lặng|im đi|thôi|stop|dừng nhạc|ngừng phát nhạc|dừng phát nhạc)"
            + TAIL + "$");
    private static final Pattern VOL_SET = Pattern.compile("(?:âm lượng|volume)(?: (?:là|ở|mức|về|lên|xuống|thành))* (\\d{1,3})(?: ?(?:phần trăm|%))?");
    private static final String[] UP = {"to lên", "tăng âm lượng", "tăng âm", "to hơn", "lớn lên", "lớn hơn", "vặn to", "mở to", "to ra"};
    private static final String[] DOWN = {"nhỏ xuống", "giảm âm lượng", "giảm âm", "nhỏ lại", "nhỏ hơn", "nhỏ đi", "bé lại", "bé xuống", "bé đi", "vặn nhỏ"};
    private static final String[] RESET = {"cuộc trò chuyện mới", "xóa lịch sử", "xoá lịch sử", "bắt đầu lại từ đầu"};
    private static final Pattern MUSIC = Pattern.compile("^" + POLITE + "(?:mở|bật|phát) (?:nhạc|radio|đài)" + TAIL + "$");
    private static final String SRC = "(?: (?:trên|ở|bằng|từ) (?:youtube|you tube|zing mp3|zingmp3|zing))?";
    // "mở bài Mùa đông chưa bao giờ tới", "phát nhạc của Sơn Tùng", "cho tôi nghe bài hát X trên YouTube"
    private static final Pattern PLAY = Pattern.compile("^" + POLITE
            + "(?:mở|phát|bật|nghe|cho nghe|mở cho nghe)(?: cho (?:tôi|mình|em|tớ|con|bé) nghe)?"
            + " (?:bài hát|bài nhạc|bài|ca khúc|nhạc của|album|playlist|danh sách phát|nhạc) (.+?)" + SRC + "(?: (?:đi|nhé|nha|nào))*$");
    // "mở Lạc trôi trên YouTube"
    private static final Pattern PLAY_SRC = Pattern.compile("^" + POLITE
            + "(?:mở|phát|bật|nghe) (.+?) (?:trên|ở|từ) (?:youtube|you tube|zing mp3|zingmp3|zing)(?: (?:đi|nhé|nha))*$");
    // "mở đài VOV giao thông", "nghe radio VOH", "bật kênh VOV1"
    private static final Pattern RADIO = Pattern.compile("^" + POLITE
            + "(?:mở|bật|nghe|phát|cho nghe)(?: cho (?:tôi|mình|em|tớ|con|bé) nghe)? (?:đài phát thanh|đài radio|radio|đài|kênh radio|kênh) (.+?)(?: (?:đi|nhé|nha|nào))*$");
    private static final Pattern NEXT = Pattern.compile("^" + POLITE
            + "(?:bài tiếp theo|bài tiếp|bài sau|chuyển bài|qua bài|bài khác|next|đổi bài)" + TAIL + "$");
    /** "mở nhạc gì cho bé ngủ", "phát bài nào hay không": là câu hỏi, không phải tên bài. */
    private static boolean questiony(String q) {
        String p = " " + q + " ";
        return p.contains(" gì ") || p.contains(" nào ") || p.endsWith(" không ") || p.endsWith(" chưa ") || p.endsWith(" sao ");
    }

    private static boolean hasPhrase(String n, String[] list) {
        String padded = " " + n + " ";
        for (String p : list) if (padded.contains(" " + p + " ")) return true;
        return false;
    }

    /** null nếu không phải lệnh điều khiển. */
    public static Cmd parse(String text) {
        if (text == null) return null;
        String n = norm(text);
        if (n.isEmpty()) return null;
        int words = n.split(" ").length;
        if (STOP.matcher(n).matches()) return new Cmd(Type.STOP, 0);
        if (words <= 8) {
            Matcher m = VOL_SET.matcher(n);
            if (m.find()) return new Cmd(Type.VOLUME_SET, Math.min(100, Integer.parseInt(m.group(1))));
        }
        if (words <= 7 && hasPhrase(n, UP)) return new Cmd(Type.VOLUME_UP, 15);
        if (words <= 7 && hasPhrase(n, DOWN)) return new Cmd(Type.VOLUME_DOWN, 15);
        if (words <= 8 && hasPhrase(n, RESET)) return new Cmd(Type.RESET, 0);
        if (MUSIC.matcher(n).matches()) return new Cmd(Type.MUSIC, 0);
        if (NEXT.matcher(n).matches()) return new Cmd(Type.NEXT, 0);
        if (words <= 10) {
            Matcher r = RADIO.matcher(n);
            if (r.matches() && !questiony(r.group(1))) return new Cmd(Type.RADIO, 0, r.group(1).trim());
        }
        if (words <= 16) {
            Matcher m = PLAY.matcher(n);
            if (!m.matches()) m = PLAY_SRC.matcher(n);
            if (m.matches()) {
                String q = m.group(1).trim();
                if (!q.isEmpty() && !questiony(q)) {
                    return new Cmd(Type.PLAY, 0, q);
                }
            }
        }
        return null;
    }

    /** Nếu câu chứa từ đánh thức thì trả về phần sau nó (có thể rỗng), không thì null. */
    public static String afterWakeWord(String text, String wakeWords) {
        String p = plain(text);
        for (String w : wakeWords.split(",")) {
            String pw = plain(w);
            if (pw.isEmpty()) continue;
            int i = (" " + p + " ").indexOf(" " + pw + " ");     // khớp nguyên từ
            if (i < 0) continue;
            int wordsBefore = (p.substring(0, i) + " " + pw).trim().split("\\s+").length;
            // Đếm theo từ của câu gốc (bỏ các "từ" chỉ có dấu câu)
            StringBuilder sb = new StringBuilder();
            int k = 0;
            for (String tok : text.trim().split("\\s+")) {
                if (plain(tok).isEmpty()) { if (k >= wordsBefore) sb.append(tok).append(' '); continue; }
                k++;
                if (k > wordsBefore) sb.append(tok).append(' ');
            }
            return sb.toString().replaceAll("^[\\s,.!?;:]+", "").trim();
        }
        return null;
    }
}
