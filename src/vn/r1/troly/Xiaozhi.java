package vn.r1.troly;

import android.content.Context;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import io.github.jaredmdobson.concentus.OpusApplication;
import io.github.jaredmdobson.concentus.OpusDecoder;
import io.github.jaredmdobson.concentus.OpusEncoder;
import io.github.jaredmdobson.concentus.OpusSignal;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;
import okio.ByteString;
import org.json.JSONObject;

/**
 * Kết nối máy chủ Xiaozhi (xiaozhi.me hoặc máy chủ tự dựng) theo giao thức của dự án xiaozhi-esp32:
 * OTA/kích hoạt qua HTTP, hội thoại qua WebSocket (JSON + âm thanh Opus).
 */
public final class Xiaozhi {
    private static final String APP_VERSION = "1.9.4";
    private static final String BOARD = "phicomm-r1";
    private static final int FRAME_MS = 60;
    private static final int IDLE_TIMEOUT_MS = 8000;   // không ai nói trong 8 giây thì kết thúc phiên
    private static final int MAX_LISTEN_MS = 20000;    // một câu dài nhất 20 giây
    private static final int REPLY_TIMEOUT_MS = 25000; // đã nghe xong câu hỏi: chờ máy chủ trả lời tối đa 25 giây

    private final TroLyService svc;
    private final Cfg cfg;
    private final OkHttpClient http;
    private final String deviceId, clientId;

    // Kết quả OTA
    private volatile String wsUrl, wsToken;
    public volatile String activationCode = "";
    private volatile String activationChallenge = "";
    public volatile String status = "chưa kết nối";

    // Trạng thái phiên
    private volatile WebSocket ws;
    private volatile CountDownLatch helloLatch;
    private volatile boolean active, listening, speaking, closed;
    private volatile boolean replied, idleEnded;      // phiên này đã trả lời xong / kết thúc vì im lặng
    private volatile boolean bye;
    /** Loa tự trả lời (thời tiết, giờ, báo thức, tìm trên mạng…): trả lời xong vẫn nghe tiếp câu sau như khi máy chủ trả lời. */
    private volatile boolean localReplied;                      // người dùng / trợ lý đã chào tạm biệt: thôi nghe tiếp
    static final int MAX_FOLLOW_UPS = 40;
    /** Trợ lý vừa mở nhạc giúp (Tools): nói xong câu này thì thôi nghe, để nhạc phát. */
    volatile boolean endAfter;
    /** Máy chủ đã từng gọi công cụ trên loa này: câu tìm kiếm để trợ lý tự tìm rồi tóm tắt, tự nhiên hơn loa đọc kết quả. */
    volatile boolean toolsWork;
    private final java.util.concurrent.ExecutorService toolRun = java.util.concurrent.Executors.newCachedThreadPool();
    private volatile boolean finish;                            // câu lệnh kết thúc cuộc trò chuyện (mở nhạc, dừng)
    volatile long lastTurn;                                     // lần cuối có câu hỏi / câu trả lời (để biết phiên có bị kẹt không)
    private long listenStart;
    private volatile long lastVoice, sttAt;                     // đo tốc độ phản hồi: lúc dứt lời, lúc máy chủ nghe ra chữ
    private volatile boolean bargeIn;
    private volatile boolean awaitingReply;
    private volatile boolean taken;                             // lượt này đã nhận một câu lệnh: câu tới muộn không được thành lệnh mới
    /** Loa tự báo lúc người dùng nói xong ("manual"). Máy chủ tự đoán ("auto") thì hay cắt giữa câu; chỉ quay về cách đó nếu máy chủ không trả lời kiểu này. */
    private volatile boolean serverEnds;
    /** Trợ lý đang nhờ loa làm việc (mở nhạc…) và ngay sau đó, tới khi trợ lý nói câu báo: không nghe lệnh mới. */
    private final java.util.concurrent.atomic.AtomicInteger toolsOn = new java.util.concurrent.atomic.AtomicInteger();
    private volatile long toolAt;
    static final int TOOL_WAIT_MS = 6000;
    /**
     * Việc loa đã tự làm ngay khi nghe lệnh (mở nhạc, bật quạt…), để trợ lý báo lại bằng giọng của nó thay cho giọng Google.
     * Trợ lý gọi công cụ cho cùng việc đó thì nhận kết quả này, loa không làm lần hai.
     */
    static final class Act {
        final boolean music;
        final int info;                                         // 0 = chỉ báo đã làm; 1 = câu trả lời; 2 = có số liệu phải đúng; 3 = trợ lý không thể tự biết
        String[] tools = {};
        volatile boolean over;                                  // loa đã giành lại phần trả lời
        volatile String result;
        volatile Exception err;
        volatile boolean claimed;
        volatile long doneAt;
        final CountDownLatch done = new CountDownLatch(1);
        Act(boolean music) { this(music, 0); }
        Act(boolean music, int info, String... tools) { this.music = music; this.info = info; this.tools = tools; }
        boolean fits(String tool) { for (String t : tools) if (tool.equals(t)) return true; return tool.equals("self.speaker.command") || info > 0 && tool.equals("self.info.get") || info == 0 && (music ? tool.startsWith("self.music.play") || tool.equals("self.radio.play") : tool.equals("self.home.control")); }
        void end(String r, Exception e) { result = r; err = e; doneAt = System.currentTimeMillis(); done.countDown(); }
        String get() throws Exception { if (!done.await(60, TimeUnit.SECONDS)) return "Đang mở, sắp xong."; if (err != null) throw err; return result; }
    }
    private volatile Act act;
    private volatile boolean toolsListed;                       // máy chủ đã hỏi danh sách công cụ: trợ lý biết loa làm được gì
    private volatile boolean refused;                           // trợ lý từng bảo "không mở được" dù loa đã mở: thôi nhờ nó báo
    private static final java.util.regex.Pattern REFUSE = java.util.regex.Pattern.compile("(?iu)không (?:thể|mở được|phát được|bật được|hỗ trợ|có khả năng)|chưa (?:thể|hỗ trợ)|xin lỗi");
    /** Trợ lý báo thay được cho giọng Google không. */
    private boolean canTell() { return cfg.b("oneVoice") && cfg.b("xzTools") && toolsListed && !refused && !typed; }

    private int strikes;                                        // mấy lần liền trợ lý tự trả lời sai số liệu, không hỏi loa
    /** Câu hỏi có số liệu (giờ, thời tiết, tin…) có nên nhường trợ lý không: nó hay tự bịa thì thôi, loa tự đọc. */
    private boolean canInform(int info) { return canTell() && (info < 2 || strikes < 2); }
    /** Câu này trợ lý có nói ra được số nào khác với số liệu của loa không; a chưa có kết quả thì nói số nào cũng là tự đoán. */
    static boolean agrees(Act a, String said) {
        if (a.info < 2) return true;
        java.util.regex.Matcher m = NUM.matcher(said);
        boolean any = false;
        Set<Integer> known = new HashSet<>(), hours = new HashSet<>();
        if (a.result != null) for (java.util.regex.Matcher k = NUM.matcher(a.result); k.find(); ) {
            known.add(Integer.parseInt(k.group(1)));
            if (k.group(2) != null) hours.add(Integer.parseInt(k.group(1)) % 12);
        }
        while (m.find()) {
            any = true;
            int n = Integer.parseInt(m.group(1));
            if (m.group(2) != null && !hours.isEmpty() ? !hours.contains(n % 12) : !known.contains(n)) return false;      // 15 giờ = 3 giờ chiều
        }
        return any || a.info < 3 || said.length() <= 45;            // "để mình xem nhé" thì được
    }
    private static final java.util.regex.Pattern NUM = java.util.regex.Pattern.compile("(\\d{1,6})(\\s*giờ|:|h(?![a-zà-ỹ]))?");
    /** Bỏ phần dặn trợ lý, còn lại câu để loa tự đọc. */
    static String plain(String r) { return r == null ? "" : r.replaceAll("\\s*Hãy (?:báo|đọc|trả lời)[^.]*\\.\\s*$", "").trim(); }

