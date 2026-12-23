package vn.r1.troly;

import android.content.SharedPreferences;
import java.util.Calendar;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Bộ điều khiển đèn: chọn cảnh (nền / nghe / nghĩ / nói / báo thức…), vẽ bằng LedArt ~30 hình / giây, chuyển cảnh mờ dần, rồi gửi ra đèn.
 * Đường ra: ghi thẳng (ROM cho phép) → tiến trình quyền shell (KeyHelper) → mã 7 màu của msgcenter (đường lùi).
 */
final class Lights {
    private final TroLyService svc;
    private final Cfg cfg;
    private final LedEar ears = new LedEar();
    private final SharedPreferences sp;

    private LedPort direct;                       // ghi thẳng từ app
    private volatile boolean viaHelper, linked;
    private volatile String why = "đang chờ tiến trình đèn";
    private volatile int inFlight = 0, costUs = 0;
    private volatile long sentAt = 0, pixelSince = 0, startedAt;
    private volatile boolean wantFull = true;
    private volatile int fps = 0;

    private volatile long volAt = 0, pressAt = 0, testUntil = 0;
    private volatile int volPct = -1, skip = 0;

    Lights(TroLyService svc) {
        this.svc = svc;
        this.cfg = svc.cfg;
        sp = svc.getSharedPreferences("led", android.content.Context.MODE_PRIVATE);
        startedAt = System.currentTimeMillis();
    }

    // ------------------------------------------------------------------ đường ra đèn

    boolean pixel() { return direct != null || viaHelper; }

    /** Lần trước vừa mở điều khiển từng bóng thì loa khởi động lại: coi như loa này không chịu được, thôi không dùng nữa. */
    static boolean crashed(boolean safe, long tryAt, long bootAt) { return !safe && tryAt > 0 && bootAt > tryAt && bootAt - tryAt < 120000; }

    private boolean allowed() { return !"off".equals(cfg.s("ledPix")) && !"off".equals(System.getProperty("r1.led")); }

    private void guard() {
        long boot = System.currentTimeMillis() - android.os.SystemClock.elapsedRealtime();
        if (allowed() && crashed(sp.getBoolean("safe", false), sp.getLong("try", 0), boot)) {
            try { cfg.update(new JSONObject().put("ledPix", "off")); } catch (Exception ignored) { }
            sp.edit().remove("try").commit();
            L.i("Đèn: loa vừa khởi động lại ngay sau khi bật điều khiển từng bóng, tạm quay về đèn 7 màu (bật lại ở Cài đặt → Đèn LED)");
        }
        if ("off".equals(cfg.s("ledPix"))) why = "đang tắt";
    }

    /** Tiến trình quyền shell đã kết nối. */
    void linkUp() { linked = true; inFlight = 0; if (allowed() && direct == null) svc.btnReader.send(new byte[]{3}); }

    void linkDown() { linked = false; if (viaHelper) { viaHelper = false; why = "mất kết nối với tiến trình đèn, đang nối lại"; svc.led.forget(); } }

    void reply(String m) {
        if (m.startsWith("f ")) {
            inFlight = Math.max(0, inFlight - 1);
            try { costUs += (Integer.parseInt(m.substring(2)) - costUs) / 8; } catch (NumberFormatException ignored) { }
        } else if (m.equals("ok")) { if (allowed()) { viaHelper = true; opened("qua tiến trình quyền shell"); } }
        else if (m.startsWith("no")) { viaHelper = false; why = "loa không cho ghi đèn: " + m.substring(2).trim(); L.i("Đèn: " + why); }
    }

    private void opened(String how) {
        if (!sp.getBoolean("safe", false)) sp.edit().putLong("try", System.currentTimeMillis()).commit();
        pixelSince = System.currentTimeMillis();
        inFlight = 0;
        wantFull = true;
        L.i("Đèn: điều khiển được từng bóng (" + how + "): 15 bóng màu ở đế + 24 bóng ở vành");
        svc.led.show("505,504", true);              // dừng hiệu ứng có sẵn của loa để không giành đèn
    }

    /** Bật / tắt điều khiển từng bóng (đổi cài đặt ledPix). */
    synchronized void applyMode() {
        if (!allowed()) {
            if (direct != null) { direct.close(); direct = null; }
            viaHelper = false;
            why = "đang tắt";
            svc.led.forget();
        } else if (!pixel()) {
            try { direct = new LedPort(LedPort.PATH); opened("ghi thẳng"); }
            catch (Exception e) { if (linked) svc.btnReader.send(new byte[]{3}); else why = "đang chờ tiến trình đèn"; }
        }
    }

