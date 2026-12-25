package vn.r1.troly;

import java.net.HttpURLConnection;
import org.json.JSONObject;

/**
 * Báo cho người phát hành biết loa đang dùng app: mỗi ngày một lần gửi mã máy, phiên bản, có key hay chưa vào Google Sheet của họ
 * (tools/thong-ke.gs). Không gửi gì khác. Trang Key của loa ghi rõ việc này và có công tắc tắt. URL trống = không gửi gì.
 */
final class Report {
    static final String URL = "https://script.google.com/macros/s/AKfycbxXB_Dp-2sBaQ8CW24zskPSe2eFjwXT35vw7Ifkdvk3jglVCkMWe3rLXySPeqxQp-3o/exec";
    static String url() { return System.getProperty("r1.report", URL); }
    static final long FIRST = 5 * 60000L, EVERY = 24 * 3600000L, RETRY = 3600000L;

    static JSONObject body(String code, String version, String state) throws Exception { return new JSONObject().put("c", code).put("v", version).put("k", state); }

    private long next = Net.up() + FIRST;
    /** Gọi mỗi phút. */
    void tick(final boolean allowed, final String code, final String version, final String state) {
        if (url().isEmpty() || !allowed || code.isEmpty() || Net.up() < next || !Net.online()) return;
        next = Net.up() + RETRY;
        new Thread(new Runnable() { @Override public void run() { try { send(code, version, state); next = Net.up() + EVERY; } catch (Exception e) { L.i("Báo đang dùng app: " + e.getMessage()); } } }, "report").start();
    }
    static void send(String code, String version, String state) throws Exception {
        HttpURLConnection c = Net.open(url(), "POST");
        c.setInstanceFollowRedirects(false);                           // Google nhận xong thì trả 302 tới trang kết quả, không cần đọc
        c.setRequestProperty("Content-Type", "text/plain");
        Net.Resp r = Net.send(c, body(code, version, state).toString().getBytes("UTF-8"), 15000, 30000);
        if (r.code != 200 && r.code != 302) throw new Exception("máy chủ trả về " + r.code);
        String to = c.getHeaderField("Location");
        if (to != null && to.startsWith("https://accounts.google.com/")) throw new Exception("bảng tính chưa cho “Bất kỳ ai” truy cập");
    }
}
