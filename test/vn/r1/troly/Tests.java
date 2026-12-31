package vn.r1.troly;

import java.util.List;

/** Kiểm thử phần logic không cần Android. Chạy: ./test.sh */
public class Tests {
    static int pass = 0, fail = 0;

    static String verdictOf(String out) {
        try { return Updater.verdict(out); } catch (Exception e) { return "lỗi"; }
    }

    static boolean parseFails(String json) {
        try { Updater.parse(json, "https://github.com/a/b/releases/latest/download/update.json"); return false; }
        catch (Exception e) { return true; }
    }

    static String callGuard() {
        try {
            return YouTubeSource.guard(new java.util.concurrent.Callable<String>() { @Override public String call() { return "ok"; } });
        } catch (Exception e) { return String.valueOf(e); }
    }

    static String join(int[] a) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < a.length; i++) { if (i > 0) sb.append(','); sb.append(a[i]); }
        return sb.toString();
    }

    static void eq(String name, Object want, Object got) {
        boolean ok = want == null ? got == null : want.equals(got);
        if (ok) pass++; else { fail++; System.out.println("SAI  " + name + "\n     muốn: " + want + "\n     được: " + got); }
    }

    static String join(long[] a) { return a == null ? null : a[0] + "," + a[1]; }

    static int indexOf(byte[] hay, byte[] needle) {
        outer:
        for (int i = 0; i + needle.length <= hay.length; i++) {
            for (int k = 0; k < needle.length; k++) if (hay[i + k] != needle[k]) continue outer;
            return i;
        }
        return -1;
    }

    static String cmd(String s) { Commands.Cmd c = Commands.parse(s); return c == null ? null : c.toString(); }

    // ---- hẹn giờ: giờ giả "bây giờ" = 21/12/2026 15:00 giờ Việt Nam
    static final java.util.TimeZone VN = java.util.TimeZone.getTimeZone("Asia/Ho_Chi_Minh");
    static long vnTime(int day, int h, int m) {
        java.util.Calendar c = java.util.Calendar.getInstance(VN);
        c.clear();
        c.set(2026, java.util.Calendar.DECEMBER, day, h, m, 0);
        return c.getTimeInMillis();
    }
    static final long NOW = vnTime(21, 15, 0);
    static String tm(String s) { Timers.Spec x = Timers.parse(s, NOW, VN); return x == null ? null : x.toString(); }
    /** "add alarm 22/12 06:30" — dễ đọc hơn mili giây. */
    static String tmAt(String s) {
        Timers.Spec x = Timers.parse(s, NOW, VN);
        if (x == null) return null;
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("dd/MM HH:mm", java.util.Locale.US);
        f.setTimeZone(VN);
        return x.op + " " + x.kind + " " + f.format(new java.util.Date(x.at)) + (x.daily ? " hằng ngày" : "")
                + (x.label != null && !x.label.isEmpty() ? " [" + x.label + "]" : "") + (x.action != null && !x.action.isEmpty() ? " ->" + x.action : "");
    }

    /** Tiếng giả có formant trượt qua các tần số cho trước (để thử so mẫu giọng). */
    static short[] voiceLike(int seed, int[] fr, int len) {
        java.util.Random r = new java.util.Random(seed);
        short[] o = new short[len];
        double p = 0, q = 0, det = 1 + r.nextGaussian() * .02;
        for (int i = 0; i < len; i++) {
            double x = (double) i / len * (fr.length - 1);
            int k = Math.min(fr.length - 2, (int) x);
            double f = (fr[k] + (fr[k + 1] - fr[k]) * (x - k)) * det;
            p += 2 * Math.PI * f / 16000; q += 2 * Math.PI * 140 * det / 16000;
            o[i] = (short) (6000 * Math.sin(p) * (.6 + .4 * Math.sin(q)) + 2000 * Math.sin(q) + r.nextGaussian() * 60);
        }
        return o;
    }
    static String sl(String s) { SleepMode.Say x = SleepMode.parse(s, false); return x == null ? null : x.toString(); }
    static String nt(String s) { Notes.Say x = Notes.parse(s, NOW, VN); return x == null ? null : x.op.equals("add") ? "add " + x.note.date + " " + x.note.time + " " + x.note.title + " " + x.note.repeat : x.op.equals("list") ? "list " + x.from + " " + x.to : x.op; }

    public static void main(String[] a) {
        // ---- Lệnh điều khiển: phải nhận
        eq("dừng", "STOP", cmd("Dừng"));
        eq("dừng lại.", "STOP", cmd("Dừng lại."));
        eq("tắt nhạc đi", "STOP", cmd("Tắt nhạc đi"));
        eq("thôi", "STOP", cmd("Thôi!"));
        eq("hãy dừng nhạc", "STOP", cmd("hãy dừng nhạc"));
        eq("to lên", "VOLUME_UP", cmd("To lên"));
        eq("to lên một chút", "VOLUME_UP", cmd("to lên một chút"));
        eq("tăng âm lượng", "VOLUME_UP", cmd("Tăng âm lượng lên"));
        eq("nhỏ lại", "VOLUME_DOWN", cmd("Nhỏ lại"));
        eq("giảm âm lượng", "VOLUME_DOWN", cmd("giảm âm lượng đi"));
        eq("âm lượng 50", "VOLUME_SET=50", cmd("Âm lượng 50"));
        eq("âm lượng 70%", "VOLUME_SET=70", cmd("âm lượng 70%"));
        eq("âm lượng lên 150", "VOLUME_SET=100", cmd("âm lượng lên 150"));
        eq("cuộc trò chuyện mới", "RESET", cmd("Cuộc trò chuyện mới"));
        eq("mở nhạc", "MUSIC", cmd("Mở nhạc"));
        eq("bật radio đi", "MUSIC", cmd("bật radio đi"));
        // Unicode dạng tách dấu (NFD) vẫn phải nhận
        String[][] vols = {
            {"Âm lượng năm mươi", "VOLUME_SET=50"}, {"chỉnh âm lượng lên bảy mươi phần trăm", "VOLUME_SET=70"}, {"âm lượng bảy lăm", "VOLUME_SET=75"},
            {"giảm âm lượng xuống ba mươi", "VOLUME_SET=30"}, {"giảm âm lượng còn 20%", "VOLUME_SET=20"}, {"tăng âm lượng lên một trăm", "VOLUME_SET=100"},
            {"âm lượng mức 5", "VOLUME_SET=50"}, {"âm lượng 5%", "VOLUME_SET=5"}, {"để loa ở mức 40", "VOLUME_SET=40"}, {"chỉnh loa 60", "VOLUME_SET=60"},
            {"Loa ơi, tăng âm lượng tối đa", "VOLUME_SET=100"}, {"mở to nhất", "VOLUME_SET=100"}, {"âm lượng nhỏ nhất", "VOLUME_SET=10"},
            {"tắt tiếng đi", "VOLUME_SET=0"}, {"âm lượng một nửa", "VOLUME_SET=50"}, {"Âm lượng đang bao nhiêu?", "VOLUME_GET"},
            {"tăng volume", "VOLUME_UP"}, {"tăng tiếng lên", "VOLUME_UP"}, {"cho loa to lên", "VOLUME_UP"}, {"mở to lên đi", "VOLUME_UP"}, {"nói to lên", "VOLUME_UP"},
            {"nhỏ quá", "VOLUME_UP"}, {"nghe nhỏ quá mở to lên", "VOLUME_UP"}, {"tăng lên một chút", "VOLUME_UP"}, {"tăng âm lượng thêm hai mươi", "VOLUME_UP"},
            {"bật nhạc to lên", "VOLUME_UP"}, {"cho bài này to lên", "VOLUME_UP"}, {"vặn loa to hơn", "VOLUME_UP"},
            {"giảm volume", "VOLUME_DOWN"}, {"giảm tiếng", "VOLUME_DOWN"}, {"vặn nhỏ xuống", "VOLUME_DOWN"}, {"cho nhỏ lại", "VOLUME_DOWN"}, {"to quá", "VOLUME_DOWN"},
            {"giảm bớt đi", "VOLUME_DOWN"}, {"hạ âm lượng", "VOLUME_DOWN"}, {"giảm âm lượng bớt 10", "VOLUME_DOWN"}, {"loa ồn quá", "VOLUME_DOWN"}, {"nói nhỏ thôi", "VOLUME_DOWN"},
        };
        for (String[] v : vols) eq("âm lượng: " + v[0], v[1], cmd(v[0]));
        for (String t : new String[]{"số nào lớn hơn 5 hay 7", "mở bài em bé nhỏ xinh", "giá vàng tăng lên bao nhiêu", "nhiệt độ hôm nay tăng lên", "âm lượng là gì",
                "kể chuyện con thỏ nhỏ bé", "Hà Nội có to hơn Sài Gòn không", "mấy tuổi thì cao nhất", "tăng cân như thế nào", "loa", "nhỏ"})
            eq("không phải âm lượng: " + t, false, cmd(t) != null && cmd(t).startsWith("VOLUME"));
        { // KeyHelper: sự kiện phím 16 byte của nhân 32-bit
            byte[] ev = new byte[48];
            ev[8] = 1; ev[10] = 0x61; ev[11] = 1; ev[12] = 1;                 // nhấn 0x161
            ev[24] = 1; ev[26] = 0x61; ev[27] = 1;                            // nhả
            ev[40] = 3; ev[42] = 0x35; ev[44] = 1;                            // cảm ứng
            eq("phím: nhấn", 0x161, KeyHelper.keyDown(ev, 0));
            eq("phím: nhả", -1, KeyHelper.keyDown(ev, 16));
            eq("phím: cảm ứng không tính", -1, KeyHelper.keyDown(ev, 32));
            java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
            KeyHelper.pump(new java.io.ByteArrayInputStream(ev), o);
            eq("phím: gửi về app", "key 353\n", o.toString());
            String hc = ButtonReader.helperCmd("/data/app/x/base.apk", 4567, "ab");
            eq("lệnh đọc phím: chạy tách", true, hc.startsWith("trap '' HUP; CLASSPATH=/data/app/x/base.apk app_process /system/bin vn.r1.troly.KeyHelper '4567' 'ab'") && hc.endsWith("&"));
        }
        try { // adbd 5.1 chỉ nhận một kết nối: hai việc trong app phải xếp hàng, máy tính giữ chỗ thì báo rõ
            final java.net.ServerSocket srv = new java.net.ServerSocket(0);
            final java.util.concurrent.atomic.AtomicInteger busy = new java.util.concurrent.atomic.AtomicInteger(), refused = new java.util.concurrent.atomic.AtomicInteger();
            Thread sv = new Thread(new Runnable() { @Override public void run() {
                try { while (true) {
                    final java.net.Socket c = srv.accept();
                    if (busy.get() > 0) { refused.incrementAndGet(); c.close(); continue; }
                    busy.incrementAndGet();
                    new Thread(new Runnable() { @Override public void run() {
                        try { c.getInputStream().read(new byte[64]); c.getOutputStream().write(AdbLocal.encode(AdbLocal.CNXN, 0x01000000, 4096, "device::".getBytes()));
                            while (c.getInputStream().read() >= 0) { } } catch (Exception ignored) { }
                        busy.decrementAndGet();
                    } }).start();
                } } catch (Exception ignored) { }
            } });
            sv.setDaemon(true); sv.start();
            final int port = srv.getLocalPort();
            final AdbLocal a1 = AdbLocal.connect("127.0.0.1", port, 2000);
            final String[] r = {null};
            Thread t2 = new Thread(new Runnable() { @Override public void run() {
                try (AdbLocal a2 = AdbLocal.connect("127.0.0.1", port, 2000)) { r[0] = "được"; } catch (Exception e) { r[0] = e.getMessage(); }
            } });
            t2.start(); Thread.sleep(300);
            eq("ADB: việc thứ hai phải chờ", null, r[0]);
            eq("ADB: không mở kết nối thứ hai", 0, refused.get());
            a1.close(); a1.close(); t2.join(5000);
            eq("ADB: nhả ra thì chạy", "được", r[0]);
            Thread.sleep(200);
            busy.set(1);                                                          // máy tính đang giữ
            refused.set(0);                                                       // t2 có thể bị từ chối một lần khi máy chủ giả chưa dọn xong a1
            String msg = "";
            try (AdbLocal a3 = AdbLocal.connect("127.0.0.1", port, 1000)) { } catch (Exception e) { msg = String.valueOf(e.getMessage()); }
            eq("ADB: bị giữ thì báo rõ", true, msg.contains("adb disconnect"));
            eq("ADB: có thử lại", AdbLocal.TRIES, refused.get());
            busy.set(0);
            try (AdbLocal a4 = AdbLocal.connect("127.0.0.1", port, 1000)) { eq("ADB: sau lỗi vẫn dùng được", true, a4 != null); }
            srv.close();
        } catch (Exception e) { eq("ADB một kết nối", null, e); }
        try { // AI kiểu OpenAI trả lời dần
            final StringBuilder got = new StringBuilder();
            ClaudeStream.Sink k = new ClaudeStream.Sink() { @Override public void text(String d) { got.append(d).append('|'); } };
            String sse = "", end = "data: [DONE]\n\n";
            for (String c : new String[]{"<thi", "nk>nghĩ thầm", "</th", "ink>Chào ", "bạn. a <", " b"})
                sse += "data: {\"choices\":[{\"index\":0,\"delta\":{\"content\":\"" + c + "\"},\"finish_reason\":null}]}\n\n";
            org.json.JSONObject m = OaStream.read(new java.io.ByteArrayInputStream((": ping\n\n" + sse + end).getBytes("UTF-8")), k);
            eq("trả lời dần: bỏ phần suy nghĩ", "Chào |bạn. a | < b|".replace("a | <", "a |<"), got.toString());
            eq("trả lời dần: đủ chữ", "<think>nghĩ thầm</think>Chào bạn. a < b", m.getString("content"));
            boolean cut = false;
            try { OaStream.read(new java.io.ByteArrayInputStream(sse.getBytes("UTF-8")), null); } catch (java.io.IOException e) { cut = true; }
            eq("trả lời dần: đứt giữa chừng thì báo", true, cut);
            m = OaStream.read(new java.io.ByteArrayInputStream(("data: {\"choices\":[{\"delta\":{\"tool_calls\":[{\"index\":0,\"id\":\"x1\",\"function\":{\"name\":\"web_search\",\"arguments\":\"{\\\"query\\\":\"}}]}}]}\n"
                    + "data: {\"choices\":[{\"delta\":{\"tool_calls\":[{\"index\":0,\"function\":{\"arguments\":\"\\\"giá vàng\\\"}\"}}]}}]}\n" + end).getBytes("UTF-8")), k);
            org.json.JSONObject c0 = m.getJSONArray("tool_calls").getJSONObject(0);
            eq("trả lời dần: ghép lời gọi công cụ", "x1 web_search giá vàng", c0.getString("id") + " " + c0.getJSONObject("function").getString("name") + " "
                    + new org.json.JSONObject(c0.getJSONObject("function").getString("arguments")).getString("query"));
            got.setLength(0);
            m = OaStream.read(new java.io.ByteArrayInputStream("{\"choices\":[{\"message\":{\"content\":\"Một cục\"}}]}".getBytes("UTF-8")), k);
            eq("máy chủ trả một cục vẫn đọc được", "Một cục Một cục|", m.getString("content") + " " + got);
            eq("tiếng ồn thành câu bịa", "true true false false", Stt.madeUp("Hãy subscribe cho kênh La La School để không bỏ lỡ những video hấp dẫn") + " "
                    + Stt.madeUp("Cảm ơn các bạn đã theo dõi và hẹn gặp lại.") + " " + Stt.madeUp("Cảm ơn bạn nhé") + " " + Stt.madeUp("Mở video hẹn gặp lại"));
            eq("chậm ở khâu nào", "5.0 giây từ lúc bạn ngừng nói (chờ nói xong 1.2 · nhận giọng nói 0.8 · AI nghĩ 2.5 · tải giọng đọc 0.5)", TroLyService.slow(new long[]{1200, 800}, 2500, 500));
        } catch (Exception e) { eq("trả lời dần", null, e); }
        { // chọn model để đo tốc độ
            List<String> all = java.util.Arrays.asList("claude-opus-5-5-high", "claude-haiku-4-5", "claude-haiku-5-5", "claude-sonnet-5-6", "gemini-3-flash", "gemini-3-pro", "gpt-5-mini", "whisper-large-v3", "text-embedding-3");
            eq("model đáng đo", "[claude-opus-5-5-high, claude-haiku-5-5, gemini-3-flash, gpt-5-mini, claude-sonnet-5-6]", OaSpeed.pick(all, "claude-opus-5-5-high", 5).toString());
            eq("toàn model lạ thì vẫn thử vài cái", "[c, b, a]", OaSpeed.pick(java.util.Arrays.asList("a", "b", "c", "x-embed"), "", 5).toString());
        }
        { // giọng đọc Azure
            eq("khu vực Azure", "southeastasia southeastasia eastus southeastasia japaneast []", Azure.region("Southeast Asia ") + " " + Azure.region("https://southeastasia.api.cognitive.microsoft.com/")
                    + " " + Azure.region("eastus") + " " + Azure.region("") + " " + Azure.region("japaneast.tts.speech.microsoft.com") + " [" + Azure.region("evil.com/x?") + "]");
            eq("lời gửi Azure", "<speak version='1.0' xmlns='http://www.w3.org/2001/10/synthesis' xml:lang='vi-VN'><voice name='v'>a &lt;b&gt; &amp; c</voice></speak>", Azure.ssml("a <b> & c", "v", 0, 0));
            eq("đổi tốc độ, cao độ", true, Azure.ssml("a", "v", -7, 5).contains("<prosody rate='-7%' pitch='+5%'>a</prosody>"));
        }
        { // nhận ra lúc dứt lời, cả khi có tiếng tivi
            java.util.Random rnd = new java.util.Random(5);
            for (int noise : new int[]{40, 250, 600, 900}) {
                Vad v = new Vad(300);
                int silent = 0, speech = 0, endAt = -1;
                for (int t = 0; t < 12000; t += 60) {
                    boolean talking = t >= 600 && t < 3000 && (t / 60) % 7 != 0;           // nói 2,4 giây, có chỗ ngắt giữa các tiếng
                    int lv = talking ? 2500 + rnd.nextInt(3000) : (int) (noise * (0.8 + 0.4 * rnd.nextDouble()));
                    if (v.speech(lv)) { speech += 60; silent = 0; } else if (speech > 0) silent += 60;
                    if (speech >= 240 && silent >= Vad.endSilence("ultra", speech)) { endAt = t; break; }
                }
                eq("dứt lời khi ồn " + noise + " (kết thúc lúc " + endAt + ")", true, endAt >= 3400 && endAt <= 4200);
            }
            eq("câu ngắn chờ thêm", 1100, Vad.endSilence("ultra", 300));
            eq("chế độ từ tốn", 2300, Vad.endSilence("careful", 300));
            eq("mặc định: ngừng 1 giây giữa câu vẫn chờ", true, Vad.endSilence("balanced", 2000) > 1000);
            double[] sp = WakeVosk.span("{\"result\" : [{ \"conf\" : 0.9, \"end\" : 1.2, \"start\" : 1.0, \"word\" : \"loa\" }, { \"conf\" : 0.7, \"end\" : 1.6, \"start\" : 1.2, \"word\" : \"ơi\" }], \"text\" : \"loa ơi\"}", WakeVosk.parsePhrases(java.util.Arrays.asList("loa ơi")), .6f);
            eq("chỗ gọi tên trong câu", "1.0 1.6", sp == null ? null : sp[0] + " " + sp[1]);
            eq("ngưỡng từ đánh thức", "0.600", String.format(java.util.Locale.US, "%.3f", WakeVosk.effective(0.40f)));
        }
        { // cắt câu để đọc ngay khi AI đang viết
            eq("chưa đủ câu", 0, Speaker.sentenceEnd("Hôm nay trời", true));
            eq("câu đầu", 18, Speaker.sentenceEnd("Hôm nay trời nắng. Nhiệt", true));
            eq("chưa chắc hết câu (3.5)", 0, Speaker.sentenceEnd("Giá là 3.5", true));
            eq("câu đầu dài: cắt ở dấu phẩy", true, Speaker.sentenceEnd("Theo dự báo của trung tâm khí tượng thủy văn quốc gia, hôm nay", true) > 0);
            eq("câu sau gom dài hơn", 0, Speaker.sentenceEnd("Ừ nhé. Tiếp", false));
        }
        try { // ghép dòng chảy của Claude
            String sse = "event: message_start\ndata: {\"type\":\"message_start\",\"message\":{\"model\":\"claude-haiku-5-5\",\"content\":[],\"usage\":{\"input_tokens\":50,\"output_tokens\":1}}}\n\n"
                + "data: {\"type\":\"content_block_start\",\"index\":0,\"content_block\":{\"type\":\"thinking\",\"thinking\":\"\",\"signature\":\"\"}}\n\ndata: {\"type\":\"content_block_delta\",\"index\":0,\"delta\":{\"type\":\"signature_delta\",\"signature\":\"abc\"}}\n\ndata: {\"type\":\"content_block_stop\",\"index\":0}\n\ndata: {\"type\":\"ping\"}\n\n"
                + "data: {\"type\":\"content_block_start\",\"index\":1,\"content_block\":{\"type\":\"text\",\"text\":\"\"}}\n\ndata: {\"type\":\"content_block_delta\",\"index\":1,\"delta\":{\"type\":\"text_delta\",\"text\":\"Để mình \"}}\n\ndata: {\"type\":\"content_block_delta\",\"index\":1,\"delta\":{\"type\":\"text_delta\",\"text\":\"tìm.\"}}\n\ndata: {\"type\":\"content_block_stop\",\"index\":1}\n\n"
                + "data: {\"type\":\"content_block_start\",\"index\":2,\"content_block\":{\"type\":\"tool_use\",\"id\":\"t1\",\"name\":\"web_search\",\"input\":{}}}\n\ndata: {\"type\":\"content_block_delta\",\"index\":2,\"delta\":{\"type\":\"input_json_delta\",\"partial_json\":\"{\\\"query\\\":\"}}\n\ndata: {\"type\":\"content_block_delta\",\"index\":2,\"delta\":{\"type\":\"input_json_delta\",\"partial_json\":\"\\\"giá vàng\\\"}\"}}\n\ndata: {\"type\":\"content_block_stop\",\"index\":2}\n\n"
                + "data: {\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"tool_use\"},\"usage\":{\"output_tokens\":33}}\n\ndata: {\"type\":\"message_stop\"}\n\n";
            final StringBuilder heard = new StringBuilder();
            org.json.JSONObject r = ClaudeStream.read(new java.io.ByteArrayInputStream(sse.getBytes("UTF-8")), new ClaudeStream.Sink() { @Override public void text(String d) { heard.append(d).append('|'); } });
            eq("dòng chảy: đọc từng đoạn", "Để mình |tìm.|", heard.toString());
            eq("dòng chảy: lý do dừng", "tool_use", r.getString("stop_reason"));
            eq("dòng chảy: chữ ký giữ nguyên", "abc", r.getJSONArray("content").getJSONObject(0).getString("signature"));
            eq("dòng chảy: tham số công cụ", "giá vàng", r.getJSONArray("content").getJSONObject(2).getJSONObject("input").getString("query"));
            eq("dòng chảy: token", "50/33", r.getJSONObject("usage").getInt("input_tokens") + "/" + r.getJSONObject("usage").getInt("output_tokens"));
            boolean cut = false;
            try { ClaudeStream.read(new java.io.ByteArrayInputStream(sse.substring(0, 600).getBytes("UTF-8")), null); } catch (Exception e) { cut = true; }
            eq("dòng chảy: đứt giữa chừng thì báo lỗi", true, cut);
        } catch (Exception e) { eq("dòng chảy Claude", null, e); }
        eq("bảng phím", "[164, 353]", ButtonReader.fromKeyLayout("key 353   PHICOMM_OK\nkey 28    ENTER\nkey 164 MEDIA_PLAY_PAUSE\n# key 9 HEADSETHOOK\n").toString());
        String ks = TroLyService.KEY_SERVICE;
        eq("bật trợ năng: chưa có", null, TroLyService.keyServiceCmds(null)[1]);
        eq("bật trợ năng: giữ dịch vụ khác", true, TroLyService.keyServiceCmds("a/b")[0].contains("a/b:" + ks));
        eq("bật trợ năng: có tên mà không chạy thì gỡ rồi thêm", true, !TroLyService.keyServiceCmds("a/b:" + ks)[0].contains(ks) && TroLyService.keyServiceCmds("a/b:" + ks)[1].contains("a/b:" + ks));
        eq("kết quả tạm có từ đánh thức", "loa ơi", WakeVosk.matchPartial("{\n  \"partial\" : \"và loa ơi [unk]\"\n}", WakeVosk.parsePhrases(java.util.Arrays.asList("loa ơi"))));
        eq("kết quả tạm không có", null, WakeVosk.matchPartial("{\"partial\" : \"cái loa\"}", WakeVosk.parsePhrases(java.util.Arrays.asList("loa ơi"))));
        eq("NFD to lên", "VOLUME_UP", cmd(java.text.Normalizer.normalize("To lên", java.text.Normalizer.Form.NFD)));

        // ---- Câu hỏi bình thường: KHÔNG được coi là lệnh
        eq("nhớ lại", null, cmd("Bạn có nhớ lại câu chuyện hôm qua không"));
        eq("nhớ lại ngắn", null, cmd("nhớ lại"));
        eq("lớn lên", null, cmd("Khi lớn lên em muốn làm bác sĩ thì phải học những môn gì"));
        eq("to hơn so sánh", null, cmd("Con voi và con hổ con nào to hơn và vì sao lại như vậy"));
        eq("dùng", null, cmd("dùng"));
        eq("dừng xe", null, cmd("Làm sao để dừng xe an toàn khi đổ dốc"));
        eq("mở nhạc gì", null, cmd("mở nhạc gì cho em bé ngủ ngon bây giờ"));
        eq("âm lượng câu hỏi dài", null, cmd("Âm lượng 50 đề xi ben có hại cho tai không nếu nghe cả ngày dài"));
        eq("thời tiết: trả lời ngay trên loa", "WEATHER=0::hà nội", cmd("Hôm nay thời tiết Hà Nội thế nào"));
        eq("rỗng", null, cmd(""));

        // ---- Từ đánh thức
        String W = "loa ơi, ơi loa, alexa, ok loa";
        eq("loa ơi + câu hỏi", "mấy giờ rồi?", Commands.afterWakeWord("Loa ơi, mấy giờ rồi?", W));
        eq("chỉ gọi tên", "", Commands.afterWakeWord("Loa ơi.", W));
        eq("alexa", "bật nhạc", Commands.afterWakeWord("Alexa bật nhạc", W));
        eq("dấu phẩy tách rời", "hôm nay thứ mấy", Commands.afterWakeWord("Loa ơi , hôm nay thứ mấy", W));
        eq("không gọi", null, Commands.afterWakeWord("Hôm nay trời đẹp quá", W));
        eq("không khớp nửa từ", null, Commands.afterWakeWord("cái bloa ơi", W));
        eq("gọi giữa câu", "tắt nhạc", Commands.afterWakeWord("à này loa ơi tắt nhạc", W));
        eq("ok loa", "kể chuyện", Commands.afterWakeWord("OK loa, kể chuyện", W));

        // ---- Làm sạch văn bản trước khi đọc
        eq("bỏ markdown", "Xin chào. Đây là danh sách. Mục một", Speaker.clean("**Xin chào**\n\nĐây là danh sách\n- Mục một"));
        eq("bỏ link + trích dẫn", "Xem thêm tại", Speaker.clean("Xem thêm tại https://example.com [1]"));

        // ---- Cắt câu cho Google TTS (≤ 180 ký tự mỗi đoạn, không mất chữ)
        StringBuilder longText = new StringBuilder();
        for (int i = 0; i < 40; i++) longText.append("Câu thứ ").append(i).append(" nói về thời tiết hôm nay. ");
        String lt = longText.toString().trim();
        List<String> parts = Speaker.split(lt, 180);
        boolean allShort = true;
        StringBuilder joined = new StringBuilder();
        for (String p : parts) { if (p.length() > 180 || p.isEmpty()) allShort = false; joined.append(p).append(' '); }
        eq("đoạn ≤180", true, allShort);
        eq("không mất chữ", lt.replaceAll("\\s+", " "), joined.toString().trim().replaceAll("\\s+", " "));
        StringBuilder noSpace = new StringBuilder();
        for (int i = 0; i < 500; i++) noSpace.append('a');
        List<String> p2 = Speaker.split(noSpace.toString(), 180);
        int total = 0; boolean ok2 = true;
        for (String p : p2) { total += p.length(); if (p.length() > 180) ok2 = false; }
        eq("chuỗi không có khoảng trắng", true, ok2 && total == 500);
        eq("câu ngắn", 1, Speaker.split("Xin chào.", 180).size());

        // ---- WAV + mức âm
        byte[] wav = Mic.wav(new byte[3200], 16000);
        eq("WAV dài", 44 + 3200, wav.length);
        eq("WAV RIFF", "RIFF", new String(wav, 0, 4));
        eq("WAV tần số", 16000, (wav[24] & 0xff) | (wav[25] & 0xff) << 8 | (wav[26] & 0xff) << 16);
        short[] s = new short[100];
        for (int i = 0; i < 100; i++) s[i] = (short) (i % 2 == 0 ? 1000 : -1000);
        eq("RMS", 1000, Mic.rms(s, 100));

        // ---- Đổi tần số mẫu (24 kHz Google TTS -> 16 kHz)
        short[] r24 = new short[2400];
        for (int i = 0; i < r24.length; i++) r24[i] = (short) (i % 100 * 100);
        short[] r16 = Speaker.resample(r24, 24000, 16000);
        eq("resample độ dài", 1600, r16.length);
        eq("resample mẫu đầu", (short) 0, r16[0]);
        eq("resample giữ nguyên khi cùng tần số", 2400, Speaker.resample(r24, 16000, 16000).length);
        eq("resample 22050->16000", 16000, Speaker.resample(new short[22050], 22050, 16000).length);

        // ---- Nhận dạng link nhạc
        eq("youtube watch", "dQw4w9WgXcQ", Music.youtubeId("https://www.youtube.com/watch?v=dQw4w9WgXcQ&list=RD123"));
        eq("youtube watch có tham số trước", "dQw4w9WgXcQ", Music.youtubeId("https://m.youtube.com/watch?feature=share&v=dQw4w9WgXcQ"));
        eq("youtu.be", "dQw4w9WgXcQ", Music.youtubeId("https://youtu.be/dQw4w9WgXcQ?si=abc"));
        eq("shorts", "dQw4w9WgXcQ", Music.youtubeId("https://youtube.com/shorts/dQw4w9WgXcQ"));
        eq("youtube music", "dQw4w9WgXcQ", Music.youtubeId("https://music.youtube.com/watch?v=dQw4w9WgXcQ"));
        eq("playlist không có id bài", null, Music.youtubeId("https://www.youtube.com/playlist?list=PL123"));
        eq("là zing", true, Music.isZing("https://zingmp3.vn/bai-hat/Mua-Dong/vEeFGLlJl5F0.html"));
        eq("không phải zing", false, Music.isZing("https://example.com/zingmp3.vn"));
        eq("zing bài hát -> tên", "Mua Dong Chua Bao Gio Toi Uyen Linh Vu",
           Music.zingQuery("https://zingmp3.vn/bai-hat/Mua-Dong-Chua-Bao-Gio-Toi-Uyen-Linh-Vu/vEeFGLlJl5F0.html"));
        eq("zing playlist -> tên", "Nhung Bai Hat Hay Nhat Cua Vu",
           Music.zingQuery("https://zingmp3.vn/playlist/Nhung-Bai-Hat-Hay-Nhat-Cua-Vu-/ZOAFW0WC.html"));
        eq("mp3 trực tiếp", true, Music.isDirectAudio("https://www.soundhelix.com/examples/mp3/SoundHelix-Song-1.mp3"));
        eq("radio stream", true, Music.isDirectAudio("http://stream.example.vn:8000/live"));
        eq("youtube không trực tiếp", false, Music.isDirectAudio("https://youtu.be/dQw4w9WgXcQ"));
        eq("zing không trực tiếp", false, Music.isDirectAudio("https://zingmp3.vn/bai-hat/x/y.html"));
        eq("trang html", false, Music.isDirectAudio("http://radio.example.com/nghe.html"));

        // ---- Lệnh mở nhạc bằng giọng nói
        eq("mở bài", "PLAY:mùa đông chưa bao giờ tới", cmd("Mở bài Mùa đông chưa bao giờ tới"));
        eq("phát bài hát", "PLAY:lạc trôi", cmd("Phát bài hát Lạc trôi đi"));
        eq("cho tôi nghe bài", "PLAY:em của ngày hôm qua", cmd("Cho tôi nghe bài Em của ngày hôm qua"));
        eq("nhạc của", "PLAY:sơn tùng", cmd("Mở nhạc của Sơn Tùng"));
        eq("trên youtube", "PLAY:nơi này có anh", cmd("Mở bài nơi này có anh trên YouTube"));
        eq("mở X trên zing", "PLAY:hãy trao cho anh", cmd("mở hãy trao cho anh trên Zing MP3"));
        eq("loa ơi đã bỏ, hãy mở bài", "PLAY:see tình", cmd("hãy mở bài See tình nhé"));
        eq("bài tiếp theo", "NEXT", cmd("Bài tiếp theo"));
        eq("chuyển bài", "NEXT", cmd("chuyển bài đi"));
        eq("mở nhạc (mặc định)", "MUSIC", cmd("Mở nhạc"));
        eq("mở nhạc gì -> câu hỏi", null, cmd("Mở nhạc gì cho bé ngủ"));
        eq("bài nào hay -> câu hỏi", null, cmd("phát bài nào hay"));
        eq("có nên mở bài -> câu hỏi", null, cmd("có nên mở bài buồn không"));

        // ---- Radio
        eq("mở đài", "RADIO:vov giao thông", cmd("Mở đài VOV giao thông"));
        eq("nghe radio", "RADIO:voh", cmd("nghe radio VOH nhé"));
        eq("bật kênh", "RADIO:vov1", cmd("Bật kênh VOV1"));
        eq("mở đài (mặc định)", "MUSIC", cmd("Mở đài"));
        eq("đài nào -> câu hỏi", null, cmd("mở đài nào hay"));
        // ---- Lệnh nhạc nói tự nhiên hơn (bản 1.9.1)
        eq("bật nhạc", "MUSIC", cmd("Bật nhạc"));
        eq("nghe nhạc đi", "MUSIC", cmd("nghe nhạc đi"));
        eq("tôi muốn nghe nhạc", "MUSIC", cmd("Tôi muốn nghe nhạc"));
        eq("mở một bài hát gì đó", "MUSIC", cmd("mở một bài hát gì đó"));
        eq("mở radio: đánh dấu là radio", 1, Commands.parse("Mở radio").value);
        eq("mở nhạc: không phải radio", 0, Commands.parse("Mở nhạc").value);
        eq("mở cho tôi bài", "PLAY:lạc trôi", cmd("Mở cho tôi bài Lạc Trôi"));
        eq("mở X (không có chữ bài)", "PLAY:lạc trôi", cmd("Mở Lạc Trôi"));
        eq("loa ơi mở bài", "PLAY:nơi này có anh", cmd("Loa ơi, mở bài Nơi này có anh."));
        eq("tôi muốn nghe X", "PLAY:hãy trao cho anh", cmd("Tôi muốn nghe Hãy trao cho anh"));
        eq("cho tôi nghe X đi", "PLAY:chúng ta của hiện tại", cmd("Cho tôi nghe Chúng ta của hiện tại đi"));
        eq("phát nhạc X cho tôi nghe", "PLAY:sơn tùng", cmd("Phát nhạc Sơn Tùng cho tôi nghe"));
        eq("nghe đài", "RADIO:vov giao thông", cmd("nghe đài VOV giao thông đi"));
        eq("nghe nói: không phải lệnh", null, cmd("Nghe nói hôm nay trời mưa to"));
        eq("phát triển: không phải lệnh", null, cmd("Phát triển kinh tế là gì"));
        eq("mở cửa: không phải lệnh", null, cmd("Mở cửa sổ ra"));
        eq("mở rộng: không phải lệnh", null, cmd("mở rộng kiến thức"));
        // ---- Đèn từng bóng
        try {
            LedArt.Ear ea = new LedArt.Ear();
            ea.level = .62; ea.bass = .7; ea.mid = .45; ea.treb = .3; ea.beat = .8; ea.beatAge = .13; ea.beats = 7; ea.hour = 15.4; ea.dawn = .6;
            System.arraycopy(new double[]{.9, .7, .5, .6, .4, .3, .2, .1}, 0, ea.band, 0, 8);
            System.arraycopy(new double[]{.62, .5, .7, .3, .2, .6, .1, .4, .3, .2, .1, 0}, 0, ea.hist, 0, 12);
            double[][] gp = LedArt.colors("ff0000,ffe000,00ffa8,5a00ff");
            int n = 0; String bad = "";
            for (String l : new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get("test/led-golden.txt")), "UTF-8").split("\n")) {
                String[] f = l.split(" ");
                double T = Double.parseDouble(f[3]);
                int x = Integer.parseInt(f[2]);
                double[] got = f[0].equals("B") ? LedArt.base(f[1], gp, x, T, 2, ea) : new double[]{LedArt.rim(f[1], x, T, ea)};
                for (int q = 0; q < got.length; q++) if (Math.abs(got[q] - Double.parseDouble(f[4 + q])) > .002 && bad.length() < 200) bad += l + " / " + got[q] + "; ";
                n++;
            }
            eq("đèn: hình xem trước (JS) khớp đèn thật (Java)", "", bad);
            eq("đèn: đủ mẫu so khớp", true, n > 600);
            String jump = "", range = "", flat = "";
            for (String e : LedArt.EFFECTS) {
                String[] f = e.split("\\|", -1);
                eq("hiệu ứng " + f[0] + ": đủ cột, dải màu có thật", true, f.length == 9 && LedArt.palette(f[3], "ff0000").length >= 1 && java.util.Arrays.toString(LedArt.PALETTES).contains(f[3] + "|"));
                double[][] p = LedArt.palette(f[3], "ff0000,00ff00");
                double k = Double.parseDouble(f[5]), sp = Double.parseDouble(f[4]), big = 0;
                int colors = 0;
                double[][] prev = null;
                for (int t = 0; t < 900; t++) {
                    java.util.Set<String> set = new java.util.HashSet<>();
                    double[][] now = new double[15][];
                    for (int b = 0; b < 15; b++) {
                        double[] o = LedArt.base(f[2], p, b, t * .033 * sp, k, ea);
                        for (double v : o) if (Double.isNaN(v) || v < -.001 || v > 2.6) range += f[0] + " ";
                        now[b] = o;
                        set.add(Math.round(o[0] * 40) + "," + Math.round(o[1] * 40) + "," + Math.round(o[2] * 40));
                        if (prev != null) for (int q = 0; q < 3; q++) big = Math.max(big, Math.abs(LedArt.cl(o[q]) - LedArt.cl(prev[b][q])));
                    }
                    colors = Math.max(colors, set.size());
                    prev = now;
                }
                if (f[7].matches("flow|calm|nature") && !f[2].matches("twinkle|drops|fire") && big > .3) jump += f[0] + "=" + String.format(java.util.Locale.US, "%.2f ", big);
                if (!f[2].equals("solid") && colors < 4 && !f[2].equals("police")) flat += f[0] + "=" + colors + " ";
            }
            eq("đèn: dải màu trôi mượt, không nhảy màu", "", jump);
            eq("đèn: nhiều màu cùng lúc trên đế", "", flat);
            eq("đèn: giá trị hợp lệ", "", range);
            for (String r : LedArt.RIMS) for (int t = 0; t < 300; t++) for (int b = 0; b < 24; b++) { double v = LedArt.rim(r.split("\\|")[0], b, t * .05, ea); if (Double.isNaN(v) || v < -.001 || v > 1.3) { eq("vành " + r, "0..1", v); t = 999; break; } }
            // ghi ra đèn
            eq("đèn: dòng ghi", "7fff ff0000\n", new String(LedPort.line(0x7fff, 0xff0000)));
            eq("đèn: mặt nạ bóng vành cuối", "4000000000 0a0a0a\n", new String(LedPort.line(1L << 38, 0x0a0a0a)));
            byte[] fr = new byte[LedPort.FRAME];
            for (int b = 0; b < 7; b++) fr[b * 3] = (byte) 255;
            fr[45] = (byte) 128;
            int[] st0 = new int[39];
            java.util.List<long[]> df = LedPort.diff(st0, fr);
            eq("đèn: chỉ ghi bóng đổi màu, gộp bóng cùng màu", "7f:ff0000 8000:808080", Long.toHexString(df.get(0)[0]) + ":" + Long.toHexString(df.get(0)[1]) + " " + Long.toHexString(df.get(1)[0]) + ":" + Long.toHexString(df.get(1)[1]));
            eq("đèn: hai lần ghi", 2, df.size());
            java.io.File lf = java.io.File.createTempFile("led", "");
            java.io.ByteArrayOutputStream cmd = new java.io.ByteArrayOutputStream(), rep = new java.io.ByteArrayOutputStream();
            cmd.write(3); cmd.write(1); cmd.write(fr); cmd.write(1); cmd.write(fr); cmd.write(2); cmd.write(new byte[LedPort.FRAME]);
            KeyHelper.serve(new java.io.DataInputStream(new java.io.ByteArrayInputStream(cmd.toByteArray())), rep, lf.getPath());
            eq("đèn: tiến trình phụ ghi đúng (khung trùng thì thôi)", "7f ff0000\n7f80 000000\n8000 808080\n7fffff0000 000000\n7fff 000000\n7fffff8000 000000\n", new String(java.nio.file.Files.readAllBytes(lf.toPath())));
            eq("đèn: trả lời", true, new String(rep.toByteArray()).startsWith("led ok\nled f ") && new String(rep.toByteArray()).split("led f ").length == 4);
            rep.reset();
            KeyHelper.serve(new java.io.DataInputStream(new java.io.ByteArrayInputStream(new byte[]{3})), rep, "/khong/co/led");
            eq("đèn: không ghi được thì báo", true, new String(rep.toByteArray()).startsWith("led no "));
            // 2.18.2: adbd kẹt (nhận kết nối nhưng không mở shell): phải báo lỗi, không coi là "không in gì"
            final java.net.ServerSocket jam = new java.net.ServerSocket(0);
            new Thread(new Runnable() { @Override public void run() { try (java.net.Socket c = jam.accept()) {
                java.io.DataInputStream ji = new java.io.DataInputStream(c.getInputStream()); byte[] h = new byte[24 + 7]; ji.readFully(h);
                c.getOutputStream().write(AdbLocal.encode(AdbLocal.CNXN, 0x01000000, 4096, "device::".getBytes()));
                h = new byte[24]; ji.readFully(h); ji.readFully(new byte[AdbLocal.rle(h, 12)]);
                c.getOutputStream().write(AdbLocal.encode(AdbLocal.CLSE, 0, AdbLocal.rle(h, 4), new byte[0])); Thread.sleep(300); } catch (Exception ignored) { } } }).start();
            String jm = "";
            try (AdbLocal j = AdbLocal.connect("127.0.0.1", jam.getLocalPort(), 3000)) { jm = "[" + j.shell("pm list packages", 3000) + "]"; } catch (Exception e) { jm = e.getClass().getSimpleName() + (e.getMessage().contains("rút điện") ? " rút điện" : ""); }
            eq("ADB kẹt thì báo rõ", "Refused rút điện", jm);
            // chạy lệnh qua tiến trình phụ, phím trong capabilities
            rep.reset(); cmd.reset();
            for (String x : new String[]{"echo ra; echo loi 1>&2; exit 3", "true"}) { byte[] q = x.getBytes("UTF-8"); cmd.write(java.nio.ByteBuffer.allocate(13 + q.length).put((byte) 6).putInt(x.length()).putInt(5000).putInt(q.length).put(q).array()); }
            KeyHelper.serve(new java.io.DataInputStream(new java.io.ByteArrayInputStream(cmd.toByteArray())), rep, "/x");
            for (int k = 0; k < 100 && new String(rep.toByteArray()).split("\n").length < 2; k++) Thread.sleep(30);
            java.util.Set<String> rs = new java.util.TreeSet<>();
            for (String x : new String(rep.toByteArray()).trim().split("\n")) { String[] g = x.split(" ", 4); rs.add(g[0] + " " + g[1] + " " + g[2] + " " + (g.length > 3 ? new String(KeyHelper.unhex(g[3]), "UTF-8") : "")); }
            eq("chạy lệnh: mã thoát và chữ in ra", "[sh 30 3 ra\nloi\n, sh 4 0 ]", rs.toString());
            eq("phím 353 trong capabilities", "true false true", KeyHelper.hasKey("2 0 0 0 0 0 0 0 0 0 0 1", 353) + " " + KeyHelper.hasKey("2 0 0 0 0 0 0 0 0 0 0 1", 352) + " " + KeyHelper.hasKey("2 0 0 0 0 0 0 0 0 0 0 1", 0));
            eq("không có nhóm / chữ lạ", "false false", KeyHelper.hasKey("0", 353) + " " + KeyHelper.hasKey("", 116));
            eq("đèn: loa khởi động lại ngay sau khi thử → tự tắt", true, Lights.crashed(false, 1000000, 1030000));
            eq("đèn: đã chạy ổn thì thôi", false, Lights.crashed(true, 1000000, 1030000));
            eq("đèn: khởi động lại từ trước / rất lâu sau", "false/false", Lights.crashed(false, 1000000, 900000) + "/" + Lights.crashed(false, 1000000, 9000000));
            java.util.Set<String> sh = new java.util.HashSet<>();
            int cnt = 0; for (String e : LedArt.EFFECTS) { String[] f = e.split("\\|", -1); if (!f[7].equals("music") && !f[2].matches("police|strobe|solid|static")) cnt++; }
            for (int t = 0; t < cnt; t++) sh.add(Lights.shuffled(cnt * 5L + t));
            eq("đèn: tự đổi không lặp trong một vòng", cnt, sh.size());
            // theo nhạc: trống 120 nhịp / phút
            LedEar le = new LedEar();
            byte[] kick = new byte[512], soft = new byte[512];
            for (int b = 2; b < 512; b++) soft[b] = 6;
            System.arraycopy(soft, 0, kick, 0, 512); kick[2] = 90; kick[4] = 80;
            for (int t = 0; t < 300; t++) le.feed(t % 15 < 2 ? kick : soft, 1 / 30.0);
            eq("đèn: bắt được nhịp trống (10 giây, 20 nhịp)", true, Math.abs(le.ear.beats - 20) <= 2);
            for (int t = 0; t < 120; t++) le.feed(new byte[512], 1 / 30.0);
            eq("đèn: hết nhạc thì lặng", true, le.quiet() > 3 && le.ear.level < .02);
            // đường lùi 7 màu
            double[][] one = new double[15][];
            Object[][] cs = {{"ff0000", 500}, {"ff8000", 252}, {"00ff20", 501}, {"00ffe0", 255}, {"0020ff", 502}, {"b400ff", 253}, {"ffffff", 202}, {"000000", 504}};
            for (Object[] x : cs) { java.util.Arrays.fill(one, LedArt.colors((String) x[0])[0]); eq("đèn lùi: " + x[0], x[1], LedFx.nearest(one, 1)); }
            eq("đèn cũ → mới", "ocean fire mspec solid rainbow", LedFx.fromOld("cool") + " " + LedFx.fromOld("fire") + " " + LedFx.fromOld("music") + " " + LedFx.fromOld("solid") + " " + LedFx.fromOld("rainbow"));
            eq("đèn: độ sáng 0 / 100%", "0/255", LedArt.pwm(0, 1) + "/" + LedArt.pwm(1, 1));
        } catch (Exception e) { eq("đèn từng bóng", "ok", String.valueOf(e)); e.printStackTrace(); }
        try { // tiền Claude: giá, sang ngày / tháng mới, giới hạn, lưu file
            org.json.JSONObject u = new org.json.JSONObject().put("input_tokens", 1000000).put("output_tokens", 1000000);
            eq("giá Haiku 5.5", "0.600", String.format(java.util.Locale.US, "%.3f", ClaudeUsage.cost("claude-haiku-5-5", u)));
            eq("giá Opus 5.6", "24.000", String.format(java.util.Locale.US, "%.3f", ClaudeUsage.cost("claude-opus-5-6", u)));
            eq("giá lượt tìm trả phí", "0.030", String.format(java.util.Locale.US, "%.3f", ClaudeUsage.cost("claude-haiku-5-5",
                    new org.json.JSONObject().put("server_tool_use", new org.json.JSONObject().put("web_search_requests", 3)))));
            java.io.File f = java.io.File.createTempFile("usage", ".json"); f.delete();
            java.util.TimeZone vn = java.util.TimeZone.getTimeZone("Asia/Ho_Chi_Minh");
            long t0 = 1798722000000L;                                       // 31/12/2026 20:00 giờ VN
            ClaudeUsage c = new ClaudeUsage(f);
            c.add("claude-haiku-5-5", u, t0 - 86400000L, vn);
            c.add("claude-haiku-5-5", u, t0, vn);
            c = new ClaudeUsage(f);                                          // mở lại app: đọc từ file
            eq("còn dưới giới hạn ngày", null, c.blocked(1, 0, t0, vn));
            eq("chạm giới hạn ngày", true, c.blocked(0.5, 0, t0, vn).contains("hôm nay"));
            eq("chạm giới hạn tháng", true, c.blocked(1, 1.1, t0, vn).contains("tháng này"));
            eq("sang năm mới đếm lại", null, c.blocked(0.5, 1.1, t0 + 5 * 3600000L, vn));
            eq("không đặt giới hạn", null, c.blocked(0, 0, t0, vn));
            eq("giới hạn dấu phẩy", 2.5, ClaudeUsage.limit("2,5"));
            eq("giới hạn chữ lạ", 0.0, ClaudeUsage.limit("abc"));
            f.delete();
        } catch (Exception e) { eq("tiền Claude", null, e); }
        try { // app cài thêm: ẩn / hiện, không đụng app hệ thống
            final java.util.Set<String> hid = new java.util.TreeSet<>(), dis = new java.util.TreeSet<>();
            final java.util.List<String> log = new java.util.ArrayList<>();
            final boolean[] canHide = {true}, up = {false};
            OtherApps.Shell sh = new OtherApps.Shell() { @Override public String run(String c, int ms) {
                log.add(c);
                if (!up[0]) return "Error: Could not access the Package Manager.  Is the system running?";
                java.util.List<String> sys = java.util.Arrays.asList("android", "com.phicomm.speaker.player", "com.phicomm.speaker.device", "com.phicomm.speaker.launcher", "com.phicomm.speaker.netctl");
                java.util.List<String> third = java.util.Arrays.asList("vn.r1.troly", "com.r1box");
                if (c.startsWith("pm list")) {
                    java.util.List<String> all = new java.util.ArrayList<>(third);
                    if (!c.contains("-3")) all.addAll(sys);
                    StringBuilder b = new StringBuilder();
                    for (String p : all) if ((c.contains("-u") || !hid.contains(p)) && (!c.contains("-d") || dis.contains(p))) b.append("package:").append(p).append("\r\n");
                    return b.toString();
                }
                for (String x : c.split(";")) {
                    String[] w = x.trim().split(" ");
                    String p = w[w.length - 1];
                    if (x.trim().startsWith("pm hide") && canHide[0]) hid.add(p);
                    if (x.trim().startsWith("pm unhide")) hid.remove(p);
                    if (x.trim().startsWith("pm disable-user")) dis.add(p);
                    if (x.trim().startsWith("pm enable")) dis.remove(p);
                }
                return "";
            } };
            OtherApps st = new OtherApps(sh);
            boolean threw = false;
            try { st.set("com.r1box", true); } catch (Exception e) { threw = true; }
            eq("pm chưa sẵn sàng thì báo lỗi", true, threw);
            up[0] = true; canHide[0] = false;
            st.set("com.r1box", true);
            eq("không ẩn được thì tắt gói", "[com.r1box]", dis.toString());
            st.set("com.r1box", false);
            eq("bật lại gói đã tắt", 0, dis.size());
            canHide[0] = true;
            eq("trợ lý gốc: ban đầu đang bật", "true/false", st.stock().getBoolean("present") + "/" + st.stock().getBoolean("locked"));
            st.lockStock(true);
            eq("trợ lý gốc: khóa đúng gói, không đụng launcher / netctl", "[com.phicomm.speaker.device, com.phicomm.speaker.player]", hid.toString());
            eq("trợ lý gốc: báo đã khóa", true, st.stock().getBoolean("locked"));
            st.lockStock(true);
            st.lockStock(false);
            eq("trợ lý gốc: mở khóa", "0/false", hid.size() + "/" + st.stock().getBoolean("locked"));
            canHide[0] = false;
            st.lockStock(true);
            eq("trợ lý gốc: không ẩn được thì tắt gói", "true/2", st.stock().getBoolean("locked") + "/" + dis.size());
            st.lockStock(false);
            eq("trợ lý gốc: mở lại gói đã tắt", 0, dis.size());
            canHide[0] = true;
            long mi = 60000;
            eq("an toàn: chưa khóa thì không làm gì", null, OtherApps.safety(false, false, false, 99 * mi));
            eq("an toàn: mất mạng 5 phút: chờ", null, OtherApps.safety(true, false, false, 5 * mi));
            eq("an toàn: mất mạng 11 phút: tạm mở", false, OtherApps.safety(true, false, false, 11 * mi));
            eq("an toàn: đã tạm mở thì thôi", null, OtherApps.safety(true, true, false, 99 * mi));
            eq("an toàn: có mạng lại: khóa tiếp", true, OtherApps.safety(true, true, true, 0));
            eq("an toàn: bình thường không làm gì", null, OtherApps.safety(true, false, true, 0));
            eq("app cài thêm", "[com.r1box=false]", "[" + st.list().getJSONObject(0).getString("pkg") + "=" + st.list().getJSONObject(0).getBoolean("off") + "]");
            st.set("com.r1box", true);
            eq("tắt app cài thêm", true, st.list().getJSONObject(0).getBoolean("off"));
            for (String bad : new String[]{"com.phicomm.speaker.launcher", "com.phicomm.speaker.device", "vn.r1.troly", "x; reboot"}) {
                boolean t = false;
                try { st.set(bad, true); } catch (Exception e) { t = true; }
                eq("không cho tắt " + bad, true, t);
            }
        } catch (Exception e) { eq("app cài thêm", null, e); }
        { // âm báo thức tự tạo: đủ dài, không câm
            for (short[] p : new short[][]{Speaker.digitalPcm(22050), Speaker.bellPcm(22050), Speaker.softPcm(22050)}) {
                int mx = 0; for (short v : p) mx = Math.max(mx, Math.abs(v));
                eq("âm báo dài ≥ 2 giây", true, p.length >= 2 * 22050);
                eq("âm báo có tiếng", true, mx > 3000);
            }
        }
        eq("tên màu", "tím", LedFx.colorName(253));
        eq("ban đêm 22h-6h: 23h", true, LedFx.night(23, 22, 6));
        eq("ban đêm 22h-6h: 5h", true, LedFx.night(5, 22, 6));
        eq("ban đêm 22h-6h: 12h", false, LedFx.night(12, 22, 6));
        eq("ban đêm 13h-15h: 14h", true, LedFx.night(14, 13, 15));
        // ---- Cắt âm báo tải lên (video TikTok: im lặng ở đầu, dài hơn 4 giây)
        short[] au = new short[16000 * 10];
        for (int i = 16000 * 2; i < au.length; i++) au[i] = (short) (Math.sin(i * 0.3) * 8000);
        short[] cl = Speaker.wakeClip(au, 16000);
        eq("bỏ im lặng đầu, giữ 4 giây", 64000, cl.length);
        eq("bắt đầu ngay trước tiếng đầu tiên", true, Math.abs(cl[400]) > 0 && Math.abs(cl[200]) == 0);
        eq("cuối làm nhỏ dần về 0", 0, (int) cl[cl.length - 1]);
        eq("toàn im lặng: từ chối", null, Speaker.wakeClip(new short[16000], 16000));
        // ---- Tên đài nói tự nhiên (bản 1.9.3)
        eq("vov một", "VOV1", Commands.radioName("VOV một"));
        eq("vê ô vê ba", "VOV3", Commands.radioName("vê ô vê ba"));
        eq("vov 5", "VOV5", Commands.radioName("vov 5"));
        eq("giao thông", "VOV Giao thong Ha Noi", Commands.radioName("giao thông"));
        eq("giao thông sài gòn", "VOV Giao thong HCM", Commands.radioName("VOV giao thông Sài Gòn"));
        eq("đài âm nhạc", "VOV3", Commands.radioName("âm nhạc"));
        eq("vê ô hát", "VOH", Commands.radioName("vê ô hát"));
        eq("tiếng nói việt nam", "VOV1", Commands.radioName("Tiếng nói Việt Nam"));
        eq("không phải đài", null, Commands.radioName("lạc trôi"));
        eq("mở VOV giao thông (không chữ đài)", "RADIO:vov giao thông", cmd("Mở VOV giao thông"));
        eq("nghe vê ô vê một", "RADIO:vê ô vê một", cmd("Nghe vê ô vê một"));
        eq("bật VOH đi", "RADIO:voh", cmd("bật VOH đi"));
        eq("mở đài vov một", "RADIO:vov một", cmd("Mở đài VOV một"));
        eq("radio: VOV một -> link VOV1", true, Music.vovUrl(Commands.radioName("VOV một")).contains("vov1"));
        eq("radio: giao thông -> link GT Hà Nội", true, Music.vovUrl(Commands.radioName("đài giao thông")).contains("gthn"));
        eq("mở bài có chữ VOV trong tên vẫn là bài", "PLAY:em yêu vov", cmd("Mở bài em yêu vov"));
        // ---- Ngẫu nhiên / lặp lại
        eq("phát ngẫu nhiên", "MODE:shuffle-on", cmd("Phát ngẫu nhiên"));
        eq("tắt ngẫu nhiên", "MODE:shuffle-off", cmd("Tắt phát ngẫu nhiên"));
        eq("lặp lại bài này", "MODE:repeat-one", cmd("Lặp lại bài này"));
        eq("lặp lại cả danh sách", "MODE:repeat-all", cmd("lặp lại cả danh sách"));
        eq("tắt lặp lại", "MODE:repeat-off", cmd("Tắt lặp lại"));
        eq("câu hỏi về ngẫu nhiên: không phải lệnh", null, cmd("Số ngẫu nhiên là gì"));
        java.util.Random rr = new java.util.Random(1);
        eq("bài kế tiếp", 3, Player.nextIndex(2, 5, false, 0, rr));
        eq("hết danh sách, không lặp", -1, Player.nextIndex(4, 5, false, 0, rr));
        eq("hết danh sách, lặp cả danh sách", 0, Player.nextIndex(4, 5, false, 1, rr));
        boolean diff = true;
        for (int k = 0; k < 200; k++) { int x = Player.nextIndex(2, 5, true, 0, rr); if (x == 2 || x < 0 || x > 4) diff = false; }
        eq("ngẫu nhiên: luôn bài khác, trong danh sách", true, diff);
        eq("ngẫu nhiên danh sách 1 bài, không lặp: hết", -1, Player.nextIndex(0, 1, true, 0, rr));
        // ---- Lệnh đèn
        eq("tắt đèn", "LIGHT:off", cmd("Tắt đèn"));
        eq("bật đèn", "LIGHT:on", cmd("Bật đèn đi"));
        eq("đèn màu đỏ", "LIGHT:solid", cmd("Đèn màu đỏ"));
        eq("đèn đỏ: mã 500", 500, Commands.parse("Đèn màu đỏ").value);
        eq("đổi đèn sang xanh lá", 501, Commands.parse("Đổi đèn sang màu xanh lá").value);
        eq("đèn xanh dương", 502, Commands.parse("bật đèn xanh dương").value);
        eq("đèn tím", 253, Commands.parse("chuyển đèn sang màu tím").value);
        eq("đèn cầu vồng", "LIGHT:fx:rainbow", cmd("Bật đèn cầu vồng"));
        eq("đèn cực quang", "LIGHT:fx:aurora", cmd("đổi đèn sang cực quang"));
        eq("đèn ngọn lửa", "LIGHT:fx:fire", cmd("bật đèn ngọn lửa"));
        eq("đổi hiệu ứng đèn", "LIGHT:next", cmd("đổi hiệu ứng đèn đi"));
        eq("độ sáng đèn", "LIGHT:bright 40", cmd("độ sáng đèn 40 phần trăm") + " " + Commands.parse("độ sáng đèn 40 phần trăm").value);
        eq("đèn sáng hơn", 1000, Commands.parse("cho đèn sáng hơn một chút").value);
        eq("đèn tối hơn", -1000, Commands.parse("đèn tối hơn đi").value);
        eq("sáng mai: không phải lệnh đèn", null, cmd("sáng mai mấy giờ mặt trời mọc"));
        eq("đèn nhấp nháy", "LIGHT:fx:strobe", cmd("cho đèn nhấp nháy"));
        eq("đèn theo nhạc", "LIGHT:fx:mspec", cmd("Đèn nháy theo nhạc"));
        eq("đèn đỏ là gì: câu hỏi", null, cmd("Đèn đỏ có nghĩa là gì"));
        eq("tắt nhạc vẫn là dừng", "STOP", cmd("Tắt nhạc"));
        eq("radio: tiền tố", "VOV giao thông", Music.radioQuery("radio: VOV giao thông"));
        eq("Đài tiền tố", "VOH", Music.radioQuery("Đài VOH"));
        eq("không phải radio", null, Music.radioQuery("Lạc trôi"));
        eq("radio không tên", null, Music.radioQuery("radio"));

        // ---- Danh sách đài (.pls / .m3u)
        eq("là file danh sách m3u", true, Music.isPlaylistFile("https://str.vov.gov.vn/vovlive/vov1.sdp_aac/playlist.m3u"));
        eq("m3u8 không phải file danh sách", false, Music.isPlaylistFile("https://audio-lss.vov.vn/live/vov1.m3u8"));
        eq("pls", true, Music.isPlaylistFile("http://radio.example/listen.pls?sid=1"));
        eq("pls -> link", "http://s1.example:8000/live", Music.playlistTarget("http://x/a.pls",
            "[playlist]\nNumberOfEntries=1\nFile1=http://s1.example:8000/live\nTitle1=X\n"));
        eq("m3u đơn giản -> link", "http://s2.example/stream.mp3", Music.playlistTarget("http://x/a.m3u",
            "#EXTM3U\n#EXTINF:-1,Radio\nhttp://s2.example/stream.mp3\n"));
        eq("m3u chứa HLS -> m3u8", "https://str.vov.gov.vn/vovlive/vov1.sdp_aac/playlist.m3u8",
            Music.playlistTarget("https://str.vov.gov.vn/vovlive/vov1.sdp_aac/playlist.m3u",
            "#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-STREAM-INF:BANDWIDTH=256000\nchunklist_w1.m3u8\n"));
        eq("danh sách rỗng", null, Music.playlistTarget("http://x/a.m3u", "#EXTM3U\n"));

        // ---- Từ đánh thức (đọc kết quả của Vosk)
        java.util.List<String[]> ph = WakeVosk.parsePhrases(java.util.Arrays.asList("Loa ơi", " ơi loa ", ""));
        eq("số cụm từ", 2, ph.size());
        String r1 = "{\"result\":[{\"conf\":0.92,\"end\":1.1,\"start\":0.6,\"word\":\"loa\"},{\"conf\":0.81,\"end\":1.4,\"start\":1.1,\"word\":\"ơi\"}],\"text\":\"loa ơi\"}";
        eq("nghe thấy loa ơi", "loa ơi", WakeVosk.match(r1, ph, 0.55f));
        eq("độ chắc chắn thấp hơn ngưỡng", null, WakeVosk.match(r1, ph, 0.9f));
        String r2 = "{\"result\":[{\"conf\":0.70,\"word\":\"[unk]\"},{\"conf\":0.99,\"word\":\"ơi\"},{\"conf\":0.97,\"word\":\"loa\"}],\"text\":\"[unk] ơi loa\"}";
        String mid = "{\"result\":[{\"conf\":1.0,\"end\":0.3,\"start\":0.1,\"word\":\"tôi\"},{\"conf\":1.0,\"end\":0.5,\"start\":0.3,\"word\":\"nói\"},{\"conf\":0.8,\"end\":0.8,\"start\":0.5,\"word\":\"loa\"},{\"conf\":0.8,\"end\":1.1,\"start\":0.8,\"word\":\"ơi\"}],\"text\":\"x\"}";
        eq("giữa câu dài thì thôi", null, WakeVosk.match(mid, ph, 0.6f, true));
        eq("giữa câu nhưng rất chắc", "loa ơi", WakeVosk.match(mid.replace("0.8,\"end", "0.97,\"end"), ph, 0.6f, true));
        eq("một từ lạ đứng trước vẫn nhận", "loa ơi", WakeVosk.match(mid.replace("{\"conf\":1.0,\"end\":0.3,\"start\":0.1,\"word\":\"tôi\"},", ""), ph, 0.6f, true));
        { // lọc tiếng nền: ồn đều giảm mạnh, tiếng nói giữ lại
            java.util.Random nr = new java.util.Random(5);
            short[] nz = new short[16000 * 4], vo = voiceLike(3, new int[]{600, 1800, 900}, 12000), mx = new short[nz.length];
            for (int k = 0; k < nz.length; k++) nz[k] = (short) (nr.nextGaussian() * 1200);
            for (int k = 0; k < mx.length; k++) mx[k] = (short) (nz[k] + (k >= 40000 && k < 52000 ? vo[k - 40000] : 0));
            Denoise dn = new Denoise();
            short[] c = new short[1600], res = new short[mx.length];
            for (int o = 0; o < mx.length; o += 1600) { System.arraycopy(mx, o, c, 0, 1600); dn.process(c, 1600); System.arraycopy(c, 0, res, o, 1600); }
            double qn = Agc.rms(java.util.Arrays.copyOfRange(res, 32000, 39000), 7000), qv = Agc.rms(java.util.Arrays.copyOfRange(res, 41000, 51000), 10000), v0 = Agc.rms(vo, 12000);
            eq("lọc ồn: có tác dụng ngay từ đầu", true, Agc.rms(java.util.Arrays.copyOfRange(res, 6000, 14000), 8000) < 1200 * .45);
            eq("lọc ồn: nền giảm trên 9 dB, giọng còn", true, qn < 1200 * .35 && qv > v0 * .7 && qv < v0 * 1.4);
        }
        try { // mẫu giọng: cùng một kiểu tiếng thì giống, tiếng khác thì không; lưu rồi đọc lại
            java.util.List<float[][]> vs = new java.util.ArrayList<>();
            for (int k = 0; k < 5; k++) vs.add(VoicePrint.features(voiceLike(k, new int[]{600, 1800, 900}, 5200 + k * 300)));
            vs.add(VoicePrint.features(voiceLike(9, new int[]{2600, 400, 3000}, 5600)));
            VoicePrint vp = VoicePrint.clean(vs);
            eq("mẫu giọng: bỏ mẫu lạc", 5, vp.count());
            eq("mẫu giọng: cùng tiếng thì nhận", true, vp.like(voiceLike(7, new int[]{600, 1800, 900}, 5900), .4f));
            eq("mẫu giọng: tiếng khác thì không", false, vp.like(voiceLike(8, new int[]{3000, 500, 2400}, 5900), .4f));
            eq("mẫu giọng: dài gấp ba thì không", false, vp.like(voiceLike(7, new int[]{600, 1800, 900}, 17000), .4f));
            java.io.File vf = java.io.File.createTempFile("voice", ""); vp.save(vf);
            eq("mẫu giọng: đọc lại", true, VoicePrint.load(vf).count() == 5 && Math.abs(VoicePrint.load(vf).spread() - vp.spread()) < .01);
            eq("mẫu giọng: chưa dạy thì không nhận", false, new VoicePrint().like(voiceLike(7, new int[]{600, 1800, 900}, 5900), .4f));
            eq("mẫu giọng: quá ngắn", null, VoicePrint.features(new short[1000]));
            eq("mẫu giọng: nói lung tung thì từ chối", null, VoicePrint.clean(vs.subList(4, 6)));
        } catch (Exception e) { eq("mẫu giọng", null, e); }
        eq("ơi loa sau từ lạ", "ơi loa", WakeVosk.match(r2, ph, 0.55f));
        eq("chỉ có từ lạ", null, WakeVosk.match("{\"text\":\"[unk]\"}", ph, 0.1f));
        eq("chỉ một nửa cụm", null, WakeVosk.match("{\"result\":[{\"conf\":1.0,\"word\":\"loa\"}],\"text\":\"loa\"}", ph, 0.1f));
        String nfd = java.text.Normalizer.normalize(r1, java.text.Normalizer.Form.NFD);
        eq("chữ tách dấu (NFD)", "loa ơi", WakeVosk.match(nfd, WakeVosk.parsePhrases(java.util.Arrays.asList("loa ơi")), 0.5f));
        eq("kết quả rỗng", null, WakeVosk.match(null, ph, 0.5f));

        // ---- Đài VOV có sẵn
        eq("vov1", "https://str.vov.gov.vn/vovlive/vov1vov5Vietnamese.sdp_aac/playlist.m3u8", Music.vovUrl("VOV1"));
        eq("vov3", "https://audio-lss.vov.vn/live/vov3.m3u8", Music.vovUrl("vov 3"));
        eq("vov gt hn", "https://play.vovgiaothong.vn/live/gthn/playlist.m3u8", Music.vovUrl("VOV Giao thông Hà Nội"));
        eq("vov gt hcm", "https://play.vovgiaothong.vn/live/gthcm/playlist.m3u8", Music.vovUrl("VOV Giao thong HCM"));
        eq("vov gt (mặc định Hà Nội)", "https://play.vovgiaothong.vn/live/gthn/playlist.m3u8", Music.vovUrl("vov giao thông"));
        eq("VOH không có sẵn", null, Music.vovUrl("VOH"));

        // ---- NhacCuaTui
        eq("là link NCT", true, NctSource.isNct("https://www.nhaccuatui.com/bai-hat/lac-troi-son-tung-m-tp.Wgx8nYX5yW0q.html"));
        eq("mã bài NCT", "Wgx8nYX5yW0q", NctSource.keyOf("https://www.nhaccuatui.com/bai-hat/lac-troi-son-tung-m-tp.Wgx8nYX5yW0q.html"));
        eq("danh sách NCT", true, NctSource.isList("https://www.nhaccuatui.com/playlist/nhac-tre.aBcDeF1234.html"));
        eq("bài NCT không phải danh sách", false, NctSource.isList("https://www.nhaccuatui.com/bai-hat/x.Abcdef123.html"));
        eq("NCT không phải nhạc trực tiếp", false, Music.isDirectAudio("https://www.nhaccuatui.com/bai-hat/x.Abcdef123.html"));

        // ---- Bộ chuyển tiếp: yêu cầu tua
        eq("range 0-", "0,-1", join(Relay.parseRange("bytes=0-")));
        eq("range a-b", "1000,1999", join(Relay.parseRange("bytes=1000-1999")));
        eq("range hỏng", null, Relay.parseRange("bytes=-500"));
        eq("tổng dung lượng", 4500000L, Relay.totalOf("bytes 0-1048575/4500000"));
        eq("không có Content-Range", -1L, Relay.totalOf(null));
        eq("403 là bị từ chối", true, Relay.isRefusal(403) && Relay.isRefusal(410) && !Relay.isRefusal(206) && !Relay.isRefusal(502));
        eq("gợi ý lỗi không lộ địa chỉ", " [siu=1 itag=140 c=VISIONOS]", Relay.hint("https://x.googlevideo.com/videoplayback?expire=1&ip=1.2.3.4&siu=1&itag=140&c=VISIONOS&sig=abc"));
        eq("link nội bộ đã bỏ", true, Relay.gone("http://127.0.0.1:8080/relay/0123456789abcdef.m4a"));
        eq("link ngoài không bị coi là đã bỏ", false, Relay.gone("https://stream.nct.vn/relay/a.mp3"));
        // ---- dùng liên tục 15 ngày
        java.util.TimeZone tzv = java.util.TimeZone.getTimeZone("Asia/Ho_Chi_Minh");
        int[] sk = {0, 0};
        for (int i = 0; i < 14; i++) sk = Streak.step(sk[0], sk[1], Days.plus(20261220, i, tzv), tzv);
        eq("14 ngày liền, qua năm mới", "20270102,14", sk[0] + "," + sk[1]);
        eq("cùng ngày không cộng thêm", 14, Streak.step(sk[0], sk[1], 20270102, tzv)[1]);
        eq("ngày thứ 15", 15, Streak.step(sk[0], sk[1], 20270103, tzv)[1]);
        eq("bỏ một ngày thì đếm lại", 1, Streak.step(sk[0], sk[1], 20270104, tzv)[1]);
        eq("vừa cắm điện còn 20/01/2015: bỏ qua", "20270102,14", Streak.step(sk[0], sk[1], 20150120, tzv)[0] + "," + Streak.step(sk[0], sk[1], 20150120, tzv)[1]);
        eq("đồng hồ lùi lại: giữ số ngày", "20270101,14", Streak.step(sk[0], sk[1], 20270101, tzv)[0] + "," + Streak.step(sk[0], sk[1], 20270101, tzv)[1]);
        // ---- YouTube từ chối: tìm đúng bài trên NhacCuaTui
        String pbn = "PBN 101 | Quang Lê - Bài Ca Tết Cho Em (Quốc Dũng)";
        eq("chữ tìm bài thay", "Quang Lê Bài Ca Tết Cho Em", Music.songQuery(pbn));
        eq("bỏ official mv", "LẠC TRÔI SƠN TÙNG M TP", Music.songQuery("LẠC TRÔI | OFFICIAL MUSIC VIDEO | SƠN TÙNG M-TP"));
        eq("đúng bài đúng ca sĩ", true, Music.sameSong(pbn, "Thuy Nga", "Bài Ca Tết Cho Em", "Quang Lê"));
        eq("ca sĩ thứ hai", true, Music.sameSong("Tết Là Tết - Quang Lê", "", "Tết Là Tết (Remix)", "Mai Thiên Vân, Quang Lê"));
        eq("khác ca sĩ thì thôi", false, Music.sameSong(pbn, "Thuy Nga", "Bài Ca Tết Cho Em", "Tân Nhàn"));
        eq("khác bài thì thôi", false, Music.sameSong(pbn, "Thuy Nga", "Tết Xa", "Quang Lê"));
        eq("ca sĩ ở tên kênh", true, Music.sameSong("Nếu Những Tiếc Nuối (Official MV)", "Vũ.", "Nếu Những Tiếc Nuối", "Vũ."));

        // ---- mDNS: tên .local
        Mdns md = new Mdns("XLUC R1!!");
        eq("tên mạng làm sạch", "xluc-r1.local", md.host());
        byte[] ip = {(byte) 192, (byte) 168, 1, 3};
        byte[] ans = md.respond(Mdns.query("xluc-r1.local", 1), ip, 8080, false);
        eq("trả lời câu hỏi A", true, ans != null && indexOf(ans, ip) > 0);
        eq("gói trả lời có cờ trả lời", true, ans != null && (ans[2] & 0x80) != 0);
        eq("tên khác: không trả lời", null, md.respond(Mdns.query("may-khac.local", 1), ip, 8080, false));
        byte[] svc = md.respond(Mdns.query("_http._tcp.local", 12), ip, 8080, false);
        eq("quảng bá dịch vụ http (có cổng 8080)", true, svc != null && indexOf(svc, new byte[]{0x1f, (byte) 0x90}) > 0);
        byte[] legacy = md.respond(Mdns.query("xluc-r1.local", 1), ip, 8080, true);
        eq("hỏi kiểu cũ: giữ mã câu hỏi", true, legacy != null && legacy[0] == 0x12 && legacy[1] == 0x34);
        eq("gói hỏng không làm treo", null, md.respond(new byte[]{1, 2, 3}, ip, 8080, false));

        // ---- WAV 48 kHz -> 16 kHz (từ đánh thức qua Xiaozhi)
        byte[] w48 = Mic.wav(new byte[48000 * 2], 48000);
        eq("WAV 48k thành 16k", 16000, TroLyService.wavTo16k(w48).length);

        // ---- M4A chia đoạn kiểu YouTube -> AAC ADTS (Android 5.1 không phát được M4A chia đoạn)
        try {
            byte[] frag = java.nio.file.Files.readAllBytes(java.nio.file.Paths.get("test/fixtures/frag-5s.m4a"));
            byte[] plain = java.nio.file.Files.readAllBytes(java.nio.file.Paths.get("test/fixtures/plain-5s.m4a"));
            eq("nhận ra M4A chia đoạn", true, Adts.isFragmented(frag, Math.min(frag.length, 65536)));
            eq("M4A thường không bị nhận nhầm", false, Adts.isFragmented(plain, Math.min(plain.length, 65536)));
            java.io.ByteArrayOutputStream ao = new java.io.ByteArrayOutputStream();
            long nf = Adts.transmux(new java.io.ByteArrayInputStream(frag), ao);
            eq("đủ 217 khung AAC (ffprobe đếm được 217)", 217L, nf);
            byte[] ad = ao.toByteArray();
            int p = 0, frames = 0; boolean sync = true;
            while (p + 7 <= ad.length) {                       // đi theo độ dài trong từng header ADTS
                if ((ad[p] & 0xFF) != 0xFF || (ad[p + 1] & 0xF6) != 0xF0) { sync = false; break; }
                int len = ((ad[p + 3] & 3) << 11) | ((ad[p + 4] & 0xFF) << 3) | ((ad[p + 5] & 0xFF) >> 5);
                p += len; frames++;
            }
            eq("header ADTS đúng ở mọi khung", true, sync && p == ad.length && frames == 217);
            eq("ADTS: AAC-LC, 44,1 kHz, stereo", "1,4,2", ((ad[2] & 0xFF) >> 6) + "," + (((ad[2] & 0xFF) >> 2) & 0xF) + "," + (((ad[2] & 1) << 2) | ((ad[3] & 0xFF) >> 6)));
            boolean bad = false;
            try { Adts.transmux(new java.io.ByteArrayInputStream("khong phai mp4 chut nao".getBytes("UTF-8")), new java.io.ByteArrayOutputStream()); }
            catch (java.io.IOException e) { bad = true; }
            eq("dữ liệu rác: báo lỗi, không treo", true, bad);
        } catch (Exception e) { eq("đọc file mẫu M4A", "ok", String.valueOf(e)); }

        // ---- Hàm thay thế cho Android 5.1 (thư viện được sửa để gọi các hàm này)
        java.nio.charset.Charset u8 = java.nio.charset.Charset.forName("UTF-8");
        eq("urlEncode tiếng Việt", "l%E1%BA%A1c+tr%C3%B4i", vn.r1.troly.compat.Jdk.urlEncode("lạc trôi", u8));
        eq("urlDecode tiếng Việt", "lạc trôi", vn.r1.troly.compat.Jdk.urlDecode("l%E1%BA%A1c+tr%C3%B4i", u8));
        eq("codePoints (cả ký tự ngoài BMP)", "97,128512,98", join(vn.r1.troly.compat.Jdk.codePointArray("a\uD83D\uDE00b")));

        // ---- Lỗi kiểu Error trong thư viện YouTube không được làm chết app
        try {
            YouTubeSource.guard(new java.util.concurrent.Callable<Object>() {
                @Override public Object call() { throw new NoSuchMethodError("giả lập"); }
            });
            eq("Error -> Exception", "đã ném Exception", "không ném gì");
        } catch (Exception e) {
            eq("NoSuchMethodError thành Exception thường", true, e.getMessage().contains("NoSuchMethodError"));
        }
        eq("chạy bình thường qua guard", "ok", callGuard());

        // ---- Tự cập nhật (OTA)
        String sha = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
        try {
            Updater.Info ui = Updater.parse("{\"versionCode\":14,\"versionName\":\"1.9.1\",\"apk\":\"XLUC-R1.apk\",\"sha256\":\"" + sha.toUpperCase() + "\",\"size\":123,\"notes\":\"Sửa lỗi\"}",
                    "https://github.com/a/b/releases/download/v1.9.1/update.json");
            eq("link APK tương đối -> cùng thư mục", "https://github.com/a/b/releases/download/v1.9.1/XLUC-R1.apk", ui.apk);
            eq("SHA-256 viết thường", sha, ui.sha256);
            eq("versionCode", 14, ui.versionCode);
        } catch (Exception e) { eq("đọc update.json", "ok", String.valueOf(e)); }
        eq("update.json thiếu SHA-256: từ chối", true, parseFails("{\"versionCode\":14,\"versionName\":\"1.9.1\",\"apk\":\"a.apk\"}"));
        eq("update.json link http lạ: từ chối", true, parseFails("{\"versionCode\":14,\"versionName\":\"x\",\"apk\":\"http://evil.example/a.apk\",\"sha256\":\"" + sha + "\"}"));
        eq("https: cho phép", true, Updater.allowedUrl("https://github.com/x/y/releases/latest/download/update.json"));
        eq("http trong mạng nhà: cho phép", true, Updater.allowedUrl("http://192.168.1.10:8000/update.json"));
        eq("http ngoài Internet: chặn", false, Updater.allowedUrl("http://example.com/update.json"));
        eq("file://: chặn", false, Updater.allowedUrl("file:///sdcard/a.apk"));

        // ---- Kết quả cài: chỉ "Success" mới là xong (bản 2.0 coi kết quả rỗng / dở dang là xong)
        eq("Success: xong", true, verdictOf("pkg: /x.apk\nSuccess") != null);
        eq("chưa có kết quả: chưa xong", null, verdictOf(""));
        eq("chỉ mới in pkg: chưa xong", null, verdictOf("pkg: /data/data/vn.r1.troly/cache/xluc-ota.apk"));
        eq("Failure: báo lỗi", "lỗi", verdictOf("Failure [INSTALL_FAILED_INSUFFICIENT_STORAGE]"));
        eq("lệnh cài chạy tách (bỏ qua HUP, chạy nền)", true, Updater.detachedInstall("/a.apk").startsWith("trap '' HUP;") && Updater.detachedInstall("/a.apk").trim().endsWith("&"));
        // ---- Gói tin ADB (tự cài bản mới qua ADB của chính loa)
        byte[] cn = AdbLocal.encode(AdbLocal.CNXN, AdbLocal.VERSION, AdbLocal.MAXDATA, "host::\0".getBytes());
        eq("ADB: lệnh CNXN", "CNXN", new String(cn, 0, 4));
        eq("ADB: độ dài dữ liệu", 7, AdbLocal.rle(cn, 12));
        eq("ADB: tổng kiểm tra", 'h' + 'o' + 's' + 't' + ':' + ':', AdbLocal.rle(cn, 16));
        eq("ADB: magic = lệnh XOR 0xffffffff", ~AdbLocal.CNXN, AdbLocal.rle(cn, 20));

        // ---- Hẹn giờ đếm ngược / tắt nhạc
        eq("hẹn giờ 10 phút", "add countdown 600s", tm("Hẹn giờ 10 phút"));
        eq("hẹn giờ mười lăm phút", "add countdown 900s", tm("hẹn giờ mười lăm phút"));
        eq("đếm ngược 1 tiếng 30 phút", "add countdown 5400s", tm("đếm ngược 1 tiếng 30 phút"));
        eq("hẹn giờ 1 tiếng rưỡi", "add countdown 5400s", tm("hẹn giờ một tiếng rưỡi"));
        eq("hẹn giờ nửa tiếng", "add countdown 1800s", tm("loa ơi hẹn giờ nửa tiếng nhé"));
        eq("hẹn giờ 30 giây", "add countdown 30s", tm("hẹn giờ 30 giây"));
        eq("hẹn giờ 5 phút để luộc trứng", "add countdown 300s [luộc trứng]", tm("hẹn giờ 5 phút để luộc trứng"));
        eq("hẹn giờ 10p", "add countdown 600s", tm("hẹn giờ 10p"));
        eq("hẹn giờ hai mươi lăm phút", "add countdown 1500s", tm("hẹn giờ hai mươi lăm phút"));
        eq("tắt nhạc sau 30 phút", "add sleep 1800s", tm("Tắt nhạc sau 30 phút"));
        eq("hẹn giờ tắt nhạc 1 tiếng", "add sleep 3600s", tm("hẹn giờ tắt nhạc 1 tiếng"));
        eq("45 phút nữa tắt nhạc", "add sleep 2700s", tm("45 phút nữa tắt nhạc"));
        eq("hẹn giờ đi ngủ 20 phút", "add sleep 1200s", tm("hẹn giờ đi ngủ 20 phút"));
        eq("hẹn giờ 6 giờ sáng = báo thức", "add alarm 22/12 06:00", tmAt("hẹn giờ 6 giờ sáng"));
        // ---- Báo thức
        eq("báo thức 6 giờ 30 sáng", "add alarm 22/12 06:30", tmAt("Báo thức 6 giờ 30 sáng"));
        eq("báo thức 6:30", "add alarm 22/12 06:30", tmAt("đặt báo thức lúc 6:30"));
        eq("báo thức 6h15", "add alarm 22/12 06:15", tmAt("báo thức 6h15"));
        eq("báo thức 6 giờ = 6 giờ sáng", "add alarm 22/12 06:00", tmAt("báo thức 6 giờ"));
        eq("báo thức 11 giờ (không nói sáng/tối): lúc gần nhất", "add alarm 21/12 23:00", tmAt("báo thức 11 giờ"));
        eq("nhắc lúc 8 giờ (không nói sáng/tối): lúc gần nhất", "add remind 21/12 20:00 [gọi điện]", tmAt("nhắc tôi gọi điện lúc 8 giờ"));
        eq("báo thức 5 giờ chiều", "add alarm 21/12 17:00", tmAt("báo thức năm giờ chiều"));
        eq("báo thức 2 giờ chiều (đã qua -> mai)", "add alarm 22/12 14:00", tmAt("báo thức 2 giờ chiều"));
        eq("báo thức 7 giờ kém 15", "add alarm 22/12 06:45", tmAt("báo thức 7 giờ kém 15 sáng"));
        eq("báo thức 6 giờ rưỡi sáng mai", "add alarm 22/12 06:30", tmAt("báo thức 6 giờ rưỡi sáng mai"));
        eq("báo thức hằng ngày", "add alarm 22/12 06:00 hằng ngày", tmAt("đặt báo thức 6 giờ sáng hằng ngày"));
        eq("báo thức mở VOV", "add alarm 22/12 06:00 ->vov giao thông", tmAt("báo thức 6 giờ sáng mở VOV giao thông"));
        eq("đánh thức tôi lúc 5 giờ 45", "add alarm 22/12 05:45", tmAt("đánh thức tôi lúc 5 giờ 45 sáng"));
        eq("báo thức sau 20 phút", "add alarm 21/12 15:20", tmAt("báo thức sau 20 phút"));
        eq("báo thức 22 giờ", "add alarm 21/12 22:00", tmAt("báo thức 22 giờ"));
        eq("báo thức 12 giờ trưa", "add alarm 22/12 12:00", tmAt("báo thức 12 giờ trưa"));
        eq("báo thức 9 giờ tối", "add alarm 21/12 21:00", tmAt("báo thức chín giờ tối"));
        // ---- Nhắc việc
        eq("nhắc uống thuốc 8 giờ tối", "add remind 21/12 20:00 [uống thuốc]", tmAt("Nhắc tôi uống thuốc lúc 8 giờ tối"));
        eq("nhắc sau 15 phút tắt bếp", "add remind 21/12 15:15 [tắt bếp]", tmAt("nhắc tôi sau 15 phút tắt bếp nhé"));
        eq("nhắc tắt bếp 10 phút nữa", "add remind 21/12 15:10 [tắt bếp]", tmAt("nhắc mình tắt bếp 10 phút nữa"));
        eq("nhắc ba uống thuốc (ba không phải số)", "add remind 21/12 20:00 [ba uống thuốc]", tmAt("nhắc ba uống thuốc lúc 8 giờ tối"));
        eq("nhắc hằng ngày", "add remind 22/12 07:00 hằng ngày [tập thể dục]", tmAt("nhắc tôi tập thể dục lúc 7 giờ sáng hằng ngày"));
        eq("nhắc không có giờ: không nhận", null, tm("nhắc tôi uống thuốc"));
        // ---- Hủy / xem
        eq("hủy báo thức", "cancel alarm", tm("Hủy báo thức"));
        eq("tắt báo thức = tắt tạm", "cancel alarm [off]", tm("tắt báo thức đi"));
        eq("hủy báo thức = xóa", "cancel alarm", tm("hủy báo thức đi"));
        eq("hủy hẹn giờ", "cancel timer", tm("hủy hẹn giờ"));
        eq("hủy hẹn giờ tắt nhạc", "cancel sleep", tm("hủy hẹn giờ tắt nhạc"));
        eq("xóa lời nhắc", "cancel remind", tm("xóa hết lời nhắc"));
        eq("còn bao lâu", "list", tm("còn bao lâu nữa"));
        eq("có báo thức nào không", "list", tm("có báo thức nào không"));
        // ---- Không phải hẹn giờ
        eq("mấy giờ rồi: không", null, tm("mấy giờ rồi"));
        eq("hẹn giờ là gì: không", null, tm("hẹn giờ là gì"));
        eq("báo thức không giờ: không", null, tm("báo thức"));
        eq("dừng: không", null, tm("dừng lại"));
        eq("mở bài 5 phút: không", null, tm("mở bài hát năm phút"));
        eq("lệnh: hẹn giờ là TIMER", "TIMER", cmd("hẹn giờ 10 phút"));
        eq("lệnh: tắt nhạc sau 30 phút là TIMER", "TIMER", cmd("tắt nhạc sau 30 phút"));
        eq("lệnh: tắt nhạc vẫn là STOP", "STOP", cmd("tắt nhạc"));
        eq("lệnh: tắt báo thức là TIMER", "TIMER", cmd("tắt báo thức"));
        eq("đọc thời lượng", "1 tiếng 30 phút", Timers.speakDur(5400000));
        eq("đọc thời lượng giây", "45 giây", Timers.speakDur(45000));
        eq("đọc giờ", "6 giờ 30 sáng mai", Timers.speakTime(vnTime(22, 6, 30), NOW, VN));
        eq("đọc giờ tối", "8 giờ tối", Timers.speakTime(vnTime(21, 20, 0), NOW, VN));
        {
            Timers t = new Timers(null);
            t.add(Timers.parse("hẹn giờ 10 phút", NOW, VN));
            t.add(Timers.parse("báo thức 6 giờ sáng hằng ngày", NOW, VN));
            t.add(Timers.parse("tắt nhạc sau 30 phút", NOW, VN));
            t.add(Timers.parse("tắt nhạc sau 20 phút", NOW, VN));
            eq("chỉ giữ một hẹn giờ tắt nhạc", 3, t.all().size());
            eq("tới giờ: hẹn giờ 10 phút", 1, t.due(NOW + 600000, VN).size());
            eq("không kêu lại", 0, t.due(NOW + 601000, VN).size());
            List<Timers.Entry> d = t.due(vnTime(22, 6, 0), VN);
            eq("báo thức tới giờ (tắt nhạc lỡ quá 15 phút thì bỏ)", 1, d.size());
            eq("báo thức hằng ngày dời sang hôm sau", vnTime(23, 6, 0), t.all().get(0).at);
            eq("đọc lời báo thức", "Chào buổi sáng! Báo thức: bây giờ là 6 giờ sáng.", Timers.ring(d.get(0), vnTime(22, 6, 0), VN));
            eq("hủy hẹn giờ (gồm tắt nhạc): không còn", 0, t.cancel(Timers.TIMER));
            eq("hủy báo thức", 1, t.cancel(Timers.ALARM));
            eq("đã hết", "Hiện không có hẹn giờ hay báo thức nào.", t.describe(NOW, VN));
        }
        // ---- Bài yêu thích
        eq("thích bài này", "FAV=0", cmd("Thích bài này"));
        eq("tôi thích bài này quá", "FAV=0", cmd("tôi thích bài này quá"));
        eq("lưu bài này vào yêu thích", "FAV=0", cmd("lưu bài này vào danh sách yêu thích"));
        eq("thêm vào yêu thích", "FAV=0", cmd("thêm vào yêu thích"));
        eq("bỏ thích bài này", "FAV=1", cmd("bỏ thích bài này"));
        eq("xóa bài này khỏi yêu thích", "FAV=1", cmd("xóa bài này khỏi danh sách yêu thích"));
        eq("mở nhạc yêu thích", "FAV=2", cmd("Mở nhạc yêu thích"));
        eq("phát danh sách yêu thích", "FAV=2", cmd("phát danh sách yêu thích"));
        eq("cho tôi nghe bài hát yêu thích", "FAV=2", cmd("cho tôi nghe những bài hát yêu thích của tôi"));
        eq("nghe nhạc tôi thích", "FAV=2", cmd("nghe nhạc tôi thích"));
        eq("bạn thích bài gì: không phải lệnh", null, cmd("bạn thích bài hát nào nhất"));
        {
            Favorites f = new Favorites(null);
            Music.Item it = new Music.Item("Lạc trôi", "yt:Llw9Q6akRo4", "http://tam-thoi");
            eq("lưu bài", true, f.add(it));
            eq("lưu lại lần nữa: đã có", false, f.add(it));
            eq("có trong yêu thích", true, f.has(it));
            eq("danh sách không giữ link tạm", null, f.list().get(0).url);
            eq("bỏ thích", true, f.remove("yt:Llw9Q6akRo4"));
            eq("đã bỏ", 0, f.size());
        }
        // ---- Thời tiết
        eq("thời tiết hôm nay", "WEATHER=0::", cmd("Thời tiết hôm nay thế nào"));
        eq("ngày mai có mưa không", "WEATHER=1:rain:", cmd("ngày mai có mưa không"));
        eq("trời hôm nay có mưa không", "WEATHER=0:rain:", cmd("trời hôm nay có mưa không"));
        eq("thời tiết ở Đà Nẵng", "WEATHER=0::đà nẵng", cmd("thời tiết ở Đà Nẵng"));
        eq("thời tiết Huế ngày mai", "WEATHER=1::huế", cmd("thời tiết Huế ngày mai"));
        eq("bây giờ bao nhiêu độ", "WEATHER=0::", cmd("bây giờ bao nhiêu độ"));
        eq("thời tiết thành phố Hồ Chí Minh", "WEATHER=0::hồ chí minh", cmd("thời tiết thành phố Hồ Chí Minh hôm nay"));
        eq("nhiệt độ sôi của nước: không", null, cmd("nhiệt độ sôi của nước là bao nhiêu"));
        eq("thời tiết là gì: không", null, cmd("thời tiết là gì"));
        eq("mã thời tiết", "có mưa rào", Weather.describe(81));
        eq("Sài Gòn -> tên tìm được", "Ho Chi Minh City", Weather.stripPrefix("Sài Gòn"));
        try {
            org.json.JSONObject f = new org.json.JSONObject("{\"current\":{\"temperature_2m\":24.4,\"apparent_temperature\":27.1,\"relative_humidity_2m\":80,\"weather_code\":3},"
                    + "\"daily\":{\"weather_code\":[3,63],\"temperature_2m_max\":[27.2,25],\"temperature_2m_min\":[20.1,19],\"precipitation_probability_max\":[40,75]}}");
            eq("đọc thời tiết hôm nay", "Hà Nội bây giờ trời nhiều mây, 24 độ, cảm giác như 27 độ, độ ẩm 80 phần trăm. Hôm nay từ 20 đến 27 độ, khả năng mưa 40 phần trăm.",
                    Weather.speak(f, "Hà Nội", 0, false));
            eq("đọc thời tiết ngày mai", "Ngày mai ở Hà Nội có mưa vừa, từ 19 đến 25 độ, khả năng mưa 75 phần trăm. Nhớ mang theo áo mưa nhé.",
                    Weather.speak(f, "Hà Nội", 1, true));
        } catch (Exception e) { eq("đọc thời tiết", "ok", String.valueOf(e)); }
        // ---- Nhật ký lỗi lưu ra file
        {
            String en = L.entry("21/12 15:00:00", "2.1", "Thử", new RuntimeException("hỏng"));
            eq("mục lỗi có vị trí", true, en.startsWith("21/12 15:00:00 · 2.1  Thử — java.lang.RuntimeException: hỏng\n    at "));
            eq("đếm mục lỗi", 2, L.countEntries(en + L.entry("21/12 15:01:00", "", "B", null)));
            StringBuilder big = new StringBuilder();
            for (int i = 0; i < 400; i++) big.append(L.entry("21/12 15:00:00", "", "lỗi số " + i, null));
            String cut = L.trim(big.toString(), 4000);
            eq("cắt file lỗi: ngắn lại", true, cut.length() <= 2000);
            eq("cắt file lỗi: bắt đầu ở đầu mục", true, cut.startsWith("21/12"));
            eq("cắt file lỗi: giữ lỗi mới nhất", true, cut.contains("lỗi số 399"));
            try {
                java.io.File tf = java.io.File.createTempFile("xluc-err", ".txt");
                tf.delete();
                L.persist(tf);
                L.e("Lỗi thử", new IllegalStateException("x"));
                eq("lỗi được lưu ra file", true, L.errors().contains("Lỗi thử — java.lang.IllegalStateException: x"));
                eq("số lỗi", 1, L.errorCount());
                L.persist(tf);
                eq("khởi động lại vẫn còn", 1, L.errorCount());
                L.clearErrors();
                eq("xóa nhật ký lỗi", "", L.errors());
                L.persist(null);
            } catch (Exception e) { eq("file lỗi", "ok", String.valueOf(e)); }
        }

        // ---- 2.2: âm lịch, giờ, ngày, Tết
        eq("Tết 2026 = mùng 1/1", "1,1,2026,0", join(Lunar.fromSolar(17, 2, 2026)));
        eq("Tết 2025", "1,1,2025,0", join(Lunar.fromSolar(29, 1, 2025)));
        eq("Tết 2027", "1,1,2027,0", join(Lunar.fromSolar(6, 2, 2027)));
        eq("rằm trung thu 2025", "15,8,2025,0", join(Lunar.fromSolar(6, 10, 2025)));
        eq("tháng 6 nhuận 2025", "1,6,2025,1", join(Lunar.fromSolar(25, 7, 2025)));
        eq("can chi 2026", "Bính Ngọ", Lunar.canChi(2026));
        eq("can chi 2027", "Đinh Mùi", Lunar.canChi(2027));
        eq("đọc giờ", "Bây giờ là 3 giờ đúng chiều.", Lunar.time(NOW, VN));
        eq("đọc giờ có phút", "Bây giờ là 8 giờ 5 phút tối.", Lunar.time(vnTime(21, 20, 5), VN));
        eq("đọc ngày", true, Lunar.date(NOW, VN, 0).startsWith("Hôm nay là thứ Hai, ngày 21 tháng 12 năm 2026, tức ngày "));
        eq("còn bao nhiêu ngày đến Tết", "Còn 47 ngày nữa là Tết Đinh Mùi, ngày 6 tháng 2 năm 2027.", Lunar.tet(NOW, VN));
        eq("lệnh: mấy giờ rồi", "INFO:time", cmd("Mấy giờ rồi"));
        eq("lệnh: bây giờ là mấy giờ", "INFO:time", cmd("bây giờ là mấy giờ vậy"));
        eq("lệnh: hôm nay thứ mấy", "INFO:date", cmd("hôm nay thứ mấy"));
        eq("lệnh: ngày mai ngày bao nhiêu", "INFO=1:date", cmd("ngày mai là ngày bao nhiêu"));
        eq("lệnh: âm lịch hôm nay", "INFO:lunar", cmd("hôm nay ngày bao nhiêu âm lịch"));
        eq("lệnh: Tết", "INFO:tet", cmd("còn bao nhiêu ngày nữa là tết"));
        eq("lệnh: bao giờ đến Tết", "INFO:tet", cmd("bao giờ đến tết"));
        eq("lệnh: đọc tin tức", "INFO:news", cmd("đọc tin tức"));
        eq("lệnh: có tin gì mới không", "INFO:news", cmd("có tin gì mới không"));
        eq("lệnh: tin tức hôm nay", "INFO:news", cmd("tin tức hôm nay"));
        eq("lệnh: bật bluetooth", "BT=1", cmd("bật bluetooth"));
        eq("lệnh: tắt chế độ bluetooth", "BT=0", cmd("tắt chế độ bluetooth"));
        eq("Tết là gì: không", null, cmd("tết nguyên đán là gì"));
        eq("lịch sử: không", null, cmd("kể cho tôi nghe lịch sử ngày tết"));
        // ---- Tin tức
        String rss = "<rss><channel><title>VnExpress</title><item><title><![CDATA[Giá vàng tăng &amp; giảm]]></title></item>"
                + "<item><title>Bão số 9 đổ bộ</title></item><item><title>Tin &#273;&#7847;u</title></item></channel></rss>";
        eq("đọc tiêu đề RSS", "[Giá vàng tăng & giảm, Bão số 9 đổ bộ, Tin đầu]", News.titles(rss, 5).toString());
        eq("đọc tin", "Tin mới trên VnExpress. Một: Giá vàng tăng & giảm. Hai: Bão số 9 đổ bộ.",
                News.speak(News.titles(rss, 2), News.source("https://vnexpress.net/rss/tin-moi-nhat.rss")));
        // ---- Phát tiếp sau mất điện
        try {
            java.util.List<Music.Item> q = new java.util.ArrayList<>();
            q.add(new Music.Item("A", "yt:aaa", "http://tam"));
            q.add(new Music.Item("Radio VOV1", "radio: VOV1", "http://vov").meta("VOV", "", 0));
            Resume.State st = Resume.parse(Resume.json(q, 1, 12000, 40, true, NOW).toString());
            eq("phát tiếp: bài", "radio: VOV1", st.queue.get(st.index).q);
            eq("phát tiếp: không giữ link tạm", null, st.queue.get(0).url);
            eq("phát tiếp: âm lượng", 40, st.volume);
            eq("phát tiếp: đồng hồ còn 20/01 thì đợi", "true false", Resume.clockBehind(st, NOW - 300 * 86400000L) + " " + Resume.clockBehind(st, NOW + 1000));
            eq("mất mạng: ghi một câu ngắn", "chưa vào được Internet (không tìm thấy api.tenclass.net)", L.offline(new java.util.concurrent.ExecutionException(new java.net.UnknownHostException("Unable to resolve host \"api.tenclass.net\": No address associated with hostname"))));
            eq("lỗi khác vẫn ghi đủ", null, L.offline(new java.io.IOException("Connection reset")));
            eq("phát tiếp: mới mất điện", true, Resume.shouldResume(st, NOW + 3600000));
            eq("phát tiếp: quá 12 tiếng thì thôi", false, Resume.shouldResume(st, NOW + 13 * 3600000L));
            eq("phát tiếp: đã dừng thì thôi", false, Resume.shouldResume(Resume.parse(Resume.json(q, 0, 0, 40, false, NOW).toString()), NOW + 1000));
        } catch (Exception e) { eq("phát tiếp", "ok", String.valueOf(e)); }
        // ---- tình trạng loa
        eq("CPU: phần trăm", 25, Device.percent(Device.cpuTimes("cpu  100 0 100 800 0 0 0 0 0 0"), Device.cpuTimes("cpu  110 0 115 870 5 0 0 0 0 0")));
        eq("CPU: dòng lạ", null, Device.cpuTimes("intr 1 2"));
        eq("RAM: nhân cũ không có MemAvailable", "1000/600", Device.mem("MemTotal:  1000 kB\nMemFree:  100 kB\nBuffers: 50 kB\nCached:  450 kB\nSwapCached: 9 kB\n")[0] + "/" + Device.mem("MemTotal:  1000 kB\nMemFree:  100 kB\nBuffers: 50 kB\nCached:  450 kB\nSwapCached: 9 kB\n")[1]);
        eq("nhiệt độ", "47/47/-1", Device.celsius("47000\n") + "/" + Device.celsius("47") + "/" + Device.celsius(""));
        // ---- DLNA
        {
            final String[] played = {""};
            final int[] vol = {50};
            Dlna.Target tg = new Dlna.Target() {
                public void play(String url, String title, String artist, String thumb) { played[0] = url + "|" + title + "|" + artist; }
                public void resume() { } public void pause() { } public void stop() { played[0] = "stop"; }
                public void seek(long ms) { played[0] = "seek " + ms; } public void next() { } public void prev() { }
                public int volume() { return vol[0]; } public void setVolume(int p) { vol[0] = p; }
                public String state() { return "PLAYING"; } public long position() { return 65000; } public long duration() { return 200000; }
                public String currentUrl() { return "http://192.168.1.5/a.mp3"; }
            };
            Dlna d = new Dlna(tg, "Loa phòng khách", null);
            java.util.List<String> ssdpAns = d.answers("M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\nST: urn:schemas-upnp-org:device:MediaRenderer:1\r\n\r\n", "192.168.1.3", 8080);
            eq("SSDP: trả lời MediaRenderer", 1, ssdpAns.size());
            eq("SSDP: địa chỉ mô tả", true, ssdpAns.get(0).contains("LOCATION: http://192.168.1.3:8080/dlna/desc.xml"));
            eq("SSDP: ssdp:all trả lời đủ", 6, d.answers("M-SEARCH * HTTP/1.1\r\nST: ssdp:all\r\n\r\n", "1.2.3.4", 8080).size());
            eq("SSDP: hỏi loại khác thì im", 0, d.answers("M-SEARCH * HTTP/1.1\r\nST: urn:schemas-upnp-org:device:MediaServer:1\r\n\r\n", "1.2.3.4", 8080).size());
            eq("mô tả có tên loa", true, d.description().contains("<friendlyName>Loa phòng khách</friendlyName>"));
            eq("SCPD có Play", true, Dlna.scpd(Dlna.AVT_ACTIONS, Dlna.AVT_VARS).contains("<name>Play</name>"));
            java.util.Map<String, String> h = new java.util.HashMap<>();
            h.put("soapaction", "\"urn:schemas-upnp-org:service:AVTransport:1#SetAVTransportURI\"");
            String meta = Dlna.esc("<DIDL-Lite><item><dc:title>Lạc Trôi</dc:title><upnp:artist>Sơn Tùng</upnp:artist></item></DIDL-Lite>");
            Dlna.Resp r = d.handle("POST", "/dlna/AVTransport/control", h, "<s:Envelope><s:Body><u:SetAVTransportURI><InstanceID>0</InstanceID>"
                    + "<CurrentURI>http://192.168.1.5/a.mp3</CurrentURI><CurrentURIMetaData>" + meta + "</CurrentURIMetaData></u:SetAVTransportURI></s:Body></s:Envelope>");
            eq("DLNA: nhận bài", 200, r.code);
            eq("DLNA: phát đúng bài, tên, ca sĩ", "http://192.168.1.5/a.mp3|Lạc Trôi|Sơn Tùng", played[0]);
            h.put("soapaction", "urn:schemas-upnp-org:service:AVTransport:1#GetPositionInfo");
            String pos = d.handle("POST", "/dlna/AVTransport/control", h, "<InstanceID>0</InstanceID>").body;
            eq("DLNA: vị trí", true, pos.contains("<RelTime>0:01:05</RelTime>") && pos.contains("<TrackDuration>0:03:20</TrackDuration>"));
            h.put("soapaction", "urn:schemas-upnp-org:service:AVTransport:1#Seek");
            d.handle("POST", "/dlna/AVTransport/control", h, "<Unit>REL_TIME</Unit><Target>0:02:03.500</Target>");
            eq("DLNA: tua", "seek 123500", played[0]);
            h.put("soapaction", "urn:schemas-upnp-org:service:RenderingControl:1#SetVolume");
            d.handle("POST", "/dlna/RenderingControl/control", h, "<DesiredVolume>35</DesiredVolume>");
            eq("DLNA: âm lượng", 35, vol[0]);
            h.put("soapaction", "urn:schemas-upnp-org:service:RenderingControl:1#SetMute");
            d.handle("POST", "/dlna/RenderingControl/control", h, "<DesiredMute>1</DesiredMute>");
            eq("DLNA: tắt tiếng", 0, vol[0]);
            d.handle("POST", "/dlna/RenderingControl/control", h, "<DesiredMute>0</DesiredMute>");
            eq("DLNA: bật tiếng lại", 35, vol[0]);
            h.put("soapaction", "urn:schemas-upnp-org:service:AVTransport:1#Foo");
            eq("DLNA: lệnh lạ", 500, d.handle("POST", "/dlna/AVTransport/control", h, "").code);
            h.put("soapaction", "urn:schemas-upnp-org:service:AVTransport:1#SetAVTransportURI");
            eq("DLNA: không nhận file://", 500, d.handle("POST", "/dlna/AVTransport/control", h, "<CurrentURI>file:///etc/passwd</CurrentURI>").code);
            java.util.Map<String, String> sub = new java.util.HashMap<>();
            sub.put("callback", "<http://127.0.0.1:1/cb>");
            Dlna.Resp sr = d.handle("SUBSCRIBE", "/dlna/AVTransport/event", sub, "");
            eq("DLNA: đăng ký sự kiện", true, sr.code == 200 && sr.headers[0].startsWith("SID: uuid:"));
            h.put("soapaction", "urn:schemas-upnp-org:service:AVTransport:1#SetNextAVTransportURI");
            eq("DLNA: bài kế báo không hỗ trợ (điện thoại tự gửi)", true, d.handle("POST", "/dlna/AVTransport/control", h, "").body.contains("<errorCode>602<") && !Dlna.scpd(Dlna.AVT_ACTIONS, Dlna.AVT_VARS).contains("SetNextAV"));
            eq("DLNA: không khai định dạng loa không phát được", false, Dlna.SINK.contains("L16") || Dlna.SINK.contains("audio/*"));
            h.put("soapaction", "urn:schemas-upnp-org:service:AVTransport:1#SetAVTransportURI");
            d.handle("POST", "/dlna/AVTransport/control", h, "<CurrentURI>http://192.168.1.5/a?x=1&#38;y=2</CurrentURI><CurrentURIMetaData></CurrentURIMetaData>");
            eq("DLNA: ký tự mã hóa số trong link", "http://192.168.1.5/a?x=1&y=2|Phát từ điện thoại|", played[0]);
            d.handle("POST", "/dlna/AVTransport/control", h, "<CurrentURI><![CDATA[http://192.168.1.5/b?x=1&y=2]]></CurrentURI>");
            eq("DLNA: link trong CDATA", "http://192.168.1.5/b?x=1&y=2|Phát từ điện thoại|", played[0]);
            eq("DLNA: tên file có dấu cách, dấu tiếng Việt, ngoặc", "http://192.168.1.5:80/B%C3%A0i%20h%C3%A1t%201%20%5BMV%5D%20100%25%231.mp3?x=1&y=%20", Dlna.cleanUrl("http://192.168.1.5:80/Bài hát 1 [MV] 100%#1.mp3?x=1&y=%20"));
            d.handle("POST", "/dlna/AVTransport/control", h, "<CurrentURI>http://192.168.1.5/Bài 1.mp3</CurrentURI>");
            eq("DLNA: phát link đã sửa", "http://192.168.1.5/B%C3%A0i%201.mp3|Phát từ điện thoại|", played[0]);
            eq("DLNA: sự kiện ConnectionManager", true, d.lastChange("ConnectionManager").contains("<SinkProtocolInfo>http-get"));
            java.util.Map<String, String> rq = new java.util.HashMap<>();
            rq.put("remote-addr", "192.168.1.9");
            d.handle("GET", "/dlna/desc.xml", rq, "");
            try {
                eq("HTTP: nội dung theo khúc", "<a>xin chào</a>", new String(WebServer.readChunked(new java.io.ByteArrayInputStream("5;x=1\r\n<a>xi\r\n0B\r\nn chào</a>\r\n0\r\n\r\n".getBytes("UTF-8"))), "UTF-8"));
            } catch (Exception e) { eq("HTTP: nội dung theo khúc", "ok", String.valueOf(e)); }
            eq("DLNA: sự kiện có trạng thái", true, d.lastChange("AVTransport").contains("TransportState val=&quot;PLAYING&quot;"));
        }
        // ---- MQTT + Home Assistant
        try {
            byte[] pk = Mqtt.publishPacket("xluc/a/state", "{}", true);
            eq("MQTT: gói PUBLISH giữ lại", 0x31, pk[0] & 0xff);
            eq("MQTT: độ dài", 2 + 12 + 2, (int) pk[1]);
            String[] m = Mqtt.parsePublish(0x30, java.util.Arrays.copyOfRange(pk, 2, pk.length));
            eq("MQTT: đọc lại", "xluc/a/state={}", m[0] + "=" + m[1]);
            byte[] big = Mqtt.packet(0x30, new byte[200]);
            eq("MQTT: độ dài 2 byte", "200,1", (big[1] & 0xff) + "," + big[2]);
            byte[] mc = Mqtt.connectPacket("xluc-r1", "u", "p", "w", "offline", 60);
            eq("MQTT: CONNECT", 0x10, mc[0] & 0xff);
            eq("MQTT: cờ (tên, mật khẩu, di chúc giữ lại, phiên mới)", 0xe6, mc[2 + 6 + 1] & 0xff);
        } catch (Exception e) { eq("MQTT", "ok", String.valueOf(e)); }
        eq("HA: bật đèn phòng khách", true, HomeAssistant.homeLike("Bật đèn phòng khách"));
        eq("HA: tắt quạt", true, HomeAssistant.homeLike("tắt quạt"));
        eq("HA: mở rèm", true, HomeAssistant.homeLike("mở rèm cửa sổ"));
        eq("HA: tắt đèn (đèn loa)", false, HomeAssistant.homeLike("tắt đèn"));
        eq("HA: đèn màu đỏ (đèn loa)", false, HomeAssistant.homeLike("đổi đèn sang màu đỏ"));
        eq("HA: mở bài hát", false, HomeAssistant.homeLike("mở bài Lạc trôi"));
        eq("HA: bật bluetooth", false, HomeAssistant.homeLike("bật bluetooth"));
        eq("HA: tắt nhạc", false, HomeAssistant.homeLike("tắt nhạc"));
        eq("HA: câu hỏi", false, HomeAssistant.homeLike("thời tiết hôm nay"));
        try {
            eq("HA: làm xong", "Đã bật đèn", HomeAssistant.parse(new org.json.JSONObject(
                    "{\"response\":{\"response_type\":\"action_done\",\"speech\":{\"plain\":{\"speech\":\"Đã bật đèn\"}}}}")));
            eq("HA: không hiểu -> để trợ lý khác", null, HomeAssistant.parse(new org.json.JSONObject(
                    "{\"response\":{\"response_type\":\"error\",\"data\":{\"code\":\"no_intent_match\"},\"speech\":{\"plain\":{\"speech\":\"Sorry\"}}}}")));
        } catch (Exception e) { eq("HA", "ok", String.valueOf(e)); }

        // ---- 2.3: địa chỉ IP, chào tạm biệt, EQ, tìm trên mạng
        eq("IP: wlan hơn p2p", true, Net.rank("wlan0", "192.168.1.3") < Net.rank("p2p0", "192.168.49.1"));
        eq("IP: wlan hơn eth ảo", true, Net.rank("wlan0", "192.168.1.3") < Net.rank("eth0", "10.0.0.2"));
        eq("IP: card lạ vẫn hơn card ảo", true, Net.rank("ra0", "192.168.1.5") < Net.rank("dummy0", "10.1.1.1"));
        eq("tạm biệt", true, Commands.isGoodbye("Tạm biệt nhé"));
        eq("thôi nhé", true, Commands.isGoodbye("ok thôi nhé"));
        eq("bye bye", true, Commands.isGoodbye("bye bye loa"));
        eq("câu thường không phải tạm biệt", false, Commands.isGoodbye("hôm nay trời đẹp không"));
        eq("trợ lý: hẹn gặp lại", true, Commands.assistantGoodbye("Tạm biệt bạn, hẹn gặp lại!"));
        eq("trợ lý: kết thúc trận đấu không phải tạm biệt", false, Commands.assistantGoodbye("Trận đấu kết thúc với tỉ số 2-1."));
        eq("EQ: bass mạnh theo tần số", "600,600,400,0,0,100", join(Eq.levels("bass", "", new int[]{60, 100, 230, 910, 3600, 14000}, -1500, 1500)).replace("0,0,100", "0,0,100"));
        eq("EQ: giới hạn mức", "-1000,1000", join(Eq.levels("custom", "-3000,2500", new int[]{60, 14000}, -1000, 1000)));
        eq("EQ: tự chỉnh thiếu dải thì 0", "300,0,0", join(Eq.levels("custom", "300", new int[]{60, 230, 910}, -1500, 1500)));
        {
            String html = "<div class=\"result\"><a rel=\"nofollow\" class=\"result__a\" href=\"//duckduckgo.com/l/?uddg=https%3A%2F%2Fvnexpress.net%2Fa.html&rut=x\">Giá <b>vàng</b> hôm nay</a>"
                    + "<a class=\"result__snippet\" href=\"x\">Giá vàng SJC tăng 500.000 đồng</a></div>"
                    + "<div class=\"result\"><a class=\"result__a\" href=\"https://duckduckgo.com/y.js?ad=1\">Quảng cáo</a><a class=\"result__snippet\">mua ngay</a></div>"
                    + "<div class=\"result\"><a class=\"result__a\" href=\"https://b.vn/\">Bài hai</a><a class=\"result__snippet\">tóm tắt hai</a></div>";
            List<WebSearch.Hit> h = WebSearch.parseDdg(html, 5);
            eq("DDG: số kết quả (bỏ quảng cáo)", 2, h.size());
            eq("DDG: tiêu đề", "Giá vàng hôm nay", h.get(0).title);
            eq("DDG: link thật", "https://vnexpress.net/a.html", h.get(0).url);
            eq("DDG: tóm tắt", "Giá vàng SJC tăng 500.000 đồng", h.get(0).snippet);
            try {
                List<WebSearch.Hit> w = WebSearch.parseWiki("{\"query\":{\"search\":[{\"title\":\"Hà Nội\",\"snippet\":\"<span>Thủ đô</span> của Việt Nam\"}]}}", 3);
                eq("Wikipedia: kết quả", "Hà Nội|Thủ đô của Việt Nam|https://vi.wikipedia.org/wiki/Hà_Nội", w.get(0).title + "|" + w.get(0).snippet + "|" + w.get(0).url);
            } catch (Exception e) { eq("Wikipedia", "ok", String.valueOf(e)); }
            eq("kết quả dạng chữ", true, WebSearch.asText(h).startsWith("1. Giá vàng hôm nay — Giá vàng SJC"));
        }

        // ---- 2.4: danh sách phát, nghe dở, kênh cập nhật, quay về bản trước
        eq("lưu danh sách", "PLIST=0:nhạc ngủ", cmd("Lưu danh sách này là nhạc ngủ"));
        eq("lưu danh sách phát tên", "PLIST=0:nhạc buổi sáng", cmd("lưu danh sách phát tên là nhạc buổi sáng"));
        eq("thêm bài vào danh sách", "PLIST=1:nhạc ngủ", cmd("thêm bài này vào danh sách nhạc ngủ"));
        eq("mở danh sách", "PLIST=2:nhạc ngủ", cmd("mở danh sách nhạc ngủ"));
        eq("cho tôi nghe playlist", "PLIST=2:bolero", cmd("cho tôi nghe playlist bolero"));
        eq("xóa danh sách", "PLIST=3:nhạc ngủ", cmd("xóa danh sách nhạc ngủ"));
        eq("nghe tiếp", "PLIST=4", cmd("nghe tiếp"));
        eq("mở tiếp truyện hôm qua", "PLIST=4", cmd("mở tiếp truyện hôm qua"));
        eq("phát tiếp podcast đang nghe dở", "PLIST=4", cmd("phát tiếp podcast đang nghe dở"));
        eq("nghe lại từ đầu", "PLIST=5", cmd("nghe lại từ đầu"));
        eq("mở nhạc yêu thích vẫn là yêu thích", "FAV=2", cmd("mở danh sách yêu thích"));
        {
            Playlists pl = new Playlists(null);
            List<Music.Item> q = new java.util.ArrayList<>();
            q.add(new Music.Item("A", "yt:aaaaaaa", "http://tam").meta("X", "", 200));
            q.add(new Music.Item("B", "yt:bbbbbbb", null));
            eq("lưu danh sách: tên", "Nhạc ngủ", pl.put("là Nhạc ngủ", q));
            eq("tìm không dấu", "Nhạc ngủ", pl.find("nhac ngu"));
            eq("tìm một phần", "Nhạc ngủ", pl.find("ngủ"));
            eq("không giữ link tạm", null, pl.get("nhạc ngủ").get(0).url);
            eq("thêm bài (trùng thì thôi)", 2, pl.add("nhạc ngủ", q.get(1)));
            eq("thêm vào danh sách mới", 1, pl.add("Bolero", q.get(0)));
            eq("xóa", true, pl.remove("bolero"));
            eq("còn 1 danh sách", 1, pl.get("Nhạc ngủ") != null && pl.find("bolero") == null ? 1 : 0);
            Music.Item pod = new Music.Item("Truyện ma", "yt:ppppppp", null).meta("", "", 3600);
            pl.mark(pod, 125000, NOW);
            eq("nghe dở: nhớ chỗ", 125000L, pl.position(pod));
            eq("nghe dở: bài gần nhất", "yt:ppppppp", pl.lastMark().q);
            eq("bài ngắn không nhớ", 0L, pl.position(q.get(0)));
            pl.mark(pod, 3590000, NOW);
            eq("nghe gần hết thì quên", 0L, pl.position(pod));
            eq("hết bài nghe dở", null, pl.lastMark());
        }
        eq("kênh ổn định: chỉ update.json", true, Updater.urlsFor("stable")[0].endsWith("/ota/update.json"));
        eq("kênh thử: update-beta.json trước", true, Updater.urlsFor("beta")[0].endsWith("/ota/update-beta.json") && Updater.urlsFor("beta").length == 3);
        eq("lỗi liên tục sau cập nhật: quay về", true, Updater.failing(4, 10 * 60000L));
        eq("khởi động lại 2 lần: chưa", false, Updater.failing(2, 60000L));
        eq("quá 30 phút: không tính", false, Updater.failing(5, 40 * 60000L));
        eq("lệnh hạ phiên bản", true, Updater.detachedInstall("/a.apk", true).contains("pm install -r -d /a.apk"));

        // ---- 2.5: câu đặt báo thức tự nhiên, Bluetooth, tin tức, tìm trên mạng
        eq("hẹn giờ báo thức 6 giờ", "add alarm 22/12 06:00", tmAt("hẹn giờ báo thức 6 giờ"));
        eq("đặt giờ báo thức 5 giờ 30 sáng", "add alarm 22/12 05:30", tmAt("đặt giờ báo thức lúc 5 giờ 30 sáng"));
        eq("6 giờ sáng mai gọi tôi dậy", "add alarm 22/12 06:00", tmAt("6 giờ sáng mai gọi tôi dậy"));
        eq("sáng mai 6 giờ báo thức nhé", "add alarm 22/12 06:00", tmAt("sáng mai 6 giờ báo thức nhé"));
        eq("5 giờ 45 đánh thức tôi", "add alarm 22/12 05:45", tmAt("5 giờ 45 đánh thức tôi"));
        eq("báo thức cho tôi lúc 6:30", "add alarm 22/12 06:30", tmAt("Báo thức cho tôi lúc 6:30."));
        eq("lệnh: hẹn giờ báo thức là TIMER", "TIMER", cmd("hẹn giờ báo thức 6 giờ sáng"));
        eq("bật bluetooth lên", "BT=1", cmd("bật bluetooth lên"));
        eq("mở blue tooth cho tôi", "BT=1", cmd("mở blue tooth cho tôi"));
        eq("bật bờ lu tút", "BT=1", cmd("bật bờ lu tút"));
        eq("kết nối bluetooth", "BT=1", cmd("kết nối Bluetooth"));
        eq("chuyển sang chế độ bluetooth", "BT=1", cmd("chuyển sang chế độ bluetooth"));
        eq("tắt bluetooth đi", "BT=0", cmd("tắt bluetooth đi"));
        eq("bluetooth là gì: không", null, cmd("bluetooth là gì"));
        eq("tin tức hôm nay có gì", "INFO:news", cmd("tin tức hôm nay có gì"));
        eq("điểm tin sáng nay", "INFO:news", cmd("điểm tin sáng nay"));
        eq("hôm nay có tin gì mới", "INFO:news", cmd("hôm nay có tin gì mới"));
        eq("tin nhắn: không phải tin tức", "MAIL:đọc tin nhắn mới", cmd("đọc tin nhắn mới"));
        eq("tìm trên mạng", "SEARCH:giá vàng hôm nay", cmd("tìm trên mạng giá vàng hôm nay"));
        eq("tra cứu", "SEARCH:lịch thi đấu bóng đá", cmd("tra cứu lịch thi đấu bóng đá"));
        eq("tìm kiếm thông tin về", "SEARCH:sơn đoòng", cmd("tìm kiếm thông tin về sơn đoòng"));

        eq("ảnh GIF", "image/gif", WebServer.imageType("GIF89a......".getBytes()));
        eq("ảnh PNG", "image/png", WebServer.imageType(new byte[]{(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10, 0, 0}));
        eq("ảnh JPG", "image/jpeg", WebServer.imageType(new byte[]{(byte) 0xff, (byte) 0xd8, (byte) 0xff, 0}));
        eq("không phải ảnh", null, WebServer.imageType("<html>".getBytes()));

        eq("tra google", "SEARCH:giá xăng hôm nay", cmd("tra google giá xăng hôm nay"));
        eq("tự nhận câu hỏi tin mới: giá vàng", "SEARCH=1:giá vàng hôm nay bao nhiêu", cmd("Giá vàng hôm nay bao nhiêu?"));
        eq("tự nhận: kết quả bóng đá", "SEARCH=1:kết quả bóng đá tối qua", cmd("kết quả bóng đá tối qua"));
        eq("tự nhận: tỷ giá đô", "SEARCH=1:tỷ giá đô la hôm nay", cmd("tỷ giá đô la hôm nay"));
        eq("không tự tìm: câu thường", null, cmd("kể chuyện cười đi"));
        eq("không tự tìm: kết quả của phép tính (không có từ chỉ lúc)", null, cmd("kết quả của hai cộng hai"));

        // ---- Tự khuếch đại tiếng mic cho từ đánh thức
        {
            Agc agc = new Agc(6f);
            short[] quiet = new short[1600];
            for (int k = 0; k < 20; k++) {
                for (int i = 0; i < quiet.length; i++) quiet[i] = (short) (700 * Math.sin(i * 0.2));
                agc.process(quiet, quiet.length);
            }
            eq("nói nhỏ: tăng tiếng", true, Agc.rms(quiet, quiet.length) > 2500);
            short[] loud = new short[1600];
            for (int k = 0; k < 5; k++) {
                for (int i = 0; i < loud.length; i++) loud[i] = (short) (12000 * Math.sin(i * 0.2));
                agc.process(loud, loud.length);
            }
            eq("nói to: không vỡ tiếng", true, agc.gain() < 1.3f);
            Agc off = new Agc(1f);
            short[] x = {100, -100};
            off.process(x, 2);
            eq("tắt khuếch đại", 100, (int) x[0]);
        }

        // ---- WiFi
        eq("sóng mạnh", 4, Wifi.bars(-50));
        eq("sóng yếu", 1, Wifi.bars(-85));
        eq("WPA2", "psk", Wifi.security("[WPA2-PSK-CCMP][ESS]"));
        eq("WPA3", "psk", Wifi.security("[RSN-SAE-CCMP][ESS]"));
        eq("mạng mở", "open", Wifi.security("[ESS]"));
        eq("doanh nghiệp", "eap", Wifi.security("[WPA2-EAP-CCMP]"));
        eq("bỏ ngoặc tên mạng", "Nha Toi", Wifi.unquote("\"Nha Toi\""));
        {
            List<String[]> raw = new java.util.ArrayList<>();
            raw.add(new String[]{"A", "[ESS]", "-80"});
            raw.add(new String[]{"A", "[ESS]", "-50"});
            raw.add(new String[]{"", "[ESS]", "-40"});
            raw.add(new String[]{"B", "[WPA2-PSK]", "-60"});
            List<String[]> m = Wifi.merge(raw);
            eq("gộp mạng trùng tên, bỏ mạng ẩn, sóng mạnh trước", "A-50,B-60", m.get(0)[0] + m.get(0)[2] + "," + m.get(1)[0] + m.get(1)[2]);
        }

        // ==================================================================== 2.18: đi ngủ, lịch, báo thức nâng cấp, kho âm thanh
        eq("đi ngủ", "mode", sl("loa ơi, đi ngủ"));
        eq("chế độ ngủ 30 phút", "mode 30p", sl("bật chế độ ngủ 30 phút"));
        eq("ngủ kèm tiếng", "mode rain+thunder", sl("bật chế độ đi ngủ với tiếng mưa và tiếng sấm"));
        eq("đi ngủ sau 30 phút vẫn là hẹn giờ tắt nhạc", null, sl("đi ngủ sau 30 phút"));
        eq("bật nhiều tiếng", "on rain+thunder", sl("bật mưa và sấm"));
        eq("bếp củi", "on fire", sl("bật tiếng bếp củi"));
        eq("gió bão", "on storm", sl("mở tiếng gió bão"));
        eq("ồn trắng", "on white", sl("bật tiếng ồn trắng"));
        eq("tới sáng", "on waves 0p", sl("nghe tiếng sóng biển đến sáng"));
        eq("tắt một tiếng", "off thunder", sl("tắt tiếng sấm"));
        eq("giảm tiếng sấm", "down thunder", sl("giảm tiếng sấm xuống"));
        eq("thoát", "exit", sl("tắt chế độ ngủ"));
        eq("dậy rồi", "exit", sl("tôi dậy rồi"));
        eq("bật quạt là thiết bị trong nhà", null, sl("bật quạt"));
        eq("mở nhạc mưa là tìm nhạc", null, sl("mở nhạc tiếng mưa"));
        eq("hỏi mưa là thời tiết", "WEATHER", cmd("hôm nay có mưa không").replaceAll("[^A-Z].*", ""));
        eq("tiếng Anh là gì", null, sl("tiếng anh là gì"));
        eq("đang phát: tắt mưa", "off rain", SleepMode.parse("tắt mưa đi", true).toString());
        eq("đang phát: tắt hết", "stop", SleepMode.parse("tắt hết", true).toString());
        eq("chưa phát: tắt mưa không hiểu nhầm", null, sl("tắt mưa đi"));
        eq("nhường trợ lý", "0.12", String.format(java.util.Locale.US, "%.2f", SleepMode.master(true, .12, 0, 0, false)));
        eq("2 phút cuối nhỏ dần", true, SleepMode.master(false, .12, 60000, 0, false) < .5 && SleepMode.master(false, .12, 130000, 0, false) == 1);
        for (String x : Ambient.SOUNDS) {                                       // mọi tiếng: có tiếng, không vỡ, không NaN
            String id = x.split("\\|")[0];
            Ambient.Mix m = new Ambient.Mix(); m.set(id, 100);
            short[] b = new short[Ambient.RATE]; int peak = 0, clip = 0;
            for (int k = 0; k < 12; k++) { m.fill(b, b.length); for (short v : b) { int q = Math.abs((int) v); peak = Math.max(peak, q); if (q >= 32767) clip++; } }
            if (peak < 500 || clip > 20) eq("âm thanh " + id, "ổn", "đỉnh " + peak + ", vỡ " + clip); else pass++;
        }
        { Ambient.Mix m = new Ambient.Mix(); for (String x : Ambient.SOUNDS) m.set(x.split("\\|")[0], 100);
          short[] b = new short[Ambient.RATE]; int clip = 0; for (int k = 0; k < 4; k++) { m.fill(b, b.length); for (short v : b) if (Math.abs((int) v) >= 32767) clip++; }
          eq("bật cả 24 tiếng không vỡ", true, clip < 40); }
        for (String p : Ambient.PRESETS) for (String k : Ambient.mix(p.split("\\|")[2]).keySet()) if (Ambient.sound(k) == null) eq("bộ trộn " + p, "có", "không"); else pass++;
        for (String id : "ding rise water scifi harp marimba harpdown fall drop bow birdsong morning marimbas rooster radar".split(" ")) {
            short[] w = Tones.make(id); int peak = 0; for (short v : w) peak = Math.max(peak, Math.abs((int) v));
            if (peak < 3000 || peak > 32767) eq("âm báo " + id, "ổn", "đỉnh " + peak); else pass++;
        }
        eq("âm báo lạ", null, Tones.make("lib"));
        // ---- báo thức theo thứ / ngày. NOW = thứ hai 21/12/2026 15:00
        eq("báo thức ngày cụ thể (từng bị hiểu là ngày mai)", "add alarm 30/12 06:00", tmAt("đặt báo thức 6 giờ sáng ngày 30 tháng 12"));
        eq("mùng 1 tết", "add alarm 06/02 06:00", tmAt("báo thức 6 giờ sáng mùng 1 tết"));
        eq("thứ hai đến thứ sáu", 31, Timers.parse("báo thức 6 giờ rưỡi từ thứ hai đến thứ sáu", NOW, VN).days);
        eq("lần đầu là sáng mai", "add alarm 22/12 06:30", tmAt("báo thức 6 giờ rưỡi từ thứ hai đến thứ sáu"));
        eq("cuối tuần", 96, Timers.parse("báo thức 8 giờ sáng cuối tuần", NOW, VN).days);
        eq("cuối tuần: thứ bảy", "add alarm 26/12 08:00", tmAt("báo thức 8 giờ sáng cuối tuần"));
        eq("hằng ngày trừ chủ nhật", 63, Timers.parse("báo thức 6 giờ sáng hằng ngày trừ chủ nhật", NOW, VN).days);
        eq("chủ nhật một lần", "add alarm 27/12 05:00", tmAt("báo thức 5 giờ sáng chủ nhật"));
        eq("ngày mai nói trước giờ", "add remind 22/12 15:00 [đi đón con]", tmAt("nhắc tôi ngày mai lúc 3 giờ chiều đi đón con"));
        eq("chiều mai", "add remind 22/12 15:00 [đi đón con]", tmAt("nhắc tôi chiều mai 3 giờ đi đón con"));
        eq("tên Mai không phải ngày mai", "add remind 22/12 09:00 [gọi cho mai]", tmAt("nhắc tôi gọi cho mai lúc 9 giờ sáng"));
        eq("xác nhận không lỗi khi không có nhạc", "Đã đặt báo thức 6 giờ sáng mai.", Timers.confirm(Timers.parse("báo thức 6 giờ sáng", NOW, VN), NOW, VN));
        eq("bật lại báo thức", "on alarm", tm("bật lại báo thức"));
        eq("mai không cần báo thức", "skip alarm", tm("mai không cần báo thức"));
        eq("bật báo thức 6 giờ là đặt mới", "add alarm 22/12 06:00", tmAt("bật báo thức 6 giờ sáng"));
        eq("tắt chuông không đụng báo thức", "cancel alarm [ring]", tm("tắt chuông"));
        eq("báo lại", "TIMER", cmd("báo lại sau 10 phút").replaceAll("[^A-Z].*", ""));
        eq("ngủ thêm", "TIMER", cmd("cho tôi ngủ thêm 5 phút nữa").replaceAll("[^A-Z].*", ""));
        try {
            java.io.File dir = java.nio.file.Files.createTempDirectory("xl218").toFile(), tf = new java.io.File(dir, "t.json");
            Timers t = new Timers(tf);
            org.json.JSONObject in = new org.json.JSONObject().put("hm", 390).put("days", 31).put("label", "Đi làm").put("opt", new org.json.JSONObject().put("sound", "rooster").put("vol", 60));
            Timers.Entry e = t.saveAlarm(in, NOW, VN);
            eq("lưu báo thức", vnTime(22, 6, 30), e.at);
            in.put("id", e.id).put("hm", 420);
            eq("sửa giữ nguyên mã", e.id, t.saveAlarm(in, NOW, VN).id);
            eq("sửa không nhân đôi", 1, t.all().size());
            t = new Timers(tf);
            eq("đọc lại từ file", "rooster 31 " + vnTime(22, 7, 0), t.all().get(0).opt.optString("sound") + " " + t.all().get(0).days + " " + t.all().get(0).at);
            Timers.Entry rme = t.saveAlarm(new org.json.JSONObject().put("kind", "remind").put("hm", 1200).put("days", 5).put("label", "uống thuốc"), NOW, VN);
            eq("nhắc việc lặp theo thứ", "remind uống thuốc " + vnTime(21, 20, 0), rme.kind + " " + rme.label + " " + rme.at);
            eq("nhắc việc không phải báo thức", e.id, t.nextAlarm().id);
            eq("đọc nhắc việc", true, t.describe(NOW, VN).contains("Nhắc uống thuốc lúc 8 giờ tối thứ hai, thứ tư."));
            String nr = ""; try { t.saveAlarm(new org.json.JSONObject().put("kind", "remind").put("hm", 1200), NOW, VN); } catch (Exception x) { nr = x.getMessage(); }
            eq("nhắc việc phải có nội dung", "Chưa nhập việc cần nhắc", nr);
            t.cancelId(rme.id);
            t.skip(e.id, VN);
            eq("bỏ qua một lần", vnTime(23, 7, 0), t.nextAlarm().at);
            t.toggle(e.id, false, NOW, VN);
            eq("tắt thì không còn báo thức kế", null, t.nextAlarm());
            eq("tắt rồi thì không kêu", 0, t.due(vnTime(23, 7, 1), VN).size());
            eq("đọc danh sách khi đều tắt", "Các báo thức đều đang tắt.", t.describe(NOW, VN));
            eq("bật lại", 1, t.alarmsOn(true, vnTime(25, 12, 0), VN));
            eq("bật lại sau khi lỡ: thứ hai kế tiếp", vnTime(28, 7, 0), t.nextAlarm().at);
            java.util.List<Timers.Entry> du = t.due(vnTime(28, 7, 0) + 500, VN);
            eq("thứ hai kêu", 1, du.size());
            eq("rồi dời sang thứ ba", vnTime(29, 7, 0), t.nextAlarm().at);
            Timers.Entry sn = t.snooze(du.get(0), 5, vnTime(28, 7, 1));
            eq("báo lại 5 phút, giữ âm riêng", vnTime(28, 7, 6) + " 1 rooster", sn.at + " " + sn.opt.optInt("count") + " " + sn.opt.optString("sound"));
            eq("báo lại không đổi báo thức gốc", 0, du.get(0).opt.optInt("count"));
            eq("tắt hết thì bỏ luôn lần báo lại", 2, t.alarmsOn(false, vnTime(28, 7, 2), VN));
            eq("còn đúng báo thức gốc", 1, t.all().size());
            String er = ""; try { t.saveAlarm(new org.json.JSONObject().put("hm", 60).put("date", 20261220), NOW, VN); } catch (Exception x) { er = x.getMessage(); }
            eq("ngày đã qua", "Ngày giờ này đã qua", er);
            java.nio.file.Files.write(tf.toPath(), ("[{\"id\":5,\"kind\":\"alarm\",\"at\":" + vnTime(22, 6, 0) + ",\"daily\":true,\"label\":\"\",\"action\":\"VOV1\",\"dur\":0}]").getBytes("UTF-8"));
            Timers.Entry o = new Timers(tf).all().get(0);
            eq("file bản 2.17 vẫn đọc được", "127 true VOV1", o.days + " " + o.on + " " + o.action);
            // ---- lịch
            eq("ghi lịch", "add 20261226 480 Họp phụ huynh ", nt("ghi vào lịch họp phụ huynh 8 giờ sáng thứ bảy"));
            eq("nhắc theo thứ", "add 20261228 540 Họp ", nt("nhắc tôi họp lúc 9 giờ sáng thứ hai tuần sau"));
            eq("hằng tháng", "add 20270110 -1 Đóng tiền điện monthly", nt("nhắc tôi đóng tiền điện ngày 10 hằng tháng"));
            eq("giỗ âm lịch", "lyearly", nt("nhắc tôi giỗ ông nội ngày 12 tháng 3 âm lịch hằng năm").replaceAll(".* ", ""));
            eq("nhắc trước", "[1440, 0]", Notes.parse("nhắc tôi trước 1 ngày sinh nhật bố ngày 3 tháng 2", NOW, VN).note.before.toString());
            eq("hỏi ngày mai", "list 20261222 20261222", nt("ngày mai có lịch gì không"));
            eq("hỏi tuần này", "list 20261221 20261227", nt("tuần này có việc gì"));
            eq("lịch bóng đá không phải lịch của mình", null, nt("lịch thi đấu bóng đá hôm nay"));
            eq("lịch sử", null, nt("lịch sử việt nam là gì"));
            eq("âm lịch hôm nay", null, nt("hôm nay ngày bao nhiêu âm lịch"));
            java.io.File nf = new java.io.File(dir, "n.json");
            Notes ns = new Notes(nf);
            Notes.Note a1 = ns.put(Notes.Note.from(new org.json.JSONObject().put("date", 20261221).put("time", 960).put("title", "Họp").put("before", new org.json.JSONArray("[0,30]"))));
            ns.put(Notes.Note.from(new org.json.JSONObject().put("date", 20261222).put("title", "Sinh nhật mẹ").put("repeat", "yearly")));
            ns.put(Notes.Note.from(new org.json.JSONObject().put("date", 20261221).put("time", 960).put("title", "Im lặng").put("remind", false)));
            int hits = 0; StringBuilder hs = new StringBuilder();
            for (long now = NOW; now < NOW + 20 * 3600000L; now += 5000) for (Notes.Hit h : ns.due(now, 480, VN)) { hits++; hs.append(h.note.title).append('@').append((now - NOW) / 60000).append(' '); }
            eq("nhắc đúng một lần mỗi mốc", "Họp@30 Họp@60 Sinh nhật mẹ@1020 ", hs.toString());
            eq("năm sau vẫn có", true, ns.on(20271222, VN).size() == 1 && ns.on(20271221, VN).isEmpty());
            eq("mở lại file", 3, new Notes(nf).all().size());
            eq("đọc lịch", true, ns.describe(20261221, 20261222, NOW, VN).contains("4 giờ chiều Họp") && ns.describe(20261221, 20261222, NOW, VN).contains("Sinh nhật mẹ"));
            eq("xóa theo tên", "Họp", ns.deleteLike("họp"));
            for (String bad : new String[]{"{\"date\":20261340,\"title\":\"x\"}", "{\"date\":20261222,\"title\":\" \"}", "{\"date\":20261222,\"time\":2000,\"title\":\"x\"}"}) {
                boolean threw = false; try { Notes.Note.from(new org.json.JSONObject(bad)); } catch (Exception x) { threw = true; } eq("ghi chú sai bị từ chối", true, threw); }
            // ngày 31 / 29 tháng 2: tháng không có thì bỏ, không nhảy sang ngày khác
            Notes.Note m31 = Notes.Note.from(new org.json.JSONObject().put("date", 20261231).put("title", "x").put("repeat", "monthly"));
            eq("ngày 31 hằng tháng", "true false", m31.on(20270131, VN) + " " + m31.on(20270301, VN));
            // ---- kho âm thanh: file lẻ, zip, gán vai trò, chọn ngẫu nhiên không lặp
            java.io.File sd = new java.io.File(dir, "s");
            Sounds so = new Sounds(sd, new Sounds.Codec() { @Override public byte[] clip(java.io.File f) throws Exception { byte[] b = java.nio.file.Files.readAllBytes(f.toPath()); if (b.length < 5) throw new Exception("hỏng"); return Mic.wav(new byte[22050], 22050); } });
            java.io.File up = new java.io.File(dir, "u"); java.nio.file.Files.write(up.toPath(), "một file mp3".getBytes("UTF-8"));
            eq("thêm một file", 1, so.add("Tuturu.mp3", up));
            java.util.zip.ZipOutputStream z = new java.util.zip.ZipOutputStream(new java.io.FileOutputStream(up));
            for (String n : new String[]{"a/01 Ara.mp3", "../Bai bai.wav", "doc.txt", "hong.mp3"}) { z.putNextEntry(new java.util.zip.ZipEntry(n)); z.write(n.startsWith("hong") ? new byte[]{1} : new byte[50]); z.closeEntry(); }
            z.close();
            eq("zip: lấy 2 tiếng, bỏ file lạ và file hỏng", 2, so.add("goi.zip", up));
            eq("chưa gán thì không phát gì", null, so.pick("wake"));
            String i0 = so.json().getJSONObject(0).getString("id"), i1 = so.json().getJSONObject(1).getString("id");
            so.edit(i0, new org.json.JSONObject().put("wake", true)); so.edit(i1, new org.json.JSONObject().put("wake", true).put("bye", true));
            java.io.File pk1 = so.pick("wake"), pk2 = so.pick("wake"), pk3 = so.pick("wake");
            eq("hai tiếng thì xen kẽ", true, !pk1.equals(pk2) && !pk2.equals(pk3));
            eq("mở lại vẫn nhớ", 2, new Sounds(sd, null).count("wake"));
            eq("mã lạ không thoát khỏi thư mục", true, so.file("../../x").getParentFile().equals(sd));
            // ngẫu nhiên: đủ mặt mọi tiếng đang chọn, không lặp liền nhau, tiếng bỏ chọn không ra
            java.util.Set<String> got = new java.util.TreeSet<>(); String la = ""; boolean rep = false;
            for (int k = 0; k < 400; k++) { String c = Speaker.random(Speaker.WAKES, "bakayaro,water", so.ids("wake"), la); rep |= c.equals(la); la = c; got.add(c.startsWith("lib:") ? "lib" : c); }
            eq("ngẫu nhiên", "[ding, harp, lib, marimba, rise, scifi] false", got + " " + rep);
            eq("bỏ chọn hết thì lấy hết", true, java.util.Arrays.asList(Speaker.BYES).contains(Speaker.random(Speaker.BYES, "chime,harpdown,fall,drop,bow", new java.util.ArrayList<String>(), "")));
            eq("chỉ còn một tiếng thì phát lại được", "ding", Speaker.random(new String[]{"ding"}, "", new java.util.ArrayList<String>(), "ding"));
            for (String k : Speaker.WAKES) if (!k.equals("bakayaro") && Tones.make(k) == null) eq("tiếng gọi " + k, "có", "không"); else pass++;
            so.delete(i0); eq("xóa", 2, so.json().length());
            // zip chia thư mục: tự gán vai trò; trùng tên thì thay, giữ vai trò cũ
            eq("vai trò theo thư mục", "wake |bye |wake bye |wake |||", Sounds.role("Gọi/a.mp3") + "|" + Sounds.role("bo/Tạm biệt/a.mp3") + "|" + Sounds.role("Ca hai/a.mp3") + "|" + Sounds.role("1_goi/x.mp3") + "|" + Sounds.role("Gọi.mp3") + "|" + Sounds.role("Ngọt/a.mp3") + "|");
            so = new Sounds(new java.io.File(dir, "s2"), new Sounds.Codec() { @Override public byte[] clip(java.io.File f) throws Exception { return Mic.wav(new byte[22050], 22050); } });
            z = new java.util.zip.ZipOutputStream(new java.io.FileOutputStream(up));
            for (String n : new String[]{"Gọi/Tuturu.mp3", "Gọi/Ara ara.mp3", "Tạm biệt/Sayonara.mp3"}) { z.putNextEntry(new java.util.zip.ZipEntry(n)); z.write(new byte[50]); z.closeEntry(); }
            z.close();
            so.add("x.zip", up);
            eq("zip tự gán", "2 1", so.count("wake") + " " + so.count("bye"));
            so.edit(so.json().getJSONObject(0).getString("id"), new org.json.JSONObject().put("bye", true));
            eq("tải lại lần nữa", 3, so.add("x.zip", up));
            eq("không nhân đôi, giữ vai trò", "3 2 2", so.json().length() + " " + so.count("wake") + " " + so.count("bye"));
            so.clear(); eq("xóa hết", "0 0", so.json().length() + " " + new java.io.File(dir, "s2").listFiles(new java.io.FilenameFilter() { @Override public boolean accept(java.io.File d, String n) { return n.endsWith(".wav"); } }).length);
        } catch (Exception x) { x.printStackTrace(System.out); eq("2.18 không ném lỗi", "ổn", x.toString()); }

        // ---- nhạc nền: hình nào cũng có bản nhạc, mã kiểm tra đủ
        try {
            String page = new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get("web/index.html")), "UTF-8"), opt = page.substring(page.indexOf("id=\"bgTheme\""));
            java.util.regex.Matcher om = java.util.regex.Pattern.compile("<option value=\"(\\w+)\"").matcher(opt.substring(0, opt.indexOf("</select>")));
            int songs = 0; while (om.find()) if (!om.group(1).matches("auto|rotate|none")) { songs++; if (!Bgm.valid(om.group(1))) eq("nhạc cho hình " + om.group(1), "có", "không"); }
            eq("số bản nhạc nền", songs, Bgm.SONGS.size());
            for (Bgm.Song x : Bgm.SONGS.values()) if (x.frames < 44100 * 60 || !x.sha.matches("[0-9a-f]{64}")) eq("bản nhạc nền hợp lệ", "có", "không");
            eq("mã lạ", false, Bgm.valid("../x") || Bgm.valid(null));
        } catch (Exception x) { eq("nhạc nền không ném lỗi", "ổn", x.toString()); }

        // ---- loa phát WiFi khi mất mạng
        {
            Hotspot.Plan q = new Hotspot.Plan(); long T0 = 1000000, m = 60000; StringBuilder w = new StringBuilder(); boolean on = false;
            eq("có mạng thì không phát", Hotspot.Plan.Do.NONE, q.tick(T0, true, true, false, true, 0));
            for (long x = 0; x < 15 * m; x += 5000) {                                                   // mất mạng 15 phút, không ai nối vào
                Hotspot.Plan.Do d = q.tick(T0 + x, true, false, on, true, 0);
                if (d == Hotspot.Plan.Do.START) { on = true; q.started(T0 + x); w.append("+").append(x / 1000); } else if (d == Hotspot.Plan.Do.STOP) { on = false; w.append("-").append(x / 1000); }
            }
            eq("phát 5 phút, nghỉ 80 giây thử WiFi cũ", "+180-480+560-860", w.toString());
            eq("có mạng lại thì thôi", Hotspot.Plan.Do.NONE, q.tick(T0 + 16 * m, true, true, false, true, 0));
            eq("mất lại thì đếm từ đầu", Hotspot.Plan.Do.NONE, q.tick(T0 + 17 * m, true, false, false, true, 0));
            q = new Hotspot.Plan(); q.tick(0, true, false, false, true, 0); q.started(200000);
            eq("đang có người dùng trang thì không tắt", Hotspot.Plan.Do.NONE, q.tick(200000 + 9 * m, true, false, true, true, 200000 + 8 * m));
            eq("bỏ đi 3 phút thì nghỉ", Hotspot.Plan.Do.STOP, q.tick(200000 + 11 * m + 1, true, false, true, true, 200000 + 8 * m));
            q = new Hotspot.Plan(); q.tick(0, true, false, false, false, 0);
            eq("loa mới, chưa có WiFi nào: phát sau 45 giây", Hotspot.Plan.Do.START, q.tick(45000, true, false, false, false, 0)); q.started(45000);
            eq("và phát hoài", Hotspot.Plan.Do.NONE, q.tick(45000 + 60 * m, true, false, true, false, 0));
            q = new Hotspot.Plan(); q.tick(0, true, false, false, true, 0); q.failed(3 * m);
            eq("chip không phát được: 10 phút sau mới thử lại", Hotspot.Plan.Do.NONE, q.tick(12 * m, true, false, false, true, 0));
            eq("thử lại", Hotspot.Plan.Do.START, q.tick(13 * m, true, false, false, true, 0));
            q = new Hotspot.Plan(); q.tick(0, false, false, false, true, 0); eq("tắt tự phát", Hotspot.Plan.Do.NONE, q.tick(60 * m, false, false, false, true, 0));
            q.started(60 * m); eq("bấm tay rồi bỏ quên: 5 phút sau trả WiFi", Hotspot.Plan.Do.STOP, q.tick(65 * m, false, false, true, true, 0));
            eq("tên WiFi trống thì dùng tên mặc định", "XLUC-R1", Hotspot.cleanName(" "));
            eq("đọc đúng tên, báo không cần mật khẩu", true, Hotspot.lines("Loa bếp").get("ap-rieng").contains("Loa bếp, không cần mật khẩu"));
            eq("tên riêng thì đọc câu riêng", "ap-rieng", Hotspot.lines("Loa bếp").keySet().iterator().next());
            eq("câu nào cũng có bản dự phòng", true, new java.util.HashSet<>(java.util.Arrays.asList(new java.io.File("res-java/vn/r1/troly/giong").list())).containsAll(java.util.Arrays.asList("ap-duoc.mp3", "ap-khong.mp3", "ap-tat.mp3", "ap-dia-chi.mp3")));
            for (String c : new String[]{"ap-mac-dinh", "ap-rieng", "ap-dia-chi", "ap-duoc", "ap-khong", "ap-tat"}) if (!new java.io.File("res-java/vn/r1/troly/giong/" + c + ".mp3").exists()) eq("câu thu sẵn " + c, "có", "không");
        }

        try { DeviceTests.run(); } catch (Exception x) { x.printStackTrace(System.out); eq("dò thiết bị không ném lỗi", "ổn", x.toString()); }
        try { NewTests.run(); } catch (Exception x) { x.printStackTrace(System.out); eq("bài thử 2.30 không ném lỗi", "ổn", x.toString()); }
        try { AirTests.run(); } catch (Exception x) { x.printStackTrace(System.out); eq("AirPlay không ném lỗi", "ổn", x.toString()); }

        System.out.println("\nĐạt: " + pass + "   Sai: " + fail);
        System.exit(fail == 0 ? 0 : 1);
    }
}
