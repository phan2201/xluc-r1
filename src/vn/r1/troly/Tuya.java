package vn.r1.troly;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Locale;
import java.util.zip.CRC32;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Điều khiển đồ Tuya / Smart Life thẳng trong WiFi nhà (cổng 6668, đời 3.1–3.5) bằng khóa riêng của từng thiết bị,
 * và lấy các khóa đó một lần từ tài khoản nhà phát triển Tuya của người dùng. Một phiên = một kết nối, xong là đóng.
 */
final class Tuya implements java.io.Closeable {
    private static final Charset U8 = Charset.forName("UTF-8"), L1 = Charset.forName("ISO-8859-1");
    static int port = 6668;
    static final int CONTROL = 7, STATUS = 8, QUERY = 10, CONTROL_NEW = 13, QUERY_NEW = 16;
    /** Khóa sai: thiết bị không giải được câu hỏi. */
    static final class BadKey extends IOException { BadKey() { super("khóa của thiết bị không đúng, cần lấy lại khóa"); } }

    private final String id, ver;
    private final int v;                                               // 31, 33, 34, 35
    private final byte[] real;
    private byte[] key;
    private int seq = 1;
    private final Socket s = new Socket();
    private final DataInputStream in;

    Tuya(String ip, String id, String key, String version, int ms) throws Exception {
        this.id = id;
        ver = version.matches("3\\.[1-5]") ? version : "3.3";
        v = ver.equals("3.1") ? 31 : ver.equals("3.4") ? 34 : ver.equals("3.5") ? 35 : 33;
        real = this.key = key.getBytes(L1);
        if (real.length != 16) throw new BadKey();
        try {
            s.connect(new InetSocketAddress(ip, port), ms);
            s.setSoTimeout(ms); s.setTcpNoDelay(true);
            in = new DataInputStream(s.getInputStream());
            if (v >= 34) handshake();
        } catch (Exception e) { close(); throw e; }
    }
    @Override public void close() { try { s.close(); } catch (Exception ignored) { } }

    // ------------------------------------------------------------------ mã hóa

    static byte[] ecb(byte[] k, byte[] b, boolean enc, boolean pad) throws Exception {
        Cipher c = Cipher.getInstance(pad ? "AES/ECB/PKCS5Padding" : "AES/ECB/NoPadding");
        c.init(enc ? Cipher.ENCRYPT_MODE : Cipher.DECRYPT_MODE, new SecretKeySpec(k, "AES"));
        return c.doFinal(b);
    }
    static byte[] gcm(byte[] k, byte[] iv, byte[] aad, byte[] b, boolean enc) throws Exception {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(enc ? Cipher.ENCRYPT_MODE : Cipher.DECRYPT_MODE, new SecretKeySpec(k, "AES"), new GCMParameterSpec(128, iv));
        if (aad != null) c.updateAAD(aad);
        return c.doFinal(b);
    }
    static byte[] hmac(byte[] k, byte[] b) throws Exception { Mac m = Mac.getInstance("HmacSHA256"); m.init(new SecretKeySpec(k, "HmacSHA256")); return m.doFinal(b); }
    static byte[] join(byte[]... a) { ByteArrayOutputStream o = new ByteArrayOutputStream(); for (byte[] x : a) o.write(x, 0, x.length); return o.toByteArray(); }

    /** Bắt tay lấy khóa phiên (đời 3.4 và 3.5). */
    private void handshake() throws Exception {
        byte[] mine = new byte[16];
        new SecureRandom().nextBytes(mine);
        send(3, mine, true);
        byte[] r;
        try { Msg m = read(); if (m.cmd != 4) throw new BadKey(); r = m.body; } catch (IOException e) { throw new BadKey(); } catch (java.security.GeneralSecurityException e) { throw new BadKey(); }
        if (r.length < 48 || !Arrays.equals(hmac(real, mine), Arrays.copyOfRange(r, 16, 48))) throw new BadKey();
        byte[] theirs = Arrays.copyOf(r, 16), x = new byte[16];
        send(5, hmac(real, theirs), true);
        for (int i = 0; i < 16; i++) x[i] = (byte) (mine[i] ^ theirs[i]);
        key = v == 34 ? ecb(real, x, true, false) : Arrays.copyOf(gcm(real, Arrays.copyOf(mine, 12), null, x, true), 16);
    }

