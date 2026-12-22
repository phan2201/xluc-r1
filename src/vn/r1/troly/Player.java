package vn.r1.troly;

import android.content.Context;
import android.media.AudioManager;
import java.util.ArrayList;
import java.util.List;

/**
 * Phát nhạc có danh sách chờ: phát, tạm dừng / tiếp tục, bài trước / bài sau, nhảy tới bài bất kỳ, thêm bài.
 * Tự giảm tiếng khi trợ lý nói. Xin quyền phát âm thanh (audio focus) để app nhạc khác đang phát tự dừng.
 */
public final class Player {
    private final Music music;
    private AudioManager am;
    private AudioEngine engine = new MpEngine();
    private volatile float speed = 1f;
    private List<Music.Item> queue = new ArrayList<>();
    private int idx = 0;
    private int gen = 0;                       // tăng mỗi lần đổi bài: bỏ qua sự kiện của bài cũ
    private volatile String title = "";
    private volatile boolean playing = false, paused = false, ducked = false;
    /** Nghe ngẫu nhiên; lặp lại: 0 tắt, 1 cả danh sách, 2 một bài. */
    volatile boolean shuffle = false;
    volatile int repeat = 0;
    private final java.util.Random rnd = new java.util.Random();
    private final java.util.ArrayDeque<Integer> history = new java.util.ArrayDeque<>();   // để "bài trước" khi ngẫu nhiên
    private final AudioManager.OnAudioFocusChangeListener focus = new AudioManager.OnAudioFocusChangeListener() {
        @Override public void onAudioFocusChange(int change) { /* không tranh lại: chỉ cần app khác dừng khi ta phát */ }
    };

    /** Hỏi chỗ bắt đầu khi mở một bài (nghe tiếp podcast / truyện đang nghe dở). */
    public interface StartAt { long at(Music.Item it); }
    private volatile StartAt startAt;
    void setStartAt(StartAt s) { startAt = s; }

    public Player(Music music) { this.music = music; engine.setCallbacks(callbacks); }

    void setAudioManager(AudioManager am) { this.am = am; }

    /** Chọn bộ phát: ExoPlayer, không được thì MediaPlayer của Android. */
    void initEngine(Context ctx) {
        AudioEngine e = null;
        if (!"mp".equals(System.getProperty("r1.engine"))) {
            try { e = new ExoEngine(ctx); }
            catch (Throwable t) { L.i("Không dùng được ExoPlayer, dùng trình phát của Android: " + t); }
        }
        if (e == null) e = new MpEngine();
        synchronized (this) { engine = e; }
        e.setCallbacks(callbacks);
        Music.fmp4Ok = e instanceof ExoEngine;           // ExoPlayer mở thẳng M4A chia đoạn của YouTube (tua được)
        L.i("Trình phát nhạc: " + e.name());
    }

    String engineName() { return engine.name(); }

    private final AudioEngine.Callbacks callbacks = new AudioEngine.Callbacks() {
        @Override public void onReady(int token) {
            String t;
            synchronized (Player.this) {
                if (token != gen) return;
                engine.setVolume(ducked ? 0.15f : 1f);
                if (speed != 1f) engine.setSpeed(speed);
                requestFocus();
                playing = true;
                paused = false;
                t = title;
                StartAt sa = startAt;
                if (sa != null && idx >= 0 && idx < queue.size()) {
                    try {
                        long at = sa.at(queue.get(idx));
                        if (at > 0) { engine.seek(at); L.i("Nghe tiếp từ " + at / 60000 + " phút " + at / 1000 % 60 + " giây"); }
                    } catch (Throwable e) { L.e("Nghe tiếp", e); }
                }
            }
            L.i("Đang phát: " + t);
        }
        @Override public void onEnd(int token) {
            synchronized (Player.this) { if (token == gen) { playing = false; advance(true); } }
        }
        @Override public void onError(int token, String msg) {
            synchronized (Player.this) {
                if (token != gen) return;
                L.i("Lỗi phát nhạc " + msg + ": " + title);
                playing = false;
                next();
            }
        }
    };

    /** Tìm và phát (chặn tới khi có link bài đầu). Trả về tên bài. */
    public String playInput(String input) throws Exception {
        List<Music.Item> items = music.resolve(input);
        synchronized (this) {
            queue = new ArrayList<>(items);
            idx = 0;
            start(items.get(0));
        }
        return items.get(0).title + (items.size() > 1 ? " (+" + (items.size() - 1) + " bài tiếp theo)" : "");
    }

    /** Phát danh sách đã có (từ kết quả tìm trên trang điều khiển), bắt đầu ở bài thứ `from`. */
    public void playList(List<Music.Item> items, int from) {
        if (items.isEmpty()) return;
        synchronized (this) {
            queue = new ArrayList<>(items);
            idx = Math.max(0, Math.min(from, items.size() - 1)) - 1;
        }
        next();
    }

    /** Thêm vào cuối danh sách chờ; đang không phát gì thì phát luôn. */
    public synchronized int enqueue(Music.Item it) {
        boolean idle = queue.isEmpty() || (!playing && !paused && title.isEmpty());
        queue.add(it);
        if (idle) { idx = queue.size() - 2; next(); }
        return queue.size() - 1 - idx;
    }

