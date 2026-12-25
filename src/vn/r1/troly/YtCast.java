package vn.r1.troly;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.net.HttpURLConnection;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.LinkedBlockingQueue;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Nút truyền trong app YouTube / YouTube Music: loa hiện ra bằng DIAL (chung SSDP với DLNA, trang /dial/), điện thoại gửi mã ghép đôi,
 * rồi hai bên nói chuyện qua máy chủ "lounge" của YouTube. Loa tự lấy nhạc từ Internet nên điện thoại khóa màn hình vẫn nghe tiếp.
 * Giao thức không công bố; cách làm theo yt-cast-receiver (MIT, Patrick Kan). Chỉ nối với YouTube khi có điện thoại dùng.
 */
final class YtCast {
    static final String SERVICE = "urn:dial-multiscreen-org:service:dial:1", DEVICE = "urn:dial-multiscreen-org:device:dial:1";
    static String base() { return System.getProperty("r1.lounge", "https://www.youtube.com/api/lounge"); }
    static final int IDLE = -1, PLAYING = 1, PAUSED = 2, LOADING = 3, STOPPED = 4;
    static final long KEEP_MS = 10 * 60000;                       // không còn điện thoại, không phát gì: 10 phút sau ngắt khỏi YouTube

    /** Trạng thái trình phát; video rỗng = loa không phát bài do YouTube gửi. */
    static final class State { String video = ""; int index = -1, status = IDLE; long pos, dur; boolean prev, next; }

    /** Phần của loa mà lớp này cần (tách ra để thử không cần Android). */
    interface Target {
        void play(List<String> ids, int index, long startMs);
        void update(List<String> ids, int index);
        void resume(); void pause(); void stop(); void seek(long ms); void next(); void prev();
        int volume(); void setVolume(int pct);
        State state();
    }

    final String uuid;
    final String name;
    private final Target t;
    private final File file;
    private final JSONObject saved = new JSONObject();            // id máy, mã màn hình từng app, linked
    private volatile boolean on = true;
    private volatile Session cur;
    private volatile String note = "";

    YtCast(Target t, String name, File file) {
        this.t = t; this.file = file;
        this.name = name == null || name.trim().isEmpty() ? "XLUC R1" : name.trim();
        try {
            if (file != null && file.exists()) { JSONObject o = new JSONObject(new String(Net.readAll(new FileInputStream(file)), "UTF-8")); for (java.util.Iterator<String> i = o.keys(); i.hasNext(); ) { String k = i.next(); saved.put(k, o.get(k)); } }
            if (saved.optString("id").isEmpty()) put("id", UUID.randomUUID().toString());
        } catch (Exception e) { L.e("YouTube", e); }
        uuid = UUID.nameUUIDFromBytes(("dial" + saved.optString("id")).getBytes()).toString();
        if (saved.optBoolean("linked")) open("cl");                // đã nối bằng mã TV: điện thoại có thể gọi tới bất cứ lúc nào
    }
    private synchronized void put(String k, Object v) {
        try {
            saved.put(k, v);
            if (file != null) try (FileOutputStream o = new FileOutputStream(file)) { o.write(saved.toString().getBytes("UTF-8")); }
        } catch (Exception e) { L.e("YouTube: không lưu được", e); }
    }

    void stop() { on = false; Session s = cur; cur = null; if (s != null) s.close(); }
    String info() {
        if (!note.isEmpty()) return note;
        Session s = cur;
        return s == null ? "Đang bật, chờ điện thoại" : s.phones.isEmpty() ? s.ready ? "Sẵn sàng" : "Đang nối YouTube…" : "Đang nối với " + names(s);
    }

    private static String names(Session s) { StringBuilder b = new StringBuilder(); for (String x : s.phones.values()) b.append(b.length() > 0 ? ", " : "").append(x); return b.toString(); }

    // ------------------------------------------------------------------ DIAL

    static final class Resp { final int code; final String type, body; final String[] headers; Resp(int c, String t, String b, String... h) { code = c; type = t; body = b; headers = h; } }

