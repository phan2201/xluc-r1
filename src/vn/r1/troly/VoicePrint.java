package vn.r1.troly;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Mẫu giọng gọi loa của chính người dùng: vài lần nói "loa ơi" đổi thành chuỗi đặc trưng phổ (MFCC 12 chiều, bỏ mức to nhỏ), so bằng DTW.
 * Bộ nhận dạng hay nghe "loa ơi" thành "và ơi", "ta ơi"…; đoạn nói ngắn nào không khớp chữ mà giống mẫu thì vẫn tính là gọi.
 * Đo với 67 giọng tổng hợp: chỉ khớp chữ 67%, thêm mẫu giọng 88%, nhầm khoảng 2% số đoạn nói ngắn khác.
 */
final class VoicePrint {
    static final int DIM = 12, MAX = 8;
    private static final int WIN = 400, HOP = 160, FFT = 512, MEL = 26;
    private static final double[] HAM = new double[WIN];
    private static final double[][] FILTER = new double[MEL][FFT / 2 + 1], DCT = new double[DIM][MEL];
    static {
        for (int i = 0; i < WIN; i++) HAM[i] = .54 - .46 * Math.cos(2 * Math.PI * i / (WIN - 1));
        double a = mel(80), z = mel(7600);
        int[] b = new int[MEL + 2];
        for (int i = 0; i < b.length; i++) b[i] = (int) Math.floor((FFT + 1) * 700 * (Math.pow(10, (a + (z - a) * i / (MEL + 1)) / 2595) - 1) / 16000);
        for (int m = 0; m < MEL; m++) {
            for (int k = b[m]; k < b[m + 1]; k++) FILTER[m][k] = (k - b[m]) / (double) Math.max(1, b[m + 1] - b[m]);
            for (int k = b[m + 1]; k < b[m + 2]; k++) FILTER[m][k] = (b[m + 2] - k) / (double) Math.max(1, b[m + 2] - b[m + 1]);
        }
        for (int c = 0; c < DIM; c++) for (int m = 0; m < MEL; m++) DCT[c][m] = Math.sqrt(2.0 / MEL) * Math.cos(Math.PI * (c + 1) * (2 * m + 1) / (2.0 * MEL));
    }
    private static double mel(double f) { return 2595 * Math.log10(1 + f / 700); }

    static void fft(double[] re, double[] im) {
        int n = re.length;
        for (int i = 1, j = 0; i < n; i++) {
            int bit = n >> 1;
            for (; (j & bit) != 0; bit >>= 1) j ^= bit;
            j ^= bit;
            if (i < j) { double t = re[i]; re[i] = re[j]; re[j] = t; t = im[i]; im[i] = im[j]; im[j] = t; }
        }
        for (int len = 2; len <= n; len <<= 1) {
            double wr = Math.cos(-2 * Math.PI / len), wi = Math.sin(-2 * Math.PI / len);
            for (int i = 0; i < n; i += len) {
                double cr = 1, ci = 0;
                for (int k = 0; k < len / 2; k++) {
                    int p = i + k, q = p + len / 2;
                    double xr = re[q] * cr - im[q] * ci, xi = re[q] * ci + im[q] * cr;
                    re[q] = re[p] - xr; im[q] = im[p] - xi; re[p] += xr; im[p] += xi;
                    double t = cr * wr - ci * wi; ci = cr * wi + ci * wr; cr = t;
                }
            }
        }
    }

    /** Đặc trưng của đoạn tiếng 16 kHz; null nếu ngắn quá. */
    static float[][] features(short[] x) {
        int n = 1 + (x.length - WIN) / HOP;
        if (x.length < WIN || n < 12) return null;
        double[][] c = new double[n][DIM];
        double[] re = new double[FFT], im = new double[FFT], lm = new double[MEL];
        for (int f = 0; f < n; f++) {
            java.util.Arrays.fill(re, 0); java.util.Arrays.fill(im, 0);
            for (int i = 0; i < WIN; i++) { int k = f * HOP + i; re[i] = (x[k] - (k > 0 ? .97 * x[k - 1] : 0)) * HAM[i]; }
            fft(re, im);
            for (int m = 0; m < MEL; m++) { double s = 0; for (int k = 0; k <= FFT / 2; k++) if (FILTER[m][k] != 0) s += FILTER[m][k] * (re[k] * re[k] + im[k] * im[k]); lm[m] = Math.log(s + 1e3); }
            for (int d = 0; d < DIM; d++) for (int m = 0; m < MEL; m++) c[f][d] += DCT[d][m] * lm[m];
        }
        float[][] o = new float[n][DIM];
        for (int d = 0; d < DIM; d++) {
            double s = 0, q = 0;
            for (int f = 0; f < n; f++) s += c[f][d];
            s /= n;
            for (int f = 0; f < n; f++) q += (c[f][d] - s) * (c[f][d] - s);
            q = Math.sqrt(q / n) + 1e-6;
            for (int f = 0; f < n; f++) o[f][d] = (float) ((c[f][d] - s) / q);
        }
        return o;
    }