    private void send(byte[] f, boolean full) {
        try {
            if (direct != null) {
                long t = System.nanoTime();
                direct.show(f, full);
                costUs += ((System.nanoTime() - t) / 1000 - costUs) / 8;
                return;
            }
        } catch (Exception e) { direct.close(); direct = null; why = "loa không cho ghi đèn: " + e.getMessage(); L.i("Đèn: " + why); return; }
        byte[] b = new byte[f.length + 1];
        b[0] = (byte) (full ? 2 : 1);
        System.arraycopy(f, 0, b, 1, f.length);
        inFlight++;
        sentAt = System.currentTimeMillis();
        if (!svc.btnReader.send(b)) linkDown();
    }

    // ------------------------------------------------------------------ sự kiện

    private long volCheck = 0;

    /** Âm lượng đổi bằng bất cứ cách nào (nói, trang web, vòng cảm ứng trên loa): vành hiện mức mới. */
    private void watchVolume(long now) {
        if (now - volCheck < 150) return;
        volCheck = now;
        int v = svc.getVolume();
        if (volPct >= 0 && v != volPct) volAt = now;
        volPct = v;
    }

    /** Mức âm thanh đang nghe / đang nói, 0..100 (trang điều khiển vẽ sóng quanh biểu tượng). */
    int level() { return (int) (ears.ear.level * 100); }
    void press() { pressAt = System.currentTimeMillis(); }
    void test() { testUntil = System.currentTimeMillis() + 10000; }
    void next() { skip++; }

    /** Người dùng muốn thử lại điều khiển từng bóng sau khi app tự tắt. */
    void retry() { sp.edit().remove("try").remove("safe").commit(); safeSeen = false; why = "đang thử lại"; applyMode(); }

    // ------------------------------------------------------------------ chọn cảnh

    /** Hiệu ứng nền đang dùng (có tính tự đổi theo phút và hiệu ứng riêng khi phát nhạc). */
    String current(boolean music) {
        if (music && LedArt.hasEffect(cfg.s("ledPlayFx"))) return cfg.s("ledPlayFx");
        int min = cfg.i("ledShuffle");
        if (min <= 0) return cfg.s("ledFx");
        return shuffled(System.currentTimeMillis() / (min * 60000L) + skip);
    }

    static String shuffled(long slot) {
        java.util.List<String> l = new java.util.ArrayList<>();
        for (String e : LedArt.EFFECTS) { String[] f = e.split("\\|", -1); if (!f[7].equals("music") && !f[2].matches("police|strobe|solid|static")) l.add(f[0]); }
        long lap = slot / l.size();
        java.util.Collections.shuffle(l, new java.util.Random(lap * 7919));      // mỗi vòng một thứ tự, không lặp trong vòng
        return l.get((int) (slot % l.size()));
    }

    private static double num(String s, double def, double lo, double hi) { return Math.max(lo, Math.min(hi, TroLyService.parseD(s, def))); }

    /** Độ sáng người dùng chọn → hệ số trước khi hiệu chỉnh gamma (10% vẫn còn thấy được). */
    static double lift(double b) { return b <= 0 ? 0 : .1 + .9 * b; }

    private boolean night() {
        return cfg.b("rgbNight") && LedFx.night(Calendar.getInstance(svc.tz()).get(Calendar.HOUR_OF_DAY),
                (int) num(cfg.s("rgbNightFrom"), 22, 0, 23), (int) num(cfg.s("rgbNightTo"), 6, 0, 23));
    }

    private static double wantAudio(String kind, String rim) { return kind.startsWith("m_") || kind.equals("speak") || rim.matches("vu|beat|spec|speak") ? 1 : 0; }

    // ------------------------------------------------------------------ vòng vẽ

