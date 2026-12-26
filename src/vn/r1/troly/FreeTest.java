package vn.r1.troly;

import java.net.HttpURLConnection;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Loa của chủ app tự kiểm tra: loa bản Free dùng được gì, phần cần key có bị chặn đúng không.
 * Mọi bước chạy ở một luồng được coi là "loa Free" (Activation.AS_FREE), nên không đổi gì với người đang dùng loa và không phát ra tiếng.
 */
final class FreeTest {
    private final TroLyService svc;
    private final WebServer web;
    private JSONArray list = new JSONArray();
    private volatile boolean running;
    private volatile long at;

    FreeTest(TroLyService svc, WebServer web) { this.svc = svc; this.web = web; }

    interface Check { String run() throws Exception; }                 // trả lời câu mô tả; ném lỗi = hỏng

    synchronized JSONObject json() throws Exception {
        return new JSONObject().put("ok", true).put("running", running).put("at", at).put("list", new JSONArray(list.toString())).put("sim", svc.key.simLeft());
    }

    synchronized void start() {
        if (running) return;
        running = true; list = new JSONArray();
        Thread t = new Thread(new Runnable() { @Override public void run() {
            Activation.AS_FREE.set(true);
            try { all(); } catch (Throwable e) { L.e("Kiểm tra bản Free", e); } finally { Activation.AS_FREE.remove(); at = System.currentTimeMillis(); running = false; }
        } }, "free-test");
        t.setDaemon(true);
        t.start();
    }

    private void step(String group, String name, Check c) {
        boolean ok = true; String t;
        try { t = c.run(); } catch (Throwable e) { ok = false; t = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage(); }
        synchronized (this) { try { list.put(new JSONObject().put("g", group).put("n", name).put("ok", ok).put("t", t)); } catch (Exception ignored) { } }
        if (!ok) L.i("Kiểm tra bản Free: " + name + " chưa ổn (" + t + ")");
    }

    private static int code(String url, String range) throws Exception {
        HttpURLConnection c = Net.open(url, "GET");
        c.setConnectTimeout(10000); c.setReadTimeout(30000);
        if (range != null) c.setRequestProperty("Range", range);
        try { int r = c.getResponseCode(); if (r < 400) c.getInputStream().read(); return r; } finally { c.disconnect(); }
    }

