package vn.r1.troly;

import android.content.Context;
import android.content.SharedPreferences;
import java.math.BigInteger;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.Arrays;
import java.util.Locale;
import org.json.JSONObject;

/**
 * Key của loa: mỗi key gắn với một mã máy, do người phát hành ký bằng khóa bí mật (tools/tao-key.html); app chỉ giữ khóa công khai nên không
 * tự tạo key được. Kiểm tra ngay trên loa, không cần Internet. Mọi loa dùng Premium 7 ngày liền theo lịch (kể cả lúc rút điện), sau đó về bản Free (gate, deny, song).
 * Dữ liệu đã lưu không bao giờ bị xóa. PUB trống = bản dựng này không dùng key, mọi thứ mở.
 */
final class Activation {
    /** Khóa công khai P-256 của người phát hành (x rồi y, 64 byte viết hex); lấy trong tools/tao-key.html. */
    static final String PUB = "d0c721bd3fbcf9b6509c78bca80c4f3f87c37c5ef075faf3f71ef93b4c18d506ca384d386a4f37975d6c9e80e9373811257569d63c0ae6f1dad8b20b73d28880";
    /** Loa của chủ app: không cần key, có thêm bảng tạo key (/chu) và đường dẫn GitHub. */
    static final String OWNER = "R1-9VCR-30J8";
    static final long TRIAL = 7 * 86400000L;                           // 7 ngày theo lịch kể từ lúc loa chạy app lần đầu
    static final long REAL = 1577836800000L + 2526 * 86400000L;        // 1/12/2026: đồng hồ loa sớm hơn mốc này là chưa chỉnh
    static final int SONGS = 5, ALARMS = 1;                            // phần cơ bản: số bài mỗi ngày, số báo thức / nhắc việc
    /** Cách liên hệ người phát hành, hiện trên trang nhập key. */
    static final String CONTACT = "https://web.facebook.com/doxuan.luc.14";
    static final String NEED = "Phần này cần key";
    /** Bị chặn vì chưa có key: trang mở bảng nhập key thay vì báo lỗi thường. */
    static final class NeedKey extends RuntimeException { NeedKey(String m) { super(m); } NeedKey() { this(NEED + "."); } }
    static final String B32 = "0123456789ABCDEFGHJKMNPQRSTVWXYZ";
    static final long DAY0 = 1577836800000L;                           // 1/1/2020: mốc đếm ngày hết hạn

    private final SharedPreferences sp;
    private final Context ctx;
    private final String pub;
    private volatile boolean valid;
    private volatile long run = 0;                                     // đã qua bao lâu kể từ lần đầu (ms)
    private volatile long start = 0;                                   // thời điểm bắt đầu; 0 = loa chưa có giờ đúng lần nào
    private long wall, upAt;
    private volatile int exp = 0;
    private volatile String code = "";

    Activation(Context c) { this(c, System.getProperty("r1.keypub", PUB)); }
    Activation(Context c, String pub) {
        ctx = c; this.pub = pub;
        sp = c.getSharedPreferences("key", Context.MODE_PRIVATE);
        if (pub.isEmpty()) return;
        try {
            JSONObject m = mark(null);                                 // gỡ app rồi cài lại: nhớ thời gian đã dùng thử và key cũ
            if (!sp.contains("run") && m.has("run")) sp.edit().putLong("run", m.optLong("run")).putLong("start", m.optLong("start")).putBoolean("lock", m.optBoolean("lock")).putString("key", m.optString("key")).putString("code", m.optString("code")).commit();
            run = sp.getLong("run", 0); start = sp.getLong("start", 0); locked = sp.getBoolean("lock", false);
        } catch (Exception e) { L.e("Key", e); }
        code();
        check(sp.getString("key", ""));
        keep();
    }

