package vn.r1.troly;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;

/**
 * Tiến trình nhỏ chạy bằng app_process với quyền "shell" (nhóm input): đọc /dev/input/event* rồi báo mã phím về app qua cổng nội bộ.
 * Chạy tách khỏi ADB vì ADB của Android 5.1 chỉ nhận MỘT kết nối: bản 2.11–2.12 giữ ADB liên tục để đọc nút làm hỏng việc tự cập nhật.
 * App đóng kết nối (tắt, cập nhật) thì tiến trình này tự thoát.
 * Từ 2.17 kiêm luôn việc ghi đèn (LedPort): app gửi khung hình xuống cùng kết nối này, vì tài khoản shell ghi được đèn còn app thì không.
 * Lệnh từ app: 1 + 69 byte = khung hình; 2 + 69 byte = khung hình, ghi lại mọi bóng; 3 = mở đèn, trả lời "led ok" / "led no lý-do".
 * 2.18.2: 4 + n + n mã 16 bit = giữ độc quyền (EVIOCGRAB) thiết bị có một trong các phím đó, 5 = nhả; trả lời "grab số-thiết-bị tên".
 *          6 + số thứ tự 4 byte + giờ chờ ms 4 byte + độ dài 4 byte + lệnh = chạy lệnh shell, trả lời "sh thứ-tự mã-thoát chữ-dạng-hex".
 */
public final class KeyHelper {
    private KeyHelper() { }

    public static void main(String[] a) throws Exception {
        final Socket s = new Socket();
        s.connect(new InetSocketAddress("127.0.0.1", Integer.parseInt(a[0])), 5000);
        final OutputStream out = s.getOutputStream();
        out.write((a[1] + "\n").getBytes("UTF-8"));
        File[] fs = new File(a.length > 2 ? a[2] : "/dev/input").listFiles();
        int opened = 0;
        if (fs != null) for (File f : fs) {
            if (!f.getName().startsWith("event")) continue;
            Dev d = new Dev(f, "/sys/class/input/" + f.getName() + "/device/");
            if (!d.open(out)) continue;
            DEVS.add(d);
            opened++;
        }
        send(out, "opened " + opened);
        InputStream in = s.getInputStream();
        try { serve(new java.io.DataInputStream(new java.io.BufferedInputStream(in, 1024)), out, a.length > 3 ? a[3] : LedPort.PATH); }
        catch (java.io.IOException ignored) { }                 // app đóng kết nối là thoát
        System.exit(0);
    }

    private static final java.util.List<Dev> DEVS = new java.util.ArrayList<>();

    /** Một thiết bị phím. */
    private static final class Dev {
        final File file; final String sys;
        volatile FileInputStream in; volatile boolean stop; boolean grabbed; Thread t;
        Dev(File f, String sys) { file = f; this.sys = sys; }

        boolean open(final OutputStream out) {
            final FileInputStream i;
            try { i = new FileInputStream(file); } catch (Exception e) { return false; }
            in = i;
            stop = false;
            t = new Thread(new Runnable() { @Override public void run() { watch(i, out); } }, file.getName());
            t.setDaemon(true);
            t.start();
            return true;
        }

        /** Chờ có phím bằng poll rồi mới đọc: luồng không bao giờ kẹt trong read(), nên đóng file là nhả độc quyền được ngay. */
        private void watch(FileInputStream i, OutputStream out) {
            byte[] b = new byte[16 * 64];
            try {
                android.system.StructPollfd p = new android.system.StructPollfd();
                p.fd = i.getFD();
                p.events = (short) android.system.OsConstants.POLLIN;
                while (!stop) {
                    if (android.system.Os.poll(new android.system.StructPollfd[]{p}, 500) == 0) continue;
                    if ((p.revents & android.system.OsConstants.POLLIN) == 0) break;                 // thiết bị bị rút
                    int n = i.read(b);
                    if (n <= 0) break;
                    keys(b, n, out);
                }
            } catch (Exception ignored) {
            } finally { try { i.close(); } catch (Exception ignored) { } }
        }

        void release(OutputStream out) {
            stop = true;
            try { t.join(3000); } catch (InterruptedException ignored) { }
            grabbed = false;
            open(out);
        }

        String text(String name) { try (InputStream i = new FileInputStream(sys + name)) { byte[] b = new byte[2048]; int n = i.read(b); return n <= 0 ? "" : new String(b, 0, n, "UTF-8").trim(); } catch (Exception e) { return ""; } }
    }

    /** Thiết bị có phím này không: capabilities/key là các nhóm hex 32 bit, nhóm cuối là phím 0–31. */
    static boolean hasKey(String caps, int code) {
        String[] g = caps.trim().split("\\s+");
        int i = g.length - 1 - code / 32;
        if (i < 0 || g[i].isEmpty()) return false;
        try { return (Long.parseLong(g[i], 16) >> code % 32 & 1) != 0; } catch (NumberFormatException e) { return false; }
    }

    /** EVIOCGRAB: nhân Linux chỉ còn gửi phím cho tiến trình này, Android (và trợ lý gốc) không thấy. Đóng file là tự nhả. */
    private static void grab(FileInputStream in) throws Exception {
        Class<?> mi = Class.forName("android.util.MutableInt");
        try {
            Class.forName("android.system.Os").getMethod("ioctlInt", java.io.FileDescriptor.class, int.class, mi)
                    .invoke(null, in.getFD(), 0x40044590, mi.getConstructor(int.class).newInstance(1));
        } catch (java.lang.reflect.InvocationTargetException e) { throw new Exception(String.valueOf(e.getCause().getMessage())); }
    }

