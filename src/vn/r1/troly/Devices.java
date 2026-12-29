package vn.r1.troly;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.MulticastSocket;
import java.net.NetworkInterface;
import java.net.URL;
import java.nio.charset.Charset;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Dò thiết bị thông minh đang chung WiFi với loa, không qua Home Assistant hay đám mây: hỏi cả mạng bằng các giao thức chuẩn
 * (mDNS, SSDP, ONVIF) và câu chào riêng của từng hãng (Yeelight, WiZ, TP-Link, LIFX, Tuya, Xiaomi, Broadlink, Magic Home), rồi đoán thêm
 * theo địa chỉ MAC. Bật tắt, chỉnh sáng, đổi màu qua Control / Tuya. Kết quả lưu ở devices.json, khóa Tuya ở tuya-keys.json.
 */
final class Devices {
    private static final Charset U8 = Charset.forName("UTF-8"), L1 = Charset.forName("ISO-8859-1");
    /** Loại được coi là thiết bị thông minh; còn lại (điện thoại, máy tính, cục phát WiFi) xếp riêng. */
    static final List<String> SMART = Arrays.asList("light", "plug", "camera", "tv", "speaker", "climate", "clean", "appliance", "remote", "sensor", "hub", "printer", "smart");

    static final class Dev {
        String ip = "", mac = "", id = "", label = "";                  // label = tên người dùng đặt
        final Map<String, String> v = new HashMap<>();                 // name, kind, brand, model, state, local
        private final Map<String, Integer> rank = new HashMap<>();
        final java.util.TreeSet<String> via = new java.util.TreeSet<>();
        long seen;
        volatile Control.St st;                                        // trạng thái lần hỏi gần nhất
        volatile String err = "";

        /** Nhiều nguồn cùng nói về một thiết bị: nguồn đáng tin hơn (rank lớn) thắng. */
        Dev set(String k, String x, int r) {
            if (x == null) return this;
            x = x.replaceAll("[\\p{Cntrl}<>]", " ").trim();
            if (x.isEmpty() || x.equals("null")) return this;
            if (x.length() > 80) x = x.substring(0, 80);
            Integer o = rank.get(k);
            if (o != null && o > r) return this;
            v.put(k, x); rank.put(k, r);
            return this;
        }
        String get(String k) { String x = v.get(k); return x == null ? "" : x; }
        String key() { return !mac.isEmpty() ? mac : !id.isEmpty() ? id : ip; }
        boolean smart() { return SMART.contains(get("kind")); }
        String title() {
            if (!label.isEmpty()) return label;
            if (!get("name").isEmpty()) return get("name");
            String b = get("brand"), m = get("model");
            String k = NAME.get(get("kind"));
            if (get("kind").equals("smart") && b.equals("Tuya")) return "Thiết bị Tuya / Smart Life";
            return ((k == null ? "Thiết bị" : k) + (b.isEmpty() ? m.isEmpty() ? " " + ip : " " + m : " " + b)).trim();
        }
        JSONObject json(boolean on) throws Exception {
            JSONObject o = new JSONObject().put("key", key()).put("ip", ip).put("mac", mac).put("title", title()).put("label", label).put("on", on).put("smart", smart()).put("seen", seen).put("via", new JSONArray(via));
            for (String k : new String[]{"name", "kind", "brand", "model", "state", "local", "ver", "cat"}) o.put(k, get(k));
            return o;
        }
    }
    private static final Map<String, String> NAME = new HashMap<>();
    static {
        String[] n = {"light", "Đèn", "plug", "Ổ cắm / công tắc", "camera", "Camera", "tv", "TV", "speaker", "Loa", "climate", "Điều hòa / quạt", "clean", "Robot hút bụi", "appliance", "Thiết bị gia dụng", "remote", "Điều khiển hồng ngoại",
                "sensor", "Cảm biến", "hub", "Bộ trung tâm", "printer", "Máy in", "smart", "Thiết bị thông minh", "router", "Cục phát WiFi", "phone", "Điện thoại / máy tính bảng", "pc", "Máy tính", "other", "Thiết bị"};
        for (int i = 0; i < n.length; i += 2) NAME.put(n[i], n[i + 1]);
    }

    // ------------------------------------------------------------------ một lượt dò

    /** Gom câu trả lời theo địa chỉ IP. Các hàm đọc gói không đụng mạng nên kiểm thử được. */
    static final class Round {
        final Map<String, Dev> byIp = new LinkedHashMap<>();
        final Map<String, String> pages = new LinkedHashMap<>();       // địa chỉ mô tả UPnP cần đọc → IP
        synchronized Dev dev(String ip) { Dev d = byIp.get(ip); if (d == null) { d = new Dev(); d.ip = ip; byIp.put(ip, d); } d.seen = System.currentTimeMillis(); return d; }

        /** Một gói UDP trả lời câu hỏi của loa. */
        synchronized void packet(byte[] b, String ip, int port) {
            try {
                if (b.length < 8) return;
                String s = new String(b, 0, Math.min(b.length, 4000), U8);
                if (port == 5353) mdns(b, ip);
                else if (s.startsWith("HTTP/1.1 200") || s.startsWith("NOTIFY ")) ssdp(s, ip);
                else if (s.contains("ProbeMatch")) onvif(s, ip);
                else if (port == 38899) wiz(s, ip);
                else if (port == 9999) kasa(new JSONObject(xor(b, false)), ip);
                else if ((port == 20002 || port == 20004) && b.length > 16) tapo(new JSONObject(new String(b, 16, b.length - 16, U8)), ip);
                else if (port == 56700) lifx(b, ip);
                else if (port == 54321 && b.length == 32 && b[0] == 0x21 && b[1] == 0x31) { Dev d = dev(ip); d.via.add("Xiaomi"); d.set("brand", "Xiaomi", 3).set("kind", "smart", 2).set("local", "key", 3); if (d.id.isEmpty()) d.id = "miio" + (num(b, 8) & 0xffffffffL); }
                else if (port == 48899) { String[] f = s.trim().split(","); if (f.length >= 3 && f[0].matches("[\\d.]+")) { Dev d = dev(ip); d.via.add("Magic Home"); mac(d, f[1]); d.set("brand", "Magic Home", 5).set("kind", "light", 5).set("model", f[2], 4).set("local", "open", 5); } }
                else if (port == 80 && b.length >= 0x40) broadlink(b, ip);
            } catch (Exception ignored) { }                            // gói lạ: bỏ qua
        }

        private void ssdp(String s, String ip) {
            Map<String, String> h = new HashMap<>();
            for (String l : s.split("\r?\n")) { int c = l.indexOf(':'); if (c > 0) h.put(l.substring(0, c).trim().toLowerCase(Locale.US), l.substring(c + 1).trim()); }
            String loc = h.get("location");
            if (loc != null && loc.startsWith("yeelight://")) {
                Dev d = dev(ip); d.via.add("Yeelight"); d.id = "yee" + h.get("id");
                String m = String.valueOf(h.get("model"));
                d.set("brand", "Yeelight", 6).set("kind", "light", 6).set("model", m, 5).set("name", h.get("name"), 5).set("local", "open", 6).set("state", "on".equals(h.get("power")) ? "bật" + (h.get("bright") == null ? "" : " " + h.get("bright") + "%") : "tắt", 5);
                return;
            }
            Dev d = dev(ip); d.via.add("UPnP");
            if (loc != null && loc.matches("https?://" + Pattern.quote(ip) + "(:\\d+)?/.*") && pages.size() < 60) pages.put(loc, ip);
            String all = s.toLowerCase(Locale.US);
            if (all.contains("hue-bridgeid")) d.set("brand", "Philips Hue", 6).set("kind", "hub", 6).set("local", "key", 6);
            if (all.contains("internetgatewaydevice")) d.set("kind", "router", 7);
            else if (all.contains("roku:ecp")) d.set("brand", "Roku", 6).set("kind", "tv", 6);
            else if (all.contains("mediarenderer") || all.contains("dial-multiscreen")) d.set("kind", all.contains("dial-") ? "tv" : "speaker", 2);
        }

