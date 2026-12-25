package vn.r1.troly;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Lịch và ghi chú: mỗi ghi chú gắn với một ngày (có thể có giờ), lặp lại theo ngày / tuần / tháng / năm, kể cả theo âm lịch,
 * và có thể nhờ loa nhắc (đúng giờ và / hoặc nhắc trước). Lưu ở notes.json.
 */
final class Notes {
    static final int MAX = 500;

    static final class Note {
        int id, date, time = -1;                         // date = yyyymmdd (lần đầu); time = phút trong ngày, -1 = cả ngày
        String title = "", text = "", color = "blue", repeat = "";   // repeat: "" daily weekly monthly yearly lmonthly lyearly
        boolean remind = true, sys = false;               // sys: app tự thêm (ngày hết Premium), không lưu, không sửa được
        List<Integer> before = new ArrayList<>();        // nhắc trước bao nhiêu phút (0 = đúng giờ)

        JSONObject json() throws Exception {
            return new JSONObject().put("id", id).put("date", date).put("time", time).put("title", title).put("text", text).put("color", color)
                    .put("repeat", repeat).put("remind", remind).put("before", new JSONArray(before)).put("sys", sys);
        }

        static Note from(JSONObject o) throws Exception {
            Note n = new Note();
            n.id = o.optInt("id");
            n.date = o.optInt("date");
            n.time = o.optInt("time", -1);
            n.title = o.optString("title").trim();
            n.text = o.optString("text").trim();
            n.color = o.optString("color", "blue").matches("[a-z]{3,8}") ? o.optString("color", "blue") : "blue";
            n.repeat = o.optString("repeat").matches("daily|weekly|monthly|yearly|lmonthly|lyearly") ? o.optString("repeat") : "";
            n.remind = o.optBoolean("remind", true);
            JSONArray b = o.optJSONArray("before");
            if (b != null) for (int i = 0; i < b.length() && i < 6; i++) { int v = b.optInt(i, -1); if (v >= 0 && v <= 43200 && !n.before.contains(v)) n.before.add(v); }
            if (n.before.isEmpty()) n.before.add(0);
            int m = n.date / 100 % 100, d = n.date % 100;
            if (n.date < 19000101 || n.date > 21001231 || m < 1 || m > 12 || d < 1 || d > 31) throw new Exception("Ngày không hợp lệ");
            if (n.time < -1 || n.time > 1439) throw new Exception("Giờ không hợp lệ");
            if (n.title.isEmpty()) throw new Exception("Hãy nhập nội dung ghi chú");
            if (n.title.length() > 200) n.title = n.title.substring(0, 200);
            if (n.text.length() > 2000) n.text = n.text.substring(0, 2000);
            return n;
        }

        /** Ghi chú có rơi vào ngày này không. */
        boolean on(int key, TimeZone tz) {
            if (key < date) return false;
            if (key == date) return true;
            int d = key % 100, m = key / 100 % 100, y = key / 10000, d0 = date % 100, m0 = date / 100 % 100, y0 = date / 10000;
            switch (repeat) {
                case "daily": return true;
                case "weekly": return Days.dow(Days.cal(key, tz)) == Days.dow(Days.cal(date, tz));
                case "monthly": return d == d0 || d0 > d && d == Days.cal(key, tz).getActualMaximum(Calendar.DAY_OF_MONTH);       // ngày 31: tháng ngắn thì lấy ngày cuối
                case "yearly": return m == m0 && (d == d0 || m0 == 2 && d0 == 29 && d == 28 && Days.cal(key, tz).getActualMaximum(Calendar.DAY_OF_MONTH) == 28);
                case "lmonthly": case "lyearly": {
                    int[] a = Lunar.fromSolar(d0, m0, y0), b = Lunar.fromSolar(d, m, y);
                    if (repeat.equals("lyearly") && (a[1] != b[1] || b[3] == 1)) return false;
                    if (a[0] == b[0]) return true;
                    if (a[0] != 30 || b[0] != 29) return false;                                       // ngày 30 âm: tháng thiếu thì lấy ngày 29
                    int nx = Days.plus(key, 1, tz);
                    return Lunar.fromSolar(nx % 100, nx / 100 % 100, nx / 10000)[0] == 1;
                }
                default: return false;
            }
        }
    }

