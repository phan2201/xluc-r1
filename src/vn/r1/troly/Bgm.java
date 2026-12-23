package vn.r1.troly;

import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaPlayer;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.Map;
import okhttp3.Request;
import okhttp3.Response;

/**
 * Nhạc nền theo chủ đề hình nền, lặp vòng liền tiếng. Các bản tự soạn (tools/nhac) nằm trên nhánh "nhac" của kho;
 * loa tải bản nào cần rồi giữ lại, trang điều khiển lấy từ loa. Loa nghe / nói thì tạm im; người dùng mở bài hát thì nhường hẳn.
 *
 * File MP3 = [đoạn cuối bản nhạc PRE khung][bản nhạc FRAMES khung][đoạn đầu lặp lại]: bộ giải mã thêm bớt vài trăm mẫu ở đầu
 * cũng không sao, cứ phát [PRE, PRE + FRAMES) của mỗi lượt giải mã là khớp từng mẫu.
 */
final class Bgm {
    interface Env { boolean busy(); boolean musicOn(); okhttp3.OkHttpClient http(); }

    static final int RATE = 44100, PRE = 11025, MAX = 8 << 20;
    static final String BASE = "https://raw.githubusercontent.com/phan2201/xluc-r1/nhac/v1/";

    static final class Song { final int frames; final String sha; Song(int frames, String sha) { this.frames = frames; this.sha = sha; } }
    static final Map<String, Song> SONGS = new HashMap<>();
    static {
        // tạo bằng tools/nhac/xuat.py
        SONGS.put("aurora", new Song(4630500, "607e536100cb7ec0d480114b7dcd839224e1e526ab01a45bce9abc362b80e608"));
        SONGS.put("band", new Song(5003345, "eb8e9c419a1e51549834cb008eeae91f73068cfe520679fe8b5a7ab23da1c714"));
        SONGS.put("beach", new Song(4900000, "ac96cfeb75ae3ac6100d5e7a27505395d0451cf4594f5dedd60665eda0bc8048"));
        SONGS.put("candy", new Song(4872000, "e2ffa33ef80f50d181a4e4f266c14d2fe5c5bb5344bbaf0e9f2a51ebb1a99f45"));
        SONGS.put("city", new Song(5174400, "546420cb82d95b7ac1f719ae47689af59f278a33271603a0764f9ad9048ceee2"));
        SONGS.put("desert", new Song(4536000, "a76ffc6da072a9de889b890fb412f98f7f08311a6dd94aef3ed7fae31f6a631c"));
        SONGS.put("dino", new Song(5088461, "9eada0abcdb71fade4cefd71e2f31e606580859437957f2e0255619b498053b7"));
        SONGS.put("fair", new Song(4274307, "a0bc58a10fcd46c8d4cf631000e299fc8713441bc054aa0dd6810169971daa73"));
        SONGS.put("fairy", new Song(5190230, "5f631ce5b9630a86f275f7617f991846c64b559d5180b76026e1252bc90c3a15"));
        SONGS.put("farm", new Song(5474482, "ba44bc88367b9eafff979e554fb8009ac78b2e604fcd013b0c14ef26b6c50091"));
        SONGS.put("football", new Song(4267741, "f85c1a209ad7bc8076b04c1785d6fdbc031d047c03017caba338068ee84d2b5e"));
        SONGS.put("forest", new Song(4284000, "7497fbef8ee35701900f41d08577905bdede383ca6646b1e56781357327fbc5b"));
        SONGS.put("game", new Song(4719891, "0540cf442362943b27775e8d2d194a479614de41b0aed8f500fa16b64cd469d1"));
        SONGS.put("halloween", new Song(3911478, "5d72e64b10617ba9ee7db458f5a9d4b015f2ac745fb9cd49f60728d8dfead085"));
        SONGS.put("love", new Song(4998000, "261d8089e58500eb981c1b68260af56705204b560ce4e164e510ac77fa2687d9"));
        SONGS.put("moon", new Song(5443200, "04774e86b8d1f45713d3bce99e01b034dcf0d397445b6693133c7f190a6e7be7"));
        SONGS.put("ocean", new Song(4490181, "1ffb0b9ddd68cee82428286bc888e70066185c5c3db78b50d59c593d1eefb3b0"));
        SONGS.put("rain", new Song(5148972, "b5cc7f70c1894b52360e30ff4a3197cb154caf08a4cec0d4de892e142d960f4e"));
        SONGS.put("sakura", new Song(5452363, "9eba27f991f189ce128501127e9e1c8b59eedf340a1f474111d29296ac40abdd"));
        SONGS.put("space", new Song(5292000, "0ece2fbe1eb75eee217f157f379b39419406166dc84bf1a0fb6a86aa8c64d4e6"));
        SONGS.put("stars", new Song(4779870, "7cf2f86a11c146c191d0c07cae6b1b2bca8a6f6ef1ebe61ba9b919b7fca7eda2"));
        SONGS.put("tet", new Song(4562068, "6c6d747d8517d2abb8dc2754fa8eeb42d0d2a1e4d781a84c12c372d7a075887e"));
        SONGS.put("village", new Song(5292000, "9aa7088727054990c0983eff4405c1c730ecea557746c8beea3a2993d6b77ca9"));
        SONGS.put("xmas", new Song(5051454, "53c725211d9b897077c2a56425b29a25c161c8e19c5122be0c3c9f4320d349e0"));
    }

