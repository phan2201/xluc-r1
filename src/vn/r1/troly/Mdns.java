package vn.r1.troly;

import java.io.ByteArrayOutputStream;
import java.net.DatagramPacket;
import java.net.InetAddress;
import java.net.MulticastSocket;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Trả lời mDNS để mở trang điều khiển bằng tên: http://xluc-r1.local:8080 (không cần biết IP).
 * Cũng quảng bá dịch vụ "_http._tcp" để app duyệt mạng thấy loa. Ý tưởng từ R1BOX, mã tự viết.
 */
public final class Mdns {
    static final String GROUP = "224.0.0.251";
    static final int PORT = 5353;
    private final String host;        // ví dụ "xluc-r1.local"
    private final String instance;    // "XLUC R1._http._tcp.local"
    private volatile boolean on = true;
    private MulticastSocket sock;

    public Mdns(String name) {
        String n = name.toLowerCase(Locale.US).replaceAll("[^a-z0-9-]", "-").replaceAll("-+", "-").replaceAll("^-|-$", "");
        host = (n.isEmpty() ? "xluc-r1" : n) + ".local";
        instance = "XLUC R1._http._tcp.local";
    }

    public String host() { return host; }

    public void start() {
        new Thread(new Runnable() { @Override public void run() { loop(); } }, "mdns").start();
    }

    public void stop() { on = false; try { if (sock != null) sock.close(); } catch (Exception ignored) { } }

    private void loop() {
        try {
            sock = new MulticastSocket(PORT);
            sock.setTimeToLive(255);
            sock.joinGroup(InetAddress.getByName(GROUP));
            L.i("Tên mạng của loa: " + host);
            for (int i = 0; i < 2 && on; i++) { send(announce(), InetAddress.getByName(GROUP), PORT); Thread.sleep(1000); }
            byte[] buf = new byte[9000];
            while (on) {
                DatagramPacket p = new DatagramPacket(buf, buf.length);
                sock.receive(p);
                byte[] q = new byte[p.getLength()];
                System.arraycopy(buf, 0, q, 0, q.length);
                byte[] resp = respond(q, ip(), WebServer.port, p.getPort() != PORT);
                if (resp == null) continue;
                if (p.getPort() != PORT) send(resp, p.getAddress(), p.getPort());     // hỏi kiểu cũ: trả lời thẳng
                else send(resp, InetAddress.getByName(GROUP), PORT);
            }
        } catch (Exception e) {
            if (on) L.i("mDNS dừng: " + e);
        }
    }

    private void send(byte[] b, InetAddress a, int port) throws Exception { sock.send(new DatagramPacket(b, b.length, a, port)); }

    private static byte[] ip() {
        try { return InetAddress.getByName(Net.ip()).getAddress(); } catch (Exception e) { return new byte[]{127, 0, 0, 1}; }
    }

    private byte[] announce() { return build(0, null, true, ip(), WebServer.port, true, true); }

    // ------------------------------------------------------------------ gói tin DNS (thuần, kiểm thử được)

    static final class Question { String name; int type; }

    /** Đọc các câu hỏi trong gói truy vấn mDNS; null nếu là gói trả lời hoặc hỏng. */
    static List<Question> parseQuestions(byte[] p) {
        if (p.length < 12 || (p[2] & 0x80) != 0) return null;
        int qd = ((p[4] & 0xff) << 8) | (p[5] & 0xff);
        List<Question> out = new ArrayList<>();
        int[] pos = {12};
        try {
            for (int i = 0; i < qd; i++) {
                Question q = new Question();
                q.name = readName(p, pos);
                q.type = ((p[pos[0]] & 0xff) << 8) | (p[pos[0] + 1] & 0xff);
                pos[0] += 4;
                out.add(q);
            }
        } catch (ArrayIndexOutOfBoundsException e) { return null; }
        return out;
    }

    private static String readName(byte[] p, int[] pos) {
        StringBuilder sb = new StringBuilder();
        int i = pos[0], jumps = 0;
        boolean jumped = false;
        while (true) {
            int len = p[i] & 0xff;
            if (len == 0) { i++; break; }
            if ((len & 0xc0) == 0xc0) {                       // nén tên: nhảy tới vị trí khác
                int ptr = ((len & 0x3f) << 8) | (p[i + 1] & 0xff);
                if (!jumped) pos[0] = i + 2;
                jumped = true;
                i = ptr;
                if (++jumps > 20) throw new ArrayIndexOutOfBoundsException();
                continue;
            }
            if (sb.length() > 0) sb.append('.');
            sb.append(new String(p, i + 1, len, java.nio.charset.Charset.forName("UTF-8")));
            i += len + 1;
        }
        if (!jumped) pos[0] = i;
        return sb.toString();
    }

