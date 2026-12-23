package vn.r1.troly;

import android.content.Context;
import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.vosk.LibVosk;
import org.vosk.LogLevel;
import org.vosk.Model;

/** Tải (một lần) và nạp mô hình nhận giọng nói tiếng Việt của Vosk (~32 MB) vào bộ nhớ trong của loa. */
public final class VoskModel {
    static final String URL = System.getProperty("r1.voskUrl", "https://alphacephei.com/vosk/models/vosk-model-small-vn-0.4.zip");
    private final File dir;
    private volatile Model model;
    private volatile boolean busy = false;
    public volatile String status = "chưa tải";

    public VoskModel(Context c) { dir = new File(c.getFilesDir(), "vosk-vn"); }

    public Model model() { return model; }
    public boolean ready() { return model != null; }

    /** Chạy nền: tải mô hình nếu chưa có, rồi nạp. Gọi nhiều lần không sao. */
    private volatile long failAt = 0;

    public void prepareAsync() {
        if (model != null || busy || System.currentTimeMillis() - failAt < 30000) return;      // tải lỗi: 30 giây sau mới thử lại (trước đây thử dồn mỗi 2 giây)
        busy = true;
        new Thread(new Runnable() {
            @Override public void run() {
                try { prepare(); }
                catch (Throwable e) { failAt = System.currentTimeMillis(); status = "lỗi: " + e.getMessage(); L.e("Mô hình từ đánh thức", e); }
                finally { busy = false; }
            }
        }, "vosk-model").start();
    }

    private void prepare() throws Exception {
        File ok = new File(dir, ".ok");
        if (!ok.exists()) {
            deleteAll(dir);
            File tmp = new File(dir.getParentFile(), "vosk-vn.zip");
            download(tmp);
            status = "đang giải nén mô hình";
            unzip(tmp, dir);
            tmp.delete();
            if (!ok.createNewFile()) throw new Exception("không ghi được bộ nhớ");
        }
        status = "đang nạp mô hình";
        try { LibVosk.setLogLevel(LogLevel.WARNINGS); } catch (Throwable ignored) { }
        long t = System.currentTimeMillis();
        model = new Model(modelRoot().getAbsolutePath());
        status = "sẵn sàng";
        L.i("Đã nạp mô hình từ đánh thức (" + (System.currentTimeMillis() - t) + " ms)");
    }

    /** Thư mục chứa mô hình (file zip có một thư mục con bên trong). */
    private File modelRoot() {
        File[] kids = dir.listFiles();
        if (kids != null) for (File k : kids) if (k.isDirectory() && new File(k, "am").exists()) return k;
        return dir;
    }

    private void download(File out) throws Exception {
        L.i("Đang tải mô hình tiếng Việt cho từ đánh thức (~32 MB)...");
        HttpURLConnection c = Net.open(URL, "GET");
        c.setConnectTimeout(15000);
        c.setReadTimeout(60000);
        int code = c.getResponseCode();
        if (code != 200) throw new Exception("tải mô hình bị lỗi " + code);
        long total = c.getContentLength();
        InputStream in = new BufferedInputStream(c.getInputStream());
        OutputStream os = new FileOutputStream(out);
        byte[] buf = new byte[64 * 1024];
        long got = 0;
        int n;
        try {
            while ((n = in.read(buf)) > 0) {
                os.write(buf, 0, n);
                got += n;
                status = total > 0 ? "đang tải mô hình " + (got * 100 / total) + "%" : "đang tải mô hình " + (got >> 20) + " MB";
            }
        } finally { os.close(); in.close(); c.disconnect(); }
        if (total > 0 && got < total) throw new Exception("tải mô hình bị ngắt giữa chừng");
    }

    private static void unzip(File zip, File dest) throws Exception {
        String root = dest.getCanonicalPath() + File.separator;
        ZipInputStream z = new ZipInputStream(new BufferedInputStream(new java.io.FileInputStream(zip)));
        byte[] buf = new byte[64 * 1024];
        ZipEntry e;
        try {
            while ((e = z.getNextEntry()) != null) {
                File f = new File(dest, e.getName());
                if (!f.getCanonicalPath().startsWith(root)) throw new Exception("file zip không hợp lệ");   // chặn ../
                if (e.isDirectory()) { f.mkdirs(); continue; }
                f.getParentFile().mkdirs();
                OutputStream os = new FileOutputStream(f);
                int n;
                try { while ((n = z.read(buf)) > 0) os.write(buf, 0, n); } finally { os.close(); }
            }
        } finally { z.close(); }
    }

    private static void deleteAll(File f) {
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) deleteAll(k);
        f.delete();
    }
}
