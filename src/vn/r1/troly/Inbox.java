package vn.r1.troly;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.net.HttpURLConnection;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Nhắn tin giữa loa người dùng và loa của chủ app, qua Google Sheet của chủ app (tools/thong-ke.gs, BAN ≥ 3).
 * Loa tự tạo mã hộp thư ngẫu nhiên (token); lần đầu nhắn thì nơi nhận ghi dấu băm, về sau người khác biết mã máy cũng không đọc được thư.
 * Loa chủ app phải được bảng /chu đăng ký (có mật khẩu) mới xem được mọi hộp thư. Mật khẩu không bao giờ tới loa.
 */
final class Inbox {
    static final long SLOW = 15 * 60000L, OWNER = 3 * 60000L, FAST = 60000L, HOT = 15 * 60000L;
    static final int KEEP = 300, MAX = 500;

    interface Env {
        String code();
        boolean owner();
        /** Người dùng còn cho loa hỏi hộp thư. */
        boolean allowed();
        /** Có thư / loa mới: đọc lên. Trả về false nếu lúc này chưa tiện (loa bận, đêm): lát nữa hỏi lại. */
        boolean tell(String text);
        /** Người phát hành gửi key qua tin nhắn: trả về câu báo cho người dùng, null = loa đã có key tốt hơn. */
        String key(String text);
    }

    private final File file;
    private final Env env;
    private JSONArray list = new JSONArray();                          // {i, l, tu, den, x}
    private JSONObject names = new JSONObject();
    private String token = "";
    private long last = -1, seen = 0, since = 0;                       // số tin cuối đã tải, số tin cuối đã xem, mốc tìm loa mới (giờ máy chủ)
    private long next = Net.up() + 90000, hot = 0, asked = 0;
    private final List<String> say = new ArrayList<>();
    volatile String problem = "";

    Inbox(File file, Env env) { this.file = file; this.env = env; load(); }

    /** Mã hộp thư của loa này (chỉ đưa cho nơi nhận thư, và bảng của chủ app để đăng ký). */
    synchronized String token() {
        if (token.isEmpty()) {
            byte[] b = new byte[20];
            new java.security.SecureRandom().nextBytes(b);
            StringBuilder s = new StringBuilder();
            for (byte x : b) s.append(String.format("%02x", x & 255));
            token = s.toString();
            save();
        }
        return token;
    }

    private void load() {
        if (!file.exists()) return;
        try (FileInputStream i = new FileInputStream(file)) {
            JSONObject o = new JSONObject(new String(Net.readAll(i), "UTF-8"));
            token = o.optString("t"); last = o.optLong("last", -1); seen = o.optLong("seen"); since = o.optLong("since"); boss = o.optBoolean("boss");
            if (o.optJSONArray("list") != null) list = o.getJSONArray("list");
            if (o.optJSONObject("names") != null) names = o.getJSONObject("names");
        } catch (Exception e) { L.e("Không đọc được hộp thư", e); }
    }
    private void save() {
        try {
            File t = new File(file.getPath() + ".tmp");
            try (FileOutputStream o = new FileOutputStream(t)) {
                o.write(new JSONObject().put("t", token).put("last", last).put("seen", seen).put("since", since).put("boss", boss).put("list", list).put("names", names).toString().getBytes("UTF-8"));
            }
            if (!t.renameTo(file)) { file.delete(); t.renameTo(file); }
        } catch (Exception e) { L.e("Không lưu được hộp thư", e); }
    }

    /** Loa này đang nhận thư của mọi loa: là loa chủ app và đã được đăng ký (bảng /chu, có mật khẩu). Chưa đăng ký thì nhắn như loa thường. */
    private volatile boolean boss = false;
    private boolean boss() { return boss && env.owner(); }
    private boolean mine(JSONObject m) { return m.optString("tu").equals(env.code()) || boss() && m.optString("tu").equals("chu") && !m.optString("den").equals(env.code()); }
    synchronized int unread() { int n = 0; for (int k = 0; k < list.length(); k++) { JSONObject m = list.optJSONObject(k); if (m.optLong("i") > seen && !mine(m)) n++; } return n; }
    synchronized void read() { if (last > seen) { seen = last; save(); } }

    synchronized JSONObject json() throws Exception {
        return new JSONObject().put("ok", true).put("owner", boss()).put("me", env.code()).put("list", new JSONArray(list.toString())).put("names", new JSONObject(names.toString()))
                .put("problem", !problem.isEmpty() ? problem : Report.ban >= 0 && Report.ban < 3 ? env.owner() ? "gs" : "Người phát hành chưa bật tin nhắn, bạn thử lại sau" : "").put("on", env.allowed());
    }

