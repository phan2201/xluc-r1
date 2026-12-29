package vn.r1.troly;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Nhận lệnh điều khiển nói ngắn ("to lên", "dừng", "âm lượng 50"...) và từ đánh thức.
 * So khớp CÓ DẤU để không nhầm "nhớ lại" với "nhỏ lại"; chỉ nhận câu ngắn để không nhầm câu hỏi.
 */
public final class Commands {
    public enum Type { STOP, VOLUME_SET, VOLUME_UP, VOLUME_DOWN, VOLUME_GET, RESET, MUSIC, PLAY, NEXT, RADIO, LIGHT, MODE, TIMER, FAV, WEATHER, INFO, BT, PLIST, SEARCH, AMBIENT, CAL, LYRIC, MAIL }

    public static final class Cmd {
        public final Type type; public final int value; public final String query;
        Cmd(Type t, int v) { this(t, v, null); }
        Cmd(Type t, int v, String q) { type = t; value = v; query = q; }
        @Override public String toString() {
            return type + (type == Type.VOLUME_SET || type == Type.FAV || type == Type.WEATHER || type == Type.BT
                    || type == Type.PLIST || (type == Type.INFO || type == Type.SEARCH) && value != 0 ? "=" + value : "")
                    + (query != null && type != Type.TIMER ? ":" + query : "");
        }
    }

    /** Chữ thường, dựng sẵn dấu (NFC), bỏ dấu câu. */
    static String norm(String s) {
        String n = Normalizer.normalize(s, Normalizer.Form.NFC).toLowerCase(new Locale("vi"));
        return n.replaceAll("[^\\p{L}\\p{N}% ]", " ").replaceAll("\\s+", " ").trim();
    }

