package vn.r1.troly;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Looper;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Chống app chết hẳn (bản 1.8: một lỗi trong thư viện YouTube làm tắt cả app và trang điều khiển).
 * - Lỗi ở luồng phụ: ghi lại, bỏ luồng đó, app chạy tiếp.
 * - Lỗi ở luồng chính (Android bắt buộc tắt app): ghi lại và hẹn tự mở lại app sau 3 giây.
 * Lần chạy sau, lỗi được đưa vào Nhật ký để người dùng sao chép gửi đi.
 */
final class Crash {
    private static File file;

    static void install(Context ctx) {
        final Context app = ctx.getApplicationContext();
        file = new File(app.getFilesDir(), "crash.txt");
        final Thread.UncaughtExceptionHandler def = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override public void uncaughtException(Thread t, Throwable e) {
                boolean main = t == Looper.getMainLooper().getThread();
                try {
                    save(t, e, main);
                    L.e("Lỗi nghiêm trọng ở luồng " + t.getName() + (main ? "" : " (app vẫn chạy tiếp)"), e);
                } catch (Throwable ignored) { }
                if (!main) return;
                try { scheduleRestart(app); } catch (Throwable ignored) { }
                if (def != null) def.uncaughtException(t, e);
                else android.os.Process.killProcess(android.os.Process.myPid());
            }
        });
    }

    static String stack(Throwable e) {
        StringWriter w = new StringWriter();
        e.printStackTrace(new PrintWriter(w));
        return w.toString();
    }

    private static synchronized void save(Thread t, Throwable e, boolean main) throws Exception {
        if (file == null) return;
        String s = new SimpleDateFormat("dd/MM HH:mm:ss", Locale.US).format(new Date())
                + " · luồng " + t.getName() + (main ? " (app phải khởi động lại)" : "") + "\n" + stack(e);
        if (s.length() > 6000) s = s.substring(0, 6000);
        FileOutputStream o = new FileOutputStream(file);
        o.write(s.getBytes("UTF-8"));
        o.close();
    }

    /** Lỗi của lần chạy trước (nếu có), đọc xong thì xóa. */
    static String takeLast(Context ctx) {
        File f = new File(ctx.getFilesDir(), "crash.txt");
        if (!f.exists()) return null;
        try {
            FileInputStream in = new FileInputStream(f);
            byte[] b = new byte[(int) Math.min(f.length(), 8000)];
            int n = in.read(b);
            in.close();
            return n > 0 ? new String(b, 0, n, "UTF-8") : null;
        } catch (Exception e) {
            return null;
        } finally {
            f.delete();
        }
    }

    /** Tự phục hồi: hẹn mở lại app sau 3 giây rồi tắt tiến trình. */
    static void restartApp(Context ctx) {
        try { scheduleRestart(ctx.getApplicationContext()); } catch (Throwable ignored) { }
        android.os.Process.killProcess(android.os.Process.myPid());
    }

    private static void scheduleRestart(Context app) {
        Intent i = new Intent(app, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        PendingIntent pi = PendingIntent.getActivity(app, 7, i, PendingIntent.FLAG_CANCEL_CURRENT);
        AlarmManager am = (AlarmManager) app.getSystemService(Context.ALARM_SERVICE);
        am.setExact(AlarmManager.ELAPSED_REALTIME_WAKEUP, android.os.SystemClock.elapsedRealtime() + 3000, pi);
    }
}