    static JSONObject body(String code, String token, long after, long since, String text, String to) throws Exception {
        JSONObject o = new JSONObject().put("m", 1).put("c", code).put("t", token).put("a", after);
        if (since > 0) o.put("s", since);
        if (text != null) o.put("x", text);
        if (to != null) o.put("to", to);
        return o;
    }

    /** Gọi mỗi phút từ luồng hẹn giờ. */
    void tick() {
        flush();
        if (Report.url().isEmpty() || !env.allowed() || Report.ban < 3 || Net.up() < next || !Net.online()) return;
        poll();
    }

    /** Người dùng đang mở trang tin nhắn: hỏi ngay, cách lần trước ít nhất 15 giây. */
    void look() {
        if (Report.url().isEmpty() || !Net.online() || Net.up() - asked < 15000) return;
        asked = Net.up();
        if (Report.ban >= 3) { poll(); return; }
        new Thread(new Runnable() { @Override public void run() { try { Report.locks(env.code()); if (Report.ban >= 3) exchange(null, null); } catch (Exception e) { L.i("Hộp thư: " + e.getMessage()); } } }, "hop-thu").start();
    }

    private void poll() {
        next = Net.up() + SLOW;
        new Thread(new Runnable() { @Override public void run() {
            try { exchange(null, null); } catch (Exception e) { L.i("Hộp thư: " + e.getMessage()); }
        } }, "hop-thu").start();
    }

    /** Gửi một tin (chờ tới khi xong). to = mã loa hoặc "*", chỉ loa chủ app dùng. */
    void send(String text, String to) throws Exception {
        text = text == null ? "" : text.replaceAll("\\s+", " ").trim();
        if (text.isEmpty()) throw new Exception("Chưa có nội dung");
        if (text.length() > MAX) throw new Exception("Tin dài quá " + MAX + " chữ");
        if (Report.url().isEmpty()) throw new Exception("App này chưa có nơi nhận tin");
        if (!Net.online()) throw new Exception("Loa chưa có mạng");
        if (Report.ban < 3) Report.locks(env.code());                     // vừa bật loa, hoặc chủ app vừa dán mã mới: hỏi lại nơi nhận
        if (Report.ban < 3) throw new Exception(env.owner() ? "Cần dán lại mã trong Google Sheet, xem ở Bảng của chủ app" : "Người phát hành chưa bật tin nhắn, bạn thử lại sau");
        exchange(text, boss() ? to : null);
        hot = Net.up() + HOT; next = Net.up() + FAST;
    }

    private final Object net = new Object();
    private void exchange(String text, String to) throws Exception {
        synchronized (net) {
            asked = Net.up();
            long after, s; boolean first;
            synchronized (this) { after = last; s = since; first = last < 0; }
            JSONObject r = post(body(env.code(), token(), after, s, text, to));
            if (!r.optBoolean("ok")) {
                String l = r.optString("loi");
                String m = l.equals("chu") ? "chu" : l.equals("hop") ? "Mã hộp thư không khớp. Nhờ người phát hành xóa loa này khỏi danh sách một lần" : l.equals("nhieu") ? "Hôm nay bạn nhắn nhiều rồi, mai nhắn tiếp nhé" : l.equals("ban") ? "Nơi nhận đang bận, thử lại sau ít phút" : "Nơi nhận từ chối tin này";
                if (!l.equals("nhieu") && !l.equals("ban")) problem = m;
                throw new Exception(l.equals("chu") ? "Mở Bảng của chủ app một lần để bật tin nhắn" : m);
            }
            problem = "";
            take(r, first);
            next = Net.up() + (Net.up() < hot ? FAST : boss() ? OWNER : SLOW);
        }
    }

    private static JSONObject post(JSONObject b) throws Exception {
        HttpURLConnection c = Net.open(Report.url(), "POST");
        c.setInstanceFollowRedirects(false);
        c.setRequestProperty("Content-Type", "text/plain");
        Net.Resp r = Net.send(c, b.toString().getBytes("UTF-8"), 15000, 30000);
        String to = c.getHeaderField("Location");
        for (int k = 0; k < 3 && r.code / 100 == 3 && to != null; k++) {     // Google trả kết quả ở một địa chỉ khác
            if (!to.startsWith("https://") && System.getProperty("r1.report") == null || to.startsWith("https://accounts.google.com/")) throw new Exception("nơi nhận tin chưa mở cho mọi người");
            c = Net.open(to, "GET"); c.setInstanceFollowRedirects(false);
            r = Net.send(c, null, 15000, 30000); to = c.getHeaderField("Location");
        }
        String t = r.text().trim();
        if (r.code != 200 || !t.startsWith("{")) throw new Exception("nơi nhận tin trả về " + r.code);
        return new JSONObject(t);
    }