    Resp handle(String method, String path, Map<String, String> h, String body, String host) {
        String origin = h.get("origin");
        if (origin != null && origin.matches("(?i)(https?|file):.*") && !origin.matches("(?i)https://([\\w-]+\\.)*youtube\\.com")) return new Resp(403, "text/plain", "");      // trang web lạ không được mở app (chuẩn DIAL)
        String[] cors = origin == null ? new String[0] : new String[]{"Access-Control-Allow-Origin: " + origin.replaceAll("[\r\n]", ""), "Access-Control-Expose-Headers: Location, Application-URL"};
        if (path.equals("/dial/desc.xml")) return new Resp(200, "application/xml; charset=utf-8", description(), with(cors, "Application-URL: http://" + host + "/dial/apps"));
        if (path.matches("/dial/apps/?")) return new Resp(204, "text/plain", "", cors);
        if (!path.matches("/dial/apps/YouTube(/run)?")) return new Resp(404, "text/plain", "", cors);
        if (method.equals("GET")) {
            boolean run = cur != null;
            return new Resp(200, "application/xml; charset=utf-8", "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<service xmlns=\"urn:dial-multiscreen-org:schemas:dial\" dialVer=\"1.7\"><name>YouTube</name><options allowStop=\"false\"/><state>"
                    + (run ? "running" : "stopped") + "</state>" + (run ? "<link rel=\"run\" href=\"run\"/>" : "") + "<additionalData></additionalData></service>", cors);
        }
        if (method.equals("POST")) {
            Map<String, String> p = form(body);
            String code = p.get("pairingCode"), theme = "m".equals(p.get("theme")) ? "m" : "cl";
            L.i("YouTube: điện thoại chọn loa (" + (theme.equals("m") ? "YouTube Music" : "YouTube") + ")");
            boolean had = cur != null;
            if (code == null || code.isEmpty()) return new Resp(had ? 200 : 503, "text/plain", "", cors);
            try { open(theme).pair(code); }
            catch (Exception e) { note = "Không nối được với YouTube: " + e.getMessage(); L.e("YouTube", e); return new Resp(503, "text/plain", "", cors); }
            note = "";
            return new Resp(had ? 200 : 201, "text/plain", "", with(cors, "LOCATION: http://" + host + "/dial/apps/YouTube/run"));
        }
        return new Resp(405, "text/plain", "", cors);
    }
    private static String[] with(String[] a, String x) { String[] b = Arrays.copyOf(a, a.length + 1); b[a.length] = x; return b; }

    String description() {
        return "<?xml version=\"1.0\"?>\n<root xmlns=\"urn:schemas-upnp-org:device-1-0\"><specVersion><major>1</major><minor>0</minor></specVersion><device><deviceType>" + DEVICE + "</deviceType><friendlyName>" + Dlna.esc(name)
                + "</friendlyName><manufacturer>XLUC</manufacturer><modelName>XLUC R1</modelName><UDN>uuid:" + uuid + "</UDN><serviceList><service><serviceType>" + SERVICE
                + "</serviceType><serviceId>urn:dial-multiscreen-org:serviceId:dial</serviceId><controlURL>/dial/none</controlURL><eventSubURL>/dial/none</eventSubURL><SCPDURL>/dial/none</SCPDURL></service></serviceList></device></root>";
    }

    static Map<String, String> form(String s) {
        Map<String, String> m = new LinkedHashMap<>();
        for (String kv : s.trim().split("&")) { int i = kv.indexOf('='); if (i > 0) try { m.put(URLDecoder.decode(kv.substring(0, i), "UTF-8"), URLDecoder.decode(kv.substring(i + 1), "UTF-8")); } catch (Exception ignored) { } }
        return m;
    }
    static String form(Map<String, ?> m) {
        StringBuilder b = new StringBuilder();
        try { for (Map.Entry<String, ?> e : m.entrySet()) b.append(b.length() > 0 ? "&" : "").append(URLEncoder.encode(e.getKey(), "UTF-8")).append('=').append(URLEncoder.encode(String.valueOf(e.getValue()), "UTF-8")); } catch (java.io.UnsupportedEncodingException ignored) { }
        return b.toString();
    }

