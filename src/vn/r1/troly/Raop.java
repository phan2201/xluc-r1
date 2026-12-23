package vn.r1.troly;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Nhận nhạc AirPlay (đời 1, RAOP) từ iPhone, iPad, máy Mac. Tự viết theo giao thức mà shairport-sync ghi lại:
 * RTSP trên TCP để điều khiển; UDP cho tiếng (ALAC, mã hóa AES), đồng bộ giờ và xin gửi lại gói mất; DACP để bảo điện thoại chuyển bài / dừng.
 * Máy phát gửi trước khoảng 2 giây nên WiFi giật nhẹ không đứt tiếng. Đồng hồ hai bên lệch thì chèn / bớt từng mẫu một, tai không nhận ra.
 */
final class Raop {
    /** Phần nối với app (thay được khi kiểm thử). */
    interface Host {
        String name();                                       // tên hiện trên iPhone
        boolean allowed();                                   // đang bật AirPlay
        Sink sink(int rate, int lead) throws Exception;          // lead: số khung loa giữ sẵn trước giờ phát
        void begin(String client);                           // sắp phát: dừng nhạc của loa
        void end();                                          // máy phát đã ngắt
        int volume();                                        // âm lượng của loa, 0–100
        void volume(int pct);                                // người dùng kéo âm lượng trên điện thoại, 0–100
        void changed();                                      // tên bài / trạng thái đổi
        void say(String log);
        int dacpPort(String id);                             // tìm cổng điều khiển của máy phát; -1 nếu chưa thấy
        void dacpGone(String id);                            // cổng đó không nối được: lần sau tìm lại
        double duck();                                       // 1 = bình thường, nhỏ hơn khi trợ lý nghe / nói
    }

    /** Nơi phát ra tiếng: AudioTrack trên loa. */
    interface Sink {
        void write(short[] stereo, int frames) throws Exception;     // chờ tới khi nhận hết
        long pending();                                              // số khung đã đưa vào mà chưa ra loa
        void gain(double g);
        void flush();
        void close();
    }

    /**
     * Khóa RSA của AirPort Express: mọi máy nhận AirPlay đời 1 mã nguồn mở (shairport-sync, Kodi…) đều dùng chung khóa này,
     * iPhone đòi đúng nó mới chịu phát. Không phải bí mật của app hay của người dùng.
     */
    private static final String KEY = "MIIEvwIBADANBgkqhkiG9w0BAQEFAASCBKkwggSlAgEAAoIBAQDn10TyouJ4i2wfVaCOtwVEqPp5RaqL5sYs5fUcvdTcaEL+PRCD3S7ewb/UJS3ALm85i98OYUjqhIVeLkQtptYmZPZ0"
        + "ofMEkpreT2iT7y325xGox3oNkcnZgIIuUNEpIq/qQOqfDhTA92k4xfOIL8AyPdn+VRVfUbtZIcIBYp/XM1LV4u+qv5ugSNe4E6K2dn9sPM8etM5nPQN7DS6jDF//6wb40Ird5AlXGpxo"
        + "n+8QcohV3Yz7movvXIlD7ztfqhXd5pi+3fNZlgPrPm9hNyu2KPZVn1maeL9QBoeqf0l2wFYtQSlW+JieGKY1W9gVl4JeD8h1ND7HghF2Jc2/mER7AgMBAAECggEBAOXwDHL1d9YEuaTO"
        + "QSKqhLAXQ+yZWs/Mf0qyfAsYf5BmW+NZ3xJZgY3u7XnTse+EXk3d2smhVTc7XicNjhMVABouUn1UzfkACldovJjURGs3u70Asp3YtTBiEzsqbnf07jJQViKQTacg+xwSwDmW2nE6BQYJ"
        + "jtvt7Pk20PqcvVkpq7Dto1eZUC+YlNy4/FaaiS0XeAMkorbDFm40ZwkTS4VAQbhncGtY/vKg25Ird2KLaOaWk8evQ78qc9C3Mjd6C6F7RPBR6b95hJ3LMzJXH9inCTPC1gvexHmTSj2s"
        + "pAu28vN8Cp0HEG6tyLNpoD8vQciACY6K3UYkDaxozFNU82ECgYEA9+C/Wh5nGDGai2IJwxcURARZ+XOFZhOxeuFQi7PmMW5rf0YtL31kQSuEt2vCPysMNWJFUnmyQ6n3MW+VgAezTGH3"
        + "aOLUTtX/KycoF+wys+STkpIo+ueOd0yg9169adWSAnmPEW42DGQ4sy4b2LncHjIy8NMJGIg8xD743aIsNpECgYEA72//+ZTx5WRBqgA1/RmgyNbwI3jHBYDZxIQgeR30B8WR+26/yjIs"
        + "MIbdkB/S+uGuu2St9rt5/4BRvr0M2CCriYdABgGnsv6TkMrMmsq47Sv5HRhtj2lkPX7+D11W33V3otA16lQT/JjY8/kI2gWaN52kscw48V1WCoPMMXFTyEsCgYEA0OuvvEAluoGMdXAj"
        + "NDhOj2lvgE16oOd2TlB7t9Pf78fWeMZoLT+tcTRBvurnJKCewJvcO8BwnJEz1Ins4qUa3QUxJ0kPkobRc8ikBU3CCldcfkwMmDT0od6HSRej5ADq+IUGLbXLfjQ2iecR91/ng9fhkZL9"
        + "dpzVQr6kuQEH7NECgYB/QBjcfeopLaUwQjhvMQWgd4rcbz3mkNordMUFWYPt9XRmGi/Xt96AU8zA4gjwyKxib1l9PZnSzlGjezmuS36e8sB18L89g8rNMtqWkZLCiZI1glwH0c0yWaGQ"
        + "bNzUmcthPiLJTLHqlxkGYJ3xsPSLBj8XNyA0NpSZtf35cO9EDQKBgQCQTukg+UTvWq98lCCgD16bSAgsC4Tg+7XdoqImd9+3uEiNsr7mTJvdPKxm+jIOdvcc4q8icru9dsq5TghKDEHZ"
        + "sHcdxjNAwazPWonaAbQ3mG8mnPDCFuFeoUoDjNppKvDrbbAOeIArkyUgTS0gAoo/jLE0aOgPZBiOEEa6G+RYpg==";

