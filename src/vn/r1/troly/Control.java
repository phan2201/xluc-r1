package vn.r1.troly;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URL;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONObject;

/** Bật tắt, chỉnh sáng, đổi màu thiết bị ngay trong WiFi nhà theo cách riêng của từng hãng; hiểu câu nói thành lệnh cho thiết bị nào. */
final class Control {
    private static final Charset U8 = Charset.forName("UTF-8");
    static int MS = 2500;

    /** Trạng thái chung cho mọi hãng. bright 1–100, temp = độ K, -1 = không biết. */
    static final class St {
        Boolean on;
        int bright = -1, rgb = -1, temp = -1;
        boolean canBright, canColor, canTemp, old;
        String kind = "";
        List<Boolean> ch;                                              // công tắc nhiều nút
        List<String> ids;                                              // mã từng nút (Kasa) / địa chỉ (Shelly)
        JSONObject json() throws Exception {
            JSONObject o = new JSONObject().put("bright", bright).put("temp", temp).put("rgb", rgb < 0 ? "" : String.format(Locale.US, "#%06x", rgb)).put("cb", canBright).put("cc", canColor).put("ct", canTemp);
            if (on != null) o.put("on", on.booleanValue());
            if (ch != null) o.put("ch", new JSONArray(ch));
            return o;
        }
        String text() { return on == null ? "" : on ? "bật" + (ch != null ? " " + java.util.Collections.frequency(ch, true) + "/" + ch.size() : canBright && bright > 0 ? " " + bright + "%" : "") : "tắt"; }
    }
    static final class Cmd {
        Boolean on;
        int bright = -1, delta = 0, rgb = -1, temp = -1, ch = -1;
        boolean level() { return bright > 0 || rgb >= 0 || temp > 0; }
    }

    static final String[] KNOWN = {"Shelly", "Tasmota", "WLED", "Yeelight", "WiZ", "LIFX", "TP-Link Kasa", "Magic Home", "Tuya"};
    static String proto(Devices.Dev d) { for (String p : KNOWN) if (d.via.contains(p)) return p; return ""; }

    // ------------------------------------------------------------------ làm việc

    static St get(Devices.Dev d, String key) throws Exception {
        switch (proto(d)) {
            case "Yeelight": return yeeGet(d);
            case "WiZ": return wizGet(d);
            case "LIFX": return lifxGet(d);
            case "TP-Link Kasa": return kasaGet(d);
            case "Tasmota": return tasGet(d);
            case "Shelly": return shGet(d);
            case "WLED": return wledGet(http(d, "GET", "/json/state", null));
            case "Magic Home": return magicGet(d);
            case "Tuya": try (Tuya t = new Tuya(d.ip, d.id.substring(4), key, d.get("ver"), MS)) { return need(Tuya.state(t.status())); }
            default: throw new Exception("loa chưa biết điều khiển loại này");
        }
    }
    private static St need(St s) throws Exception { if (s == null) throw new Exception("loa chưa biết điều khiển loại này"); return s; }

    /** Gửi lệnh rồi trả về trạng thái mới. */
    static St set(Devices.Dev d, String key, Cmd c) throws Exception {
        if (c.level() || c.delta != 0) c.on = true;
        if (proto(d).equals("Tuya")) {                                 // một kết nối cho cả hỏi lẫn đặt: Tuya chỉ nhận một máy một lúc
            try (Tuya t = new Tuya(d.ip, d.id.substring(4), key, d.get("ver"), MS)) {
                St s = need(Tuya.state(t.status()));
                fit(s, c);
                JSONObject o = Tuya.dpsFor(s, c);
                if (o.length() == 0) throw new Exception("thiết bị không có chức năng này");
                t.set(o);
                return after(s, c);
            }
        }
        St s = get(d, key);
        fit(s, c);
        if (c.level() && s.ch == null && Boolean.TRUE.equals(s.on) && proto(d).matches("Yeelight|LIFX|Magic Home|Tasmota")) c.on = null;        // đang sáng rồi: bớt một lệnh thừa (Yeelight giới hạn số lệnh mỗi phút)
        switch (proto(d)) {
            case "Yeelight": yeeSet(d, s, c); break;
            case "WiZ": wizSet(d, s, c); break;
            case "LIFX": lifxSet(d, s, c); break;
            case "TP-Link Kasa": kasaSet(d, s, c); break;
            case "Tasmota": tasSet(d, s, c); break;
            case "Shelly": shSet(d, s, c); break;
            case "WLED": http(d, "POST", "/json/state", wledBody(s, c)); break;
            case "Magic Home": magicSet(d, s, c); break;
            default: throw new Exception("loa chưa biết điều khiển loại này");
        }
        return after(s, c);
    }

    /** Bỏ hoặc báo phần thiết bị không làm được, đổi "sáng hơn" thành con số. */
    static void fit(St s, Cmd c) throws Exception {
        if (c.ch >= 0 && (s.ch == null || c.ch >= s.ch.size())) { if (c.ch > 0) throw new Exception("thiết bị không có nút số " + (c.ch + 1)); c.ch = -1; }
        if (c.delta != 0) { c.bright = Math.max(1, Math.min(100, (s.bright < 0 || Boolean.FALSE.equals(s.on) ? 50 : s.bright) + c.delta)); c.delta = 0; }
        if (c.bright > 0 && !s.canBright) throw new Exception("thiết bị không chỉnh được độ sáng");
        if (c.rgb >= 0 && !s.canColor) throw new Exception("thiết bị không đổi được màu");
        if (c.temp > 0 && !s.canTemp) { if (!s.canColor) throw new Exception("thiết bị không đổi được màu trắng ấm lạnh"); c.rgb = white(c.temp); c.temp = -1; }
        if (c.bright > 100) c.bright = 100;
        if (c.bright < 0 && (c.rgb >= 0 || c.temp > 0) && s.canBright && s.bright > 0) c.bright = s.bright;        // nhiều đèn nhớ độ sáng riêng cho màu và trắng: giữ nguyên độ sáng
    }
    static int white(int k) { return k < 3500 ? 0xffb46b : k < 5000 ? 0xffe4ce : 0xffffff; }

    static St after(St s, Cmd c) {
        if (c.on != null) {
            if (s.ch != null) { if (c.ch >= 0) s.ch.set(c.ch, c.on); else for (int i = 0; i < s.ch.size(); i++) s.ch.set(i, c.on); s.on = s.ch.contains(true); } else s.on = c.on;
        }
        if (c.bright > 0) s.bright = c.bright;
        if (c.rgb >= 0) { s.rgb = c.rgb; s.temp = -1; }
        if (c.temp > 0) { s.temp = c.temp; s.rgb = -1; }
        return s;
    }

    // ------------------------------------------------------------------ màu