    /** Phiên của app này (cl = YouTube, m = YouTube Music); app kia đang nối thì nhường. */
    private synchronized Session open(String theme) {
        Session s = cur;
        if (s != null && s.theme.equals(theme) && !s.closed) return s;
        if (s != null) s.close();
        cur = s = new Session(theme);
        s.start();
        return s;
    }

    /** Mã TV 12 số để nối bằng tay: YouTube → Cài đặt → Xem trên TV → Nhập mã. Chặn vài giây. */
    String tvCode() throws Exception {
        Session s = open("cl");
        s.await();
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("access_type", "permanent"); p.put("app", "ytcr"); p.put("lounge_token", s.token); p.put("screen_id", s.screen); p.put("screen_name", name); p.put("device_id", saved.optString("id"));
        Net.Resp r = post("/pairing/get_pairing_code?ctx=pair&enforce_screen_id_secret_validation=true&screenIdSecret=" + URLEncoder.encode(s.secret, "UTF-8"), p);
        String c = r.text().trim();
        if (r.code != 200 || !c.matches("\\d{9,15}")) throw new Exception("YouTube không cấp mã (" + r.code + ")");
        s.codeAt = Net.up();
        return c.replaceAll("(\\d{3})(?=\\d)", "$1 ");
    }

    static Net.Resp post(String path, Map<String, ?> p) throws IOException {
        HttpURLConnection c = Net.open(base() + path, "POST");
        c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
        return Net.send(c, form(p).getBytes("UTF-8"), 10000, 15000);
    }

    // ------------------------------------------------------------------ gói tin của máy chủ

    static final class Msg { int aid; String name; Object arg; JSONObject obj() { return arg instanceof JSONObject ? (JSONObject) arg : new JSONObject(); } }

    /** [[số, ["tên", dữ liệu]], …] */
    static List<Msg> parse(String s) throws Exception {
        List<Msg> l = new ArrayList<>();
        JSONArray a = new JSONArray(s);
        for (int i = 0; i < a.length(); i++) {
            JSONArray x = a.getJSONArray(i), v = x.optJSONArray(1);
            if (v == null || v.length() == 0) continue;
            Msg m = new Msg();
            m.aid = x.getInt(0); m.name = v.optString(0); m.arg = v.opt(1);
            l.add(m);
        }
        return l;
    }
    /** Một khối trong luồng: dòng đầu là số ký tự, sau đó là JSON. null = hết luồng. */
    static String chunk(Reader r) throws IOException {
        int n = 0, c;
        boolean any = false;
        while ((c = r.read()) >= 0) { if (c >= '0' && c <= '9') { n = n * 10 + c - '0'; any = true; if (n > 4000000) throw new IOException("gói YouTube hỏng"); } else if (c == '\n' && any) break; }
        if (c < 0) return null;
        char[] b = new char[n];
        for (int g = 0; g < n; ) { int k = r.read(b, g, n - g); if (k < 0) return null; g += k; }
        return new String(b);
    }

    // ------------------------------------------------------------------ một phiên

    private final class Session {
        final String theme;
        volatile String screen = "", secret = "", token = "", sid = "", gsid = "";
        volatile boolean closed = false, ready = false;
        volatile long codeAt = 0;
        final Map<String, String> phones = new java.util.concurrent.ConcurrentHashMap<>();      // id → tên điện thoại
        private volatile HttpURLConnection poll;
        private int rid = 41000 + new java.util.Random().nextInt(8000), ofs = 0;
        private volatile int aid = 3;
        private volatile long idleAt = Net.up();
        private final LinkedBlockingQueue<Map<String, Object>> out = new LinkedBlockingQueue<>();
        private volatile Exception fail;