    private final File dir;
    private final Env env;
    private final Object loading = new Object();
    private volatile Out out;
    private volatile String id = "";
    private volatile int want = 0;                       // tăng mỗi lần bấm phát / tắt: tải xong mà đã đổi ý thì thôi

    Bgm(File dir, Env env) {
        this.dir = dir;
        this.env = env;
        File[] old = dir.listFiles();                    // bản tổng hợp của 2.16–2.19 và file tải dở
        if (old != null) for (File f : old) if (f.getName().endsWith(".wav") || f.getName().endsWith(".tmp")) f.delete();
    }

    static boolean valid(String id) { return id != null && SONGS.containsKey(id); }

    /** Chủ đề đang phát ("" = tắt). */
    String playing() { return id; }

    /** File nhạc đã kiểm tra, tải về nếu chưa có. */
    File file(String id) throws Exception {
        if (!valid(id)) throw new Exception("Bản nhạc nền không hợp lệ");
        synchronized (loading) {
            File f = new File(dir, id + ".mp3");
            if (f.exists()) return f;
            dir.mkdirs();
            File tmp = new File(dir, id + ".tmp");
            L.i("Nhạc nền: đang tải bản " + id);
            try (Response r = env.http().newCall(new Request.Builder().url(System.getProperty("r1.nhac", BASE) + id + ".mp3").header("User-Agent", "XLUC-R1").build()).execute()) {
                if (!r.isSuccessful() || r.body() == null) throw new Exception("máy chủ báo lỗi " + r.code());
                InputStream in = r.body().byteStream();
                try (FileOutputStream o = new FileOutputStream(tmp)) {
                    byte[] b = new byte[32768];
                    int got = 0;
                    for (int n; (n = in.read(b)) > 0; ) { got += n; if (got > MAX) throw new Exception("file quá lớn"); o.write(b, 0, n); }
                }
                if (!Updater.sha256(tmp).equals(SONGS.get(id).sha)) throw new Exception("file tải về bị hỏng");
                if (!tmp.renameTo(f)) throw new Exception("không lưu được file");
            } catch (Exception e) {
                tmp.delete();
                throw new Exception("Chưa tải được nhạc nền, loa cần có Internet cho lần đầu (" + e.getMessage() + ")");
            }
            return f;
        }
    }

    void play(String song) throws Exception {
        if (env.musicOn()) throw new Exception("Loa đang phát nhạc: dừng bài đó rồi hãy bật nhạc nền");
        if (song != null && song.equals(id)) return;
        int mine;
        synchronized (this) { mine = ++want; }
        File f = file(song);
        synchronized (this) {
            if (mine != want || env.musicOn()) return;
            halt();
            Out o;
            try { o = "mp".equals(System.getProperty("r1.bgm")) ? new Simple(f) : new Loop(f, SONGS.get(song).frames); }
            catch (Exception e) {
                L.i("Nhạc nền: không giải mã được (" + e.getMessage() + "), dùng trình phát của Android");
                try { o = new Simple(f); } catch (Exception x) { throw new Exception("Loa không phát được nhạc nền: " + x.getMessage()); }
            }
            out = o;
            id = song;
            L.i("Nhạc nền trên loa: " + song);
            final Out w = o;
            Thread t = new Thread(new Runnable() { @Override public void run() { watch(w); } }, "bgm");
            t.setDaemon(true);
            t.start();
        }
    }