    private static synchronized void grabAll(java.util.List<Integer> codes, OutputStream out) {
        int n = 0;
        StringBuilder names = new StringBuilder();
        for (Dev d : DEVS) {
            boolean want = false;
            String caps = codes.isEmpty() ? "" : d.text("capabilities/key");
            for (int c : codes) want |= hasKey(caps, c);
            if (want && !d.grabbed) {
                try { grab(d.in); d.grabbed = true; } catch (Throwable e) { send(out, "grab lỗi " + d.text("name") + ": " + e.getMessage()); continue; }
            } else if (!want && d.grabbed) {                                  // nhả: đóng rồi mở lại (ioctlInt không truyền được con trỏ rỗng)
                d.release(out);
            }
            if (d.grabbed) { n++; names.append(' ').append(d.text("name").replaceAll("\\s+", "_")); }
        }
        send(out, "grab " + n + names);
    }

    static String hex(byte[] b, int n) { StringBuilder s = new StringBuilder(n * 2); for (int i = 0; i < n; i++) s.append(Character.forDigit(b[i] >> 4 & 15, 16)).append(Character.forDigit(b[i] & 15, 16)); return s.toString(); }
    static byte[] unhex(String s) { byte[] b = new byte[s.length() / 2]; for (int i = 0; i < b.length; i++) b[i] = (byte) Integer.parseInt(s.substring(i * 2, i * 2 + 2), 16); return b; }

    /** Chạy một lệnh shell ở luồng riêng; quá giờ thì trả mã -1 cùng phần đã in. */
    private static void exec(final int id, final int ms, final String cmd, final OutputStream out) {
        Thread t = new Thread(new Runnable() { @Override public void run() {
            final java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
            int rc = -1;
            try {
                String sh = new File("/system/bin/sh").exists() ? "/system/bin/sh" : "/bin/sh";
                final Process p = new ProcessBuilder(sh, "-c", cmd).redirectErrorStream(true).start();
                p.getOutputStream().close();
                Thread r = new Thread(new Runnable() { @Override public void run() { try { InputStream i = p.getInputStream(); byte[] x = new byte[4096]; int n; while ((n = i.read(x)) > 0) synchronized (b) { b.write(x, 0, n); } } catch (Exception ignored) { } } });
                r.setDaemon(true);
                r.start();
                r.join(Math.max(1000, ms));
                if (r.isAlive()) p.destroy(); else rc = p.waitFor();
            } catch (Exception e) { byte[] m = String.valueOf(e.getMessage()).getBytes(); b.write(m, 0, m.length); }
            byte[] o;
            synchronized (b) { o = b.toByteArray(); }
            send(out, "sh " + id + " " + rc + " " + hex(o, Math.min(o.length, 200000)));
        } }, "sh-" + id);
        t.setDaemon(true);
        t.start();
    }

    static void serve(java.io.DataInputStream in, OutputStream out, String ledPath) throws java.io.IOException {
        LedPort port = null;
        byte[] f = new byte[LedPort.FRAME];
        try {
            int c;
            while ((c = in.read()) >= 0) {
                if (c == 3) {
                    if (port != null) port.close();
                    port = null;
                    try { port = new LedPort(ledPath); send(out, "led ok"); } catch (java.io.IOException e) { send(out, "led no " + e.getMessage()); }
                } else if (c == 4 || c == 5) {
                    java.util.List<Integer> codes = new java.util.ArrayList<>();
                    if (c == 4) for (int n = in.readUnsignedByte(); n > 0; n--) codes.add(in.readUnsignedShort());
                    grabAll(codes, out);
                } else if (c == 6) {
                    int id = in.readInt(), ms = in.readInt(), len = in.readInt();
                    if (len < 0 || len > 65536) throw new java.io.IOException("lệnh quá dài");
                    byte[] x = new byte[len];
                    in.readFully(x);
                    exec(id, ms, new String(x, "UTF-8"), out);
                } else if (c == 1 || c == 2) {
                    in.readFully(f);
                    long t = System.nanoTime();
                    try { if (port != null) port.show(f, c == 2); }
                    catch (java.io.IOException e) { port.close(); port = null; send(out, "led no " + e.getMessage()); continue; }
                    send(out, "led f " + (System.nanoTime() - t) / 1000);
                }
            }
        } finally { if (port != null) port.close(); }
    }

    /** struct input_event trên máy 32-bit: 8 byte giờ, 2 byte loại, 2 byte mã, 4 byte giá trị. */
    static void pump(InputStream in, OutputStream out) {
        byte[] b = new byte[16 * 64];
        try {
            int n;
            while ((n = in.read(b)) > 0) keys(b, n, out);
        } catch (Exception ignored) { }
    }

    private static void keys(byte[] b, int n, OutputStream out) { for (int i = 0; i + 16 <= n; i += 16) { int c = keyDown(b, i); if (c >= 0) send(out, "key " + c); } }

    /** Mã phím khi là sự kiện NHẤN; -1 nếu không phải (nhả, giữ, cảm ứng, đồng bộ). */
    static int keyDown(byte[] b, int i) {
        int type = (b[i + 8] & 255) | (b[i + 9] & 255) << 8, code = (b[i + 10] & 255) | (b[i + 11] & 255) << 8;
        return type == 1 && AdbLocal.rle(b, i + 12) == 1 ? code : -1;
    }

    private static void send(OutputStream out, String line) {
        synchronized (out) { try { out.write((line + "\n").getBytes("UTF-8")); out.flush(); } catch (Exception e) { System.exit(0); } }
    }
}