        Session(String theme) { this.theme = theme; }
        void start() {
            thread("yt-poll", new Runnable() { @Override public void run() { loop(); } });
            thread("yt-send", new Runnable() { @Override public void run() { sender(); } });
            thread("yt-watch", new Runnable() { @Override public void run() { watch(); } });
        }
        private void thread(String n, Runnable r) { Thread x = new Thread(r, n); x.setDaemon(true); x.start(); }
        void close() {
            if (closed) return;
            closed = true;
            if (cur == this) cur = null;
            if (ready) thread("yt-bye", new Runnable() { @Override public void run() { try { push(java.util.Collections.singletonList(msg("loungeScreenDisconnected"))); } catch (Exception ignored) { } drop(); } }); else drop();
        }
        private void drop() { HttpURLConnection c = poll; if (c != null) try { c.disconnect(); } catch (Exception ignored) { } }

        void await() throws Exception {
            for (int i = 0; i < 200 && !ready && !closed; i++) { if (fail != null) throw fail; Thread.sleep(100); }
            if (!ready) throw new Exception("YouTube trả lời quá lâu");
        }

        void pair(String code) throws Exception {
            await();
            Map<String, Object> p = new LinkedHashMap<>();
            p.put("access_type", "permanent"); p.put("app", "ytcr"); p.put("screenIdSecret", secret); p.put("enforce_screen_id_secret_validation", "true"); p.put("pairing_code", code); p.put("screen_id", screen); p.put("screen_name", name); p.put("device_id", saved.optString("id"));
            Net.Resp r = post("/pairing/register_pairing_code", p);
            if (r.code != 200) throw new Exception("YouTube từ chối mã ghép đôi (" + r.code + ")");
            idleAt = Net.up();
        }

        private Map<String, Object> bind(String type) {
            Map<String, Object> p = new LinkedHashMap<>();
            p.put("device", "LOUNGE_SCREEN"); p.put("id", saved.optString("id")); p.put("obfuscatedGaiaId", ""); p.put("name", name); p.put("app", "ytcr"); p.put("theme", theme);
            p.put("capabilities", "dsp,mic,dpa,ntb"); p.put("cst", "m"); p.put("mdxVersion", 2); p.put("loungeIdToken", token); p.put("VER", 8); p.put("v", 2); p.put("t", 1);
            p.put("screenIdSecret", secret); p.put("enforce_screen_id_secret_validation", "true");
            p.put("zx", UUID.randomUUID().toString().replace("-", "").substring(0, 12));
            if (!type.equals("rpc")) p.put("deviceInfo", "{\"brand\":\"Generic\",\"model\":\"SmartTV\",\"year\":0,\"os\":\"Windows\",\"osVersion\":\"10.0\",\"chipset\":\"\",\"clientName\":\"TVHTML5\",\"dialAdditionalDataSupportLevel\":\"unsupported\",\"mdxDialServerType\":\"MDX_DIAL_SERVER_TYPE_UNKNOWN\"}");
            if (type.equals("init")) { p.put("RID", rid++); p.put("CVER", 1); }
            else { p.put("SID", sid); p.put("gsessionid", gsid); p.put("AID", aid); if (type.equals("rpc")) { p.put("RID", "rpc"); p.put("CI", 0); p.put("TYPE", "xmlhttp"); } else p.put("RID", rid++); }
            return p;
        }

