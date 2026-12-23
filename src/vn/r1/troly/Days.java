package vn.r1.troly;

import java.util.Calendar;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Hiểu ngày trong câu nói ("ngày 25 tháng 12", "thứ hai tuần sau", "mùng 10 tháng 3 âm lịch") và các thứ lặp lại trong tuần. */
final class Days {
    private Days() { }
    static final int MON = 1, TUE = 2, WED = 4, THU = 8, FRI = 16, SAT = 32, SUN = 64, WORK = 31, WEEKEND = 96, ALL = 127;
    static final String[] NAME = {"thứ hai", "thứ ba", "thứ tư", "thứ năm", "thứ sáu", "thứ bảy", "chủ nhật"};

    static int key(int y, int m, int d) { return y * 10000 + m * 100 + d; }
    static int key(Calendar c) { return key(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH)); }

    static Calendar cal(int key, TimeZone tz) {
        Calendar c = Calendar.getInstance(tz);
        c.clear();
        c.set(key / 10000, key / 100 % 100 - 1, key % 100, 0, 0, 0);
        return c;
    }
    static int today(long now, TimeZone tz) { Calendar c = Calendar.getInstance(tz); c.setTimeInMillis(now); return key(c); }
    static int plus(int key, int days, TimeZone tz) { Calendar c = cal(key, tz); c.add(Calendar.DAY_OF_MONTH, days); return key(c); }
    static long at(int key, int minutes, TimeZone tz) { Calendar c = cal(key, tz); c.set(Calendar.HOUR_OF_DAY, minutes / 60); c.set(Calendar.MINUTE, minutes % 60); return c.getTimeInMillis(); }

    /** 0 = thứ hai … 6 = chủ nhật. */
    static int dow(Calendar c) { return (c.get(Calendar.DAY_OF_WEEK) + 5) % 7; }

    private static final String DW = "(?:thứ (?:hai|ba|tư|năm|sáu|bảy|bẩy|[2-7])|chủ nhật|chúa nhật)";

    static int dowOf(String s) {
        if (s.startsWith("ch")) return 6;
        String w = s.substring(4);
        return w.matches("[2-7]") ? w.charAt(0) - '2' : w.equals("bẩy") ? 5 : java.util.Arrays.asList("hai", "ba", "tư", "năm", "sáu", "bảy").indexOf(w);
    }

    /** Câu đã lấy bớt phần ngày / thứ lặp lại. */
    static final class Hit { int date = 0, mask = 0; String repeat = "", rest; boolean lunar; }

    /** Số đọc bằng chữ sau "ngày", "tháng", "mùng": "ngày hai mươi lăm tháng mười hai" → "ngày 25 tháng 12". */
    static String digits(String n) {
        Matcher m = Pattern.compile("(?:^| )(ngày|tháng|mùng|mồng|rằm tháng) ((?:mười|hai mươi|ba mươi|một|hai|ba|bốn|tư|năm|sáu|bảy|bẩy|tám|chín|giêng|chạp)(?: (?:một|mốt|hai|ba|bốn|tư|năm|lăm|sáu|bảy|bẩy|tám|chín))?)(?= |$)").matcher(n);
        StringBuffer b = new StringBuffer();
        while (m.find()) {
            String[] w = m.group(2).split(" ");
            int v = 0;
            int i = 0;
            if (w[0].equals("giêng")) v = 1;
            else if (w[0].equals("chạp")) v = 12;
            else if (w[0].equals("mười")) { v = 10; i = 1; }
            else if (w.length > 1 && w[1].equals("mươi")) { v = Timers.digitWord(w[0]) * 10; i = 2; }
            else { v = Timers.digitWord(w[0]); i = w.length; }
            if (i > 0 && i < w.length) v += Math.max(0, Timers.digitWord(w[i]));
            String tail = "";
            if (i == w.length && w.length > 1 && !w[1].equals("mươi") && !w[0].equals("mười")) tail = " " + w[1];
            m.appendReplacement(b, Matcher.quoteReplacement((m.start() == 0 ? "" : " ") + m.group(1) + " " + v + tail));
        }
        return m.appendTail(b).toString();
    }

    /** Tìm các thứ lặp lại / ngày cụ thể. Trả về null nếu câu không nói ngày nào. */
    static Hit find(String n, long now, TimeZone tz) {
        Hit h = new Hit();
        n = digits(n.replaceAll("(\\d) mươi", "$1"));
        int today = today(now, tz);
        String q = (" " + n + " ").replaceFirst(" (mùng|mồng) (\\d{1,2})(?: tháng (?:giêng|1))? tết ", " $1 $2 tháng 1 âm lịch ").replaceFirst(" ngày tết ", " mùng 1 tháng 1 âm lịch ");
        Matcher rp = Pattern.compile(" (hằng|hàng|mỗi|mọi) (ngày|tuần|tháng|năm)(?= )").matcher(q);
        if (rp.find()) { h.repeat = rp.group(2).equals("ngày") ? "daily" : rp.group(2).equals("tuần") ? "weekly" : rp.group(2).equals("tháng") ? "monthly" : "yearly"; q = q.substring(0, rp.start()) + q.substring(rp.end()); }
        h.lunar = q.contains(" âm lịch ") || q.contains(" âm ") && q.contains(" tháng ") || q.contains(" rằm ") || q.contains(" mùng ") || q.contains(" mồng ");
        q = q.replaceFirst(" (?:âm lịch|dương lịch)(?= )", "");
        // thứ lặp lại
        int mask = 0;
        Matcher r = Pattern.compile(" (?:từ )?(" + DW + ") (?:đến|tới) (" + DW + ")(?= )").matcher(q);
        if (r.find()) { int a = dowOf(r.group(1)), b = dowOf(r.group(2)); for (int i = a; ; i = (i + 1) % 7) { mask |= 1 << i; if (i == b) break; } q = cut(q, r); }
        Matcher w = Pattern.compile(" (?:vào )?(?:các |những )?(ngày thường|ngày đi làm|ngày làm việc|ngày trong tuần|ngày đi học|cuối tuần|ngày cuối tuần)(?= )").matcher(q);
        if (w.find() && !q.contains(" trừ cuối tuần ")) { mask |= w.group(1).contains("cuối") ? WEEKEND : WORK; q = cut(q, w); }
        Matcher x = Pattern.compile(" (?:trừ|ngoại trừ|không kể) (cuối tuần|" + DW + "(?: (?:và )?" + DW + ")*)(?= )").matcher(q);
        if (x.find()) { int off = x.group(1).equals("cuối tuần") ? WEEKEND : mask(x.group(1)); mask = (mask == 0 ? ALL : mask) & ~off; q = cut(q, x); }
        Matcher ds = Pattern.compile(" (?:vào )?(?:các |những |mỗi |mọi )?(" + DW + "(?:(?: và)? " + DW + ")+)(?= )").matcher(q);
        if (ds.find()) { mask |= mask(ds.group(1)); q = cut(q, ds); }
        Matcher ev = Pattern.compile(" (?:vào )?(?:các |những |mỗi |mọi )(" + DW + ")(?= )").matcher(q);
        if (ev.find()) { mask |= mask(ev.group(1)); q = cut(q, ev); }
        Matcher one = Pattern.compile(" (?:vào )?(" + DW + ")(?: (?:tuần )?(này|sau|tới))?(?= )").matcher(q);
        if (one.find()) {
            int d = dowOf(one.group(1));
            if ("weekly".equals(h.repeat)) mask |= 1 << d;
            Calendar c = cal(today, tz);
            int cur = dow(c), add = (d - cur + 7) % 7;
            if ("sau".equals(one.group(2)) || "tới".equals(one.group(2)) && one.group(0).contains("tuần")) add = 7 - cur + d;                  // thứ mấy của tuần kế tiếp
            h.date = plus(today, add, tz);
            q = cut(q, one);
        }
        // ngày cụ thể
        Matcher dm = Pattern.compile(" (?:vào )?(?:ngày |mùng |mồng )(\\d{1,2}) tháng (\\d{1,2})(?: năm (\\d{4}))?(?= )").matcher(q);
        Matcher ram = Pattern.compile(" (?:vào )?(?:ngày )?rằm tháng (\\d{1,2})(?= )").matcher(q);
        Matcher dd = Pattern.compile(" (?:vào )?(?:ngày |mùng |mồng )(\\d{1,2})(?: tháng (này|sau|tới))?(?= )").matcher(q);
        Matcher nx = Pattern.compile(" (\\d{1,3}) ngày nữa(?= )").matcher(q);
        Matcher rel = Pattern.compile(" (hôm nay|ngày mai|sáng mai|trưa mai|chiều mai|tối mai|mai|ngày kia|ngày mốt|mốt|tuần sau|tuần tới)(?= )").matcher(q);
        if (dm.find()) { h.date = next(today, Integer.parseInt(dm.group(1)), Integer.parseInt(dm.group(2)), dm.group(3) == null ? 0 : Integer.parseInt(dm.group(3)), h.lunar, tz); q = cut(q, dm); }
        else if (ram.find()) { h.date = next(today, 15, Integer.parseInt(ram.group(1)), 0, true, tz); q = cut(q, ram); }
        else if (dd.find()) {
            int day = Integer.parseInt(dd.group(1));
            if (h.lunar) { for (int i = 0; i < 60 && h.date == 0; i++) { int k = plus(today, i, tz); if (Lunar.fromSolar(k % 100, k / 100 % 100, k / 10000)[0] == day) h.date = k; } }
            else { Calendar c = cal(today, tz); if (dd.group(2) != null && !dd.group(2).equals("này")) c.add(Calendar.MONTH, 1); else if (day < today % 100) c.add(Calendar.MONTH, 1); for (int i = 0; i < 3; i++) { if (day <= c.getActualMaximum(Calendar.DAY_OF_MONTH)) { c.set(Calendar.DAY_OF_MONTH, day); h.date = key(c); break; } c.add(Calendar.MONTH, 1); } }
            q = cut(q, dd);
        } else if (nx.find()) { h.date = plus(today, Integer.parseInt(nx.group(1)), tz); q = cut(q, nx); }
        else if (rel.find()) {
            String s = rel.group(1);
            h.date = plus(today, s.equals("hôm nay") ? 0 : s.startsWith("tuần") ? 7 : s.equals("ngày kia") || s.endsWith("mốt") ? 2 : 1, tz);
            q = q.substring(0, rel.start()) + (s.matches("(?:sáng|trưa|chiều|tối) mai") ? " " + s.substring(0, s.indexOf(' ')) : "") + q.substring(rel.end());
        }
        h.mask = mask;
        h.rest = q.replaceAll("\\s+", " ").trim();
        return h.date == 0 && h.mask == 0 && h.repeat.isEmpty() ? null : h;
    }

    private static String cut(String q, Matcher m) { return q.substring(0, m.start()) + q.substring(m.end()); }
    private static int mask(String s) { int r = 0; Matcher m = Pattern.compile(DW).matcher(s); while (m.find()) r |= 1 << dowOf(m.group()); return r; }

    /** Ngày d/m gần nhất từ hôm nay (âm lịch: đổi ra dương). 0 nếu không có ngày đó. */
    static int next(int today, int d, int m, int y, boolean lunar, TimeZone tz) {
        if (d < 1 || d > 31 || m < 1 || m > 12) return 0;
        if (lunar) { for (int i = 0; i < 800; i++) { int k = plus(today, i, tz); int[] l = Lunar.fromSolar(k % 100, k / 100 % 100, k / 10000); if (l[0] == d && l[1] == m && l[3] == 0 && (y == 0 || l[2] == y)) return k; } return 0; }
        for (int yy = y > 0 ? y : today / 10000; yy < today / 10000 + 5 || yy == y; yy++) { Calendar c = cal(key(yy, m, 1), tz); if (d <= c.getActualMaximum(Calendar.DAY_OF_MONTH) && (y > 0 || key(yy, m, d) >= today)) return key(yy, m, d); if (y > 0) return 0; }
        return 0;
    }

    static String maskText(int m) {
        if (m == ALL) return "hằng ngày";
        if (m == WORK) return "thứ hai đến thứ sáu";
        if (m == WEEKEND) return "cuối tuần";
        if (m == (ALL & ~SUN)) return "hằng ngày trừ chủ nhật";
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 7; i++) if ((m >> i & 1) != 0) b.append(b.length() > 0 ? ", " : "").append(NAME[i]);
        return b.toString();
    }

    /** "hôm nay", "ngày mai", "thứ sáu ngày 25 tháng 12". */
    static String speak(int key, long now, TimeZone tz) {
        int t = today(now, tz);
        if (key == t) return "hôm nay";
        if (key == plus(t, 1, tz)) return "ngày mai";
        if (key == plus(t, 2, tz)) return "ngày kia";
        return NAME[dow(cal(key, tz))] + " ngày " + key % 100 + " tháng " + key / 100 % 100 + (key / 10000 != t / 10000 ? " năm " + key / 10000 : "");
    }
}
