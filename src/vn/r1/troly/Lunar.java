package vn.r1.troly;

import java.util.Calendar;
import java.util.TimeZone;

/**
 * Âm lịch Việt Nam (múi giờ +7) theo thuật toán của Hồ Ngọc Đức, và các câu trả lời về giờ / ngày / Tết.
 */
public final class Lunar {
    private Lunar() { }

    static final String[] CAN = {"Giáp", "Ất", "Bính", "Đinh", "Mậu", "Kỷ", "Canh", "Tân", "Nhâm", "Quý"};
    static final String[] CHI = {"Tý", "Sửu", "Dần", "Mão", "Thìn", "Tỵ", "Ngọ", "Mùi", "Thân", "Dậu", "Tuất", "Hợi"};
    static final String[] THU = {"Chủ nhật", "thứ Hai", "thứ Ba", "thứ Tư", "thứ Năm", "thứ Sáu", "thứ Bảy"};
    private static final double TZ = 7.0;

    static int jdFromDate(int dd, int mm, int yy) {
        int a = (14 - mm) / 12, y = yy + 4800 - a, m = mm + 12 * a - 3;
        int jd = dd + (153 * m + 2) / 5 + 365 * y + y / 4 - y / 100 + y / 400 - 32045;
        if (jd < 2299161) jd = dd + (153 * m + 2) / 5 + 365 * y + y / 4 - 32083;
        return jd;
    }

    static int newMoonDay(int k) {
        double T = k / 1236.85, T2 = T * T, T3 = T2 * T, dr = Math.PI / 180;
        double jd1 = 2415020.75933 + 29.53058868 * k + 0.0001178 * T2 - 0.000000155 * T3;
        jd1 += 0.00033 * Math.sin((166.56 + 132.87 * T - 0.009173 * T2) * dr);
        double M = 359.2242 + 29.10535608 * k - 0.0000333 * T2 - 0.00000347 * T3;
        double Mpr = 306.0253 + 385.81691806 * k + 0.0107306 * T2 + 0.00001236 * T3;
        double F = 21.2964 + 390.67050646 * k - 0.0016528 * T2 - 0.00000239 * T3;
        double c1 = (0.1734 - 0.000393 * T) * Math.sin(M * dr) + 0.0021 * Math.sin(2 * dr * M);
        c1 = c1 - 0.4068 * Math.sin(Mpr * dr) + 0.0161 * Math.sin(dr * 2 * Mpr);
        c1 = c1 - 0.0004 * Math.sin(dr * 3 * Mpr);
        c1 = c1 + 0.0104 * Math.sin(dr * 2 * F) - 0.0051 * Math.sin(dr * (M + Mpr));
        c1 = c1 - 0.0074 * Math.sin(dr * (M - Mpr)) + 0.0004 * Math.sin(dr * (2 * F + M));
        c1 = c1 - 0.0004 * Math.sin(dr * (2 * F - M)) - 0.0006 * Math.sin(dr * (2 * F + Mpr));
        c1 = c1 + 0.0010 * Math.sin(dr * (2 * F - Mpr)) + 0.0005 * Math.sin(dr * (2 * Mpr + M));
        double dt = T < -11 ? 0.001 + 0.000839 * T + 0.0002261 * T2 - 0.00000845 * T3 - 0.000000081 * T * T3
                : -0.000278 + 0.000265 * T + 0.000262 * T2;
        return (int) Math.floor(jd1 + c1 - dt + 0.5 + TZ / 24);
    }

    static int sunLongitude(int jdn) {
        double T = (jdn - 2451545.5 - TZ / 24) / 36525, T2 = T * T, dr = Math.PI / 180;
        double M = 357.52910 + 35999.05030 * T - 0.0001559 * T2 - 0.00000048 * T * T2;
        double L0 = 280.46645 + 36000.76983 * T + 0.0003032 * T2;
        double DL = (1.914600 - 0.004817 * T - 0.000014 * T2) * Math.sin(dr * M);
        DL = DL + (0.019993 - 0.000101 * T) * Math.sin(dr * 2 * M) + 0.000290 * Math.sin(dr * 3 * M);
        double L = (L0 + DL) * dr;
        L = L - Math.PI * 2 * Math.floor(L / (Math.PI * 2));
        return (int) Math.floor(L / Math.PI * 6);
    }

    static int lunarMonth11(int yy) {
        int off = jdFromDate(31, 12, yy) - 2415021;
        int k = (int) Math.floor(off / 29.530588853);
        int nm = newMoonDay(k);
        if (sunLongitude(nm) >= 9) nm = newMoonDay(k - 1);
        return nm;
    }

