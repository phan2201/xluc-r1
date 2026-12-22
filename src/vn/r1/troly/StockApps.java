package vn.r1.troly;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Tắt trợ lý gốc của Phicomm (và app khác người dùng chọn) để không tranh mic / nút / loa phát với XLUC R1.
 * Dùng "pm hide" qua ADB nội bộ: giữ nguyên sau khi khởi động lại, mở lại được bằng "pm unhide", không xóa gì.
 * Chỉ đụng tới các gói trợ lý; KHÔNG tắt com.phicomm.speaker.launcher (màn hình nền) và netctl (mạng).
 * Tên gói tham khảo dự án github.com/sagan/r1-helper.
 */
final class StockApps {
    /** EchoService (phát / trả lời), Unisound (nghe "Tiểu Tấn"), kỹ năng đi kèm. */
    static final List<String> STOCK = Arrays.asList("com.phicomm.speaker.player", "com.phicomm.speaker.device", "com.phicomm.speaker.airskill");
    private static final String SELF = "vn.r1.troly";

    /** Chạy một lệnh shell trên loa (thay được khi kiểm thử). */
    interface Shell { String run(String cmd, int timeoutMs) throws Exception; }

    private final Shell sh;
    volatile String status = "chưa kiểm tra";
    volatile boolean done = false;

    StockApps(Shell sh) { this.sh = sh; }

    static Set<String> parse(String out) {
        Set<String> s = new TreeSet<>();
        Matcher m = Pattern.compile("(?m)^package:([A-Za-z0-9_.]+)\\s*$").matcher(out == null ? "" : out);
        while (m.find()) s.add(m.group(1));
        return s;
    }

    /** Gói đang hiện (pm list không kể gói đã ẩn). Ném lỗi nếu lệnh pm chưa chạy được (lúc mới bật loa). */
    private Set<String> visible(String opt) throws Exception {
        String out = sh.run("pm list packages" + opt, 20000);
        Set<String> s = parse(out);
        if (s.isEmpty() && opt.isEmpty()) throw new Exception("pm chưa sẵn sàng: " + out.trim());
        return s;
    }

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
        sh.run(c.toString(), 40000);
        Set<String> now = visible("");
        Set<String> bad = new TreeSet<>();
        for (String p : want) if (now.contains(p) == hide) bad.add(p);
        if (hide && !bad.isEmpty()) {                        // máy không cho "hide": thử tắt gói
            c.setLength(0);
            for (String p : bad) c.append("pm disable-user --user 0 ").append(p).append("; ");
            sh.run(c.toString(), 40000);
            Set<String> off = visible(" -d");
            for (String p : new TreeSet<>(bad)) if (off.contains(p)) bad.remove(p);
        }
        return bad;
    }

    /** Đưa trợ lý gốc về đúng trạng thái mong muốn. Trả về true nếu vừa phải đổi gì đó. */
    synchronized boolean enforce(boolean hide) throws Exception {
        Set<String> all = parse(sh.run("pm list packages -u", 20000)), now = visible("");
        Set<String> todo = new TreeSet<>();
        boolean any = false;
        Set<String> off = hide ? visible(" -d") : new TreeSet<String>();
        for (String p : STOCK) {
            if (all.contains(p) || now.contains(p)) any = true; else continue;
            if (hide ? now.contains(p) && !off.contains(p) : !now.contains(p)) todo.add(p);
        }
        if (!hide) for (String p : visible(" -d")) if (STOCK.contains(p)) todo.add(p);
        Set<String> bad = apply(todo, hide);
        done = bad.isEmpty();
        status = !any ? "loa này không có trợ lý gốc" : !bad.isEmpty() ? "không " + (hide ? "tắt" : "bật") + " được: " + bad
                : hide ? "đã tắt, chỉ XLUC R1 dùng mic" : "đang bật";
        return !todo.isEmpty() && todo.size() > bad.size();
    }

    /** App cài thêm (không phải hệ thống): [{pkg, off}]. */
    JSONArray others() throws Exception {
        Set<String> all = parse(sh.run("pm list packages -3 -u", 20000)), now = visible(" -3"), off = visible(" -d");
        all.addAll(now);
        JSONArray a = new JSONArray();
        for (String p : all) if (!p.equals(SELF)) a.put(new JSONObject().put("pkg", p).put("off", !now.contains(p) || off.contains(p)));
        return a;
    }

    /** Tắt / bật một app cài thêm. Chỉ nhận app trong danh sách others(), không đụng app hệ thống. */
    void set(String pkg, boolean hide) throws Exception {
        boolean ok = false;
        JSONArray a = others();
        for (int i = 0; i < a.length(); i++) if (a.getJSONObject(i).getString("pkg").equals(pkg)) ok = true;
        if (!ok) throw new Exception("Không tìm thấy app này trong danh sách app cài thêm");
        Set<String> bad = apply(Arrays.asList(pkg), hide);
        if (!bad.isEmpty()) throw new Exception("Loa không cho " + (hide ? "tắt" : "bật") + " app này");
        L.i((hide ? "Đã tắt app " : "Đã bật lại app ") + pkg);
    }
}
