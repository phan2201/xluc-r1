package vn.r1.troly;

import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Đọc nút trên đầu loa thẳng từ nhân Linux: không phụ thuộc app nào đang ở trên cùng, màn hình có "ngủ" hay dịch vụ trợ năng có bị tắt.
 * Việc đọc do KeyHelper làm (tiến trình quyền shell, bật qua ADB rồi trả ADB ngay), báo về app qua cổng nội bộ kèm mã bí mật.
 * Mã quét của nút lấy từ bảng phím của loa (*.kl) hoặc do người dùng dạy (btnScan).
 */
final class ButtonReader {
    private final TroLyService svc;
    private final Set<Integer> known = new TreeSet<>(), strange = new TreeSet<>();
    private volatile int learned = -1;
    private volatile CountDownLatch learning;
    volatile boolean running = false;

    ButtonReader(TroLyService svc) { this.svc = svc; }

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

    // ------------------------------------------------------------------ giữ độc quyền nút

    volatile String grabbed = "";                         // tên thiết bị đang giữ; rỗng = không giữ
    private volatile boolean asked = false;
    private String askedKey = "";
    private long offline = 0;

    /** Bật / nhả độc quyền theo cài đặt. Mất mạng hơn 1 phút thì nhả, để còn nhấn giữ nút cài WiFi như cũ. Gọi lại nhiều lần không sao. */
    synchronized void applyGrab() {
        long now = System.currentTimeMillis();
        offline = Net.online() ? 0 : offline == 0 ? now : offline;
        Set<Integer> codes = new TreeSet<>();
        String c = svc.cfg.s("btnScan").trim();
        if (c.matches("\\d+")) codes.add(Integer.parseInt(c)); else codes.addAll(known);
        boolean want = svc.cfg.b("btnGrab") && !codes.isEmpty() && (offline == 0 || now - offline < 60000);
        String key = want + "" + codes;
        if (link == null || (want ? key.equals(askedKey) : !asked)) return;
        java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
        if (want) { b.write(4); b.write(codes.size()); for (int x : codes) { b.write(x >> 8); b.write(x); } } else b.write(5);
        if (!send(b.toByteArray())) return;
        asked = want;
        askedKey = want ? key : "";
        if (!want && svc.cfg.b("btnGrab")) L.i("Nút trên loa: mất mạng, tạm nhả cho trợ lý gốc để cài WiFi được");
    }

    private void onGrab(String s) {
        if (s.startsWith("lỗi")) { L.i("Không giữ riêng được nút: " + s.substring(3).trim()); return; }
        int sp = s.indexOf(' ');
        String now = sp < 0 ? "" : s.substring(sp + 1);
        if (!now.equals(grabbed)) L.i(now.isEmpty() ? "Nút trên loa: đã nhả, app khác cũng nhận được" : "Nút trên loa: giữ riêng cho XLUC R1 (" + now + ")");
        else if (asked && now.isEmpty()) L.i("Nút trên loa: chưa giữ riêng được (không thấy thiết bị có phím này)");
        grabbed = now;
    }

    // ------------------------------------------------------------------ chạy lệnh quyền shell không cần ADB

    private final java.util.Map<Integer, Object[]> jobs = new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.concurrent.atomic.AtomicInteger jobId = new java.util.concurrent.atomic.AtomicInteger();
    boolean canExec() { return link != null; }

    /** Nhờ tiến trình phụ (tài khoản shell) chạy lệnh. Ném lỗi nếu mất kết nối hoặc quá giờ. */
    String exec(String cmd, int ms) throws Exception {
        byte[] c = cmd.getBytes("UTF-8");
        int id = jobId.incrementAndGet();
        Object[] job = {new CountDownLatch(1), null, 0};
        jobs.put(id, job);
        try {
            if (!send(java.nio.ByteBuffer.allocate(13 + c.length).put((byte) 6).putInt(id).putInt(ms).putInt(c.length).put(c).array())) throw new java.io.IOException("tiến trình phụ chưa chạy");
            if (!((CountDownLatch) job[0]).await(ms + 5000, TimeUnit.MILLISECONDS) || job[1] == null) throw new java.io.IOException("tiến trình phụ không trả lời");
            if ((Integer) job[2] == -1) throw new java.io.IOException("lệnh chạy quá " + ms / 1000 + " giây");
            return (String) job[1];
        } finally { jobs.remove(id); }
    }

    private void onShell(String s) throws Exception {
        String[] f = s.split(" ", 3);
        Object[] job = jobs.get(Integer.parseInt(f[0]));
        if (job == null) return;
        job[2] = Integer.parseInt(f[1]);
        job[1] = f.length < 3 ? "" : new String(KeyHelper.unhex(f[2]), "UTF-8");
        ((CountDownLatch) job[0]).countDown();
    }

