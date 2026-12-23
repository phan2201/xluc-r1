package vn.r1.troly;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Hẹn giờ, báo thức, nhắc việc, hẹn giờ tắt nhạc — chạy ngay trên loa, không cần mạng.
 * Hiểu câu nói: "hẹn giờ 10 phút", "tắt nhạc sau 30 phút", "báo thức 6 giờ 30 sáng mở VOV",
 * "nhắc tôi uống thuốc lúc 8 giờ tối", "hủy báo thức", "còn bao lâu".
 * Danh sách lưu ra file nên loa khởi động lại vẫn còn.
 */
public final class Timers {
    public static final String COUNTDOWN = "countdown", SLEEP = "sleep", ALARM = "alarm", REMIND = "remind";
    /** Dùng khi hủy: hẹn giờ đếm ngược và hẹn giờ tắt nhạc. */
    public static final String TIMER = "timer";

    /** Một mục hẹn giờ. */
    public static final class Entry {
        public final int id;
        public final String kind;
        public long at;                  // thời điểm kêu (ms)
        public final boolean daily;
        public final String label;       // việc cần nhắc / tên hẹn giờ
        public final String action;      // báo thức: mở bài / đài này ("" = chỉ chuông)
        public final long dur;           // hẹn giờ đếm ngược: độ dài (ms)
        final int days;                  // các thứ lặp lại (Days.MON…); 0 = một lần
        boolean on = true;               // tắt tạm mà không xóa
        JSONObject opt = new JSONObject();   // báo thức: sound, vol, snooze, light, brief, count (đã báo lại mấy lần)

        Entry(int id, String kind, long at, boolean daily, String label, String action, long dur) { this(id, kind, at, daily ? Days.ALL : 0, label, action, dur); }

        Entry(int id, String kind, long at, int days, String label, String action, long dur) {
            this.days = days;
            boolean daily = days == Days.ALL;
            this.id = id; this.kind = kind; this.at = at; this.daily = daily;
            this.label = label == null ? "" : label; this.action = action == null ? "" : action; this.dur = dur;
        }

        JSONObject json() throws Exception {
            return new JSONObject().put("id", id).put("kind", kind).put("at", at).put("daily", daily)
                    .put("label", label).put("action", action).put("dur", dur).put("days", days).put("on", on).put("opt", opt);
        }

        static Entry from(JSONObject o) {
            Entry e = new Entry(o.optInt("id"), o.optString("kind"), o.optLong("at"), o.has("days") ? o.optInt("days") & Days.ALL : o.optBoolean("daily") ? Days.ALL : 0,
                    o.optString("label"), o.optString("action"), o.optLong("dur"));
            e.on = o.optBoolean("on", true);
            if (o.optJSONObject("opt") != null) e.opt = o.optJSONObject("opt");
            return e;
        }
    }

    /** Kết quả hiểu một câu nói. */
    public static final class Spec {
        public final String op;          // add | cancel | list
        public final String kind;        // loại (add), hoặc loại cần hủy (null = tất cả)
        public final long at, dur;
        public final boolean daily;
        public final String label, action;
        int days;

        Spec(String op, String kind, long at, long dur, boolean daily, String label, String action) {
            days = daily ? Days.ALL : 0;
            this.op = op; this.kind = kind; this.at = at; this.dur = dur; this.daily = daily; this.label = label; this.action = action;
        }

        @Override public String toString() {
            return op + (kind != null ? " " + kind : "") + (dur > 0 ? " " + dur / 1000 + "s" : "")
                    + (at > 0 && dur == 0 ? " @" + at : "") + (daily ? " hằng ngày" : days != 0 ? " " + Days.maskText(days) : "")
                    + (label != null && !label.isEmpty() ? " [" + label + "]" : "") + (action != null && !action.isEmpty() ? " ->" + action : "");
        }
    }

    // ------------------------------------------------------------------ hiểu câu nói

    private static final String[] DIGIT = {"không", "một", "hai", "ba", "bốn", "năm", "sáu", "bảy", "tám", "chín"};

    static int digitWord(String w) {
        for (int i = 1; i < DIGIT.length; i++) if (DIGIT[i].equals(w)) return i;
        if (w.equals("bẩy")) return 7;
        if (w.equals("tư")) return 4;
        if (w.equals("lăm")) return 5;
        if (w.equals("mốt")) return 1;
        return -1;
    }

    private static boolean unitWord(String w) {
        return w.equals("giờ") || w.equals("tiếng") || w.equals("phút") || w.equals("giây") || w.equals("rưỡi");
    }

