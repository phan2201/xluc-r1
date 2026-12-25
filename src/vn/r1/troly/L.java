package vn.r1.troly;

import android.util.Log;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.Locale;

/**
 * Nhật ký: ghi ra logcat và giữ 500 dòng gần nhất để xem trên trang web.
 * Lỗi (L.e) còn được lưu vào file errors.txt kèm vài dòng vị trí lỗi: khởi động lại loa vẫn xem được.
 */
public final class L {
    private static final ArrayDeque<String> BUF = new ArrayDeque<>();
    private static final SimpleDateFormat FMT = new SimpleDateFormat("HH:mm:ss", Locale.US);
    private static final SimpleDateFormat DAY = new SimpleDateFormat("dd/MM HH:mm:ss", Locale.US);
    static final int MAX_FILE = 64 * 1024;
    private static java.io.File errFile;
    private static int errCount = 0;
    static volatile String version = "";

    private static volatile boolean logcat = true;   // tắt khi chạy SelfTest bằng dalvikvm (không có logcat)

    public static synchronized void i(String msg) {
        if (logcat) {
            try { Log.i("R1TroLy", msg); } catch (Throwable e) { logcat = false; }
        }
        if (!logcat) System.out.println("      [nhật ký] " + msg);
        BUF.addLast(FMT.format(new Date()) + "  " + msg);
        while (BUF.size() > 500) BUF.removeFirst();
    }

    private static final java.util.Map<String, Long> noNet = new java.util.HashMap<>();

    /** Lỗi chỉ vì chưa có Internet: câu ngắn dễ hiểu; null nếu là lỗi khác. */
    static String offline(Throwable t) {
        for (int i = 0; t != null && i < 6; i++, t = t.getCause()) {
            String m = String.valueOf(t.getMessage());
            if (t instanceof java.net.UnknownHostException) {
                java.util.regex.Matcher h = java.util.regex.Pattern.compile("\"([^\"]+)\"").matcher(m);
                return "chưa vào được Internet (không tìm thấy " + (h.find() ? h.group(1) : m) + ")";
            }
            if (m.contains("ENETUNREACH") || m.contains("Network is unreachable")) return "chưa vào được Internet";
        }
        return null;
    }

    public static void e(String msg, Throwable t) {
        String off = offline(t);
        if (off != null) {                                     // mất mạng thì chỗ nào cũng lỗi: mỗi loại ghi một dòng trong 10 phút, không kèm vị trí
            i(msg + ": " + off);
            synchronized (noNet) { Long at = noNet.get(msg); if (at != null && Net.up() - at < 600000) return; noNet.put(msg, Net.up()); }
            try { saveError(msg + ": " + off, null); } catch (Throwable ignored) { }
            return;
        }
        i("LỖI: " + msg + (t != null ? " — " + t : ""));
        if (t != null && logcat) try { Log.e("R1TroLy", msg, t); } catch (Throwable ignored) { }
        try { saveError(msg, t); } catch (Throwable ignored) { }
    }

    /** Bật lưu lỗi ra file (gọi khi app khởi động). */
    static synchronized void persist(java.io.File f) {
        errFile = f;
        errCount = countEntries(readFile(f));
    }

    /** Múi giờ cho giờ ghi trong nhật ký (loa R1 có thể để giờ Trung Quốc). */
    static synchronized void timeZone(java.util.TimeZone tz) {
        if (tz.equals(FMT.getTimeZone())) return;
        FMT.setTimeZone(tz);
        DAY.setTimeZone(tz);
    }

    /** Một mục lỗi: dòng đầu có ngày giờ, các dòng sau (thụt vào) là vị trí lỗi. */
    static String entry(String when, String ver, String msg, Throwable t) {
        StringBuilder b = new StringBuilder(when).append(ver.isEmpty() ? "" : " · " + ver).append("  ").append(msg);
        if (t != null) {
            b.append(" — ").append(t);
            int k = 0;
            for (StackTraceElement el : t.getStackTrace()) {
                if (k++ >= 6) { b.append("\n    …"); break; }
                b.append("\n    at ").append(el);
            }
            Throwable c = t.getCause();
            if (c != null && c != t) b.append("\n    do: ").append(c);
        }
        return b.append('\n').toString();
    }

    static int countEntries(String s) {
        int n = 0;
        for (String line : s.split("\n")) if (!line.isEmpty() && Character.isDigit(line.charAt(0))) n++;
        return n;
    }

    /** Bỏ phần đầu (mục cũ) cho file không quá max byte, cắt ở đầu một mục. */
    static String trim(String s, int max) {
        if (s.length() <= max) return s;
        String t = s.substring(s.length() - max / 2);
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\n(?=\\d)").matcher(t);
        return m.find() ? t.substring(m.end()) : t;
    }

    private static synchronized void saveError(String msg, Throwable t) throws Exception {
        if (errFile == null) return;
        String e = entry(DAY.format(new Date()), version, msg, t);
        String all = readFile(errFile) + e;
        if (all.length() > MAX_FILE) all = trim(all, MAX_FILE);
        java.io.FileOutputStream o = new java.io.FileOutputStream(errFile);
        try { o.write(all.getBytes("UTF-8")); } finally { o.close(); }
        errCount = countEntries(all);
    }

    private static String readFile(java.io.File f) {
        if (f == null || !f.exists()) return "";
        try {
            java.io.FileInputStream in = new java.io.FileInputStream(f);
            byte[] b = new byte[(int) Math.min(f.length(), 4L * MAX_FILE)];
            int n = 0, r;
            while (n < b.length && (r = in.read(b, n, b.length - n)) > 0) n += r;
            in.close();
            return new String(b, 0, n, "UTF-8");
        } catch (Exception e) { return ""; }
    }

    /** Các lỗi đã lưu (cũ trước, mới sau). */
    public static synchronized String errors() { return readFile(errFile); }

    public static synchronized int errorCount() { return errCount; }

    public static synchronized void clearErrors() {
        if (errFile != null) errFile.delete();
        errCount = 0;
    }

    /** Xóa nhật ký (dùng trong kiểm thử). */
    static synchronized void clear() { BUF.clear(); }

    public static synchronized String dump() {
        StringBuilder sb = new StringBuilder();
        for (String s : BUF) sb.append(s).append('\n');
        return sb.toString();
    }
}