    void loop() {
        guard();
        applyMode();
        double[][] base = new double[LedArt.BASE][3], from = new double[LedArt.BASE][3];
        double[] rim = new double[LedArt.RIM], rimFrom = new double[LedArt.RIM];
        byte[] frame = new byte[LedPort.FRAME], last = null;
        String key = "", basicLast = "";
        double T = 0, sceneT = 0, fade = 1, needAudio = 0, bootT = 0;
        long prev = System.nanoTime(), fullAt = 0, basicAt = 0, fpsAt = System.currentTimeMillis();
        int frames = 0;
        boolean dark = false;
        while (svc.isRunning()) {
            try {
                long now = System.currentTimeMillis(), n0 = System.nanoTime();
                double dt = Math.min(.2, (n0 - prev) / 1e9);
                prev = n0;
                if (svc.ledScanning || !cfg.b("ledOn")) {
                    if (!dark) { if (pixel()) send(new byte[LedPort.FRAME], true); svc.led.show("505,504", true); dark = true; last = null; }
                    ears.stop();
                    Thread.sleep(200);
                    continue;
                }
                dark = false;
                watchVolume(now);
                // ---- cảnh
                boolean music = svc.player.isPlaying();
                String st = cfg.b("ledStatus") ? svc.ledState() : music ? "Music" : "Idle";
                boolean amb = cfg.b("ledAmb"), night = night();
                double bright = lift(num(cfg.s("ledBright"), 100, 1, 100) / 100), rimBright = lift(num(cfg.s("rimBright"), 70, 0, 100) / 100);
                String kind, pal, rk;
                double k = 1, sp = 1;
                boolean talk = false;
                double dawn = svc.dawn(now);
                ears.ear.dawn = svc.ringAlarm() ? 1 : dawn;
                boolean sleep = svc.sleep.mode();
                if (svc.ringAlarm()) { kind = "dawn"; pal = "sunrise"; rk = "breathe"; talk = true; bright = 1; }
                else if (svc.ringing) { kind = "ring"; pal = "lava"; rk = "ring"; talk = true; }
                else if (st.equals("Listening") || st.equals("Thinking") || st.equals("Speaking")) {
                    kind = rk = st.equals("Listening") ? "listen" : st.equals("Thinking") ? "think" : "speak";
                    pal = cfg.s("ledTalk").equals("mine") ? pal(LedArt.effect(current(music))) : cfg.s("ledTalk");
                    talk = true;
                    if (sleep) { bright = Math.min(bright, .35); rimBright = Math.min(rimBright, .25); }
                } else if (dawn > 0) { kind = "dawn"; pal = "sunrise"; rk = "dawn"; bright = 1; }                    // đèn bình minh trước giờ báo thức
                else if (sleep && !svc.sleep.light && !cfg.s("sleepLight").equals("keep")) {                                              // ngủ: ánh nến mờ dần trong 15 phút rồi tắt
                    double left = cfg.s("sleepLight").equals("off") ? 0 : 1 - svc.sleep.since() / 900000.0;
                    kind = left > 0 ? "fire" : "none"; pal = "white"; rk = "off"; sp = .45; bright = left > 0 ? .30 * Math.pow(left, .7) : 0;
                } else {
                    String[] fx = LedArt.effect(current(music));
                    kind = fx[2]; pal = pal(fx);
                    sp = TroLyService.parseD(fx[4], 1) * num(cfg.s("ledSpeed"), 100, 10, 400) / 100;
                    k = Math.max(1, TroLyService.parseD(fx[5], 1) * (kind.matches("flow|static") ? num(cfg.s("ledRep"), 1, 1, 4) : 1));
                    rk = cfg.b("rimOn") ? "auto".equals(cfg.s("rimFx")) ? fx[6] : cfg.s("rimFx") : "off";
                    if (kind.startsWith("m_") && ears.quiet() > 2.5) { kind = "flow"; sp *= .6; bright *= .45; if (rk.matches("vu|beat|spec")) rk = "breathe"; }   // hết nhạc: trôi nhẹ, chờ
                    if (!amb) { kind = "none"; rk = "off"; }
                    if (night) { double d = num(cfg.s("ledNightDim"), 0, 0, 50) / 100; if (d <= 0) { kind = "none"; rk = "off"; } else { bright = Math.min(bright, lift(d)); rimBright = Math.min(rimBright, lift(d)); } }
                }
                if (night && talk) { bright = Math.min(bright, .5); rimBright = Math.min(rimBright, .4); }
                // ---- âm thanh
                if (kind.equals("listen")) ears.setLevel(LedEar.mic(svc.mic.lastLevel), dt);
                else {
                    needAudio = wantAudio(LedArt.effect(current(music))[2].startsWith("m_") && amb && !night ? "m_" : kind, rk) > 0 ? 8 : needAudio - dt;
                    if (needAudio > 0) ears.start(); else ears.stop();
                    if (ears.running() || ears.failed()) ears.update(dt, music || kind.equals("speak"));
                }
                Calendar c = Calendar.getInstance(svc.tz());
                ears.ear.hour = c.get(Calendar.HOUR_OF_DAY) + c.get(Calendar.MINUTE) / 60.0 + c.get(Calendar.SECOND) / 3600.0;
                // ---- chuyển cảnh mờ dần
                String nk = kind + "|" + pal + "|" + rk + "|" + ("custom".equals(pal) ? cfg.s("ledColors") : "");
                if (!nk.equals(key)) {
                    key = nk;
                    fade = 0;
                    sceneT = 0;
                    for (int i = 0; i < LedArt.BASE; i++) from[i] = base[i].clone();
                    System.arraycopy(rim, 0, rimFrom, 0, rim.length);
                }
                T += dt * sp;
                sceneT += dt;
                fade = Math.min(1, fade + dt / (talk ? .22 : .7));
                double[][] p = LedArt.palette(pal, cfg.s("ledColors"));
                boolean rev = "-1".equals(cfg.s("ledDir"));
                double t = talk ? sceneT : T, e = fade * fade * (3 - 2 * fade);
                for (int i = 0; i < LedArt.BASE; i++) {
                    double[] o = LedArt.base(kind, p, rev ? (LedArt.BASE - i) % LedArt.BASE : i, t, k, ears.ear);
                    for (int q = 0; q < 3; q++) base[i][q] = from[i][q] * (1 - e) + LedArt.cl(o[q]) * bright * e;
                }
                int top = (int) num(cfg.s("rimTop"), 0, 0, 23);
                for (int j = 0; j < LedArt.RIM; j++) {
                    int q = ((rev && !rk.equals("clock") ? -j : j) - top + 2 * LedArt.RIM) % LedArt.RIM;
                    rim[j] = rimFrom[j] * (1 - e) + LedArt.cl(LedArt.rim(rk, q, t, ears.ear)) * rimBright * e;
                }
                // ---- lớp phủ: chào lúc mở, thử đèn, cập nhật, âm lượng, nhấn nút
                double[][] outB = base;
                double[] outR = rim;
                double since = pixel() ? (now - pixelSince) / 1000.0 : 99;
                if (since < 2.4 && bootT < 2.4 && amb && !night) { bootT = since; outB = new double[LedArt.BASE][]; outR = new double[LedArt.RIM]; hello(since, outB, outR, bright, rimBright, base, rim); }
                if (now < testUntil) { outB = new double[LedArt.BASE][]; outR = new double[LedArt.RIM]; testPattern(now / 1000.0, outB, outR); }
                else {
                    if (svc.updater.working && svc.updater.percent >= 0) { outR = outR.clone(); for (int j = 0; j < LedArt.RIM; j++) outR[turn(j, top)] = LedArt.cl(svc.updater.percent / 100.0 * LedArt.RIM - j) * .8 + .03; }
                    double v = (now - volAt) / 1000.0;
                    if (v < 1.8 && cfg.b("ledVol")) { outR = outR.clone(); double a = v > 1.4 ? (1.8 - v) / .4 : 1; for (int j = 0; j < LedArt.RIM; j++) { int q = turn(j, top); outR[q] = outR[q] * (1 - a) + (LedArt.cl(volPct / 100.0 * LedArt.RIM - j) * .9 + .03) * a; } }
                    double b = (now - pressAt) / 1000.0;
                    if (b < .4) { outR = outR.clone(); double a = Math.pow(1 - b / .4, 1.5); for (int j = 0; j < LedArt.RIM; j++) outR[j] = Math.max(outR[j], a); }
                }
                // ---- ra đèn
                if (pixel()) {
                    if (pixelSince > 0 && now - pixelSince > 90000 && !sp_safe()) this.sp.edit().putBoolean("safe", true).remove("try").commit();
                    for (int i = 0; i < LedArt.BASE; i++) for (int q = 0; q < 3; q++) frame[i * 3 + q] = (byte) LedArt.pwm(outB[i][q], 1);
                    for (int j = 0; j < LedArt.RIM; j++) frame[LedArt.BASE * 3 + j] = (byte) LedArt.pwm(outR[j], 1);
                    if (inFlight > 0 && now - sentAt > 2000) inFlight = 0;                          // mất câu trả lời: đừng đứng hình
                    boolean full = wantFull || now - fullAt > (now - pixelSince < 4000 ? 500 : 4000);
                    if (inFlight < 2 && (full || last == null || !java.util.Arrays.equals(frame, last))) {
                        send(frame, full);
                        if (full) { fullAt = now; wantFull = false; }
                        last = frame.clone();
                        frames++;
                    }
                    basicLast = "";
                } else if (now - basicAt >= 300) {
                    String code = LedFx.rimCode(outR) + "," + (kind.equals("none") ? 504 : LedFx.nearest(outB, bright));
                    if (talk && !svc.ringing) code = cfg.s("led" + st);                              // đường lùi: mã trạng thái kiểu cũ
                    if (!code.equals(basicLast)) { svc.led.show(basicLast.startsWith(code.substring(0, 3)) && !talk ? code.substring(4) : code, true); basicLast = code; basicAt = now; }
                    last = null;
                }
                if (now - fpsAt >= 2000) { fps = (int) (frames * 1000L / (now - fpsAt)); frames = 0; fpsAt = now; }
                boolean still = fade >= 1 && kind.equals("none") && now - volAt > 2000 && now - pressAt > 500 && now > testUntil;
                long frameMs = still ? 90 : Math.max(33, Math.min(120, costUs * 3L / 2000));
                Thread.sleep(Math.max(4, frameMs - (System.nanoTime() - n0) / 1000000));
            } catch (InterruptedException e) { break;
            } catch (Throwable e) { L.e("Đèn", e); try { Thread.sleep(3000); } catch (InterruptedException x) { break; } }
        }
        ears.stop();
        if (pixel()) send(new byte[LedPort.FRAME], true);
    }

