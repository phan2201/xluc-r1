package vn.r1.troly;

/**
 * Giải mã ALAC (Apple Lossless) 16 bit cho AirPlay. Viết lại bằng Java theo cách làm của bộ giải mã David Hammerton (2005, giấy phép MIT)
 * và mã nguồn ALAC Apple công bố (Apache 2.0). Thông số lấy từ dòng "a=fmtp:" của máy phát.
 */
final class Alac {
    final int frames, rate, channels;
    private final int bits, historyMult, initHistory, kMod;
    private byte[] b;
    private int pos, end;                               // vị trí tính theo bit
    private final int[] err, a, c;

    /** fmtp: "96 352 0 16 40 10 14 2 255 0 0 44100". */
    Alac(String fmtp) throws Exception {
        String[] f = fmtp.trim().split("\\s+");
        if (f.length < 12) throw new Exception("fmtp lạ: " + fmtp);
        frames = Integer.parseInt(f[1]);
        bits = Integer.parseInt(f[3]);
        historyMult = Integer.parseInt(f[4]);
        initHistory = Integer.parseInt(f[5]);
        kMod = Integer.parseInt(f[6]);
        channels = Integer.parseInt(f[7]);
        rate = Integer.parseInt(f[11]);
        if (frames < 1 || frames > 16384 || bits != 16 || channels < 1 || channels > 2) throw new Exception("ALAC không hỗ trợ: " + fmtp);
        err = new int[frames]; a = new int[frames]; c = new int[frames];
    }

    private int bit() { if (pos >= end) throw new IllegalStateException("thiếu dữ liệu"); int v = b[pos >> 3] >> (7 - (pos & 7)) & 1; pos++; return v; }
    private int read(int n) {
        if (n == 0) return 0;
        if (pos + n > end) throw new IllegalStateException("thiếu dữ liệu");
        long v = 0;
        int p = pos >> 3, got = -(pos & 7);
        while (got < n) { v = v << 8 | b[p++] & 255; got += 8; }
        pos += n;
        return (int) (v >> (got - n) & (n == 32 ? 0xffffffffL : (1L << n) - 1));
    }

    private int value(int size, int k, int mask) {
        int x = 0;
        while (x <= 8 && bit() == 1) x++;
        if (x > 8) return read(size);
        if (k != 1) {
            int extra = read(k);
            x *= (1 << k) - 1 & mask;
            if (extra > 1) x += extra - 1; else pos--;
        }
        return x;
    }

    private void rice(int n, int size, int mult) {
        int history = initHistory, sign = 0, mask = (1 << kMod) - 1;
        for (int i = 0; i < n; i++) {
            int k = 31 - Integer.numberOfLeadingZeros((history >> 9) + 3);
            k = Math.min(k, kMod);
            int v = value(size, k, -1) + sign;
            err[i] = (v & 1) != 0 ? -((v + 1) >>> 1) : v >>> 1;
            sign = 0;
            history += v * mult - (history * mult >> 9);
            if (v > 0xffff) history = 0xffff;
            if (history < 128 && i + 1 < n) {
                sign = 1;
                k = Integer.numberOfLeadingZeros(history) + (history + 16) / 64 - 24;
                int zeros = value(16, k, mask);
                if (zeros > 0) { if (i + zeros >= n) zeros = n - 1 - i; java.util.Arrays.fill(err, i + 1, i + 1 + zeros, 0); i += zeros; }
                if (zeros > 0xffff) sign = 0;
                history = 0;
            }
        }
    }

    private static int ext(int v, int bits) { return v << 32 - bits >> 32 - bits; }

    private static void predict(int[] e, int[] o, int n, int size, int[] coef, int num, int q) {
        o[0] = e[0];
        if (n <= 1) return;
        if (num == 0) { System.arraycopy(e, 1, o, 1, n - 1); return; }
        if (num == 31) { for (int i = 1; i < n; i++) o[i] = ext(o[i - 1] + e[i], size); return; }
        for (int i = 1; i <= num && i < n; i++) o[i] = ext(o[i - 1] + e[i], size);
        for (int i = num + 1, s = 0; i < n; i++, s++) {
            int sum = 0, ev = e[i], base = o[s];
            for (int j = 0; j < num; j++) sum += (o[s + num - j] - base) * coef[j];
            o[i] = ext(((1 << q - 1) + sum >> q) + base + ev, size);
            if (ev != 0) {
                int dir = ev > 0 ? 1 : -1;
                for (int p = num - 1; p >= 0 && ev * dir > 0; p--) {
                    int v = base - o[s + num - p], sg = Integer.signum(v) * dir;
                    coef[p] = (short) (coef[p] - sg);
                    v *= sg;
                    ev -= (v >> q) * (num - p);
                }
            }
        }
    }

    private void channel(int n, int size, int type, int q, int mult, int[] coef, int num, int[] o) {
        rice(n, size, mult * historyMult / 4);
        if (type != 0) { predict(err, o, n, size, coef, 31, 0); System.arraycopy(o, 0, err, 0, n); }
        predict(err, o, n, size, coef, num, q);
    }

    /** Giải mã một gói; trả về số khung đã ghi vào out (xen kẽ trái phải, luôn 2 kênh). */
    int decode(byte[] in, int off, int len, short[] out) {
        b = in; pos = off * 8; end = (off + len) * 8;
        int ch = read(3) + 1, n = frames;
        if (ch > 2) throw new IllegalStateException("số kênh lạ");
        read(16);
        boolean hasSize = bit() == 1;
        int shift8 = read(2);
        boolean raw = bit() == 1;
        if (hasSize) n = read(32);
        if (n < 0 || n > frames || shift8 != 0) throw new IllegalStateException("gói hỏng");
        if (raw) {
            for (int i = 0; i < n; i++) { a[i] = (short) read(16); if (ch == 2) c[i] = (short) read(16); }
            for (int i = 0; i < n; i++) { out[2 * i] = (short) a[i]; out[2 * i + 1] = (short) (ch == 2 ? c[i] : a[i]); }
            return n;
        }
        int size = 16 + ch - 1, ms = read(8), mw = read(8);
        int[] type = new int[ch], q = new int[ch], mult = new int[ch], num = new int[ch];
        int[][] coef = new int[ch][32];
        for (int k = 0; k < ch; k++) {
            type[k] = read(4); q[k] = read(4); mult[k] = read(3); num[k] = read(5);
            for (int i = 0; i < num[k]; i++) coef[k][i] = (short) read(16);
        }
        channel(n, size, type[0], q[0], mult[0], coef[0], num[0], a);
        if (ch == 2) channel(n, size, type[1], q[1], mult[1], coef[1], num[1], c);
        for (int i = 0; i < n; i++) {
            int l = a[i], r = l;
            if (ch == 2) { r = c[i]; if (mw != 0) { int d = r; r = l - (d * mw >> ms); l = r + d; } }
            out[2 * i] = (short) l; out[2 * i + 1] = (short) r;
        }
        return n;
    }
}