        /** Lấy mã màn hình, thẻ phiên rồi mở phiên. */
        private void begin() throws Exception {
            String key = "screen-" + theme;
            screen = saved.optString(key); secret = saved.optString(key + "-secret");
            if (secret.isEmpty()) screen = "";                     // từ giữa 12/2026 YouTube đòi mã bí mật đi kèm mã màn hình
            for (int i = 0; i < 2; i++) {
                if (screen.isEmpty()) {
                    Net.Resp r = Net.send(Net.open(base() + "/pairing/generate_screen_id?enable_screen_id_secret_generation=true", "GET"), null, 10000, 15000);
                    JSONObject o = r.code == 200 && r.text().trim().startsWith("{") ? new JSONObject(r.text()) : new JSONObject();
                    screen = o.optString("screenId"); secret = o.optString("screenIdSecret");
                    if (screen.isEmpty() || secret.isEmpty()) throw new Exception("YouTube không cấp mã màn hình (" + r.code + ")");
                    put(key, screen); put(key + "-secret", secret);
                }
                Map<String, Object> p = new LinkedHashMap<>(); p.put("screen_ids", screen);
                Net.Resp r = post("/pairing/get_lounge_token_batch", p);
                JSONArray a = r.code == 200 ? new JSONObject(r.text()).optJSONArray("screens") : null;
                token = a == null || a.length() == 0 ? "" : a.getJSONObject(0).optString("loungeToken");
                if (!token.isEmpty()) break;
                screen = "";                                       // mã cũ hết hạn: xin mã mới
            }
            if (token.isEmpty()) throw new Exception("YouTube không cấp thẻ phiên");
            synchronized (this) { aid = 3; ofs = 0; }
            sid = gsid = "";
            Map<String, Object> c = new LinkedHashMap<>(); c.put("count", 0);
            Net.Resp r;
            synchronized (this) { r = post("/bc/bind?" + form(bind("init")), c); }
            if (r.code != 200) throw new Exception("YouTube không mở phiên (" + r.code + ")");
            Reader rd = new java.io.StringReader(r.text());
            List<Msg> first = new ArrayList<>();
            for (String s; (s = chunk(rd)) != null; ) first.addAll(parse(s));
            for (Msg m : first) { if (m.name.equals("c")) sid = String.valueOf(m.arg); else if (m.name.equals("S")) gsid = String.valueOf(m.arg); }
            if (sid.isEmpty() || gsid.isEmpty()) throw new Exception("YouTube trả lời thiếu mã phiên");
            for (Msg m : first) take(m);
        }

        private void loop() {
            int bad = 0;
            while (!closed && on) {
                try {
                    if (sid.isEmpty()) { begin(); ready = true; fail = null; if (bad > 0) L.i("YouTube: đã nối lại"); }
                    HttpURLConnection c = Net.open(base() + "/bc/bind?" + form(bind("rpc")), "GET");
                    c.setConnectTimeout(10000); c.setReadTimeout(150000);          // máy chủ gửi "noop" mỗi 30 giây
                    c.setRequestProperty("Accept-Encoding", "identity");
                    poll = c;
                    int code = c.getResponseCode();
                    if (code != 200) { c.disconnect(); throw new IOException("phiên hết hạn (" + code + ")"); }
                    Reader r = new InputStreamReader(c.getInputStream(), "UTF-8");
                    bad = 0;
                    try { for (String s; !closed && (s = chunk(r)) != null; ) for (Msg m : parse(s)) take(m); }
                    finally { c.disconnect(); }
                } catch (Exception e) {
                    if (closed || !on) return;
                    boolean cut = e instanceof java.net.SocketTimeoutException;
                    if (!ready) fail = e;
                    if (!cut) { sid = ""; bad++; }
                    if (bad == 1 || bad == 5) L.i("YouTube: mất kết nối, đang nối lại: " + e);
                    if (!ready && bad >= 3) { note = "Không nối được với YouTube: " + e.getMessage(); L.e("YouTube", e); close(); return; }
                    if (bad > 0) try { Thread.sleep(Math.min(60000, 1500L * bad)); } catch (InterruptedException ie) { return; }
                }
            }
        }

        private void take(Msg m) {
            aid = Math.max(aid, m.aid);
            try { command(m); } catch (Exception e) { L.e("YouTube: lệnh " + m.name, e); }
        }

