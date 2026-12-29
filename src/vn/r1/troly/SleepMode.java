package vn.r1.troly;

import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Chế độ đi ngủ + âm thanh thư giãn. Trộn các nguồn của Ambient và phát thẳng ra loa; trợ lý nghe / nói thì tự nhỏ lại,
 * gần hết giờ thì nhỏ dần rồi tắt. "mode" = chế độ ngủ thật (đèn mờ dần, giảm âm lượng); không có mode = chỉ bật vài tiếng cho dễ chịu.
 */
final class SleepMode {
    interface Env {
        boolean busy(); int volume(); void setVolume(int pct);
        /** Nhạc của loa đang phát. */
        boolean music();
        /** Độ to của nhạc 0..1 (nhỏ dần lúc gần hết giờ ngủ). */
        void fadeMusic(float g);
        /** Hết giờ ngủ: tắt nhạc. */
        void ended();
    }

    private final Cfg cfg;
    private final Env env;
    private final Map<String, Integer> mix = new LinkedHashMap<>();
    private Ambient.Mix engine;
    private Thread thread;
    private volatile boolean mode, closing, endless, fading;
    private volatile long endAt = 0, startedAt = 0, closeAt = 0, closeLen = 1;
    private int volBefore = -1, volSet = -1;

    SleepMode(Cfg cfg, Env env) { this.cfg = cfg; this.env = env; }

    volatile boolean light = false;                       // đang ngủ mà người dùng gọi bật đèn
    /** Báo thức tới: lấy lại âm lượng cũ (−1 nếu chế độ ngủ không đổi âm lượng). */
    synchronized int takeVolume() { int v = volBefore >= 0 && Math.abs(env.volume() - volSet) <= 7 ? volBefore : -1; volBefore = -1; return v; }

    /** Im tiếng nhưng vẫn trong chế độ ngủ (đèn vẫn tắt, âm lượng vẫn nhỏ). */
    synchronized boolean hush(double fade) {
        boolean m = mode, was = on();
        if (!m) return stop(fade);
        int v = volBefore; volBefore = -1;                    // stop() trả âm lượng cũ: hoãn lại tới lúc thoát chế độ ngủ
        stop(fade);
        mode = true;
        volBefore = v;
        return was;
    }

    /** Mỗi phút: quên tắt quá 10 tiếng thì tự thoát. */
    void tick() { if (mode && since() > 10 * 3600000L) { L.i("Chế độ ngủ: đã 10 tiếng, tự tắt"); stop(20); } }

    boolean on() { return thread != null && !closing; }
    boolean mode() { return mode; }
    int minutesLeft() { long e = endAt; return e <= 0 ? 0 : (int) Math.max(1, (e - System.currentTimeMillis() + 59999) / 60000); }
    long since() { return System.currentTimeMillis() - startedAt; }

    private int defMinutes() { return Math.max(0, Math.min(720, cfg.i("sleepMin"))); }

    /** Mỗi giây: nhạc mở trong giờ ngủ cũng tự tắt theo giờ, 2 phút cuối nhỏ dần. */
    void second() {
        boolean over = false;
        float g = 1;
        synchronized (this) {
            boolean music = mode && env.music();
            if (music && endAt == 0 && !endless && night()) timer(defMinutes());          // tiếng mưa đã tắt, giờ mở nhạc: tính giờ lại
            long left = endAt - System.currentTimeMillis();
            if (mode && endAt > 0 && left <= 0 && thread == null) { endAt = 0; over = true; }
            else if (music && endAt > 0) g = left <= 0 ? 0 : (float) master(false, 1, left, 0, false);
        }
        if (over) { over(); return; }
        if (g < 1 || fading) { fading = g < 1; env.fadeMusic(g); }
    }

    /** Cho bài thử: coi như vừa hết giờ. */
    synchronized void expire() { endAt = System.currentTimeMillis() - 1; }

    private void over() { L.i("Giờ ngủ: hết giờ, tắt nhạc"); env.ended(); fading = false; env.fadeMusic(1); }

    /** Còn là giờ ngủ: sáng dậy quên thoát chế độ ngủ mà mở nhạc thì cứ phát bình thường. */
    boolean night() { return mode && (endAt > 0 || since() < 5 * 3600000L); }

