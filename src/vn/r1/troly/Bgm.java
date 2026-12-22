package vn.r1.troly;

import android.media.AudioManager;
import android.media.MediaPlayer;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

/**
 * Nhạc nền phát trên loa, lặp vòng. Trang điều khiển tự tổng hợp bản nhạc theo chủ đề hình nền rồi gửi file WAV lên một lần;
 * lần sau loa phát lại file đã có. Loa nghe / nói thì tạm im; người dùng mở bài hát thì nhường hẳn.
 */
final class Bgm {
    interface Env { boolean busy(); boolean musicOn(); }

    static final int MAX = 10 << 20;
    private final File dir;
    private final Env env;
    private MediaPlayer mp;
    private volatile String id = "";
    private boolean held;

    Bgm(File dir, Env env) { this.dir = dir; this.env = env; }

    static boolean valid(String id) { return id != null && id.matches("[a-z]{2,12}"); }

    private File file(String id) { return new File(dir, id + ".wav"); }

    /** Chủ đề đang phát ("" = tắt). */
    String playing() { return id; }

    /** false = loa chưa có bản nhạc này, trang phải gửi lên trước. */
    synchronized boolean play(String want) throws Exception {
        if (!valid(want)) throw new Exception("Bản nhạc nền không hợp lệ");
        if (env.musicOn()) throw new Exception("Loa đang phát nhạc: dừng bài đó rồi hãy bật nhạc nền");
        if (want.equals(id)) return true;
        if (!file(want).exists()) return false;
        stop();
        final MediaPlayer m = new MediaPlayer();
        try {
            m.setAudioStreamType(AudioManager.STREAM_MUSIC);
            m.setDataSource(file(want).getAbsolutePath());
            m.setLooping(true);
            m.setVolume(0.45f, 0.45f);
            m.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                @Override public boolean onError(MediaPlayer x, int w, int e) { L.i("Nhạc nền: loa báo lỗi " + w + "/" + e); stop(); return true; }
            });
            m.prepare();
            held = env.busy();
            if (!held) m.start();
        } catch (Exception e) { m.release(); throw new Exception("Loa không phát được nhạc nền: " + e.getMessage()); }
        mp = m;
        id = want;
        L.i("Nhạc nền trên loa: " + want);
        Thread t = new Thread(new Runnable() { @Override public void run() { watch(m); } }, "bgm");
        t.setDaemon(true);
        t.start();
        return true;
    }

    synchronized boolean stop() {
        MediaPlayer m = mp;
        mp = null;
        id = "";
        if (m == null) return false;
        try { m.stop(); } catch (Exception ignored) { }
        m.release();
        return true;
    }

    private void watch(MediaPlayer m) {
        while (true) {
            try { Thread.sleep(150); } catch (InterruptedException e) { return; }
            boolean busy = env.busy(), music = env.musicOn();
            synchronized (this) {
                if (mp != m) return;
                if (music) { L.i("Nhạc nền: nhường cho bài hát"); stop(); return; }
                if (busy == held) continue;
                held = busy;
                try { if (busy) m.pause(); else m.start(); } catch (IllegalStateException e) { stop(); return; }
            }
        }
    }

    /** Nhận bản nhạc trang gửi lên (WAV). */
    void save(String want, InputStream in, int len) throws Exception {
        if (!valid(want)) throw new Exception("Bản nhạc nền không hợp lệ");
        if (len < 1000 || len > MAX) throw new Exception("Bản nhạc nền sai kích thước");
        dir.mkdirs();
        File[] old = dir.listFiles();
        if (old != null && old.length >= 30 && !file(want).exists()) throw new Exception("Đã đủ số bản nhạc nền");
        File tmp = new File(dir, "up" + System.nanoTime() + ".tmp");
        int got = 0;
        byte[] b = new byte[16384];
        boolean wav = true;
        try (FileOutputStream o = new FileOutputStream(tmp)) {
            while (got < len) {
                int n = in.read(b, 0, Math.min(b.length, len - got));
                if (n < 0) break;
                if (got == 0) wav = n >= 4 && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F';
                o.write(b, 0, n);
                got += n;
            }
        }
        if (!wav || got < len || !tmp.renameTo(file(want))) { tmp.delete(); throw new Exception("Gửi nhạc nền lên loa chưa trọn, thử lại"); }
    }
}