    /** Một lần nhắc tới hạn. */
    static final class Hit { final Note note; final int day, before; final long at; Hit(Note n, int day, int before, long at) { note = n; this.day = day; this.before = before; this.at = at; } }

    private final File file;
    private final List<Note> list = new ArrayList<>();
    private int nextId = 1;
    private long checked;                                    // đã xét lời nhắc tới lúc này

    Notes(File file) {
        this.file = file;
        try {
            if (file != null && file.exists()) {
                JSONObject o = new JSONObject(new String(Sounds.read(new FileInputStream(file), 4 << 20), "UTF-8"));
                checked = o.optLong("checked");
                JSONArray a = o.getJSONArray("notes");
                for (int i = 0; i < a.length(); i++) { Note n = Note.from(a.getJSONObject(i)); list.add(n); nextId = Math.max(nextId, n.id + 1); }
            }
        } catch (Exception e) { L.e("Không đọc được lịch", e); }
    }

    private void save() {
        if (file == null) return;
        try {
            JSONArray a = new JSONArray();
            for (Note n : list) a.put(n.json());
            File t = new File(file.getPath() + ".tmp");
            FileOutputStream o = new FileOutputStream(t);
            o.write(new JSONObject().put("checked", checked).put("notes", a).toString().getBytes("UTF-8"));
            o.close();
            if (!t.renameTo(file)) { file.delete(); t.renameTo(file); }
        } catch (Exception e) { L.e("Không lưu được lịch", e); }
    }

    synchronized Note put(Note n) throws Exception {
        for (int i = 0; i < list.size(); i++) if (n.id > 0 && list.get(i).id == n.id) { list.set(i, n); save(); return n; }
        if (list.size() >= MAX) throw new Exception("Lịch đã đầy (" + MAX + " ghi chú), xóa bớt rồi thêm");
        n.id = nextId++;
        list.add(n);
        save();
        return n;
    }

    synchronized boolean delete(int id) { for (int i = 0; i < list.size(); i++) if (list.get(i).id == id) { list.remove(i); save(); return true; } return false; }
    synchronized List<Note> all() { return new ArrayList<>(list); }

    /** Mục app tự thêm vào lịch lúc xem; việc nhắc bằng giọng nói do nơi khác lo. */
    interface Auto { Note get(); }
    volatile Auto auto;
    /** Mọi mục để hiện trên lịch. */
    List<Note> view() { List<Note> o = all(); Note n = auto == null ? null : auto.get(); if (n != null) o.add(n); return o; }

    synchronized List<Note> on(int key, TimeZone tz) {
        List<Note> o = new ArrayList<>();
        for (Note n : view()) if (n.on(key, tz)) o.add(n);
        Collections.sort(o, new Comparator<Note>() { @Override public int compare(Note a, Note b) { return a.time != b.time ? a.time - b.time : a.id - b.id; } });
        return o;
    }

    /** Các lời nhắc có hạn trong (from, to]. allDay = phút trong ngày để nhắc ghi chú cả ngày. */
    synchronized List<Hit> between(long from, long to, int allDay, TimeZone tz) {
        List<Hit> o = new ArrayList<>();
        for (Note n : list) {
            if (!n.remind) continue;
            for (int b : n.before) {
                int d0 = Days.today(from + b * 60000L, tz), d1 = Days.today(to + b * 60000L, tz);
                for (int d = d0; d <= d1; d = Days.plus(d, 1, tz)) {
                    if (!n.on(d, tz)) continue;
                    long at = Days.at(d, n.time < 0 ? allDay : n.time, tz) - b * 60000L;
                    if (at > from && at <= to) o.add(new Hit(n, d, b, at));
                }
            }
        }
        Collections.sort(o, new Comparator<Hit>() { @Override public int compare(Hit a, Hit b) { return a.at < b.at ? -1 : a.at > b.at ? 1 : 0; } });
        return o;
    }

