package vn.r1.troly;

import java.util.Arrays;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Xem và tắt / bật app cài thêm trên loa (ví dụ AI BOX) có thể tranh mic, đèn, loa phát với XLUC R1. Chỉ chạy khi người dùng bấm.
 * Dùng "pm hide" qua ADB nội bộ: giữ nguyên sau khi khởi động lại, mở lại được bằng "pm unhide", không xóa gì.
 * Trợ lý gốc của Phicomm: khóa / mở khóa bằng nút trên trang điều khiển (2.16) hoặc tools/windows/tat-tro-ly-goc.bat. Chỉ ba gói trợ lý,
 * KHÔNG đụng com.phicomm.speaker.launcher và netctl. Tên gói theo github.com/sagan/r1-helper.
 */
final class OtherApps {
    static final java.util.List<String> STOCK = Arrays.asList("com.phicomm.speaker.player", "com.phicomm.speaker.device", "com.phicomm.speaker.airskill");
    private static final String SELF = "vn.r1.troly";

    /** Chạy một lệnh shell trên loa (thay được khi kiểm thử). */
    interface Shell { String run(String cmd, int timeoutMs) throws Exception; }

    /** Danh sách gói theo kiểu "pm list packages <opt>" (-u: kể cả gói đã ẩn, -d: đã tắt, -3: cài thêm). App hỏi thẳng Android, không cần ADB. */
    interface Lister { Set<String> list(String opt) throws Exception; }

    private final Shell sh;
    private final Lister lister;
    private String said = "";                             // chữ các lệnh pm vừa in, để báo lỗi

    OtherApps(final Shell sh) { this(sh, new Lister() { @Override public Set<String> list(String opt) throws Exception {
        String out = sh.run("pm list packages" + opt, 20000);
        Set<String> s = parse(out);
        if (s.isEmpty() && opt.isEmpty()) throw new Exception("pm chưa sẵn sàng: " + out.trim());
        return s;
    } }); }
    OtherApps(Shell sh, Lister l) { this.sh = sh; lister = l; }

    static Set<String> parse(String out) {
        Set<String> s = new TreeSet<>();
        Matcher m = Pattern.compile("(?m)^package:([A-Za-z0-9_.]+)\\s*$").matcher(out == null ? "" : out);
        while (m.find()) s.add(m.group(1));
        return s;
    }

    /** Gói đang hiện (không kể gói đã ẩn). */
    private Set<String> visible(String opt) throws Exception { return new TreeSet<>(lister.list(opt)); }

    /** Ẩn / hiện các gói; trả về những gói KHÔNG đổi được. */
    private synchronized Set<String> apply(Iterable<String> pkgs, boolean hide) throws Exception {
        StringBuilder c = new StringBuilder();
        Set<String> want = new TreeSet<>();
        for (String p : pkgs) {
            if (!p.matches("[A-Za-z0-9_.]+")) throw new Exception("Tên gói không hợp lệ");
            want.add(p);
            if (hide) c.append("am force-stop ").append(p).append("; pm hide ").append(p).append("; ");
            else c.append("pm unhide ").append(p).append("; pm enable ").append(p).append("; ");
        }
        if (want.isEmpty()) return want;
        said = sh.run(c.toString(), 60000);
        Set<String> now = visible("");
        Set<String> bad = new TreeSet<>();
        for (String p : want) if (now.contains(p) == hide) bad.add(p);
        if (hide && !bad.isEmpty()) {                        // máy không cho "hide": thử tắt gói
            c.setLength(0);
            for (String p : bad) c.append("pm disable-user --user 0 ").append(p).append("; ");
            said += " " + sh.run(c.toString(), 60000);
            Set<String> off = visible(" -d");
            for (String p : new TreeSet<>(bad)) if (off.contains(p)) bad.remove(p);
        }
        return bad;
    }

    /** Trợ lý gốc: {present: loa có không, locked: đã khóa hết chưa}. */
    JSONObject stock() throws Exception {
        Set<String> all = visible(" -u"), now = visible(""), off = visible(" -d");
        int has = 0, on = 0;
        for (String p : STOCK) {
            if (!all.contains(p) && !now.contains(p)) continue;
            has++;
            if (now.contains(p) && !off.contains(p)) on++;
        }
        return new JSONObject().put("present", has > 0).put("locked", has > 0 && on == 0);
    }

    /** Khóa / mở khóa trợ lý gốc. Khóa dở dang thì mở lại hết để loa không ở trạng thái nửa vời. */
    synchronized void lockStock(boolean lock) throws Exception {
        Set<String> all = visible(" -u"), have = new TreeSet<>();
        all.addAll(visible(""));
        for (String p : STOCK) if (all.contains(p)) have.add(p);
        if (have.isEmpty()) throw new Exception("Loa này không có trợ lý gốc của Phicomm");
        Set<String> bad = apply(have, lock);
        if (bad.isEmpty()) { L.i(lock ? "Đã khóa trợ lý gốc của loa" : "Đã mở khóa trợ lý gốc của loa (chạy sau khi rút điện cắm lại)"); return; }
        String why = said.trim().replaceAll("\\s+", " ");
        if (lock) apply(have, false);
        throw new Exception("Loa không cho " + (lock ? "khóa" : "mở khóa") + " trợ lý gốc: " + (why.isEmpty() ? bad.toString() : why.length() > 200 ? why.substring(0, 200) : why));
    }

    static final long RELEASE_MS = 10 * 60000L;

    /**
     * Đang khóa mà loa mất mạng lâu: tạm mở để còn cài WiFi bằng cách nhấn giữ nút; có mạng lại thì khóa tiếp.
     * @return TRUE = khóa lại, FALSE = tạm mở, null = không làm gì
     */
    static Boolean safety(boolean userLocked, boolean released, boolean online, long offlineMs) {
        if (!userLocked) return null;
        if (online) return released ? Boolean.TRUE : null;
        return !released && offlineMs > RELEASE_MS ? Boolean.FALSE : null;
    }

    /** App cài thêm (không phải hệ thống): [{pkg, off}]. */
    JSONArray list() throws Exception {
        Set<String> all = visible(" -3 -u"), now = visible(" -3"), off = visible(" -d");
        all.addAll(now);
        JSONArray a = new JSONArray();
        for (String p : all) if (!p.equals(SELF)) a.put(new JSONObject().put("pkg", p).put("off", !now.contains(p) || off.contains(p)));
        return a;
    }

    /** Tắt / bật một app cài thêm. Chỉ nhận app trong list(), không đụng app hệ thống. */
    void set(String pkg, boolean hide) throws Exception {
        boolean ok = false;
        JSONArray a = list();
        for (int i = 0; i < a.length(); i++) if (a.getJSONObject(i).getString("pkg").equals(pkg)) ok = true;
        if (!ok) throw new Exception("Không tìm thấy app này trong danh sách app cài thêm");
        Set<String> bad = apply(Arrays.asList(pkg), hide);
        if (!bad.isEmpty()) throw new Exception("Loa không cho " + (hide ? "tắt" : "bật") + " app này");
        L.i((hide ? "Đã tắt app " : "Đã bật lại app ") + pkg);
    }
}