    /**
     * Đổi số đọc bằng chữ thành chữ số, chỉ khi đứng trước đơn vị thời gian hoặc sau "giờ"/"kém"
     * ("mười lăm phút" -> "15 phút", "6 giờ ba mươi" -> "6 giờ 30"), để không đổi nhầm "nhắc ba uống thuốc".
     */
    static String numbers(String n) {
        String[] t = n.split(" ");
        StringBuilder out = new StringBuilder();
        int i = 0;
        while (i < t.length) {
            int val = -1, j = i;
            int d = digitWord(t[i]);
            if (t[i].equals("mười")) {
                val = 10; j = i + 1;
                if (j < t.length) { int u = digitWord(t[j]); if (u > 0 && !t[j].equals("mốt")) { val += u; j++; } }
            } else if (d > 0 && i + 1 < t.length && t[i + 1].equals("mươi")) {
                val = d * 10; j = i + 2;
                if (j < t.length) { int u = digitWord(t[j]); if (u > 0) { val += u; j++; } }
            } else if (d > 0 && !t[i].equals("mốt") && !t[i].equals("lăm")) {
                val = d; j = i + 1;
            }
            if (val > 0) {
                boolean before = j < t.length && unitWord(t[j]);
                boolean after = i > 0 && (t[i - 1].equals("giờ") || t[i - 1].equals("kém"));
                if (before || after) {
                    if (out.length() > 0) out.append(' ');
                    out.append(val);
                    i = j;
                    continue;
                }
            }
            if (out.length() > 0) out.append(' ');
            out.append(t[i]);
            i++;
        }
        return out.toString();
    }

    /** Chuẩn hóa câu: chữ thường, "6:30"/"6h30" -> "6 giờ 30", "10p" -> "10 phút", số bằng chữ -> chữ số. */
    static String prep(String text) {
        String s = Normalizer.normalize(text, Normalizer.Form.NFC).toLowerCase(new Locale("vi"));
        String end = "(?![\\p{L}\\p{N}])";               // \\b của Java coi "á" là dấu cách: "30 sáng" thành "30 giây áng"
        s = s.replaceAll("(\\d{1,2})\\s*[:h]\\s*(\\d{2})" + end, "$1 giờ $2").replaceAll("(\\d{1,2})\\s*h" + end, "$1 giờ")
             .replaceAll("(\\d+)\\s*p" + end, "$1 phút").replaceAll("(\\d+)\\s*s" + end, "$1 giây");
        s = s.replaceAll("[^\\p{L}\\p{N} ]", " ").replaceAll("\\s+", " ").trim();
        s = s.replaceFirst("^(?:(?:loa ơi|ơi loa|này|ê|alo|ok) )+", "");
        return numbers(s);
    }

    private static final String DUR_UNIT = "(?:giờ|tiếng|phút|giây)";
    /** Khoảng thời gian: "10 phút", "1 tiếng 30 phút", "1 tiếng rưỡi", "nửa tiếng", "90 giây". */
    static final Pattern DUR = Pattern.compile("(?:nửa (?:tiếng|giờ)|\\d{1,4} " + DUR_UNIT + "(?: rưỡi)?(?: (?:\\d{1,4} " + DUR_UNIT + "|\\d{1,2}(?= |$)))*)");

    /** Độ dài (ms) của cụm khoảng thời gian, -1 nếu không phải. */
    static long duration(String s) {
        s = s.trim();
        if (s.equals("nửa tiếng") || s.equals("nửa giờ")) return 30 * 60000L;
        Matcher m = Pattern.compile("(\\d{1,4}) (giờ|tiếng|phút|giây)( rưỡi)?|(\\d{1,2})$").matcher(s);
        long ms = 0;
        String lastUnit = null;
        boolean any = false;
        while (m.find()) {
            if (m.group(4) != null) {                       // "1 tiếng 15" = 1 tiếng 15 phút
                if (lastUnit == null || !(lastUnit.equals("giờ") || lastUnit.equals("tiếng"))) return -1;
                ms += Integer.parseInt(m.group(4)) * 60000L;
                continue;
            }
            long v = Long.parseLong(m.group(1));
            String u = m.group(2);
            long unit = u.equals("giây") ? 1000L : u.equals("phút") ? 60000L : 3600000L;
            ms += v * unit + (m.group(3) != null ? unit / 2 : 0);
            lastUnit = u;
            any = true;
        }
        return any && ms > 0 ? ms : -1;
    }

    /** Giờ trong ngày: "6 giờ 30 sáng", "7 giờ kém 15", "2 giờ chiều", "8 giờ rưỡi tối mai". */
    static final Pattern TOD = Pattern.compile("(\\d{1,2}) giờ(?: (\\d{1,2})(?: phút)?| (rưỡi)| kém (\\d{1,2})(?: phút)?)?"
            + "(?: (sáng|trưa|chiều|tối|đêm))?(?: (?:ngày )?(mai|hôm nay|nay))?");

    /** Thời điểm (ms) tiếp theo của giờ đã nói, -1 nếu không hiểu. */
    static long timeOfDay(Matcher m, long now, TimeZone tz) { return timeOfDay(m, now, tz, false); }