    private boolean safeSeen = false;
    private boolean sp_safe() { if (!safeSeen) safeSeen = sp.getBoolean("safe", false); return safeSeen; }

    private String pal(String[] fx) { String p = cfg.s("ledPal"); return p.isEmpty() || p.equals("auto") ? fx[3] : p; }

    private static int turn(int j, int top) { return (j + top) % LedArt.RIM; }

    /** Màn chào khi đèn vừa sẵn sàng: cầu vồng lấp đầy vòng đế, vành quét một vòng, rồi hòa vào hiệu ứng nền. */
    static void hello(double t, double[][] b, double[] r, double bright, double rimBright, double[][] base, double[] rim) {
        double[][] p = LedArt.palette("rainbow", "");
        double end = LedArt.cl((t - 1.7) / .7);
        for (int i = 0; i < LedArt.BASE; i++) {
            b[i] = LedArt.at(p, i / (double) LedArt.BASE - t * .35);
            double v = LedArt.cl(t / 1.1 * (LedArt.BASE + 1) - i) * bright;
            for (int q = 0; q < 3; q++) b[i][q] = b[i][q] * v * (1 - end) + base[i][q] * end;
        }
        for (int j = 0; j < LedArt.RIM; j++) r[j] = LedArt.tail(LedArt.fr(t * .9 - j / (double) LedArt.RIM), .6, 1.0 / LedArt.RIM) * rimBright * (1 - end) + rim[j] * end;
    }