    static int leapMonthOffset(int a11) {
        int k = (int) Math.floor((a11 - 2415021.076998695) / 29.530588853 + 0.5);
        int last, i = 1, arc = sunLongitude(newMoonDay(k + i));
        do { last = arc; i++; arc = sunLongitude(newMoonDay(k + i)); } while (arc != last && i < 14);
        return i - 1;
    }

    /** {ngày, tháng, năm, nhuận(0/1)} âm lịch. */
    public static int[] fromSolar(int dd, int mm, int yy) {
        int day = jdFromDate(dd, mm, yy);
        int k = (int) Math.floor((day - 2415021.076998695) / 29.530588853);
        int monthStart = newMoonDay(k + 1);
        if (monthStart > day) monthStart = newMoonDay(k);
        int a11 = lunarMonth11(yy), b11 = a11, year;
        if (a11 >= monthStart) { year = yy; a11 = lunarMonth11(yy - 1); }
        else { year = yy + 1; b11 = lunarMonth11(yy + 1); }
        int lday = day - monthStart + 1;
        int diff = (int) Math.floor((monthStart - a11) / 29.0);
        int leap = 0, month = diff + 11;
        if (b11 - a11 > 365) {
            int lm = leapMonthOffset(a11);
            if (diff >= lm) { month = diff + 10; if (diff == lm) leap = 1; }
        }
        if (month > 12) month -= 12;
        if (month >= 11 && diff < 4) year -= 1;
        return new int[]{lday, month, year, leap};
    }

    static String canChi(int year) { return CAN[(year + 6) % 10] + " " + CHI[(year + 8) % 12]; }

    static int[] ymd(long t, TimeZone tz) {
        Calendar c = Calendar.getInstance(tz);
        c.setTimeInMillis(t);
        return new int[]{c.get(Calendar.DAY_OF_MONTH), c.get(Calendar.MONTH) + 1, c.get(Calendar.YEAR), c.get(Calendar.DAY_OF_WEEK) - 1,
                c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE)};
    }

    static String lunarText(int[] l) {
        return "ngày " + l[0] + " tháng " + l[1] + (l[3] == 1 ? " nhuận" : "");
    }

    // ------------------------------------------------------------------ câu trả lời

    static String time(long now, TimeZone tz) {
        int[] d = ymd(now, tz);
        int h = d[4], m = d[5];
        String part = h < 4 ? "sáng" : h < 11 ? "sáng" : h < 13 ? "trưa" : h < 18 ? "chiều" : h < 22 ? "tối" : "đêm";
        int h12 = h > 12 ? h - 12 : h == 0 ? 12 : h;
        return "Bây giờ là " + h12 + " giờ" + (m > 0 ? " " + m + " phút" : " đúng") + " " + part + ".";
    }

    static String date(long now, TimeZone tz, int addDays) {
        long t = Timers.addDays(now, addDays, tz);
        int[] d = ymd(t, tz);
        int[] l = fromSolar(d[0], d[1], d[2]);
        String who = addDays == 0 ? "Hôm nay" : addDays == 1 ? "Ngày mai" : addDays == -1 ? "Hôm qua" : "Ngày đó";
        return who + " là " + THU[d[3]] + ", ngày " + d[0] + " tháng " + d[1] + " năm " + d[2]
                + ", tức " + lunarText(l) + " âm lịch.";
    }

    static String lunar(long now, TimeZone tz, int addDays) {
        long t = Timers.addDays(now, addDays, tz);
        int[] d = ymd(t, tz);
        int[] l = fromSolar(d[0], d[1], d[2]);
        String who = addDays == 0 ? "Hôm nay" : addDays == 1 ? "Ngày mai" : "Hôm qua";
        return who + " là " + lunarText(l) + " năm " + canChi(l[2]) + " âm lịch.";
    }

    /** Còn bao nhiêu ngày đến Tết (mùng 1 tháng Giêng). */
    static String tet(long now, TimeZone tz) {
        for (int i = 0; i <= 400; i++) {
            int[] d = ymd(Timers.addDays(now, i, tz), tz);
            int[] l = fromSolar(d[0], d[1], d[2]);
            if (l[0] == 1 && l[1] == 1 && l[3] == 0) {
                if (i == 0) return "Hôm nay là mùng 1 Tết " + canChi(l[2]) + ". Chúc mừng năm mới!";
                return "Còn " + i + " ngày nữa là Tết " + canChi(l[2]) + ", ngày " + d[0] + " tháng " + d[1] + " năm " + d[2] + ".";
            }
        }
        return "Mình chưa tính được ngày Tết.";
    }
}
