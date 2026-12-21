package vn.r1.troly;

/**
 * Tự khuếch đại tiếng mic trước khi nhận từ đánh thức: nói nhỏ / đứng xa thì tăng tiếng lên (tối đa maxGain lần),
 * nói to thì giữ nguyên, không để vỡ tiếng. Mic của R1 thu khá nhỏ nên trước đây phải nói to "loa ơi" mới nhận.
 */
final class Agc {
    static final int TARGET = 3500;        // mức tiếng mong muốn (RMS) khi có người nói
    private final float maxGain;
    private float env = 0f, gain = 1f;

    Agc(float maxGain) { this.maxGain = Math.max(1f, maxGain); }

    float gain() { return gain; }

    static int rms(short[] b, int n) {
        if (n <= 0) return 0;
        double s = 0;
        for (int i = 0; i < n; i++) s += (double) b[i] * b[i];
        return (int) Math.sqrt(s / n);
    }

    /** Khuếch đại tại chỗ. */
    void process(short[] b, int n) {
        if (maxGain <= 1f) return;
        int r = rms(b, n);
        env = r > env ? 0.6f * env + 0.4f * r : 0.97f * env + 0.03f * r;   // lên nhanh, xuống chậm
        float want = env < 30 ? gain : Math.max(1f, Math.min(maxGain, TARGET / env));
        gain += (want - gain) * (want < gain ? 0.5f : 0.15f);               // giảm nhanh khi to để không vỡ tiếng
        if (gain <= 1.01f) return;
        for (int i = 0; i < n; i++) {
            int v = Math.round(b[i] * gain);
            b[i] = (short) (v > 32767 ? 32767 : v < -32768 ? -32768 : v);
        }
    }
}
