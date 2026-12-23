package vn.r1.troly;

import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;

/** Nối máy nhận AirPlay (`Raop`) với loa: tiếng ra AudioTrack, tên loa trên mạng (`Mdns`), nút và trang web qua `Player.Cast`. */
final class AirPlay implements Raop.Host, Player.Cast {
    private final TroLyService svc;
    private final Raop raop;
    private final String name;
    private volatile boolean on = false;
    private volatile String problem = "", last = "";
    private int volBefore = -1, volSet = -1;

    AirPlay(TroLyService svc, String name) {
        this.svc = svc;
        this.name = clean(name);
        raop = new Raop(this, mac(svc.xiaozhi.deviceId()));
    }

    /** Mã loa: lấy từ địa chỉ MAC nhưng bật bit "tự đặt" để không trùng AirPlay sẵn có của loa gốc. */
    static byte[] mac(String id) {
        byte[] m = new byte[6];
        String h = id == null ? "" : id.replaceAll("[^0-9a-fA-F]", "");
        while (h.length() < 12) h += "5A";
        for (int i = 0; i < 6; i++) m[i] = (byte) Integer.parseInt(h.substring(2 * i, 2 * i + 2), 16);
        m[0] = (byte) (m[0] & 0xfe | 2);
        m[5] ^= 0x41;
        return m;
    }

    /** Nhãn mDNS tối đa 63 byte (kể cả mã loa), không có dấu chấm. */
    static String clean(String n) {
        n = n.replaceAll("[.\\p{Cntrl}]", " ").trim();
        if (n.isEmpty()) n = "XLUC R1";
        while (n.getBytes(java.nio.charset.Charset.forName("UTF-8")).length > 48) n = n.substring(0, n.length() - 1);
        return n.trim();
    }

    void start() {
        if (on) return;
        on = true;
        try {
            raop.start();
            svc.player.cast = this;
            L.i("AirPlay: iPhone / iPad / Mac cùng WiFi sẽ thấy loa tên “" + name + "” (cổng " + raop.port + ")");
        } catch (Exception e) { problem = "không mở được cổng: " + e.getMessage(); L.e("AirPlay", e); }
        advertise();
    }

    /** Báo tên loa lên mạng; gọi lại khi Mdns được tạo mới. */
    void advertise() {
        Mdns m = svc.mdns;
        if (m != null) m.publish("_raop._tcp.local", !on || raop.port == 0 ? null : new Mdns.Service(raop.id() + "@" + name, raop.port, Raop.txt()));
    }

    void stop() {
        on = false;
        advertise();
        raop.stop();
        if (svc.player.cast == this) svc.player.cast = null;
    }

    String info() {
        if (!on) return "Đang tắt";
        if (!problem.isEmpty()) return "Lỗi: " + problem;
        Raop.Session s = raop.session();
        if (raop.active() && s != null) return (raop.playing() ? "Đang phát từ " : "Đang nối với ") + s.client;
        return "Đang bật, tên “" + name + "”" + (last.isEmpty() ? "" : " · lần cuối: " + last);
    }

    byte[] art() { Raop.Session s = raop.session(); return s == null ? null : s.art; }
    String artType() { Raop.Session s = raop.session(); return s != null && s.artType.matches("image/[a-z]+") ? s.artType : "image/jpeg"; }

    /** Người dùng chỉnh âm lượng loa (nút, giọng nói, trang web): kéo luôn thanh trên điện thoại cho khớp. */
    void speakerVolume(final int pct) {
        if (!raop.active() || pct == volSet) return;
        volSet = pct;
        send(Raop.volumeCmd(pct));
    }

    private void send(final String cmd) {
        new Thread(new Runnable() { @Override public void run() {
            boolean ok = raop.remote(cmd);
            if (cmd.equals("pause")) {
                try { for (int i = 0; ok && i < 30 && raop.playing(); i++) Thread.sleep(100); } catch (InterruptedException e) { return; }
                if (raop.active() && (!ok || raop.playing())) { L.i("AirPlay: máy phát không nhận lệnh dừng, ngắt luôn"); raop.drop(); }
            } else if (!ok) L.i("AirPlay: máy phát không nhận lệnh " + cmd.replaceAll("=.*", ""));
        } }, "airplay-cmd").start();
    }

    // ------------------------------------------------------------------ Player.Cast

