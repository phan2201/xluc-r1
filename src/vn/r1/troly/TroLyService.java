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
    OaSpeed oaSpeed;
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
    Activation key;
    volatile Streak streak;
    volatile Dlna dlna;
    volatile YtCast yt;
    volatile AirPlay air;
    HomeAssistant ha;
    BtSpeaker bt;
    final Eq eq = new Eq();
    Wifi wifi;
    Hotspot hotspot;
    Devices devices;
    Playlists playlists;
    volatile String health = "";
    private volatile long mainBeat = Net.up();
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
    volatile boolean running = true;
    private volatile boolean listenRequested = false;
    volatile boolean micPaused = false;
    volatile String state = "sẵn sàng";
    volatile String lastQ = "", lastA = "";
    volatile int turn = 0;                                  // số thứ tự câu hỏi: trang điều khiển biết câu trả lời thuộc câu nào

    /** Có câu hỏi mới. */
    synchronized void newQuestion(String q) { turn++; lastQ = q; lastA = ""; }

    /** Chữ trả lời hiện trên trang; bỏ qua nếu người dùng đã hỏi câu khác. */
    synchronized void showAnswer(int t, String a) { if (t == turn) lastA = a; }

    /** Trạng thái hiện trên trang: MỌI đường trả trạng thái phải dùng hàm này (2.16 để hai đường khác nhau làm biểu tượng nhảy màu). */
    private String stateNow() { return xiaozhi.isActive() ? xiaozhi.status : replying() && "sẵn sàng".equals(state) ? prep : state; }

    /** Việc đang làm trước khi loa nói câu trả lời ("đang tìm bài"). */
    private volatile String prep = "đang suy nghĩ";
    /** Đã nhận lệnh, còn phải nói câu trả lời (đang tìm bài, xem thời tiết… hoặc đang nói): chưa phải lúc chờ lệnh mới. */
    private boolean replying() { return pendingSay.get() > 0 && !ringing; }
    private long heldSince = 0;
    static final long HOLD_MAX = 90000;                       // việc nào kẹt quá lâu thì vẫn mở mic lại
    /** Loa đang phản hồi: tắt hẳn mic để lời nói lúc này không thành lệnh mới. Bấm nút thì vẫn nghe ngay. */
    boolean micHeld() {
        if (!speakingLocal() || ringing || listenRequested) { heldSince = 0; return false; }
        long now = Net.up();
        if (heldSince == 0) heldSince = now;
        return now - heldSince < HOLD_MAX;
    }
    private void expectSay() {
        pendingSay.incrementAndGet();
        if ("sẵn sàng".equals(state) && !xiaozhi.isActive() && !listenRequested) mic.abort = true;      // đang mở mic chờ gọi tên: đóng lại
    }

    /** Khung chat (trang điều khiển hỏi dày khi loa đang trò chuyện nên phải nhẹ). */
    JSONObject chat() throws Exception {
        synchronized (this) {
            return new JSONObject().put("ok", true).put("turn", turn).put("lastQ", lastQ).put("lastA", lastA)
                    .put("state", stateNow()).put("busy", isBusy()).put("xzStatus", xiaozhi.status)
                    .put("lv", lights == null ? 0 : lights.level());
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
        expectSay();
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
        key = new Activation(this); wasOn = key.on(); streak = new Streak(this); inbox = makeInbox();
        cfg = new Cfg(this);
        cfg.act = key;
        L.persist(new java.io.File(getFilesDir(), "errors.txt"));
        timers = new Timers(new java.io.File(getFilesDir(), "timers.json"));
        notes = new Notes(new java.io.File(getFilesDir(), "notes.json"));
        notes.auto = new Notes.Auto() { @Override public Notes.Note get() { return key == null ? null : key.note(tz()); } };
        favs = new Favorites(new java.io.File(getFilesDir(), "favorites.json"));
        weather = new Weather(cfg);
        updater = new Updater(this, cfg);
        updater.helper = new OtherApps.Shell() { @Override public String run(String c, int ms) throws Exception { return btnReader.exec(c, ms); } };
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
        oaSpeed = new OaSpeed(cfg, oa);
        speaker = new Speaker(this, cfg);
        speaker.sounds = new Sounds(new java.io.File(getFilesDir(), "sounds"), new Sounds.Codec() { @Override public byte[] clip(java.io.File f) throws Exception { return speaker.clipWav(f); } });
        music = new Music(cfg);
        player = new Player(music);
        Tapes.init(new java.io.File(getFilesDir(), "thu"), new Tapes.Env() { @Override public okhttp3.OkHttpClient http() { return updater.http(); } });
        sleep = new SleepMode(cfg, new SleepMode.Env() {
            @Override public boolean busy() { return isBusy() || ringing; }
            @Override public int volume() { return getVolume(); }
            @Override public void setVolume(int pct) { TroLyService.this.setVolume(pct); }
            @Override public boolean music() { return player.isPlaying(); }
            @Override public void fadeMusic(float g) { player.fade(g); }
            @Override public void ended() { player.stop(); bgm.stop(); }
        });
        asr = makeAsr();
        speaker.vivut = new Vivut(new java.io.File(getFilesDir(), "vivut"), cfg, new Vivut.Env() {
            @Override public okhttp3.OkHttpClient http() { return updater.http(); }
            @Override public String busy() { return isBusy() || ringing || updater.working || learning ? "Loa đang bận, đợi một chút rồi thử lại" : player.isPlaying() || sleep.on() ? "Tắt nhạc rồi hãy đo, để số đo cho đúng" : null; }
            @Override public long[] mem() { return Device.memNow(); }
            @Override public void play(final byte[] wav) {
                expectSay();
                brain.submit(new Runnable() { @Override public void run() {
                    try { waitTurn(); state = "đang nói"; speaker.playWav(wav); } finally { state = "sẵn sàng"; pendingSay.decrementAndGet(); }
                } });
            }
        });
        speaker.vivut.prepareAsync();
        bgm = new Bgm(new java.io.File(getFilesDir(), "bgm"), new Bgm.Env() {
            @Override public boolean busy() { return isBusy() || ringing; }
            @Override public boolean musicOn() { return !player.title().isEmpty() && !player.isPaused(); }
            @Override public okhttp3.OkHttpClient http() { return updater.http(); }
        });
        am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        player.act = key;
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
        hotspot = new Hotspot(this);
        devices = new Devices(new java.io.File(getFilesDir(), "devices.json"));
        devices.act = key;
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
        new Thread(new Runnable() { @Override public void run() { frontLoop(); } }, "front").start();
        lights = new Lights(this);
        new Thread(new Runnable() { @Override public void run() { lights.loop(); } }, "lights").start();
        new Thread(new Runnable() { @Override public void run() { otaLoop(); } }, "ota").start();
        new Thread(new Runnable() { @Override public void run() { timerLoop(); } }, "timers").start();
        new Thread(new Runnable() { @Override public void run() { watchdog(); } }, "watchdog").start();
        new Thread(new Runnable() { @Override public void run() { enableKeyService(); } }, "key-service").start();
        if (!"off".equals(System.getProperty("r1.keysvc")))
            new Thread(new Runnable() { @Override public void run() { stockSafetyLoop(); } }, "stock-safety").start();
        if (!"off".equals(System.getProperty("r1.keysvc")))
            new Thread(new Runnable() { @Override public void run() { btnReader.loop(); } }, "button-reader").start();
        applyServices();
        if (!"off".equals(System.getProperty("r1.ap")))
            new Thread(new Runnable() { @Override public void run() { hotspot.loop(); } }, "hotspot-loop").start();
        if (cfg.b("resumeOnBoot") && resumeState != null && resumeState.playing) {
            final Resume.State rs = resumeState;
            new Thread(new Runnable() { @Override public void run() {
                // vừa cắm điện thì đồng hồ còn ở 20/01, có mạng mới đúng: đợi rồi mới biết đã tắt bao lâu
                try { for (int i = 0; i < 300 && running && Resume.clockBehind(rs, System.currentTimeMillis()); i++) Thread.sleep(1000); } catch (InterruptedException e) { return; }
                if (running && !player.isPlaying() && Resume.shouldResume(rs, System.currentTimeMillis())) resumePlay(rs);
            } }, "resume").start();
        }
        try {
            mcLock = ((WifiManager) getSystemService(WIFI_SERVICE)).createMulticastLock("xluc-mdns");
            mcLock.setReferenceCounted(false);
            mcLock.acquire();
        } catch (Exception e) { L.i("Không bật được multicast: " + e.getMessage()); }
        mdns = new Mdns(cfg.s("hostName"));
        if (air != null) air.advertise();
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
                        while (running && (isBusy() || player.isPlaying() || sleep.on() || sleep.mode() || alarmSoon())) Thread.sleep(30000);
                        if (otaTriedCode != i.versionCode) { otaTriedCode = i.versionCode; otaTries = 0; }
                        otaTries++;
                        int hour = java.util.Calendar.getInstance(tz()).get(java.util.Calendar.HOUR_OF_DAY);
                        if (hour >= 7 && hour < 22) sayAsync("Đang cập nhật phần mềm lên bản " + i.versionName + ". Loa sẽ khởi động lại.");   // đêm thì làm lặng lẽ
                        Thread.sleep(7000);
                        updater.installLatest();
                    }
                } else if (!cfg.b("autoUpdate") && !updater.url().isEmpty()) {          // tắt tự cập nhật: vẫn báo cho biết có bản mới
                    Updater.Info i = updater.check();
                    int hour = java.util.Calendar.getInstance(tz()).get(java.util.Calendar.HOUR_OF_DAY);
                    if (updater.hasNewer() && hour >= 8 && hour < 21 && !isBusy() && !sleep.on() && !player.isPlaying() && updater.tellOnce(i.versionCode))
                        sayAsync("Loa có bản mới " + i.versionName.replace(".", " chấm ") + ". Bạn mở trang của loa để xem có gì mới và cập nhật nhé.");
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
        if (air != null) air.stop();
        if (mdns != null) mdns.stop();
        if (yt != null) yt.stop();
        if (dlna != null) dlna.stop();
        ha.stop();
        bt.stop();
        if (mcLock != null && mcLock.isHeld()) mcLock.release();
        player.stop();
        bgm.stop();
        sleep.stop(0);
        asr.stop();
        speaker.vivut.stop();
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
        speaker.vivut.prepareAsync();                        // vừa chọn giọng trên loa: mở sẵn; bỏ chọn: tắt đi
        btnReader.applyGrab();
        applyServices();
        applyPlayMode();
        lights.applyMode();
        led.forget();
    }

    final OtherApps.Shell shell = new OtherApps.Shell() {
        @Override public String run(String cmd, int ms) throws Exception {
            Exception first = null;
            if (btnReader.canExec()) try { return btnReader.exec(cmd, ms); } catch (Exception e) { first = e; }      // tiến trình phụ: không đụng tới ADB
            try { return Root.shell(cmd, ms); }
            catch (Exception e) { if (first != null) L.i("Tiến trình phụ: " + first.getMessage()); throw e; }
        }
    };
    final OtherApps others = new OtherApps(shell, new OtherApps.Lister() { @Override public java.util.Set<String> list(String opt) { return packages(opt); } });

    /** Như "pm list packages" nhưng hỏi thẳng Android: gói bị ẩn chỉ hiện khi có -u. */
    java.util.Set<String> packages(String opt) {
        java.util.Set<String> s = new java.util.TreeSet<>();
        boolean off = opt.contains("-d"), third = opt.contains("-3");
        for (android.content.pm.PackageInfo p : getPackageManager().getInstalledPackages(opt.contains("-u") ? android.content.pm.PackageManager.GET_UNINSTALLED_PACKAGES : 0)) {
            android.content.pm.ApplicationInfo a = p.applicationInfo;
            if (third && a != null && (a.flags & android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0) continue;
            if (off && (a == null || a.enabled)) continue;
            s.add(p.packageName);
        }
        return s;
    }
    final Device device = new Device();
    /** Đo thử nhận giọng nói ngay trên loa (chỉ khi người dùng bấm). */
    AsrTest asr;
    private AsrTest makeAsr() {
        return new AsrTest(new java.io.File(getFilesDir(), "asr"), new AsrTest.Env() {
            @Override public okhttp3.OkHttpClient http() { return updater.http(); }
            @Override public String busy() { return isBusy() || ringing || updater.working || learning ? "Loa đang bận, đợi một chút rồi thử lại" : player.isPlaying() || sleep.on() ? "Tắt nhạc rồi hãy đo, để số đo cho đúng" : null; }
            @Override public short[] record() throws Exception { return recordOnce(); }
            @Override public long[] mem() { return Device.memNow(); }
        });
    }

    /** Bíp rồi ghi một câu từ mic (tạm dừng vòng chờ gọi tên). */
    private short[] recordOnce() throws Exception {
        micPaused = true;
        mic.abort = true;
        try {
            Thread.sleep(500);
            speaker.beep(true);
            mic.abort = false;
            byte[] wav = mic.recordUtterance(7000, 1200, 8000);
            speaker.beep(false);
            return wav == null ? null : wavTo16k(wav);
        } finally {
            micPaused = false;
            synchronized (lock) { lock.notifyAll(); }
        }
    }
    SleepMode sleep;                                        // chế độ đi ngủ + âm thanh thư giãn
    Notes notes;                                            // lịch, ghi chú, nhắc việc theo ngày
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
            if (air != null) air.advertise();
            mdns.start();
        }
        synchronized (lock) { lock.notifyAll(); }
    }

    /** Loa đang nghe / nghĩ / nói (bấm nút lúc này = dừng). */
    public boolean isBusy() { return xiaozhi.isActive() || listenRequested || replying() || !"sẵn sàng".equals(state); }

    /** Nút mic trên trang web: đang bận thì dừng, rảnh thì nghe. */
    public void toggleListen() { if (isBusy()) stopAll(); else requestListen(); }

    /** Nút trên đầu loa (KEYCODE_PHICOMM_OK): bận thì dừng; đang phát nhạc thì tắt nhạc; rảnh thì nghe. */
    private final Object btnLock = new Object();
    private int presses = 0;
    private long lastPress = 0;
    final ButtonReader btnReader = new ButtonReader(this);
    Lights lights;
    private final java.util.Map<String, Integer> bySource = new java.util.HashMap<>();
    private static final long PRESS_GAP = 450;       // bấm cách nhau dưới 0,45 giây: tính là một chuỗi bấm nhanh

    boolean isRunning() { return running; }

    /** Bấm nút (giả lập từ trang web). */
    public void hardwareButton() { buttonDown("web"); }

    /**
     * Một lần nhấn nút từ một đường (nhân Linux, trợ năng, màn hình app). Cùng một lần nhấn có thể tới từ nhiều đường:
     * mỗi đường đếm riêng, chỉ xử lý khi có đường đếm được nhiều lần nhấn hơn số đã xử lý.
     * Nhấn 1 lần: nói chuyện / dừng · 2 lần: bật tắt từ đánh thức · 3 lần: Bluetooth. Chờ hết nhịp nhấn (0,45 giây) rồi mới làm đúng MỘT việc:
     * bản 2.16 làm việc của lần nhấn đầu ngay nên nhấn đúp vừa mở trò chuyện vừa đổi từ đánh thức. Vành đèn chớp ngay để biết nút đã ăn.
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
        if (lights != null) lights.press();
        if (ringAlarm() && "snooze".equals(cfg.s("alarmBtn"))) { L.i("Nút trên loa: báo lại sau"); snoozeNow(Math.max(1, cfg.i("alarmSnooze"))); return; }
        if (ringing) { L.i("Nút trên loa: tắt chuông"); ringOffAt = now; ringing = false; speaker.stop(); return; }
        if (now - ringOffAt < 1500) return;                              // nhấn dồn lúc tắt chuông: đừng mở trò chuyện
        if (now - snoozedAt < 2500) {                                    // vừa báo lại mà nhấn thêm lần nữa: tắt hẳn
            synchronized (ringLock) {
                snoozeAsk = 0;
                snoozedAt = 0;
                if (snoozed != null) timers.cancelId(snoozed.id);
                snoozed = null;
            }
            ringOffAt = now;
            L.i("Nút trên loa: tắt hẳn báo thức");
            sayAsync("Đã tắt báo thức.");
            return;
        }
        if (count > 4) return;
        new Thread(new Runnable() { @Override public void run() {
            if (!lastPress(now)) return;                                // còn nhấn tiếp: lần nhấn sau lo
            if (count == 4) { L.i("Nút trên loa: bật / tắt phát WiFi"); hotspot.toggle(); }
            else if (count == 3) toggleBluetooth();
            else if (count == 2) toggleWake(); else buttonAction();
        } }, "button").start();
    }

    /** Chờ hết khoảng nhấn nhanh; true nếu không có lần nhấn nào nữa. */
    private boolean lastPress(long at) {
        try { Thread.sleep(PRESS_GAP); } catch (InterruptedException e) { return false; }
        synchronized (btnLock) { return lastPress == at; }
    }

    /** Nhấn nút 2 lần: bật / tắt nghe từ đánh thức. Đang trò chuyện thì dừng trước rồi mới báo. */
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
        if (Net.up() - bt.idleSince < min * 60000L) return;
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
            playHush = playSeq;
            speaker.stop();
            if (xiaozhi.isOpen()) return true;                   // phiên còn mở: loa thôi đọc là tự nghe tiếp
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

    /** Máy khác bắt đầu phát ra loa (AirPlay): nhường loa cho nó. */
    void castBegin() {
        player.yieldTo();
        bgm.stop();
        if (sleep.on()) { sleep.hush(1.5); Commands.ambientOn = false; }
    }

    /** Dừng nghe, dừng nói, kết thúc phiên Xiaozhi. */
    public void stopAll() {
        ringing = false;
        listenRequested = false;
        cancelReply = true;
        playHush = playCut = playSeq;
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

    /** Câu vừa rồi do AI (chế độ AI miễn phí / Claude) trả lời trọn vẹn: nghe tiếp câu sau, không cần gọi lại. */
    private volatile boolean aiTold;
    static final int FOLLOW_WAIT = 6000;                       // chờ câu tiếp tối đa bao lâu

    private boolean followUp() {
        return aiTold && cfg.b("xzFollow") && !isXiaozhiMode() && !cancelReply && !ringing && !micPaused && !player.isPlaying() && !sleep.on();
    }

    private void micLoop() {
        boolean follow = false;
        while (running) {
            try {
                mic.abort = false;             // requestListen() đặt lại true nếu người dùng bấm Nghe ngay sau đây
                if (micPaused || (!listenRequested && !follow && !cfg.b("wakeMode"))) {
                    follow = false;
                    synchronized (lock) { lock.wait(1000); }
                    continue;
                }
                if (micHeld()) {
                    wakeStatus = "tạm tắt mic, loa đang trả lời";
                    synchronized (lock) { lock.wait(100); }
                    continue;
                }
                boolean next = follow && !listenRequested;
                follow = false;
                boolean manual = listenRequested || next;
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
                    Net.warm(stt.host(), "openai".equals(cfg.s("mode")) ? oa.base() : Claude.URL, speaker.host());
                    if (next) speaker.beep(true); else speaker.wakeSound();
                }
                int hush = Vad.recordSilence(cfg.s("speed"));
                byte[] wav = mic.recordUtterance(next ? FOLLOW_WAIT : manual ? 7000 : 15000, hush, manual ? Vad.RECORD_MAX : 12000);
                if (wav == null) {
                    if (manual && !listenRequested) {
                        L.i(next ? "Không nói gì thêm: về chờ gọi" : "Không nghe thấy tiếng nói");
                        speaker.beep(false);
                        state = "sẵn sàng";
                        player.duck(false);
                    }
                    continue;
                }
                if (!manual && ramble(wav, 12000)) continue;
                if (manual) speaker.beep(false);
                state = "đang nhận dạng";
                String text;
                long sttAt = Net.up();
                try { text = stt.transcribe(wav); heard = new long[]{hush, Net.up() - sttAt}; }
                catch (Exception e) {
                    boolean q = e instanceof Stt.Quota;
                    if (q) L.i("Không nhận dạng được: " + e.getMessage()); else L.e("Nhận dạng giọng nói", e);
                    if (manual) runAndWait(q ? "Dịch vụ nhận dạng giọng nói hết lượt miễn phí rồi, " + Stt.Quota.left(((Stt.Quota) e).ms) + " nữa mới nghe tiếp được." : "Lỗi nhận dạng giọng nói. Hãy kiểm tra khóa API trong cài đặt.", true);
                    state = "sẵn sàng";
                    continue;
                }
                L.i("Nghe được: " + text);
                if (Stt.madeUp(text)) { L.i("Chỉ là tiếng ồn, bỏ qua"); text = ""; }
                aiTold = false;
                if (manual) {
                    if (text.isEmpty()) { state = "sẵn sàng"; player.duck(false); continue; }
                    runAndWait(text, false);
                    follow = followUp();
                } else {
                    String rest = afterWakeWord(text);
                    if (rest == null) { state = "sẵn sàng"; continue; }
                    L.i("Đã gọi từ đánh thức");
                    if (rest.length() < 2) listenRequested = true;   // chỉ gọi tên: bíp và nghe câu tiếp theo
                    else { runAndWait(rest, false); follow = followUp(); }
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
            wakeLive = new WakeVosk(vosk.model(), Arrays.asList(words.split(",")), WakeVosk.effective(conf));
            wakeKey = words;
        }
        wake.setMinConf(WakeVosk.effective(conf));
        wakeLive.setMinConf(WakeVosk.effective(conf));
        wake.voice = voice();
        wake.voiceConf = conf;
        long preAt = 0;                                   // lúc nối trước máy chủ vì nghe giống từ đánh thức
        wake.reset();
        AudioRecord ar = mic.openAt(16000);
        if (ar == null) { wakeStatus = "không mở được mic"; Thread.sleep(3000); return false; }
        short[] buf = new short[1600];                    // 100 ms
        Agc agc = new Agc(wakeGain());
        Denoise dn = null;
        wakeStatus = "đang chờ “" + words.split(",")[0].trim() + "”";
        try {
            ar.startRecording();
            while (running && cfg.b("wakeMode") && useVosk()
                    && !listenRequested && !micPaused && !mic.abort) {
                int n = ar.read(buf, 0, buf.length);
                if (n <= 0) { L.i("Mic trả về " + n); break; }
                if (micHeld()) return false;              // loa đang trả lời: đóng mic, nói xong mới nghe lại từ đầu
                if (state.contains("nói")) continue;      // loa đang nói: không nghe chính mình
                mic.lastLevel = Mic.rms(buf, n);
                if (sleep.on()) { if (dn == null) dn = new Denoise(); dn.process(buf, n); } else dn = null;   // loa đang phát mưa, gió: lọc khỏi mic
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

    // ------------------------------------------------------------------ dạy loa nhận giọng người dùng

    private volatile VoicePrint voicePrint;
    volatile JSONObject learnNow = new JSONObject();
    private volatile boolean learning = false;

    private java.io.File voiceFile() { return new java.io.File(getFilesDir(), "voice.json"); }
    VoicePrint voice() { VoicePrint v = voicePrint; if (v == null) voicePrint = v = VoicePrint.load(voiceFile()); return v; }

    void forgetVoice() { voiceFile().delete(); voicePrint = new VoicePrint(); mic.abort = true; learnNow = new JSONObject(); L.i("Đã quên mẫu giọng gọi"); }

    private void learnSay(int got, String msg, boolean done, boolean ok) {
        try { learnNow = new JSONObject().put("got", got).put("total", LEARN).put("msg", msg).put("done", done).put("good", ok); } catch (Exception ignored) { }
    }

    static final int LEARN = 5;

    /** Người dùng nói từ gọi 5 lần sau tiếng bíp; lưu thành mẫu để so mỗi khi nghe câu ngắn. */
    void learnVoice() throws Exception {
        if (!useVosk() || !vosk.ready()) throw new Exception("Bật “Gọi loa không cần bấm nút”, đợi loa tải xong mô hình rồi dạy");
        if (isBusy() || ringing) throw new Exception("Loa đang bận, đợi một chút rồi thử lại");
        synchronized (this) { if (learning) return; learning = true; }
        final String word = cfg.s("wakeWords").split(",")[0].trim();
        learnSay(0, "Chuẩn bị…", false, false);
        new Thread(new Runnable() { @Override public void run() {
            WakeVosk w = null;
            AudioRecord ar = null;
            micPaused = true;
            mic.abort = true;
            player.duck(true);
            try {
                Thread.sleep(500);
                w = new WakeVosk(vosk.model(), Arrays.asList(cfg.s("wakeWords").split(",")), WakeVosk.effective(wakeConf()));
                java.util.List<float[][]> got = new java.util.ArrayList<>();
                Agc agc = new Agc(wakeGain());
                short[] buf = new short[1600];
                speaker.say("Sau mỗi tiếng bíp, bạn nói: " + word + ".");
                for (int k = 0; k < 9 && got.size() < LEARN && running; k++) {
                    learnSay(got.size(), "Nói “" + word + "” (" + (got.size() + 1) + "/" + LEARN + ")", false, false);
                    speaker.beep(true);
                    ar = mic.openAt(16000);
                    if (ar == null) throw new Exception("không mở được mic");
                    ar.startRecording();
                    short[] seg = null;
                    for (int i = 0; i < 45 && seg == null; i++) {                 // tối đa 4,5 giây
                        int n = ar.read(buf, 0, buf.length);
                        if (n <= 0) break;
                        agc.process(buf, n);
                        seg = w.feedSample(buf, n);
                    }
                    ar.stop();
                    ar.release();
                    ar = null;
                    float[][] f = seg == null ? null : VoicePrint.features(seg);
                    if (f != null) got.add(f); else learnSay(got.size(), "Chưa nghe rõ, nói lại nhé", false, false);
                    Thread.sleep(f == null ? 900 : 250);
                }
                VoicePrint v = VoicePrint.clean(got);
                if (v == null) throw new Exception(got.size() < 3 ? "nghe được quá ít, lại gần loa rồi thử lại" : "các lần nói khác nhau quá, nói đều và rõ hơn nhé");
                v.save(voiceFile());
                voicePrint = v;
                L.i("Đã học giọng gọi: " + v.count() + " mẫu, độ lệch " + String.format(java.util.Locale.US, "%.2f", v.spread()));
                learnSay(LEARN, "Xong! Loa đã quen giọng bạn. Gọi thử “" + word + "” xem.", true, true);
                speaker.say("Mình nhớ giọng bạn rồi.");
            } catch (Throwable e) {
                L.i("Dạy giọng: " + e.getMessage());
                learnSay(0, "Chưa dạy được: " + e.getMessage(), true, false);
            } finally {
                if (ar != null) try { ar.release(); } catch (Exception ignored) { }
                if (w != null) w.close();
                player.duck(false);
                micPaused = false;
                learning = false;
                synchronized (lock) { lock.notifyAll(); }
            }
        } }, "learn-voice").start();
    }

    private boolean liveWake = false;
    private WakeVosk wakeLive;
    volatile long wakeAt = 0;                             // lúc nhận ra "loa ơi" / bấm nút, để đo tốc độ phản hồi
    volatile String latency = "";
    /** Câu vừa nghe bằng mic: {chờ im bao lâu mới chốt, nhận dạng mất bao lâu} (ms); null = câu gõ trên trang. */
    private volatile long[] heard;

    /** Chậm ở khâu nào: hiện trên trang và ghi nhật ký. */
    static String slow(long[] heard, long ai, long voice) {
        double s = (ai + voice) / 1000.0;
        String more = "";
        if (heard != null) {
            s += (heard[0] + heard[1]) / 1000.0;
            more = String.format(java.util.Locale.US, "chờ nói xong %.1f · nhận giọng nói %.1f · ", heard[0] / 1000.0, heard[1] / 1000.0);
        }
        return String.format(java.util.Locale.US, "%.1f giây từ lúc %s (%sAI nghĩ %.1f · tải giọng đọc %.1f)", s,
                heard != null ? "bạn ngừng nói" : "gửi câu hỏi", more, ai / 1000.0, voice / 1000.0);
    }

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
        if (useVosk()) return (stt.tired() && "groq".equals(cfg.s("wakeEngine")) ? "Dịch vụ nghe hết lượt, loa tự canh: " : "") + (vosk.ready() ? wakeStatus : vosk.status);
        if ("xiaozhi".equals(cfg.s("wakeEngine"))) return wakeStatus;
        return "dùng dịch vụ nhận dạng giọng nói";
    }

    private boolean useVosk() {
        String e = cfg.s("wakeEngine");
        return "vosk".equals(e) || ("xiaozhi".equals(e) && !isXiaozhiMode()) || ("groq".equals(e) && stt.tired());   // Xiaozhi chỉ dùng được ở chế độ Xiaozhi; Groq hết lượt thì loa tự canh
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

    /** Giữ màn hình app ở trên cùng để nhận nút bấm trên đầu loa. */
    private void frontLoop() {
        long lastFront = 0;
        while (running) {
            try {
                long now = System.currentTimeMillis();
                if (cfg.b("keepFront") && !MainActivity.visible && now - lastFront > 30000) {
                    lastFront = now;
                    try {
                        startActivity(new Intent(this, MainActivity.class)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
                    } catch (Exception e) { L.i("Không mở được màn hình app: " + e.getMessage()); }
                }
                Thread.sleep(1000);
            } catch (InterruptedException e) {
                return;
            } catch (Throwable e) {
                L.e("Giữ màn hình", e);
                try { Thread.sleep(1000); } catch (InterruptedException ie) { return; }
            }
        }
    }

    String ledState() {
        String s = stateNow().toLowerCase();
        if (s.contains("nói")) return "Speaking";
        if (s.contains("nghe") && !s.contains("nhận")) return "Listening";
        if (xiaozhi.isActive() || !s.equals("sẵn sàng")) return "Thinking";
        if (player.isPlaying()) return "Music";
        return "Idle";
    }

    /** Canh từ đánh thức qua Groq: tiếng kéo dài tới hết giờ ghi là tivi, người nói chuyện; gọi loa không dài vậy, đừng tốn lượt. */
    private static boolean ramble(byte[] wav, int maxMs) { return (wav.length - 44) / 32 >= maxMs - 200; }

    private boolean warnedNoStt = false;

    /** Một lượt ở chế độ Xiaozhi: bấm nút thì vào phiên ngay; chế độ từ đánh thức thì nghe tên trước. */
    private void xiaozhiTurn(boolean manual) throws Exception {
        if (manual) {
            xiaozhi.runSession(null);
            state = "sẵn sàng";
            return;
        }
        // Từ đánh thức ở chế độ Xiaozhi cần dịch vụ nhận dạng giọng nói (Groq) để nhận ra tên gọi
        if (!stt.any()) {
            if (!warnedNoStt) { L.i("Từ đánh thức kiểu này cần khóa của dịch vụ nhận dạng giọng nói. Tạm dùng nút Nghe."); warnedNoStt = true; }
            synchronized (lock) { lock.wait(5000); }
            return;
        }
        warnedNoStt = false;
        byte[] wav = mic.recordUtterance(15000, 900, 8000);
        if (wav == null || ramble(wav, 8000)) return;
        String text;
        try { text = stt.transcribe(wav); }
        catch (Stt.Quota e) {                                  // hết lượt trong ngày thì vòng sau loa tự canh; chỉ hết lượt theo phút thì đợi
            if (!stt.tired()) synchronized (lock) { lock.wait(Math.min(20000, e.ms)); }
            return;
        }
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
        expectSay();
        brain.submit(new Callable<String>() {
            @Override public String call() { try { return sayNow(text); } finally { pendingSay.decrementAndGet(); } }
        });
    }

    /** Việc trả lời chạy nền (thời tiết, tin tức, tìm trên mạng…): tính là "loa còn phải nói" tới khi xong. */
    Runnable tracked(final Runnable r) {
        expectSay();
        return new Runnable() { @Override public void run() { try { r.run(); } finally { pendingSay.decrementAndGet(); } } };
    }

    /** Loa đang / sắp tự nói câu trả lời. */
    boolean speakingLocal() { return pendingSay.get() > 0 || state.startsWith("đang nói"); }

    private String sayNow(String text) {
        waitTurn();
        state = "đang nói";
        player.duck(true);
        speaker.say(text);
        if (!xiaozhi.isActive()) player.duck(false);
        state = "sẵn sàng";
        return text;
    }

    /** Loa đang tự đọc bằng giọng của nó. */
    boolean sayingNow() { return state.startsWith("đang nói"); }

    /**
     * Mỗi lúc chỉ một giọng: phiên Xiaozhi còn mở thì giọng Google đợi trò chuyện xong (tối đa 20 giây), trợ lý đang nói thì đợi nói hết câu.
     * Câu loa tự trả lời trong phiên không phải đợi: lúc đó phiên với máy chủ đã đóng.
     */
    private void waitTurn() {
        long t0 = Net.up();
        try {
            while (running && !ringing && (xiaozhi.isOpen() && Net.up() - t0 < 20000 || xiaozhi.voiceOn() && Net.up() - t0 < 60000)) Thread.sleep(50);
        } catch (InterruptedException ignored) { }
    }

    /** Xử lý một câu: lệnh điều khiển cục bộ trước, còn lại hỏi Claude. */
    String handle(String text) {
        cancelReply = false;
        newQuestion(text);
        final int tn = turn;
        final long[] mine = heard;
        heard = null;
        opening = false;
        String answer = localCommand(text);
        if (answer != null && opening) {                             // đang mở nhạc: mở xong sẽ nói một câu, khỏi nói hai lần
            opening = false;
            showAnswer(tn, answer);
            state = "sẵn sàng";
            return answer;
        }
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
                // AI viết tới đâu loa đọc tới đó
                final long t0 = Net.up();
                final long[] first = {0};
                final Speaker.Talk tk = talk = speaker.new Talk(new Runnable() { @Override public void run() {
                    state = "đang nói";
                    long f = first[0] == 0 ? Net.up() : first[0];
                    latency = slow(mine, f - t0, Net.up() - f);
                    L.i("Phản hồi: bắt đầu đọc sau " + latency);
                } });
                ClaudeStream.Sink sink = new ClaudeStream.Sink() { @Override public void text(String d) {
                    if (first[0] == 0 && !d.trim().isEmpty()) first[0] = Net.up();
                    tk.text(d);
                } };
                captionOn(tn);
                answer = "openai".equals(cfg.s("mode")) ? oa.ask(text, sink) : claude.ask(text, sink);
                aiTold = !Commands.isGoodbye(text) && !Commands.assistantGoodbye(answer);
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
            return am.isMusicActive() && bgm.playing().isEmpty() && !sleep.on() && !player.isPlaying() && !player.isPaused() && "sẵn sàng".equals(state)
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

    /** Lệnh đèn bằng giọng nói. */
    String setLight(String what, int color) {
        JSONObject u = new JSONObject();
        String msg;
        try {
            if (what.startsWith("fx:")) {
                String id = what.substring(3);
                u.put("ledOn", "true").put("ledAmb", "true").put("ledShuffle", "0").put("ledFx", id).put("ledPal", "auto");
                msg = "Đèn " + LedArt.effect(id)[1].replaceAll("^[^\\p{L}\\p{N}]+", "").toLowerCase(java.util.Locale.ROOT) + " đây.";
            } else switch (what) {
                case "off": u.put("ledAmb", "false"); msg = "Đã tắt đèn."; break;
                case "on": u.put("ledOn", "true").put("ledAmb", "true"); msg = "Đã bật đèn."; break;
                case "solid": u.put("ledOn", "true").put("ledAmb", "true").put("ledShuffle", "0").put("ledFx", "solid").put("ledPal", "custom").put("ledColors", LedFx.hex(color));
                    msg = "Đã đổi đèn sang màu " + LedFx.colorName(color) + "."; break;
                case "next": {
                    int i = 0;
                    for (int k = 0; k < LedArt.EFFECTS.length; k++) if (LedArt.EFFECTS[k].startsWith(cfg.s("ledFx") + "|")) i = k;
                    return setLight("fx:" + LedArt.EFFECTS[(i + 1) % LedArt.EFFECTS.length].split("\\|")[0], 0);
                }
                case "bright": {                                             // color: 1..100 = đặt; 1000 = sáng hơn; -1000 = tối hơn
                    int b = color >= 1000 ? cfg.i("ledBright") + 25 : color <= -1000 ? cfg.i("ledBright") - 25 : color;
                    b = Math.max(5, Math.min(100, b));
                    u.put("ledBright", String.valueOf(b));
                    msg = "Độ sáng đèn " + b + " phần trăm."; break;
                }
                default: return null;
            }
            cfg.update(u);
        } catch (Exception e) { return null; }
        led.forget();
        if (!what.equals("off")) sleep.light = true;               // đang ngủ mà gọi bật đèn: cho đèn sáng
        return msg;
    }

    String localCommand(String text) { return localCommand(text, false); }

    /**
     * Lệnh điều khiển ngay trên loa. Trả về câu xác nhận, hoặc null nếu không phải lệnh.
     * async = gọi từ luồng nhận tin của Xiaozhi: việc cần mạng (thời tiết) chạy riêng rồi tự đọc, trả về "".
     */
    /** Chỉ cho bài thử: giả bộ xử lý chậm của loa (việc hiểu câu lệnh mất vài trăm mili giây). */
    static volatile int lag = 0;

    String localCommand(String text, boolean async) {
        if (lag > 0) try { Thread.sleep(lag); } catch (InterruptedException ignored) { }
        if (!async) { String h = tryHome(text); if (h != null) return h; }
        Commands.Cmd c = Commands.parse(text);
        if (c == null) return null;
        L.i("Lệnh trên loa: " + c);
        if (!key.on() && needsKey(c)) return "Phần này cần key. Bạn nhập key trên trang của loa nhé.";
        switch (c.type) {
            case STOP:
                if (ringing) { ringing = false; speaker.stop(); return ""; }
                boolean onlyMusic = player.isPlaying() && text.toLowerCase(java.util.Locale.ROOT).contains("nhạc");
                player.stop(); bgm.stop();
                if (sleep.on() && !onlyMusic) { sleep.hush(1.5); Commands.ambientOn = false; }      // đang ngủ: im tiếng, đèn vẫn tắt
                return stopTalk(text) ? "Mình tắt " + (Commands.norm(text).matches(".*(?:đài|radio).*") ? "đài" : "nhạc") + " rồi nhé." : "Đã dừng.";
            case AMBIENT: return sleepCommand(text, async);
            case CAL: return calendarCommand(text);
            case TIMER: return timerCommand(text);
            case SEARCH: {
                prep = "đang suy nghĩ";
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
                prep = "đang suy nghĩ";
                String q = c.query;
                final boolean rain = q.startsWith("rain:");
                final String place = q.substring(q.indexOf(':') + 1);
                final int day = c.value;
                if (day == 100) {                                     // lưu nơi xem thời tiết
                    if (!async) return weather.save(place);
                    new Thread(tracked(new Runnable() { @Override public void run() { sayAnswer(weather.save(place)); } }), "weather").start();
                    return "";
                }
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
                playAsync(u, c.value == 1 || u.startsWith("radio:") ? "radio" : "music", "");
                return c.value == 1 ? "Đang mở radio." : "Đang mở nhạc.";
            }
            case LIGHT: return setLight(c.query, c.value);
            case LYRIC: playAsync(c.query, "lyric", ""); return "Đang tìm bài có câu: " + c.query + ".";
            case MAIL: {
                final Inbox.Say s = Inbox.parse(text);
                if (s == null || !inbox.fits(s)) return null;
                if (!async) return inbox.voice(s);
                new Thread(tracked(new Runnable() { @Override public void run() { sayAnswer(inbox.voice(s)); } }), "mail").start();
                return "";
            }
            case PLAY: playAsync(c.query, "song", c.query); return "Đang tìm bài " + c.query + ".";
            case RADIO: playAsync("radio: " + c.query, "radio", ""); return "Đang mở đài " + c.query + ".";
            case NEXT: player.next(); return "Mình chuyển bài rồi nhé.";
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

    /** Lệnh nói nào cần key (nhạc thì Player tự đếm). */
    private boolean needsKey(Commands.Cmd c) {
        switch (c.type) {
            case AMBIENT: return !sleep.on();
            case FAV: case PLIST: return true;
            case INFO: return !c.query.matches("time|date|lunar|tet");
            case LIGHT: return c.query.startsWith("fx:") || c.query.equals("next");
            default: return false;
        }
    }

    private boolean wasOn;
    final Report report = new Report();
    /** Mỗi phút: tính thời gian dùng thử, hết hạn thì thu về phần cơ bản, nhắc nhẹ lúc loa rảnh ban ngày. */
    /** Đủ 15 ngày dùng liên tục: hiện mục ẩn, trang điều khiển báo một lần. */
    void streakTick(long now) throws Exception {
        if (!streak.tick(now, tz()) || cfg.b("uiLab")) return;
        cfg.update(new JSONObject().put("uiLab", "true"));
        streak.fresh(true);
        L.i("Dùng loa đủ " + Streak.DAYS + " ngày liên tục: đã mở thêm Kho âm thanh");
    }

    /** Xem người phát hành có khóa Premium loa này không. */
    void lockCheck(boolean now) {
        if (key.dormant()) return;                                    // loa chủ app cũng vậy: từ 2.32 khóa được từ web quản lý
        report.lockTick(key.code(), now, new Report.Locked() { @Override public void set(boolean on) { if (key.lock(on)) keyChanged(); } });
    }

    /** Premium vừa bật / tắt (hết hạn, nhập key, bị khóa, chạy thử bản Free): áp dụng ngay. */
    synchronized void keyChanged() {
        boolean on = key.on();
        if (on == wasOn) return;
        wasOn = on;
        if (!on) { L.i("Key: chuyển sang bản Free"); sleep.stop(3); bgm.stop(); }
        onConfigChanged();
    }

    String keyState() { return key.owner() ? "owner" : key.trial() ? "trial" : key.on() ? "on" : "off"; }

    Inbox inbox;
    private Inbox makeInbox() {
        return new Inbox(new java.io.File(getFilesDir(), "hop-thu.json"), new Inbox.Env() {
            @Override public String code() { return key.code(); }
            @Override public boolean owner() { return key.owner(); }
            @Override public boolean allowed() { return !key.dormant() && cfg.b("msgOn") && (key.owner() || cfg.b("keyReport")); }
            @Override public String key(String t) { String r = key.gift(t); keyChanged(); return r; }
            @Override public boolean tell(String t) {
                if (!cfg.b("msgSay")) return true;                      // chỉ hiện trên trang
                int h = java.util.Calendar.getInstance(tz()).get(java.util.Calendar.HOUR_OF_DAY);
                if (h < 7 || h >= 22 || isBusy() || ringing || sleep.on() || sleep.mode()) return false;
                sayAsync(t);
                return true;
            }
        });
    }

    /** Vừa tự lên bản mới: nói một câu lúc loa rảnh ban ngày. */
    private void newsTick() {
        if (!updater.newsUntold()) return;
        int h = java.util.Calendar.getInstance(tz()).get(java.util.Calendar.HOUR_OF_DAY);
        if (h < 8 || h >= 21 || isBusy() || ringing || player.isPlaying() || sleep.on() || sleep.mode()) return;
        updater.newsTold();
        sayAsync("Loa đã lên bản mới " + updater.currentName().replace(".", " chấm ") + ". Bạn mở trang của loa để xem có gì mới nhé.");
    }

    private void keyTick() {
        if (key.dormant()) return;
        key.ran(60000);
        report.tick(cfg.b("keyReport"), key.code(), updater.currentName(), keyState(), key.end());
        lockCheck(false);
        inbox.tick();
        keyChanged();
        String m = key.remind();
        int h = java.util.Calendar.getInstance(tz()).get(java.util.Calendar.HOUR_OF_DAY);
        if (m == null || h < 8 || h >= 21 || isBusy() || ringing || player.isPlaying() || sleep.on() || !Net.online()) return;
        key.reminded();
        sayAsync(m);
    }

    /** Thêm báo thức, nhắc việc có được không: phần cơ bản giữ đủ cái đã đặt, chỉ giới hạn cái mới. */
    void allowAlarm() {
        if (key.on()) return;
        int n = 0;
        for (Timers.Entry e : timers.all()) if (Timers.ALARM.equals(e.kind) || Timers.REMIND.equals(e.kind)) n++;
        if (n >= Activation.ALARMS) throw new Activation.NeedKey("Bản Free chỉ đặt được " + Activation.ALARMS + " báo thức. Xóa cái cũ, hoặc nhập key trên trang của loa.");
    }

    /** Lệnh thiết bị trong nhà: loa làm trực tiếp, không được thì gửi Home Assistant; null nếu không phải / không hiểu. */
    String tryHome(String text) {
        String direct = devices == null || !key.on() && ha.voiceEnabled() ? null : devices.voice(text);        // thiết bị loa tự điều khiển được: nhanh hơn, không cần Home Assistant
        if (direct != null) return direct;
        if (!ha.voiceEnabled() || !HomeAssistant.homeLike(text)) return null;
        Commands.Cmd own = Commands.parse(text);                // "bật tiếng quạt", "tắt báo thức": việc của loa, không phải thiết bị trong nhà
        if (own != null && (own.type == Commands.Type.AMBIENT || own.type == Commands.Type.CAL || own.type == Commands.Type.TIMER)) return null;
        String a = ha.process(text);
        if (a != null) L.i("Home Assistant: " + a);
        return a;
    }

    /** Tìm trên mạng rồi đọc vài kết quả đầu (chế độ Xiaozhi: máy chủ Xiaozhi không tự tìm được). */
    String searchAnswer(String q) {
        L.i("Tìm trên mạng: " + q);
        java.util.List<WebSearch.Hit> hits = oa.usable() ? WebSearch.searchAny(q, 5) : WebSearch.search(q, 5);
        if (hits.isEmpty()) return "Mình không tìm thấy gì trên mạng về " + q + ".";
        if (oa.usable()) {                                      // có khóa Groq / AI miễn phí: tóm tắt thành câu trả lời tự nhiên
            String more = WebSearch.deep(WebSearch.tidy(q), hits, 1200);
            try { return oa.answerFrom(q, WebSearch.asText(hits) + (more.isEmpty() ? "" : "\n\nTrích trong trang:\n" + more)); }
            catch (Exception e) { L.i("Tóm tắt kết quả tìm kiếm lỗi (" + e.getMessage() + "), đọc kết quả"); }
        }
        String more = WebSearch.deep(WebSearch.tidy(q), hits, 420);          // không có AI để tóm tắt: đọc đoạn đáng giá nhất trong trang đầu
        if (!more.isEmpty()) {
            String[] first = more.split("\n")[0].split("\\] ", 2);
            if (first.length == 2 && first[1].length() >= 60) return "Theo trang " + first[0].replaceFirst("^\\[", "").replaceAll("\\s*[|–-].*$", "") + ": " + first[1];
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

    private String airKey = "", dlnaKey = "", mqttKey = "", btKey = "";

    synchronized void applyServices() {
        eq.apply(cfg);
        String dk = cfg.b("dlnaOn") + "|" + cfg.b("dlnaYt") + "|" + cfg.s("dlnaName");
        if (!dk.equals(dlnaKey)) {
            dlnaKey = dk;
            if (dlna != null) dlna.stop();
            dlna = null;
            if (yt != null) yt.stop();
            yt = null;
            if (cfg.raw("dlnaYt").equals("false")) new java.io.File(getFilesDir(), "ytcast.json").delete();       // tắt = hủy mọi liên kết cũ, lần sau là màn hình mới
            if ((cfg.b("dlnaOn") || cfg.b("dlnaYt")) && !"off".equals(System.getProperty("r1.dlna"))) {
                Dlna d = new Dlna(dlnaTarget(), cfg.s("dlnaName"), new java.io.File(getFilesDir(), "dlna-uuid"));
                d.renderer = cfg.b("dlnaOn");
                if (cfg.b("dlnaYt")) d.yt = yt = new YtCast(ytTarget(), cfg.s("dlnaName"), new java.io.File(getFilesDir(), "ytcast.json"));
                dlna = d;
                d.start();
            }
        }
        String ak = cfg.b("dlnaAir") + "|" + cfg.s("dlnaName");
        if (!ak.equals(airKey)) {
            airKey = ak;
            if (air != null) air.stop();
            air = null;
            if (cfg.b("dlnaAir") && !"off".equals(System.getProperty("r1.airplay"))) { air = new AirPlay(this, cfg.s("dlnaName")); air.start(); }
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

    /** Trình phát của loa dưới tay app YouTube. */
    YtCast.Target ytTarget() {
        return new YtCast.Target() {
            private java.util.List<Music.Item> items(java.util.List<String> ids) {
                java.util.List<Music.Item> l = new java.util.ArrayList<>();
                for (String id : ids) { Music.Item it = new Music.Item("YouTube", "yt:" + id, null).meta("", Music.ytThumb(id), 0); it.phone = true; l.add(it); }
                return l;
            }
            private Music.Item mine() { if (player.casting()) return null; Music.Item c = player.current(); return c != null && c.phone ? c : null; }
            @Override public void play(java.util.List<String> ids, int index, long startMs) { java.util.List<Music.Item> l = items(ids); l.get(index).startMs = startMs; bgm.stop(); player.playList(l, index); }
            @Override public void update(java.util.List<String> ids, int index) { if (mine() != null) player.requeue(items(ids), index); }
            @Override public void resume() { if (mine() != null && player.isPaused()) player.togglePause(); }
            @Override public void pause() { if (mine() != null && player.isPlaying()) player.togglePause(); }
            @Override public void stop() { if (mine() != null) player.stop(); }
            @Override public void seek(long ms) { Music.Item c = mine(); if (c == null) return; if (player.isPlaying() || player.isPaused()) player.seek(ms); else c.startMs = ms; }
            @Override public void next() { if (mine() != null) player.next(); }
            @Override public void prev() { if (mine() != null) player.jumpTo(Math.max(0, player.index() - 1)); }
            @Override public int volume() { return getVolume(); }
            @Override public void setVolume(int pct) { TroLyService.this.setVolume(pct); }
            @Override public YtCast.State state() {
                YtCast.State s = new YtCast.State();
                Music.Item c = mine();
                if (c == null) return s;
                s.video = c.q.substring(3); s.index = player.index(); s.pos = player.position(); s.dur = player.duration();
                s.status = player.isPlaying() ? YtCast.PLAYING : player.isPaused() ? YtCast.PAUSED : YtCast.LOADING;
                s.prev = s.index > 0; s.next = player.remaining() > 0;
                return s;
            }
        };
    }

    HomeAssistant.Speaker haSpeaker() {
        return new HomeAssistant.Speaker() {
            @Override public JSONObject state() throws Exception {
                Music.Item c = player.current();
                return new JSONObject().put("state", player.isPlaying() ? "đang phát" : player.isPaused() ? "tạm dừng" : state)
                        .put("volume", getVolume()).put("title", player.title()).put("artist", c == null ? "" : c.artist)
                        .put("playing", player.isPlaying()).put("light", cfg.b("ledOn") && cfg.b("ledAmb") ? "ON" : "OFF");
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
        if (!cfg.b("resumeOnBoot") || player.casting()) return;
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
                    String out = shell.run(cmd[0], 15000);
                    if (cmd[1] != null) { Thread.sleep(1500); out += shell.run(cmd[1], 15000); }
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
        long lastPos = -1, startedAt = Net.up();
        boolean checked = !justUpdated;
        while (running) {
            try {
                Thread.sleep(step);
                long now = Net.up();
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
                main.post(new Runnable() { @Override public void run() { mainBeat = Net.up(); } });
                if (pingSelf()) webFails = 0;
                else if (++webFails >= 3) { restartApp("trang điều khiển không trả lời"); return; }
                if (player.isPlaying() && !player.casting()) {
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
        java.util.regex.Matcher sn = Commands.SNOOZE.matcher(Timers.prep(text));
        if (sn.matches()) {
            int m = sn.group(1) != null ? Math.max(1, Integer.parseInt(sn.group(1))) : Math.max(1, cfg.i("alarmSnooze"));
            if (snoozeNow(m)) return "Được, " + m + " phút nữa mình gọi lại.";
            if (lastAlarm != null && now - lastAlarmAt < 10 * 60000L) {                 // vừa tắt xong mà muốn ngủ thêm
                try { timers.snooze(lastAlarm, m, now); return "Được, " + m + " phút nữa mình gọi lại."; } catch (Exception e) { return e.getMessage() + "."; }
            }
            return "Không có báo thức nào đang kêu.";
        }
        Timers.Spec sp = Timers.parse(text, now, tz());
        if (sp == null) return null;
        switch (sp.op) {
            case "cancel": {
                boolean wasRinging = ringing && (Timers.ALARM.equals(sp.kind) || Timers.TIMER.equals(sp.kind) || Timers.REMIND.equals(sp.kind));
                if (wasRinging) { ringing = false; speaker.stop(); return "Đã tắt chuông."; }        // chỉ tắt lần đang kêu, không xóa các báo thức khác
                if ("ring".equals(sp.label)) return "Không có chuông nào đang kêu.";
                if (Timers.ALARM.equals(sp.kind) && "off".equals(sp.label)) {
                    int k = timers.alarmsOn(false, now, tz());
                    return k == 0 ? "Không có báo thức nào đang bật." : "Đã tắt " + (k > 1 ? k + " " : "") + "báo thức. Muốn bật lại thì nói: bật lại báo thức.";
                }
                int n = timers.cancel(sp.kind);
                String what = Timers.ALARM.equals(sp.kind) ? "báo thức" : Timers.REMIND.equals(sp.kind) ? "lời nhắc"
                        : Timers.SLEEP.equals(sp.kind) ? "hẹn giờ tắt nhạc" : "hẹn giờ";
                return n == 0 ? "Không có " + what + " nào." : "Đã hủy " + (n > 1 ? n + " " : "") + what + ".";
            }
            case "list": return timers.describe(now, tz());
            case "on": {
                int k = timers.alarmsOn(true, now, tz());
                return k == 0 ? "Không có báo thức nào đang tắt." : "Đã bật lại. " + timers.describe(now, tz());
            }
            case "skip": {
                Timers.Entry e = timers.nextAlarm();
                if (e == null) return "Không có báo thức nào.";
                String when = Timers.speakTime(e.at, now, tz());
                try { if (e.days != 0) timers.skip(e.id, tz()); else timers.toggle(e.id, false, now, tz()); } catch (Exception x) { return x.getMessage() + "."; }
                return "Đã bỏ qua báo thức " + when + ".";
            }
            default:
                if (Timers.ALARM.equals(sp.kind) || Timers.REMIND.equals(sp.kind)) try { allowAlarm(); } catch (Activation.NeedKey e) { return e.getMessage(); }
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
                if (tick % 5 == 0) {
                    StringBuilder say = new StringBuilder();
                    for (Notes.Hit h : notes.due(System.currentTimeMillis(), cfg.i("noteTime"), tz())) {
                        L.i("Nhắc lịch: " + h.note.title);
                        String m = Notes.speak(h, System.currentTimeMillis(), tz());
                        say.append(say.length() == 0 ? m : " " + m.replaceFirst("^Nhắc lịch: ", ""));
                    }
                    if (say.length() > 0) ring2(say.toString(), true);
                }
                Commands.ambientOn = sleep.on();
                sleep.second();
                if (tick % 2 == 0 && dlna != null) dlna.tick();
                if (tick % 10 == 0) { saveResume(); markListening(); }
                if (tick % 30 == 1 && !ringing) nightCheck();
                if (tick % 60 == 9) sleep.tick();
                if (tick % 10 == 7) btnReader.applyGrab();
                if (tick % 60 == 50) newsTick();
                if (tick % 60 == 30) { streakTick(System.currentTimeMillis()); keyTick(); }
                if (tick == 600) updater.markHealthy();
                if (tick % 30 == 5) btAutoOff();             // chạy ổn 10 phút sau khi cập nhật
            } catch (InterruptedException e) { return;
            } catch (Throwable e) { L.e("Hẹn giờ", e); }
        }
    }

    private void fire(final Timers.Entry e) {
        L.i("Tới giờ: " + e.kind + (e.label.isEmpty() ? "" : " — " + e.label));
        if (Timers.SLEEP.equals(e.kind)) { player.stop(); bgm.stop(); sleep.stop(20); L.i("Hẹn giờ tắt nhạc: đã tắt"); return; }
        if (Timers.ALARM.equals(e.kind)) { ringAlarm(e); return; }
        final String msg = Timers.ring(e, System.currentTimeMillis(), tz());
        ring2(msg, Timers.REMIND.equals(e.kind));
    }

    /** Chuông + lời nhắc, hai lần (hết giờ, nhắc việc, nhắc lịch). Đang có báo thức kêu thì đợi xong mới nhắc. */
    private void ring2(final String msg, final boolean remind) {
        if (ringAlarm()) { afterRing.add(new Object[]{msg, remind}); return; }
        ringing = true;
        brain.submit(new Callable<String>() {
            @Override public String call() {
                if (ringAlarm()) { afterRing.add(new Object[]{msg, remind}); return msg; }
                String old = state;
                state = "báo giờ";
                player.duck(true);
                final int before = getVolume();
                int av = Math.max(0, Math.min(100, cfg.i(remind ? "remindVol" : "alarmVol")));
                String rs = cfg.s("remindSound"), sound = remind && !rs.equals("same") ? rs : cfg.s("alarmSound");
                if (av > 0) setVolume(av);                     // âm lượng riêng của nhắc việc / hết giờ
                try {
                    for (int i = 0; i < 2 && ringing; i++) {
                        if (i > 0) Thread.sleep(3000);
                        if (!ringing || ringAlarm()) break;
                        speaker.alarmSound(sound, null);
                        if (ringing && !ringAlarm()) speaker.say(msg);
                    }
                } catch (InterruptedException ignored) {
                } finally {
                    if (!ringAlarm()) {
                        ringing = false;
                        player.duck(false);
                        state = "sẵn sàng".equals(old) || "báo giờ".equals(old) ? "sẵn sàng" : old;
                        if (av > 0) setVolume(before);         // kêu xong trả lại âm lượng thiết bị
                    } else if (av > 0) ringVol = before;       // báo thức chen vào giữa chừng: nó trả âm lượng cũ thay
                }
                return msg;
            }
        });
    }

    // ------------------------------------------------------------------ báo thức

    private final java.util.concurrent.ConcurrentLinkedQueue<Object[]> afterRing = new java.util.concurrent.ConcurrentLinkedQueue<>();
    private volatile Timers.Entry ringing2;                  // báo thức đang kêu
    private volatile int snoozeAsk = 0, ringVol = -1;        // ringVol: âm lượng trước khi kêu
    private final Object ringLock = new Object();
    private volatile Timers.Entry snoozed, lastAlarm;
    private volatile long snoozedAt = 0, ringOffAt = 0, lastAlarmAt = 0;

    boolean ringAlarm() { return ringing && ringing2 != null; }

    /** Sắp tới giờ báo thức (20 phút): đừng cập nhật / khởi động lại lúc này. */
    private boolean alarmSoon() { Timers.Entry e = timers.nextAlarm(); return ringing || e != null && e.at - System.currentTimeMillis() < 20 * 60000L; }

    /** Đèn bình minh: 0 = chưa tới giờ, tăng dần tới 1 lúc báo thức kêu. */
    double dawn(long now) {
        Timers.Entry e = timers.nextAlarm();
        if (e == null || e.opt.optBoolean("snoozed")) return 0;
        int min = e.opt.optInt("light", cfg.i("alarmLight"));
        long left = e.at - now;
        return min <= 0 || left <= 0 || left > min * 60000L ? 0 : Math.max(.01, 1 - left / (min * 60000.0));
    }

    /** Báo lại sau m phút; false nếu không có gì đang kêu. */
    boolean snoozeNow(int m) {
        if (!ringAlarm()) return false;
        snoozeAsk = m;
        snoozedAt = System.currentTimeMillis();
        ringing = false;
        speaker.stop();
        return true;
    }

    /** Người dùng đang trò chuyện với trợ lý (mọi chế độ): báo thức im để nghe. */
    private boolean talking() {
        String s = state;
        return xiaozhi.isActive() || listenRequested || pendingSay.get() > 0 || !("sẵn sàng".equals(s) || "báo giờ".equals(s));
    }

    /**
     * Báo thức: chuông to dần, đọc giờ; tắt / báo lại bằng nút, giọng nói hoặc trang web; không ai tắt thì tự báo lại 2 lần.
     * Chạy ở luồng riêng (không chiếm luồng trả lời), nên vẫn gọi "loa ơi, tắt báo thức" được ở mọi chế độ trợ lý.
     */
    private void ringAlarm(final Timers.Entry e) {
        final String sound = e.opt.optString("sound").isEmpty() ? cfg.s("alarmSound") : e.opt.optString("sound");
        final int slept = sleep.takeVolume();
        if (!ringAlarm()) ringVol = slept >= 0 ? slept : getVolume();
        synchronized (ringLock) { snoozeAsk = 0; snoozed = null; }
        ringing2 = e;
        ringing = true;
        sleep.stop(6);
        Commands.ambientOn = false;
        new Thread(new Runnable() { @Override public void run() {
            int av = e.opt.optInt("vol") > 0 ? e.opt.optInt("vol") : cfg.i("alarmVol");
            final int top = av > 0 ? Math.min(100, av) : Math.max(10, ringVol);
            long t0 = System.currentTimeMillis(), max = Math.max(1, Math.min(30, cfg.i("alarmMax"))) * 60000L, shift = 0;
            boolean ramp = cfg.b("alarmRamp"), music = !e.action.isEmpty(), started = false, gone = false;
            Speaker.Halt halt = new Speaker.Halt() { @Override public boolean now() { return !ringing || ringing2 != e || talking(); } };
            try {
                for (int i = 0; ringing && ringing2 == e; i++) {
                    long w0 = System.currentTimeMillis();
                    while (ringing && ringing2 == e && talking()) Thread.sleep(150);          // đang gọi trợ lý ("loa ơi, tắt báo thức"): im để nghe
                    shift += System.currentTimeMillis() - w0;
                    long at = System.currentTimeMillis() - t0 - shift;
                    if (!ringing || ringing2 != e || at >= max) break;
                    state = "báo giờ";
                    player.duck(true);
                    setVolume(Math.max(7, (int) Math.round(top * (ramp ? Math.min(1, .25 + at / 45000.0) : 1))));
                    speaker.alarmSound(sound, halt);
                    if (!halt.now() && i % 3 == (music ? 0 : 1)) speaker.say(Timers.ring(e, System.currentTimeMillis(), tz()));
                    if (music && !started && !halt.now()) {
                        started = true;
                        alarmPlay(e.action);
                        long w = System.currentTimeMillis();
                        while (ringing && ringing2 == e && !player.isPlaying() && System.currentTimeMillis() - w < 25000) Thread.sleep(200);
                        if (player.isPlaying()) { gone = true; break; }
                        if (ringing) L.i("Báo thức: chưa mở được nhạc, dùng chuông");
                    }
                    for (int w = 0; w < 8 && ringing && ringing2 == e; w++) Thread.sleep(200);
                }
            } catch (InterruptedException ignored) { }
            if (ringing2 != e) return;                                                       // báo thức khác đã thay chỗ
            boolean timeout = ringing && !gone;
            ringing = false;
            ringing2 = null;
            lastAlarm = e;
            lastAlarmAt = System.currentTimeMillis();
            player.duck(false);
            if ("báo giờ".equals(state)) state = "sẵn sàng";
            int again;
            synchronized (ringLock) {
                again = snoozeAsk > 0 ? snoozeAsk : timeout && e.opt.optInt("count") < 2 ? Math.max(1, e.opt.optInt("snooze", cfg.i("alarmSnooze"))) : 0;
                if (again > 0) try {
                    snoozed = timers.snooze(e, again, System.currentTimeMillis());
                    snoozedAt = System.currentTimeMillis();
                    L.i("Báo thức: " + (timeout ? "không ai tắt, " : "") + "báo lại sau " + again + " phút");
                } catch (Exception x) { L.e("Báo lại", x); }
            }
            if (started && !gone || !gone && music) player.stop();                          // nhạc mở chậm, tới sau khi đã tắt chuông
            setVolume(gone ? top : ringVol);
            if (gone) rampVolume();
            else if (again <= 0) {
                L.i(timeout ? "Báo thức: không ai tắt, thôi kêu" : "Báo thức: đã tắt");
                int h = java.util.Calendar.getInstance(tz()).get(java.util.Calendar.HOUR_OF_DAY);
                if (!timeout && h >= 4 && h < 11 && e.opt.optBoolean("brief", cfg.b("alarmBrief"))) {
                    try { Thread.sleep(700); while (talking()) Thread.sleep(200); } catch (InterruptedException x) { return; }
                    brief();
                }
            }
            for (Object[] m; (m = afterRing.poll()) != null; ) ring2((String) m[0], (Boolean) m[1]);
        } }, "alarm").start();
    }

    /** Ghi chú hôm nay cho thẻ "Sắp tới" ở trang chủ. */
    private org.json.JSONArray notesToday() throws Exception {
        org.json.JSONArray a = new org.json.JSONArray();
        for (Notes.Note n : notes.on(Days.today(System.currentTimeMillis(), tz()), tz())) if (a.length() < 5) a.put(new JSONObject().put("title", n.title).put("time", n.time));
        return a;
    }

    /** Báo thức bằng nhạc: "nhạc yêu thích", "danh sách nhạc sáng", "VOV1" hay tên bài. */
    private void alarmPlay(String a) {
        Commands.Cmd c = Commands.parse("mở " + a);
        if (c != null && (c.type == Commands.Type.FAV || c.type == Commands.Type.PLIST || c.type == Commands.Type.RADIO || c.type == Commands.Type.MUSIC)) { hushed = true; try { localCommand("mở " + a, false); } finally { hushed = false; } }      // báo thức tự mở nhạc: không ai nhờ nên khỏi báo
        else playAsync(alarmMusic(a));
    }

    private static String alarmMusic(String a) {
        return a.matches("(?i)(?:đài|radio|kênh) .+") ? "radio: " + a.replaceFirst("^\\S+ ", "") : Commands.radioName(a) != null ? "radio: " + a : a;
    }

    /** Bản tin sáng sau khi tắt báo thức: ngày âm dương, thời tiết, việc trong lịch hôm nay. */
    String brief() {
        long now = System.currentTimeMillis();
        StringBuilder b = new StringBuilder(Lunar.date(now, tz(), 0));
        try { b.append(' ').append(weather.answer("", 0, false)); } catch (Throwable ignored) { }
        int d = Days.today(now, tz());
        if (!notes.on(d, tz()).isEmpty()) b.append(' ').append(notes.describe(d, d, now, tz()));
        sayAnswer(b.toString());
        return b.toString();
    }

    // ------------------------------------------------------------------ chế độ ngủ, lịch: lệnh nói

    /** "Chúc bạn ngủ ngon. Mình bật mưa rơi, tự tắt sau 1 tiếng. Báo thức 6 giờ sáng mai." */
    String goodNight() {
        Timers.Entry a = timers.nextAlarm();
        java.util.Set<String> on = sleep.now().keySet();
        return "Chúc bạn ngủ ngon." + (on.isEmpty() ? "" : " Mình bật " + SleepMode.names(on) + sleep.leftText() + ".")
                + (a != null && a.at - System.currentTimeMillis() < 16 * 3600000L ? " Báo thức " + Timers.speakTime(a.at, System.currentTimeMillis(), tz()) + "." : "");
    }

    /** Loa đang im (chưa có nhạc): mở nhạc trên trang thì nói một câu; đang nghe mà đổi bài thì thôi. */
    boolean quietNow() { return !player.isPlaying() && !player.isPaused(); }
    void greet(boolean radio) {
        Music.Item it = player.current();
        if (it == null || !cfg.b("voiceDone")) return;
        sayAsync(tonight(radio ? Done.radio(it) : Done.song(it, null)));
    }
    private String tonight(String m) { return sleep.night() ? Done.night(m, musicLeft()) : m; }
    /** Trong giờ ngủ, nhạc sẽ tự tắt lúc nào. */
    private String musicLeft() { sleep.second(); return sleep.leftText(); }

    String sleepCommand(String text, boolean async) {
        SleepMode.Say s = SleepMode.parse(text, Commands.ambientOn);
        if (s == null) return null;
        String r;
        java.util.Map<String, Integer> now = sleep.now();
        String left = s.minutes > 0 ? ", tự tắt sau " + Timers.speakDur(s.minutes * 60000L) : s.minutes == 0 ? ", phát tới sáng" : "";
        switch (s.op) {
            case "mode": {
                java.util.Map<String, Integer> m = new java.util.LinkedHashMap<>();
                for (String id : s.ids) m.put(id, 60);
                bgm.stop();
                player.stop();
                sleep.start(m, s.minutes);
                r = goodNight();
                break;
            }
            case "music": {                                          // chế độ ngủ + mở nhạc: mở xong mới nói, kèm giờ tự tắt
                bgm.stop();
                player.stop();
                sleep.startQuiet(s.minutes);
                opening = false;
                String x = localCommand(s.also, async);
                r = opening ? async ? "" : x : x == null || x.isEmpty() || player.current() == null && Commands.parse(s.also).type.name().matches("FAV|PLIST") ? x
                        : Done.night(x, sleep.leftText());
                break;
            }
            case "exit":
                if (ringing) { ringing = false; speaker.stop(); sleep.stop(3); return "Chào buổi sáng!"; }
                r = sleep.stop(3) ? text.toLowerCase(java.util.Locale.ROOT).contains("dậy") ? "Chào bạn! Đã tắt chế độ ngủ." : "Đã tắt chế độ ngủ." : "Chế độ ngủ đang tắt."; break;
            case "stop": r = sleep.hush(3) ? "Đã tắt hết âm thanh." : "Không có âm thanh nào đang phát."; break;
            case "list": r = "Mình có tiếng mưa, sấm, gió, bão, bếp củi, sóng biển, suối, dế, ếch, chim hót, ồn trắng, tàu hỏa, mèo gừ, chuông xoay, hộp nhạc ru ngủ và nhiều tiếng khác. Bạn nói: bật tiếng mưa và tiếng sấm."; break;
            case "only": {
                java.util.Map<String, Integer> m = new java.util.LinkedHashMap<>();
                for (String id : s.ids) m.put(id, now.containsKey(id) ? now.get(id) : 65);
                sleep.play(m, s.minutes >= 0 ? s.minutes : sleep.on() ? sleep.minutesLeft() : -1);
                r = "Chỉ để " + SleepMode.names(s.ids) + left + "."; break;
            }
            case "off": {
                java.util.List<String> had = new java.util.ArrayList<>();
                for (String id : s.ids) if (now.containsKey(id)) { had.add(id); sleep.set(id, 0); }
                r = had.isEmpty() ? "Tiếng đó đang tắt rồi." : "Đã tắt " + SleepMode.names(had) + "."; break;
            }
            case "up": case "down": {
                int d = s.op.equals("up") ? 25 : -25;
                for (String id : s.ids) sleep.set(id, Math.max(10, Math.min(100, (now.containsKey(id) ? now.get(id) : 50) + d)));
                r = "Đã cho " + SleepMode.names(s.ids) + (d > 0 ? " to hơn." : " nhỏ lại."); break;
            }
            default:
                for (String id : s.ids) sleep.set(id, now.containsKey(id) ? now.get(id) : 60);
                if (s.minutes >= 0) sleep.timer(s.minutes);
                r = "Mình đã bật " + SleepMode.names(s.ids) + left + " rồi nhé. " + Done.wish("calm");
        }
        Commands.ambientOn = sleep.on();
        return r;
    }

    String calendarCommand(String text) {
        long now = System.currentTimeMillis();
        Notes.Say s = Notes.parse(text, now, tz());
        if (s == null) return null;
        try {
            if (s.op.equals("add") && !key.on()) return "Thêm ghi chú vào lịch cần key. Bạn nhập key trên trang của loa nhé.";
            if (s.op.equals("add")) { notes.put(s.note); L.i("Lịch: thêm " + s.note.title + " " + s.note.date); return Notes.confirm(s.note, now, tz()); }
            if (s.op.equals("del")) { String t = notes.deleteLike(s.find); return t == null ? "Không thấy ghi chú nào như vậy." : "Đã xóa ghi chú " + t + "."; }
            return notes.describe(s.from, s.to, now, tz());
        } catch (Exception e) { return e.getMessage() + "."; }
    }

    /** Ghi chỗ đang nghe của podcast / truyện / video dài. */
    private void markListening() {
        try {
            Music.Item cur = player.current();
            if (player.isPlaying() && cur != null && !player.casting() && Playlists.isLong(cur)) playlists.mark(cur, player.position(), System.currentTimeMillis());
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
                if (l == null) { playAsync(name, "song", name); return "Đang tìm " + name + "."; }   // chưa lưu danh sách này: tìm như bài hát
                player.playList(l, player.shuffle ? new java.util.Random().nextInt(l.size()) : 0);
                return "Mình mở danh sách " + playlists.find(name) + ", " + l.size() + " bài, cho bạn rồi nhé. " + Done.wish("music");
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
                return "Mình mở " + l.size() + " bài yêu thích cho bạn rồi nhé. " + Done.wish("music");
            }
        }
    }

    /** Tìm và phát nhạc ở luồng riêng (tìm trên YouTube / Zing có thể mất vài giây). */
    public void playAsync(final String input) { playAsync(input, "", ""); }

    /** Đang mở nhạc theo lời nhờ: câu "Đang tìm…" khỏi đọc, mở xong sẽ có câu báo riêng. */
    private volatile boolean opening, hushed;
    private volatile int playSeq, playHush, playCut;            // lần mở nhạc thứ mấy; tới lần nào thì thôi nói / thôi mở (người dùng bấm nút dừng)

    /** how: "" = im lặng (bấm trên trang) | song | music | radio | lyric = mở xong thì nói một câu; asked = tên bài người dùng nói. */
    void playAsync(final String input, final String how, final String asked) {
        final boolean talk = !how.isEmpty() && !hushed && cfg.b("voiceDone");
        opening = talk;
        final int tn = turn, my = ++playSeq;
        if (talk) prep = how.equals("radio") ? "đang tìm đài" : "đang tìm bài";
        final boolean[] over = {false};
        Runnable r = new Runnable() {
            @Override public void run() {
                try {
                    String t = how.equals("lyric") ? player.open(music.byLyrics(input)) : player.playInput(input);
                    over[0] = true;
                    L.i("Đã tìm thấy: " + t);
                    if (my <= playCut) { L.i("Người dùng đã bấm dừng trong lúc tìm: không phát"); if (my == playSeq) player.stop(); return; }
                    Music.Item it = player.current();
                    if (!talk || it == null || my <= playHush) return;
                    String m = how.equals("radio") ? Done.radio(it) : how.equals("lyric") ? Done.found(it) : how.equals("music") ? Done.music(it) : Done.song(it, asked);
                    m = tonight(m);
                    player.duck(true);                                 // nhạc nhỏ lại ngay, đợi loa nói xong mới to
                    if (tn == turn) sayAnswer(m); else sayAsync(m);
                } catch (Activation.NeedKey e) { over[0] = true; L.i(e.getMessage()); sayAsync(e.getMessage());
                } catch (Throwable e) {
                    over[0] = true;
                    if (my <= playCut) return;
                    L.e("Không mở được nhạc \"" + input + "\"", e);
                    sayAsync("Không mở được bài này. " + String.valueOf(e.getMessage()).replaceAll("https?://\\S+", ""));
                } finally { if (my == playSeq) prep = "đang suy nghĩ"; }
            }
        };
        new Thread(talk ? tracked(r) : r, "music-play").start();
        if (talk) new Thread(new Runnable() { @Override public void run() {
            try { Thread.sleep(6000); } catch (InterruptedException e) { return; }
            if (!over[0] && tn == turn && my > playHush) sayAsync(how.equals("radio") ? "Đợi mình mở đài một chút nhé." : "Đợi mình tìm bài một chút nhé.");
        } }, "music-wait").start();
    }

    /** "tắt nhạc", "dừng bài hát": nói một câu xác nhận; "im", "thôi", "dừng" thì im luôn. */
    boolean stopTalk(String text) { return cfg.b("voiceDone") && Commands.norm(text).matches("(?:.* )?(?:nhạc|bài|bài hát|đài|radio|âm thanh|video)(?: .*)?"); }

    /** Việc mở nhạc / tiếng ngủ mà trợ lý báo thay được; việc phải đọc nội dung (giờ, thời tiết, báo thức…) thì loa tự nói cho chính xác. */
    boolean canNarrate(Commands.Cmd c, String text) {
        switch (c.type) {
            case PLAY: case LYRIC: case MUSIC: case RADIO: return true;
            case FAV: return c.value == 2 && key.on();
            case PLIST: return (c.value == 2 || c.value == 4) && key.on();
            case AMBIENT: { SleepMode.Say s = SleepMode.parse(text, Commands.ambientOn); return key.on() && s != null && s.op.matches("mode|on|only|music"); }
            default: return false;
        }
    }

    /** Câu loa vốn tự đọc mà nhường trợ lý nói được (Xiaozhi.Act.info): 0 = không, 1 = báo việc đã làm, 2 = có số liệu phải đúng, 3 = chỉ loa mới biết. */
    int canInform(Commands.Cmd c) {
        switch (c.type) {
            case INFO: return c.query.equals("time") || c.query.equals("date") ? 2 : 3;
            case WEATHER: return c.value == 100 ? 1 : 3;
            case VOLUME_GET: case CAL: case PLIST: return 3;
            case FAV: case TIMER: case BT: return 2;
            default: return 0;
        }
    }

    /** Làm ngay mà không đọc bằng giọng Google; trả về câu để trợ lý dựa vào đó mà báo. */
    String quietly(String text, Commands.Cmd c) throws Exception {
        switch (c.type) {
            case PLAY: return tool("self.music.play", new JSONObject().put("query", c.query));
            case LYRIC: return tool("self.music.play_by_lyrics", new JSONObject().put("lyrics", c.query));
            case RADIO: return tool("self.radio.play", new JSONObject().put("station", c.query));
            case MUSIC: {
                String u = cfg.s("radioUrl");
                if (u.isEmpty()) u = c.value == 1 ? "radio: VOV1" : "nhạc trẻ hay nhất";
                return u.startsWith("radio:") ? tool("self.radio.play", new JSONObject().put("station", u.substring(6).trim())) : tool("self.music.play", new JSONObject().put("query", u));
            }
            default: {
                String r;
                hushed = true;
                try { r = localCommand(text, false); } finally { hushed = false; }
                return (r == null || r.isEmpty() ? "Đã làm xong." : r) + (canInform(c) > 1 ? " Hãy đọc lại cho người dùng, giữ nguyên các con số." : " Hãy báo lại một câu ngắn.");
            }
        }
    }

    /** Việc trợ lý Xiaozhi gọi (Tools). Trả về câu để trợ lý dựa vào đó mà nói. */
    String tool(String name, JSONObject a) throws Exception {
        switch (name) {
            case "self.music.play": case "self.music.play_by_lyrics": case "self.radio.play": {
                boolean ly = name.endsWith("lyrics"), ra = name.startsWith("self.radio");
                String q = a.optString(ly ? "lyrics" : ra ? "station" : "query").trim();
                if (q.isEmpty()) throw new Exception("chưa có tên bài");
                bgm.stop();
                if (ly) player.open(music.byLyrics(q)); else player.playInput(ra ? "radio: " + q : q);
                xiaozhi.endAfter = true;                              // nói xong câu báo thì thôi, để nhạc phát
                Music.Item it = player.current();
                return it == null ? "Đã mở." : ra ? "Đã mở đài " + it.title + ". Hãy báo một câu ngắn và chúc nghe đài vui vẻ." : "Đã mở bài \"" + Done.title(it, null) + "\"" + Done.source(it) + ". " + (sleep.night() ? "Đang giờ ngủ, nhạc sẽ" + (musicLeft().isEmpty() ? " phát tiếp" : musicLeft().substring(1)) + ". Hãy báo một câu ngắn và chúc ngủ ngon." : "Hãy báo một câu ngắn là đã mở bài này và chúc nghe nhạc vui vẻ.");
            }
            case "self.music.control": {
                String op = a.optString("action");
                switch (op) {
                    case "pause": if (player.isPlaying()) player.togglePause(); return "Đã tạm dừng.";
                    case "resume": if (player.isPaused()) player.togglePause(); xiaozhi.endAfter = true; return "Đã phát tiếp.";
                    case "next": player.next(); xiaozhi.endAfter = true; return "Đã chuyển bài.";
                    case "previous": player.prev(); xiaozhi.endAfter = true; return "Đã về bài trước.";
                    case "stop": player.stop(); bgm.stop(); return "Đã tắt nhạc.";
                    default: throw new Exception("không có thao tác này");
                }
            }
            case "self.audio_speaker.set_volume": setVolume(a.optInt("volume", getVolume())); return "Âm lượng " + getVolume() + " phần trăm.";
            case "self.home.get_devices": if (!key.on()) return "Xem thiết bị trong nhà cần key Premium."; return devices.describe();
            case "self.home.control": {
                String d = a.optString("device"), r = devices.byName(d, a.optBoolean("on"), a.optInt("brightness", 0));
                if (r.startsWith("Mình đã") || !ha.voiceEnabled()) return r;
                String h = ha.process((a.optBoolean("on") ? "bật " : "tắt ") + d);
                return h == null ? r : h;
            }
            case "self.info.get": {
                String w = a.optString("what"), q = w.equals("time") ? "mấy giờ rồi" : w.equals("date") ? "hôm nay là ngày mấy" : w.equals("lunar") ? "hôm nay âm lịch ngày mấy" : w.equals("news") ? "đọc tin tức" : w.equals("alarms") ? "có báo thức nào" : "";
                String r = q.isEmpty() ? null : localCommand(q, false);
                if (r == null || r.isEmpty()) throw new Exception("loa không có thông tin này");
                return r + " Hãy đọc lại cho người dùng, giữ nguyên các con số.";
            }
            case "self.web.search": return searchText(a.optString("query"));
            case "self.weather.get": return weather.answer(a.optString("place"), a.optInt("day", 0), false);
            case "self.speaker.command": {
                String c = a.optString("command"), r;
                int before = playSeq;
                hushed = true;                                        // trợ lý sẽ báo: loa đừng đọc thêm bằng giọng Google
                try { r = localCommand(c, false); } finally { hushed = false; }
                if (playSeq != before) { xiaozhi.endAfter = true; return "Đang mở nhạc trên loa. Hãy báo một câu ngắn là đang mở và chúc nghe nhạc vui vẻ."; }
                if (r == null) throw new Exception("loa không hiểu lệnh này");
                return r.isEmpty() ? "Đã làm xong." : r;
            }
            default: throw new Exception("không có công cụ " + name);
        }
    }

    /** Kết quả tìm trên mạng kèm vài đoạn trong trang, cho trợ lý đọc hiểu. */
    String searchText(String q) {
        java.util.List<WebSearch.Hit> hits = WebSearch.searchAny(q, 5);
        if (hits.isEmpty()) return "Không tìm thấy kết quả.";
        String more = WebSearch.deep(WebSearch.tidy(q), hits, 900);
        return WebSearch.asText(hits) + (more.isEmpty() ? "" : "\n\nTrích trong trang:\n" + more);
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
        rawVolume(pct);
        AirPlay a = air;
        if (a != null) a.speakerVolume(getVolume());
    }

    void rawVolume(int pct) {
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
                .put("state", stateNow())
                .put("volume", getVolume())
                .put("music", player.isPlaying())
                .put("musicUrl", player.title())
                .put("musicArtist", player.current() != null ? player.current().artist : "")
                .put("musicThumb", player.current() != null ? player.current().thumb : "")
                .put("paused", player.isPaused())
                .put("pos", player.position())
                .put("dur", player.duration())
                .put("qIndex", player.index())
                .put("bgm", bgm.playing()).put("sleep", sleep.json()).put("alarmRing", ringAlarm()).put("notes", notesToday())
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
                .put("led", led.available || lights.pixel()).put("ledInfo", lights.info()).put("ledPixel", lights.pixel()).put("ledNow", lights.current(player.isPlaying()))
                .put("front", MainActivity.visible)
                .put("latency", latency).put("keySvc", KeyService.running).put("btnRaw", btnReader.running).put("btnOwn", !btnReader.grabbed.isEmpty())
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
                .put("devs", devices.count()).put("key", key.dormant() ? "" : key.trial() ? "trial" : key.on() ? "on" : "off").put("keyLeft", key.daysLeft()).put("owner", key.owner()).put("labNew", streak.fresh()).put("mail", inbox == null ? 0 : inbox.unread()).put("newVer", updater.newer()).put("upd", updater.news()).put("locked", key.locked()).put("sim", key.simLeft())
                .put("ap", Net.hotspot).put("apNote", hotspot.note)
                .put("airInfo", air == null ? "Đang tắt" : air.info()).put("cast", player.casting())
                .put("dlna", dlna != null && dlna.running())
                .put("bt", bt.status + (bt.connected.isEmpty() ? "" : " · đang kết nối " + bt.connected)
                        + (Boolean.FALSE.equals(bt.sink) ? " · có thể loa không nhận nhạc Bluetooth" : ""))
                .put("mqtt", ha.mqttStatus)
                .put("health", health)
                .put("lastQ", lastQ)
                .put("lastA", lastA).put("turn", turn).put("dlnaInfo", dlna == null || !dlna.renderer ? "Đang tắt" : dlna.info()).put("ytInfo", yt == null ? "Đang tắt" : yt.info())
                .put("tls", Tls.tlsInfo)
                .put("version", updater.currentName());
    }
}
