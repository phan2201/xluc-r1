package vn.r1.troly;

import android.util.Log;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.Locale;

/** Nhật ký: ghi ra logcat và giữ 300 dòng gần nhất để xem trên trang web. */
public final class L {
    private static final ArrayDeque<String> BUF = new ArrayDeque<>();
    private static final SimpleDateFormat FMT = new SimpleDateFormat("HH:mm:ss", Locale.US);

    private static volatile boolean logcat = true;   // tắt khi chạy SelfTest bằng dalvikvm (không có logcat)

    public static synchronized void i(String msg) {
        if (logcat) {
            try { Log.i("R1TroLy", msg); } catch (Throwable e) { logcat = false; }
        }
        if (!logcat) System.out.println("      [nhật ký] " + msg);
        BUF.addLast(FMT.format(new Date()) + "  " + msg);
        while (BUF.size() > 300) BUF.removeFirst();
    }

    public static void e(String msg, Throwable t) {
        i("LỖI: " + msg + (t != null ? " — " + t : ""));
        if (t != null && logcat) try { Log.e("R1TroLy", msg, t); } catch (Throwable ignored) { }
    }

    /** Xóa nhật ký (dùng trong kiểm thử). */
    static synchronized void clear() { BUF.clear(); }

    public static synchronized String dump() {
        StringBuilder sb = new StringBuilder();
        for (String s : BUF) sb.append(s).append('\n');
        return sb.toString();
    }
}