        private void command(Msg m) throws Exception {
            JSONObject o = m.obj();
            switch (m.name) {
                case "loungeStatus": people(o); break;
                case "setPlaylist": case "updatePlaylist": {
                    String v = o.optString("videoId"), ids = o.optString("videoIds");
                    List<String> l = new ArrayList<>();
                    for (String x : ids.split(",")) if (x.matches("[\\w-]{11}")) l.add(x);
                    if (m.name.equals("setPlaylist")) {
                        if (l.isEmpty() && v.matches("[\\w-]{11}")) l.add(v);
                        int i = o.optInt("currentIndex", -1);
                        if (i < 0 || i >= l.size() || !v.isEmpty() && !l.get(i).equals(v)) i = l.indexOf(v);
                        if (i < 0 && v.matches("[\\w-]{11}")) { l.clear(); l.add(v); i = 0; }                         // danh sách chưa kịp có bài này
                        if (l.isEmpty()) { t.stop(); break; }
                        State s = t.state();
                        i = Math.max(0, i);
                        if (s.video.equals(l.get(i)) && s.index == i && s.status != STOPPED) t.update(l, i);
                        else { L.i("YouTube: nhận " + (l.size() > 1 ? l.size() + " bài" : "bài " + l.get(i))); t.play(l, i, Math.round(o.optDouble("currentTime", 0) * 1000)); }
                    } else {
                        State s = t.state();
                        if (s.video.isEmpty()) break;
                        int i = s.index >= 0 && s.index < l.size() && l.get(s.index).equals(s.video) ? s.index : l.indexOf(s.video);
                        if (i < 0) t.stop(); else t.update(l, i);
                    }
                    force = true;
                    break;
                }
                case "play": t.resume(); break;
                case "pause": t.pause(); break;
                case "stopVideo": t.stop(); break;
                case "next": t.next(); break;
                case "previous": t.prev(); break;
                case "seekTo": t.seek(Math.round(o.optDouble("newTime", 0) * 1000)); force = true; break;
                case "setVolume": { double v = o.optDouble("volume", -1); if ("true".equals(o.optString("muted"))) v = 0; if (v >= 0) t.setVolume((int) Math.min(100, Math.round(v))); break; }
                case "getVolume": say(volume()); break;
                case "getNowPlaying": say(now(t.state())); break;
                case "setAutoplayMode": say(msg("onAutoplayModeChanged", "autoplayMode", "UNSUPPORTED")); break;
                default: break;
            }
        }

        /** Điện thoại nào đang nối. */
        private void people(JSONObject o) throws Exception {
            Map<String, String> is = new LinkedHashMap<>();
            JSONArray a = o.optString("devices").startsWith("[") ? new JSONArray(o.optString("devices")) : new JSONArray();
            for (int i = 0; i < a.length(); i++) { JSONObject d = a.getJSONObject(i); if (d.optString("type").equals("REMOTE_CONTROL")) is.put(d.optString("id"), d.optString("name", d.optString("clientName", "điện thoại"))); }
            JSONObject ev = o.optString("connectionEventDetails").startsWith("{") ? new JSONObject(o.optString("connectionEventDetails")) : new JSONObject();
            boolean came = false;
            for (Map.Entry<String, String> e : is.entrySet()) if (!phones.containsKey(e.getKey())) { came = true; L.i("YouTube: đã nối với " + e.getValue()); }
            boolean had = !phones.isEmpty();
            phones.keySet().retainAll(is.keySet()); phones.putAll(is);
            idleAt = Net.up();
            if (came) {
                note = "";
                if (codeAt > 0 && Net.up() - codeAt < 15 * 60000 && !saved.optBoolean("linked")) put("linked", true);
                State s = t.state();
                say(msg("onHasPreviousNextChanged", "hasPrevious", s.prev, "hasNext", s.next), msg("onAutoplayModeChanged", "autoplayMode", "UNSUPPORTED"), now(s), change(s), volume());
            } else if (had && phones.isEmpty()) {
                boolean byHand = "true".equals(ev.optString("ui"));           // bấm Ngắt kết nối thì dừng; tắt app hay mất mạng thì phát tiếp
                L.i("YouTube: điện thoại đã ngắt" + (byHand ? "" : " (loa phát tiếp)"));
                if (byHand && !t.state().video.isEmpty()) t.stop();
            }
        }

        // -------------------------------------------------------------- báo trạng thái