    static final double FAR = 99;

    /** Khoảng cách DTW trung bình mỗi bước; hai đoạn dài ngắn quá khác nhau thì coi như không giống. */
    static double distance(float[][] a, float[][] b) {
        int n = a.length, m = b.length;
        if (Math.max(n, m) > 2.2 * Math.min(n, m)) return FAR;
        double[] p = new double[m + 1], q = new double[m + 1];
        java.util.Arrays.fill(p, 1e9);
        p[0] = 0;
        for (int i = 0; i < n; i++) {
            q[0] = 1e9;
            for (int j = 0; j < m; j++) {
                double s = 0;
                for (int k = 0; k < DIM; k++) { double t = a[i][k] - b[j][k]; s += t * t; }
                q[j + 1] = Math.sqrt(s) + Math.min(p[j], Math.min(p[j + 1], q[j]));
            }
            double[] t = p; p = q; q = t;
        }
        return p[m] / (n + m);
    }

    private final List<float[][]> samples = new ArrayList<>();
    private double spread = 0;

    VoicePrint() { }

    VoicePrint(List<float[][]> s) { samples.addAll(s); measure(); }

    /** Bỏ các mẫu lạc loài (ho, nói nhầm); null nếu còn dưới 3 mẫu giống nhau. */
    static VoicePrint clean(List<float[][]> s) {
        List<float[][]> l = new ArrayList<>(s);
        while (l.size() >= 3) {
            int bad = -1; double worst = 2.1;
            for (int i = 0; i < l.size(); i++) {
                double b = FAR;
                for (int j = 0; j < l.size(); j++) if (j != i) b = Math.min(b, distance(l.get(i), l.get(j)));
                if (b > worst) { worst = b; bad = i; }
            }
            if (bad < 0) return new VoicePrint(l);
            l.remove(bad);
        }
        return null;
    }

    int count() { return samples.size(); }

    /** Độ khác nhau thường gặp giữa các mẫu (trung vị khoảng cách tới mẫu gần nhất). */
    private void measure() {
        List<Double> d = new ArrayList<>();
        for (float[][] a : samples) { double b = FAR; for (float[][] c : samples) if (c != a) b = Math.min(b, distance(a, c)); d.add(b); }
        Collections.sort(d);
        spread = d.isEmpty() ? FAR : d.size() % 2 == 1 ? d.get(d.size() / 2) : (d.get(d.size() / 2 - 1) + d.get(d.size() / 2)) / 2;
    }
    double spread() { return spread; }

    /** Ngưỡng: theo độ đều của chính người nói, không quá trần; trần theo thanh độ nhạy (0,40 → 1,8). */
    double limit(float conf) { return Math.min(spread * 1.3, 2.0 - .5 * conf); }

    boolean like(short[] seg, float conf) { return samples.size() >= 3 && score(seg) < limit(conf); }

    double score(short[] seg) {
        float[][] f = features(seg);
        double b = FAR;
        if (f != null) for (float[][] s : samples) b = Math.min(b, distance(f, s));
        return b;
    }

    // ------------------------------------------------------------------ lưu

    void save(File f) throws Exception {
        JSONArray a = new JSONArray();
        for (float[][] s : samples) { JSONArray r = new JSONArray(); for (float[] v : s) for (float x : v) r.put(Math.round(x * 1000)); a.put(r); }
        File t = new File(f.getPath() + ".tmp");
        java.io.FileOutputStream o = new java.io.FileOutputStream(t);
        try { o.write(new JSONObject().put("v", 1).put("samples", a).toString().getBytes("UTF-8")); } finally { o.close(); }
        if (!t.renameTo(f)) { f.delete(); t.renameTo(f); }
    }

    static VoicePrint load(File f) {
        VoicePrint p = new VoicePrint();
        if (!f.exists()) return p;
        try {
            JSONArray a = new JSONObject(new String(Sounds.read(new java.io.FileInputStream(f), 2 << 20), "UTF-8")).getJSONArray("samples");
            for (int i = 0; i < a.length() && i < MAX; i++) {
                JSONArray r = a.getJSONArray(i);
                float[][] s = new float[r.length() / DIM][DIM];
                for (int k = 0; k < s.length * DIM; k++) s[k / DIM][k % DIM] = r.getInt(k) / 1000f;
                if (s.length >= 12) p.samples.add(s);
            }
            p.measure();
        } catch (Exception e) { L.e("Mẫu giọng gọi", e); }
        return p;
    }
}