    /** Trợ lý trả lời sai số liệu, hoặc im: loa ngắt lời và tự đọc câu đúng. */
    private void takeOver(final Act a, String why) {
        if (a.over) return;
        a.over = true;
        L.i(why);
        try { send(new JSONObject().put("session_id", sessionId).put("type", "abort").put("reason", "local")); } catch (Exception ignored) { }
        suppress = true;
        final Runnable r = svc.tracked(new Runnable() { @Override public void run() {
            String t;
            try { t = plain(a.get()); } catch (Exception e) { t = "Không làm được. " + String.valueOf(e.getMessage()).replaceAll("https?://\\S+", ""); }
            svc.sayAnswer(t);
        } });
        stopTrack();
        captionReset();
        speaking = false;
        localReplied = true;
        closed = true;
        toolRun.execute(r);
    }

    // ---- trợ lý đọc to tên công cụ ("self.music.play…") thay vì gọi: tắt tiếng câu đó, loa làm giúp
    static final java.util.regex.Pattern LEAK = java.util.regex.Pattern.compile("(?i)\\bself[ ._]+([a-z]+(?:_speaker)?)[ ._]+([a-z]+(?:_[a-z]+)*)|<\\/?tool_call>|\"arguments\"\\s*:");
    private volatile boolean mute, spoke;
    /** {tên công cụ, đối số} trong câu bị đọc nhầm; null = không đủ để làm. */
    static JSONObject leaked(String t) {
        try {
            java.util.regex.Matcher m = LEAK.matcher(t);
            while (m.find()) {
                if (m.group(1) == null) continue;
                String name = ("self." + m.group(1) + "." + m.group(2)).toLowerCase(Locale.US), rest = t.substring(m.end());
                JSONObject a = new JSONObject();
                java.util.regex.Matcher k = java.util.regex.Pattern.compile("[\"']?([a-z_]+)[\"']?\\s*[:=]\\s*(?:\"([^\"]*)\"|'([^']*)'|(true|false|\\d+))").matcher(rest);
                while (k.find()) if (!k.group(1).equals("arguments") && !k.group(1).equals("name")) a.put(k.group(1), k.group(2) != null ? k.group(2) : k.group(3) != null ? k.group(3) : k.group(4).matches("\\d+") ? (Object) Integer.valueOf(k.group(4)) : (Object) Boolean.valueOf(k.group(4)));
                return new JSONObject().put("name", name).put("arguments", a);
            }
        } catch (Exception ignored) { }
        return null;
    }
    private void leak(String t) {
        mute = true;
        L.i("Trợ lý đọc tên công cụ thay vì gọi, tắt tiếng câu này: " + t);
        if (act != null || toolsOn.get() > 0 || toolAt > 0) return;                       // việc này loa làm rồi / đang làm
        final JSONObject call = leaked(t);
        if (call == null || Tools.missing(call) != null) return;
        final String n = call.optString("name");
        final Act a = new Act(n.startsWith("self.music.play") || n.startsWith("self.radio"), 1, n);
        act = a;
        toolRun.execute(new Runnable() { @Override public void run() {
            try { a.end(svc.tool(n, call.optJSONObject("arguments")), null); } catch (Throwable e) { a.end(null, e instanceof Exception ? (Exception) e : new Exception(e.toString())); }
        } });
    }

    private void inform(final String t, final Commands.Cmd cmd, int info) {
        final Act a = new Act(false, info, cmd.type == Commands.Type.WEATHER ? new String[]{"self.weather.get"} : cmd.type == Commands.Type.INFO ? new String[]{"self.web.search"} : new String[0]);
        act = a;
        L.i("Loa lấy sẵn câu trả lời, để trợ lý nói");
        toolRun.execute(new Runnable() { @Override public void run() {
            try { a.end(svc.quietly(t, cmd), null); }
            catch (Throwable e) { L.i("Không làm được: " + e.getMessage()); a.end(null, e instanceof Exception ? (Exception) e : new Exception(e.toString())); }
        } });
    }

    private void begin(final String t, final Commands.Cmd cmd) {
        final Act a = new Act(true);
        act = a;
        endAfter = true;                                        // trợ lý báo xong thì thôi nghe, để nhạc phát
        L.i("Loa tự làm, để trợ lý báo");
        toolRun.execute(new Runnable() { @Override public void run() {
            try { a.end(svc.quietly(t, cmd), null); return; }
            catch (Throwable e) { L.i("Không làm được: " + e.getMessage()); a.end(null, e instanceof Exception ? (Exception) e : new Exception(e.toString())); }
            try { Thread.sleep(4000); } catch (InterruptedException ignored) { }
            if (!a.claimed) svc.sayAsync(a.err instanceof Activation.NeedKey ? a.err.getMessage() : "Không mở được bài này. " + String.valueOf(a.err.getMessage()).replaceAll("https?://\\S+", ""));
        } });
    }
    private boolean working(long now) { return toolsOn.get() > 0 || toolAt > 0 && now - toolAt < TOOL_WAIT_MS; }
    private int noAnswer;
    static final int NO_GAP_MS = 8000;                          // 8 giây liền không ngừng lấy một nhịp: tiếng ồn, không phải người nói
    private volatile boolean userStop;
    // Từ đánh thức qua máy chủ Xiaozhi (như R1BOX): gửi câu nói, máy chủ nhận dạng, không có từ đánh thức thì hủy
    private volatile boolean passive, suppress;
    private volatile String passiveWords = "", passiveRest = "";
    private volatile int passiveResult;           // người dùng bấm dừng: chỉ xóa khi bắt đầu phiên mới
    private volatile String sessionId = "";
    private volatile long lastActivity;
    private volatile AudioTrack track;
    private OpusDecoder decoder;
    private final StringBuffer answer = new StringBuffer();   // ghi từ luồng WebSocket
    private volatile boolean preparing;
    private final Object sessionLock = new Object();
    private final Object audioLock = new Object();
    private volatile int micRate = 16000;
    private volatile int connGen = 0;          // mỗi kết nối một số; bỏ qua tín hiệu đến muộn từ kết nối cũ

    public Xiaozhi(TroLyService svc, Cfg cfg) {
        this.svc = svc;
        this.cfg = cfg;
        Tls.install();
        OkHttpClient.Builder b = new OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(0, TimeUnit.SECONDS)
                .pingInterval(20, TimeUnit.SECONDS);
        if (Tls.socketFactory != null) b.sslSocketFactory(Tls.socketFactory, Tls.trustManager);
        http = b.build();
        android.content.SharedPreferences sp = svc.getSharedPreferences("xz", Context.MODE_PRIVATE);
        String mac = sp.getString("mac", "");
        if (mac.isEmpty()) {
            mac = realMac(svc);
            if (mac == null) {
                Random r = new Random();
                mac = String.format(Locale.US, "02:%02x:%02x:%02x:%02x:%02x",
                        r.nextInt(256), r.nextInt(256), r.nextInt(256), r.nextInt(256), r.nextInt(256));
            }
            sp.edit().putString("mac", mac).apply();
        }
        String uuid = sp.getString("uuid", "");
        if (uuid.isEmpty()) { uuid = UUID.randomUUID().toString(); sp.edit().putString("uuid", uuid).apply(); }
        deviceId = mac;
        clientId = uuid;
    }

    private static String realMac(Context c) {
        try {
            WifiInfo wi = ((WifiManager) c.getSystemService(Context.WIFI_SERVICE)).getConnectionInfo();
            String m = wi == null ? null : wi.getMacAddress();
            if (m != null && m.matches("([0-9a-fA-F]{2}:){5}[0-9a-fA-F]{2}") && !m.equals("02:00:00:00:00:00")) {
                return m.toLowerCase(Locale.US);
            }
        } catch (Exception ignored) { }
        return null;
    }

    public String deviceId() { return deviceId; }
    public boolean isActive() { return active; }
    public boolean isSpeaking() { return active && speaking; }
    /** Phiên đang nối với máy chủ (đang nghe, đang nghĩ hoặc đang nói). */
    boolean isOpen() { return active && !closed; }
    /** Tiếng trợ lý còn đang phát ra loa. */
    boolean voiceOn() { return active && (speaking || System.currentTimeMillis() < drainUntil); }
    public boolean isReady() { return wsUrl != null && activationCode.isEmpty(); }

    // ------------------------------------------------------------------ OTA / kích hoạt