    private void all() {
        final Activation key = svc.key;
        // ---- phần bản Free phải dùng được
        step("free", "Trợ lý Xiaozhi", new Check() { @Override public String run() throws Exception {
            if (!svc.cfg.s("mode").equals("xiaozhi")) throw new Exception("Chưa chuyển về Xiaozhi");
            if (!"xiaozhi".equals(svc.cfg.raw("mode"))) return "Loa Free luôn dùng Xiaozhi. Loa này đang chọn trợ lý khác nên chưa thử nói chuyện";
            if (!svc.xiaozhi.activationCode.isEmpty()) throw new Exception("Loa chưa kích hoạt Xiaozhi");
            return "Trạng thái: " + svc.xiaozhi.status;
        } });
        step("free", "Mở nhạc YouTube", new Check() { @Override public String run() throws Exception {
            java.util.List<Music.Item> l = svc.music.resolve("nhạc không lời thư giãn");
            Music.Item it = l.get(0);
            int c = code(it.url, "bytes=1200000-1200999");             // YouTube hay chặn sau khoảng 1 MB đầu
            if (c != 206 && c != 200 && c != 416) throw new Exception("Tìm được bài nhưng tải tiếp giữa bài bị từ chối (" + c + ")");
            return "Tìm và tải được qua đoạn đầu: " + it.title;
        } });
        step("free", "Giới hạn " + Activation.SONGS + " bài mỗi ngày", new Check() { @Override public String run() {
            return "Hôm nay loa này còn " + key.songsLeft() + " bài nếu là bản Free";
        } });
        for (final String s : new String[]{"VOV1", "VOV2", "VOV3", "VOV Giao thông"}) step("free", "Đài " + s, new Check() { @Override public String run() throws Exception {
            String no = key.song(new Music.Item(s, "radio: " + s, null));
            if (no != null) throw new Exception("Bị chặn nhầm: " + no);
            int c = code(Music.vovUrl(s), null);
            if (c != 200) throw new Exception("Đài trả về " + c);
            return "Mở được";
        } });
        step("free", "Thời tiết", new Check() { @Override public String run() throws Exception {
            String a = svc.weather.answer("", 0, false);
            if (a.startsWith("Xin lỗi")) throw new Exception(a);
            return a;
        } });
        step("free", "Giờ, ngày âm", new Check() { @Override public String run() {
            long now = System.currentTimeMillis();
            return Lunar.time(now, svc.tz()) + " " + Lunar.lunar(now, svc.tz(), 0);
        } });
        step("free", "Báo thức", new Check() { @Override public String run() {
            try { svc.allowAlarm(); return "Đặt được, tối đa " + Activation.ALARMS + " cái"; }
            catch (Activation.NeedKey e) { return "Loa này đã có báo thức nên không đặt thêm được, đúng giới hạn " + Activation.ALARMS + " cái. Cái đã đặt vẫn kêu"; }
        } });
        step("free", "Bluetooth", new Check() { @Override public String run() throws Exception {
            if (android.bluetooth.BluetoothAdapter.getDefaultAdapter() == null) throw new Exception("Loa không có Bluetooth");
            return "Trạng thái: " + svc.bt.status;
        } });
        step("free", "Đèn một màu", new Check() { @Override public String run() throws Exception {
            if (!svc.cfg.s("ledFx").equals("solid")) throw new Exception("Vẫn còn hiệu ứng " + svc.cfg.s("ledFx"));
            return "Đèn về một màu";
        } });
        // ---- phần cần key phải bị chặn
        lock("Trợ lý Claude, AI khác", new Check() { @Override public String run() { return Activation.gate("mode", "claude").equals("xiaozhi") && Activation.gate("mode", "openai").equals("xiaozhi") ? null : "vẫn chọn được"; } });
        lock("Thêm ghi chú vào lịch", api("notes", "save"));
        lock("Danh sách phát", api("playlists", "save"));
        lock("Bài yêu thích", api("fav", "add"));
        lock("Điều khiển thiết bị trong nhà", api("devices", "set"));
        lock("Chế độ ngủ", new Check() { @Override public String run() { return Activation.needs("sleep", "start", false) ? null : "vẫn mở được"; } });
        lock("Nhạc nền", new Check() { @Override public String run() { return Activation.needs("bgm", "play", false) ? null : "vẫn mở được"; } });
        lock("Danh sách chờ", new Check() { @Override public String run() { return Activation.needs("playitem", "", true) ? null : "vẫn thêm được"; } });
        lock("Đài ngoài VOV", new Check() { @Override public String run() { return key.song(new Music.Item("Joy", "radio: Joy FM", null)) != null ? null : "vẫn mở được"; } });
        lock("YouTube, AirPlay, DLNA từ điện thoại", new Check() { @Override public String run() { return svc.cfg.b("dlnaYt") || svc.cfg.b("dlnaAir") || svc.cfg.b("dlnaOn") ? "vẫn bật" : null; } });
        lock("Home Assistant", new Check() { @Override public String run() { return svc.cfg.s("haUrl").isEmpty() && svc.cfg.s("mqttHost").isEmpty() ? null : "vẫn nối"; } });
        lock("Chỉnh âm, hiệu ứng đèn, hình nền", new Check() { @Override public String run() { return !svc.cfg.b("eqOn") && svc.cfg.s("ledFx").equals("solid") && svc.cfg.s("bgTheme").equals("none") ? null : "vẫn đổi được"; } });
        lock("Kiểu giao diện Premium", new Check() { @Override public String run() { return Activation.gate("uiStyle", "pixel").isEmpty() ? null : "vẫn dùng được"; } });
    }

    /** c trả về null = bị chặn đúng. */
    private void lock(String name, final Check c) {
        step("lock", name, new Check() { @Override public String run() throws Exception {
            String bad = c.run();
            if (bad != null) throw new Exception("Chưa khóa: " + bad);
            return "Đã khóa đúng";
        } });
    }

    /** Gọi thật đường trang điều khiển dùng; dữ liệu trống nên có lọt qua cũng không đổi gì. */
    private Check api(final String name, final String act) {
        return new Check() { @Override public String run() {
            try { web.api(name, new JSONObject().put("action", act)); return "gọi được"; }
            catch (Activation.NeedKey e) { return null; }
            catch (Exception e) { return "không chặn (" + e.getMessage() + ")"; }
        } };
    }
}