    /** Bỏ dấu tiếng Việt (dùng cho từ đánh thức). */
    static String plain(String s) {
        String n = Normalizer.normalize(s.toLowerCase(Locale.US), Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        return n.replace('đ', 'd').replaceAll("[^a-z0-9 ]", " ").replaceAll("\\s+", " ").trim();
    }

    private static final String POLITE = "(?:(?:hãy|làm ơn|bạn|loa|cho tôi|cho mình|cho em|giúp tôi|giúp mình) )*";
    private static final String TAIL = "(?: (?:lại|nhạc|đi|nhé|nha|ngay|giúp tôi|giùm|với|một chút|chút|thêm|nữa|lên|nào))*";
    private static final Pattern STOP = Pattern.compile("^" + POLITE
            + "(?:dừng|dừng lại|tạm dừng|ngừng|ngừng lại|tắt|tắt nhạc|tắt đi|im|im lặng|im đi|thôi|stop|dừng nhạc|ngừng phát nhạc|dừng phát nhạc|(?:tắt|dừng|ngừng)(?: phát)? (?:cái )?(?:đài|radio|bài hát|bài|bài nhạc|truyện|podcast)(?: (?:này|đang phát))?)"
            + TAIL + "$");
    private static final String[] RESET = {"cuộc trò chuyện mới", "xóa lịch sử", "xoá lịch sử", "bắt đầu lại từ đầu"};
    /** Mở đầu câu yêu cầu nghe: "mở", "cho tôi nghe", "tôi muốn nghe", "mở cho mình"... */
    private static final String WANT = "(?:(?:tôi|mình|em|tớ|con|bé|anh|chị) )?(?:muốn |thích )?";
    private static final String TO_ME = "(?: cho (?:tôi|mình|em|tớ|con|bé|cả nhà|anh|chị|mọi người)(?: nghe)?)?";
    private static final String VERB = "(?:mở|phát|bật|nghe|cho nghe|play|mở cho nghe)";
    private static final String END = "(?: (?:đi|nhé|nha|nào|với|giùm|giúp|giúp tôi|giúp mình|ngay|luôn|thử|xem|cho tôi nghe|cho mình nghe|nghe))*";
    private static final Pattern MUSIC = Pattern.compile("^" + POLITE + WANT + "(?:mở|bật|phát|nghe|cho nghe)" + TO_ME
            + " (?:(?:một |vài )?(?:bài nhạc|bài hát|bài|ca khúc|nhạc)(?: (?:gì đó|nào đó|bất kỳ|hay|vui|nhẹ nhàng|thư giãn))?|(radio|đài|đài phát thanh))" + TO_ME + TAIL + END + "$");
    private static final String SRC = "(?: (?:trên|ở|bằng|từ) (?:youtube|you tube|zing mp3|zingmp3|zing))?";
    // "mở bài Mùa đông chưa bao giờ tới", "phát nhạc của Sơn Tùng", "cho tôi nghe bài hát X trên YouTube"
    private static final Pattern PLAY = Pattern.compile("^" + POLITE + WANT + VERB + TO_ME
            + " (?:bài hát|bài nhạc|bài|ca khúc|bản nhạc|nhạc của|album|playlist|danh sách phát|nhạc) (.+?)" + SRC + END + "$");
    // "mở Lạc trôi", "cho tôi nghe Hãy trao cho anh" — không có chữ "bài": chỉ nhận khi tên không phải đồ vật / chức năng
    private static final Pattern PLAY_BARE = Pattern.compile("^" + POLITE + "(?:(?:(?:tôi|mình|em|tớ|con|bé|anh|chị) )?(?:muốn|thích) (?:nghe|mở|phát)"
            + "|(?:mở|phát|play)" + TO_ME + "|cho (?:tôi|mình|em|tớ|con|bé|cả nhà) nghe|cho nghe) (.+?)" + SRC + END + "$");
    private static final Pattern NOT_SONG = Pattern.compile("^(?:đèn|cửa|quạt|ti vi|tivi|tv|điều hòa|máy|wifi|wi fi|bluetooth|âm lượng|loa|tiếng|"
            + "to|nhỏ|lớn|radio|đài|kênh|youtube|app|ứng dụng|chế độ|camera|mic|micro|báo thức|hẹn giờ|lịch|nhạc|bài|"
            + "giúp|cho|đi|nào|lại|ra|vào|lên|xem|thử|khóa|file|trang|web|rộng|đầu|màn|lòng|mang|mắt|miệng|sách|vở|hộp|tài khoản|"
            + "triển|biểu|hiện|âm|sóng|minh|điện|sốt|huy|hành|động|thanh|nói|thấy|tin|nước|lửa|gas|ga|bếp)(?: |$)");
    // "mở Lạc trôi trên YouTube"
    private static final Pattern PLAY_SRC = Pattern.compile("^" + POLITE
            + "(?:mở|phát|bật|nghe) (.+?) (?:trên|ở|từ) (?:youtube|you tube|zing mp3|zingmp3|zing)(?: (?:đi|nhé|nha))*$");
    // "mở đài VOV giao thông", "nghe radio VOH", "bật kênh VOV1"
    private static final Pattern RADIO = Pattern.compile("^" + POLITE
            + "(?:mở|bật|nghe|phát|cho nghe)(?: cho (?:tôi|mình|em|tớ|con|bé) nghe)? (?:đài phát thanh|đài radio|radio|đài|kênh radio|kênh) (.+?)(?: (?:đi|nhé|nha|nào))*$");
    private static final Pattern LIGHT = Pattern.compile("^" + POLITE + "(?:(?:bật|mở|tắt|đổi|chuyển|cho|để|làm|chỉnh)(?: (?:đèn|màu))*(?: (?:sang|thành|qua))? )?(?:cái )?(?:đèn|màu đèn)(?: .*)?$");
    private static final Pattern NEXT = Pattern.compile("^" + POLITE
            + "(?:bài tiếp theo|bài tiếp|bài sau|chuyển bài|qua bài|bài khác|next|đổi bài)" + TAIL + "$");
    /** "mở nhạc gì cho bé ngủ", "phát bài nào hay không": là câu hỏi, không phải tên bài. */
    private static boolean questiony(String q) {
        String p = " " + q + " ";
        return p.contains(" gì ") || p.contains(" nào ") || p.endsWith(" không ") || p.endsWith(" chưa ") || p.endsWith(" sao ");
    }

    private static boolean hasPhrase(String n, String[] list) {
        String padded = " " + n + " ";
        for (String p : list) if (padded.contains(" " + p + " ")) return true;
        return false;
    }

    /**
     * Tên đài chuẩn từ cách nói / cách máy nhận dạng viết ra: "vê ô vê một", "VOV 3", "đài giao thông",
     * "đài âm nhạc", "vê ô hát"... Trả về null nếu không nhận ra đài nào quen thuộc.
     */
    public static String radioName(String q) {
        String p = " " + plain(q) + " ";
        p = p.replaceAll(" (?:ve o ve|vo o vo|vo ve|ve o v|v o v|vo v|vov) ", " vov ").replaceAll(" (?:ve o hat|vo o hat|v o h|vo h|voh) ", " voh ");
        p = p.replaceAll(" vov (?:1|mot) ", " vov1 ").replaceAll(" vov (?:2|hai) ", " vov2 ").replaceAll(" vov (?:3|ba) ", " vov3 ")
             .replaceAll(" vov (?:4|bon|tu) ", " vov4 ").replaceAll(" vov (?:5|nam) ", " vov5 ");
        if (p.contains(" giao thong ")) {
            return p.matches(".* (?:hcm|tphcm|tp|ho chi minh|sai gon|thanh pho|mien nam|phia nam) .*") ? "VOV Giao thong HCM" : "VOV Giao thong Ha Noi";
        }
        if (p.contains(" voh ")) return "VOH";
        if (p.contains(" vov1 ") || p.contains(" thoi su ") || p.contains(" tieng noi viet nam ")) return "VOV1";
        if (p.contains(" vov2 ") || p.contains(" van hoa ") || p.contains(" xa hoi ")) return "VOV2";
        if (p.contains(" vov3 ") || p.contains(" am nhac ") || p.contains(" ca nhac ")) return "VOV3";
        if (p.contains(" vov4 ") || p.contains(" dan toc ")) return "VOV4";
        if (p.contains(" vov5 ") || p.contains(" doi ngoai ")) return "VOV5";
        if (p.contains(" vov ")) return "VOV1";
        return null;
    }

    // "mở VOV giao thông", "nghe vê ô vê một", "bật VOH" — không có chữ "đài": nhận nếu là tên đài quen thuộc
    private static final Pattern RADIO_BARE = Pattern.compile("^" + POLITE + WANT + "(?:mở|bật|nghe|phát|cho nghe)" + TO_ME + " (.+?)" + END + "$");

    /** Mã màu đèn đế theo tên màu nói ra; null nếu không có màu. */
    static String lightColor(String n) {
        String p = " " + n + " ";
        if (p.contains(" xanh lá") || p.contains(" xanh lục") || p.contains(" lá cây")) return "501";
        if (p.contains(" xanh ngọc") || p.contains(" ngọc") || p.contains(" xanh lơ") || p.contains(" xanh da trời")) return "255";
        if (p.contains(" xanh dương") || p.contains(" xanh biển") || p.contains(" xanh nước biển") || p.contains(" xanh lam") || p.contains(" xanh ")) return "502";
        if (p.contains(" đỏ ")) return "500";
        if (p.contains(" cam ")) return "252";
        if (p.contains(" tím ") || p.contains(" hồng ")) return "253";
        if (p.contains(" trắng ")) return "202";
        return null;
    }

    private static final Pattern LIGHT_NEXT = Pattern.compile("^" + POLITE + "(?:đổi|chuyển|cho|mở) (?:sang )?(?:hiệu ứng|kiểu|mẫu) (?:đèn|khác cho đèn|đèn khác|đèn tiếp theo)(?: (?:khác|đi|nhé|tiếp theo))*$");
    private static final Pattern LIGHT_BRIGHT = Pattern.compile("^" + POLITE + "(?:(?:chỉnh|đặt|để|cho|tăng|giảm|làm) )?(?:độ sáng (?:của )?đèn|đèn|độ sáng đèn led)(?: (?:sáng hơn|sáng lên|tối hơn|tối xuống|tối đi|dịu xuống|(?:sáng |xuống |lên |còn |thành |mức )*(\\d{1,3})(?: ?(?:%|phần trăm))?))(?: (?:đi|nhé|chút|một chút|tí))*$");

    /** Lệnh đèn: "tắt đèn", "bật đèn", "đèn màu đỏ", "đổi đèn sang xanh", "đèn cầu vồng", "đèn nhấp nháy", "đèn theo nhạc". */
    static Cmd light(String n) {
        String p = " " + n + " ";
        if (n.split(" ").length <= 9 && !p.contains(" gì ") && !p.contains(" không ") && p.contains(" đèn ")) {
            if (LIGHT_NEXT.matcher(n).matches()) return new Cmd(Type.LIGHT, 0, "next");
            Matcher b = LIGHT_BRIGHT.matcher(n);
            if (b.matches()) {
                if (b.group(1) != null) return new Cmd(Type.LIGHT, Math.max(1, Math.min(100, Integer.parseInt(b.group(1)))), "bright");
                return new Cmd(Type.LIGHT, p.matches(".* (?:sáng hơn|sáng lên|tăng) .*") ? 1000 : -1000, "bright");
            }
        }
        if (n.split(" ").length > 9 || !LIGHT.matcher(n).matches()) return null;
        if (p.contains(" gì ") || p.contains(" sao ") || p.contains(" không ") || p.contains(" nào ") || p.contains(" ở đâu ")) return null;   // câu hỏi
        if (n.startsWith("tắt") || p.contains(" tắt đèn ")) return new Cmd(Type.LIGHT, 0, "off");
        if (p.contains(" đổi màu liên tục ")) return new Cmd(Type.LIGHT, 0, "fx:rainbow");
        String fx = LedArt.byVoice(n);
        if (fx != null) return new Cmd(Type.LIGHT, 0, "fx:" + fx);
        String c = lightColor(n);
        if (c != null) return new Cmd(Type.LIGHT, Integer.parseInt(c), "solid");
        if (n.startsWith("bật") || n.startsWith("mở")) return new Cmd(Type.LIGHT, 0, "on");
        return null;
    }

    // ---- Bài yêu thích: value 0 = lưu bài đang phát, 1 = bỏ khỏi yêu thích, 2 = mở danh sách yêu thích
    private static final String FAVLIST = "(?:danh sách |mục |list )?(?:yêu thích|bài yêu thích|nhạc yêu thích|bài hát yêu thích)";
    private static final String SONG = "(?:bài|bài hát|ca khúc|bản nhạc|nhạc|bài nhạc)";
    private static final Pattern FAV_ADD = Pattern.compile("^" + POLITE + "(?:(?:tôi|mình|em|con) )?(?:rất |cũng )?(?:thích|yêu thích|lưu|lưu lại|thả tim|thêm|đánh dấu|ghi nhớ)"
            + "(?: lại)? (?:" + SONG + "(?: này| đang phát| đang nghe| hiện tại)?(?: vào " + FAVLIST + ")?|vào " + FAVLIST + ")(?: (?:quá|ghê|lắm|thế))?" + TAIL + END + "$");
    private static final Pattern FAV_DEL = Pattern.compile("^" + POLITE + "(?:(?:(?:bỏ|xóa|xoá|gỡ|loại)(?: " + SONG + ")?(?: này)? (?:khỏi|ra khỏi) " + FAVLIST + ")"
            + "|(?:(?:tôi|mình|em) )?(?:bỏ thích|hết thích|không thích|không còn thích)(?: " + SONG + "(?: này)?)?(?: nữa)?)" + TAIL + END + "$");
    private static final Pattern FAV_PLAY = Pattern.compile("^" + POLITE + WANT + "(?:mở|phát|bật|nghe|cho nghe)" + TO_ME + " (?:lại )?(?:danh sách |list |những |các |mấy )?(?:" + SONG + " )?"
            + "(?:yêu thích|tôi thích|mình thích|em thích|ưa thích|đã lưu|đã thích)(?: của (?:tôi|mình|em))?" + TO_ME + END + "$");

    // ---- Thời tiết: value 0 = hôm nay / bây giờ, 1 = ngày mai; query = nơi (null = nơi trong cài đặt); "rain" ở đầu nếu hỏi về mưa
    private static final Pattern WEATHER_Q = Pattern.compile("(?:^| )(?:thời tiết|dự báo thời tiết|nhiệt độ|bao nhiêu độ|mấy độ|độ ẩm)(?: |$)"
            + "|(?:^| )trời (?:.* )?(?:mưa|nắng|nóng|lạnh|rét|thế nào|ra sao|như thế nào|đẹp|có mưa)(?: |$)|(?:^| )(?:có mưa không|mưa không|có mưa ko)(?: |$)");
    private static final Pattern WEATHER_SAVE = Pattern.compile("^" + POLITE + "(?:lưu|đặt|đổi|chọn|chuyển|cài)(?: lại)?(?: (?:nơi|chỗ|địa điểm|khu vực|vùng|tỉnh|thành phố))?(?: xem| coi)?(?: dự báo)? thời tiết(?: (?:là|thành|sang|về|ở|tại|qua|cho))+ (?:tỉnh |thành phố )?(.+?)" + END + "$");
    /** "thứ bảy", "chủ nhật" -> cách hôm nay mấy ngày (0 nếu không nói thứ). */
    private static int weekday(String p) {
        String[][] w = {{" chủ nhật "}, {" thứ hai ", " thứ 2 "}, {" thứ ba ", " thứ 3 "}, {" thứ tư ", " thứ 4 "}, {" thứ năm ", " thứ 5 "}, {" thứ sáu ", " thứ 6 "}, {" thứ bảy ", " thứ 7 "}};
        int now = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("Asia/Ho_Chi_Minh")).get(java.util.Calendar.DAY_OF_WEEK) - 1;
        if (p.contains(" cuối tuần ")) return (6 - now + 7) % 7;
        for (int i = 0; i < 7; i++) for (String x : w[i]) if (p.contains(x)) return (i - now + 7) % 7;
        return 0;
    }
    private static final String NOT_PLACE = "(?:ngày kia|ngày mốt|cuối tuần|chủ nhật|thứ (?:hai|ba|tư|năm|sáu|bảy|[2-7])|tuần này|hôm nay|ngày mai|mai|bây giờ|hiện tại|hiện giờ|lúc này|sáng nay|chiều nay|tối nay|đêm nay|thế nào|ra sao|như thế nào|"
            + "bao nhiêu độ|mấy độ|bao nhiêu|có mưa không|có mưa|mưa không|có nắng không|nóng không|lạnh không|rét không|không|nhé|nha|vậy|thế|"
            + "đi|nào|ạ|thì sao|sao|có|trời|tại|ở|của|là|nhiệt độ|độ ẩm|dự báo|thời tiết|ngoài trời|xem|cho tôi biết|cho tôi|cho mình|đọc|nói|giúp tôi|mưa|nắng|nóng|lạnh|rét|đẹp|được)";

