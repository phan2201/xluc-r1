package vn.r1.troly;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import okhttp3.Request;
import okhttp3.Response;

/**
 * Bản thu thiên nhiên thật cho Ambient (mưa, sấm, sóng, suối, lửa…). File nằm trên nhánh "nhac" (tn1/<mã>.xad, nguồn và giấy phép ở tn1/README.md),
 * loa tải khi cần rồi giữ lại. Chưa có file (mất mạng, đang tải) thì Ambient dùng tiếng tự tổng hợp, tải xong thì chuyển êm sang bản thu.
 *
 * .xad = "XAD1", số mẫu (int), rồi IMA ADPCM 4 bit mono 32 kHz, bắt đầu từ trạng thái 0. Đầu và cuối đã trộn chồng khi xuất nên nối vòng
 * chỉ việc giải mã lại từ đầu. Tạo bằng tools/nhac/thu.py.
 */
final class Tapes {
    private Tapes() { }
    static final String BASE = "https://raw.githubusercontent.com/phan2201/xluc-r1/nhac/tn1/";
    static final int MAX = 4 << 20;
    /** mã tiếng → SHA-256 của file. */
    static final Map<String, String> SHA = new HashMap<>();
    static {
        // TAPES-BEGIN (tools/nhac/thu.py ghi)
        SHA.put("birds", "a790c4a1491b450fef06a70338328132242d9032be6f206cae48f3cb78397b3b");
        SHA.put("clock", "677053d0ff0a8247d810757077f654487f124339dcbcf07ec54ea1aa571dfffa");
        SHA.put("cricket", "33685772df426a4f85b0b96221d43215c1b510a0a1d3707dae6bc64155773108");
        SHA.put("drip", "a9af0493159d7aae700491c06123c1ab207a1fc6282b35c62d77820e9c60fad7");
        SHA.put("fire", "07e0b20e6cbd27c3c918a939265995e07ef439c89c80f6bbd0be382f54390d2e");
        SHA.put("rain", "7f562b23ee8f7ba2d5a27b9329734a50dba94b5a600a4223333dfacc412a8729");
        SHA.put("roof", "8df3069bac02907653305af9b454ead8caf1679f5497a05692cb8ee5425543dc");
        SHA.put("storm", "7dee9bb489e07b7ae481ab59728f3693b16bb1c213339c83059ee307b820f868");
        SHA.put("stream", "f81ab0922174d7ff1b7760b71a71ea936d721b8579cedfdc16bc7d3aec6914be");
        SHA.put("thunder", "2e8ac47464e88af26bbf32dec5c59dc6092065fe7dc83c519fa5bb598e93e87c");
        SHA.put("train", "5b130a0736fcd1db746bff118d4c8d2fbcdca495b30a7e8f6d397d39809b1ac3");
        SHA.put("waves", "13df20307bd80958bf840a48b8ab67804207bc9c7b3c805fafb5511e0abd9681");
        SHA.put("wind", "114e8024c031229e6bf050c9664417e6980e85cdedd18d33e1e4a5052ef4acf7");
        // TAPES-END
    }

    interface Env { okhttp3.OkHttpClient http(); }
    interface Ready { void run(String id); }
    private static volatile File dir;
    private static volatile Env env;
    private static final Map<String, byte[]> CACHE = new HashMap<>();
    private static final Set<String> BUSY = new HashSet<>();
    private static final Map<String, Long> FAILED = new HashMap<>();

    static void init(File d, Env e) { dir = d; env = e; }
    static boolean has(String id) { return SHA.containsKey(id); }

    /** Dữ liệu bản thu nếu đã có trên loa; null = chưa có. */
    static synchronized byte[] get(String id) {
        byte[] b = CACHE.get(id);
        if (b != null || dir == null || !has(id)) return b;
        File f = new File(dir, id + ".xad");
        if (!f.exists()) return null;
        try (InputStream i = new FileInputStream(f)) { b = Net.readAll(i); } catch (Exception e) { return null; }
        if (!valid(b)) { f.delete(); return null; }
        CACHE.put(id, b);
        return b;
    }
    static boolean valid(byte[] b) { return b.length > 1000 && b[0] == 'X' && b[1] == 'A' && b[2] == 'D' && b[3] == '1' && samples(b) > 0 && samples(b) <= (b.length - 8) * 2L; }
    static int samples(byte[] b) { return (b[4] & 255) << 24 | (b[5] & 255) << 16 | (b[6] & 255) << 8 | b[7] & 255; }
    /** Thôi giữ trong bộ nhớ (hết chế độ ngủ). */
    static synchronized void drop() { CACHE.clear(); }