    private static final class Msg { int cmd; byte[] body; }

    private void send(int cmd, byte[] p, boolean raw) throws Exception {
        boolean head = !raw && cmd != QUERY && cmd != QUERY_NEW;       // lệnh hỏi không kèm số phiên bản
        byte[] vh = join(ver.getBytes(L1), new byte[12]);
        byte[] out;
        if (v == 35) {
            if (head) p = join(vh, p);
            byte[] iv = new byte[12];
            new SecureRandom().nextBytes(iv);
            byte[] h = ByteBuffer.allocate(18).putInt(0x6699).putShort((short) 0).putInt(seq++).putInt(cmd).putInt(p.length + 28).array();
            out = join(h, iv, gcm(key, iv, Arrays.copyOfRange(h, 4, 18), p, true), new byte[]{0, 0, (byte) 0x99, 0x66});
        } else {
            if (v == 34) p = ecb(key, head ? join(vh, p) : p, true, true);
            else if (v == 33) { p = ecb(key, p, true, true); if (head) p = join(vh, p); }
            else if (cmd == CONTROL) {
                byte[] b = android64(ecb(key, p, true, true));
                byte[] md = MessageDigest.getInstance("MD5").digest(join("data=".getBytes(L1), b, "||lpv=3.1||".getBytes(L1), key));
                p = join("3.1".getBytes(L1), Devices.hex(md, 4, 8).toLowerCase(Locale.US).getBytes(L1), b);
            }
            int tail = v == 34 ? 36 : 8;
            byte[] h = join(ByteBuffer.allocate(16).putInt(0x55aa).putInt(seq++).putInt(cmd).putInt(p.length + tail).array(), p);
            out = join(h, v == 34 ? hmac(key, h) : crc(h), new byte[]{0, 0, (byte) 0xaa, 0x55});
        }
        s.getOutputStream().write(out);
        s.getOutputStream().flush();
    }
    private static byte[] crc(byte[] b) { CRC32 c = new CRC32(); c.update(b); return ByteBuffer.allocate(4).putInt((int) c.getValue()).array(); }
    /** Base64 không xuống dòng (java.util.Base64 không có trên Android 5.1). */
    static byte[] android64(byte[] b) {
        String t = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
        StringBuilder o = new StringBuilder();
        for (int i = 0; i < b.length; i += 3) {
            int n = (b[i] & 255) << 16 | (i + 1 < b.length ? (b[i + 1] & 255) << 8 : 0) | (i + 2 < b.length ? b[i + 2] & 255 : 0);
            o.append(t.charAt(n >> 18)).append(t.charAt(n >> 12 & 63)).append(i + 1 < b.length ? t.charAt(n >> 6 & 63) : '=').append(i + 2 < b.length ? t.charAt(n & 63) : '=');
        }
        return o.toString().getBytes(L1);
    }
    static byte[] un64(String s) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        int n = 0, k = 0;
        for (char c : s.toCharArray()) {
            int x = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/".indexOf(c);
            if (x < 0) continue;
            n = n << 6 | x; k += 6;
            if (k >= 8) { k -= 8; o.write(n >> k); }
        }
        return o.toByteArray();
    }

    private Msg read() throws Exception {
        Msg m = new Msg();
        int pre = in.readInt();
        if (pre == 0x6699) {
            byte[] h = new byte[14];
            in.readFully(h);
            ByteBuffer b = ByteBuffer.wrap(h);
            m.cmd = b.getInt(6);
            int len = b.getInt(10);
            if (len < 28 || len > 60000) throw new IOException("gói Tuya hỏng");
            byte[] p = new byte[len + 4];
            in.readFully(p);
            byte[] t = gcm(key, Arrays.copyOf(p, 12), h, Arrays.copyOfRange(p, 12, len), false);
            m.body = t.length >= 4 && t[0] == 0 && t[1] == 0 && t[2] == 0 ? Arrays.copyOfRange(t, 4, t.length) : t;        // mã trả về
            return m;
        }
        if (pre != 0x55aa) throw new IOException("gói Tuya lạ");
        in.readInt();
        m.cmd = in.readInt();
        int len = in.readInt(), tail = v == 34 ? 36 : 8;
        if (len < tail || len > 60000) throw new IOException("gói Tuya hỏng");
        byte[] p = new byte[len];
        in.readFully(p);
        int i = len - tail >= 4 && p[0] == 0 && p[1] == 0 && p[2] == 0 ? 4 : 0;
        byte[] t = Arrays.copyOfRange(p, i, len - tail);
        if (v == 34 && t.length > 0) t = ecb(key, t, false, true);
        m.body = t;
        return m;
    }

    private JSONObject dps(Msg m) throws Exception {
        byte[] b = m.body;
        if (b.length == 0) return null;
        String t = new String(b, L1);
        if (t.startsWith("3.1") && v == 31 && b.length > 19) b = ecb(key, un64(t.substring(19)), false, true);
        else {
            if (t.startsWith(ver)) b = Arrays.copyOfRange(b, 15, b.length);
            if (v == 33 && b.length > 0 && b[0] != '{') { if (b.length % 16 != 0) return null; b = ecb(key, b, false, true); }
        }
        t = new String(b, U8);
        if (t.contains("data unvalid")) return new JSONObject().put("_new", true);
        int k = t.indexOf('{');
        if (k < 0) return null;
        JSONObject o = new JSONObject(t.substring(k));
        JSONObject d = o.optJSONObject("dps");
        if (d == null && o.optJSONObject("data") != null) d = o.getJSONObject("data").optJSONObject("dps");
        return d;
    }

    private JSONObject body(JSONObject dps) throws Exception {
        long t = System.currentTimeMillis() / 1000;
        if (v >= 34) return new JSONObject().put("protocol", 5).put("t", t).put("data", new JSONObject().put("dps", dps));
        JSONObject o = new JSONObject().put("devId", id).put("uid", id).put("t", String.valueOf(t));
        return dps == null ? o.put("gwId", id) : o.put("dps", dps);
    }

    /** Mọi giá trị hiện tại của thiết bị (dps). */
    JSONObject status() throws Exception {
        if (v >= 34) send(QUERY_NEW, "{}".getBytes(U8), false); else send(QUERY, body(null).toString().getBytes(U8), false);
        boolean asked = false;
        for (int i = 0; i < 6; i++) {
            JSONObject d;
            try { Msg m = read(); if (m.cmd == STATUS && !asked) continue; d = dps(m); }       // tin tự báo chỉ kể phần vừa đổi catch (java.security.GeneralSecurityException e) { throw new BadKey(); }
            catch (java.io.EOFException e) { throw new BadKey(); }      // khóa sai: đời 3.3 thường ngắt kết nối
            if (d == null) continue;
            if (!d.has("_new")) return d;
            if (asked) break;
            asked = true;                                               // loại "device22": phải hỏi bằng lệnh khác, kể tên từng giá trị
            JSONObject q = new JSONObject();
            for (int k : new int[]{1, 2, 3, 4, 5, 20, 21, 22, 23, 24}) q.put(String.valueOf(k), JSONObject.NULL);
            send(CONTROL_NEW, body(q).toString().getBytes(U8), false);
        }
        throw new IOException("thiết bị Tuya không cho biết trạng thái");
    }

    /** Đặt vài giá trị; đợi thiết bị xác nhận. */
    void set(JSONObject dps) throws Exception {
        send(v >= 34 ? CONTROL_NEW : CONTROL, body(dps).toString().getBytes(U8), false);
        try { for (int i = 0; i < 4; i++) { int c = read().cmd; if (c == CONTROL || c == CONTROL_NEW || c == STATUS) return; } }
        catch (java.io.EOFException e) { throw new BadKey(); }
        catch (java.security.GeneralSecurityException e) { throw new BadKey(); }
    }

    // ------------------------------------------------------------------ ý nghĩa các giá trị

    /** Trạng thái chung từ dps; null nếu loại này loa chưa biết điều khiển. */
    static Control.St state(JSONObject d) {
        Control.St s = new Control.St();
        if (d.opt("20") instanceof Boolean) {                          // đèn đời mới: 20 bật, 21 kiểu, 22 sáng 10–1000, 23 ấm lạnh 0–1000, 24 màu hhhhssssvvvv
            s.on = d.optBoolean("20"); s.kind = "light";
            s.canBright = d.has("22") || d.has("24"); s.canTemp = d.has("23"); s.canColor = d.has("24");
            boolean col = "colour".equals(d.optString("21"));
            String h = d.optString("24");
            if (col && h.matches("[0-9a-fA-F]{12}")) { int[] x = {Integer.parseInt(h.substring(0, 4), 16), Integer.parseInt(h.substring(4, 8), 16), Integer.parseInt(h.substring(8, 12), 16)}; s.rgb = Control.hsv(x[0], x[1] / 1000f, 1); s.bright = Math.max(1, x[2] / 10); }
            else { if (d.has("22")) s.bright = Math.max(1, Math.round((d.optInt("22") - 10) * 99f / 990 + 1)); if (s.canTemp) s.temp = 2700 + Math.round(d.optInt("23") * 3.8f); }
            return s;
        }
        String m = d.optString("2");
        if (d.opt("1") instanceof Boolean && d.has("3") && m.matches("white|colour|scene.*")) {      // đèn đời cũ: sáng 25–255, màu rrggbbhhhhssvv
            s.on = d.optBoolean("1"); s.kind = "light"; s.old = true;
            s.canBright = true; s.canTemp = d.has("4"); s.canColor = d.has("5");
            s.bright = Math.max(1, Math.round((d.optInt("3") - 25) * 99f / 230 + 1));
            if (s.canTemp) s.temp = 2700 + Math.round(d.optInt("4") * 3800f / 255);
            if (m.equals("colour") && d.optString("5").matches("[0-9a-fA-F]{14}")) { String h = d.optString("5"); s.rgb = Control.hsv(Integer.parseInt(h.substring(6, 10), 16), Integer.parseInt(h.substring(10, 12), 16) / 255f, 1); s.bright = Math.max(1, Integer.parseInt(h.substring(12, 14), 16) * 100 / 255); s.temp = -1; }
            return s;
        }
        java.util.List<Boolean> ch = new java.util.ArrayList<>();
        for (int i = 1; i <= 8 && d.opt(String.valueOf(i)) instanceof Boolean; i++) ch.add(d.optBoolean(String.valueOf(i)));
        if (ch.isEmpty()) return null;
        s.on = ch.contains(true);
        if (ch.size() > 1) s.ch = ch;
        // chỉ có mỗi công tắc: ổ cắm; kèm nhiệt độ, tốc độ gió...: quạt, bình nước... giữ loại đã đoán
        boolean plain = true;
        for (java.util.Iterator<String> i = d.keys(); i.hasNext(); ) { String k = i.next(); if (!k.matches("[1-8]")) { int n; try { n = Integer.parseInt(k); } catch (Exception e) { n = 0; } if (n < 7 || n > 50 && n < 100) plain = false; } else if (!(d.opt(k) instanceof Boolean)) plain = false; }
        if (plain) s.kind = "plug";
        return s;
    }

    /** Đổi yêu cầu chung thành dps để gửi. */
    static JSONObject dpsFor(Control.St s, Control.Cmd c) throws Exception {
        JSONObject o = new JSONObject();
        if (!"light".equals(s.kind) || !(s.canBright || s.canColor || s.canTemp)) {
            if (c.on == null) return o;
            if (s.ch != null && c.ch < 0) { for (int i = 1; i <= s.ch.size(); i++) o.put(String.valueOf(i), c.on.booleanValue()); }
            else o.put(String.valueOf(c.ch < 0 ? "light".equals(s.kind) && !s.old ? 20 : 1 : c.ch + 1), c.on.booleanValue());
            return o;
        }
        if (c.on != null) o.put(s.old ? "1" : "20", c.on.booleanValue());
        String mode = s.old ? "2" : "21", br = s.old ? "3" : "22", tp = s.old ? "4" : "23", co = s.old ? "5" : "24";
        int b = c.bright > 0 ? c.bright : s.bright > 0 ? s.bright : 100;
        int rgb = c.rgb >= 0 ? c.rgb : c.temp < 0 && c.bright > 0 ? s.rgb : -1;                // chỉnh sáng khi đang sáng màu: giữ màu
        if (rgb >= 0 && s.canColor) {
            float[] h = Control.hsv(rgb);
            o.put(mode, "colour");
            if (s.old) { int x = Control.scale(rgb, b); o.put(co, String.format(Locale.US, "%06x%04x%02x%02x", x, Math.round(h[0]), Math.round(h[1] * 255), Math.round(b * 2.55f))); }
            else o.put(co, String.format(Locale.US, "%04x%04x%04x", Math.round(h[0]), Math.round(h[1] * 1000), b * 10));
        } else if (c.bright > 0 || c.temp > 0 || c.rgb >= 0) {
            if (s.canColor || s.canTemp) o.put(mode, "white");
            if (c.bright > 0) o.put(br, s.old ? 25 + Math.round((b - 1) * 230f / 99) : 10 + Math.round((b - 1) * 990f / 99));
            if (c.temp > 0 && s.canTemp) { float k = Math.max(0, Math.min(1, (c.temp - 2700) / 3800f)); o.put(tp, Math.round(k * (s.old ? 255 : 1000))); }
        }
        return o;
    }

    // ------------------------------------------------------------------ lấy khóa từ tài khoản nhà phát triển

    static final String[][] HOSTS = {{"us", "openapi.tuyaus.com"}, {"sg", "openapi-sg.iotbing.com"}, {"eu", "openapi.tuyaeu.com"}, {"cn", "openapi.tuyacn.com"}, {"in", "openapi.tuyain.com"}, {"ue", "openapi-ueaz.tuyaus.com"}, {"we", "openapi-weaz.tuyaeu.com"}};
    /** Địa chỉ thay thế khi kiểm thử. */
    private static String base(String host) { String t = System.getProperty("r1.tuya"); return t != null ? t : "https://" + host; }

    static String sign(String id, String secret, String token, long t, String path) throws Exception {
        String empty = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855";
        byte[] h = hmac(secret.getBytes(U8), (id + token + t + "GET\n" + empty + "\n\n" + path).getBytes(U8));
        return Devices.hex(h, 0, 32);
    }
    private static JSONObject call(String host, String id, String secret, String token, String path) throws Exception {
        long t = System.currentTimeMillis();
        HttpURLConnection c = Net.open(base(host) + path, "GET");
        c.setRequestProperty("client_id", id);
        c.setRequestProperty("sign", sign(id, secret, token, t, path));
        c.setRequestProperty("t", String.valueOf(t));
        c.setRequestProperty("sign_method", "HMAC-SHA256");
        if (!token.isEmpty()) c.setRequestProperty("access_token", token);
        return new JSONObject(Net.send(c, null, 6000, 10000).text());
    }

    /** Danh sách thiết bị kèm khóa: [{id, key, name, cat, model}]. Tự thử từng vùng máy chủ nếu không chọn. */
    static JSONArray fetch(String id, String secret, String region) throws Exception {
        String why = "";
        boolean in = false;
        for (String[] h : HOSTS) {
            if (!region.isEmpty() && !region.equals(h[0])) continue;
            JSONArray out = new JSONArray();
            try {
                JSONObject t = call(h[1], id, secret, "", "/v1.0/token?grant_type=1");
                if (!t.optBoolean("success")) { if (!in) why = reason(t); continue; }
                in = true;
                String token = t.getJSONObject("result").getString("access_token"), row = "";
                for (int page = 0; page < 10; page++) {
                    JSONObject r = call(h[1], id, secret, token, "/v1.0/iot-01/associated-users/devices?" + (row.isEmpty() ? "" : "last_row_key=" + row + "&") + "size=50");
                    if (!r.optBoolean("success")) { why = reason(r); break; }
                    JSONObject x = r.getJSONObject("result");
                    JSONArray a = x.optJSONArray("devices");
                    for (int i = 0; a != null && i < a.length(); i++) {
                        JSONObject d = a.getJSONObject(i);
                        out.put(new JSONObject().put("id", d.optString("id")).put("key", d.optString("local_key")).put("name", d.optString("name")).put("cat", d.optString("category")).put("model", d.optString("product_name")));
                    }
                    row = x.optString("last_row_key");
                    if (!x.optBoolean("has_more") || row.isEmpty()) break;
                }
                if (out.length() > 0) return out;
                if (why.isEmpty()) why = "tài khoản này chưa có thiết bị nào. Kiểm tra bước liên kết app Smart Life, và vùng máy chủ của dự án";
            } catch (IOException e) { if (why.isEmpty()) why = "không vào được máy chủ Tuya (" + e.getMessage() + ")"; }
        }
        throw new Exception("Chưa lấy được khóa: " + (why.isEmpty() ? "vùng máy chủ không đúng" : why));
    }

    static String reason(JSONObject r) {
        int c = r.optInt("code");
        if (c == 1004 || c == 1005 || c == 2009 || c == 1001 || c == 1002) return "Access ID hoặc Access Secret không đúng";
        if (c == 1013) return "đồng hồ của loa đang sai giờ";
        if (c == 28841105 || c == 1106) return "dự án chưa bật dịch vụ IoT Core";
        if (c == 28841002 || c == 28841004) return "gói dùng thử IoT Core đã hết hạn, vào trang Tuya bấm gia hạn";
        if (c == 2007) return "vùng máy chủ của dự án không khớp";
        return "Tuya báo lỗi " + c + ": " + r.optString("msg");
    }

    static String kind(String cat) {
        switch (cat) {
            case "dj": case "dd": case "xdd": case "fwd": case "dc": case "tgq": case "tgkg": case "tyndj": case "gyd": case "hxd": return "light";
            case "cz": case "pc": case "kg": case "tdq": case "dlq": case "wkcz": return "plug";
            case "kt": case "wk": case "fs": case "fsd": case "kj": case "cs": case "jsq": case "qn": case "ktkzq": return "climate";
            case "sp": return "camera";
            case "sd": return "clean";
            case "wnykq": case "infrared_ac": case "infrared_tv": case "qt": return "remote";
            case "wg2": case "wfcon": return "hub";
            case "mcs": case "pir": case "wsdcg": case "sj": case "ywbj": case "rqbj": case "ldcg": case "zd": case "sos": return "sensor";
            case "bh": case "cl": case "clkg": case "dbl": case "fkj": case "xfj": case "cwwsq": case "cwysj": case "rs": case "mal": case "ms": case "ckmkzq": return "appliance";
            default: return "";
        }
    }
    /** Khóa cửa, cửa cuốn, báo động, chuông cửa: loa không đụng tới (nói nhầm một câu là mở cửa). */
    static boolean risky(String cat) { return cat.matches("ms|jtms.*|ckmkzq|mal|sgbj|bxx|hotelms|gyms|videolock|photolock|mk"); }
}