    /** Dấu nhớ ngoài app (kho cài đặt của Android), còn lại sau khi gỡ app. null = đọc. */
    private JSONObject mark(JSONObject w) {
        try {
            if (w != null) { android.provider.Settings.System.putString(ctx.getContentResolver(), "xluc_r1", w.toString()); return w; }
            String s = android.provider.Settings.System.getString(ctx.getContentResolver(), "xluc_r1");
            return s == null || !s.startsWith("{") ? new JSONObject() : new JSONObject(s);
        } catch (Throwable e) { return new JSONObject(); }
    }
    private void keep() {
        sp.edit().putLong("run", run).putLong("start", start).commit();
        try { mark(new JSONObject().put("run", run).put("start", start).put("lock", locked).put("key", sp.getString("key", "")).put("code", code)); } catch (Exception ignored) { }
    }
    /** Gọi mỗi phút. */
    void ran(long ms) { ran(ms, System.currentTimeMillis(), Net.online()); }
    /**
     * Tính 7 ngày theo lịch, kể cả lúc loa rút điện. Đồng hồ R1 sai lúc vừa cắm điện, nên chỉ tin khi có mạng, qua mốc REAL và
     * chạy đều từ lần xét trước; chưa tin được thì cộng thời gian loa chạy. Ghi lại mỗi 10 phút.
     */
    synchronized void ran(long ms, long now, boolean online) {
        long up = Net.up();
        boolean ok = online && now > REAL && wall > 0 && Math.abs(now - wall - (up - upAt)) < 5000;
        wall = now; upAt = up;
        if (pub.isEmpty() || run >= TRIAL) return;
        long b = run, s = start;
        if (ok) {
            start = start == 0 ? now - run : Math.min(start, now - run);
            run = Math.max(run, now - start);
        } else run += ms;
        if (s == 0 && start != 0 || b / 600000 != run / 600000 || run >= TRIAL) keep();
    }
    /** Luồng đang kiểm tra "loa Free dùng được gì": với riêng luồng này loa coi như chưa có key. */
    static final ThreadLocal<Boolean> AS_FREE = new ThreadLocal<>();
    private volatile long simEnd = 0;                                 // loa của chủ chạy thử như bản Free tới lúc này (Net.up)
    static final long SIM = 30 * 60000L;
    void sim(boolean on) { simEnd = on && owner() ? Net.up() + SIM : 0; if (on) sp.edit().putInt("songs", 0).commit(); }
    /** Số phút còn chạy thử bản Free; 0 = không. */
    int simLeft() { long d = simEnd - Net.up(); return simEnd == 0 || d <= 0 || !owner() ? 0 : (int) ((d + 59999) / 60000); }

    private volatile boolean locked;                                   // người phát hành khóa Premium của loa này
    boolean locked() { return locked; }
    /** Theo danh sách khóa của người phát hành; trả về true nếu vừa đổi. */
    synchronized boolean lock(boolean on) {
        if (pub.isEmpty() || on == locked) return false;
        locked = on;
        sp.edit().putBoolean("lock", on).remove("said").commit();
        keep();
        L.i(on ? "Key: người phát hành đã khóa Premium trên loa này" : "Key: người phát hành đã mở lại Premium");
        return true;
    }
    /** Dấu của một mã máy trong danh sách khóa công khai: không đọc ngược ra mã được ngay. */
    static String tag(String code) {
        try { return Devices.hex(MessageDigest.getInstance("SHA-256").digest(("khoa|" + code).getBytes("UTF-8")), 0, 8).toLowerCase(Locale.US); } catch (Exception e) { return ""; }
    }

    boolean trial() { return !pub.isEmpty() && !owner() && !locked && !keyed() && run < TRIAL; }
    int daysLeft() { return trial() ? (int) ((TRIAL - run + 86399999) / 86400000) : 0; }
    private boolean keyed() { return !locked && valid && !expired(exp, System.currentTimeMillis()); }

    /** Lúc hết bản Premium (ms); 0 = không hết, chưa biết hoặc đang là bản Free. */
    long end() {
        if (pub.isEmpty() || owner()) return 0;
        if (keyed()) return exp > 0 ? DAY0 + (exp + 1) * 86400000L : 0;
        return trial() && start > 0 ? start + TRIAL : 0;
    }
    /** Số ngày Premium còn lại; 999 = không giới hạn. */
    private int left(long now) { return keyed() ? exp > 0 ? (int) Math.min(999, (end() - now + 86399999) / 86400000) : 999 : daysLeft(); }