    @Override public boolean on() { return raop.active(); }
    @Override public boolean playing() { return raop.playing(); }
    @Override public Music.Item item() {
        Raop.Session s = raop.session();
        if (s == null) return new Music.Item("AirPlay", "airplay", "");
        long[] p = s.position();
        Music.Item it = new Music.Item(s.title.isEmpty() ? "AirPlay từ " + s.client : s.title, "airplay", "").meta(s.artist, s.art == null ? "" : "/airart?v=" + s.artVersion, p == null ? 0 : (int) (p[1] / 1000));
        it.cast = true;
        return it;
    }
    @Override public long position() { Raop.Session s = raop.session(); long[] p = s == null ? null : s.position(); return p == null ? 0 : p[1] > 0 ? Math.min(p[0], p[1]) : p[0]; }
    @Override public long duration() { Raop.Session s = raop.session(); long[] p = s == null ? null : s.position(); return p == null ? 0 : p[1]; }
    @Override public void cmd(String c) {
        Raop.Session s = raop.session();
        if (s != null && s.player != null) s.player.hold(c.equals("pause"));
        send(c);
    }
    @Override public void drop() { raop.bye(); }

    // ------------------------------------------------------------------ Raop.Host

    @Override public String name() { return name; }
    @Override public boolean allowed() { return on && !svc.ringAlarm(); }
    @Override public void begin(String client) {
        last = client;
        if (volBefore < 0) volBefore = svc.getVolume();
        volSet = -1;
        svc.castBegin();
    }
    @Override public void end() {
        // điện thoại để nhỏ rồi ngắt: trả âm lượng cũ, kẻo gọi trợ lý không nghe thấy gì
        if (volBefore >= 0 && volSet >= 0 && Math.abs(svc.getVolume() - volSet) <= 7) svc.rawVolume(volBefore);
        volBefore = -1;
    }
    @Override public int volume() { return svc.getVolume(); }
    @Override public void volume(int pct) { if (svc.ringAlarm()) return; volSet = pct; svc.rawVolume(pct); volSet = svc.getVolume(); }
    @Override public void changed() { }
    @Override public void say(String log) { L.i(log); }
    @Override public int dacpPort(String id) { Mdns m = svc.mdns; return m == null ? -1 : m.dacpPort(id); }
    @Override public void dacpGone(String id) { Mdns m = svc.mdns; if (m != null) m.forget(id); }
    @Override public double duck() { return svc.player.ducked() ? 0.15 : 1; }
    @Override public Raop.Sink sink(int rate, int lead) { return new Out(rate, lead); }

    /** AudioTrack: biết chính xác còn bao nhiêu khung chưa ra loa nhờ vị trí đầu phát. */
    private static final class Out implements Raop.Sink {
        private final int rate, size;
        private AudioTrack t;
        private long written = 0;
        private int extra = 0;
        private float gain = 1;

        Out(int rate, int lead) {
            this.rate = rate;
            int min = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT);
            size = Math.max(min, lead * 4);
            open();
        }

        private void open() {
            t = new AudioTrack(AudioManager.STREAM_MUSIC, rate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT, size, AudioTrack.MODE_STREAM);
            if (t.getState() != AudioTrack.STATE_INITIALIZED) { t.release(); throw new IllegalStateException("không mở được loa"); }
            t.setStereoVolume(gain, gain);
            written = 0;
            try {                                                    // độ trễ của phần cứng (không kể bộ đệm này)
                int ms = (Integer) AudioTrack.class.getMethod("getLatency").invoke(t) - size / 4 * 1000 / rate;
                extra = Math.max(0, Math.min(250, ms)) * rate / 1000;
            } catch (Throwable e) { extra = 0; }
            t.play();
        }

        @Override public void write(short[] p, int frames) throws Exception {
            for (int at = 0, n = frames * 2; at < n; ) {
                int w = t.write(p, at, n - at);
                if (w < 0) throw new Exception("AudioTrack " + w);
                if (w == 0) Thread.sleep(5);
                at += w;
            }
            written += frames;
        }
        @Override public long pending() { return Math.max(0, written - (t.getPlaybackHeadPosition() & 0xffffffffL)) + extra; }
        @Override public void gain(double g) { if ((float) g != gain) { gain = (float) g; t.setStereoVolume(gain, gain); } }
        /** Mở lại thay vì flush(): vị trí đầu phát sau flush() khác nhau giữa các bản Android. */
        @Override public void flush() { close(); open(); }
        @Override public void close() { try { t.pause(); t.flush(); } catch (Exception ignored) { } t.release(); }
    }
}