        /** Trang mô tả thiết bị UPnP. */
        synchronized void upnp(String xml, String ip) {
            Dev d = dev(ip);
            String maker = tag(xml, "manufacturer"), model = tag(xml, "modelName"), name = tag(xml, "friendlyName"), type = xml.toLowerCase(Locale.US);
            d.set("name", name.replaceFirst("^" + Pattern.quote(ip) + "[ -:]*", ""), 3).set("model", model, 3).set("brand", brand(maker), 3);
            String all = (maker + " " + model + " " + name).toLowerCase(Locale.US);
            if (type.contains("internetgatewaydevice")) d.set("kind", "router", 7);
            else if (all.contains("hue bridge")) d.set("kind", "hub", 6);
            else if (all.contains("sonos")) d.set("kind", "speaker", 6);
            else if (type.contains("mediarenderer") || type.contains("dial")) d.set("kind", all.matches(".*(\\btv\\b|bravia|webos|tizen|smarttv|android tv|chromecast|roku|samsung|lg electronics|tcl|hisense).*") ? "tv" : "speaker", 4);
            else if (type.contains("mediaserver")) d.set("kind", "pc", 2);
            else if (type.contains("digitalsecuritycamera") || all.contains("camera")) d.set("kind", "camera", 4);
            else if (type.contains(":printer:")) d.set("kind", "printer", 4);
            else if (type.contains("belkin") || all.contains("wemo")) d.set("kind", "plug", 4).set("local", "open", 4);
        }

        private void onvif(String s, String ip) throws Exception {
            Dev d = dev(ip); d.via.add("ONVIF");
            d.set("kind", "camera", 6).set("local", "key", 4);
            Matcher m = Pattern.compile("onvif://www\\.onvif\\.org/(name|hardware)/([^\\s<]+)").matcher(s);
            while (m.find()) { String x = java.net.URLDecoder.decode(m.group(2), "UTF-8"); if (m.group(1).equals("name")) d.set("name", x, 3).set("brand", brand(x.split(" ")[0]), 1); else d.set("model", x, 4); }
        }

        private void wiz(String s, String ip) throws Exception {
            JSONObject r = new JSONObject(s).optJSONObject("result");
            if (r == null) return;
            Dev d = dev(ip); d.via.add("WiZ");
            mac(d, r.optString("mac"));
            String m = r.optString("moduleName");
            d.set("brand", "WiZ", 6).set("kind", "light", 4).set("local", "open", 6);
            if (!m.isEmpty()) d.set("model", m, 5).set("kind", m.contains("SOCKET") ? "plug" : m.contains("FAN") ? "climate" : "light", 5);
            if (r.has("state")) d.set("state", r.optBoolean("state") ? "bật" + (r.has("dimming") ? " " + r.optInt("dimming") + "%" : "") : "tắt", 5);
        }

        private void kasa(JSONObject o, String ip) throws Exception {
            JSONObject i = o.getJSONObject("system").getJSONObject("get_sysinfo");
            Dev d = dev(ip); d.via.add("TP-Link Kasa");
            mac(d, i.optString("mac", i.optString("mic_mac")));
            String t = i.optString("type", i.optString("mic_type"));
            boolean bulb = t.contains("BULB"), cam = t.contains("CAMERA") || i.toString().contains("camera");
            d.set("brand", "TP-Link", 6).set("model", i.optString("model"), 6).set("name", i.optString("alias"), 6).set("kind", bulb ? "light" : cam ? "camera" : "plug", 6).set("local", cam ? "key" : "open", 5);
            JSONObject ls = i.optJSONObject("light_state");
            if (i.has("relay_state") || ls != null) d.set("state", (ls != null ? ls.optInt("on_off") : i.optInt("relay_state")) == 1 ? "bật" : "tắt", 5);
        }

        private void tapo(JSONObject o, String ip) throws Exception {
            JSONObject r = o.getJSONObject("result");
            Dev d = dev(ip); d.via.add("TP-Link");
            mac(d, r.optString("mac"));
            String t = r.optString("device_type").toUpperCase(Locale.US);
            d.set("brand", t.contains("TAPO") ? "TP-Link Tapo" : "TP-Link", 7).set("model", r.optString("device_model"), 7).set("local", "key", 7)
                    .set("kind", t.contains("BULB") ? "light" : t.contains("CAMERA") || t.contains("DOORBELL") ? "camera" : t.contains("HUB") ? "hub" : t.contains("ROBOVAC") ? "clean" : t.contains("SENSOR") ? "sensor" : t.contains("PLUG") || t.contains("SWITCH") ? "plug" : "smart", 7);
        }

        private void lifx(byte[] b, String ip) {
            if (b.length < 88 || (b[32] & 255 | (b[33] & 255) << 8) != 107) return;
            Dev d = dev(ip); d.via.add("LIFX");
            mac(d, hex(b, 8, 6));
            int bri = b[40] & 255 | (b[41] & 255) << 8, end = 48;
            while (end < 80 && b[end] != 0) end++;
            d.set("brand", "LIFX", 6).set("kind", "light", 6).set("local", "open", 6).set("name", new String(b, 48, end - 48, U8), 6).set("state", (b[46] | b[47]) != 0 ? "bật " + Math.round(bri * 100f / 65535) + "%" : "tắt", 5);
        }

        private void broadlink(byte[] b, String ip) {
            int type = b[0x34] & 255 | (b[0x35] & 255) << 8;
            Dev d = dev(ip); d.via.add("Broadlink");
            byte[] m = new byte[6];
            for (int i = 0; i < 6; i++) m[i] = b[0x3f - i];
            mac(d, hex(m, 0, 6));
            int end = 0x40;
            while (end < b.length && b[end] != 0) end++;
            d.set("brand", "Broadlink", 6).set("kind", "remote", 3).set("local", "key", 5).set("name", new String(b, 0x40, end - 0x40, U8), 5);
            for (String l : lines("broadlink.txt")) { String[] f = l.split(":", 3); if (f.length == 3 && Integer.parseInt(f[0], 16) == type) { d.set("kind", f[1], 6).set("model", f[2], 6); break; } }
        }

        /** Thiết bị Tuya / Smart Life tự rao tên mỗi vài giây ở cổng 6666, 6667 và 7000. */
        synchronized void tuya(byte[] b, String ip) {
            try {
                String s = tuyaText(b);
                if (s == null) return;
                JSONObject o = new JSONObject(s);
                if (o.optString("gwId").isEmpty()) return;             // câu hỏi của điện thoại, không phải thiết bị
                Dev d = dev(o.optString("ip").matches("\\d+(\\.\\d+){3}") ? o.optString("ip") : ip); d.via.add("Tuya");
                d.id = "tuya" + o.optString("gwId");
                d.set("brand", "Tuya", 4).set("kind", "smart", 3).set("local", "key", 5);
                if (!o.optString("version").isEmpty()) d.set("model", "Tuya " + o.optString("version"), 1).set("ver", o.optString("version"), 5);
            } catch (Exception ignored) { }
        }

