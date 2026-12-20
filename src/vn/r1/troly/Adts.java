package vn.r1.troly;

import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Đổi file M4A chia đoạn (fragmented MP4 / DASH, kiểu YouTube trả về) thành luồng AAC ADTS, ngay khi đang tải.
 * Trình phát của Android 5.1 không mở được M4A chia đoạn (lỗi 1,-2147483648, đã thử trên máy ảo 5.1),
 * nhưng phát AAC ADTS rất ổn (giống radio). Chỉ ghép lại các khung AAC có sẵn, không giải mã nên tốn rất ít CPU.
 */
final class Adts {
    private Adts() { }

    /** Cấu hình âm thanh lấy từ hộp esds trong moov. */
    static final class Cfg {
        int objectType = 2, freqIndex = 4, channels = 2;   // mặc định AAC-LC 44,1 kHz stereo
        long defaultSampleSize = 0;                         // từ trex
    }

    /** Có phải MP4 chia đoạn không (nhìn các hộp ở phần đầu file). */
    static boolean isFragmented(byte[] head, int len) {
        int i = 0;
        while (i + 8 <= len) {
            long size = u32(head, i);
            String type = new String(head, i + 4, 4, java.nio.charset.Charset.forName("ISO-8859-1"));
            if (type.equals("moof") || type.equals("sidx") || type.equals("styp")) return true;
            if (type.equals("moov")) {
                int end = (int) Math.min(len, i + size);
                return indexOf(head, i, end, "mvex") >= 0;
            }
            if (size < 8) return false;
            i += size;
        }
        return false;
    }

    /** Đọc MP4 chia đoạn từ in, ghi AAC ADTS ra out. Trả về số khung AAC đã ghi. */
    static long transmux(InputStream in, OutputStream out) throws IOException {
        DataInputStream d = new DataInputStream(in);
        Cfg cfg = null;
        List<Long> pending = new ArrayList<>();          // kích thước các khung trong mdat sắp tới
        long frames = 0;
        byte[] hdr = new byte[7];
        while (true) {
            long size;
            try { size = d.readInt() & 0xffffffffL; } catch (EOFException e) { break; }
            String type = fourcc(d);
            long head = 8;
            if (size == 1) { size = d.readLong(); head = 16; }
            long body = size == 0 ? Long.MAX_VALUE : size - head;
            if (size != 0 && size < head) throw new IOException("Hộp MP4 hỏng");
            if (type.equals("moov")) {
                cfg = parseMoov(readBox(d, body));
            } else if (type.equals("moof")) {
                if (cfg == null) throw new IOException("Thiếu moov trước moof");
                pending = parseMoof(readBox(d, body), cfg);
            } else if (type.equals("mdat")) {
                long left = body;
                for (long s : pending) {
                    if (s <= 0 || s > left || s > 1 << 16) break;
                    byte[] f = new byte[(int) s];
                    d.readFully(f);
                    left -= s;
                    header(hdr, cfg, f.length);
                    out.write(hdr);
                    out.write(f);
                    frames++;
                }
                pending = new ArrayList<>();
                if (left == Long.MAX_VALUE) break;
                skip(d, left);
            } else {
                if (body == Long.MAX_VALUE) break;
                skip(d, body);                             // ftyp, sidx, free, emsg...
            }
        }
        if (cfg == null) throw new IOException("Không phải file M4A (thiếu moov)");
        return frames;
    }

    static void header(byte[] h, Cfg c, int payload) {
        int len = payload + 7;
        int profile = Math.max(0, Math.min(3, (c.objectType == 5 || c.objectType == 29 ? 2 : c.objectType) - 1));
        h[0] = (byte) 0xFF;
        h[1] = (byte) 0xF1;                                // MPEG-4, không CRC
        h[2] = (byte) ((profile << 6) | ((c.freqIndex & 0xF) << 2) | ((c.channels >> 2) & 1));
        h[3] = (byte) (((c.channels & 3) << 6) | ((len >> 11) & 3));
        h[4] = (byte) ((len >> 3) & 0xFF);
        h[5] = (byte) (((len & 7) << 5) | 0x1F);
        h[6] = (byte) 0xFC;
    }