    /** Phát link có sẵn (giữ cho tương thích). */
    public void play(String url) {
        try { playInput(url); } catch (Exception e) { L.e("Không phát được", e); }
    }

    /** Bài sau (người dùng bấm): theo chế độ ngẫu nhiên / lặp cả danh sách. */
    public synchronized void next() { advance(false); }

    /** Chọn bài kế tiếp. auto = hết bài tự chuyển (khi đó lặp một bài thì phát lại bài này). */
    synchronized void advance(boolean auto) {
        if (auto && idx >= 0 && idx < queue.size() && queue.get(idx).cast) { stop(); return; }
        if (auto && repeat == 2 && idx >= 0 && idx < queue.size()) { jumpTo(idx); return; }
        int n = queue.size();
        int to = nextIndex(idx, n, shuffle, repeat, rnd);
        if (to >= 0 && to != idx) { history.push(idx); while (history.size() > 50) history.removeLast(); }
        jumpTo(to < 0 ? n : to);
    }

    /** Bài kế tiếp: -1 nếu hết danh sách (không lặp). */
    static int nextIndex(int idx, int n, boolean shuffle, int repeat, java.util.Random rnd) {
        if (n <= 0) return -1;
        if (shuffle && n > 1) { int r = rnd.nextInt(n - 1); return r >= idx ? r + 1 : r; }   // bài khác bài đang phát
        if (idx + 1 < n) return idx + 1;
        return repeat == 1 || (shuffle && n == 1 && repeat > 0) ? 0 : -1;
    }

    /** Bài trước; đang phát quá 5 giây thì phát lại từ đầu bài hiện tại. */
    public synchronized void prev() {
        if (position() > 5000 || queue.isEmpty()) { jumpTo(Math.max(0, idx)); return; }
        if (shuffle && !history.isEmpty()) { jumpTo(history.pop()); return; }
        if (idx <= 0) jumpTo(repeat == 1 && !queue.isEmpty() ? queue.size() - 1 : 0);
        else jumpTo(idx - 1);
    }

    public synchronized void jumpTo(int i) {
        if (i >= queue.size() || i < 0) { L.i("Hết danh sách phát"); stop(); return; }
        idx = i;
        final Music.Item it = queue.get(idx);
        final int myGen = ++gen;
        stopPlayer();
        title = it.title;
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    it.url = music.resolveOne(it);
                    synchronized (Player.this) { if (myGen == gen) start(it); }
                } catch (Throwable e) {
                    L.e("Không lấy được bài: " + it.title, e);
                    synchronized (Player.this) { if (myGen == gen) next(); }
                }
            }
        }, "music-next").start();
    }

    /** Tạm dừng / tiếp tục. Trả về true nếu đang phát sau khi bấm. */
    public synchronized boolean togglePause() {
        if (playing) { engine.pause(); playing = false; paused = true; }
        else if (paused) { requestFocus(); engine.resume(); playing = true; paused = false; }
        return playing;
    }

    /** Tua tới ms (bài có thời lượng). */
    public synchronized void seek(long ms) { if (playing || paused) engine.seek(ms); }

    /** Tốc độ phát 0,5–2; false nếu bộ phát hiện tại không đổi được (MediaPlayer của Android 5.1). */
    public synchronized boolean setSpeed(float s) {
        speed = Math.max(0.5f, Math.min(2f, s));
        return engine.setSpeed(speed);
    }

    public float speed() { return speed; }

    private void start(final Music.Item it) {
        stopPlayer();
        final int myGen = ++gen;
        title = it.title;
        engine.open(myGen, it.url);
    }

    private void requestFocus() {
        try { if (am != null) am.requestAudioFocus(focus, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN); }
        catch (Exception ignored) { }
    }

    private void stopPlayer() {
        playing = false;
        paused = false;
        engine.stop();
        WebServer.closeRelays();                // trình phát cũ có thể bỏ kết nối mà không đóng
    }

    public synchronized void stop() {
        gen++;
        stopPlayer();
        queue = new ArrayList<>();
        idx = 0;
        title = "";
        history.clear();
        try { if (am != null) am.abandonAudioFocus(focus); } catch (Exception ignored) { }
    }

    public synchronized void duck(boolean on) {
        ducked = on;
        if (playing) engine.setVolume(on ? 0.15f : 1f);
    }

    public boolean isPlaying() { return playing; }
    public boolean isPaused() { return paused; }
    public String title() { return title; }
    public synchronized int remaining() { return Math.max(0, queue.size() - idx - 1); }
    public String url() { return title; }
    public synchronized int index() { return idx; }

    /** Bài đang phát (null nếu không có). */
    public synchronized Music.Item current() { return title.isEmpty() || idx < 0 || idx >= queue.size() ? null : queue.get(idx); }

    public synchronized List<Music.Item> queue() { return new ArrayList<>(queue); }

    /** Vị trí đang phát (ms), 0 nếu không rõ. */
    public int position() { return playing || paused ? (int) engine.position() : 0; }

    /** Thời lượng (ms): của bộ phát, hoặc theo thông tin bài; 0 nếu không rõ (radio trực tiếp). */
    public synchronized int duration() {
        long d = playing || paused ? engine.duration() : 0;
        if (d <= 0) { Music.Item c = current(); if (c != null) d = c.dur * 1000L; }
        return (int) Math.max(0, d);
    }
}
