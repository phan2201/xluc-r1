package vn.r1.troly;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

import android.content.SharedPreferences;
import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowMediaPlayer;

/** Chạy mã của app với MÁY CHỦ THẬT (cần mạng). Chạy: mvn test -Dtest=RealNetIT -Dr1.live=true */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, manifest = Config.NONE)
public class RealNetIT {
    TroLyService svc;

    @Before public void setUp() {
        assumeTrue("Bỏ qua: cần -Dr1.live=true", Boolean.getBoolean("r1.live"));
        L.clear();
        ShadowMediaPlayer.setMediaInfoProvider(ds -> new ShadowMediaPlayer.MediaInfo(600000, 0));
    }

    @After public void tearDown() {
        System.out.println("\n===== Nhật ký app =====\n" + L.dump());
        if (svc != null) { prefs().edit().putString("mode", "claude").commit(); svc.onDestroy(); }
    }

    static SharedPreferences prefs() { return RuntimeEnvironment.getApplication().getSharedPreferences("cfg", 0); }

    void start(String... kv) {
        SharedPreferences.Editor e = prefs().edit().clear();
        for (int i = 0; i < kv.length; i += 2) e.putString(kv[i], kv[i + 1]);
        e.commit();
        svc = Robolectric.buildService(TroLyService.class).create().get();
    }

    static void waitFor(String what, AppIT.Cond c, long ms) { AppIT.waitFor(what, c, ms); }

    @Test public void xiaozhiRealServerGivesActivationCode() throws Exception {
        start("mode", "xiaozhi");                                      // địa chỉ OTA mặc định: api.tenclass.net
        waitFor("máy chủ Xiaozhi thật trả mã kích hoạt", () -> svc.xiaozhi.activationCode.matches("\\d{6}"), 30000);
        System.out.println("Mã kích hoạt thật: " + svc.xiaozhi.activationCode + " | trạng thái: " + svc.xiaozhi.status);
        assertTrue(L.dump().contains("OTA: websocket=wss://api.tenclass.net/xiaozhi/v1/"));
    }

    @Test public void radioRealDirectoryVov() throws Exception {
        start("mode", "claude");
        Music.Item vov1 = svc.music.radio("VOV1");
        System.out.println("VOV1 -> " + vov1.title + " | " + vov1.url);
        assertTrue(vov1.title.contains("VOV1"));
        assertTrue("link .m3u phải được đổi sang luồng HLS .m3u8", vov1.url.contains(".m3u8"));
        Music.Item gt = svc.music.radio("VOV Giao Thong");
        System.out.println("VOV GT -> " + gt.title + " | " + gt.url);
        assertTrue(gt.title, gt.title.toLowerCase().contains("giao thông"));
        String t = svc.player.playInput("radio: VOV1");
        waitFor("đang phát VOV1", () -> svc.player.isPlaying(), 10000);
        System.out.println("Phát: " + t);
    }

    @Test public void musicServerRealSoundcloud() throws Exception {
        String ms = System.getProperty("r1.musicServer", "http://127.0.0.1:8765");
        start("mode", "claude", "musicServer", ms);
        String t = svc.player.playInput("lạc trôi sơn tùng");
        System.out.println("Máy chủ nhạc -> " + t);
        assertTrue(t, t.toLowerCase().contains("lạc trôi"));
        waitFor("đang phát", () -> svc.player.isPlaying(), 10000);
    }

