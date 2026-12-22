package vn.r1.troly;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.vosk.Model;
import org.vosk.Recognizer;

/**
 * Nhận từ đánh thức ngay trên loa bằng Vosk (mô hình tiếng Việt), không cần mạng, không cần khóa API.
 * Bộ nhận chỉ được phép nghe ra các cụm từ đánh thức hoặc "[unk]" (từ lạ), nên chạy nhẹ và ít nhận nhầm.
 * Không phụ thuộc Android: kiểm thử được trên máy tính với thư viện Vosk bản desktop.
 */
public final class WakeVosk {
    private final Recognizer rec;
    private final List<String[]> phrases = new ArrayList<>();
    private volatile float minConf;

    /**
     * @param phrases các cụm từ đánh thức (ví dụ "loa ơi"); từ không có trong mô hình sẽ bị bỏ qua
     * @param minConf độ chắc chắn tối thiểu 0..1 (cao = khó đánh thức nhầm hơn, nhưng phải nói rõ hơn)
     */
    public WakeVosk(Model model, List<String> phrases, float minConf) throws java.io.IOException { this(model, phrases, minConf, false); }

    /** strict = giữ cả các từ dễ lẫn làm từ nhiễu (khó đánh thức hơn): dùng lúc loa đang nói để không tự nghe nhầm giọng mình. */
    WakeVosk(Model model, List<String> phrases, float minConf, boolean strict) throws java.io.IOException {
        StringBuilder g = new StringBuilder("[");
        for (String p : phrases) {
            String n = norm(p);
            if (n.isEmpty()) continue;
            this.phrases.add(n.split(" "));
            g.append(jsonStr(n)).append(',');
        }
        // Từ nhiễu: câu nói thường bị "ép" thành các từ này thay vì thành từ đánh thức (thử với mô hình thật:
        // không có từ nhiễu thì 4/6 câu thường bị nhận nhầm; có từ nhiễu thì 0/24). Bỏ các từ nghe giống "loa"/"ơi".
        for (String w : FILLER.split(" ")) {
            if (w.isEmpty() || NEAR.contains(" " + w + " ") || (!strict && LIKE.contains(" " + w + " ")) || inPhrases(w)) continue;
            g.append(jsonStr(w)).append(',');
        }
        g.append("\"[unk]\"]");
        this.minConf = minConf;
        rec = new Recognizer(model, 16000f, g.toString());
        rec.setWords(true);
        try {   // báo kết quả nhanh sau khi ngừng nói (hàm có từ Vosk 0.3.47; bản cũ thì bỏ qua)
            Recognizer.class.getMethod("setEndpointerDelays", float.class, float.class, float.class).invoke(rec, 5.0f, 0.35f, 6.0f);
        } catch (Throwable ignored) { }
    }

    static final String FILLER = "và của có không được người một những cho này đã với các trong để khi thì như ra rồi đi về làm nói biết "
        + "muốn cần nên phải sẽ đang còn hay nhưng mà vì nếu thế nào gì đâu sao bao nhiêu ai ở đây đó kia nay mai hôm ngày giờ phút năm tháng "
        + "tôi bạn anh chị em ông bà cô chú con cháu mình nó họ chúng ta trời đẹp quá thật nghe xem mở bật tắt bài hát nhạc trôi xin chào "
        + "cám ơn cảm vâng dạ ừ à ạ nhé nha ô ôi a ừm kìa gà mèo chó nhà cửa xe đường nước cơm ăn uống ngủ học vui buồn tốt xấu nhỏ "
        + "to cao thấp mới cũ nhanh chậm nóng lạnh mưa nắng gió thời tiết tin tức hà nội sài gòn việt nam hai ba bốn sáu bảy tám chín";
    static final String NEAR = " là lại lá lo lời mười hơi tươi chơi vui lớn loại lắm la lòa ";

    /**
     * Từ mà mô hình hay nghe nhầm từ "loa ơi" thành (nhất là giọng trầm: "giờ người", "gòn người", "loa mưa"): để làm từ nhiễu thì chúng giành mất.
     * Đo với mô hình thật, 32 mẫu gọi / 39 đoạn nói thường: bỏ nhóm này + ngưỡng 0,75 bắt được 13 (trước 5), nhận nhầm vẫn 5.
     */
    static final String LIKE = " người gòn gà giờ ngày gì cô chó của mưa mới dạ cửa vì thì khi thế nhà quá nào ";

