package vn.r1.troly;

import java.net.HttpURLConnection;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Tìm link nghe cho: tên bài hát, link YouTube, link Zing MP3, link file nhạc trực tiếp.
 * 1) Máy chủ nhạc trên máy tính (tools/r1-music-server.py, dùng yt-dlp): YouTube + Zing MP3, ổn định nhất.
 * 2) Dự phòng: máy chủ Piped công cộng (chỉ YouTube, hay chập chờn).
 */
public final class Music {
    public static final class Item {
        public volatile String title;
        public final String q;
        public volatile String url;          // null = chưa lấy link, lấy khi tới lượt phát
        public volatile String artist = "", thumb = "";
        volatile boolean cast = false;       // điện thoại truyền tới (DLNA): hết bài thì dừng, điện thoại tự gửi bài kế
        volatile boolean phone = false;      // danh sách do app YouTube gửi: phát đúng thứ tự, không theo ngẫu nhiên / lặp của loa
        volatile long startMs = 0;           // phát từ chỗ này (một lần)
        volatile boolean swapped = false;    // YouTube từ chối, đang dùng bản trên NhacCuaTui
        public volatile int dur = 0;         // giây, 0 = không rõ
        Item(String title, String q, String url) { this.title = title; this.q = q; this.url = url; }
        Item meta(String artist, String thumb, int dur) {
            this.artist = artist == null ? "" : artist; this.thumb = thumb == null ? "" : thumb; this.dur = Math.max(0, dur); return this;
        }
        public org.json.JSONObject json() throws org.json.JSONException {
            return new org.json.JSONObject().put("q", q).put("title", title == null ? "" : title).put("artist", artist).put("thumb", thumb).put("dur", dur);
        }
        /** Bài chọn từ danh sách kết quả trên trang điều khiển (chỉ nhận nguồn đã biết). */
        public static Item from(org.json.JSONObject o) throws Exception {
            String q = o.optString("q", "");
            if (!q.matches("(yt|nct):[\\w-]{3,64}")) throw new Exception("Bài không hợp lệ");
            return new Item(o.optString("title", "Bài hát"), q, null).meta(o.optString("artist"), o.optString("thumb"), o.optInt("dur"));
        }
    }

    /** true khi bộ phát là ExoPlayer: phát thẳng M4A chia đoạn của YouTube (tua được), không cần đổi sang AAC. */
    static volatile boolean fmp4Ok = false;

    /** Ảnh bìa của video YouTube (cỡ vừa, 320x180). */
    static String ytThumb(String id) { return "https://i.ytimg.com/vi/" + id + "/mqdefault.jpg"; }

    /** Tìm để hiện danh sách trên trang điều khiển (chưa lấy link phát). src: youtube | nct. */
    public List<Item> searchList(String q, String src) throws Exception {
        try {
            return "nct".equals(src) ? nct.search(q) : yt().search(q, 20);
        } catch (Exception e) {                              // mạng chập chờn: thử lại một lần
            L.i("Tìm lỗi (" + e.getMessage() + "), thử lại");
            return "nct".equals(src) ? nct.search(q) : yt().search(q, 20);
        }
    }

    private static final String[] PIPED_BUILTIN = {
        "https://api.piped.private.coffee", "https://pipedapi.ducks.party", "https://pipedapi.kavin.rocks",
    };
    private static final String PIPED_LIST =
        "https://raw.githubusercontent.com/TeamPiped/documentation/main/content/docs/public-instances/index.md";

    private static final String[] RADIO_API = System.getProperty("r1.radioApi") != null   // đổi được khi kiểm thử
        ? new String[]{System.getProperty("r1.radioApi")}
        : new String[]{"https://de1.api.radio-browser.info", "https://nl1.api.radio-browser.info",
                       "https://at1.api.radio-browser.info", "https://all.api.radio-browser.info"};
    private volatile int goodRadio = 0;

    private final Cfg cfg;
    private volatile String goodPiped = null;
    private volatile List<String> pipedList = null;
    private volatile long pipedListTime = 0;

    public Music(Cfg cfg) { this.cfg = cfg; }

    // ------------------------------------------------------------------ nhận dạng link (kiểm thử được trên máy tính)