    private Request.Builder otaRequest(String url) {
        return new Request.Builder().url(url)
                .header("Activation-Version", "1")
                .header("Device-Id", deviceId)
                .header("Client-Id", clientId)
                .header("User-Agent", BOARD + "/" + APP_VERSION)
                .header("Accept-Language", "vi-VN")
                .header("Content-Type", "application/json");
    }

    private String systemInfo() throws Exception {
        JSONObject app = new JSONObject().put("name", "xiaozhi").put("version", APP_VERSION)
                .put("compile_time", "2026-01-01T00:00:00Z").put("idf_version", "android-5.1")
                .put("elf_sha256", "0000000000000000000000000000000000000000000000000000000000000000");
        JSONObject board = new JSONObject().put("type", BOARD).put("name", BOARD)
                .put("ip", Net.ip()).put("mac", deviceId);
        return new JSONObject()
                .put("version", 2).put("language", "vi-VN").put("flash_size", 4 * 1024 * 1024)
                .put("minimum_free_heap_size", "100000").put("mac_address", deviceId).put("uuid", clientId)
                .put("chip_model_name", "rk3229").put("application", app)
                .put("partition_table", new org.json.JSONArray())
                .put("ota", new JSONObject().put("label", "factory"))
                .put("board", board).toString();
    }

    /** Hỏi máy chủ OTA: lấy địa chỉ WebSocket, token, mã kích hoạt (nếu có). */
    public synchronized void checkVersion() throws Exception {
        String url = cfg.s("xzOtaUrl");
        Request req = otaRequest(url)
                .post(RequestBody.create(MediaType.parse("application/json"), systemInfo())).build();
        Response r = http.newCall(req).execute();
        String body = r.body() != null ? r.body().string() : "";
        r.close();
        if (r.code() != 200) throw new Exception("OTA lỗi " + r.code() + ": " + body);
        JSONObject o = new JSONObject(body);
        JSONObject act = o.optJSONObject("activation");
        activationCode = act != null ? act.optString("code", "") : "";
        activationChallenge = act != null ? act.optString("challenge", "") : "";
        JSONObject w = o.optJSONObject("websocket");
        if (w != null) {
            wsUrl = w.optString("url", null);
            wsToken = w.optString("token", "");
        } else if (o.has("mqtt")) {
            throw new Exception("Máy chủ chỉ trả cấu hình MQTT, app này mới hỗ trợ WebSocket");
        }
        L.i("OTA: websocket=" + wsUrl + (activationCode.isEmpty() ? "" : ", mã kích hoạt=" + activationCode));
    }

    /** POST /activate. Trả về mã HTTP (200 = xong, 202 = đang chờ người dùng nhập mã). */
    private int activate() throws Exception {
        String url = cfg.s("xzOtaUrl");
        url += url.endsWith("/") ? "activate" : "/activate";
        Response r = http.newCall(otaRequest(url)
                .post(RequestBody.create(MediaType.parse("application/json"), "{}")).build()).execute();
        int code = r.code();
        r.close();
        return code;
    }

    /** Chạy nền: lấy cấu hình và chờ kích hoạt, đọc mã kích hoạt qua loa. */
    public void prepareAsync() {
        if (preparing) return;
        preparing = true;
        new Thread(new Runnable() {
            @Override public void run() {
                try { prepareBlocking(); } finally { preparing = false; }
            }
        }, "xz-prepare").start();
    }

    private void prepareBlocking() {
        int spoken = 0;
        long lastSpoken = 0;
        int failDelay = 5000;
        while (svc.isXiaozhiMode()) {
            try {
                status = "đang kết nối máy chủ";
                checkVersion();
                failDelay = 5000;
                if (activationCode.isEmpty() && wsUrl != null) {
                    status = "sẵn sàng";
                    return;
                }
                if (wsUrl == null && activationCode.isEmpty()) throw new Exception("Máy chủ không trả cấu hình WebSocket");
                status = "chờ kích hoạt — mã " + activationCode;
                if (spoken < 5 && System.currentTimeMillis() - lastSpoken > 60000) {
                    spoken++;
                    lastSpoken = System.currentTimeMillis();
                    svc.sayAsync("Để dùng trợ lý Xiaozhi, hãy vào trang xiaozhi chấm mi, thêm thiết bị và nhập mã: "
                            + spell(activationCode));
                }
                if (activationChallenge.isEmpty()) {          // máy chủ không dùng /activate: hỏi lại OTA sau ít giây
                    Thread.sleep(8000);
                    checkVersion();
                    if (activationCode.isEmpty()) announceActivated();
                    continue;
                }
                for (int i = 0; i < 10 && svc.isXiaozhiMode(); i++) {
                    int code = activate();
                    if (code == 200) { announceActivated(); break; }
                    Thread.sleep(code == 202 ? 3000 : 6000);
                }
            } catch (Exception e) {
                status = "lỗi kết nối máy chủ: " + e.getMessage();
                L.e("Xiaozhi OTA", e);
                try { Thread.sleep(failDelay); } catch (InterruptedException ignored) { }
                failDelay = Math.min(failDelay * 2, 120000);
            }
        }
    }

    private void announceActivated() {
        L.i("Kích hoạt thành công");
        svc.sayAsync("Kích hoạt thành công. Bấm nút nghe trên trang web để nói chuyện.");
    }

    private static String spell(String code) {
        StringBuilder sb = new StringBuilder();
        for (char c : code.toCharArray()) sb.append(c).append(", ");
        return sb.toString();
    }

    // ------------------------------------------------------------------ Phiên hội thoại

    /** Kết thúc phiên ngay (nút dừng): bảo máy chủ thôi nói rồi đóng kết nối. */
    public void endSession() {
        userStop = true;                          // kể cả khi phiên đang kết nối dở
        if (!active) return;
        try { send(new JSONObject().put("session_id", sessionId).put("type", "abort").put("reason", "user_stop")); }
        catch (Exception ignored) { }
        L.i("Người dùng dừng phiên Xiaozhi");
        closed = true;
        stopTrack();
    }

    /** Người dùng bấm "Nghe" giữa phiên: ngắt lời trợ lý và nghe tiếp. */
    public void bargeIn() { bargeIn = true; }

    /**
     * Chạy một phiên hội thoại, chặn đến khi kết thúc.
     * @param text null = nghe từ mic; khác null = gửi câu chữ này thay cho giọng nói.
     * @return các câu trợ lý đã nói.
     */
    public String runSession(String text) {
        synchronized (sessionLock) { return runSessionLocked(text); }
    }

