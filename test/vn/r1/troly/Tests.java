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
        eq("thời tiết", null, cmd("Hôm nay thời tiết Hà Nội thế nào"));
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
        // ---- Hiệu ứng đèn đế
        eq("một màu", "502", LedFx.code("solid", "502", false, 12345, 3000, "504", "309"));
        eq("tắt đèn đế", "504", LedFx.code("off", "502", true, 12345, 3000, "504", "309"));
        eq("cầu vồng bước 0", "500", LedFx.code("rainbow", "502", false, 0, 3000, "504", "309"));
        eq("cầu vồng bước 2", "501", LedFx.code("rainbow", "502", false, 6500, 3000, "504", "309"));
        eq("cầu vồng quay vòng", "500", LedFx.code("rainbow", "502", false, 18000, 3000, "504", "309"));
        eq("nhấp nháy: sáng", "253", LedFx.code("blink", "253", false, 1000, 3000, "504", "309"));
        eq("nhấp nháy: tắt", "504", LedFx.code("blink", "253", false, 4000, 3000, "504", "309"));
        eq("theo nhạc lúc không phát: màu đã chọn", "252", LedFx.code("music", "252", false, 4000, 3000, "504", "309"));
        eq("theo nhạc lúc phát: đổi nhanh", "252", LedFx.code("music", "500", true, 1000, 3000, "504", "309"));
        eq("chế độ cũ theo trạng thái", "309", LedFx.code("status", "500", true, 1000, 3000, "504", "309"));
        eq("màu hỏng -> xanh ngọc", "255", LedFx.code("solid", "abc", false, 0, 3000, "504", "309"));
        eq("tên màu", "tím", LedFx.colorName(253));
        eq("xen kẽ: màu 1", "500", LedFx.code("alternate", "500", "502", false, 1000, 3000, "504", "309", "309"));
        eq("xen kẽ: màu 2", "502", LedFx.code("alternate", "500", "502", false, 4000, 3000, "504", "309", "309"));
        eq("tông ấm", "252", LedFx.code("warm", "500", "502", false, 3500, 3000, "504", "309", "309"));
        eq("tông lạnh", "255", LedFx.code("cool", "500", "502", false, 3500, 3000, "504", "309", "309"));
        eq("cảnh sát đổi nhanh", true, !LedFx.code("police", "500", "502", false, 0, 3000, "504", "309", "309")
                .equals(LedFx.code("police", "500", "502", false, 500, 3000, "504", "309", "309")));
        eq("ngẫu nhiên ra màu hợp lệ", true, LedFx.code("random", "500", "502", false, 99999, 3000, "504", "309", "309").matches("500|252|501|255|502|253"));
        eq("hiệu ứng có sẵn", "204", LedFx.code("fw", "500", "502", false, 0, 3000, "504", "309", "204"));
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
        eq("đèn cầu vồng", "LIGHT:rainbow", cmd("Bật đèn cầu vồng"));
        eq("đèn nhấp nháy", "LIGHT:blink", cmd("cho đèn nhấp nháy"));
        eq("đèn theo nhạc", "LIGHT:music", cmd("Đèn nháy theo nhạc"));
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

        System.out.println("\nĐạt: " + pass + "   Sai: " + fail);
        System.exit(fail == 0 ? 0 : 1);
    }
}
