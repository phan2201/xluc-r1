package vn.r1.troly;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;

/**
 * Máy khách ADB tối giản: app tự nối vào ADB qua mạng của chính loa (127.0.0.1:5555) để chạy lệnh
 * với quyền "shell" — đủ để chạy "pm install -r" khi tự cập nhật. Loa R1 mở ADB qua mạng không cần
 * xác nhận (không có màn hình). Nếu ADB đòi xác thực (AUTH) thì báo lỗi rõ, không thử tiếp.
 * Giao thức: https://android.googlesource.com/platform/packages/modules/adb/+/HEAD/protocol.txt
 */
final class AdbLocal implements AutoCloseable {
    static final int CNXN = 0x4e584e43, OPEN = 0x4e45504f, OKAY = 0x59414b4f, CLSE = 0x45534c43, WRTE = 0x45545257, AUTH = 0x48545541;
    static final int VERSION = 0x01000000, MAXDATA = 4096;

    private final Socket sock;
    private final DataInputStream in;
    private final OutputStream out;
    private int localId = 1;

    /** Một gói tin ADB. */
    static final class Msg {
        final int cmd, arg0, arg1; final byte[] data;
        Msg(int cmd, int arg0, int arg1, byte[] data) { this.cmd = cmd; this.arg0 = arg0; this.arg1 = arg1; this.data = data; }
    }

    private AdbLocal(Socket s) throws IOException {
        sock = s;
        in = new DataInputStream(s.getInputStream());
        out = s.getOutputStream();
    }

    /**
     * ADB của Android 5.1 chỉ nhận MỘT kết nối một lúc (đã thử với adbd thật): kết nối thứ hai bị ngắt hoặc treo.
     * Vì vậy trong app mỗi lúc chỉ một nơi dùng, dùng xong phải đóng ngay — giữ lâu là tự cập nhật và adb từ máy tính đều hỏng.
     */
    private static final java.util.concurrent.Semaphore SLOT = new java.util.concurrent.Semaphore(1, true);
    private final java.util.concurrent.atomic.AtomicBoolean open = new java.util.concurrent.atomic.AtomicBoolean(true);
    static final int TRIES = 4;

    static AdbLocal connect(String host, int port, int timeoutMs) throws IOException { return connect(host, port, timeoutMs, 90000); }

    /** Nối và bắt tay; ném IOException kèm lý do dễ hiểu nếu không được. waitMs = chờ việc khác trong app dùng xong ADB. */
    static AdbLocal connect(String host, int port, int timeoutMs, long waitMs) throws IOException {
        try {
            if (!SLOT.tryAcquire(waitMs, java.util.concurrent.TimeUnit.MILLISECONDS)) throw new IOException("app đang dùng ADB cho việc khác, thử lại sau ít phút");
        } catch (InterruptedException e) { throw new IOException("bị ngắt khi chờ ADB"); }
        AdbLocal a = null;
        try {
            for (int k = 1; ; k++) {
                try { a = handshake(host, port, timeoutMs); return a; }
                catch (java.io.EOFException | SocketTimeoutException e) {          // đang có kết nối khác giữ chỗ (hoặc vừa đóng, adbd chưa dọn xong)
                    if (k >= TRIES) throw new IOException("ADB của loa đang bị kết nối khác giữ (máy tính đang nối adb thì gõ: adb disconnect)");
                    try { Thread.sleep(1500); } catch (InterruptedException ie) { throw new IOException("bị ngắt khi chờ ADB"); }
                }
            }
        } finally { if (a == null) SLOT.release(); }
    }