    /** Lệnh hỏi thời tiết; null nếu không phải. */
    static Cmd weather(String n) {
        if (words(n) > 16 || !WEATHER_Q.matcher(n).find()) return null;
        String p = " " + n + " ";
        if (p.contains(" là gì ") || p.contains(" tại sao ") || p.contains(" vì sao ") || p.contains(" nghĩa là ") || p.contains(" cách ")) return null;
        if (p.contains(" nhiệt độ ") && !p.contains(" trời ") && !p.contains(" bây giờ ") && !p.contains(" hôm nay ") && !p.contains(" ngày mai ")
                && !p.contains(" ở ") && !p.contains(" tại ") && !p.contains(" ngoài ")) return null;   // "nhiệt độ sôi của nước"
        if (n.startsWith("nghe nói") || n.startsWith("hôm qua")) return null;
        boolean topic = Pattern.compile("(?:^| )(?:thời tiết|dự báo|nhiệt độ|bao nhiêu độ|mấy độ|độ ẩm)(?: |$)").matcher(n).find();
        if (!topic && !(p.contains(" không ") || p.contains(" thế nào ") || p.contains(" ra sao ") || p.contains(" chưa ") || p.contains(" sao ")))
            return null;                                   // "trời mưa to quá": kể chuyện, không phải hỏi
        Matcher sv = WEATHER_SAVE.matcher(n);
        if (sv.matches()) return new Cmd(Type.WEATHER, 100, ":" + sv.group(1).trim());           // 100 = lưu nơi xem thời tiết
        int day = p.contains(" ngày kia ") || p.contains(" ngày mốt ") ? 2 : p.contains(" ngày mai ") || p.contains(" mai ") ? 1 : weekday(p);
        boolean rain = p.contains(" mưa ");
        String place = null;
        Matcher m = Pattern.compile("(?:^| )(?:ở|tại)(?: thành phố| tỉnh)? (.+)$").matcher(n);
        String tail = m.find() ? m.group(1) : null;
        if (tail == null) { int i = n.indexOf("thời tiết "); if (i >= 0) tail = n.substring(i + 10); }
        if (tail != null) {
            String t = (" " + tail + " ");
            String prev;
            do { prev = t; t = t.replaceAll(" " + NOT_PLACE + "(?= )", " "); } while (!t.equals(prev));
            t = t.trim().replaceFirst("^(?:thành phố|tỉnh|tp|thủ đô|thị xã|huyện|quận) ", "");
            if (!t.isEmpty() && words(t) <= 5) place = t;
        }
        return new Cmd(Type.WEATHER, day, (rain ? "rain:" : ":") + (place == null ? "" : place));
    }

