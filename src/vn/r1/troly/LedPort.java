package vn.r1.troly;

import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;

/**
 * Ghi khung hình ra đèn của R1: /sys/class/leds/multi_leds0/led_color nhận "mặt-nạ-hex rrggbb".
 * Bit 0–14 = 15 bóng RGB ở đế, bit 15–38 = 24 bóng trắng ở vành (mức sáng = ba kênh bằng nhau).
 * Phần cứng và quyền ghi (tài khoản shell ghi được, app thường bị SELinux chặn) theo tài liệu đo trên loa thật của
 * TriTue2011/assist-phicom-R1 (MIT) và sagan/r1-helper. Chỉ ghi những bóng đổi màu, gộp các bóng cùng màu vào một lần ghi.
 */
final class LedPort {
    static final String PATH = "/sys/class/leds/multi_leds0/led_color";
    /** Khung hình: 15 x RGB rồi 24 mức trắng. */
    static final int FRAME = LedArt.BASE * 3 + LedArt.RIM;
    private static final int LEDS = LedArt.BASE + LedArt.RIM;

    private final String path;
    private OutputStream out;
    private final int[] now = new int[LEDS];
    private int writes = 0;

    LedPort(String path) throws IOException {
        this.path = path;
        if (!new java.io.File(path).exists()) throw new IOException("không thấy đèn " + path);
        out = new FileOutputStream(path);
        java.util.Arrays.fill(now, -1);
    }

    /** Màu 24-bit của bóng n trong khung hình. */
    static int color(byte[] f, int n) {
        if (n < LedArt.BASE) return (f[n * 3] & 255) << 16 | (f[n * 3 + 1] & 255) << 8 | f[n * 3 + 2] & 255;
        int v = f[LedArt.BASE * 3 + n - LedArt.BASE] & 255;
        return v << 16 | v << 8 | v;
    }

    static byte[] line(long mask, int rgb) {
        StringBuilder b = new StringBuilder(Long.toHexString(mask)).append(' ');
        for (int s = 20; s >= 0; s -= 4) b.append("0123456789abcdef".charAt(rgb >> s & 15));
        String x = b.append('\n').toString();
        byte[] o = new byte[x.length()];
        for (int i = 0; i < o.length; i++) o[i] = (byte) x.charAt(i);
        return o;
    }

    /** Các lần ghi cần có để chuyển sang khung hình mới; đế và vành không gộp chung (hai loại bóng khác nhau). */
    static java.util.List<long[]> diff(int[] now, byte[] f) {
        java.util.List<long[]> l = new java.util.ArrayList<>();
        long done = 0;
        for (int i = 0; i < LEDS; i++) {
            if ((done >> i & 1) != 0) continue;
            int c = color(f, i);
            if (c == now[i]) continue;
            long m = 0;
            int end = i < LedArt.BASE ? LedArt.BASE : LEDS;
            for (int j = i; j < end; j++) if (color(f, j) == c && now[j] != c) m |= 1L << j;
            done |= m;
            l.add(new long[]{m, c});
        }
        return l;
    }

    /** Hiện khung hình; full = ghi lại mọi bóng (phòng dịch vụ khác của loa vừa đổi đèn). */
    void show(byte[] f, boolean full) throws IOException {
        if (full) java.util.Arrays.fill(now, -1);
        for (long[] w : diff(now, f)) {
            out.write(line(w[0], (int) w[1]));
            if (++writes >= 50000) { out.close(); out = new FileOutputStream(path); writes = 0; }
        }
        for (int i = 0; i < LEDS; i++) now[i] = color(f, i);
    }

    void close() { try { out.close(); } catch (IOException ignored) { } }
}