    synchronized boolean stop() { want++; return halt(); }

    private boolean halt() {
        Out o = out;
        out = null;
        id = "";
        if (o == null) return false;
        o.close();
        return true;
    }

    private void watch(Out o) {
        o.hold(env.busy());
        long since = System.currentTimeMillis();                       // từ lúc được phép phát mà chưa nghe thấy gì
        while (true) {
            try { Thread.sleep(100); } catch (InterruptedException e) { return; }
            boolean busy = env.busy(), music = env.musicOn();
            synchronized (this) {
                if (out != o) return;
                if (music) { L.i("Nhạc nền: nhường cho bài hát"); stop(); return; }
                if (o.dead()) { L.i("Nhạc nền: phát lỗi, đã tắt"); stop(); return; }
                if (busy) since = System.currentTimeMillis();
                else if (o.heard() == 0 && System.currentTimeMillis() - since > 6000) {
                    // loa nhận dữ liệu mà không ra tiếng: đổi sang trình phát của Android thay vì im lặng
                    L.i("Nhạc nền: loa không ra tiếng, đổi trình phát");
                    String song = id;
                    try { Out s = new Simple(file(song)); o.close(); out = o = s; o.hold(false); since = Long.MAX_VALUE / 2; continue; }
                    catch (Exception e) { L.i("Nhạc nền: " + e.getMessage()); stop(); return; }
                }
                try { o.hold(busy); } catch (IllegalStateException e) { stop(); return; }
            }
        }
    }

    // ------------------------------------------------------------------ nơi phát

    interface Out { void hold(boolean on); boolean dead(); void close(); /** Số khung đã thật sự ra loa; -1 nếu không biết. */ long heard(); }

    /** Dự phòng: MediaPlayer lặp cả file (chỗ nối nghe hơi khựng). */
    private static final class Simple implements Out {
        private final MediaPlayer m = new MediaPlayer();
        private volatile boolean dead = false;
        Simple(File f) throws Exception {
            try {
                m.setAudioStreamType(AudioManager.STREAM_MUSIC);
                m.setDataSource(f.getAbsolutePath());
                m.setLooping(true);
                m.setVolume(VOL, VOL);
                m.setOnErrorListener(new MediaPlayer.OnErrorListener() { @Override public boolean onError(MediaPlayer x, int w, int e) { dead = true; return true; } });
                m.prepare();
            } catch (Exception e) { m.release(); throw e; }
        }
        private Boolean held;
        @Override public void hold(boolean on) { if (held != null && held == on) return; held = on; if (on) m.pause(); else m.start(); }
        @Override public boolean dead() { return dead; }
        @Override public long heard() { return -1; }
        @Override public void close() { try { m.stop(); } catch (Exception ignored) { } m.release(); }
    }

    private static final float VOL = 0.6f;

    /** Giải mã từng đoạn, đưa vào AudioTrack, hết vòng thì mở bộ giải mã mới và nối đúng mẫu. */
    static final class Loop implements Out, Runnable {
        private final File f;
        private final int frames;
        private final AudioTrack t;
        private volatile boolean stop = false, dead = false, held = true;
        private float gain = 0;
        private long written = 0;

        Loop(File f, int frames) throws Exception {
            this.f = f;
            this.frames = frames;
            Dec first = new Dec(f);
            int size = Math.max(AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT), RATE * 4);
            t = new AudioTrack(AudioManager.STREAM_MUSIC, RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT, size, AudioTrack.MODE_STREAM);
            if (t.getState() != AudioTrack.STATE_INITIALIZED) { t.release(); first.close(); throw new Exception("không mở được loa"); }
            t.setStereoVolume(0, 0);
            t.play();
            this.first = first;
            Thread th = new Thread(this, "bgm-loop");
            th.setPriority(Thread.NORM_PRIORITY + 2);
            th.start();
        }
        private Dec first;

        @Override public void hold(boolean on) { held = on; }
        @Override public boolean dead() { return dead; }
        @Override public long heard() { try { return t.getPlaybackHeadPosition() & 0xffffffffL; } catch (Exception e) { return -1; } }
        @Override public void close() { stop = true; }

