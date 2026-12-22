package vn.r1.troly;

import android.app.Notification;
import android.media.AudioRecord;
import java.util.Arrays;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.media.AudioManager;
import android.net.wifi.WifiManager;
import android.os.IBinder;
import android.os.PowerManager;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.TimeZone;
import org.json.JSONObject;

/** Dịch vụ chạy nền: web điều khiển, vòng nghe mic, xử lý câu hỏi. */
public class TroLyService extends Service {
    public static TroLyService self;

    Cfg cfg;
    Mic mic;
    Stt stt;
    Claude claude;
    OpenAiChat oa;
    Speaker speaker;
    Music music;
    Player player;
    Xiaozhi xiaozhi;
    VoskModel vosk;
    Led led;
    Mdns mdns;
    Timers timers;
    Favorites favs;
    Weather weather;
    News news;
    Resume resume;
    private Resume.State resumeState;
    volatile Dlna dlna;
    HomeAssistant ha;
    BtSpeaker bt;
    final Eq eq = new Eq();
    Wifi wifi;
    Playlists playlists;
    volatile String health = "";
    private volatile long mainBeat = System.currentTimeMillis();
    private boolean justUpdated = false;
    /** Đang kêu báo thức / hết giờ / nhắc việc: nói "dừng" hoặc bấm nút để tắt. */
    volatile boolean ringing = false;
    private WifiManager.MulticastLock mcLock;
    private WakeVosk wake;
    private String wakeKey = "";
    volatile String wakeStatus = "tắt";
    private volatile boolean cancelReply = false;
    AudioManager am;
    private WebServer web;
    private final ExecutorService brain = Executors.newSingleThreadExecutor();
    private final Object lock = new Object();
    private volatile boolean running = true;
    private volatile boolean listenRequested = false;
    volatile boolean micPaused = false;
    volatile String state = "sẵn sàng";
    volatile String lastQ = "", lastA = "";
    volatile int turn = 0;                                  // số thứ tự câu hỏi: trang điều khiển biết câu trả lời thuộc câu nào

    /** Có câu hỏi mới. */
    synchronized void newQuestion(String q) { turn++; lastQ = q; lastA = ""; }

    /** Chữ trả lời hiện trên trang; bỏ qua nếu người dùng đã hỏi câu khác. */
    synchronized void showAnswer(int t, String a) { if (t == turn) lastA = a; }

    /** Khung chat (trang điều khiển hỏi dày khi loa đang trò chuyện nên phải nhẹ). */
    JSONObject chat() throws Exception {
        synchronized (this) {
            return new JSONObject().put("ok", true).put("turn", turn).put("lastQ", lastQ).put("lastA", lastA)
                    .put("state", state).put("busy", isBusy()).put("xzStatus", xiaozhi.status);
        }
    }

    /** Hiện dần câu trả lời theo từng đoạn loa đọc tới. */
    private void captionOn(final int t) {
        speaker.caption = new Speaker.Caption() { @Override public void part(String p) {
            synchronized (TroLyService.this) { if (t == turn) lastA = lastA.isEmpty() ? p : lastA + " " + p; }
        } };
    }

