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
            final InputStream in;
            try { in = new FileInputStream(f); } catch (Exception e) { continue; }
            opened++;
            Thread t = new Thread(new Runnable() { @Override public void run() { pump(in, out); } }, f.getName());
            t.setDaemon(true);
            t.start();
        }
        send(out, "opened " + opened);
        InputStream in = s.getInputStream();
        try { serve(new java.io.DataInputStream(new java.io.BufferedInputStream(in, 1024)), out, a.length > 3 ? a[3] : LedPort.PATH); }
        catch (java.io.IOException ignored) { }                 // app đóng kết nối là thoát
        System.exit(0);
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
            while ((n = in.read(b)) > 0)
                for (int i = 0; i + 16 <= n; i += 16) { int c = keyDown(b, i); if (c >= 0) send(out, "key " + c); }
        } catch (Exception ignored) { }
    }

    /** Mã phím khi là sự kiện NHẤN; -1 nếu không phải (nhả, giữ, cảm ứng, đồng bộ). */
    static int keyDown(byte[] b, int i) {
        int type = (b[i + 8] & 255) | (b[i + 9] & 255) << 8, code = (b[i + 10] & 255) | (b[i + 11] & 255) << 8;
        return type == 1 && AdbLocal.rle(b, i + 12) == 1 ? code : -1;
    }

    private static void send(OutputStream out, String line) {
        synchronized (out) { try { out.write((line + "\n").getBytes("UTF-8")); out.flush(); } catch (Exception e) { System.exit(0); } }
    }
}