    /** Lời nhắc tới hạn từ lần xét trước; loa tắt lâu thì chỉ nhắc bù trong 3 tiếng. */
    synchronized List<Hit> due(long now, int allDay, TimeZone tz) {
        long from = checked == 0 || checked > now ? now - 60000 : Math.max(checked, now - 3 * 3600000L);
        List<Hit> h = between(from, now, allDay, tz);
        boolean write = !h.isEmpty() || now - checked > 600000;
        checked = now;
        if (write) save();
        return h;
    }

    static String clock(int t) { int h = t / 60, m = t % 60; String p = h < 4 ? "sáng" : h < 11 ? "sáng" : h < 13 ? "trưa" : h < 18 ? "chiều" : h < 22 ? "tối" : "đêm"; int h12 = h > 12 ? h - 12 : h == 0 ? 12 : h; return h12 + " giờ" + (m > 0 ? " " + m : "") + " " + p; }

    static String speak(Hit h, long now, TimeZone tz) {
        Note n = h.note;
        return "Nhắc lịch: " + n.title + (h.before == 0 && n.time >= 0 && Math.abs(Timers.minutes(now, tz) - n.time) <= 5 ? ", bây giờ là " + clock(n.time) : ", " + (n.time >= 0 ? clock(n.time) + " " : "") + Days.speak(h.day, now, tz))
                + (n.text.isEmpty() ? "." : ". " + (n.text.length() > 160 ? n.text.substring(0, 160) : n.text) + ".");
    }

    /** Đọc lịch từ ngày a tới ngày b. */
    String describe(int a, int b, long now, TimeZone tz) {
        StringBuilder s = new StringBuilder();
        int k = 0, more = 0;
        for (int d = a; d <= b; d = Days.plus(d, 1, tz)) {
            List<Note> l = on(d, tz);
            if (l.isEmpty()) continue;
            if (k >= 8) { more += l.size(); continue; }
            String day = Days.speak(d, now, tz);
            s.append(s.length() > 0 ? " " : "").append(Character.toUpperCase(day.charAt(0))).append(day.substring(1)).append(": ");
            for (int i = 0; i < l.size(); i++) { Note n = l.get(i); s.append(i > 0 ? "; " : "").append(n.time >= 0 ? clock(n.time) + " " : "").append(n.title); k++; }
            s.append('.');
        }
        if (s.length() == 0) return (a == b ? cap(Days.speak(a, now, tz)) : "Sắp tới") + " không có gì trong lịch.";
        return s + (more > 0 ? " Và " + more + " việc khác." : "");
    }

