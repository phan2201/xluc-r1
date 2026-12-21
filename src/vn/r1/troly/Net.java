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
    /** Đã có mạng (có địa chỉ IP thật). */
    public static boolean online() { return !NO_IP.equals(ip()); }

    static final String NO_IP = "IP-cua-loa";

    public static String ip() {
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (InetAddress a : Collections.list(ni.getInetAddresses())) {
                    if (a instanceof Inet4Address && !a.isLoopbackAddress()) return a.getHostAddress();
                }
            }
        } catch (Exception ignored) { }
        return NO_IP;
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

    public static Resp send(HttpURLConnection c, byte[] body, int connectMs, int readMs) throws java.io.IOException {
        c.setConnectTimeout(connectMs);
        c.setReadTimeout(readMs);
        if (body != null) {
            c.setDoOutput(true);
            c.setFixedLengthStreamingMode(body.length);
            c.getOutputStream().write(body);
            c.getOutputStream().close();
        }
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