    private static final Pattern YT_ID = Pattern.compile(
        "(?:youtube\\.com/(?:watch\\?(?:.*&)?v=|shorts/|embed/|live/)|youtu\\.be/|music\\.youtube\\.com/watch\\?(?:.*&)?v=)([A-Za-z0-9_-]{11})");

    public static String youtubeId(String s) {
        Matcher m = YT_ID.matcher(s);
        return m.find() ? m.group(1) : null;
    }

    public static boolean isYoutube(String s) { return s.toLowerCase(Locale.US).matches("https?://([a-z0-9-]+\\.)*(youtube\\.com|youtu\\.be)/.*"); }
    public static boolean isZing(String s) { return s.toLowerCase(Locale.US).matches("https?://([a-z0-9-]+\\.)*zingmp3\\.vn/.*"); }

    /** Tên bài lấy từ link Zing: /bai-hat/Mua-Dong-Chua-Bao-Gio-Toi-Uyen-Linh-Vu/ID.html -> "Mua Dong Chua Bao Gio Toi Uyen Linh Vu". */
    public static String zingQuery(String url) {
        String path = url.replaceAll("^https?://[^/]+", "").replaceAll("[?#].*$", "");
        String[] seg = path.split("/");
        String best = "";
        for (String s : seg) {
            if (s.isEmpty() || s.endsWith(".html")) continue;
            if (s.matches("(bai-hat|album|playlist|nghe-si|video-clip|embed|song)")) continue;
            if (s.length() > best.length()) best = s;
        }
        return best.replace('-', ' ').replaceAll("\\s+", " ").trim();
    }

    /** Link trực tiếp tới file/luồng nhạc (không phải trang web). */
    public static boolean isDirectAudio(String s) {
        String low = s.toLowerCase(Locale.US);
        if (!low.matches("https?://.*")) return false;
        if (isYoutube(s) || isZing(s)) return false;
        if (low.matches(".*(nhaccuatui\\.com|spotify\\.com|soundcloud\\.com|tiktok\\.com|facebook\\.com).*")) return false;
        return !low.matches(".*\\.(html?|php|aspx?)(\\?.*)?$");
    }

    // ------------------------------------------------------------------ tìm link

    /** "radio: VOV giao thông" -> "VOV giao thông"; không phải yêu cầu radio thì null. */
    public static String radioQuery(String input) {
        Matcher m = Pattern.compile("(?iu)^\\s*(?:radio|đài|dai)\\s*[:：]?\\s+(.+)$").matcher(input);
        return m.matches() ? m.group(1).trim() : null;
    }

    /** Trả về danh sách bài; bài đầu đã có link phát. */
    private volatile YouTubeSource yt;
    private final NctSource nct = new NctSource();

    private YouTubeSource yt() throws Exception {
        if (System.getProperty("r1.ytOff") != null) throw new Exception("YouTube trên loa bị tắt (kiểm thử)");
        if (System.getProperty("r1.ytError") != null) {                 // kiểm thử: thư viện ném Error như trên Android 5.1
            return YouTubeSource.guard(new java.util.concurrent.Callable<YouTubeSource>() {
                @Override public YouTubeSource call() { throw new NoSuchMethodError("giả lập: URLEncoder.encode(String, Charset)"); }
            });
        }
        if (yt == null) synchronized (this) { if (yt == null) yt = new YouTubeSource(); }
        return yt;
    }