    private static AdbLocal handshake(String host, int port, int timeoutMs) throws IOException {
        Socket s = new Socket();
        try {
            s.connect(new InetSocketAddress(host, port), timeoutMs);
        } catch (IOException e) {
            try { s.close(); } catch (Exception ignored) { }
            throw new IOException("loa không mở ADB qua mạng ở cổng " + port);
        }
        try {
            s.setSoTimeout(timeoutMs);
            AdbLocal a = new AdbLocal(s);
            a.send(CNXN, VERSION, MAXDATA, "host::\0".getBytes("UTF-8"));
            Msg m = a.read();
            if (m.cmd == AUTH) throw new IOException("ADB của loa đòi xác thực (loa không có màn hình để bấm cho phép)");
            if (m.cmd != CNXN) throw new IOException("ADB trả lời lạ: " + Integer.toHexString(m.cmd));
            return a;
        } catch (java.net.SocketException e) {                                   // "Connection reset": cũng là bị kết nối khác giữ chỗ
            try { s.close(); } catch (Exception ignored) { }
            throw new java.io.EOFException(String.valueOf(e.getMessage()));
        } catch (IOException e) {
            try { s.close(); } catch (Exception ignored) { }
            throw e;
        }
    }

    /** ADB nhận kết nối nhưng không mở được shell (adbd hết tài nguyên): chỉ rút điện loa mới hết. */
    static final class Refused extends IOException { Refused() { super("ADB của loa đang kẹt: rút điện loa 10 giây rồi cắm lại, đợi 2 phút và thử lại"); } }

    /** Chạy lệnh shell, trả về toàn bộ chữ in ra. Hết thời gian chờ thì trả về những gì đã có. */
    String shell(String cmd, int timeoutMs) throws IOException {
        int me = localId++;
        send(OPEN, me, 0, ("shell:" + cmd + "\0").getBytes("UTF-8"));
        ByteArrayOutputStream text = new ByteArrayOutputStream();
        sock.setSoTimeout(timeoutMs);
        int remote = 0;
        long end = System.currentTimeMillis() + timeoutMs;
        try {
            while (System.currentTimeMillis() < end) {
                Msg m = read();
                if (m.cmd == OKAY && m.arg1 == me) { remote = m.arg0; continue; }
                if (m.cmd == WRTE && m.arg1 == me) {
                    remote = m.arg0;
                    text.write(m.data);
                    send(OKAY, me, remote, new byte[0]);
                    continue;
                }
                if (m.cmd == CLSE && m.arg1 == me) {
                    if (remote == 0 && m.arg0 == 0) throw new Refused();       // chưa mở đã đóng: trước 2.18.2 tưởng là lệnh không in gì
                    send(CLSE, me, m.arg0, new byte[0]);
                    break;
                }
            }
        } catch (SocketTimeoutException e) {
            // trả về phần đã nhận
        }
        return new String(text.toByteArray(), "UTF-8");
    }

    void send(int cmd, int arg0, int arg1, byte[] data) throws IOException {
        out.write(encode(cmd, arg0, arg1, data));
        out.flush();
    }

    static byte[] encode(int cmd, int arg0, int arg1, byte[] data) {
        byte[] b = new byte[24 + data.length];
        int sum = 0;
        for (byte x : data) sum += x & 0xFF;
        le(b, 0, cmd); le(b, 4, arg0); le(b, 8, arg1); le(b, 12, data.length); le(b, 16, sum); le(b, 20, ~cmd);
        System.arraycopy(data, 0, b, 24, data.length);
        return b;
    }

    Msg read() throws IOException {
        byte[] h = new byte[24];
        in.readFully(h);
        int cmd = rle(h, 0), len = rle(h, 12);
        if (rle(h, 20) != ~cmd) throw new IOException("Gói ADB hỏng");
        if (len < 0 || len > 1 << 20) throw new IOException("Gói ADB quá lớn");
        byte[] d = new byte[len];
        in.readFully(d);
        return new Msg(cmd, rle(h, 4), rle(h, 8), d);
    }

    static void le(byte[] b, int i, int v) {
        b[i] = (byte) v; b[i + 1] = (byte) (v >> 8); b[i + 2] = (byte) (v >> 16); b[i + 3] = (byte) (v >> 24);
    }

    static int rle(byte[] b, int i) {
        return (b[i] & 0xFF) | (b[i + 1] & 0xFF) << 8 | (b[i + 2] & 0xFF) << 16 | (b[i + 3] & 0xFF) << 24;
    }

    @Override public void close() {
        if (!open.compareAndSet(true, false)) return;
        try { sock.close(); } catch (Exception ignored) { }
        SLOT.release();
    }
}