    private String runSessionLocked(String text) {
        userStop = false;
        bye = false;
        finish = false;
        endAfter = false;
        boolean talked = false;
        answer.setLength(0);
        typed = text != null;
        captionReset();
        AudioRecord ar = null;
        short[] spoken = null;
        try {
            if (!isReady()) {
                checkVersion();
                if (!activationCode.isEmpty()) {
                    prepareAsync();
                    String msg = "Loa chưa được kích hoạt. Vào trang xiaozhi chấm mi và nhập mã: " + spell(activationCode);
                    if (text == null) svc.sayAsync(msg);
                    return msg;
                }
            }
            if (wsUrl == null) throw new Exception("Chưa có địa chỉ WebSocket");
            active = true;
            svc.player.duck(true);
            micRate = 16000;
            if (text == null) {
                ar = svc.mic.openAt(16000);
                if (ar == null) { micRate = 48000; ar = svc.mic.openAt(48000); }
                if (ar == null) throw new Exception("Không mở được mic ở 16000 hoặc 48000 Hz");
            } else {
                // Máy chủ Xiaozhi chính thức không nhận câu hỏi dạng chữ: đọc câu thành giọng nói rồi gửi như khi nói
                status = "đang chuyển câu chữ thành giọng nói";
                try { spoken = svc.speaker.textToPcm16k(text); }
                catch (Exception e) {
                    L.e("Không chuyển được câu chữ thành giọng nói", e);
                    return "Chế độ Xiaozhi chỉ nhận câu hỏi bằng giọng nói, và loa không tạo được giọng đọc cho câu bạn gõ "
                         + "(Google TTS lỗi). Hãy bấm nút Nghe rồi nói.";
                }
            }
            boolean linked;
            if (text == null) {
                java.util.concurrent.Future<Boolean> f = takePreconnect();
                if (f == null) f = connectAsync();
                svc.speaker.wakeSound();                          // âm báo phát ngay trong lúc nối, không đợi nối xong
                linked = ok(f) && !closed;
                if (!linked && !userStop) linked = connectNow();  // kết nối trước đã hỏng / bị máy chủ đóng: nối lại
            } else linked = connectNow();
            if (!linked) {
                if (userStop) return "";
                if (text == null) svc.sayAsync("Không kết nối được máy chủ Xiaozhi.");
                return "Không kết nối được máy chủ Xiaozhi";
            }
            if (text != null) {
                sendSpeech(spoken);
                waitForReply(30000);
            } else {
                streamMic(ar, micRate, false);
                settle();
                talked = true;
                // Máy chủ Xiaozhi hay tự đóng kết nối ngay sau câu trả lời: nối lại để nghe tiếp câu sau,
                // như trò chuyện liên tục (im lặng 8 giây, hoặc bấm dừng, thì thôi).
                // Mất kết nối khi chưa kịp trả lời (mạng chập chờn, máy chủ đóng ngang) thì nối lại tối đa 2 lần liền, không bỏ cuộc trò chuyện.
                int lost = 0;
                for (int k = 0; k < MAX_FOLLOW_UPS && closed && !idleEnded && !userStop && !bye && !finish && !endAfter; k++) {
                    if ((replied || localReplied) && !cfg.b("xzFollow")) {      // người dùng chọn: mỗi câu phải gọi lại
                        if (localReplied) { Thread.sleep(150); long u = System.currentTimeMillis() + 60000; while (!userStop && svc.speakingLocal() && System.currentTimeMillis() < u) Thread.sleep(60); }
                        break;
                    }
                    if (replied || localReplied) lost = 0;
                    else {
                        if (++lost > 2) break;
                        L.i("Mất kết nối giữa cuộc trò chuyện: nối lại lần " + lost);
                        Thread.sleep(400);
                    }
                    if (localReplied || svc.speakingLocal()) {                           // đợi loa nói xong câu tự trả lời rồi mới nghe tiếp (không tự nghe mình)
                        long until = System.currentTimeMillis() + 60000;
                        Thread.sleep(150);
                        while (!userStop && svc.speakingLocal() && System.currentTimeMillis() < until) Thread.sleep(60);
                        if (userStop || finish || bye) break;
                    }
                    if (lost == 0) L.i("Máy chủ đóng phiên sau câu trả lời: nối lại để nghe tiếp");
                    closeWs();
                    java.util.concurrent.Future<Boolean> f = connectAsync();   // nối lại trong lúc loa nói nốt đoạn cuối
                    drain();
                    if (!ok(f)) { if (userStop) break; closed = true; continue; }
                    streamMic(ar, micRate, true);
                    settle();
                }
            }
        } catch (Exception e) {
            L.e("Xiaozhi", e);
            status = "lỗi: " + e.getMessage();
            if (text == null) svc.sayAsync("Có lỗi khi kết nối trợ lý Xiaozhi. Hãy xem nhật ký trên trang web.");
        } finally {
            if (ar != null) { try { ar.stop(); } catch (Exception ignored) { } ar.release(); }
            drain();
            reveal(true);                                        // câu cuối ("tạm biệt…") nói hết rồi mới đóng, không cụt đuôi
            close();
            active = false;
            svc.player.duck(false);
            if (isReady()) status = "sẵn sàng";
        }
        if (talked && !userStop && !(finish && svc.speakingLocal())) {   // loa sắp tự nói "đã mở bài…": khỏi phát âm kết thúc đè lên
                                                              // hết hội thoại (chào tạm biệt / im lặng): âm báo kết thúc
            if (bye) L.i("Đã chào tạm biệt: kết thúc hội thoại");
            svc.speaker.endSound();
        }
        return answer.toString().trim();
    }

    // ---- nối trước: vừa có dấu hiệu gọi "loa ơi" / bấm nút là nối ngay, song song với âm báo và mở mic
    private final java.util.concurrent.ExecutorService conn = java.util.concurrent.Executors.newSingleThreadExecutor();
    private java.util.concurrent.Future<Boolean> pre;
    private long preAt;

    private java.util.concurrent.Future<Boolean> connectAsync() {
        return conn.submit(new java.util.concurrent.Callable<Boolean>() { @Override public Boolean call() throws Exception { return connect(); } });
    }

    /** Nối sẵn máy chủ, chưa mở phiên. true nếu bắt đầu nối. */
    synchronized boolean preconnect() {
        if (active || pre != null || !isReady() || wsUrl == null) return false;
        userStop = false;
        micRate = 16000;
        preAt = System.currentTimeMillis();
        pre = connectAsync();
        return true;
    }

    /** Hóa ra không ai gọi: bỏ kết nối vừa nối trước. */
    synchronized void cancelPreconnect() {
        if (pre == null) return;
        pre = null;
        conn.submit(new Runnable() { @Override public void run() { if (!active) { close(); status = "sẵn sàng"; } } });
    }

    private synchronized java.util.concurrent.Future<Boolean> takePreconnect() {
        java.util.concurrent.Future<Boolean> f = pre;
        pre = null;
        return f != null && micRate == 16000 && System.currentTimeMillis() - preAt < 8000 ? f : null;
    }

    private static boolean ok(java.util.concurrent.Future<Boolean> f) {
        try { return f.get(25, TimeUnit.SECONDS); } catch (Exception e) { return false; }
    }

    private volatile boolean deciding;
    /** Vòng nghe vừa dừng: đợi biết chắc câu vừa nghe là việc gì, việc trợ lý nhờ đã xong chưa, rồi mới xét có nghe tiếp không. */
    private void settle() throws InterruptedException {
        for (int i = 0; i < 1500 && (deciding || toolsOn.get() > 0) && !userStop; i++) Thread.sleep(20);
    }

    /** Nối ngay và chờ. Mọi lần nối đều qua một luồng để không giẫm lên nhau. */
    private boolean connectNow() { return ok(connectAsync()); }

    private boolean connect() throws Exception {
        lastTurn = Net.up();
        int gen = ++connGen;                 // từ đây mọi tín hiệu của kết nối cũ bị bỏ qua
        closed = false;
        replied = false;
        localReplied = false;
        idleEnded = false;
        speaking = false;
        listening = false;
        awaitingReply = false;
        taken = false;
        toolsOn.set(0);
        toolAt = 0;
        act = null;
        bargeIn = false;
        suppress = false;
        helloLatch = new CountDownLatch(1);
        Request req = new Request.Builder().url(wsUrl)
                .header("Authorization", "Bearer " + (wsToken == null ? "" : wsToken))
                .header("Protocol-Version", "1")
                .header("Device-Id", deviceId)
                .header("Client-Id", clientId)
                .build();
        status = "đang kết nối";
        WebSocket old = ws;
        if (old != null) old.cancel();         // kết nối nối trước đã quá hạn
        ws = http.newWebSocket(req, new Conn(gen));
        if (!helloLatch.await(10, TimeUnit.SECONDS) || closed) {
            if (!userStop) L.i("Không nhận được hello từ máy chủ Xiaozhi");
            return false;
        }
        return !userStop;
    }

    private void send(JSONObject o) {
        WebSocket w = ws;
        if (w != null) w.send(o.toString());
    }

    private void close() {
        closeWs();
        stopTrack();
    }

    private void closeWs() {
        WebSocket w = ws;
        ws = null;
        if (w != null) try { w.close(1000, "bye"); } catch (Exception ignored) { }
        closed = true;
    }

    /** Lúc phần âm thanh còn trong bộ đệm phát xong (tính khi máy chủ báo nói xong). */
    private volatile long drainUntil = 0;
    private volatile long stopAt = 0, stopHead = 0;

    // ---- chữ hiện cùng lúc với tiếng: máy chủ gửi chữ TRƯỚC âm thanh của câu, giữ lại tới khi loa phát tới đúng chỗ đó
    private final java.util.ArrayDeque<Object[]> caps = new java.util.ArrayDeque<>();   // {chữ, vị trí mẫu âm thanh}
    private final StringBuilder shown = new StringBuilder();
    private int capTurn;
    private volatile boolean typed;                             // câu hỏi gõ trên trang: giữ nguyên chữ người dùng gõ

