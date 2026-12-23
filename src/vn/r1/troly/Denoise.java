package vn.r1.troly;

/**
 * Lọc tiếng nền đều (mưa, gió, ồn trắng do chính loa phát lúc đi ngủ) khỏi mic trước khi nhận từ đánh thức.
 * Trừ phổ: chia khung 32 ms, theo dõi mức thấp nhất của từng tần số trong ~1,5 giây gần nhất làm mức ồn, tần số nào chỉ có ồn thì hạ xuống.
 * Đo với tiếng mưa / giông của app át giọng gọi: ngang mức +3 dB 29% → 76%, −3 dB 0% → 29%. Lúc yên tĩnh thì đừng dùng (hơi méo giọng).
 */
final class Denoise {
    private static final int N = 512, H = 128, BINS = N / 2 + 1, SUB = 32, SUBS = 6;
    private static final double[] W = new double[N];
    static { for (int i = 0; i < N; i++) W[i] = Math.sqrt(.5 - .5 * Math.cos(2 * Math.PI * i / N)); }
    private final double[] in = new double[N], out = new double[N], re = new double[N], im = new double[N], pow = new double[BINS], cur = new double[BINS], noise = new double[BINS];
    private final double[][] mins = new double[SUBS][BINS];
    private int fill = 0, frame = 0;
    private final short[] ready = new short[H];

    Denoise() { for (double[] m : mins) java.util.Arrays.fill(m, 1e18); java.util.Arrays.fill(cur, 1e18); }

    /** Lọc tại chỗ, trễ 32 ms. */
    void process(short[] b, int n) {
        for (int i = 0; i < n; i++) {
            in[N - H + fill] = b[i];
            b[i] = ready[fill];
            if (++fill == H) { step(); fill = 0; }
        }
    }

    private void step() {
        for (int i = 0; i < N; i++) { re[i] = in[i] * W[i]; im[i] = 0; }
        VoicePrint.fft(re, im);
        for (int k = 0; k < BINS; k++) {
            double p = re[k] * re[k] + im[k] * im[k];
            pow[k] = frame < 4 ? p : .8 * pow[k] + .2 * p;                // 4 khung đầu chưa đủ tiếng: đừng tính vào mức ồn
            if (frame >= 6) cur[k] = Math.min(cur[k], pow[k]);
        }
        if (++frame % SUB == 0) {
            int s = frame / SUB % SUBS;
            System.arraycopy(cur, 0, mins[s], 0, BINS);
            java.util.Arrays.fill(cur, 1e18);
        }
        for (int k = 0; k < BINS; k++) {
            double m = cur[k];
            for (double[] x : mins) m = Math.min(m, x[k]);
            noise[k] = m > 1e17 ? 0 : m * 2;
            double g = Math.max(.12, Math.min(1, 1 - 1.6 * noise[k] / Math.max(pow[k], 1e-9)));
            re[k] *= g; im[k] *= g;
            if (k > 0 && k < N / 2) { re[N - k] *= g; im[N - k] *= g; }
        }
        for (int i = 0; i < N; i++) im[i] = -im[i];                       // biến đổi ngược bằng liên hợp
        VoicePrint.fft(re, im);
        for (int i = 0; i < N; i++) out[i] += re[i] / N * W[i] / 2;       // cửa sổ sin², chồng 4 lớp: tổng = 2
        for (int i = 0; i < H; i++) { double v = out[i]; ready[i] = (short) Math.max(-32768, Math.min(32767, Math.round(v))); }
        System.arraycopy(out, H, out, 0, N - H);
        java.util.Arrays.fill(out, N - H, N, 0);
        System.arraycopy(in, H, in, 0, N - H);
    }
}