    // ---- Hỏi nhanh: giờ, ngày, âm lịch, Tết, tin tức. value = lệch ngày (0 hôm nay, 1 mai, -1 hôm qua)
    private static final String Q_END = "(?: (?:vậy|thế|nhỉ|nhé|nha|ạ|rồi|hả|bạn|đấy|không))*";
    private static final Pattern I_TIME = Pattern.compile("^" + POLITE + "(?:(?:bây giờ|hiện tại|bây giờ đang|giờ) )?(?:là )?mấy giờ(?: rồi)?" + Q_END + "$");
    private static final Pattern I_DATE = Pattern.compile("^" + POLITE + "(?:(hôm nay|ngày mai|mai|hôm qua) )?(?:là )?(?:thứ mấy|ngày bao nhiêu|ngày mấy|mùng mấy|ngày gì|"
            + "thứ mấy ngày (?:bao nhiêu|mấy)|ngày (?:bao nhiêu|mấy) tháng (?:bao nhiêu|mấy))(?: (?:dương lịch))?" + Q_END + "$");
    private static final Pattern I_LUNAR = Pattern.compile("(?:^| )(?:âm lịch|lịch âm|ngày âm)(?: |$)");
    private static final Pattern I_TET = Pattern.compile("(?:còn )?(?:bao nhiêu|mấy) ngày(?: nữa)?(?: thì| là| đến| tới)* tết|bao giờ(?: thì)?(?: đến| tới| là)? tết|"
            + "tết(?: năm nay| năm sau)?(?: là| vào)? (?:ngày nào|khi nào|bao giờ|hôm nào)");
    private static final Pattern I_NEWS = Pattern.compile("^" + POLITE + "(?:(?:đọc|nghe|xem|điểm|cho (?:tôi|mình|em) nghe|có) )?(?:các |những |vài )?"
            + "(?:tin tức|tin mới|bản tin|thời sự|báo|tin)(?: (?:gì|mới nhất|mới|hôm nay|nóng|sáng nay|tối nay|trong ngày|đi|nhé|nha|nào|với|không|cho tôi nghe))*$");
    /** Các cách nhận dạng giọng nói viết chữ Bluetooth (so trên chữ không dấu). */
    private static final Pattern NEWS_WORD = Pattern.compile("(?:^| )(?:tin tức|bản tin|điểm tin|thời sự|tin nóng|tin mới)(?: |$)");
    /** "tìm trên mạng giá vàng", "tra cứu lịch thi đấu", "tìm kiếm thông tin về X", "search X". */
    private static final String SQ = "(?: (?:trên mạng|trên google|trên internet|trên in tơ nét|google|gu gồ|mạng|thông tin|giúp tôi|giúp mình|cho tôi|cho mình|giùm|về|xem|thử|nâng cao|kỹ|chi tiết))";
    /** Câu hỏi cần thông tin mới (giá cả, kết quả, lịch…): ở chế độ Xiaozhi loa tự tìm trên mạng (máy chủ Xiaozhi không tìm được). */
    private static final Pattern FRESH_TOPIC = Pattern.compile("(?:^| )(?:giá vàng|giá xăng|giá dầu|giá điện|giá bạc|giá đô|giá bitcoin|giá cổ phiếu|giá lúa|giá heo|giá lợn|giá cà phê|giá tiêu|giá cao su|"
            + "tỷ giá|tỉ giá|kết quả|tỉ số|tỷ số|lịch thi đấu|bảng xếp hạng|xổ số|xố số|sổ xố|lịch chiếu|lịch cúp điện|lịch mất điện|tin mới về|ai vô địch|ai thắng|"
            + "chứng khoán|vn index|vnindex|lãi suất)(?: |$)");
    private static final Pattern FRESH_WHEN = Pattern.compile("(?:^| )(?:hôm nay|hiện nay|hiện tại|bây giờ|mới nhất|tối qua|đêm qua|hôm qua|sáng nay|chiều nay|tối nay|tuần này|tuần qua|tháng này|năm nay|bao nhiêu|thế nào|ra sao|mấy|chưa|ai)(?: |$)");
    private static final Pattern SEARCH = Pattern.compile("^" + POLITE + "(?:(?:tìm kiếm|tìm hiểu|tra cứu|tra google|search|google|gu gồ|lên mạng (?:tìm|xem|tra)|hỏi google)" + SQ + "*|(?:tìm|tra)" + SQ + "+) (.+?)" + END + "$");
    // ---- tìm nhạc theo lời: "tìm bài hát có câu em ơi lên phố", "bài nào có lời anh đã từng nghĩ", "mở bài mà có đoạn..."
    private static final Pattern LYRIC = Pattern.compile("^" + POLITE + WANT + "(?:(?:tìm|tìm kiếm|tìm giúp|mở|phát|bật|nghe|cho nghe|kiếm|đoán)" + TO_ME + " )?(?:lại )?(?:nhạc|(?:cái )?bài(?: hát| nhạc)?|ca khúc)(?: (?:gì|nào|đó|này))?(?: (?:mà|theo|trong đó|có))+"
            + " (?:lời(?: bài hát| hát| nhạc)?|câu(?: hát)?|đoạn(?: hát| nhạc)?|khúc|điệp khúc)(?: (?:là|như là|như|hát là|hát|rằng|thế này|như này|như vầy))* (.+?)$");
    private static final Pattern LYRIC2 = Pattern.compile("^" + POLITE + "(?:tìm|tìm kiếm)(?: (?:nhạc|bài|bài hát))? (?:theo|bằng|qua) lời(?: bài hát)?(?: là)? (.+?)$");
    static String lyric(String n) {
        if (words(n) > 40) return null;
        Matcher m = LYRIC.matcher(n);
        if (!m.matches()) { m = LYRIC2.matcher(n); if (!m.matches()) return null; }
        String q = m.group(1).replaceFirst(" (?:là bài (?:gì|nào)|tên (?:là )?gì|bài gì|là gì)(?: (?:vậy|thế|nhỉ|ạ))*$", "").replaceFirst("(?: (?:nhé|nha|giúp tôi|giúp mình|giùm|với))+$", "").trim();
        return words(q) < 2 ? null : q;
    }

