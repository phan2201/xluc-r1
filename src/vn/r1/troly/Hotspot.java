package vn.r1.troly;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.wifi.WifiConfiguration;
import android.net.wifi.WifiManager;
import java.io.BufferedReader;
import java.io.FileReader;

/**
 * Loa mất mạng thì tự phát WiFi riêng: nối điện thoại vào, mở trang của loa, chọn WiFi nhà và nhập mật khẩu.
 * Chip WiFi của R1 không vừa phát vừa bắt được, nên cứ phát vài phút lại nghỉ một lúc để tự nối lại WiFi cũ
 * (trường hợp cục phát WiFi vừa có điện lại). Android 5.1 không mở hàm phát WiFi: gọi qua phản chiếu.
 */
final class Hotspot {
    // ------------------------------------------------------------------ khi nào phát (thuần, kiểm thử được)

    static final class Plan {
        static final long LOST = 3 * 60000L, FRESH = 45000L, ON = 5 * 60000L, IDLE = 3 * 60000L, REST = 80000L, FAIL = 10 * 60000L;
        enum Do { NONE, START, STOP }
        private long lostAt = -1, onAt = -1, restAt = -1, failAt = -1;
        boolean told = false;                       // đã nói hướng dẫn trong lần mất mạng này

        /** on = loa đang phát; saved = có WiFi đã lưu; used = lần cuối điện thoại dùng trang (0 = chưa). */
        Do tick(long now, boolean auto, boolean online, boolean on, boolean saved, long used) {
            if (online) { lostAt = restAt = failAt = -1; onAt = -1; told = false; return Do.NONE; }
            if (lostAt < 0) lostAt = now;
            if (on) {
                if (onAt < 0) onAt = now;
                if (!saved && auto) return Do.NONE;                              // chưa có WiFi nào để thử lại: phát hoài
                if (now - Math.max(onAt, used) < (used > onAt ? IDLE : ON)) return Do.NONE;
                onAt = -1; restAt = now;
                return Do.STOP;
            }
            onAt = -1;
            if (!auto) return Do.NONE;
            if (failAt >= 0 && now - failAt < FAIL) return Do.NONE;
            if (restAt >= 0) { if (now - restAt < REST) return Do.NONE; }
            else if (now - lostAt < (saved ? LOST : FRESH)) return Do.NONE;
            return Do.START;
        }
        void failed(long now) { failAt = now; }
        void started(long now) { onAt = now; failAt = -1; }
    }

    static final String NAME = "XLUC-R1", PASS = "12345678";

    static String cleanName(String n) {
        n = n == null ? "" : n.trim();
        while (n.getBytes(java.nio.charset.Charset.forName("UTF-8")).length > 32) n = n.substring(0, n.length() - 1);
        return n.isEmpty() ? NAME : n;
    }
    /** WPA2 đòi 8–63 ký tự ASCII; sai thì dùng mật khẩu mặc định. */
    static String cleanPass(String p) { return p != null && p.matches("[\\x20-\\x7e]{8,63}") ? p : PASS; }

    /** Các câu loa phải đọc được khi không có mạng. */
    static java.util.Map<String, String> lines(String name, String pass) {
        java.util.Map<String, String> m = new java.util.LinkedHashMap<>();
        boolean std = NAME.equals(name) && PASS.equals(pass);
        m.put(std ? "ap-mac-dinh" : "ap-rieng", "Loa chưa có mạng. Trên điện thoại, bạn mở cài đặt WiFi, chọn mạng tên " + (NAME.equals(name) ? "X, L, U, C, gạch ngang, R, 1" : name) + (PASS.equals(pass) ? ". Mật khẩu là: 1, 2, 3, 4, 5, 6, 7, 8." : ", rồi nhập mật khẩu bạn đã đặt."));     // mật khẩu riêng không gửi cho Google đọc
        m.put("ap-dia-chi", "Sau đó mở trình duyệt, vào địa chỉ: 1, 9, 2, chấm, 1, 6, 8, chấm, 4, 3, chấm, 1, hai chấm, 8, 0, 8, 0.");
        m.put("ap-duoc", "Loa đã vào được WiFi.");
        m.put("ap-khong", "Loa chưa vào được mạng đó. Bạn kiểm tra lại mật khẩu rồi thử lại nhé.");
        m.put("ap-tat", "Loa đã tắt WiFi riêng.");
        return m;
    }

    private void say(String key) {
        String t = lines(cleanName(svc.cfg.s("apName")), cleanPass(svc.cfg.s("apPass"))).get(key);
        if (t != null) svc.speaker.clip(key, t);
    }

