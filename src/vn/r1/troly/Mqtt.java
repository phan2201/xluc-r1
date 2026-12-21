package vn.r1.troly;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;

/** Máy khách MQTT 3.1.1 tối giản (QoS 0): kết nối, gửi, đăng ký nhận. Đủ để nối Home Assistant. */
public final class Mqtt {
    public interface Listener { void onMessage(String topic, String payload); }

    private Socket sock;
    private OutputStream out;
    private DataInputStream in;
    private int packetId = 1;

    static byte[] str(String s) throws IOException {
        byte[] b = s.getBytes("UTF-8");
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write(b.length >> 8);
        o.write(b.length & 0xff);
        o.write(b);
        return o.toByteArray();
    }

    /** Gói tin: kiểu + độ dài (mã hóa độ dài thay đổi) + nội dung. */
    static byte[] packet(int type, byte[] body) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write(type);
        int len = body.length;
        do {
            int d = len % 128;
            len /= 128;
            if (len > 0) d |= 0x80;
            o.write(d);
        } while (len > 0);
        o.write(body, 0, body.length);
        return o.toByteArray();
    }

    static byte[] connectPacket(String clientId, String user, String pass, String willTopic, String willMsg, int keepAlive) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        b.write(str("MQTT"));
        b.write(4);                                                    // MQTT 3.1.1
        int flags = 0x02;                                              // clean session
        if (willTopic != null) flags |= 0x04 | 0x20;                   // will, will retain
        if (user != null && !user.isEmpty()) flags |= 0x80;
        if (pass != null && !pass.isEmpty()) flags |= 0x40;
        b.write(flags);
        b.write(keepAlive >> 8);
        b.write(keepAlive & 0xff);
        b.write(str(clientId));
        if (willTopic != null) { b.write(str(willTopic)); b.write(str(willMsg)); }
        if ((flags & 0x80) != 0) b.write(str(user));
        if ((flags & 0x40) != 0) b.write(str(pass));
        return packet(0x10, b.toByteArray());
    }

    static byte[] publishPacket(String topic, String payload, boolean retain) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        b.write(str(topic));
        b.write(payload.getBytes("UTF-8"));
        return packet(0x30 | (retain ? 1 : 0), b.toByteArray());
    }

    static byte[] subscribePacket(int id, String filter) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        b.write(id >> 8);
        b.write(id & 0xff);
        b.write(str(filter));
        b.write(0);
        return packet(0x82, b.toByteArray());
    }

    /** Đọc nội dung PUBLISH: {topic, payload}. */
    static String[] parsePublish(int header, byte[] body) throws IOException {
        int tl = ((body[0] & 0xff) << 8) | (body[1] & 0xff);
        String topic = new String(body, 2, tl, "UTF-8");
        int p = 2 + tl + (((header >> 1) & 3) > 0 ? 2 : 0);
        return new String[]{topic, new String(body, p, body.length - p, "UTF-8")};
    }

    public synchronized void connect(String host, int port, String clientId, String user, String pass,
                                     String willTopic, String willMsg) throws IOException {
        close();
        Socket s = new Socket(java.net.Proxy.NO_PROXY);
        s.connect(new InetSocketAddress(host, port), 8000);
        s.setSoTimeout(8000);
        sock = s;
        out = s.getOutputStream();
        in = new DataInputStream(s.getInputStream());
        out.write(connectPacket(clientId, user, pass, willTopic, willMsg, 60));
        out.flush();
        int h = in.readUnsignedByte();
        byte[] b = readBody(in);
        if ((h & 0xf0) != 0x20 || b.length < 2) throw new IOException("máy chủ MQTT trả lời lạ");
        if (b[1] != 0) {
            String[] why = {"", "phiên bản không hỗ trợ", "mã máy khách bị từ chối", "máy chủ không sẵn sàng", "sai tên hoặc mật khẩu", "không được phép"};
            throw new IOException("MQTT từ chối: " + (b[1] < why.length ? why[b[1]] : "mã " + b[1]));
        }
        s.setSoTimeout(90000);
    }

    static byte[] readBody(DataInputStream in) throws IOException {
        int len = 0, mul = 1, d;
        do {
            d = in.readUnsignedByte();
            len += (d & 0x7f) * mul;
            mul *= 128;
            if (mul > 128 * 128 * 128 * 128) throw new IOException("gói MQTT lỗi");
        } while ((d & 0x80) != 0);
        if (len > 1 << 20) throw new IOException("gói MQTT quá lớn");
        byte[] b = new byte[len];
        in.readFully(b);
        return b;
    }

    public synchronized void publish(String topic, String payload, boolean retain) throws IOException {
        if (out == null) throw new IOException("chưa kết nối MQTT");
        out.write(publishPacket(topic, payload, retain));
        out.flush();
    }

    public synchronized void subscribe(String filter) throws IOException {
        if (out == null) throw new IOException("chưa kết nối MQTT");
        out.write(subscribePacket(packetId++ & 0xffff, filter));
        out.flush();
    }

    public synchronized void ping() throws IOException {
        if (out == null) throw new IOException("chưa kết nối MQTT");
        out.write(new byte[]{(byte) 0xc0, 0});
        out.flush();
    }

    /** Đọc gói tin tới khi mất kết nối (chạy ở luồng riêng). */
    public void readLoop(Listener l) throws IOException {
        DataInputStream i = in;
        if (i == null) throw new IOException("chưa kết nối MQTT");
        while (true) {
            int h = i.readUnsignedByte();
            byte[] b = readBody(i);
            if ((h & 0xf0) == 0x30) {
                String[] m = parsePublish(h, b);
                try { l.onMessage(m[0], m[1]); } catch (Throwable e) { L.e("MQTT: xử lý lệnh", e); }
            }
        }
    }

    public synchronized boolean connected() { return sock != null && !sock.isClosed(); }

    public synchronized void close() {
        try { if (out != null) { out.write(new byte[]{(byte) 0xe0, 0}); out.flush(); } } catch (Exception ignored) { }
        try { if (sock != null) sock.close(); } catch (Exception ignored) { }
        sock = null;
        out = null;
        in = null;
    }

    @SuppressWarnings("unused")
    private static int read(InputStream in) throws IOException { return in.read(); }
}