    static int hsv(float h, float s, float v) {
        float c = v * s, x = c * (1 - Math.abs(h / 60f % 2 - 1)), m = v - c, r = 0, g = 0, b = 0;
        int k = (int) (h / 60) % 6;
        if (k == 0) { r = c; g = x; } else if (k == 1) { r = x; g = c; } else if (k == 2) { g = c; b = x; } else if (k == 3) { g = x; b = c; } else if (k == 4) { r = x; b = c; } else { r = c; b = x; }
        return Math.round((r + m) * 255) << 16 | Math.round((g + m) * 255) << 8 | Math.round((b + m) * 255);
    }
    static float[] hsv(int rgb) {
        float r = (rgb >> 16 & 255) / 255f, g = (rgb >> 8 & 255) / 255f, b = (rgb & 255) / 255f, max = Math.max(r, Math.max(g, b)), d = max - Math.min(r, Math.min(g, b));
        float h = d == 0 ? 0 : max == r ? (g - b) / d : max == g ? 2 + (b - r) / d : 4 + (r - g) / d;
        return new float[]{(h * 60 + 360) % 360, max == 0 ? 0 : d / max, max};
    }
    static int scale(int rgb, int pc) { return (rgb >> 16 & 255) * pc / 100 << 16 | (rgb >> 8 & 255) * pc / 100 << 8 | (rgb & 255) * pc / 100; }
    /** Màu nguyên độ rực và độ sáng % từ một màu đã giảm sáng. */
    static void split(St s, int rgb) { float[] h = hsv(rgb); s.bright = Math.max(1, Math.round(h[2] * 100)); s.rgb = hsv(h[0], h[1], 1); }

    // ------------------------------------------------------------------ đường truyền