    /** Câu nói thêm về giờ tự tắt: ", tự tắt sau 1 tiếng". */
    String leftText() { int m = minutesLeft(); return m > 0 ? ", tự tắt sau " + Timers.speakDur(m * 60000L) : endless ? ", phát tới sáng" : ""; }

    /** Bật chế độ ngủ để nghe nhạc: không phát tiếng thiên nhiên. */
    synchronized void startQuiet(int minutes) {
        stop(1);
        begin();
        timer(minutes < 0 ? defMinutes() : minutes);
        L.i("Chế độ đi ngủ kèm nhạc" + leftText());
    }

    /** Bật chế độ ngủ. sounds rỗng = bộ trộn lần trước. minutes: 0 = tới sáng, -1 = theo cài đặt. */
    synchronized void start(Map<String, Integer> sounds, int minutes) {
        begin();
        Map<String, Integer> m = sounds == null || sounds.isEmpty() ? Ambient.mix(cfg.s("sleepMix")) : sounds;
        play(m, minutes);
        L.i("Chế độ đi ngủ: " + Ambient.text(mix) + (endAt > 0 ? ", tự tắt sau " + (endAt - System.currentTimeMillis() + 30000) / 60000 + " phút" : ", tới sáng"));
    }

    private void begin() {
        mode = true;
        light = false;
        startedAt = System.currentTimeMillis();
        int cap = cfg.i("sleepVol");
        if (cap > 0 && volBefore < 0) { int v = env.volume(); if (v > cap) { volBefore = v; volSet = cap; env.setVolume(cap); } }
    }

    /** Thay cả bộ trộn. */
    synchronized void play(Map<String, Integer> m, int minutes) {
        for (String id : new java.util.ArrayList<>(mix.keySet())) if (!m.containsKey(id)) put(id, 0);
        for (Map.Entry<String, Integer> e : m.entrySet()) put(e.getKey(), e.getValue());
        timer(minutes < 0 ? defMinutes() : minutes);
        remember();
    }

    /** Chỉnh một tiếng (0 = tắt). Tắt hết tiếng thì dừng. */
    synchronized void set(String id, int vol) {
        if (Ambient.sound(id) == null) throw new IllegalArgumentException("Không có âm thanh này");
        boolean first = !on();
        put(id, vol);
        if (first && vol > 0) timer(defMinutes());
        if (mix.isEmpty() && !mode) stop(); else remember();
    }

    synchronized void timer(int minutes) { endless = minutes <= 0; endAt = minutes <= 0 ? 0 : System.currentTimeMillis() + minutes * 60000L; }

    private void put(String id, int vol) {
        vol = Math.min(100, vol);
        if (vol <= 0) mix.remove(id); else mix.put(id, vol);
        if (engine == null) { if (vol <= 0) return; engine = new Ambient.Mix(); }
        engine.set(id, vol);
        if (vol > 0) {
            final Ambient.Mix m = engine;
            Tapes.fetch(id, new Tapes.Ready() { @Override public void run(String x) { m.renew(x); } });
            run();
        }
    }

    private void remember() { if (!mix.isEmpty()) try { cfg.update(new JSONObject().put("sleepMix", Ambient.text(mix))); } catch (Exception ignored) { } }

    boolean has(String id) { synchronized (this) { return mix.containsKey(id); } }
    synchronized Map<String, Integer> now() { return new LinkedHashMap<>(mix); }

    /** Tắt êm trong vài giây, trả âm lượng cũ. */
    void stop() { stop(3); }

    synchronized boolean stop(double fade) {
        boolean was = on() || mode;
        mode = false;
        endAt = 0;
        mix.clear();
        if (thread != null) { closing = true; closeLen = Math.max(1, (long) (fade * 1000)); closeAt = System.currentTimeMillis() + closeLen; }
        else restore();
        return was;
    }

    private synchronized void restore() {
        if (volBefore >= 0 && Math.abs(env.volume() - volSet) <= 7) env.setVolume(volBefore);      // người dùng đã chỉnh tay thì thôi
        volBefore = -1;
    }

