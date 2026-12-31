package vn.r1.troly;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.URL;
import java.util.Collections;

public final class Net {
    private static final long T0 = System.nanoTime();
    /**
     * Đồng hồ chỉ để đo khoảng thời gian (mili giây), không nhảy khi loa chỉnh lại ngày giờ. R1 không có pin đồng hồ: vừa cắm điện là 20/01,
     * có mạng mới nhảy tới ngày thật, nên đo bằng currentTimeMillis thì tưởng đã trôi qua mấy tháng.
     */
    static long up() { return 1000000000L + (System.nanoTime() - T0) / 1000000; }

    /** Đã có mạng (có địa chỉ IP thật). */
    public static boolean online() { return !hotspot && !NO_IP.equals(ip()); }
    /** Loa đang tự phát WiFi (có IP nhưng không ra được mạng nào). */
    static volatile boolean hotspot = false;

    static final String NO_IP = "IP-cua-loa";

    /**
     * Địa chỉ IP của loa trong mạng WiFi. Trước đây lấy địa chỉ của card mạng đầu tiên nên có loa báo sai
     * (ví dụ card WiFi Direct p2p0 192.168.49.1): giờ ưu tiên wlan, rồi eth, bỏ qua card ảo.
     */
    public static String ip() {
        Object[] b = best();
        return b == null ? NO_IP : (String) b[1];
    }

    /** Card mạng có địa chỉ ip() (null nếu chưa có mạng): multicast phải đi đúng card WiFi, không phải p2p0. */
    static NetworkInterface iface() { Object[] b = best(); return b == null ? null : (NetworkInterface) b[0]; }

    private static Object[] best() {
        Object[] best = null;
        int bestRank = Integer.MAX_VALUE;
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (InetAddress a : Collections.list(ni.getInetAddresses())) {
                    if (!(a instanceof Inet4Address) || a.isLoopbackAddress() || a.isLinkLocalAddress()) continue;
                    int r = rank(ni.getName(), a.getHostAddress());
                    if (r < bestRank) { bestRank = r; best = new Object[]{ni, a.getHostAddress()}; }
                }
            }
        } catch (Exception ignored) { }
        return best;
    }

    /** Thứ tự ưu tiên card mạng (nhỏ = tốt). */
    static int rank(String name, String ip) {
        String n = name == null ? "" : name.toLowerCase(java.util.Locale.US);
        int r;
        if (n.startsWith("wlan")) r = 0;
        else if (n.startsWith("eth")) r = 10;
        else if (n.startsWith("p2p") || n.startsWith("dummy") || n.startsWith("rmnet") || n.startsWith("tun") || n.startsWith("ppp")
                || n.startsWith("usb") || n.startsWith("rndis") || n.startsWith("ap") || n.startsWith("docker") || n.startsWith("veth")) r = 100;
        else r = 50;
        if (ip.startsWith("192.168.49.") || ip.startsWith("192.168.43.")) r += 20;   // WiFi Direct / phát WiFi của chính loa
        boolean lan = ip.startsWith("192.168.") || ip.startsWith("10.") || ip.matches("172\\.(1[6-9]|2\\d|3[01])\\..*");
        return lan ? r : r + 5;
    }

    public static byte[] readAll(InputStream in) throws java.io.IOException {
        if (in == null) return new byte[0];
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
        in.close();
        return bo.toByteArray();
    }

    /** Kết quả HTTP: mã trạng thái + nội dung. */
    public static final class Resp {
        public int code; public byte[] body;
        public String text() { try { return new String(body, "UTF-8"); } catch (Exception e) { return ""; } }
    }

    public static Resp send(HttpURLConnection c, byte[] body) throws java.io.IOException {
        return send(c, body, 15000, 90000);
    }

    static void post(HttpURLConnection c, byte[] body, int connectMs, int readMs) throws java.io.IOException {
        c.setConnectTimeout(connectMs);
        c.setReadTimeout(readMs);
        if (body == null) return;
        c.setDoOutput(true);
        c.setFixedLengthStreamingMode(body.length);
        c.getOutputStream().write(body);
        c.getOutputStream().close();
    }

    private static final java.util.Map<String, Long> warmed = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * Nối sẵn tới máy chủ trong lúc người dùng còn đang nói (loa chậm, bắt tay TLS mất cả giây); kết nối được giữ lại cho lần gửi thật.
     * Chỉ hỏi HEAD trang gốc, không gửi khóa.
     */
    static void warm(String... urls) {
        for (String u : urls) {
            final String root;
            try { URL x = new URL(u); root = x.getProtocol() + "://" + x.getAuthority() + "/"; } catch (Exception e) { continue; }
            Long at = warmed.get(root);
            if (at != null && up() - at < 45000) continue;
            warmed.put(root, up());
            new Thread(new Runnable() { @Override public void run() {
                try {
                    HttpURLConnection c = open(root, "HEAD");
                    c.setInstanceFollowRedirects(false);
                    c.setConnectTimeout(6000);
                    c.setReadTimeout(6000);
                    readAll(c.getResponseCode() >= 400 ? c.getErrorStream() : c.getInputStream());
                } catch (Exception ignored) { }
            } }, "warm").start();
        }
    }

    public static Resp send(HttpURLConnection c, byte[] body, int connectMs, int readMs) throws java.io.IOException {
        post(c, body, connectMs, readMs);
        Resp r = new Resp();
        r.code = c.getResponseCode();
        r.body = readAll(r.code >= 400 ? c.getErrorStream() : c.getInputStream());
        c.disconnect();
        return r;
    }

    public static HttpURLConnection open(String url, String method) throws java.io.IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestMethod(method);
        return c;
    }
}
