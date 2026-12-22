package vn.r1.troly;

import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Đọc nút trên đầu loa thẳng từ nhân Linux (lệnh getevent qua ADB nội bộ): không phụ thuộc app nào đang ở trên cùng,
 * màn hình có "ngủ" hay dịch vụ trợ năng có bị tắt. Mã quét của nút lấy từ bảng phím của loa (*.kl) hoặc do người dùng dạy (btnScan).
 */
final class ButtonReader {
    private final TroLyService svc;
    private final Set<Integer> known = new TreeSet<>(), strange = new TreeSet<>();
    private volatile int learned = -1;
    private volatile CountDownLatch learning;
    volatile boolean running = false;

    ButtonReader(TroLyService svc) { this.svc = svc; }

    /** "/dev/input/event1: 0001 0161 00000001" -> 0x161 khi là sự kiện NHẤN phím; -1 nếu không phải. */
    private static final Pattern EV = Pattern.compile("(?:/dev/input/event\\d+:\\s*)?0001\\s+([0-9a-fA-F]{4})\\s+00000001\\s*");
    static int keyDown(String line) {
        Matcher m = EV.matcher(line.trim());
        return m.matches() ? Integer.parseInt(m.group(1), 16) : -1;
    }

    /** Mã quét của nút chính trong bảng phím Android: "key 353   PHICOMM_OK". */
    static Set<Integer> fromKeyLayout(String kl) {
        Set<Integer> s = new TreeSet<>();
        Matcher m = Pattern.compile("(?m)^\\s*key\\s+(\\d+)\\s+(?:\\w*PHICOMM\\w*|HEADSETHOOK|MEDIA_PLAY_PAUSE|275)\\b").matcher(kl);
        while (m.find()) s.add(Integer.parseInt(m.group(1)));
        return s;
    }

    private boolean isButton(int code) {
        String c = svc.cfg.s("btnScan").trim();
        return c.isEmpty() ? known.contains(code) : c.equals(String.valueOf(code));
    }

    private void onLine(String line) {
        int code = keyDown(line);
        if (code < 0) return;
        CountDownLatch l = learning;
        if (l != null) { learned = code; learning = null; l.countDown(); return; }
        if (isButton(code)) svc.buttonDown("nhân");
        else if (strange.size() < 12 && strange.add(code)) L.i("Phím khác trên loa: mã quét " + code + " (nếu đây là nút trên đầu loa: Cài đặt → Nghe & nút bấm → Dạy loa nhận nút)");
    }

    /** Vòng đọc: mất kết nối thì nối lại. */
    void loop() {
        boolean said = false;
        while (svc.isRunning()) {
            try (AdbLocal a = AdbLocal.connect("127.0.0.1", 5555, 3000)) {
                known.addAll(fromKeyLayout(a.shell("cat /system/usr/keylayout/*.kl", 8000)));
                running = true;
                if (!said) L.i("Nút trên loa: đọc thẳng từ phần cứng (mã quét " + known + ")");
                said = true;
                a.stream("getevent", new AdbLocal.Lines() { @Override public void line(String s) { onLine(s); } });
            } catch (Throwable e) {
                if (!said) L.i("Chưa đọc được nút thẳng từ phần cứng: " + e.getMessage());
                said = true;
            }
            running = false;
            try { Thread.sleep(20000); } catch (InterruptedException e) { return; }
        }
    }

    /** Chờ người dùng bấm nút trên loa để ghi nhớ mã; -1 nếu hết giờ. */
    synchronized int learn(int ms) throws Exception {
        if (!running) throw new Exception("Loa chưa mở ADB nội bộ nên không đọc được nút từ phần cứng");
        learned = -1;
        CountDownLatch l = new CountDownLatch(1);
        learning = l;
        try { l.await(ms, TimeUnit.MILLISECONDS); } finally { learning = null; }
        return learned;
    }
}
