package vn.r1.troly;

import android.content.Context;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.media.MediaPlayer;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import java.io.File;
import java.io.ByteArrayOutputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import java.net.HttpURLConnection;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/** Đọc văn bản tiếng Việt (Google TTS hoặc TTS của hệ thống), phát tiếng bíp, phát file WAV. */
public final class Speaker {
    private final Context ctx;
    private final Cfg cfg;
    private final ExecutorService dl = Executors.newFixedThreadPool(2);
    private TextToSpeech sys;
    private volatile boolean sysReady = false;
    private volatile boolean stopFlag = false;
    private volatile MediaPlayer current;

    /** Giọng đọc khác ngoài Google: Azure, máy tính trong nhà. Lỗi thì ném ra, loa dùng giọng Google. */
    interface Source {
        boolean on();
        /** Phân biệt file giọng trong kho (giọng nào, tốc độ nào). */
        String tag();
        byte[] get(String text) throws Exception;
    }
    final Azure azure;
    final PcVoice pc;
    Vivut vivut;                                                 // dịch vụ gán sau khi tạo
    private Source source() { return azure.on() ? azure : pc.on() ? pc : vivut != null && vivut.on() ? vivut : null; }

    public Speaker(Context ctx, Cfg cfg) {
        this.ctx = ctx;
        this.cfg = cfg;
        azure = new Azure(cfg, ctx.getFilesDir());
        pc = new PcVoice(cfg);
        try {
            sys = new TextToSpeech(ctx, new TextToSpeech.OnInitListener() {
                @Override public void onInit(int st) {
                    if (st == TextToSpeech.SUCCESS) {
                        int r = sys.setLanguage(new Locale("vi", "VN"));
                        sysReady = r >= TextToSpeech.LANG_AVAILABLE;
                        L.i("TTS hệ thống: " + (sysReady ? "có tiếng Việt" : "không có tiếng Việt"));
                    }
                }
            });
        } catch (Exception e) { L.e("Không khởi tạo được TTS hệ thống", e); }
    }

    public void stop() {
        stopFlag = true;
        pc.drop();
        MediaPlayer mp = current;
        if (mp != null) try { mp.stop(); } catch (Exception ignored) { }
        if (sys != null) sys.stop();
    }

    /** Báo từng đoạn ngay trước lúc loa đọc đoạn đó, để chữ trên trang điều khiển hiện cùng lúc với tiếng. */
    interface Caption { void part(String text); }
    volatile Caption caption;

    private void showing(String text) { Caption c = caption; if (c != null) c.part(text); }

    /** Đọc và chờ đến khi đọc xong. */
    public void say(String text) {
        text = clean(text);
        if (text.isEmpty()) return;
        stopFlag = false;
        if ("system".equals(cfg.s("ttsMode")) && sysReady) { saySystem(text); return; }
        try { sayGoogle(text); }
        catch (Exception e) {
            L.e("Google TTS lỗi", e);
            if (sysReady) saySystem(text);
        }
    }

    /** Bỏ ký hiệu markdown để đọc cho tự nhiên. */
    static String clean(String t) {
        return t.replaceAll("\\[(\\d+)\\]", "")
                .replaceAll("https?://\\S+", "")
                .replaceAll("[*#`_>|~]", "")
                .replaceAll("(?m)^\\s*[-•]\\s+", "")
                .replaceAll("\\s*\\n+\\s*", ". ")
                .replaceAll("\\.\\s*\\.", ".")
                .replaceAll("\\s{2,}", " ")
                .trim();
    }