        // ---------------------------------------------------------------- mDNS

        private final Map<String, String> host = new HashMap<>(), at = new HashMap<>();                          // tên dịch vụ → máy, máy → IP
        private final Map<String, Map<String, String>> txt = new LinkedHashMap<>();
        private final Map<String, String> from = new HashMap<>();

        private void mdns(byte[] b, String ip) {
            if ((b[2] & 0x80) == 0) return;
            for (Mdns.Rec r : Mdns.records(b)) {
                String n = r.name;
                if (r.type == 1 && r.data.length == 4) at.put(n.toLowerCase(Locale.US), (r.data[0] & 255) + "." + (r.data[1] & 255) + "." + (r.data[2] & 255) + "." + (r.data[3] & 255));
                else if (r.type == 33) host.put(n, r.target.toLowerCase(Locale.US));
                else if (r.type == 12 && !n.startsWith("_services.") && !n.endsWith(".arpa")) { from.put(r.target, ip); if (!txt.containsKey(r.target)) txt.put(r.target, new HashMap<String, String>()); }
                else if (r.type == 16) {
                    from.put(n, ip);
                    Map<String, String> t = txt.get(n);
                    if (t == null) txt.put(n, t = new HashMap<>());
                    for (int i = 0; i < r.data.length; ) { int l = r.data[i++] & 255; if (l == 0 || i + l > r.data.length) break; String kv = new String(r.data, i, l, U8); int e = kv.indexOf('='); if (e > 0) t.put(kv.substring(0, e).toLowerCase(Locale.US), kv.substring(e + 1)); i += l; }
                }
            }
        }

        /** Sau khi nghe xong: ghép PTR / SRV / TXT / A thành thiết bị. */
        synchronized void finishMdns() {
            for (Map.Entry<String, Map<String, String>> e : txt.entrySet()) {
                Matcher m = Pattern.compile("^(?:(.*)\\.)?_([a-z0-9-]+)\\._(?:tcp|udp)\\.local\\.?$", Pattern.CASE_INSENSITIVE | Pattern.DOTALL).matcher(e.getKey());
                if (!m.matches() || m.group(1) == null) continue;
                String h = host.get(e.getKey()), ip = h == null ? null : at.get(h);
                if (ip == null) ip = from.get(e.getKey());
                if (ip != null) service(m.group(1), m.group(2).toLowerCase(Locale.US), e.getValue(), ip);
            }
        }

        void service(String name, String type, Map<String, String> t, String ip) {
            String md = String.valueOf(t.get("md")), low = (name + " " + md + " " + t.get("model")).toLowerCase(Locale.US);
            Dev d = dev(ip);
            switch (type) {
                case "googlecast": d.via.add("Google Cast"); d.set("name", t.get("fn"), 6).set("model", t.get("md"), 5).set("brand", "Google", 1).set("kind", low.matches(".*(tv|chromecast(?! audio)|shield|bravia|display|hub).*") ? "tv" : "speaker", 5); break;
                case "hap": {
                    d.via.add("HomeKit");
                    int c = 0; try { c = Integer.parseInt(String.valueOf(t.get("ci"))); } catch (NumberFormatException ignored) { }
                    String k = c == 2 ? "hub" : c == 5 ? "light" : c == 7 || c == 8 || c == 15 ? "plug" : c == 17 || c == 18 ? "camera" : c == 3 || c == 9 || c >= 19 && c <= 23 ? "climate" : c == 10 || c == 11 ? "sensor" : c == 26 || c == 25 ? "speaker" : c == 31 || c == 24 ? "tv" : c == 4 || c == 6 || c == 12 || c == 13 || c == 14 || c >= 28 && c <= 30 ? "appliance" : "smart";
                    d.set("name", name, 4).set("model", t.get("md"), 2).set("kind", k, 5).set("local", "key", 2); break;
                }
                case "shelly": d.via.add("Shelly"); d.set("brand", "Shelly", 6).set("name", name, 3).set("model", t.get("app"), 4).set("local", "open", 6).set("kind", low.matches(".*(bulb|rgbw|duo|vintage|dimmer).*") || String.valueOf(t.get("app")).toLowerCase(Locale.US).matches(".*(bulb|rgbw|dimmer).*") ? "light" : low.matches(".*(ht|motion|flood|smoke|dw).*") ? "sensor" : "plug", 5); break;
                case "http": if (low.matches("^shelly.*")) { d.via.add("Shelly"); d.set("brand", "Shelly", 6).set("name", name, 3).set("local", "open", 6).set("kind", low.matches(".*(bulb|rgbw|duo|vintage|dimmer).*") ? "light" : low.matches("^shelly(ht|motion|flood|smoke|dw|gas).*") ? "sensor" : "plug", 4); } break;       // Shelly đời 1 chỉ rao "http"
                case "wled": d.via.add("WLED"); d.set("brand", "WLED", 6).set("name", name, 5).set("kind", "light", 6).set("local", "open", 6); break;
                case "esphomelib": d.via.add("ESPHome"); d.set("brand", "ESPHome", 6).set("name", t.get("friendly_name") != null ? t.get("friendly_name") : name, 5).set("model", t.get("board"), 2).set("kind", "smart", 3).set("local", "key", 5); mac(d, t.get("mac")); break;
                case "ewelink": d.via.add("eWeLink"); d.set("brand", "Sonoff", 6).set("name", name, 2).set("kind", String.valueOf(t.get("type")).contains("light") ? "light" : "plug", 5).set("local", "key", 5); break;
                case "miio": {
                    d.via.add("Xiaomi");
                    String mm = name.replaceAll("_mi(io|ap|bt)[0-9A-F]*$", "").replace('-', '.');
                    d.set("brand", mm.startsWith("yeelink") ? "Yeelight" : "Xiaomi", 5).set("model", mm, 5).set("kind", xiaomi(mm), 5).set("local", "key", 4); break;
                }
                case "hue": d.via.add("Philips Hue"); d.set("brand", "Philips Hue", 6).set("name", name, 4).set("kind", "hub", 6).set("local", "key", 6); break;
                case "airplay": {
                    d.via.add("AirPlay");
                    String mo = String.valueOf(t.get("model"));
                    d.set("name", name, 5).set("model", t.get("model"), 3).set("kind", mo.startsWith("AppleTV") ? "tv" : mo.startsWith("AudioAccessory") ? "speaker" : mo.matches("(Mac|iMac|MacBook).*") ? "pc" : t.get("manufacturer") != null ? "tv" : "speaker", 4).set("brand", t.get("manufacturer") != null ? brand(t.get("manufacturer")) : mo.matches("(AppleTV|AudioAcc|Mac|iMac).*") ? "Apple" : null, 4);
                    break;
                }
                case "raop": d.via.add("AirPlay"); d.set("name", name.replaceFirst("^[0-9A-Fa-f]{12}@", ""), 3).set("kind", "speaker", 2); break;
                case "sonos": d.via.add("Sonos"); d.set("brand", "Sonos", 6).set("kind", "speaker", 6); break;
                case "spotify-connect": d.via.add("Spotify Connect"); d.set("kind", "speaker", 1); break;
                case "androidtvremote2": case "androidtvremote": case "amzn-wplay": d.via.add("Android TV"); d.set("name", name, 4).set("kind", "tv", 6); break;
                case "nanoleafapi": d.via.add("Nanoleaf"); d.set("brand", "Nanoleaf", 6).set("name", name, 4).set("kind", "light", 6).set("local", "key", 6); break;
                case "elg": d.via.add("Elgato"); d.set("brand", "Elgato", 6).set("name", name, 4).set("kind", "light", 6).set("local", "open", 6); break;
                case "matter": d.via.add("Matter"); d.set("kind", "smart", 1).set("local", "key", 1); break;
                case "matterc": d.via.add("Matter"); d.set("name", t.get("dn"), 3).set("kind", "smart", 1).set("local", "key", 1); break;
                case "home-assistant": d.via.add("Home Assistant"); d.set("brand", "Home Assistant", 6).set("name", t.get("location_name") != null ? t.get("location_name") : name, 6).set("kind", "hub", 8); break;
                case "ipp": case "ipps": case "printer": case "pdl-datastream": d.via.add("Máy in"); d.set("name", t.get("ty") != null ? t.get("ty") : name, 4).set("kind", "printer", 6); break;
                case "axis-video": case "rtsp": d.via.add("Camera"); d.set("name", name, 3).set("kind", "camera", 4); break;
                case "companion-link": case "apple-mobdev2": case "rdlink": d.set("brand", "Apple", 2).set("name", name.contains("@") || name.matches("[0-9a-f:._-]{12,}") ? null : name, 1).set("kind", "phone", 1); break;
                case "workstation": case "smb": case "ssh": case "nvstream": d.set("name", name.replaceFirst(" \\[.*", ""), 1).set("kind", "pc", 1); break;
                default: break;
            }
        }
    }