    /** Trả lời gói truy vấn (null nếu không hỏi về loa này). */
    byte[] respond(byte[] query, byte[] ip, int port, boolean legacy) {
        List<Question> qs = parseQuestions(query);
        if (qs == null) return null;
        boolean a = false, svc = false;
        for (Question q : qs) {
            String n = q.name.toLowerCase(Locale.US);
            if (n.equals(host) && (q.type == 1 || q.type == 255)) a = true;
            if ((n.equals("_http._tcp.local") && (q.type == 12 || q.type == 255))
                    || (n.equals(instance.toLowerCase(Locale.US)) && (q.type == 33 || q.type == 16 || q.type == 255))) svc = true;
        }
        if (!a && !svc) return null;
        int id = legacy ? ((query[0] & 0xff) << 8) | (query[1] & 0xff) : 0;
        return build(id, legacy ? qs : null, a || svc, ip, port, svc, legacy);
    }

    private byte[] build(int id, List<Question> echo, boolean withA, byte[] ip, int port, boolean withSvc, boolean shortTtl) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        List<byte[]> answers = new ArrayList<>();
        int ttl = shortTtl ? 10 : 120;
        if (withSvc) {
            answers.add(rr("_http._tcp.local", 12, false, 4500, name(instance)));                       // PTR
            ByteArrayOutputStream srv = new ByteArrayOutputStream();
            srv.write(0); srv.write(0); srv.write(0); srv.write(0);
            srv.write((port >> 8) & 0xff); srv.write(port & 0xff);
            byte[] t = name(host); srv.write(t, 0, t.length);
            answers.add(rr(instance, 33, true, ttl, srv.toByteArray()));                                // SRV
            byte[] txt = "path=/".getBytes(java.nio.charset.Charset.forName("UTF-8"));
            byte[] tb = new byte[txt.length + 1]; tb[0] = (byte) txt.length; System.arraycopy(txt, 0, tb, 1, txt.length);
            answers.add(rr(instance, 16, true, 4500, tb));                                               // TXT
        }
        if (withA) answers.add(rr(host, 1, true, ttl, ip));                                              // A
        int qd = echo == null ? 0 : echo.size();
        o.write((id >> 8) & 0xff); o.write(id & 0xff);
        o.write(0x84); o.write(0);                                  // trả lời, có thẩm quyền
        o.write(0); o.write(qd);
        o.write(0); o.write(answers.size());
        o.write(0); o.write(0); o.write(0); o.write(0);
        if (echo != null) for (Question q : echo) {
            byte[] n = name(q.name); o.write(n, 0, n.length);
            o.write((q.type >> 8) & 0xff); o.write(q.type & 0xff); o.write(0); o.write(1);
        }
        for (byte[] r : answers) o.write(r, 0, r.length);
        return o.toByteArray();
    }

    private static byte[] rr(String name, int type, boolean flush, int ttl, byte[] data) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] n = name(name); o.write(n, 0, n.length);
        o.write((type >> 8) & 0xff); o.write(type & 0xff);
        o.write(flush ? 0x80 : 0); o.write(1);                      // lớp IN (+ bit "xóa bộ nhớ đệm")
        o.write((ttl >> 24) & 0xff); o.write((ttl >> 16) & 0xff); o.write((ttl >> 8) & 0xff); o.write(ttl & 0xff);
        o.write((data.length >> 8) & 0xff); o.write(data.length & 0xff);
        o.write(data, 0, data.length);
        return o.toByteArray();
    }

    static byte[] name(String n) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        for (String part : n.split("\\.")) {
            byte[] b = part.getBytes(java.nio.charset.Charset.forName("UTF-8"));
            o.write(b.length); o.write(b, 0, b.length);
        }
        o.write(0);
        return o.toByteArray();
    }

    /** Tạo gói truy vấn (dùng khi kiểm thử). */
    static byte[] query(String name, int type) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write(0x12); o.write(0x34); o.write(0); o.write(0); o.write(0); o.write(1);
        for (int i = 0; i < 6; i++) o.write(0);
        byte[] n = name(name); o.write(n, 0, n.length);
        o.write((type >> 8) & 0xff); o.write(type & 0xff); o.write(0); o.write(1);
        return o.toByteArray();
    }
}