    static String cap(String s) { return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1); }

    // ------------------------------------------------------------------ hiểu câu nói

    static final class Say { String op; int from, to; Note note; String find; }        // op: list | add | del

    private static final String PO = "(?:(?:hãy|làm ơn|bạn|loa|em|cho tôi|cho mình|cho em|giúp tôi|giúp mình|giúp) )*";
    private static final Pattern ADD = Pattern.compile("^" + PO + "(?:thêm|ghi|tạo|đặt|lên|lưu|ghi lại|viết)(?: cho (?:tôi|mình|em))?(?: vào)? (?:lịch hẹn|lịch|ghi chú|sự kiện|lời nhắc)(?: (?:là|rằng|việc|cho tôi|cho mình|mới))* (.+)$");
    private static final Pattern REMIND = Pattern.compile("^" + PO + "(?:nhắc|nhớ nhắc|nhắc nhở)(?: (?:tôi|mình|em|con|cả nhà|nhà|anh|chị|bố|mẹ))? (.+)$");
    private static final Pattern DEL = Pattern.compile("^" + PO + "(?:xóa|xoá|hủy|huỷ|bỏ) (?:lịch hẹn|lịch|ghi chú|sự kiện) (.+)$");
    private static final Pattern EXPL = Pattern.compile(".* (?:thứ (?:hai|ba|tư|năm|sáu|bảy|bẩy|[2-7])|chủ nhật|(?:ngày|mùng|mồng) \\d{1,2}|rằm tháng \\d{1,2}|ngày kia|ngày mốt|tuần sau|tuần tới|\\d{1,3} ngày nữa|(?:hằng|hàng|mỗi) (?:tuần|tháng|năm)) .*");

    static Say parse(String text, long now, TimeZone tz) {
        if (text == null) return null;
        String n = Days.digits(Timers.prep(text.replaceAll("(\\d{1,2})\\s*/\\s*(\\d{1,2})\\s*/\\s*(\\d{4})", "ngày $1 tháng $2 năm $3").replaceAll("(\\d{1,2})\\s*/\\s*(\\d{1,2})", "ngày $1 tháng $2").replaceAll("(?i)ngày\\s+ngày", "ngày")));
        if (n.isEmpty() || n.split(" ").length > 40) return null;
        String q = " " + n + " ";
        int today = Days.today(now, tz);
        Matcher m = ADD.matcher(n);
        Matcher r = REMIND.matcher(n);
        boolean add = m.matches(), rem = !add && EXPL.matcher(q).matches() && r.matches();
        if (add || rem) {
            Note o = new Note();
            String s = add ? m.group(1) : r.group(1);
            Matcher bf = Pattern.compile("(?:^| )(?:và )?(?:nhắc )?trước (" + Timers.DUR.pattern() + "|(\\d{1,2}|một|hai|ba) ngày)(?= |$)").matcher(s);
            if (bf.find()) {
                long ms = Timers.duration(bf.group(1));
                int days = bf.group(2) == null ? 0 : bf.group(2).matches("\\d+") ? Integer.parseInt(bf.group(2)) : Timers.digitWord(bf.group(2));
                o.before.add(ms > 0 ? (int) (ms / 60000) : days * 1440);
                s = (s.substring(0, bf.start()) + s.substring(bf.end())).trim();
            }
            o.before.add(0);
            Days.Hit h = Days.find(s, now, tz);
            if (h != null) s = h.rest;
            o.date = h == null || h.date == 0 ? today : h.date;
            if (h != null) o.repeat = h.repeat.equals("yearly") ? h.lunar ? "lyearly" : "yearly" : h.repeat.equals("monthly") ? h.lunar ? "lmonthly" : "monthly" : h.repeat;
            if (h != null && h.repeat.isEmpty() && h.mask != 0 && h.date == 0) { for (int i = 0; i < 7; i++) { int k = Days.plus(today, i, tz); if ((h.mask >> Days.dow(Days.cal(k, tz)) & 1) != 0) { o.date = k; break; } } o.repeat = "weekly"; }
            Matcher t = Pattern.compile("(?:^| )(?:vào lúc |lúc |vào |hồi )?" + Timers.TOD.pattern()).matcher(s);
            if (t.find()) {
                Matcher t2 = Timers.TOD.matcher(s.substring(t.start()));
                if (t2.find()) { long at = Timers.timeOfDay(t2, now, tz, true); if (at > 0) { Calendar c = Calendar.getInstance(tz); c.setTimeInMillis(at); o.time = c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE); } }
                s = s.substring(0, t.start()) + " " + s.substring(t.end());
            }
            if (o.time >= 0 && (h == null || h.date == 0) && o.repeat.isEmpty() && Days.at(today, o.time, tz) <= now) o.date = Days.plus(today, 1, tz);
            s = s.replaceAll("\\s+", " ").trim().replaceFirst("^(?:là|rằng|phải|nhớ|để|thì|về việc|việc|đi việc|vào|có) ", "").replaceFirst("(?: (?:nhé|nha|đi|với|giùm|vào|lúc))+$", "").trim();
            if (s.isEmpty()) return null;
            o.title = cap(s);
            Say y = new Say(); y.op = "add"; y.note = o; return y;
        }
        m = DEL.matcher(n);
        if (m.matches()) { Say y = new Say(); y.op = "del"; y.find = m.group(1).replaceFirst("^(?:là|về|việc) ", "").trim(); return y; }
        // hỏi lịch: bỏ phần ngày đi, còn lại phải là các chữ hỏi quen thuộc
        if (!q.matches(".* (?:lịch|ghi chú|sự kiện|việc|hẹn|gì) .*") || q.contains(" âm lịch ") || q.contains(" lịch sử ")) return null;
        String day = q;
        int a = 0, b = 0;
        if (day.contains(" tuần này ") || day.contains(" mấy ngày tới ") || day.contains(" sắp tới ")) { a = today; b = day.contains(" tuần này ") ? Days.plus(today, 6 - Days.dow(Days.cal(today, tz)), tz) : Days.plus(today, 14, tz); day = day.replaceAll(" (?:trong )?(?:tuần này|mấy ngày tới|sắp tới)(?= )", ""); }
        else if (day.matches(".* tuần (?:sau|tới) .*") && !day.matches(".* (?:thứ|chủ nhật) .*")) { a = Days.plus(today, 7 - Days.dow(Days.cal(today, tz)), tz); b = Days.plus(a, 6, tz); day = day.replaceAll(" tuần (?:sau|tới)(?= )", ""); }
        else if (day.contains(" tháng này ")) { a = today; Calendar c = Days.cal(today, tz); b = today / 100 * 100 + c.getActualMaximum(Calendar.DAY_OF_MONTH); day = day.replaceAll(" (?:trong )?tháng này(?= )", ""); }
        else { Days.Hit h = Days.find(n, now, tz); if (h != null && h.date > 0) { a = b = h.date; day = " " + h.rest + " "; } }
        String left = day.replaceAll(" (?:có|lịch|hẹn|trình|ghi|chú|sự|kiện|việc|gì|nào|không|của|tôi|mình|em|đọc|xem|nghe|cho|biết|kiểm|tra|làm|mở|cần|phải|những|các|thế|vậy|nhỉ|ạ|đi|nhé|hôm|loa|bao|nhiêu|còn|nữa|trong)(?= )", "").trim();
        if (!left.isEmpty()) return null;
        boolean key = q.matches(".* (?:lịch|ghi chú|sự kiện) .*") || q.matches(".* có (?:việc|hẹn) gì .*") || a > 0 && q.matches(".* có gì (?:không )?");
        if (!key) return null;
        if (a == 0) { a = today; b = Days.plus(today, 14, tz); }
        Say y = new Say(); y.op = "list"; y.from = a; y.to = b;
        return y;
    }

    static String confirm(Note n, long now, TimeZone tz) {
        String r = n.repeat.equals("daily") ? ", hằng ngày" : n.repeat.equals("weekly") ? ", hằng tuần" : n.repeat.equals("monthly") ? ", hằng tháng" : n.repeat.equals("yearly") ? ", hằng năm" : n.repeat.equals("lmonthly") ? ", hằng tháng theo âm lịch" : n.repeat.equals("lyearly") ? ", hằng năm theo âm lịch" : "";
        int b = 0; for (int x : n.before) b = Math.max(b, x);
        return "Đã ghi vào lịch: " + n.title + ", " + (n.time >= 0 ? clock(n.time) + " " : "") + Days.speak(n.date, now, tz) + r + (b > 0 ? ", nhắc trước " + (b % 1440 == 0 ? b / 1440 + " ngày" : Timers.speakDur(b * 60000L)) : "") + ".";
    }

    /** Xóa ghi chú khớp tên; trả về tên đã xóa hoặc null. */
    synchronized String deleteLike(String q) {
        String w = q.toLowerCase(java.util.Locale.ROOT);
        for (Note n : list) if (n.title.toLowerCase(java.util.Locale.ROOT).contains(w) || w.contains(n.title.toLowerCase(java.util.Locale.ROOT))) { String t = n.title; delete(n.id); return t; }
        return null;
    }
}