    /** Nhập thư mới vào hộp; first = lần đầu mở hộp (không đọc to thư cũ). */
    synchronized void take(JSONObject r, boolean first) throws Exception {
        JSONArray a = r.optJSONArray("tin");
        JSONObject ten = r.optJSONObject("ten");
        boss = ten != null;
        if (ten != null) names = ten;
        List<JSONObject> fresh = new ArrayList<>();
        for (int k = 0; a != null && k < a.length(); k++) {
            JSONObject m = a.getJSONObject(k);
            if (m.optLong("i") <= last) continue;
            String x = m.optString("x");
            m.put("x", x.length() > MAX ? x.substring(0, MAX) : x);
            list.put(m); last = m.optLong("i");
            if (mine(m)) continue;
            if (m.optString("tu").equals("chu") && m.optString("den").equals(env.code()) && m.optString("x").startsWith("KEY:")) {
                String t = env.key(m.optString("x"));                  // đừng đọc cả dãy key lên
                m.put("x", t == null ? "Key của loa (loa đang có key dài hơn)" : t);
                if (t != null) synchronized (say) { say.add(t); }
                hot = Net.up() + HOT;
            } else fresh.add(m);
        }
        last = Math.max(last, Math.max(0, r.optLong("cuoi")));
        if (list.length() > KEEP) { JSONArray n = new JSONArray(); for (int k = list.length() - KEEP; k < list.length(); k++) n.put(list.get(k)); list = n; }
        if (!fresh.isEmpty()) { hot = Net.up() + HOT; L.i("Hộp thư: " + fresh.size() + " tin mới"); }
        if (!fresh.isEmpty() && !(first && boss())) synchronized (say) { say.add(speak(fresh)); }
        JSONArray moi = r.optJSONArray("moi");
        if (boss() && since > 0 && moi != null && moi.length() > 0) synchronized (say) { say.add(speakNew(moi)); }
        if (r.optLong("gio") > 0) since = r.optLong("gio");
        save();
        flush();
    }

    private String who(String code) { if (code.equals("chu")) return "người phát hành"; String n = names.optString(code); return n.isEmpty() ? "loa " + spell(code) : n; }
    /** Đọc 4 chữ cuối của mã máy, từng chữ. */
    static String spell(String code) { return code.substring(Math.max(0, code.length() - 4)).replaceAll("(.)", "$1 ").trim(); }
    private static String cut(String s) { return s.length() > 240 ? s.substring(0, 240) + ". Phần còn lại bạn xem trên trang của loa" : s; }

    private String speak(List<JSONObject> l) {
        StringBuilder b = new StringBuilder();
        if (boss()) for (JSONObject m : l.subList(Math.max(0, l.size() - 3), l.size())) b.append(Control.cap(who(m.optString("tu")))).append(" nhắn: ").append(cut(m.optString("x"))).append(". ");
        else { b.append("Bạn có tin nhắn từ người phát hành: "); for (JSONObject m : l.subList(Math.max(0, l.size() - 3), l.size())) b.append(cut(m.optString("x"))).append(". "); }
        return b.toString().replace("..", ".").trim();
    }
    static String speakNew(JSONArray moi) {
        if (moi.length() == 1) return "Có loa mới dùng app, mã đuôi " + spell(moi.optJSONObject(0).optString("c")) + (moi.optJSONObject(0).optString("v").isEmpty() ? "" : ", bản " + moi.optJSONObject(0).optString("v").replace(".", " chấm ")) + ".";
        return "Có " + moi.length() + " loa mới dùng app.";
    }

    /** Đọc những câu còn đợi, khi loa tiện nói. */
    private void flush() {
        String t;
        synchronized (say) { if (say.isEmpty()) return; StringBuilder b = new StringBuilder(); for (String s : say) b.append(s).append(' '); t = b.toString().trim(); }
        if (env.tell(t)) synchronized (say) { say.clear(); }
    }

    // ------------------------------------------------------------------ bằng giọng nói

    static final class Say { final String op, to, text; Say(String o, String t, String x) { op = o; to = t; text = x; } @Override public String toString() { return op + (to.isEmpty() ? "" : " " + to) + (text.isEmpty() ? "" : ": " + text); } }
    private static final int FL = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;
    private static final String CHU = "(?:người phát hành|nhà phát hành|chủ app|chủ ứng dụng|chủ áp|người làm app|admin|ad|ét min|át min|ad min|át|quản trị viên|quản trị)";
    private static final Pattern SEND = Pattern.compile("^(?:(?:loa ơi|hãy|làm ơn|bạn|giúp tôi|giúp mình|cho tôi|cho mình) )*(?:nhắn|gửi)(?: tin| tin nhắn| lời nhắn| lời)?(?: nhắn)?(?: cho| tới| đến) " + CHU + "(?: (?:là|rằng|nói|biết))*[ ,:]+(.+)$", FL);
    private static final Pattern REPLY = Pattern.compile("^(?:trả lời|nhắn lại|phản hồi)(?: tin nhắn| tin)?(?: (?:là|rằng))?[ ,:]+(.+)$", FL);
    private static final Pattern ALL = Pattern.compile("^(?:nhắn|gửi)(?: tin| tin nhắn)?(?: cho| tới| đến) (?:tất cả|mọi người|tất cả mọi người|các loa|tất cả các loa)(?: (?:là|rằng))*[ ,:]+(.+)$", FL);
    private static final Pattern TO = Pattern.compile("^(?:nhắn|gửi)(?: tin| tin nhắn)?(?: cho| tới| đến) (.+?) (?:là|rằng|nói)[ ,:]+(.+)$", FL);
    private static final Pattern READ = Pattern.compile("^(?:(?:loa ơi|hãy|đọc|xem|kiểm tra|cho tôi nghe|mở|nghe) )*(?:lại )?(?:(?:có|các|những) )?(?:tin nhắn|hộp thư)(?: (?:mới|gì|nào|không|chưa|đi|nhé|của tôi|từ chủ app|từ người phát hành))*$", FL);

