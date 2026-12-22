package vn.r1.troly;

import android.media.audiofx.Visualizer;

/** Nghe âm thanh loa đang phát (mọi nguồn: nhạc, giọng trợ lý, Bluetooth, DLNA) để đèn chạy theo: phổ 8 dải, nhịp trống, mức to nhỏ. */
final class LedEar {
    static final int SIZE = 512;
    private static final int[] EDGE = {1, 2, 4, 7, 12, 21, 38, 70, 130};        // ranh giới 8 dải (ô phổ, mỗi ô ~86 Hz)
    private Visualizer viz;
    private byte[] fft;
    private boolean failed = false;
    private final double[] peak = new double[8];
    private double bassAvg = 0, histAt = 0, clock = 0, quiet = 0;
    final LedArt.Ear ear = new LedArt.Ear();

    boolean running() { return viz != null; }
    boolean failed() { return failed; }

    void start() {
        if (viz != null || failed) return;
        try {
            Visualizer v = new Visualizer(0);
            v.setEnabled(false);
            int[] r = Visualizer.getCaptureSizeRange();
            v.setCaptureSize(Math.max(r[0], Math.min(r[1], SIZE)));
            fft = new byte[v.getCaptureSize()];
            v.setEnabled(true);
            viz = v;
        } catch (Throwable e) { failed = true; L.i("Đèn theo nhạc: loa không cho nghe âm thanh đang phát (" + e.getMessage() + "), dùng nhịp giả lập"); }
    }

    void stop() {
        Visualizer v = viz;
        viz = null;
        if (v != null) try { v.setEnabled(false); v.release(); } catch (Throwable ignored) { }
    }

    /** Cập nhật cho một khung hình. playing = có nhạc (chỉ dùng khi phải giả lập). */
    void update(double dt, boolean playing) {
        Visualizer v = viz;
        boolean ok = false;
        if (v != null) try { ok = v.getFft(fft) == Visualizer.SUCCESS; } catch (Throwable e) { stop(); failed = true; }
        if (ok) feed(fft, dt);
        else if (failed && playing) fake(dt);
        else feed(new byte[SIZE], dt);
    }

    /** Im lặng bao lâu rồi (giây). */
    double quiet() { return quiet; }

    /** Phân tích một khung phổ (định dạng Visualizer.getFft: cặp thực / ảo). */
    void feed(byte[] f, double dt) {
        int bins = f.length / 2;
        double[] m = new double[8];
        double total = 0;
        for (int b = 0; b < 8; b++) {
            int lo = Math.max(1, EDGE[b] * bins / (SIZE / 2)), hi = Math.max(lo + 1, Math.min(bins, EDGE[b + 1] * bins / (SIZE / 2)));
            double s = 0;
            for (int k = lo; k < hi; k++) s = Math.max(s, Math.hypot(f[2 * k], f[2 * k + 1]));
            m[b] = s;
            total = Math.max(total, s);
        }
        quiet = total < 3 ? quiet + dt : 0;
        for (int b = 0; b < 8; b++) {
            peak[b] = Math.max(8, Math.max(m[b], peak[b] * Math.exp(-dt / 5)));         // tự chỉnh theo độ to của bài: nhạc nhỏ vẫn nhảy hết cỡ
            glide(ear.band, b, total < 3 ? 0 : Math.pow(m[b] / peak[b], 1.3), dt);
        }
        double bass = Math.max(m[0], m[1]);
        step(dt);
        if (total >= 3 && bass > bassAvg * 1.28 && bass > Math.max(peak[0], peak[1]) * .45 && ear.beatAge > .22) hit();
        bassAvg += (bass - bassAvg) * Math.min(1, dt / .6);
        mixdown();
    }

    private static void glide(double[] a, int i, double to, double dt) { a[i] += (to - a[i]) * (to > a[i] ? Math.min(1, dt * 28) : Math.min(1, dt * 7)); }

    private void step(double dt) { ear.beat *= Math.exp(-dt * 5); ear.beatAge += dt; clock += dt; }
    private void hit() { ear.beat = 1; ear.beatAge = 0; ear.beats = (ear.beats + 1) % 100000; }

    private void mixdown() {
        double[] b = ear.band;
        ear.bass = Math.max(b[0], b[1]);
        ear.mid = (b[2] + b[3] + b[4]) / 3;
        ear.treb = (b[5] + b[6] + b[7]) / 3;
        ear.level = Math.min(1, ear.bass * .45 + ear.mid * .4 + ear.treb * .25);
        if (clock - histAt >= .04) {
            histAt = clock;
            System.arraycopy(ear.hist, 0, ear.hist, 1, ear.hist.length - 1);
        }
        ear.hist[0] = ear.level;
    }

    /** Không nghe được âm thanh: nhịp 118 lần / phút, phổ lượn sóng. */
    private void fake(double dt) {
        quiet = 0;
        step(dt);
        if (ear.beatAge > 60 / 118.0) hit();
        for (int i = 0; i < 8; i++) glide(ear.band, i, LedArt.cl(.25 + .5 * LedArt.noise(clock * (2 + i * .4), i) + (i < 2 ? .5 * ear.beat : 0)), dt);
        mixdown();
    }

    /** Lúc nghe người dùng nói: mức theo mic. */
    static double mic(int rms) { return LedArt.cl((Math.log10(Math.max(30, rms)) - 2.1) / 1.6); }

    void setLevel(double lv, double dt) {
        step(dt);
        double[] one = {ear.level};
        glide(one, 0, lv, dt);
        ear.level = one[0];
        if (clock - histAt >= .04) { histAt = clock; System.arraycopy(ear.hist, 0, ear.hist, 1, ear.hist.length - 1); }
        ear.hist[0] = ear.level;
    }
}