        private volatile boolean force = false;
        private String cpn = "", cpnOf = "";
        private Map<String, Object> msg(String name, Object... kv) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("_sc", name);
            for (int i = 0; i + 1 < kv.length; i += 2) if (kv[i + 1] != null) m.put((String) kv[i], kv[i + 1]);
            return m;
        }
        private Map<String, Object> volume() { return msg("onVolumeChanged", "volume", t.volume(), "muted", false); }
        private String cpn(State s) { String k = s.video + s.index; if (!k.equals(cpnOf)) { cpnOf = k; cpn = UUID.randomUUID().toString().replace("-", "").substring(0, 16); } return cpn; }
        private Map<String, Object> now(State s) {
            if (s.video.isEmpty()) return msg("nowPlaying");
            Map<String, Object> m = msg("nowPlaying", "currentTime", s.pos / 1000.0, "duration", s.dur / 1000.0, "cpn", cpn(s), "loadedTime", s.dur / 1000.0, "videoId", s.video, "state", s.status, "seekableStartTime", 0, "seekableEndTime", s.dur / 1000.0);
            if (s.index >= 0) m.put("currentIndex", s.index);
            return m;
        }
        private Map<String, Object> change(State s) { return msg("onStateChange", "state", s.status, "currentTime", s.pos / 1000.0, "duration", s.dur / 1000.0, "loadedTime", s.dur / 1000.0, "seekableStartTime", 0, "seekableEndTime", s.dur / 1000.0, "cpn", cpn(s)); }
        @SafeVarargs private final void say(Map<String, Object>... m) { if (!closed) out.addAll(Arrays.asList(m)); }

        /** Mỗi nửa giây xem loa có gì đổi (bấm nút, nói, hết bài) thì báo điện thoại; lâu không ai dùng thì ngắt. */
        private void watch() {
            State was = new State();
            int vol = -1;
            long at = Net.up();
            while (!closed && on) {
                try {
                    Thread.sleep(500);
                    long n = Net.up();
                    State s = t.state();
                    if (!phones.isEmpty() || !s.video.isEmpty()) idleAt = n;
                    else if (n - idleAt > KEEP_MS && !saved.optBoolean("linked")) { L.i("YouTube: không ai dùng, ngắt kết nối"); close(); return; }
                    if (!ready || phones.isEmpty()) { was = s; at = n; continue; }
                    boolean song = !s.video.equals(was.video) || s.index != was.index;
                    boolean jump = was.status == PLAYING && s.status == PLAYING && Math.abs(s.pos - was.pos - (n - at)) > 2500;
                    if (song || s.status != was.status || s.dur != was.dur || force) {
                        force = false;
                        say(now(s), change(s), msg("onHasPreviousNextChanged", "hasPrevious", s.prev, "hasNext", s.next));
                    } else if (jump) say(change(s));
                    int v = t.volume();
                    if (v != vol) { if (vol >= 0) say(volume()); vol = v; }
                    was = s; at = n;
                } catch (InterruptedException e) { return;
                } catch (Throwable e) { L.e("YouTube", e); }
            }
        }

        private void sender() {
            while (!closed && on) try {
                Map<String, Object> m = out.poll(1, java.util.concurrent.TimeUnit.SECONDS);
                if (m == null) continue;
                List<Map<String, Object>> l = new ArrayList<>();
                l.add(m);
                Thread.sleep(40);                                              // gộp các tin sát nhau vào một lần gửi
                out.drainTo(l, 12);
                for (int i = 0; ; i++) try { push(l); break; } catch (IOException e) { if (i >= 2 || closed) { L.i("YouTube: không báo được trạng thái: " + e); break; } Thread.sleep(1500); }
            } catch (InterruptedException e) { return;
            } catch (Throwable e) { L.e("YouTube", e); }
        }
        private synchronized void push(List<Map<String, Object>> l) throws IOException {
            if (sid.isEmpty()) throw new IOException("chưa có phiên");
            Map<String, Object> p = new LinkedHashMap<>();
            p.put("count", l.size()); p.put("ofs", ofs);
            for (int i = 0; i < l.size(); i++) for (Map.Entry<String, Object> e : l.get(i).entrySet()) p.put("req" + i + "_" + e.getKey(), e.getValue());
            Net.Resp r = post("/bc/bind?" + form(bind("send")), p);
            if (r.code != 200) throw new IOException("mã " + r.code);
            ofs += l.size();
        }
    }
}