    private static final Pattern BT_WORD = Pattern.compile("(?:^| )(?:b(?:o |u )?lu(?:e)? ?t(?:oo|o|u|ut)t?h?|blue tooth|lu tut|bluetooth|bluetoth|bluthooth|blutut|bluetut)(?: |$)");
    /** "bật bluetooth lên", "mở bluetooth cho tôi", "chuyển sang chế độ bluetooth", "kết nối bluetooth" — 1 bật, 0 tắt, -1 không phải. */
    static int bluetooth(String n) {
        String p = plain(n);
        if (words(n) > 10 || !BT_WORD.matcher(p).find()) return -1;
        String q = " " + p + " ";
        if (q.contains(" la gi ") || q.contains(" sao ") || q.contains(" khong duoc ") || q.contains(" the nao ") || q.contains(" o dau ")) return -1;
        if (q.matches(".* (?:tat|ngat|thoat) .*")) return 0;
        if (q.matches(".* (?:bat|mo|chuyen|vao|ket noi|dung|che do|kich hoat|cho .* ket noi) .*")) return 1;
        return -1;
    }

    static Cmd info(String n) {
        if (words(n) > 14) return null;
        String p = " " + n + " ";
        int day = p.contains(" ngày mai ") || p.startsWith(" mai ") ? 1 : p.contains(" hôm qua ") ? -1 : 0;
        if (I_TET.matcher(n).find() && !p.contains(" là gì ")) return new Cmd(Type.INFO, 0, "tet");
        if (I_LUNAR.matcher(n).find() && (p.contains(" bao nhiêu ") || p.contains(" mấy ") || p.contains(" là ngày ") || p.contains(" hôm nay ")
                || p.contains(" ngày mai ") || p.contains(" hôm qua ") || n.startsWith("âm lịch") || n.startsWith("xem"))) return new Cmd(Type.INFO, day, "lunar");
        if (I_TIME.matcher(n).matches()) return new Cmd(Type.INFO, 0, "time");
        if (I_DATE.matcher(n).matches()) return new Cmd(Type.INFO, day, "date");
        if (I_NEWS.matcher(n).matches() && !n.matches("(?:tin|báo)(?: (?:đi|nhé|nha|nào|với))*")) return new Cmd(Type.INFO, 0, "news");
        // "tin tức hôm nay có gì", "điểm tin sáng nay", "hôm nay có tin gì mới", "đọc báo cho tôi nghe"
        if ((NEWS_WORD.matcher(n).find() || n.matches(".*(?:^| )(?:đọc báo|có tin gì|tin gì mới|tin mới nhất)(?: .*|$)"))
                && !p.contains(" là gì ") && !p.contains(" tin nhắn ") && !p.contains(" tin tưởng ")) return new Cmd(Type.INFO, 0, "news");
        return null;
    }

    private static final Pattern BYE = Pattern.compile("(?:^| )(?:tạm biệt|bye bye|bye|bai bai|goodbye|hẹn gặp lại|chào tạm biệt|"
            + "thôi nhé|thôi nha|kết thúc|không cần nữa|thế thôi|vậy thôi|đi ngủ đây|nghỉ đi|ngủ đi)(?: |$)");

    /** Câu chào kết thúc hội thoại ("tạm biệt", "thôi nhé", "hẹn gặp lại"). */
    public static boolean isGoodbye(String text) {
        if (text == null) return false;
        String n = norm(text);
        return words(n) <= 12 && BYE.matcher(n).find();
    }