    /**
     * Trả về danh sách bài; bài đầu đã có link phát.
     * Thứ tự: radio · link nhạc trực tiếp · máy chủ nhạc trên máy tính (nếu có) · NhacCuaTui ·
     * YouTube ngay trên loa (NewPipe) · Zing (tìm tên bài trên YouTube) · tìm theo tên (YouTube, rồi NhacCuaTui).
     */
    public List<Item> resolve(String input) throws Exception {
        input = input.trim();
        List<Item> out = new ArrayList<>();
        String rq = radioQuery(input);
        if (rq != null) { out.add(radio(rq)); return out; }
        boolean link = input.matches("(?i)https?://.*");
        if (link && isDirectAudio(input) && !NctSource.isNct(input)) {
            String url = input;
            if (input.matches("(?i)[^?#]+\\.(m4a|mp4|m4b)([?#].*)?"))           // có thể là MP4 chia đoạn: để cổng chuyển tiếp xem và đổi
                url = Relay.register(input, new java.util.LinkedHashMap<String, String>(), "m4a", Relay.AUTO);
            out.add(new Item(input.replaceAll(".*/", ""), input, url));
            return out;
        }
        String server = cfg.s("musicServer").trim().replaceAll("/+$", "");
        if (!server.isEmpty()) {
            try { return viaServer(server, input); }
            catch (Exception e) { L.i("Máy chủ nhạc lỗi, dùng nguồn trên loa: " + e.getMessage()); }
        }
        List<Item> items;
        if (link && NctSource.isNct(input)) {
            String key = NctSource.keyOf(input);
            if (key == null) throw new Exception("Không đọc được link NhacCuaTui");
            items = NctSource.isList(input) ? nct.playlist(key) : single(new Item("NhacCuaTui", "nct:" + key, null));
        } else if (link && isYoutube(input)) {
            String id = youtubeId(input);
            if (id == null && input.contains("list=")) items = yt().playlist(input, 100);
            else if (id != null) items = single(new Item("YouTube", "yt:" + id, null));
            else throw new Exception("Không đọc được link YouTube");
        } else if (link && isZing(input)) {
            L.i("Link Zing không có máy chủ nhạc: tìm bài cùng tên trên YouTube");
            items = searchByName(zingQuery(input));
        } else if (link) {
            throw new Exception("Link này chỉ phát được khi có máy chủ nhạc trên máy tính");
        } else {
            items = searchByName(input);
        }
        Item first = items.get(0);
        try {
            first.url = resolveOne(first);
        } catch (Exception e) {
            if (link || !first.q.startsWith("yt:")) throw e;
            L.i("YouTube lỗi (" + e.getMessage() + "), thử NhacCuaTui");      // ví dụ YouTube tạm chặn mạng
            try {
                items = nct.search(input);
                items.get(0).url = resolveOne(items.get(0));
            } catch (Exception e2) { throw e; }
        }
        return items;
    }

    private static List<Item> single(Item it) { List<Item> l = new ArrayList<>(); l.add(it); return l; }

    /** Tìm theo tên: YouTube trên loa trước, không được thì NhacCuaTui, cuối cùng máy chủ công cộng (nếu bật). */
    private List<Item> searchByName(String q) throws Exception {
        Exception err;
        try { return yt().search(q, 10); }
        catch (Exception e) { err = e; L.i("Tìm YouTube trên loa lỗi: " + e); }
        try { return nct.search(q); }
        catch (Exception e) { L.i("Tìm NhacCuaTui lỗi: " + e.getMessage()); }
        if (cfg.b("musicPiped")) {
            String[] r = pipedSearch(q);
            return single(new Item(r[1], "piped:" + r[0], null));
        }
        throw new Exception("Không tìm được bài “" + q + "”: " + err.getMessage());
    }

    /** Tìm bài theo một câu hát: hỏi các trang lời nhạc tối đa 6 giây, không ra thì tìm thẳng câu hát trên YouTube (YouTube nhận ra lời khá tốt). Bài đầu đã có link phát. */
    List<Item> byLyrics(final String lyric) throws Exception {
        java.util.concurrent.FutureTask<String> f = new java.util.concurrent.FutureTask<>(new java.util.concurrent.Callable<String>() { @Override public String call() {
            return songFromHits(lyric, WebSearch.search("lời bài hát \"" + lyric + "\"", 6));
        } });
        Thread t = new Thread(f, "loi-bai-hat"); t.setDaemon(true); t.start();
        String name = null;
        try { name = f.get(6, java.util.concurrent.TimeUnit.SECONDS); } catch (Exception e) { L.i("Trang lời nhạc không kịp trả lời"); }
        L.i("Tìm theo lời “" + lyric + "”: " + (name == null ? "hỏi thẳng YouTube" : name));
        if (name != null) return resolve(name);
        List<Item> l = new ArrayList<>(searchByName("lời bài hát " + lyric));
        for (int i = 0; i < l.size(); i++) if (!Commands.plain(l.get(i).title).matches(".*\\b(?:karaoke|beat|tone nam|tone nu|cover|remix|reaction)\\b.*")) { l.add(0, l.remove(i)); break; }      // ưu tiên bản có người hát
        l.get(0).url = resolveOne(l.get(0));
        return l;
    }