    private long prepAt = 0;
    /** Còn mạng thì tải sẵn giọng đọc hướng dẫn (chỉ tải câu chưa có). */
    private void prepare() {
        long now = System.currentTimeMillis();
        if (now < prepAt || !Net.online()) return;
        prepAt = now + 5 * 60000L;
        try { for (java.util.Map.Entry<String, String> e : lines(cleanName(svc.cfg.s("apName")), cleanPass(svc.cfg.s("apPass"))).entrySet()) svc.speaker.prepare(e.getKey(), e.getValue()); }
        catch (Exception e) { prepAt = now + 60 * 60000L; }
    }

    // ------------------------------------------------------------------ Android

    private final TroLyService svc;
    private final WifiManager wm;
    private final SharedPreferences sp;
    final Plan plan = new Plan();
    volatile boolean on = false;
    private volatile boolean working = false;
    volatile String note = "";
    volatile long used = 0;                              // lần cuối có điện thoại nối vào WiFi của loa mở trang

    Hotspot(TroLyService svc) {
        this.svc = svc;
        wm = (WifiManager) svc.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        sp = svc.getSharedPreferences("hotspot", Context.MODE_PRIVATE);
    }

    /** Thay phần phát WiFi của Android khi kiểm thử. */
    interface Radio { int state(); boolean set(WifiConfiguration c, boolean enable); }
    static volatile Radio radio;

    private int state() { Radio r = radio; if (r != null) return r.state(); try { return (Integer) wm.getClass().getMethod("getWifiApState").invoke(wm); } catch (Throwable e) { return 11; } }
    private boolean set(WifiConfiguration c, boolean enable) throws Exception { Radio r = radio; if (r != null) return r.set(c, enable); return (Boolean) wm.getClass().getMethod("setWifiApEnabled", WifiConfiguration.class, boolean.class).invoke(wm, c, enable); }

    /** Loa đã từng vào WiFi nào chưa (WiFi đang tắt thì Android trả danh sách rỗng nên phải tự nhớ). */
    private boolean saved() {
        if (sp.getBoolean("had", false)) return true;
        boolean h = Net.online();
        try { h |= !wm.getConfiguredNetworks().isEmpty(); } catch (Throwable ignored) { }
        if (h) sp.edit().putBoolean("had", true).apply();
        return h;
    }

    /** App bị tắt giữa lúc đang phát: trả WiFi về bình thường. */
    void recover() {
        if (!sp.getBoolean("on", false)) return;
        L.i("Loa phát WiFi: lần trước chưa tắt, trả WiFi về bình thường");
        on = true;
        off();
    }

    void loop() {
        try { recover(); } catch (Throwable e) { L.e("Loa phát WiFi", e); }
        while (svc.running) {
            try {
                Thread.sleep(5000);
                if (working || svc.wifi.busy()) continue;
                if (!on) prepare();
                if (on && state() != 13) { L.i("Loa phát WiFi: Android đã tắt"); off(); }
                if (!on && state() != 11 && state() != 14) continue;               // trợ lý gốc đang phát WiFi để cài: đừng chen vào
                Plan.Do d = plan.tick(System.currentTimeMillis(), svc.cfg.b("apAuto"), Net.online(), on, saved(), Math.max(used, guests() ? System.currentTimeMillis() - Plan.IDLE + 20000 : 0));
                if (d == Plan.Do.START) start(false);
                else if (d == Plan.Do.STOP) { L.i("Loa phát WiFi: nghỉ một lúc để thử lại WiFi cũ"); working = true; try { off(); } finally { working = false; } }
            } catch (InterruptedException e) { return;
            } catch (Throwable e) { L.e("Loa phát WiFi", e); }
        }
    }

    /** Có máy nào đang nối vào WiFi của loa. */
    private boolean guests() {
        if (!on) return false;
        try (BufferedReader r = new BufferedReader(new FileReader("/proc/net/arp"))) {
            for (String l; (l = r.readLine()) != null; ) if (l.startsWith("192.168.43.") && !l.contains("00:00:00:00:00:00")) return true;
        } catch (Exception ignored) { }
        return false;
    }

    /** Bấm trên trang hoặc nhấn nút 4 lần: đang phát thì tắt, chưa thì phát. */
    void toggle() {
        if (working || svc.wifi.busy()) return;
        final boolean was = on;
        new Thread(new Runnable() { @Override public void run() {
            try {
                if (!was) { start(true); return; }
                working = true;
                try { off(); } finally { working = false; }
                say("ap-tat");
            } catch (Throwable e) { L.e("Loa phát WiFi", e); }
        } }, "hotspot").start();
    }