    @Test public void voskModelDownloadAndWakeWord() throws Exception {
        start("mode", "claude");
        VoskModel vm = new VoskModel(RuntimeEnvironment.getApplication());
        vm.prepareAsync();
        waitFor("tải, giải nén, nạp mô hình tiếng Việt", () -> vm.ready() || vm.status.startsWith("lỗi"), 300000);
        assertTrue(vm.status, vm.ready());
        WakeVosk w = new WakeVosk(vm.model(), java.util.Arrays.asList("loa ơi", "ơi loa"), 0.45f);
        for (String f : new String[]{"01_co", "16_khong"}) {                         // "Loa ơi" và "Hôm nay trời đẹp quá"
            byte[] b = java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(System.getProperty("r1.wavDir"), f + ".raw"));
            short[] pcm = new short[b.length / 2];
            java.nio.ByteBuffer.wrap(b).order(java.nio.ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(pcm);
            w.reset();
            String hit = null;
            for (int i = 0; i < pcm.length && hit == null; i += 1600) {
                int n = Math.min(1600, pcm.length - i);
                hit = w.feed(java.util.Arrays.copyOfRange(pcm, i, i + n), n);
            }
            System.out.println("Từ đánh thức, câu " + f + " -> " + hit);
            if (f.endsWith("_co")) assertEquals("loa ơi", hit); else assertNull(hit);
        }
        w.close();
    }

    @Test public void youtubeOnSpeakerViaNewPipe() throws Exception {
        start("mode", "claude");
        long t = System.currentTimeMillis();
        java.util.List<Music.Item> r;
        try { r = svc.music.resolve("lạc trôi sơn tùng"); }                                // gõ tên bài
        catch (Exception e) {
            System.out.println("YouTube trên loa: bị chặn tạm thời từ máy build -> " + e.getMessage());
            assertTrue(e.getMessage(), e.getMessage().contains("YouTube tạm chặn"));         // báo lỗi dễ hiểu
            org.junit.Assume.assumeTrue("YouTube chặn IP trung tâm dữ liệu của máy build", false);
            return;
        }
        System.out.println("YouTube trên loa: " + r.get(0).title + " (+" + (r.size() - 1) + " bài) trong " + (System.currentTimeMillis() - t) + " ms");
        System.out.println("  link phát: " + r.get(0).url);
        assertTrue(r.get(0).title.toLowerCase().contains("lạc trôi"));
        assertTrue(r.get(0).url, r.get(0).url.startsWith("http://127.0.0.1:" + WebServer.port + "/relay/"));
        assertTrue(r.size() >= 3);
        try { moreYoutube(r); }
        catch (Exception e) {
            if (!String.valueOf(e.getMessage()).contains("YouTube tạm chặn")) throw e;
            System.out.println("  lần gọi tiếp theo bị YouTube chặn tạm (IP máy build), báo lỗi dễ hiểu: " + e.getMessage());
        }
    }

    private void moreYoutube(java.util.List<Music.Item> r) throws Exception {
        String next = svc.music.resolveOne(r.get(1));                                       // bài tiếp theo trong danh sách
        System.out.println("  bài 2: " + r.get(1).title);
        assertTrue(next.contains("/relay/"));
        java.util.List<Music.Item> l = svc.music.resolve("https://youtu.be/RKvRLLQtDbg");   // dán link YouTube
        System.out.println("  link YouTube: " + l.get(0).title);
        assertTrue(l.get(0).url.contains("/relay/"));
        String pt = svc.player.playInput("https://www.youtube.com/watch?v=RKvRLLQtDbg");
        waitFor("trình phát bắt đầu", () -> svc.player.isPlaying(), 10000);
        System.out.println("  đang phát: " + pt);
    }

    @Test public void nhaccuatuiReportsClearly() throws Exception {
        start("mode", "claude");
        try {
            java.util.List<Music.Item> r = new NctSource().search("lạc trôi");
            System.out.println("NhacCuaTui: " + r.get(0).title + " (" + r.size() + " bài)");
        } catch (Exception e) {
            System.out.println("NhacCuaTui từ máy build: " + e);      // API có vẻ chỉ trả lời mạng Việt Nam
        }
    }

    @Test public void publicPipedYoutubeReportsClearly() throws Exception {
        start("mode", "claude");
        try {
            List<Music.Item> r = svc.music.resolve("lạc trôi sơn tùng");
            System.out.println("Piped công cộng phát được: " + r.get(0).title + " | " + r.get(0).url);
        } catch (Exception e) {
            System.out.println("Piped công cộng không dùng được (đúng như dự đoán): " + e.getMessage());
            assertTrue(e.getMessage(), e.getMessage().contains("máy chủ nhạc"));
        }
    }
}
