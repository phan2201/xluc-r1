package vn.r1.troly;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.security.MessageDigest;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;
import org.json.JSONObject;

/**
 * Tự cập nhật (OTA) từ GitHub, như R1BOX:
 *  1. Tải update.json của bản mới nhất (nhánh "ota" của kho): {versionCode, versionName, apk, sha256, size, notes}.
 *  2. Bản mới hơn thì tải APK, kiểm tra SHA-256, tên gói, versionCode và CHỮ KÝ phải trùng bản đang chạy
 *     (chỉ APK ký bằng khóa của chính app mới cài được; Android cũng chặn khóa khác).
 *  3. Cài bằng "pm install -r": qua cầu shell ws://127.0.0.1:8080 (có trên một số loa R1, R1BOX dùng),
 *     hoặc ADB qua mạng của chính loa (127.0.0.1:5555), hoặc su nếu loa đã root.
 *  Cài xong Android tắt app cũ; BootReceiver nhận MY_PACKAGE_REPLACED và mở lại app bản mới.
 */
final class Updater {
    /** Kho GitHub chứa bản phát hành ("chủ/tên"). Để trống thì phải nhập địa chỉ cập nhật trong Cài đặt. */
    static final String REPO = "phan2201/xluc-r1";
    static final String APK_NAME = "xluc-ota.apk";

    /**
     * Kênh cập nhật mặc định, thử lần lượt: nhánh "ota" của kho (tools/release.sh đẩy APK và update.json lên đó),
     * rồi GitHub Releases (bản phát hành mới nhất có tải lên update.json và APK).
     */
    static String[] defaultUrls() {
        if (REPO.isEmpty()) return new String[0];
        return new String[]{"https://raw.githubusercontent.com/" + REPO + "/ota/update.json",
                "https://github.com/" + REPO + "/releases/latest/download/update.json"};
    }

    static String defaultUrl() { String[] u = defaultUrls(); return u.length == 0 ? "" : u[0]; }

    static final String BETA_URL = "https://raw.githubusercontent.com/" + REPO + "/ota/update-beta.json";

    /** Kênh thử nghiệm: nhận cả bản thử (update-beta.json) lẫn bản ổn định, lấy bản mới nhất. */
    static String[] urlsFor(String channel) {
        String[] d = defaultUrls();
        if (!"beta".equals(channel) || REPO.isEmpty()) return d;
        String[] out = new String[d.length + 1];
        out[0] = BETA_URL;
        System.arraycopy(d, 0, out, 1, d.length);
        return out;
    }

    boolean beta() { return "beta".equals(cfg.s("updateChannel")); }

    /** Thông tin bản phát hành trong update.json. */
    static final class Info {
        int versionCode; String versionName = "", apk = "", sha256 = "", notes = ""; long size = -1;
    }

    private final Context ctx;
    private final Cfg cfg;
    private final SharedPreferences sp;
    private OkHttpClient http;
    volatile String status = "chưa kiểm tra";
    volatile Info latest;
    volatile boolean working = false;
    volatile int percent = -1;

    Updater(Context ctx, Cfg cfg) {
        this.ctx = ctx;
        this.cfg = cfg;
        this.sp = ctx.getSharedPreferences("ota", Context.MODE_PRIVATE);
    }

