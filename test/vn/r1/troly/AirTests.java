package vn.r1.troly;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.math.BigInteger;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.List;
import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** Máy phát AirPlay giả: ALAC, mã hóa, mất gói, đảo thứ tự, số thứ tự quay vòng, tua, giành quyền, điều khiển ngược. */
final class AirTests {
    /** Loa giả chạy đúng nhịp thật, ghi lại mọi khung đã nhận. */
    static final class FakeSink implements Raop.Sink {
        final List<short[]> got = new ArrayList<>();
        long t0 = 0, wr = 0; int size, flushes = 0; volatile double gain = 1; volatile boolean closed = false;
        private long pend() { if (t0 == 0) return 0; long el = (System.nanoTime() - t0) * 44100 / 1000000000L; if (el > wr) { t0 = 0; wr = 0; return 0; } return wr - el; }
        @Override public synchronized void write(short[] p, int n) throws Exception { while (pend() + n > size) Thread.sleep(1); if (pend() == 0) { t0 = System.nanoTime(); wr = 0; } got.add(java.util.Arrays.copyOf(p, 2 * n)); wr += n; }
        @Override public synchronized long pending() { return pend(); }
        @Override public void gain(double g) { gain = g; }
        @Override public synchronized void flush() { flushes++; t0 = 0; wr = 0; }
        @Override public void close() { closed = true; }
        short[] left() { int n = 0; List<short[]> l; synchronized (this) { l = new ArrayList<>(got); } for (short[] s : l) n += s.length / 2; short[] o = new short[n]; n = 0; for (short[] s : l) for (int i = 0; i < s.length; i += 2) o[n++] = s[i]; return o; }
    }

    static final class FakeHost implements Raop.Host {
        final List<FakeSink> sinks = java.util.Collections.synchronizedList(new ArrayList<FakeSink>());
        volatile int vol = 40, begins = 0, ends = 0, dacp = -1; volatile double duck = 1; volatile boolean allow = true;
        @Override public String name() { return "Loa thử"; }
        @Override public boolean allowed() { return allow; }
        @Override public Raop.Sink sink(int rate, int lead) { FakeSink s = new FakeSink(); s.size = lead; sinks.add(s); return s; }
        @Override public void begin(String c) { begins++; }
        @Override public void end() { ends++; }
        @Override public int volume() { return vol; }
        @Override public void volume(int p) { vol = p; }
        @Override public void changed() { }
        @Override public void say(String l) { }
        @Override public int dacpPort(String id) { return dacp; }
        @Override public void dacpGone(String id) { }
        @Override public double duck() { return duck; }
        FakeSink last() { return sinks.get(sinks.size() - 1); }
    }

    /** Một phiên phát. */
    static final class Sender {
        final Socket s; final InputStream in; int cseq = 0; String head = "";
        final DatagramSocket audio = new DatagramSocket(), control = new DatagramSocket(), timing = new DatagramSocket();
        final byte[] key = new byte[16], iv = new byte[16];
        final java.util.Map<Integer, byte[]> sent = new java.util.concurrent.ConcurrentHashMap<>();
        volatile int resendAsked = 0; int serverPort, controlPort; final long skew = 777L * 1000000000L;          // đồng hồ máy phát lệch hẳn loa
        final InetAddress lo = InetAddress.getByName("127.0.0.1");
        volatile boolean answer = true;