    /** Tên bài (kèm ca sĩ) trong tiêu đề trang lời nhạc: "Lời bài hát Em ơi lên phố - Minh Vương M4U | ..."; chỉ tin khi phần trích có câu hát đó. */
    static String songFromHits(String lyric, List<WebSearch.Hit> hits) {
        String ly = Commands.plain(lyric);
        String[] w = ly.split(" ");
        for (WebSearch.Hit h : hits) {
            String t = h.title.replaceAll("(?iu)\\(.*?\\)|\\[.*?\\]", " ");
            if (!(t + " " + h.url).matches("(?iu).*(?:lời bài hát|loi-bai-hat|lời nhạc|lyrics?|hợp âm|hop-am|hopam|bai-hat|genius\\.com|zingmp3|nhaccuatui).*")) continue;
            String body = " " + Commands.plain(h.title + " " + h.snippet) + " ";
            if (!body.contains(" " + ly + " ")) {
                int n = 0;
                for (int i = 0; i + 2 < w.length; i++) if (body.contains(" " + w[i] + " " + w[i + 1] + " " + w[i + 2] + " ")) n++;
                if (w.length < 3 || n * 2 < w.length - 2) continue;
            }
            t = t.replaceFirst("(?iu)^.*?(?:lời bài hát|lời nhạc|hợp âm(?: bài hát)?|lyrics?(?: bài hát)?)\\s*[:\\-–|]?\\s*(?=\\S)", "").replaceAll("(?iu)[|•·].*$", " ").replaceAll("(?iu)\\b(?:lyrics?|lời bài hát|kèm hợp âm|hợp âm|chuẩn|mới nhất|full|mp3|zing|nhaccuatui)\\b", " ").replaceAll("[\"“”]", " ");
            String[] part = t.split("\\s+[-–—]\\s+");
            String r = (part[0] + (part.length > 1 ? " " + part[1] : "")).replaceAll("\\s+", " ").replaceAll("[\\s.,…-]+$", "").trim();
            if (r.length() >= 2 && r.length() <= 80) return r;
        }
        return null;
    }

    /** Lấy link phát cho một bài trong danh sách (khi tới lượt). */
    public String resolveOne(Item it) throws Exception {
        if (it.url != null && !Relay.gone(it.url)) return it.url;
        if (it.q.startsWith("yt:")) {
            final String id = it.q.substring(3);
            YouTubeSource.Audio a = yt().audio(id);
            if (it.title == null || it.title.equals("YouTube")) it.title = a.title;
            if (it.thumb.isEmpty()) it.thumb = ytThumb(it.q.substring(3));
            // M4A của YouTube là MP4 chia đoạn: Android 5.1 không phát được -> đổi sang AAC ADTS khi chuyển tiếp
            Relay.Renew again = new Relay.Renew() { @Override public Relay.Link again() throws Exception {
                YouTubeSource.Audio b = yt().audio(id);
                return new Relay.Link(b.url, b.headers);
            } };
            boolean conv = "m4a".equals(a.ext) && !fmp4Ok;
            return Relay.register(new Relay.Link(a.url, a.headers), conv ? "aac" : a.ext, conv ? Relay.TRANSMUX : Relay.PASS, again);
        }
        if (it.q.startsWith("nct:")) return nct.stream(it.q.substring(4));
        if (it.q.startsWith("piped:")) return pipedStream(it.q.substring(6))[0];
        return resolve(it.q).get(0).url;
    }

    /** YouTube nhất quyết từ chối: tìm đúng bài đó trên NhacCuaTui. null = không có bản nào chắc chắn khớp. */
    String instead(Item it) {
        if (!it.q.startsWith("yt:") || it.swapped || it.title == null) return null;
        try {
            for (Item o : nct.search(songQuery(it.title))) {
                if (!sameSong(it.title, it.artist, o.title, o.artist)) continue;
                String u;
                try { u = nct.stream(o.q.substring(4)); } catch (Exception vip) { continue; }
                it.swapped = true;
                L.i("Chuyển sang bản trên NhacCuaTui: " + o.title + " - " + o.artist);
                return u;
            }
        } catch (Exception e) { L.i("Tìm bản thay thế lỗi: " + e.getMessage()); }
        return null;
    }