    /** Trợ lý chào tạm biệt (chỉ nhận "tạm biệt", "hẹn gặp lại": câu trả lời thường có chữ "kết thúc", "thôi"...). */
    public static boolean assistantGoodbye(String text) {
        if (text == null) return false;
        return Pattern.compile("(?:^| )(?:tạm biệt|hẹn gặp lại)(?: |$)").matcher(norm(text)).find();
    }

    // ---- Danh sách phát tự tạo / nghe tiếp. value: 0 lưu danh sách đang phát, 1 thêm bài này vào danh sách,
    //      2 mở danh sách, 3 xóa danh sách, 4 nghe tiếp chỗ dở, 5 nghe lại từ đầu
    private static final String PL = "(?:danh sách phát|danh sách|playlist|play list)";
    private static final Pattern PL_SAVE = Pattern.compile("^" + POLITE + "(?:lưu|tạo|lưu lại)(?: lại)? (?:" + PL + "|những bài|các bài)(?: (?:này|hiện tại|đang phát|đang nghe))?"
            + "(?: (?:là|tên là|với tên|thành|vào|tên))? (.+)$");
    private static final Pattern PL_ADD = Pattern.compile("^" + POLITE + "(?:thêm|cho|lưu|bỏ) (?:" + SONG + " (?:này|đang phát|đang nghe)|nó) (?:vào|sang) " + PL + " (.+)$");
    private static final Pattern PL_PLAY = Pattern.compile("^" + POLITE + WANT + "(?:mở|phát|bật|nghe|cho nghe)" + TO_ME + " (?:lại )?" + PL + " (.+?)" + END + "$");
    private static final Pattern PL_DEL = Pattern.compile("^" + POLITE + "(?:xóa|xoá|bỏ|hủy|huỷ) " + PL + " (.+)$");
    private static final Pattern RESUME = Pattern.compile("^" + POLITE + "(?:nghe tiếp|phát tiếp|mở tiếp|đọc tiếp|kể tiếp|tiếp tục(?: nghe| phát)?)"
            + "(?: (?:truyện|podcast|bài|chương trình|phần|tập|video|sách nói|sách|cái))*(?: (?:đang nghe dở|nghe dở|đang dở|dở|hôm qua|lúc nãy|hôm trước|trước|cũ|lần trước|đi|nhé|nha|nào|tôi đang nghe))*$");
    private static final Pattern RESTART = Pattern.compile("^" + POLITE + "(?:nghe|phát|mở|đọc) lại từ đầu(?: (?:bài này|đi|nhé|nha))*$");

    static Cmd playlist(String n) {
        if (words(n) > 16) return null;
        Matcher m;
        if ((m = PL_SAVE.matcher(n)).matches()) return new Cmd(Type.PLIST, 0, m.group(1).trim());
        if ((m = PL_ADD.matcher(n)).matches()) return new Cmd(Type.PLIST, 1, m.group(1).trim());
        if ((m = PL_DEL.matcher(n)).matches()) return new Cmd(Type.PLIST, 3, m.group(1).trim());
        if ((m = PL_PLAY.matcher(n)).matches() && !questiony(m.group(1))) return new Cmd(Type.PLIST, 2, m.group(1).trim());
        if (RESUME.matcher(n).matches()) return new Cmd(Type.PLIST, 4);
        if (RESTART.matcher(n).matches()) return new Cmd(Type.PLIST, 5);
        return null;
    }

    // ---- âm lượng
    private static final String VOL = "(?:âm lượng|âm thanh|volume|vo lum|vô lum|tiếng|loa|nhạc)";
    private static final String DO = "(?:tăng|giảm|vặn|chỉnh|đặt|để|cho|mở|bật|hạ|nâng|kéo|set)";
    private static final Pattern VOL_NUM = Pattern.compile("(?:(?:âm lượng|volume|vo lum|vô lum)|^" + POLITE + DO + " (?:âm thanh|tiếng|loa|nhạc))"
            + "(?: (?:của|loa|nhạc|là|ở|mức|về|lên|xuống|thành|tới|đến|còn|khoảng|cho|tôi|mình|đi|số))* (\\d{1,3})( ?(?:phần trăm|%))?(?! (?:giờ|phút|giây|tiếng|bài))");
    private static final Pattern VOL_REL = Pattern.compile("(?:^| )(?:(tăng|to|nâng|lên)|(giảm|nhỏ|hạ|bớt|xuống))(?: (?:âm lượng|volume|tiếng|loa|nhạc|lên|xuống|đi))* (?:thêm|bớt)(?: đi)? (\\d{1,3})(?: ?(?:phần trăm|%))?(?! (?:giờ|phút|giây|bài))");
    private static final Pattern VOL_UP = Pattern.compile("(?:^| )(?:"
            + "(?:tăng|nâng)(?: (?:cái|bớt|thêm))? (?:âm lượng|âm|volume|vo lum|vô lum|tiếng|loa|nhạc)"
            + "|(?:to|lớn|cao) (?:lên|hơn|ra|thêm)|(?:vặn|mở|nói|chỉnh|để|cho|bật)(?: " + VOL + ")?(?: (?:nó|cho))? (?:to|lớn)"
            + "|(?:tiếng|âm lượng|volume|loa|nghe|nói|nhạc) (?:hơi |còn |bị |đang )?(?:nhỏ|bé) (?:quá|thế|vậy)|nhỏ quá|bé quá)(?= |$)");
    private static final Pattern VOL_DOWN = Pattern.compile("(?:^| )(?:"
            + "(?:giảm|hạ|bớt)(?: (?:cái|bớt))? (?:âm lượng|âm|volume|vo lum|vô lum|tiếng|loa|nhạc)"
            + "|(?:nhỏ|bé|thấp) (?:xuống|lại|hơn|đi|bớt)|(?:vặn|nói|chỉnh|để|cho|mở|bật)(?: " + VOL + ")?(?: (?:nó|cho))? nhỏ"
            + "|(?:tiếng|âm lượng|volume|loa|nghe|nói|nhạc) (?:hơi |bị |đang )?(?:to|lớn|ồn) (?:quá|thế|vậy)|to quá|ồn quá|bớt to|nhỏ nhỏ)(?= |$)");
    private static final Pattern VOL_BARE = Pattern.compile("^" + POLITE + "(?:(tăng|to|lớn|nâng)|(giảm|nhỏ|bé|hạ))(?: (?:lên|xuống|đi|bớt|thêm|nữa|chút|một|tí|xíu|nhé|nha|giúp|tôi|mình))+$");
    private static final Pattern VOL_CTX = Pattern.compile("(?:^| )(?:âm lượng|âm thanh|volume|vo lum|vô lum|tiếng|loa|vặn|mở|tăng|giảm|để|cho|nhạc)(?= |$)");
    private static final Pattern VOL_NOT = Pattern.compile("(?:^| )(?:đèn|nhiệt độ|điều hòa|quạt|độ sáng|tốc độ|ti vi|tivi|tv|báo thức|bass|cân|giá|(?:cái|số|con|nước|người|thành phố) nào|bài hát|ca khúc)(?= |$)|(?:^| )bài (?!này|đang)");

