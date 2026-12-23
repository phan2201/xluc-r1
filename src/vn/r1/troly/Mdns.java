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
    private volatile MulticastSocket sock;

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

    /** Một dịch vụ quảng bá thêm (AirPlay…). */
    static final class Service {
        final String name; final int port; final String[] txt;
        Service(String name, int port, String[] txt) { this.name = name; this.port = port; this.txt = txt; }
    }
    private final java.util.concurrent.ConcurrentHashMap<String, Service> services = new java.util.concurrent.ConcurrentHashMap<>();
    private volatile boolean dirty = false;

    /** Thêm / đổi / bỏ (null) dịch vụ thuộc loại `type`, ví dụ "_raop._tcp.local". */
    void publish(String type, final Service s) {
        final Service old = s == null ? services.remove(type) : services.put(type, s);
        if (old != null && (s == null || !old.name.equals(s.name))) {                      // chào tạm biệt tên cũ để điện thoại xóa ngay
            final byte[] bye = packet(0, null, java.util.Collections.singletonList(rr(type, 12, false, 0, name(old.name + "." + type))));
            new Thread(new Runnable() { @Override public void run() { multicast(bye); } }, "mdns-bye").start();
        }
        dirty = true;
    }

    private void multicast(byte[] b) { try { MulticastSocket s = sock; if (s != null) send(b, InetAddress.getByName(GROUP), PORT); } catch (Exception ignored) { } }

    private void loop() {
        int fails = 0;
        String last = "";
        while (on) {
            try {
                java.net.NetworkInterface ni = Net.iface();
                String ip = Net.ip();
                if (ni == null || Net.NO_IP.equals(ip)) { Thread.sleep(2000); continue; }
                if (!ip.equals(last)) L.i("Tên mạng của loa: " + host + " (" + ip + ", " + ni.getName() + ")");
                round(ni, ip, !ip.equals(last));
                last = ip;
                fails = 0;
            } catch (InterruptedException e) { return;
            } catch (Throwable e) {
                if (!on) return;
                if (fails++ < 3) L.i("mDNS lỗi, thử lại: " + e);
                try { Thread.sleep(Math.min(30000, 3000L * fails)); } catch (InterruptedException x) { return; }
            }
        }
    }

    /** Vào nhóm multicast đúng card mạng và trả lời; vài phút vào lại một lần vì bộ phát WiFi hay quên thành viên. */
    private void round(java.net.NetworkInterface ni, String ip, boolean fresh) throws Exception {
        MulticastSocket s = new MulticastSocket(PORT);
        sock = s;
        try {
            if (!on) return;
            s.setTimeToLive(255);
            s.setNetworkInterface(ni);
            s.joinGroup(new java.net.InetSocketAddress(InetAddress.getByName(GROUP), PORT), ni);
            s.setSoTimeout(1000);
            long now = System.currentTimeMillis(), end = now + 150000, nextIp = now + 5000, say = now;
            int left = fresh ? 3 : 1;
            byte[] buf = new byte[9000];
            while (on && now < end) {
                if (dirty) { dirty = false; left = 3; say = now; }
                if (left > 0 && now >= say) { send(announce(), InetAddress.getByName(GROUP), PORT); left--; say = now + 1000; }
                if (now >= nextIp) { if (!ip.equals(Net.ip())) return; nextIp = now + 5000; }
                DatagramPacket p = new DatagramPacket(buf, buf.length);
                boolean got = true;
                try { s.receive(p); } catch (java.net.SocketTimeoutException e) { got = false; }
                now = System.currentTimeMillis();
                if (!got) continue;
                byte[] q = new byte[p.getLength()];
                System.arraycopy(buf, 0, q, 0, q.length);
                if (q.length > 2 && (q[2] & 0x80) != 0) { learn(q); continue; }
                byte[] resp = respond(q, ip(), WebServer.port, p.getPort() != PORT);
                if (resp == null) continue;
                try {
                    if (p.getPort() != PORT) send(resp, p.getAddress(), p.getPort());     // hỏi kiểu cũ: trả lời thẳng
                    else send(resp, InetAddress.getByName(GROUP), PORT);
                } catch (java.io.IOException e) { if (!on) return; }
            }
        } finally { s.close(); }
    }

    private void send(byte[] b, InetAddress a, int port) throws Exception { MulticastSocket s = sock; if (s != null) s.send(new DatagramPacket(b, b.length, a, port)); }

    private static byte[] ip() {
        try { return InetAddress.getByName(Net.ip()).getAddress(); } catch (Exception e) { return new byte[]{127, 0, 0, 1}; }
    }

    private byte[] announce() { return build(0, null, true, ip(), WebServer.port, true, services.keySet(), false); }

    // ------------------------------------------------------------------ tìm cổng điều khiển của máy phát AirPlay (DACP)

    private final java.util.Map<String, Integer> ports = new java.util.concurrent.ConcurrentHashMap<>();

    /** Nhớ cổng (bản ghi SRV) của các máy phát thấy trong gói trả lời. */
    void learn(byte[] p) {
        try {
            int[] pos = {12};
            int qd = (p[4] & 255) << 8 | p[5] & 255, rr = 0;
            for (int i = 6; i < 12; i += 2) rr += (p[i] & 255) << 8 | p[i + 1] & 255;
            for (int i = 0; i < qd; i++) { readName(p, pos); pos[0] += 4; }
            for (int i = 0; i < rr; i++) {
                String n = readName(p, pos);
                int at = pos[0], type = (p[at] & 255) << 8 | p[at + 1] & 255, len = (p[at + 8] & 255) << 8 | p[at + 9] & 255;
                pos[0] = at + 10 + len;
                if (type == 33 && n.toLowerCase(Locale.US).endsWith("._dacp._tcp.local")) {
                    if (ports.size() > 60) ports.clear();
                    ports.put(dacpKey(n.substring(0, n.length() - 17)), (p[at + 14] & 255) << 8 | p[at + 15] & 255);
                }
            }
        } catch (RuntimeException ignored) { }
    }

    /** Một bản ghi trong gói trả lời: target có khi là PTR / SRV. */
    static final class Rec { String name, target = ""; int type; byte[] data; }

    /** Mọi bản ghi trong gói trả lời mDNS; gói hỏng thì trả phần đọc được. */
    static List<Rec> records(byte[] p) {
        List<Rec> out = new ArrayList<>();
        try {
            int[] pos = {12};
            int qd = (p[4] & 255) << 8 | p[5] & 255, rr = 0;
            for (int i = 6; i < 12; i += 2) rr += (p[i] & 255) << 8 | p[i + 1] & 255;
            for (int i = 0; i < qd; i++) { readName(p, pos); pos[0] += 4; }
            for (int i = 0; i < rr; i++) {
                Rec r = new Rec();
                r.name = readName(p, pos);
                int at = pos[0], len = (p[at + 8] & 255) << 8 | p[at + 9] & 255;
                r.type = (p[at] & 255) << 8 | p[at + 1] & 255;
                r.data = java.util.Arrays.copyOfRange(p, at + 10, at + 10 + len);
                if (r.type == 12) r.target = readName(p, new int[]{at + 10});
                if (r.type == 33) r.target = readName(p, new int[]{at + 16});
                pos[0] = at + 10 + len;
                out.add(r);
            }
        } catch (RuntimeException ignored) { }
        return out;
    }

    /** "iTunes_Ctrl_0A1B…" → mã viết thường, bỏ số 0 ở đầu (máy phát có khi bỏ số 0 trong DACP-ID). */
    static String dacpKey(String n) { return n.toLowerCase(Locale.US).replaceFirst("^itunes_ctrl_", "").replaceFirst("^0+", ""); }

    /** Cổng DACP của máy phát có mã `id`, hỏi mạng tối đa ~2 giây; -1 nếu không thấy. */
    int dacpPort(String id) {
        String k = dacpKey(id);
        try {
            for (int i = 0; i < 20; i++) {
                Integer p = ports.get(k);
                if (p != null) return p;
                if (i % 7 == 0) { multicast(query("iTunes_Ctrl_" + id + "._dacp._tcp.local", 33)); multicast(query("_dacp._tcp.local", 12)); }
                Thread.sleep(100);
            }
        } catch (InterruptedException ignored) { }
        return -1;
    }
    /** Cổng nhớ được nối không vào: quên đi để lần sau hỏi lại. */
    void forget(String id) { ports.remove(dacpKey(id)); }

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
        java.util.Set<String> more = new java.util.LinkedHashSet<>();
        for (Question q : qs) {
            String n = q.name.toLowerCase(Locale.US);
            if (n.equals(host) && (q.type == 1 || q.type == 255)) a = true;
            if ((n.equals("_http._tcp.local") && (q.type == 12 || q.type == 255))
                    || (n.equals(instance.toLowerCase(Locale.US)) && (q.type == 33 || q.type == 16 || q.type == 255))) svc = true;
            for (java.util.Map.Entry<String, Service> e : services.entrySet()) {
                String full = (e.getValue().name + "." + e.getKey()).toLowerCase(Locale.US);
                if (n.equals(e.getKey()) && (q.type == 12 || q.type == 255) || n.equals(full) && (q.type == 33 || q.type == 16 || q.type == 255)) more.add(e.getKey());
            }
            if (n.equals(ALL) && (q.type == 12 || q.type == 255)) { svc = true; more.addAll(services.keySet()); }
        }
        if (!a && !svc && more.isEmpty()) return null;
        int id = legacy ? ((query[0] & 0xff) << 8) | (query[1] & 0xff) : 0;
        return build(id, legacy ? qs : null, true, ip, port, svc, more, legacy);
    }

    private static final String ALL = "_services._dns-sd._udp.local";

    private byte[] build(int id, List<Question> echo, boolean withA, byte[] ip, int port, boolean withSvc, java.util.Collection<String> more, boolean shortTtl) {
        List<byte[]> answers = new ArrayList<>();
        int ttl = shortTtl ? 10 : 120;
        if (withSvc) service(answers, "_http._tcp.local", instance, port, new String[]{"path=/"}, ttl);
        for (String t : more) { Service v = services.get(t); if (v != null) service(answers, t, v.name + "." + t, v.port, v.txt, ttl); }
        if (withA) answers.add(rr(host, 1, true, ttl, ip));                                              // A
        return packet(id, echo, answers);
    }

    private void service(List<byte[]> out, String type, String full, int port, String[] txt, int ttl) {
        out.add(rr(ALL, 12, false, 4500, name(type)));
        out.add(rr(type, 12, false, 4500, name(full)));                                                  // PTR
        ByteArrayOutputStream srv = new ByteArrayOutputStream();
        srv.write(0); srv.write(0); srv.write(0); srv.write(0);
        srv.write((port >> 8) & 0xff); srv.write(port & 0xff);
        byte[] t = name(host); srv.write(t, 0, t.length);
        out.add(rr(full, 33, true, ttl, srv.toByteArray()));                                             // SRV
        ByteArrayOutputStream tb = new ByteArrayOutputStream();
        for (String x : txt) { byte[] b = x.getBytes(java.nio.charset.Charset.forName("UTF-8")); tb.write(b.length); tb.write(b, 0, b.length); }
        out.add(rr(full, 16, true, 4500, tb.toByteArray()));                                             // TXT
    }

    private static byte[] packet(int id, List<Question> echo, List<byte[]> answers) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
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

    /** Tạo gói truy vấn. */
    static byte[] query(String name, int type) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write(0x12); o.write(0x34); o.write(0); o.write(0); o.write(0); o.write(1);
        for (int i = 0; i < 6; i++) o.write(0);
        byte[] n = name(name); o.write(n, 0, n.length);
        o.write((type >> 8) & 0xff); o.write(type & 0xff); o.write(0); o.write(1);
        return o.toByteArray();
    }
}