    /** Tên video YouTube -> chữ để tìm bài: bỏ ngoặc, số chương trình, "official mv"... */
    static String songQuery(String title) {
        return title.replaceAll("\\([^)]*\\)|\\[[^\\]]*\\]|【[^】]*】", " ")
                .replaceAll("(?iu)\\b(pbn|paris by night|asia)\\s*\\d+\\b", " ")
                .replaceAll("(?iu)\\b(official|music video|lyrics?|video|audio|mv|4k|hd|karaoke|live)\\b", " ")
                .replaceAll("[|/\"“”#•–—:-]+", " ").replaceAll("\\s+", " ").trim();
    }

    /** Cùng bài và cùng ca sĩ (có dấu, không phân biệt hoa thường): thà bỏ qua còn hơn phát nhầm bài. */
    static boolean sameSong(String ytTitle, String channel, String name, String artist) {
        String t = " " + words(ytTitle) + " ", all = t + words(channel) + " ", n = words(name.replaceAll("\\([^)]*\\)", " "));
        if (n.isEmpty() || !t.contains(" " + n + " ")) return false;
        for (String a : artist.split("(?iu),|&|;|\\bft\\.?|\\bfeat\\.?")) {
            String w = words(a);
            if (!w.isEmpty() && all.contains(" " + w + " ")) return !w.equals(n);
        }
        return false;
    }

    private static String words(String s) {
        return java.text.Normalizer.normalize(s == null ? "" : s, java.text.Normalizer.Form.NFC).toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
    }

    private List<Item> viaServer(String server, String input) throws Exception {
        HttpURLConnection c = Net.open(server + "/resolve?q=" + URLEncoder.encode(input, "UTF-8"), "GET");
        Net.Resp r = Net.send(c, null, 5000, 60000);
        String body = r.text();
        if (!body.trim().startsWith("{")) throw new Exception("Máy chủ nhạc trả về " + r.code);
        JSONObject o = new JSONObject(body);
        if (!o.optBoolean("ok")) throw new Exception(o.optString("error", "không rõ lỗi"));
        List<Item> out = new ArrayList<>();
        out.add(new Item(o.optString("title", input), input, server + o.getString("stream")));
        JSONArray e = o.optJSONArray("entries");
        for (int i = 1; e != null && i < e.length(); i++) {
            JSONObject x = e.getJSONObject(i);
            out.add(new Item(x.optString("title", ""), x.optString("q"), null));
        }
        return out;
    }

    // ------------------------------------------------------------------ Radio Browser (danh bạ đài miễn phí)

    private static Net.Resp radioGet(String url) throws Exception {
        HttpURLConnection c = Net.open(url, "GET");
        c.setRequestProperty("User-Agent", "R1TroLy/1.4");   // Radio Browser đề nghị ghi rõ tên ứng dụng
        return Net.send(c, null, 5000, 12000);
    }

    /** Các kênh VOV có sẵn (link phát công khai), không phụ thuộc danh bạ radio. */
    static String vovUrl(String name) {
        String p = Commands.plain(name).replace(" ", "");
        if (p.matches("vov1|vov")) return "https://str.vov.gov.vn/vovlive/vov1vov5Vietnamese.sdp_aac/playlist.m3u8";
        if (p.matches("vov[2-5]")) return "https://audio-lss.vov.vn/live/" + p + ".m3u8";
        if (p.startsWith("vovgt") || p.startsWith("vovgiaothong")) {
            return p.matches(".*(hcm|hochiminh|saigon|tphcm|tp).*") ? "https://play.vovgiaothong.vn/live/gthcm/playlist.m3u8"
                    : "https://play.vovgiaothong.vn/live/gthn/playlist.m3u8";
        }
        return null;
    }

    static String vovName(String name) {
        String p = Commands.plain(name).replace(" ", "");
        if (p.matches("vov[1-5]?")) return p.equals("vov") ? "VOV1" : "VOV" + p.substring(3);
        return vovUrl(name) != null && vovUrl(name).contains("gthcm") ? "VOV Giao thông TP.HCM" : "VOV Giao thông Hà Nội";
    }

