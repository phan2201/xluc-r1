package vn.r1.troly;

/**
 * Nhận ra lúc người dùng nói / dứt lời theo mức tiếng của từng khung, tự thích nghi với tiếng ồn nền (tivi, quạt) và độ to của giọng.
 * Trước đây dùng một ngưỡng cố định: chỗ ồn hơn ngưỡng thì loa tưởng người dùng nói mãi, chờ rất lâu mới trả lời.
 */
final class Vad {
    private final int min;
    private double noise = -1, peak = 0;

    Vad(int min) { this.min = min; }

    boolean speech(int lv) {
        if (noise < 0) noise = Math.min(lv, min);                 // có thể nói ngay từ khung đầu: không coi đó là tiếng ồn
        boolean s = lv > threshold();
        if (s) { noise = Math.min(noise * 1.006 + 0.5, lv); peak = Math.max(peak * 0.997, lv); }
        else noise = noise * 0.9 + lv * 0.1;
        return s;
    }

    double threshold() { return Math.max(min, Math.max(noise * 2.2, peak * 0.15)); }

    /**
     * Phải im bao lâu mới coi là nói xong. Mới nói được một hai chữ ("mở bài…", "ờ…") thì chờ thêm: người ta hay ngừng để nghĩ ở đó.
     * Trước 2.34 là 660 / 1000 / 1500: hay chốt câu lúc người dùng còn đang nói.
     */
    static int endSilence(String speed, int speechMs) {
        int base = "careful".equals(speed) ? 2000 : "ultra".equals(speed) ? 800 : 1200;
        return speechMs < 1100 ? base + 300 : base;
    }

    /** Một câu nói dài nhất ở chế độ Claude / AI miễn phí (trước 2.39 là 12 giây: nói dài bị cắt ngang). */
    static final int RECORD_MAX = 30000;

    /** Cho chế độ Claude / AI miễn phí (loa tự ghi câu nói rồi gửi đi nhận dạng). */
    static int recordSilence(String speed) { return "careful".equals(speed) ? 1800 : "ultra".equals(speed) ? 800 : 1200; }
}
