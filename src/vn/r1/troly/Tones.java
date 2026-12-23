package vn.r1.troly;

/** Âm báo tự tổng hợp cho lúc gọi trợ lý, lúc tạm biệt và báo thức. */
final class Tones {
    private Tones() { }
    static final int RATE = 22050;

    private static void note(float[] s, double at, double hz, double sec, double amp, double decay, double harm, double bend) {
        int o = (int) (at * RATE), n = (int) (sec * RATE);
        double p = 0;
        for (int i = 0; i < n && o + i < s.length; i++) {
            double t = i / (double) RATE, f = hz * (bend == 0 ? 1 : Math.pow(bend, t / sec));
            p += f / RATE;
            double e = Math.min(1, t / .004) * Math.exp(-decay * t) * Math.min(1, (sec - t) / .02);
            s[o + i] += (float) (amp * e * (Math.sin(2 * Math.PI * p) + harm * Math.sin(4 * Math.PI * p) + harm * .5 * Math.sin(6 * Math.PI * p)));
        }
    }

    /** Dạng sóng của một âm báo; null nếu không có mã này. */
    static short[] make(String id) {
        float[] s;
        switch (id == null ? "" : id) {
            // ---- gọi trợ lý
            case "ding": s = new float[(int) (RATE * .55)]; note(s, 0, 1318.5, .5, .5, 7, .25, 0); note(s, .09, 1975.5, .45, .42, 8, .2, 0); break;
            case "rise": s = new float[(int) (RATE * .42)]; note(s, 0, 587, .16, .45, 6, .3, 1.5); note(s, .14, 1174.7, .26, .5, 10, .3, 0); break;
            case "water": s = new float[(int) (RATE * .36)]; note(s, 0, 520, .11, .6, 14, 0, 2.6); note(s, .13, 760, .13, .5, 14, 0, 2.4); break;
            case "scifi": s = new float[(int) (RATE * .5)]; note(s, 0, 300, .22, .3, 2, .7, 4); note(s, .2, 1200, .08, .35, 4, .5, 0); note(s, .3, 1600, .16, .35, 8, .5, 0); break;
            case "harp": { s = new float[(int) (RATE * .95)]; double[] h = {523.3, 659.3, 784, 1046.5, 1318.5}; for (int i = 0; i < 5; i++) note(s, i * .065, h[i], .65, .34, 5, .3, 0); break; }
            case "marimba": s = new float[(int) (RATE * .5)]; note(s, 0, 784, .25, .6, 16, .15, 0); note(s, .1, 1046.5, .25, .6, 16, .15, 0); note(s, .2, 1318.5, .28, .6, 14, .15, 0); break;
            // ---- tạm biệt
            case "harpdown": { s = new float[(int) (RATE * 1.2)]; double[] h = {1318.5, 1046.5, 784, 659.3, 523.3}; for (int i = 0; i < 5; i++) note(s, i * .09, h[i], .8, .32, 4.5, .3, 0); break; }
            case "fall": s = new float[(int) (RATE * .5)]; note(s, 0, 1046.5, .2, .45, 6, .3, .72); note(s, .17, 523.3, .32, .5, 8, .3, 0); break;
            case "drop": s = new float[(int) (RATE * .3)]; note(s, 0, 1300, .2, .6, 10, 0, .35); break;
            case "bow": s = new float[(int) (RATE * 1.5)]; note(s, 0, 784, .5, .4, 4, .2, 0); note(s, .22, 659.3, .5, .4, 4, .2, 0); note(s, .46, 523.3, 1, .45, 3, .2, 0); note(s, .46, 392, 1, .25, 3, .2, 0); break;
            // ---- báo thức
            case "birdsong": { Ambient.Src b = Ambient.make("birds"); int n = RATE * 9; s = new float[n]; double p = 0; float a = 0, c = b.next(); for (int i = 0; i < n; i++) { p += Ambient.RATE / (double) RATE; while (p >= 1) { a = c; c = b.next(); p -= 1; } s[i] = (float) (a + (c - a) * p) * 2.6f; } break; }
            case "morning": { s = new float[(int) (RATE * 7.2)]; double[] h = {392, 523.3, 659.3, 784, 659.3, 784, 1046.5, 784, 880, 1046.5, 1318.5, 1046.5}; for (int i = 0; i < h.length; i++) { note(s, i * .5, h[i], 1.5, .16 + .02 * i, 2.4, .25, 0); if (i % 4 == 0) note(s, i * .5, h[i] / 2, 2, .16, 1.6, .3, 0); } break; }
            case "marimbas": { s = new float[(int) (RATE * 3.4)]; double[] h = {784, 1046.5, 1318.5, 1046.5, 784, 1046.5, 1568, 1318.5}; for (int r = 0; r < 2; r++) for (int i = 0; i < 8; i++) note(s, r * 1.7 + i * .17, h[i], .3, .5, 13, .15, 0); break; }
            case "rooster": { s = new float[(int) (RATE * 2.4)]; note(s, 0, 560, .16, .4, .6, .9, 1.15); note(s, .22, 700, .14, .4, .6, .9, 1.1); note(s, .42, 820, .2, .42, .6, .9, 1.2); note(s, .68, 1080, 1.1, .46, .5, .9, .55); break; }
            case "radar": { s = new float[(int) (RATE * 3.2)]; for (int r = 0; r < 4; r++) for (int i = 0; i < 3; i++) note(s, r * .8 + i * .11, 1174.7 + i * 220, .1, .5, 5, .3, 0); break; }
            default: return null;
        }
        float m = .01f;
        for (float x : s) m = Math.max(m, Math.abs(x));
        short[] o = new short[s.length];
        for (int i = 0; i < o.length; i++) o[i] = (short) (s[i] / m * 13500);
        return o;
    }
}