    static Cfg parseMoov(byte[] m) throws IOException {
        Cfg c = new Cfg();
        int e = indexOf(m, 0, m.length, "esds");
        if (e < 0) throw new IOException("File không có âm thanh AAC");
        int p = e + 4 + 4;                                 // sau "esds" + version/flags
        if (p >= m.length || (m[p] & 0xFF) != 0x03) throw new IOException("esds lạ");
        p++; p = skipLen(m, p);
        p += 2;                                            // ES_ID
        int flags = m[p++] & 0xFF;
        if ((flags & 0x80) != 0) p += 2;
        if ((flags & 0x40) != 0) p += 1 + (m[p] & 0xFF);
        if ((flags & 0x20) != 0) p += 2;
        if ((m[p++] & 0xFF) != 0x04) throw new IOException("esds lạ (04)");
        p = skipLen(m, p);
        p += 13;                                           // objectTypeIndication .. avgBitrate
        if ((m[p++] & 0xFF) != 0x05) throw new IOException("esds lạ (05)");
        p = skipLen(m, p);
        int b0 = m[p] & 0xFF, b1 = m[p + 1] & 0xFF;        // AudioSpecificConfig
        c.objectType = b0 >> 3;
        int fi = ((b0 & 7) << 1) | (b1 >> 7);
        int ch = (b1 >> 3) & 0xF;
        if (c.objectType == 31) throw new IOException("Kiểu AAC chưa hỗ trợ");
        if (fi == 15) fi = 4;                              // tần số ghi trực tiếp: hiếm, coi như 44,1 kHz
        c.freqIndex = fi;
        c.channels = ch == 0 ? 2 : ch;
        int t = indexOf(m, 0, m.length, "trex");
        if (t >= 0 && t + 24 <= m.length) c.defaultSampleSize = u32(m, t + 4 + 16);
        return c;
    }

    static List<Long> parseMoof(byte[] m, Cfg cfg) {
        List<Long> sizes = new ArrayList<>();
        long defSize = cfg.defaultSampleSize;
        int t = indexOf(m, 0, m.length, "tfhd");
        if (t >= 0) {
            int flags = (int) (u32(m, t + 4) & 0xFFFFFF);
            int p = t + 4 + 4 + 4;                         // version/flags, track_ID
            if ((flags & 0x01) != 0) p += 8;
            if ((flags & 0x02) != 0) p += 4;
            if ((flags & 0x08) != 0) p += 4;
            if ((flags & 0x10) != 0) defSize = u32(m, p);
        }
        int r = indexOf(m, 0, m.length, "trun");
        if (r < 0) return sizes;
        int flags = (int) (u32(m, r + 4) & 0xFFFFFF);
        long count = u32(m, r + 8);
        int p = r + 12;
        if ((flags & 0x01) != 0) p += 4;
        if ((flags & 0x04) != 0) p += 4;
        for (long i = 0; i < count && p <= m.length; i++) {
            if ((flags & 0x100) != 0) p += 4;
            long s = defSize;
            if ((flags & 0x200) != 0) { s = u32(m, p); p += 4; }
            if ((flags & 0x400) != 0) p += 4;
            if ((flags & 0x800) != 0) p += 4;
            sizes.add(s);
        }
        return sizes;
    }

    private static int skipLen(byte[] m, int p) {
        for (int i = 0; i < 4; i++) { if ((m[p++] & 0x80) == 0) break; }
        return p;
    }

    private static byte[] readBox(DataInputStream d, long body) throws IOException {
        if (body > 8 << 20) throw new IOException("Hộp MP4 quá lớn");
        byte[] b = new byte[(int) body];
        d.readFully(b);
        return b;
    }

    private static void skip(DataInputStream d, long n) throws IOException {
        byte[] buf = new byte[8192];
        while (n > 0) {
            int k = d.read(buf, 0, (int) Math.min(buf.length, n));
            if (k < 0) throw new EOFException();
            n -= k;
        }
    }

    private static String fourcc(DataInputStream d) throws IOException {
        byte[] b = new byte[4];
        d.readFully(b);
        return new String(b, "ISO-8859-1");
    }

    static long u32(byte[] b, int i) {
        if (i + 4 > b.length) return 0;
        return ((b[i] & 0xFFL) << 24) | ((b[i + 1] & 0xFFL) << 16) | ((b[i + 2] & 0xFFL) << 8) | (b[i + 3] & 0xFFL);
    }

    static int indexOf(byte[] b, int from, int to, String fourcc) {
        byte c0 = (byte) fourcc.charAt(0), c1 = (byte) fourcc.charAt(1), c2 = (byte) fourcc.charAt(2), c3 = (byte) fourcc.charAt(3);
        for (int i = Math.max(0, from); i + 4 <= to; i++) {
            if (b[i] == c0 && b[i + 1] == c1 && b[i + 2] == c2 && b[i + 3] == c3) return i;
        }
        return -1;
    }
}
