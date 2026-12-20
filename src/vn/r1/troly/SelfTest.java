package vn.r1.troly;

import java.util.List;
import org.schabi.newpipe.extractor.NewPipe;
import org.schabi.newpipe.extractor.localization.ContentCountry;
import org.schabi.newpipe.extractor.localization.Localization;
import org.schabi.newpipe.extractor.services.youtube.YoutubeJavaScriptPlayerManager;
import org.schabi.newpipe.extractor.utils.Utils;

/**
 * Tự kiểm tra phần YouTube trên chính Android của loa, không cần giao diện:
 *   adb shell dalvikvm -cp /data/app/vn.r1.troly-1/base.apk vn.r1.troly.SelfTest
 * Chạy đủ các bước thư viện YouTube dùng: mã hóa link, tải mã JavaScript của YouTube,
 * giải mã chữ ký và tham số chống bóp tốc độ bằng Rhino, tìm bài. Lỗi nào cũng in ra, không dừng giữa chừng.
 */
public final class SelfTest {
    public static void main(String[] a) {
        if (a.length == 2 && a[0].equals("get")) { get(a[1]); return; }
        int fail = 0;
        Tls.install();
        NewPipe.init(new NpDownloader(), new Localization("vi", "VN"), new ContentCountry("VN"));
        fail += step("Mã hóa link (URLEncoder)", new Step() { public String run() throws Exception {
            String e = Utils.encodeUrlUtf8("lạc trôi sơn tùng");
            String d = Utils.decodeUrlUtf8(e);
            if (!d.equals("lạc trôi sơn tùng")) throw new Exception("giải mã sai: " + d);
            return e;
        } });
        fail += step("Giải mã chữ ký YouTube (Rhino)", new Step() { public String run() throws Exception {
            String sig = "AOq0QJ8wRgIhAOSu9ixyHcTY0kLW7hu-ABC1234567890abcdefghijklmnopqrstuvwxyzABCDEFG=";
            String r = YoutubeJavaScriptPlayerManager.deobfuscateSignature("dQw4w9WgXcQ", sig);
            if (r == null || r.isEmpty() || r.equals(sig)) throw new Exception("kết quả không đổi: " + r);
            return r.length() + " ký tự";
        } });
        fail += step("Giải mã tham số n chống bóp tốc độ (Rhino)", new Step() { public String run() throws Exception {
            String u = "https://rr1---sn-abc.googlevideo.com/videoplayback?expire=1&itag=140&n=Q2xhdWRlVGVzdE4x&source=youtube";
            String r = YoutubeJavaScriptPlayerManager.getUrlWithThrottlingParameterDeobfuscated("dQw4w9WgXcQ", u);
            String n = r.replaceAll(".*[?&]n=([^&]*).*", "$1");
            if (n.equals("Q2xhdWRlVGVzdE4x")) throw new Exception("n không đổi");
            return "n=" + n;
        } });
        fail += step("Tìm bài trên YouTube", new Step() { public String run() throws Exception {
            List<Music.Item> l = new YouTubeSource().search("lạc trôi sơn tùng", 3);
            StringBuilder sb = new StringBuilder();
            for (Music.Item it : l) sb.append("\n      · ").append(it.title).append(" (").append(it.q).append(')');
            return l.size() + " bài" + sb;
        } });
        fail += step("Lấy link âm thanh (có thể bị chặn ở mạng trung tâm dữ liệu)", new Step() { public String run() throws Exception {
            YouTubeSource.Audio au = new YouTubeSource().audio("Llw9Q6akRo4");
            String c = au.url.replaceAll(".*[?&]c=([^&]*).*", "$1");
            boolean n = au.url.matches(".*[?&]n=.*");
            return au.title + " · " + au.ext + " · ứng dụng YouTube=" + c + " · " + (n ? "CÓ tham số n (cần giải mã)" : "không cần giải mã n")
                    + " · " + au.url.substring(0, Math.min(50, au.url.length())) + "…";
        } });
        System.out.println(fail == 0 ? "KẾT QUẢ: tất cả đạt" : "KẾT QUẢ: " + fail + " bước lỗi");
        System.exit(0);
    }

    /** In mã trả về và header của một link (kiểm tra mạng của loa). */
    static void get(String url) {
        try {
            okhttp3.Response r = new okhttp3.OkHttpClient().newCall(new okhttp3.Request.Builder().url(url).header("Range", "bytes=0-99").build()).execute();
            System.out.println(r.code() + " " + r.message() + "\n" + r.headers());
            r.close();
        } catch (Throwable e) { System.out.println("LỖI " + e); }
        System.exit(0);
    }

    interface Step { String run() throws Exception; }

    private static int step(String name, Step s) {
        long t0 = System.currentTimeMillis();
        try {
            String r = s.run();
            System.out.println("ĐẠT  " + name + " (" + (System.currentTimeMillis() - t0) + " ms): " + r);
            return 0;
        } catch (Throwable e) {
            System.out.println("LỖI  " + name + " (" + (System.currentTimeMillis() - t0) + " ms): " + e);
            Throwable c = e;
            for (int i = 0; i < 2 && c.getCause() != null; i++) { c = c.getCause(); System.out.println("      do: " + c); }
            StackTraceElement[] st = c.getStackTrace();
            for (int i = 0; i < Math.min(6, st.length); i++) System.out.println("      tại " + st[i]);
            return 1;
        }
    }
}