    /** Mục "Hết bản Premium" tự có trong lịch, null nếu không có ngày hết. */
    Notes.Note note(java.util.TimeZone tz) {
        long e = end();
        if (e == 0) return null;
        Notes.Note n = new Notes.Note();
        n.id = -1; n.sys = true; n.color = "orange";
        n.title = "Hết bản Premium";
        n.text = "Nhập key để dùng tiếp đủ tính năng. Chưa có key thì loa chuyển sang bản Free, dữ liệu vẫn còn.";
        if (keyed()) n.date = Days.today(e - 86400000L, java.util.TimeZone.getTimeZone("UTC"));      // key ghi ngày cuối còn dùng được
        else { n.date = Days.today(e, tz); n.time = Timers.minutes(e, tz); }
        return n;
    }

    /** Câu nhắc cần đọc lúc này (mỗi mốc một lần), null nếu không có. */
    String remind() {
        if (pub.isEmpty() || owner()) return null;
        if (locked) return sp.getInt("said", 99) == -2 ? null : "Người phát hành app đã khóa bản Premium trên loa này. Loa vẫn dùng được bản Free.";
        if (valid && !keyed()) return sp.getInt("said", 99) == -1 ? null : "Key của loa đã hết hạn, loa chuyển sang bản Free.";
        int d = left(System.currentTimeMillis());
        return d > 2 || sp.getInt("said", 99) <= d ? null : d > 0 ? "Bản Premium của loa còn " + d + " ngày. Muốn dùng tiếp đủ tính năng thì nhập key trên trang của loa."
                : "Đã hết 7 ngày dùng bản Premium, loa chuyển sang bản Free. Muốn mở đủ thì nhập key trên trang của loa.";
    }
    void reminded() { sp.edit().putInt("said", locked ? -2 : valid && !keyed() ? -1 : left(System.currentTimeMillis())).commit(); }

    /** Loa chủ app. Bị khóa từ web quản lý thì thôi là loa chủ (mất bảng /chu, về bản Free) cho tới khi mở lại. */
    boolean owner() { return !pub.isEmpty() && OWNER.equals(code) && !locked; }
    boolean dormant() { return pub.isEmpty(); }
    /** Mở đủ tính năng không. */
    boolean on() { return AS_FREE.get() == null && (pub.isEmpty() || (owner() ? simLeft() == 0 : !locked && (keyed() || run < TRIAL))); }
    static boolean expired(int exp, long now) { return exp > 0 && now > DAY0 + (exp + 1) * 86400000L; }      // đồng hồ loa chưa chỉnh (20/01) thì coi như còn hạn

    // ------------------------------------------------------------------ mã máy

    /** R1-XXXX-XXXX; rỗng khi loa chưa bật WiFi lần nào. Không để lộ địa chỉ MAC. */
    synchronized String code() {
        if (code.isEmpty()) code = sp.getString("code", "");
        String m = Net.hotspot ? "" : mac();
        // lúc tự phát WiFi vài loa đổi địa chỉ (bật bit "tự đặt"): giữ mã đã biết
        if (!m.isEmpty() && (code.isEmpty() || "26AE".indexOf(m.charAt(1)) < 0)) {
            String c = codeOf(m);
            if (!c.equals(code)) { code = c; sp.edit().putString("code", c).apply(); }
        }
        return code;
    }
    static String codeOf(String id) {
        try {
            byte[] h = MessageDigest.getInstance("SHA-256").digest(("xluc-r1|" + id.toUpperCase(Locale.US)).getBytes("UTF-8"));
            String s = enc(Arrays.copyOf(h, 5));
            return "R1-" + s.substring(0, 4) + "-" + s.substring(4);
        } catch (Exception e) { return ""; }
    }
    private String mac() {
        String m = null;
        try { m = ((android.net.wifi.WifiManager) ctx.getApplicationContext().getSystemService(Context.WIFI_SERVICE)).getConnectionInfo().getMacAddress(); } catch (Throwable ignored) { }
        if (good(m)) return m.toUpperCase(Locale.US);
        try { java.net.NetworkInterface n = java.net.NetworkInterface.getByName("wlan0"); byte[] b = n == null ? null : n.getHardwareAddress(); if (b != null && b.length == 6) { m = Devices.hex(b, 0, 6).replaceAll("(..)(?!$)", "$1:"); if (good(m)) return m; } if (n != null) return ""; } catch (Throwable ignored) { }
        // không có chip WiFi (máy ảo, loa cắm dây): dùng mã của Android
        try { if (!new java.io.File("/sys/class/net/wlan0").exists() && !ctx.getPackageManager().hasSystemFeature("android.hardware.wifi")) { String a = android.provider.Settings.Secure.getString(ctx.getContentResolver(), "android_id"); if (a != null && a.length() > 4) return "A0" + a; } } catch (Throwable ignored) { }
        return "";
    }
    static boolean good(String m) { return m != null && m.matches("(?i)([0-9a-f]{2}:){5}[0-9a-f]{2}") && !m.startsWith("00:00:00:00") && !m.equals("02:00:00:00:00:00"); }