    private void saySystem(String text) {
        final CountDownLatch done = new CountDownLatch(1);
        sys.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            @Override public void onStart(String id) { }
            @Override public void onDone(String id) { done.countDown(); }
            @Override public void onError(String id) { done.countDown(); }
        });
        showing(text);
        sys.speak(text, TextToSpeech.QUEUE_FLUSH, null, "u" + System.nanoTime());
        try { done.await(120, TimeUnit.SECONDS); } catch (InterruptedException ignored) { }
    }

    /** Chia câu thành đoạn ≤ 180 ký tự, tải trước đoạn kế tiếp trong lúc đang phát. */
    private void sayGoogle(String text) throws Exception {
        List<String> parts = split(text, partMax());
        List<Future<File>> files = new ArrayList<>();
        for (int i = 0; i < parts.size(); i++) {
            final String p = parts.get(i);
            final int idx = i;
            files.add(dl.submit(new Callable<File>() {
                @Override public File call() throws Exception { return fetch(p, idx); }
            }));
        }
        int bad = 0;
        for (int i = 0; i < parts.size(); i++) {
            if (stopFlag) break;
            File file = null;
            try { file = voice(files.get(i), parts.get(i), i); bad = 0; }
            catch (Exception e) {
                if (sysReady) { if (!stopFlag) saySystem(parts.get(i)); continue; }
                L.e("Google TTS lỗi", e);
                if (++bad >= 2) return;                                     // mất hẳn: thôi, đừng bắt người dùng chờ từng đoạn
                continue;
            }
            if (!stopFlag) { showing(parts.get(i)); playFile(file.getAbsolutePath()); }
            drop(file);
        }
    }

    /** Chờ file giọng đọc của một đoạn; hỏng thì tải lại một lần (trước 2.39 một đoạn hỏng là loa im luôn cả phần còn lại). */
    private File voice(Future<File> f, String text, int idx) throws Exception {
        try { return f.get(45, TimeUnit.SECONDS); }
        catch (java.util.concurrent.ExecutionException e) {
            if (stopFlag) throw e;
            L.i("Giọng đọc lỗi một đoạn, tải lại: " + e.getCause());
            Thread.sleep(300);
            return fetch(text, idx);
        }
    }

    /** Máy chủ giọng đọc đang dùng (để nối sẵn). */
    String host() { return azure.on() ? azure.base() : source() != null ? "" : TTS_HOSTS[goodHost]; }

    /** Google chỉ nhận câu ngắn; Azure nhận dài, đọc liền mạch hơn và đỡ tốn lượt hỏi. */
    private int partMax() { return azure.on() ? 320 : 180; }

    // ---- câu ngắn hay dùng ("Đã dừng.", "Âm lượng 50 phần trăm."): giữ file lại, lần sau đọc ngay khỏi tải
    static final int CACHE_CHARS = 90, CACHE_FILES = 200;

    private File cacheDir() { return new File(ctx.getFilesDir(), "tts"); }

    File fetch(String text, int idx) throws Exception {
        Source s = source();
        if (s != null) try { return keep(s, text, idx); } catch (Exception e) { if (stopFlag || e instanceof InterruptedException) throw e; }
        return keep(null, text, idx);
    }

    /** Lấy trong kho, chưa có thì tải (src null = giọng Google). Câu dài thì không giữ. */
    private File keep(Source src, String text, int idx) throws Exception {
        String tag = src == null ? "" : src.tag();
        if (text.length() > CACHE_CHARS) return src != null ? save(src.get(text), idx) : google(text, idx);
        byte[] h = java.security.MessageDigest.getInstance("SHA-1").digest((tag + text).getBytes("UTF-8"));
        StringBuilder n = new StringBuilder();
        for (byte b : h) n.append(String.format("%02x", b & 0xff));
        File dir = cacheDir(), f = new File(dir, n + ".mp3");
        if (f.length() > 100) { f.setLastModified(System.currentTimeMillis()); return f; }
        File t = src != null ? save(src.get(text), idx) : google(text, idx);
        dir.mkdirs();
        File[] all = dir.listFiles();
        if (all != null && all.length >= CACHE_FILES) {                 // đầy: bỏ câu lâu không dùng nhất
            File old = all[0];
            for (File x : all) if (x.lastModified() < old.lastModified()) old = x;
            old.delete();
        }
        return t.renameTo(f) ? f : t;
    }

    private void drop(File f) { if (!cacheDir().equals(f.getParentFile())) f.delete(); }

    /** Đọc câu trả lời ngay trong lúc nó còn đang được viết: đủ một câu là tải giọng đọc và phát, không chờ cả đoạn. */
    final class Talk implements ClaudeStream.Sink {
        private final StringBuilder pend = new StringBuilder();
        private final java.util.concurrent.LinkedBlockingQueue<Object> q = new java.util.concurrent.LinkedBlockingQueue<>();
        private final Object END = new Object();
        private final Runnable onStart;
        private Thread player;
        private int count = 0;

        Talk(Runnable onStart) { this.onStart = onStart; stopFlag = false; }

        @Override public synchronized void text(String delta) {
            pend.append(delta);
            int cut;
            while ((cut = sentenceEnd(pend, count == 0 ? 8 : azure.on() ? 90 : 40, count == 0)) > 0) { String s = pend.substring(0, cut); pend.delete(0, cut); push(s); }
        }

        private void push(String raw) {
            final String s = clean(raw);
            if (s.isEmpty()) return;
            final boolean sysTts = "system".equals(cfg.s("ttsMode")) && sysReady;
            for (final String p : split(s, partMax())) {
                final int idx = 500 + count++;
                q.add(sysTts ? p : new Object[]{p, idx, dl.submit(new Callable<File>() { @Override public File call() throws Exception { return fetch(p, idx); } })});
            }
            if (player == null) { player = new Thread(new Runnable() { @Override public void run() { playLoop(); } }, "talk"); player.start(); }
        }

        @SuppressWarnings("unchecked") private void playLoop() {
            boolean first = true;
            try {
                while (true) {
                    Object o = q.take();
                    if (o == END) return;
                    if (stopFlag) continue;
                    if (o instanceof String) { if (first) onStart.run(); first = false; saySystem((String) o); continue; }
                    Object[] a = (Object[]) o;
                    try {
                        File f = voice((Future<File>) a[2], (String) a[0], (Integer) a[1]);
                        if (first) onStart.run();
                        first = false;
                        if (!stopFlag) { showing((String) a[0]); playFile(f.getAbsolutePath()); }
                        drop(f);
                    } catch (Exception e) { L.e("Google TTS lỗi", e); if (sysReady && !stopFlag) saySystem((String) a[0]); }
                }
            } catch (InterruptedException ignored) { }
        }

        /** Đã có câu nào được đọc / sắp đọc chưa. */
        synchronized boolean any() { return count > 0; }

        /** Đọc nốt phần còn lại, chờ đọc xong. */
        void finish() {
            synchronized (this) { push(pend.toString()); pend.setLength(0); q.add(END); }
            Thread t = player;
            if (t != null) try { t.join(300000); } catch (InterruptedException ignored) { }
        }
    }

    /** Vị trí cắt sau câu đầu tiên đã trọn trong b (0 = chưa đủ). Câu mở đầu cắt sớm cho nhanh, câu sau gom dài hơn cho tự nhiên. */
    static int sentenceEnd(CharSequence b, boolean first) { return sentenceEnd(b, first ? 8 : 40, first); }

    static int sentenceEnd(CharSequence b, int min, boolean first) {
        for (int i = 0; i < b.length(); i++) {
            char c = b.charAt(i);
            if (c == '\n' && i + 1 >= min) return i + 1;
            boolean end = ".!?…".indexOf(c) >= 0 || (first && i >= 45 && ",;:".indexOf(c) >= 0);
            if (end && i + 1 >= min && i + 1 < b.length() && Character.isWhitespace(b.charAt(i + 1))) return i + 1;
        }
        return 0;
    }

    private static final String[] TTS_HOSTS = System.getProperty("r1.ttsHosts") != null   // đổi được khi kiểm thử
        ? System.getProperty("r1.ttsHosts").split(",")
        : new String[]{
            "https://translate.google.com/translate_tts?ie=UTF-8&client=tw-ob&tl=vi&ttsspeed=1&q=",
            "https://translate.googleapis.com/translate_tts?ie=UTF-8&client=gtx&tl=vi&ttsspeed=1&q=",
        };
    private volatile int goodHost = 0;     // máy chủ dùng được lần gần nhất thì thử trước

    private File fetchGoogle(String text, int idx) throws Exception {
        Exception last = null;
        Net.Resp r = null;
        for (int k = 0; k < TTS_HOSTS.length && r == null; k++) {
            int h = (goodHost + k) % TTS_HOSTS.length;
            try {
                HttpURLConnection c = Net.open(TTS_HOSTS[h] + URLEncoder.encode(text, "UTF-8"), "GET");
                c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 10) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36");
                Net.Resp x = Net.send(c, null, 6000, 15000);
                if (x.code != 200 || x.body.length < 100) throw new Exception("Google TTS trả về " + x.code);
                r = x;
                goodHost = h;
            } catch (Exception e) {
                last = e;
                L.i("Google TTS máy chủ " + (h + 1) + " lỗi: " + e);
            }
        }
        if (r == null) throw last;
        return save(r.body, idx);
    }

    /** Câu dài quá mức Google nhận (cắt cho Azure rồi Azure lỗi): tải từng khúc, nối lại thành một file MP3. */
    private File google(String text, int idx) throws Exception {
        List<String> p = split(text, 180);
        if (p.size() <= 1) return fetchGoogle(text, idx);
        ByteArrayOutputStream all = new ByteArrayOutputStream();
        for (String s : p) { File t = fetchGoogle(s, idx); try (InputStream in = new java.io.FileInputStream(t)) { all.write(Net.readAll(in)); } finally { t.delete(); } }
        return save(all.toByteArray(), idx);
    }

    private File save(byte[] b, int idx) throws Exception {
        File f = new File(ctx.getCacheDir(), "tts_" + System.nanoTime() + "_" + idx + ".mp3");
        try (FileOutputStream fo = new FileOutputStream(f)) { fo.write(b); }
        return f;
    }

    static List<String> split(String text, int max) {
        List<String> out = new ArrayList<>();
        String[] sentences = text.split("(?<=[.!?;:,])\\s+");
        StringBuilder cur = new StringBuilder();
        for (String s : sentences) {
            while (s.length() > max) {                       // câu quá dài: cắt ở khoảng trắng
                int cut = s.lastIndexOf(' ', max);
                if (cut <= 0) cut = max;
                flush(out, cur);
                out.add(s.substring(0, cut).trim());
                s = s.substring(cut).trim();
            }
            if (cur.length() + s.length() + 1 > max) flush(out, cur);
            if (cur.length() > 0) cur.append(' ');
            cur.append(s);
        }
        flush(out, cur);
        return out;
    }
    private static void flush(List<String> out, StringBuilder cur) {
        if (cur.toString().trim().length() > 0) out.add(cur.toString().trim());
        cur.setLength(0);
    }

    /** Đọc câu chữ bằng Google TTS rồi trả về âm thanh PCM 16 kHz mono (để gửi lên Xiaozhi như giọng nói). */
    public short[] textToPcm16k(String text) throws Exception {
        List<String> parts = split(clean(text), 180);
        ByteArrayOutputStream all = new ByteArrayOutputStream();
        for (int i = 0; i < parts.size(); i++) {
            File f = fetchGoogle(parts.get(i), 900 + i);
            try {
                int[] rate = new int[1];
                short[] pcm = decodeToMono(f.getAbsolutePath(), rate);
                short[] r16 = resample(pcm, rate[0], 16000);
                byte[] b = new byte[r16.length * 2];
                ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(r16);
                all.write(b, 0, b.length);
            } finally { f.delete(); }
        }
        byte[] b = all.toByteArray();
        short[] out = new short[b.length / 2];
        ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(out);
        if (out.length < 1600) throw new Exception("Âm thanh tạo ra quá ngắn");
        return out;
    }

    /** Giải mã file nén (mp3...) thành PCM 16-bit mono bằng MediaCodec. */
    static short[] decodeToMono(String path, int[] rateOut) throws Exception {
        MediaExtractor ex = new MediaExtractor();
        ex.setDataSource(path);
        MediaFormat fmt = null;
        for (int i = 0; i < ex.getTrackCount(); i++) {
            MediaFormat f = ex.getTrackFormat(i);
            if (f.getString(MediaFormat.KEY_MIME).startsWith("audio/")) { ex.selectTrack(i); fmt = f; break; }
        }
        if (fmt == null) { ex.release(); throw new Exception("File không có âm thanh"); }
        int rate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE);
        int ch = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
        MediaCodec dec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME));
        dec.configure(fmt, null, null, 0);
        dec.start();
        ByteBuffer[] inBufs = dec.getInputBuffers();
        ByteBuffer[] outBufs = dec.getOutputBuffers();
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        ByteArrayOutputStream pcm = new ByteArrayOutputStream();
        boolean inEos = false, outEos = false;
        long deadline = System.currentTimeMillis() + 15000;
        try {
            while (!outEos && System.currentTimeMillis() < deadline) {
                if (!inEos) {
                    int ii = dec.dequeueInputBuffer(10000);
                    if (ii >= 0) {
                        ByteBuffer b = inBufs[ii];
                        b.clear();
                        int n = ex.readSampleData(b, 0);
                        if (n < 0) { dec.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inEos = true; }
                        else { dec.queueInputBuffer(ii, 0, n, ex.getSampleTime(), 0); ex.advance(); }
                    }
                }
                int oi = dec.dequeueOutputBuffer(info, 10000);
                if (oi >= 0) {
                    ByteBuffer ob = outBufs[oi];
                    byte[] chunk = new byte[info.size];
                    ob.position(info.offset);
                    ob.limit(info.offset + info.size);
                    ob.get(chunk);
                    pcm.write(chunk, 0, chunk.length);
                    dec.releaseOutputBuffer(oi, false);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outEos = true;
                } else if (oi == MediaCodec.INFO_OUTPUT_BUFFERS_CHANGED) {
                    outBufs = dec.getOutputBuffers();
                } else if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    MediaFormat of = dec.getOutputFormat();
                    rate = of.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                    ch = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                }
            }
        } finally {
            try { dec.stop(); } catch (Exception ignored) { }
            dec.release();
            ex.release();
        }
        byte[] b = pcm.toByteArray();
        short[] s = new short[b.length / 2];
        ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(s);
        rateOut[0] = rate;
        if (ch <= 1) return s;
        short[] mono = new short[s.length / ch];
        for (int i = 0; i < mono.length; i++) {
            int sum = 0;
            for (int c = 0; c < ch; c++) sum += s[i * ch + c];
            mono[i] = (short) (sum / ch);
        }
        return mono;
    }

    /** Đổi tần số mẫu (nội suy tuyến tính). */
    static short[] resample(short[] in, int from, int to) {
        if (from == to || in.length == 0) return in;
        int n = (int) ((long) in.length * to / from);
        short[] out = new short[n];
        double step = (double) from / to;
        for (int i = 0; i < n; i++) {
            double pos = i * step;
            int j = (int) pos;
            double fr = pos - j;
            int a = in[Math.min(j, in.length - 1)], b = in[Math.min(j + 1, in.length - 1)];
            out[i] = (short) Math.round(a + (b - a) * fr);
        }
        return out;
    }

    /** Phát một file âm thanh và chờ phát xong. */
    public void playFile(String path) {
        final CountDownLatch done = new CountDownLatch(1);
        MediaPlayer mp = new MediaPlayer();
        current = mp;
        try {
            mp.setAudioStreamType(AudioManager.STREAM_MUSIC);
            mp.setDataSource(path);
            mp.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                @Override public void onCompletion(MediaPlayer m) { done.countDown(); }
            });
            mp.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                @Override public boolean onError(MediaPlayer m, int w, int e) { done.countDown(); return true; }
            });
            mp.prepare();
            mp.start();
            while (!stopFlag && !done.await(200, TimeUnit.MILLISECONDS)) { }
        } catch (Exception e) {
            L.e("Không phát được âm thanh", e);
        } finally {
            current = null;
            try { mp.release(); } catch (Exception ignored) { }
        }
    }

    public void playWav(byte[] wav) {
        try {
            File f = new File(ctx.getCacheDir(), "mictest.wav");
            FileOutputStream fo = new FileOutputStream(f);
            fo.write(wav);
            fo.close();
            stopFlag = false;
            playFile(f.getAbsolutePath());
        } catch (Exception e) { L.e("Không phát lại được bản ghi", e); }
    }

    /** Tiếng bíp báo hiệu: high = bắt đầu nghe, thấp = đã nghe xong. */
    // ---- Âm báo khi bắt đầu nghe: tiếng bíp, "Bakayaro" (giọng đọc tiếng Nhật, có sẵn trong app) hoặc file tải lên
    private short[] wakePcm;
    private int wakeRate;
    private String wakeKey;

    /** Kho âm báo của người dùng (gán do dịch vụ tạo). */
    Sounds sounds;

    /** Giải mã và cắt gọn một file thành WAV âm báo. */
    byte[] clipWav(File src) throws Exception {
        int[] r = new int[1];
        short[] clip = wakeClip(decodeToMono(src.getAbsolutePath(), r), r[0]);
        if (clip == null || clip.length < r[0] / 10) throw new Exception("không có âm thanh (hoặc chỉ toàn im lặng)");
        byte[] b = new byte[clip.length * 2];
        ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(clip);
        return Mic.wav(b, r[0]);
    }

    /** Phát một file WAV ngắn / một âm báo tự tổng hợp để nghe thử. */
    void preview(String id, File f) throws Exception {
        short[] syn = Tones.make(id);
        if (syn != null) { playPcm(syn, Tones.RATE); return; }
        playWav(f);
    }

    File customWakeFile() { return new File(ctx.getFilesDir(), "wake-custom"); }

    /** Các tiếng có sẵn tham gia "Ngẫu nhiên" (cộng thêm mọi tiếng trong kho đã gán Gọi / Tạm biệt). */
    static final String[] WAKES = {"bakayaro", "ding", "rise", "water", "scifi", "harp", "marimba"}, BYES = {"chime", "harpdown", "fall", "drop", "bow"};
    private String lastWake = "", lastBye = "";
    private static final java.util.Random RND = new java.util.Random();

    /** Bốc một tiếng, không lặp tiếng vừa phát; bỏ chọn hết thì coi như chọn hết. */
    static String random(String[] all, String skip, List<String> lib, String last) {
        List<String> l = new ArrayList<>(), off = java.util.Arrays.asList(skip.split(","));
        for (String x : all) if (!off.contains(x)) l.add(x);
        for (String id : lib) l.add("lib:" + id);
        if (l.isEmpty()) l.addAll(java.util.Arrays.asList(all));
        if (l.size() > 1) l.remove(last);
        return l.get(RND.nextInt(l.size()));
    }

    /** Phát file WAV do chính app ghi (Mic.wav: 44 byte đầu, một kênh, 16 bit): đọc thẳng, không qua bộ giải mã nên không trễ. */
    private void playWav(File f) throws Exception {
        byte[] b = Sounds.read(new java.io.FileInputStream(f), 4 << 20);
        if (b.length < 46) throw new Exception("file âm thanh hỏng");
        ByteBuffer w = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN);
        int rate = w.getInt(24);
        short[] s = new short[(b.length - 44) / 2];
        w.position(44);
        w.asShortBuffer().get(s);
        playPcm(s, rate);
    }

    /** File giọng Google tải sẵn cho một câu; tên file theo nội dung nên đổi câu là tải lại. */
    private File ready(String name, String text) { return new File(new File(ctx.getFilesDir(), "giong"), name + "-" + Integer.toHexString(text.hashCode()) + ".mp3"); }

    /** Lúc còn mạng: tải sẵn câu sẽ phải đọc khi mất mạng. */
    void prepare(String name, String text) throws Exception {
        File f = ready(name, text), dir = f.getParentFile();
        if (f.exists()) return;
        ByteArrayOutputStream all = new ByteArrayOutputStream();
        int i = 700;
        for (String p : split(text, 170)) {
            File t = fetchGoogle(p, i++);
            try (InputStream in = new java.io.FileInputStream(t)) { all.write(Net.readAll(in)); } finally { t.delete(); }
        }
        dir.mkdirs();
        File[] old = dir.listFiles();
        if (old != null) for (File o : old) if (o.getName().startsWith(name + "-")) o.delete();
        File tmp = new File(dir, "tai.tmp");
        try (OutputStream o = new FileOutputStream(tmp)) { o.write(all.toByteArray()); }
        if (!tmp.renameTo(f)) throw new Exception("không lưu được");
    }

    /**
     * Đọc câu không cần mạng: bản giọng Google tải sẵn (`prepare`), chưa có thì bản kèm trong app
     * (giọng máy từ mô hình piper vais1000, dữ liệu VAIS-1000, CC BY 4.0).
     */
    void clip(String name, String text) {
        try {
            File g = ready(name, text);
            if (g.exists()) try { int[] r = new int[1]; short[] pcm = decodeToMono(g.getAbsolutePath(), r); playPcm(pcm, r[0]); return; }
            catch (Exception e) { g.delete(); }
            File f = new File(ctx.getCacheDir(), "giong-" + name + ".mp3");
            InputStream in = Speaker.class.getResourceAsStream("/vn/r1/troly/giong/" + name + ".mp3");
            if (in == null) return;
            OutputStream o = new FileOutputStream(f);
            try { byte[] b = new byte[8192]; int n; while ((n = in.read(b)) > 0) o.write(b, 0, n); }
            finally { o.close(); in.close(); }
            int[] r = new int[1];
            short[] pcm = decodeToMono(f.getAbsolutePath(), r);
            f.delete();
            playPcm(pcm, r[0]);
        } catch (Throwable e) { L.i("Không phát được câu “" + name + "”: " + e.getMessage()); }
    }

    /** File âm báo đang chọn (null = tiếng bíp). */
    File wakeFile(String m) throws Exception {
        if (m.startsWith("lib:")) return sounds.file(m.substring(4));
        if ("lib".equals(m)) return sounds.pick("wake");
        if ("custom".equals(m)) { File f = customWakeFile(); return f.exists() ? f : null; }
        if (!"bakayaro".equals(m)) return null;
        File f = new File(ctx.getFilesDir(), "bakayaro.mp3");
        if (!f.exists() || f.length() == 0) {
            InputStream in = Speaker.class.getResourceAsStream("/vn/r1/troly/bakayaro.mp3");
            if (in == null) return null;
            OutputStream o = new FileOutputStream(f);
            try { byte[] b = new byte[8192]; int n; while ((n = in.read(b)) > 0) o.write(b, 0, n); }
            finally { o.close(); in.close(); }
        }
        return f;
    }

    /** Phát âm báo bắt đầu nghe, chờ phát xong (để mic không thu lại tiếng này). Lỗi thì quay về tiếng bíp. */
    public void wakeSound() {
        try {
            String m = cfg.s("wakeSound");
            if ("random".equals(m)) m = lastWake = random(WAKES, cfg.s("wakeSkip"), sounds.ids("wake"), lastWake);
            short[] syn = Tones.make(m);
            if (syn != null) { playPcm(syn, Tones.RATE); return; }
            File f = wakeFile(m);
            if (f == null) { beep(true); return; }
            if (f.getName().endsWith(".wav")) { playWav(f); return; }              // kho âm thanh: đã giải mã sẵn, phát ngay
            String key = f.getPath() + f.length() + f.lastModified();
            if (!key.equals(wakeKey)) {
                int[] r = new int[1];
                short[] pcm = decodeToMono(f.getAbsolutePath(), r);
                int max = r[0] * 4;                              // tối đa 4 giây
                if (pcm.length > max) pcm = java.util.Arrays.copyOf(pcm, max);
                wakePcm = pcm;
                wakeRate = r[0];
                wakeKey = key;
            }
            playPcm(wakePcm, wakeRate);
        } catch (Throwable e) {
            L.i("Không phát được âm báo, dùng tiếng bíp: " + e);
            beep(true);
        }
    }

    static final int WAKE_MAX_MS = 4000;

    /**
     * Cắt âm báo: bỏ đoạn im lặng ở đầu (video TikTok hay có), giữ tối đa 4 giây, làm nhỏ dần 40 ms cuối.
     * Trả về null nếu cả file gần như im lặng.
     */
    static short[] wakeClip(short[] pcm, int rate) {
        int start = -1;
        for (int i = 0; i < pcm.length; i++) if (Math.abs(pcm[i]) > 1200) { start = i; break; }
        if (start < 0) return null;
        start = Math.max(0, start - rate / 50);                 // giữ 20 ms trước tiếng đầu tiên
        int n = Math.min(pcm.length - start, rate * WAKE_MAX_MS / 1000);
        short[] out = java.util.Arrays.copyOfRange(pcm, start, start + n);
        int fade = Math.min(n, rate / 25);
        for (int i = 0; i < fade; i++) out[n - 1 - i] = (short) (out[n - 1 - i] * i / fade);
        return out;
    }

    /**
     * Nhận file tải lên (mp3, m4a, wav, ogg, hoặc video mp4 như TikTok): giải mã phần âm thanh, cắt bằng wakeClip,
     * lưu thành WAV nhỏ làm âm báo. Trả về số giây đã giữ.
     */
    double saveWakeFile(File src) throws Exception {
        int[] r = new int[1];
        short[] pcm = decodeToMono(src.getAbsolutePath(), r);
        short[] clip = wakeClip(pcm, r[0]);
        if (clip == null || clip.length < r[0] / 10) throw new Exception("File không có âm thanh (hoặc chỉ toàn im lặng)");
        byte[] b = new byte[clip.length * 2];
        ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(clip);
        File dst = customWakeFile();
        OutputStream o = new FileOutputStream(dst);
        try { o.write(Mic.wav(b, r[0])); } finally { o.close(); }
        wakeKey = null;
        return clip.length / (double) r[0];
    }

    /** Điều kiện ngắt tiếng đang phát (báo thức bị tắt giữa chừng). */
    interface Halt { boolean now(); }

    private void playPcm(short[] s, int rate) throws Exception { playPcm(s, rate, null); }

    private void playPcm(short[] s, int rate, Halt halt) throws Exception {
        AudioTrack t = null;
        try {
            int min = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
            t = new AudioTrack(AudioManager.STREAM_MUSIC, rate, AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, Math.max(min, 8192), AudioTrack.MODE_STREAM);
            t.play();
            for (int o = 0; o < s.length; o += 2048) { if (halt != null && halt.now()) { t.pause(); t.flush(); return; } t.write(s, o, Math.min(2048, s.length - o)); }
            long end = System.currentTimeMillis() + s.length * 1000L / rate + 1500;   // chờ phát hết (write trả về sớm hơn)
            while (t.getPlaybackHeadPosition() < s.length && System.currentTimeMillis() < end && (halt == null || !halt.now())) Thread.sleep(20);
            Thread.sleep(60);
            t.stop();
        } finally {
            if (t != null) t.release();
        }
    }

    /** Tiếng chuông "ting-tong" ×3 cho báo thức / hết giờ (dạng sóng, không cần file). */
    static short[] chimePcm(int rate) {
        double[][] notes = {{1318.5, 0.18}, {1046.5, 0.32}};
        int gap = rate / 5;
        int total = 0;
        for (double[] nt : notes) total += (int) (rate * nt[1]);
        short[] s = new short[(total + gap) * 3];
        int k = 0;
        for (int rep = 0; rep < 3; rep++) {
            for (double[] nt : notes) {
                int n = (int) (rate * nt[1]);
                for (int i = 0; i < n; i++) {
                    double env = Math.min(1.0, i / (rate * 0.005)) * Math.exp(-3.0 * i / n);
                    double v = Math.sin(2 * Math.PI * nt[0] * i / rate) + 0.3 * Math.sin(4 * Math.PI * nt[0] * i / rate);
                    s[k++] = (short) (v * 10000 * env);
                }
            }
            k += gap;
        }
        return s;
    }

    /** Âm kết thúc hội thoại: hai nốt nhẹ đi xuống. */
    static short[] endPcm(int rate) {
        double[][] notes = {{987.8, 0.12}, {659.3, 0.22}};
        int total = 0;
        for (double[] nt : notes) total += (int) (rate * nt[1]);
        short[] s = new short[total];
        int k = 0;
        for (double[] nt : notes) {
            int n = (int) (rate * nt[1]);
            for (int i = 0; i < n; i++) {
                double env = Math.min(1.0, i / (rate * 0.006)) * Math.exp(-4.0 * i / n);
                s[k++] = (short) (Math.sin(2 * Math.PI * nt[0] * i / rate) * 8000 * env);
            }
        }
        return s;
    }

    /** Âm báo khi hết hội thoại, theo cài đặt endSound: chime | beep | wake (giống âm báo bắt đầu) | off. */
    public void endSound() {
        String m = cfg.s("endSound");
        try {
            if ("off".equals(m)) return;
            if ("beep".equals(m)) { beep(false); return; }
            if ("wake".equals(m)) { wakeSound(); return; }
            if ("random".equals(m)) { m = lastBye = random(BYES, cfg.s("endSkip"), sounds.ids("bye"), lastBye); if (m.startsWith("lib:")) { playWav(sounds.file(m.substring(4))); return; } }
            if ("lib".equals(m)) { File f = sounds.pick("bye"); if (f != null) { preview("", f); return; } }
            short[] syn = Tones.make(m);
            if (syn != null) { playPcm(syn, Tones.RATE); return; }
            playPcm(endPcm(22050), 22050);
        } catch (Exception e) { L.e("Không phát được âm kết thúc", e); }
    }

    // ---- Âm báo thức: vài kiểu tự tạo (không cần file) hoặc file người dùng tải lên

    /** Nốt nhạc tắt dần (âm sắc thêm bồi âm). */
    private static int tone(short[] s, int k, int rate, double hz, double sec, double amp, double decay, double harm) {
        int n = (int) (rate * sec);
        for (int i = 0; i < n && k + i < s.length; i++) {
            double t = (double) i / rate, env = Math.min(1.0, i / (rate * 0.004)) * Math.exp(-decay * t);
            double v = Math.sin(2 * Math.PI * hz * t) + harm * Math.sin(2 * Math.PI * hz * 2.01 * t) + harm * 0.5 * Math.sin(2 * Math.PI * hz * 3.02 * t);
            s[k + i] = (short) Math.max(-32767, Math.min(32767, s[k + i] + v * amp * env));
        }
        return k + n;
    }

    /** Đồng hồ điện tử: bíp-bíp-bíp-bíp, nghỉ, ×2. */
    static short[] digitalPcm(int rate) {
        short[] s = new short[(int) (rate * 2.4)];
        int k = 0;
        for (int r = 0; r < 2; r++) {
            for (int b = 0; b < 4; b++) { tone(s, k, rate, 2093, 0.09, 9000, 0, 0); k += (int) (rate * 0.15); }
            k += (int) (rate * 0.6);
        }
        return s;
    }

    /** Chuông đồng: ngân dài, nhiều bồi âm. */
    static short[] bellPcm(int rate) {
        short[] s = new short[(int) (rate * 3.2)];
        tone(s, 0, rate, 523.25, 3.0, 7000, 1.4, 0.6);
        tone(s, (int) (rate * 1.0), rate, 659.25, 2.2, 6000, 1.6, 0.6);
        return s;
    }

    /** Nhẹ nhàng: chuỗi nốt đi lên như đàn hạc. */
    static short[] softPcm(int rate) {
        double[] notes = {523.25, 659.25, 783.99, 1046.5, 783.99, 1046.5, 1318.5};
        short[] s = new short[(int) (rate * 3.0)];
        int k = 0;
        for (double hz : notes) { tone(s, k, rate, hz, 0.9, 5500, 3.0, 0.3); k += (int) (rate * 0.28); }
        return s;
    }

    File alarmFile() { return new File(ctx.getFilesDir(), "alarm-custom"); }

    /** Phát âm báo thức theo cài đặt alarmSound: chime | digital | bell | soft | custom (tối đa 30 giây). */
    public void alarmSound() { alarmSound(cfg.s("alarmSound"), null); }

    void alarmSound(String m, Halt halt) {
        try {
            if (m.startsWith("lib:") && sounds.file(m.substring(4)).exists()) { int[] r = new int[1]; playPcm(decodeToMono(sounds.file(m.substring(4)).getAbsolutePath(), r), r[0], halt); return; }
            short[] syn = Tones.make(m);
            if (syn != null) { playPcm(syn, Tones.RATE, halt); return; }
            if ("custom".equals(m) && alarmFile().exists()) {
                stopFlag = false;
                final Thread me = Thread.currentThread();
                Thread cap = new Thread(new Runnable() { @Override public void run() {
                    try { Thread.sleep(30000); stop(); } catch (InterruptedException ignored) { }
                } }, "alarm-cap");
                cap.start();
                try { playFile(alarmFile().getAbsolutePath()); } finally { cap.interrupt(); }
                return;
            }
            int rate = 22050;
            short[] p = "digital".equals(m) ? digitalPcm(rate) : "bell".equals(m) ? bellPcm(rate) : "soft".equals(m) ? softPcm(rate) : chimePcm(rate);
            playPcm(p, rate, halt);
        } catch (Exception e) { L.e("Không phát được âm báo thức", e); chime(); }
    }

    /** Lưu file âm báo thức tải lên (mp3, m4a, wav…): kiểm tra phát được rồi mới nhận. Trả về độ dài (giây). */
    double saveAlarmFile(File src) throws Exception {
        MediaPlayer mp = new MediaPlayer();
        int ms;
        try { mp.setDataSource(src.getAbsolutePath()); mp.prepare(); ms = mp.getDuration(); }
        finally { try { mp.release(); } catch (Exception ignored) { } }
        File dst = alarmFile();
        dst.delete();
        if (!src.renameTo(dst)) throw new Exception("Không lưu được file");
        return Math.max(0, ms) / 1000.0;
    }

    /** Phát tiếng chuông, chờ phát xong. */
    public void chime() {
        try { playPcm(chimePcm(22050), 22050); }
        catch (Exception e) { L.e("Không phát được tiếng chuông", e); }
    }

    public void beep(boolean high) {
        int rate = 22050, ms = 120;
        int n = rate * ms / 1000;
        short[] s = new short[n];
        double f = high ? 1046 : 660;
        for (int i = 0; i < n; i++) {
            double env = Math.min(1.0, Math.min(i, n - i) / (rate * 0.01));
            s[i] = (short) (Math.sin(2 * Math.PI * f * i / rate) * 9000 * env);
        }
        AudioTrack t = null;
        try {
            // Kiểu luồng (MODE_STREAM) chạy trên mọi máy; kiểu tĩnh có máy không hỗ trợ
            int min = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
            t = new AudioTrack(AudioManager.STREAM_MUSIC, rate, AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, Math.max(min, n * 2), AudioTrack.MODE_STREAM);
            t.play();
            t.write(s, 0, n);
            Thread.sleep(ms + 80);
            t.stop();
        } catch (Exception e) {
            L.e("Không phát được tiếng bíp", e);
        } finally {
            if (t != null) t.release();
        }
    }
}