    /** Tìm đài theo tên (ưu tiên đài Việt Nam, đài đang hoạt động, nhiều người nghe). */
    public Item radio(String name) throws Exception {
        String canon = Commands.radioName(name);       // "vê ô vê một", "đài giao thông"... -> tên chuẩn
        if (canon != null) name = canon;
        String vov = vovUrl(name);
        if (vov != null) return new Item("Radio " + vovName(name), "radio: " + name, vov).meta("Đài Tiếng nói Việt Nam", "", 0);
        Exception last = null;
        for (int k = 0; k < RADIO_API.length; k++) {
            int h = (goodRadio + k) % RADIO_API.length;
            String api = RADIO_API[h];
            try {
                String q = URLEncoder.encode(name, "UTF-8");
                String common = "&hidebroken=true&order=clickcount&reverse=true&limit=20";
                JSONArray a = new JSONArray(radioGet(api + "/json/stations/search?name=" + q + "&countrycode=VN" + common).text());
                if (a.length() == 0) a = new JSONArray(radioGet(api + "/json/stations/search?name=" + q + common).text());
                goodRadio = h;
                JSONObject best = null;
                for (int i = 0; i < a.length(); i++) {
                    JSONObject s = a.getJSONObject(i);
                    String codec = s.optString("codec", "").toUpperCase(Locale.US);
                    String u = s.optString("url_resolved", s.optString("url", ""));
                    if (u.isEmpty() || s.optInt("lastcheckok", 1) != 1) continue;
                    // Nhiều đài HLS (VOV) ghi codec "UNKNOWN": vẫn phát được; chỉ bỏ định dạng loa không đọc được
                    if (codec.matches(".*(FLV|WMA|WMV|MP4V|H264|FLAC|VIDEO).*")) continue;
                    best = s;
                    break;
                }
                if (best == null) throw new Exception("Không tìm thấy đài \"" + name + "\"");
                final String uuid = best.optString("stationuuid", "");
                final String base = api;
                if (!uuid.isEmpty()) new Thread(new Runnable() {            // báo một lượt nghe cho danh bạ
                    @Override public void run() { try { radioGet(base + "/json/url/" + uuid); } catch (Exception ignored) { } }
                }).start();
                String title = "Radio " + best.optString("name", name).trim();
                String url = playable(best.optString("url_resolved", best.optString("url")));
                return new Item(title, "radio: " + name, url);
            } catch (Exception e) {
                last = e;
                if (e.getMessage() != null && e.getMessage().startsWith("Không tìm thấy đài")) throw e;
            }
        }
        throw new Exception("Không kết nối được danh bạ radio" + (last != null ? " (" + last.getMessage() + ")" : ""));
    }

    static boolean isPlaylistFile(String url) {
        String p = url.toLowerCase(Locale.US).replaceAll("[?#].*$", "");
        return p.endsWith(".pls") || p.endsWith(".m3u");
    }

    /**
     * Trình phát Android không mở được file danh sách .pls / .m3u: đọc file để lấy link phát thật.
     * .m3u chứa HLS -> đổi đuôi thành .m3u8 để Android nhận ra luồng HLS.
     */
    static String playlistTarget(String url, String body) {
        if (body.contains("#EXT-X-")) {
            return url.replaceFirst("(?i)\\.m3u(?=$|[?#])", ".m3u8");
        }
        for (String line : body.split("\\r?\\n")) {
            String l = line.trim();
            if (l.matches("(?i)file\\d+=https?://.*")) return l.substring(l.indexOf('=') + 1).trim();
            if (l.matches("(?i)https?://.*")) return l;
        }
        return null;
    }

    private String playable(String url) {
        if (!isPlaylistFile(url)) return url;
        try {
            HttpURLConnection c = Net.open(url, "GET");
            c.setRequestProperty("User-Agent", "R1TroLy/1.4");
            Net.Resp r = Net.send(c, null, 5000, 10000);
            String body = r.text();
            String t = r.code == 200 ? playlistTarget(url, body.length() > 20000 ? body.substring(0, 20000) : body) : null;
            if (t != null) { L.i("Danh sách đài -> " + t); return t; }
        } catch (Exception e) { L.i("Không đọc được danh sách đài: " + e.getMessage()); }
        return url;
    }