    static String xiaomi(String m) {
        m = m.toLowerCase(Locale.US);
        return m.matches(".*(light|lamp|bulb|bslamp|ceiling).*") ? "light" : m.matches(".*(plug|switch|powerstrip).*") ? "plug" : m.matches(".*(vacuum|rockrobo|roborock|dreame|mop).*") ? "clean" : m.matches(".*(camera|cateye|doorbell).*") ? "camera"
                : m.matches(".*(airp|airfresh|humidifier|derh|fan|aircondition|airc|heater).*") ? "climate" : m.matches(".*(gateway|sensor|gw).*") ? "hub" : m.matches(".*\\btv\\b.*") ? "tv" : m.matches(".*(wifispeaker|speaker).*") ? "speaker" : m.matches(".*(cooker|kettle|washer|fridge|feeder|curtain|waterheater|dishwasher|juicer).*") ? "appliance" : "smart";
    }

    static String brand(String s) {
        if (s == null) return null;
        s = s.replaceAll("(?i),? (inc|co|ltd|llc|corporation|corp|electronics|technologies|technology|group)\\b\\.?|, ?(inc|ltd)\\.?", "").replaceAll("[., ]+$", "").trim();
        return s.length() > 30 ? s.substring(0, 30) : s;
    }

    static void mac(Dev d, String m) {
        if (m == null) return;
        m = m.replaceAll("[^0-9A-Fa-f]", "").toUpperCase(Locale.US);
        if (m.length() == 12 && !m.equals("000000000000")) d.mac = m.replaceAll("(..)(?!$)", "$1:");
    }

    // ------------------------------------------------------------------ gói tin của từng hãng

    static int num(byte[] b, int i) { return Raop.num(b, i); }
    static String hex(byte[] b, int i, int n) { StringBuilder s = new StringBuilder(); for (int k = 0; k < n; k++) s.append(String.format(Locale.US, "%02X", b[i + k] & 255)); return s.toString(); }
    static byte[] unhex(String s) { return KeyHelper.unhex(s); }

    /** Mã XOR nối tiếp của TP-Link Kasa. */
    static String xor(byte[] b, boolean enc) { return new String(xorBytes(b, enc), U8); }
    static byte[] xorBytes(byte[] b, boolean enc) { byte[] o = new byte[b.length]; int k = 171; for (int i = 0; i < b.length; i++) { o[i] = (byte) (b[i] ^ k); k = (enc ? o[i] : b[i]) & 255; } return o; }

    /** Hỏi trạng thái đèn LIFX (LightGet = 101), gửi cho mọi đèn. */
    static byte[] lifxAsk() { byte[] b = new byte[36]; b[0] = 36; b[3] = 0x34; b[4] = 0x58; b[22] = 1; b[32] = 101; return b; }

    static byte[] broadlinkAsk(byte[] ip, int port, java.util.Calendar c) {
        byte[] b = new byte[0x30];
        int tz = c.getTimeZone().getOffset(c.getTimeInMillis()) / 3600000, y = c.get(java.util.Calendar.YEAR);
        b[8] = (byte) tz; b[9] = b[10] = b[11] = (byte) (tz < 0 ? 255 : 0);
        b[12] = (byte) y; b[13] = (byte) (y >> 8); b[14] = (byte) c.get(java.util.Calendar.MINUTE); b[15] = (byte) c.get(java.util.Calendar.HOUR_OF_DAY);
        b[16] = (byte) (y % 100); b[17] = (byte) ((c.get(java.util.Calendar.DAY_OF_WEEK) + 5) % 7 + 1); b[18] = (byte) c.get(java.util.Calendar.DAY_OF_MONTH); b[19] = (byte) (c.get(java.util.Calendar.MONTH) + 1);
        for (int i = 0; i < 4; i++) b[0x18 + i] = ip[3 - i];
        b[0x1c] = (byte) port; b[0x1d] = (byte) (port >> 8); b[0x26] = 6;
        int sum = 0xbeaf;
        for (byte x : b) sum += x & 255;
        b[0x20] = (byte) sum; b[0x21] = (byte) (sum >> 8);
        return b;
    }

    /** Khóa mà mọi thiết bị Tuya dùng chung để rao tên trong mạng (không phải khóa điều khiển). */
    private static byte[] tuyaKey() throws Exception { return MessageDigest.getInstance("MD5").digest("yGAdlopoPVldABfn".getBytes(L1)); }