    void onKey(int code) {
        CountDownLatch l = learning;
        if (l != null) { learned = code; learning = null; l.countDown(); return; }
        if (isButton(code)) svc.buttonDown("nhân");
        else if (!grabbed.isEmpty() && (code == 114 || code == 115)) svc.stepVolume(code == 115 ? 7 : -7);      // phím âm lượng cùng thiết bị: Android không còn nhận được, làm thay
        else if (strange.size() < 12 && strange.add(code)) L.i("Phím khác trên loa: mã quét " + code + " (nếu đây là nút trên đầu loa: Cài đặt → Mic & nút trên loa → Dạy loa nhận nút)");
    }

    /** Lệnh bật KeyHelper tách khỏi phiên ADB (bỏ qua HUP như lúc cài bản mới). */
    static String helperCmd(String apk, int port, String token) {
        return "trap '' HUP; " + Root.javaCmd(apk, KeyHelper.class.getName(), String.valueOf(port), token) + " > /dev/null 2>&1 < /dev/null &";
    }

    /** Vòng đọc: bật tiến trình đọc phím, nghe tới khi nó mất thì bật lại (thưa dần nếu không được). */
    void loop() {
        int fails = 0;
        while (svc.isRunning()) {
            long t0 = System.currentTimeMillis();
            try (java.net.ServerSocket ss = new java.net.ServerSocket(0, 2, java.net.InetAddress.getByName("127.0.0.1"))) {
                String token = Long.toHexString(new java.security.SecureRandom().nextLong());
                try (AdbLocal a = AdbLocal.connect("127.0.0.1", 5555, 3000)) {
                    if (known.isEmpty()) known.addAll(fromKeyLayout(a.shell("cat /system/usr/keylayout/*.kl", 8000)));
                    a.shell(helperCmd(svc.getApplicationInfo().sourceDir, ss.getLocalPort(), token), 5000);
                }                                                       // ADB trả lại ngay tại đây
                ss.setSoTimeout(40000);
                read(ss.accept(), token, fails == 0);
                fails = System.currentTimeMillis() - t0 > 60000 ? 0 : fails + 1;
            } catch (Throwable e) {
                if (fails++ == 0) L.i("Chưa đọc được nút thẳng từ phần cứng: " + (e instanceof java.net.SocketTimeoutException ? "tiến trình đọc phím không chạy" : e.getMessage()));
            }
            running = false;
            try { Thread.sleep(fails < 3 ? 20000 : 900000); } catch (InterruptedException e) { return; }
        }
    }

    /** Đọc các dòng KeyHelper gửi về: mã bí mật, "opened N", "key MÃ". */
    private volatile java.io.OutputStream link;

    /** Gửi lệnh đèn xuống tiến trình phụ; false nếu chưa có / vừa mất kết nối. */
    boolean send(byte[] b) {
        java.io.OutputStream o = link;
        if (o == null) return false;
        try { synchronized (o) { o.write(b); o.flush(); } return true; } catch (Exception e) { link = null; return false; }
    }

    void read(java.net.Socket s, String token, boolean say) throws Exception {
        try {
            s.setTcpNoDelay(true);
            java.io.BufferedReader in = new java.io.BufferedReader(new java.io.InputStreamReader(s.getInputStream(), "UTF-8"));
            s.setSoTimeout(5000);
            if (!token.equals(in.readLine())) throw new Exception("kết nối lạ");
            s.setSoTimeout(0);
            link = s.getOutputStream();
            asked = false;
            askedKey = "";
            svc.lights.linkUp();
            applyGrab();
            String l;
            while ((l = in.readLine()) != null) {
                if (l.startsWith("opened ")) {
                    running = !l.equals("opened 0");
                    if (say) L.i(running ? "Nút trên loa: đọc thẳng từ phần cứng (mã quét " + known + ")" : "Loa không cho đọc nút từ phần cứng");
                } else if (l.startsWith("led ")) svc.lights.reply(l.substring(4));
                else if (l.startsWith("sh ")) onShell(l.substring(3));
                else if (l.startsWith("grab ")) onGrab(l.substring(5));
                else if (l.startsWith("key ")) onKey(Integer.parseInt(l.substring(4)));
            }
        } finally {
            link = null;
            grabbed = "";
            for (Object[] j : jobs.values()) ((CountDownLatch) j[0]).countDown();
            svc.lights.linkDown(); s.close(); }
    }

    /** Chờ người dùng bấm nút trên loa để ghi nhớ mã; -1 nếu hết giờ. */
    synchronized int learn(int ms) throws Exception {
        if (!running) throw new Exception("Loa chưa đọc được nút từ phần cứng, đợi 1 phút rồi thử lại");
        learned = -1;
        CountDownLatch l = new CountDownLatch(1);
        learning = l;
        try { l.await(ms, TimeUnit.MILLISECONDS); } finally { learning = null; }
        return learned;
    }
}