        Sender(int port) throws Exception {
            s = new Socket(lo, port); s.setSoTimeout(5000); in = new java.io.BufferedInputStream(s.getInputStream());
            new java.util.Random(5).nextBytes(key); new java.util.Random(6).nextBytes(iv);
            run(timing, true); run(control, false);
        }
        long now() { return System.nanoTime() + skew; }
        void run(final DatagramSocket d, final boolean clock) {
            Thread t = new Thread(new Runnable() { @Override public void run() {
                byte[] b = new byte[200];
                try { while (true) {
                    DatagramPacket p = new DatagramPacket(b, b.length); d.receive(p);
                    if (clock) {
                        byte[] r = new byte[32]; r[0] = (byte) 0x80; r[1] = (byte) 0xd3; r[3] = 7;
                        System.arraycopy(b, 24, r, 8, 8); Raop.putNtp(r, 16, now()); Raop.putNtp(r, 24, now());
                        d.send(new DatagramPacket(r, 32, p.getSocketAddress()));
                    } else if ((b[1] & 255) == 0xd5) {
                        resendAsked++;
                        if (!answer) continue;
                        int f = (b[4] & 255) << 8 | b[5] & 255, n = (b[6] & 255) << 8 | b[7] & 255;
                        for (int i = 0; i < n; i++) { byte[] a = sent.get(f + i & 0xffff); if (a == null) continue; byte[] r = new byte[a.length + 4]; r[0] = (byte) 0x80; r[1] = (byte) 0xd6; r[3] = 1; System.arraycopy(a, 0, r, 4, a.length); d.send(new DatagramPacket(r, r.length, lo, controlPort)); }
                    }
                } } catch (Exception ignored) { }
            } }); t.setDaemon(true); t.start();
        }
        String ask(String method, String extra, byte[] body) throws Exception {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            o.write((method + " rtsp://127.0.0.1/1 RTSP/1.0\r\nCSeq: " + ++cseq + "\r\n" + extra + (body.length > 0 ? "Content-Length: " + body.length + "\r\n" : "") + "\r\n").getBytes("UTF-8")); o.write(body);
            s.getOutputStream().write(o.toByteArray());
            StringBuilder h = new StringBuilder();
            while (h.indexOf("\r\n\r\n") < 0) { int c = in.read(); if (c < 0) throw new Exception("đóng"); h.append((char) c); }
            head = h.toString();
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("Content-Length: (\\d+)").matcher(head);
            byte[] r = new byte[m.find() ? Integer.parseInt(m.group(1)) : 0];
            for (int n = 0; n < r.length; ) n += in.read(r, n, r.length - n);
            return head.substring(9, 12) + (r.length > 0 ? " " + new String(r, "UTF-8") : "");
        }
        String open(int seq, int rtp) throws Exception {
            java.security.interfaces.RSAKey k = (java.security.interfaces.RSAKey) Raop.key();
            Cipher c = Cipher.getInstance("RSA/ECB/OAEPWithSHA1AndMGF1Padding");
            c.init(Cipher.ENCRYPT_MODE, java.security.KeyFactory.getInstance("RSA").generatePublic(new java.security.spec.RSAPublicKeySpec(k.getModulus(), BigInteger.valueOf(65537))));
            String r = ask("ANNOUNCE", "Content-Type: application/sdp\r\nX-Apple-Client-Name: iPhone thử\r\n", ("v=0\r\nm=audio 0 RTP/AVP 96\r\na=rtpmap:96 AppleLossless\r\na=fmtp:96 352 0 16 40 10 14 2 255 0 0 44100\r\na=rsaaeskey:" + Raop.base64(c.doFinal(key)) + "\r\na=aesiv:" + Raop.base64(iv) + "\r\n").getBytes("UTF-8"));
            if (!r.equals("200")) return r;
            r = ask("SETUP", "Transport: RTP/AVP/UDP;unicast;interleaved=0-1;mode=record;control_port=" + control.getLocalPort() + ";timing_port=" + timing.getLocalPort() + "\r\nDACP-ID: 0ABC12\r\nActive-Remote: 4242\r\n", new byte[0]);
            if (!r.equals("200")) return r;
            serverPort = grab("server_port"); controlPort = grab("control_port");
            return ask("RECORD", "Range: npt=0-\r\nRTP-Info: seq=" + seq + ";rtptime=" + (rtp & 0xffffffffL) + "\r\n", new byte[0]);
        }
        int grab(String n) { java.util.regex.Matcher m = java.util.regex.Pattern.compile(n + "=(\\d+)").matcher(head); m.find(); return Integer.parseInt(m.group(1)); }
        /** Khung `rtp` đang gửi lúc này, ra loa sau `less` khung nữa (+ 0,25 giây cố định). */
        void sync(int rtp, int less, boolean first) throws Exception {
            byte[] b = new byte[20]; b[0] = (byte) (first ? 0x90 : 0x80); b[1] = (byte) 0xd4; b[3] = 7;
            be(b, 4, rtp - less); Raop.putNtp(b, 8, now()); be(b, 16, rtp);
            control.send(new DatagramPacket(b, 20, lo, controlPort));
        }
        static void be(byte[] b, int i, int v) { for (int k = 0; k < 4; k++) b[i + k] = (byte) (v >> 24 - 8 * k); }
        byte[] packet(int seq, int rtp, short[] left) throws Exception {
            BigInteger z = BigInteger.ZERO; int bits = 0;                                         // khung ALAC "nguyên dạng": 3 bit loại, 4 id, 12, 1 có-độ-dài, 2, 1 = không nén, rồi mẫu 16 bit
            byte[] o = new byte[(23 + 32 * left.length + 3 + 7) / 8]; int[] at = {0};
            put(o, at, 1, 3); put(o, at, 0, 4); put(o, at, 0, 12); put(o, at, 0, 1); put(o, at, 0, 2); put(o, at, 1, 1);
            for (short v : left) { put(o, at, v & 0xffff, 16); put(o, at, -v & 0xffff, 16); }
            put(o, at, 7, 3);
            Cipher c = Cipher.getInstance("AES/CBC/NoPadding"); c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new IvParameterSpec(iv));
            byte[] e = c.doFinal(o, 0, o.length & ~15); System.arraycopy(e, 0, o, 0, e.length);
            byte[] p = new byte[12 + o.length]; p[0] = (byte) 0x80; p[1] = 0x60; p[2] = (byte) (seq >> 8); p[3] = (byte) seq; be(p, 4, rtp); System.arraycopy(o, 0, p, 12, o.length);
            sent.put(seq & 0xffff, p);
            return p;
        }
        static void put(byte[] o, int[] at, int v, int n) { for (int i = n - 1; i >= 0; i--, at[0]++) if ((v >> i & 1) != 0) o[at[0] >> 3] |= 128 >> (at[0] & 7); }
        void send(byte[] p) throws Exception { audio.send(new DatagramPacket(p, p.length, lo, serverPort)); }
        void close() { try { s.close(); } catch (Exception ignored) { } audio.close(); control.close(); timing.close(); }
    }

    static short[] tone(int from, int n) { short[] s = new short[n]; for (int i = 0; i < n; i++) s[i] = (short) ((from >= 900000 ? -1 : 1) * (1 + (from + i) * 7919L % 20011) + (from == 5 ? 9000 : 0)); return s; }
    /** Tìm đoạn trong bản ghi; trả vị trí, -1 nếu không có nguyên vẹn. */
    static int find(short[] a, short[] b) { for (int i = 0; i + b.length <= a.length; i++) { int k = 0; while (k < b.length && a[i + k] == b[k]) k++; if (k == b.length) return i; } return -1; }

    static void eq(String n, Object want, Object got) { Tests.eq(n, want, got); }

    static void run() throws Exception {
        // ---- đọc số, thẻ, khóa
        byte[] t = new byte[8]; Raop.putNtp(t, 0, 1234567890123456789L); eq("giờ NTP khứ hồi", true, Math.abs(Raop.ntp(t, 0) - 1234567890123456789L) < 3);
        eq("base64 khứ hồi", "68656c6c6f21", new BigInteger(1, Raop.unbase64(Raop.base64("hello!".getBytes()))).toString(16));
        eq("base64 thiếu dấu =", "hell", new String(Raop.unbase64("aGVsbA")));
        eq("thanh âm lượng", "0,50,100,100", Raop.percent(-30) + "," + Raop.percent(-15) + "," + Raop.percent(0) + "," + Raop.percent(5));
        eq("gửi âm lượng về điện thoại", "setproperty?dmcp.device-volume=-15.000000", Raop.volumeCmd(50));
        eq("tắt tiếng", "setproperty?dmcp.device-volume=-144.000000", Raop.volumeCmd(0));
        String[] tags = new String[3]; ByteArrayOutputStream d = new ByteArrayOutputStream();
        for (String[] x : new String[][]{{"minm", "Bài hát"}, {"asar", "Ca sĩ"}, {"asal", "Đĩa"}}) { byte[] v = x[1].getBytes("UTF-8"); d.write(x[0].getBytes()); d.write(new byte[]{0, 0, 0, (byte) v.length}); d.write(v); }
        ByteArrayOutputStream w = new ByteArrayOutputStream(); w.write("mlit".getBytes()); w.write(new byte[]{0, 0, 0, (byte) d.size()}); w.write(d.toByteArray());
        Raop.dmap(w.toByteArray(), 0, w.size(), tags, 0); eq("thẻ bài hát", "Bài hát|Ca sĩ|Đĩa", tags[0] + "|" + tags[1] + "|" + tags[2]);
        Raop.dmap(new byte[]{'m', 'l', 'i', 't', 127, -1, -1, -1, 0}, 0, 9, tags, 0);
        eq("mã loa", "12345A5A5A1B", id(AirPlay.mac("10:34:5a"))); eq("mã loa ngắn vẫn đủ 6 byte", 6, AirPlay.mac(null).length);
        eq("tên loa bỏ dấu chấm", "Loa phòng khách 2 1", AirPlay.clean("Loa phòng khách 2.1"));
        eq("tên loa không quá dài", true, AirPlay.clean(new String(new char[80]).replace('\0', 'ộ')).getBytes("UTF-8").length <= 48);
        java.security.interfaces.RSAKey k = (java.security.interfaces.RSAKey) Raop.key();
        Cipher c = Cipher.getInstance("RSA/ECB/PKCS1Padding"); c.init(Cipher.DECRYPT_MODE, java.security.KeyFactory.getInstance("RSA").generatePublic(new java.security.spec.RSAPublicKeySpec(k.getModulus(), BigInteger.valueOf(65537))));
        byte[] ch = new byte[16]; ch[3] = 9; byte[] an = c.doFinal(Raop.unbase64(Raop.answer(Raop.base64(ch), new byte[]{10, 0, 0, 7}, new byte[]{1, 2, 3, 4, 5, 6})));
        eq("trả lời câu đố", "32,9,10,7,1,6,0", an.length + "," + an[3] + "," + an[16] + "," + an[19] + "," + an[20] + "," + an[25] + "," + an[31]);

        // ---- mDNS
        Mdns m = new Mdns("xluc-r1"); m.publish("_raop._tcp.local", new Mdns.Service("0211@Loa phòng", 5001, Raop.txt()));
        byte[] ip = {10, 0, 0, 7}, a = m.respond(Mdns.query("_raop._tcp.local", 12), ip, 8080, false);
        eq("mDNS: thấy AirPlay", true, a != null && Tests.indexOf(a, "0211@Loa phòng".getBytes("UTF-8")) > 0 && Tests.indexOf(a, "et=0,1".getBytes()) > 0 && Tests.indexOf(a, new byte[]{0x13, (byte) 0x89}) > 0);
        eq("mDNS: hỏi đúng tên dịch vụ", true, m.respond(Mdns.query("0211@LOA PHÒNG._raop._tcp.local".replace("PHÒNG", "phòng"), 33), ip, 8080, false) != null);
        eq("mDNS: hỏi http không lẫn AirPlay", true, Tests.indexOf(m.respond(Mdns.query("_http._tcp.local", 12), ip, 8080, false), "et=0,1".getBytes()) < 0);
        Mdns phone = new Mdns("ip"); phone.publish("_dacp._tcp.local", new Mdns.Service("iTunes_Ctrl_000ABC12", 3689, new String[]{"txtvers=1"}));
        m.learn(phone.respond(Mdns.query("_dacp._tcp.local", 12), ip, 80, false)); eq("mDNS: cổng điều khiển của iPhone", 3689, m.dacpPort("0ABC12"));
        m.learn(new byte[]{0, 0, (byte) 0x84, 0, 0, 0, 0, 9, 0, 0, 0, 0, 5}); m.publish("_raop._tcp.local", null);
        eq("mDNS: tắt AirPlay thì thôi trả lời", null, m.respond(Mdns.query("_raop._tcp.local", 12), ip, 8080, false));

        // ---- phát thật qua mạng: số thứ tự và mốc giờ đều quay vòng, mất 1/7 gói, đảo từng cặp
        FakeHost h = new FakeHost(); Raop r = new Raop(h, new byte[]{2, 1, 2, 3, 4, 5}); r.start();
        Sender p = new Sender(r.port);
        eq("OPTIONS", true, p.ask("OPTIONS", "Apple-Challenge: " + Raop.base64(ch) + "\r\n", new byte[0]).equals("200") && p.head.contains("Apple-Response: ") && !p.head.contains("=\r\n") && p.head.contains("ANNOUNCE"));
        eq("phương thức lạ", "501", p.ask("POST", "", "abc".getBytes()));
        eq("SETUP trước ANNOUNCE bị từ chối", "455", p.ask("SETUP", "Transport: x\r\n", new byte[0]));
        final int seq = 65500, rtp = 0xffffffff - 352 * 60, n = 250;
        eq("mở phiên", "200", p.open(seq, rtp)); eq("đã báo bắt đầu", 1, h.begins); eq("đang nối", true, r.active());
        p.ask("SET_PARAMETER", "Content-Type: text/parameters\r\n", "volume: -15.000000\r\n".getBytes()); eq("kéo âm lượng", 50, h.vol);
        p.ask("SET_PARAMETER", "Content-Type: application/x-dmap-tagged\r\n", w.toByteArray()); eq("tên bài", "Bài hát", r.session().title); eq("tên máy", "iPhone thử", r.session().client);
        p.ask("SET_PARAMETER", "Content-Type: text/parameters\r\n", ("progress: " + (rtp & 0xffffffffL) + "/" + (rtp & 0xffffffffL) + "/" + (rtp + 44100 * 200 & 0xffffffffL) + "\r\n").getBytes());
        eq("âm lượng trả về", true, p.ask("GET_PARAMETER", "Content-Type: text/parameters\r\n", "volume\r\n".getBytes()).startsWith("200 volume: -15.0"));
        Thread.sleep(250);
        p.sync(rtp, 22050, true);
        byte[] hold = null;
        for (int i = 0; i < n; i++) {                                                          // 2 giây nhạc, gửi trước 0,75 giây
            byte[] x = p.packet(seq + i & 0xffff, rtp + 352 * i, tone(352 * i, 352));
            if (i % 7 == 3) continue;
            if (i % 10 == 4) hold = x; else { p.send(x); if (hold != null) { p.send(hold); hold = null; } }
            if (i % 10 == 9) p.send(x);                                                        // gói trùng
            if (i > 40) Thread.sleep(6);
        }
        Thread.sleep(1200);
        FakeSink k1 = h.last(); int at = find(k1.left(), tone(0, 352 * n));
        eq("tiếng ra đúng từng mẫu dù mất và đảo gói", true, at >= 0); eq("có xin lại gói", true, p.resendAsked > 0);
        eq("không mất gói, không giật nhịp", "0,0", r.session().player.lost() + "," + r.session().player.jumps());
        long[] pos = r.session().position(); eq("vị trí bài (~2 giây / 200 giây)", true, pos[1] == 200000 && pos[0] > 1300 && pos[0] < 2900);

        // ---- điện thoại tạm dừng rồi phát tiếp chỗ khác
        eq("FLUSH", "200", p.ask("FLUSH", "RTP-Info: seq=" + (seq + n & 0xffff) + ";rtptime=" + (rtp + 352 * n & 0xffffffffL) + "\r\n", new byte[0]));
        Thread.sleep(400); eq("đã im", false, r.playing()); eq("vẫn giữ phiên", true, r.active()); eq("đã xóa đệm", true, k1.flushes > 0);
        p.answer = false; h.duck = .15;
        p.sync(rtp + 352 * n, 13230, true);
        p.send(p.packet(seq + n - 1 & 0xffff, rtp + 352 * (n - 1), tone(5, 352)));            // gói cũ tới muộn: phải bỏ
        for (int i = n; i < n + 90; i++) { byte[] x = p.packet(seq + i & 0xffff, rtp + 352 * i, tone(900000 + 352 * i, 352)); if (i != n + 50) p.send(x); if (i > n + 20) Thread.sleep(6); }
        Thread.sleep(900);
        short[] all = k1.left(); int b1 = find(all, tone(900000 + 352 * n, 352 * 50)), b2 = find(all, tone(900000 + 352 * (n + 51), 352 * 39));
        eq("phát tiếp đúng chỗ", true, b1 >= 0); eq("mất hẳn một gói: vẫn đúng nhịp", 352 * 51, b2 - b1); eq("đếm gói mất", 1, r.session().player.lost());
        eq("nhỏ tiếng khi trợ lý nói", true, k1.gain > .1 && k1.gain < .2); eq("gói cũ không phát lại", -1, find(all, tone(5, 352)));

        // ---- điều khiển ngược về điện thoại (DACP)
        final ServerSocket ds = new ServerSocket(0); h.dacp = ds.getLocalPort(); final String[] req = new String[1];
        Thread dt = new Thread(new Runnable() { @Override public void run() { try (Socket x = ds.accept()) { byte[] q = new byte[500]; int l = x.getInputStream().read(q); req[0] = new String(q, 0, l); x.getOutputStream().write("HTTP/1.1 204 No Content\r\n\r\n".getBytes()); } catch (Exception ignored) { } } }); dt.start();
        eq("gửi lệnh chuyển bài", true, r.remote("nextitem")); eq("đúng lệnh, đúng mã", true, req[0].startsWith("GET /ctrl-int/1/nextitem ") && req[0].contains("Active-Remote: 4242\r\n"));
        ds.close(); eq("điện thoại không nghe lệnh", false, r.remote("pause"));

        // ---- máy khác giành quyền; máy cũ ngắt muộn không đụng phiên mới
        Sender q = new Sender(r.port); eq("máy thứ hai giành quyền", "200", q.open(5, 1000)); Thread.sleep(150);
        eq("máy cũ bị ngắt", true, k1.closed); eq("máy mới vẫn phát được", true, r.active()); eq("giành quyền chưa phải kết thúc", 0, h.ends);
        h.allow = false; Sender z = new Sender(r.port); eq("đang báo thức: từ chối", "453", z.open(1, 1)); eq("phiên cũ không bị ảnh hưởng", true, r.active()); z.close();
        r.bye(); eq("loa mở nhạc khác: im ngay", false, r.active()); Thread.sleep(300); eq("đã trả loa", true, h.last().closed); eq("báo kết thúc một lần", 1, h.ends);

        // ---- dữ liệu hỏng không làm chết máy nhận
        java.util.Random rnd = new java.util.Random(1); h.allow = true;
        for (int i = 0; i < 12; i++) try (Socket x = new Socket("127.0.0.1", r.port)) { byte[] g = new byte[300]; rnd.nextBytes(g); x.getOutputStream().write(i % 3 == 0 ? "ANNOUNCE x RTSP/1.0\r\nContent-Length: 99999999\r\n\r\n".getBytes() : i % 3 == 1 ? "ANNOUNCE x RTSP/1.0\r\nCSeq: 1\r\nContent-Length: 20\r\n\r\na=fmtp:96 1 2 3 bad!".getBytes() : g); } catch (Exception ignored) { }
        Sender e = new Sender(r.port); eq("vẫn nhận phiên mới sau dữ liệu hỏng", "200", e.open(9, 5000));
        for (int i = 0; i < 60; i++) { byte[] g = new byte[rnd.nextInt(1500) + 1]; rnd.nextBytes(g); g[0] = (byte) 0x80; if (g.length > 1) g[1] = (byte) (i % 2 == 0 ? 0x60 : 0xd4); e.send(g); }
        Thread.sleep(100); eq("gói rác không làm rớt phiên", "200", e.ask("OPTIONS", "", new byte[0]));
        eq("ngắt", "200", e.ask("TEARDOWN", "", new byte[0])); Thread.sleep(150); eq("hết phiên", false, r.active());
        Sender g = new Sender(r.port); r.goneSecs = 1; g.open(1, 1); Thread.sleep(300); g.sync(1, 22050, true); for (int i = 0; i < 80; i++) g.send(g.packet(i + 1, 1 + 352 * i, tone(i, 352))); g.timing.close(); Thread.sleep(300);
        eq("còn nối khi vừa mất hút", true, r.active()); long until = System.currentTimeMillis() + 7000; while (r.active() && System.currentTimeMillis() < until) Thread.sleep(100);
        eq("máy phát biến mất thì trả loa", false, r.active()); g.close();
        p.close(); q.close(); e.close(); r.stop(); eq("đã đóng cổng", 0, r.port);
    }
    static String id(byte[] m) { StringBuilder s = new StringBuilder(); for (byte b : m) s.append(String.format("%02X", b & 255)); return s.toString(); }
}
