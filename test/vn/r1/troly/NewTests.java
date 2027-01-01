package vn.r1.troly;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/** Bài thử của 2.30: nói thoáng với thiết bị, hỏi trạng thái, tìm theo lời, tìm trên mạng, thời tiết, tin nhắn, công cụ cho Xiaozhi, bản thu. */
final class NewTests {
    private static void eq(String n, Object a, Object b) { Tests.eq(n, a, b); }

    private static Devices.Dev dev(String label, String kind, Boolean on) {
        Devices.Dev d = new Devices.Dev();
        d.label = label; d.id = label; d.set("kind", kind, 5);
        if (on != null) { d.st = new Control.St(); d.st.on = on; }
        return d;
    }
    private static String ask(String t, List<Devices.Dev> l) {
        Control.Ask a = Control.parse(t, l);
        if (a == null) return null;
        return (Boolean.FALSE.equals(a.cmd.on) ? "tắt " : a.cmd.on == null ? "chỉnh " : "bật ") + Control.titles(a.to) + (a.ask.isEmpty() ? "" : "?");
    }

    static void run() throws Exception {
        // ---- thiết bị trong nhà
        List<Devices.Dev> home = Arrays.asList(dev("Quạt phòng ngủ", "plug", true), dev("Đèn phòng khách", "light", false), dev("Đèn bếp", "light", true), dev("Máy lạnh", "climate", null), dev("Bình nóng lạnh", "plug", false), dev("Ổ cắm tivi", "plug", true));
        String[][] y = {
            {"bật cho tôi cái quạt đi", "bật quạt phòng ngủ"}, {"loa ơi trời nóng quá mở quạt lên giùm mình với", "bật quạt phòng ngủ"}, {"tắt giúp mình cái quạt trong phòng ngủ nhé", "tắt quạt phòng ngủ"},
            {"tắt quạt", "tắt quạt phòng ngủ"}, {"bật điều hòa", "bật máy lạnh"}, {"mở cho em cái máy điều hoà lên", "bật máy lạnh"}, {"tắt cái đèn ở bếp hộ anh", "tắt đèn bếp"}, {"bật bóng đèn phòng khách", "bật đèn phòng khách"},
            {"khởi động bình nóng lạnh đi", "bật bình nóng lạnh"}, {"bạn tắt ti vi cho mình", "tắt ổ cắm tivi"}, {"bat quat phong ngu", null}, {"tắt đèn bếp", "tắt đèn bếp"}, {"bật quat", "bật quạt phòng ngủ"},
        };
        for (String[] x : y) eq("nói thoáng: " + x[0], x[1], ask(x[0], home));
        for (String t : new String[]{"bật nhạc quạt mo", "mở bài cây quạt", "bật tiếng quạt", "quạt có tốn điện không", "đừng bật quạt", "7 giờ tối nhắc tôi bật quạt", "bật đèn", "tắt đèn đi", "mở cửa", "tắt quạt sau 10 phút", "bật chế độ ngủ", "khi nào thì bật máy lạnh", "mở bài hát máy lạnh"})
            eq("không phải thiết bị: " + t, null, ask(t, home));
        List<Devices.Dev> two = new ArrayList<>(home); two.add(dev("Quạt phòng khách", "plug", false));
        eq("hai quạt thì hỏi lại", "bật quạt phòng ngủ và quạt phòng khách?", ask("bật cho tôi cái quạt", two));
        List<Devices.Dev> fans = Arrays.asList(two.get(0), two.get(6));
        eq("chọn theo tên", "quạt phòng khách", Control.titles(Control.choose("cái ở phòng khách ấy", fans) == null ? Control.choose("phòng khách", fans) : Control.choose("cái ở phòng khách ấy", fans)));
        eq("chọn cái thứ hai", "quạt phòng khách", Control.titles(Control.choose("cái thứ hai", fans)));
        eq("chọn cái đầu", "quạt phòng ngủ", Control.titles(Control.choose("cái thứ nhất", fans)));
        eq("chọn cả hai", 2, Control.choose("bật cả hai", fans).size());
        eq("câu khác thì thôi", null, Control.choose("hôm nay thời tiết thế nào", fans));

        String[][] q = {
            {"quạt đang bật hay tắt", "Quạt phòng ngủ đang bật."}, {"đèn phòng khách tắt chưa", "Đèn phòng khách đang tắt."}, {"kiểm tra giúp tôi đèn bếp có đang bật không", "Đèn bếp đang bật."},
            {"đã tắt quạt chưa", "Quạt phòng ngủ đang bật."}, {"máy lạnh thế nào rồi", "Máy lạnh không trả lời, có thể đang mất điện hoặc mất mạng."},
            {"thiết bị nào đang bật", "Đang bật 3 cái: quạt phòng ngủ, đèn bếp và ổ cắm tivi. 1 cái không trả lời: máy lạnh."}, {"đang bật những gì", "Đang bật 3 cái: quạt phòng ngủ, đèn bếp và ổ cắm tivi. 1 cái không trả lời: máy lạnh."},
            {"còn đèn nào đang bật không", "Đang bật 1 cái: đèn bếp."}, {"tắt hết đèn chưa", "Đang bật 1 cái: đèn bếp."},
            {"kiểm tra thiết bị trong nhà", "Trong nhà có 6 thiết bị. Đang bật: quạt phòng ngủ, đèn bếp và ổ cắm tivi. Đang tắt: đèn phòng khách và bình nóng lạnh. 1 cái không trả lời: máy lạnh."},
        };
        for (String[] x : q) { Control.Query k = Control.query(x[0], home); eq("hỏi: " + x[0], x[1], k == null ? null : Control.tell(k)); }
        for (String t : new String[]{"nhạc đang bật hay tắt", "hôm nay thế nào", "bạn khỏe không", "quạt là gì", "trời mưa chưa", "ăn cơm chưa", "bluetooth bật chưa", "có gì mới không"}) eq("không phải hỏi thiết bị: " + t, true, Control.query(t, home) == null);

        // ---- tìm nhạc theo lời, thời tiết, tin nhắn
        String[][] c = {
            {"tìm bài hát có câu em ơi lên phố", "LYRIC:em ơi lên phố"}, {"mở bài có lời là anh đã từng nghĩ chúng ta", "LYRIC:anh đã từng nghĩ chúng ta"}, {"bài hát nào có câu một bước yêu vạn dặm đau", "LYRIC:một bước yêu vạn dặm đau"},
            {"tìm nhạc theo lời đừng hỏi em vì sao", "LYRIC:đừng hỏi em vì sao"}, {"cho tôi nghe bài mà có đoạn ngày mai em đi", "LYRIC:ngày mai em đi"}, {"tìm bài hát có câu nơi này có anh là bài gì", "LYRIC:nơi này có anh"},
            {"tắt đài đi", "STOP"}, {"dừng bài này", "STOP"}, {"tắt radio", "STOP"},
            {"mở bài lời yêu thương", "PLAY:lời yêu thương"}, {"mở bài câu hứa", "PLAY:câu hứa"},
            {"lưu thời tiết ở Đà Nẵng", "WEATHER=100::đà nẵng"}, {"đặt nơi xem thời tiết là tỉnh Nghệ An nhé", "WEATHER=100::nghệ an"}, {"đổi thời tiết sang Cần Thơ đi", "WEATHER=100::cần thơ"}, {"ngày kia có mưa không", "WEATHER=2:rain:"},
            {"tìm kiếm nâng cao cấu hình chiếc điện thoại samsung galaxy s26 ultra", "SEARCH:cấu hình chiếc điện thoại samsung galaxy s26 ultra"}, {"lên mạng tìm giúp tôi giá iphone 18", "SEARCH:giá iphone 18"},
        };
        for (String[] x : c) eq(x[0], x[1], Tests.cmd(x[0]));
        eq("thứ bảy trời thế nào", true, Tests.cmd("thứ bảy trời thế nào").matches("WEATHER=[0-6]::"));
        String[][] m = {
            {"nhắn cho người phát hành: loa mở nhạc bị lỗi", "send: loa mở nhạc bị lỗi"}, {"Nhắn tin cho chủ app là cho mình xin key", "send: cho mình xin key"}, {"gửi tin nhắn cho admin loa không nhận wifi.", "send: loa không nhận wifi"}, {"đọc tin nhắn", "read"}, {"có tin nhắn mới không", "read"},
            {"nhắn cho Tú là đã có key mới", "to Tú: đã có key mới"}, {"nhắn cho tất cả là có bản mới", "all: có bản mới"}, {"trả lời là mình xem ngay", "reply: mình xem ngay"}, {"hôm nay có tin tức gì", null}, {"gửi tiền cho mẹ", null},
        };
        for (String[] x : m) { Inbox.Say s = Inbox.parse(x[0]); eq("tin nhắn: " + x[0], x[1], s == null ? null : s.toString()); }

        eq("tên cũ vẫn có tọa độ", "Bình Dương|10.98|106.652|TP. Hồ Chí Minh", String.join("|", Weather.place("tỉnh Bình Dương")));
        eq("Sài Gòn", "TP. Hồ Chí Minh", Weather.place("Sài Gòn")[0]);
        eq("Ninh Bình không nhầm xóm ở Đà Nẵng", "20.253", Weather.place("ninh binh")[1]);
        eq("đủ 63 tỉnh thành", 63, Weather.PLACES.length);
        for (String p : Weather.PLACES) { String[] f = p.split("\\|", -1); double la = Double.parseDouble(f[1]), lo = Double.parseDouble(f[2]); if (la < 8.5 || la > 23.5 || lo < 102 || lo > 110 || !f[3].isEmpty() && Weather.place(f[3]) == null) eq("tọa độ " + p, "trong Việt Nam", "sai"); }

        // ---- tìm trên mạng
        String bing = "<ol><li class=\"b_algo\"><h2><a href=\"https://www.bing.com/ck/a?!&amp;u=a1aHR0cHM6Ly9leGFtcGxlLmNvbS9zMjY&amp;ntb=1\">Samsung Galaxy S26 Ultra: cấu hình</a></h2><p>12 thg 3, 2026 · Màn hình 6,9 inch, pin 5000 mAh</p></li><li class=\"b_algo\"><h2><a href=\"https://nhadat.vn/1\">Mua bán nhà đất</a></h2><p>Giá rẻ</p></li></ol>";
        List<WebSearch.Hit> h = WebSearch.parseBing(bing, 5);
        eq("Bing: số kết quả", 2, h.size());
        eq("Bing: link thật", "https://example.com/s26", h.get(0).url);
        eq("Bing: bỏ ngày ở đầu", "Màn hình 6,9 inch, pin 5000 mAh", h.get(0).snippet);
        eq("bỏ kết quả lạc đề", 1, WebSearch.relevant("cấu hình samsung galaxy s26 ultra", h).size());
        eq("sửa tên hay viết sai", "cấu hình điện thoại samsung galaxy s26 ultra", WebSearch.tidy("nâng cáo cấu hình chiếc đt samsum galaxy s26 utral"));
        eq("đổi sang tiếng Anh", "samsung galaxy s26 ultra specs", WebSearch.english("cấu hình chiếc điện thoại samsung galaxy s26 ultra")); eq("còn chữ Việt thì thôi", null, WebSearch.english("giá vàng hôm nay"));
        String page = "<html><head><title>x</title></head><nav>Trang chủ Samsung Galaxy S26 Ultra menu dài dài</nav><script>var samsung='galaxy s26 ultra 1'</script><p>Samsung Galaxy S26 Ultra có màn hình 6,9 inch, chip Snapdragon 8 Elite Gen 5.</p><p>Đăng ký nhận tin Samsung Galaxy S26 Ultra qua email số 1</p><table><tr><td>Pin</td><td>5000 mAh, sạc 60 W, dùng được hai ngày</td></tr></table><p>Bài này chẳng liên quan gì tới điện thoại cả.</p></html>";
        String ex = WebSearch.extract(page, "samsung galaxy s26 ultra", 400);
        eq("lấy đúng đoạn trong trang", true, ex.contains("6,9 inch") && !ex.contains("menu") && !ex.contains("email") && !ex.contains("var "));

        List<WebSearch.Hit> ly = new ArrayList<>();
        ly.add(new WebSearch.Hit("Phố xá đông vui", "đi chơi phố", "https://bao.vn/1"));
        ly.add(new WebSearch.Hit("Lời bài hát Em Ơi Lên Phố - Minh Vương M4U | Kèm hợp âm", "Em ơi lên phố, anh đưa em đi khắp nơi", "https://loinhac.vn/em-oi-len-pho"));
        eq("tên bài từ trang lời nhạc", "Em Ơi Lên Phố Minh Vương M4U", Music.songFromHits("em ơi lên phố", ly));
        eq("không khớp câu hát thì không đoán", null, Music.songFromHits("chiếc lá cuối cùng rơi xuống", ly));

        // ---- câu báo khi làm xong
        Music.Item it = new Music.Item("CHÚNG TA CỦA HIỆN TẠI - SƠN TÙNG M-TP | OFFICIAL MUSIC VIDEO", "yt:abcdefghijk", null);
        eq("báo đã mở bài", true, Done.song(it, "chúng ta của hiện tại").startsWith("Mình đã mở bài chúng ta của hiện tại trên YouTube cho bạn rồi nhé. "));
        eq("tên bài đọc gọn", "chúng ta của hiện tại, sơn tùng m tp", Done.title(it, null));
        eq("ngủ kèm nhạc", "music [mở nhạc nhẹ nhàng]", Tests.sl("bật chế độ ngủ và mở nhạc nhẹ nhàng"));
        eq("ngủ kèm bài hát, có giờ", "music [mở bài lạc trôi] 30p", Tests.sl("loa ơi bật chế độ đi ngủ 30 phút rồi mở bài lạc trôi"));
        eq("ngủ kèm nhạc trống", "music [bật nhạc]", Tests.sl("bật chế độ đi ngủ và bật nhạc"));
        eq("nhạc trước, ngủ sau", "music [mở nhạc trịnh]", Tests.sl("mở nhạc trịnh rồi bật chế độ ngủ"));
        eq("ngủ kèm đài", "music [mở đài vov1]", Tests.sl("đi ngủ và mở đài vov1"));
        eq("ngủ với tiếng mưa như cũ", "mode rain", Tests.sl("bật chế độ ngủ với tiếng mưa"));
        eq("chỉ ngủ", "mode", Tests.sl("bật chế độ đi ngủ"));
        eq("bài hát thường", null, Tests.sl("mở bài đi ngủ"));
        eq("nhạc ngủ", null, Tests.sl("mở nhạc cho bé đi ngủ"));
        eq("chúc trong giờ ngủ", "Mình đã mở bài Lạc trôi cho bạn rồi nhé. Loa tự tắt sau 1 tiếng. Chúc bạn ngủ ngon!", Done.night("Mình đã mở bài Lạc trôi cho bạn rồi nhé. Nghe nhạc cho yêu đời nhé!", ", tự tắt sau 1 tiếng"));
        eq("chúc trong giờ ngủ, nhạc", "Mình đã mở nhạc cho bạn rồi nhé, bắt đầu là bài A. Chúc bạn ngủ ngon!", Done.night("Mình đã mở nhạc cho bạn rồi nhé, bắt đầu là bài A. Mời bạn thưởng thức!", ""));
        eq("báo mở đài", true, Done.radio(new Music.Item("Radio VOV1", "radio: vov1", "x")).startsWith("Mình đã mở đài VOV1 cho bạn rồi nhé. "));

        // ---- công cụ cho Xiaozhi
        final String[] got = {""};
        Tools.Do run = new Tools.Do() { @Override public String run(String n, JSONObject a) throws Exception { got[0] = n + a; if (n.endsWith("search")) throw new Exception("mất mạng"); return "ok"; } };
        JSONObject r = Tools.handle(new JSONObject("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\",\"params\":{\"protocolVersion\":\"2024-11-05\"}}"), "2.30", run);
        eq("mcp: chào", "2024-11-05", r.getJSONObject("result").getString("protocolVersion"));
        r = Tools.handle(new JSONObject("{\"jsonrpc\":\"2.0\",\"id\":\"a\",\"method\":\"tools/list\",\"params\":{\"cursor\":\"\"}}"), "2.30", run);
        eq("mcp: giữ kiểu id", "a", r.get("id"));
        eq("mcp: danh sách vừa một gói", true, r.toString().getBytes("UTF-8").length < 8000 && r.getJSONObject("result").getJSONArray("tools").length() == 11);
        r = Tools.handle(new JSONObject("{\"jsonrpc\":\"2.0\",\"id\":3,\"method\":\"tools/call\",\"params\":{\"name\":\"self.home.control\",\"arguments\":{\"device\":\"quạt\",\"on\":true}}}"), "2.30", run);
        eq("mcp: gọi việc", "ok", r.getJSONObject("result").getJSONArray("content").getJSONObject(0).getString("text"));
        eq("mcp: đúng việc", true, got[0].startsWith("self.home.control"));
        eq("mcp: lỗi thì báo lại", true, Tools.handle(new JSONObject("{\"id\":4,\"method\":\"tools/call\",\"params\":{\"name\":\"self.web.search\",\"arguments\":{\"query\":\"x\"}}}"), "", run).getJSONObject("result").getBoolean("isError"));
        eq("mcp: thiếu tham số", -32602, Tools.handle(new JSONObject("{\"id\":5,\"method\":\"tools/call\",\"params\":{\"name\":\"self.home.control\",\"arguments\":{}}}"), "", run).getJSONObject("error").getInt("code"));
        eq("mcp: thông báo thì im", null, Tools.handle(new JSONObject("{\"method\":\"notifications/initialized\"}"), "", run));

        // ---- 2.43: nhường trợ lý nói, nhưng số liệu phải đúng của loa
        Xiaozhi.Act time = new Xiaozhi.Act(false, 2), sky = new Xiaozhi.Act(false, 3, "self.weather.get");
        eq("chưa có số liệu mà nói số = tự đoán", false, Xiaozhi.agrees(sky, "Hà Nội hôm nay 25 độ."));
        time.end("Bây giờ là 15 giờ 20 phút. Hãy đọc lại cho người dùng, giữ nguyên các con số.", null);
        sky.end("Hà Nội hôm nay nhiều mây, 18 đến 24 độ. Hãy đọc lại cho người dùng, giữ nguyên các con số.", null);
        eq("giờ đúng", true, Xiaozhi.agrees(time, "Bây giờ là 3 giờ 20 phút chiều nhé!"));
        eq("giờ sai", false, Xiaozhi.agrees(time, "Bây giờ là 8 giờ 20 phút."));
        eq("giờ bằng chữ thì cho qua", true, Xiaozhi.agrees(time, "Ba giờ hai mươi rồi nha."));
        eq("thời tiết đúng", true, Xiaozhi.agrees(sky, "Hôm nay từ 18 tới 24 độ, nhiều mây."));
        eq("thời tiết bịa", false, Xiaozhi.agrees(sky, "Hôm nay 32 độ, nắng đẹp."));
        eq("thời tiết nói chung chung", false, Xiaozhi.agrees(sky, "Hôm nay trời nắng rất đẹp, bạn nên ra ngoài đi dạo cho khỏe nhé."));
        eq("câu đệm", true, Xiaozhi.agrees(sky, "Để mình xem nhé."));
        eq("chỉ báo việc thì nói gì cũng được", true, Xiaozhi.agrees(new Xiaozhi.Act(true), "Mình mở 100 bài rồi."));
        eq("bỏ lời dặn trợ lý", "Bây giờ là 15 giờ 20 phút.", Xiaozhi.plain(time.result));
        eq("không có lời dặn", "Hãy vui lên nhé", Xiaozhi.plain("Hãy vui lên nhé"));
        eq("công cụ cùng việc", true, sky.fits("self.weather.get") && sky.fits("self.info.get") && !sky.fits("self.music.play") && !sky.fits("self.home.control"));
        for (String t : new String[]{"self.music.play", "self.music.play.", "Self. Music. Play", "self music play", "<tool_call>", "{\"name\":\"self.home.control\",\"arguments\":{}}"}) eq("đọc tên công cụ: " + t, true, Xiaozhi.LEAK.matcher(t).find());
        for (String t : new String[]{"Mình mở nhạc rồi nhé.", "Bài Myself của Bada", "Bài Be yourself hay lắm"}) eq("câu thường: " + t, false, Xiaozhi.LEAK.matcher(t).find());
        JSONObject lk = Xiaozhi.leaked("self.music.play(query=\"lạc trôi\")");
        eq("đọc cả tên bài", "self.music.play|lạc trôi", lk.getString("name") + "|" + lk.getJSONObject("arguments").optString("query"));
        eq("đủ để làm giúp", null, Tools.missing(lk));
        lk = Xiaozhi.leaked("{\"name\": \"self.home.control\", \"arguments\": {\"device\": \"quạt\", \"on\": true}}");
        eq("dạng JSON", "quạt|true", lk.getJSONObject("arguments").optString("device") + "|" + lk.getJSONObject("arguments").opt("on"));
        eq("thiếu tên bài", "query", Tools.missing(Xiaozhi.leaked("self.music.play.")));
        eq("công cụ lạ", "name", Tools.missing(Xiaozhi.leaked("self.camera.take_photo")));

        // ---- 2.44: Groq hết lượt
        eq("đợi phút giây", 864000L, Stt.retry("Limit 100, Used 100. Please try again in 14m24s. Need more tokens?"));
        eq("đợi có giờ", 3723500L, Stt.retry("try again in 1h2m3.5s"));
        eq("đợi ít hơn một giây", 1000L, Stt.retry("try again in 320ms. Visit"));
        eq("đợi giây lẻ", 7660L, Stt.retry("Please try again in 7.66s."));
        eq("không nói đợi bao lâu", 60000L, Stt.retry("quota"));
        eq("model thay thế", "whisper-large-v3-turbo,whisper-large-v3", String.join(",", Stt.models("https://api.groq.com/openai/v1/audio/transcriptions", "whisper-large-v3-turbo")));
        eq("dịch vụ khác thì giữ nguyên", 1, Stt.models("https://api.openai.com/v1/audio/transcriptions", "whisper-large-v3-turbo").length);
        eq("đọc thời gian đợi", "khoảng 15 phút|khoảng 2 tiếng|khoảng 1 phút", Stt.Quota.left(864000) + "|" + Stt.Quota.left(7200000) + "|" + Stt.Quota.left(900));

        // ---- 2.45: Cloudflare, Gemini
        eq("gemini hết lượt ngày", true, Stt.daily("{\"error\":{\"code\":429,\"details\":[{\"quotaId\":\"GenerateRequestsPerDayPerProjectPerModel-FreeTier\"}]}}"));
        eq("gọi dồn theo phút", false, Stt.daily("Rate limit reached on requests per minute (RPM): Limit 20"));
        eq("cloudflare hết lượt ngày", true, Stt.daily("{\"errors\":[{\"message\":\"you have used up your daily free allocation of 10,000 neurons\",\"code\":4006}]}"));
        eq("gemini đợi", 34000L, Stt.retry("{\"retryDelay\": \"34s\"}"));
        eq("gemini đợi trong câu", 34070L, Stt.retry("Please retry in 34.07s."));
        eq("cloudflare hết lượt, mã theo tài liệu", true, Stt.daily("{\"errors\":[{\"code\":3036,\"message\":\"Account limited\"}]}"));
        eq("mã tài khoản", "0123456789abcdef0123456789abcdef", Stt.account(" https://dash.cloudflare.com/0123456789ABCDEF0123456789abcdef/ai "));
        eq("không phải mã tài khoản", "", Stt.account("abc"));
        eq("chữ cloudflare", "Mở nhạc", Stt.text("cf", new JSONObject("{\"result\":{\"text\":\" Mở nhạc \",\"word_count\":2},\"success\":true}")));
        eq("chữ gemini", "Mở nhạc đi.", Stt.text("gem", new JSONObject("{\"steps\":[{\"type\":\"user_input\",\"content\":[{\"type\":\"text\",\"text\":\"x\"}]},{\"type\":\"model_output\",\"content\":[{\"type\":\"text\",\"text\":\"Mở nhạc \"},{\"type\":\"text\",\"text\":\"đi.\\n\"}]}]}")));
        eq("lỗi cloudflare đọc được", "STT lỗi 401 (khóa sai hoặc chưa được cấp quyền): Authentication error", Stt.why(new Stt.Route("cf", "m"), 401, "{\"success\":false,\"errors\":[{\"code\":10000,\"message\":\"Authentication error\"}]}"));
        eq("lỗi gemini đọc được", "STT lỗi 400 (khóa sai hoặc chưa được cấp quyền): API key not valid.", Stt.why(new Stt.Route("gem", "m"), 400, "[{\"error\":{\"code\":400,\"message\":\"API key not valid.\"}}]"));

        // ---- hộp thư
        java.io.File f = java.io.File.createTempFile("hop", ".json"); f.delete();
        final List<String> said = new ArrayList<>(); final boolean[] free = {true}, own = {false};
        Inbox.Env env = new Inbox.Env() {
            @Override public String code() { return own[0] ? "R1-9VCR-30J8" : "R1-AAAA-BBBB"; } @Override public boolean owner() { return own[0]; } @Override public boolean allowed() { return true; } @Override public String key(String t) { return t.endsWith("CU") ? null : "đã nhận " + t; }
            @Override public boolean tell(String t) { if (!free[0]) return false; said.add(t); return true; }
        };
        Inbox b = new Inbox(f, env);
        eq("mã hộp thư đủ dài", 40, b.token().length());
        b.take(new JSONObject("{\"ok\":true,\"tin\":[],\"cuoi\":7}"), true);
        eq("mở hộp lần đầu không đọc thư cũ", 0, said.size());
        free[0] = false;
        b.take(new JSONObject("{\"tin\":[{\"i\":8,\"l\":1,\"tu\":\"chu\",\"den\":\"R1-AAAA-BBBB\",\"x\":\"Chào bạn\"},{\"i\":9,\"l\":2,\"tu\":\"R1-AAAA-BBBB\",\"den\":\"chu\",\"x\":\"của mình\"}],\"cuoi\":9}"), false);
        eq("loa bận thì để dành", 0, said.size()); eq("đếm tin chưa đọc", 1, b.unread());
        free[0] = true; b.take(new JSONObject("{\"tin\":[],\"cuoi\":9}"), false);
        eq("rảnh thì đọc", "[Bạn có tin nhắn từ người phát hành: Chào bạn.]", said.toString());
        b.take(new JSONObject("{\"tin\":[{\"i\":8,\"l\":1,\"tu\":\"chu\",\"den\":\"*\",\"x\":\"cũ\"}],\"cuoi\":9}"), false);
        eq("tin đã có thì bỏ qua", 2, b.json().getJSONArray("list").length());
        b.read(); eq("đã đọc", 0, b.unread());
        eq("nhớ sau khi tắt loa", b.token(), new Inbox(f, env).token());
        said.clear(); b.take(new JSONObject("{\"tin\":[{\"i\":10,\"l\":3,\"tu\":\"chu\",\"den\":\"R1-AAAA-BBBB\",\"x\":\"KEY: ABC\"},{\"i\":11,\"l\":3,\"tu\":\"chu\",\"den\":\"R1-AAAA-BBBB\",\"x\":\"KEY: CU\"},{\"i\":12,\"l\":3,\"tu\":\"chu\",\"den\":\"*\",\"x\":\"KEY: chung\"}],\"cuoi\":12}"), false);
        eq("key gửi thẳng: tự nhận, không đọc dãy key", "[đã nhận KEY: ABC Bạn có tin nhắn từ người phát hành: KEY: chung.]", said.toString());
        eq("trả lời được khi có thư", true, b.fits(Inbox.parse("trả lời là cảm ơn")));
        eq("loa thường không nhắn cho loa khác", false, b.fits(Inbox.parse("nhắn cho Tú là chào")));
        f.delete(); own[0] = true; said.clear(); b = new Inbox(f, env);
        eq("loa chủ chưa đăng ký: như loa thường", false, b.json().getBoolean("owner"));
        b.take(new JSONObject("{\"tin\":[],\"cuoi\":0,\"gio\":1000,\"ten\":{\"R1-AAAA-BBBB\":\"Tú\"},\"moi\":[]}"), true);
        b.take(new JSONObject("{\"tin\":[{\"i\":1,\"l\":1,\"tu\":\"R1-AAAA-BBBB\",\"den\":\"chu\",\"x\":\"Xin key\"}],\"cuoi\":1,\"gio\":2000,\"ten\":{\"R1-AAAA-BBBB\":\"Tú\"},\"moi\":[{\"c\":\"R1-CCCC-1234\",\"f\":1500,\"v\":\"2.30\"}]}"), false);
        eq("chủ app: tên người nhắn, loa mới", "[Tú nhắn: Xin key. Có loa mới dùng app, mã đuôi 1 2 3 4, bản 2 chấm 30.]", said.toString());
        said.clear(); b.take(new JSONObject("{\"tin\":[{\"i\":2,\"l\":1,\"tu\":\"chu\",\"den\":\"R1-9VCR-30J8\",\"x\":\"Chào bạn hiền\"},{\"i\":3,\"l\":1,\"tu\":\"chu\",\"den\":\"R1-AAAA-BBBB\",\"x\":\"cho Tú\"}],\"cuoi\":3,\"ten\":{\"R1-AAAA-BBBB\":\"Tú\"}}"), false);
        eq("web nhắn riêng cho loa chủ thì đọc, nhắn cho loa khác thì không", "[Người phát hành nhắn: Chào bạn hiền.]", said.toString());
        eq("chủ app nhắn theo tên", true, b.fits(Inbox.parse("nhắn cho tú là có rồi")));
        f.delete();

        // ---- bản thu ADPCM
        int n = Ambient.RATE * 2; short[] pcm = new short[n];
        for (int i = 0; i < n; i++) pcm[i] = (short) (9000 * Math.sin(2 * Math.PI * 440 * i / Ambient.RATE) + 3000 * Math.sin(2 * Math.PI * 1500 * i / Ambient.RATE));
        byte[] x = encode(pcm);
        eq("bản thu: đọc được", true, Tapes.valid(x)); eq("bản thu: số mẫu", n, Tapes.samples(x));
        Tapes.Tape t = new Tapes.Tape(x, false);
        double err = 0, sig = 0; float[] first = new float[200];
        for (int i = 0; i < n; i++) { float v = t.next(); if (i < 200) first[i] = v; double e = v * 32768 - pcm[i]; err += e * e; sig += (double) pcm[i] * pcm[i]; }
        eq("bản thu: nhiễu dưới −25 dB", true, 10 * Math.log10(sig / err) > 25);
        boolean same = true; for (int i = 0; i < 200; i++) if (t.next() != first[i]) same = false;
        eq("bản thu: hết vòng thì quay về đầu, khớp từng mẫu", true, same);
        // tải về, kiểm tra mã, đang phát thì chuyển êm sang bản thu
        final byte[] file = x; java.io.File dir = java.nio.file.Files.createTempDirectory("thu").toFile(); String old = Tapes.SHA.get("rain");
        com.sun.net.httpserver.HttpServer hs = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        hs.createContext("/", new com.sun.net.httpserver.HttpHandler() { @Override public void handle(com.sun.net.httpserver.HttpExchange e) throws java.io.IOException { e.sendResponseHeaders(200, file.length); e.getResponseBody().write(file); e.close(); } });
        hs.start(); System.setProperty("r1.thu", "http://127.0.0.1:" + hs.getAddress().getPort() + "/");
        try {
            java.io.File one = new java.io.File(dir, "goc"); java.nio.file.Files.write(one.toPath(), file); String sum = Updater.sha256(one); one.delete();
            Tapes.init(dir, new Tapes.Env() { @Override public okhttp3.OkHttpClient http() { return new okhttp3.OkHttpClient.Builder().proxy(java.net.Proxy.NO_PROXY).build(); } });
            final Ambient.Mix mix = new Ambient.Mix(); mix.set("rain", 60); short[] buf = new short[3200];
            final java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
            Tapes.fetch("rain", new Tapes.Ready() { @Override public void run(String id) { done.countDown(); } });
            eq("file sai mã thì không nhận", false, done.await(1500, java.util.concurrent.TimeUnit.MILLISECONDS)); eq("không để lại file hỏng", 0, dir.list().length);
            Tapes.SHA.put("rain", sum); Tapes.SHA.put("roof", sum);
            Tapes.fetch("roof", new Tapes.Ready() { @Override public void run(String id) { mix.renew("rain"); done.countDown(); } });
            eq("tải xong", true, done.await(5, java.util.concurrent.TimeUnit.SECONDS)); eq("lần sau có sẵn trong máy", true, Tapes.get("roof") != null);
            java.nio.file.Files.copy(new java.io.File(dir, "roof.xad").toPath(), new java.io.File(dir, "rain.xad").toPath());
            for (int i = 0; i < 10; i++) mix.fill(buf, buf.length); mix.renew("rain"); int jump = 0, last = buf[buf.length - 1];
            for (int i = 0; i < 40; i++) { mix.fill(buf, buf.length); for (short v : buf) { jump = Math.max(jump, Math.abs(v - last)); last = v; } }
            eq("chuyển sang bản thu không có tiếng lụp bụp", true, jump < 9000);
        } finally { hs.stop(0); Tapes.SHA.put("rain", old); Tapes.init(null, null); Tapes.drop(); System.clearProperty("r1.thu"); }
        for (String id : Tapes.SHA.keySet()) if (Ambient.sound(id) == null || !Tapes.SHA.get(id).matches("[0-9a-f]{64}")) eq("bản thu " + id, "có trong Ambient", "lạ");
    }

    /** Mã hóa như tools/nhac/thu.py. */
    static byte[] encode(short[] p) {
        byte[] o = new byte[8 + (p.length + 1) / 2];
        o[0] = 'X'; o[1] = 'A'; o[2] = 'D'; o[3] = '1';
        for (int i = 0; i < 4; i++) o[4 + i] = (byte) (p.length >> 24 - 8 * i);
        int pred = 0, idx = 0;
        for (int i = 0; i < p.length; i++) {
            int s = Tapes.STEP[idx], d = p[i] - pred, c = 0;
            if (d < 0) { c = 8; d = -d; }
            int v = s >> 3;
            if (d >= s) { c |= 4; d -= s; v += s; }
            if (d >= s >> 1) { c |= 2; d -= s >> 1; v += s >> 1; }
            if (d >= s >> 2) { c |= 1; v += s >> 2; }
            pred = Math.max(-32768, Math.min(32767, (c & 8) != 0 ? pred - v : pred + v));
            idx = Math.max(0, Math.min(88, idx + Tapes.MOVE[c & 7]));
            o[8 + (i >> 1)] |= c << ((i & 1) << 2);
        }
        return o;
    }
}