    static String tuyaText(byte[] b) throws Exception {
        if (b.length < 28) return null;
        byte[] p;
        if (num(b, 0) == 0x000055aa) {
            int len = num(b, 12), end = Math.min(b.length, 16 + len) - 8;
            int i = 16;
            if (b[i] == 0 && b[i + 1] == 0 && b[i + 2] == 0) i += 4;    // mã trả về
            p = Arrays.copyOfRange(b, i, end);
            if (p.length > 0 && p[0] == '{') return new String(p, U8);
        } else if (num(b, 0) == 0x00006699) {
            int len = num(b, 14), end = Math.min(b.length - 4, 18 + len);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(tuyaKey(), "AES"), new GCMParameterSpec(128, b, 18, 12));
            c.updateAAD(b, 4, 14);
            p = c.doFinal(b, 30, end - 30);
            int i = 0;
            while (i < p.length && p[i] != '{') i++;
            return new String(p, i, p.length - i, U8).replaceAll("\\x00+$", "");
        } else p = b;
        Cipher c = Cipher.getInstance("AES/ECB/PKCS5Padding");
        c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(tuyaKey(), "AES"));
        return new String(c.doFinal(p), U8);
    }

    /** Hỏi thiết bị Tuya đời 3.5 (loại chỉ trả lời khi được hỏi). */
    static byte[] tuyaAsk(String ip, byte[] iv) throws Exception {
        byte[] p = ("{\"from\": \"app\", \"ip\": \"" + ip + "\"}").getBytes(U8);
        java.nio.ByteBuffer h = java.nio.ByteBuffer.allocate(18).putInt(0x6699).putShort((short) 0).putInt(0).putInt(0x25).putInt(p.length + 28);
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(tuyaKey(), "AES"), new GCMParameterSpec(128, iv));
        c.updateAAD(h.array(), 4, 14);
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write(h.array()); o.write(iv); o.write(c.doFinal(p)); o.write(new byte[]{0, 0, (byte) 0x99, 0x66});
        return o.toByteArray();
    }

    static final String[] TYPES = {"_googlecast._tcp", "_hap._tcp", "_shelly._tcp", "_wled._tcp", "_esphomelib._tcp", "_ewelink._tcp", "_miio._udp", "_hue._tcp", "_airplay._tcp", "_raop._tcp", "_sonos._tcp", "_spotify-connect._tcp", "_androidtvremote2._tcp",
            "_amzn-wplay._tcp", "_nanoleafapi._tcp", "_elg._tcp", "_matter._tcp", "_matterc._udp", "_home-assistant._tcp", "_ipp._tcp", "_pdl-datastream._tcp", "_axis-video._tcp", "_rtsp._tcp", "_companion-link._tcp", "_workstation._tcp", "_smb._tcp", "_http._tcp"};

    // ------------------------------------------------------------------ dò thật

    private final File file;
    private final Map<String, Dev> known = new LinkedHashMap<>();
    private volatile boolean scanning = false;
    private long lastScan = 0;                                           // lúc bắt đầu lượt dò gần nhất đã xong
    private volatile String problem = "";
    private volatile Round live;

    Devices(File file) { this.file = file; loadKeys(); load(); }

    /** Bắt đầu dò ở luồng riêng; đang dò rồi thì thôi. */
    synchronized void scan() {
        if (scanning) return;
        scanning = true;
        new Thread(new Runnable() { @Override public void run() {
            long t0 = System.currentTimeMillis();
            try {
                if (!Net.online()) throw new Exception("loa chưa có mạng");
                Round r = new Round();
                live = r;
                search(r);
                done(r, t0);
                refresh();
                problem = "";
                L.i("Dò thiết bị: thấy " + r.byIp.size() + " máy trong mạng");
            } catch (Throwable e) { problem = String.valueOf(e.getMessage()); L.i("Dò thiết bị: " + e); }
            finally { live = null; scanning = false; }
        } }, "devices").start();
    }

    static volatile int listenMs = 9000;

    private void search(final Round r) throws Exception {
        NetworkInterface ni = Net.iface();
        final String me = Net.ip();
        InetAddress mine = InetAddress.getByName(me), bc = null;
        int bits = 24;
        for (java.net.InterfaceAddress a : ni.getInterfaceAddresses()) if (mine.equals(a.getAddress())) { bc = a.getBroadcast(); bits = a.getNetworkPrefixLength(); }
        if (bc == null) bc = InetAddress.getByName("255.255.255.255");
        final MulticastSocket s = new MulticastSocket(new InetSocketAddress(mine, 0));
        final List<DatagramSocket> all = new ArrayList<>();
        all.add(s);
        try {
            s.setNetworkInterface(ni); s.setTimeToLive(4); s.setBroadcast(true); s.setReceiveBufferSize(1 << 18);
            hear(s, r, me, false);
            for (int p : new int[]{6666, 6667, 7000}) try { DatagramSocket t = new DatagramSocket(null); t.setReuseAddress(true); t.setBroadcast(true); t.bind(new InetSocketAddress(p)); all.add(t); hear(t, r, me, true); } catch (Exception e) { L.i("Dò thiết bị: cổng " + p + " đang bận"); }
            byte[] kasa = xorBytes("{\"system\":{\"get_sysinfo\":{}}}".getBytes(U8), true), iv = new byte[12];
            new java.security.SecureRandom().nextBytes(iv);
            byte[] tuya = null; try { tuya = tuyaAsk(me, iv); } catch (Exception ignored) { }
            String probe = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><e:Envelope xmlns:e=\"http://www.w3.org/2003/05/soap-envelope\" xmlns:w=\"http://schemas.xmlsoap.org/ws/2004/08/addressing\" xmlns:d=\"http://schemas.xmlsoap.org/ws/2005/04/discovery\" xmlns:dn=\"http://www.onvif.org/ver10/network/wsdl\"><e:Header><w:MessageID>uuid:" + java.util.UUID.randomUUID()
                    + "</w:MessageID><w:To>urn:schemas-xmlsoap-org:ws:2005:04:discovery</w:To><w:Action>http://schemas.xmlsoap.org/ws/2005/04/discovery/Probe</w:Action></e:Header><e:Body><d:Probe><d:Types>dn:NetworkVideoTransmitter</d:Types></d:Probe></e:Body></e:Envelope>";
            long t0 = System.currentTimeMillis();
            for (int round = 0; round < 3; round++) {
                for (String st : new String[]{"ssdp:all", "upnp:rootdevice", "urn:dial-multiscreen-org:service:dial:1", "roku:ecp"}) send(s, ("M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\nST: " + st + "\r\n\r\n").getBytes(L1), "239.255.255.250", 1900);
                send(s, "M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1982\r\nMAN: \"ssdp:discover\"\r\nST: wifi_bulb\r\n".getBytes(L1), "239.255.255.250", 1982);
                send(s, probe.getBytes(U8), "239.255.255.250", 3702);
                for (int i = 0; i < TYPES.length; i += 5) send(s, ask(Arrays.copyOfRange(TYPES, i, Math.min(TYPES.length, i + 5))), Mdns.GROUP, Mdns.PORT);
                String b = bc.getHostAddress();
                send(s, "{\"method\":\"getPilot\",\"params\":{}}".getBytes(L1), b, 38899);
                send(s, "{\"method\":\"getSystemConfig\",\"params\":{}}".getBytes(L1), b, 38899);
                send(s, kasa, b, 9999);
                send(s, unhex("020000010000000000000000463cb5d3"), b, 20002);
                send(s, unhex("020000010000000000000000463cb5d3"), b, 20004);
                send(s, lifxAsk(), b, 56700);
                send(s, unhex("21310020ffffffffffffffffffffffffffffffffffffffffffffffffffffffff"), b, 54321);
                send(s, "HF-A11ASSISTHREAD".getBytes(L1), b, 48899);
                send(s, broadlinkAsk(mine.getAddress(), s.getLocalPort(), java.util.Calendar.getInstance()), b, 80);
                if (tuya != null) send(s, tuya, b, 7000);
                if (round == 0) sweep(s, mine, bits);
                Thread.sleep(round == 0 ? 1200 : 1500);
            }
            // trang mô tả UPnP: đọc dần trong lúc vẫn nghe
            java.util.Set<String> read = new java.util.HashSet<>();
            while (System.currentTimeMillis() - t0 < listenMs) {
                String u = null, ip = null;
                synchronized (r) { for (Map.Entry<String, String> e : r.pages.entrySet()) if (read.add(e.getKey())) { u = e.getKey(); ip = e.getValue(); break; } }
                if (u == null) { Thread.sleep(200); continue; }
                String x = fetch(u, 2500);
                if (x != null) r.upnp(x, ip);
            }
        } finally { for (DatagramSocket d : all) d.close(); }
        r.finishMdns();
        arp(r, me);
        for (Dev d : new ArrayList<>(r.byIp.values())) if (d.via.isEmpty() && "Espressif".equals(d.get("brand"))) tasmota(d);
    }

    private void hear(final DatagramSocket s, final Round r, final String me, final boolean tuya) {
        Thread t = new Thread(new Runnable() { @Override public void run() {
            byte[] b = new byte[9000];
            while (true) try {
                DatagramPacket p = new DatagramPacket(b, b.length);
                s.receive(p);
                String ip = p.getAddress().getHostAddress();
                if (ip.equals(me) && !"on".equals(System.getProperty("r1.devself"))) continue;
                byte[] c = Arrays.copyOf(b, p.getLength());
                if (tuya) r.tuya(c, ip); else r.packet(c, ip, p.getPort());
            } catch (Exception e) { if (s.isClosed()) return; }
        } }, "devices-hear");
        t.setDaemon(true);
        t.start();
    }

    private static void send(DatagramSocket s, byte[] b, String to, int port) { try { s.send(new DatagramPacket(b, b.length, InetAddress.getByName(to), port)); Thread.sleep(8); } catch (Exception ignored) { } }

    /** Câu hỏi mDNS cho vài loại dịch vụ trong một gói. */
    static byte[] ask(String... types) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] h = new byte[12]; h[5] = (byte) types.length;
        o.write(h, 0, 12);
        for (String t : types) { byte[] n = Mdns.name(t + ".local"); o.write(n, 0, n.length); o.write(0); o.write(12); o.write(0); o.write(1); }
        return o.toByteArray();
    }

    /** Gửi một gói trống tới từng địa chỉ trong mạng nhà để bảng ARP của loa có đủ địa chỉ MAC. */
    private static void sweep(DatagramSocket s, InetAddress mine, int bits) {
        byte[] a = mine.getAddress();
        if (!mine.isSiteLocalAddress() && !"on".equals(System.getProperty("r1.devself"))) return;
        for (int i = 1; i < 255; i++) { a[3] = (byte) i; try { s.send(new DatagramPacket(new byte[1], 1, InetAddress.getByAddress(a), 9)); if (i % 16 == 0) Thread.sleep(20); } catch (Exception ignored) { } }
    }

    private void arp(Round r, String me) {
        String gw = gateway(text("/proc/net/route"));
        String t = text("/proc/net/arp");
        for (String l : t.split("\n")) {
            String[] f = l.trim().split("\\s+");
            if (f.length < 6 || !f[0].matches("\\d+(\\.\\d+){3}") || f[3].equals("00:00:00:00:00:00") || f[0].equals(me)) continue;
            Dev d = r.dev(f[0]);
            mac(d, f[3]);
        }
        for (Dev d : r.byIp.values()) {
            if (d.ip.equals(gw)) d.set("kind", "router", 9);
            String[] h = vendor(d.mac);
            if (h != null) { d.set("brand", h[0], 0); if (!h[1].isEmpty()) d.set("kind", h[1], 0); }
            // MAC tự đặt (bit 2 của byte đầu): điện thoại đời mới giấu địa chỉ thật
            else if (d.mac.length() > 1 && "26AE".indexOf(d.mac.charAt(1)) >= 0) d.set("kind", "phone", 0);
            d.set("kind", "other", -1);
        }
    }

    /** Cổng mạng mặc định trong /proc/net/route (số hex đảo byte). */
    static String gateway(String t) {
        for (String l : t.split("\n")) {
            String[] f = l.trim().split("\\s+");
            if (f.length > 3 && f[1].equals("00000000") && f[2].matches("[0-9A-Fa-f]{8}") && !f[2].equals("00000000")) { long x = Long.parseLong(f[2], 16); return (x & 255) + "." + (x >> 8 & 255) + "." + (x >> 16 & 255) + "." + (x >> 24 & 255); }
        }
        return "";
    }

    private static final Map<String, List<String>> FILES = new HashMap<>();
    private static List<String> lines(String name) {
        synchronized (FILES) {
            List<String> l = FILES.get(name);
            if (l == null) {
                l = new ArrayList<>();
                try (InputStream i = Devices.class.getResourceAsStream("/vn/r1/troly/" + name)) { l = Arrays.asList(new String(Net.readAll(i), U8).split("\n")); } catch (Exception ignored) { }
                FILES.put(name, l);
            }
            return l;
        }
    }

    /** Hãng theo 3 byte đầu của MAC: {tên, loại đoán}; null nếu không có trong bảng. */
    static String[] vendor(String mac) {
        if (mac.length() < 8) return null;
        String p = mac.substring(0, 8).replace(":", "");
        for (String l : lines("hang.txt")) {
            String[] f = l.split("\\|");
            if (f.length < 3) continue;
            for (int i = f[2].indexOf(p); i >= 0; i = f[2].indexOf(p, i + 1)) if (i % 6 == 0) return new String[]{f[0], f[1]};
        }
        return null;
    }

    private static String text(String path) { try (InputStream i = new FileInputStream(path)) { return new String(Net.readAll(i), U8); } catch (Exception e) { return ""; } }

    private static String fetch(String url, int ms) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection(java.net.Proxy.NO_PROXY);
            c.setConnectTimeout(ms); c.setReadTimeout(ms); c.setInstanceFollowRedirects(false);
            if (c.getResponseCode() != 200) return null;
            InputStream in = c.getInputStream();
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] b = new byte[8192];
            for (int n; o.size() < 200000 && (n = in.read(b)) > 0; ) o.write(b, 0, n);
            return o.toString("UTF-8");
        } catch (Exception e) { return null; }
        finally { if (c != null) c.disconnect(); }
    }

    static String tag(String xml, String t) {
        Matcher m = Pattern.compile("<" + t + ">\\s*([^<]*?)\\s*</" + t + ">", Pattern.CASE_INSENSITIVE).matcher(xml);
        return m.find() ? m.group(1).replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&") : "";
    }

    private static void tasmota(Dev d) {
        try {
            String x = fetch("http://" + d.ip + "/cm?cmnd=Status", 1500);
            if (x == null) return;
            JSONObject s = new JSONObject(x).getJSONObject("Status");
            d.via.add("Tasmota");
            JSONArray n = s.optJSONArray("FriendlyName");
            d.set("brand", "Tasmota", 6).set("name", s.optString("DeviceName", n == null ? "" : n.optString(0)), 6).set("kind", "plug", 5).set("local", "open", 6).set("state", s.optInt("Power") > 0 ? "bật" : "tắt", 5);
        } catch (Exception ignored) { }
    }

    // ------------------------------------------------------------------ danh sách đã biết

    /** Nhập kết quả một lượt dò vào danh sách đã biết. */
    synchronized void done(Round r, long t0) {
        for (Dev d : r.byIp.values()) {
            Dev o = known.remove(d.key());
            if (o == null) for (Dev k : known.values()) if (!k.id.isEmpty() && k.id.equals(d.id) || k.mac.isEmpty() && k.ip.equals(d.ip)) { o = k; break; }
            if (o != null) {
                known.remove(o.key()); d.label = o.label; d.st = o.st; d.err = o.err;
                // máy này lần này chỉ thấy qua MAC (bận, rơi gói): giữ những gì đã biết về nó
                if (Control.proto(d).isEmpty() && !Control.proto(o).isEmpty()) { d.via.addAll(o.via); if (d.id.isEmpty()) d.id = o.id; for (String k : new String[]{"name", "kind", "brand", "model", "local", "ver", "cat"}) d.set(k, o.get(k), 1); }
            }
            tuyaInfo(d);
            known.put(d.key(), d);
        }
        long old = System.currentTimeMillis() - 30 * 86400000L;
        for (java.util.Iterator<Dev> i = known.values().iterator(); i.hasNext(); ) { Dev d = i.next(); if (d.seen < (d.smart() || !d.label.isEmpty() ? old : t0)) i.remove(); }      // điện thoại, máy tính vắng thì thôi, thiết bị thông minh nhớ 30 ngày
        lastScan = t0;
        save();
    }

    // ------------------------------------------------------------------ điều khiển

    private final Map<String, JSONObject> keys = new java.util.concurrent.ConcurrentHashMap<>();      // mã thiết bị Tuya → {key, name, cat, model}
    private final Map<String, Object> locks = new HashMap<>();
    volatile Activation act;
    private boolean closed() { return act != null && !act.on(); }
    private File keyFile() { return file == null ? null : new File(file.getParentFile(), "tuya-keys.json"); }
    private void loadKeys() {
        try {
            if (file == null || !keyFile().exists()) return;
            JSONObject o = new JSONObject(text(keyFile().getPath()));
            for (java.util.Iterator<String> i = o.keys(); i.hasNext(); ) { String k = i.next(); keys.put(k, o.getJSONObject(k)); }
        } catch (Exception e) { L.e("Không đọc được khóa Tuya", e); }
    }
    private void saveKeys() {
        try (FileOutputStream o = new FileOutputStream(keyFile())) { o.write(new JSONObject(keys).toString().getBytes(U8)); } catch (Exception e) { L.e("Không lưu được khóa Tuya", e); }
    }
    private String keyOf(Dev d) { JSONObject k = d.id.startsWith("tuya") ? keys.get(d.id.substring(4)) : null; return k == null ? "" : k.optString("key"); }
    /** Tên và loại lấy từ tài khoản Tuya. */
    private void tuyaInfo(Dev d) {
        JSONObject k = d.id.startsWith("tuya") ? keys.get(d.id.substring(4)) : null;
        if (k == null) return;
        String kind = Tuya.kind(k.optString("cat"));
        d.set("name", k.optString("name"), 6).set("model", k.optString("model"), 3).set("cat", k.optString("cat"), 6);
        if (!kind.isEmpty()) d.set("kind", kind, 6);
    }

    /** Loa bật tắt được thiết bị này không (đủ khóa, đúng loại). */
    boolean can(Dev d) {
        String p = Control.proto(d);
        if (p.isEmpty() || d.get("kind").matches("camera|sensor|hub|remote|router|tv") || Tuya.risky(d.get("cat"))) return false;
        return !p.equals("Tuya") || !keyOf(d).isEmpty();
    }
    private Object lock(String key) { synchronized (locks) { Object o = locks.get(key); if (o == null) locks.put(key, o = new Object()); return o; } }
    private synchronized Dev find(String key) { return known.get(key); }

    private void learn(Dev d, Control.St s) {
        d.st = s; d.err = "";
        d.set("state", s.text(), 9);
        if (!s.kind.isEmpty() && d.via.contains("Tuya")) d.set("kind", s.kind, 5);
        else if (s.kind.equals("light")) d.set("kind", "light", 5);
    }

    /** Làm một lệnh; ném lỗi đã nói dễ hiểu. */
    void control(Dev d, Control.Cmd c) throws Exception {
        if (closed()) throw new Activation.NeedKey("Bật tắt thiết bị trong nhà cần key.");
        if (!can(d)) throw new Exception(d.via.contains("Tuya") && keyOf(d).isEmpty() ? "chưa có khóa của thiết bị Tuya này" : "loa chưa điều khiển được loại này");
        try { synchronized (lock(d.key())) { learn(d, Control.set(d, keyOf(d), c)); } d.seen = Math.max(d.seen, System.currentTimeMillis()); }
        catch (Exception e) {
            String m = Control.say(e);
            L.i("Thiết bị " + d.title() + " (" + d.ip + "): " + e);
            if (m.startsWith("không trả lời")) { d.err = m; scan(); }            // có thể bộ phát WiFi vừa đổi địa chỉ của nó
            throw new Exception(m);
        }
    }
    void control(String key, Control.Cmd c) throws Exception { Dev d = find(key); if (d == null) throw new Exception("Không còn thiết bị này"); try { control(d, c); } catch (Activation.NeedKey e) { throw e; } catch (Exception e) { throw new Exception(Control.cap(e.getMessage())); } }

    private volatile long asked = 0;
    /** Hỏi lại trạng thái mọi thiết bị điều khiển được, ở luồng riêng. */
    void refresh() {
        long now = System.currentTimeMillis();
        if (now - asked < 2500) return;
        asked = now;
        List<Dev> l = new ArrayList<>();
        synchronized (this) { for (Dev d : known.values()) if (can(d) && d.seen >= lastScan) l.add(d); }
        java.util.concurrent.ExecutorService x = java.util.concurrent.Executors.newFixedThreadPool(6);
        for (final Dev d : l) x.execute(new Runnable() { @Override public void run() {
            try { synchronized (lock(d.key())) { learn(d, Control.get(d, keyOf(d))); } } catch (Throwable e) { d.err = Control.say(e); }
        } });
        x.shutdown();
    }

    /** Đang chờ người dùng trả lời "bật cái nào": thiết bị khớp, lệnh, hạn chờ. */
    private Control.Ask waiting; private long waitTill;

    private List<Dev> usable() { List<Dev> l = new ArrayList<>(); synchronized (this) { for (Dev d : known.values()) if (can(d)) l.add(d); } return l; }

    /** Câu nói nhắm tới thiết bị trong nhà (ra lệnh hoặc hỏi trạng thái): làm luôn và trả về câu trả lời; null nếu không phải. */
    String voice(String text) {
        List<Dev> l = usable();
        Control.Ask a;
        synchronized (this) { a = waiting; waiting = null; if (Net.up() > waitTill) a = null; }
        if (a != null) {
            List<Dev> c = Control.choose(text, a.to);
            if (c != null) { a.to = new ArrayList<>(c); a.ask = ""; a.what = c.size() == 1 ? Control.titles(c) : ""; return act(a); }
        }
        a = Control.parse(text, l);
        if (a == null) {
            Control.Query q = Control.query(text, l);
            if (q == null) return null;
            if (closed()) return "Xem thiết bị trong nhà cần key. Bạn xem ở mục Key của loa trên trang cài đặt nhé.";
            return look(q);
        }
        if (closed()) return "Bật tắt thiết bị trong nhà cần key. Bạn xem ở mục Key của loa trên trang cài đặt nhé.";
        if (!a.ask.isEmpty()) { synchronized (this) { waiting = a; waitTill = Net.up() + 45000; } return a.ask; }
        return act(a);
    }

    /** Hỏi lại từng thiết bị rồi đọc trạng thái. */
    String look(Control.Query q) {
        java.util.concurrent.ExecutorService x = java.util.concurrent.Executors.newFixedThreadPool(Math.max(1, Math.min(8, q.of.size())));
        for (final Dev d : q.of) x.execute(new Runnable() { @Override public void run() {
            try { synchronized (lock(d.key())) { learn(d, Control.get(d, keyOf(d))); } } catch (Throwable e) { d.err = Control.say(e); }
        } });
        x.shutdown();
        try { x.awaitTermination(6, java.util.concurrent.TimeUnit.SECONDS); } catch (InterruptedException ignored) { }
        String r = Control.tell(q);
        L.i("Thiết bị trong nhà: " + r);
        return r;
    }

    /** Cho trợ lý (Tools): mọi thiết bị kèm trạng thái mới hỏi. */
    String describe() { Control.Query q = new Control.Query(); q.all = true; q.of.addAll(usable()); return look(q); }

    /** Cho trợ lý (Tools): bật / tắt / chỉnh theo tên gần đúng. */
    String byName(String name, Boolean on, int bright) {
        if (closed()) return "Bật tắt thiết bị trong nhà cần key Premium.";
        List<Dev> l = usable(), m = Control.match(Commands.digits(Commands.norm(name)), l);
        if (m.isEmpty()) return l.isEmpty() ? "Loa chưa điều khiển được thiết bị nào." : "Không có thiết bị tên " + name + ". Các thiết bị đang có: " + Control.titles(l) + ".";
        if (m.size() > 1) return "Có " + m.size() + " thiết bị khớp: " + Control.titles(m) + ". Hãy hỏi người dùng muốn cái nào.";
        Control.Ask a = new Control.Ask();
        a.to.addAll(m); a.what = Control.titles(m); a.cmd.on = on; if (bright > 0) a.cmd.bright = Math.min(100, bright);
        return act(a);
    }

    private String act(final Control.Ask a) {
        final java.util.concurrent.atomic.AtomicInteger ok = new java.util.concurrent.atomic.AtomicInteger();
        final String[] why = {""};
        java.util.concurrent.ExecutorService x = java.util.concurrent.Executors.newFixedThreadPool(Math.min(8, a.to.size()));
        for (final Dev d : a.to) x.execute(new Runnable() { @Override public void run() {
            Control.Cmd c = new Control.Cmd(), f = a.cmd;
            c.on = f.on; c.bright = f.bright; c.delta = f.delta; c.rgb = f.rgb; c.temp = f.temp; c.ch = f.ch;
            try { control(d, c); ok.incrementAndGet(); if (a.to.size() == 1 && f.delta != 0) a.cmd.bright = c.bright; } catch (Throwable e) { why[0] = String.valueOf(e.getMessage()); }
        } });
        x.shutdown();
        try { x.awaitTermination(6, java.util.concurrent.TimeUnit.SECONDS); } catch (InterruptedException ignored) { }
        String r = Control.reply(a, ok.get(), why[0].isEmpty() ? "không trả lời" : why[0]);
        L.i("Thiết bị trong nhà: " + r);
        return r;
    }

    /** Nhập khóa bằng tay cho một thiết bị Tuya; thử luôn, sai thì không nhận. */
    void setKey(String key, String secret) throws Exception {
        Dev d = find(key);
        if (d == null || !d.id.startsWith("tuya")) throw new Exception("Không còn thiết bị này");
        secret = secret.trim();
        if (secret.length() != 16) throw new Exception("Khóa phải đúng 16 ký tự");
        try { synchronized (lock(d.key())) { learn(d, Control.get(d, secret)); } }
        catch (Exception e) { throw new Exception("Chưa dùng được khóa này: " + Control.say(e)); }
        JSONObject k = keys.get(d.id.substring(4));
        if (k == null) keys.put(d.id.substring(4), k = new JSONObject());
        k.put("key", secret);
        saveKeys();
        synchronized (this) { save(); }
    }

    /** Lấy khóa của mọi thiết bị trong tài khoản; Access ID / Secret chỉ dùng một lần, không lưu. Trả về {số khóa, số thiết bị khớp trong nhà}. */
    int[] cloud(String id, String secret, String region) throws Exception {
        if (id.trim().isEmpty() || secret.trim().isEmpty()) throw new Exception("Nhập Access ID và Access Secret trước đã");
        JSONArray a = Tuya.fetch(id.trim(), secret.trim(), region);
        int n = 0, m = 0;
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.getJSONObject(i);
            if (o.optString("key").length() != 16 || o.optString("id").isEmpty()) continue;
            keys.put(o.optString("id"), new JSONObject().put("key", o.optString("key")).put("name", o.optString("name")).put("cat", o.optString("cat")).put("model", o.optString("model")));
            n++;
        }
        saveKeys();
        synchronized (this) { for (Dev d : known.values()) if (!keyOf(d).isEmpty()) { tuyaInfo(d); m++; } save(); }
        L.i("Khóa Tuya: nhận " + n + ", khớp " + m + " thiết bị trong nhà");
        asked = 0; refresh();
        return new int[]{n, m};
    }

    synchronized boolean rename(String key, String name) {
        Dev d = known.get(key);
        if (d == null) return false;
        name = name.replaceAll("[\\p{Cntrl}<>]", " ").trim();
        d.label = name.length() > 60 ? name.substring(0, 60) : name;
        save();
        return true;
    }

    synchronized boolean forget(String key) { boolean ok = known.remove(key) != null; if (ok) save(); return ok; }

    synchronized JSONObject json() throws Exception {
        JSONArray a = new JSONArray();
        java.util.Set<String> ips = new java.util.HashSet<>();
        int tuya = 0;
        for (Dev d : known.values()) {
            JSONObject o = d.json(d.seen >= lastScan).put("can", can(d)).put("err", d.err);
            Control.St s = d.st;
            if (s != null) o.put("ctl", s.json());
            if (d.via.contains("Tuya")) { boolean k = !keyOf(d).isEmpty(); o.put("tuya", true).put("hasKey", k); if (!k) tuya++; }
            a.put(o); ips.add(d.ip);
        }
        Round r = live;
        int found = 0;
        if (r != null) synchronized (r) { found = r.byIp.size(); }
        return new JSONObject().put("ok", true).put("list", a).put("scanning", scanning).put("found", found).put("at", lastScan).put("problem", problem).put("noKey", tuya);
    }

    synchronized int count() { int n = 0; for (Dev d : known.values()) if (d.smart() && d.seen >= lastScan) n++; return n; }

    private void save() {
        if (file == null) return;
        try {
            JSONArray a = new JSONArray();
            for (Dev d : known.values()) a.put(d.json(true).put("id", d.id));
            File t = new File(file.getPath() + ".tmp");
            try (FileOutputStream o = new FileOutputStream(t)) { o.write(new JSONObject().put("at", lastScan).put("list", a).toString().getBytes(U8)); }
            if (!t.renameTo(file)) { file.delete(); t.renameTo(file); }
        } catch (Exception e) { L.e("Không lưu được danh sách thiết bị", e); }
    }

    private void load() {
        try {
            if (file == null || !file.exists()) return;
            JSONObject j = new JSONObject(text(file.getPath()));
            lastScan = j.optLong("at");
            JSONArray a = j.getJSONArray("list");
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Dev d = new Dev();
                d.ip = o.optString("ip"); d.mac = o.optString("mac"); d.id = o.optString("id"); d.label = o.optString("label"); d.seen = o.optLong("seen");
                for (String k : new String[]{"name", "kind", "brand", "model", "state", "local", "ver", "cat"}) d.set(k, o.optString(k), 0);
                JSONArray v = o.optJSONArray("via");
                for (int k = 0; v != null && k < v.length(); k++) d.via.add(v.optString(k));
                known.put(d.key(), d);
            }
        } catch (Exception e) { L.e("Không đọc được danh sách thiết bị", e); }
    }
}
