package vn.r1.troly;

import android.media.AudioFormat;
import android.media.AudioRecord;
import java.io.ByteArrayOutputStream;

/** Ghi âm từ mic + phát hiện tiếng nói theo năng lượng (VAD đơn giản). */
public final class Mic {
    private final Cfg cfg;
    public volatile int lastRate = 0;
    public volatile int lastLevel = 0;
    public volatile boolean abort = false;

    public Mic(Cfg cfg) { this.cfg = cfg; }

    private AudioRecord open() {
        int src = cfg.i("micSource");
        int[] rates = {cfg.i("sampleRate"), 16000, 48000, 44100};
        for (int rate : rates) {
            try {
                int min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
                if (min <= 0) continue;
                AudioRecord ar = new AudioRecord(src, rate, AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT, Math.max(min * 4, rate));
                if (ar.getState() == AudioRecord.STATE_INITIALIZED) { lastRate = rate; return ar; }
                ar.release();
            } catch (Exception e) {
                L.e("Không mở được mic ở " + rate + "Hz", e);
            }
        }
        return null;
    }

    /** Mở mic ở đúng một tần số (dùng cho Xiaozhi/Opus). */
    public AudioRecord openAt(int rate) {
        try {
            int min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            if (min <= 0) return null;
            AudioRecord ar = new AudioRecord(cfg.i("micSource"), rate, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, Math.max(min * 4, rate));
            if (ar.getState() == AudioRecord.STATE_INITIALIZED) { lastRate = rate; return ar; }
            ar.release();
        } catch (Exception e) { L.e("Không mở được mic ở " + rate + "Hz", e); }
        return null;
    }

    static int rms(short[] b, int n) {
        long sum = 0;
        for (int i = 0; i < n; i++) sum += (long) b[i] * b[i];
        return n == 0 ? 0 : (int) Math.sqrt(sum / (double) n);
    }

    /**
     * Chờ người nói rồi ghi đến khi im lặng.
     * @return WAV, hoặc null nếu không có tiếng nói trong startTimeoutMs.
     */
    public synchronized byte[] recordUtterance(int startTimeoutMs, int silenceMs, int maxMs) {
        AudioRecord ar = open();
        if (ar == null) { L.i("Không mở được mic"); return null; }
        int rate = lastRate;
        int frame = rate * 30 / 1000;               // khung 30 ms
        short[] buf = new short[frame];
        ByteArrayOutputStream pcm = new ByteArrayOutputStream();
        java.util.ArrayDeque<byte[]> pre = new java.util.ArrayDeque<>();  // giữ ~300 ms trước khi nói
        int vadMin = cfg.i("vadMin");
        double noise = -1;
        int speechRun = 0, silent = 0, elapsed = 0, spoken = 0;
        boolean started = false;
        try {
            ar.startRecording();
            while (!abort) {
                int n = ar.read(buf, 0, frame);
                if (n <= 0) { L.i("Mic trả về " + n); break; }
                elapsed += 30;
                int lv = rms(buf, n);
                lastLevel = lv;
                byte[] bytes = toBytes(buf, n);
                if (elapsed <= 90) continue;                         // bỏ tiếng "bụp" lúc mở mic
                if (noise < 0) noise = Math.min(lv, vadMin);   // người dùng có thể nói ngay sau tiếng bíp
                double thr = Math.max(vadMin, noise * 2.5);
                boolean speech = lv > thr;
                if (!started) {
                    noise = noise * 0.95 + lv * 0.05;                 // nền ồn thay đổi chậm
                    pre.addLast(bytes);
                    if (pre.size() > 10) pre.removeFirst();
                    speechRun = speech ? speechRun + 1 : 0;
                    if (speechRun >= 3) {
                        started = true;
                        for (byte[] p : pre) pcm.write(p, 0, p.length);
                        pre.clear();
                    } else if (elapsed > startTimeoutMs) {
                        return null;
                    }
                } else {
                    pcm.write(bytes, 0, bytes.length);
                    spoken += 30;
                    silent = speech ? 0 : silent + 30;
                    if (silent >= silenceMs || spoken >= maxMs) break;
                }
            }
        } catch (Exception e) {
            L.e("Lỗi ghi âm", e);
            return null;
        } finally {
            try { ar.stop(); } catch (Exception ignored) { }
            ar.release();
        }
        if (!started || abort || spoken < 300) return null;
        return wav(pcm.toByteArray(), rate);
    }

    /** Ghi cố định ms mili-giây (để kiểm tra mic). Trả về {wav, mức trung bình, mức cao nhất}. */
    public synchronized Object[] recordFixed(int ms) {
        AudioRecord ar = open();
        if (ar == null) return null;
        int rate = lastRate, frame = rate * 30 / 1000;
        short[] buf = new short[frame];
        ByteArrayOutputStream pcm = new ByteArrayOutputStream();
        long sum = 0; int cnt = 0, max = 0;
        try {
            ar.startRecording();
            for (int t = 0; t < ms; t += 30) {
                int n = ar.read(buf, 0, frame);
                if (n <= 0) break;
                int lv = rms(buf, n);
                if (t > 90) { sum += lv; cnt++; max = Math.max(max, lv); }
                byte[] b = toBytes(buf, n);
                pcm.write(b, 0, b.length);
            }
        } finally {
            try { ar.stop(); } catch (Exception ignored) { }
            ar.release();
        }
        return new Object[]{wav(pcm.toByteArray(), rate), cnt == 0 ? 0 : (int) (sum / cnt), max};
    }

    private static byte[] toBytes(short[] s, int n) {
        byte[] b = new byte[n * 2];
        for (int i = 0; i < n; i++) { b[2 * i] = (byte) s[i]; b[2 * i + 1] = (byte) (s[i] >> 8); }
        return b;
    }

    public static byte[] wav(byte[] pcm, int rate) {
        byte[] h = new byte[44];
        int len = pcm.length;
        put(h, 0, "RIFF"); le32(h, 4, 36 + len); put(h, 8, "WAVE"); put(h, 12, "fmt ");
        le32(h, 16, 16); le16(h, 20, 1); le16(h, 22, 1); le32(h, 24, rate); le32(h, 28, rate * 2);
        le16(h, 32, 2); le16(h, 34, 16); put(h, 36, "data"); le32(h, 40, len);
        byte[] out = new byte[44 + len];
        System.arraycopy(h, 0, out, 0, 44);
        System.arraycopy(pcm, 0, out, 44, len);
        return out;
    }
    private static void put(byte[] b, int o, String s) { for (int i = 0; i < 4; i++) b[o + i] = (byte) s.charAt(i); }
    private static void le32(byte[] b, int o, int v) { for (int i = 0; i < 4; i++) b[o + i] = (byte) (v >> (8 * i)); }
    private static void le16(byte[] b, int o, int v) { b[o] = (byte) v; b[o + 1] = (byte) (v >> 8); }
}