    private static byte[] udp(Devices.Dev d, int port, byte[] q, int want) throws Exception {
        try (DatagramSocket s = new DatagramSocket()) {
            s.setSoTimeout(Math.max(200, MS / 4));
            InetAddress a = InetAddress.getByName(d.ip);
            byte[] b = new byte[2048];
            for (int i = 0; i < 4; i++) {                              // gói UDP có thể rơi: hỏi lại, lệnh gửi lặp không sao
                s.send(new DatagramPacket(q, q.length, a, port));
                long end = System.currentTimeMillis() + MS / 4;
                try {
                    while (System.currentTimeMillis() < end) {
                        DatagramPacket p = new DatagramPacket(b, b.length);
                        s.receive(p);
                        byte[] r = Arrays.copyOf(b, p.getLength());
                        if (p.getAddress().equals(a) && (want < 0 || r.length > 33 && (r[32] & 255) == want)) return r;
                    }
                } catch (java.net.SocketTimeoutException ignored) { }
            }
        }
        throw new java.net.SocketTimeoutException("không trả lời");
    }
    private static Socket tcp(Devices.Dev d, int port) throws Exception {
        Socket s = new Socket();
        try { s.connect(new InetSocketAddress(d.ip, port), MS); s.setSoTimeout(MS); s.setTcpNoDelay(true); return s; } catch (Exception e) { s.close(); throw e; }
    }
    static JSONObject http(Devices.Dev d, String method, String path, JSONObject body) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL("http://" + d.ip + path).openConnection(java.net.Proxy.NO_PROXY);
        try {
            c.setConnectTimeout(MS); c.setReadTimeout(MS); c.setInstanceFollowRedirects(false); c.setRequestMethod(method);
            if (body != null) { c.setDoOutput(true); c.setRequestProperty("Content-Type", "application/json"); c.getOutputStream().write(body.toString().getBytes(U8)); }
            int code = c.getResponseCode();
            if (code == 401 || code == 403) throw new Exception("thiết bị đang đặt mật khẩu, tắt mật khẩu trên trang của nó thì loa mới điều khiển được");
            if (code != 200) throw new IOException("thiết bị trả lỗi " + code);
            InputStream in = c.getInputStream();
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] b = new byte[4096];
            for (int n; o.size() < 200000 && (n = in.read(b)) > 0; ) o.write(b, 0, n);
            String t = o.toString("UTF-8").trim();
            return t.startsWith("{") ? new JSONObject(t) : new JSONObject();
        } finally { c.disconnect(); }
    }

    // ------------------------------------------------------------------ Yeelight (TCP 55443, mỗi dòng một JSON)

    private static JSONArray yee(Socket s, java.io.BufferedReader r, int id, String m, Object... p) throws Exception {
        s.getOutputStream().write((new JSONObject().put("id", id).put("method", m).put("params", new JSONArray(Arrays.asList(p))) + "\r\n").getBytes(U8));
        for (int i = 0; i < 8; i++) {
            String l = r.readLine();
            if (l == null) break;
            JSONObject o = new JSONObject(l);
            if (o.optInt("id", -1) != id) continue;                    // tin báo đổi trạng thái chen giữa
            if (o.has("error")) throw new Exception("đèn từ chối: " + o.getJSONObject("error").optString("message"));
            return o.getJSONArray("result");
        }
        throw new IOException("đèn ngắt kết nối");
    }
    private static java.io.BufferedReader lines(Socket s) throws Exception { return new java.io.BufferedReader(new java.io.InputStreamReader(s.getInputStream(), U8)); }
    private static St yeeGet(Devices.Dev d) throws Exception {
        try (Socket s = tcp(d, 55443)) { return yeeState(yee(s, lines(s), 1, "get_prop", "power", "bright", "ct", "rgb", "color_mode"), d.get("model")); }
    }
    static St yeeState(JSONArray a, String model) {
        St s = new St();
        s.on = a.optString(0).equals("on"); s.kind = "light";
        s.canBright = !a.optString(1).isEmpty(); s.bright = a.optInt(1, -1);
        s.canTemp = a.optInt(2) > 0 && !model.startsWith("mono");
        s.canColor = a.optInt(3) > 0 && !model.matches("(mono|ct|ceiling|desk).*");
        if (s.canColor && !a.optString(4).equals("2")) s.rgb = a.optInt(3); else if (s.canTemp) s.temp = a.optInt(2);
        return s;
    }
    private static void yeeSet(Devices.Dev d, St st, Cmd c) throws Exception {
        try (Socket s = tcp(d, 55443)) {
            java.io.BufferedReader r = lines(s);
            if (c.on != null) yee(s, r, 2, "set_power", c.on ? "on" : "off", "smooth", 300);
            if (c.rgb >= 0) yee(s, r, 3, "set_rgb", Math.max(1, c.rgb), "smooth", 300);
            if (c.temp > 0) yee(s, r, 4, "set_ct_abx", Math.max(2700, Math.min(6500, c.temp)), "smooth", 300);
            if (c.bright > 0) yee(s, r, 5, "set_bright", c.bright, "smooth", 300);
        }
    }

    // ------------------------------------------------------------------ WiZ (UDP 38899)

    private static St wizGet(Devices.Dev d) throws Exception { return wizState(new JSONObject(new String(udp(d, 38899, "{\"method\":\"getPilot\",\"params\":{}}".getBytes(U8), -1), U8)).getJSONObject("result"), d.get("model")); }
    static St wizState(JSONObject r, String m) {
        St s = new St();
        m = m.toUpperCase(Locale.US);
        s.on = r.optBoolean("state");
        boolean plug = m.contains("SOCKET");
        s.kind = plug ? "plug" : "light";
        s.canBright = !plug && (r.has("dimming") || m.matches(".*(RGB|TW|DW).*"));
        s.canColor = m.contains("RGB") || r.has("r");
        s.canTemp = s.canColor || m.contains("TW") || r.has("temp");
        s.bright = r.optInt("dimming", -1);
        if (r.has("temp")) s.temp = r.optInt("temp"); else if (r.has("r")) s.rgb = r.optInt("r") << 16 | r.optInt("g") << 8 | r.optInt("b");
        return s;
    }
    static JSONObject wizParams(Cmd c) throws Exception {
        JSONObject p = new JSONObject();
        if (c.on != null) p.put("state", c.on.booleanValue());
        if (c.bright > 0) p.put("dimming", Math.max(10, c.bright));
        if (c.rgb >= 0) p.put("r", c.rgb >> 16 & 255).put("g", c.rgb >> 8 & 255).put("b", c.rgb & 255);
        if (c.temp > 0) p.put("temp", Math.max(2700, Math.min(6500, c.temp)));
        return p;
    }
    private static void wizSet(Devices.Dev d, St s, Cmd c) throws Exception {
        JSONObject r = new JSONObject(new String(udp(d, 38899, new JSONObject().put("method", "setPilot").put("params", wizParams(c)).toString().getBytes(U8), -1), U8));
        if (r.has("error")) throw new Exception("đèn từ chối: " + r.getJSONObject("error").optString("message"));
    }

    // ------------------------------------------------------------------ LIFX (UDP 56700)

    static byte[] lifx(int type, boolean ack, byte[] body) {
        byte[] b = Arrays.copyOf(Devices.lifxAsk(), 36 + body.length);
        b[0] = (byte) b.length; b[22] = (byte) (ack ? 2 : 1); b[32] = (byte) type;
        System.arraycopy(body, 0, b, 36, body.length);
        return b;
    }
    private static St lifxGet(Devices.Dev d) throws Exception { return lifxState(udp(d, 56700, Devices.lifxAsk(), 107)); }
    static St lifxState(byte[] b) {
        St s = new St();
        s.on = (b[46] | b[47]) != 0; s.kind = "light"; s.canBright = s.canColor = s.canTemp = true;
        int h = u16(b, 36), sa = u16(b, 38);
        s.bright = Math.max(1, Math.round(u16(b, 40) * 100f / 65535));
        if (sa > 1000) s.rgb = hsv(h * 360f / 65536, sa / 65535f, 1); else s.temp = u16(b, 42);
        return s;
    }
    private static int u16(byte[] b, int i) { return b[i] & 255 | (b[i + 1] & 255) << 8; }
    private static void p16(byte[] b, int i, int x) { b[i] = (byte) x; b[i + 1] = (byte) (x >> 8); }
    static byte[] lifxColor(St s, Cmd c) {
        byte[] b = new byte[13];
        int rgb = c.rgb >= 0 ? c.rgb : c.temp > 0 ? -1 : s.rgb;
        float[] h = rgb >= 0 ? hsv(rgb) : new float[]{0, 0};
        p16(b, 1, Math.round(h[0] * 65535 / 360)); p16(b, 3, Math.round(h[1] * 65535));
        p16(b, 5, Math.round((c.bright > 0 ? c.bright : s.bright) * 655.35f)); p16(b, 7, c.temp > 0 ? c.temp : s.temp > 0 ? s.temp : 3500);
        p16(b, 9, 300);
        return b;
    }
    private static void lifxSet(Devices.Dev d, St s, Cmd c) throws Exception {
        if (c.level()) udp(d, 56700, lifx(102, true, lifxColor(s, c)), 45);
        if (c.on != null) { byte[] b = new byte[6]; if (c.on) b[0] = b[1] = -1; p16(b, 2, 300); udp(d, 56700, lifx(117, true, b), 45); }
    }

    // ------------------------------------------------------------------ TP-Link Kasa đời cũ (TCP 9999)

    private static JSONObject kasa(Devices.Dev d, JSONObject q) throws Exception {
        try (Socket s = tcp(d, 9999)) {
            byte[] p = Devices.xorBytes(q.toString().getBytes(U8), true);
            s.getOutputStream().write(Tuya.join(new byte[]{0, 0, (byte) (p.length >> 8), (byte) p.length}, p));
            DataInputStream in = new DataInputStream(s.getInputStream());
            int n = in.readInt();
            if (n < 2 || n > 100000) throw new IOException("gói Kasa hỏng");
            byte[] b = new byte[n];
            in.readFully(b);
            return new JSONObject(new String(Devices.xorBytes(b, false), U8));
        }
    }
    private static St kasaGet(Devices.Dev d) throws Exception { return kasaState(kasa(d, new JSONObject("{\"system\":{\"get_sysinfo\":{}}}")).getJSONObject("system").getJSONObject("get_sysinfo")); }
    static St kasaState(JSONObject i) throws Exception {
        St s = new St();
        JSONObject l = i.optJSONObject("light_state");
        JSONArray k = i.optJSONArray("children");
        if (l != null) {
            s.kind = "light"; s.on = l.optInt("on_off") == 1;
            JSONObject x = l.optJSONObject("dft_on_state") != null ? l.getJSONObject("dft_on_state") : l;
            s.canBright = i.optInt("is_dimmable") == 1; s.canColor = i.optInt("is_color") == 1; s.canTemp = i.optInt("is_variable_color_temp") == 1;
            s.bright = x.optInt("brightness", -1);
            if (x.optInt("color_temp") > 0) s.temp = x.optInt("color_temp"); else if (s.canColor) s.rgb = hsv(x.optInt("hue"), x.optInt("saturation") / 100f, 1);
        } else if (k != null && k.length() > 0) {
            s.kind = "plug"; s.ch = new ArrayList<>(); s.ids = new ArrayList<>();
            for (int n = 0; n < k.length(); n++) { JSONObject c = k.getJSONObject(n); s.ch.add(c.optInt("state") == 1); String id = c.optString("id"); s.ids.add(id.length() <= 2 ? i.optString("deviceId") + id : id); }
            s.on = s.ch.contains(true);
        } else if (i.has("relay_state")) { s.on = i.optInt("relay_state") == 1; if (i.has("brightness")) { s.kind = "light"; s.canBright = true; s.bright = i.optInt("brightness"); s.old = true; } else s.kind = "plug"; }
        else throw new Exception("loa chưa biết điều khiển loại này");
        return s;
    }
    static JSONObject kasaBody(St s, Cmd c) throws Exception {
        if (s.kind.equals("light") && !s.old) {
            JSONObject x = new JSONObject().put("ignore_default", c.level() ? 1 : 0).put("transition_period", 300);
            if (c.on != null) x.put("on_off", c.on ? 1 : 0);
            if (c.bright > 0) x.put("brightness", c.bright);
            if (c.rgb >= 0) { float[] h = hsv(c.rgb); x.put("hue", Math.round(h[0])).put("saturation", Math.round(h[1] * 100)).put("color_temp", 0); }
            if (c.temp > 0) x.put("color_temp", Math.max(2700, Math.min(6500, c.temp)));
            return new JSONObject().put("smartlife.iot.smartbulb.lightingservice", new JSONObject().put("transition_light_state", x));
        }
        JSONObject q = new JSONObject();
        if (s.ids != null) q.put("context", new JSONObject().put("child_ids", new JSONArray(c.ch >= 0 ? java.util.Collections.singletonList(s.ids.get(c.ch)) : s.ids)));
        q.put("system", new JSONObject().put("set_relay_state", new JSONObject().put("state", Boolean.TRUE.equals(c.on) ? 1 : 0)));
        if (c.bright > 0) q.put("smartlife.iot.dimmer", new JSONObject().put("set_brightness", new JSONObject().put("brightness", c.bright)));
        return q;
    }
    private static void kasaSet(Devices.Dev d, St s, Cmd c) throws Exception { if (kasa(d, kasaBody(s, c)).toString().matches(".*\"err_code\":-\\d+.*")) throw new Exception("thiết bị từ chối lệnh"); }

    // ------------------------------------------------------------------ Tasmota (HTTP)

    private static JSONObject tas(Devices.Dev d, String cmd) throws Exception {
        JSONObject o = http(d, "GET", "/cm?cmnd=" + java.net.URLEncoder.encode(cmd, "UTF-8").replace("+", "%20"), null);
        if (o.optString("WARNING").contains("user")) throw new Exception("thiết bị đang đặt mật khẩu, tắt mật khẩu trên trang của nó thì loa mới điều khiển được");
        return o;
    }
    private static St tasGet(Devices.Dev d) throws Exception { return tasState(tas(d, "Status 11").getJSONObject("StatusSTS")); }
    static St tasState(JSONObject o) throws Exception {
        St s = new St();
        if (o.has("POWER")) s.on = o.optString("POWER").equals("ON");
        else { s.ch = new ArrayList<>(); for (int i = 1; o.has("POWER" + i); i++) s.ch.add(o.optString("POWER" + i).equals("ON")); if (s.ch.isEmpty()) throw new Exception("loa chưa biết điều khiển loại này"); s.on = s.ch.contains(true); }
        s.canBright = o.has("Dimmer"); s.bright = o.optInt("Dimmer", -1); s.canTemp = o.has("CT");
        String c = o.optString("Color");
        s.canColor = c.matches("[0-9A-Fa-f]{6,10}");
        s.kind = s.canBright ? "light" : "plug";
        if (s.canColor && !c.startsWith("000000")) { int b = s.bright; split(s, Integer.parseInt(c.substring(0, 6), 16)); s.bright = b; } else if (s.canTemp) s.temp = 1000000 / Math.max(1, o.optInt("CT", 250));
        return s;
    }
    static List<String> tasCmds(St s, Cmd c) {
        List<String> l = new ArrayList<>();
        if (c.rgb >= 0) l.add(String.format(Locale.US, "Color1 %06X", c.rgb));
        if (c.temp > 0) l.add("CT " + Math.max(153, Math.min(500, 1000000 / c.temp)));
        if (c.bright > 0 || c.rgb >= 0) l.add("Dimmer " + (c.bright > 0 ? c.bright : Math.max(1, s.bright)));
        if (c.on != null) { String v = c.on ? " ON" : " OFF"; if (s.ch == null) l.add("Power" + v); else for (int i = 0; i < s.ch.size(); i++) if (c.ch < 0 || c.ch == i) l.add("Power" + (i + 1) + v); }
        return l;
    }
    private static void tasSet(Devices.Dev d, St s, Cmd c) throws Exception { for (String q : tasCmds(s, c)) tas(d, q); }

    // ------------------------------------------------------------------ Shelly (HTTP, đời 1 và đời 2 trở lên)

    private static St shGet(Devices.Dev d) throws Exception {
        JSONObject i = http(d, "GET", "/shelly", null);
        if (i.optBoolean("auth") || i.optBoolean("auth_en")) throw new Exception("thiết bị đang đặt mật khẩu, tắt mật khẩu trên trang của nó thì loa mới điều khiển được");
        return i.optInt("gen") >= 2 ? sh2(http(d, "GET", "/rpc/Shelly.GetStatus", null)) : sh1(http(d, "GET", "/status", null), i.optString("type"));
    }
    static St sh1(JSONObject o, String type) throws Exception {
        St s = new St();
        s.ids = new ArrayList<>();
        JSONArray l = o.optJSONArray("lights"), r = o.optJSONArray("relays");
        boolean light = l != null && l.length() > 0;
        JSONArray a = light ? l : r;
        if (a == null || a.length() == 0) throw new Exception("loa chưa biết điều khiển loại này");
        List<Boolean> ch = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) {
            JSONObject x = a.getJSONObject(i);
            ch.add(x.optBoolean("ison"));
            s.ids.add((light ? type.equals("SHRGBW2") ? x.optString("mode").equals("color") ? "/color/" : "/white/" : "/light/" : "/relay/") + i);
        }
        s.on = ch.contains(true); s.kind = light ? "light" : "plug";
        if (ch.size() > 1) s.ch = ch;
        if (light) {
            JSONObject x = a.getJSONObject(0);
            boolean col = x.optString("mode").equals("color");
            s.canBright = true; s.canColor = x.has("red"); s.canTemp = x.has("temp");
            s.bright = x.optInt(col ? "gain" : "brightness", -1);
            if (col) s.rgb = x.optInt("red") << 16 | x.optInt("green") << 8 | x.optInt("blue"); else if (s.canTemp) s.temp = x.optInt("temp");
        }
        return s;
    }
    static St sh2(JSONObject o) throws Exception {
        St s = new St();
        s.ids = new ArrayList<>();
        List<Boolean> ch = new ArrayList<>();
        for (String t : new String[]{"rgbw", "rgb", "cct", "light", "switch"}) for (int i = 0; i < 8; i++) {
            JSONObject x = o.optJSONObject(t + ":" + i);
            if (x == null || !x.has("output")) continue;
            if (ch.isEmpty()) {
                s.kind = t.equals("switch") ? "plug" : "light";
                s.canBright = x.has("brightness"); s.canColor = x.has("rgb"); s.canTemp = x.has("ct");
                s.bright = (int) Math.round(x.optDouble("brightness", -1));
                JSONArray c = x.optJSONArray("rgb");
                if (c != null && c.length() >= 3) s.rgb = c.optInt(0) << 16 | c.optInt(1) << 8 | c.optInt(2); else if (s.canTemp) s.temp = x.optInt("ct");
            }
            ch.add(x.optBoolean("output"));
            s.ids.add((t.length() == 4 || t.length() == 3 ? t.toUpperCase(Locale.US) : t.equals("light") ? "Light" : "Switch") + ":" + i);
        }
        if (ch.isEmpty()) throw new Exception("loa chưa biết điều khiển loại này");
        s.on = ch.contains(true);
        if (ch.size() > 1) s.ch = ch;
        return s;
    }
    static List<String> shCalls(St s, Cmd c) {
        List<String> l = new ArrayList<>();
        for (int i = 0; i < s.ids.size(); i++) {
            if (c.ch >= 0 && c.ch != i) continue;
            String id = s.ids.get(i);
            StringBuilder u = new StringBuilder();
            if (id.startsWith("/")) {
                u.append(id).append("?turn=").append(Boolean.FALSE.equals(c.on) ? "off" : "on");
                boolean col = c.rgb >= 0 || c.temp <= 0 && s.rgb >= 0;
                if (id.startsWith("/light") && s.canColor && c.level()) u.append("&mode=").append(col ? "color" : "white");
                if (c.rgb >= 0) u.append("&red=").append(c.rgb >> 16 & 255).append("&green=").append(c.rgb >> 8 & 255).append("&blue=").append(c.rgb & 255);
                if (c.temp > 0) u.append("&temp=").append(Math.max(2700, Math.min(6500, c.temp)));
                if (c.bright > 0) u.append(col ? "&gain=" : "&brightness=").append(c.bright);
            } else {
                String[] f = id.split(":");
                u.append("/rpc/").append(f[0]).append(".Set?id=").append(f[1]).append("&on=").append(!Boolean.FALSE.equals(c.on));
                if (!f[0].equals("Switch")) {
                    if (c.bright > 0) u.append("&brightness=").append(c.bright);
                    if (c.rgb >= 0) u.append("&rgb=%5B").append(c.rgb >> 16 & 255).append(',').append(c.rgb >> 8 & 255).append(',').append(c.rgb & 255).append("%5D");
                    if (c.temp > 0) u.append("&ct=").append(Math.max(2700, Math.min(6500, c.temp)));
                }
            }
            l.add(u.toString());
        }
        return l;
    }
    private static void shSet(Devices.Dev d, St s, Cmd c) throws Exception { for (String u : shCalls(s, c)) http(d, "GET", u, null); }

    // ------------------------------------------------------------------ WLED (HTTP JSON)

    static St wledGet(JSONObject o) {
        St s = new St();
        if (o.optJSONObject("state") != null) o = o.optJSONObject("state");
        s.kind = "light"; s.on = o.optBoolean("on"); s.canBright = s.canColor = true;
        s.bright = Math.max(1, Math.round(o.optInt("bri") * 100f / 255));
        JSONArray g = o.optJSONArray("seg");
        JSONObject x = g == null ? null : g.optJSONObject(0);
        JSONArray c = x == null || x.optJSONArray("col") == null ? null : x.optJSONArray("col").optJSONArray(0);
        if (c != null && c.length() >= 3) s.rgb = c.optInt(0) << 16 | c.optInt(1) << 8 | c.optInt(2);
        return s;
    }
    static JSONObject wledBody(St s, Cmd c) throws Exception {
        JSONObject o = new JSONObject();
        if (c.on != null) o.put("on", c.on.booleanValue());
        if (c.bright > 0) o.put("bri", Math.max(1, Math.round(c.bright * 2.55f)));
        if (c.rgb >= 0) o.put("seg", new JSONObject().put("fx", 0).put("col", new JSONArray().put(new JSONArray().put(c.rgb >> 16 & 255).put(c.rgb >> 8 & 255).put(c.rgb & 255))));
        return o;
    }

    // ------------------------------------------------------------------ Magic Home (TCP 5577)

    static byte[] magic(int... x) { byte[] b = new byte[x.length + 1]; int s = 0; for (int i = 0; i < x.length; i++) { b[i] = (byte) x[i]; s += x[i]; } b[x.length] = (byte) s; return b; }
    private static St magicGet(Devices.Dev d) throws Exception {
        try (Socket s = tcp(d, 5577)) { s.getOutputStream().write(magic(0x81, 0x8a, 0x8b)); byte[] b = new byte[14]; new DataInputStream(s.getInputStream()).readFully(b); return magicState(b); }
    }
    private static final List<Integer> RGB8 = Arrays.asList(0x04, 0x06, 0x08, 0x33, 0x44, 0x81), RGB9 = Arrays.asList(0x07, 0x1e, 0x25, 0x35);
    static St magicState(byte[] b) throws Exception {
        if ((b[0] & 255) != 0x81) throw new IOException("đèn trả lời lạ");
        St s = new St();
        int m = b[1] & 255;
        s.on = b[2] == 0x23; s.kind = m == 0x19 || m >= 0x93 && m <= 0x97 ? "plug" : "light";
        s.canBright = s.canColor = RGB8.contains(m) || RGB9.contains(m);
        s.old = RGB9.contains(m);                                      // loại lệnh dài thêm một byte
        s.ids = java.util.Collections.singletonList(m == 0x06 || m == 0x44 || m == 0x81 ? "f0" : "0");
        int rgb = (b[6] & 255) << 16 | (b[7] & 255) << 8 | b[8] & 255;
        if (s.canColor) { if (rgb != 0) split(s, rgb); else if (b[9] != 0) s.bright = Math.max(1, (b[9] & 255) * 100 / 255); }
        return s;
    }
    static List<byte[]> magicCmds(St s, Cmd c) {
        List<byte[]> l = new ArrayList<>();
        if (c.on != null) l.add(magic(0x71, c.on ? 0x23 : 0x24, 0x0f));
        if (c.level()) {
            int x = scale(c.rgb >= 0 ? c.rgb : s.rgb >= 0 ? s.rgb : 0xffffff, c.bright > 0 ? c.bright : s.bright > 0 ? s.bright : 100), r = x >> 16, g = x >> 8 & 255, b = x & 255;
            l.add(s.old ? magic(0x31, r, g, b, 0, 0, 0xf0, 0x0f) : magic(0x31, r, g, b, 0, s.ids.get(0).equals("f0") ? 0xf0 : 0, 0x0f));
        }
        return l;
    }
    private static void magicSet(Devices.Dev d, St s, Cmd c) throws Exception {
        try (Socket k = tcp(d, 5577)) { for (byte[] b : magicCmds(s, c)) { k.getOutputStream().write(b); k.getOutputStream().flush(); Thread.sleep(120); } }
    }

    // ------------------------------------------------------------------ câu nói

    static final class Ask { List<Devices.Dev> to = new ArrayList<>(); Cmd cmd = new Cmd(); String what = ""; String ask = ""; }      // ask khác rỗng = có nhiều thiết bị khớp, phải hỏi lại

    private static final Pattern HEAD = Pattern.compile("^(?:(?:loa ơi|ơi loa|này|ê|alo|ok|hãy|làm ơn|bạn|nhờ|giúp tôi|giúp mình|cho tôi|cho mình|giúp) )*(bật|mở|tắt|chỉnh|đặt|để|cho|tăng|giảm|đổi|chuyển|làm)(?: |$)");
    private static final String FILL = "(?: (?:cái|của|sang|thành|qua|màu|ánh sáng|độ sáng|sáng|lên|xuống|còn|mức|ở|trong|đi|nhé|nha|với|giúp|giùm|hộ|tôi|mình|em|anh|một|chút|tí|ngay|cho|bớt|thêm|lại|chế độ))";

    static int color(String p) {
        String[][] c = {{"xanh lá cây", "00ff28"}, {"xanh lá", "00ff28"}, {"xanh lục", "00ff28"}, {"xanh ngọc", "00ffc8"}, {"xanh lơ", "00ffc8"}, {"xanh da trời", "28a0ff"}, {"xanh nước biển", "0028ff"}, {"xanh dương", "0028ff"}, {"xanh biển", "0028ff"}, {"xanh lam", "0028ff"}, {"đỏ", "ff0000"}, {"cam", "ff6400"}, {"tím", "9600ff"}, {"hồng", "ff3c96"}, {"vàng", "ffc800"}, {"xanh", "0028ff"}};
        for (String[] x : c) if (p.contains(" " + x[0] + " ")) { hit = x[0]; return Integer.parseInt(x[1], 16); }
        return -1;
    }
    private static String hit = "";
    private static String cut(String p, String w) { return (" " + p + " ").replaceFirst(" " + Pattern.quote(w) + " ", "  ").replaceAll("\\s+", " "); }

    /** Câu nói → thiết bị và lệnh; null nếu câu không nhắm tới thiết bị nào loa điều khiển được. Nói đúng tên thì theo parseStrict, nói thoáng thì loose. */
    static synchronized Ask parse(String text, List<Devices.Dev> all) {
        Ask a = parseStrict(text, all);
        return a != null ? a : loose(text, all);
    }

    // ---- nói thoáng: "bật cho tôi cái quạt đi", "nóng quá mở quạt lên giùm", "tắt giúp mình cái đèn bàn với"
    private static final Pattern VERB = Pattern.compile(" (bật|mở|khởi động|kích hoạt|chạy|tắt|ngắt|dừng) ");
    private static final String CHAT = " (?:cái|cây|chiếc|con|bộ|của|ở|trong|ngoài|trên|dưới|phòng|nhà|giùm|dùm|giúp|hộ|cho|tôi|mình|em|anh|chị|tớ|con|bé|ông|bà|mẹ|bố|ba|má|với|đi|nhé|nha|nào|ạ|luôn|ngay|lên|xuống|lại|cái|một|chút|tí|coi|xem|nghe|được|không|là|thì|và|dậy|liền|bây|giờ|hết|thiết|bị|loa|ơi|này|kia|đó|vậy)(?= )";
    /** Chữ khác nhau nhưng cùng một món. */
    private static final String[][] SAME = {{"máy lạnh", "điều hòa", "điều hoà", "máy điều hòa"}, {"bóng đèn", "đèn", "bóng"}, {"ti vi", "tivi", "tv"}, {"ổ cắm", "ổ điện", "công tắc"}, {"quạt", "quạt máy", "quạt điện"}, {"bình nóng lạnh", "nóng lạnh", "máy nước nóng"}, {"máy bơm", "bơm nước", "bơm"}, {"nồi cơm", "nồi cơm điện"}};

    static Ask loose(String text, List<Devices.Dev> all) {
        String n = " " + Commands.digits(Commands.norm(text)) + " ";
        if (all.isEmpty() || n.split(" ").length > 22) return null;
        if (n.matches(".* (?:nhạc|bài|bài hát|radio|đài|video|tiếng|âm thanh|âm lượng|báo thức|hẹn giờ|nhắc|nếu|khi|lúc|sau|trước|đừng|chưa|phút|tiếng nữa|bluetooth|wifi|chế độ|màu|youtube) .*")) return null;
        if (n.matches(".* (?:gì|sao|nào|à|hả|hay|chưa) $")) return null;
        Matcher m = VERB.matcher(n);
        int at = -1, end = 0; String verb = "";
        while (m.find(at < 0 ? 0 : m.end() - 1)) { at = m.start(); end = m.end() - 1; verb = m.group(1); }     // "trời nóng quá mở quạt lên": lấy động từ cuối
        if (at < 0) return null;
        String before = n.substring(0, at + 1).trim(), obj = n.substring(end);
        if (!before.isEmpty() && before.split(" ").length > 9) return null;
        List<Devices.Dev> hit = match(obj, all);
        if (hit.isEmpty()) return null;
        Ask a = new Ask();
        a.to.addAll(hit);
        a.cmd.on = !verb.matches("tắt|ngắt|dừng");
        a.what = hit.size() == 1 ? low(hit.get(0).title()) : "";
        if (hit.size() > 1) a.ask = "Nhà mình có " + hit.size() + " cái: " + titles(hit) + ". Bạn muốn " + (a.cmd.on ? "bật" : "tắt") + " cái nào?";
        return a;
    }

    /** Thiết bị khớp với phần nói về đồ vật: mọi chữ có nghĩa đều phải nằm trong tên (không dấu cũng được, chữ cùng nghĩa cũng được). */
    static List<Devices.Dev> match(String obj, List<Devices.Dev> all) {
        String o = " " + obj.trim() + " ";
        for (String b = ""; !b.equals(o); ) { b = o; o = o.replaceFirst(CHAT, ""); }
        List<Devices.Dev> out = new ArrayList<>();
        o = o.trim();
        if (o.isEmpty() || o.matches("đèn|bóng đèn|đèn loa")) return out;           // "đèn" trống không là đèn của loa
        int best = 0;
        for (Devices.Dev d : all) {
            String t = " " + Commands.digits(Commands.norm((d.label.isEmpty() ? d.get("name") : d.label))) + " " + (d.get("kind").equals("light") ? "đèn " : d.get("kind").equals("plug") ? "ổ cắm " : d.get("kind").equals("climate") ? (d.get("cat").matches("fs|fskg") ? "quạt " : d.get("cat").equals("kt") ? "điều hòa " : "") : "");
            String r = o, u = t;
            for (String[] g : SAME) for (int i = 1; i < g.length; i++) { r = swap(r, g[i], g[0]); u = swap(u, g[i], g[0]); }
            int k = 0;
            if ((" " + r + " ").equals(u) || u.contains(" " + r + " ")) k = 3;
            else if (every(r, u)) k = 2;
            else if (every(Commands.plain(r), " " + Commands.plain(u) + " ") && Commands.plain(r).length() > 3) k = 1;
            if (k == 0) continue;
            if (k > best) { best = k; out.clear(); }
            if (k == best) out.add(d);
        }
        return out;
    }
    private static String swap(String s, String a, String b) { return (" " + s + " ").replace(" " + a + " ", " " + b + " ").trim(); }
    private static boolean every(String want, String have) { have = " " + have.trim() + " "; for (String w : want.trim().split(" ")) if (!have.contains(" " + w + " ")) return false; return true; }
    static String titles(List<Devices.Dev> l) { StringBuilder b = new StringBuilder(); for (int i = 0; i < l.size(); i++) b.append(i == 0 ? "" : i == l.size() - 1 ? " và " : ", ").append(low(l.get(i).title())); return b.toString(); }

    /** Trả lời câu "Bạn muốn bật cái nào?": tên, "cái thứ hai", "cả hai", "tất cả"; null nếu không phải câu trả lời. */
    static List<Devices.Dev> choose(String text, List<Devices.Dev> of) {
        String n = " " + Commands.digits(Commands.norm(text)) + " ";
        if (n.split(" ").length > 10) return null;
        if (n.matches(".* (?:tất cả|cả hai|cả 2|cả ba|cả 3|hết|toàn bộ|cả) .*")) return of;
        Matcher m = Pattern.compile(" (?:thứ|số|cái) (nhất|hai|nhì|ba|tư|\\d) ").matcher(n);
        if (m.find()) {
            String g = m.group(1);
            int i = g.matches("\\d") ? Integer.parseInt(g) : g.equals("nhất") ? 1 : g.matches("hai|nhì") ? 2 : g.equals("ba") ? 3 : 4;
            return i >= 1 && i <= of.size() ? of.subList(i - 1, i) : null;
        }
        List<Devices.Dev> l = match(n.replaceAll(" (?:bật|mở|tắt)(?= )", ""), of);
        return l.isEmpty() || l.size() == of.size() ? null : l;
    }

    // ---- hỏi trạng thái: "quạt đang bật hay tắt", "tắt đèn phòng khách chưa", "thiết bị nào đang bật", "kiểm tra thiết bị trong nhà"
    static final class Query { List<Devices.Dev> of = new ArrayList<>(); boolean all; Boolean only; }
    private static final Pattern Q_ALL = Pattern.compile("^(?:(?:hãy|loa ơi|bạn|giúp tôi|giúp mình|cho tôi|cho mình|cho) )*(?:(?:kiểm tra|xem|coi|đọc|báo|liệt kê|cho biết|check)(?: (?:lại|giúp|thử|xem|coi|tôi|mình|biết))* )?(?:tình trạng |trạng thái )?(?:các |những |tất cả |mọi |toàn bộ )*(?:thiết bị|đồ điện|đồ)(?: (?:các|thông minh|điện|trong nhà|ở nhà|nhà mình|nhà))*"
            + "(?: (?:thế nào|ra sao|sao rồi|đang bật hay tắt|bật hay tắt|đi|nhé|nha|giúp tôi|giúp mình|xem|hiện tại|bây giờ))*$");
    private static final Pattern Q_WHICH = Pattern.compile("(?:^| )(?:(?:thiết bị|cái|đồ|món|đèn|những gì|gì|đồ điện)(?: gì| nào)?(?: trong nhà)?(?: (?:còn|vẫn|đang|còn đang|vẫn đang|chưa))* (bật|mở|sáng|chạy|tắt)(?: (?:không|vậy|thế|nhỉ|những gì|gì|cái gì))*$|(?:đang|còn) (bật|mở|tắt) (?:những |các )?(?:gì|cái gì|thiết bị nào|đồ gì|cái nào)(?: .*)?$)");
    private static final Pattern Q_ONE = Pattern.compile("^(.+?)(?: (?:đã|đang|có|còn|có đang|vẫn|còn đang))* (?:(?:bật|mở|sáng|chạy|hoạt động)(?: hay(?: là)?(?: đang)? tắt| rồi hay chưa| chưa| không| rồi à| rồi hả)|tắt(?: hay(?: là)?(?: đang)? (?:bật|mở)| rồi hay chưa| chưa| không| rồi à| rồi hả)|(?:thế nào|ra sao|sao rồi))(?: (?:rồi|vậy|thế|nhỉ|ạ))*$");
    private static final Pattern Q_DONE = Pattern.compile("^(?:(?:bạn|loa|đã|có) )*(?:bật|mở|tắt)(?: hết)? (.+?)(?: rồi)? chưa(?: (?:vậy|thế|nhỉ|ạ))*$");

    static Query query(String text, List<Devices.Dev> all) {
        String n = Commands.digits(Commands.norm(text)).replaceFirst("^(?:(?:loa ơi|ơi loa|này|ê|alo|ok) )+", "");
        if (n.isEmpty() || n.split(" ").length > 18) return null;
        Query q = new Query();
        if (Q_ALL.matcher(n).matches() && n.matches("(?:.* )?(?:kiểm tra|xem|coi|đọc|báo|liệt kê|cho biết|check|tình trạng|trạng thái|thế nào|ra sao|sao rồi|bật hay tắt).*")) { q.all = true; q.of.addAll(all); return q; }
        if (n.contains("nhạc") || n.contains("bài hát") || n.contains("bluetooth") || n.contains("báo thức")) return null;
        Matcher m = Q_WHICH.matcher(n);
        if (m.find() && n.matches("(?:.* )?(?:nào|gì|không|những).*")) {
            boolean light = n.contains("đèn");
            for (Devices.Dev d : all) if (!light || d.get("kind").equals("light")) q.of.add(d);
            q.all = true; q.only = !"tắt".equals(m.group(1) != null ? m.group(1) : m.group(2));
            return q.of.isEmpty() && light ? null : q;
        }
        String o = n.replaceFirst("^(?:(?:kiểm tra|xem|coi|cho tôi biết|cho mình biết|cho biết|check|hỏi)(?: (?:giúp|thử|lại|xem|coi|tôi|mình|giùm))* )", "");
        m = Q_DONE.matcher(o);
        if (!m.matches()) { m = Q_ONE.matcher(o); if (!m.matches()) return null; }
        String obj = m.group(1).replaceAll("(?:^| )(?:đang|đã|có|còn|vẫn)(?= |$)", " ").trim();
        if (obj.matches("(?:hết |tất cả |các )*(?:đèn|bóng đèn)")) { for (Devices.Dev d : all) if (d.get("kind").equals("light")) q.of.add(d); q.all = true; q.only = true; return q.of.isEmpty() ? null : q; }
        q.of.addAll(match(obj, all));
        return q.of.isEmpty() ? null : q;
    }

    /** Đọc trạng thái (đã hỏi lại xong). */
    static String tell(Query q) {
        List<Devices.Dev> on = new ArrayList<>(), off = new ArrayList<>(), no = new ArrayList<>();
        for (Devices.Dev d : q.of) { St x = d.st; if (!d.err.isEmpty() || x == null || x.on == null) no.add(d); else (x.on ? on : off).add(d); }
        if (!q.all) {
            StringBuilder b = new StringBuilder();
            for (Devices.Dev d : q.of) b.append(cap(low(d.title()))).append(no.contains(d) ? " không trả lời, có thể đang mất điện hoặc mất mạng" : " đang " + d.st.text().replaceFirst("bật (\\d+)%", "bật, sáng $1 phần trăm").replaceFirst("bật (\\d+)/(\\d+)", "bật $1 trên $2 nút")).append(". ");
            return b.toString().trim();
        }
        if (q.of.isEmpty()) return "Loa chưa điều khiển được thiết bị nào trong nhà. Bạn mở trang của loa, vào Cài đặt, Thiết bị trong nhà để thêm nhé.";
        String lost = no.isEmpty() ? "" : no.size() + " cái không trả lời: " + titles(no) + ".";
        if (q.only != null) { List<Devices.Dev> l = q.only ? on : off; return (l.isEmpty() ? q.only ? "Không có cái nào đang bật." : "Không có cái nào đang tắt." : "Đang " + (q.only ? "bật " : "tắt ") + l.size() + " cái: " + titles(l) + ".") + (lost.isEmpty() ? "" : " " + lost); }
        return ("Trong nhà có " + q.of.size() + " thiết bị. " + (on.isEmpty() ? "" : "Đang bật: " + titles(on) + ". ") + (off.isEmpty() ? "" : "Đang tắt: " + titles(off) + ". ") + lost).trim();
    }

    /** Câu nói đúng tên thiết bị. */
    static synchronized Ask parseStrict(String text, List<Devices.Dev> all) {
        String n = Commands.digits(Commands.norm(text));
        Matcher m = HEAD.matcher(n);
        if (all.isEmpty() || n.split(" ").length > 18 || !m.find()) return null;
        if (n.matches(".* (?:không|chưa|gì|sao|nào|à|hả)$")) return null;
        String verb = m.group(1), rest = " " + n.substring(m.end()).trim() + " ";
        Ask a = new Ask();
        Matcher g = Pattern.compile(" (?:tất cả|hết|mọi|toàn bộ|hết tất cả|tất cả các|hết các|các)(?: (?:các|cái|mọi))* (đèn|bóng đèn|ổ cắm|công tắc)(?: (?:trong|ở) nhà)?(?= )").matcher(rest);
        if (g.find()) {
            boolean light = g.group(1).contains("đèn");
            for (Devices.Dev d : all) if (d.get("kind").equals(light ? "light" : "plug")) a.to.add(d);
            a.what = (light ? "đèn" : g.group(1));
            rest = rest.substring(0, g.start()) + rest.substring(g.end());
            // "tắt tất cả đèn phòng khách": chưa hiểu nhóm theo phòng, phần dư bên dưới sẽ loại câu này
        } else {
            int best = 0; String cutName = "";
            rest = rest.replaceAll(" (?:ở|trong|của)(?= )", "");            // "đèn ở bếp" = "đèn bếp"
            for (Devices.Dev d : all) for (String name : names(d)) {
                int k = 0; String w = "";
                if (rest.contains(" " + name + " ")) { k = name.length() * 2 + 1; w = name; }
                if (k > best) { best = k; a.to.clear(); cutName = w; }
                if (k == best && k > 0 && w.equals(cutName) && !a.to.contains(d)) a.to.add(d);
            }
            if (a.to.isEmpty()) {                                      // "đèn phòng khách" khi có "Đèn phòng khách 1", "Đèn phòng khách 2"
                String r = rest;
                for (Devices.Dev d : all) for (String name : names(d)) {
                    String[] w = name.split(" ");
                    for (int k = w.length - 1; k >= 2; k--) { String p = join(w, k); if (r.contains(" " + p + " ") && w[k].matches("\\d+|trái|phải|trên|dưới|a|b|c") && k == w.length - 1) { if (cutName.isEmpty()) cutName = p; if (p.equals(cutName) && !a.to.contains(d)) a.to.add(d); } }
                }
            }
            if (a.to.isEmpty()) return null;
            a.what = a.to.size() == 1 ? low(a.to.get(0).title()) : cutName;
            rest = cut(rest, cutName);
        }
        if (a.to.isEmpty()) return null;
        Matcher c = Pattern.compile(" (?:nút|kênh|công tắc|ổ|cổng) (?:số |thứ )?(\\d)(?= )").matcher(rest);
        if (c.find()) { a.cmd.ch = Integer.parseInt(c.group(1)) - 1; if (a.cmd.ch < 0) return null; a.what += " nút " + c.group(1); rest = rest.substring(0, c.start()) + rest.substring(c.end()); }
        Matcher b = Pattern.compile(" (\\d{1,3})(?: ?%| phần trăm)?(?= )").matcher(rest);
        if (b.find()) { int x = Integer.parseInt(b.group(1)); if (x < 1 || x > 100) return null; a.cmd.bright = x; rest = rest.substring(0, b.start()) + rest.substring(b.end()); }
        String[][] w = {{"trắng ấm", "2700"}, {"vàng ấm", "2700"}, {"trắng vàng", "2700"}, {"ấm", "2700"}, {"trắng lạnh", "6500"}, {"trắng tự nhiên", "4000"}, {"trung tính", "4000"}, {"trắng", "5000"}, {"lạnh", "6500"}};
        for (String[] x : w) if (rest.contains(" " + x[0] + " ")) { a.cmd.temp = Integer.parseInt(x[1]); rest = cut(rest, x[0]); break; }
        if (a.cmd.temp < 0 && (a.cmd.rgb = color(rest)) >= 0) rest = cut(rest, hit);
        if (!a.cmd.level()) {
            if (verb.equals("tăng") || rest.matches(".* (?:sáng hơn|sáng lên|sáng thêm) .*")) a.cmd.delta = 25;
            else if (verb.equals("giảm") || rest.matches(".* (?:tối hơn|tối đi|tối xuống|tối bớt|dịu xuống|dịu đi|bớt sáng) .*")) a.cmd.delta = -25;
            if (a.cmd.delta != 0) rest = rest.replaceFirst(" (?:sáng hơn|tối hơn|tối đi|tối xuống|tối bớt|tối|dịu xuống|dịu đi) ", " ");
        }
        for (String o = ""; !o.equals(rest); ) { o = rest; rest = rest.replaceFirst(FILL + "(?= )", ""); }
        if (!rest.trim().isEmpty()) return null;                       // còn chữ chưa hiểu ("lúc 7 giờ", "sau 10 phút"): đừng làm bừa
        if (verb.equals("tắt")) { if (a.cmd.level()) return null; a.cmd.on = false; }
        else if (verb.equals("bật") || verb.equals("mở")) a.cmd.on = true;
        else if (!a.cmd.level() && a.cmd.delta == 0) return null;
        return a;
    }
    private static String join(String[] w, int n) { StringBuilder b = new StringBuilder(); for (int i = 0; i < n; i++) b.append(i > 0 ? " " : "").append(w[i]); return b.toString(); }
    private static String low(String s) { return s.isEmpty() ? s : s.substring(0, 1).toLowerCase(new Locale("vi")) + s.substring(1); }

    /** Các cách gọi một thiết bị. Tên một chữ quá chung ("đèn", "quạt" khi là đèn của loa) thì bỏ. */
    static List<String> names(Devices.Dev d) {
        List<String> l = new ArrayList<>();
        String t = d.label.isEmpty() ? d.get("name") : d.label;
        t = Commands.digits(Commands.norm(t));
        if (t.isEmpty() || t.equals("đèn") || t.equals("loa") || t.equals("màu") || t.length() < 2) return l;
        l.add(t);
        // đặt tên "Phòng khách" cho đèn: gọi "đèn phòng khách" cũng được
        if (d.get("kind").equals("light") && !t.contains("đèn")) l.add("đèn " + t);
        if (d.get("kind").equals("plug") && !t.contains("ổ cắm") && !t.contains("công tắc")) { l.add("ổ cắm " + t); l.add("công tắc " + t); }
        return l;
    }

    /** Câu trả lời sau khi làm xong. */
    static String reply(Ask a, int ok, String problem) {
        if (ok == 0) return cap(a.what) + ": " + problem + ".";
        Cmd c = a.cmd;
        String who = a.to.size() > 1 ? ok + " " + (a.to.get(0).get("kind").equals("light") ? "đèn" : "thiết bị") : a.what, r;
        if (c.rgb >= 0 || c.temp > 0) r = "Đã đổi màu " + who + (c.bright > 0 ? ", sáng " + c.bright + " phần trăm" : "");
        else if (c.bright > 0) r = cap(who) + " sáng " + c.bright + " phần trăm";
        else r = (Boolean.FALSE.equals(c.on) ? "Mình đã tắt " : "Mình đã bật ") + who + " rồi nhé";
        return r + (ok < a.to.size() ? ", còn " + (a.to.size() - ok) + " cái không trả lời." : ".");
    }
    static String cap(String s) { return s.isEmpty() ? s : s.substring(0, 1).toUpperCase(new Locale("vi")) + s.substring(1); }

    /** Lỗi mạng nói cho dễ hiểu. */
    static String say(Throwable e) {
        if (e instanceof Tuya.BadKey) return e.getMessage();
        if (e instanceof java.net.SocketTimeoutException || e instanceof java.net.ConnectException || e instanceof java.net.NoRouteToHostException || e instanceof java.io.EOFException || e instanceof java.net.SocketException) return "không trả lời, có thể đang mất điện hoặc mất mạng";
        String m = e.getMessage();
        return m == null || m.isEmpty() ? "bị lỗi" : m;
    }
}