    /** Thanh "độ nhạy" 0,30–0,90 của người dùng -> ngưỡng thật cho bộ từ mới (mặc định 0,40 -> 0,75). */
    static float effective(float conf) { return 0.6f + 0.375f * conf; }

    /** Vừa có dấu hiệu giống từ đánh thức (kết quả tạm, chưa chắc): dùng để nối máy chủ trước cho nhanh. */
    boolean maybe() { return matchPartial(rec.getPartialResult(), phrases) != null; }

    private boolean inPhrases(String w) {
        for (String[] p : phrases) for (String x : p) if (x.equals(w)) return true;
        return false;
    }

    public void setMinConf(float c) { minConf = c; }

    /** Cho âm thanh PCM 16 kHz vào. Trả về cụm từ đánh thức nghe được, hoặc null. */
    public String feed(short[] pcm, int n) {
        if (!rec.acceptWaveForm(pcm, n)) return null;
        return match(rec.getResult(), phrases, minConf);
    }

    private int liveHits = 0;

    /**
     * Như feed() nhưng xem cả kết quả tạm: lúc loa đang nói không có khoảng lặng nên kết quả cuối đến rất trễ (~6 giây).
     * Cần cụm từ đứng yên trong 3 lần xem liên tiếp (~180 ms). Thử với mô hình thật, giọng gọi trộn lên tiếng loa: trễ ~1,1 giây, 0 nhận nhầm.
     */
    public String feedLive(short[] pcm, int n) {
        if (rec.acceptWaveForm(pcm, n)) { liveHits = 0; return match(rec.getResult(), phrases, minConf); }
        String hit = matchPartial(rec.getPartialResult(), phrases);
        liveHits = hit == null ? 0 : liveHits + 1;
        return liveHits >= 3 ? hit : null;
    }

    private static final Pattern PARTIAL = Pattern.compile("\"partial\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"");

    static String matchPartial(String json, List<String[]> phrases) {
        Matcher m = PARTIAL.matcher(json == null ? "" : json);
        if (!m.find()) return null;
        String t = " " + norm(m.group(1)) + " ";
        for (String[] p : phrases) if (t.contains(" " + join(p) + " ")) return join(p);
        return null;
    }

    public void reset() { rec.reset(); liveHits = 0; }

    public void close() { rec.close(); }

    // ------------------------------------------------------------------ phần thuần (kiểm thử được)

    static String norm(String s) {
        return Normalizer.normalize(s, Normalizer.Form.NFC).toLowerCase(new Locale("vi"))
                .replaceAll("[^\\p{L}\\p{N} ]", " ").replaceAll("\\s+", " ").trim();
    }

    private static String jsonStr(String s) { return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""; }

    private static final Pattern WORD = Pattern.compile(
            "\\{[^{}]*?\"conf\"\\s*:\\s*([0-9.eE+-]+)[^{}]*?\"word\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"[^{}]*\\}");

    /**
     * Đọc kết quả JSON của Vosk ({"result":[{"conf":..,"word":..},...],"text":"..."}) và tìm một cụm từ đánh thức
     * mà độ chắc chắn trung bình các từ đạt minConf. Trả về cụm từ, hoặc null.
     */
    static String match(String json, List<String[]> phrases, float minConf) {
        if (json == null) return null;
        List<String> words = new ArrayList<>();
        List<Float> confs = new ArrayList<>();
        Matcher m = WORD.matcher(json);
        while (m.find()) {
            confs.add(Float.parseFloat(m.group(1)));
            words.add(norm(m.group(2)));
        }
        for (String[] p : phrases) {
            for (int i = 0; i + p.length <= words.size(); i++) {
                boolean ok = true;
                float sum = 0;
                for (int k = 0; k < p.length; k++) {
                    if (!words.get(i + k).equals(p[k])) { ok = false; break; }
                    sum += confs.get(i + k);
                }
                if (ok && sum / p.length >= minConf) return join(p);
            }
        }
        return null;
    }

    private static String join(String[] p) {           // String.join chỉ có từ Android 8
        StringBuilder b = new StringBuilder();
        for (String w : p) { if (b.length() > 0) b.append(' '); b.append(w); }
        return b.toString();
    }

    static List<String[]> parsePhrases(List<String> phrases) {
        List<String[]> out = new ArrayList<>();
        for (String p : phrases) { String n = norm(p); if (!n.isEmpty()) out.add(n.split(" ")); }
        return out;
    }
}