    // ------------------------------------------------------------------ Piped

    private List<String> pipedInstances() {
        List<String> list = new ArrayList<>();
        String forced = System.getProperty("r1.piped");                // chỉ dùng khi kiểm thử
        if (forced != null) { for (String s : forced.split(",")) list.add(s.trim()); return list; }
        if (goodPiped != null) list.add(goodPiped);
        List<String> dyn = pipedList;
        if (dyn == null || System.currentTimeMillis() - pipedListTime > 12 * 3600 * 1000L) {
            try {
                Net.Resp r = Net.send(Net.open(PIPED_LIST, "GET"), null, 5000, 10000);
                List<String> found = new ArrayList<>();
                Matcher m = Pattern.compile("\\|\\s*(https://[A-Za-z0-9.-]+)/?\\s*\\|").matcher(r.text());
                while (m.find()) found.add(m.group(1));
                if (!found.isEmpty()) { pipedList = dyn = found; pipedListTime = System.currentTimeMillis(); }
            } catch (Exception e) { L.i("Không tải được danh sách máy chủ Piped: " + e.getMessage()); }
        }
        for (String s : PIPED_BUILTIN) if (!list.contains(s)) list.add(s);
        if (dyn != null) for (String s : dyn) if (!list.contains(s)) list.add(s);
        return list;
    }

    private interface PipedCall { String[] run(String inst) throws Exception; }

    private String[] tryPiped(PipedCall call, int maxTries) throws Exception {
        Exception last = null;
        int n = 0;
        for (String inst : pipedInstances()) {
            if (n++ >= maxTries) break;
            try {
                String[] r = call.run(inst);
                goodPiped = inst;
                return r;
            } catch (Exception e) {
                last = e;
                if (inst.equals(goodPiped)) goodPiped = null;
            }
        }
        throw new Exception("Các máy chủ YouTube công cộng đều không dùng được" + (last != null ? " (" + last.getMessage() + ")" : "")
                + ". Nên chạy máy chủ nhạc trên máy tính, hoặc nghe radio (ví dụ: mở đài VOV1).");
    }

    private static JSONObject getJson(String url) throws Exception {
        Net.Resp r = Net.send(Net.open(url, "GET"), null, 5000, 12000);
        String t = r.text().trim();
        if (r.code != 200 || !t.startsWith("{")) throw new Exception("HTTP " + r.code);
        return new JSONObject(t);
    }

    private String[] pipedSearch(final String q) throws Exception {
        return tryPiped(new PipedCall() {
            @Override public String[] run(String inst) throws Exception {
                for (String filter : new String[]{"music_songs", "videos"}) {
                    JSONObject o = getJson(inst + "/search?q=" + URLEncoder.encode(q, "UTF-8") + "&filter=" + filter);
                    JSONArray items = o.optJSONArray("items");
                    for (int i = 0; items != null && i < items.length(); i++) {
                        JSONObject it = items.getJSONObject(i);
                        String id = youtubeId("https://youtube.com" + it.optString("url"));
                        if (id != null) return new String[]{id, it.optString("title", q)};
                    }
                }
                throw new Exception("không tìm thấy");
            }
        }, 6);
    }

    private String[] pipedStream(final String id) throws Exception {
        return tryPiped(new PipedCall() {
            @Override public String[] run(String inst) throws Exception {
                JSONObject o = getJson(inst + "/streams/" + id);
                JSONArray a = o.optJSONArray("audioStreams");
                if (a == null || a.length() == 0) throw new Exception("không có âm thanh");
                String best = null; int bestRate = -1;
                for (int i = 0; i < a.length(); i++) {
                    JSONObject s = a.getJSONObject(i);
                    String url = s.optString("url", "");
                    if (url.isEmpty()) continue;
                    boolean mp4 = s.optString("mimeType").startsWith("audio/mp4");
                    int rate = s.optInt("bitrate", 0) + (mp4 ? 10000000 : 0);   // ưu tiên AAC (m4a)
                    if (rate > bestRate) { bestRate = rate; best = url; }
                }
                if (best == null) throw new Exception("không có link");
                return new String[]{best, o.optString("title", id)};
            }
        }, 8);
    }
}