    private void run() {
        if (closing && engine != null) for (String x : Ambient.SOUNDS) { String id = x.substring(0, x.indexOf('|')); if (!mix.containsKey(id)) engine.set(id, 0); }   // bật tiếng mới lúc đang tắt êm: các tiếng cũ không được sống lại
        closing = false;
        if (thread != null) return;
        final Ambient.Mix m = engine;
        thread = new Thread(new Runnable() { @Override public void run() { loop(m); } }, "sleep-sound");
        thread.start();
    }

    /** Độ to chung lúc này: nhường trợ lý, nhỏ dần 2 phút cuối, tắt êm. */
    static double master(boolean busy, double duck, long left, long closeLeft, boolean closing) {
        double g = busy ? duck : 1;
        if (left > 0 && left < 120000) g *= Math.pow(left / 120000.0, 1.3);
        if (closing) g *= Math.max(0, Math.min(1, closeLeft / 3000.0));
        return g;
    }

    private void loop(Ambient.Mix m) {
        AudioTrack t = null;
        try {
            int min = AudioTrack.getMinBufferSize(Ambient.RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT), n = Ambient.RATE / 25;
            t = new AudioTrack(AudioManager.STREAM_MUSIC, Ambient.RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(min, n * 2 * 16), AudioTrack.MODE_STREAM);
            t.play();
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO);
            short[] b = new short[n];
            double g = 0;
            while (true) {
                long now = System.currentTimeMillis();
                if (closing && now >= closeAt) break;
                if (endAt > 0 && now >= endAt && !closing) { L.i("Âm thanh ngủ: hết giờ, đã tắt"); if (mode) over(); hush(.1); continue; }
                double to = master(env.busy(), Math.max(0, Math.min(60, cfg.i("sleepDuck"))) / 100.0, endAt > 0 ? endAt - now : 0, (closeAt - now) * 3000 / closeLen, closing);
                g += (to - g) * (to < g ? .35 : .06);                    // nhường nhanh (~0,2 giây), to lại từ từ (~1 giây)
                t.setVolume((float) g);
                m.fill(b, n);
                if (t.write(b, 0, n) < 0) throw new Exception("AudioTrack lỗi");
                synchronized (this) { if (m.empty() && mix.isEmpty() && !mode) break; }
            }
        } catch (Throwable e) { L.e("Âm thanh ngủ", e);
        } finally {
            if (t != null) { try { t.pause(); t.flush(); t.stop(); } catch (Exception ignored) { } t.release(); }
            boolean again;
            synchronized (this) {
                thread = null;
                again = !mix.isEmpty() && !closing;                       // vừa có người bật lại lúc đang tắt
                closing = false;
                engine = null;
                if (!again && !mode) restore();
            }
            if (!again) Tapes.drop();
            if (again) try { Thread.sleep(500); synchronized (this) { for (Map.Entry<String, Integer> e : new LinkedHashMap<>(mix).entrySet()) put(e.getKey(), e.getValue()); } } catch (InterruptedException ignored) { }
        }
    }

    JSONObject json() throws Exception {
        JSONObject l = new JSONObject();
        for (Map.Entry<String, Integer> e : now().entrySet()) l.put(e.getKey(), e.getValue());
        long end = endAt;
        return new JSONObject().put("on", on() || mode).put("mode", mode).put("mix", l).put("left", end > 0 ? Math.max(0, end - System.currentTimeMillis()) : 0);
    }

    static JSONObject catalog() throws Exception {
        JSONArray s = new JSONArray(), p = new JSONArray();
        for (String x : Ambient.SOUNDS) s.put(x);
        for (String x : Ambient.PRESETS) p.put(x);
        return new JSONObject().put("ok", true).put("sounds", s).put("presets", p);
    }

    // ------------------------------------------------------------------ hiểu câu nói

    /** Kết quả: op = on | off | only | up | down | mode | exit | stop | list; ids = các tiếng; minutes = -1 nếu không nói. */
    static final class Say {
        final String op; final java.util.List<String> ids; final int minutes;
        String also = "";                                       // op = music: câu mở nhạc đi kèm ("mở bài lạc trôi")
        Say(String op, java.util.List<String> ids, int minutes) { this.op = op; this.ids = ids; this.minutes = minutes; }
        @Override public String toString() { return op + (also.isEmpty() ? "" : " [" + also + "]") + (ids.isEmpty() ? "" : " " + android_join(ids)) + (minutes >= 0 ? " " + minutes + "p" : ""); }
        private static String android_join(java.util.List<String> l) { StringBuilder b = new StringBuilder(); for (String s : l) b.append(b.length() > 0 ? "+" : "").append(s); return b.toString(); }
    }

    private static final String PO = "(?:(?:hãy|làm ơn|bạn|loa|em|cho tôi|cho mình|cho em|cho anh|cho chị|giúp tôi|giúp mình|giúp|tôi muốn|mình muốn|muốn) )*";
    private static final String EN = "(?: (?:đi|nhé|nha|nào|với|giùm|giúp tôi|giúp mình|luôn|thôi|cái|chút|một chút|tí|một tí|lại|lên|hộ|ngay|bây giờ))*";
    private static final Pattern MODE = Pattern.compile("^" + PO + "(?:(?:bật|mở|vào|chuyển sang|chuyển qua|kích hoạt|bắt đầu) )?(?:chế độ (?:đi )?ngủ|chế độ ban đêm đi ngủ|giờ đi ngủ|(?:tôi |mình |em |con )?đi ngủ(?: đây| thôi)?|ngủ thôi|(?:chúc )?ngủ ngon(?: nhé loa| loa)?)" + EN + "$");
    private static final Pattern NIGHT_MUSIC = Pattern.compile("^(.*?(?:chế độ (?:đi )?ngủ|đi ngủ))( " + Timers.DUR.pattern() + ")?(?: rồi| và| với| kèm| cùng| xong| thì)* ((?:bật|mở|phát|nghe|cho nghe) (?:thêm )?(?:nhạc|bài|bài hát|đài|radio|kênh|vov|danh sách|ca khúc|playlist)(?: .+)?)$");
    private static final Pattern MUSIC_NIGHT = Pattern.compile("^" + PO + "((?:bật|mở|phát|nghe|cho nghe) .+?)(?: rồi| và| với| kèm| cùng| xong)+(?: bật| mở| vào| chuyển sang)? chế độ (?:đi )?ngủ" + EN + "$");
    /** Câu này mở nhạc / đài được. */
    private static boolean opens(String s) {
        if (s.contains(" ngủ") && s.contains("chế độ")) return false;
        Commands.Cmd c = Commands.parse(s);
        return c != null && (c.type == Commands.Type.MUSIC || c.type == Commands.Type.PLAY || c.type == Commands.Type.RADIO || c.type == Commands.Type.LYRIC || c.type == Commands.Type.FAV && c.value == 2 || c.type == Commands.Type.PLIST && c.value == 2);
    }
    private static final Pattern EXIT = Pattern.compile("^" + PO + "(?:(?:tắt|thoát|dừng|ngừng|hủy|huỷ|kết thúc|ra khỏi|thoát khỏi) )(?:chế độ )(?:đi )?ngủ" + EN + "$|^(?:tôi |mình |em )?(?:dậy|thức dậy|ngủ dậy) rồi" + EN + "$");
    private static final Pattern STOP = Pattern.compile("^" + PO + "(?:tắt|dừng|ngừng|bỏ) (?:hết |tất cả |toàn bộ )*(?:các |mọi )?(?:âm thanh|hiệu ứng|hiệu ứng âm thanh|âm thanh ngủ|âm thanh thư giãn|tiếng nền|tiếng ồn)(?: (?:đang phát|thư giãn|đi ngủ|ngủ))*" + EN + "$");
    private static final Pattern LIST = Pattern.compile("^" + PO + "(?:có|đọc|liệt kê|kể) (?:những |các )?(?:âm thanh|tiếng|hiệu ứng)(?: âm thanh)?(?: (?:ngủ|thư giãn|đi ngủ))?(?: (?:nào|gì))*" + EN + "$");
    private static final Pattern VERB = Pattern.compile("^" + PO + "(chỉ để|chỉ bật|chỉ mở|chỉ cho|đổi sang|chuyển sang|đổi thành|bật thêm|mở thêm|thêm|bật|mở|phát|cho nghe|nghe|cho|tăng|giảm|vặn nhỏ|vặn to|tắt|dừng|ngừng|bỏ|thôi) (.+)$");

    static Say parse(String norm, boolean playing) {
        String n = Timers.prep(norm);
        if (n.isEmpty() || n.split(" ").length > 18) return null;
        String q = " " + n + " ";
        if (q.contains(" là gì ") || q.contains(" tại sao ") || q.contains(" vì sao ")) return null;
        boolean both = NIGHT_MUSIC.matcher(n).matches() || MUSIC_NIGHT.matcher(n).matches();
        if (!both && (q.contains(" bài hát ") || q.contains(" bài ") || q.contains(" video "))) return null;
        int min = -1;
        Matcher d = Pattern.compile(" (?:trong|sau|khoảng|hẹn giờ|tắt sau|rồi tắt sau) (" + Timers.DUR.pattern() + ")(?: nữa)?(?: thì tắt| rồi tắt)?(?= |$)").matcher(n);
        if (d.find()) { long ms = Timers.duration(d.group(1)); if (ms > 0) { min = (int) Math.max(1, ms / 60000); n = (n.substring(0, d.start()) + n.substring(d.end())).trim(); } }
        else if (q.contains(" tới sáng ") || q.contains(" đến sáng ") || q.contains(" cả đêm ") || q.contains(" suốt đêm ")) { min = 0; n = n.replaceAll(" (?:tới sáng|đến sáng|cả đêm|suốt đêm)", "").trim(); }
        if (min < 0) { Matcher b = Pattern.compile("^(.*chế độ (?:đi )?ngủ) (" + Timers.DUR.pattern() + ")$").matcher(n); if (b.matches()) { long ms = Timers.duration(b.group(2)); if (ms > 0) { min = (int) Math.max(1, ms / 60000); n = b.group(1); } } }
        if (both) {                                                     // "bật chế độ ngủ và mở nhạc nhẹ", "mở bài lạc trôi rồi bật chế độ ngủ"
            Matcher a = NIGHT_MUSIC.matcher(n), b = MUSIC_NIGHT.matcher(n);
            String also = a.matches() && MODE.matcher(a.group(1)).matches() && words(a.group(a.groupCount()), true) == null ? a.group(a.groupCount()) : b.matches() ? b.group(1) : null;
            if (also != null && min < 0 && a.matches() && a.group(2) != null) { long ms = Timers.duration(a.group(2).trim()); if (ms > 0) min = (int) Math.max(1, ms / 60000); }
            if (also != null && opens(also)) { Say s = new Say("music", new java.util.ArrayList<String>(), min); s.also = also; return s; }
            if (q.contains(" bài hát ") || q.contains(" bài ") || q.contains(" video ")) return null;
        }
        if (min > 0 && !q.contains(" chế độ ") && q.contains(" đi ngủ ") && !q.contains(" tiếng ")) return null;        // "đi ngủ sau 30 phút": hẹn giờ tắt nhạc (Timers)
        java.util.List<String> ids = new java.util.ArrayList<>();
        if (EXIT.matcher(n).matches()) return new Say("exit", ids, -1);
        if (STOP.matcher(n).matches()) return new Say("stop", ids, -1);
        if (playing && n.matches("(?:tắt|dừng|ngừng) (?:hết|tất cả|hết đi|hết luôn|hết nhé)")) return new Say("stop", ids, -1);
        if (LIST.matcher(n).matches()) return new Say("list", ids, -1);
        Matcher mw = Pattern.compile("^(.*?(?:chế độ (?:đi )?ngủ|đi ngủ))(?: với| có| cùng| kèm| và)?(?: bật| mở)? (.+)$").matcher(n);      // "bật chế độ ngủ với tiếng mưa và tiếng sấm"
        if (mw.matches() && MODE.matcher(mw.group(1)).matches()) { java.util.List<String> w = words(mw.group(2), true); if (w != null) return new Say("mode", w, min); }
        if (MODE.matcher(n).matches()) return new Say("mode", ids, min);
        // "tiếng mưa to hơn", "cho tiếng sấm nhỏ lại"
        Matcher l = Pattern.compile("^" + PO + "(?:(?:cho|để|chỉnh|vặn|tăng|giảm) )?(.+?) (to|lớn|nhỏ|bé)(?: (?:hơn|lên|lại|xuống|đi|bớt|nữa|chút|một chút|tí))*" + EN + "$").matcher(n);
        if (l.matches()) { java.util.List<String> w = words(l.group(1), playing); if (w != null) return new Say(l.group(2).matches("to|lớn") ? "up" : "down", w, -1); }
        Matcher v = VERB.matcher(n);
        if (!v.matches()) { java.util.List<String> w = n.startsWith("tiếng ") ? words(n, false) : null; return w == null ? null : new Say("on", w, min); }
        String vb = v.group(1), rest = v.group(2);
        java.util.List<String> w = words(rest, playing);
        if (w == null) return null;
        String op = vb.matches("chỉ .+|đổi .+|chuyển .+") ? "only" : vb.equals("tăng") || vb.equals("vặn to") ? "up" : vb.equals("giảm") || vb.equals("vặn nhỏ") ? "down" : vb.matches("tắt|dừng|ngừng|bỏ|thôi") ? "off" : "on";
        return new Say(op, w, min);
    }

    private static java.util.List<String[]> keys;

    /** Đổi "tiếng mưa và tiếng sấm" thành {rain, thunder}; null nếu còn chữ lạ. loose = không cần chữ "tiếng" (đang phát âm thanh rồi). */
    static synchronized java.util.List<String> words(String s, boolean loose) {
        if (keys == null) {
            keys = new java.util.ArrayList<>();
            for (String x : Ambient.SOUNDS) { String[] f = x.split("\\|"); for (String k : f[4].split(",")) keys.add(new String[]{k, f[0]}); }
            java.util.Collections.sort(keys, new java.util.Comparator<String[]>() { @Override public int compare(String[] a, String[] b) { return b[0].length() - a[0].length(); } });
        }
        String n = " " + s + " ";
        boolean marked = loose || n.matches(".* (?:tiếng|âm thanh|hiệu ứng) .*");
        if (n.contains(" nhạc ") && !n.contains(" hộp nhạc ") && !n.contains(" nhạc ru ")) return null;           // "mở nhạc tiếng mưa": để tìm nhạc trên mạng
        java.util.TreeMap<Integer, String> at = new java.util.TreeMap<>();
        for (String[] k : keys) {
            int i;
            while ((i = n.indexOf(" " + k[0] + " ")) >= 0) {
                at.put(i, k[1]);
                StringBuilder dots = new StringBuilder(); for (int c = 0; c < k[0].length(); c++) dots.append('.');
                n = n.substring(0, i + 1) + dots + n.substring(i + 1 + k[0].length());
                if (k[0].contains(" ")) marked = marked || !k[1].matches("rain|wind");
            }
        }
        if (!s.matches("(?:.* )?(?:tiếng|âm thanh|hiệu ứng) .*")) for (String id : at.values()) if (id.matches("fan|clock|train|cat|birds|heart|frog")) return null;      // "bật quạt": thiết bị trong nhà, không phải tiếng quạt
        if (at.isEmpty() || !marked && new java.util.HashSet<>(at.values()).size() < 2) return null;
        String left = n.replaceAll("[.]+", " ").replaceAll(" (?:tiếng|âm thanh|hiệu ứng|và|với|cùng|thêm|nữa|lên|xuống|bớt|đi|nhé|nha|nào|cho|dễ|để|ngủ|dỗ|thư|giãn|nghe|của|cả|có|kèm|lại|thôi|giúp|mình|tôi|em|cái|chút|một|ở|trong|đang|phát|luôn|kêu|rơi|loại|nền)(?= )", "").trim();
        if (!left.isEmpty()) return null;
        return new java.util.ArrayList<>(new java.util.LinkedHashSet<>(at.values()));
    }

    static String names(java.util.Collection<String> ids) {
        StringBuilder b = new StringBuilder();
        int i = 0;
        for (String id : ids) { if (i > 0) b.append(i == ids.size() - 1 ? " và " : ", "); b.append(Ambient.name(id).toLowerCase(java.util.Locale.ROOT)); i++; }
        return b.toString();
    }
}