        /** To nhỏ dần ~0,3 giây; im hẳn thì dừng loa để nhạc nghe tiếp đúng chỗ cũ. */
        private boolean breathe() throws InterruptedException {
            float to = held || stop ? 0 : VOL;
            if (gain == to) { if (to == 0) { if (t.getPlayState() == AudioTrack.PLAYSTATE_PLAYING) t.pause(); Thread.sleep(30); return false; } return true; }
            if (to > 0 && t.getPlayState() != AudioTrack.PLAYSTATE_PLAYING) t.play();
            gain = to > gain ? Math.min(to, gain + VOL / 15) : Math.max(to, gain - VOL / 15);
            t.setStereoVolume(gain, gain);
            Thread.sleep(18);
            return true;
        }

        @Override public void run() {
            Dec d = first;
            int fails = 0;
            try {
                while (!stop) {
                    long at = 0, end = PRE + (long) frames;          // vị trí trong lượt giải mã này
                    byte[] pcm;
                    while (!stop && at < end && (pcm = d.next()) != null) {
                        int n = pcm.length / 4, from = (int) Math.max(0, PRE - at), to = (int) Math.min(n, end - at);
                        at += n;
                        if (to > from) put(pcm, from * 4, (to - from) * 4);
                    }
                    d.close();
                    if (stop) break;
                    if (at < end && ++fails > 3) throw new Exception("bản nhạc ngắn hơn dự kiến (" + at + "/" + end + ")");
                    d = new Dec(f);
                }
                for (int i = 0; i < 25 && gain > 0; i++) breathe();
            } catch (Throwable e) { L.i("Nhạc nền: " + e); dead = true; }
            finally { d.close(); try { t.pause(); t.flush(); } catch (Exception ignored) { } t.release(); }
        }

        private void put(byte[] b, int off, int len) throws Exception {
            while (len > 0 && !stop) {
                if (!breathe()) continue;
                // Android chỉ bắt đầu ra tiếng khi bộ đệm đã ĐẦY: phải ghi kiểu chờ, đừng tự chừa chỗ trống (lỗi 2.20: câm hẳn).
                // Tạm dừng cũng do chính luồng này làm nên không bao giờ kẹt trong write().
                int n = t.write(b, off, len);
                if (n < 0) throw new Exception("AudioTrack " + n);
                if (n == 0) Thread.sleep(10);
                off += n; len -= n; written += n / 4;
            }
        }
    }

    /** Bộ giải mã một lượt, trả từng đoạn PCM 16 bit hai kênh 44,1 kHz. */
    static final class Dec {
        private final MediaExtractor ex = new MediaExtractor();
        private MediaCodec c;
        private final ByteBuffer[] in;
        private ByteBuffer[] outs;
        private final MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        private boolean inEnd = false, end = false, closed = false;

        Dec(File f) throws Exception {
            try {
                ex.setDataSource(f.getAbsolutePath());
                MediaFormat m = ex.getTrackCount() > 0 ? ex.getTrackFormat(0) : null;
                if (m == null || m.getInteger(MediaFormat.KEY_SAMPLE_RATE) != RATE || m.getInteger(MediaFormat.KEY_CHANNEL_COUNT) != 2) throw new Exception("file nhạc lạ");
                ex.selectTrack(0);
                c = MediaCodec.createDecoderByType(m.getString(MediaFormat.KEY_MIME));
                c.configure(m, null, null, 0);
                c.start();
                in = c.getInputBuffers();
                outs = c.getOutputBuffers();
            } catch (Exception e) { close(); throw e; }
        }

        byte[] next() throws Exception {
            for (int idle = 0; !end && idle < 500; idle++) {
                if (!inEnd) {
                    int i = c.dequeueInputBuffer(5000);
                    if (i >= 0) {
                        in[i].clear();
                        int n = ex.readSampleData(in[i], 0);
                        if (n < 0) { c.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inEnd = true; }
                        else { c.queueInputBuffer(i, 0, n, ex.getSampleTime(), 0); ex.advance(); }
                    }
                }
                int o = c.dequeueOutputBuffer(info, 5000);
                if (o == MediaCodec.INFO_OUTPUT_BUFFERS_CHANGED) outs = c.getOutputBuffers();
                if (o < 0) continue;
                byte[] b = new byte[info.size & ~3];
                outs[o].position(info.offset);
                outs[o].get(b);
                outs[o].clear();
                c.releaseOutputBuffer(o, false);
                if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) end = true;
                if (b.length > 0) return b;
            }
            return null;
        }

        void close() {
            if (closed) return;
            closed = true;
            if (c != null) { try { c.stop(); } catch (Exception ignored) { } c.release(); }
            ex.release();
        }
    }
}