    // ------------------------------------------------------------------ key

    /** Chữ và số không gây nhầm (không có I, L, O, U). */
    static String enc(byte[] b) {
        StringBuilder s = new StringBuilder();
        int n = 0, k = 0;
        for (byte x : b) { n = n << 8 | x & 255; k += 8; while (k >= 5) { k -= 5; s.append(B32.charAt(n >> k & 31)); } n &= (1 << k) - 1; }
        if (k > 0) s.append(B32.charAt(n << 5 - k & 31));
        return s.toString();
    }
    static byte[] dec(String s) {
        java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
        int n = 0, k = 0;
        for (char c : s.toUpperCase(Locale.US).replace('O', '0').replace('I', '1').replace('L', '1').toCharArray()) {
            int x = B32.indexOf(c);
            if (x < 0) continue;
            n = n << 5 | x; k += 5;
            if (k >= 8) { k -= 8; o.write(n >> k); n &= (1 << k) - 1; }
        }
        return o.toByteArray();
    }

    /** Số ngày hết hạn (0 = vĩnh viễn) nếu key đúng cho mã máy này; -1 nếu sai. Key = loại (1 byte), hạn (2 byte), chữ ký r|s (64 byte). */
    static int verify(String pub, String code, String key) {
        try {
            // cả tin nhắn dán vào cũng được: lấy đoạn sau "KEY"
            int at = key.toUpperCase(Locale.US).lastIndexOf("KEY:");
            byte[] b = dec(at >= 0 ? key.substring(at + 4) : key);
            if (b.length != 67 || code.isEmpty() || b[0] != 1) return -1;
            int exp = (b[1] & 255) << 8 | b[2] & 255;
            byte[] xy = Devices.unhex(pub);
            PublicKey p = KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(Tuya.join(Devices.unhex("3059301306072a8648ce3d020106082a8648ce3d03010703420004"), xy)));
            byte[] r = new BigInteger(1, Arrays.copyOfRange(b, 3, 35)).toByteArray(), s = new BigInteger(1, Arrays.copyOfRange(b, 35, 67)).toByteArray();
            byte[] der = Tuya.join(new byte[]{0x30, (byte) (4 + r.length + s.length), 2, (byte) r.length}, r, new byte[]{2, (byte) s.length}, s);
            Signature g = Signature.getInstance("SHA256withECDSA");
            g.initVerify(p);
            g.update(("XLUC-R1|" + code + "|1|" + exp).getBytes("UTF-8"));
            return g.verify(der) ? exp : -1;
        } catch (Exception e) { return -1; }
    }
    private boolean check(String key) { int e = key.isEmpty() ? -1 : verify(pub, code(), key); valid = e >= 0; exp = Math.max(0, e); return valid; }

    /** Nhập key; sai thì giữ key cũ và báo vì sao. */
    synchronized void enter(String key) throws Exception {
        if (dormant()) throw new Exception("Bản này không cần key");
        if (code().isEmpty()) throw new Exception("Loa chưa có mã máy, nối WiFi trước đã");
        if (locked()) throw new Exception("Người phát hành đã khóa Premium trên loa này. Hãy liên hệ để được mở lại");
        int e = verify(pub, code, key);
        if (e < 0) throw new Exception(dec(key).length < 60 ? "Key bị thiếu, hãy chép đủ cả đoạn" : "Key không đúng, hoặc là key của loa khác. Mã máy này là " + code);
        if (expired(e, System.currentTimeMillis())) throw new Exception("Key này đã hết hạn");
        sp.edit().putString("key", key.trim()).commit();
        valid = true; exp = e;
        sp.edit().remove("said").commit();
        keep();
        L.i("Key: đã nhận, loa mở đủ tính năng");
    }

    /** Key người phát hành gửi thẳng tới loa; vẫn kiểm tra chữ ký như key nhập tay. null = loa đang có key dùng lâu hơn. */
    synchronized String gift(String key) {
        int e = verify(pub, code(), key);
        if (e >= 0 && valid && !expired(exp, System.currentTimeMillis()) && (exp == 0 || e != 0 && e <= exp)) return null;
        try { enter(key); return "Người phát hành vừa gửi key, loa đã mở đủ tính năng Premium. Chúc bạn dùng loa vui vẻ!"; }
        catch (Exception x) { return "Người phát hành gửi key nhưng loa chưa nhận được. " + x.getMessage() + "."; }
    }

    JSONObject json() throws Exception {
        boolean late = valid && !locked && expired(exp, System.currentTimeMillis());
        return new JSONObject().put("ok", true).put("used", !dormant()).put("on", on()).put("valid", valid && !late && !locked).put("code", dormant() ? "" : code())
                .put("until", valid && exp > 0 ? DAY0 + exp * 86400000L : 0).put("late", late).put("trial", trial()).put("left", daysLeft()).put("end", end()).put("songs", on() ? -1 : songsLeft()).put("max", SONGS).put("contact", CONTACT).put("locked", locked()).put("sim", simLeft()).put("owner", owner()).put("report", !Report.URL.isEmpty());
    }

    // ------------------------------------------------------------------ phần cần key

    /** Giá trị cài đặt thật sự dùng khi chưa có key; cài đặt đã lưu vẫn giữ nguyên, có key là dùng lại. */
    static String gate(String k, String v) {
        switch (k) {
            case "dlnaYt": case "dlnaAir": case "dlnaOn": case "eqOn": return "false";
            case "mode": return "xiaozhi";
            case "haUrl": case "haToken": case "mqttHost": case "musicServer": return "";
            case "alarmSound": return "chime";
            case "remindSound": return "soft";
            case "bgImage": return "0";
            case "ledFx": return "solid";
            case "ledPal": return "custom";
            case "rimFx": return "auto";
            case "ledShuffle": return "0";
            case "ledPlayFx": return "";
            case "bgTheme": return "none";
            case "uiStyle": return v.equals("loa") || v.equals("to") ? v : "";
            default: return v;
        }
    }

    // ---- nhạc: phần cơ bản nghe từng bài, mỗi ngày vài bài; radio VOV không tính
    static boolean radio(Music.Item it) { return it.q.startsWith("radio:"); }
    /** Số bài đã nghe hôm nay. Đồng hồ lùi (vừa cắm điện, còn 20/01) thì vẫn tính là ngày cũ. */
    static int[] today(int day, int last, int n) { return day > last ? new int[]{day, 0} : new int[]{last, n}; }
    private int[] songs() { return today(Days.today(System.currentTimeMillis(), java.util.TimeZone.getTimeZone("Asia/Ho_Chi_Minh")), sp.getInt("day", 0), sp.getInt("songs", 0)); }
    int songsLeft() { return Math.max(0, SONGS - songs()[1]); }
    synchronized void played(Music.Item it) { if (on() || radio(it)) return; int[] d = songs(); sp.edit().putInt("day", d[0]).putInt("songs", d[1] + 1).commit(); }
    /** Vì sao chưa phát được bài này; null = được. */
    String song(Music.Item it) {
        if (on()) return null;
        if (radio(it)) return Music.vovUrl(it.q.substring(6)) != null ? null : "Chưa có key thì loa chỉ mở được các kênh VOV.";
        return songsLeft() > 0 ? null : "Hôm nay đã nghe hết " + SONGS + " bài của bản Free. Nhập key trên trang của loa để nghe không giới hạn.";
    }

    /** Lệnh từ trang điều khiển cần key không. Xem, dừng, xóa thì luôn được. */
    static boolean needs(String api, String act, boolean isNew) {
        switch (api) {
            case "sleep": return act.matches("start|play|set");
            case "notes": return act.equals("save");
            case "playlists": return act.matches("save|import|play|resume");
            case "fav": return act.matches("add|toggle|play");
            case "devices": return act.matches("set|lights|key|tuya");
            case "bgm": return !act.matches("stop|get");
            case "playitem": return isNew;                              // thêm vào danh sách chờ
            case "eq": return isNew;
            case "ytcode": case "hatest": case "alarmtest": case "musiccheck": case "models": return true;
            default: return false;
        }
    }
}
