package vn.r1.troly;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.TimeZone;

/**
 * Đếm số ngày liên tục loa có chạy app. Đủ DAYS ngày thì tự hiện mục ẩn "Kho âm thanh" (uiLab) và báo một lần trên trang.
 * Chỉ mở một lần: sau đó người dùng giấu đi (chạm 5 lần vào số phiên bản) thì không tự mở lại.
 */
final class Streak {
    static final int DAYS = 15;
    static final int REAL = 20261201;                                  // đồng hồ loa sớm hơn ngày này = chưa chỉnh giờ (R1 không có pin giữ giờ)
    private final SharedPreferences sp;

    Streak(Context c) { sp = c.getSharedPreferences("streak", Context.MODE_PRIVATE); }

    /** {ngày gần nhất, số ngày liên tục} sau khi loa chạy vào ngày `today` (yyyymmdd). */
    static int[] step(int last, int n, int today, TimeZone tz) {
        if (today < REAL || today == last) return new int[]{last, n};
        if (last == 0) return new int[]{today, 1};
        if (today < last) return new int[]{today, n};                  // từng nhảy nhầm sang ngày sau: chỉnh lại mốc, không mất ngày đã đếm
        return new int[]{today, today == Days.plus(last, 1, tz) ? n + 1 : 1};
    }

    /** Gọi mỗi phút. true đúng một lần, khi vừa đủ số ngày. */
    synchronized boolean tick(long now, TimeZone tz) {
        if (sp.getBoolean("done", false)) return false;
        int last = sp.getInt("day", 0), n = sp.getInt("n", 0);
        int[] s = step(last, n, Days.today(now, tz), tz);
        if (s[0] == last && s[1] == n) return false;
        boolean full = s[1] >= DAYS;
        sp.edit().putInt("day", s[0]).putInt("n", s[1]).putBoolean("done", full).commit();
        return full;
    }

    /** Còn thông báo chưa xem trên trang. */
    boolean fresh() { return sp.getBoolean("fresh", false); }
    void fresh(boolean on) { sp.edit().putBoolean("fresh", on).commit(); }
}
