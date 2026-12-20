package vn.r1.troly;

import android.media.AudioManager;
import android.media.MediaPlayer;
import java.util.ArrayList;
import java.util.List;

/** Phát nhạc (link trực tiếp, YouTube, Zing MP3, tên bài) có danh sách phát. Tự giảm tiếng khi trợ lý nói. */
public final class Player {
    private final Music music;
    private MediaPlayer mp;
    private List<Music.Item> queue = new ArrayList<>();
    private int idx = 0;
    private int gen = 0;                       // tăng mỗi lần đổi bài: bỏ qua sự kiện của bài cũ
    private volatile String title = "";
    private volatile boolean playing = false;
    private volatile boolean ducked = false;

    public Player(Music music) { this.music = music; }

    /** Tìm và phát (chặn tới khi có link bài đầu). Trả về tên bài. */
    public String playInput(String input) throws Exception {
        List<Music.Item> items = music.resolve(input);
        synchronized (this) {
            queue = items;
            idx = 0;
            start(items.get(0));
        }
        return items.get(0).title + (items.size() > 1 ? " (+" + (items.size() - 1) + " bài tiếp theo)" : "");
    }

    /** Phát link có sẵn (giữ cho tương thích). */
    public void play(String url) {
        try { playInput(url); } catch (Exception e) { L.e("Không phát được", e); }
    }

    public synchronized void next() {
        if (idx + 1 >= queue.size()) { L.i("Hết danh sách phát"); stop(); return; }
        idx++;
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

    private void start(final Music.Item it) {
        stopPlayer();
        final int myGen = ++gen;
        title = it.title;
        mp = new MediaPlayer();
        try {
            mp.setAudioStreamType(AudioManager.STREAM_MUSIC);
            mp.setDataSource(it.url);
            mp.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                @Override public void onPrepared(MediaPlayer m) {
                    synchronized (Player.this) {
                        if (myGen != gen) return;
                        if (ducked) m.setVolume(0.15f, 0.15f);
                        m.start();
                        playing = true;
                    }
                    L.i("Đang phát: " + it.title);
                }
            });
            mp.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                @Override public void onCompletion(MediaPlayer m) {
                    synchronized (Player.this) { if (myGen == gen) { playing = false; next(); } }
                }
            });
            mp.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                @Override public boolean onError(MediaPlayer m, int w, int e) {
                    L.i("Lỗi phát nhạc (" + w + "," + e + "): " + it.title);
                    synchronized (Player.this) { if (myGen == gen) { playing = false; next(); } }
                    return true;
                }
            });
            mp.prepareAsync();
        } catch (Exception e) {
            L.e("Không mở được link nhạc", e);
            stopPlayer();
        }
    }

    private void stopPlayer() {
        playing = false;
        if (mp != null) {
            try { mp.stop(); } catch (Exception ignored) { }
            try { mp.release(); } catch (Exception ignored) { }
            mp = null;
        }
        WebServer.closeRelays();                // trình phát cũ có thể bỏ kết nối mà không đóng
    }

    public synchronized void stop() {
        gen++;
        stopPlayer();
        queue = new ArrayList<>();
        idx = 0;
        title = "";
    }

    public synchronized void duck(boolean on) {
        ducked = on;
        if (mp != null && playing) {
            float v = on ? 0.15f : 1f;
            try { mp.setVolume(v, v); } catch (Exception ignored) { }
        }
    }

    public boolean isPlaying() { return playing; }
    public String title() { return title; }
    public synchronized int remaining() { return Math.max(0, queue.size() - idx - 1); }
    public String url() { return title; }
}