    private static java.security.PrivateKey key;
    static synchronized java.security.PrivateKey key() throws Exception {
        if (key == null) key = java.security.KeyFactory.getInstance("RSA").generatePrivate(new java.security.spec.PKCS8EncodedKeySpec(unbase64(KEY)));
        return key;
    }

    static byte[] unbase64(String s) {
        int[] t = new int[128];
        java.util.Arrays.fill(t, -1);
        String abc = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
        for (int i = 0; i < 64; i++) t[abc.charAt(i)] = i;
        java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
        int v = 0, n = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= 128 || t[c] < 0) continue;
            v = v << 6 | t[c]; n += 6;
            if (n >= 8) { n -= 8; o.write(v >> n); v &= (1 << n) - 1; }
        }
        return o.toByteArray();
    }

    static String base64(byte[] b) {
        String abc = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
        StringBuilder o = new StringBuilder();
        for (int i = 0; i < b.length; i += 3) {
            int v = (b[i] & 255) << 16 | (i + 1 < b.length ? (b[i + 1] & 255) << 8 : 0) | (i + 2 < b.length ? b[i + 2] & 255 : 0);
            for (int k = 0; k < 4 && i + k <= b.length; k++) o.append(abc.charAt(v >> 18 - 6 * k & 63));
        }
        return o.toString();
    }

    /** Trả lời câu đố của máy phát: ký (câu đố + địa chỉ loa + mã loa) bằng khóa AirPort Express. */
    static String answer(String challenge, byte[] ip, byte[] mac) throws Exception {
        byte[] c = unbase64(challenge);
        if (c.length > 16) throw new Exception("câu đố dài quá");
        byte[] m = new byte[Math.max(32, c.length + ip.length + 6)];
        System.arraycopy(c, 0, m, 0, c.length);
        System.arraycopy(ip, 0, m, c.length, ip.length);
        System.arraycopy(mac, 0, m, c.length + ip.length, 6);
        Cipher k = Cipher.getInstance("RSA/ECB/PKCS1Padding");
        k.init(Cipher.ENCRYPT_MODE, key());
        return base64(k.doFinal(m));
    }

    final Host host;
    final byte[] mac;
    private volatile ServerSocket server;
    private volatile Session now;
    volatile int port = 0;
    int goneSecs = 45;                                       // máy phát mất hút (hết pin, ra khỏi WiFi) bao lâu thì trả loa
    private volatile boolean begun = false;                  // đã gọi host.begin mà chưa end (giành quyền thì giữ nguyên)

    Raop(Host host, byte[] mac) { this.host = host; this.mac = mac; }

    String id() { StringBuilder s = new StringBuilder(); for (byte b : mac) s.append(String.format(java.util.Locale.US, "%02X", b & 255)); return s.toString(); }

    static String[] txt() {
        return new String[]{"txtvers=1", "ch=2", "cn=0,1", "ek=1", "et=0,1", "sv=false", "da=true", "sr=44100", "ss=16", "pw=false", "vn=65537", "tp=TCP,UDP", "vs=105.1", "am=XLUCR1", "fv=76400.10", "sf=0x4", "md=0,1,2"};
    }

    synchronized void start() throws IOException {
        if (server != null) return;
        ServerSocket s = null;
        for (int p = 5000; p < 5010 && s == null; p++) try { s = new ServerSocket(); s.setReuseAddress(true); s.bind(new InetSocketAddress(p), 5); } catch (IOException e) { try { s.close(); } catch (Exception ignored) { } s = null; }
        if (s == null) s = new ServerSocket(0);
        server = s;
        port = s.getLocalPort();
        final ServerSocket ss = s;
        new Thread(new Runnable() { @Override public void run() {
            while (!ss.isClosed()) try {
                final Socket c = ss.accept();
                new Thread(new Runnable() { @Override public void run() { new Session(c).run(); } }, "airplay").start();
            } catch (IOException e) { if (!ss.isClosed()) try { Thread.sleep(500); } catch (InterruptedException x) { return; } }
        } }, "airplay-accept").start();
    }

    synchronized void stop() {
        ServerSocket s = server;
        server = null;
        port = 0;
        if (s != null) try { s.close(); } catch (IOException ignored) { }
        drop();
    }

    /** Ngắt phiên đang phát (loa tự mở nhạc khác, người dùng nói dừng). */
    void drop() { Session s = now; if (s != null) s.close(); }

    void bye() { Session s = now; if (s != null) { if (s.recording) s.bye(); else s.close(); } }

    boolean active() { Session s = now; return s != null && s.recording; }
    boolean playing() { Session s = now; return s != null && s.recording && s.player != null && s.player.audible; }
    Session session() { return now; }

    /** Bảo máy phát: playpause | pause | play | nextitem | previtem | stop. false nếu không gửi được. */
    boolean remote(String cmd) { Session s = now; return s != null && s.dacp(cmd); }

    // ------------------------------------------------------------------ một máy phát đang nối

    final class Session {
        private final Socket sock;
        volatile boolean recording = false, closed = false;
        private boolean heard = false;

        private Alac alac;
        private byte[] aesKey, aesIv;
        private volatile long alive = System.nanoTime();     // lần cuối nghe thấy máy phát
        private DatagramSocket audio, control, timing;
        private int peerControl, peerTiming;
        volatile Player player;
        private volatile String activeRemote = "", dacpId = "";
        volatile String client = "", title = "", artist = "", album = "";
        volatile byte[] art;
        volatile String artType = "image/jpeg";
        volatile long artVersion = 0;
        volatile int[] progress;                              // rtp: đầu bài, hiện tại, cuối bài
        volatile double volumeDb = 0;
        private boolean volumeSet = false;

        Session(Socket s) { sock = s; volumeDb = host.volume() * .3 - 30; }
        Raop outer() { return Raop.this; }

        void run() {
            try {
                sock.setTcpNoDelay(true);
                sock.setKeepAlive(true);
                InputStream in = new BufferedInputStream(sock.getInputStream(), 8192);
                OutputStream out = sock.getOutputStream();
                while (!closed) {
                    String first = line(in);
                    if (first == null) break;
                    if (first.isEmpty()) continue;
                    alive = System.nanoTime();
                    Map<String, String> h = new LinkedHashMap<>();
                    for (String l; (l = line(in)) != null && !l.isEmpty(); ) { int c = l.indexOf(':'); if (c > 0) h.put(l.substring(0, c).trim().toLowerCase(java.util.Locale.US), l.substring(c + 1).trim()); if (h.size() > 100) throw new IOException("quá nhiều dòng"); }
                    int len = h.containsKey("content-length") ? Integer.parseInt(h.get("content-length")) : 0;
                    if (len < 0 || len > 8 << 20) throw new IOException("nội dung quá lớn");
                    byte[] body = new byte[len];
                    for (int n = 0; n < len; ) { int r = in.read(body, n, len - n); if (r < 0) throw new IOException("đứt giữa chừng"); n += r; }
                    String method = first.split(" ")[0];
                    Map<String, String> r = new LinkedHashMap<>();
                    byte[] rb = new byte[0];
                    int code = 200;
                    if (h.containsKey("apple-challenge")) try { r.put("Apple-Response", answer(h.get("apple-challenge"), sock.getLocalAddress().getAddress(), mac)); } catch (Exception e) { host.say("AirPlay: " + e); }
                    try {
                        switch (method) {
                            case "OPTIONS": r.put("Public", "ANNOUNCE, SETUP, RECORD, PAUSE, FLUSH, TEARDOWN, OPTIONS, GET_PARAMETER, SET_PARAMETER"); break;
                            case "ANNOUNCE": code = announce(new String(body, "UTF-8"), h); break;
                            case "SETUP": code = setup(h, r); break;
                            case "RECORD": code = record(h, r); break;
                            case "FLUSH": case "PAUSE": if (player != null) player.flushTo(rtptime(h), h.containsKey("rtp-info")); break;
                            case "SET_PARAMETER": parameter(h, body); break;
                            case "GET_PARAMETER": if (new String(body, "UTF-8").startsWith("volume")) { r.put("Content-Type", "text/parameters"); rb = String.format(java.util.Locale.US, "volume: %.6f\r\n", volumeDb).getBytes("UTF-8"); } break;
                            case "TEARDOWN": r.put("Connection", "close"); break;
                            default: code = 501;
                        }
                    } catch (IllegalStateException | IOException e) { throw e; }
                    catch (Exception e) { host.say("AirPlay " + method + ": " + e); code = 400; }
                    StringBuilder o = new StringBuilder("RTSP/1.0 ").append(code).append(code == 200 ? " OK" : code == 453 ? " Not Enough Bandwidth" : " Error").append("\r\n");
                    if (h.containsKey("cseq")) o.append("CSeq: ").append(h.get("cseq")).append("\r\n");
                    o.append("Server: AirTunes/105.1\r\n");
                    for (Map.Entry<String, String> e : r.entrySet()) o.append(e.getKey()).append(": ").append(e.getValue()).append("\r\n");
                    if (rb.length > 0) o.append("Content-Length: ").append(rb.length).append("\r\n");
                    o.append("\r\n");
                    java.io.ByteArrayOutputStream all = new java.io.ByteArrayOutputStream();
                    all.write(o.toString().getBytes("UTF-8"));
                    all.write(rb);
                    synchronized (this) { out.write(all.toByteArray()); out.flush(); }
                    if (method.equals("TEARDOWN")) break;
                }
            } catch (Exception e) { if (!closed) host.say("AirPlay: mất kết nối với máy phát (" + e.getMessage() + ")"); }
            finally { close(); }
        }

        private String line(InputStream in) throws IOException {
            java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
            int c;
            while ((c = in.read()) >= 0 && c != '\n') { if (c != '\r') b.write(c); if (b.size() > 16384) throw new IOException("dòng quá dài"); }
            return c < 0 && b.size() == 0 ? null : b.toString("UTF-8");
        }

        private int rtptime(Map<String, String> h) {
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("rtptime=(\\d+)").matcher(String.valueOf(h.get("rtp-info")));
            return m.find() ? (int) Long.parseLong(m.group(1)) : 0;
        }

        private int announce(String sdp, Map<String, String> h) throws Exception {
            if (!host.allowed()) return 453;
            String fmtp = null, iv = null, k = null;
            boolean pcm = false;
            for (String l : sdp.split("\r?\n")) {
                if (l.startsWith("a=rtpmap:96 L16/44100/2")) pcm = true;
                else if (l.startsWith("a=fmtp:")) fmtp = l.substring(7);
                else if (l.startsWith("a=aesiv:")) iv = l.substring(8);
                else if (l.startsWith("a=rsaaeskey:")) k = l.substring(12);
            }
            if ((iv == null) != (k == null)) return 456;
            if (k != null) {
                Cipher c = Cipher.getInstance("RSA/ECB/OAEPWithSHA1AndMGF1Padding");
                c.init(Cipher.DECRYPT_MODE, key());
                aesKey = c.doFinal(unbase64(k));
                aesIv = unbase64(iv);
                if (aesKey.length != 16 || aesIv.length != 16) return 456;
            }
            if (!pcm) { if (fmtp == null) return 415; alac = new Alac(fmtp); }
            client = h.containsKey("x-apple-client-name") ? h.get("x-apple-client-name") : sock.getInetAddress().getHostAddress();
            Session old;
            synchronized (Raop.this) { old = now; now = this; }
            if (old != null && old != this) { host.say("AirPlay: " + client + " giành quyền phát"); old.close(); }
            return 200;
        }

        private int setup(Map<String, String> h, Map<String, String> r) throws Exception {
            if (now != this) return 455;
            java.util.regex.Matcher c = java.util.regex.Pattern.compile("control_port=(\\d+)").matcher(String.valueOf(h.get("transport"))), t = java.util.regex.Pattern.compile("timing_port=(\\d+)").matcher(String.valueOf(h.get("transport")));
            if (!c.find() || !t.find()) return 451;
            peerControl = Integer.parseInt(c.group(1));
            peerTiming = Integer.parseInt(t.group(1));
            if (h.containsKey("active-remote")) activeRemote = h.get("active-remote").replaceAll("[^0-9A-Za-z]", "");
            if (h.containsKey("dacp-id")) dacpId = h.get("dacp-id").replaceAll("[^0-9A-Za-z]", "");
            if (player == null) {
                audio = new DatagramSocket(); control = new DatagramSocket(); timing = new DatagramSocket();
                audio.setReceiveBufferSize(1 << 18);
                player = new Player(this, alac == null ? 44100 : alac.rate, alac == null ? 352 : alac.frames);
                player.mute(volumeDb <= -100);
                listen(audio, "airplay-audio");
                listen(control, "airplay-control");
                clock();
            }
            r.put("Transport", "RTP/AVP/UDP;unicast;interleaved=0-1;mode=record;control_port=" + control.getLocalPort() + ";timing_port=" + timing.getLocalPort() + ";server_port=" + audio.getLocalPort());
            r.put("Session", "1");
            return 200;
        }

        private int record(Map<String, String> h, Map<String, String> r) {
            if (now != this || player == null) return 451;
            r.put("Audio-Latency", "11025");
            if (h.containsKey("rtp-info")) player.flushTo(rtptime(h), true);
            if (!recording) {
                recording = begun = heard = true;
                host.say("AirPlay: " + client + " bắt đầu phát");
                host.begin(client);
                if (volumeDb > -100 && volumeSet) host.volume(percent(volumeDb));
                player.start();
            }
            host.changed();
            return 200;
        }

        private void parameter(Map<String, String> h, byte[] body) throws Exception {
            String ct = String.valueOf(h.get("content-type"));
            if (ct.startsWith("text/parameters")) {
                for (String l : new String(body, "UTF-8").split("\r?\n")) {
                    int c = l.indexOf(':');
                    if (c < 0) continue;
                    String v = l.substring(c + 1).trim();
                    if (l.startsWith("volume")) { volumeDb = Double.parseDouble(v); volumeSet = true; if (player != null) player.mute(volumeDb <= -100); if (recording && volumeDb > -100) host.volume(percent(volumeDb)); }
                    else if (l.startsWith("progress")) { String[] p = v.split("/"); if (p.length == 3) progress = new int[]{(int) Long.parseLong(p[0].trim()), (int) Long.parseLong(p[1].trim()), (int) Long.parseLong(p[2].trim())}; }
                }
            } else if (ct.startsWith("application/x-dmap-tagged")) {
                String[] t = new String[3];
                dmap(body, 0, body.length, t, 0);
                title = t[0] == null ? "" : t[0]; artist = t[1] == null ? "" : t[1]; album = t[2] == null ? "" : t[2];
            } else if (ct.startsWith("image/")) {
                boolean none = ct.startsWith("image/none") || body.length < 100;
                art = none ? null : body;
                artType = ct;
                artVersion = System.currentTimeMillis();
            }
            host.changed();
        }

        /** Vị trí trong bài {đang ở, độ dài} ms; null nếu máy phát không cho biết. */
        long[] position() {
            int[] p = progress;
            Player q = player;
            if (p == null || q == null) return null;
            int cur = q.heard(p[1]);
            return new long[]{Math.max(0, (long) (cur - p[0]) * 1000 / q.rate), Math.max(0, (long) (p[2] - p[0]) * 1000 / q.rate)};
        }

        private void listen(final DatagramSocket s, String name) {
            Thread t = new Thread(new Runnable() { @Override public void run() {
                byte[] b = new byte[4096];
                Cipher aes = null;
                while (!closed) try {
                    DatagramPacket p = new DatagramPacket(b, b.length);
                    s.receive(p);
                    if (!p.getAddress().equals(sock.getInetAddress())) continue;
                    int n = p.getLength(), type = b[1] & 0x7f;
                    if (type == 0x54) { if (n >= 20) player.sync(num(b, 4), ntp(b, 8), num(b, 16), (b[2] & 255) << 8 | b[3] & 255); continue; }
                    int o = type == 0x56 ? 4 : type == 0x60 ? 0 : -1;
                    if (o < 0 || n - o - 12 < 16) continue;
                    if (aesKey != null) {
                        if (aes == null) aes = Cipher.getInstance("AES/CBC/NoPadding");
                        aes.init(Cipher.DECRYPT_MODE, new SecretKeySpec(aesKey, "AES"), new IvParameterSpec(aesIv));
                        int len = (n - o - 12) & ~15;
                        byte[] d = aes.doFinal(b, o + 12, len);
                        System.arraycopy(d, 0, b, o + 12, len);
                    }
                    short[] pcm = new short[player.frames * 2];
                    int f;
                    try {
                        if (alac != null) synchronized (alac) { f = alac.decode(b, o + 12, n - o - 12, pcm); }
                        else { f = Math.min(player.frames, (n - o - 12) / 4); for (int i = 0; i < f * 2; i++) pcm[i] = (short) (b[o + 12 + 2 * i] << 8 | b[o + 13 + 2 * i] & 255); }
                    } catch (RuntimeException e) { player.bad++; continue; }
                    player.put((b[o + 2] & 255) << 8 | b[o + 3] & 255, num(b, o + 4), pcm, f, type == 0x56);
                } catch (Exception e) { if (!closed && !s.isClosed()) { host.say("AirPlay: " + e); try { Thread.sleep(50); } catch (InterruptedException x) { return; } } else return; }
            } }, name);
            t.setPriority(Thread.MAX_PRIORITY - 1);
            t.start();
        }

        /** Hỏi giờ máy phát (như NTP) để biết khung tiếng nào phải ra loa lúc nào. */
        private void clock() {
            new Thread(new Runnable() { @Override public void run() {
                int k = 0;
                while (!closed) try {
                    byte[] q = new byte[32];
                    q[0] = (byte) 0x80; q[1] = (byte) 0xd2; q[3] = 7;
                    putNtp(q, 24, System.nanoTime());
                    timing.send(new DatagramPacket(q, 32, sock.getInetAddress(), peerTiming));
                    Thread.sleep(k++ < 6 ? 200 : 3000);
                    long gone = (System.nanoTime() - alive) / 1000000000L;
                    if (gone > (player.midStream() ? goneSecs : 600)) { host.say("AirPlay: " + client + " biến mất khỏi mạng"); close(); return; }
                } catch (InterruptedException e) { return; } catch (Exception e) { if (closed) return; try { Thread.sleep(1000); } catch (InterruptedException x) { return; } }
            } }, "airplay-clock").start();
            new Thread(new Runnable() { @Override public void run() {
                byte[] b = new byte[128];
                while (!closed) try {
                    DatagramPacket p = new DatagramPacket(b, b.length);
                    timing.receive(p);
                    alive = System.nanoTime();
                    long t4 = System.nanoTime();
                    if (p.getLength() >= 32 && (b[1] & 255) == 0xd3) player.clock(ntp(b, 8), ntp(b, 16), ntp(b, 24), t4);
                } catch (Exception e) { if (closed || timing.isClosed()) return; }
            } }, "airplay-time").start();
        }

        void resend(int first, int count) {
            byte[] q = {(byte) 0x80, (byte) 0xd5, 0, 1, (byte) (first >> 8), (byte) first, (byte) (count >> 8), (byte) count};
            try { control.send(new DatagramPacket(q, 8, sock.getInetAddress(), peerControl)); } catch (Exception ignored) { }
        }

        boolean dacp(String cmd) {
            if (activeRemote.isEmpty() || dacpId.isEmpty()) return false;
            int p = host.dacpPort(dacpId);
            if (p <= 0) return false;
            try (Socket c = new Socket()) {
                c.connect(new InetSocketAddress(sock.getInetAddress(), p), 2000);
                c.setSoTimeout(2500);
                String at = sock.getInetAddress().getHostAddress();
                c.getOutputStream().write(("GET /ctrl-int/1/" + cmd + " HTTP/1.1\r\nHost: " + at + ":" + p + "\r\nActive-Remote: " + activeRemote + "\r\nConnection: close\r\n\r\n").getBytes("US-ASCII"));
                String l = line(new BufferedInputStream(c.getInputStream()));
                return l != null && l.contains(" 20");
            } catch (Exception e) { host.dacpGone(dacpId); return false; }
        }

        /** Loa cần phát thứ khác: im ngay, bảo máy phát dừng rồi mới ngắt (ngắt ngang thì có máy tự phát ra loa của nó). */
        void bye() {
            synchronized (this) { if (closed || !recording) return; recording = false; }
            if (player != null) player.stop();
            new Thread(new Runnable() { @Override public void run() { dacp("pause"); close(); } }, "airplay-bye").start();
        }

        void close() {
            synchronized (this) { if (closed) return; closed = true; }
            try { sock.close(); } catch (Exception ignored) { }
            for (DatagramSocket d : new DatagramSocket[]{audio, control, timing}) if (d != null) d.close();
            if (player != null) player.stop();
            boolean mine;
            synchronized (Raop.this) { mine = now == this; if (mine) now = null; }
            if (heard) host.say("AirPlay: " + client + " đã ngắt" + (player == null ? "" : player.stats()));
            recording = false;
            if (mine) { if (begun) { begun = false; host.end(); } host.changed(); }
        }
    }

    // ------------------------------------------------------------------ đọc số, thẻ DMAP

    /** −30…0 dB trên thanh kéo của iPhone ↔ 0–100%. */
    static int percent(double db) { return (int) Math.round(Math.max(0, Math.min(30, db + 30)) / 30 * 100); }
    static String volumeCmd(int pct) { return String.format(java.util.Locale.US, "setproperty?dmcp.device-volume=%.6f", pct <= 0 ? -144.0 : pct * .3 - 30); }

    static int num(byte[] b, int i) { return (b[i] & 255) << 24 | (b[i + 1] & 255) << 16 | (b[i + 2] & 255) << 8 | b[i + 3] & 255; }
    /** Giờ NTP 32.32 → nano giây. */
    static long ntp(byte[] b, int i) { return (num(b, i) & 0xffffffffL) * 1000000000L + ((num(b, i + 4) & 0xffffffffL) * 1000000000L >>> 32); }
    static void putNtp(byte[] b, int i, long ns) {
        long s = ns / 1000000000L, f = (ns % 1000000000L << 32) / 1000000000L;
        for (int k = 0; k < 4; k++) { b[i + k] = (byte) (s >> 24 - 8 * k); b[i + 4 + k] = (byte) (f >> 24 - 8 * k); }
    }

    /** Thẻ DMAP: 4 chữ tên, 4 byte độ dài, dữ liệu; lấy minm (tên bài), asar (ca sĩ), asal (album). */
    static void dmap(byte[] b, int i, int end, String[] out, int depth) {
        while (i + 8 <= end) {
            String t = new String(b, i, 4, java.nio.charset.Charset.forName("ISO-8859-1"));
            int n = num(b, i + 4);
            i += 8;
            if (n < 0 || n > end - i) return;
            if ((t.equals("mlit") || t.equals("mlcl")) && depth < 4) dmap(b, i, i + n, out, depth + 1);
            int k = t.equals("minm") ? 0 : t.equals("asar") ? 1 : t.equals("asal") ? 2 : -1;
            if (k >= 0) out[k] = new String(b, i, n, java.nio.charset.Charset.forName("UTF-8"));
            i += n;
        }
    }

    // ------------------------------------------------------------------ bộ đệm và phát đúng giờ

    static final class Player {
        private static final int SLOTS = 1024;                                // ~8 giây
        final int rate, frames;
        private final Session s;
        private final Object lock = new Object();
        private final short[][] pcm = new short[SLOTS][];
        private final int[] seqOf = new int[SLOTS], rtpOf = new int[SLOTS], lenOf = new int[SLOTS];
        private int next = -1, high = -1;                                     // gói sắp phát, gói mới nhất (16 bit)
        private boolean flushing = false; private int flushRtp = 0;
        private volatile boolean stop = false;
        volatile boolean audible = false;
        volatile int bad = 0;
        private int lost = 0, resent = 0, played = 0, late = 0, jumps = 0, trims = 0;
        // đồng hồ
        private boolean haveClock = false; private long offset = 0, bestRtt = Long.MAX_VALUE, bestAt = 0;   // giờ máy phát − giờ loa (ns)
        private boolean haveSync = false; private int syncRtp = 0, latency = 0; private long syncNs = 0;
        private volatile double vol = 1;
        private volatile int heardRtp = 0; private volatile long heardAt = 0;
        private Thread thread;

        Player(Session s, int rate, int frames) { this.s = s; this.rate = rate; this.frames = frames; java.util.Arrays.fill(seqOf, -1); }

        void mute(boolean on) { vol = on ? 0 : 1; }
        /** Im ngay trong lúc chờ máy phát dừng; hết khi máy phát xóa bộ đệm (FLUSH) hoặc gọi lại với false. */
        void hold(boolean on) { hold = on; }
        private volatile boolean hold = false;

        void clock(long t1, long t2, long t3, long t4) {
            long rtt = (t4 - t1) - (t3 - t2), o = ((t2 - t1) + (t3 - t4)) / 2;
            if (rtt < 0 || rtt > 2000000000L) return;
            synchronized (lock) {
                // giữ phép đo có đường truyền nhanh nhất; để lâu thì cho phép đo mới thay dần (hai đồng hồ trôi khác nhau)
                long age = t4 - bestAt, allow = bestRtt == Long.MAX_VALUE ? Long.MAX_VALUE : bestRtt + age / 20000;
                if (!haveClock || rtt <= allow) { offset = !haveClock || Math.abs(o - offset) > 50000000L ? o : offset + (o - offset) / 2; bestRtt = rtt; bestAt = t4; haveClock = true; lock.notifyAll(); }
            }
        }

        /** Gói đồng bộ: khung `rtp` đang được "gửi" lúc giờ máy phát = ns; ra loa trễ hơn đúng bằng độ trễ thỏa thuận. */
        void sync(int less, long ns, int rtp, int flags) {
            int la = rtp - less;
            if (la < 0 || la > 4 * rate) return;
            la += rate / 4;                                                    // phần trễ cố định AirPort Express báo trong Audio-Latency (11025 khung)
            synchronized (lock) { syncRtp = rtp - la; syncNs = ns; latency = la; haveSync = true; lock.notifyAll(); }
        }

        private static int diff(int a, int b) { return (short) (a - b); }      // so số thứ tự 16 bit có vòng lại

        void put(int seq, int rtp, short[] p, int len, boolean again) {
            int[] ask = null;
            synchronized (lock) {
                if (flushing) { if (rtp - flushRtp < 0) return; flushing = false; }
                if (next < 0) { next = seq; high = (seq - 1) & 0xffff; }
                int d = diff(seq, next);
                if (d < 0) { late++; return; }
                if (d >= SLOTS) { java.util.Arrays.fill(seqOf, -1); next = seq; high = (seq - 1) & 0xffff; }
                int k = seq % SLOTS;
                if (seqOf[k] == seq) return;
                seqOf[k] = seq; rtpOf[k] = rtp; lenOf[k] = len; pcm[k] = p;
                if (again) resent++;
                int g = diff(seq, high);
                if (g > 0) { for (int i = 1; i < g; i++) askAt[(high + i & 0xffff) % SLOTS] = 0; high = seq; }
                if (g > 1 || System.nanoTime() - scanAt > 40000000L) ask = holes(System.nanoTime());
                lock.notifyAll();
            }
            for (int i = 0; ask != null && i < ask.length; i += 2) if (ask[i + 1] > 0) s.resend(ask[i], ask[i + 1]);
        }

        private final long[] askAt = new long[SLOTS];
        private long scanAt = 0;
        /** Các đoạn còn thiếu cần xin (lại): mỗi gói xin ngay khi thấy hụt rồi nhắc mỗi 0,1 giây tới khi có. Trả {đầu, số gói, đầu, số gói…}. */
        private int[] holes(long t) {
            scanAt = t;
            int[] out = new int[32];
            int n = 0, run = 0, start = 0;
            for (int i = 0, all = diff(high, next); i <= all; i++) {
                int q = next + i & 0xffff, k = q % SLOTS;
                boolean need = i < all && seqOf[k] != q && (askAt[k] == 0 || t - askAt[k] > 100000000L);
                if (need) { if (run++ == 0) start = q; askAt[k] = t; }
                if (run > 0 && (!need || run == 64)) { out[n++] = start; out[n++] = run; run = 0; if (n == out.length) break; }
            }
            return n == 0 ? null : out;
        }

        /** FLUSH: bỏ mọi khung trước mốc này (tạm dừng, tua, đổi bài). */
        void flushTo(int rtp, boolean known) {
            synchronized (lock) {
                java.util.Arrays.fill(seqOf, -1);
                next = -1; high = -1;
                flushing = known; flushRtp = rtp; hold = false;
                cut = true;
                lock.notifyAll();
            }
        }
        private boolean cut = false;

        void start() {
            thread = new Thread(new Runnable() { @Override public void run() { loop(); } }, "airplay-play");
            thread.setPriority(Thread.MAX_PRIORITY);
            thread.start();
        }

        /** Đang giữa dòng tiếng (máy phát chưa báo tạm dừng). */
        boolean midStream() { synchronized (lock) { return next >= 0; } }

        void stop() { stop = true; synchronized (lock) { lock.notifyAll(); } }

        /** Khung đang ra loa lúc này (để tính thanh tiến trình); chưa phát thì trả lại mốc đã biết. */
        int heard(int fallback) { return heardAt == 0 ? fallback : heardRtp + (audible ? (int) ((System.nanoTime() - heardAt) * rate / 1000000000L) : 0); }

        String stats() { return " (đã phát " + played * (long) frames / rate + " giây, xin lại " + resent + ", mất " + lost + (bad > 0 ? ", hỏng " + bad : "") + (jumps > 0 ? ", chỉnh nhịp " + jumps : "") + ")"; }
        int lost() { return lost; }
        int jumps() { return jumps; }
        int trims() { return trims; }

        /** Giờ loa (nano giây) mà khung rtp phải phát ra. */
        private long due(int rtp) { return syncNs - offset + (long) (rtp - syncRtp) * 1000000000L / rate; }

        private void loop() {
            Sink out = null;
            double level = 1;
            short[] quiet = new short[frames * 2], work = new short[frames * 2 + 2], last = null;
            double err = 0; int errN = 0, far = 0; boolean running = false; long idle = System.nanoTime();
            try {
                synchronized (lock) { while (!stop && !haveSync) lock.wait(500); cut = false; }
                if (stop) return;
                // máy phát gửi sớm (iPhone ~2 giây) thì giữ sẵn 0,6 giây trong loa cho chắc; gửi sát giờ thì giữ ít hơn
                final int lead = Math.max(rate / 5, Math.min(rate * 6 / 10, latency * 2 / 3));
                final long LEAD = lead * 1000000000L / rate;
                out = s.outer().host.sink(rate, lead);
                while (!stop) {
                    short[] p = null; int rtp = 0, len = 0, seq; long due = 0;
                    synchronized (lock) {
                        if (cut) { cut = false; running = false; out.flush(); last = null; audible = false; }
                        if (next < 0 || !haveClock || !haveSync) { lock.wait(200); if (System.nanoTime() - idle > 1500000000L) audible = false; continue; }
                        seq = next;
                        int k = seq % SLOTS;
                        if (seqOf[k] == seq) { p = pcm[k]; rtp = rtpOf[k]; len = lenOf[k]; due = due(rtp); }
                        else if (diff(high, seq) <= 0) {                       // hết gói: máy phát tạm dừng, hoặc WiFi nghẽn
                            lock.wait(30);
                            if (System.nanoTime() - idle > 700000000L) { if (running) { running = false; last = null; } audible = false; }
                            continue;
                        } else {                                              // thiếu gói này nhưng đã có gói sau
                            int q = 1; while (seqOf[(seq + q & 0xffff) % SLOTS] != (seq + q & 0xffff) && q < SLOTS) q++;
                            due = due(rtpOf[(seq + q & 0xffff) % SLOTS] - q * frames);
                            // loa còn đủ tiếng thì chờ gói xin lại tới
                            if (running ? out.pending() > lead / 2 : due - System.nanoTime() > 150000000L) { lock.wait(8); continue; }
                            lost++;
                            len = frames;
                        }
                    }
                    long now = System.nanoTime(), emerge = now + out.pending() * 1000000000L / rate;
                    if (!running) {
                        long wait = due - emerge;
                        if (wait > LEAD) { synchronized (lock) { if (!cut) lock.wait(Math.min(100, (wait - LEAD) / 1000000 + 1)); } continue; }       // chưa tới giờ
                        if (wait < -(long) frames * 1000000000L / rate) { take(seq); continue; }                                       // đã trễ: bỏ
                        for (long f = Math.max(0, wait * rate / 1000000000L); f > 0; f -= frames) out.write(quiet, (int) Math.min(f, frames));
                        running = true; err = 0; errN = 0; far = 0;
                    } else {
                        long e = emerge - due;
                        far = Math.abs(e) > 100000000L ? far + 1 : 0;
                        if (far > 12) { jumps++;  far = 0; running = false; if (e > 0) out.flush(); continue; }                             // lệch hẳn (máy phát tua, loa bị treo): canh lại từ đầu
                        err += e;
                        if (++errN >= 96) {                                                                                             // đo trung bình mỗi 0,8 giây rồi chỉnh từng mẫu
                            double m = err / errN;
                            err = 0; errN = 0;
                            fix = Math.abs(m) > 6e6 ? (m > 0 ? -1 : 1) * (int) Math.min(96, Math.abs(m) * rate / 1e9) : 0;
                        }
                    }
                    double want = hold ? 0 : vol * s.outer().host.duck();                                                                      // đổi độ to dần dần, không nghe tiếng "bụp"
                    level = Math.abs(want - level) < .02 ? want : level + (want - level) * .25;
                    out.gain(level);
                    take(seq);
                    if (p == null) {                                                                                                 // mất gói: lặp khung cũ nhỏ dần thay cho tiếng "tách"
                        if (last != null) { for (int i = 0; i < frames; i++) { double g = .5 * (1 - (double) i / frames); work[2 * i] = (short) (last[2 * i] * g); work[2 * i + 1] = (short) (last[2 * i + 1] * g); } out.write(work, frames); last = null; }
                        else out.write(quiet, frames);
                    } else if (fix != 0 && len > 32) {                                                                                // đồng hồ trôi: thêm / bớt một mẫu, nối mượt
                        int add = fix > 0 ? 1 : -1; fix -= add; trims++;
                        int n = len + add;
                        for (int i = 0; i < n; i++) { double x = (double) i * (len - 1) / (n - 1); int a = Math.min(len - 2, (int) x); double t = x - a; for (int c = 0; c < 2; c++) work[2 * i + c] = (short) Math.round(p[2 * a + c] * (1 - t) + p[2 * a + 2 + c] * t); }
                        out.write(work, n);
                        last = p;
                    } else { out.write(p, len); last = p; }
                    played++;
                    idle = System.nanoTime();
                    if (!audible) { audible = true; s.outer().host.changed(); }
                    if (p != null) { heardRtp = rtp; heardAt = emerge; }
                }
            } catch (Exception e) { if (!stop) s.outer().host.say("AirPlay: không phát được — " + e); }
            finally { audible = false; if (out != null) out.close(); }
        }
        private int fix = 0;

        private void take(int seq) { synchronized (lock) { if (next == seq) { int k = seq % SLOTS; if (seqOf[k] == seq) { seqOf[k] = -1; pcm[k] = null; } next = (seq + 1) & 0xffff; } } }
    }
}