    private void captionReset() { synchronized (caps) { caps.clear(); shown.setLength(0); capTurn = svc.turn; } }

    /** Hiện các câu loa đã phát tới. all = hiện hết (nói xong, bị ngắt lời). */
    private void reveal(boolean all) {
        synchronized (caps) {
            while (!caps.isEmpty()) {
                if (!all && !due((Long) caps.peek()[1])) return;
                if (shown.length() > 0) shown.append(' ');
                shown.append(caps.poll()[0]);
                svc.showAnswer(capTurn, shown.toString());
            }
        }
    }

    private boolean due(long mark) {
        AudioTrack t = track;                                   // không giữ audioLock: playOpus giữ khóa đó trong lúc ghi
        try {
            if (!speaking) return System.currentTimeMillis() >= Math.min(drainUntil, stopAt + Math.max(0, mark - stopHead) * 1000 / downRate);
            return t != null && written > mark && t.getPlaybackHeadPosition() >= mark;
        } catch (RuntimeException e) { return false; }           // vừa đóng xong
    }

    private void drain() {
        while (!userStop && System.currentTimeMillis() < drainUntil) {
            reveal(false);
            try { Thread.sleep(20); } catch (InterruptedException e) { return; }
        }
    }

    /** Chờ trợ lý nói xong (dùng khi gửi câu chữ). */
    private void waitForReply(int maxMs) throws InterruptedException {
        long start = System.currentTimeMillis();
        boolean heard = false;
        while (!closed && !userStop && System.currentTimeMillis() - start < maxMs) {
            reveal(false);
            if (speaking) heard = true;
            if (heard && !speaking && System.currentTimeMillis() - lastActivity > 1500) break;
            Thread.sleep(100);
        }
        if (!heard) L.i("Máy chủ Xiaozhi không trả lời câu đã gửi");
    }

    /**
     * Nghe từ đánh thức nhờ máy chủ Xiaozhi: gửi câu vừa nói (PCM 16 kHz) lên, xem chữ nhận dạng có từ đánh thức không.
     * @return 0 = không có từ đánh thức · 1 = chỉ gọi tên (cần nghe tiếp câu lệnh) · 2 = có cả câu lệnh, đã trả lời xong
     */
    public int runPassive(short[] pcm, String wakeWords) {
        synchronized (sessionLock) {
            userStop = false;
            passive = true;
            passiveWords = wakeWords;
            passiveResult = 0;
            passiveRest = "";
            answer.setLength(0);
            typed = false;
            captionReset();
            try {
                if (!isReady()) return 0;
                active = true;
                micRate = 16000;
                if (!connectNow()) return 0;
                sendSpeech(pcm);
                long t0 = System.currentTimeMillis();
                while (passiveResult == 0 && !closed && !userStop && System.currentTimeMillis() - t0 < 8000) Thread.sleep(50);
                if (passiveResult != 1) return 0;
                if (passiveRest.length() < 2) return 1;
                waitForReply(30000);
                return 2;
            } catch (Exception e) {
                L.e("Từ đánh thức qua Xiaozhi", e);
                return 0;
            } finally {
                passive = false;
                drain();
                reveal(true);
                close();
                active = false;
                if (isReady()) status = "sẵn sàng";
            }
        }
    }

    private void abortQuiet() {
        suppress = true;
        try { send(new JSONObject().put("session_id", sessionId).put("type", "abort").put("reason", "no_wake_word")); }
        catch (Exception ignored) { }
        closed = true;
    }

    /** Gửi một đoạn giọng nói có sẵn (PCM 16 kHz) như khi người dùng nói, rồi báo đã nói xong. */
    private void sendSpeech(short[] pcm) throws Exception {
        OpusEncoder enc = new OpusEncoder(16000, 1, OpusApplication.OPUS_APPLICATION_VOIP);
        enc.setBitrate(24000);
        enc.setComplexity(3);
        enc.setSignalType(OpusSignal.OPUS_SIGNAL_VOICE);
        int frame = 16000 * FRAME_MS / 1000;
        int total = pcm.length + 16000 * 6 / 10;               // thêm 0,6 giây im lặng ở cuối
        short[] buf = new short[frame];
        byte[] out = new byte[1500];
        send(new JSONObject().put("session_id", sessionId).put("type", "listen").put("state", "start").put("mode", "manual"));
        listening = true;
        status = "đang gửi câu hỏi";
        for (int off = 0; off < total && !closed; off += frame) {
            for (int i = 0; i < frame; i++) buf[i] = off + i < pcm.length ? pcm[off + i] : 0;
            int n = enc.encode(buf, 0, frame, out, 0, out.length);
            WebSocket w = ws;
            if (w != null && n > 0) w.send(ByteString.of(out, 0, n));
            Thread.sleep(FRAME_MS / 2);                         // gửi nhanh gấp đôi thời gian thực
        }
        send(new JSONObject().put("session_id", sessionId).put("type", "listen").put("state", "stop"));
        listening = false;
        awaitingReply = true;
        lastActivity = System.currentTimeMillis();
    }

    private void startListening() {
        try {
            send(new JSONObject().put("session_id", sessionId).put("type", "listen")
                    .put("state", "start").put("mode", serverEnds ? "auto" : "manual"));
        } catch (Exception ignored) { }
        listening = true;
        awaitingReply = false;
        taken = false;
        act = null;
        mute = spoke = false;
        synchronized (ear) { earText = null; ear.reset(); }
        speechMs = 0;
        silenceAfterMs = 0;
        lastActivity = listenStart = lastGap = System.currentTimeMillis();
        status = "đang nghe";
    }

    // ---- nhờ dịch vụ nhận dạng của loa (Stt) nghe lại câu lệnh: chữ máy chủ Xiaozhi nghe ra hay sai tên bài, tên thiết bị
    private final java.io.ByteArrayOutputStream ear = new java.io.ByteArrayOutputStream();
    private volatile java.util.concurrent.Future<String> earText;
    private volatile int earRate = 16000;
    private final java.util.concurrent.ExecutorService earRun = java.util.concurrent.Executors.newCachedThreadPool();
    private boolean earOn() { return cfg.b("xzHear") && !typed && !passive && svc.stt.any(); }

    private void earAdd(short[] pcm, int n, int rate, boolean spoken) {
        synchronized (ear) {
            earRate = rate;
            int keep = rate * 2 * 6 / 10;                           // chưa nói gì: chỉ giữ 0,6 giây cuối
            if (!spoken && ear.size() > keep) { byte[] b = ear.toByteArray(); ear.reset(); ear.write(b, b.length - keep, keep); }
            if (ear.size() > rate * 2 * 15) return;
            for (int i = 0; i < n; i++) { ear.write(pcm[i]); ear.write(pcm[i] >> 8); }
        }
    }
    /** Gửi đi nghe lại. Vòng nghe và luồng WebSocket có thể cùng gọi: lấy tiếng và ghi earText phải liền một mạch. */
    private void earGo() {
        if (!earOn()) return;
        synchronized (ear) {
            if (earText != null) return;
            final byte[] b = ear.toByteArray();
            final int rate = earRate;
            ear.reset();
            if (b.length < rate * 2 * 4 / 10) return;
            earText = earRun.submit(new java.util.concurrent.Callable<String>() { @Override public String call() throws Exception {
                short[] s = TroLyService.wavTo16k(Mic.wav(b, rate));
                return svc.stt.transcribe(Mic.wav(Mic.toBytes(s, s.length), 16000));
            } });
        }
    }
    /** Chữ loa tự nghe được nếu kịp (đợi tối đa 1,8 giây, trợ lý lúc này cũng đang nghĩ), không thì chữ của máy chủ. */
    private String better(String t) {
        if (!earOn()) return t;
        earGo();
        java.util.concurrent.Future<String> f = earText;
        if (f == null) return t;
        try {
            String s = f.get(1800, TimeUnit.MILLISECONDS).trim();
            if (s.isEmpty() || Stt.madeUp(s)) return t;
            if (!Commands.norm(s).equals(Commands.norm(t))) L.i("Loa nghe lại: " + s + " (máy chủ nghe ra: " + t + ")");
            return s;
        } catch (java.util.concurrent.TimeoutException e) { L.i("Nghe lại không kịp, dùng chữ của máy chủ"); return t; }
        catch (Exception e) { Throwable c = e.getCause() == null ? e : e.getCause(); L.i("Nghe lại không được: " + c.getMessage()); return t; }
    }