    /** Mẫu thử: nửa vòng đỏ, nửa vòng xanh dương (nhìn là biết loa có nhận màu riêng từng bóng), vành một vệt chạy. */
    static void testPattern(double t, double[][] b, double[] r) {
        for (int i = 0; i < LedArt.BASE; i++) b[i] = i < 7 ? new double[]{1, 0, 0} : i == 7 ? new double[]{0, 1, 0} : new double[]{0, .1, 1};
        for (int j = 0; j < LedArt.RIM; j++) r[j] = LedArt.tail(LedArt.fr(t * .5 - j / (double) LedArt.RIM), .3, 1.0 / LedArt.RIM);
    }

    // ------------------------------------------------------------------ cho trang điều khiển

    String info() {
        if (pixel()) return "Đang điều khiển từng bóng: 15 bóng màu ở đế, 24 bóng ở vành" + (fps > 0 ? " · " + fps + " hình/giây" : "");
        return "Đang dùng kiểu cũ 7 màu (" + why + ")";
    }

    static JSONObject catalog() throws Exception {
        JSONArray p = new JSONArray(), f = new JSONArray(), r = new JSONArray();
        for (String x : LedArt.PALETTES) p.put(x);
        for (String x : LedArt.EFFECTS) f.put(x);
        for (String x : LedArt.RIMS) r.put(x);
        return new JSONObject().put("ok", true).put("pals", p).put("fx", f).put("rims", r);
    }
}
