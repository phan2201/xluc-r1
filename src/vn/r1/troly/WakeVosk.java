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
     * 2.18.2: đo lại với 67 giọng (VIVOS…), gần / vang / ồn: hay nghe thành "và ơi", "hà ơi", "bà ơi" nên bỏ thêm nhóm thứ hai;
     * bắt được 19% → 66%. Bù lại chỉ nhận cụm ở đầu câu (xem match), nhận nhầm lúc nói thường không tăng (24 phút: 4 → 3).
     */
    static final String LIKE = " người gòn gà giờ ngày gì cô chó của mưa mới dạ cửa vì thì khi thế nhà quá nào "
        + "và hà ạ mà họ phải ra thời ôi à a hai ở bài về hay ai nói bà với hát cảm học mở ba nha mai ông ";

    /** Thanh "độ nhạy" 0,30–0,90 của người dùng -> ngưỡng thật cho bộ từ mới (mặc định 0,40 -> 0,60). */
    static float effective(float conf) { return 0.3f + 0.75f * conf; }

    /** Cụm nằm giữa câu dài (tivi, nói chuyện) thì phải rất chắc mới nhận. */
    static final float SURE = 0.95f;

    /** Vừa có dấu hiệu giống từ đánh thức (kết quả tạm, chưa chắc): dùng để nối máy chủ trước cho nhanh. */
    boolean maybe() { return matchPartial(rec.getPartialResult(), phrases) != null; }

    private boolean inPhrases(String w) {
        for (String[] p : phrases) for (String x : p) if (x.equals(w)) return true;
        return false;
    }

    public void setMinConf(float c) { minConf = c; }

    // Giữ 4 giây tiếng gần nhất để so với mẫu giọng; giờ của Vosk tính theo tổng số mẫu đã đưa vào (reset() không đưa về 0).
    private final short[] ring = new short[16000 * 4];
    private long fed = 0;
    volatile VoicePrint voice;
    volatile float voiceConf = .4f;

    private void keep(short[] pcm, int n) { for (int i = 0; i < n; i++) ring[(int) ((fed + i) % ring.length)] = pcm[i]; fed += n; }

    /** Đoạn tiếng từ a tới b (giây, theo giờ của Vosk); null nếu đã trôi khỏi bộ nhớ. */
    private short[] cut(double a, double b) {
        long s = Math.max(0, (long) (a * 16000)), e = Math.min(fed, (long) (b * 16000));
        if (e - s < 2000 || fed - s > ring.length) return null;
        short[] o = new short[(int) (e - s)];
        for (int i = 0; i < o.length; i++) o[i] = ring[(int) ((s + i) % ring.length)];
        return o;
    }

    private static final Pattern SPAN = Pattern.compile("\"end\"\\s*:\\s*([0-9.]+)[^{}]*?\"start\"\\s*:\\s*([0-9.]+)");

    /** Đoạn nói ngắn (1–4 từ, dưới 2 giây) trong kết quả; null nếu không phải. */
    private short[] shortSpeech(String json) {
        Matcher m = SPAN.matcher(json == null ? "" : json);
        double a = -1, b = 0;
        int n = 0;
        while (m.find()) { if (n++ == 0) a = Double.parseDouble(m.group(2)); b = Double.parseDouble(m.group(1)); }
        return n < 1 || n > 4 || b - a > 2 ? null : cut(a - .05, b + .05);
    }

    /** Dạy giọng: như feed() nhưng trả về đoạn tiếng của câu ngắn vừa nói xong (null = chưa xong / không hợp). */
    short[] feedSample(short[] pcm, int n) {
        keep(pcm, n);
        return rec.acceptWaveForm(pcm, n) ? shortSpeech(rec.getResult()) : null;
    }

    /** Cho âm thanh PCM 16 kHz vào. Trả về cụm từ đánh thức nghe được, hoặc null. */
    public String feed(short[] pcm, int n) {
        keep(pcm, n);
        if (!rec.acceptWaveForm(pcm, n)) return null;
        String r = rec.getResult(), hit = match(r, phrases, minConf, true);
        VoicePrint v = voice;
        if (hit != null || v == null || v.count() < 3) return hit;
        short[] seg = shortSpeech(r);
        return seg != null && v.like(seg, voiceConf) ? "giống giọng đã dạy" : null;
    }

    private int liveHits = 0;

    /**
     * Như feed() nhưng xem cả kết quả tạm: lúc loa đang nói không có khoảng lặng nên kết quả cuối đến rất trễ (~6 giây).
     * Cụm từ đứng yên trong 3 lần xem liên tiếp (~180 ms) thì chốt kết quả để lấy độ chắc chắn, rồi xem tiếng gọi có tách riêng không:
     * phải nổi hơn hẳn 0,4 giây trước và 0,4 giây sau nó. Trước 2.34 chỉ xem kết quả tạm: người trong nhà nói chuyện lúc loa đang trả lời
     * bị nhận thành gọi tên ~2 lần / phút. Đo lại với 60 giọng + tiếng loa: nhầm 2,1 → 0,1 lần / phút, gọi thật bắt được 23% → 38%.
     */
    public String feedLive(short[] pcm, int n) {
        keep(pcm, n);
        String json = null;
        if (rec.acceptWaveForm(pcm, n)) { liveHits = 0; json = rec.getResult(); }
        else {
            liveHits = matchPartial(rec.getPartialResult(), phrases) == null ? 0 : liveHits + 1;
            if (liveHits >= 3) { liveHits = 0; json = rec.getFinalResult(); }
        }
        double[] at = json == null ? null : span(json, phrases, minConf);
        if (at != null) { liveA = (long) (at[0] * 16000); liveB = (long) (at[1] * 16000); }
        if (liveB == 0 || fed < liveB + 6400) return null;
        long a = liveA, b = liveB;
        liveB = 0;
        double mid = level(a, b);
        return b - a < 19200 && mid >= ALONE * level(a - 6400, a - 800) && mid >= ALONE * level(b + 1600, b + 6400) ? "gọi tên" : null;
    }

    static final double ALONE = 1.6;
    private long liveA = 0, liveB = 0;

    /** Độ to của đoạn a..b (số mẫu tính từ đầu), trong phạm vi còn nhớ. */
    private double level(long a, long b) {
        a = Math.max(a, Math.max(0, fed - ring.length));
        b = Math.min(b, fed);
        double s = 0;
        for (long i = a; i < b; i++) { double x = ring[(int) (i % ring.length)]; s += x * x; }
        return b <= a ? 1 : Math.sqrt(s / (b - a) + 1);
    }

    private static final Pattern TIMED = Pattern.compile("\\{[^{}]*?\"conf\"\\s*:\\s*([0-9.eE+-]+)[^{}]*?\"end\"\\s*:\\s*([0-9.]+)[^{}]*?\"start\"\\s*:\\s*([0-9.]+)[^{}]*?\"word\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"[^{}]*\\}");

    /** Chỗ có cụm từ đánh thức đủ chắc (lần cuối trong câu): {bắt đầu, kết thúc} tính bằng giây; null nếu không có. */
    static double[] span(String json, List<String[]> phrases, float minConf) {
        List<Object[]> w = new ArrayList<>();
        Matcher m = TIMED.matcher(json);
        while (m.find()) w.add(new Object[]{norm(m.group(4)), Float.parseFloat(m.group(1)), Double.parseDouble(m.group(3)), Double.parseDouble(m.group(2))});
        for (int i = w.size() - 1; i >= 0; i--) for (String[] p : phrases) {
            if (i + p.length > w.size()) continue;
            boolean ok = true;
            float sum = 0;
            for (int k = 0; k < p.length && ok; k++) { ok = w.get(i + k)[0].equals(p[k]); sum += (Float) w.get(i + k)[1]; }
            if (ok && sum / p.length >= minConf) return new double[]{(Double) w.get(i)[2], (Double) w.get(i + p.length - 1)[3]};
        }
        return null;
    }

    private static final Pattern PARTIAL = Pattern.compile("\"partial\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"");

    static String matchPartial(String json, List<String[]> phrases) {
        Matcher m = PARTIAL.matcher(json == null ? "" : json);
        if (!m.find()) return null;
        String t = " " + norm(m.group(1)) + " ";
        for (String[] p : phrases) if (t.contains(" " + join(p) + " ")) return join(p);
        return null;
    }

    public void reset() { rec.reset(); liveHits = 0; liveB = 0; }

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
    static String match(String json, List<String[]> phrases, float minConf) { return match(json, phrases, minConf, false); }

    /** head = cụm phải ở đầu câu (nhiều nhất một từ lạ đứng trước), trừ khi rất chắc. */
    static String match(String json, List<String[]> phrases, float minConf, boolean head) {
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
                if (ok && sum / p.length >= (head && i > 1 ? Math.max(minConf, SURE) : minConf)) return join(p);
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
