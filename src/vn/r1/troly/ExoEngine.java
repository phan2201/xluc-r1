package vn.r1.troly;

import android.content.Context;
import android.os.Handler;
import android.os.HandlerThread;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.PlaybackParameters;
import androidx.media3.common.Player;
import androidx.media3.datasource.DefaultDataSource;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Phát bằng ExoPlayer (Media3 1.8.1, bản cuối hỗ trợ Android 5): đổi tốc độ phát (giữ cao độ), tua,
 * mở thẳng M4A chia đoạn của YouTube, HLS (radio VOV). Chạy trên một luồng riêng có Looper; mọi lệnh gửi vào luồng đó.
 */
final class ExoEngine implements AudioEngine {
    private final HandlerThread thread = new HandlerThread("exo");
    private final Handler h;
    private ExoPlayer p;
    private volatile Callbacks cb;
    private volatile int token;
    private volatile long pos, dur;
    private boolean readyFired;

    ExoEngine(final Context ctx) throws Exception {
        thread.start();
        h = new Handler(thread.getLooper());
        final Throwable[] err = {null};
        final CountDownLatch done = new CountDownLatch(1);
        h.post(new Runnable() { @Override public void run() {
            try { build(ctx); } catch (Throwable e) { err[0] = e; }
            done.countDown();
        } });
        if (!done.await(15, TimeUnit.SECONDS)) { thread.quit(); throw new Exception("ExoPlayer khởi tạo quá lâu"); }
        if (err[0] != null) { thread.quit(); throw new Exception("ExoPlayer lỗi: " + err[0]); }
        h.post(tick);
    }

    private void build(Context ctx) {
        DefaultHttpDataSource.Factory http = new DefaultHttpDataSource.Factory()
                .setUserAgent("Mozilla/5.0 (Linux; Android 5.1.1) XLUC-R1")
                .setAllowCrossProtocolRedirects(true).setConnectTimeoutMs(15000).setReadTimeoutMs(30000);
        p = new ExoPlayer.Builder(ctx)
                .setLooper(thread.getLooper())
                .setMediaSourceFactory(new DefaultMediaSourceFactory(new DefaultDataSource.Factory(ctx, http)))
                .setAudioAttributes(new AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), false)   // app tự xin audio focus
                .build();
        p.addListener(new Player.Listener() {
            @Override public void onPlaybackStateChanged(int state) {
                Callbacks c = cb;
                if (c == null) return;
                if (state == Player.STATE_READY && !readyFired) { readyFired = true; c.onReady(token); }
                else if (state == Player.STATE_ENDED) c.onEnd(token);
            }
            @Override public void onPlayerError(PlaybackException e) {
                Callbacks c = cb;
                if (c != null) c.onError(token, e.getErrorCodeName() + (e.getMessage() != null ? ": " + e.getMessage() : ""));
            }
        });
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (p != null) {
                pos = Math.max(0, p.getCurrentPosition());
                long d = p.getDuration();
                dur = d == C.TIME_UNSET || d < 0 || p.isCurrentMediaItemLive() ? 0 : d;
            }
            h.postDelayed(this, 400);
        }
    };

    private void post(Runnable r) { h.post(r); }

    @Override public void setCallbacks(Callbacks c) { cb = c; }

    @Override public void open(final int t, final String url) {
        token = t;
        pos = 0;
        dur = 0;
        post(new Runnable() { @Override public void run() {
            readyFired = false;
            p.setMediaItem(MediaItem.fromUri(url));
            p.prepare();
            p.setPlayWhenReady(true);
        } });
    }

    @Override public void pause() { post(new Runnable() { @Override public void run() { p.setPlayWhenReady(false); } }); }
    @Override public void resume() { post(new Runnable() { @Override public void run() { p.setPlayWhenReady(true); } }); }

    @Override public void stop() {
        token = -1;
        pos = 0;
        dur = 0;
        post(new Runnable() { @Override public void run() { p.stop(); p.clearMediaItems(); } });
    }

    @Override public void seek(final long ms) {
        pos = Math.max(0, ms);
        post(new Runnable() { @Override public void run() { p.seekTo(Math.max(0, ms)); } });
    }

    @Override public boolean setSpeed(final float s) {
        post(new Runnable() { @Override public void run() { p.setPlaybackParameters(new PlaybackParameters(s)); } });
        return true;
    }

    @Override public void setVolume(final float v) { post(new Runnable() { @Override public void run() { p.setVolume(v); } }); }
    @Override public long position() { return pos; }
    @Override public long duration() { return dur; }
    @Override public String name() { return "ExoPlayer"; }
}