    private void start(boolean byHand) {
        working = true;
        try { up(); plan.started(System.currentTimeMillis()); }
        catch (Throwable e) {
            note = "Loa không phát được WiFi: " + (e.getCause() != null ? e.getCause() : e).getMessage();
            L.e("Loa phát WiFi", e);
            plan.failed(System.currentTimeMillis());
            try { off(); } catch (Throwable ignored) { }
            if (byHand) svc.speaker.beep(false);
            return;
        } finally { working = false; }
        int h = java.util.Calendar.getInstance(svc.tz()).get(java.util.Calendar.HOUR_OF_DAY);
        if (byHand || !plan.told && h >= 7 && h < 22 && !svc.isBusy() && !svc.ringing && !svc.sleep.on() && !svc.sleep.mode()) { plan.told = true; guide(); }
    }

    /** Giọng thu sẵn (không cần mạng): tên WiFi, mật khẩu, địa chỉ trang. */
    private void guide() {
        say("ap-mac-dinh"); say("ap-rieng");                            // chỉ một trong hai câu có trong danh sách
        if (on && "192.168.43.1".equals(Net.ip()) && WebServer.port == 8080) say("ap-dia-chi");
    }

    private void up() throws Exception {
        try { if (wm.isWifiEnabled()) svc.wifi.remember(); } catch (Throwable ignored) { }           // lúc phát không quét được: quét trước
        Net.hotspot = true;
        sp.edit().putBoolean("on", true).commit();
        on = true;
        used = 0;
        wm.setWifiEnabled(false);
        for (int i = 0; i < 20 && wm.getWifiState() != WifiManager.WIFI_STATE_DISABLED; i++) Thread.sleep(500);
        WifiConfiguration c = new WifiConfiguration();
        c.SSID = cleanName(svc.cfg.s("apName"));                                                     // phát WiFi thì tên không có ngoặc kép
        c.preSharedKey = cleanPass(svc.cfg.s("apPass"));
        c.allowedAuthAlgorithms.set(WifiConfiguration.AuthAlgorithm.OPEN);
        c.allowedKeyManagement.set(4);                                                               // WPA2_PSK (hằng số ẩn)
        if (!set(c, true)) throw new Exception("Android từ chối");
        for (int i = 0; i < 40 && state() != 13; i++) { if (state() == 14) throw new Exception("chip WiFi báo lỗi"); Thread.sleep(500); }
        if (state() != 13) throw new Exception("chờ quá lâu");
        for (int i = 0; i < 24 && Net.NO_IP.equals(Net.ip()); i++) Thread.sleep(500);
        if (Net.NO_IP.equals(Net.ip())) throw new Exception("đã phát nhưng Android không cấp địa chỉ");
        note = "Đang phát “" + c.SSID + "”, trang của loa: http://" + Net.ip() + ":" + WebServer.port;
        L.i("Loa phát WiFi: " + note);
    }

    /** Tắt phát, bật lại WiFi thường và cho phép mọi mạng đã lưu tự nối. */
    private void off() {
        try { set(null, false); for (int i = 0; i < 20 && state() != 11 && state() != 14; i++) Thread.sleep(500); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        catch (Throwable e) { L.i("Loa phát WiFi: không tắt được (" + e + ")"); }
        on = false;
        Net.hotspot = false;
        wm.setWifiEnabled(true);
        try { for (int i = 0; i < 24 && !wm.isWifiEnabled(); i++) Thread.sleep(500); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        svc.wifi.enableAll();
        sp.edit().putBoolean("on", false).commit();
        if (note.startsWith("Đang phát")) note = "";
    }

    /** Điện thoại đang nối WiFi của loa chọn WiFi nhà: tắt phát, vào thử; không được thì phát lại để nhập lại. */
    void join(final String ssid, final String pass, final String sec) throws Exception {
        Wifi.check(ssid, pass, sec);
        if (working) throw new Exception("Loa đang chuyển WiFi, đợi chút");
        working = true;
        new Thread(new Runnable() { @Override public void run() {
            boolean ok = false;
            try {
                Thread.sleep(1500);                                                                  // để điện thoại nhận xong câu trả lời
                off();
                svc.wifi.connect(ssid, pass, sec);
                for (int i = 0; i < 60 && svc.wifi.busy(); i++) Thread.sleep(1000);
                ok = svc.wifi.joined;
                svc.wifi.enableAll();
                note = ok ? "" : "Chưa vào được “" + ssid + "”: sai mật khẩu hoặc sóng yếu. Chọn lại nhé.";
            } catch (Throwable e) { note = "Lỗi kết nối: " + e.getMessage(); L.e("Loa phát WiFi", e); }
            String keep = note;
            if (!ok) { try { up(); plan.started(System.currentTimeMillis()); } catch (Throwable e) { L.e("Loa phát WiFi", e); plan.failed(System.currentTimeMillis()); try { off(); } catch (Throwable ignored) { } } note = keep; }
            working = false;
            say(ok ? "ap-duoc" : "ap-khong");
        } }, "hotspot-join").start();
    }
}
