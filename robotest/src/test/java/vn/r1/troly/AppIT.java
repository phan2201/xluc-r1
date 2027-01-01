package vn.r1.troly;

import static org.junit.Assert.*;


import android.content.SharedPreferences;
import android.os.Looper;
import io.github.jaredmdobson.concentus.OpusApplication;
import io.github.jaredmdobson.concentus.OpusDecoder;
import io.github.jaredmdobson.concentus.OpusEncoder;
import java.net.Proxy;
import java.net.ServerSocket;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;
import okhttp3.mockwebserver.Dispatcher;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import okio.ByteString;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.AfterClass;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAudioRecord;
import org.robolectric.shadows.ShadowMediaPlayer;

/**
 * Chạy toàn bộ dịch vụ của app (trang web, vòng nghe, Xiaozhi, Claude, AI miễn phí, phát nhạc)
 * trên thư viện Android thật (Robolectric), nối vào các máy chủ giả.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, manifest = Config.NONE)
public class AppIT {
    static MockWebServer mock;
    static String base;                                     // http://127.0.0.1:PORT
    static volatile Dispatcher route;                       // mỗi bài kiểm thử tự đặt
    static final List<RecordedRequest> seen = new CopyOnWriteArrayList<>();

    TroLyService svc;
    final OkHttpClient http = new OkHttpClient.Builder().proxy(Proxy.NO_PROXY)
            .readTimeout(90, TimeUnit.SECONDS).build();

    static volatile boolean ttsWorks = false;

    @BeforeClass public static void startMock() throws Exception {
        mock = new MockWebServer();
        mock.setDispatcher(new Dispatcher() {
            @Override public MockResponse dispatch(RecordedRequest r) throws InterruptedException {
                seen.add(r);
                if (r.getPath().startsWith("/tts") && !ttsWorks) return new MockResponse().setResponseCode(404);  // giọng đọc: luôn lỗi
                Dispatcher d = route;
                return d != null ? d.dispatch(r) : new MockResponse().setResponseCode(404);
            }
        });
        mock.start();
        base = "http://127.0.0.1:" + mock.getPort();
        System.setProperty("r1.claudeUrl", base + "/v1/messages");
        System.setProperty("r1.ttsHosts", base + "/tts?q=");
        System.setProperty("r1.azure", base + "/az");
        System.setProperty("r1.piped", base + "/piped");
        System.setProperty("r1.radioApi", base + "/radio");
        System.setProperty("r1.peek", "off");
        System.setProperty("r1.report", "");                       // không gửi mã giả lên bảng thật
        System.setProperty("r1.engine", "mp");                   // Robolectric giả lập MediaPlayer; ExoPlayer thử trên máy ảo Android 5.1
        System.setProperty("r1.ytOff", "1");                     // không gọi YouTube thật (đã có RealNetIT)
        System.setProperty("r1.nctApi", base + "/nct");
        System.setProperty("r1.watchdog", "off");
        System.setProperty("r1.keysvc", "off");                  // không bật trợ năng qua ADB khi kiểm thử
        System.setProperty("r1.ap", "off");                      // Robolectric không có WiFi thật
        System.setProperty("r1.airplay", "off");                 // bài riêng về AirPlay tự bật
        System.setProperty("r1.bing", base + "/bing"); System.setProperty("r1.thu", base + "/thu/");
        System.setProperty("r1.ddg", base + "/ddg");                // tự phục hồi sẽ tắt tiến trình kiểm thử
    }

    @AfterClass public static void stopMock() { try { mock.shutdown(); } catch (Exception ignored) { } }   // còn WebSocket mở: bỏ qua

    @Before public void setUp() {
        seen.clear();
        L.clear();
        route = null;
        ttsWorks = false;
        ShadowMediaPlayer.setMediaInfoProvider(ds -> new ShadowMediaPlayer.MediaInfo(600000, 0));
        ShadowAudioRecord.setSource(silence());
    }

    @After public void tearDown() {
        if (Boolean.getBoolean("r1.printLog")) System.out.println("\n===== Nhật ký app =====\n" + L.dump());
        if (svc != null) {
            prefs().edit().putString("mode", "claude").commit();   // dừng vòng kích hoạt Xiaozhi
            svc.onDestroy();
            svc = null;
        }
        sleep(300);
    }

    // ------------------------------------------------------------------ tiện ích

    static SharedPreferences prefs() { return RuntimeEnvironment.getApplication().getSharedPreferences("cfg", 0); }

    void start(String... kv) {
        SharedPreferences.Editor e = prefs().edit().clear();
        for (int i = 0; i < kv.length; i += 2) e.putString(kv[i], kv[i + 1]);
        e.commit();
        svc = Robolectric.buildService(TroLyService.class).create().get();
        waitFor("trang điều khiển chạy", () -> L.dump().contains("Trang điều khiển"), 5000);
    }

    static void sleep(long ms) { try { Thread.sleep(ms); } catch (InterruptedException ignored) { } }

    /** Đồng hồ giả lập của Android chạy thêm 100 ms (MediaPlayer giả cần vậy mới phát hết file). */
    static void tick() { org.robolectric.shadows.ShadowLooper.idleMainLooper(100, java.util.concurrent.TimeUnit.MILLISECONDS); }

    public interface Cond { boolean ok() throws Exception; }

    static void waitFor(String what, Cond c, long ms) {
        long end = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < end) {
            org.robolectric.shadows.ShadowLooper.idleMainLooper();
            try { if (c.ok()) return; } catch (Exception ignored) { }
            sleep(50);
        }
        fail("Hết thời gian chờ: " + what + "\n--- Nhật ký app ---\n" + L.dump());
    }

    String url(String path) { return "http://127.0.0.1:" + WebServer.port + path; }

    JSONObject get(String path) throws Exception {
        try (Response r = http.newCall(new Request.Builder().url(url(path)).build()).execute()) {
            return new JSONObject(r.body().string());
        }
    }

    JSONObject post(String path, String body) throws Exception {
        Request req = new Request.Builder().url(url(path))
                .post(RequestBody.create(MediaType.parse("application/json"), body)).build();
        try (Response r = http.newCall(req).execute()) { return new JSONObject(r.body().string()); }
    }

    static MockResponse json(Object o) {
        return new MockResponse().setHeader("Content-Type", "application/json").setBody(o.toString());
    }

    static List<RecordedRequest> seenPath(String prefix) {
        List<RecordedRequest> out = new CopyOnWriteArrayList<>();
        for (RecordedRequest r : seen) if (r.getPath().startsWith(prefix)) out.add(r);
        return out;
    }

    static ShadowAudioRecord.AudioRecordSource silence() { return tone(0, 0); }

    /** Mic giả: tiếng nói (sóng 300 Hz, lớn) trong speakMs đầu rồi im lặng; trả dữ liệu theo thời gian thực. */
    static ShadowAudioRecord.AudioRecordSource tone(final int speakMs, final int amp) {
        final long[] t0 = {0};
        final long[] samples = {0};
        return new ShadowAudioRecord.AudioRecordSource() {
            @Override public int readInShortArray(short[] a, int off, int n, boolean blocking) {
                if (t0[0] == 0) t0[0] = System.currentTimeMillis();
                sleep(Math.max(1, n * 1000L / 16000));
                long ms = samples[0] * 1000 / 16000;
                for (int i = 0; i < n; i++) {
                    a[off + i] = ms < speakMs ? (short) (amp * Math.sin(2 * Math.PI * 300 * (samples[0] + i) / 16000.0)) : 0;
                }
                samples[0] += n;
                return n;
            }
        };
    }

    // ------------------------------------------------------------------ 1. Trang web + cài đặt

    @Test public void webPageApiAndConfig() throws Exception {
        start("mode", "claude");
        try (Response r = http.newCall(new Request.Builder().url(url("/")).build()).execute()) {
            String html = r.body().string();
            assertEquals(200, r.code());
            assertTrue(html.contains("XLUC R1"));
            assertTrue(html.contains("Máy chủ nhạc"));
            assertTrue(html.contains("id=\"tab-music\"") && html.contains("id=\"tab-sleep\"") && html.contains("id=\"tab-cal\"") && html.contains("id=\"p-log\""));   // giao diện mới: đủ thẻ
            assertTrue(html.trim().endsWith("</html>"));                                 // nhúng đủ, không bị cắt
        }
        JSONObject st = get("/api/status");
        assertEquals(svc.status().getString("version"), st.getString("version"));
        assertEquals("claude", st.getString("mode"));

        JSONObject c = post("/api/config", "{\"claudeKey\":\"sk-ant-test-123456\",\"effort\":\"medium\"}");
        assertEquals("****3456", c.getString("claudeKey"));
        assertEquals("medium", c.getString("effort"));
        post("/api/config", "{\"claudeKey\":\"****3456\"}");                     // giá trị bị che: giữ nguyên
        assertEquals("sk-ant-test-123456", svc.cfg.s("claudeKey"));

        JSONObject bad = post("/api/ask", "đây không phải JSON {");
        assertFalse(bad.getBoolean("ok"));
        assertTrue(bad.getString("error").contains("Hãy nhập câu hỏi"));
        assertFalse(get("/api/khongco").getBoolean("ok"));
        assertFalse(post("/api/say", "{\"text\":\"\"}").getBoolean("ok"));
        assertFalse(post("/api/led", "{\"code\":\"đỏ\"}").getBoolean("ok"));          // mã đèn phải là số
        assertTrue(post("/api/led", "{\"code\":\"505,309,503\"}").getBoolean("ok"));
        JSONObject c2 = get("/api/config");
        assertEquals("vosk", c2.getString("wakeEngine"));
        assertEquals("501", c2.getString("ledListening"));
    }

    @Test public void webPortFallbackWhen8080Busy() throws Exception {
        try (ServerSocket busy = new ServerSocket(8080)) {
            start("mode", "claude");
            assertEquals(8081, WebServer.port);
            assertTrue(L.dump().contains("chuyển sang cổng 8081"));
            assertEquals("claude", get("/api/status").getString("mode"));
        }
    }

    // ------------------------------------------------------------------ 2. Claude

    @Test public void claudeAskWithPauseTurnRefusalAndRetry() throws Exception {
        final AtomicInteger n = new AtomicInteger();
        route = new Dispatcher() {
            @Override public MockResponse dispatch(RecordedRequest r) {
                if (!r.getPath().equals("/v1/messages")) return new MockResponse().setResponseCode(404);
                try {
                    JSONObject b = new JSONObject(r.getBody().clone().readUtf8());
                    int k = n.incrementAndGet();
                    int msgs = b.getJSONArray("messages").length();
                    if (k == 1) return json(new JSONObject().put("stop_reason", "pause_turn").put("content",
                            new JSONArray().put(new JSONObject().put("type", "text").put("text", "Hà Nội "))));
                    if (k == 2) return json(new JSONObject().put("stop_reason", "end_turn").put("content",
                            new JSONArray().put(new JSONObject().put("type", "thinking").put("thinking", ""))
                                    .put(new JSONObject().put("type", "text").put("text", "hôm nay **nắng**."))));
                    if (k == 3) return json(new JSONObject().put("stop_reason", "refusal").put("content", new JSONArray()));
                    if (k == 4 && msgs > 1) return new MockResponse().setResponseCode(400).setBody("{\"error\":\"bad history\"}");
                    return json(new JSONObject().put("stop_reason", "end_turn").put("content",
                            new JSONArray().put(new JSONObject().put("type", "text").put("text", "Ok " + msgs))));
                } catch (Exception e) { return new MockResponse().setResponseCode(500); }
            }
        };
        start("mode", "claude", "claudeKey", "sk-ant-x");

        assertEquals("Hà Nội hôm nay **nắng**.", post("/api/ask", "{\"text\":\"Giá vàng Hà Nội\"}").getString("answer"));
        List<RecordedRequest> reqs = seenPath("/v1/messages");
        assertEquals(2, reqs.size());
        RecordedRequest r1 = reqs.get(0);
        assertEquals("sk-ant-x", r1.getHeader("x-api-key"));
        assertEquals("2026-10-21", r1.getHeader("anthropic-version"));
        assertEquals("server-side-fallback-2026-07-01", r1.getHeader("anthropic-beta"));
        JSONObject b1 = new JSONObject(r1.getBody().clone().readUtf8());
        assertEquals("claude-opus-5-5", b1.getString("model"));
        assertEquals("default", b1.getString("fallbacks"));
        assertEquals("low", b1.getJSONObject("output_config").getString("effort"));
        assertEquals("web_search", b1.getJSONArray("tools").getJSONObject(0).getString("name"));
        assertTrue("mặc định loa tự tìm, không dùng loại tính phí", b1.getJSONArray("tools").getJSONObject(0).has("input_schema"));
        assertFalse(b1.has("temperature"));
        JSONArray q1 = b1.getJSONArray("messages").getJSONObject(0).getJSONArray("content");
        assertTrue(q1.getJSONObject(0).getString("text").startsWith("[Lúc hỏi: "));
        assertEquals("Giá vàng Hà Nội", q1.getJSONObject(1).getString("text"));
        assertFalse("giờ không được nằm trong lời dặn", b1.getString("system").matches("(?s).*\\d\\d:\\d\\d.*"));
        assertEquals(2, new JSONObject(reqs.get(1).getBody().clone().readUtf8()).getJSONArray("messages").length());

        assertEquals("Xin lỗi, mình không thể trả lời câu này.", post("/api/ask", "{\"text\":\"câu bị từ chối\"}").getString("answer"));
        // Lỗi 400 khi có lịch sử: làm mới hội thoại và hỏi lại chỉ với câu hiện tại
        assertEquals("Ok 1", post("/api/ask", "{\"text\":\"câu tiếp\"}").getString("answer"));
        assertTrue(L.dump().contains("làm mới hội thoại"));

        // Model không hỗ trợ dự phòng: không gửi fallbacks
        post("/api/config", "{\"claudeModel\":\"claude-haiku-5-5\"}");
        seen.clear();
        post("/api/ask", "{\"text\":\"xin chào\"}");
        RecordedRequest rh = seenPath("/v1/messages").get(0);
        assertNull(rh.getHeader("anthropic-beta"));
        assertFalse(new JSONObject(rh.getBody().clone().readUtf8()).has("fallbacks"));
    }

    /** Tìm web miễn phí qua công cụ, phần đầu cuộc trò chuyện không đổi, đếm tiền và chặn khi chạm giới hạn. */
    @Test public void claudeFreeSearchKeepsPrefixAndStopsAtBudget() throws Exception {
        final AtomicInteger n = new AtomicInteger();
        route = new Dispatcher() {
            @Override public MockResponse dispatch(RecordedRequest r) {
                try {
                    if (r.getPath().startsWith("/ddg")) return new MockResponse().setBody("<a class=\"result__a\" href=\"https://a.vn/\">Giá vàng hôm nay</a>"
                            + "<a class=\"result__snippet\" href=\"x\">SJC 150 triệu</a>");
                    if (!r.getPath().equals("/v1/messages")) return new MockResponse().setResponseCode(404);
                    JSONObject u = new JSONObject().put("input_tokens", 100000).put("output_tokens", 10000);
                    if (n.incrementAndGet() == 1) return json(new JSONObject().put("model", "claude-haiku-5-5").put("stop_reason", "tool_use").put("usage", u).put("content", new JSONArray()
                            .put(new JSONObject().put("type", "thinking").put("thinking", "").put("signature", "sig"))
                            .put(new JSONObject().put("type", "text").put("text", "Để mình tìm."))
                            .put(new JSONObject().put("type", "tool_use").put("id", "t1").put("name", "web_search").put("input", new JSONObject().put("query", "giá vàng SJC")))));
                    return json(new JSONObject().put("model", "claude-haiku-5-5").put("stop_reason", "end_turn").put("usage", u).put("content",
                            new JSONArray().put(new JSONObject().put("type", "text").put("text", "SJC 150 triệu."))));
                } catch (Exception e) { return new MockResponse().setResponseCode(500); }
            }
        };
        start("mode", "claude", "claudeKey", "k", "claudeModel", "claude-haiku-5-5");
        assertEquals("SJC 150 triệu.", post("/api/ask", "{\"text\":\"Vàng SJC bao nhiêu một lượng\"}").getString("answer"));
        assertTrue(seenPath("/ddg").size() == 1);
        post("/api/ask", "{\"text\":\"Thế còn vàng nhẫn thì sao\"}");
        List<RecordedRequest> rs = seenPath("/v1/messages");
        assertEquals(3, rs.size());
        JSONObject a = new JSONObject(rs.get(0).getBody().clone().readUtf8()), b = new JSONObject(rs.get(1).getBody().clone().readUtf8()),
                c = new JSONObject(rs.get(2).getBody().clone().readUtf8());
        for (String k : new String[]{"system", "tools", "model", "output_config"}) {
            assertEquals(k, a.get(k).toString(), b.get(k).toString());
            assertEquals(k, a.get(k).toString(), c.get(k).toString());
        }
        JSONArray mb = b.getJSONArray("messages"), mc = c.getJSONArray("messages");
        assertEquals("sig", mb.getJSONObject(1).getJSONArray("content").getJSONObject(0).getString("signature"));
        JSONObject tr = mb.getJSONObject(2).getJSONArray("content").getJSONObject(0);
        assertEquals("t1", tr.getString("tool_use_id"));
        assertTrue(tr.getString("content").contains("SJC 150 triệu"));
        assertEquals(5, mc.length());                                                    // chỉ nối thêm, không sửa câu trước
        for (int i = 0; i < mb.length(); i++) assertEquals(mb.get(i).toString(), mc.get(i).toString());

        JSONObject us = get("/api/claudeusage");                                         // 3 lần gọi × (0,01 + 0,005) $
        assertEquals(0.045, us.getJSONObject("day").getDouble("usd"), 1e-9);
        assertEquals(2, us.getJSONObject("month").getInt("asks"));
        post("/api/config", "{\"claudeLimitDay\":\"0,04\"}");
        assertTrue(post("/api/ask", "{\"text\":\"Kể thêm về chuyện đó\"}").getString("answer").contains("hết số tiền Claude"));
        assertEquals("chạm giới hạn thì không gọi API", 3, seenPath("/v1/messages").size());
        post("/api/config", "{\"claudeLimitDay\":\"0\"}");
        assertEquals("SJC 150 triệu.", post("/api/ask", "{\"text\":\"Kể thêm về chuyện đó\"}").getString("answer"));
    }

    @Test public void claudeMissingKeyAndBadKeyGiveClearAnswer() throws Exception {
        route = new Dispatcher() {
            @Override public MockResponse dispatch(RecordedRequest r) {
                return new MockResponse().setResponseCode(401).setBody("{\"error\":{\"type\":\"authentication_error\"}}");
            }
        };
        start("mode", "claude");
        assertTrue(post("/api/ask", "{\"text\":\"xin chào\"}").getString("answer").contains("Chưa nhập khóa API Claude"));
        post("/api/config", "{\"claudeKey\":\"sk-sai\"}");
        assertTrue(post("/api/ask", "{\"text\":\"xin chào\"}").getString("answer").contains("Khóa API không đúng"));
    }

    // ------------------------------------------------------------------ 3. AI miễn phí (API kiểu OpenAI)

    @Test public void freeAiAutoPicksModelStripsThinkAndRepicks() throws Exception {
        final AtomicInteger chats = new AtomicInteger();
        route = new Dispatcher() {
            @Override public MockResponse dispatch(RecordedRequest r) {
                try {
                    if (r.getPath().equals("/oa/v1/models")) {
                        JSONArray d = new JSONArray();
                        for (String id : new String[]{"whisper-large-v3", "meta-llama/llama-guard-4-12b", "llama-3.1-8b-instant",
                                "openai/gpt-oss-120b", "models/gemini-x"}) d.put(new JSONObject().put("id", id));
                        return json(new JSONObject().put("data", d));
                    }
                    if (r.getPath().equals("/oa/v1/chat/completions")) {
                        if (chats.incrementAndGet() == 2) return new MockResponse().setResponseCode(404).setBody("{\"error\":\"model_not_found\"}");
                        return json(new JSONObject().put("choices", new JSONArray().put(new JSONObject().put("message",
                                new JSONObject().put("role", "assistant").put("content", "<think>nghĩ...</think>Xin chào bạn!")))));
                    }
                } catch (Exception ignored) { }
                return new MockResponse().setResponseCode(404);
            }
        };
        start("mode", "openai", "oaUrl", base + "/oa/v1/", "oaKey", "gsk_test");
        assertEquals("Xin chào bạn!", post("/api/ask", "{\"text\":\"chào\"}").getString("answer"));
        RecordedRequest chat = seenPath("/oa/v1/chat/completions").get(0);
        assertEquals("Bearer gsk_test", chat.getHeader("Authorization"));
        JSONObject b = new JSONObject(chat.getBody().clone().readUtf8());
        assertEquals("openai/gpt-oss-120b", b.getString("model"));
        assertEquals("system", b.getJSONArray("messages").getJSONObject(0).getString("role"));
        assertEquals("openai/gpt-oss-120b (tự chọn)", get("/api/status").getString("oaModel"));
        // Lần 2 model bị gỡ (404): tự chọn lại rồi hỏi lại
        assertEquals("Xin chào bạn!", post("/api/ask", "{\"text\":\"chào lần nữa\"}").getString("answer"));
        assertTrue(L.dump().contains("chọn lại"));
        JSONObject models = post("/api/models", "{}");
        assertEquals(5, models.getJSONArray("models").length());
        assertTrue(models.getJSONArray("models").toString().contains("\"gemini-x\""));   // bỏ tiền tố models/
    }

    /** 2.39: AI viết tới đâu loa đọc tới đó, một đoạn giọng đọc hỏng thì tải lại, trả lời xong nghe tiếp, nói dài không bị cắt. */
    @Test public void freeAiTalksWhileWritingAndKeepsListening() throws Exception {
        final AtomicInteger stts = new AtomicInteger(), bad = new AtomicInteger();
        final long[] askAt = {0}, voiceAt = {0};
        final int[] wav = new int[9];
        ttsWorks = true;
        route = new Dispatcher() {
            @Override public MockResponse dispatch(RecordedRequest r) {
                try {
                    String p = r.getPath();
                    if (p.startsWith("/stt")) {
                        int n = stts.getAndIncrement();
                        wav[n] = (int) r.getBodySize();
                        return json(new JSONObject().put("text", n == 0 ? "Kể chuyện vui" : "Kể thêm chuyện nữa"));
                    }
                    if (p.startsWith("/oa/chat")) {
                        askAt[0] = System.currentTimeMillis();
                        StringBuilder b = new StringBuilder();
                        for (String w : new String[]{"Ngày xưa có một chú thỏ. ", "Chú rất thích ăn cà rốt trong vườn nhà bác gấu già. ", "Rồi chú ngủ quên tới tận sáng hôm sau mới dậy. ", "Hết chuyện."})
                            b.append("data: ").append(new JSONObject().put("choices", new JSONArray().put(new JSONObject().put("delta", new JSONObject().put("content", w))))).append("\n\n");
                        b.append("data: [DONE]\n\n");
                        return new MockResponse().setHeader("Content-Type", "text/event-stream").setBody(b.toString()).throttleBody(110, 1, java.util.concurrent.TimeUnit.SECONDS);
                    }
                    if (p.startsWith("/tts")) {
                        if (voiceAt[0] == 0) voiceAt[0] = System.currentTimeMillis();
                        if (java.net.URLDecoder.decode(p, "UTF-8").contains("cà rốt") && bad.getAndIncrement() == 0) return new MockResponse().setResponseCode(500);
                        return new MockResponse().setBody(new String(new char[400]).replace('\0', 'x'));
                    }
                } catch (Exception ignored) { }
                return new MockResponse().setResponseCode(404);
            }
        };
        start("mode", "openai", "oaUrl", base + "/oa", "oaKey", "k", "oaModel", "m1", "webSearch", "false", "sttUrl", base + "/stt", "sttKey", "k",
                "wakeMode", "false", "wakeSound", "beep");
        ShadowMediaPlayer.setMediaInfoProvider(ds -> new ShadowMediaPlayer.MediaInfo(300, 0));
        ShadowAudioRecord.setSource(tone(1000, 9000));
        post("/api/listen", "{}");
        waitFor("nhận dạng câu đầu", () -> stts.get() == 1, 10000);
        ShadowAudioRecord.setSource(tone(14000, 9000));                      // câu sau dài 14 giây, nói luôn khi loa vừa trả lời xong
        waitFor("AI viết xong", () -> L.dump().contains("Trả lời: Ngày xưa"), 15000);
        long wrote = System.currentTimeMillis() - askAt[0], spoke = voiceAt[0] - askAt[0];
        assertTrue("đọc sau " + spoke + " ms, viết xong sau " + wrote + " ms", voiceAt[0] > 0 && wrote > 3000 && spoke < wrote - 1500);
        waitFor("nghe tiếp, không cần gọi lại", () -> { tick(); return stts.get() == 2; }, 40000);
        assertTrue(L.dump(), L.dump().contains("tải lại"));
        assertTrue("câu dài không bị cắt: " + wav[1], wav[1] > 13500 * 32);
        assertTrue(get("/api/status").getString("latency"), get("/api/status").getString("latency").contains("bạn ngừng nói"));
        waitFor("không nói gì thêm thì về chờ", () -> { tick(); return L.dump().contains("Không nói gì thêm") && !get("/api/status").getBoolean("busy"); }, 40000);
        assertEquals(2, stts.get());
        // Tắt công tắc thì trả lời xong là thôi
        svc.cfg.update(new JSONObject().put("xzFollow", "false"));
        ShadowAudioRecord.setSource(tone(1000, 9000));
        post("/api/listen", "{}");
        waitFor("câu ba", () -> stts.get() == 3, 10000);
        waitFor("trả lời xong", () -> { tick(); return !get("/api/status").getBoolean("busy"); }, 20000);
        sleep(1000);
        assertFalse(get("/api/status").getBoolean("busy"));
    }

    /** 2.44: Groq hết lượt thì thử model kia; hết cả hai thì báo đúng lý do, thôi gọi dồn, và loa tự canh từ đánh thức. */
    @Test public void sttQuotaFallsBack() throws Exception {
        final List<String> asked = new CopyOnWriteArrayList<>();
        final boolean[] v3 = {true};
        route = new Dispatcher() {
            @Override public MockResponse dispatch(RecordedRequest r) {
                try {
                    if (!r.getPath().startsWith("/stt")) return new MockResponse().setResponseCode(404);
                    String b = r.getBody().clone().readString(java.nio.charset.StandardCharsets.ISO_8859_1);
                    String m = b.contains("whisper-large-v3-turbo") ? "turbo" : "v3";
                    asked.add(m);
                    if (m.equals("v3") && v3[0]) return json(new JSONObject().put("text", "hôm nay trời đẹp"));
                    return new MockResponse().setResponseCode(429).setBody("{\"error\":{\"message\":\"Rate limit reached for model on requests per day (RPD): Limit 100, Used 100, Requested 1. Please try again in 14m24s.\",\"code\":\"rate_limit_exceeded\"}}");
                } catch (Exception e) { return new MockResponse().setResponseCode(500); }
            }
        };
        System.setProperty("r1.groq", "127.0.0.1");
        try {
            start("mode", "claude", "claudeKey", "k", "sttUrl", base + "/stt", "sttKey", "k", "sttModel", "whisper-large-v3-turbo", "wakeMode", "false", "wakeEngine", "groq");
            byte[] wav = new byte[44 + 32000];
            assertEquals("hôm nay trời đẹp", svc.stt.transcribe(wav));
            assertEquals("[turbo, v3]", asked.toString());
            assertEquals("hôm nay trời đẹp", svc.stt.transcribe(wav));
            assertEquals("model đã hết thì không hỏi lại", "[turbo, v3, v3]", asked.toString());
            v3[0] = false;
            ShadowAudioRecord.setSource(tone(1000, 9000));
            post("/api/listen", "{}");
            waitFor("báo hết lượt", () -> { tick(); return L.dump().contains("Không nhận dạng được: dịch vụ nhận dạng giọng nói hết lượt, khoảng 15 phút"); }, 15000);
            int n = asked.size();
            assertEquals(4, n);
            post("/api/config", "{\"wakeMode\":\"true\"}");
            waitFor("loa tự canh", () -> { tick(); return get("/api/status").toString().contains("Dịch vụ nghe hết lượt, loa tự canh"); }, 10000);
            sleep(1500);
            assertEquals("không gọi Groq nữa", n, asked.size());
            post("/api/config", "{\"sttKey\":\"khoa-moi\"}");
            assertFalse("đổi khóa thì tính lại", svc.stt.tired());
        } finally { System.clearProperty("r1.groq"); }
    }

    /** 2.45: Cloudflare, Gemini thay Groq: gửi đúng kiểu, nơi này hỏng thì sang nơi kia, nói thử để so, và nghe lại lệnh ở chế độ Xiaozhi. */
    @Test public void sttServicesAndXiaozhiRehear() throws Exception {
        final int[] code = {200, 200};                                       // cloudflare, gemini
        final String acc = "0123456789abcdef0123456789abcdef";
        final List<JSONObject> cf = new CopyOnWriteArrayList<>(), gem = new CopyOnWriteArrayList<>();
        final XzServer xz = new XzServer() { @Override void reply(final WebSocket ws) { try {
            ws.send(new JSONObject().put("type", "mcp").put("payload", new JSONObject().put("jsonrpc", "2.0").put("id", 2).put("method", "tools/list")).toString());
            ws.send(new JSONObject().put("session_id", "s1").put("type", "stt").put("text", sttText).toString());
        } catch (Exception e) { e.printStackTrace(); } } };
        final Dispatcher xr = xzRoute(xz, 0);
        route = new Dispatcher() {
            @Override public MockResponse dispatch(RecordedRequest r) throws InterruptedException {
                String p = r.getPath();
                try {
                    if (p.equals("/cf/accounts/" + acc + "/ai/run/@cf/openai/whisper-large-v3-turbo")) {
                        if (!"Bearer tk".equals(r.getHeader("Authorization"))) return new MockResponse().setResponseCode(401).setBody("{\"success\":false,\"errors\":[{\"message\":\"Authentication error\"}]}");
                        cf.add(new JSONObject(r.getBody().clone().readUtf8()));
                        return code[0] == 200 ? json(new JSONObject().put("success", true).put("result", new JSONObject().put("text", " Mở bài Lạc trôi")))
                            : new MockResponse().setResponseCode(code[0]).setBody("{\"success\":false,\"errors\":[{\"code\":4006,\"message\":\"you have used up your daily free allocation\"}]}");
                    }
                    if (p.equals("/gem/interactions") && "gk".equals(r.getHeader("x-goog-api-key"))) {
                        gem.add(new JSONObject(r.getBody().clone().readUtf8()));
                        return code[1] == 200 ? json(new JSONObject("{\"status\":\"completed\",\"steps\":[{\"type\":\"model_output\",\"content\":[{\"type\":\"text\",\"text\":\"Chào loa.\"}]}]}")) : new MockResponse().setResponseCode(code[1]).setBody("{\"error\":{\"message\":\"hỏng\"}}");
                    }
                } catch (Exception e) { return new MockResponse().setResponseCode(500); }
                return xr.dispatch(r);
            }
        };
        System.setProperty("r1.cf", base + "/cf"); System.setProperty("r1.gem", base + "/gem");
        try {
            start("mode", "xiaozhi", "xzOtaUrl", base + "/xiaozhi/ota/", "musicPiped", "true", "wakeMode", "false");
            assertTrue(post("/api/stt", "{}").getString("error").contains("dán khóa"));
            post("/api/config", "{\"sttUse\":\"cf\",\"cfAccount\":\"" + acc + "\",\"cfToken\":\"tk\",\"gemKey\":\"gk\"}");
            String shown = get("/api/config").toString();
            assertFalse(shown, shown.contains("\"tk\"") || shown.contains("\"gk\""));
            byte[] wav = new byte[44 + 32000];
            assertEquals("Mở bài Lạc trôi", svc.stt.transcribe(wav));
            assertEquals("vi", cf.get(0).getString("language"));
            assertEquals(wav.length, Tuya.un64(cf.get(0).getString("audio")).length);
            code[0] = 429;
            assertEquals("hết lượt thì sang Gemini", "Chào loa.", svc.stt.transcribe(wav));
            assertEquals("Chào loa.", svc.stt.transcribe(wav));
            assertEquals("đã hết lượt thì không hỏi lại", 2, cf.size());
            JSONObject q = gem.get(0);
            assertEquals("gemini-transcribe-1", q.getString("model"));
            assertFalse(q.getBoolean("store"));
            assertEquals("audio", q.getJSONArray("input").getJSONObject(0).getString("type"));
            assertEquals("vi-VN", q.getJSONObject("generation_config").getJSONObject("transcription_config").getJSONArray("language_codes").getString(0));
            code[1] = 500;
            try { svc.stt.transcribe(wav); fail(); } catch (Exception e) { assertTrue(e.getMessage(), e.getMessage().contains("STT lỗi 500: hỏng")); }

            // nói thử để so
            code[0] = code[1] = 200;
            post("/api/config", "{\"sttUse\":\"gem\"}");
            ShadowAudioRecord.setSource(tone(1000, 9000));
            JSONObject cmp = post("/api/stt", "{}");
            assertTrue(cmp.toString(), cmp.getBoolean("ok"));
            JSONArray rows = cmp.getJSONArray("rows");
            assertEquals(rows.toString(), 2, rows.length());
            assertEquals("Chào loa.", rows.getJSONObject(0).getString("text"));
            assertEquals("Mở bài Lạc trôi", rows.getJSONObject(1).getString("text"));

            // chế độ Xiaozhi: máy chủ nghe sai tên bài, loa nghe lại đúng
            post("/api/config", "{\"sttUse\":\"cf\"}");
            waitFor("sẵn sàng", () -> get("/api/status").getString("xzStatus").equals("sẵn sàng"), 15000);
            int n0 = cf.size();
            xz.sttText = "Mở bài Lạc trâu";
            ShadowAudioRecord.setSource(tone(1000, 9000)); post("/api/listen", "{}");
            waitFor("tắt thì theo máy chủ", () -> L.dump().contains("Nghe được: Mở bài Lạc trâu") && !svc.xiaozhi.isActive(), 20000);
            assertEquals("tắt thì không gửi đi đâu", n0, cf.size());
            waitFor("rảnh", () -> "sẵn sàng".equals(get("/api/chat").getString("state")), 20000);
            svc.player.stop(); seen.clear();
            post("/api/config", "{\"xzHear\":\"true\"}");
            ShadowAudioRecord.setSource(tone(1000, 9000)); post("/api/listen", "{}");
            waitFor("nghe lại", () -> L.dump().contains("Loa nghe lại: Mở bài Lạc trôi (máy chủ nghe ra: Mở bài Lạc trâu)"), 20000);
            waitFor("phát nhạc", () -> svc.player.isPlaying(), 20000);
            assertEquals("một câu một lượt", n0 + 1, cf.size());
            assertEquals(1, seenPath("/piped/search").size());
            assertTrue(java.net.URLDecoder.decode(seenPath("/piped/search").get(0).getPath(), "UTF-8").toLowerCase().contains("lạc trôi"));
            assertTrue("gửi đủ tiếng nói: " + cf.get(n0).getString("audio").length(), cf.get(n0).getString("audio").length() > 32000 * 4 / 3);
        } finally { System.clearProperty("r1.cf"); System.clearProperty("r1.gem"); }
    }

    /** 2.40: giọng Microsoft Azure bằng key của người dùng; key sai thì báo rõ và loa vẫn đọc bằng giọng Google. */
    @Test public void azureVoiceAndFallback() throws Exception {
        final int[] code = {200};
        route = new Dispatcher() {
            @Override public MockResponse dispatch(RecordedRequest r) {
                String p = r.getPath();
                if (p.equals("/az/cognitiveservices/v1")) return new MockResponse().setResponseCode(code[0]).setBody(new String(new char[400]).replace('\0', 'x'));
                return p.startsWith("/tts") ? new MockResponse().setBody(new String(new char[400]).replace('\0', 'x')) : new MockResponse().setResponseCode(404);
            }
        };
        ttsWorks = true;
        start("mode", "claude", "ttsMode", "azure");
        ShadowMediaPlayer.setMediaInfoProvider(ds -> new ShadowMediaPlayer.MediaInfo(300, 0));
        assertTrue(post("/api/azure", "{\"action\":\"test\"}").getString("error").contains("dán key"));
        post("/api/config", "{\"azKey\":\"khoa-bi-mat\",\"azPitch\":\"5\"}");
        assertFalse(get("/api/config").toString().contains("khoa-bi-mat"));                  // không lộ key ra trang
        JSONObject t = post("/api/azure", "{\"action\":\"test\"}");
        assertTrue(t.toString(), t.getBoolean("ok") && t.getInt("used") > 10);
        waitFor("đọc xong câu thử", () -> { tick(); return seenPath("/az/").size() == 2 && !get("/api/status").getBoolean("busy"); }, 10000);
        RecordedRequest q = seenPath("/az/").get(1);
        assertEquals("khoa-bi-mat", q.getHeader("Ocp-Apim-Subscription-Key"));
        assertEquals("audio-24khz-48kbitrate-mono-mp3", q.getHeader("X-Microsoft-OutputFormat"));
        String x = q.getBody().clone().readUtf8();
        assertTrue(x, x.contains("vi-VN-HoaiMyNeural") && x.contains("pitch='+5%'") && x.contains("Chào bạn"));
        assertEquals("đang chạy tốt thì không hỏi Google", 0, seenPath("/tts").size());
        // Key hỏng: câu này và câu sau đọc bằng Google, không hỏi Azure ở từng câu
        code[0] = 401;
        post("/api/say", "{\"text\":\"Trời hôm nay đẹp quá\"}");
        waitFor("đọc bằng Google", () -> { tick(); return seenPath("/tts").size() == 1; }, 10000);
        post("/api/say", "{\"text\":\"Mình đi chơi nhé\"}");
        waitFor("câu sau", () -> { tick(); return seenPath("/tts").size() == 2; }, 10000);
        assertEquals(3, seenPath("/az/").size());
        assertTrue(post("/api/azure", "{}").getString("err").contains("Key không đúng"));
        assertTrue(post("/api/azure", "{\"action\":\"test\"}").getString("error").contains("khu vực"));
        assertFalse(L.dump().contains("khoa-bi-mat"));
    }

    JSONObject giong(String body) throws Exception { return post("/api/giong", body); }

    /** 2.41: giọng đọc làm trên máy tính trong nhà: máy tính hỏi việc, gửi file tiếng về; tắt máy tính thì về giọng Google. */
    @Test public void pcVoiceAndFallback() throws Exception {
        route = new Dispatcher() {
            @Override public MockResponse dispatch(RecordedRequest r) {
                return r.getPath().startsWith("/tts") ? new MockResponse().setBody(new String(new char[400]).replace('\0', 'x')) : new MockResponse().setResponseCode(404);
            }
        };
        ttsWorks = true;
        start("mode", "claude", "ttsMode", "pc", "pcVoice", "Mỹ Duyên");
        ShadowMediaPlayer.setMediaInfoProvider(ds -> new ShadowMediaPlayer.MediaInfo(300, 0));
        try (Response r = http.newCall(new Request.Builder().url(url("/XLUC-Giong.bat")).build()).execute()) {
            String b = r.body().string();
            assertTrue(b.startsWith("@echo off\r\n") && b.contains("$Loa = '" + Net.ip() + ":" + WebServer.port + "'") && b.contains("#PHANPY\r\n") && b.contains("def tim_loa"));
        }
        assertTrue(giong("{\"action\":\"test\"}").getString("error").contains("Chưa thấy máy tính"));
        final String py = System.getenv("R1_GIONG") == null ? "" : System.getenv("R1_GIONG");
        if (!py.isEmpty()) {                                                     // chạy chương trình thật với mô hình thật (xem CLAUDE.md)
            Process p = new ProcessBuilder("bash", "-c", py).inheritIO().start();
            try {
                waitFor("mô hình nạp xong", () -> giong("{}").getBoolean("ready"), 90000);
                System.out.println("GIONG " + giong("{}"));
                for (String t : new String[]{"Dạ, mình nghe đây.", "Hôm nay Hà Nội 25 độ, trời nắng nhẹ, bạn nhớ mang theo áo khoác mỏng nhé.", "Bài Lạc Trôi của Sơn Tùng M-TP đang phát."}) {
                    byte[] b = svc.speaker.pc.get(t);
                    System.out.println("GIONG " + t + " → " + b.length + " byte, " + svc.speaker.pc.lastMs + " ms, đầu file " + (b[0] & 255) + " " + (b[1] & 255));
                    java.nio.file.Files.write(java.nio.file.Paths.get(System.getProperty("java.io.tmpdir"), "giong-" + t.length() + ".mp3"), b);
                }
            } finally { p.destroy(); }
            waitFor("tắt chương trình thì loa biết", () -> !giong("{}").getBoolean("alive"), 20000);
            return;
        }
        final java.util.concurrent.atomic.AtomicBoolean on = new java.util.concurrent.atomic.AtomicBoolean(true);
        final List<String> asked = new CopyOnWriteArrayList<>();
        Thread pc = new Thread(() -> {
            try {
                while (on.get()) {
                    JSONObject j = giong("{\"action\":\"cho\",\"name\":\"LAPTOP\",\"engine\":\"turbo\",\"voices\":[{\"id\":\"Mỹ Duyên\",\"desc\":\"Nữ · Nam · Đọc truyện\",\"nu\":true}]}");
                    JSONObject v = j.optJSONObject("job");
                    if (v == null) continue;
                    asked.add(j.getString("voice") + ": " + v.getString("text"));
                    if (v.getString("text").contains("hỏng")) { giong("{\"action\":\"loi\",\"id\":\"" + v.getString("id") + "\",\"error\":\"hết RAM\"}"); continue; }
                    http.newCall(new Request.Builder().url(url("/api/giongup?id=" + v.getString("id"))).post(RequestBody.create(null, new byte[5000])).build()).execute().close();
                }
            } catch (Exception e) { e.printStackTrace(); }
        });
        pc.start();
        waitFor("thấy máy tính", () -> giong("{}").getBoolean("ready"), 5000);
        assertEquals("LAPTOP", giong("{\"action\":\"test\"}").getString("name"));
        waitFor("máy tính làm giọng", () -> { tick(); return asked.size() == 1 && !get("/api/status").getBoolean("busy"); }, 10000);
        assertTrue(asked.get(0), asked.get(0).startsWith("Mỹ Duyên: Chào bạn"));
        assertEquals(0, seenPath("/tts").size());
        post("/api/say", "{\"text\":\"Câu này hỏng rồi\"}");
        waitFor("một câu lỗi thì đọc bằng Google", () -> { tick(); return seenPath("/tts").size() == 1 && !get("/api/status").getBoolean("busy"); }, 10000);
        post("/api/say", "{\"text\":\"Câu sau vẫn là giọng máy tính\"}");
        waitFor("câu sau lại nhờ máy tính", () -> { tick(); return asked.size() == 3 && !get("/api/status").getBoolean("busy"); }, 10000);
        assertEquals(1, seenPath("/tts").size());
        on.set(false); pc.join(8000);                                            // tắt máy tính: chờ một lần rồi thôi
        post("/api/say", "{\"text\":\"Máy tính tắt rồi\"}");
        waitFor("về giọng Google", () -> { tick(); return seenPath("/tts").size() == 2 && !get("/api/status").getBoolean("busy"); }, 10000);
        long t0 = System.currentTimeMillis();
        post("/api/say", "{\"text\":\"Câu kế không phải chờ\"}");
        waitFor("câu kế", () -> { tick(); return seenPath("/tts").size() == 3; }, 10000);
        assertTrue(System.currentTimeMillis() - t0 < 2500);
        assertFalse(giong("{}").getBoolean("alive"));
    }

    /** 2.42: dặn model bớt suy nghĩ (không nhận thì thôi), đo model nào nhanh rồi chọn. */
    @Test public void freeAiEffortAndSpeed() throws Exception {
        final List<String> asked = new CopyOnWriteArrayList<>();
        route = new Dispatcher() {
            @Override public MockResponse dispatch(RecordedRequest r) {
                try {
                    String p = r.getPath();
                    if (p.equals("/oa/models")) {
                        JSONArray d = new JSONArray();
                        for (String id : new String[]{"cham-high", "nhe-haiku", "nhe-flash", "hong-sonnet"}) d.put(new JSONObject().put("id", id));
                        return json(new JSONObject().put("data", d));
                    }
                    if (p.equals("/oa/chat/completions")) {
                        JSONObject b = new JSONObject(r.getBody().readUtf8());
                        String m = b.getString("model");
                        asked.add(m + ":" + b.optString("reasoning_effort", "-"));
                        if (m.equals("nhe-haiku") && b.has("reasoning_effort")) return new MockResponse().setResponseCode(400).setBody("{\"error\":{\"message\":\"unknown parameter: reasoning_effort\"}}");
                        if (m.contains("hong")) return new MockResponse().setResponseCode(500);
                        return new MockResponse().setHeader("Content-Type", "text/event-stream").setBodyDelay(m.contains("cham") ? 1500 : m.contains("flash") ? 700 : 50, java.util.concurrent.TimeUnit.MILLISECONDS)
                                .setBody("data: " + new JSONObject().put("choices", new JSONArray().put(new JSONObject().put("delta", new JSONObject().put("content", "Xin chào bạn.")))) + "\n\ndata: [DONE]\n\n");
                    }
                } catch (Exception ignored) { }
                return new MockResponse().setResponseCode(404);
            }
        };
        start("mode", "openai", "oaUrl", base + "/oa", "oaKey", "k", "oaModel", "cham-high", "webSearch", "false");
        assertEquals("Xin chào bạn.", post("/api/ask", "{\"text\":\"chào\"}").getString("answer"));
        assertEquals("[cham-high:low]", asked.toString());
        asked.clear();
        assertTrue(post("/api/oaspeed", "{\"action\":\"start\"}").getBoolean("working"));
        waitFor("đo xong", () -> !get("/api/oaspeed").getBoolean("working"), 20000);
        JSONArray rows = get("/api/oaspeed").getJSONArray("rows");
        assertEquals(rows.toString(), 4, rows.length());
        assertEquals("nhe-haiku nhe-flash cham-high hong-sonnet", rows.getJSONObject(0).getString("model") + " " + rows.getJSONObject(1).getString("model") + " " + rows.getJSONObject(2).getString("model") + " " + rows.getJSONObject(3).getString("model"));
        assertEquals("lỗi 500", rows.getJSONObject(3).getString("error"));
        assertFalse(post("/api/oaspeed", "{\"action\":\"use\",\"base\":\"http://la\",\"model\":\"x\"}").getBoolean("ok"));
        post("/api/oaspeed", new JSONObject().put("action", "use").put("base", base + "/oa").put("model", "nhe-haiku").toString());
        assertEquals("nhe-haiku", svc.cfg.s("oaModel"));
        asked.clear();
        assertEquals("Xin chào bạn.", post("/api/ask", "{\"text\":\"chào nữa\"}").getString("answer"));
        assertEquals("đã biết model không nhận thì hỏi thẳng", "[nhe-haiku:-]", asked.toString());
        svc.cfg.update(new JSONObject().put("oaModel", "cham-high").put("oaEffort", "auto")); asked.clear();
        post("/api/ask", "{\"text\":\"chào nữa nhé\"}");
        assertEquals("[cham-high:-]", asked.toString());
    }

    /** 2.43: giọng ViVút tạo ngay trên loa: tải (có kiểm tra mã băm), đo, nghe thử, dùng; hỏng thì về giọng Google. */
    @Test public void vivutVoiceOnSpeaker() throws Exception {
        final String real = System.getenv("R1_VIVUT");                              // đường dẫn doc-may: chạy bằng chương trình thật
        // giả: mỗi câu trả 12000 mẫu (nửa giây), câu có chữ "hỏng" thì chết
        final String sh = "#!/bin/bash\nprintf 'SAN\\n'\nwhile read -r l; do echo \"$l\" >> noi.txt; case \"$l\" in *hỏng*) exit 3;; esac; printf '\\xe0\\x2e\\x00\\x00'; head -c 24000 /dev/zero; printf '\\0\\0\\0\\0'; done\n";
        final byte[] prog = real != null ? java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(real)) : sh.getBytes("UTF-8");
        route = new Dispatcher() { @Override public MockResponse dispatch(RecordedRequest r) {
            if (r.getPath().equals("/giong/doc")) return new MockResponse().setBody(new okio.Buffer().write(prog));
            return r.getPath().startsWith("/tts") ? new MockResponse().setBody(new String(new char[400]).replace('\0', 'x')) : new MockResponse().setResponseCode(404);
        } };
        ttsWorks = true;
        System.setProperty("r1.vivut", base + "/giong/");
        try {
            start("mode", "claude", "ttsMode", "vivut");
            ShadowMediaPlayer.setMediaInfoProvider(ds -> new ShadowMediaPlayer.MediaInfo(300, 0));
            assertFalse(post("/api/vivut", "{\"action\":\"nghe\"}").getBoolean("ok"));
            post("/api/say", "{\"text\":\"Chưa đo\"}");
            waitFor("chưa đo thì đọc bằng Google", () -> { tick(); return seenPath("/tts").size() == 1 && !get("/api/status").getBoolean("busy"); }, 10000);
            post("/api/vivut", "{\"action\":\"start\"}");
            waitFor("sai mã băm thì từ chối", () -> get("/api/vivut").getString("error").contains("bị hỏng") && !get("/api/vivut").getBoolean("working"), 10000);
            System.setProperty("r1.vivutsha", "off");
            post("/api/vivut", "{\"action\":\"start\"}");
            waitFor("đo xong", () -> get("/api/vivut").getBoolean("good") && !get("/api/vivut").getBoolean("working"), 60000);
            JSONObject j = get("/api/vivut");
            if (real != null) System.out.println("VIVUT " + j);
            assertEquals(2, j.getJSONArray("rows").length());
            assertTrue(j.toString(), j.getDouble("rtf") < 0.5 && j.getString("verdict").contains("làm kịp"));
            assertTrue(post("/api/vivut", "{\"action\":\"nghe\"}").getBoolean("ok"));
            waitFor("nghe thử", () -> { tick(); return L.dump().contains("ViVút") || !get("/api/status").getBoolean("busy"); }, 10000);
            sleep(500);
            waitFor("rảnh", () -> { tick(); return !get("/api/status").getBoolean("busy"); }, 10000);
            post("/api/config", "{\"vvVoice\":\"mai-anh\",\"vvRate\":\"10\"}");
            post("/api/say", "{\"text\":\"Trời hôm nay đẹp quá\"}");
            sleep(500);
            waitFor("đọc xong", () -> { tick(); return !get("/api/status").getBoolean("busy"); }, 10000);
            assertEquals("không hỏi Google nữa", 1, seenPath("/tts").size());
            if (real == null) {
                java.io.File said = new java.io.File(svc.getFilesDir(), "vivut/noi.txt");
                String all = new String(java.nio.file.Files.readAllBytes(said.toPath()), "UTF-8");
                assertTrue(all, all.endsWith("mai-anh\t1.10\tTrời hôm nay đẹp quá\n") && all.contains("kim-thanh\t1.00\tChào bạn"));
                post("/api/say", "{\"text\":\"Câu này hỏng rồi\"}");
                waitFor("chương trình chết thì đọc bằng Google", () -> { tick(); return seenPath("/tts").size() == 2 && !get("/api/status").getBoolean("busy"); }, 10000);
                post("/api/say", "{\"text\":\"Câu sau tự mở lại\"}");
                waitFor("mở lại", () -> { tick(); return new String(java.nio.file.Files.readAllBytes(said.toPath()), "UTF-8").contains("Câu sau tự mở lại"); }, 10000);
            }
            waitFor("rảnh", () -> { tick(); return !get("/api/status").getBoolean("busy"); }, 10000);
            assertFalse(post("/api/vivut", "{\"action\":\"delete\"}").getBoolean("good"));
            assertFalse(new java.io.File(svc.getFilesDir(), "vivut").exists());
        } finally { System.clearProperty("r1.vivut"); System.clearProperty("r1.vivutsha"); }
    }

    // ------------------------------------------------------------------ 4. Lệnh trên loa

    @Test public void localCommandsChangeVolumeAndDoNotMisfire() throws Exception {
        route = new Dispatcher() {
            @Override public MockResponse dispatch(RecordedRequest r) {
                try {
                    return json(new JSONObject().put("stop_reason", "end_turn").put("content",
                            new JSONArray().put(new JSONObject().put("type", "text").put("text", "Câu trả lời của AI"))));
                } catch (Exception e) { return new MockResponse().setResponseCode(500); }
            }
        };
        start("mode", "claude", "claudeKey", "k");
        assertEquals("Âm lượng 40 phần trăm.", post("/api/ask", "{\"text\":\"Âm lượng 40\"}").getString("answer"));
        assertEquals(40, svc.getVolume());
        assertEquals("Đã tăng âm lượng lên 53 phần trăm.", post("/api/ask", "{\"text\":\"To lên một chút\"}").getString("answer"));
        assertTrue(svc.getVolume() > 40);
        int v = svc.getVolume();
        assertEquals("Câu trả lời của AI", post("/api/ask", "{\"text\":\"Bạn có nhớ lại câu chuyện hôm qua không\"}").getString("answer"));
        assertEquals(v, svc.getVolume());
        assertEquals(0, seenPath("/v1/messages").size() == 1 ? 0 : 1);           // chỉ câu hỏi thật đi tới AI
    }

    // ------------------------------------------------------------------ 5. Xiaozhi: kích hoạt + nói chuyện

    static class XzServer extends WebSocketListener {
        final List<JSONObject> texts = new CopyOnWriteArrayList<>();
        final AtomicInteger frames = new AtomicInteger(), decoded = new AtomicInteger();
        volatile String sttText = "Kể chuyện vui";
        volatile JSONObject callTool = null;                 // gọi việc trên loa rồi mới trả lời
        final java.util.concurrent.BlockingQueue<JSONObject> mcp = new java.util.concurrent.LinkedBlockingQueue<>();
        volatile boolean closeAfterReply = false;           // giống máy chủ xiaozhi.me thật: đóng kết nối ngay sau câu trả lời
        OpusDecoder dec;
        XzServer() { try { dec = new OpusDecoder(16000, 1); } catch (Exception e) { throw new RuntimeException(e); } }

        @Override public void onMessage(WebSocket ws, String text) {
            try {
                JSONObject o = new JSONObject(text);
                texts.add(o);
                String type = o.optString("type");
                if (type.equals("hello")) {
                    ws.send(new JSONObject().put("type", "hello").put("transport", "websocket").put("session_id", "s1")
                            .put("audio_params", new JSONObject().put("format", "opus").put("sample_rate", 24000)).toString());
                    if (callTool != null) for (String m : new String[]{"initialize", "notifications/initialized", "tools/list"}) {
                        JSONObject q = new JSONObject().put("jsonrpc", "2.0").put("method", m); if (!m.startsWith("not")) q.put("id", m.equals("initialize") ? 1 : 2);
                        ws.send(new JSONObject().put("type", "mcp").put("payload", q).toString());
                    }
                } else if (type.equals("mcp")) { mcp.add(o);
                } else if (type.equals("listen") && o.optString("state").equals("stop")) {
                    if (callTool != null) { final WebSocket w = ws; new Thread(() -> { try {
                        w.send(new JSONObject().put("session_id", "s1").put("type", "stt").put("text", sttText).toString());
                        while (mcp.size() < 2) sleep(20);
                        mcp.clear();
                        w.send(new JSONObject().put("session_id", "s1").put("type", "mcp").put("payload", new JSONObject().put("jsonrpc", "2.0").put("id", 3).put("method", "tools/call").put("params", callTool)).toString());
                        JSONObject r = mcp.poll(15, java.util.concurrent.TimeUnit.SECONDS); mcp.add(r); String t = sttText; reply(w);
                    } catch (Exception e) { e.printStackTrace(); } }).start(); } else reply(ws);
                }
            } catch (Exception e) { e.printStackTrace(); }
        }

        @Override public void onMessage(WebSocket ws, ByteString b) {
            frames.incrementAndGet();
            try {
                short[] out = new short[5760];
                if (dec.decode(b.toByteArray(), 0, b.size(), out, 0, out.length, false) > 0) decoded.incrementAndGet();
            } catch (Exception ignored) { }
        }

        void reply(WebSocket ws) throws Exception {
            ws.send(new JSONObject().put("session_id", "s1").put("type", "stt").put("text", sttText).toString());
            if (sttText.startsWith("mở bài") || sttText.startsWith("tắt nhạc") || sttText.startsWith("Mấy giờ")) return;
            ws.send(new JSONObject().put("session_id", "s1").put("type", "llm").put("emotion", "happy").toString());
            ws.send(new JSONObject().put("session_id", "s1").put("type", "tts").put("state", "start").toString());
            OpusEncoder enc = new OpusEncoder(24000, 1, OpusApplication.OPUS_APPLICATION_AUDIO);
            short[] pcm = new short[1440];
            byte[] buf = new byte[1500];
            for (int f = 0; f < 10; f++) {
                for (int i = 0; i < pcm.length; i++) pcm[i] = (short) (5000 * Math.sin(2 * Math.PI * 440 * (f * 1440 + i) / 24000.0));
                int n = enc.encode(pcm, 0, 1440, buf, 0, buf.length);
                ws.send(ByteString.of(buf, 0, n));
            }
            ws.send(new JSONObject().put("session_id", "s1").put("type", "tts").put("state", "sentence_start")
                    .put("text", "Bây giờ là 3 giờ chiều.").toString());
            sleep(300);
            ws.send(new JSONObject().put("session_id", "s1").put("type", "tts").put("state", "stop").toString());
            if (closeAfterReply) ws.close(1000, null);
        }

        long count(String type, String state) {
            long c = 0;
            for (JSONObject o : texts) if (o.optString("type").equals(type) && (state == null || o.optString("state").equals(state))) c++;
            return c;
        }
    }

    @Test public void xiaozhiActivationThenVoiceConversation() throws Exception {
        final boolean[] activated = {false};
        final XzServer xz = new XzServer();
        route = new Dispatcher() {
            @Override public MockResponse dispatch(RecordedRequest r) {
                try {
                    String p = r.getPath();
                    if (p.equals("/xiaozhi/ota/activate")) return new MockResponse().setResponseCode(activated[0] ? 200 : 202);
                    if (p.equals("/xiaozhi/ota/")) {
                        JSONObject o = new JSONObject().put("websocket",
                                new JSONObject().put("url", "ws://127.0.0.1:" + mock.getPort() + "/xiaozhi/v1/").put("token", "tok123"));
                        if (!activated[0]) o.put("activation", new JSONObject().put("code", "482915").put("message", "xiaozhi.me")
                                .put("challenge", "ch-1"));
                        return json(o);
                    }
                    if (p.startsWith("/xiaozhi/v1")) return new MockResponse().withWebSocketUpgrade(xz);
                } catch (Exception ignored) { }
                return new MockResponse().setResponseCode(404);
            }
        };
        start("mode", "xiaozhi", "xzOtaUrl", base + "/xiaozhi/ota/", "musicPiped", "true");

        // --- Kích hoạt
        waitFor("hiện mã kích hoạt", () -> "482915".equals(get("/api/status").getString("xzCode")), 8000);
        RecordedRequest ota = seenPath("/xiaozhi/ota/").get(0);
        assertNotNull(ota.getHeader("Device-Id"));
        assertNotNull(ota.getHeader("Client-Id"));
        assertEquals("phicomm-r1/1.9.4", ota.getHeader("User-Agent"));
        JSONObject info = new JSONObject(ota.getBody().clone().readUtf8());
        assertEquals(ota.getHeader("Device-Id"), info.getString("mac_address"));
        assertEquals("xiaozhi", info.getJSONObject("application").getString("name"));
        waitFor("gọi /activate", () -> !seenPath("/xiaozhi/ota/activate").isEmpty(), 8000);
        activated[0] = true;
        waitFor("kích hoạt xong", () -> get("/api/status").getString("xzStatus").equals("sẵn sàng"), 15000);
        assertTrue(L.dump().contains("Kích hoạt thành công"));

        // --- Phiên nói chuyện: người dùng nói 1,2 giây rồi im
        ShadowAudioRecord.setSource(tone(1200, 9000));
        assertTrue(post("/api/listen", "{}").getBoolean("ok"));
        waitFor("trợ lý trả lời", () -> L.dump().contains("Trợ lý nói xong"), 15000);
        String log = L.dump();
        assertTrue(log, log.contains("Nghe được: Kể chuyện vui"));
        assertTrue(log, log.contains("Trợ lý: Bây giờ là 3 giờ chiều."));
        assertTrue(log, log.contains("âm thanh trả về 24000 Hz"));
        assertFalse(log, log.contains("Giải mã Opus"));
        waitFor("chữ hiện khi loa phát tới", () -> "Bây giờ là 3 giờ chiều.".equals(get("/api/status").getString("lastA")), 3000);

        JSONObject hello = xz.texts.get(0);
        assertEquals("hello", hello.getString("type"));
        assertEquals(16000, hello.getJSONObject("audio_params").getInt("sample_rate"));
        assertEquals(60, hello.getJSONObject("audio_params").getInt("frame_duration"));
        RecordedRequest wsReq = seenPath("/xiaozhi/v1").get(0);
        assertEquals("Bearer tok123", wsReq.getHeader("Authorization"));
        assertEquals("1", wsReq.getHeader("Protocol-Version"));
        assertEquals(ota.getHeader("Device-Id"), wsReq.getHeader("Device-Id"));
        assertTrue("có gửi âm thanh", xz.frames.get() >= 15);
        assertEquals("mọi khung âm thanh giải mã được", xz.frames.get(), xz.decoded.get());
        assertEquals(1, xz.count("listen", "stop"));                            // loa tự báo đã nói xong

        // Trợ lý nói xong -> loa nghe tiếp, im lặng 8 giây -> kết thúc phiên
        waitFor("nghe tiếp sau khi trả lời", () -> xz.count("listen", "start") >= 2, 5000);
        waitFor("kết thúc phiên khi im lặng", () -> L.dump().contains("Im lặng, kết thúc phiên Xiaozhi"), 15000);

        // --- Phiên thứ hai ngay sau đó: không được dính tín hiệu của kết nối cũ
        int helloBefore = (int) xz.count("hello", null);
        ShadowAudioRecord.setSource(tone(1000, 9000));
        xz.sttText = "Kể chuyện cười đi";
        post("/api/listen", "{}");
        waitFor("phiên 2 trả lời", () -> L.dump().contains("Nghe được: Kể chuyện cười đi"), 15000);
        assertEquals(helloBefore + 1, xz.count("hello", null));
        assertFalse(L.dump().contains("Không nhận được hello"));
        waitFor("phiên 2 xong", () -> !svc.xiaozhi.isActive(), 20000);
        assertEquals("không nối thêm câu trả lời của lượt trước", "Bây giờ là 3 giờ chiều.", get("/api/chat").getString("lastA"));

        // --- Bấm nút dừng giữa phiên: kết thúc ngay, báo máy chủ thôi nói
        ShadowAudioRecord.setSource(tone(30000, 9000));                      // người dùng nói mãi
        post("/api/listen", "{}");
        waitFor("phiên 3 đang nghe", () -> svc.xiaozhi.isActive() && get("/api/status").getBoolean("busy"), 10000);
        long aborts = xz.count("abort", null);
        assertTrue(post("/api/stoplisten", "{}").getBoolean("ok"));
        waitFor("phiên 3 dừng", () -> !svc.xiaozhi.isActive(), 5000);
        assertTrue(xz.count("abort", null) > aborts);
        assertTrue(L.dump().contains("Người dùng dừng phiên Xiaozhi"));
        assertFalse(get("/api/status").getBoolean("busy"));

        // --- Nút trên đầu loa (KEYCODE_PHICOMM_OK = 275): bấm để nói, bấm lần nữa để dừng
        MainActivity act = Robolectric.buildActivity(MainActivity.class).setup().get();
        assertTrue(MainActivity.visible);
        act.dispatchKeyEvent(new android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, 275));
        waitFor("nút: bắt đầu nghe", () -> svc.xiaozhi.isActive(), 10000);
        Thread.sleep(700);                                                   // nhấn cách nhau dưới 0,6 giây là nhấn đúp (bật / tắt từ đánh thức)
        act.dispatchKeyEvent(new android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, 275));
        waitFor("nút: dừng", () -> !svc.xiaozhi.isActive(), 5000);
        assertTrue(L.dump().contains("Nút trên loa: nghe"));
        assertTrue(L.dump().contains("Nút trên loa: tạm dừng trò chuyện"));

        // --- Máy chủ đóng kết nối ngay sau câu trả lời (như xiaozhi.me): loa nối lại và nghe tiếp, im lặng thì thôi
        xz.closeAfterReply = true;
        xz.sttText = "Kể một chuyện cười nhé?";
        int helloBefore2 = (int) xz.count("hello", null);
        ShadowAudioRecord.setSource(tone(1000, 9000));
        post("/api/listen", "{}");
        waitFor("trả lời rồi bị đóng", () -> L.dump().contains("Máy chủ Xiaozhi đóng kết nối (mã 1000)"), 15000);
        waitFor("nối lại để nghe tiếp", () -> L.dump().contains("nối lại để nghe tiếp") && xz.count("hello", null) >= helloBefore2 + 2, 10000);
        waitFor("im lặng thì kết thúc", () -> !svc.xiaozhi.isActive(), 25000);
        assertTrue(L.dump().contains("Im lặng, kết thúc phiên Xiaozhi"));
        xz.closeAfterReply = false;

        // --- Nói lệnh nhạc trong phiên Xiaozhi: loa tự phát, bảo máy chủ thôi trả lời
        route = withPiped(route);
        ShadowAudioRecord.setSource(tone(1000, 9000));
        xz.sttText = "mở bài lạc trôi";
        post("/api/listen", "{}");
        waitFor("phát nhạc từ lệnh nói", () -> svc.player.isPlaying(), 15000);
        assertTrue(xz.count("abort", null) >= 1);
        assertEquals("Lạc Trôi", svc.player.title());
        waitFor("phiên lệnh nhạc xong", () -> !svc.xiaozhi.isActive(), 20000);

        // --- "tắt nhạc" trong phiên: dừng ngay, bảo máy chủ thôi trả lời, kết thúc phiên (bản 2.4 phiên còn treo nghe tiếp)
        long ab = xz.count("abort", null);
        ShadowAudioRecord.setSource(tone(1000, 9000));
        xz.sttText = "tắt nhạc";
        post("/api/listen", "{}");
        waitFor("tắt nhạc", () -> !svc.player.isPlaying() && svc.player.title().isEmpty(), 15000);
        assertTrue(xz.count("abort", null) > ab);
        waitFor("kết thúc phiên ngay, không treo", () -> !svc.xiaozhi.isActive(), 6000);
        assertEquals("sẵn sàng", svc.state);

        // --- Câu loa tự trả lời (giờ): trả lời xong vẫn nghe tiếp câu sau (bản 2.5.3 kết thúc phiên luôn)
        long hello0 = xz.count("hello", null);
        ShadowAudioRecord.setSource(tone(1000, 9000));
        xz.sttText = "Mấy giờ rồi";
        post("/api/listen", "{}");
        waitFor("loa tự trả lời giờ", () -> L.dump().contains("Loa trả lời: Bây giờ là"), 15000);
        waitFor("nối lại nghe tiếp sau khi tự trả lời", () -> xz.count("hello", null) >= hello0 + 2, 20000);
        waitFor("im lặng thì kết thúc", () -> !svc.xiaozhi.isActive(), 30000);
    }

    /** 2.11: đang trò chuyện mà gọi "loa ơi" thì nghe câu mới; chỉnh âm lượng xong nói lại mức và nghe tiếp; rớt mạng thì nối lại. */
    @Test public void xiaozhiWakeWordVolumeAndDropDoNotEndConversation() throws Exception {
        final AtomicInteger drop = new AtomicInteger();
        final XzServer xz = new XzServer() {
            @Override void reply(WebSocket ws) throws Exception {
                if (drop.getAndSet(0) == 1) { ws.close(1011, "loi"); return; }         // máy chủ đóng ngang, chưa trả lời
                if (sttText.startsWith("Loa ơi") || sttText.startsWith("âm lượng")) {
                    ws.send(new JSONObject().put("session_id", "s1").put("type", "stt").put("text", sttText).toString());
                    return;
                }
                super.reply(ws);
            }
        };
        route = new Dispatcher() {
            @Override public MockResponse dispatch(RecordedRequest r) {
                try {
                    if (r.getPath().equals("/xiaozhi/ota/")) return json(new JSONObject().put("websocket",
                            new JSONObject().put("url", "ws://127.0.0.1:" + mock.getPort() + "/xiaozhi/v1/").put("token", "t")));
                    if (r.getPath().startsWith("/xiaozhi/v1")) return new MockResponse().withWebSocketUpgrade(xz);
                } catch (Exception ignored) { }
                return new MockResponse().setResponseCode(404);
            }
        };
        start("mode", "xiaozhi", "xzOtaUrl", base + "/xiaozhi/ota/");
        waitFor("sẵn sàng", () -> get("/api/status").getString("xzStatus").equals("sẵn sàng"), 8000);
        xz.sttText = "Loa ơi.";
        ShadowAudioRecord.setSource(tone(1000, 9000));
        post("/api/listen", "{}");
        waitFor("nhận gọi tên", () -> L.dump().contains("Gọi tên giữa cuộc trò chuyện"), 15000);
        waitFor("nghe câu mới trong cùng phiên", () -> xz.count("listen", "start") >= 2, 5000);
        assertTrue("chưa kết thúc", svc.xiaozhi.isActive());
        assertEquals(1, xz.count("hello", null));
        post("/api/stoplisten", "{}");
        waitFor("dừng", () -> !svc.xiaozhi.isActive(), 5000);

        xz.sttText = "âm lượng sáu mươi";
        long h = xz.count("hello", null);
        ShadowAudioRecord.setSource(tone(1000, 9000));
        post("/api/listen", "{}");
        waitFor("đặt âm lượng", () -> L.dump().contains("Loa trả lời: Âm lượng 60 phần trăm."), 15000);
        assertEquals(60, svc.getVolume());
        waitFor("nghe tiếp sau khi chỉnh âm lượng", () -> xz.count("hello", null) >= h + 2, 15000);
        post("/api/stoplisten", "{}");
        waitFor("dừng", () -> !svc.xiaozhi.isActive(), 5000);

        xz.sttText = "Kể chuyện vui";
        drop.set(1);
        long h2 = xz.count("hello", null);
        ShadowAudioRecord.setSource(tone(1000, 9000));
        post("/api/listen", "{}");
        waitFor("nối lại sau khi rớt", () -> L.dump().contains("Mất kết nối giữa cuộc trò chuyện") && xz.count("hello", null) >= h2 + 2, 15000);
        assertTrue(svc.xiaozhi.isActive());
        post("/api/stoplisten", "{}");
        waitFor("dừng", () -> !svc.xiaozhi.isActive(), 5000);
    }

    /** 2.34: đang nghĩ / đang trả lời thì lời nói thêm không được thành lệnh mới; tắt "nghe tiếp" thì trả lời xong là thôi. */
    @Test public void xiaozhiIgnoresTalkWhileAnswering() throws Exception {
        final int[] f = new int[2];
        final XzServer xz = new XzServer() {
            @Override void reply(final WebSocket ws) { new Thread(() -> { try {
                ws.send(new JSONObject().put("session_id", "s1").put("type", "stt").put("text", "Kể chuyện vui").toString());
                sleep(400); f[0] = frames.get(); sleep(800); f[1] = frames.get();                 // đang nghĩ: loa không gửi mic nữa
                ws.send(new JSONObject().put("session_id", "s1").put("type", "stt").put("text", "âm lượng ba mươi").toString());
                ws.send(new JSONObject().put("session_id", "s1").put("type", "tts").put("state", "start").toString());
                ws.send(new JSONObject().put("session_id", "s1").put("type", "stt").put("text", "âm lượng hai mươi").toString());
                ws.send(new JSONObject().put("session_id", "s1").put("type", "tts").put("state", "sentence_start").put("text", "Ngày xưa có con mèo.").toString());
                sleep(500);
                ws.send(new JSONObject().put("session_id", "s1").put("type", "tts").put("state", "stop").toString());
            } catch (Exception e) { e.printStackTrace(); } }).start(); }
        };
        route = new Dispatcher() {
            @Override public MockResponse dispatch(RecordedRequest r) {
                try {
                    if (r.getPath().equals("/xiaozhi/ota/")) return json(new JSONObject().put("websocket",
                            new JSONObject().put("url", "ws://127.0.0.1:" + mock.getPort() + "/xiaozhi/v1/").put("token", "t")));
                    if (r.getPath().startsWith("/xiaozhi/v1")) return new MockResponse().withWebSocketUpgrade(xz);
                } catch (Exception ignored) { }
                return new MockResponse().setResponseCode(404);
            }
        };
        start("mode", "xiaozhi", "xzOtaUrl", base + "/xiaozhi/ota/", "xzFollow", "false");
        waitFor("sẵn sàng", () -> get("/api/status").getString("xzStatus").equals("sẵn sàng"), 8000);
        svc.setVolume(60);
        final int v0 = svc.getVolume();
        ShadowAudioRecord.setSource(tone(5000, 9000));
        post("/api/listen", "{}");
        waitFor("trả lời xong", () -> L.dump().contains("Trợ lý nói xong"), 20000);
        assertTrue("đã gửi tiếng nói", f[0] > 0);
        assertEquals("nghĩ thì thôi gửi mic", f[0], f[1]);
        assertTrue(L.dump(), L.dump().contains("Bỏ qua câu nghe được lúc đang trả lời: âm lượng ba mươi") && L.dump().contains("lúc đang trả lời: âm lượng hai mươi"));
        assertEquals("không nhận lệnh mới", v0, svc.getVolume());
        waitFor("tắt nghe tiếp: thôi luôn", () -> !svc.xiaozhi.isActive(), 5000);
        assertEquals("không mở lượt nghe mới", 1, xz.count("listen", "start"));
        for (JSONObject o : xz.texts) if (o.optString("state").equals("start")) assertEquals("loa tự báo nói xong", "manual", o.getString("mode"));
    }

    /** 2.15: Claude trả lời dạng dòng chảy: loa đọc câu đầu trong khi câu sau còn đang viết, lịch sử vẫn đúng. */
    @Test public void claudeStreamsAndSpeaksEarly() throws Exception {
        route = new Dispatcher() {
            @Override public MockResponse dispatch(RecordedRequest r) {
                if (!r.getPath().equals("/v1/messages")) return new MockResponse().setResponseCode(404);
                StringBuilder b = new StringBuilder("data: {\"type\":\"message_start\",\"message\":{\"model\":\"claude-opus-5-5\",\"usage\":{\"input_tokens\":9}}}\n\n"
                        + "data: {\"type\":\"content_block_start\",\"index\":0,\"content_block\":{\"type\":\"text\",\"text\":\"\"}}\n\n");
                for (String t : new String[]{"Trời hôm nay ", "nắng đẹp. ", "Bạn nhớ ", "mang mũ nhé."})
                    b.append("data: {\"type\":\"content_block_delta\",\"index\":0,\"delta\":{\"type\":\"text_delta\",\"text\":\"").append(t).append("\"}}\n\n");
                b.append("data: {\"type\":\"content_block_stop\",\"index\":0}\n\ndata: {\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"end_turn\"},\"usage\":{\"output_tokens\":12}}\n\ndata: {\"type\":\"message_stop\"}\n\n");
                return new MockResponse().setHeader("Content-Type", "text/event-stream; charset=utf-8").setBody(b.toString());
            }
        };
        start("mode", "claude", "claudeKey", "k");
        assertEquals("Trời hôm nay nắng đẹp. Bạn nhớ mang mũ nhé.", post("/api/ask", "{\"text\":\"Kể mình nghe về hôm nay\"}").getString("answer"));
        assertTrue(new JSONObject(seenPath("/v1/messages").get(0).getBody().clone().readUtf8()).getBoolean("stream"));
        post("/api/ask", "{\"text\":\"Còn gì nữa không\"}");
        JSONArray m = new JSONObject(seenPath("/v1/messages").get(1).getBody().clone().readUtf8()).getJSONArray("messages");
        assertEquals("Trời hôm nay nắng đẹp. Bạn nhớ mang mũ nhé.", m.getJSONObject(1).getJSONArray("content").getJSONObject(0).getString("text"));
        assertEquals(2, get("/api/claudeusage").getJSONObject("day").getInt("asks"));
        assertEquals("sẵn sàng", svc.state);
    }

    /** Một lần nhấn nút báo từ nhiều đường chỉ tính một; nhấn 1, 2, 3 lần là ba việc riêng, không dính nhau. */
    @Test public void buttonFromSeveralSourcesCountsOnce() throws Exception {
        start("mode", "claude", "claudeKey", "k");
        svc.buttonDown("nhân"); svc.buttonDown("trợ năng"); svc.buttonDown("màn hình");
        waitFor("nhấn 1 lần: nghe sau khi hết nhịp nhấn", () -> L.dump().contains("Nút trên loa: nghe"), 900);
        Thread.sleep(900);
        assertFalse(svc.cfg.b("btOn"));
        assertEquals("chỉ một lần", 2, L.dump().split("Nút trên loa: ", -1).length);
        for (int i = 0; i < 3; i++) { svc.buttonDown("nhân"); svc.buttonDown("trợ năng"); Thread.sleep(120); }
        waitFor("nhấn 3 lần: Bluetooth", () -> svc.cfg.b("btOn"), 5000);
        assertFalse("nhấn 3 lần không đụng từ đánh thức", svc.cfg.b("wakeMode"));
        // nhấn 2 lần: bật / tắt từ đánh thức
        svc.stopAll();
        Thread.sleep(900);
        int listens = L.dump().split("Nút trên loa: nghe", -1).length;
        for (int i = 0; i < 2; i++) { svc.buttonDown("nhân"); svc.buttonDown("trợ năng"); Thread.sleep(120); }
        waitFor("nhấn 2 lần: bật từ đánh thức", () -> svc.cfg.b("wakeMode"), 5000);
        assertEquals("nhấn đúp không mở trò chuyện", listens, L.dump().split("Nút trên loa: nghe", -1).length);
        Thread.sleep(900);
        for (int i = 0; i < 2; i++) { svc.buttonDown("nhân"); Thread.sleep(120); }
        waitFor("nhấn 2 lần nữa: tắt", () -> !svc.cfg.b("wakeMode"), 5000);
        // tình trạng loa
        JSONObject dv = get("/api/device");
        assertTrue(dv.toString(), dv.getBoolean("ok") && dv.getLong("ramTotal") > dv.getLong("ramFree") && dv.getLong("diskTotal") > 0 && dv.getInt("cpu") >= 0);
        // nhạc nền trên loa: chưa có thì tải về, sai mã kiểm tra thì bỏ; tải rồi thì mất mạng vẫn phát; "dừng" thì tắt
        byte[] song = new byte[4000]; song[7] = 9;
        java.io.File sf = java.io.File.createTempFile("nhac", "x"); java.nio.file.Files.write(sf.toPath(), song);
        Bgm.SONGS.put("thu", new Bgm.Song(100, Updater.sha256(sf)));
        final int[] hits = {0}; final byte[][] served = {new byte[]{1, 2, 3}};
        MockWebServer nhac = new MockWebServer();
        nhac.setDispatcher(new okhttp3.mockwebserver.Dispatcher() { @Override public MockResponse dispatch(okhttp3.mockwebserver.RecordedRequest q) { hits[0]++; return q.getPath().equals("/thu.mp3") ? new MockResponse().setBody(new okio.Buffer().write(served[0])) : new MockResponse().setResponseCode(404); } });
        nhac.start();
        System.setProperty("r1.nhac", nhac.url("/").toString()); System.setProperty("r1.bgm", "mp");
        assertFalse(post("/api/bgm", "{\"action\":\"play\",\"id\":\"../x\"}").getBoolean("ok"));
        assertTrue(post("/api/bgm", "{\"action\":\"play\",\"id\":\"thu\"}").getString("error").contains("bị hỏng"));
        java.io.File bf = new java.io.File(svc.getFilesDir(), "bgm/thu.mp3");
        assertFalse(bf.exists());
        served[0] = song;
        assertEquals(100 / 44100.0, post("/api/bgm", "{\"action\":\"get\",\"id\":\"thu\"}").getDouble("len"), 1e-9);
        assertEquals(4000, bf.length());
        int before = hits[0]; nhac.shutdown();
        try (Response r = http.newCall(new Request.Builder().url(url("/api/bgmfile?id=thu")).build()).execute()) { assertEquals(4000, r.body().bytes().length); }
        try (Response r = http.newCall(new Request.Builder().url(url("/api/bgmfile?id=../../x")).build()).execute()) { assertEquals(404, r.code()); }
        JSONObject bp = post("/api/bgm", "{\"action\":\"play\",\"id\":\"thu\"}");
        assertEquals(bp.toString(), "thu", bp.getString("bgm"));
        assertEquals("thu", get("/api/status").getString("bgm")); assertEquals(before, hits[0]);
        assertTrue(post("/api/bgm", "{\"action\":\"play\",\"id\":\"tet\"}").getString("error").contains("Internet"));
        assertFalse("nhạc nền không bị tính là app khác", get("/api/status").getBoolean("otherMusic"));
        post("/api/ask", "{\"text\":\"tắt nhạc\"}");
        assertEquals("", get("/api/status").getString("bgm"));
        // khung chat: câu hỏi mới có số thứ tự mới, chữ trả lời đủ
        int t0 = get("/api/chat").getInt("turn");
        JSONObject an = post("/api/ask", "{\"text\":\"mấy giờ rồi\"}");
        JSONObject ch = get("/api/chat");
        assertEquals(t0 + 1, ch.getInt("turn"));
        assertEquals(an.getInt("turn"), ch.getInt("turn"));
        assertEquals(an.getString("answer"), ch.getString("lastA"));
    }

    @Test public void xiaozhiTypedQuestionExplainsWhenTtsUnavailable() throws Exception {
        final XzServer xz = new XzServer();
        route = new Dispatcher() {
            @Override public MockResponse dispatch(RecordedRequest r) {
                try {
                    if (r.getPath().equals("/xiaozhi/ota/")) return json(new JSONObject().put("websocket",
                            new JSONObject().put("url", "ws://127.0.0.1:" + mock.getPort() + "/xiaozhi/v1/").put("token", "t")));
                    if (r.getPath().startsWith("/xiaozhi/v1")) return new MockResponse().withWebSocketUpgrade(xz);
                } catch (Exception ignored) { }
                return new MockResponse().setResponseCode(404);
            }
        };
        start("mode", "xiaozhi", "xzOtaUrl", base + "/xiaozhi/ota/");
        waitFor("sẵn sàng", () -> get("/api/status").getString("xzStatus").equals("sẵn sàng"), 8000);
        String a = post("/api/ask", "{\"text\":\"Kể chuyện cười đi\"}").getString("answer");
        assertTrue(a, a.contains("chỉ nhận câu hỏi bằng giọng nói"));
        assertEquals("không gửi kiểu detect bị máy chủ từ chối", 0, xz.count("listen", "detect"));
        assertTrue(L.dump().contains("Google TTS máy chủ 1 lỗi"));
    }

    @Test public void xiaozhiServerDownIsReportedNotHanging() throws Exception {
        route = null;   // OTA trả 404
        start("mode", "xiaozhi", "xzOtaUrl", base + "/xiaozhi/ota/");
        waitFor("báo lỗi máy chủ", () -> get("/api/status").getString("xzStatus").startsWith("lỗi kết nối máy chủ"), 8000);
        assertTrue(L.dump().contains("OTA lỗi 404"));
    }

    // ------------------------------------------------------------------ 6. Nhạc

    static Dispatcher withPiped(final Dispatcher inner) {
        return new Dispatcher() {
            @Override public MockResponse dispatch(RecordedRequest r) throws InterruptedException {
                try {
                    String p = r.getPath();
                    if (p.startsWith("/piped/search")) {
                        return json(new JSONObject().put("items", new JSONArray()
                                .put(new JSONObject().put("type", "channel").put("url", "/channel/x"))
                                .put(new JSONObject().put("url", "/watch?v=AAAAAAAAAAA").put("title", "Lạc Trôi"))));
                    }
                    if (p.startsWith("/piped/streams/AAAAAAAAAAA")) {
                        return json(new JSONObject().put("title", "Lạc Trôi").put("audioStreams", new JSONArray()
                                .put(new JSONObject().put("url", base + "/audio/a.webm").put("mimeType", "audio/webm").put("bitrate", 160000))
                                .put(new JSONObject().put("url", base + "/audio/a.m4a").put("mimeType", "audio/mp4").put("bitrate", 128000))));
                    }
                } catch (Exception ignored) { }
                return inner != null ? inner.dispatch(r) : new MockResponse().setResponseCode(404);
            }
        };
    }

    @Test public void musicByNameViaPipedPicksM4a() throws Exception {
        route = withPiped(null);
        start("mode", "claude", "musicPiped", "true");
        JSONObject r = post("/api/play", "{\"url\":\"lạc trôi\"}");
        assertTrue(r.toString(), r.getBoolean("ok"));
        assertEquals("Lạc Trôi", r.getString("title"));
        waitFor("đang phát", () -> svc.player.isPlaying(), 5000);
        assertEquals("Lạc Trôi", get("/api/status").getString("musicUrl"));
        assertTrue(seenPath("/piped/search").get(0).getPath().contains("q=l%E1%BA%A1c%20tr%C3%B4i")
                || seenPath("/piped/search").get(0).getPath().contains("q=l%E1%BA%A1c+tr%C3%B4i"));
        assertTrue(L.dump().contains("Đang phát: Lạc Trôi"));
        post("/api/stop", "{}");
        assertFalse(svc.player.isPlaying());
    }

    @Test public void zingLinkWithoutMusicServerSearchesSongName() throws Exception {
        route = withPiped(null);
        start("mode", "claude", "musicPiped", "true");
        JSONObject r = post("/api/play", "{\"url\":\"https://zingmp3.vn/bai-hat/Mua-Dong-Chua-Bao-Gio-Toi-Uyen-Linh-Vu/vEeFGLlJl5F0.html\"}");
        assertTrue(r.toString(), r.getBoolean("ok"));
        String q = java.net.URLDecoder.decode(seenPath("/piped/search").get(0).getPath(), "UTF-8");
        assertTrue(q, q.contains("q=Mua Dong Chua Bao Gio Toi Uyen Linh Vu"));
    }

    @Test public void musicServerPlaylistAndNext() throws Exception {
        route = new Dispatcher() {
            @Override public MockResponse dispatch(RecordedRequest r) {
                try {
                    String p = java.net.URLDecoder.decode(r.getPath(), "UTF-8");
                    if (p.startsWith("/ms/resolve?q=https://zingmp3.vn/album")) {
                        return json(new JSONObject().put("ok", true).put("title", "Bài 1").put("stream", "/stream/k1.m4a")
                                .put("entries", new JSONArray().put(new JSONObject().put("title", "Bài 1").put("q", "u1"))
                                        .put(new JSONObject().put("title", "Bài 2").put("q", "u2"))));
                    }
                    if (p.equals("/ms/health")) return json(new JSONObject().put("ok", true).put("yt_dlp", "2026.12.12").put("ffmpeg", true));
                    if (p.equals("/ms/resolve?q=u2")) {
                        return json(new JSONObject().put("ok", true).put("title", "Bài 2").put("stream", "/stream/k2.m4a"));
                    }
                } catch (Exception ignored) { }
                return new MockResponse().setResponseCode(404);
            }
        };
        start("mode", "claude", "musicServer", base + "/ms/");
        JSONObject chk = post("/api/musiccheck", "{}");                          // nút "Kiểm tra" trong Cài đặt
        assertTrue(chk.toString(), chk.getBoolean("ok"));
        assertTrue(chk.getBoolean("ffmpeg"));
        assertEquals("2026.12.12", chk.getString("yt_dlp"));
        assertTrue(get("/api/status").getBoolean("musicServer"));
        JSONObject r = post("/api/play", "{\"url\":\"https://zingmp3.vn/album/Hay-Nhat/ZABC.html\"}");
        assertEquals("Bài 1 (+1 bài tiếp theo)", r.getString("title"));
        waitFor("đang phát bài 1", () -> svc.player.isPlaying(), 5000);
        assertEquals(1, get("/api/status").getInt("queue"));
        post("/api/next", "{}");
        waitFor("chuyển sang bài 2", () -> svc.player.isPlaying() && "Bài 2".equals(svc.player.title()), 8000);
        assertTrue(L.dump().contains("Đang phát: Bài 2"));
        post("/api/next", "{}");                                                 // hết danh sách
        waitFor("dừng khi hết danh sách", () -> !svc.player.isPlaying(), 5000);
    }

    @Test public void musicErrorsAreClear() throws Exception {
        route = null;   // Piped hỏng hết
        start("mode", "claude", "musicServer", "http://127.0.0.1:1");           // máy chủ nhạc không bật
        JSONObject r = post("/api/play", "{\"url\":\"lạc trôi\"}");
        assertFalse(r.getBoolean("ok"));
        assertTrue(r.getString("error"), r.getString("error").contains("Không tìm được bài"));
        assertTrue(L.dump().contains("Máy chủ nhạc lỗi"));
        assertFalse(post("/api/play", "{\"url\":\"\"}").getBoolean("ok"));
        JSONObject chk = post("/api/musiccheck", "{}");
        assertFalse(chk.getBoolean("ok"));
        assertTrue(chk.getString("error"), chk.getString("error").contains("Không kết nối được máy chủ nhạc"));
    }

    @Test public void internetRadioByButtonAndVoice() throws Exception {
        route = new Dispatcher() {
            @Override public MockResponse dispatch(RecordedRequest r) {
                try {
                    String p = java.net.URLDecoder.decode(r.getPath(), "UTF-8");
                    if (p.startsWith("/radio/json/stations/search") && p.contains("countrycode=VN")) {
                        return json(new JSONArray()
                                .put(new JSONObject().put("name", "VOV GT hỏng").put("url_resolved", "http://x/broken").put("lastcheckok", 0).put("codec", "MP3"))
                                .put(new JSONObject().put("name", "VOV video").put("url_resolved", "http://x/v").put("lastcheckok", 1).put("codec", "FLV"))
                                .put(new JSONObject().put("name", " VOV Giao Thông Hà Nội ").put("stationuuid", "uuid-1")
                                        .put("url_resolved", base + "/stream/vovgt.aac").put("lastcheckok", 1).put("codec", "AAC+")));
                    }
                    if (p.startsWith("/radio/json/url/uuid-1")) return json(new JSONObject().put("ok", true));
                } catch (Exception ignored) { }
                return new MockResponse().setResponseCode(404);
            }
        };
        start("mode", "claude", "claudeKey", "k");
        JSONObject r = post("/api/play", "{\"url\":\"radio: Joy FM\"}");          // không có sẵn: tìm trong danh bạ
        assertTrue(r.toString(), r.getBoolean("ok"));
        assertEquals("Radio VOV Giao Thông Hà Nội", r.getString("title"));
        waitFor("đang phát radio", () -> svc.player.isPlaying(), 5000);
        waitFor("báo lượt nghe cho danh bạ", () -> !seenPath("/radio/json/url/uuid-1").isEmpty(), 5000);
        RecordedRequest q = seenPath("/radio/json/stations/search").get(0);
        assertEquals("R1TroLy/1.4", q.getHeader("User-Agent"));
        post("/api/stop", "{}");
        int dirCalls = seenPath("/radio/json/stations/search").size();
        assertEquals("Đang mở đài vov giao thông.", post("/api/ask", "{\"text\":\"Mở đài VOV giao thông\"}").getString("answer"));
        waitFor("phát radio từ lệnh nói", () -> svc.player.isPlaying(), 5000);
        assertEquals("Radio VOV Giao thông Hà Nội", svc.player.title());               // đài VOV có sẵn
        assertEquals(dirCalls, seenPath("/radio/json/stations/search").size());          // không cần hỏi danh bạ
        assertEquals(0, seenPath("/v1/messages").size());
    }

    @Test public void relayServesRangesInChunks() throws Exception {
        final byte[] data = new byte[2_600_000];                                  // 2,6 MB: phải chia 3 đoạn 1 MB
        for (int i = 0; i < data.length; i++) data[i] = (byte) (i * 31 + (i >> 8));
        final List<String> ranges = new CopyOnWriteArrayList<>();
        final List<String> uas = new CopyOnWriteArrayList<>();
        route = new Dispatcher() {
            @Override public MockResponse dispatch(RecordedRequest r) {
                if (!r.getPath().startsWith("/media/a.m4a")) return new MockResponse().setResponseCode(404);
                String rg = r.getHeader("Range"); ranges.add(rg); uas.add(r.getHeader("User-Agent"));
                long[] x = Relay.parseRange(rg);
                int a = (int) x[0], b = (int) Math.min(x[1] < 0 ? data.length - 1 : x[1], data.length - 1);
                okio.Buffer body = new okio.Buffer().write(data, a, b - a + 1);
                return new MockResponse().setResponseCode(206).setHeader("Content-Range", "bytes " + a + "-" + b + "/" + data.length)
                        .setHeader("Content-Type", "audio/mp4").setBody(body);
            }
        };
        start("mode", "claude");
        java.util.Map<String, String> h = new java.util.HashMap<>();
        h.put("User-Agent", "visionOS-test");
        String url = Relay.register(base + "/media/a.m4a?x=1", h, "m4a");
        assertTrue(url, url.startsWith("http://127.0.0.1:" + WebServer.port + "/relay/") && url.endsWith(".m4a"));
        try (Response r = http.newCall(new Request.Builder().url(url).build()).execute()) {       // phát từ đầu
            assertEquals(200, r.code());
            assertEquals(String.valueOf(data.length), r.header("Content-Length"));
            assertTrue(java.util.Arrays.equals(data, r.body().bytes()));
        }
        assertEquals(3, ranges.size());                                            // 3 đoạn 1 MB
        assertEquals("bytes=0-1048575", ranges.get(0));
        assertEquals("visionOS-test", uas.get(0));                                // gửi đúng header nguồn yêu cầu
        ranges.clear();
        try (Response r = http.newCall(new Request.Builder().url(url).header("Range", "bytes=2000000-2000999").build()).execute()) {   // tua
            assertEquals(206, r.code());
            assertEquals("bytes 2000000-2000999/" + data.length, r.header("Content-Range"));
            assertTrue(java.util.Arrays.equals(java.util.Arrays.copyOfRange(data, 2000000, 2001000), r.body().bytes()));
        }
        assertEquals("bytes=2000000-2000999", ranges.get(0));
        try (Response r = http.newCall(new Request.Builder().url("http://127.0.0.1:" + WebServer.port + "/relay/khongco.m4a").build()).execute()) {
            assertEquals(404, r.code());
        }
    }

    /** 2.26: YouTube cho tải 1 MB đầu rồi trả 403: xin đường dẫn khác, tải tiếp đúng chỗ; vẫn bị chặn thì thôi, tìm bản khác. */
    @Test public void relayRenewsRefusedLink() throws Exception {
        final byte[] data = new byte[2_600_000];
        for (int i = 0; i < data.length; i++) data[i] = (byte) (i * 31 + (i >> 8));
        final List<String> hits = new CopyOnWriteArrayList<>();
        route = new Dispatcher() {
            @Override public MockResponse dispatch(RecordedRequest r) {
                try {
                    String p = r.getPath();
                    if (p.startsWith("/nct/search/song")) return json(new JSONObject().put("code", 0).put("data", new JSONObject().put("songs", new JSONArray()
                            .put(new JSONObject().put("key", "SAI").put("name", "Bài Ca Tết Cho Em").put("artistName", "Người Khác"))
                            .put(new JSONObject().put("key", "DUNG").put("name", "Bài Ca Tết Cho Em").put("artistName", "Quang Lê")))));
                    if (p.startsWith("/nct/song/detail/")) return json(new JSONObject().put("code", 0).put("data", new JSONObject().put("streamURL", new JSONArray()
                            .put(new JSONObject().put("onlyVIP", false).put("status", 1).put("type", "128").put("stream", base + "/audio/" + p.replaceAll(".*/", "") + ".mp3")))));
                    if (!p.startsWith("/yt/")) return new MockResponse().setResponseCode(404);
                    long[] x = Relay.parseRange(r.getHeader("Range"));
                    hits.add(p + "@" + x[0]);
                    int len = p.startsWith("/yt/khac") ? data.length - 7 : data.length;           // đường dẫn trỏ tới file khác: không được nối vào
                    if (x[0] >= Relay.CHUNK && !p.startsWith("/yt/tot") && !p.startsWith("/yt/khac")) return new MockResponse().setResponseCode(403);
                    int a = (int) x[0], b = (int) Math.min(x[1] < 0 ? len - 1 : x[1], len - 1);
                    return new MockResponse().setResponseCode(206).setHeader("Content-Range", "bytes " + a + "-" + b + "/" + len)
                            .setBody(new okio.Buffer().write(data, a, b - a + 1));
                } catch (Exception e) { return new MockResponse().setResponseCode(500); }
            }
        };
        start("mode", "claude");
        final java.util.Map<String, String> h = new java.util.HashMap<>();
        final String[] links = {"/yt/chan2", "/yt/khac", "/yt/tot"};
        final int[] n = {0};
        String url = Relay.register(new Relay.Link(base + "/yt/chan1", h), "m4a", Relay.PASS, () -> new Relay.Link(base + links[n[0]++], h));
        try (Response r = http.newCall(new Request.Builder().url(url).build()).execute()) {
            assertEquals(String.valueOf(data.length), r.header("Content-Length"));
            assertTrue("nối đúng từng byte", java.util.Arrays.equals(data, r.body().bytes()));
        }
        assertEquals(3, n[0]);
        assertEquals("[/yt/chan1@0, /yt/chan1@1048576, /yt/chan2@1048576, /yt/khac@1048576, /yt/tot@1048576, /yt/tot@2097152]", hits.toString());
        assertFalse(Relay.refused(url));

        n[0] = 0;
        String bad = Relay.register(new Relay.Link(base + "/yt/chan1", h), "m4a", Relay.PASS, () -> { n[0]++; return new Relay.Link(base + "/yt/chan1", h); });
        for (int i = 0; i < 6; i++)                                                        // trình phát hỏi lại nhiều lần: không xin mãi
            try (Response r = http.newCall(new Request.Builder().url(bad).header("Range", "bytes=1048576-").build()).execute()) { assertEquals(502, r.code()); }
        assertEquals(Relay.MAX, n[0]);
        assertTrue(Relay.refused(bad));

        Object ds = org.robolectric.shadows.util.DataSource.class.getMethod("toDataSource", String.class).invoke(null, bad);
        ShadowMediaPlayer.addException((org.robolectric.shadows.util.DataSource) ds, new java.io.IOException("403"));
        Music.Item it = new Music.Item("PBN 101 | Quang Lê - Bài Ca Tết Cho Em (Quốc Dũng)", "yt:aaaaaaaaaaa", bad);
        svc.player.playList(new java.util.ArrayList<>(java.util.Arrays.asList(it, new Music.Item("Bài kế", "yt:aaaaaaaaaab", base + "/audio/ke.mp3"))), 0);
        waitFor("phát bản trên NhacCuaTui", () -> svc.player.isPlaying(), 5000);
        assertEquals(it.title, svc.player.title());
        assertEquals(base + "/audio/DUNG.mp3", it.url);

        Music.Item lạ = new Music.Item("Bài không có ở đâu", "yt:aaaaaaaaaac", bad);
        svc.player.playList(new java.util.ArrayList<>(java.util.Arrays.asList(lạ, new Music.Item("Bài kế", "yt:aaaaaaaaaab", base + "/audio/ke.mp3"))), 0);
        waitFor("không có bản khớp thì sang bài kế", () -> svc.player.isPlaying() && "Bài kế".equals(svc.player.title()), 5000);
        post("/api/stop", "{}");
    }

    /** Bản 1.8: thư viện YouTube ném NoSuchMethodError trên Android 5.1 làm chết cả app. Giờ app phải sống và tìm nguồn khác. */
    @Test public void youtubeLibraryErrorDoesNotKillAppAndFallsBack() throws Exception {
        System.clearProperty("r1.ytOff");
        System.setProperty("r1.ytError", "1");
        try {
            route = withPiped(null);
            start("mode", "claude", "musicPiped", "true");
            JSONObject r = post("/api/play", "{\"url\":\"lạc trôi\"}");
            assertTrue(r.toString(), r.getBoolean("ok"));                         // YouTube lỗi -> NhacCuaTui (404) -> Piped
            assertEquals("Lạc Trôi", r.getString("title"));
            assertTrue(L.dump(), L.dump().contains("Thư viện YouTube lỗi trên loa"));
            waitFor("loa nói xong câu chúc rồi sẵn sàng, trang điều khiển vẫn trả lời", () -> "sẵn sàng".equals(get("/api/status").getString("state")), 8000);
            assertTrue(svc.player.isPlaying());
            post("/api/stop", "{}");
        } finally {
            System.clearProperty("r1.ytError");
            System.setProperty("r1.ytOff", "1");
        }
    }

    /** Tìm bài có ảnh bìa (NhacCuaTui giả), Phát / + / danh sách chờ / bài trước / tạm dừng; VOV bằng giọng nói. */
    @Test public void searchListQueueAndVoiceVov() throws Exception {
        route = new Dispatcher() {
            @Override public MockResponse dispatch(RecordedRequest r) {
                try {
                    String p = r.getPath();
                    if (p.startsWith("/nct/search/song")) {
                        JSONArray songs = new JSONArray();
                        for (int i = 1; i <= 3; i++) songs.put(new JSONObject().put("key", "KEY" + i).put("name", "Bài " + i)
                                .put("artistName", "Ca sĩ " + i).put("thumbnail", "https://img.example/" + i + ".jpg").put("duration", 200 + i));
                        return json(new JSONObject().put("code", 0).put("data", new JSONObject().put("songs", songs)));
                    }
                    if (p.startsWith("/nct/song/detail/")) {
                        return json(new JSONObject().put("code", 0).put("data", new JSONObject().put("streamURL", new JSONArray()
                                .put(new JSONObject().put("onlyVIP", false).put("status", 1).put("type", "128").put("stream", base + "/audio/a.mp3")))));
                    }
                } catch (Exception ignored) { }
                return new MockResponse().setResponseCode(404);
            }
        };
        start("mode", "claude");
        JSONObject r = post("/api/search", "{\"q\":\"bài\",\"src\":\"nct\"}");
        JSONArray items = r.getJSONArray("items");
        assertEquals(3, items.length());
        assertEquals("Ca sĩ 1", items.getJSONObject(0).getString("artist"));
        assertEquals("https://img.example/1.jpg", items.getJSONObject(0).getString("thumb"));
        assertEquals(201, items.getJSONObject(0).getInt("dur"));
        assertEquals("nct:KEY1", items.getJSONObject(0).getString("q"));
        JSONObject p = post("/api/playitem", new JSONObject().put("items", items).put("index", 1).toString());
        assertEquals("Bài 2", p.getString("title"));
        waitFor("phát bài 2", () -> "Bài 2".equals(svc.player.title()), 5000);
        JSONObject st = get("/api/status");
        assertEquals("Ca sĩ 2", st.getString("musicArtist"));
        assertEquals("https://img.example/2.jpg", st.getString("musicThumb"));
        assertTrue(st.has("pos") && st.has("dur") && st.has("otherMusic"));
        JSONObject add = post("/api/playitem", new JSONObject().put("items", new JSONArray().put(items.getJSONObject(0))).put("add", true).toString());
        assertTrue(add.toString(), add.getBoolean("ok"));
        JSONObject q = get("/api/queue");
        assertEquals(4, q.getJSONArray("items").length());                     // Bài 1, 2, 3 + Bài 1 thêm vào cuối
        assertEquals(1, q.getInt("index"));
        post("/api/prev", "{}");
        waitFor("lùi về bài 1", () -> "Bài 1".equals(svc.player.title()), 5000);
        post("/api/jump", "{\"index\":2}");
        waitFor("nhảy tới bài 3", () -> "Bài 3".equals(svc.player.title()), 5000);
        JSONObject bad = post("/api/playitem", "{\"items\":[{\"q\":\"http://evil/x\",\"title\":\"x\"}]}");
        assertFalse(bad.getBoolean("ok"));                                     // chỉ nhận bài yt: / nct:
        assertEquals("Đang mở đài vov một.", post("/api/ask", "{\"text\":\"Mở đài VOV một\"}").getString("answer"));
        waitFor("phát VOV1", () -> svc.player.title().equals("Radio VOV1"), 5000);
        assertEquals("Đang mở đài vov giao thông.", post("/api/ask", "{\"text\":\"Mở VOV giao thông\"}").getString("answer"));
        waitFor("phát VOV GT", () -> svc.player.title().startsWith("Radio VOV Giao thông"), 5000);
        post("/api/stop", "{}");
    }

    /** 2.1: hẹn giờ / báo thức / tắt nhạc, bài yêu thích, thời tiết, nhật ký lỗi lưu ra file. */
    @Test public void timersFavoritesWeatherAndErrorLog() throws Exception {
        System.setProperty("r1.geoApi", base + "/geo");
        System.setProperty("r1.weatherApi", base + "/wx");
        route = new Dispatcher() {
            @Override public MockResponse dispatch(RecordedRequest r) {
                try {
                    if (r.getPath().startsWith("/geo")) return json(new JSONObject().put("results", new JSONArray()
                            .put(new JSONObject().put("name", "Da Nang").put("latitude", 16.0).put("longitude", 108.2).put("country_code", "US"))
                            .put(new JSONObject().put("name", "Đà Nẵng").put("latitude", 16.07).put("longitude", 108.22).put("country_code", "VN"))));
                    if (r.getPath().startsWith("/wx")) return json(new JSONObject("{\"current\":{\"temperature_2m\":24.4,\"apparent_temperature\":25,"
                            + "\"relative_humidity_2m\":80,\"weather_code\":3},\"daily\":{\"weather_code\":[3,63],\"temperature_2m_max\":[27.2,25],"
                            + "\"temperature_2m_min\":[20.1,19],\"precipitation_probability_max\":[40,75]}}"));
                } catch (Exception ignored) { }
                return new MockResponse().setResponseCode(404);
            }
        };
        start("mode", "claude");
        // ---- Hẹn giờ
        assertEquals("Đã hẹn giờ 10 phút.", post("/api/ask", "{\"text\":\"Hẹn giờ 10 phút\"}").getString("answer"));
        assertEquals("Nhạc sẽ tắt sau 30 phút.", post("/api/ask", "{\"text\":\"tắt nhạc sau 30 phút\"}").getString("answer"));
        JSONObject al = post("/api/timers", "{\"action\":\"add\",\"text\":\"báo thức 6 giờ sáng mở VOV\"}");
        assertTrue(al.toString(), al.getString("message").startsWith("Đã đặt báo thức 6 giờ sáng"));
        assertFalse(post("/api/timers", "{\"action\":\"add\",\"text\":\"xin chào\"}").getBoolean("ok"));
        JSONArray tm = get("/api/status").getJSONArray("timers");
        assertEquals(3, tm.length());
        assertEquals("countdown", tm.getJSONObject(0).getString("kind"));
        assertTrue(post("/api/ask", "{\"text\":\"còn bao lâu\"}").getString("answer").startsWith("Hẹn giờ còn"));
        int alarmId = tm.getJSONObject(2).getInt("id");
        assertEquals(2, post("/api/timers", "{\"action\":\"cancel\",\"id\":" + alarmId + "}").getJSONArray("items").length());
        assertEquals("Đã hủy 2 hẹn giờ.", post("/api/ask", "{\"text\":\"hủy hẹn giờ\"}").getString("answer"));
        assertEquals("Không có báo thức nào.", post("/api/ask", "{\"text\":\"hủy báo thức\"}").getString("answer"));
        post("/api/ask", "{\"text\":\"hẹn giờ 1 giây\"}");
        waitFor("hết giờ thì kêu", () -> L.dump().contains("Tới giờ: countdown"), 5000);
        waitFor("kêu xong", () -> !svc.ringing, 15000);
        // ---- Hẹn giờ tắt nhạc + bài yêu thích
        post("/api/ask", "{\"text\":\"Mở đài VOV một\"}");
        waitFor("phát VOV1", () -> svc.player.isPlaying() && "Radio VOV1".equals(svc.player.title()), 5000);
        assertEquals("Đã lưu Radio VOV1 vào yêu thích.", post("/api/ask", "{\"text\":\"thích bài này\"}").getString("answer"));
        assertEquals("Bài này đã có trong yêu thích rồi.", post("/api/ask", "{\"text\":\"lưu bài này vào yêu thích\"}").getString("answer"));
        assertTrue(get("/api/status").getBoolean("fav"));
        assertEquals(1, get("/api/fav").getJSONArray("items").length());
        post("/api/ask", "{\"text\":\"tắt nhạc sau 2 giây\"}");
        waitFor("hẹn giờ tắt nhạc", () -> !svc.player.isPlaying() && L.dump().contains("Hẹn giờ tắt nhạc: đã tắt"), 6000);
        assertTrue(post("/api/ask", "{\"text\":\"mở nhạc yêu thích\"}").getString("answer").startsWith("Mình mở 1 bài yêu thích cho bạn rồi nhé. "));
        waitFor("phát lại bài yêu thích", () -> svc.player.isPlaying() && "Radio VOV1".equals(svc.player.title()), 5000);
        assertFalse(post("/api/fav", "{\"action\":\"toggle\"}").getBoolean("fav"));
        assertEquals(0, get("/api/fav").getJSONArray("items").length());
        post("/api/stop", "{}");
        // ---- Thời tiết
        String w = post("/api/ask", "{\"text\":\"thời tiết ở Đà Nẵng thế nào\"}").getString("answer");
        assertEquals("Đà Nẵng bây giờ trời nhiều mây, 24 độ, độ ẩm 80 phần trăm. Hôm nay từ 20 đến 27 độ, khả năng mưa 40 phần trăm.", w);
        String wx = seenPath("/wx").get(0).getPath();
        assertTrue(wx, wx.contains("latitude=16.068") && wx.contains("timezone=Asia%2FHo_Chi_Minh"));
        assertTrue(post("/api/weather", "{\"place\":\"Đà Nẵng\",\"day\":1}").getString("text").startsWith("Ngày mai ở Đà Nẵng có mưa vừa"));
        // ---- Nhật ký lỗi: lưu ra file, tải về được, xóa được
        L.e("Lỗi thử nghiệm", new RuntimeException("hỏng"));
        JSONObject er = get("/api/errors");
        assertTrue(er.getString("text"), er.getString("text").contains("Lỗi thử nghiệm — java.lang.RuntimeException: hỏng\n    at "));
        assertTrue(get("/api/status").getInt("errors") >= 1);
        try (Response r = http.newCall(new Request.Builder().url(url("/api/report")).build()).execute()) {
            assertTrue(String.valueOf(r.header("Content-Disposition")).contains("xluc-r1-nhat-ky.txt"));
            String body = r.body().string();
            assertTrue(body, body.contains("LỖI ĐÃ LƯU") && body.contains("Lỗi thử nghiệm") && body.contains("NHẬT KÝ GẦN ĐÂY"));
        }
        assertEquals(0, post("/api/errors", "{\"action\":\"clear\"}").getInt("count"));
    }

    /** 2.2: hỏi nhanh (giờ, Tết, tin tức), Home Assistant, DLNA, phát tiếp sau mất điện, âm lượng ban đêm. */
    @Test public void infoNewsHomeAssistantDlnaAndResume() throws Exception {
        route = new Dispatcher() {
            @Override public MockResponse dispatch(RecordedRequest r) {
                try {
                    String p = r.getPath();
                    if (p.startsWith("/rss")) return new MockResponse().setBody("<rss><channel><item><title><![CDATA[Tin một]]></title></item>"
                            + "<item><title>Tin hai</title></item></channel></rss>");
                    if (p.startsWith("/ha/api/conversation/process")) {
                        assertEquals("Bearer tok", r.getHeader("Authorization"));
                        String text = new JSONObject(r.getBody().readUtf8()).getString("text");
                        if (text.contains("phòng khách")) return json(new JSONObject("{\"response\":{\"response_type\":\"action_done\","
                                + "\"speech\":{\"plain\":{\"speech\":\"Đã bật đèn phòng khách\"}}}}"));
                        return json(new JSONObject("{\"response\":{\"response_type\":\"error\",\"data\":{\"code\":\"no_intent_match\"}}}"));
                    }
                    if (p.startsWith("/ha/api/")) return json(new JSONObject().put("message", "API running."));
                    if (p.startsWith("/v1/messages")) return json(new JSONObject().put("stop_reason", "end_turn").put("content",
                            new JSONArray().put(new JSONObject().put("type", "text").put("text", "Trợ lý trả lời"))));
                    if (p.startsWith("/audio/")) return new MockResponse().setHeader("Content-Type", "audio/mpeg").setBody("ID3");
                } catch (Exception ignored) { }
                return new MockResponse().setResponseCode(404);
            }
        };
        // Lần trước loa đang phát VOV1 thì mất điện
        java.io.File rf = new java.io.File(RuntimeEnvironment.getApplication().getFilesDir(), "resume.json");
        java.util.List<Music.Item> q = new java.util.ArrayList<>();
        q.add(new Music.Item("Radio VOV1", "radio: VOV1", null));
        try (java.io.FileOutputStream o = new java.io.FileOutputStream(rf)) {
            o.write(Resume.json(q, 0, 0, 40, true, System.currentTimeMillis() - 60000).toString().getBytes("UTF-8"));
        }
        start("mode", "claude", "claudeKey", "k", "newsRss", base + "/rss", "haUrl", base + "/ha", "haToken", "tok", "dlnaName", "Loa thử");
        waitFor("phát tiếp sau khi mất điện", () -> svc.player.isPlaying() && "Radio VOV1".equals(svc.player.title()), 20000);
        assertTrue(L.dump().contains("Phát tiếp sau khi loa khởi động lại: Radio VOV1"));
        post("/api/stop", "{}");
        // ---- Hỏi nhanh
        assertTrue(post("/api/ask", "{\"text\":\"Mấy giờ rồi\"}").getString("answer").startsWith("Bây giờ là "));
        assertTrue(post("/api/ask", "{\"text\":\"còn bao nhiêu ngày nữa là tết\"}").getString("answer").contains("là Tết"));
        assertEquals("Tin mới trên báo. Một: Tin một. Hai: Tin hai.", post("/api/ask", "{\"text\":\"đọc tin tức\"}").getString("answer"));
        // ---- Home Assistant: hiểu thì HA làm, không hiểu thì trợ lý trả lời
        assertEquals("Đã bật đèn phòng khách", post("/api/ask", "{\"text\":\"Bật đèn phòng khách\"}").getString("answer"));
        assertEquals("Trợ lý trả lời", post("/api/ask", "{\"text\":\"bật mí cho tôi một bí mật\"}").getString("answer"));
        assertEquals("Đã tắt đèn.", post("/api/ask", "{\"text\":\"tắt đèn\"}").getString("answer"));   // đèn của loa
        assertTrue(post("/api/hatest", "{}").getString("voice").contains("kết nối được"));
        // ---- DLNA: mô tả + điện thoại gửi bài tới loa
        try (Response r = http.newCall(new Request.Builder().url(url("/dlna/desc.xml")).build()).execute()) {
            assertTrue(r.body().string().contains("<friendlyName>Loa thử</friendlyName>"));
        }
        String meta = "&lt;DIDL-Lite&gt;&lt;item&gt;&lt;dc:title&gt;Bài từ điện thoại&lt;/dc:title&gt;&lt;/item&gt;&lt;/DIDL-Lite&gt;";
        Request soap = new Request.Builder().url(url("/dlna/AVTransport/control"))
                .header("SOAPACTION", "\"urn:schemas-upnp-org:service:AVTransport:1#SetAVTransportURI\"")
                .post(RequestBody.create(MediaType.parse("text/xml"), "<s:Envelope><s:Body><u:SetAVTransportURI><InstanceID>0</InstanceID><CurrentURI>"
                        + base + "/audio/dt.mp3</CurrentURI><CurrentURIMetaData>" + meta + "</CurrentURIMetaData></u:SetAVTransportURI></s:Body></s:Envelope>")).build();
        try (Response r = http.newCall(soap).execute()) { assertEquals(200, r.code()); }
        waitFor("phát bài từ điện thoại", () -> svc.player.isPlaying() && "Bài từ điện thoại".equals(svc.player.title()), 8000);
        Request info = new Request.Builder().url(url("/dlna/AVTransport/control"))
                .header("SOAPACTION", "\"urn:schemas-upnp-org:service:AVTransport:1#GetTransportInfo\"")
                .post(RequestBody.create(MediaType.parse("text/xml"), "<InstanceID>0</InstanceID>")).build();
        try (Response r = http.newCall(info).execute()) { assertTrue(r.body().string().contains("<CurrentTransportState>PLAYING</CurrentTransportState>")); }
        post("/api/stop", "{}");
        // ---- Âm lượng ban đêm (cả ngày là "đêm" để thử)
        svc.setVolume(80);
        int h = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("Asia/Ho_Chi_Minh")).get(java.util.Calendar.HOUR_OF_DAY);
        post("/api/config", new JSONObject().put("nightVol", "true").put("nightVolFrom", String.valueOf(h))
                .put("nightVolTo", String.valueOf((h + 2) % 24)).put("nightVolMax", "30").toString());
        waitFor("ban đêm giảm âm lượng", () -> svc.getVolume() <= 34, 35000);
    }

    /** 2.3: AI miễn phí tự tìm trên mạng (gọi công cụ web_search), model không hỗ trợ công cụ thì hỏi thẳng; EQ không làm app lỗi. */
    @Test public void freeAiWebSearchAndEq() throws Exception {
        route = new Dispatcher() {
            @Override public MockResponse dispatch(RecordedRequest r) {
                try {
                    String p = r.getPath();
                    if (p.startsWith("/ddg")) return new MockResponse().setBody("<a class=\"result__a\" href=\"https://x.vn/\">Giá vàng SJC hôm nay</a>"
                            + "<a class=\"result__snippet\">Vàng SJC 150 triệu đồng một lượng</a>");
                    if (p.startsWith("/oa/chat/completions")) {
                        JSONObject b = new JSONObject(r.getBody().readUtf8());
                        String model = b.getString("model");
                        if (model.equals("m2") && b.has("tools")) return new MockResponse().setResponseCode(400)
                                .setBody("{\"error\":{\"message\":\"tools are not supported\"}}");
                        String all = b.getJSONArray("messages").toString();
                        if (b.has("tools") && !all.contains("\"role\":\"tool\"")) {
                            return json(new JSONObject().put("choices", new JSONArray().put(new JSONObject().put("message", new JSONObject()
                                    .put("role", "assistant").put("content", JSONObject.NULL).put("tool_calls", new JSONArray().put(new JSONObject()
                                            .put("id", "c1").put("type", "function").put("function", new JSONObject().put("name", "web_search")
                                                    .put("arguments", "{\"query\":\"giá vàng hôm nay\"}"))))))));
                        }
                        String ans = all.contains("150 triệu") ? "Giá vàng SJC khoảng 150 triệu đồng một lượng." : "Trả lời không tìm.";
                        return json(new JSONObject().put("choices", new JSONArray().put(new JSONObject().put("message",
                                new JSONObject().put("role", "assistant").put("content", ans)))));
                    }
                } catch (Exception ignored) { }
                return new MockResponse().setResponseCode(404);
            }
        };
        start("mode", "openai", "oaUrl", base + "/oa", "oaKey", "k", "oaModel", "m1", "webSearch", "true");
        assertEquals("Giá vàng SJC khoảng 150 triệu đồng một lượng.", post("/api/ask", "{\"text\":\"Giá vàng hôm nay bao nhiêu\"}").getString("answer"));
        String q = java.net.URLDecoder.decode(seenPath("/ddg").get(0).getBody().readUtf8(), "UTF-8");
        assertTrue(q, q.contains("q=giá vàng hôm nay"));
        assertTrue(L.dump().contains("Tìm trên mạng: giá vàng hôm nay"));
        post("/api/reset", "{}");
        post("/api/config", "{\"oaModel\":\"m2\"}");
        assertEquals("Trả lời không tìm.", post("/api/ask", "{\"text\":\"Kể chuyện vui\"}").getString("answer"));
        post("/api/reset", "{}");
        post("/api/config", "{\"webSearch\":\"false\",\"oaModel\":\"m1\"}");
        assertEquals("Trả lời không tìm.", post("/api/ask", "{\"text\":\"Giá vàng\"}").getString("answer"));
        // EQ: có hay không có bộ chỉnh âm, API vẫn trả lời
        JSONObject e = get("/api/eq");
        assertTrue(e.toString(), e.getBoolean("ok") && e.getJSONObject("eq").getJSONArray("presets").length() >= 5);
        assertTrue(post("/api/config", "{\"eqOn\":\"true\",\"eqPreset\":\"bass\"}").has("eqOn"));
        assertTrue(post("/api/eq", "{\"bands\":[300,0,-200]}").getBoolean("ok"));
        assertEquals("custom", svc.cfg.s("eqPreset"));
    }

    /** 2.4: danh sách phát tự tạo bằng giọng nói, nghe tiếp, kênh cập nhật thử nghiệm, nút quay về bản trước. */
    @Test public void playlistsChannelAndRollback() throws Exception {
        start("mode", "claude", "claudeKey", "k");
        assertEquals("Chưa có bài nào đang nghe dở.", post("/api/ask", "{\"text\":\"nghe tiếp\"}").getString("answer"));
        post("/api/ask", "{\"text\":\"Mở đài VOV một\"}");
        waitFor("phát VOV1", () -> svc.player.isPlaying() && "Radio VOV1".equals(svc.player.title()), 5000);
        assertEquals("Đã lưu 1 bài thành danh sách radio sáng.", post("/api/ask", "{\"text\":\"lưu danh sách này là radio sáng\"}").getString("answer"));
        post("/api/stop", "{}");
        assertTrue(post("/api/ask", "{\"text\":\"mở danh sách radio sáng\"}").getString("answer").startsWith("Mình mở danh sách radio sáng, 1 bài, cho bạn rồi nhé. "));
        waitFor("phát lại danh sách", () -> svc.player.isPlaying() && "Radio VOV1".equals(svc.player.title()), 5000);
        JSONObject pl = get("/api/playlists");
        assertEquals("radio sáng", pl.getJSONArray("lists").getJSONObject(0).getString("name"));
        assertEquals("Đã xóa danh sách radio sáng.", post("/api/ask", "{\"text\":\"xóa danh sách radio sáng\"}").getString("answer"));
        post("/api/stop", "{}");
        // Kênh cập nhật + quay về bản trước
        JSONObject u = get("/api/update");
        assertEquals("stable", u.getString("channel"));
        assertTrue(u.getString("url").endsWith("/ota/update.json"));
        assertFalse(u.getBoolean("canRollback"));
        post("/api/config", "{\"updateChannel\":\"beta\"}");
        assertTrue(get("/api/update").getString("url").endsWith("/ota/update-beta.json"));
        assertFalse(post("/api/update", "{\"action\":\"rollback\"}").getBoolean("ok"));
        // WiFi: xem mạng hiện tại, quét, mật khẩu sai độ dài thì báo lỗi rõ
        assertTrue(get("/api/wifi").has("info"));
        assertTrue(post("/api/wifi", "{\"action\":\"scan\"}").has("list"));
        JSONObject bad = post("/api/wifi", "{\"action\":\"connect\",\"ssid\":\"X\",\"password\":\"123\",\"sec\":\"psk\"}");
        assertTrue(bad.toString(), !bad.getBoolean("ok") && bad.getString("error").contains("8 đến 63"));
    }

    /** 2.5: bấm nút 3 lần bật / tắt Bluetooth; nói "bật bluetooth lên"; âm lượng báo thức riêng rồi trả lại âm lượng cũ. */
    @Test public void buttonBluetoothAndAlarmVolume() throws Exception {
        start("mode", "claude", "claudeKey", "k", "alarmVol", "80");
        svc.hardwareButton(); svc.hardwareButton(); svc.hardwareButton();
        waitFor("bấm 3 lần: bật Bluetooth", () -> svc.cfg.b("btOn"), 5000);
        assertTrue(L.dump().contains("Nút trên loa bấm 3 lần: bật Bluetooth"));
        assertTrue(post("/api/ask", "{\"text\":\"tắt bluetooth đi\"}").getString("answer").startsWith("Đã tắt"));
        assertFalse(svc.cfg.b("btOn"));
        assertTrue(post("/api/ask", "{\"text\":\"bật bluetooth lên\"}").getString("answer").startsWith("Đã bật Bluetooth"));
        // Nói "bật bluetooth" lần nữa (cài đặt đã là bật): vẫn phải bật lại thật, không bỏ qua
        String again = post("/api/ask", "{\"text\":\"bật bluetooth\"}").getString("answer");
        assertTrue(again, again.startsWith("Đã bật Bluetooth"));
        int applied = L.dump().split("Bluetooth: Đã bật Bluetooth", -1).length - 1;
        assertTrue("bật lại thật: " + applied, applied >= 2);
        // Hình nền: tải ảnh động lên, trang lấy lại được; file không phải ảnh thì từ chối; gửi rỗng = bỏ
        byte[] gif = "GIF89a\u0001\u0000\u0001\u0000xxxxxxxx".getBytes("ISO-8859-1");
        try (Response r = http.newCall(new Request.Builder().url(url("/api/bgupload")).post(RequestBody.create(MediaType.parse("image/gif"), gif)).build()).execute()) {
            assertTrue(new JSONObject(r.body().string()).getBoolean("ok"));
        }
        assertFalse("0".equals(svc.cfg.s("bgImage")));
        try (Response r = http.newCall(new Request.Builder().url(url("/bg?v=1")).build()).execute()) {
            assertEquals("image/gif", r.header("Content-Type"));
            assertEquals(gif.length, r.body().bytes().length);
        }
        try (Response r = http.newCall(new Request.Builder().url(url("/api/bgupload")).post(RequestBody.create(MediaType.parse("text/html"), "<html>")).build()).execute()) {
            assertFalse(new JSONObject(r.body().string()).getBoolean("ok"));
        }
        try (Response r = http.newCall(new Request.Builder().url(url("/api/bgupload")).post(RequestBody.create(MediaType.parse("image/gif"), new byte[0])).build()).execute()) {
            assertEquals("0", new JSONObject(r.body().string()).getString("bgImage"));
        }
        // Báo thức kêu ở 80% rồi trả lại 30%
        svc.setVolume(30);
        post("/api/ask", "{\"text\":\"hẹn giờ 1 giây\"}");
        waitFor("kêu ở âm lượng báo thức", () -> svc.getVolume() >= 78, 6000);
        waitFor("kêu xong trả lại âm lượng (" + svc.getVolume() + ")", () -> !svc.ringing && Math.abs(svc.getVolume() - 30) <= 7, 45000);
    }

    private String askA(String q) throws Exception { return post("/api/ask", new JSONObject().put("text", q).toString()).getString("answer"); }

    /** 2.18: chế độ đi ngủ bằng giọng nói và trang web: bật tắt từng tiếng, âm lượng nhỏ lại rồi trả lại. */
    @Test public void sleepModeByVoiceAndWeb() throws Exception {
        start("mode", "claude", "claudeKey", "k", "sleepVol", "35");
        svc.setVolume(60);
        final int v0 = svc.getVolume();
        assertTrue(askA("bật tiếng mưa và tiếng sấm").startsWith("Mình đã bật mưa rơi và sấm xa rồi nhé. "));
        JSONObject sl = get("/api/status").getJSONObject("sleep");
        assertTrue(sl.toString(), sl.getBoolean("on") && !sl.getBoolean("mode") && sl.getJSONObject("mix").length() == 2 && sl.getLong("left") > 55 * 60000L);
        assertEquals(v0, svc.getVolume());
        assertEquals("Đã tắt sấm xa.", askA("tắt sấm"));
        assertEquals("Đã cho mưa rơi to hơn.", askA("tiếng mưa to hơn"));
        assertEquals(85, get("/api/status").getJSONObject("sleep").getJSONObject("mix").getInt("rain"));
        String a = askA("loa ơi, bật chế độ đi ngủ 30 phút");
        assertTrue(a, a.startsWith("Chúc bạn ngủ ngon. Mình bật") && a.contains("tự tắt sau 30 phút"));
        assertTrue("nhỏ lại " + svc.getVolume(), svc.getVolume() <= 40);
        assertTrue(svc.sleep.mode());
        assertEquals("Đã tắt hết âm thanh.", askA("tắt hết âm thanh"));
        assertTrue("vẫn trong giờ ngủ", svc.sleep.mode() && svc.getVolume() <= 40);
        waitFor("im hẳn", () -> !svc.sleep.on(), 8000);
        assertTrue(svc.getVolume() <= 40);
        assertTrue(askA("tôi dậy rồi").contains("Đã tắt chế độ ngủ"));
        waitFor("trả âm lượng cũ", () -> svc.getVolume() == v0, 6000);
        // trang web
        assertTrue(svc.quietNow());
        assertEquals(24, post("/api/sleep", "{\"action\":\"catalog\"}").getJSONArray("sounds").length());
        JSONObject j = post("/api/sleep", "{\"action\":\"start\",\"mix\":\"fire:75,wind:35\",\"min\":0}");
        assertTrue(j.toString(), j.getBoolean("mode") && j.getLong("left") == 0 && j.getJSONObject("mix").getInt("fire") == 75);
        waitFor("bấm trên trang cũng chúc ngủ ngon", () -> { for (RecordedRequest q : seen) if (java.net.URLDecoder.decode(q.getPath(), "UTF-8").contains("Mình bật bếp củi")) return true; return false; }, 8000);
        assertTrue(svc.goodNight(), svc.goodNight().endsWith(", phát tới sáng."));
        assertFalse(post("/api/sleep", "{\"action\":\"set\",\"id\":\"khong-co\",\"vol\":50}").getBoolean("ok"));
        assertEquals(1, post("/api/sleep", "{\"action\":\"set\",\"id\":\"wind\",\"vol\":0}").getJSONObject("mix").length());
        assertFalse(post("/api/sleep", "{\"action\":\"stop\"}").getBoolean("mode"));
        waitFor("tắt êm rồi trả âm lượng", () -> svc.getVolume() == v0 && !svc.sleep.on(), 8000);
        assertEquals("nhớ bộ trộn lần trước", "fire:75", svc.cfg.s("sleepMix"));
    }

    private Timers.Entry ringIn(long ms) { return svc.timers.add(new Timers.Spec("add", Timers.ALARM, System.currentTimeMillis() + ms, 0, false, "thử", "")); }

    /** 2.18: báo thức kêu không chặn trợ lý; báo lại, tắt bằng giọng nói / nút; không đụng báo thức khác; trả âm lượng. */
    @Test public void alarmRingSnoozeStopAndCalendar() throws Exception {
        start("mode", "claude", "claudeKey", "k", "alarmVol", "80", "alarmBrief", "false", "alarmBtn", "snooze", "sleepVol", "30");
        svc.setVolume(50);
        final int v0 = svc.getVolume();
        JSONObject j = post("/api/timers", "{\"action\":\"alarm\",\"alarm\":{\"id\":0,\"hm\":390,\"days\":31,\"label\":\"Đi làm\",\"action\":\"\",\"on\":true,\"opt\":{\"sound\":\"rooster\"}}}");
        assertTrue(j.toString(), j.getString("message").contains("thứ hai đến thứ sáu"));
        askA("đi ngủ");
        assertTrue(svc.sleep.mode());
        ringIn(500);
        waitFor("báo thức kêu", () -> get("/api/status").getBoolean("alarmRing"), 5000);
        assertFalse("báo thức thì hết giờ ngủ", svc.sleep.mode());
        long t0 = System.currentTimeMillis();
        assertTrue(askA("mấy giờ rồi").contains("giờ"));
        assertTrue("đang kêu vẫn trả lời ngay", System.currentTimeMillis() - t0 < 6000);
        assertTrue("trả lời xong vẫn kêu tiếp", svc.ringAlarm());
        assertEquals("Được, 10 phút nữa mình gọi lại.", askA("báo lại sau 10 phút"));
        waitFor("thôi kêu, trả âm lượng trước lúc ngủ " + v0, () -> !svc.ringing && svc.getVolume() == v0, 8000);
        waitFor("có lần báo lại", () -> svc.timers.nextAlarm().opt.optBoolean("snoozed"), 3000);
        long left = svc.timers.nextAlarm().at - System.currentTimeMillis();
        assertTrue("" + left, left > 9 * 60000L && left <= 10 * 60000L);
        svc.timers.cancelId(svc.timers.nextAlarm().id);
        ringIn(500);
        waitFor("kêu lần 2", () -> svc.ringAlarm(), 5000);
        assertEquals("Đã tắt chuông.", askA("tắt báo thức"));
        waitFor("tắt", () -> !svc.ringing && svc.getVolume() == v0, 8000);
        assertEquals("báo thức hằng tuần còn nguyên", 1, svc.timers.all().size());
        assertTrue(svc.timers.nextAlarm() != null);
        ringIn(500);
        waitFor("kêu lần 3", () -> svc.ringAlarm(), 5000);
        svc.hardwareButton();
        waitFor("nút: báo lại", () -> L.dump().split("báo lại sau 5 phút", -1).length > 1, 8000);
        svc.hardwareButton();
        waitFor("nhấn lần nữa: tắt hẳn", () -> L.dump().contains("tắt hẳn báo thức") && svc.timers.all().size() == 1, 5000);
        sleep(700);
        assertFalse("nút tắt chuông không mở trò chuyện", L.dump().contains("Nút trên loa: nghe"));
        // hết giờ trong lúc báo thức kêu: đợi báo thức xong mới nhắc
        ringIn(300);
        waitFor("kêu lần 4", () -> svc.ringAlarm(), 5000);
        askA("hẹn giờ 1 giây");
        waitFor("hết giờ", () -> L.dump().contains("Tới giờ: countdown"), 5000);
        assertTrue(svc.ringAlarm());
        post("/api/timers", "{\"action\":\"stop\"}");
        waitFor("nhắc sau khi báo thức tắt", () -> svc.ringing && !svc.ringAlarm(), 8000);
        waitFor("xong hết", () -> !svc.ringing && svc.getVolume() == v0, 30000);
        assertTrue(askA("tắt báo thức").startsWith("Đã tắt báo thức"));
        assertEquals("Các báo thức đều đang tắt.", askA("có báo thức nào không"));
        assertTrue(askA("bật lại báo thức").startsWith("Đã bật lại."));
        assertTrue(askA("mai không cần báo thức").startsWith("Đã bỏ qua báo thức 6 giờ 30 sáng"));
        // ---- nhắc việc: mục riêng, âm lượng riêng
        svc.cfg.update(new JSONObject().put("remindVol", "20"));
        JSONObject rm = post("/api/timers", "{\"action\":\"alarm\",\"alarm\":{\"id\":0,\"kind\":\"remind\",\"hm\":1200,\"days\":127,\"label\":\"uống thuốc\",\"on\":true}}");
        assertTrue(rm.toString(), rm.getString("message").startsWith("Nhắc uống thuốc 8 giờ tối"));
        assertFalse(post("/api/timers", "{\"action\":\"alarm\",\"alarm\":{\"id\":0,\"kind\":\"remind\",\"hm\":1200}}").getBoolean("ok"));
        svc.timers.add(new Timers.Spec("add", Timers.REMIND, System.currentTimeMillis() + 300, 0, false, "thử nhắc", ""));
        waitFor("nhắc việc kêu nhỏ hơn báo thức", () -> svc.ringing && !svc.ringAlarm() && svc.getVolume() <= 27, 6000);
        waitFor("nhắc xong trả âm lượng", () -> !svc.ringing && svc.getVolume() == v0, 30000);
        // ---- dạy giọng: chưa có mô hình thì báo rõ
        assertTrue(post("/api/wakelearn", "{\"action\":\"start\"}").getString("error").contains("đợi loa tải xong mô hình"));
        assertEquals(0, post("/api/wakelearn", "{}").getInt("samples"));
        // ---- app khác / trợ lý gốc: xem được mà không cần ADB
        JSONObject oa = post("/api/otherapps", "{}");
        assertTrue(oa.toString(), oa.getBoolean("ok") && !oa.getJSONObject("stock").getBoolean("present"));
        assertFalse(get("/api/status").getBoolean("btnOwn"));
        // ---- lịch
        assertEquals("Đã ghi vào lịch: Mua sữa, ngày mai.", askA("thêm ghi chú mua sữa ngày mai"));
        assertTrue(askA("ngày mai có lịch gì không").contains("Mua sữa"));
        int today = Days.today(System.currentTimeMillis(), svc.tz());
        JSONObject n = post("/api/notes", new JSONObject().put("action", "save").put("note", new JSONObject().put("date", today).put("time", -1).put("title", "Hôm nay nhé").put("repeat", "yearly")).toString());
        assertTrue(n.toString(), n.getBoolean("ok"));
        JSONObject m = post("/api/notes", "{\"action\":\"month\",\"y\":" + today / 10000 + ",\"m\":" + today / 100 % 100 + "}");
        assertEquals(42, m.getJSONArray("days").length());
        assertEquals(today, m.getInt("today"));
        assertEquals("Hôm nay nhé", get("/api/status").getJSONArray("notes").getJSONObject(0).getString("title"));
        assertTrue(post("/api/notes", "{\"action\":\"delete\",\"id\":" + n.getInt("id") + "}").getBoolean("ok"));
        assertFalse(post("/api/notes", "{\"action\":\"delete\",\"id\":999}").getBoolean("ok"));
        assertEquals("Đã xóa ghi chú Mua sữa.", askA("xóa ghi chú mua sữa"));
        assertEquals("[]", post("/api/sounds", "{\"action\":\"list\"}").getJSONArray("list").toString());
        assertFalse("mã âm thanh lạ", post("/api/sounds", "{\"action\":\"play\",\"id\":\"../x\"}").getBoolean("ok"));
    }

    /** Lệnh bằng giọng nói: đổi đèn, bật nhạc / radio không cần cài nhạc mặc định. */
    @Test public void voiceLightAndDefaultMusic() throws Exception {
        route = withPiped(null);
        start("mode", "claude", "musicPiped", "true", "rgbMode", "rainbow");
        JSONObject r = post("/api/ask", "{\"text\":\"Đổi đèn sang màu đỏ\"}");
        assertEquals("Đã đổi đèn sang màu đỏ.", r.getString("answer"));
        assertEquals("solid", svc.cfg.s("ledFx"));
        assertEquals("ff0000", svc.cfg.s("ledColors"));
        assertEquals("Đèn cầu vồng xoay đây.", post("/api/ask", "{\"text\":\"bật đèn cầu vồng\"}").getString("answer"));
        assertEquals("rainbow", svc.cfg.s("ledFx"));
        assertEquals("Độ sáng đèn 40 phần trăm.", post("/api/ask", "{\"text\":\"độ sáng đèn 40\"}").getString("answer"));
        assertTrue(get("/api/ledfx").getJSONArray("fx").length() > 45);
        assertTrue(get("/api/status").getString("ledInfo").contains("7 màu"));
        assertEquals("Đã tắt đèn.", post("/api/ask", "{\"text\":\"Tắt đèn\"}").getString("answer"));
        assertEquals("false", svc.cfg.s("ledAmb"));
        assertEquals("tắt đèn không làm mất cài đặt vành", "true", svc.cfg.s("rimOn"));
        assertEquals("Đang mở nhạc.", post("/api/ask", "{\"text\":\"Bật nhạc\"}").getString("answer"));
        waitFor("tìm nhạc mặc định", () -> !seenPath("/piped/search").isEmpty(), 8000);
        String q = java.net.URLDecoder.decode(seenPath("/piped/search").get(0).getPath(), "UTF-8");
        assertTrue(q, q.contains("nhạc trẻ hay nhất"));
        assertEquals("Đang mở radio.", post("/api/ask", "{\"text\":\"Mở radio đi\"}").getString("answer"));
        post("/api/stop", "{}");
    }

    /** Tự cập nhật: đọc update.json, báo có bản mới; update.json sai thì báo lỗi rõ, không cài gì. */
    @Test public void updateCheckFindsNewerVersion() throws Exception {
        final String sha = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
        route = new Dispatcher() {
            @Override public MockResponse dispatch(RecordedRequest r) {
                if (r.getPath().startsWith("/ota/good.json")) return new MockResponse().setBody(
                        "{\"versionCode\":999,\"versionName\":\"9.9\",\"apk\":\"XLUC-R1-9.9.apk\",\"sha256\":\"" + sha + "\",\"notes\":\"Bản thử\"}");
                if (r.getPath().startsWith("/ota/bad.json")) return new MockResponse().setBody("{\"versionCode\":999,\"versionName\":\"9.9\",\"apk\":\"a.apk\"}");
                return new MockResponse().setResponseCode(404);
            }
        };
        start("mode", "claude", "updateUrl", base + "/ota/good.json", "autoUpdate", "false");
        JSONObject r = post("/api/update", "{\"action\":\"check\"}");
        assertTrue(r.toString(), r.getBoolean("ok"));
        assertTrue(r.toString(), r.getBoolean("newer"));
        assertEquals("9.9", r.getString("latest"));
        assertEquals("Bản thử", r.getString("notes"));
        assertTrue(r.getString("status"), r.getString("status").contains("có bản mới 9.9"));
        post("/api/config", "{\"updateUrl\":\"" + base + "/ota/bad.json\"}");
        JSONObject bad = post("/api/update", "{\"action\":\"check\"}");
        assertFalse(bad.toString(), bad.getBoolean("ok"));
        assertTrue(bad.getString("error"), bad.getString("error").contains("SHA-256"));
        post("/api/config", "{\"updateUrl\":\"" + base + "/ota/khongco.json\"}");
        JSONObject none = post("/api/update", "{\"action\":\"check\"}");
        assertTrue(none.getString("error"), none.getString("error").contains("Chưa có bản phát hành"));
    }

    /** M4A chia đoạn (YouTube) -> AAC ADTS khi chuyển tiếp; M4A thường thì chuyển nguyên. */
    @Test public void relayConvertsFragmentedM4aToAdts() throws Exception {
        final byte[] frag = java.nio.file.Files.readAllBytes(java.nio.file.Paths.get("../test/fixtures/frag-5s.m4a"));
        final byte[] plain = java.nio.file.Files.readAllBytes(java.nio.file.Paths.get("../test/fixtures/plain-5s.m4a"));
        route = new Dispatcher() {
            @Override public MockResponse dispatch(RecordedRequest r) {
                byte[] data = r.getPath().startsWith("/media/f.m4a") ? frag : r.getPath().startsWith("/media/p.m4a") ? plain : null;
                if (data == null) return new MockResponse().setResponseCode(404);
                long[] x = Relay.parseRange(r.getHeader("Range"));
                int a = (int) x[0], b = (int) Math.min(x[1] < 0 ? data.length - 1 : x[1], data.length - 1);
                return new MockResponse().setResponseCode(206).setHeader("Content-Range", "bytes " + a + "-" + b + "/" + data.length)
                        .setBody(new okio.Buffer().write(data, a, b - a + 1));
            }
        };
        start("mode", "claude");
        String url = Relay.register(base + "/media/f.m4a", new java.util.HashMap<String, String>(), "aac", Relay.TRANSMUX);
        assertTrue(url, url.endsWith(".aac"));
        try (Response r = http.newCall(new Request.Builder().url(url).build()).execute()) {
            assertEquals(200, r.code());
            assertEquals("audio/aac", r.header("Content-Type"));
            byte[] ad = r.body().bytes();
            int p = 0, frames = 0;
            while (p + 7 <= ad.length) {
                assertEquals("đồng bộ ADTS ở khung " + frames, 0xFF, ad[p] & 0xFF);
                p += ((ad[p + 3] & 3) << 11) | ((ad[p + 4] & 0xFF) << 3) | ((ad[p + 5] & 0xFF) >> 5);
                frames++;
            }
            assertEquals(ad.length, p);
            assertEquals(217, frames);
        }
        try (Response r = http.newCall(new Request.Builder().url(url).header("Range", "bytes=5000-").build()).execute()) {
            assertEquals(416, r.code());                                           // luồng đã đổi không tua được
        }
        String url2 = Relay.register(base + "/media/p.m4a", new java.util.HashMap<String, String>(), "m4a", Relay.AUTO);
        try (Response r = http.newCall(new Request.Builder().url(url2).build()).execute()) {
            assertEquals(200, r.code());
            assertEquals(String.valueOf(plain.length), r.header("Content-Length"));
            assertTrue(java.util.Arrays.equals(plain, r.body().bytes()));          // không chia đoạn: chuyển nguyên
        }
        try (Response r = http.newCall(new Request.Builder().url(url2).header("Range", "bytes=1000-1999").build()).execute()) {
            assertEquals(206, r.code());                                           // và vẫn tua được
        }
    }

    @Test public void xiaozhiServerWakeWordIgnoresNormalSpeech() throws Exception {
        final XzServer xz = new XzServer();
        route = new Dispatcher() {
            @Override public MockResponse dispatch(RecordedRequest r) {
                try {
                    if (r.getPath().equals("/xiaozhi/ota/")) return json(new JSONObject().put("websocket",
                            new JSONObject().put("url", "ws://127.0.0.1:" + mock.getPort() + "/xiaozhi/v1/").put("token", "t")));
                    if (r.getPath().startsWith("/xiaozhi/v1")) return new MockResponse().withWebSocketUpgrade(xz);
                } catch (Exception ignored) { }
                return new MockResponse().setResponseCode(404);
            }
        };
        xz.sttText = "Hôm nay trời đẹp quá";
        ShadowAudioRecord.setSource(tone(1000, 9000));
        start("mode", "xiaozhi", "xzOtaUrl", base + "/xiaozhi/ota/", "wakeMode", "true", "wakeEngine", "xiaozhi", "wakeWords", "loa ơi, ơi loa");
        waitFor("câu thường bị hủy im lặng", () -> {
            for (JSONObject o : xz.texts) if ("abort".equals(o.optString("type")) && "no_wake_word".equals(o.optString("reason"))) return true;
            return false;
        }, 20000);
        assertFalse(L.dump().contains("Trợ lý nói xong"));
        assertFalse(L.dump().contains("Máy chủ nghe thấy từ đánh thức"));
        xz.sttText = "Loa ơi mấy giờ rồi";
        ShadowAudioRecord.setSource(tone(1000, 9000));
        waitFor("có từ đánh thức: trả lời", () -> L.dump().contains("Loa trả lời: Bây giờ là"), 25000);
        sleep(800);
        assertFalse("loa đã trả lời thì trợ lý không nói chồng lên", L.dump().contains("Trợ lý nói xong"));
        assertTrue(L.dump().contains("Máy chủ nghe thấy từ đánh thức: Loa ơi mấy giờ rồi"));
        assertTrue(L.dump().contains("Nghe được: mấy giờ rồi"));
    }

    @Test public void voiceCommandPlaysMusicInClaudeMode() throws Exception {
        route = withPiped(null);
        start("mode", "claude", "claudeKey", "k", "musicPiped", "true");
        assertEquals("Đang tìm bài lạc trôi.", post("/api/ask", "{\"text\":\"Mở bài Lạc trôi\"}").getString("answer"));
        waitFor("phát nhạc", () -> svc.player.isPlaying(), 8000);
        assertEquals(0, seenPath("/v1/messages").size());
        assertEquals("Mình chuyển bài rồi nhé.", post("/api/ask", "{\"text\":\"Bài tiếp theo\"}").getString("answer"));
        assertEquals("Đã dừng.", post("/api/ask", "{\"text\":\"Dừng\"}").getString("answer"));
        assertFalse(svc.player.isPlaying());
    }

    private static String rtsp(java.net.Socket s, String m, String head, byte[] body) throws Exception {
        java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
        o.write((m + " * RTSP/1.0\r\nCSeq: 1\r\n" + head + "Content-Length: " + body.length + "\r\n\r\n").getBytes("UTF-8")); o.write(body);
        s.getOutputStream().write(o.toByteArray());
        StringBuilder h = new StringBuilder();
        while (h.indexOf("\r\n\r\n") < 0) { int c = s.getInputStream().read(); if (c < 0) return "đóng"; h.append((char) c); }
        return h.toString();
    }

    /** iPhone truyền tới bằng AirPlay: loa nhường, hiện tên bài / ảnh bìa, âm lượng theo điện thoại; loa mở nhạc thì ngắt điện thoại. */
    @Test public void airPlayTakesOverAndGivesBack() throws Exception {
        System.setProperty("r1.airplay", "on");
        try {
            start("mode", "claude", "claudeKey", "k", "musicPiped", "true", "dlnaName", "Loa thử");
            route = withPiped(null);
            assertTrue(get("/api/status").getString("airInfo").contains("Loa thử"));
            post("/api/ask", "{\"text\":\"Mở bài Lạc trôi\"}");
            waitFor("nhạc của loa", () -> svc.player.isPlaying(), 8000);
            svc.setVolume(80);
            int port = Integer.parseInt(L.dump().replaceAll("(?s).*AirPlay: iPhone[^\n]*cổng (\\d+).*", "$1"));
            java.net.Socket s = new java.net.Socket("127.0.0.1", port); s.setSoTimeout(5000);
            assertTrue(rtsp(s, "ANNOUNCE", "X-Apple-Client-Name: iPhone của Lan\r\n", "a=rtpmap:96 L16/44100/2\r\n".getBytes()).contains("200 OK"));
            assertTrue(svc.player.isPlaying());                                       // mới chào hỏi: chưa ngắt nhạc đang phát
            assertTrue(rtsp(s, "SETUP", "Transport: RTP/AVP/UDP;control_port=6001;timing_port=6002\r\n", new byte[0]).contains("server_port="));
            assertTrue(rtsp(s, "RECORD", "", new byte[0]).contains("200 OK"));
            waitFor("AirPlay giữ loa", () -> svc.player.casting() && svc.player.queue().isEmpty(), 3000);
            rtsp(s, "SET_PARAMETER", "Content-Type: text/parameters\r\n", "volume: -18.0\r\n".getBytes());
            assertTrue("âm lượng theo điện thoại: " + svc.getVolume(), Math.abs(svc.getVolume() - 40) <= 4);
            byte[] t = "Bài của Lan".getBytes("UTF-8"); java.io.ByteArrayOutputStream d = new java.io.ByteArrayOutputStream(); d.write("minm".getBytes()); d.write(new byte[]{0, 0, 0, (byte) t.length}); d.write(t);
            rtsp(s, "SET_PARAMETER", "Content-Type: application/x-dmap-tagged\r\n", d.toByteArray());
            byte[] art = new byte[500]; art[0] = (byte) 0xff; art[499] = 7;
            rtsp(s, "SET_PARAMETER", "Content-Type: image/jpeg\r\n", art);
            JSONObject st = get("/api/status");
            assertEquals("Bài của Lan", st.getString("musicUrl")); assertTrue(st.getBoolean("cast")); assertTrue(st.getString("airInfo").contains("iPhone của Lan"));
            try (Response r = http.newCall(new Request.Builder().url(url(st.getString("musicThumb"))).build()).execute()) { assertEquals("image/jpeg", r.header("Content-Type")); assertEquals(500, r.body().bytes().length); }
            assertEquals("Bài này không lưu được.", post("/api/ask", "{\"text\":\"thích bài này\"}").getString("answer"));
            post("/api/ask", "{\"text\":\"Mở bài Lạc trôi\"}");                       // loa mở nhạc: điện thoại nhường lại
            waitFor("loa phát lại nhạc của mình", () -> !svc.player.casting() && svc.player.isPlaying(), 8000);
            waitFor("trả âm lượng cũ", () -> Math.abs(svc.getVolume() - 80) <= 4, 6000);
            post("/api/config", "{\"dlnaAir\":\"false\"}");
            assertEquals("Đang tắt", get("/api/status").getString("airInfo"));
            try { new java.net.Socket("127.0.0.1", port).close(); fail("cổng AirPlay phải đóng"); } catch (java.net.ConnectException ok) { }
        } finally { System.setProperty("r1.airplay", "off"); }
    }

    /** Loa không có Internet: điện thoại gửi file cập nhật. File lạ, file cụt đều bị từ chối và loa vẫn cập nhật tiếp được. */
    @Test public void phoneSendsUpdateFile() throws Exception {
        start("mode", "claude", "autoUpdate", "false", "updateUrl", base + "/ota/x.json");
        assertEquals(base + "/ota/x.json", get("/api/update").getJSONArray("urls").getString(0));
        byte[] junk = new byte[200000];
        assertTrue(apkUp(junk).getString("error").contains("không phải bản cập nhật"));
        assertTrue(apkUp(new byte[10]).getString("error").contains("không phải bản cập nhật"));
        junk[0] = 'P'; junk[1] = 'K';
        JSONObject r = apkUp(junk);
        assertFalse(r.toString(), r.getBoolean("ok"));
        assertFalse("file hỏng phải bị xóa", svc.updater.apkFile().exists());
        try (java.net.Socket s = new java.net.Socket("127.0.0.1", WebServer.port)) {          // đứt giữa chừng
            s.getOutputStream().write("POST /api/apkupload HTTP/1.1\r\nContent-Length: 300000\r\n\r\nPK123".getBytes());
            s.shutdownOutput();
            byte[] b = new byte[2000]; int n = s.getInputStream().read(b);
            assertTrue(new String(b, 0, n, "UTF-8").contains("HTTP/1.1 200"));
        }
        JSONObject u = get("/api/update");
        assertFalse(u.getBoolean("working")); assertTrue(u.getString("status").startsWith("lỗi cập nhật"));
    }

    private JSONObject apkUp(byte[] b) throws Exception {
        try (Response r = http.newCall(new Request.Builder().url(url("/api/apkupload")).post(RequestBody.create(MediaType.parse("application/octet-stream"), b)).build()).execute()) { return new JSONObject(r.body().string()); }
    }

    /** Loa phát WiFi để cài mạng: nhấn nút 4 lần, chọn WiFi trên trang, sai thì phát lại, đúng thì tắt hẳn. */
    @Test public void hotspotToSetUpWifi() throws Exception {
        final int[] st = {11}; final java.util.List<String> did = java.util.Collections.synchronizedList(new java.util.ArrayList<String>());
        Hotspot.radio = new Hotspot.Radio() {
            @Override public int state() { return st[0]; }
            @Override public boolean set(android.net.wifi.WifiConfiguration c, boolean on) { did.add(on ? "phát " + c.SSID + " " + c.preSharedKey : "tắt"); st[0] = on ? 13 : 11; return true; }
        };
        Wifi.waitMs = 2500;
        try {
            start("mode", "claude", "claudeKey", "k");
            android.net.wifi.WifiManager wm = (android.net.wifi.WifiManager) svc.getApplicationContext().getSystemService(android.content.Context.WIFI_SERVICE);
            wm.setWifiEnabled(true);
            for (int i = 0; i < 4; i++) { svc.buttonDown("nhân"); Thread.sleep(100); }
            waitFor("loa phát WiFi", () -> svc.hotspot.on && svc.hotspot.note.contains("XLUC-R1"), 12000);
            assertEquals("không mật khẩu", "[phát XLUC-R1 null]", did.toString()); assertFalse(svc.cfg.b("btOn"));
            assertTrue(get("/api/status").getBoolean("ap")); assertFalse("đang phát thì coi như chưa có mạng", Net.online());
            assertTrue(get("/api/wifi").getJSONObject("info").getBoolean("ap"));
            assertFalse(post("/api/wifi", "{\"action\":\"connect\",\"ssid\":\"Nhà\",\"password\":\"123\",\"sec\":\"psk\"}").getBoolean("ok"));
            assertTrue(post("/api/wifi", "{\"action\":\"connect\",\"ssid\":\"Nhà\",\"password\":\"saimatkhau\",\"sec\":\"psk\"}").getBoolean("ok"));
            waitFor("không vào được thì phát lại", () -> did.size() == 3 && svc.hotspot.on && svc.hotspot.note.contains("Chưa vào được “Nhà”"), 25000);
            Thread.sleep(300);
            post("/api/wifi", "{\"action\":\"ap\"}");
            waitFor("tắt phát", () -> !svc.hotspot.on && !Net.hotspot && st[0] == 11, 12000);
            assertTrue(wm.isWifiEnabled()); assertTrue(Net.online()); assertFalse(get("/api/status").getBoolean("ap"));
        } finally { Hotspot.radio = null; Wifi.waitMs = 40000; Net.hotspot = false; }
    }

    /** Trang Thiết bị trong nhà: danh sách, đặt tên, bỏ khỏi danh sách, đếm ở trang chính; dò thật không làm hỏng app. */
    @Test public void homeDevicesPage() throws Exception {
        start("mode", "claude", "claudeKey", "k");
        assertEquals(0, post("/api/devices", "{}").getJSONArray("list").length());
        Devices.Round r = new Devices.Round();
        r.dev("10.0.0.5").set("name", "Đèn bếp", 5).set("kind", "light", 5).set("brand", "Yeelight", 5).mac = "78:11:DC:00:00:01";
        r.dev("10.0.0.1").set("kind", "router", 9);
        svc.devices.done(r, System.currentTimeMillis() - 500);
        assertEquals(1, get("/api/status").getInt("devs"));
        JSONObject o = post("/api/devices", "{\"action\":\"rename\",\"key\":\"78:11:DC:00:00:01\",\"name\":\"Đèn trần\"}").getJSONArray("list").getJSONObject(0);
        assertEquals("Đèn trần", o.getString("title")); assertTrue(o.getBoolean("on"));
        assertFalse(post("/api/devices", "{\"action\":\"rename\",\"key\":\"la\",\"name\":\"x\"}").getBoolean("ok"));
        Devices.listenMs = 1500;
        try {
            assertTrue(post("/api/devices", "{\"action\":\"scan\"}").getBoolean("scanning"));
            waitFor("dò xong", () -> !post("/api/devices", "{}").getBoolean("scanning"), 25000);
            JSONObject j = post("/api/devices", "{}"); assertEquals(j.toString(), "", j.getString("problem"));
        } finally { Devices.listenMs = 9000; }
        assertEquals("tắt máy rồi vẫn nhớ tên", "Đèn trần", new Devices(new java.io.File(svc.getFilesDir(), "devices.json")).json().getJSONArray("list").getJSONObject(0).getString("title"));
        post("/api/devices", "{\"action\":\"forget\",\"key\":\"78:11:DC:00:00:01\"}");
        assertFalse(post("/api/devices", "{}").toString().contains("Đèn trần"));
    }

    /** Đèn WiZ giả ở máy này: bật bằng trang web và bằng giọng nói. */
    @Test public void controlHomeLight() throws Exception {
        start("mode", "claude", "claudeKey", "k");
        final JSONObject st = new JSONObject().put("state", false).put("dimming", 50).put("temp", 2700);
        final java.net.DatagramSocket u = new java.net.DatagramSocket(38899, java.net.InetAddress.getByName("127.0.0.1"));
        Thread t = new Thread(() -> {
            byte[] b = new byte[2000];
            while (!u.isClosed()) try {
                java.net.DatagramPacket p = new java.net.DatagramPacket(b, b.length);
                u.receive(p);
                JSONObject o = new JSONObject(new String(b, 0, p.getLength(), "UTF-8")), q = o.getJSONObject("params");
                synchronized (st) { for (java.util.Iterator<String> i = q.keys(); i.hasNext(); ) { String k = i.next(); st.put(k, q.get(k)); } }
                byte[] r = new JSONObject().put("result", o.getString("method").equals("setPilot") ? new JSONObject().put("success", true) : new JSONObject(st.toString())).toString().getBytes("UTF-8");
                u.send(new java.net.DatagramPacket(r, r.length, p.getSocketAddress()));
            } catch (Exception ignored) { }
        });
        t.setDaemon(true); t.start();
        try {
            Devices.Round r = new Devices.Round();
            Devices.Dev d = r.dev("127.0.0.1"); d.via.add("WiZ"); d.mac = "A8:BB:50:00:00:01";
            d.set("kind", "light", 5).set("brand", "WiZ", 5).set("model", "ESP01_SHTW1C_31", 5);
            svc.devices.done(r, System.currentTimeMillis() - 500);
            post("/api/devices", "{\"action\":\"rename\",\"key\":\"A8:BB:50:00:00:01\",\"name\":\"Đèn phòng khách\"}");
            JSONObject o = post("/api/devices", "{\"action\":\"set\",\"key\":\"A8:BB:50:00:00:01\",\"on\":true}").getJSONArray("list").getJSONObject(0);
            assertTrue(o.toString(), o.getJSONObject("ctl").getBoolean("on")); assertTrue(st.getBoolean("state")); assertEquals("bật 50%", o.getString("state"));
            assertEquals("Mình đã tắt đèn phòng khách rồi nhé.", svc.localCommand("tắt đèn phòng khách")); assertFalse(st.getBoolean("state"));
            assertEquals("Đèn phòng khách sáng 30 phần trăm.", svc.localCommand("để đèn phòng khách ba mươi phần trăm")); assertEquals(30, st.getInt("dimming")); assertTrue(st.getBoolean("state"));
            assertEquals("Đèn phòng khách đang bật, sáng 30 phần trăm.", svc.localCommand("đèn phòng khách đang bật hay tắt")); assertEquals("Trong nhà có 1 thiết bị. Đang bật: đèn phòng khách.", svc.localCommand("kiểm tra thiết bị trong nhà"));
            assertEquals("Mình đã tắt đèn phòng khách rồi nhé.", svc.localCommand("tắt giúp mình cái đèn ở ngoài phòng khách với")); assertFalse(st.getBoolean("state"));
            assertEquals("Mình đã bật đèn phòng khách rồi nhé.", svc.tool("self.home.control", new JSONObject().put("device", "đèn khách").put("on", true))); assertTrue(st.getBoolean("state"));
            assertTrue(svc.tool("self.home.control", new JSONObject().put("device", "quạt").put("on", true)).startsWith("Không có thiết bị tên quạt"));
            assertEquals("Đèn phòng khách: thiết bị không đổi được màu.", svc.localCommand("đổi đèn phòng khách sang màu đỏ"));
            assertEquals("đèn của loa vẫn là việc của loa", "Đã tắt đèn.", svc.localCommand("tắt đèn"));
            assertFalse(post("/api/devices", "{\"action\":\"set\",\"key\":\"la\",\"on\":true}").getBoolean("ok"));
            assertFalse(post("/api/devices", "{\"action\":\"set\",\"key\":\"A8:BB:50:00:00:01\"}").getBoolean("ok"));
        } finally { u.close(); }
        String gone = svc.localCommand("bật đèn phòng khách");
        assertTrue(gone, gone.startsWith("Đèn phòng khách: không trả lời"));
    }

    /** Trình phát dưới tay app YouTube: đúng thứ tự dù đang bật ngẫu nhiên, đổi danh sách không ngắt bài. */
    @Test public void youtubeCastTarget() throws Exception {
        start("mode", "claude", "claudeKey", "k");
        assertTrue(get("/api/status").getString("ytInfo").startsWith("Đang bật"));
        java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL("http://127.0.0.1:" + WebServer.port + "/dial/desc.xml").openConnection();
        assertEquals(200, c.getResponseCode()); assertTrue(c.getHeaderField("Application-URL").endsWith("/dial/apps"));
        YtCast.Target t = svc.ytTarget();
        assertEquals("", t.state().video);
        svc.player.shuffle = true;
        java.util.List<Music.Item> l = new java.util.ArrayList<>();
        for (int i = 0; i < 6; i++) { Music.Item it = new Music.Item("Bài " + i, "yt:aaaaaaaaaa" + i, "http://127.0.0.1:9/" + i); it.phone = true; l.add(it); }
        for (int k = 0; k < 5; k++) { svc.player.playList(l, 3); assertEquals("bật ngẫu nhiên vẫn mở đúng bài đã chọn", 3, svc.player.index()); }
        svc.player.shuffle = false;
        svc.player.playList(l, 3);
        YtCast.State s = t.state();
        assertEquals("aaaaaaaaaa3", s.video); assertTrue(s.prev && s.next);
        t.update(java.util.Arrays.asList("aaaaaaaaaa3", "bbbbbbbbbbb"), 0);
        assertEquals(0, t.state().index); assertEquals("aaaaaaaaaa3", t.state().video); assertEquals(2, svc.player.queue().size());
        t.stop(); assertEquals("", t.state().video);
    }

    /** Key: dùng thử đủ tính năng, hết hạn còn phần cơ bản, nhập key mở lại, dữ liệu cũ còn nguyên. */
    @Test public void keyTrialBasicUnlock() throws Exception {
        java.security.KeyPairGenerator g = java.security.KeyPairGenerator.getInstance("EC");
        g.initialize(new java.security.spec.ECGenParameterSpec("secp256r1"));
        java.security.KeyPair kp = g.generateKeyPair();
        byte[] spki = kp.getPublic().getEncoded();
        System.setProperty("r1.keypub", Devices.hex(spki, spki.length - 64, 64));
        try {
            start("mode", "claude", "claudeKey", "k", "haUrl", "http://1.2.3.4:8123", "ledFx", "aurora");
            svc.getSharedPreferences("key", 0).edit().putLong("run", 86400000L).putString("code", "R1-7K3F-92QD").commit();
            Activation a = svc.key = new Activation(svc); svc.cfg.act = a; svc.player.act = a; svc.devices.act = a;
            assertTrue(a.trial()); assertEquals(6, a.daysLeft()); assertEquals("trial", get("/api/status").getString("key"));
            assertEquals("đang thử thì đủ tính năng", "claude", svc.cfg.s("mode"));
            JSONObject alarm = new JSONObject().put("action", "alarm").put("alarm", new JSONObject().put("hm", 390).put("days", 127));
            assertTrue(post("/api/timers", alarm.toString()).getBoolean("ok")); assertTrue(post("/api/timers", alarm.toString()).getBoolean("ok"));

            Notes.Note none = a.note(svc.tz()); assertNull("loa chưa có giờ đúng thì chưa biết ngày hết", none);
            long t0 = 1798200000000L; long[] w = {t0};                                         // giờ trong loa giả đi cùng Net.up()
            a.ran(0, w[0], true); a.ran(0, w[0], true);
            assertTrue(a.end() > 0 && Math.abs(a.end() - (t0 + 6 * 86400000L)) < 60000);
            JSONObject cal = post("/api/notes", "{\"action\":\"month\",\"y\":2026,\"m\":12}"); JSONObject sysNote = null;
            for (int i = 0; i < cal.getJSONArray("notes").length(); i++) if (cal.getJSONArray("notes").getJSONObject(i).getBoolean("sys")) sysNote = cal.getJSONArray("notes").getJSONObject(i);
            assertNotNull("lịch có ngày hết Premium", sysNote); assertEquals(Days.today(t0 + 6 * 86400000L, svc.tz()), sysNote.getInt("date"));
            assertTrue("mục tự thêm không lưu vào lịch của người dùng", svc.notes.all().isEmpty());
            a.ran(60000, t0 + 3 * 86400000L, false); assertEquals("chưa tin đồng hồ thì chỉ cộng thời gian chạy", 6, a.daysLeft());
            a.ran(60000, t0 + 4 * 86400000L, true); assertEquals("đồng hồ vừa nhảy: chưa tin", 6, a.daysLeft());
            a.ran(60000, t0 + 4 * 86400000L, true); assertEquals("rút điện 4 ngày vẫn tính", 2, a.daysLeft());
            assertTrue(a.remind().contains("còn 2 ngày"));
            assertEquals(a.end(), new Activation(svc).end());                                  // nhớ mốc bắt đầu sau khi mở lại
            for (int i = 0; i < 2 * 1440 + 1; i++) a.ran(60000, 0, false);
            assertNull("bản Free không còn ngày hết", a.note(svc.tz()));
            assertFalse(a.on()); assertEquals("off", get("/api/status").getString("key"));
            assertTrue(a.remind().startsWith("Đã hết 7 ngày")); a.reminded(); assertNull("chỉ nhắc một lần", a.remind());
            assertEquals("xiaozhi", svc.cfg.s("mode")); assertEquals("", svc.cfg.s("haUrl")); assertEquals("solid", svc.cfg.s("ledFx"));
            JSONObject no = post("/api/notes", "{\"action\":\"save\",\"note\":{\"title\":\"x\",\"date\":20270101}}");
            assertTrue(no.toString(), no.getBoolean("need"));
            JSONObject c = post("/api/config", "{\"mode\":\"openai\",\"alarmVol\":\"55\"}");
            assertTrue(c.toString(), c.getJSONArray("_need").toString().contains("mode")); assertEquals("mục không khóa vẫn lưu", "55", svc.cfg.s("alarmVol"));
            assertFalse("lưu cả trang không làm mất cài đặt cũ", post("/api/config", "{\"mode\":\"xiaozhi\",\"haUrl\":\"\"}").has("_need"));
            assertEquals("báo thức đã đặt còn đủ", 2, svc.timers.all().size());
            assertTrue("không thêm được cái mới", post("/api/timers", alarm.toString()).getBoolean("need"));
            assertTrue(svc.localCommand("báo thức 5 giờ sáng").startsWith("Bản Free chỉ đặt"));
            assertTrue("hẹn giờ đếm ngược vẫn được", svc.localCommand("hẹn giờ 10 phút").contains("10 phút"));
            assertTrue(svc.localCommand("bật tiếng mưa").contains("cần key"));
            Music.Item it = new Music.Item("Bài", "yt:aaaaaaaaaaa", "http://127.0.0.1:9/a");
            assertNull(a.song(it)); for (int i = 0; i < 5; i++) a.played(it);
            assertTrue(a.song(it).contains("hết 5 bài")); assertNull(a.song(new Music.Item("VOV", "radio: VOV1", "x"))); assertNotNull(a.song(new Music.Item("Joy", "radio: Joy FM", "x")));
            try { svc.player.playList(java.util.Collections.singletonList(it), 0); fail("phải bị chặn"); } catch (Activation.NeedKey e) { }

            assertFalse(post("/api/key", "{\"key\":\"ABCDEF\"}").getBoolean("ok"));
            java.security.Signature sg = java.security.Signature.getInstance("SHA256withECDSAinP1363Format");
            sg.initSign(kp.getPrivate()); sg.update("XLUC-R1|R1-7K3F-92QD|1|0".getBytes("UTF-8"));
            JSONObject ok = post("/api/key", new JSONObject().put("key", "KEY: " + Activation.enc(Tuya.join(new byte[]{1, 0, 0}, sg.sign()))).toString());
            assertTrue(ok.toString(), ok.getBoolean("valid")); assertTrue(a.on());
            assertEquals("key dùng mãi: không có ngày hết", 0, a.end()); assertNull(a.remind());
            assertEquals("claude", svc.cfg.s("mode")); assertEquals("http://1.2.3.4:8123", svc.cfg.s("haUrl")); assertEquals("aurora", svc.cfg.s("ledFx"));
            svc.getSharedPreferences("key", 0).edit().clear().commit();
            assertTrue("gỡ app rồi cài lại vẫn nhớ key", new Activation(svc).json().getBoolean("valid"));
        } finally { System.clearProperty("r1.keypub"); }
    }

    /** Loa đã dùng app từ trước (kể cả từng được miễn key ở 2.25): cũng 7 ngày rồi mới cần key. */
    @Test public void keyOldSpeaker() throws Exception {
        start("mode", "claude", "claudeKey", "k");
        android.provider.Settings.System.putString(svc.getContentResolver(), "xluc_r1", "{\"old\":true,\"run\":0}");
        svc.getSharedPreferences("key", 0).edit().clear().putBoolean("old", true).commit();
        Activation a = new Activation(svc, "00");
        assertTrue(a.trial()); assertEquals(7, a.daysLeft()); assertNull("chưa sắp hết thì chưa nhắc", a.remind());
        a.ran(5 * 86400000L, 0, false); assertTrue(a.remind().contains("còn 2 ngày"));
        a.ran(2 * 86400000L, 0, false); assertFalse(a.on());
        svc.getSharedPreferences("key", 0).edit().clear().commit();
        assertFalse("cài lại không được thêm 7 ngày", new Activation(svc, "00").on());
        assertTrue("bản không gắn khóa công khai thì không khóa gì", new Activation(svc, "").on());
    }

    /** Loa của chủ app: mở đủ mãi, có bảng tạo key; loa khác không thấy. Báo đang dùng app: đúng nội dung, tắt được. */
    /** Người phát hành khóa Premium của một loa: loa tự tải danh sách về so, về bản Free, mở lại là dùng tiếp; loa chủ app không bị khóa. */
    @Test public void remoteLock() throws Exception {
        final String[] reply = {"{\"ok\":true,\"ban\":2,\"khoa\":[\"" + Activation.tag("R1-4Q9P-0NSA") + "\"]}"};
        final List<String> asked = new CopyOnWriteArrayList<>();
        route = new Dispatcher() { @Override public MockResponse dispatch(RecordedRequest r) { asked.add(r.getMethod() + " " + r.getPath()); return new MockResponse().setBody(reply[0]); } };
        start("mode", "claude", "claudeKey", "k");
        assertEquals("cùng cách tính với tools/thong-ke.gs", "b55716f0b492a431", Activation.tag("R1-4Q9P-0NSA"));
        svc.getSharedPreferences("key", 0).edit().clear().putString("code", "R1-4Q9P-0NSA").putLong("run", 86400000L).commit();
        Activation a = new Activation(svc, "00"); svc.key = a; svc.cfg.act = a; svc.player.act = a; svc.keyChanged();
        System.setProperty("r1.report", base + "/exec");
        try {
            assertTrue(a.on()); asked.clear();
            svc.lockCheck(true); waitFor("bị khóa", () -> a.locked(), 5000);
            assertEquals("[GET /exec]", asked.toString());                                    // không gửi mã máy hay gì khác
            assertFalse(a.on()); assertFalse(a.trial()); assertEquals("xiaozhi", svc.cfg.s("mode")); assertEquals(0, a.end());
            JSONObject st = get("/api/status"); assertTrue(st.getBoolean("locked")); assertEquals("off", st.getString("key"));
            assertTrue(a.remind().contains("đã khóa bản Premium")); a.reminded(); assertNull(a.remind());
            assertTrue(post("/api/key", "{\"key\":\"ABC\"}").getString("error").contains("khóa Premium"));
            assertTrue("mở lại app vẫn khóa", new Activation(svc, "00").locked());
            assertNull("mã cũ trong Google Sheet: giữ nguyên trạng thái", unlockReply(reply, "<html>doGet</html>")); assertTrue(a.locked());
            assertEquals(Boolean.FALSE, unlockReply(reply, "{\"ok\":true,\"khoa\":[]}")); assertTrue(a.lock(false));
            assertTrue(a.on()); assertNull(a.remind()); assertEquals("claude", svc.cfg.s("mode"));
            svc.getSharedPreferences("key", 0).edit().putString("code", Activation.OWNER).commit();
            Activation o = new Activation(svc, "00"); assertTrue(o.owner()); o.lock(true); assertFalse("khóa loa chủ từ web: mất cả quyền chủ", o.on() || o.owner()); assertTrue(o.locked()); assertTrue(new Activation(svc, "00").locked()); o.lock(false); assertTrue(o.on() && o.owner());
        } finally { System.setProperty("r1.report", ""); }
    }
    private Boolean unlockReply(String[] reply, String t) throws Exception { reply[0] = t; return Report.locks("R1-4Q9P-0NSA"); }

    /** 2.30: máy chủ Xiaozhi gọi việc trên loa (MCP): mở nhạc theo lời, nói xong thì thôi nghe để nhạc phát. */
    @Test public void xiaozhiCallsTools() throws Exception {
        final XzServer xz = new XzServer();
        route = withPiped(new Dispatcher() {
            @Override public MockResponse dispatch(RecordedRequest r) {
                try {
                    if (r.getPath().equals("/xiaozhi/ota/")) return json(new JSONObject().put("websocket", new JSONObject().put("url", "ws://127.0.0.1:" + mock.getPort() + "/xiaozhi/v1/").put("token", "t")));
                    if (r.getPath().startsWith("/xiaozhi/v1")) return new MockResponse().withWebSocketUpgrade(xz);
                    if (r.getPath().startsWith("/ddg")) return new MockResponse().setBody("<a class=\"result__a\" href=\"https://loinhac.vn/lac-troi\">Lời bài hát Lạc Trôi - Sơn Tùng M-TP</a><a class=\"result__snippet\">Người theo hương hoa mây mù giăng lối</a>");
                } catch (Exception ignored) { }
                return new MockResponse().setResponseCode(404);
            }
        });
        xz.sttText = "Có cái bài gì mà người theo hương hoa ấy"; xz.callTool = new JSONObject().put("name", "self.music.play_by_lyrics").put("arguments", new JSONObject().put("lyrics", "người theo hương hoa mây mù"));
        ShadowAudioRecord.setSource(tone(1000, 9000));
        start("mode", "xiaozhi", "xzOtaUrl", base + "/xiaozhi/ota/", "musicPiped", "true");
        waitFor("sẵn sàng", () -> get("/api/status").getString("xzStatus").equals("sẵn sàng"), 15000);
        post("/api/listen", "{}");
        waitFor("nhạc phát", () -> svc.player.isPlaying(), 25000);
        assertTrue(xz.texts.get(0).getJSONObject("features").getBoolean("mcp"));
        waitFor("trả kết quả cho máy chủ", () -> xz.mcp.size() == 1, 5000);
        JSONObject r = xz.mcp.peek(); assertEquals("s1", r.getString("session_id"));
        String t = r.getJSONObject("payload").getJSONObject("result").getJSONArray("content").getJSONObject(0).getString("text");
        assertTrue(t, t.startsWith("Đã mở bài \"Lạc Trôi")); assertTrue(xz.count("listen", "start") == 1);
        waitFor("nói xong thì kết thúc phiên", () -> !svc.xiaozhi.isActive(), 15000);
        assertTrue(L.dump(), L.dump().contains("Trợ lý đã mở nhạc xong: kết thúc phiên")); assertTrue(svc.player.isPlaying()); assertEquals("không nghe thêm lượt nữa", 1, xz.count("listen", "start"));
        svc.player.stop();
        svc.cfg.update(new JSONObject().put("xzTools", "false")); xz.callTool = null; int n = xz.texts.size(); ShadowAudioRecord.setSource(tone(1000, 9000)); xz.sttText = "Kể chuyện";
        post("/api/listen", "{}"); waitFor("tắt công tắc thì không báo có công cụ", () -> xz.texts.size() > n, 10000); assertFalse(xz.texts.get(n).getJSONObject("features").has("mcp"));
        svc.stopAll();
    }

    /** Nguồn nhạc trả lời chậm, để kịp xem loa làm gì trong lúc tìm. */
    static Dispatcher slow(final Dispatcher d, final int ms) {
        return new Dispatcher() { @Override public MockResponse dispatch(RecordedRequest r) throws InterruptedException {
            if (r.getPath().startsWith("/piped")) Thread.sleep(ms);
            return d.dispatch(r);
        } };
    }

    /** 2.35: từ lúc nhận lệnh mở nhạc tới lúc nói xong "đã mở bài…": tắt mic, không hiện "sẵn sàng"; bấm dừng thì thôi mở. */
    @Test public void micOffWhileOpeningMusic() throws Exception {
        final AtomicInteger reads = new AtomicInteger();
        final ShadowAudioRecord.AudioRecordSource quiet = silence();
        ShadowAudioRecord.setSource(new ShadowAudioRecord.AudioRecordSource() {
            @Override public int readInShortArray(short[] a, int off, int n, boolean blocking) { reads.incrementAndGet(); return quiet.readInShortArray(a, off, n, blocking); }
        });
        route = slow(withPiped(null), 1200);
        start("mode", "claude", "claudeKey", "k", "musicPiped", "true", "wakeMode", "true", "wakeEngine", "groq", "sttKey", "k");
        waitFor("mic mở chờ gọi tên", () -> reads.get() > 5, 8000);
        post("/api/ask", "{\"text\":\"mở bài lạc trôi\"}");
        sleep(500);
        JSONObject c = get("/api/chat");
        assertEquals("đang tìm bài", c.getString("state"));
        assertTrue(c.getBoolean("busy") && svc.micHeld());
        assertEquals("Thinking", svc.ledState());
        int r0 = reads.get();
        sleep(500);
        assertEquals("mic đã tắt", r0, reads.get());
        waitFor("nói xong mới sẵn sàng", () -> get("/api/chat").getString("lastA").startsWith("Mình đã mở bài") && "sẵn sàng".equals(get("/api/chat").getString("state")), 20000);
        assertTrue(svc.player.isPlaying());
        waitFor("mic mở lại", () -> reads.get() > r0 + 5, 5000);

        svc.player.stop();
        post("/api/ask", "{\"text\":\"mở bài lạc trôi\"}");
        sleep(400);
        svc.toggleListen();                                                 // đang tìm mà bấm nút: dừng
        waitFor("bỏ bài đang tìm", () -> L.dump().contains("Người dùng đã bấm dừng trong lúc tìm"), 20000);
        assertFalse(svc.player.isPlaying());
        assertEquals("sẵn sàng", get("/api/chat").getString("state"));
    }

    /** 2.36: loa xử lý chậm: nhận lệnh mở nhạc xong phiên Xiaozhi phải đóng hẳn, không được tự nối lại rồi nghe câu "xin chào" thành lệnh mới. */
    @Test public void musicCommandNeverReopensSessionOnSlowSpeaker() throws Exception {
        for (final boolean serverCloses : new boolean[]{false, true}) {
            final XzServer xz = new XzServer() {
                @Override void reply(final WebSocket ws) { try {
                    ws.send(new JSONObject().put("session_id", "s1").put("type", "stt").put("text", texts.stream().filter(o -> o.optString("type").equals("hello")).count() > 1 ? "xin chào" : "Mở bài hát Lạc trôi trên YouTube.").toString());
                    if (serverCloses) { sleep(60); ws.close(1000, null); }
                } catch (Exception e) { e.printStackTrace(); } }
            };
            route = slow(withPiped(new Dispatcher() { @Override public MockResponse dispatch(RecordedRequest r) {
                try {
                    if (r.getPath().equals("/xiaozhi/ota/")) return json(new JSONObject().put("websocket", new JSONObject().put("url", "ws://127.0.0.1:" + mock.getPort() + "/xiaozhi/v1/").put("token", "t")));
                    if (r.getPath().startsWith("/xiaozhi/v1")) return new MockResponse().withWebSocketUpgrade(xz);
                } catch (Exception ignored) { }
                return new MockResponse().setResponseCode(404);
            } }), 800);
            ShadowAudioRecord.setSource(tone(1000, 9000));
            TroLyService.lag = 400;
            try {
                start("mode", "xiaozhi", "xzOtaUrl", base + "/xiaozhi/ota/", "musicPiped", "true");
                waitFor("sẵn sàng", () -> get("/api/status").getString("xzStatus").equals("sẵn sàng"), 15000);
                post("/api/listen", "{}");
                waitFor("báo đã mở bài", () -> get("/api/chat").getString("lastA").startsWith("Mình đã mở bài lạc trôi"), 30000);
                sleep(1500);
                assertEquals("không nối lại máy chủ", 1, xz.count("hello", null));
                assertEquals("không mở lượt nghe mới", 1, xz.count("listen", "start"));
                assertFalse(svc.xiaozhi.isActive());
                assertTrue(svc.player.isPlaying());
            } finally { TroLyService.lag = 0; tearDown(); }
        }
    }

    private Dispatcher xzRoute(final XzServer xz, int slowMs) {
        return slow(withPiped(new Dispatcher() { @Override public MockResponse dispatch(RecordedRequest r) {
            try {
                if (r.getPath().equals("/xiaozhi/ota/")) return json(new JSONObject().put("websocket", new JSONObject().put("url", "ws://127.0.0.1:" + mock.getPort() + "/xiaozhi/v1/").put("token", "t")));
                if (r.getPath().startsWith("/xiaozhi/v1")) return new MockResponse().withWebSocketUpgrade(xz);
            } catch (Exception ignored) { }
            return new MockResponse().setResponseCode(404);
        } }), slowMs);
    }

    /** 2.37: trợ lý nhờ "lệnh khác của loa" mở nhạc: chỉ trợ lý báo, giọng Google của loa không đọc chồng lên, xong thì thôi nghe. */
    @Test public void onlyOneVoiceWhenAssistantRunsCommand() throws Exception {
        final XzServer xz = new XzServer();
        xz.sttText = "Có bài gì của Sơn Tùng ấy"; xz.callTool = new JSONObject().put("name", "self.speaker.command").put("arguments", new JSONObject().put("command", "mở bài lạc trôi"));
        route = xzRoute(xz, 300);
        ShadowAudioRecord.setSource(tone(1000, 9000));
        start("mode", "xiaozhi", "xzOtaUrl", base + "/xiaozhi/ota/", "musicPiped", "true");
        waitFor("sẵn sàng", () -> get("/api/status").getString("xzStatus").equals("sẵn sàng"), 15000);
        post("/api/listen", "{}");
        waitFor("trợ lý mở nhạc xong thì thôi nghe", () -> L.dump().contains("Trợ lý đã mở nhạc xong: kết thúc phiên"), 25000);
        waitFor("nhạc phát", () -> svc.player.isPlaying(), 5000);
        sleep(500);
        assertFalse("loa không tự đọc thêm bằng giọng Google", L.dump().contains("Google TTS"));
        assertEquals(1, xz.count("listen", "start"));
    }

    /** 2.38: đo nhận giọng nói trên loa: tải (có kiểm tra mã băm), chạy chương trình ngoài, đọc kết quả, nói thử, xóa. */
    @Test public void asrTestDownloadsRunsAndReports() throws Exception {
        final String sh = "#!/bin/sh\necho '{\"nap\":1.5,\"luong\":'$3'}'\ni=0\nshift 5\nfor f in \"$@\"; do [ -s \"$f\" ] || exit 9; echo '{\"i\":'$i',\"kq\":[[{\"text\":\"Mở\",\"start\":0,\"end\":1},{\"text\":\"nhạc.\",\"start\":1,\"end\":2}]],\"giay\":0.9,\"dai\":2.0}'; i=$((i+1)); done\necho '{\"ram\":71000}'\n";
        final java.io.ByteArrayOutputStream gz = new java.io.ByteArrayOutputStream();
        try (java.util.zip.GZIPOutputStream g = new java.util.zip.GZIPOutputStream(gz)) { g.write("mô hình".getBytes("UTF-8")); }
        route = new Dispatcher() { @Override public MockResponse dispatch(RecordedRequest r) {
            String p = r.getPath();
            if (!p.startsWith("/asr/")) return new MockResponse().setResponseCode(404);
            return new MockResponse().setBody(p.endsWith("/do") ? new okio.Buffer().writeUtf8(sh) : p.endsWith(".gz") ? new okio.Buffer().write(gz.toByteArray()) : new okio.Buffer().write(new byte[3200]));
        } };
        System.setProperty("r1.asr", base + "/asr/");
        try {
            start("mode", "claude", "claudeKey", "k");
            assertFalse(post("/api/asrtest", "{}").getBoolean("ready"));
            post("/api/asrtest", "{\"action\":\"start\"}");
            waitFor("sai mã băm thì từ chối", () -> get("/api/asrtest").getString("error").contains("bị hỏng"), 10000);
            assertFalse(get("/api/asrtest").getBoolean("ready"));
            System.setProperty("r1.asrsha", "off");
            waitFor("rảnh", () -> !get("/api/asrtest").getBoolean("working"), 5000);
            post("/api/asrtest", "{\"action\":\"start\"}");
            waitFor("đo xong", () -> get("/api/asrtest").getJSONArray("rows").length() == AsrTest.WAYS.length && !get("/api/asrtest").getBoolean("working"), 20000);
            JSONObject j = get("/api/asrtest");
            assertEquals("", j.getString("error"));
            assertEquals(0.9, j.getDouble("best"), 0.001); assertEquals("Đủ nhanh để dùng thật.", j.getString("verdict")); assertEquals(69, j.getInt("ram"));
            assertEquals("Mở nhạc.", j.getJSONArray("rows").getJSONObject(0).getJSONArray("items").getJSONObject(3).getString("text"));
            ShadowAudioRecord.setSource(tone(1500, 9000));
            post("/api/asrtest", "{\"action\":\"mic\"}");
            waitFor("nói thử", () -> get("/api/asrtest").getString("heard").equals("Mở nhạc."), 15000);
            assertFalse("đo xong xóa tiếng người dùng", new java.io.File(svc.getFilesDir(), "asr/noi.pcm").exists());
            waitFor("rảnh", () -> !get("/api/asrtest").getBoolean("working"), 5000);
            assertFalse(post("/api/asrtest", "{\"action\":\"delete\"}").getBoolean("ready"));
            assertFalse(new java.io.File(svc.getFilesDir(), "asr").exists());
        } finally { System.clearProperty("r1.asr"); System.clearProperty("r1.asrsha"); }
    }

    /** 2.37: nói thẳng "mở bài…": loa mở ngay, trợ lý báo bằng giọng của nó; công cụ trợ lý gọi cho cùng việc không mở nhạc lần hai. */
    @Test public void assistantTellsInsteadOfGoogle() throws Exception {
        final AtomicInteger mode = new AtomicInteger();                    // 0 = gọi công cụ rồi báo, 1 = báo mà không gọi, 2 = im, 3 = bảo không làm được
        final XzServer xz = new XzServer() {
            void st(WebSocket ws, String state, String text) throws Exception { JSONObject o = new JSONObject().put("session_id", "s1").put("type", "tts").put("state", state); if (text != null) o.put("text", text); ws.send(o.toString()); }
            @Override void reply(final WebSocket ws) { new Thread(() -> { try {
                ws.send(new JSONObject().put("type", "mcp").put("payload", new JSONObject().put("jsonrpc", "2.0").put("id", 2).put("method", "tools/list")).toString());
                ws.send(new JSONObject().put("session_id", "s1").put("type", "stt").put("text", sttText).toString());
                if (mode.get() == 2 || sttText.startsWith("âm lượng")) return;
                sleep(300);
                if (mode.get() == 0) {
                    mcp.clear();
                    ws.send(new JSONObject().put("session_id", "s1").put("type", "mcp").put("payload", new JSONObject().put("jsonrpc", "2.0").put("id", 3).put("method", "tools/call")
                        .put("params", new JSONObject().put("name", "self.music.play").put("arguments", new JSONObject().put("query", "lạc trôi sơn tùng")))).toString());
                    JSONObject r = mcp.poll(20, java.util.concurrent.TimeUnit.SECONDS); if (r != null) mcp.add(r);
                }
                st(ws, "start", null); st(ws, "sentence_start", mode.get() == 3 ? "Xin lỗi, mình không thể mở nhạc." : "Mình mở rồi, chúc bạn nghe nhạc vui."); sleep(300); st(ws, "stop", null);
            } catch (Exception e) { e.printStackTrace(); } }).start(); }
        };
        route = xzRoute(xz, 300);
        ShadowAudioRecord.setSource(silence());
        start("mode", "xiaozhi", "xzOtaUrl", base + "/xiaozhi/ota/", "musicPiped", "true");
        waitFor("sẵn sàng", () -> get("/api/status").getString("xzStatus").equals("sẵn sàng"), 15000);
        for (int m = 0; m < 4; m++) {
            mode.set(m); xz.sttText = "Mở bài Lạc trôi"; seen.clear();
            final long starts = xz.count("listen", "start");
            ShadowAudioRecord.setSource(tone(1000, 9000));
            post("/api/listen", "{}");
            waitFor("nhạc phát, lần " + m, () -> svc.player.isPlaying(), 15000);
            waitFor("phiên kết thúc, lần " + m, () -> !svc.xiaozhi.isActive(), 20000);
            sleep(300);
            assertFalse("không dùng giọng Google, lần " + m, L.dump().contains("Google TTS"));
            assertEquals("chỉ tìm nhạc một lần, lần " + m, 1, seenPath("/piped/search").size());
            assertEquals("không nghe thêm lượt nữa, lần " + m, starts + 1, xz.count("listen", "start"));
            if (m == 0) { String t = xz.mcp.poll().getJSONObject("payload").getJSONObject("result").getJSONArray("content").getJSONObject(0).getString("text"); assertTrue(t, t.startsWith("Đã mở bài \"")); }
            svc.player.stop();
        }
        // trợ lý vừa bảo "không thể": lần sau loa tự báo như cũ
        mode.set(1); ShadowAudioRecord.setSource(tone(1000, 9000)); post("/api/listen", "{}");
        waitFor("loa tự báo", () -> get("/api/chat").getString("lastA").startsWith("Mình đã mở bài"), 20000);
        waitFor("xong", () -> !svc.xiaozhi.isActive() && "sẵn sàng".equals(get("/api/chat").getString("state")), 10000);
        svc.player.stop(); L.clear();
        // chỉnh âm lượng: làm luôn, không đọc, vẫn hiện chữ
        xz.sttText = "âm lượng ba mươi"; ShadowAudioRecord.setSource(tone(1000, 9000)); post("/api/listen", "{}");
        waitFor("âm lượng", () -> get("/api/chat").getString("lastA").startsWith("Âm lượng 3"), 15000);
        sleep(500); assertFalse(L.dump().contains("Google TTS"));
        svc.stopAll();
    }

    /** 2.43: hỏi giờ, ngày… cũng để trợ lý nói; nó đoán sai, im, hay đọc tên công cụ thì loa đỡ lời. */
    @Test public void assistantAnswersQuestions() throws Exception {
        final AtomicInteger mode = new AtomicInteger();                    // 0 = hỏi loa rồi trả lời, 1 = tự đoán sai, 2 = im, 3 = đọc tên công cụ, 4 = đọc tên công cụ rồi mới nói tử tế
        final XzServer xz = new XzServer() {
            void st(WebSocket ws, String state, String text) throws Exception { JSONObject o = new JSONObject().put("session_id", "s1").put("type", "tts").put("state", state); if (text != null) o.put("text", text); ws.send(o.toString()); }
            @Override void reply(final WebSocket ws) { new Thread(() -> { try {
                ws.send(new JSONObject().put("type", "mcp").put("payload", new JSONObject().put("jsonrpc", "2.0").put("id", 2).put("method", "tools/list")).toString());
                ws.send(new JSONObject().put("session_id", "s1").put("type", "stt").put("text", sttText).toString());
                if (mode.get() == 2) return;
                sleep(300);
                String say = "Bây giờ là 77 giờ.";
                if (mode.get() == 0) {
                    mcp.clear();
                    ws.send(new JSONObject().put("session_id", "s1").put("type", "mcp").put("payload", new JSONObject().put("jsonrpc", "2.0").put("id", 3).put("method", "tools/call")
                        .put("params", new JSONObject().put("name", "self.info.get").put("arguments", new JSONObject().put("what", "time")))).toString());
                    JSONObject r = mcp.poll(20, java.util.concurrent.TimeUnit.SECONDS); mcp.add(r); say = "Theo đồng hồ của loa thì mới sáng thôi.";
                }
                st(ws, "start", null);
                if (mode.get() >= 3) { st(ws, "sentence_start", "self.music.play."); sleep(200); }
                if (mode.get() != 3) st(ws, "sentence_start", mode.get() == 4 ? "Mình mở rồi nhé." : say);
                sleep(300); st(ws, "stop", null);
            } catch (Exception e) { e.printStackTrace(); } }).start(); }
        };
        route = xzRoute(xz, 300);
        ShadowAudioRecord.setSource(silence());
        start("mode", "xiaozhi", "xzOtaUrl", base + "/xiaozhi/ota/", "musicPiped", "true");
        waitFor("sẵn sàng", () -> get("/api/status").getString("xzStatus").equals("sẵn sàng"), 15000);
        for (int m = 0; m < 5; m++) {
            mode.set(m); xz.sttText = m < 3 ? "Mấy giờ rồi" : "Mở bài Lạc trôi"; L.clear(); seen.clear();
            ShadowAudioRecord.setSource(tone(1000, 9000));
            post("/api/listen", "{}");
            final int k = m;
            if (m == 0) waitFor("trợ lý trả lời", () -> get("/api/chat").getString("lastA").contains("đồng hồ của loa"), 20000);
            else if (m < 3) waitFor("loa đỡ lời, lần " + m, () -> L.dump().contains("Google TTS") && get("/api/chat").getString("lastA").matches("(?s).*\\d+ giờ.*") && !get("/api/chat").getString("lastA").contains("77"), 30000);
            else waitFor("vẫn mở nhạc, lần " + m, () -> svc.player.isPlaying(), 15000);
            waitFor("phiên kết thúc, lần " + m, () -> !svc.xiaozhi.isActive(), 30000);
            if (m == 0) {
                String t = xz.mcp.poll().getJSONObject("payload").getJSONObject("result").getJSONArray("content").getJSONObject(0).getString("text");
                assertTrue(t, t.contains("giờ") && t.contains("giữ nguyên các con số"));
                assertFalse("không dùng giọng Google", L.dump().contains("Google TTS"));
            }
            assertFalse("không lộ lời dặn", get("/api/chat").getString("lastA").contains("Hãy đọc lại"));
            if (m >= 3) {
                assertFalse("không hiện tên công cụ", get("/api/chat").getString("lastA").contains("self.music"));
                assertTrue(L.dump().contains("đọc tên công cụ"));
                assertEquals("chỉ tìm nhạc một lần", 1, seenPath("/piped/search").size());
                if (k == 4) assertFalse("trợ lý đã tự báo", L.dump().contains("Google TTS"));
            }
            waitFor("xong", () -> "sẵn sàng".equals(get("/api/chat").getString("state")), 15000);
            svc.player.stop();
        }
        svc.stopAll();
    }

    /** 2.37: giọng Google không chen vào lúc trợ lý đang trò chuyện; lỡ phải đọc thì mic không gửi tiếng đi. */
    @Test public void localVoiceWaitsForConversation() throws Exception {
        final int[] f = new int[2];
        final XzServer xz = new XzServer() {
            @Override void reply(final WebSocket ws) { new Thread(() -> { try {
                ws.send(new JSONObject().put("session_id", "s1").put("type", "stt").put("text", "Kể chuyện vui").toString());
                ws.send(new JSONObject().put("session_id", "s1").put("type", "tts").put("state", "start").toString());
                ws.send(new JSONObject().put("session_id", "s1").put("type", "tts").put("state", "sentence_start").put("text", "Ngày xưa có con mèo.").toString());
                svc.sayAsync("Có tin nhắn mới.");
                sleep(1500);
                ws.send(new JSONObject().put("session_id", "s1").put("type", "tts").put("state", "stop").toString());
            } catch (Exception e) { e.printStackTrace(); } }).start(); }
        };
        route = xzRoute(xz, 0);
        ShadowAudioRecord.setSource(tone(1000, 9000));
        start("mode", "xiaozhi", "xzOtaUrl", base + "/xiaozhi/ota/");
        waitFor("sẵn sàng", () -> get("/api/status").getString("xzStatus").equals("sẵn sàng"), 15000);
        post("/api/listen", "{}");
        waitFor("trò chuyện xong mới đọc thông báo", () -> L.dump().contains("Google TTS"), 40000);
        String d = L.dump();
        assertTrue(d, d.indexOf("Trợ lý nói xong") > 0 && d.indexOf("Trợ lý nói xong") < d.indexOf("Google TTS"));
        assertTrue(d, d.indexOf("Im lặng, kết thúc phiên Xiaozhi") > 0 && d.indexOf("Im lặng, kết thúc phiên Xiaozhi") < d.indexOf("Google TTS"));
        waitFor("xong", () -> !svc.xiaozhi.isActive(), 15000);

        // lỡ phải đọc giữa phiên: mic không gửi tiếng đi
        ShadowAudioRecord.setSource(tone(20000, 9000));
        post("/api/listen", "{}");
        waitFor("đang nghe", () -> svc.xiaozhi.isActive() && xz.frames.get() > 0, 10000);
        svc.state = "đang nói";
        sleep(400); f[0] = xz.frames.get(); sleep(700); f[1] = xz.frames.get();
        assertEquals("loa đang đọc: không gửi mic", f[0], f[1]);
        svc.state = "sẵn sàng";
        waitFor("đọc xong thì nghe tiếp", () -> xz.frames.get() > f[1] + 3, 5000);
        svc.stopAll();
    }

    /** 2.35: trợ lý Xiaozhi nói "để mình mở" rồi mới nhờ loa mở nhạc: từ lúc đó không gửi mic, không mở lượt nghe mới. */
    @Test public void xiaozhiMusicToolClosesMic() throws Exception {
        final int[] f = new int[2];
        final XzServer xz = new XzServer() {
            void st(WebSocket ws, String state, String text) throws Exception { JSONObject o = new JSONObject().put("session_id", "s1").put("type", "tts").put("state", state); if (text != null) o.put("text", text); ws.send(o.toString()); }
            @Override void reply(final WebSocket ws) { new Thread(() -> { try {
                ws.send(new JSONObject().put("session_id", "s1").put("type", "stt").put("text", "Có bài gì của Sơn Tùng ấy").toString());
                st(ws, "start", null); st(ws, "sentence_start", "Để mình mở nhé."); sleep(200); st(ws, "stop", null);
                sleep(900);                                                 // loa đã nghe tiếp thì mới nhờ mở nhạc
                ws.send(new JSONObject().put("session_id", "s1").put("type", "mcp").put("payload", new JSONObject().put("jsonrpc", "2.0").put("id", 3).put("method", "tools/call")
                        .put("params", new JSONObject().put("name", "self.music.play").put("arguments", new JSONObject().put("query", "lạc trôi")))).toString());
                sleep(400); f[0] = frames.get(); sleep(700); f[1] = frames.get();
                mcp.poll(20, java.util.concurrent.TimeUnit.SECONDS);
                st(ws, "start", null); st(ws, "sentence_start", "Mình mở rồi, chúc bạn nghe nhạc vui."); sleep(300); st(ws, "stop", null);
            } catch (Exception e) { e.printStackTrace(); } }).start(); }
        };
        route = slow(withPiped(new Dispatcher() { @Override public MockResponse dispatch(RecordedRequest r) {
            try {
                if (r.getPath().equals("/xiaozhi/ota/")) return json(new JSONObject().put("websocket", new JSONObject().put("url", "ws://127.0.0.1:" + mock.getPort() + "/xiaozhi/v1/").put("token", "t")));
                if (r.getPath().startsWith("/xiaozhi/v1")) return new MockResponse().withWebSocketUpgrade(xz);
            } catch (Exception ignored) { }
            return new MockResponse().setResponseCode(404);
        } }), 1200);
        ShadowAudioRecord.setSource(tone(1000, 9000));
        start("mode", "xiaozhi", "xzOtaUrl", base + "/xiaozhi/ota/", "musicPiped", "true");
        waitFor("sẵn sàng", () -> get("/api/status").getString("xzStatus").equals("sẵn sàng"), 15000);
        post("/api/listen", "{}");
        waitFor("mở nhạc xong thì kết thúc phiên", () -> L.dump().contains("Trợ lý đã mở nhạc xong: kết thúc phiên"), 30000);
        assertTrue(f[0] > 0);
        assertEquals("đang mở nhạc: không gửi mic", f[0], f[1]);
        assertEquals("chỉ nghe câu đầu và lượt trước khi nhờ mở nhạc", 2, xz.count("listen", "start"));
        assertTrue(svc.player.isPlaying());
    }

    /** 2.30: tìm theo lời, câu báo khi làm xong, chọn nơi xem thời tiết. */
    @Test public void lyricsAnnounceAndWeatherPlace() throws Exception {
        System.setProperty("r1.geoApi", base + "/geo"); System.setProperty("r1.weatherApi", base + "/wx");
        final List<String> wx = new CopyOnWriteArrayList<>();
        route = withPiped(new Dispatcher() { @Override public MockResponse dispatch(RecordedRequest r) {
            try {
                if (r.getPath().startsWith("/ddg")) return new MockResponse().setResponseCode(202).setBody("xác minh");
                if (r.getPath().startsWith("/bing")) return new MockResponse().setBody("<li class=\"b_algo\"><h2><a href=\"https://loinhac.vn/1\">Lời bài hát Lạc Trôi - Sơn Tùng M-TP | Loi nhac</a></h2><p>Người theo hương hoa mây mù giăng lối</p></li>");
                if (r.getPath().startsWith("/geo")) return json(new JSONObject().put("results", new JSONArray().put(new JSONObject().put("name", "Bảo Lộc").put("latitude", 11.548).put("longitude", 107.808).put("country_code", "VN").put("admin1", "Lâm Đồng"))));
                if (r.getPath().startsWith("/wx")) { wx.add(r.getPath()); return json(new JSONObject("{\"current\":{\"time\":\"2026-12-29T14:15\",\"temperature_2m\":24.4,\"apparent_temperature\":25,\"relative_humidity_2m\":80,\"weather_code\":3,\"wind_speed_10m\":7.2,\"is_day\":1},\"hourly\":{\"time\":[\"2026-12-29T13:00\",\"2026-12-29T14:00\",\"2026-12-29T15:00\"],\"temperature_2m\":[1,24,25],\"weather_code\":[0,3,61],\"precipitation_probability\":[0,10,60]},\"daily\":{\"time\":[\"2026-12-29\",\"2026-12-30\",\"2026-12-31\"],\"weather_code\":[3,63,0],\"temperature_2m_max\":[27.2,25,26],\"temperature_2m_min\":[20.1,19,18],\"precipitation_probability_max\":[40,75,0]}}")); }
            } catch (Exception ignored) { }
            return new MockResponse().setResponseCode(404);
        } });
        start("mode", "claude", "claudeKey", "k", "musicPiped", "true");
        assertEquals("Đang tìm bài có câu: người theo hương hoa mây mù.", post("/api/ask", "{\"text\":\"tìm bài hát có câu người theo hương hoa mây mù\"}").getString("answer"));
        waitFor("báo đã mở", () -> get("/api/status").getString("lastA").startsWith("Mình tìm thấy bài Lạc Trôi, đã mở trên YouTube cho bạn rồi nhé."), 15000);
        assertTrue(svc.player.isPlaying());
        post("/api/ask", "{\"text\":\"mở đài VOV một\"}");
        waitFor("báo đã mở đài", () -> get("/api/status").getString("lastA").startsWith("Mình đã mở đài VOV1 cho bạn rồi nhé."), 8000);
        assertEquals("Mình tắt đài rồi nhé.", post("/api/ask", "{\"text\":\"tắt đài đi\"}").getString("answer"));
        post("/api/ask", "{\"text\":\"bật chế độ ngủ 20 phút và mở bài lạc trôi\"}");
        waitFor("ngủ kèm nhạc", () -> get("/api/status").getString("lastA").endsWith("cho bạn rồi nhé. Loa tự tắt sau 20 phút. Chúc bạn ngủ ngon!"), 15000);
        assertTrue(svc.player.isPlaying() && svc.sleep.mode() && !svc.sleep.on());
        svc.sleep.expire();
        waitFor("hết giờ thì tắt nhạc", () -> !svc.player.isPlaying(), 5000);
        assertTrue(svc.sleep.mode()); svc.sleep.stop(0);
        svc.cfg.update(new JSONObject().put("voiceDone", "false")); post("/api/ask", "{\"text\":\"mở bài lạc trôi\"}"); waitFor("phát", () -> svc.player.isPlaying(), 8000);
        sleep(300); assertEquals("tắt công tắc thì chỉ nói như cũ", "Đang tìm bài lạc trôi.", get("/api/status").getString("lastA")); svc.player.stop();

        assertTrue(post("/api/ask", "{\"text\":\"lưu thời tiết ở Đà Nẵng\"}").getString("answer").startsWith("Mình đã lưu nơi xem thời tiết là Đà Nẵng. Đà Nẵng bây giờ"));
        assertEquals("Đà Nẵng", svc.cfg.s("weatherCity")); assertEquals("Đà Nẵng|16.068|108.221", svc.cfg.s("weatherGeo")); assertTrue(wx.get(0), wx.get(0).contains("latitude=16.068"));
        JSONObject p = post("/api/weather", "{\"action\":\"page\"}");
        assertEquals("Đà Nẵng", p.getString("place")); assertEquals("14", p.getJSONArray("hours").getJSONObject(0).getString("h")); assertEquals(3, p.getJSONArray("days").length()); assertEquals("Nhiều mây", p.getJSONObject("now").getString("text")); assertEquals("dùng lại dự báo vừa tải", 1, wx.size());
        assertEquals(63, post("/api/weather", "{\"action\":\"places\"}").getJSONArray("list").length());
        assertEquals("11.548|107.808", post("/api/weather", "{\"action\":\"find\",\"q\":\"bảo lộc\"}").getJSONArray("list").getJSONObject(0).getString("g"));
        post("/api/config", "{\"weatherCity\":\"Bảo Lộc\",\"weatherGeo\":\"Bảo Lộc|11.5|107.8\"}"); assertEquals("Bảo Lộc", post("/api/weather", "{\"action\":\"page\"}").getString("place")); assertTrue(wx.get(1).contains("latitude=11.5&"));
        assertTrue(post("/api/ask", "{\"text\":\"ngày kia có mưa không\"}").getString("answer").startsWith("Ngày kia ở Bảo Lộc trời quang, từ 18 đến 26 độ"));
    }

    /** 2.30: nhắn tin hai chiều qua bảng tính, báo ngay cho người phát hành. */
    @Test public void mailTwoWays() throws Exception {
        final List<JSONObject> got = new CopyOnWriteArrayList<>(); final JSONArray box = new JSONArray(); final int[] ban = {2};
        route = new Dispatcher() { @Override public MockResponse dispatch(RecordedRequest r) {
            try {
                if (r.getPath().startsWith("/echo")) { synchronized (box) { long a = Long.parseLong(r.getPath().substring(6)); JSONArray t = new JSONArray(); for (int i = 0; i < box.length(); i++) if (box.getJSONObject(i).getLong("i") > a) t.put(box.get(i)); return json(new JSONObject().put("ok", true).put("ban", 3).put("tin", t).put("cuoi", box.length())); } }
                if (r.getMethod().equals("GET")) return json(new JSONObject().put("ok", true).put("ban", ban[0]).put("khoa", new JSONArray()));
                JSONObject o = new JSONObject(r.getBody().readUtf8()); got.add(o);
                if (o.has("x")) synchronized (box) { box.put(new JSONObject().put("i", box.length() + 1).put("l", 1000).put("tu", o.getString("c")).put("den", "chu").put("x", o.getString("x"))); }
                return new MockResponse().setResponseCode(302).setHeader("Location", base + "/echo/" + o.optLong("a"));      // Google trả kết quả ở địa chỉ khác
            } catch (Exception e) { return new MockResponse().setResponseCode(500); }
        } };
        start("mode", "claude", "claudeKey", "k");
        svc.getSharedPreferences("key", 0).edit().clear().putString("code", "R1-AAAA-BBBB").putLong("run", 900 * 86400000L).commit();
        svc.key = new Activation(svc, "00"); new java.io.File(svc.getFilesDir(), "hop-thu.json").delete(); Report.ban = -1;
        System.setProperty("r1.report", base + "/exec");
        try {
            JSONObject j = post("/api/key", "{\"action\":\"report\"}"); assertTrue(j.getLong("sent") > 0); assertEquals("", j.getString("sentErr")); assertEquals("off", got.get(0).getString("k")); got.clear();
            j = post("/api/mail", "{\"action\":\"send\",\"text\":\"chào\"}"); assertTrue(j.getString("error"), j.getString("error").contains("chưa bật tin nhắn")); assertEquals("bảng tính bản cũ: không gửi gì lên", 0, got.size());
            ban[0] = 3;
            assertEquals("bản Free cũng nhắn được", "Mình đã gửi tin cho người phát hành rồi nhé. Có trả lời mình sẽ báo bạn.", post("/api/ask", "{\"text\":\"nhắn cho người phát hành: Loa mình hay mất nhạc\"}").getString("answer"));
            assertEquals("Loa mình hay mất nhạc", got.get(0).getString("x")); assertEquals("R1-AAAA-BBBB", got.get(0).getString("c")); assertEquals(40, got.get(0).getString("t").length()); assertFalse(got.get(0).has("to"));
            synchronized (box) { box.put(new JSONObject().put("i", 2).put("l", 2000).put("tu", "chu").put("den", "R1-AAAA-BBBB").put("x", "Bạn cập nhật nhé")); }
            sleep(50); post("/api/ask", "{\"text\":\"đọc tin nhắn\"}");
            assertEquals("Bạn có tin nhắn từ người phát hành: Bạn cập nhật nhé.", get("/api/status").getString("lastA"));
            assertEquals(0, get("/api/status").getInt("mail")); assertEquals(2, post("/api/mail", "{}").getJSONArray("list").length());
            svc.cfg.update(new JSONObject().put("keyReport", "false")); int n = got.size(); svc.inbox.tick(); sleep(300); assertEquals("tắt báo thì không hỏi hộp thư", n, got.size());
        } finally { System.setProperty("r1.report", ""); Report.ban = -1; }
    }

    /** 2.31: key cấp trên web quản lý, gửi qua tin nhắn: loa tự kiểm tra rồi mở Premium. */
    @Test public void keyByMail() throws Exception {
        start("mode", "claude", "claudeKey", "k");
        svc.getSharedPreferences("key", 0).edit().clear().putString("code", "R1-GGGG-HHHH").putLong("run", 900 * 86400000L).commit();
        Activation a = new Activation(svc, "3ed7a28ec648edce5d5b7e252f6b2aafbb44835114a24b3caa8f710f64993bc25711a34cdc9229080b639f09977feb7ca91ecce1649bfea8ad85c72b206ade7e"); svc.key = a; svc.cfg.act = a; svc.player.act = a; svc.keyChanged(); assertFalse(a.on());
        new java.io.File(svc.getFilesDir(), "hop-thu.json").delete();
        svc.inbox.take(new JSONObject().put("cuoi", 1).put("tin", new JSONArray().put(new JSONObject().put("i", 101).put("l", 1).put("tu", "chu").put("den", "R1-GGGG-HHHH").put("x", "KEY: 0451AA-SAI"))), false);
        assertFalse("key sai thì không mở", a.on());
        String key = "04001D-N0YEW3-N42GR2-MF7Y7D-TFKSB7-ZEN222-9F2CWG-PRRV5B-1FH41X-15813Y-7XZJ2D-JS655K-JSWZK5-MA6VV8-916EYY-KZ2S9M-1QHT6V-G7TV90";
        svc.inbox.take(new JSONObject().put("cuoi", 2).put("tin", new JSONArray().put(new JSONObject().put("i", 102).put("l", 1).put("tu", "chu").put("den", "R1-GGGG-HHHH").put("x", "KEY: " + key))), false);
        assertTrue(L.dump(), a.on()); assertEquals("claude", svc.cfg.s("mode")); assertNull("gửi lại key cũ thì bỏ qua", a.gift("KEY: " + key));
        assertFalse("không hiện dãy key trên trang", svc.inbox.json().toString().contains(key.substring(0, 20)));
    }

    /** Loa của chủ app: chạy thử như loa Free rồi tự về, và tự kiểm tra bản Free mà không đổi gì của người đang dùng. */
    @Test public void ownerTriesFree() throws Exception {
        start("mode", "claude", "claudeKey", "k", "ledFx", "aurora");
        svc.getSharedPreferences("key", 0).edit().clear().putString("code", "R1-AAAA-BBBB").commit();
        Activation a = new Activation(svc, "00"); svc.key = a; svc.cfg.act = a; svc.player.act = a;
        assertTrue("loa khác không có mục này", post("/api/freetest", "{}").getString("error").contains("chủ app"));
        svc.getSharedPreferences("key", 0).edit().putString("code", Activation.OWNER).commit();
        final Activation o = new Activation(svc, "00"); svc.key = o; svc.cfg.act = o; svc.player.act = o; svc.keyChanged();
        assertEquals(30, post("/api/freetest", "{\"action\":\"sim\"}").getInt("sim"));
        JSONObject st = get("/api/status"); assertEquals("off", st.getString("key")); assertTrue(st.getBoolean("owner")); assertEquals(30, st.getInt("sim"));
        assertEquals("xiaozhi", svc.cfg.s("mode")); assertTrue(post("/api/notes", "{\"action\":\"save\"}").getBoolean("need")); assertEquals(5, o.songsLeft());
        assertEquals(0, post("/api/freetest", "{\"action\":\"unsim\"}").getInt("sim")); assertEquals("claude", svc.cfg.s("mode")); assertTrue(o.on());

        post("/api/freetest", "{\"action\":\"start\"}");
        for (int i = 0; i < 20 && get("/api/freetest").getBoolean("running"); i++) { assertTrue("người đang dùng không bị ảnh hưởng", o.on() && svc.cfg.s("mode").equals("claude")); Thread.sleep(500); }
        JSONObject r = get("/api/freetest"); assertFalse(r.toString(), r.getBoolean("running")); int lock = 0;
        for (int i = 0; i < r.getJSONArray("list").length(); i++) { JSONObject x = r.getJSONArray("list").getJSONObject(i); if (x.getString("g").equals("lock")) { lock++; assertTrue(x.toString(), x.getBoolean("ok")); } }
        assertEquals(13, lock);
    }

    /** Kiểu giao diện: phông chữ kèm trong app, bản Free chỉ dùng được ba kiểu, kiểu đã chọn còn nguyên khi có key lại. */
    @Test public void uiStyles() throws Exception {
        start("mode", "claude", "claudeKey", "k");
        java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL("http://127.0.0.1:" + WebServer.port + "/f/lexend-vi.woff2").openConnection();
        byte[] b = Net.readAll(c.getInputStream());
        assertEquals("font/woff2", c.getContentType()); assertEquals("wOF2", new String(b, 0, 4, "US-ASCII")); assertTrue(c.getHeaderField("Cache-Control").contains("max-age"));
        for (String bad : new String[]{"OFL.txt", "../giong/x.mp3", "khong-la.woff2"}) { c = (java.net.HttpURLConnection) new java.net.URL("http://127.0.0.1:" + WebServer.port + "/f/" + bad).openConnection(); assertEquals(bad, 404, c.getResponseCode()); }
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("url\\(/f/([^)]+)\\)").matcher(Ui.HTML); int n = 0;
        while (m.find()) { n++; assertNotNull(m.group(1), WebServer.font(m.group(1))); }
        assertEquals(18, n);
        post("/api/config", "{\"uiStyle\":\"pixel\"}"); assertEquals("pixel", svc.cfg.s("uiStyle"));
        svc.getSharedPreferences("key", 0).edit().clear().putString("code", "R1-AAAA-BBBB").putLong("run", 900 * 86400000L).commit();
        Activation a = new Activation(svc, "00"); svc.cfg.act = a;
        assertEquals("hết Premium thì về kiểu thường", "", svc.cfg.s("uiStyle")); assertEquals("pixel", svc.cfg.raw("uiStyle"));
        assertTrue(post("/api/config", "{\"uiStyle\":\"dai\"}").getJSONArray("_need").toString().contains("uiStyle"));
        assertFalse(post("/api/config", "{\"uiStyle\":\"to\"}").has("_need")); assertEquals("to", svc.cfg.s("uiStyle"));
    }

    /** Dùng đủ 15 ngày liên tục thì mở mục ẩn, báo đúng một lần, người dùng giấu đi thì không tự mở lại. */
    @Test public void fifteenDaysUnlockSounds() throws Exception {
        start("mode", "claude", "claudeKey", "k");
        svc.getSharedPreferences("streak", 0).edit().clear().commit();
        long t = 1798074000000L;                                                    // 24/12/2026
        for (int d = 0; d < 14; d++) svc.streakTick(t + d * 86400000L);
        assertFalse(svc.cfg.b("uiLab")); assertFalse(get("/api/status").getBoolean("labNew"));
        svc.streakTick(t + 14 * 86400000L);
        assertTrue(svc.cfg.b("uiLab")); assertTrue(get("/api/status").getBoolean("labNew"));
        assertTrue(post("/api/labseen", "{}").getBoolean("ok")); assertFalse(get("/api/status").getBoolean("labNew"));
        post("/api/config", "{\"uiLab\":\"false\"}");
        for (int d = 15; d < 40; d++) svc.streakTick(t + d * 86400000L);
        assertFalse(svc.cfg.b("uiLab")); assertFalse(get("/api/status").getBoolean("labNew"));
    }

    @Test public void ownerPanelAndReport() throws Exception {
        start("mode", "claude", "claudeKey", "k");
        svc.getSharedPreferences("key", 0).edit().clear().putString("code", "R1-AAAA-BBBB").putLong("run", 900 * 86400000L).commit();
        svc.key = new Activation(svc);
        assertFalse(svc.key.on()); assertFalse(get("/api/status").getBoolean("owner"));
        java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL("http://127.0.0.1:" + WebServer.port + "/chu").openConnection();
        assertEquals("loa khác không mở được bảng", 404, c.getResponseCode());
        svc.getSharedPreferences("key", 0).edit().putString("code", Activation.OWNER).commit();
        svc.key = new Activation(svc);
        assertTrue(svc.key.on()); assertNull(svc.key.remind()); assertTrue(get("/api/status").getBoolean("owner"));
        c = (java.net.HttpURLConnection) new java.net.URL("http://127.0.0.1:" + WebServer.port + "/chu").openConnection();
        String page = new String(Net.readAll(c.getInputStream()), "UTF-8");
        assertTrue(page.contains("window.XLUC={") && page.contains(Activation.PUB) && page.contains("Bảng của chủ app"));

        final StringBuilder got = new StringBuilder();
        java.net.ServerSocket ss = new java.net.ServerSocket(0);
        Thread t = new Thread(() -> { try (java.net.Socket k = ss.accept()) { byte[] b = new byte[4000]; int n = 0; while (!new String(b, 0, n, "UTF-8").contains("}")) n += k.getInputStream().read(b, n, b.length - n); got.append(new String(b, 0, n, "UTF-8")); k.getOutputStream().write("HTTP/1.1 302 Found\r\nLocation: http://127.0.0.1:1/x\r\nContent-Length: 0\r\n\r\n".getBytes()); } catch (Exception e) { got.append(e); } });
        t.start();
        System.setProperty("r1.report", "http://127.0.0.1:" + ss.getLocalPort() + "/exec");
        try { Report.send("R1-AAAA-BBBB", "2.26", "trial", 1798446000000L); } finally { System.setProperty("r1.report", ""); ss.close(); }
        t.join(3000);
        assertEquals("chỉ gửi mã máy, phiên bản, trạng thái key, ngày hết Premium", "{\"c\":\"R1-AAAA-BBBB\",\"v\":\"2.26\",\"k\":\"trial\",\"e\":1798446000000}", got.substring(got.indexOf("{")));
        assertFalse("tắt công tắc này không phải phần cần key", post("/api/config", "{\"keyReport\":\"false\"}").has("_need")); assertFalse(svc.cfg.b("keyReport"));
    }
}
