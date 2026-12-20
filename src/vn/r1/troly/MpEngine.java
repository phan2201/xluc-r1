package vn.r1.troly;

import android.media.AudioManager;
import android.media.MediaPlayer;

/** Dự phòng: MediaPlayer có sẵn của Android 5.1 (không đổi được tốc độ, không mở được M4A chia đoạn). */
final class MpEngine implements AudioEngine {
    private MediaPlayer mp;
    private volatile Callbacks cb;
    private volatile boolean prepared;

    @Override public void setCallbacks(Callbacks c) { cb = c; }

    @Override public synchronized void open(final int token, String url) {
        release();
        mp = new MediaPlayer();
        prepared = false;
        try {
            mp.setAudioStreamType(AudioManager.STREAM_MUSIC);
            mp.setDataSource(url);
            mp.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                @Override public void onPrepared(MediaPlayer m) { prepared = true; m.start(); Callbacks c = cb; if (c != null) c.onReady(token); }
            });
            mp.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                @Override public void onCompletion(MediaPlayer m) { Callbacks c = cb; if (c != null) c.onEnd(token); }
            });
            mp.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                @Override public boolean onError(MediaPlayer m, int w, int e) { Callbacks c = cb; if (c != null) c.onError(token, "(" + w + "," + e + ")"); return true; }
            });
            mp.prepareAsync();
        } catch (Exception e) {
            Callbacks c = cb;
            release();
            if (c != null) c.onError(token, String.valueOf(e));
        }
    }

    private void release() {
        if (mp != null) {
            try { mp.stop(); } catch (Exception ignored) { }
            try { mp.release(); } catch (Exception ignored) { }
            mp = null;
        }
        prepared = false;
    }

    @Override public synchronized void pause() { try { if (mp != null && prepared) mp.pause(); } catch (Exception ignored) { } }
    @Override public synchronized void resume() { try { if (mp != null && prepared) mp.start(); } catch (Exception ignored) { } }
    @Override public synchronized void stop() { release(); }
    @Override public synchronized void seek(long ms) { try { if (mp != null && prepared) mp.seekTo((int) ms); } catch (Exception ignored) { } }
    @Override public boolean setSpeed(float s) { return s == 1f; }
    @Override public synchronized void setVolume(float v) { try { if (mp != null) mp.setVolume(v, v); } catch (Exception ignored) { } }
    @Override public synchronized long position() { try { return mp != null && prepared ? Math.max(0, mp.getCurrentPosition()) : 0; } catch (Exception e) { return 0; } }
    @Override public synchronized long duration() { try { return mp != null && prepared ? Math.max(0, mp.getDuration()) : 0; } catch (Exception e) { return 0; } }
    @Override public String name() { return "MediaPlayer"; }
}