    synchronized OkHttpClient http() {
        if (http == null) {
            Tls.install();
            OkHttpClient.Builder b = new OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS);
            if (Tls.socketFactory != null) b.sslSocketFactory(Tls.socketFactory, Tls.trustManager);
            http = b.build();
        }
        return http;
    }

    String url() { String u = cfg.s("updateUrl").trim(); return u.isEmpty() ? urlsFor(cfg.s("updateChannel"))[0] : u; }

    int currentCode() {
        try { return ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0).versionCode; } catch (Exception e) { return 0; }
    }

    String currentName() {
        try { String v = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0).versionName; return v == null ? "?" : v; }
        catch (Exception e) { return "?"; }
    }

    /** Chỉ nhận https, hoặc http trong mạng nhà / trên loa (để tự phát hành từ máy tính trong nhà). */
    static boolean allowedUrl(String u) {
        try {
            URI x = new URI(u);
            if ("https".equalsIgnoreCase(x.getScheme())) return x.getHost() != null;
            if (!"http".equalsIgnoreCase(x.getScheme()) || x.getHost() == null) return false;
            String h = x.getHost();
            return h.equals("localhost") || h.startsWith("127.") || h.startsWith("10.") || h.startsWith("192.168.")
                    || h.matches("172\\.(1[6-9]|2\\d|3[01])\\..*") || h.endsWith(".local");
        } catch (Exception e) {
            return false;
        }
    }

    /** Đọc update.json. Link APK có thể là tương đối (cùng thư mục với update.json). */
    static Info parse(String json, String base) throws Exception {
        JSONObject o = new JSONObject(json);
        Info i = new Info();
        i.versionCode = o.optInt("versionCode", 0);
        i.versionName = o.optString("versionName", "").trim();
        i.apk = o.optString("apk", o.optString("apkUrl", "")).trim();
        if (!i.apk.isEmpty()) i.apk = new URI(base).resolve(i.apk).toString();
        i.sha256 = o.optString("sha256", "").trim().toLowerCase(java.util.Locale.US);
        i.size = o.optLong("size", -1);
        i.notes = o.optString("notes", "").trim();
        if (i.versionCode <= 0 || i.versionName.isEmpty() || i.apk.isEmpty()) throw new Exception("update.json thiếu versionCode, versionName hoặc apk");
        if (!i.sha256.matches("[0-9a-f]{64}")) throw new Exception("update.json thiếu mã SHA-256 hợp lệ");
        if (!allowedUrl(i.apk)) throw new Exception("Link APK không an toàn: " + i.apk);
        return i;
    }

    /** Các địa chỉ update.json đang dùng. */
    String[] sources() {
        String own = cfg.s("updateUrl").trim();
        return own.isEmpty() ? urlsFor(cfg.s("updateChannel")) : new String[]{own};
    }

    /** Kiểm tra bản mới ở mọi kênh, lấy bản mới nhất. Trả về thông tin bản đó (có thể không mới hơn bản đang chạy). */
    synchronized Info check() throws Exception {
        String[] urls = sources();
        if (urls.length == 0) throw new Exception("Chưa có địa chỉ cập nhật (Cài đặt → Cập nhật phần mềm)");
        Info best = null;
        Exception last = null;
        for (String u : urls) {
            try { Info i = checkOne(u); if (best == null || i.versionCode > best.versionCode) best = i; }
            catch (Exception e) { last = e; }
        }
        if (best == null) {
            status = "lỗi kiểm tra: " + last.getMessage();
            throw last;
        }
        latest = best;
        status = best.versionCode > currentCode() ? "có bản mới " + best.versionName : "đang dùng bản mới nhất (" + currentName() + ")";
        return best;
    }

    private Info checkOne(String u) throws Exception {
        if (!allowedUrl(u)) throw new Exception("Địa chỉ cập nhật phải là https (hoặc http trong mạng nhà)");
        status = "đang kiểm tra…";
        Request rq = new Request.Builder().url(u).header("User-Agent", "XLUC-R1/" + currentName()).header("Cache-Control", "no-cache").build();
        try (Response r = http().newCall(rq).execute()) {
            if (r.code() == 404) throw new Exception("Chưa có bản phát hành nào (" + r.code() + ")");
            if (!r.isSuccessful() || r.body() == null) throw new Exception("Máy chủ cập nhật trả về " + r.code());
            String body = r.body().string();
            if (body.length() > 64 * 1024) throw new Exception("update.json quá lớn");
            return parse(body, r.request().url().toString());
        }
    }

    /** Tên bản mới đang chờ cài ("" = không có), để trang điều khiển báo cho người dùng. */
    String newer() { Info i = latest; return i != null && i.versionCode > currentCode() ? i.versionName : ""; }
    /** Loa vừa lên bản mới: {v, t} = tên bản và có gì mới, tới khi người dùng bấm đã xem; null = không có. */
    JSONObject news() {
        String v = sp.getString("newsV", "");
        if (v.isEmpty() || !v.equals(currentName())) return null;
        String t = sp.getString("newsT", "");
        Info i = latest;
        if (t.isEmpty() && i != null && i.versionCode == currentCode()) t = i.notes;
        try { return new JSONObject().put("v", v).put("t", t); } catch (Exception e) { return null; }
    }
    /** Vừa lên bản mới, chưa nói cho người trong nhà biết. */
    boolean newsUntold() { return !sp.getString("newsV", "").isEmpty() && sp.getString("newsV", "").equals(currentName()) && !currentName().equals(sp.getString("newsSaid", "")); }
    void newsTold() { sp.edit().putString("newsSaid", currentName()).commit(); }
    private volatile long peeked = 0;
    /** Mở trang điều khiển: đã lâu chưa hỏi thì hỏi lại xem có bản mới không (chạy nền, 30 phút một lần). */
    void peek() {
        long now = Net.up();
        if (working || !Net.online() || "off".equals(System.getProperty("r1.peek")) || peeked != 0 && now - peeked < 30 * 60000L) return;
        peeked = now;
        new Thread(new Runnable() { @Override public void run() { try { check(); } catch (Throwable e) { L.i("Xem bản mới: " + e.getMessage()); } } }, "ota-peek").start();
    }
    void newsSeen() { sp.edit().remove("newsV").remove("newsT").apply(); }
    /** Nói về mỗi bản mới đúng một lần. */
    boolean tellOnce(int code) { if (sp.getInt("told", 0) >= code) return false; sp.edit().putInt("told", code).commit(); return true; }

    boolean hasNewer() { Info i = latest; return i != null && i.versionCode > currentCode(); }

    /** Tải, kiểm tra và cài bản mới nhất. Cài thành công thì app bị Android tắt và mở lại ở bản mới. */
    synchronized void installLatest() throws Exception {
        if (working) throw new Exception("Đang cập nhật");
        working = true;
        try {
            Info i = latest != null ? latest : check();
            if (i.versionCode <= currentCode()) throw new Exception("Đang dùng bản mới nhất (" + currentName() + ")");
            File f = download(i);
            verify(f, i);
            sp.edit().putString("expectNotes", i.notes).commit();
            apply(f, i.versionCode, i.versionName);
        } catch (Exception e) {
            status = "lỗi cập nhật: " + e.getMessage();
            sp.edit().remove("expect").apply();
            throw e;
        } finally {
            working = false;
            percent = -1;
        }
    }

    private void apply(File f, int code, String name) throws Exception {
        status = "đang cài bản " + name + "…";
        L.i("Tự cập nhật: cài bản " + name + " (versionCode " + code + ")");
        sp.edit().putInt("expect", code).putString("expectName", name).putLong("at", System.currentTimeMillis()).commit();
        backupCurrent();
        String out = install(f);
        status = "cài xong bản " + name + ", đang khởi động lại";   // thường app đã bị tắt trước khi tới dòng này
        L.i("Kết quả cài: " + out);
    }

    static final int MAX_APK = 64 << 20;

    /**
     * Loa không có Internet: trang điều khiển gửi file APK (điện thoại tải bằng 4G, hoặc chép từ máy khác).
     * Nhận, kiểm tra như bản tự tải (đúng app, đúng khóa ký, mới hơn) rồi trả tên bản; cài ở luồng riêng.
     */
    String receive(InputStream in, int len) throws Exception {
        if (len < 100000) throw new Exception("File này không phải bản cập nhật của XLUC R1");
        if (len > MAX_APK) throw new Exception("File quá lớn, không phải bản cập nhật của XLUC R1");
        synchronized (this) { if (working) throw new Exception("Loa đang cập nhật, đợi xong rồi thử lại"); working = true; }
        boolean going = false;
        final File f = apkFile(), tmp = new File(f.getPath() + ".part");
        try {
            status = "đang nhận file từ điện thoại…";
            byte[] b = new byte[64 * 1024];
            int got = 0;
            try (OutputStream out = new FileOutputStream(tmp)) {
                while (got < len) {
                    int n = in.read(b, 0, Math.min(b.length, len - got));
                    if (n < 0) throw new Exception("Gửi chưa trọn file, thử lại");
                    if (got == 0 && !(n > 1 && b[0] == 'P' && b[1] == 'K')) throw new Exception("File này không phải bản cập nhật của XLUC R1");
                    out.write(b, 0, n);
                    got += n;
                    percent = (int) (got * 100L / len);
                }
            }
            f.delete();
            if (!tmp.renameTo(f)) throw new Exception("Không lưu được file trên loa");
            f.setReadable(true, false);
            status = "đang kiểm tra file…";
            final PackageInfo a = genuine(f);
            final String name = a.versionName == null ? String.valueOf(a.versionCode) : a.versionName;
            L.i("Nhận bản " + name + " gửi từ điện thoại");
            going = true;
            new Thread(new Runnable() { @Override public void run() {
                try { Thread.sleep(600); apply(f, a.versionCode, name); }              // để trang nhận xong câu trả lời
                catch (Throwable e) { status = "lỗi cập nhật: " + e.getMessage(); L.i("Cập nhật lỗi: " + e.getMessage()); sp.edit().remove("expect").apply(); }
                finally { working = false; percent = -1; }
            } }, "ota-file").start();
            return name;
        } catch (Exception e) {
            tmp.delete();
            status = "lỗi cập nhật: " + e.getMessage();
            throw e;
        } finally { if (!going) { working = false; percent = -1; } }
    }

    /** Gọi khi app khởi động: báo kết quả lần tự cập nhật trước (nếu có). */
    void reportLastRun() {
        int want = sp.getInt("expect", 0);
        if (want == 0) return;
        String name = sp.getString("expectName", "");
        sp.edit().remove("expect").apply();
        apkFile().delete();
        if (currentCode() >= want) {
            status = "đã cập nhật lên bản " + currentName();
            L.i("Đã tự cập nhật lên bản " + currentName());
            sp.edit().putString("newsV", currentName()).putString("newsT", sp.getString("expectNotes", "")).remove("expectNotes").commit();
            sp.edit().putInt("probeCode", currentCode()).putLong("probeAt", System.currentTimeMillis()).putInt("probeStarts", 0).commit();
        }
        else { status = "lần cập nhật trước (bản " + name + ") không thành công"; L.i("Lần tự cập nhật lên bản " + name + " không thành công"); }
    }

    // ------------------------------------------------------------------ tự quay về bản trước

    static final long PROBE_MS = 30 * 60 * 1000L;      // theo dõi 30 phút đầu sau khi cập nhật
    static final int PROBE_MAX_STARTS = 4;               // khởi động lại từng này lần trong lúc đó = bản mới lỗi

    /** Bản mới có bị lỗi liên tục không: app khởi động lại nhiều lần ngay sau khi cập nhật. */
    static boolean failing(int starts, long sinceUpdateMs) {
        return starts >= PROBE_MAX_STARTS && sinceUpdateMs >= 0 && sinceUpdateMs < PROBE_MS;
    }

    /** Gọi mỗi lần app khởi động. true = nên quay về bản trước. */
    boolean startupCheck() {
        int pc = sp.getInt("probeCode", 0);
        if (pc == 0) return false;
        if (pc != currentCode()) { clearProbe(); return false; }
        long since = System.currentTimeMillis() - sp.getLong("probeAt", 0);
        int starts = sp.getInt("probeStarts", 0) + 1;
        sp.edit().putInt("probeStarts", starts).commit();
        if (since > PROBE_MS) { clearProbe(); return false; }
        if (starts > 1) L.i("Bản mới khởi động lại lần " + starts + " sau khi cập nhật");
        // lệnh quay về đã chạy (pm cài tách khỏi app, app chết giữa chừng vẫn cài tiếp): đợi 10 phút rồi mới thử lại
        if (sp.getInt("skipCode", 0) == currentCode() && System.currentTimeMillis() - sp.getLong("rollbackAt", 0) < 10 * 60000L) return false;
        return failing(starts, since) && canRollback();
    }

    /** Chạy ổn 10 phút: thôi theo dõi. */
    void markHealthy() {
        if (sp.getInt("probeCode", 0) == 0) return;
        clearProbe();
        L.i("Bản " + currentName() + " chạy ổn sau khi cập nhật");
    }

    private void clearProbe() { sp.edit().remove("probeCode").remove("probeAt").remove("probeStarts").commit(); }

    /** Bản bị lỗi đã quay về: không tự cập nhật lại bản này nữa (cài tay vẫn được). */
    int skipCode() { return sp.getInt("skipCode", 0); }

    File prevFile() {
        File dir = ctx.getExternalFilesDir(null);
        if (!writable(dir)) {
            dir = ctx.getFilesDir();
            dir.setExecutable(true, false);
            if (dir.getParentFile() != null) dir.getParentFile().setExecutable(true, false);
        }
        return new File(dir, "xluc-prev.apk");
    }

    String prevName() { return sp.getString("prevName", ""); }

    boolean canRollback() {
        int pc = sp.getInt("prevCode", 0);
        return pc > 0 && pc < currentCode() && prevFile().length() > 100000;
    }

    /** Giữ lại APK đang chạy trước khi cài bản mới (để quay về được). */
    void backupCurrent() {
        try {
            File src = new File(ctx.getApplicationInfo().sourceDir), dst = prevFile(), tmp = new File(dst.getPath() + ".part");
            InputStream in = new FileInputStream(src);
            OutputStream out = new FileOutputStream(tmp);
            try { byte[] b = new byte[64 * 1024]; int n; while ((n = in.read(b)) > 0) out.write(b, 0, n); }
            finally { in.close(); out.close(); }
            if (!tmp.renameTo(dst)) throw new Exception("không lưu được");
            dst.setReadable(true, false);
            sp.edit().putInt("prevCode", currentCode()).putString("prevName", currentName()).commit();
        } catch (Exception e) { L.e("Không giữ được bản đang chạy để quay về", e); }
    }

    /** Cài lại bản trước (hạ phiên bản: pm install -r -d). */
    synchronized void rollback(String why) throws Exception {
        if (!canRollback()) throw new Exception("Không có bản trước để quay về");
        if (working) throw new Exception("Đang cập nhật");
        working = true;
        try {
            sp.edit().putInt("skipCode", currentCode()).putString("skipName", currentName())
                    .putLong("rollbackAt", System.currentTimeMillis()).commit();
            status = "đang quay về bản " + prevName() + "…";
            L.e("Quay về bản " + prevName() + " (" + why + ")", null);
            String out = install(prevFile(), true);
            L.i("Kết quả quay về: " + out);
        } catch (Exception e) {
            status = "quay về bản trước lỗi: " + e.getMessage();
            throw e;
        } finally { working = false; }
    }

    /** Thử tạo và xóa một file trong thư mục: có loa trả về thư mục bộ nhớ ngoài nhưng không cho ghi (EACCES). */
    static boolean writable(File dir) {
        if (dir == null) return false;
        try {
            dir.mkdirs();
            File t = new File(dir, ".ghi-thu");
            java.io.FileOutputStream o = new java.io.FileOutputStream(t);
            o.write(1);
            o.close();
            return t.delete();
        } catch (Exception e) {
            return false;
        }
    }

    File apkFile() {
        File dir = ctx.getExternalCacheDir();            // /sdcard/Android/data/<gói>/cache: lệnh pm đọc được
        if (!writable(dir)) {                             // không có hoặc không ghi được (R1: /mnt/internal_sd bị EACCES)
            dir = ctx.getCacheDir();                      // bộ nhớ trong: cho phép người khác đi qua thư mục để pm đọc được
            dir.setExecutable(true, false);
            if (dir.getParentFile() != null) dir.getParentFile().setExecutable(true, false);
        }
        return new File(dir, APK_NAME);
    }

    private File download(Info i) throws Exception {
        File f = apkFile(), tmp = new File(f.getPath() + ".part");
        f.delete();
        status = "đang tải bản " + i.versionName + "…";
        Request rq = new Request.Builder().url(i.apk).header("User-Agent", "XLUC-R1/" + currentName()).build();
        try (Response r = http().newCall(rq).execute()) {
            if (!r.isSuccessful() || r.body() == null) throw new Exception("Tải APK lỗi " + r.code());
            if (!allowedUrl(r.request().url().toString())) throw new Exception("Link APK chuyển hướng tới địa chỉ không an toàn");
            long total = r.body().contentLength() > 0 ? r.body().contentLength() : i.size;
            if (total > 64L << 20) throw new Exception("APK quá lớn");
            InputStream in = r.body().byteStream();
            OutputStream out = new FileOutputStream(tmp);
            try {
                byte[] buf = new byte[64 * 1024];
                long got = 0;
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                    got += n;
                    if (got > 64L << 20) throw new Exception("APK quá lớn");
                    if (total > 0) { percent = (int) (got * 100 / total); status = "đang tải bản " + i.versionName + ": " + percent + "%"; }
                }
            } finally { out.close(); }
        }
        if (!tmp.renameTo(f)) throw new Exception("Không lưu được file APK");
        f.setReadable(true, false);
        return f;
    }

    /** Kiểm tra file tải về đúng là bản mới của chính app này, ký bằng cùng khóa. */
    void verify(File f, Info i) throws Exception {
        status = "đang kiểm tra file tải về…";
        if (i.size > 0 && f.length() != i.size) { f.delete(); throw new Exception("Dung lượng APK không khớp (" + f.length() + " ≠ " + i.size + ")"); }
        if (!sha256(f).equals(i.sha256)) { f.delete(); throw new Exception("Mã SHA-256 không khớp: file tải về bị hỏng hoặc bị sửa"); }
        genuine(f);
    }

    /** Đúng app này, ký cùng khóa, mới hơn bản đang chạy; không thì xóa file và báo lỗi. */
    private PackageInfo genuine(File f) throws Exception {
        PackageManager pm = ctx.getPackageManager();
        PackageInfo a = pm.getPackageArchiveInfo(f.getPath(), PackageManager.GET_SIGNATURES);
        if (a == null) { f.delete(); throw new Exception("File hỏng hoặc không phải APK"); }
        if (!ctx.getPackageName().equals(a.packageName)) { f.delete(); throw new Exception("APK của app khác (" + a.packageName + ")"); }
        if (a.versionCode <= currentCode()) { f.delete(); throw new Exception("Bản trong file (" + a.versionName + ") không mới hơn bản đang chạy (" + currentName() + ")"); }
        PackageInfo me = pm.getPackageInfo(ctx.getPackageName(), PackageManager.GET_SIGNATURES);
        if (a.signatures == null || a.signatures.length == 0 || me.signatures == null || !a.signatures[0].equals(me.signatures[0])) {
            f.delete();
            throw new Exception("Chữ ký APK khác bản đang chạy: không cài");
        }
        return a;
    }

    static String sha256(File f) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        InputStream in = new FileInputStream(f);
        try {
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
        } finally { in.close(); }
        StringBuilder sb = new StringBuilder();
        for (byte b : md.digest()) sb.append(String.format("%02x", b & 0xff));
        return sb.toString();
    }

    /** Cách cài đang dùng được trên loa này (để hiện trên trang điều khiển). */
    String method() {
        if (WebServer.port != 8080 && bridgeOpen()) return "cầu shell 8080";
        try (AdbLocal a = AdbLocal.connect("127.0.0.1", 5555, 2000, 4000)) { return "ADB qua mạng của loa"; }
        catch (Exception e) { /* thử tiếp */ }
        if (new File("/system/xbin/su").exists() || new File("/system/bin/su").exists()) return "su (loa đã root)";
        return "không có — phải cài bằng máy tính (adb install -r)";
    }

    /** Đường chạy lệnh dự phòng qua KeyHelper (dịch vụ gán). */
    volatile OtherApps.Shell helper;
    private boolean launched;

    /** Chạy "pm install -r" bằng cách đầu tiên dùng được. Trả về chữ in ra của lệnh. */
    String install(File f) throws Exception { return install(f, false); }

    String install(File f, boolean downgrade) throws Exception {
        String cmd = "pm install -r " + (downgrade ? "-d " : "") + f.getAbsolutePath();
        StringBuilder why = new StringBuilder();
        launched = false;
        if (WebServer.port != 8080) {                     // cổng 8080 không phải của app: có thể là cầu shell của loa
            try { return check(bridge(cmd)); }
            catch (Exception e) { why.append("cầu shell: ").append(e.getMessage()).append("; "); }
        }
        try (final AdbLocal a = AdbLocal.connect("127.0.0.1", 5555, 3000)) {
            return adbInstall(new OtherApps.Shell() { @Override public String run(String c, int ms) throws Exception { return a.shell(c, ms); } }, f.getAbsolutePath(), downgrade);
        } catch (InstallFailed e) {
            throw e;                                       // Android đã chạy lệnh cài và báo lỗi: không thử cách khác
        } catch (Exception e) { why.append("ADB: ").append(e.getMessage()).append("; "); }
        if (helper != null && !launched) {                              // ADB kẹt / bị máy tính giữ: tiến trình đọc nút cũng là tài khoản shell, cài được
            try { return adbInstall(helper, f.getAbsolutePath(), downgrade); }
            catch (InstallFailed e) { throw e; }
            catch (Exception e) { why.append("tiến trình phụ: ").append(e.getMessage()).append("; "); }
        }
        if (new File("/system/xbin/su").exists() || new File("/system/bin/su").exists()) {
            try {
                Process p = Runtime.getRuntime().exec(new String[]{"su", "-c", cmd});
                return check(readAll(p.getInputStream()) + readAll(p.getErrorStream()));
            } catch (Exception e) { why.append("su: ").append(e.getMessage()); }
        }
        throw new Exception("Loa không cho app tự cài (" + why + "). Cài bằng máy tính: adb install -r XLUC-R1.apk");
    }

    /** Android đã chạy lệnh cài và báo lỗi. */
    static final class InstallFailed extends Exception { InstallFailed(String m) { super(m); } }

    static final String ADB_LOG = "/data/local/tmp/xluc-ota.log";
    static final long INSTALL_WAIT_MS = 15 * 60 * 1000L;

    /** Lệnh chạy tách khỏi phiên ADB (bỏ qua SIGHUP): đóng kết nối thì pm vẫn cài tiếp. */
    static String detachedInstall(String apk) { return detachedInstall(apk, false); }

    static String detachedInstall(String apk, boolean downgrade) {
        // trap phải đặt ở shell ngoài, TRƯỚC khi chạy nền: tiến trình con thừa hưởng "bỏ qua HUP" ngay từ đầu.
        // (Đặt trap bên trong sh -c thì adbd ngắt kết nối kịp gửi HUP trước khi trap chạy → pm chết, đã thử trên máy ảo 5.1.)
        return "trap '' HUP; rm -f " + ADB_LOG + "; pm install -r " + (downgrade ? "-d " : "") + apk + " > " + ADB_LOG + " 2>&1 < /dev/null &";
    }

    /**
     * Cài qua ADB nội bộ. Bản 1.9–2.0 chờ đúng 3 phút rồi coi như xong, trong khi Android 5.1 trên RK3229 có thể cần lâu hơn
     * để dịch lại mã APK; đóng kết nối thì pm bị dừng, loa vẫn ở bản cũ dù báo thành công. Giờ chạy tách và chờ tới 15 phút.
     */
    private String adbInstall(OtherApps.Shell a, String apk, boolean downgrade) throws Exception {
        a.run(detachedInstall(apk, downgrade), 15000);
        launched = true;                                   // từ đây pm tự chạy: không được gọi cài lần nữa bằng đường khác
        status = "Android đang cài bản mới (có thể mất vài phút, loa sẽ tự khởi động lại)…";
        long end = Net.up() + INSTALL_WAIT_MS;
        while (Net.up() < end) {
            Thread.sleep(3000);
            String r = verdict(a.run("cat " + ADB_LOG + " 2>/dev/null", 10000));
            if (r != null) return r;
        }
        throw new Exception("Android chưa cài xong sau 15 phút");
    }

    /** "Success" -> trả lại; "Failure" -> ném InstallFailed; chưa có kết quả -> null. */
    static String verdict(String out) throws InstallFailed {
        String o = out == null ? "" : out.trim().replaceAll("\\s+", " ");
        if (o.contains("Failure")) throw new InstallFailed(o);
        if (o.contains("Success")) return o;
        return null;
    }

    /** Kết quả của cầu shell / su (chạy đồng bộ): chỉ nhận là xong khi Android báo Success. */
    private static String check(String out) throws Exception {
        String r = verdict(out);
        if (r == null) throw new Exception("Android không báo cài xong (" + (out == null || out.trim().isEmpty() ? "không có kết quả" : out.trim()) + ")");
        return r;
    }

    private static String readAll(InputStream in) throws Exception {
        java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
        return b.toString("UTF-8");
    }

    private boolean bridgeOpen() {
        final CountDownLatch done = new CountDownLatch(1);
        final boolean[] ok = {false};
        WebSocket ws = http().newBuilder().proxy(java.net.Proxy.NO_PROXY).connectTimeout(2, TimeUnit.SECONDS).build().newWebSocket(
                new Request.Builder().url("ws://127.0.0.1:8080").build(), new WebSocketListener() {
                    @Override public void onOpen(WebSocket w, Response r) { ok[0] = true; done.countDown(); }
                    @Override public void onFailure(WebSocket w, Throwable t, Response r) { done.countDown(); }
                });
        try { done.await(3, TimeUnit.SECONDS); } catch (InterruptedException ignored) { }
        ws.cancel();
        return ok[0];
    }

    /** Gửi lệnh qua cầu shell của loa: {"type":"shell","type_id":"myshell","shell":lệnh} (giống R1BOX). */
    private String bridge(final String cmd) throws Exception {
        final CountDownLatch done = new CountDownLatch(1);
        final AtomicReference<String> res = new AtomicReference<>();
        final AtomicReference<String> err = new AtomicReference<>();
        WebSocket ws = http().newBuilder().proxy(java.net.Proxy.NO_PROXY).connectTimeout(2, TimeUnit.SECONDS).readTimeout(0, TimeUnit.SECONDS).build().newWebSocket(
                new Request.Builder().url("ws://127.0.0.1:8080").build(), new WebSocketListener() {
                    @Override public void onOpen(WebSocket w, Response r) {
                        try { w.send(new JSONObject().put("type", "shell").put("type_id", "myshell").put("shell", cmd).toString()); }
                        catch (Exception e) { err.set(String.valueOf(e)); done.countDown(); }
                    }
                    @Override public void onMessage(WebSocket w, String text) {
                        try {
                            JSONObject o = new JSONObject(text);
                            if ("shell".equals(o.optString("type"))) {
                                String d = o.optString("data", "");
                                if (d.contains("Success") || d.contains("Failure")) { res.set(d); done.countDown(); }
                            }
                        } catch (Exception ignored) { }
                    }
                    @Override public void onFailure(WebSocket w, Throwable t, Response r) { err.set(String.valueOf(t)); done.countDown(); }
                });
        try { done.await(180, TimeUnit.SECONDS); } finally { ws.cancel(); }
        if (res.get() != null) return res.get();
        throw new Exception(err.get() != null ? "không dùng được (" + err.get() + ")" : "không có kết quả");
    }
}
