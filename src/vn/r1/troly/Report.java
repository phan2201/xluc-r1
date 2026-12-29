package vn.r1.troly;

import java.net.HttpURLConnection;
import org.json.JSONObject;

/**
 * Báo cho người phát hành biết loa đang dùng app: mỗi ngày một lần gửi mã máy, phiên bản, có key hay chưa vào Google Sheet của họ
 * (tools/thong-ke.gs), kèm ngày hết Premium. Không gửi gì khác. Trang Key của loa ghi rõ việc này và có công tắc tắt. URL trống = không gửi gì.
 * locks(): tải danh sách loa bị khóa Premium về tự so, không gửi mã máy đi, nên chạy cả khi đã tắt báo.
 */
final class Report {
    static final String URL = "https://script.google.com/macros/s/AKfycbyo0KGPgWu8DLLllmTyTa9ZlkE-hJ-ot_jumFgZMM5mq7JGeAasMwSPNMZgCUUbSk--/exec";
    static String url() { return System.getProperty("r1.report", URL); }
    static final long FIRST = 5 * 60000L, EVERY = 24 * 3600000L, RETRY = 3600000L;

    static JSONObject body(String code, String version, String state, long end) throws Exception { return new JSONObject().put("c", code).put("v", version).put("k", state).put("e", end); }

    private long next = Net.up() + FIRST;
    volatile long sent = 0;                                            // lần báo được gần nhất (giờ của loa)
    volatile String problem = "";
    /** Bản của thong-ke.gs đang chạy ở nơi nhận: −1 = chưa biết. Từ bản 3 có tin nhắn. */
    static volatile int ban = -1;
    /** Báo ngay (người dùng bấm); ném lỗi nếu không tới nơi. */
    void now(String code, String version, String state, long end) throws Exception {
        if (url().isEmpty() || code.isEmpty()) throw new Exception("App này chưa có nơi nhận");
        try { send(code, version, state, end); sent = System.currentTimeMillis(); problem = ""; next = Net.up() + EVERY; }
        catch (Exception e) { problem = why(e); throw new Exception(problem); }
    }
    static String why(Exception e) { String m = String.valueOf(e.getMessage()); return m.contains("bảng tính") || m.startsWith("máy chủ") ? m : "loa chưa ra được Internet"; }
    /** Gọi mỗi phút. */
    void tick(final boolean allowed, final String code, final String version, final String state, final long end) {
        if (url().isEmpty() || !allowed || code.isEmpty() || Net.up() < next || !Net.online()) return;
        next = Net.up() + RETRY;
        new Thread(new Runnable() { @Override public void run() { try { now(code, version, state, end); L.i("Đã báo người phát hành loa đang dùng app"); } catch (Exception e) { L.i("Báo đang dùng app: " + e.getMessage()); } } }, "report").start();
    }
    static void send(String code, String version, String state, long end) throws Exception {
        HttpURLConnection c = Net.open(url(), "POST");
        c.setInstanceFollowRedirects(false);                           // Google nhận xong thì trả 302 tới trang kết quả, không cần đọc
        c.setRequestProperty("Content-Type", "text/plain");
        Net.Resp r = Net.send(c, body(code, version, state, end).toString().getBytes("UTF-8"), 15000, 30000);
        if (r.code != 200 && r.code != 302) throw new Exception("máy chủ trả về " + r.code);
        String to = c.getHeaderField("Location");
        if (to != null && to.startsWith("https://accounts.google.com/")) throw new Exception("bảng tính chưa cho “Bất kỳ ai” truy cập");
    }

    // ---- danh sách loa bị khóa Premium
    static final long LOCK_EVERY = 3 * 3600000L;
    private long nextLock = Net.up() + 2 * 60000L;
    interface Locked { void set(boolean on); }
    /** Gọi mỗi phút; now = người dùng đang mở trang Key, xem lại ngay (cách lần trước ít nhất 1 phút). */
    private long lastLock = 0;
    synchronized void lockTick(final String code, boolean now, final Locked f) {
        long up = Net.up();
        if (url().isEmpty() || code.isEmpty() || !Net.online() || (now ? lastLock > 0 && up - lastLock < 60000 : up < nextLock)) return;
        lastLock = up; nextLock = up + RETRY;
        new Thread(new Runnable() { @Override public void run() {
            try { Boolean b = locks(code); nextLock = Net.up() + LOCK_EVERY; if (b != null) f.set(b); }
            catch (Exception e) { L.i("Xem danh sách khóa: " + e.getMessage()); }
        } }, "khoa").start();
    }
    /** null = nơi nhận chưa có danh sách khóa (bản cũ): giữ nguyên trạng thái đang có. */
    static Boolean locks(String code) throws Exception {
        HttpURLConnection c = Net.open(url(), "GET");
        Net.Resp r = Net.send(c, null, 15000, 30000);
        String t = r.text().trim();
        if (r.code != 200 || !t.startsWith("{")) return null;
        JSONObject j = new JSONObject(t);
        ban = j.optInt("ban", 0);
        org.json.JSONArray a = j.optJSONArray("khoa");
        if (a == null) return null;
        String me = Activation.tag(code);
        for (int i = 0; i < a.length(); i++) if (me.equals(a.optString(i))) return true;
        return false;
    }
}
