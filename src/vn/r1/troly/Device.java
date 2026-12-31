package vn.r1.troly;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import org.json.JSONObject;

/** Tình trạng phần cứng của loa cho trang điều khiển: RAM, CPU, bộ nhớ trong, nhiệt độ, thời gian đã bật; khởi động lại loa. */
final class Device {
    private long lastTotal, lastIdle, lastAt;
    private int cpu = -1;
    volatile String rebootError = "";

    /** {tổng, rảnh} tính từ dòng "cpu ..." của /proc/stat; null nếu không đọc được. */
    static long[] cpuTimes(String stat) {
        if (stat == null || !stat.startsWith("cpu ")) return null;
        String[] p = stat.trim().split("\\s+");
        long total = 0, idle = 0;
        for (int i = 1; i < p.length && i <= 8; i++) {                 // guest đã nằm trong user: không cộng lần nữa
            long v = Long.parseLong(p[i]);
            total += v;
            if (i == 4 || i == 5) idle += v;
        }
        return new long[]{total, idle};
    }

    static int percent(long[] a, long[] b) {
        long t = b[0] - a[0], i = b[1] - a[1];
        return t <= 0 ? -1 : (int) Math.max(0, Math.min(100, Math.round(100.0 * (t - i) / t)));
    }

    /** {tổng, còn dùng được} theo KB. Nhân 3.10 của loa chưa có MemAvailable: tính tự do + đệm. */
    static long[] mem(String info) {
        long total = kb(info, "MemTotal"), avail = kb(info, "MemAvailable");
        if (avail < 0) avail = Math.max(0, kb(info, "MemFree")) + Math.max(0, kb(info, "Buffers")) + Math.max(0, kb(info, "Cached"));
        return new long[]{total, Math.min(avail, Math.max(0, total))};
    }

    static long kb(String s, String key) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?m)^" + key + ":\\s+(\\d+)").matcher(s);
        return m.find() ? Long.parseLong(m.group(1)) : -1;
    }

    /** Nhiệt độ: có máy ghi 47000, có máy ghi 47. -1 nếu vô lý. */
    static int celsius(String raw) {
        try { long v = Long.parseLong(raw.trim()); if (v > 1000) v /= 1000; return v > 0 && v < 130 ? (int) v : -1; } catch (RuntimeException e) { return -1; }
    }

    private static String read(String path, int lines) {
        try (BufferedReader r = new BufferedReader(new FileReader(path))) {
            StringBuilder b = new StringBuilder();
            String l;
            for (int i = 0; i < lines && (l = r.readLine()) != null; i++) b.append(l).append('\n');
            return b.toString();
        } catch (Exception e) { return ""; }
    }

    /** {tổng, còn trống} KB. */
    static long[] memNow() { return mem(read("/proc/meminfo", 60)); }

    private synchronized int cpuNow() throws InterruptedException {
        long now = System.currentTimeMillis();
        long[] a = {lastTotal, lastIdle};
        if (lastAt == 0 || now - lastAt > 15000) {                     // lần đầu / lâu chưa hỏi: đo ngay trong 0,4 giây
            a = cpuTimes(read("/proc/stat", 1));
            if (a == null) return -1;
            Thread.sleep(400);
        } else if (now - lastAt < 800) return cpu;
        long[] b = cpuTimes(read("/proc/stat", 1));
        if (b == null) return -1;
        cpu = percent(a, b);
        lastTotal = b[0]; lastIdle = b[1]; lastAt = System.currentTimeMillis();
        return cpu;
    }

    JSONObject json(File dir) throws Exception {
        long[] m = mem(read("/proc/meminfo", 60));
        long app = kb(read("/proc/self/status", 60), "VmRSS");
        String up = read("/proc/uptime", 1).trim();
        return new JSONObject().put("cpu", cpuNow()).put("cores", Runtime.getRuntime().availableProcessors())
                .put("ramTotal", m[0] * 1024).put("ramFree", m[1] * 1024).put("ramApp", app < 0 ? 0 : app * 1024)
                .put("diskTotal", dir.getTotalSpace()).put("diskFree", dir.getUsableSpace())
                .put("temp", celsius(read("/sys/class/thermal/thermal_zone0/temp", 1)))
                .put("uptime", up.isEmpty() ? 0 : (long) Double.parseDouble(up.split("\\s+")[0]))
                .put("rebootError", rebootError);
    }

    /** Khởi động lại cả loa (không xóa gì). Lệnh chạy sau khi trang web đã nhận trả lời; 20 giây sau app còn sống là loa từ chối. */
    void reboot(final OtherApps.Shell sh) {
        rebootError = "";
        new Thread(new Runnable() { @Override public void run() {
            String out = "";
            try {
                Thread.sleep(700);
                L.i("Khởi động lại loa theo yêu cầu trên trang điều khiển");
                try { out = sh.run("reboot", 10000); } catch (Exception e) { out = String.valueOf(e.getMessage()); }   // loa tắt giữa chừng cũng báo lỗi
                Thread.sleep(20000);
            } catch (InterruptedException e) { return; }
            rebootError = "Loa không khởi động lại được" + (out == null || out.trim().isEmpty() ? "" : ": " + out.trim()) + ". Rút điện cắm lại giúp mình.";
            L.i(rebootError);
        } }, "reboot").start();
    }
}