    /** morning = báo thức: "6 giờ" (4–9 giờ, không nói sáng / tối) hiểu là buổi sáng. */
    static long timeOfDay(Matcher m, long now, TimeZone tz, boolean morning) {
        int h = Integer.parseInt(m.group(1));
        int min = m.group(2) != null ? Integer.parseInt(m.group(2)) : m.group(3) != null ? 30 : 0;
        if (m.group(4) != null) { min = 60 - Integer.parseInt(m.group(4)); h -= 1; if (h < 0) h = 23; }
        if (h > 24 || min > 59 || min < 0) return -1;
        if (h == 24) h = 0;
        String part = m.group(5);
        boolean pm = false, fixed = part != null || h > 12 || h == 0 || morning && h >= 4 && h <= 9;
        if (part != null) {
            switch (part) {
                case "sáng": if (h == 12) h = 0; break;
                case "trưa": if (h >= 1 && h <= 5) pm = true; break;
                case "chiều": if (h < 12) pm = true; break;
                case "tối": if (h == 12) h = 0; else if (h < 12 && h >= 4) pm = true; else if (h < 4) pm = false; break;
                case "đêm": if (h == 12) h = 0; else if (h >= 7 && h < 12) pm = true; break;
                default: break;
            }
        }
        if (pm) h += 12;
        boolean tomorrow = "mai".equals(m.group(6));
        Calendar c = Calendar.getInstance(tz);
        c.setTimeInMillis(now);
        c.set(Calendar.HOUR_OF_DAY, h);
        c.set(Calendar.MINUTE, min);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        if (tomorrow) { c.add(Calendar.DAY_OF_MONTH, 1); return c.getTimeInMillis(); }
        long a = c.getTimeInMillis();
        if (a <= now) a = addDays(a, 1, tz);
        if (!fixed && h < 12) {                              // "8 giờ" không nói sáng / tối: lấy lúc gần nhất
            Calendar cb = Calendar.getInstance(tz);
            cb.setTimeInMillis(c.getTimeInMillis());
            cb.set(Calendar.HOUR_OF_DAY, h + 12);
            long b = cb.getTimeInMillis();
            if (b <= now) b = addDays(b, 1, tz);
            if (b < a) a = b;
        }
        return a;
    }

    static long addDays(long t, int days, TimeZone tz) {
        Calendar c = Calendar.getInstance(tz);
        c.setTimeInMillis(t);
        c.add(Calendar.DAY_OF_MONTH, days);
        return c.getTimeInMillis();
    }

    private static final String POLITE = "(?:(?:hãy|làm ơn|bạn|loa|cho tôi|cho mình|cho em|giúp tôi|giúp mình|giúp) )*";
    private static final String END = "(?: (?:đi|nhé|nha|nào|với|giùm|giúp tôi|giúp mình|ngay|luôn))*";
    private static final String WHO = "(?:tôi|mình|em|con|cả nhà|nhà|bố|mẹ|anh|chị|ông|bà|bé)";
    private static final Pattern CANCEL = Pattern.compile("^" + POLITE + "(?:hủy|huỷ|tắt|xóa|xoá|bỏ|dừng|ngừng|thôi)(?: (?:hết|tất cả|các|cái|mọi))* "
            + "(hẹn giờ tắt nhạc|hẹn giờ ngủ|hẹn giờ|đếm ngược|báo thức|chuông báo thức|chuông|lời nhắc|nhắc nhở|nhắc việc|nhắc)(?: .*)?$");
    private static final Pattern SKIP = Pattern.compile("^" + POLITE + "(?:(?:bỏ qua|hoãn|nghỉ) (?:cái )?báo thức(?: (?:sáng mai|ngày mai|mai|hôm nay|lần tới|tiếp theo|lần sau))+|bỏ qua báo thức|(?:sáng mai|ngày mai|mai) (?:không cần|không|đừng|khỏi) (?:báo thức|gọi " + "(?:tôi|mình|em|anh|chị|con)(?: dậy)?|đánh thức(?: (?:tôi|mình|em|anh|chị|con))?))" + "(?: (?:đi|nhé|nha|nữa|giúp tôi|giúp mình))*$");
    private static final Pattern ON = Pattern.compile("^" + POLITE + "(?:bật|mở) (?:lại )?(?:hết |tất cả |các )*báo thức(?: (?:lại|lên|đi|nhé|nha))*$");
    private static final Pattern LIST = Pattern.compile("^" + POLITE + "(?:còn (?:bao lâu|bao nhiêu phút|mấy phút)(?: nữa)?(?: thì hết giờ| là hết giờ| hết giờ)?(?: (?:nữa|vậy|thế))*"
            + "|(?:có|đang có) (?:hẹn giờ|báo thức|lời nhắc|nhắc nhở)(?: nào)? không"
            + "|(?:xem|kiểm tra|liệt kê|đọc|nghe) (?:lại )?(?:các |danh sách )?(?:hẹn giờ|báo thức|lời nhắc)(?: .*)?"
            + "|(?:mấy giờ|khi nào) (?:báo thức|chuông) (?:kêu|reo)(?: .*)?)$");
    private static final Pattern ALARM_RE = Pattern.compile("^" + POLITE + "(?:(?:đặt|hẹn|cài|tạo|bật|thêm|hẹn giờ|đặt giờ|đặt lịch|lên) )*(?:báo thức|chuông báo thức|chuông|"
            + "đánh thức " + WHO + "|gọi " + WHO + " dậy) (?:vào |lúc |cho " + WHO + " |cho |vào lúc )*(.+)$");
    private static final Pattern ALARM_KW = Pattern.compile("(?:^| )(?:báo thức|đánh thức " + WHO + "|gọi " + WHO + " dậy|đánh thức)(?: (?:nhé|nha|đi|giúp|giùm|với))*(?= |$)");
    private static final Pattern REMIND_RE = Pattern.compile("^" + POLITE + "(?:hãy )?(?:nhắc|nhớ nhắc|nhắc nhở) (?:" + WHO + " )?(?:là |rằng |về việc |việc |phải |nhớ )*(.+)$");
    private static final Pattern COUNT = Pattern.compile("^" + POLITE + "(?:đặt |cài |bật |tạo )?(?:hẹn giờ|đếm ngược|bấm giờ|hẹn) (?:cho " + WHO + " |trong |sau |khoảng )*(.+)$");
    private static final Pattern SLEEP_WORD = Pattern.compile("(?:^| )(?:tắt nhạc|dừng nhạc|ngừng nhạc|tắt loa|dừng phát|tắt radio|tắt đài|đi ngủ|hẹn giờ ngủ|hẹn giờ tắt)(?: |$)");
    private static final Pattern ACTION = Pattern.compile("(?:^| )(?:rồi |và |thì |để )?(?:mở|bật|phát|cho nghe) (.+)$");
    private static final Pattern DAILY = Pattern.compile("(?:^| )(?:hằng ngày|hàng ngày|mỗi ngày|mỗi sáng|mọi ngày|hằng sáng|hàng sáng)(?: |$)");