    /** Đổi số đọc bằng chữ ("năm mươi", "bảy lăm", "một trăm") thành chữ số. */
    static String digits(String n) {
        String[] t = n.split(" ");
        StringBuilder o = new StringBuilder();
        for (int i = 0; i < t.length; ) {
            int d = Timers.digitWord(t[i]), v = -1, j = i;
            String nx = i + 1 < t.length ? t[i + 1] : "";
            int u;
            if (d > 0 && nx.equals("trăm")) { v = d * 100; j = i + 2; }
            else if (t[i].equals("mười")) { v = 10; j = i + 1; if ((u = j < t.length ? Timers.digitWord(t[j]) : -1) > 0) { v += u; j++; } }
            else if (d > 0 && (nx.equals("mươi") || nx.equals("chục"))) { v = d * 10; j = i + 2; if ((u = j < t.length ? Timers.digitWord(t[j]) : -1) > 0) { v += u; j++; } }
            else if (d > 1 && (nx.equals("lăm") || nx.equals("mốt"))) { v = d * 10 + Timers.digitWord(nx); j = i + 2; }       // "bảy lăm"
            else if (d > 0 && !t[i].equals("mốt") && !t[i].equals("lăm") && !nx.matches("chút|tí|xíu|ít|nửa|cái|bài")) { v = d; j = i + 1; }
            if (o.length() > 0) o.append(' ');
            if (v > 0) { o.append(v); i = j; } else o.append(t[i++]);
        }
        return o.toString();
    }

    /** "to lên", "giảm âm lượng còn ba mươi", "âm lượng tối đa", "nhỏ quá", "tắt tiếng"…; null nếu không phải. */
    static Cmd volume(String s) {
        if (words(s) > 10 || VOL_NOT.matcher(s).find()) return null;
        String n = digits(s);
        boolean ctx = VOL_CTX.matcher(n).find();
        if (n.matches(".*(?:âm lượng|volume)(?: .*)? (?:bao nhiêu|mấy|mức nào)(?: .*)?")) return new Cmd(Type.VOLUME_GET, 0);
        if (n.matches(".* hơn .*không$") || n.matches(".*(?:là gì|tại sao|vì sao|như thế nào|làm sao).*")) return null;
        Matcher m = VOL_REL.matcher(n);
        if (m.find()) return new Cmd(m.group(1) != null ? Type.VOLUME_UP : Type.VOLUME_DOWN, Math.min(100, Integer.parseInt(m.group(3))));
        m = VOL_NUM.matcher(n);
        if (m.find()) {
            int v = Integer.parseInt(m.group(1));
            if (v > 0 && v < 10 && m.group(2) == null) v *= 10;                // "âm lượng 5", "mức 7": thang 10
            return new Cmd(Type.VOLUME_SET, Math.min(100, v));
        }
        if (n.matches("^" + POLITE + "(?:tắt|câm|ngắt) (?:tiếng|âm|âm thanh|âm lượng|volume)" + TAIL + "$")) return new Cmd(Type.VOLUME_SET, 0);
        if (ctx && n.matches(".*(?:(?:to|lớn|cao) (?:nhất|hết cỡ|hết mức)|tối đa|hết cỡ|hết mức|max|kịch kim).*")) return new Cmd(Type.VOLUME_SET, 100);
        if (ctx && n.matches(".*(?:(?:nhỏ|bé|thấp) nhất|tối thiểu).*")) return new Cmd(Type.VOLUME_SET, 10);
        if (n.matches(".*(?:âm lượng|volume|tiếng|loa).* (?:một nửa|1 nửa|nửa|trung bình|vừa phải|vừa vừa)(?: .*)?")) return new Cmd(Type.VOLUME_SET, 50);
        if (words(n) > 8) return null;
        boolean down = VOL_DOWN.matcher(n).find(), up = VOL_UP.matcher(n).find();
        if (!down && !up) {
            m = VOL_BARE.matcher(n);
            if (!m.matches()) return null;
            up = m.group(1) != null;
            down = !up;
        }
        int step = n.matches(".*(?: chút| tí| xíu| ít| hơi).*") ? 10 : n.matches(".*(?: nhiều| hẳn| nữa).*") ? 25 : 15;
        // "nhỏ quá, mở to lên": có cả hai thì theo lời yêu cầu đứng sau
        if (up && down) up = n.matches(".*(?:to|lớn|tăng|cao)(?: (?:lên|hơn|ra|thêm|âm lượng|tiếng|đi|nhé|nha|chút|một))*$");
        return new Cmd(up ? Type.VOLUME_UP : Type.VOLUME_DOWN, step);
    }

    private static int words(String n) { return n.isEmpty() ? 0 : n.split(" ").length; }

    /** null nếu không phải lệnh điều khiển. */
    /** Đang phát âm thanh ngủ: nói tắt được ("tắt mưa", "sấm to hơn") không cần chữ "tiếng". */
    static volatile boolean ambientOn = false;
    /** "báo lại sau 10 phút", "ngủ thêm 5 phút nữa": hoãn báo thức đang kêu. */
    static final Pattern SNOOZE = Pattern.compile("^" + POLITE + "(?:báo lại|kêu lại|gọi lại|hoãn(?: báo thức| lại)?|(?:cho (?:tôi|mình|em|con) )?ngủ thêm|(?:tôi |mình |em )?muốn ngủ thêm)(?: (?:sau|khoảng|thêm))?(?: (\\d{1,2}) phút| một chút| chút| tí| một tí)?(?: nữa)?(?: (?:đi|nhé|nha))*$");