    /** null = không phải lệnh tin nhắn. op: read | send | reply | all | to. */
    static Say parse(String text) {
        String n = java.text.Normalizer.normalize(text == null ? "" : text, java.text.Normalizer.Form.NFC).replaceAll("[.!?…]+$", "").replaceAll("\\s+", " ").trim();
        if (READ.matcher(n).matches()) return new Say("read", "", "");
        Matcher m;
        if ((m = SEND.matcher(n)).matches()) return new Say("send", "", m.group(1).trim());
        if ((m = ALL.matcher(n)).matches()) return new Say("all", "", m.group(1).trim());
        if ((m = REPLY.matcher(n)).matches()) return new Say("reply", "", m.group(1).trim());
        if ((m = TO.matcher(n)).matches()) return new Say("to", m.group(1).trim(), m.group(2).trim());
        return null;
    }

    /** Lệnh này có dành cho loa đang nghe không: "trả lời…", "nhắn cho X là…" chỉ có nghĩa ở loa đang có thư / loa chủ app. */
    synchronized boolean fits(Say s) {
        if (s.op.equals("read") || s.op.equals("send")) return true;
        if (s.op.equals("reply")) return lastFrom() != null;
        return boss() && (s.op.equals("all") || find(s.to) != null);
    }
    private synchronized String lastFrom() { for (int k = list.length() - 1; k >= 0; k--) { JSONObject m = list.optJSONObject(k); if (!mine(m)) return m.optString("tu"); } return null; }
    private synchronized String find(String name) {
        String p = Commands.plain(name), hit = null;
        for (java.util.Iterator<String> i = names.keys(); i.hasNext(); ) { String c = i.next(), n = Commands.plain(names.optString(c)); if (n.isEmpty()) continue; if (n.equals(p)) return c; if ((" " + n + " ").contains(" " + p + " ")) hit = hit == null ? c : ""; }
        return hit == null || hit.isEmpty() ? null : hit;
    }

    /** Làm lệnh nói (có thể phải chờ mạng), trả về câu trả lời. */
    String voice(Say s) {
        try {
            if (s.op.equals("read")) {
                if (Report.ban >= 3 && Net.online()) try { exchange(null, null); } catch (Exception e) { L.i("Hộp thư: " + e.getMessage()); }
                synchronized (say) { say.clear(); }
                List<JSONObject> l = new ArrayList<>(); boolean fresh;
                synchronized (this) {
                    for (int k = 0; k < list.length(); k++) { JSONObject m = list.getJSONObject(k); if (!mine(m) && m.optLong("i") > seen) l.add(m); }
                    fresh = !l.isEmpty();
                    if (!fresh) for (int k = list.length() - 1; k >= 0 && l.isEmpty(); k--) if (!mine(list.getJSONObject(k))) l.add(list.getJSONObject(k));
                }
                read();
                return l.isEmpty() ? "Bạn chưa có tin nhắn nào." : (fresh ? "" : "Không có tin mới. Tin gần nhất: ") + speak(l);
            }
            if (!boss()) { send(s.text, null); return "Mình đã gửi tin cho người phát hành rồi nhé. Có trả lời mình sẽ báo bạn."; }
            if (s.op.equals("send")) return "Đây là loa của người phát hành rồi. Bạn nói: nhắn cho tên người dùng, là, rồi nội dung.";
            String to = s.op.equals("all") ? "*" : s.op.equals("reply") ? lastFrom() : find(s.to);
            if (to == null) return "Mình không thấy loa nào tên " + s.to + ".";
            send(s.text, to);
            return "Mình đã gửi cho " + (to.equals("*") ? "tất cả các loa" : who(to)) + " rồi nhé.";
        } catch (Exception e) { return "Chưa gửi được tin. " + e.getMessage() + "."; }
    }
}