    /** "ngày mai lúc 3 giờ chiều đi đón con" → "3 giờ chiều mai đi đón con" (chỉ khi chưa nói mai sau giờ). */
    private static String mai(String s) {
        Matcher d = Pattern.compile("(?:^| )(?:vào )?(?:ngày mai|(sáng|trưa|chiều|tối|đêm) mai|^mai)(?= )").matcher(s);
        if (!d.find()) return s;
        String part = d.group(1), r = (s.substring(0, d.start()) + s.substring(d.end())).trim();
        Matcher t = TOD.matcher(r);
        if (!t.find() || t.group(6) != null) return s;
        return r.substring(0, t.end()) + (t.group(5) == null && part != null ? " " + part : "") + " mai" + r.substring(t.end());
    }

    /** Hiểu câu nói thành lệnh hẹn giờ; null nếu không phải. */
    public static Spec parse(String text, long now, TimeZone tz) {
        if (text == null) return null;
        String n = prep(text);
        if (n.isEmpty() || n.split(" ").length > 22) return null;
        String q = " " + n + " ";
        if (q.contains(" là gì ") || q.contains(" là sao ") || q.contains(" như thế nào ") || q.contains(" cách ") && !q.contains(" cách đây ")) return null;

        if (SKIP.matcher(n).matches()) return new Spec("skip", ALARM, 0, 0, false, null, null);
        Matcher m = CANCEL.matcher(n);
        if (m.matches()) {
            String w = m.group(1);
            String kind = w.startsWith("hẹn giờ t") || w.equals("hẹn giờ ngủ") ? SLEEP
                    : w.startsWith("hẹn giờ") || w.equals("đếm ngược") ? TIMER
                    : w.contains("báo thức") || w.equals("chuông") ? ALARM : REMIND;
            boolean off = ALARM.equals(kind) && !n.matches(".*(?:^| )(?:hủy|huỷ|xóa|xoá|bỏ)(?: .*|$)");      // "tắt báo thức" = tắt tạm; "hủy / xóa" = bỏ hẳn
            return new Spec("cancel", kind, 0, 0, false, w.equals("chuông") && off ? "ring" : off ? "off" : null, null);
        }
        if (ON.matcher(n).matches()) return new Spec("on", ALARM, 0, 0, false, null, null);
        if (LIST.matcher(n).matches()) return new Spec("list", null, 0, 0, false, null, null);

        // Hẹn giờ tắt nhạc: "tắt nhạc sau 30 phút", "hẹn giờ tắt nhạc 1 tiếng", "30 phút nữa tắt nhạc"
        if (SLEEP_WORD.matcher(n).find()) {
            Matcher d = DUR.matcher(n);
            if (d.find() && (q.contains(" sau ") || q.contains(" nữa ") || q.contains(" trong ") || q.contains("hẹn giờ") || q.contains(" ngủ "))) {
                long ms = duration(d.group());
                if (ms > 0 && ms <= 24 * 3600000L) return new Spec("add", SLEEP, now + ms, ms, false, null, null);
            }
            if (q.contains("hẹn giờ") || q.contains(" lúc ")) {
                Matcher t = TOD.matcher(n);
                if (t.find()) { long at = timeOfDay(t, now, tz); if (at > 0) return new Spec("add", SLEEP, at, 0, false, null, null); }
            }
        }

        m = ALARM_RE.matcher(n);
        if (m.matches()) { Spec a = alarm(m.group(1), now, tz); if (a != null) return a; }
        // Giờ nói trước: "6 giờ sáng mai gọi tôi dậy", "sáng mai 6 giờ báo thức nhé", "5 giờ 30 đánh thức tôi"
        Matcher kw = ALARM_KW.matcher(n);
        if (kw.find() && n.split(" ").length <= 16) {
            String rest = (n.substring(0, kw.start()) + " " + n.substring(kw.end())).replaceAll("\\s+", " ").trim()
                    .replaceFirst("^(?:sáng mai|ngày mai|mai) (\\d)", "$1").replaceFirst("^(?:đặt|hẹn|cài) ", "");
            if (q.contains(" sáng mai ") || q.contains(" ngày mai ") || q.startsWith(" mai ")) rest = rest.replaceFirst("(\\d{1,2} giờ(?: \\d{1,2}(?: phút)?| rưỡi)?(?: sáng)?)", "$1 mai");
            Spec a = alarm(rest, now, tz);
            if (a != null) return a;
        }

        m = REMIND_RE.matcher(n);
        if (m.matches()) {
            String rest = mai(m.group(1));
            long at = -1, dur = 0;
            String task = null;
            Matcher d = Pattern.compile("(?:^| )(?:sau|trong) (" + DUR.pattern() + ")(?: nữa)?|(?:^| )(" + DUR.pattern() + ") nữa").matcher(rest);
            Matcher t = Pattern.compile("(?:^| )(?:vào lúc |lúc |vào |đến |tới )?" + TOD.pattern()).matcher(rest);
            if (d.find()) {
                dur = duration(d.group(1) != null ? d.group(1) : d.group(2));
                if (dur > 0) { at = now + dur; task = rest.substring(0, d.start()) + " " + rest.substring(d.end()); }
            } else if (t.find()) {
                Matcher t2 = TOD.matcher(rest.substring(t.start()));
                if (t2.find()) at = timeOfDay(t2, now, tz);
                if (at > 0) task = rest.substring(0, t.start()) + " " + rest.substring(t.end());
            }
            if (at <= 0) return null;
            boolean daily = DAILY.matcher(" " + task + " ").find();
            task = DAILY.matcher(" " + task + " ").replaceAll(" ");
            task = task.replaceAll("\\s+", " ").trim().replaceFirst("^(?:là|rằng|phải|nhớ|để|thì|về việc|việc) ", "")
                    .replaceFirst("(?: (?:nhé|nha|đi|với|giùm|nhá))+$", "").trim();
            if (task.isEmpty()) task = "đã tới giờ";
            return new Spec("add", REMIND, at, 0, daily && dur == 0, task, null);
        }

        m = COUNT.matcher(n);
        if (m.matches()) {
            String rest = m.group(1).replaceFirst("(?: (?:đi|nhé|nha|nào|với|giùm))+$", "");
            Matcher t = TOD.matcher(rest);
            if ((rest.startsWith("lúc ") || rest.startsWith("vào ")) || (t.lookingAt() && t.group(5) != null)) return alarm(rest, now, tz);
            Matcher d = DUR.matcher(rest);
            if (d.lookingAt()) {
                long ms = duration(d.group());
                if (ms <= 0 || ms > 24 * 3600000L) return null;
                String tail = rest.substring(d.end()).trim().replaceFirst("^nữa ?", "");
                String label = tail.replaceFirst("^(?:để |cho |rồi )", "").replaceFirst("(?: (?:nhé|nha|đi))+$", "").trim();
                if (!tail.isEmpty() && !tail.matches("(?:để|cho|rồi) .+")) label = "";
                return new Spec("add", COUNTDOWN, now + ms, ms, false, label, null);
            }
        }
        return null;
    }