    public static Cmd parse(String text) {
        if (text == null) return null;
        String n = norm(text).replaceFirst("^(?:(?:loa ơi|ơi loa|này|ê|alo|ok) )+", "");
        if (n.isEmpty()) return null;
        if (SNOOZE.matcher(Timers.prep(text)).matches()) return new Cmd(Type.TIMER, 1, text);
        if (Inbox.parse(text) != null) return new Cmd(Type.MAIL, 0, text);
        SleepMode.Say am = SleepMode.parse(text, ambientOn);
        if (am != null) return new Cmd(Type.AMBIENT, 0, text);
        if (Notes.parse(text, System.currentTimeMillis(), java.util.TimeZone.getDefault()) != null) return new Cmd(Type.CAL, 0, text);
        if (Timers.parse(text, System.currentTimeMillis(), java.util.TimeZone.getDefault()) != null) return new Cmd(Type.TIMER, 0, text);
        if (FAV_ADD.matcher(n).matches()) return new Cmd(Type.FAV, 0);
        if (FAV_DEL.matcher(n).matches()) return new Cmd(Type.FAV, 1);
        if (FAV_PLAY.matcher(n).matches()) return new Cmd(Type.FAV, 2);
        int bt = bluetooth(n);
        if (bt >= 0) return new Cmd(Type.BT, bt);
        String ly = lyric(n);
        if (ly != null) return new Cmd(Type.LYRIC, 0, ly);
        Matcher se = SEARCH.matcher(n);
        if (se.matches() && words(n) <= 20) return new Cmd(Type.SEARCH, 0, se.group(1).trim());
        if (words(n) <= 18 && FRESH_TOPIC.matcher(n).find() && FRESH_WHEN.matcher(n).find()) return new Cmd(Type.SEARCH, 1, n);   // 1 = tự nhận ra
        Cmd in = info(n);
        if (in != null) return in;
        Cmd pl = playlist(n);
        if (pl != null) return pl;
        Cmd we = weather(n);
        if (we != null) return we;
        Cmd li = light(n);
        if (li != null) return li;
        if (words(n) <= 9) {                                    // "phát ngẫu nhiên", "lặp lại bài này", "tắt lặp lại"
            String p = " " + n + " ";
            boolean off = p.contains(" tắt ") || p.contains(" thôi ") || p.contains(" bỏ ") || p.contains(" không ");
            if (p.contains(" ngẫu nhiên ") || p.contains(" trộn bài ") || p.contains(" xáo trộn ")) {
                if (!p.contains(" gì ") && !p.contains(" là ")) return new Cmd(Type.MODE, 0, off ? "shuffle-off" : "shuffle-on");
            }
            if (p.contains(" lặp lại ") || p.contains(" lặp bài ") || p.contains(" phát lại liên tục ")) {
                if (off) return new Cmd(Type.MODE, 0, "repeat-off");
                if (p.contains(" tất cả ") || p.contains(" cả danh sách ") || p.contains(" danh sách ")) return new Cmd(Type.MODE, 0, "repeat-all");
                if (p.contains(" bài ") || p.contains(" này ")) return new Cmd(Type.MODE, 0, "repeat-one");
            }
        }
        int words = n.split(" ").length;
        if (STOP.matcher(n).matches()) return new Cmd(Type.STOP, 0);
        Cmd vo = volume(n);
        if (vo != null) return vo;
        if (words <= 8 && hasPhrase(n, RESET)) return new Cmd(Type.RESET, 0);
        Matcher mu = MUSIC.matcher(n);
        if (mu.matches()) return new Cmd(Type.MUSIC, mu.group(1) != null ? 1 : 0);   // 1 = radio / đài
        if (NEXT.matcher(n).matches()) return new Cmd(Type.NEXT, 0);
        if (words <= 10) {
            Matcher r = RADIO.matcher(n);
            if (r.matches() && !questiony(r.group(1))) return new Cmd(Type.RADIO, 0, r.group(1).trim());
        }
        if (words <= 10) {
            Matcher rb = RADIO_BARE.matcher(n);
            if (rb.matches() && radioName(rb.group(1)) != null && !rb.group(1).matches("(?:nhạc|bài).*")) return new Cmd(Type.RADIO, 0, rb.group(1).trim());
        }
        if (words <= 16) {
            Matcher m = PLAY.matcher(n);
            if (!m.matches()) m = PLAY_SRC.matcher(n);
            if (m.matches()) {
                String q = m.group(1).trim();
                if (!q.isEmpty() && !questiony(q)) {
                    return new Cmd(Type.PLAY, 0, q);
                }
            }
            if (words <= 12) {
                Matcher b = PLAY_BARE.matcher(n);
                if (b.matches()) {
                    String q = b.group(1).trim();
                    if (!q.isEmpty() && !questiony(q) && !NOT_SONG.matcher(q).find()) return new Cmd(Type.PLAY, 0, q);
                }
            }
        }
        return null;
    }

    /** Nếu câu chứa từ đánh thức thì trả về phần sau nó (có thể rỗng), không thì null. */
    public static String afterWakeWord(String text, String wakeWords) {
        String p = plain(text);
        for (String w : wakeWords.split(",")) {
            String pw = plain(w);
            if (pw.isEmpty()) continue;
            int i = (" " + p + " ").indexOf(" " + pw + " ");     // khớp nguyên từ
            if (i < 0) continue;
            int wordsBefore = (p.substring(0, i) + " " + pw).trim().split("\\s+").length;
            // Đếm theo từ của câu gốc (bỏ các "từ" chỉ có dấu câu)
            StringBuilder sb = new StringBuilder();
            int k = 0;
            for (String tok : text.trim().split("\\s+")) {
                if (plain(tok).isEmpty()) { if (k >= wordsBefore) sb.append(tok).append(' '); continue; }
                k++;
                if (k > wordsBefore) sb.append(tok).append(' ');
            }
            return sb.toString().replaceAll("^[\\s,.!?;:]+", "").trim();
        }
        return null;
    }
}