    /** Loa đọc câu trả lời, chữ hiện cùng lúc với tiếng. */
    void sayAnswer(final String text) {
        final int t = turn;
        pendingSay.incrementAndGet();
        brain.submit(new Callable<String>() {
            @Override public String call() {
                try { captionOn(t); return sayNow(text); }
                finally { speaker.caption = null; showAnswer(t, text); pendingSay.decrementAndGet(); }
            }
        });
    }
    private PowerManager.WakeLock wl;
    private WifiManager.WifiLock wifiLock;

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public void onCreate() {
        super.onCreate();
        self = this;
        Crash.install(this);
        String last = Crash.takeLast(this);
        if (last != null) L.i("Lần chạy trước app bị lỗi, gửi đoạn này để được sửa:\n" + last);
        YouTubeSource.checkLastRun(getFilesDir());
        cfg = new Cfg(this);
        L.persist(new java.io.File(getFilesDir(), "errors.txt"));
        timers = new Timers(new java.io.File(getFilesDir(), "timers.json"));
        favs = new Favorites(new java.io.File(getFilesDir(), "favorites.json"));
        weather = new Weather(cfg);
        updater = new Updater(this, cfg);
        updater.reportLastRun();
        L.version = updater.currentName();
        justUpdated = String.valueOf(updater.status).startsWith("đã cập nhật");
        if (updater.startupCheck()) {                      // bản mới khởi động lại liên tục: tự quay về bản trước
            new Thread(new Runnable() { @Override public void run() {
                try { Thread.sleep(3000); updater.rollback("bản mới khởi động lại liên tục sau khi cập nhật"); }
                catch (Throwable e) { L.e("Quay về bản trước", e); }
            } }, "rollback").start();
        }
        mic = new Mic(cfg);
        stt = new Stt(cfg);
        claude = new Claude(cfg, new java.io.File(getFilesDir(), "claude-usage.json"));
        oa = new OpenAiChat(cfg);
        speaker = new Speaker(this, cfg);
        music = new Music(cfg);
        player = new Player(music);
        bgm = new Bgm(new java.io.File(getFilesDir(), "bgm"), new Bgm.Env() {
            @Override public boolean busy() { return isBusy() || ringing; }
            @Override public boolean musicOn() { return !player.title().isEmpty() && !player.isPaused(); }
        });
        am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        player.setAudioManager(am);
        player.initEngine(this);
        playlists = new Playlists(new java.io.File(getFilesDir(), "playlists.json"));
        player.setStartAt(new Player.StartAt() { @Override public long at(Music.Item it) { return playlists.position(it); } });
        resume = new Resume(new java.io.File(getFilesDir(), "resume.json"));
        resumeState = resume.load();
        news = new News(cfg);
        ha = new HomeAssistant(cfg, haSpeaker());
        bt = new BtSpeaker(this);
        wifi = new Wifi(this);
        bt.onConnect(new Runnable() { @Override public void run() {
            if (player.isPlaying()) player.stop();
            sayAsync("Đã kết nối Bluetooth.");
        } });
        applyPlayMode();
        Tls.install();
        xiaozhi = new Xiaozhi(this, cfg);
        vosk = new VoskModel(this);
        led = new Led();

        Notification n = new Notification.Builder(this)
                .setContentTitle("XLUC R1")
                .setContentText("Trang điều khiển: cổng " + WebServer.PORT)
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .build();
        startForeground(1, n);

        wl = ((PowerManager) getSystemService(POWER_SERVICE)).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "r1troly");
        wl.acquire();
        wifiLock = ((WifiManager) getSystemService(WIFI_SERVICE)).createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "r1troly");
        wifiLock.acquire();

        web = new WebServer(this);
        web.start();
        Thread t = new Thread(new Runnable() { @Override public void run() { micLoop(); } }, "mic-loop");
        t.start();
        new Thread(new Runnable() { @Override public void run() { ledLoop(); } }, "led-loop").start();
        new Thread(new Runnable() { @Override public void run() { otaLoop(); } }, "ota").start();
        new Thread(new Runnable() { @Override public void run() { timerLoop(); } }, "timers").start();
        new Thread(new Runnable() { @Override public void run() { watchdog(); } }, "watchdog").start();
        new Thread(new Runnable() { @Override public void run() { enableKeyService(); } }, "key-service").start();
        if (!"off".equals(System.getProperty("r1.keysvc")))
            new Thread(new Runnable() { @Override public void run() { stockSafetyLoop(); } }, "stock-safety").start();
        if (!"off".equals(System.getProperty("r1.keysvc")))
            new Thread(new Runnable() { @Override public void run() { btnReader.loop(); } }, "button-reader").start();
        applyServices();
        if (cfg.b("resumeOnBoot") && Resume.shouldResume(resumeState, System.currentTimeMillis())) {
            final Resume.State rs = resumeState;
            new Thread(new Runnable() { @Override public void run() { resumePlay(rs); } }, "resume").start();
        }
        try {
            mcLock = ((WifiManager) getSystemService(WIFI_SERVICE)).createMulticastLock("xluc-mdns");
            mcLock.setReferenceCounted(false);
            mcLock.acquire();
        } catch (Exception e) { L.i("Không bật được multicast: " + e.getMessage()); }
        mdns = new Mdns(cfg.s("hostName"));
        mdns.start();
        if (cfg.b("wakeMode") && useVosk()) vosk.prepareAsync();
        L.i("Đã khởi động (" + cfg.s("mode") + ")");
        if (isXiaozhiMode()) xiaozhi.prepareAsync();
    }

    @Override public int onStartCommand(Intent i, int f, int id) { return START_STICKY; }

    Updater updater;
    private int otaTriedCode = 0, otaTries = 0;

    /** Tự cập nhật: kiểm tra sau 3 phút rồi mỗi 6 tiếng; có bản mới thì đợi loa rảnh rồi cài. */
    private void otaLoop() {
        try { Thread.sleep(3 * 60 * 1000L); } catch (InterruptedException e) { return; }
        while (running) {
            long wait = 6 * 3600 * 1000L;
            try {
                if (cfg.b("autoUpdate") && !updater.url().isEmpty()) {
                    Updater.Info i = updater.check();
                    if (updater.hasNewer() && i.versionCode == updater.skipCode()) {
                        L.i("Bỏ qua bản " + i.versionName + ": lần trước bản này lỗi, loa đã quay về bản cũ (cài tay vẫn được)");
                    } else if (updater.hasNewer() && !(otaTriedCode == i.versionCode && otaTries >= 3)) {
                        L.i("Có bản mới " + i.versionName + ": đợi loa rảnh để tự cập nhật");
                        while (running && (isBusy() || player.isPlaying())) Thread.sleep(30000);
                        if (otaTriedCode != i.versionCode) { otaTriedCode = i.versionCode; otaTries = 0; }
                        otaTries++;
                        sayAsync("Đang cập nhật phần mềm lên bản " + i.versionName + ". Loa sẽ khởi động lại.");
                        Thread.sleep(7000);
                        updater.installLatest();
                    }
                }
            } catch (InterruptedException e) {
                return;
            } catch (Throwable e) {
                L.i("Tự cập nhật: " + e.getMessage());
                wait = 3600 * 1000L;
            }
            try { Thread.sleep(wait); } catch (InterruptedException e) { return; }
        }
    }

    @Override public void onDestroy() {
        running = false;
        mic.abort = true;
        web.stop();
        if (mdns != null) mdns.stop();
        if (dlna != null) dlna.stop();
        ha.stop();
        bt.stop();
        if (mcLock != null && mcLock.isHeld()) mcLock.release();
        player.stop();
        bgm.stop();
        speaker.stop();
        if (wl.isHeld()) wl.release();
        if (wifiLock.isHeld()) wifiLock.release();
        super.onDestroy();
    }

    /** Yêu cầu nghe một câu (nút "Nghe" trên web hoặc API). */
    public boolean isXiaozhiMode() { return "xiaozhi".equals(cfg.s("mode")); }

    void applyPlayMode() {
        player.shuffle = cfg.b("playShuffle");
        player.repeat = Math.max(0, Math.min(2, cfg.i("playRepeat")));
        float sp = (float) parseD(cfg.s("playSpeed"), 1);
        if (sp != player.speed()) player.setSpeed(sp);
    }

    /** Đổi nhanh (đèn, chế độ phát): áp dụng ngay. */
    public void onQuickChange() {
        applyServices();
        applyPlayMode();
        led.forget();
    }

    final OtherApps.Shell shell = new OtherApps.Shell() {
        @Override public String run(String cmd, int ms) throws Exception { return Root.shell(cmd, ms); }
    };
    final OtherApps others = new OtherApps(shell);
    final Device device = new Device();
    Bgm bgm;                                                // nhạc nền trên loa

    void rebootDevice() throws Exception {
        if (updater.working) throw new Exception("Loa đang tải / cài bản mới, đợi xong rồi hãy khởi động lại");
        saveResume();
        device.reboot(shell);
    }

    private void stockSafetyLoop() {
        long offSince = 0;
        while (running) {
            try {
                Thread.sleep(30000);
                boolean on = Net.online();
                long now = System.currentTimeMillis();
                offSince = on ? 0 : offSince == 0 ? now : offSince;
                Boolean lock = OtherApps.safety(cfg.b("stockLock"), cfg.b("stockReleased"), on, on ? 0 : now - offSince);
                if (lock == null) continue;
                others.lockStock(lock);
                cfg.update(new JSONObject().put("stockReleased", lock ? "false" : "true"));
                if (!lock) L.i("Mất mạng hơn 10 phút: tạm mở trợ lý gốc. Rút điện cắm lại rồi nhấn giữ nút trên loa để cài WiFi; có mạng loa tự khóa lại");
            } catch (InterruptedException e) { return;
            } catch (Throwable e) {
                L.i("Khóa trợ lý gốc: " + e.getMessage());
                try { Thread.sleep(300000); } catch (InterruptedException ie) { return; }
            }
        }
    }

    /** Gọi sau khi lưu cài đặt. */
    public void onConfigChanged() {
        applyServices();
        applyPlayMode();
        if (isXiaozhiMode()) xiaozhi.prepareAsync();
        if (cfg.b("wakeMode") && useVosk()) vosk.prepareAsync();
        led.forget();
        mic.abort = true;                 // vòng nghe đọc lại cài đặt (từ đánh thức, độ nhạy...)
        if (mdns != null && !mdns.host().equals(new Mdns(cfg.s("hostName")).host())) {
            mdns.stop();
            mdns = new Mdns(cfg.s("hostName"));
            mdns.start();
        }
        synchronized (lock) { lock.notifyAll(); }
    }

    /** Loa đang nghe / nghĩ / nói (bấm nút lúc này = dừng). */
    public boolean isBusy() { return xiaozhi.isActive() || listenRequested || !"sẵn sàng".equals(state); }

    /** Nút mic trên trang web: đang bận thì dừng, rảnh thì nghe. */
    public void toggleListen() { if (isBusy()) stopAll(); else requestListen(); }

    /** Nút trên đầu loa (KEYCODE_PHICOMM_OK): bận thì dừng; đang phát nhạc thì tắt nhạc; rảnh thì nghe. */
    private final Object btnLock = new Object();
    private int presses = 0;
    private long lastPress = 0;
    final ButtonReader btnReader = new ButtonReader(this);
    private final java.util.Map<String, Integer> bySource = new java.util.HashMap<>();
    private static final long PRESS_GAP = 600;       // bấm cách nhau dưới 0,6 giây: tính là một chuỗi bấm nhanh

    boolean isRunning() { return running; }

    /** Bấm nút (giả lập từ trang web). */
    public void hardwareButton() { buttonDown("web"); }

    /**
     * Một lần nhấn nút từ một đường (nhân Linux, trợ năng, màn hình app). Cùng một lần nhấn có thể tới từ nhiều đường:
     * mỗi đường đếm riêng, chỉ xử lý khi có đường đếm được nhiều lần nhấn hơn số đã xử lý.
     * Lần nhấn đầu làm NGAY (trước đây chờ 0,65 giây nên trông như nút không ăn); nhấn nhanh 2 lần: bật / tắt từ đánh thức, 3 lần: Bluetooth.
     */
    void buttonDown(String source) {
        final long now = System.currentTimeMillis();
        final int count;
        synchronized (btnLock) {
            if (now - lastPress >= PRESS_GAP) { presses = 0; bySource.clear(); }
            Integer c = bySource.get(source);
            int mine = c == null ? 1 : c + 1;
            bySource.put(source, mine);
            if (mine <= presses) return;                                // đường khác đã báo lần nhấn này
            presses = mine;
            lastPress = now;
            count = presses;
        }
        if (ringing) { L.i("Nút trên loa: tắt chuông"); stopAll(); return; }
        if (count > 3) return;
        new Thread(new Runnable() { @Override public void run() {
            if (count == 3) { resumeAfterPress(); toggleBluetooth(); return; }
            if (count == 1 && !isBusy() && player.isPlaying()) {          // đang phát nhạc: im ngay, chờ xem có nhấn tiếp không (nhấn 2-3 lần thì nhạc phát tiếp)
                pressPaused = true;
                player.togglePause();
                if (!lastPress(now)) return;
                pressPaused = false;
                L.i("Nút trên loa: tắt nhạc");
                player.stop();
                return;
            }
            if (count == 2) {                                           // chờ xem có phải nhấn 3 lần không
                if (!lastPress(now)) return;
                resumeAfterPress();
                toggleWake();
                return;
            }
            buttonAction();
        } }, "button").start();
    }

    private volatile boolean pressPaused = false;

    /** Chờ hết khoảng nhấn nhanh; true nếu không có lần nhấn nào nữa. */
    private boolean lastPress(long at) {
        try { Thread.sleep(PRESS_GAP); } catch (InterruptedException e) { return false; }
        synchronized (btnLock) { return lastPress == at; }
    }

    private void resumeAfterPress() {
        if (!pressPaused) return;
        pressPaused = false;
        if (player.isPaused()) player.togglePause();
    }

    /** Nhấn nút 2 lần: bật / tắt nghe từ đánh thức (lần nhấn đầu vừa mở phiên nghe thì hủy phiên đó). */
    void toggleWake() {
        final boolean on = !cfg.b("wakeMode");
        L.i("Nút trên loa bấm 2 lần: " + (on ? "bật" : "tắt") + " từ đánh thức");
        if (isBusy()) stopAll();
        try { cfg.update(new JSONObject().put("wakeMode", on ? "true" : "false")); } catch (Exception e) { L.e("Từ đánh thức", e); return; }
        if (on && useVosk()) vosk.prepareAsync();
        mic.abort = true;
        synchronized (lock) { lock.notifyAll(); }
        sayAsync(!on ? "Đã tắt từ đánh thức. Muốn nói chuyện thì nhấn nút."
                : useVosk() && !vosk.ready() ? "Đã bật từ đánh thức, đang chuẩn bị, chờ một chút rồi hãy gọi." : "Đã bật từ đánh thức.");
    }

    /** Chế độ Bluetooth mà lâu không có điện thoại nào kết nối thì tự tắt. */
    private void btAutoOff() {
        int min = cfg.i("btAutoOff");
        if (min <= 0 || !cfg.b("btOn") || !bt.on || !bt.connected.isEmpty() || bt.idleSince == 0) return;
        if (System.currentTimeMillis() - bt.idleSince < min * 60000L) return;
        L.i("Bluetooth: " + min + " phút không có thiết bị kết nối, tự tắt");
        try { cfg.update(new JSONObject().put("btOn", "false")); } catch (Exception ignored) { }
        applyServices();
        sayAsync("Không có thiết bị nào kết nối, mình tắt Bluetooth.");
    }

    void toggleBluetooth() {
        final boolean on = !cfg.b("btOn");
        L.i("Nút trên loa bấm 3 lần: " + (on ? "bật" : "tắt") + " Bluetooth");
        if (isBusy()) stopAll();
        if (on) sayAsync("Đang bật Bluetooth.");
        sayAsync(setBluetooth(on));
    }

    /**
     * Bật / tắt Bluetooth ngay (chạy đồng bộ, có thể mất vài giây) rồi trả câu nói theo trạng thái thật.
     * Luôn làm lại kể cả khi cài đặt đã là "bật": trước đây nói "bật bluetooth" lần nữa thì không làm gì
     * (cài đặt không đổi) trong khi Bluetooth của loa thực ra đang tắt.
     */
    synchronized String setBluetooth(boolean on) {
        try { cfg.update(new JSONObject().put("btOn", on ? "true" : "false")); } catch (Exception ignored) { }
        btKey = cfg.b("btOn") + "|" + cfg.s("btName");
        bt.apply(on, cfg.s("btName"));
        String m = bt.spoken(on, cfg.s("btName"));
        L.i("Bluetooth: " + m);
        return m;
    }

    /** Loa / trợ lý đang nói: ngắt lời và nghe câu mới ngay. true nếu đã ngắt. */
    boolean interruptAndListen() {
        if (xiaozhi.isSpeaking()) { L.i("Ngắt lời trợ lý, nghe câu mới"); xiaozhi.bargeIn(); return true; }
        if (state.startsWith("đang nói")) {
            L.i("Ngắt lời, nghe câu mới");
            cancelReply = true;
            speaker.stop();
            listenRequested = true;
            mic.abort = true;
            synchronized (lock) { lock.notifyAll(); }
            return true;
        }
        return false;
    }

    /**
     * Bấm nút khi đang trò chuyện: TẠM DỪNG (thôi nói, thôi nghe, kết thúc phiên, bíp trầm), loa về chờ.
     * Bấm lần nữa để nói câu mới. (Bản 2.5 bấm là ngắt lời rồi nghe lại ngay: phát âm báo, mở phiên mới — trông như loa bị reset.)
     */
    private void buttonAction() {
        // Đang nói: thôi nói, vẫn trong cuộc trò chuyện, nghe câu tiếp (bíp ngắn, không mở phiên mới)
        if (xiaozhi.isSpeaking() || state.startsWith("đang nói")) { L.i("Nút trên loa: ngắt lời, nghe câu tiếp"); interruptAndListen(); return; }
        if (isBusy()) {
            L.i("Nút trên loa: tạm dừng trò chuyện");
            stopAll();
            new Thread(new Runnable() { @Override public void run() { speaker.beep(false); } }, "beep-pause").start();
            return;
        }
        else if (player.isPlaying()) { L.i("Nút trên loa: tắt nhạc"); player.stop(); }
        else { L.i("Nút trên loa: nghe"); requestListen(); }
    }

    /** Dừng nghe, dừng nói, kết thúc phiên Xiaozhi. */
    public void stopAll() {
        ringing = false;
        listenRequested = false;
        cancelReply = true;
        mic.abort = true;
        xiaozhi.endSession();
        speaker.stop();
        player.duck(false);
        state = "sẵn sàng";
        synchronized (lock) { lock.notifyAll(); }
    }

    public void requestListen() {
        if (xiaozhi.isActive()) { xiaozhi.bargeIn(); return; }
        wakeAt = System.currentTimeMillis();
        if (isXiaozhiMode()) xiaozhi.preconnect();       // nối máy chủ song song với việc nhả / mở lại mic
        listenRequested = true;
        mic.abort = true;              // ngắt lượt chờ từ đánh thức hiện tại để nghe ngay
        synchronized (lock) { lock.notifyAll(); }
    }

    private void micLoop() {
        while (running) {
            try {
                mic.abort = false;             // requestListen() đặt lại true nếu người dùng bấm Nghe ngay sau đây
                if (micPaused || (!listenRequested && !cfg.b("wakeMode"))) {
                    synchronized (lock) { lock.wait(1000); }
                    continue;
                }
                boolean manual = listenRequested;
                listenRequested = false;
                if (!manual && "xiaozhi".equals(cfg.s("wakeEngine")) && isXiaozhiMode()) {
                    if (!xiaozhiWake()) continue;         // không có từ đánh thức trong câu vừa nghe
                    manual = true;
                } else if (!manual && useVosk()) {
                    if (!waitWakeVosk()) continue;        // bị ngắt (bấm nút, đổi cài đặt) hoặc mô hình chưa sẵn sàng
                    manual = true;                        // nghe thấy "loa ơi": xử lý như bấm nút
                }
                if (isXiaozhiMode()) { xiaozhiTurn(manual); continue; }
                if (manual) {
                    state = "đang nghe";
                    player.duck(true);
                    speaker.wakeSound();
                }
                byte[] wav = mic.recordUtterance(manual ? 7000 : 15000, Vad.recordSilence(cfg.s("speed")), 12000);
                if (wav == null) {
                    if (manual && !listenRequested) {
                        L.i("Không nghe thấy tiếng nói");
                        speaker.beep(false);
                        state = "sẵn sàng";
                        player.duck(false);
                    }
                    continue;
                }
                if (manual) speaker.beep(false);
                state = "đang nhận dạng";
                String text;
                try { text = stt.transcribe(wav); }
                catch (Exception e) {
                    L.e("Nhận dạng giọng nói", e);
                    if (manual) runAndWait("Lỗi nhận dạng giọng nói. Hãy kiểm tra khóa API trong cài đặt.", true);
                    state = "sẵn sàng";
                    continue;
                }
                L.i("Nghe được: " + text);
                if (manual) {
                    if (text.isEmpty()) { state = "sẵn sàng"; player.duck(false); continue; }
                    runAndWait(text, false);
                } else {
                    String rest = afterWakeWord(text);
                    if (rest == null) { state = "sẵn sàng"; continue; }
                    L.i("Đã gọi từ đánh thức");
                    if (rest.length() < 2) listenRequested = true;   // chỉ gọi tên: bíp và nghe câu tiếp theo
                    else runAndWait(rest, false);
                }
            } catch (Throwable e) {
                L.e("Vòng nghe", e);
                try { Thread.sleep(1000); } catch (InterruptedException ignored) { }
            }
        }
    }

    /**
     * Chờ từ đánh thức bằng Vosk ngay trên loa. Trả về true khi nghe thấy; false khi bị ngắt
     * (bấm nút, tắt chế độ, đổi cài đặt) hoặc mô hình chưa sẵn sàng.
     */
    private boolean waitWakeVosk() throws Exception {
        if (!vosk.ready()) {
            vosk.prepareAsync();
            wakeStatus = vosk.status;
            synchronized (lock) { lock.wait(2000); }
            return false;
        }
        String words = cfg.s("wakeWords");
        float conf = wakeConf();
        if (wake == null || !words.equals(wakeKey)) {
            if (wake != null) wake.close();
            if (wakeLive != null) wakeLive.close();
            wake = new WakeVosk(vosk.model(), Arrays.asList(words.split(",")), WakeVosk.effective(conf));
            wakeLive = new WakeVosk(vosk.model(), Arrays.asList(words.split(",")), conf, true);
            wakeKey = words;
        }
        wake.setMinConf(WakeVosk.effective(conf));
        wakeLive.setMinConf(conf);
        long preAt = 0;                                   // lúc nối trước máy chủ vì nghe giống từ đánh thức
        wake.reset();
        AudioRecord ar = mic.openAt(16000);
        if (ar == null) { wakeStatus = "không mở được mic"; Thread.sleep(3000); return false; }
        short[] buf = new short[1600];                    // 100 ms
        Agc agc = new Agc(wakeGain());
        wakeStatus = "đang chờ “" + words.split(",")[0].trim() + "”";
        try {
            ar.startRecording();
            while (running && cfg.b("wakeMode") && useVosk()
                    && !listenRequested && !micPaused && !mic.abort) {
                int n = ar.read(buf, 0, buf.length);
                if (n <= 0) { L.i("Mic trả về " + n); break; }
                if (state.contains("nói")) continue;      // loa đang nói: không nghe chính mình
                mic.lastLevel = Mic.rms(buf, n);
                agc.process(buf, n);                       // nói nhỏ / đứng xa: tự tăng tiếng trước khi nhận dạng
                String hit = wake.feed(buf, n);
                if (hit != null) { wakeAt = System.currentTimeMillis(); L.i("Nghe thấy từ đánh thức: " + hit); return true; }
                long now = System.currentTimeMillis();
                if (preAt == 0) { if (isXiaozhiMode() && wake.maybe() && xiaozhi.preconnect()) preAt = now; }
                else if (now - preAt > 3000) { xiaozhi.cancelPreconnect(); if (now - preAt > 15000) preAt = 0; }   // nghe nhầm: bỏ, 15 giây sau mới nối trước lần nữa
            }
        } finally {
            try { ar.stop(); } catch (Exception ignored) { }
            ar.release();
        }
        return false;
    }

    private boolean liveWake = false;
    private WakeVosk wakeLive;
    volatile long wakeAt = 0;                             // lúc nhận ra "loa ơi" / bấm nút, để đo tốc độ phản hồi
    volatile String latency = "";

    /** Trợ lý Xiaozhi đang nói mà người dùng gọi "loa ơi": true. Gọi từ luồng nghe mic (cùng luồng với vòng chờ từ đánh thức). */
    boolean heardWakeWhileSpeaking(short[] pcm, int n, int rate) {
        if (rate != 16000 || wakeLive == null || !cfg.b("wakeMode") || !useVosk()) return false;
        try {
            if (!liveWake) { wakeLive.reset(); liveWake = true; }
            String hit = wakeLive.feedLive(pcm, n);
            if (hit == null) return false;
            wakeLive.reset();
            L.i("Đang nói thì nghe gọi: " + hit);
            return true;
        } catch (Throwable e) { L.i("Nghe từ đánh thức lúc đang nói: " + e); return false; }
    }

    void speakingEnded() { liveWake = false; }

    private String wakeStatusText() {
        if (!cfg.b("wakeMode")) return "tắt";
        if (useVosk()) return vosk.ready() ? wakeStatus : vosk.status;
        if ("xiaozhi".equals(cfg.s("wakeEngine"))) return wakeStatus;
        return "dùng Groq";
    }

    private boolean useVosk() {
        String e = cfg.s("wakeEngine");
        return "vosk".equals(e) || ("xiaozhi".equals(e) && !isXiaozhiMode());   // Xiaozhi chỉ dùng được ở chế độ Xiaozhi
    }

    /**
     * Từ đánh thức nhờ máy chủ Xiaozhi (cách R1BOX làm): ghi câu vừa nói, gửi lên máy chủ nhận dạng.
     * true = chỉ gọi tên, cần nghe câu lệnh; false = không có từ đánh thức, hoặc đã trả lời luôn câu lệnh.
     */
    private boolean xiaozhiWake() throws Exception {
        if (!xiaozhi.isReady()) { wakeStatus = "chờ Xiaozhi sẵn sàng"; synchronized (lock) { lock.wait(3000); } return false; }
        wakeStatus = "đang nghe (máy chủ Xiaozhi nhận dạng)";
        byte[] wav = mic.recordUtterance(15000, 700, 6000);
        if (wav == null) return false;
        int r = xiaozhi.runPassive(wavTo16k(wav), cfg.s("wakeWords"));
        if (r == 2) state = "sẵn sàng";
        return r == 1;
    }

    /** WAV (16-bit mono, tần số bất kỳ) -> PCM 16 kHz. */
    static short[] wavTo16k(byte[] wav) {
        int rate = (wav[24] & 0xff) | (wav[25] & 0xff) << 8 | (wav[26] & 0xff) << 16 | (wav[27] & 0xff) << 24;
        short[] s = new short[(wav.length - 44) / 2];
        for (int i = 0; i < s.length; i++) s[i] = (short) ((wav[44 + 2 * i] & 0xff) | (wav[45 + 2 * i] << 8));
        return Speaker.resample(s, rate, 16000);
    }

    /** Mức khuếch đại tối đa cho từ đánh thức (1 = không khuếch đại). */
    private float wakeGain() {
        try { return Math.max(1f, Math.min(10f, Float.parseFloat(cfg.s("wakeGain").trim()))); }
        catch (Exception e) { return 6f; }
    }

    private float wakeConf() {
        try { return Math.max(0f, Math.min(1f, Float.parseFloat(cfg.s("wakeConf").trim()))); }
        catch (Exception e) { return 0.45f; }
    }

    /** Đèn LED theo trạng thái loa; giữ màn hình app ở trên cùng để nhận nút bấm trên đầu loa. */
    private void ledLoop() {
        long lastFront = 0;
        boolean wasOn = cfg.b("ledOn");
        String lastRim = null, lastRgb = null;
        while (running) {
            try {
                boolean on = cfg.b("ledOn");
                String st = ledState();
                if (ledScanning) {
                    lastRim = lastRgb = null;                 // đang dò mã đèn: không ghi đè
                } else if (!on) {
                    if (wasOn) led.show("505,504", true);   // vừa tắt tính năng đèn: tắt viền và đèn đế
                    lastRim = lastRgb = null;
                } else if (cfg.b("ledStatus") && !st.equals("Idle") && !st.equals("Music")) {
                    led.show(cfg.s("led" + st), false);      // đang nghe / nghĩ / nói
                    lastRim = lastRgb = null;
                } else {
                    boolean night = cfg.b("rgbNight") && LedFx.night(java.util.Calendar.getInstance(tz()).get(java.util.Calendar.HOUR_OF_DAY),
                            (int) parseD(cfg.s("rgbNightFrom"), 22), (int) parseD(cfg.s("rgbNightTo"), 6));
                    long nowMs = System.currentTimeMillis(), stepMs = (long) (Math.max(0.3, parseD(cfg.s("rgbSpeed"), 3)) * 1000);
                    String rgb = night ? LedFx.RGB_OFF : LedFx.code(cfg.s("rgbMode"), cfg.s("rgbColor"), cfg.s("rgbColor2"), player.isPlaying(),
                            nowMs, stepMs, cfg.s("ledIdle"), cfg.s("ledMusic"), cfg.s("rgbFw"));
                    String rim = LedFx.rim(cfg.s("rgbMode"), cfg.b("rimOn") && !night, rgb, player.isPlaying(), nowMs, stepMs);
                    boolean changed = !rim.equals(lastRim) || !rgb.equals(lastRgb);
                    if (!rim.equals(lastRim)) led.show(rim + "," + rgb, true);     // mã viền có thể làm tắt đèn đế: gửi viền trước
                    else if (!rgb.equals(lastRgb)) led.show(rgb, true);
                    if (changed) brightLater();
                    lastRim = rim;
                    lastRgb = rgb;
                }
                wasOn = on;
                long now = System.currentTimeMillis();
                if (cfg.b("keepFront") && !MainActivity.visible && now - lastFront > 30000) {
                    lastFront = now;
                    try {
                        startActivity(new Intent(this, MainActivity.class)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
                    } catch (Exception e) { L.i("Không mở được màn hình app: " + e.getMessage()); }
                }
                Thread.sleep(250);
            } catch (InterruptedException e) {
                return;
            } catch (Throwable e) {
                L.e("Đèn LED", e);
                try { Thread.sleep(1000); } catch (InterruptedException ie) { return; }
            }
        }
    }

    String ledState() {
        String s = (xiaozhi.isActive() ? xiaozhi.status : state).toLowerCase();
        if (s.contains("nói")) return "Speaking";
        if (s.contains("nghe") && !s.contains("nhận")) return "Listening";
        if (xiaozhi.isActive() || !s.equals("sẵn sàng")) return "Thinking";
        if (player.isPlaying()) return "Music";
        return "Idle";
    }

    private boolean warnedNoStt = false;

    /** Một lượt ở chế độ Xiaozhi: bấm nút thì vào phiên ngay; chế độ từ đánh thức thì nghe tên trước. */
    private void xiaozhiTurn(boolean manual) throws Exception {
        if (manual) {
            xiaozhi.runSession(null);
            state = "sẵn sàng";
            return;
        }
        // Từ đánh thức ở chế độ Xiaozhi cần dịch vụ nhận dạng giọng nói (Groq) để nhận ra tên gọi
        if (cfg.s("sttKey").isEmpty()) {
            if (!warnedNoStt) { L.i("Từ đánh thức cần khóa nhận dạng giọng nói (Groq). Tạm dùng nút Nghe."); warnedNoStt = true; }
            synchronized (lock) { lock.wait(5000); }
            return;
        }
        warnedNoStt = false;
        byte[] wav = mic.recordUtterance(15000, 900, 8000);
        if (wav == null) return;
        String text = stt.transcribe(wav);
        String rest = afterWakeWord(text);
        if (rest == null) return;
        L.i("Đã gọi từ đánh thức: " + text);
        xiaozhi.runSession(rest.length() < 2 ? null : rest);
        state = "sẵn sàng";
    }

    private void runAndWait(final String text, final boolean sayOnly) {
        Future<String> f = brain.submit(new Callable<String>() {
            @Override public String call() { return sayOnly ? sayNow(text) : handle(text); }
        });
        try { f.get(); } catch (Exception ignored) { }
    }

    /** Gửi câu hỏi dạng chữ (từ web), chờ trả lời. */
    public String askAndWait(final String text) throws Exception {
        return brain.submit(new Callable<String>() {
            @Override public String call() { return handle(text); }
        }).get();
    }

    /** Số câu loa còn phải tự nói (đang chờ đọc / đang tìm câu trả lời): Xiaozhi đợi nói xong mới nghe tiếp. */
    final java.util.concurrent.atomic.AtomicInteger pendingSay = new java.util.concurrent.atomic.AtomicInteger();

    public void sayAsync(final String text) {
        pendingSay.incrementAndGet();
        brain.submit(new Callable<String>() {
            @Override public String call() { try { return sayNow(text); } finally { pendingSay.decrementAndGet(); } }
        });
    }

    /** Việc trả lời chạy nền (thời tiết, tin tức, tìm trên mạng…): tính là "loa còn phải nói" tới khi xong. */
    Runnable tracked(final Runnable r) {
        pendingSay.incrementAndGet();
        return new Runnable() { @Override public void run() { try { r.run(); } finally { pendingSay.decrementAndGet(); } } };
    }

    /** Loa đang / sắp tự nói câu trả lời. */
    boolean speakingLocal() { return pendingSay.get() > 0 || state.startsWith("đang nói"); }

    private String sayNow(String text) {
        state = "đang nói";
        player.duck(true);
        speaker.say(text);
        player.duck(false);
        state = "sẵn sàng";
        return text;
    }

    /** Xử lý một câu: lệnh điều khiển cục bộ trước, còn lại hỏi Claude. */
    String handle(String text) {
        cancelReply = false;
        newQuestion(text);
        final int tn = turn;
        String answer = localCommand(text);
        Speaker.Talk talk = null;
        if (answer == null && isXiaozhiMode()) {
            state = "đang hỏi Xiaozhi";
            String a = xiaozhi.runSession(text);      // máy chủ Xiaozhi tự đọc câu trả lời
            state = "sẵn sàng";
            showAnswer(tn, a);
            return a.isEmpty() ? "(Không nhận được câu trả lời)" : a;
        }
        if (answer == null) {
            state = "đang suy nghĩ";
            player.duck(true);
            try {
                if ("openai".equals(cfg.s("mode"))) answer = oa.ask(text);
                else {                                              // Claude viết tới đâu loa đọc tới đó
                    final long t0 = System.currentTimeMillis();
                    talk = speaker.new Talk(new Runnable() { @Override public void run() {
                        state = "đang nói";
                        latency = String.format(java.util.Locale.US, "%.1f giây từ lúc gửi câu hỏi", (System.currentTimeMillis() - t0) / 1000.0);
                        L.i("Phản hồi: bắt đầu đọc sau " + latency);
                    } });
                    captionOn(tn);
                    answer = claude.ask(text, talk);
                }
            } catch (Exception e) {
                L.e("Claude", e);
                answer = "Xin lỗi, mình không kết nối được tới trợ lý. " + shortErr(e);
            }
        }
        L.i("Trả lời: " + answer);
        if (talk != null && talk.any()) {
            if (cancelReply) speaker.stop();
            if (answer.startsWith("Xin lỗi, mình không")) talk.text("\n" + answer);   // lỗi hoặc bị từ chối giữa chừng
            talk.finish();
            speaker.caption = null;
            player.duck(false);
            state = "sẵn sàng";
            showAnswer(tn, answer);
            return answer;
        }
        if (cancelReply) { L.i("Đã dừng: không đọc câu trả lời"); state = "sẵn sàng"; player.duck(false); speaker.caption = null; showAnswer(tn, answer); return answer; }
        captionOn(tn);
        try { sayNow(answer); } finally { speaker.caption = null; showAnswer(tn, answer); }
        return answer;
    }

    private static String shortErr(Exception e) {
        String m = String.valueOf(e.getMessage());
        if (Claude.noMoney(m)) return "Tài khoản Claude đã hết tiền, hãy nạp thêm.";
        if (m.contains("401")) return "Khóa API không đúng.";
        if (m.contains("429")) return "Hết hạn mức, thử lại sau.";
        if (m.contains("Chưa nhập")) return m + ".";
        if (m.contains("Không tìm thấy model")) return "Không tìm thấy model phù hợp.";
        return "Hãy xem nhật ký trên trang web.";
    }

    String afterWakeWord(String text) { return Commands.afterWakeWord(text, cfg.s("wakeWords")); }

    /** Lệnh điều khiển ngay trên loa. Trả về câu xác nhận, hoặc null nếu không phải lệnh. */
    /** Có app khác (ví dụ AI BOX) đang phát nhạc trên loa trong khi XLUC R1 không phát gì. */
    boolean otherAppPlaying() {
        try {
            return am.isMusicActive() && bgm.playing().isEmpty() && !player.isPlaying() && !player.isPaused() && "sẵn sàng".equals(state)
                    && !xiaozhi.isActive();
        } catch (Throwable e) { return false; }
    }

    /** Xin quyền phát âm thanh rồi trả lại: app nhạc khác (đúng chuẩn Android) sẽ dừng phát. */
    void silenceOthers() {
        AudioManager.OnAudioFocusChangeListener l = new AudioManager.OnAudioFocusChangeListener() {
            @Override public void onAudioFocusChange(int c) { }
        };
        am.requestAudioFocus(l, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN);
        try { Thread.sleep(1500); } catch (InterruptedException ignored) { }
        if (!player.isPlaying()) am.abandonAudioFocus(l);
        L.i(am.isMusicActive() && !player.isPlaying() ? "App kia vẫn phát: hãy tắt hoặc gỡ app đó (xem hướng dẫn)" : "Đã dừng nhạc của app khác");
    }

    static double parseD(String s, double def) { try { return Double.parseDouble(s.trim()); } catch (Exception e) { return def; } }

    volatile boolean ledScanning = false;
    volatile String ledScanCode = "";

    /** Dò mã đèn: hiện lần lượt từng mã trong danh sách, mỗi mã `ms` mili giây, để người dùng nhìn đèn mà ghi lại. */
    void ledScan(final java.util.List<Integer> codes, final int ms) {
        if (ledScanning) { ledScanning = false; return; }
        ledScanning = true;
        new Thread(new Runnable() { @Override public void run() {
            try {
                for (int c : codes) {
                    if (!ledScanning) break;
                    ledScanCode = String.valueOf(c);
                    led.show("505,504," + c, true);           // tắt hết rồi hiện mã đang thử
                    Thread.sleep(ms);
                }
            } catch (InterruptedException ignored) {
            } finally { ledScanning = false; ledScanCode = ""; led.forget(); }
        } }, "led-scan").start();
    }

    // ------------------------------------------------------------------ độ sáng đèn (thử nghiệm)
    // Mã đèn của loa (msgcenter) không có độ sáng. Thử cách khác: nếu loa có đèn trong /sys/class/leds thì dùng quyền root
    // hạ độ sáng các đèn đang sáng sau mỗi lần đổi màu.

    volatile String brightInfo = "";
    private volatile long brightAt = 0;
    private volatile boolean brightBusy = false;

    static String brightScript(int pct) {
        return "for d in /sys/class/leds/*; do m=$(cat $d/max_brightness 2>/dev/null); b=$(cat $d/brightness 2>/dev/null); "
                + "[ -n \"$m\" ] && [ -n \"$b\" ] && [ \"$b\" -gt 0 ] && echo $(( (m*" + pct + "+99)/100 )) > $d/brightness; done";
    }

    /** Dò các đèn điều khiển được (Cài đặt → Đèn LED → Dò độ sáng). */
    String probeBright() {
        try {
            String out = Root.run("ls /sys/class/leds 2>&1; for d in /sys/class/leds/*; do echo \"$(basename $d): $(cat $d/brightness 2>/dev/null)/$(cat $d/max_brightness 2>/dev/null)\"; done", 10000).trim();
            brightInfo = out.isEmpty() || out.contains("No such file") ? "Loa không có đèn chỉnh độ sáng được (không thấy /sys/class/leds)" : out;
        } catch (Throwable e) { brightInfo = "Không dò được: " + e.getMessage(); }
        L.i("Đèn (độ sáng): " + brightInfo.replace('\n', ' '));
        return brightInfo;
    }

    /** Sau khi đổi màu: hạ độ sáng (nếu đặt dưới 100%), tối đa 1 lần / 0,7 giây. */
    private void brightLater() {
        final int pct = Math.max(5, Math.min(100, cfg.i("ledBright")));
        if (pct >= 100 || brightBusy || System.currentTimeMillis() - brightAt < 700) return;
        brightBusy = true;
        brightAt = System.currentTimeMillis();
        new Thread(new Runnable() { @Override public void run() {
            try { Thread.sleep(120); Root.run(brightScript(pct), 5000); }
            catch (Throwable e) { L.i("Không hạ được độ sáng đèn: " + e.getMessage()); }
            finally { brightBusy = false; }
        } }, "led-bright").start();
    }

    /** Lệnh đèn bằng giọng nói. */
    String setLight(String what, int color) {
        JSONObject u = new JSONObject();
        String msg;
        try {
            switch (what) {
                case "off": u.put("rgbMode", "off").put("rimOn", "false"); msg = "Đã tắt đèn."; break;
                case "on":
                    u.put("ledOn", "true").put("rimOn", "true");
                    if ("off".equals(cfg.s("rgbMode"))) u.put("rgbMode", "solid");
                    msg = "Đã bật đèn."; break;
                case "solid": u.put("ledOn", "true").put("rgbMode", "solid").put("rgbColor", String.valueOf(color));
                    msg = "Đã đổi đèn sang màu " + LedFx.colorName(color) + "."; break;
                case "rainbow": u.put("ledOn", "true").put("rgbMode", "rainbow"); msg = "Đèn cầu vồng đây."; break;
                case "blink": u.put("ledOn", "true").put("rgbMode", "blink"); msg = "Đèn nhấp nháy."; break;
                case "music": u.put("ledOn", "true").put("rgbMode", "music"); msg = "Đèn sẽ đổi màu theo nhạc."; break;
                default: return null;
            }
            cfg.update(u);
        } catch (Exception e) { return null; }
        led.forget();
        return msg;
    }

    String localCommand(String text) { return localCommand(text, false); }

    /**
     * Lệnh điều khiển ngay trên loa. Trả về câu xác nhận, hoặc null nếu không phải lệnh.
     * async = gọi từ luồng nhận tin của Xiaozhi: việc cần mạng (thời tiết) chạy riêng rồi tự đọc, trả về "".
     */
    String localCommand(String text, boolean async) {
        if (!async) { String h = tryHome(text); if (h != null) return h; }
        Commands.Cmd c = Commands.parse(text);
        if (c == null) return null;
        L.i("Lệnh trên loa: " + c);
        switch (c.type) {
            case STOP:
                if (ringing) { ringing = false; speaker.stop(); return "Đã tắt."; }
                player.stop(); bgm.stop(); return "Đã dừng.";
            case TIMER: return timerCommand(text);
            case SEARCH: {
                if (!isXiaozhiMode()) return null;                 // Claude / AI miễn phí tự tìm trên mạng
                final String q = c.query;
                if (!async) return searchAnswer(q);
                new Thread(tracked(new Runnable() { @Override public void run() {
                    String a = searchAnswer(q);
                    sayAnswer(a);
                } }), "search").start();
                return "";
            }
            case BT: {
                final boolean on = c.value == 1;
                if (!async) return setBluetooth(on);
                new Thread(tracked(new Runnable() { @Override public void run() {
                    if (on) sayAsync("Đang bật Bluetooth.");
                    String m = setBluetooth(on);
                    sayAnswer(m);
                } }), "bt-voice").start();
                return "";
            }
            case INFO: {
                long now = System.currentTimeMillis();
                switch (c.query) {
                    case "time": return Lunar.time(now, tz());
                    case "date": return Lunar.date(now, tz(), c.value);
                    case "lunar": return Lunar.lunar(now, tz(), c.value);
                    case "tet": return Lunar.tet(now, tz());
                    default: {
                        if (!async) return news.answer();
                        new Thread(tracked(new Runnable() { @Override public void run() {
                            String a = news.answer();
                            sayAnswer(a);
                        } }), "news").start();
                        return "";
                    }
                }
            }
            case FAV: return favCommand(c.value);
            case PLIST: return playlistCommand(c);
            case WEATHER: {
                String q = c.query;
                final boolean rain = q.startsWith("rain:");
                final String place = q.substring(q.indexOf(':') + 1);
                final int day = c.value;
                if (!async) return weather.answer(place, day, rain);
                new Thread(tracked(new Runnable() { @Override public void run() {
                    String a = weather.answer(place, day, rain);
                    L.i("Thời tiết: " + a);
                    sayAnswer(a);
                } }), "weather").start();
                return "";
            }
            case VOLUME_SET: setVolume(c.value); return "Âm lượng " + getVolume() + " phần trăm.";
            case VOLUME_UP: return stepVolume(c.value);
            case VOLUME_DOWN: return stepVolume(-c.value);
            case VOLUME_GET: return "Âm lượng đang là " + getVolume() + " phần trăm.";
            case RESET: claude.reset(); oa.reset(); return "Được, mình bắt đầu cuộc trò chuyện mới.";
            case MUSIC: {                                 // "bật nhạc", "mở radio": không cần cài trước
                String u = cfg.s("radioUrl");
                if (u.isEmpty()) u = c.value == 1 ? "radio: VOV1" : "nhạc trẻ hay nhất";
                playAsync(u);
                return c.value == 1 ? "Đang mở radio." : "Đang mở nhạc.";
            }
            case LIGHT: return setLight(c.query, c.value);
            case PLAY: playAsync(c.query); return "Đang tìm bài " + c.query + ".";
            case RADIO: playAsync("radio: " + c.query); return "Đang mở đài " + c.query + ".";
            case NEXT: player.next(); return "Chuyển bài.";
            case MODE: {
                try {
                    JSONObject u = new JSONObject();
                    String m;
                    switch (c.query) {
                        case "shuffle-on": u.put("playShuffle", "true"); m = "Đã bật nghe ngẫu nhiên."; break;
                        case "shuffle-off": u.put("playShuffle", "false"); m = "Đã tắt nghe ngẫu nhiên."; break;
                        case "repeat-one": u.put("playRepeat", "2"); m = "Sẽ lặp lại bài này."; break;
                        case "repeat-all": u.put("playRepeat", "1"); m = "Sẽ lặp lại cả danh sách."; break;
                        default: u.put("playRepeat", "0"); m = "Đã tắt lặp lại."; break;
                    }
                    cfg.update(u);
                    applyPlayMode();
                    return m;
                } catch (Exception e) { return null; }
            }
            default: return null;
        }
    }

    /** Lệnh thiết bị trong nhà gửi Home Assistant; null nếu không phải / HA không hiểu. */
    String tryHome(String text) {
        if (!ha.voiceEnabled() || !HomeAssistant.homeLike(text)) return null;
        String a = ha.process(text);
        if (a != null) L.i("Home Assistant: " + a);
        return a;
    }

    /** Tìm trên mạng rồi đọc vài kết quả đầu (chế độ Xiaozhi: máy chủ Xiaozhi không tự tìm được). */
    String searchAnswer(String q) {
        L.i("Tìm trên mạng: " + q);
        java.util.List<WebSearch.Hit> hits = WebSearch.search(q, 5);
        if (hits.isEmpty()) return "Mình không tìm thấy gì trên mạng về " + q + ".";
        if (oa.usable()) {                                      // có khóa Groq / AI miễn phí: tóm tắt thành câu trả lời tự nhiên
            try { return oa.answerFrom(q, WebSearch.asText(hits)); }
            catch (Exception e) { L.i("Tóm tắt kết quả tìm kiếm lỗi (" + e.getMessage() + "), đọc kết quả"); }
        }
        if (hits.size() > 3) hits = hits.subList(0, 3);
        StringBuilder b = new StringBuilder("Trên mạng có: ");
        for (WebSearch.Hit h : hits) {
            String one = h.title + (h.snippet.isEmpty() ? "" : ". " + h.snippet);
            if (b.length() + one.length() > 520) break;
            b.append(one).append(one.matches(".*[.!?]$") ? " " : ". ");
        }
        return b.toString().trim();
    }

    /** Báo thức bằng nhạc: mở nhỏ rồi to dần trong 1 phút. */
    private void rampVolume() {
        final int target = getVolume();
        final int start = Math.max(5, target / 5);
        setVolume(start);
        new Thread(new Runnable() { @Override public void run() {
            try {
                for (int i = 1; i <= 20; i++) {
                    Thread.sleep(3000);
                    int want = start + (target - start) * (i - 1) / 19;
                    if (getVolume() > want + 10) return;              // người dùng đã chỉnh tay
                    setVolume(start + (target - start) * i / 20);
                }
            } catch (InterruptedException ignored) { }
        } }, "alarm-ramp").start();
    }

    // ------------------------------------------------------------------ dịch vụ phụ: DLNA, Home Assistant, Bluetooth

    private String dlnaKey = "", mqttKey = "", btKey = "";

    synchronized void applyServices() {
        eq.apply(cfg);
        String dk = cfg.b("dlnaOn") + "|" + cfg.s("dlnaName");
        if (!dk.equals(dlnaKey)) {
            dlnaKey = dk;
            if (dlna != null) dlna.stop();
            dlna = null;
            if (cfg.b("dlnaOn") && !"off".equals(System.getProperty("r1.dlna"))) {
                dlna = new Dlna(dlnaTarget(), cfg.s("dlnaName"), new java.io.File(getFilesDir(), "dlna-uuid"));
                dlna.start();
            }
        }
        String mk = cfg.s("mqttHost") + "|" + cfg.s("mqttPort") + "|" + cfg.s("mqttUser") + "|" + cfg.s("mqttPass") + "|" + cfg.s("mqttPrefix") + "|" + cfg.s("hostName");
        if (!mk.equals(mqttKey)) { mqttKey = mk; ha.apply(updater.currentName()); }
        final String bk = cfg.b("btOn") + "|" + cfg.s("btName");
        if (!bk.equals(btKey)) {
            boolean first = btKey.isEmpty();
            btKey = bk;
            if (!(first && !cfg.b("btOn"))) {                          // lúc khởi động, chế độ tắt: không đụng Bluetooth
                new Thread(new Runnable() { @Override public void run() { bt.apply(cfg.b("btOn"), cfg.s("btName")); } }, "bt").start();
            }
        }
    }

    Dlna.Target dlnaTarget() {
        return new Dlna.Target() {
            @Override public void play(String url, String title, String artist, String thumb) {
                java.util.List<Music.Item> l = new java.util.ArrayList<>();
                Music.Item it = new Music.Item(title, url, url).meta(artist, thumb, 0);
                it.cast = true;
                l.add(it);
                player.playList(l, 0);
            }
            @Override public void resume() { if (player.isPaused()) player.togglePause(); }
            @Override public void pause() { if (player.isPlaying()) player.togglePause(); }
            @Override public void stop() { player.stop(); }
            @Override public void seek(long ms) { player.seek(ms); }
            @Override public void next() { player.next(); }
            @Override public void prev() { player.prev(); }
            @Override public int volume() { return getVolume(); }
            @Override public void setVolume(int pct) { TroLyService.this.setVolume(pct); }
            @Override public String state() {
                return player.isPlaying() ? "PLAYING" : player.isPaused() ? "PAUSED_PLAYBACK" : !player.title().isEmpty() ? "TRANSITIONING" : "STOPPED";
            }
            @Override public long position() { return player.position(); }
            @Override public long duration() { return player.duration(); }
            @Override public String currentUrl() { Music.Item c = player.current(); return c == null ? "" : c.q; }
        };
    }

    HomeAssistant.Speaker haSpeaker() {
        return new HomeAssistant.Speaker() {
            @Override public JSONObject state() throws Exception {
                Music.Item c = player.current();
                return new JSONObject().put("state", player.isPlaying() ? "đang phát" : player.isPaused() ? "tạm dừng" : state)
                        .put("volume", getVolume()).put("title", player.title()).put("artist", c == null ? "" : c.artist)
                        .put("playing", player.isPlaying()).put("light", cfg.b("ledOn") && !"off".equals(cfg.s("rgbMode")) ? "ON" : "OFF");
            }
            @Override public void setVolume(int pct) { TroLyService.this.setVolume(pct); }
            @Override public void light(boolean on) { setLight(on ? "on" : "off", 0); }
            @Override public void say(String text) { sayAsync(text); }
            @Override public void play(String q) { playAsync(q); }
            @Override public void stop() { player.stop(); speaker.stop(); }
            @Override public void next() { player.next(); }
        };
    }

    // ------------------------------------------------------------------ phát tiếp sau mất điện, âm lượng ban đêm

    private void resumePlay(Resume.State s) {
        try {
            for (int i = 0; i < 36 && !Net.online(); i++) Thread.sleep(5000);   // chờ WiFi tối đa 3 phút
            Thread.sleep(5000);
            if (!player.title().isEmpty() || isBusy()) return;                      // người dùng đã mở thứ khác
            if (s.volume >= 0) setVolume(s.volume);
            Music.Item it = s.queue.get(s.index);
            L.i("Phát tiếp sau khi loa khởi động lại: " + it.title);
            player.playList(s.queue, s.index);
            if (s.pos > 10000 && it.dur > 0) {
                for (int i = 0; i < 60 && !player.isPlaying(); i++) Thread.sleep(500);
                if (player.isPlaying()) player.seek(s.pos);
            }
        } catch (Throwable e) { L.e("Phát tiếp", e); }
    }

    private void saveResume() {
        if (!cfg.b("resumeOnBoot")) return;
        boolean active = !player.title().isEmpty() && !player.isPaused();
        resume.save(player.queue(), player.index(), player.position(), getVolume(), active);
    }

    private int nightPrevVol = -1;
    private Boolean wasNight = null;

    private void nightCheck() {
        int h = java.util.Calendar.getInstance(tz()).get(java.util.Calendar.HOUR_OF_DAY);
        boolean night = cfg.b("nightVol") && LedFx.night(h, cfg.i("nightVolFrom"), cfg.i("nightVolTo"));
        int max = Math.max(5, Math.min(100, cfg.i("nightVolMax")));
        if (night && !Boolean.TRUE.equals(wasNight)) {
            int v = getVolume();
            if (v > max) { nightPrevVol = v; setVolume(max); L.i("Ban đêm: giảm âm lượng xuống " + max + "%"); }
        } else if (!night && Boolean.TRUE.equals(wasNight)) {
            if (nightPrevVol >= 0 && getVolume() <= max) { setVolume(nightPrevVol); L.i("Hết ban đêm: trả âm lượng " + nightPrevVol + "%"); }
            nightPrevVol = -1;
        }
        wasNight = night;
    }

    // ------------------------------------------------------------------ tự phục hồi

    private boolean pingSelf() {
        try {
            java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL("http://127.0.0.1:" + WebServer.port + "/api/ping")
                    .openConnection(java.net.Proxy.NO_PROXY);
            c.setConnectTimeout(5000);
            c.setReadTimeout(8000);
            int code = c.getResponseCode();
            c.disconnect();
            return code == 200;
        } catch (Exception e) { return false; }
    }

    /** Kiểm tra nhanh các phần chính (sau khi cập nhật). */
    String selfCheck() {
        java.util.List<String> bad = new java.util.ArrayList<>();
        if (!pingSelf()) bad.add("trang điều khiển không trả lời");
        if (!Net.online()) bad.add("chưa có mạng");
        if (String.valueOf(Tls.tlsInfo).toLowerCase(java.util.Locale.US).contains("lỗi")) bad.add("TLS: " + Tls.tlsInfo);
        if (L.errorCount() > 0) bad.add(L.errorCount() + " lỗi đã lưu");
        return bad.isEmpty() ? "ổn (trang web, mạng, trình phát " + player.engineName() + ")" : "có vấn đề: " + android.text.TextUtils.join("; ", bad);
    }

    static final String KEY_SERVICE = "vn.r1.troly/vn.r1.troly.KeyService";

    /**
     * Bật dịch vụ trợ năng nhận nút bấm (qua ADB nội bộ, không cần root): nút chạy cả khi app khác che màn hình.
     * Sau khi cập nhật app, Android hay để tên dịch vụ trong cài đặt nhưng không chạy lại: gỡ ra rồi bật lại.
     */
    private void enableKeyService() {
        if ("off".equals(System.getProperty("r1.keysvc"))) return;
        try { Thread.sleep(15000); } catch (InterruptedException e) { return; }
        for (int k = 0; running; k++) {
            if (!KeyService.running) {
                try {
                    String cur = android.provider.Settings.Secure.getString(getContentResolver(), "enabled_accessibility_services");
                    String[] cmd = keyServiceCmds(cur);
                    String out = Root.shell(cmd[0], 15000);
                    if (cmd[1] != null) { Thread.sleep(1500); out += Root.shell(cmd[1], 15000); }
                    if (k == 0) L.i("Bật nhận nút bấm qua trợ năng" + (out.trim().isEmpty() ? "" : ": " + out.trim()));
                } catch (InterruptedException e) { return;
                } catch (Throwable e) { if (k == 0) L.i("Chưa bật được nhận nút qua trợ năng (" + e.getMessage() + ")"); }
            }
            try { Thread.sleep(k < 3 ? 60000 : 600000); } catch (InterruptedException e) { return; }
        }
    }

    /** Lệnh bật dịch vụ: nếu tên đã có sẵn mà dịch vụ không chạy thì phần đầu gỡ, phần sau thêm lại. */
    static String[] keyServiceCmds(String cur) {
        StringBuilder rest = new StringBuilder();
        boolean had = false;
        if (cur != null) for (String x : cur.trim().split(":")) {
            if (x.isEmpty() || x.equals("null")) continue;
            if (x.equals(KEY_SERVICE) || x.equals("vn.r1.troly/.KeyService")) { had = true; continue; }
            if (rest.length() > 0) rest.append(':');
            rest.append(x);
        }
        String put = "settings put secure enabled_accessibility_services ", on = "; settings put secure accessibility_enabled 1";
        String add = put + (rest.length() == 0 ? "" : rest + ":") + KEY_SERVICE + on;
        if (!had) return new String[]{add, null};
        return new String[]{rest.length() == 0 ? "settings put secure accessibility_enabled 0; " + put + "''" : put + rest, add};
    }

    private void restartApp(String why) {
        L.e("Tự phục hồi: " + why + " — khởi động lại app", null);
        saveResume();
        Crash.restartApp(this);
    }

    private void watchdog() {
        if ("off".equals(System.getProperty("r1.watchdog"))) return;
        final long step = 30000;
        android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
        int webFails = 0, stalls = 0, stallFix = 0;
        long stuckSince = 0, xzSince = 0;
        long lastPos = -1, startedAt = System.currentTimeMillis();
        boolean checked = !justUpdated;
        while (running) {
            try {
                Thread.sleep(step);
                long now = System.currentTimeMillis();
                if (!checked && now - startedAt > 60000) {
                    checked = true;
                    health = "Sau khi cập nhật lên " + updater.currentName() + ": " + selfCheck();
                    L.i(health);
                }
                if (!cfg.b("watchdog")) { mainBeat = now; continue; }
                // Trạng thái kẹt (đèn "đang nghĩ" mãi, loa không nghe lệnh): đặt lại
                boolean xzOn = xiaozhi.isActive();
                xzSince = xzOn ? Math.max(xzSince == 0 ? now : xzSince, xiaozhi.lastTurn) : 0;      // còn hỏi đáp thì không tính là kẹt
                if (xzOn && now - xzSince > 5 * 60000L) { L.e("Tự phục hồi: phiên Xiaozhi 5 phút không có câu nào, kết thúc", null); xiaozhi.endSession(); xzSince = 0; }
                boolean stuck = !xzOn && !ringing && !"sẵn sàng".equals(state) && !state.startsWith("đang nói");
                stuckSince = stuck ? (stuckSince == 0 ? now : stuckSince) : 0;
                if (stuck && now - stuckSince > 3 * 60000L) {
                    L.e("Tự phục hồi: kẹt ở trạng thái “" + state + "” quá 3 phút, đặt lại", null);
                    state = "sẵn sàng";
                    player.duck(false);
                    stuckSince = 0;
                }
                if (now - mainBeat > step * 4) { restartApp("luồng chính của app bị treo"); return; }
                main.post(new Runnable() { @Override public void run() { mainBeat = System.currentTimeMillis(); } });
                if (pingSelf()) webFails = 0;
                else if (++webFails >= 3) { restartApp("trang điều khiển không trả lời"); return; }
                if (player.isPlaying() && !player.isPaused()) {
                    long p = player.position();
                    if (p == lastPos) {
                        if (++stalls >= 2) {                                   // đứng yên 1 phút
                            stalls = 0;
                            if (stallFix++ == 0) { L.i("Nhạc bị đứng: mở lại bài"); player.jumpTo(player.index()); }
                            else { L.i("Nhạc vẫn đứng: chuyển bài"); stallFix = 0; player.next(); }
                        }
                    } else { stalls = 0; if (p > lastPos + step) stallFix = 0; }
                    lastPos = p;
                } else { stalls = 0; lastPos = -1; }
            } catch (InterruptedException e) { return;
            } catch (Throwable e) { L.e("Tự phục hồi", e); }
        }
    }

    TimeZone tz() {
        String id = cfg.s("timeZone").trim();
        TimeZone z = TimeZone.getTimeZone(id.isEmpty() ? "Asia/Ho_Chi_Minh" : id);
        L.timeZone(z);
        return z;
    }

    String timerCommand(String text) {
        long now = System.currentTimeMillis();
        Timers.Spec sp = Timers.parse(text, now, tz());
        if (sp == null) return null;
        switch (sp.op) {
            case "cancel": {
                boolean wasRinging = ringing && (Timers.ALARM.equals(sp.kind) || Timers.TIMER.equals(sp.kind) || Timers.REMIND.equals(sp.kind));
                if (wasRinging) { ringing = false; speaker.stop(); }
                int n = timers.cancel(sp.kind);
                if (n == 0 && wasRinging) return "Đã tắt chuông.";
                String what = Timers.ALARM.equals(sp.kind) ? "báo thức" : Timers.REMIND.equals(sp.kind) ? "lời nhắc"
                        : Timers.SLEEP.equals(sp.kind) ? "hẹn giờ tắt nhạc" : "hẹn giờ";
                return n == 0 ? "Không có " + what + " nào." : "Đã hủy " + (n > 1 ? n + " " : "") + what + ".";
            }
            case "list": return timers.describe(now, tz());
            default:
                try { timers.add(sp); } catch (Exception e) { return String.valueOf(e.getMessage()) + "."; }
                L.i("Đã đặt: " + sp);
                return Timers.confirm(sp, now, tz());
        }
    }

    /** Kiểm tra hẹn giờ mỗi giây. */
    private void timerLoop() {
        int tick = 0;
        while (running) {
            try {
                Thread.sleep(1000);
                tick++;
                for (Timers.Entry e : timers.due(System.currentTimeMillis(), tz())) fire(e);
                if (tick % 2 == 0 && dlna != null) dlna.tick();
                if (tick % 10 == 0) { saveResume(); markListening(); }
                if (tick % 30 == 1) nightCheck();
                if (tick == 600) updater.markHealthy();
                if (tick % 30 == 5) btAutoOff();             // chạy ổn 10 phút sau khi cập nhật
            } catch (InterruptedException e) { return;
            } catch (Throwable e) { L.e("Hẹn giờ", e); }
        }
    }

    private void fire(final Timers.Entry e) {
        L.i("Tới giờ: " + e.kind + (e.label.isEmpty() ? "" : " — " + e.label));
        if (Timers.SLEEP.equals(e.kind)) { player.stop(); bgm.stop(); L.i("Hẹn giờ tắt nhạc: đã tắt"); return; }
        final String msg = Timers.ring(e, System.currentTimeMillis(), tz());
        final boolean music = Timers.ALARM.equals(e.kind) && !e.action.isEmpty();
        final int times = music ? 1 : Timers.ALARM.equals(e.kind) ? 4 : 2;
        ringing = true;
        brain.submit(new Callable<String>() {
            @Override public String call() {
                String old = state;
                state = "báo giờ";
                player.duck(true);
                final int before = getVolume();
                int av = Math.max(0, Math.min(100, cfg.i("alarmVol")));
                if (av > 0) setVolume(av);                     // âm lượng báo thức riêng
                try {
                    for (int i = 0; i < times && ringing; i++) {
                        if (i > 0) Thread.sleep(Timers.ALARM.equals(e.kind) ? 8000 : 3000);
                        if (!ringing) break;
                        speaker.alarmSound();
                        if (ringing) speaker.say(msg);
                    }
                } catch (InterruptedException ignored) {
                } finally {
                    ringing = false;
                    player.duck(false);
                    state = "sẵn sàng".equals(old) || "báo giờ".equals(old) ? "sẵn sàng" : old;
                    if (av > 0 && !music) setVolume(before);   // kêu xong trả lại âm lượng thiết bị
                }
                if (music) rampVolume();
                if (music) playAsync(e.action.matches("(?i)(?:đài|radio|kênh) .+") ? "radio: " + e.action.replaceFirst("^\\S+ ", "")
                        : Commands.radioName(e.action) != null ? "radio: " + e.action : e.action);
                return msg;
            }
        });
    }

    /** Ghi chỗ đang nghe của podcast / truyện / video dài. */
    private void markListening() {
        try {
            Music.Item cur = player.current();
            if (player.isPlaying() && Playlists.isLong(cur)) playlists.mark(cur, player.position(), System.currentTimeMillis());
        } catch (Throwable e) { L.e("Nghe dở", e); }
    }

    String playlistCommand(Commands.Cmd c) {
        String name = c.query;
        switch (c.value) {
            case 0: {
                java.util.List<Music.Item> q = player.queue();
                if (q.isEmpty() || player.title().isEmpty()) return "Chưa có bài nào đang phát để lưu.";
                try { String n = playlists.put(name, q); return "Đã lưu " + q.size() + " bài thành danh sách " + n + "."; }
                catch (Exception e) { return e.getMessage() + "."; }
            }
            case 1: {
                Music.Item cur = player.current();
                if (cur == null) return "Chưa có bài nào đang phát.";
                try { int k = playlists.add(name, cur); return "Đã thêm " + cur.title + " vào danh sách " + Playlists.cleanName(name) + ", giờ có " + k + " bài."; }
                catch (Exception e) { return e.getMessage() + "."; }
            }
            case 2: {
                java.util.List<Music.Item> l = playlists.get(name);
                if (l == null) { playAsync(name); return "Đang tìm " + name + "."; }   // chưa lưu danh sách này: tìm như bài hát
                player.playList(l, player.shuffle ? new java.util.Random().nextInt(l.size()) : 0);
                return "Đang mở danh sách " + playlists.find(name) + ", " + l.size() + " bài.";
            }
            case 3: {
                String n = playlists.find(name);
                return n != null && playlists.remove(n) ? "Đã xóa danh sách " + n + "." : "Không có danh sách tên " + Playlists.cleanName(name) + ".";
            }
            case 4: {
                if (player.isPaused()) { player.togglePause(); return "Phát tiếp."; }
                Music.Item m = playlists.lastMark();
                if (m == null) return "Chưa có bài nào đang nghe dở.";
                java.util.List<Music.Item> one = new java.util.ArrayList<>();
                one.add(m);
                player.playList(one, 0);
                return "Nghe tiếp " + m.title + ".";
            }
            default: {
                Music.Item cur = player.current();
                if (cur == null) return "Chưa có bài nào đang phát.";
                playlists.unmark(cur.q);
                player.seek(0);
                return "Nghe lại từ đầu.";
            }
        }
    }

    String favCommand(int what) {
        Music.Item cur = player.current();
        switch (what) {
            case 0:
                if (cur == null) return "Chưa phát bài nào để lưu.";
                try { return favs.add(cur) ? "Đã lưu " + cur.title + " vào yêu thích." : "Bài này đã có trong yêu thích rồi."; }
                catch (Exception e) { return "Bài này không lưu được."; }
            case 1:
                if (cur == null) return "Chưa phát bài nào.";
                return favs.remove(cur.q) ? "Đã bỏ bài này khỏi yêu thích." : "Bài này không có trong yêu thích.";
            default: {
                java.util.List<Music.Item> l = favs.list();
                if (l.isEmpty()) return "Danh sách yêu thích còn trống. Khi đang nghe bài hay, nói: thích bài này.";
                int from = player.shuffle ? new java.util.Random().nextInt(l.size()) : 0;
                player.playList(l, from);
                return "Đang mở " + l.size() + " bài yêu thích.";
            }
        }
    }

    /** Tìm và phát nhạc ở luồng riêng (tìm trên YouTube / Zing có thể mất vài giây). */
    public void playAsync(final String input) {
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    String t = player.playInput(input);
                    L.i("Đã tìm thấy: " + t);
                } catch (Throwable e) {
                    L.e("Không mở được nhạc \"" + input + "\"", e);
                    sayAsync("Không mở được bài này. " + String.valueOf(e.getMessage()).replaceAll("https?://\\S+", ""));
                }
            }
        }, "music-play").start();
    }

    public int getVolume() {
        int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        return Math.round(am.getStreamVolume(AudioManager.STREAM_MUSIC) * 100f / max);
    }

    /** Tăng / giảm; luôn đổi ít nhất một nấc (loa chỉ có 15 nấc). */
    String stepVolume(int delta) {
        int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC), cur = am.getStreamVolume(AudioManager.STREAM_MUSIC);
        if (delta > 0 && cur >= max) return "Âm lượng đang to nhất rồi.";
        if (delta < 0 && cur <= 0) return "Âm lượng đang ở mức không.";
        int d = Math.round(delta * max / 100f);
        if (d == 0) d = delta > 0 ? 1 : -1;
        am.setStreamVolume(AudioManager.STREAM_MUSIC, Math.max(0, Math.min(max, cur + d)), 0);
        return (delta > 0 ? "Đã tăng âm lượng lên " : "Đã giảm âm lượng xuống ") + getVolume() + " phần trăm.";
    }

    public void setVolume(int pct) {
        pct = Math.max(0, Math.min(100, pct));
        int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        am.setStreamVolume(AudioManager.STREAM_MUSIC, Math.round(pct * max / 100f), 0);
    }

    /** File nhật ký đầy đủ để người dùng tải về gửi đi. */
    String report() {
        StringBuilder b = new StringBuilder();
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("dd/MM/yyyy HH:mm:ss", java.util.Locale.US);
        f.setTimeZone(tz());
        b.append("XLUC R1 ").append(updater.currentName()).append(" · Android ").append(android.os.Build.VERSION.RELEASE)
         .append(" (API ").append(android.os.Build.VERSION.SDK_INT).append(") · ").append(android.os.Build.MODEL).append('\n');
        b.append("Lúc: ").append(f.format(new java.util.Date())).append(" · chạy được ")
         .append(Timers.speakDur(android.os.SystemClock.elapsedRealtime())).append(" từ lúc bật loa\n");
        Runtime rt = Runtime.getRuntime();
        b.append("Bộ nhớ app: ").append((rt.totalMemory() - rt.freeMemory()) >> 20).append("/").append(rt.maxMemory() >> 20).append(" MB")
         .append(" · chế độ ").append(cfg.s("mode")).append(" · trình phát ").append(player.engineName()).append('\n');
        b.append("\n===== LỖI ĐÃ LƯU (").append(L.errorCount()).append(") =====\n");
        String e = L.errors();
        b.append(e.isEmpty() ? "(không có)\n" : e);
        b.append("\n===== NHẬT KÝ GẦN ĐÂY =====\n").append(L.dump());
        return b.toString();
    }

    public JSONObject status() throws Exception {
        return new JSONObject()
                .put("ip", Net.ip())
                .put("port", WebServer.port)
                .put("state", xiaozhi.isActive() ? xiaozhi.status : state)
                .put("volume", getVolume())
                .put("music", player.isPlaying())
                .put("musicUrl", player.title())
                .put("musicArtist", player.current() != null ? player.current().artist : "")
                .put("musicThumb", player.current() != null ? player.current().thumb : "")
                .put("paused", player.isPaused())
                .put("pos", player.position())
                .put("dur", player.duration())
                .put("qIndex", player.index())
                .put("bgm", bgm.playing())
                .put("otherMusic", otherAppPlaying())
                .put("shuffle", player.shuffle)
                .put("speed", player.speed())
                .put("engine", player.engineName())
                .put("repeat", player.repeat)
                .put("ledScan", ledScanning ? ledScanCode : "")
                .put("queue", player.remaining())
                .put("musicServer", !cfg.s("musicServer").trim().isEmpty())
                .put("busy", isBusy())
                .put("wakeStatus", wakeStatusText())
                .put("led", led.available)
                .put("front", MainActivity.visible)
                .put("latency", latency).put("keySvc", KeyService.running).put("btnRaw", btnReader.running)
                .put("host", mdns != null ? mdns.host() : "")
                .put("micRate", mic.lastRate)
                .put("micLevel", mic.lastLevel)
                .put("wakeMode", cfg.b("wakeMode"))
                .put("mode", cfg.s("mode"))
                .put("xzStatus", xiaozhi.status)
                .put("xzCode", xiaozhi.activationCode)
                .put("deviceId", xiaozhi.deviceId())
                .put("oaModel", oa.currentModel())
                .put("fav", favs.has(player.current()))
                .put("favCount", favs.size())
                .put("timers", timers.json(System.currentTimeMillis(), tz()))
                .put("ringing", ringing)
                .put("errors", L.errorCount())
                .put("dlna", dlna != null && dlna.running())
                .put("bt", bt.status + (bt.connected.isEmpty() ? "" : " · đang kết nối " + bt.connected)
                        + (Boolean.FALSE.equals(bt.sink) ? " · có thể loa không nhận nhạc Bluetooth" : ""))
                .put("mqtt", ha.mqttStatus)
                .put("health", health)
                .put("lastQ", lastQ)
                .put("lastA", lastA).put("turn", turn).put("dlnaInfo", dlna == null ? "Đang tắt" : dlna.info())
                .put("tls", Tls.tlsInfo)
                .put("version", updater.currentName());
    }
}