    /** Tải nếu chưa có, xong thì gọi done. Hỏng thì 5 phút sau mới thử lại. */
    static void fetch(final String id, final Ready done) {
        synchronized (Tapes.class) {
            if (!has(id) || dir == null || env == null || get(id) != null || BUSY.contains(id)) return;
            Long f = FAILED.get(id);
            if (f != null && Net.up() - f < 5 * 60000L) return;
            BUSY.add(id);
        }
        Thread t = new Thread(new Runnable() { @Override public void run() {
            boolean ok = false;
            File tmp = new File(dir, id + ".tmp");
            try {
                dir.mkdirs();
                try (Response r = env.http().newCall(new Request.Builder().url(System.getProperty("r1.thu", BASE) + id + ".xad").header("User-Agent", "XLUC-R1").build()).execute()) {
                    if (!r.isSuccessful() || r.body() == null) throw new Exception("máy chủ báo lỗi " + r.code());
                    InputStream in = r.body().byteStream();
                    try (FileOutputStream o = new FileOutputStream(tmp)) {
                        byte[] b = new byte[32768];
                        int got = 0;
                        for (int n; (n = in.read(b)) > 0; ) { got += n; if (got > MAX) throw new Exception("file quá lớn"); o.write(b, 0, n); }
                    }
                }
                if (!Updater.sha256(tmp).equals(SHA.get(id))) throw new Exception("file tải về bị hỏng");
                if (!tmp.renameTo(new File(dir, id + ".xad"))) throw new Exception("không lưu được file");
                ok = true;
                L.i("Đã tải bản thu thật: " + Ambient.name(id));
            } catch (Throwable e) { L.i("Chưa tải được bản thu " + Ambient.name(id) + " (" + e.getMessage() + "), tạm dùng tiếng tự tạo"); tmp.delete(); }
            synchronized (Tapes.class) { BUSY.remove(id); if (!ok) FAILED.put(id, Net.up()); }
            if (ok) done.run(id);
        } }, "ban-thu");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        t.start();
    }

    // ------------------------------------------------------------------ IMA ADPCM
    static final int[] STEP = {7, 8, 9, 10, 11, 12, 13, 14, 16, 17, 19, 21, 23, 25, 28, 31, 34, 37, 41, 45, 50, 55, 60, 66, 73, 80, 88, 97, 107, 118, 130, 143, 157, 173, 190, 209, 230, 253, 279, 307, 337, 371, 408, 449, 494, 544, 598, 658, 724, 796, 876, 963, 1060, 1166, 1282, 1411, 1552, 1707, 1878, 2066, 2272, 2499, 2749, 3024, 3327, 3660, 4026, 4428, 4871, 5358, 5894, 6484, 7132, 7845, 8630, 9493, 10442, 11487, 12635, 13899, 15289, 16818, 18500, 20350, 22385, 24623, 27086, 29794, 32767};
    static final int[] MOVE = {-1, -1, -1, -1, 2, 4, 6, 8};

    /** Phát một bản thu lặp vòng, vào từ một chỗ bất kỳ cho mỗi đêm một khác. */
    static final class Tape extends Ambient.Src {
        private final byte[] b; private final int n; private int i, pred, idx, skip;
        Tape(byte[] b, boolean anywhere) { this.b = b; n = samples(b); skip = anywhere ? (int) (uni() * Math.min(n - 1, 8 * Ambient.RATE)) : 0; }
        private int step() {
            if (i >= n) { i = 0; pred = 0; idx = 0; }
            int c = b[8 + (i >> 1)] >> ((i & 1) << 2) & 15; i++;
            int s = STEP[idx], d = s >> 3;
            if ((c & 4) != 0) d += s;
            if ((c & 2) != 0) d += s >> 1;
            if ((c & 1) != 0) d += s >> 2;
            pred = Math.max(-32768, Math.min(32767, (c & 8) != 0 ? pred - d : pred + d));
            idx = Math.max(0, Math.min(88, idx + MOVE[c & 7]));
            return pred;
        }
        @Override float next() { while (skip > 0) { skip--; step(); } return step() * 3.0517578e-5f; }
    }

    /** Chuyển êm từ tiếng tự tạo sang bản thu trong 2 giây. */
    static final class Swap extends Ambient.Src {
        private final Ambient.Src from, to; private float g;
        Swap(Ambient.Src from, Ambient.Src to) { this.from = from; this.to = to; }
        @Override float next() { if (g >= 1) return to.next(); g += 1f / (2 * Ambient.RATE); return from.next() * (1 - g) + to.next() * Math.min(1, g); }
    }
}