    private int speechMs, silenceAfterMs;
    private long lastGap;                                       // lần cuối có chỗ ngừng giữa các chữ

    /** Người dùng đã nói xong (theo mic trên loa): báo máy chủ xử lý ngay, không chờ máy chủ tự nhận ra. */
    private void sendStopListening() {
        try { send(new JSONObject().put("session_id", sessionId).put("type", "listen").put("state", "stop")); }
        catch (Exception ignored) { }
        listening = false;
        awaitingReply = true;
        lastActivity = System.currentTimeMillis();
        status = "đang chờ trả lời";
        earGo();
    }

    /** Ghi mic, nén Opus, gửi lên máy chủ trong lúc nghe; tự kết thúc khi im lặng lâu. */
    private void streamMic(AudioRecord ar, int rate, boolean followUp) throws Exception {
        OpusEncoder enc = new OpusEncoder(rate, 1, OpusApplication.OPUS_APPLICATION_VOIP);
        enc.setBitrate(24000);
        enc.setComplexity(3);
        enc.setSignalType(OpusSignal.OPUS_SIGNAL_VOICE);
        int frame = rate * FRAME_MS / 1000;
        short[] pcm = new short[frame];
        byte[] out = new byte[1500];
        int vadMin = cfg.i("vadMin");
        if (followUp) svc.speaker.beep(true);              // nghe tiếp: tiếng bíp ngắn (lần đầu: âm báo đã phát trong lúc nối)
        try { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_AUDIO); } catch (Throwable ignored) { }
        boolean hear = earOn();
        Vad vad = new Vad(vadMin);
        String speed = cfg.s("speed");
        startListening();
        if (!followUp && svc.wakeAt > 0) L.i("Sẵn sàng nghe sau " + (System.currentTimeMillis() - svc.wakeAt) + " ms từ lúc gọi");
        svc.wakeAt = 0;
        try { ar.startRecording(); } catch (IllegalStateException ignored) { }
        if (followUp) for (int i = 0; i < 20; i++) {               // bỏ tiếng mic còn đọng từ lúc loa đang nói / đang nối lại
            long t = System.nanoTime();
            if (ar.read(pcm, 0, frame) <= 0 || System.nanoTime() - t > FRAME_MS * 500000L) break;
        }
        while (!closed && !userStop && !finish) {
                int got = 0;
                while (got < frame) {
                    int n = ar.read(pcm, got, frame - got);
                    if (n <= 0) throw new Exception("Mic trả về " + n);
                    got += n;
                }
                long now = System.currentTimeMillis();
                reveal(false);
                if (bargeIn) {
                    bargeIn = false;
                    reveal(true);
                    svc.speakingEnded();
                    if (speaking || awaitingReply) {
                        send(new JSONObject().put("session_id", sessionId).put("type", "abort").put("reason", "wake_word_detected"));
                        speaking = false;
                        stopTrack();
                    }
                    svc.speaker.beep(true);                       // bíp ngắn (âm báo dài trông như loa khởi động lại)
                    startListening();
                    continue;
                }
                if (svc.sayingNow() && !speaking) {                 // loa đang tự đọc bằng giọng Google: không gửi mic, đọc xong mới nghe lại từ đầu
                    listening = false;
                    lastActivity = now + 150;
                    continue;
                }
                if (toolsOn.get() > 0) lastActivity = now;
                Act ac = act;
                if (ac != null && ac.doneAt > 0 && awaitingReply && !speaking && toolsOn.get() == 0 && now - ac.doneAt > 7000 && now - lastActivity > 7000) {
                    if (ac.info > 0) { takeOver(ac, "Trợ lý không trả lời: loa tự đọc"); break; }
                    L.i("Trợ lý không báo gì: thôi đợi");
                    act = null;
                    if (ac.music) { finish = true; break; }
                    awaitingReply = false;
                }
                if (speaking || (awaitingReply || working(now)) && !listening) {       // đang nói / đang nghĩ: không gửi mic, chỉ canh "loa ơi" để ngắt lời
                    if (speaking) lastActivity = now;
                    if (!endAfter && toolsOn.get() == 0 && svc.heardWakeWhileSpeaking(pcm, frame, rate)) bargeIn = true;   // đang mở nhạc giúp: không nghe gì, chỉ nút bấm mới ngắt
                    if (speaking || now - lastActivity <= REPLY_TIMEOUT_MS) continue;
                }
                svc.speakingEnded();
                if (now - lastActivity > (awaitingReply ? REPLY_TIMEOUT_MS : IDLE_TIMEOUT_MS)) {
                    L.i(awaitingReply ? "Máy chủ không trả lời, kết thúc phiên" : "Im lặng, kết thúc phiên Xiaozhi");
                    if (awaitingReply && !taken && ++noAnswer >= 2 && !serverEnds) { serverEnds = true; L.i("Máy chủ không nghe ra câu nào: chuyển sang để máy chủ tự nhận lúc nói xong"); }
                    idleEnded = true;
                    break;
                }
                if (endAfter && !awaitingReply && now - lastActivity > 2500 && now > drainUntil) { L.i("Trợ lý đã mở nhạc xong: kết thúc phiên"); finish = true; break; }
                if (!listening) {
                    if (!awaitingReply && !endAfter && now - lastActivity > 150 && now > drainUntil) {   // trợ lý nói xong: nghe tiếp
                        if (!replied || cfg.b("xzFollow")) startListening();
                        else if (now - lastActivity > 1500) { finish = true; break; }      // đợi thêm: trợ lý có thể còn nói câu nữa
                    }
                    continue;
                }
                int lv = Mic.rms(pcm, frame);
                svc.mic.lastLevel = lv;
                int n = enc.encode(pcm, 0, frame, out, 0, out.length);
                WebSocket w = ws;
                if (w != null && n > 0) w.send(ByteString.of(out, 0, n));
                if (hear) earAdd(pcm, frame, rate, speechMs > 0);
                if (vad.speech(lv)) { lastActivity = lastVoice = now; speechMs += FRAME_MS; silenceAfterMs = 0; }
                else { lastGap = now; if (speechMs > 0) silenceAfterMs += FRAME_MS; }
                if (!awaitingReply && speechMs >= 240 && silenceAfterMs >= Vad.endSilence(speed, speechMs)) sendStopListening();
                else if (!awaitingReply && speechMs >= 400 && (now - listenStart > MAX_LISTEN_MS || now - lastGap > NO_GAP_MS)) {
                    L.i("Nghe quá lâu (xung quanh ồn): gửi phần đã nghe");   // trước đây nghe mãi tới khi tự phục hồi cắt phiên
                    sendStopListening();
                }
        }
    }

    private void sendHello(int micRate) throws Exception {
        send(new JSONObject().put("type", "hello").put("version", 1).put("transport", "websocket")
                .put("features", cfg.b("xzTools") ? new JSONObject().put("mcp", true) : new JSONObject())
                .put("audio_params", new JSONObject().put("format", "opus").put("sample_rate", micRate)
                        .put("channels", 1).put("frame_duration", FRAME_MS)));
    }

    // ------------------------------------------------------------------ Phát âm thanh

    private void startTrack(int rate) {
      synchronized (audioLock) {
        stopTrack();
        try {
            decoder = new OpusDecoder(rate, 1);
            int min = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
            track = new AudioTrack(AudioManager.STREAM_MUSIC, rate, AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, Math.max(min, rate * 2 / 1000 * bufMs), AudioTrack.MODE_STREAM);
            track.play();
            written = 0;
            drainUntil = 0;
        } catch (Exception e) { L.e("Không mở được loa phát", e); }
      }
    }

    private void stopTrack() {
      synchronized (audioLock) {
        if (track != null) {
            try { track.pause(); track.flush(); track.stop(); } catch (Exception ignored) { }
            track.release();
            track = null;
        }
      }
    }

    /**
     * Android chỉ bắt đầu phát khi bộ đệm đầy: bộ đệm dài bao nhiêu là câu trả lời trễ bấy nhiêu (trước đây ~0,5 giây).
     * Bắt đầu ngắn; mạng giật làm đứt tiếng thì câu sau tự dài ra.
     */
    private volatile int bufMs = 240;
    static final int BUF_MAX = 800;
    private volatile long written = 0;

    private final short[] pcmOut = new short[5760];
    private volatile int downRate = 24000;

    /** Tiếng đầu tiên của câu trả lời: ghi lại loa mất bao lâu. */
    private void firstSound() {
        long now = System.currentTimeMillis(), v = lastVoice;
        if (v == 0) return;
        lastVoice = 0;
        double total = (now + bufMs - v) / 1000.0;
        svc.latency = String.format(Locale.US, "%.1f giây từ lúc dứt lời", total);
        L.i("Phản hồi: " + svc.latency + (sttAt >= v ? String.format(Locale.US, " (nghe ra chữ %.1f, trợ lý nghĩ %.1f)", (sttAt - v) / 1000.0, (now - sttAt) / 1000.0) : ""));
    }

    private void playOpus(byte[] data) {
        synchronized (audioLock) {
            if (track == null) startTrack(downRate);
            if (track == null || decoder == null) return;
            try {
                int n = decoder.decode(data, 0, data.length, pcmOut, 0, pcmOut.length, false);
                if (n > 0) {
                    int rate = track.getSampleRate();
                    if (written > rate / 1000L * bufMs * 2 && bufMs < BUF_MAX && track.getPlaybackHeadPosition() >= written) {
                        bufMs = Math.min(BUF_MAX, bufMs * 8 / 5);
                        L.i("Tiếng bị đứt vì mạng chậm: câu sau đệm " + bufMs + " ms");
                    }
                    if (written == 0) firstSound();
                    track.write(pcmOut, 0, n);
                    written += n;
                }
            } catch (Exception e) { L.e("Giải mã Opus", e); }
        }
    }

    // ------------------------------------------------------------------ WebSocket

    /** Lắng nghe một kết nối. Tín hiệu từ kết nối cũ (đến muộn sau khi đã mở kết nối mới) bị bỏ qua. */
    private final class Conn extends WebSocketListener {
        private final int gen;
        Conn(int gen) { this.gen = gen; }
        private boolean current() { return gen == connGen; }

        @Override public void onOpen(WebSocket w, Response r) {
            if (!current()) { w.cancel(); return; }
            try { sendHello(micRate); } catch (Exception e) { L.e("hello", e); }
        }

        @Override public void onMessage(WebSocket w, String text) {
            if (!current()) return;
            try { onJson(new JSONObject(text)); } catch (Exception e) { L.i("JSON lạ: " + text); }
        }

        @Override public void onMessage(WebSocket w, ByteString bytes) {
            if (!current()) return;
            if (suppress) return;                         // phiên nghe từ đánh thức bị hủy: không phát
            if (mute) { lastActivity = System.currentTimeMillis(); return; }
            if (listening && !speaking) return;          // theo giao thức: đang nghe thì bỏ âm thanh tới
            lastActivity = System.currentTimeMillis();
            playOpus(bytes.toByteArray());
        }

        @Override public void onClosing(WebSocket w, int code, String reason) {
            try { w.close(1000, null); } catch (Exception ignored) { }
            if (!current()) return;
            closed = true;                               // máy chủ đóng kết nối: kết thúc phiên ngay
            L.i("Máy chủ Xiaozhi đóng kết nối (mã " + code + (reason == null || reason.isEmpty() ? "" : ", " + reason) + ")");
        }

        @Override public void onClosed(WebSocket w, int code, String reason) { if (current()) closed = true; }

        @Override public void onFailure(WebSocket w, Throwable t, Response r) {
            if (!current()) return;
            closed = true;
            L.e("WebSocket Xiaozhi" + (r != null ? " (HTTP " + r.code() + ")" : ""), t);
            CountDownLatch l = helloLatch;
            if (l != null) l.countDown();
        }
    }

    /** Máy chủ nghe ra câu t. Phải ghi rõ còn nghe tiếp hay không (finish / localReplied) TRƯỚC khi đặt closed. */
    private void heard(String t) {
        if (passive) {
            String rest = Commands.afterWakeWord(t, passiveWords);
            if (rest == null) { passiveResult = -1; abortQuiet(); return; }
            L.i("Máy chủ nghe thấy từ đánh thức: " + t);
            passiveRest = rest;
            passiveResult = 1;
            if (rest.length() < 2) { abortQuiet(); return; }   // chỉ gọi tên: loa bíp rồi nghe câu lệnh
            passive = false;                                   // có câu lệnh: để máy chủ trả lời
            t = rest;                                          // lệnh trên loa đọc phần sau từ đánh thức
        }
        if (t.trim().isEmpty()) {                    // máy chủ không nghe ra chữ nào: nghe lại
            if (awaitingReply) { awaitingReply = false; lastActivity = System.currentTimeMillis(); }
            return;
        }
        if (taken && !passive || speaking) { L.i("Bỏ qua câu nghe được lúc đang trả lời: " + t); return; }
        taken = true;
        noAnswer = 0;
        status = "đang chờ trả lời";
        listening = false;                                 // đã có câu lệnh: thôi gửi mic, lời nói thêm không thành lệnh mới
        L.i("Nghe được: " + t);
        sttAt = System.currentTimeMillis(); lastTurn = Net.up();
        awaitingReply = true;                      // trong lúc đợi nghe lại, vòng nghe không được mở mic cho câu mới
        lastActivity = sttAt;
        t = better(t);
        String call = Commands.afterWakeWord(t, svc.cfg.s("wakeWords"));
        if (call != null && call.length() < 2) {          // đang trò chuyện mà gọi "loa ơi": bíp rồi nghe câu mới, không kết thúc
            L.i("Gọi tên giữa cuộc trò chuyện: nghe câu mới");
            awaitingReply = true;                          // để vòng nghe bảo máy chủ thôi trả lời
            bargeIn = true;
            return;
        }
        if (Commands.isGoodbye(t)) bye = true;
        if (!typed) svc.newQuestion(t);
        captionReset();                           // câu trả lời mới (trước đây nối thêm vào câu trả lời của lượt trước)
        awaitingReply = true;
        lastActivity = System.currentTimeMillis();
        String home = svc.tryHome(t);             // "bật đèn phòng khách": Home Assistant làm, loa tự trả lời
        if (home != null && canInform(home.startsWith("Mình đã") ? 0 : 3)) {
            Act a = act = home.startsWith("Mình đã") ? new Act(false) : new Act(false, 3, "self.home.get_devices", "self.home.control");
            a.end(home, null);
            L.i("Loa đã làm, để trợ lý báo: " + home);
            return;
        }
        if (home != null) {
            try { send(new JSONObject().put("session_id", sessionId).put("type", "abort").put("reason", "home")); }
            catch (Exception ignored) { }
            svc.sayAnswer(home);
            localReplied = true;
            suppress = true;
            closed = true;
            return;
        }
        Commands.Cmd cmd = Commands.parse(t);
        // "tắt nhạc", "dừng": loa làm ngay, bảo máy chủ thôi trả lời và kết thúc phiên (trước đây phiên còn treo nghe tiếp,
        // đèn hiện hiệu ứng "đang nghĩ" trông như loa bị đơ)
        boolean quiet = cmd != null && (cmd.type == Commands.Type.STOP);
        boolean selfReply = cmd != null && (cmd.type == Commands.Type.VOLUME_SET || cmd.type == Commands.Type.VOLUME_UP
                || cmd.type == Commands.Type.VOLUME_DOWN || cmd.type == Commands.Type.VOLUME_GET || cmd.type == Commands.Type.LIGHT || cmd.type == Commands.Type.MODE
                || cmd.type == Commands.Type.TIMER || cmd.type == Commands.Type.FAV || cmd.type == Commands.Type.WEATHER
                || cmd.type == Commands.Type.INFO || cmd.type == Commands.Type.BT || cmd.type == Commands.Type.PLIST || cmd.type == Commands.Type.SEARCH
                || cmd.type == Commands.Type.AMBIENT || cmd.type == Commands.Type.CAL || cmd.type == Commands.Type.MAIL);
        if (cmd != null && cmd.type == Commands.Type.SEARCH && toolsWork && (cfg.b("oneVoice") || !svc.oa.usable())) return;      // trợ lý tự tìm bằng công cụ
        if (cmd != null && svc.canNarrate(cmd, t) && canTell()) { begin(t, cmd); return; }
        int info = cmd == null ? 0 : svc.canInform(cmd);
        if (info > 0 && canInform(info)) { inform(t, cmd, info); return; }
        boolean over = false;                              // loa tự làm, phiên này với máy chủ kết thúc
        if (cmd != null && (selfReply || quiet || cmd.type == Commands.Type.PLAY || cmd.type == Commands.Type.LYRIC || cmd.type == Commands.Type.MUSIC || cmd.type == Commands.Type.RADIO
                || cmd.type == Commands.Type.NEXT)) {
            // Lệnh nhạc: loa tự phát, bảo máy chủ Xiaozhi thôi trả lời và kết thúc phiên
            try { send(new JSONObject().put("session_id", sessionId).put("type", "abort").put("reason", "music")); }
            catch (Exception ignored) { }
            over = true;                                   // chưa đặt closed: vòng nghe mà thấy trước khi có finish thì tưởng rớt mạng, tự nối lại
        }
        String local = svc.localCommand(t, true); // âm lượng / dừng / nhạc / hẹn giờ / thời tiết xử lý ngay trên loa
        if (local != null && !local.isEmpty()) L.i("Loa trả lời: " + local);
        boolean still = cfg.b("oneVoice") && local != null && !local.contains("cần key") && (quiet || cmd.type == Commands.Type.NEXT || cmd.type == Commands.Type.VOLUME_SET || cmd.type == Commands.Type.VOLUME_UP
                || cmd.type == Commands.Type.VOLUME_DOWN || cmd.type == Commands.Type.LIGHT || cmd.type == Commands.Type.MODE);      // nghe / nhìn là biết ngay đã làm: khỏi đọc
        if (still) {
            svc.showAnswer(svc.turn, local);
            if (!quiet && cmd.type != Commands.Type.NEXT && !cfg.b("xzFollow")) svc.speaker.beep(true);
        } else if (local != null && !local.isEmpty() && (selfReply || quiet && svc.stopTalk(t) || cmd.type == Commands.Type.NEXT && svc.cfg.b("voiceDone"))) svc.sayAnswer(local);   // máy chủ đã thôi trả lời: loa tự xác nhận
        // Trả lời xong vẫn nghe tiếp (bản 2.5.3 tự trả lời xong là kết thúc phiên, trông như loa tắt luôn);
        // lệnh mở nhạc thì thôi, để nhạc phát.
        if (local != null && selfReply && cmd.type != Commands.Type.AMBIENT && !(cmd.type == Commands.Type.FAV && cmd.value == 2)
                && !(cmd.type == Commands.Type.PLIST && (cmd.value == 2 || cmd.value == 4))) localReplied = true;
        else if (over) finish = true;
        if (over) { suppress = true; closed = true; }
    }

    private void onJson(JSONObject o) {
        String type = o.optString("type");
        switch (type) {
            case "hello": {
                sessionId = o.optString("session_id", "");
                JSONObject ap = o.optJSONObject("audio_params");
                if (ap != null) downRate = ap.optInt("sample_rate", 24000);
                L.i("Xiaozhi đã kết nối (âm thanh trả về " + downRate + " Hz)");
                CountDownLatch l = helloLatch;
                if (l != null) l.countDown();
                break;
            }
            case "stt": {
                deciding = true;                                   // đang xem câu này là việc gì: vòng nghe không được tự nối lại
                try { heard(o.optString("text", "")); } finally { deciding = false; }
                break;
            }
            case "tts": {
                if (suppress) break;
                String st = o.optString("state");
                lastActivity = System.currentTimeMillis(); lastTurn = Net.up();
                if ("start".equals(st)) {
                    reveal(true);
                    speaking = true;
                    awaitingReply = false;
                    listening = false;
                    if (toolsOn.get() == 0) toolAt = 0;
                    mute = spoke = false;
                    status = "đang nói";
                    startTrack(downRate);
                } else if ("sentence_start".equals(st)) {
                    String t = o.optString("text", "");
                    if (LEAK.matcher(t).find()) { leak(t); break; }
                    mute = false;
                    spoke = true;
                    if (act != null && !act.claimed && !agrees(act, t)) { strikes++; takeOver(act, "Trợ lý tự đoán, không khớp số liệu của loa: " + t); break; }
                    answer.append(t).append(' ');
                    synchronized (caps) { caps.add(new Object[]{t, written}); }
                    L.i("Trợ lý: " + t);
                    if (act != null && !act.claimed && act.err == null && REFUSE.matcher(t).find()) { refused = true; L.i("Trợ lý không biết loa đã làm: lần sau loa tự báo"); }
                    if (Commands.assistantGoodbye(t)) bye = true;
                } else if ("stop".equals(st)) {
                    synchronized (audioLock) {
                        if (track != null) {
                            long left = 0;
                            stopHead = written;
                            try { stopHead = track.getPlaybackHeadPosition(); left = Math.max(0, written - stopHead) * 1000 / track.getSampleRate(); track.stop(); } catch (Exception ignored) { }
                            drainUntil = System.currentTimeMillis() + Math.min(3000, left) + 120;      // phát nốt phần còn trong bộ đệm
                        }
                    }
                    stopAt = System.currentTimeMillis();
                    speaking = false;
                    replied = true;
                    status = "chờ";
                    L.i("Trợ lý nói xong");
                    if (mute && !spoke && act != null) { mute = false; takeOver(act, "Trợ lý chỉ đọc tên công cụ: loa tự báo"); }
                    mute = false;
                }
                break;
            }
            case "mcp": {                                        // máy chủ hỏi / gọi việc trên loa
                if (suppress) break;                              // loa đã tự làm việc này rồi: đừng mở nhạc hai lần
                final JSONObject q = o.optJSONObject("payload");
                if (q == null || !cfg.b("xzTools")) break;
                final String sid = o.optString("session_id", sessionId);
                if ("tools/list".equals(q.optString("method"))) toolsListed = true;
                final boolean call = "tools/call".equals(q.optString("method"));
                final Act mine = act;
                final boolean same = call && mine != null && q.optJSONObject("params") != null && mine.fits(q.optJSONObject("params").optString("name"));
                if (same) { mine.claimed = true; strikes = 0; }
                final int myGen = connGen;
                if (call) { toolsWork = true; lastActivity = System.currentTimeMillis(); toolsOn.incrementAndGet(); listening = false; if (!speaking) status = "đang chờ trả lời"; }
                toolRun.execute(new Runnable() { @Override public void run() {
                    JSONObject r = Tools.handle(q, svc.updater == null ? "" : svc.updater.currentName(), new Tools.Do() { @Override public String run(String n, JSONObject a) throws Exception {
                        L.i("Trợ lý gọi việc trên loa: " + n + " " + a);
                        String t = same ? mine.get() : svc.tool(n, a);
                        L.i("Trả về trợ lý: " + (t != null && t.length() > 300 ? t.substring(0, 300) + "…" : t));
                        return t;
                    } });
                    if (call && myGen == connGen) { lastActivity = toolAt = System.currentTimeMillis(); toolsOn.decrementAndGet(); }
                    if (r == null || myGen != connGen) return;
                    try { send(new JSONObject().put("session_id", sid).put("type", "mcp").put("payload", r)); } catch (Exception e) { L.i("Trả lời công cụ: " + e.getMessage()); }
                } });
                break;
            }
            case "llm": lastActivity = System.currentTimeMillis(); break;   // cảm xúc cho màn hình: chỉ ghi nhận còn hoạt động
            case "system":
                if ("reboot".equals(o.optString("command"))) L.i("Máy chủ yêu cầu khởi động lại (bỏ qua)");
                break;
            case "alert":
                L.i("Thông báo từ máy chủ: " + o.optString("message"));
                break;
            default:
                L.i("Tin nhắn Xiaozhi: " + o.toString());
        }
    }
}