    /** Câu có nói thứ / ngày cụ thể (không tính "mai", "hằng ngày" đã xử lý riêng). */
    private static final Pattern DATED = Pattern.compile(" (?:thứ (?:hai|ba|tư|năm|sáu|bảy|bẩy|[2-7])|chủ nhật|cuối tuần|ngày thường|ngày đi làm|ngày làm việc|ngày trong tuần|ngày đi học|(?:ngày|mùng|mồng) (?:\\d{1,2}|hai mươi|ba mươi|mười)|ngày kia|ngày mốt) ");

    static int minutes(long at, TimeZone tz) { Calendar c = Calendar.getInstance(tz); c.setTimeInMillis(at); return c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE); }

    /** Lần kêu tiếp theo sau `now` theo các thứ trong tuần. */
    static long nextOn(int mask, int minutes, long now, TimeZone tz) {
        int d = Days.today(now, tz);
        for (int i = 0; i < 9; i++, d = Days.plus(d, 1, tz)) if ((mask >> Days.dow(Days.cal(d, tz)) & 1) != 0) { long at = Days.at(d, minutes, tz); if (at > now) return at; }
        return -1;
    }

    private static long datedAt(int date, int minutes, long now, TimeZone tz) {
        if (date == 0) return -1;
        long at = Days.at(date, minutes, tz);
        return at <= now && date == Days.today(now, tz) ? Days.at(Days.plus(date, 7, tz), minutes, tz) : at;
    }

    private static Spec alarm(String rest, long now, TimeZone tz) {
        rest = rest.replaceFirst("^(?:vào lúc |lúc |vào )", "");
        Days.Hit h = DATED.matcher(" " + rest + " ").find() ? Days.find(rest, now, tz) : null;
        if (h != null) rest = h.rest.replaceFirst("^(?:vào lúc |lúc |vào )", "");
        boolean daily = DAILY.matcher(" " + rest + " ").find();
        String action = null;
        Matcher a = ACTION.matcher(rest);
        if (a.find()) {
            action = a.group(1).replaceFirst("(?: (?:đi|nhé|nha|nào|cho " + WHO + " nghe))+$", "").trim();
            rest = rest.substring(0, a.start());
        }
        long at;
        Matcher d = Pattern.compile("^(?:sau |trong )(" + DUR.pattern() + ")").matcher(rest);
        Matcher t = TOD.matcher(rest);
        if (d.find()) { long ms = duration(d.group(1)); if (ms <= 0) return null; at = now + ms; daily = false; }
        else if (t.find()) at = timeOfDay(t, now, tz, true);
        else return null;
        if (at <= 0) return null;
        if (h == null) return new Spec("add", ALARM, at, 0, daily, null, action);
        int mins = minutes(at, tz);
        Spec s = new Spec("add", ALARM, h.mask != 0 ? nextOn(h.mask, mins, now, tz) : datedAt(h.date, mins, now, tz), 0, false, null, action);
        s.days = h.mask;
        return s.at > now ? s : null;
    }

    // ------------------------------------------------------------------ đọc thành lời

    static String speakDur(long ms) {
        long s = Math.max(1, (ms + 999) / 1000);
        long h = s / 3600, m = s % 3600 / 60, sec = s % 60;
        StringBuilder b = new StringBuilder();
        if (h > 0) b.append(h).append(" tiếng");
        if (m > 0) b.append(b.length() > 0 ? " " : "").append(m).append(" phút");
        if (sec > 0 && h == 0 && (m == 0 || m < 5)) b.append(b.length() > 0 ? " " : "").append(sec).append(" giây");
        return b.toString();
    }

    static String speakTime(long at, long now, TimeZone tz) {
        Calendar c = Calendar.getInstance(tz);
        c.setTimeInMillis(at);
        int h = c.get(Calendar.HOUR_OF_DAY), m = c.get(Calendar.MINUTE);
        String part = h < 11 ? "sáng" : h < 13 ? "trưa" : h < 18 ? "chiều" : h < 22 ? "tối" : "đêm";
        if (h < 4) part = "sáng";
        int h12 = h > 12 ? h - 12 : h == 0 ? 12 : h;
        String s = h12 + " giờ" + (m > 0 ? " " + m : "") + " " + part;
        Calendar n = Calendar.getInstance(tz);
        n.setTimeInMillis(now);
        int days = dayIndex(c) - dayIndex(n);
        if (days == 1) s += " mai";
        else if (days > 1) s += " ngày " + c.get(Calendar.DAY_OF_MONTH) + " tháng " + (c.get(Calendar.MONTH) + 1);
        return s;
    }

    private static int dayIndex(Calendar c) { return c.get(Calendar.YEAR) * 400 + c.get(Calendar.DAY_OF_YEAR); }

    /** Câu xác nhận khi đặt. */
    static String confirm(Spec s, long now, TimeZone tz) {
        switch (s.kind) {
            case COUNTDOWN: return "Đã hẹn giờ " + speakDur(s.dur) + (s.label == null || s.label.isEmpty() ? "." : " để " + s.label + ".");
            case SLEEP: return s.dur > 0 ? "Nhạc sẽ tắt sau " + speakDur(s.dur) + "." : "Nhạc sẽ tắt lúc " + speakTime(s.at, now, tz) + ".";
            case ALARM: return "Đã đặt báo thức " + speakTime(s.at, now, tz) + (s.days != 0 ? ", " + Days.maskText(s.days) : "")
                    + (s.action == null || s.action.isEmpty() ? "." : ", sẽ mở " + s.action + ".");
            default: return "Được, mình sẽ nhắc " + s.label + " lúc " + speakTime(s.at, now, tz) + (s.daily ? " hằng ngày." : ".");
        }
    }

    // ------------------------------------------------------------------ danh sách

    private final File file;
    private final List<Entry> list = new ArrayList<>();
    private int nextId = 1;

    public Timers(File file) {
        this.file = file;
        load();
    }

    private synchronized void load() {
        if (file == null || !file.exists()) return;
        try {
            FileInputStream in = new FileInputStream(file);
            byte[] b = new byte[(int) Math.min(file.length(), 1 << 20)];
            int n = 0, r;
            while (n < b.length && (r = in.read(b, n, b.length - n)) > 0) n += r;
            in.close();
            JSONArray a = new JSONArray(new String(b, 0, n, "UTF-8"));
            for (int i = 0; i < a.length(); i++) {
                Entry e = Entry.from(a.getJSONObject(i));
                list.add(e);
                nextId = Math.max(nextId, e.id + 1);
            }
        } catch (Exception e) { L.e("Không đọc được danh sách hẹn giờ", e); }
    }

    private void save() {
        if (file == null) return;
        try {
            JSONArray a = new JSONArray();
            for (Entry e : list) a.put(e.json());
            File tmp = new File(file.getPath() + ".tmp");
            FileOutputStream o = new FileOutputStream(tmp);
            o.write(a.toString().getBytes("UTF-8"));
            o.close();
            if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file); }
        } catch (Exception e) { L.e("Không lưu được danh sách hẹn giờ", e); }
    }

    public synchronized Entry add(Spec s) {
        if (SLEEP.equals(s.kind)) removeKind(SLEEP);             // chỉ giữ một hẹn giờ tắt nhạc
        if (list.size() >= 50) throw new IllegalStateException("Đã có quá nhiều hẹn giờ");
        Entry e = new Entry(nextId++, s.kind, s.at, s.days, s.label, s.action, s.dur);
        list.add(e);
        save();
        return e;
    }

    private int removeKind(String kind) {
        int n = 0;
        for (int i = list.size() - 1; i >= 0; i--) {
            String k = list.get(i).kind;
            if (kind == null || k.equals(kind) || TIMER.equals(kind) && (k.equals(COUNTDOWN) || k.equals(SLEEP))) { list.remove(i); n++; }
        }
        return n;
    }

    /** Tạo / sửa báo thức (hoặc nhắc việc: kind = remind) từ trang điều khiển: {id?, kind?, hm: phút trong ngày, days, date?, label, action, on, opt}. */
    synchronized Entry saveAlarm(JSONObject in, long now, TimeZone tz) throws Exception {
        int hm = in.optInt("hm", -1), days = in.optInt("days") & Days.ALL, id = in.optInt("id"), date = in.optInt("date");
        if (hm < 0 || hm > 1439) throw new Exception("Chưa chọn giờ báo thức");
        boolean remind = REMIND.equals(in.optString("kind"));
        if (remind && in.optString("label").trim().isEmpty()) throw new Exception("Chưa nhập việc cần nhắc");
        long at = days != 0 ? nextOn(days, hm, now, tz) : date > 0 ? Days.at(date, hm, tz) : nextOn(Days.ALL, hm, now, tz);
        if (at <= now) throw new Exception("Ngày giờ này đã qua");
        int k = -1;
        for (int i = 0; i < list.size(); i++) if (list.get(i).id == id) k = i;
        if (k < 0 && list.size() >= 50) throw new Exception("Đã có quá nhiều báo thức");
        Entry e = new Entry(k >= 0 ? id : nextId++, remind ? REMIND : ALARM, at, days, in.optString("label").trim(), in.optString("action").trim(), 0);
        e.on = in.optBoolean("on", true);
        if (in.optJSONObject("opt") != null) e.opt = in.optJSONObject("opt");
        if (k >= 0) list.set(k, e); else list.add(e);
        save();
        return e;
    }

    synchronized Entry toggle(int id, boolean on, long now, TimeZone tz) throws Exception {
        for (Entry e : list) if (e.id == id) {
            e.on = on;
            if (on && e.at <= now) e.at = nextOn(e.days == 0 ? Days.ALL : e.days, minutes(e.at, tz), now, tz);
            save();
            return e;
        }
        throw new Exception("Không còn báo thức này");
    }

    /** Bỏ qua đúng một lần kêu sắp tới của báo thức lặp lại. */
    synchronized void skip(int id, TimeZone tz) throws Exception {
        for (Entry e : list) if (e.id == id && e.days != 0) { e.at = nextOn(e.days, minutes(e.at, tz), e.at, tz); save(); return; }
        throw new Exception("Chỉ bỏ qua được báo thức lặp lại");
    }

    /** Tắt tạm / bật lại mọi báo thức; trả về số báo thức đã đổi. Lần báo lại đang chờ thì bỏ luôn. */
    synchronized int alarmsOn(boolean on, long now, TimeZone tz) {
        int n = 0;
        for (int i = list.size() - 1; i >= 0; i--) {
            Entry e = list.get(i);
            if (!ALARM.equals(e.kind) || e.on == on) continue;
            n++;
            if (!on && e.opt.optBoolean("snoozed")) { list.remove(i); continue; }
            e.on = on;
            if (on && e.at <= now) e.at = nextOn(e.days == 0 ? Days.ALL : e.days, minutes(e.at, tz), now, tz);
        }
        if (n > 0) save();
        return n;
    }

    /** Báo lại sau ít phút. */
    synchronized Entry snooze(Entry e, int minutes, long now) throws Exception {
        Entry n = new Entry(nextId++, e.kind, now + minutes * 60000L, 0, e.label, e.action, 0);
        n.opt = new JSONObject(e.opt.toString()).put("count", e.opt.optInt("count") + 1).put("snoozed", true);
        list.add(n);
        save();
        return n;
    }

    /** Báo thức đang bật gần nhất; null nếu không có. */
    synchronized Entry nextAlarm() { Entry b = null; for (Entry e : list) if (e.on && ALARM.equals(e.kind) && (b == null || e.at < b.at)) b = e; return b; }

    /** Hủy theo loại (null = tất cả). Trả về số mục đã hủy. */
    public synchronized int cancel(String kind) {
        int n = removeKind(kind);
        if (n > 0) save();
        return n;
    }

    public synchronized boolean cancelId(int id) {
        for (int i = 0; i < list.size(); i++) if (list.get(i).id == id) { list.remove(i); save(); return true; }
        return false;
    }

    /** Lấy ra các mục tới giờ; báo thức / nhắc hằng ngày thì dời sang hôm sau. */
    public synchronized List<Entry> due(long now, TimeZone tz) {
        List<Entry> out = new ArrayList<>();
        boolean changed = false;
        for (int i = list.size() - 1; i >= 0; i--) {
            Entry e = list.get(i);
            if (e.at > now || !e.on) continue;
            changed = true;
            if (now - e.at < 15 * 60000L) out.add(0, e);        // loa tắt lâu quá thì bỏ qua lần đã lỡ
            if (e.days == Days.ALL) { while (e.at <= now) e.at = addDays(e.at, 1, tz); }
            else if (e.days != 0) e.at = nextOn(e.days, minutes(e.at, tz), now, tz);
            else list.remove(i);
        }
        if (changed) save();
        return out;
    }

    public synchronized List<Entry> all() {
        List<Entry> a = new ArrayList<>(list);
        java.util.Collections.sort(a, new java.util.Comparator<Entry>() {
            @Override public int compare(Entry x, Entry y) { return x.at < y.at ? -1 : x.at > y.at ? 1 : 0; }
        });
        return a;
    }

    public synchronized Entry sleepTimer() {
        for (Entry e : list) if (SLEEP.equals(e.kind)) return e;
        return null;
    }

    /** Đọc danh sách thành lời ("còn bao lâu"). */
    public String describe(long now, TimeZone tz) {
        List<Entry> a = all();
        if (a.isEmpty()) return "Hiện không có hẹn giờ hay báo thức nào.";
        StringBuilder b = new StringBuilder();
        int k = 0;
        for (Entry e : a) {
            if (!e.on) continue;
            if (k++ == 4) { { int on = 0; for (Entry x : a) if (x.on) on++; b.append(" Và ").append(on - 4).append(" mục khác."); }; break; }
            if (b.length() > 0) b.append(' ');
            switch (e.kind) {
                case COUNTDOWN: b.append("Hẹn giờ").append(e.label.isEmpty() ? "" : " " + e.label).append(" còn ").append(speakDur(e.at - now)).append('.'); break;
                case SLEEP: b.append("Nhạc sẽ tắt sau ").append(speakDur(e.at - now)).append('.'); break;
                case ALARM: b.append("Báo thức ").append(speakTime(e.at, now, tz)).append(e.days != 0 ? " " + Days.maskText(e.days) + "." : "."); break;
                default: b.append("Nhắc ").append(e.label).append(" lúc ").append(speakTime(e.at, now, tz)).append(e.days != 0 ? " " + Days.maskText(e.days) + "." : "."); break;
            }
        }
        return b.length() == 0 ? "Các báo thức đều đang tắt." : b.toString();
    }

    /** Câu đọc khi tới giờ. */
    static String ring(Entry e, long now, TimeZone tz) {
        switch (e.kind) {
            case COUNTDOWN: return "Hết giờ" + (e.label.isEmpty() ? "" : " " + e.label) + " rồi. Đã đủ " + speakDur(e.dur) + ".";
            case ALARM: {
                Calendar c = Calendar.getInstance(tz);
                c.setTimeInMillis(now);
                int h = c.get(Calendar.HOUR_OF_DAY);
                return (h >= 4 && h < 11 ? "Chào buổi sáng! " : "") + (e.label.isEmpty() ? "Báo thức" : e.label) + ": bây giờ là " + speakTime(now, now, tz) + ".";
            }
            case REMIND: return "Nhắc bạn: " + e.label + ".";
            default: return "";
        }
    }

    public JSONArray json(long now, TimeZone tz) throws Exception {
        JSONArray a = new JSONArray();
        for (Entry e : all()) a.put(e.json().put("left", Math.max(0, e.at - now)).put("when", speakTime(e.at, now, tz)).put("hm", minutes(e.at, tz)).put("date", Days.today(e.at, tz)));
        return a;
    }
}
