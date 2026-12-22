package vn.r1.troly;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;

/**
 * Chạy lệnh với quyền cao trên loa: qua ADB nội bộ (127.0.0.1:5555; adbd chạy root thì dùng luôn, không thì su),
 * hoặc su trực tiếp. Dùng cho việc app thường không được làm (đồng ý ghép đôi Bluetooth…).
 */
final class Root {
    private Root() { }

    static boolean hasSu() { return new File("/system/xbin/su").exists() || new File("/system/bin/su").exists(); }

    static String quote(String s) { return "'" + s.replace("'", "'\\''") + "'"; }

    /** Lệnh chạy một lớp Java của app bằng app_process (mang quyền của người chạy lệnh, ví dụ root). */
    static String javaCmd(String apk, String cls, String... args) {
        StringBuilder b = new StringBuilder("CLASSPATH=").append(apk).append(" app_process /system/bin ").append(cls);
        for (String a : args) b.append(' ').append(quote(a));
        return b.toString();
    }

    /** Lệnh mà quyền "shell" của ADB làm được (pm, settings): chạy thẳng, bị từ chối quyền mới thử root. */
    static String shell(String cmd, int timeoutMs) throws Exception {
        String out;
        try (AdbLocal a = AdbLocal.connect("127.0.0.1", 5555, 3000)) { out = a.shell(cmd, timeoutMs); }
        catch (IOException e) { if (!hasSu()) throw e; return run(cmd, timeoutMs); }
        return hasSu() && out.matches("(?s).*(?:SecurityException|Permission (?:denied|Denial)).*") ? run(cmd, timeoutMs) : out;
    }

    static String run(String cmd, int timeoutMs) throws Exception {
        IOException adbErr;
        try (AdbLocal a = AdbLocal.connect("127.0.0.1", 5555, 3000)) {
            String id = a.shell("id", 5000);
            String c = id.contains("uid=0") ? cmd : hasSu() ? "su -c " + quote(cmd) : cmd;
            return a.shell(c, timeoutMs);
        } catch (IOException e) { adbErr = e; }
        if (!hasSu()) throw new Exception("không có quyền root (" + adbErr.getMessage() + ")");
        final Process p;
        try { p = Runtime.getRuntime().exec(new String[]{"su", "-c", cmd}); }
        catch (IOException e) { throw new Exception("không có quyền root (" + adbErr.getMessage() + ")"); }   // có su nhưng app không được chạy
        final StringBuilder out = new StringBuilder();
        Thread t = new Thread(new Runnable() { @Override public void run() {
            try { InputStream in = p.getInputStream(); byte[] b = new byte[4096]; int n; while ((n = in.read(b)) > 0) out.append(new String(b, 0, n, "UTF-8")); }
            catch (Exception ignored) { }
        } });
        t.start();
        t.join(timeoutMs);
        p.destroy();
        return out.toString();
    }
}
