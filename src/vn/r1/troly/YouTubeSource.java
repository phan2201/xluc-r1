package vn.r1.troly;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.schabi.newpipe.extractor.InfoItem;
import org.schabi.newpipe.extractor.ListExtractor;
import org.schabi.newpipe.extractor.MediaFormat;
import org.schabi.newpipe.extractor.NewPipe;
import org.schabi.newpipe.extractor.Page;
import org.schabi.newpipe.extractor.ServiceList;
import org.schabi.newpipe.extractor.StreamingService;
import org.schabi.newpipe.extractor.localization.ContentCountry;
import org.schabi.newpipe.extractor.localization.Localization;
import org.schabi.newpipe.extractor.playlist.PlaylistExtractor;
import org.schabi.newpipe.extractor.search.SearchExtractor;
import org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper;
import org.schabi.newpipe.extractor.stream.AudioStream;
import org.schabi.newpipe.extractor.stream.DeliveryMethod;
import org.schabi.newpipe.extractor.stream.StreamExtractor;
import org.schabi.newpipe.extractor.stream.StreamInfoItem;

/**
 * YouTube ngay trên loa bằng thư viện mã nguồn mở NewPipeExtractor (GPLv3) — cách R1BOX làm.
 * Chạy được vì loa ở mạng gia đình (YouTube chặn máy chủ trung tâm dữ liệu, không chặn mạng nhà).
 */
public final class YouTubeSource {
    /** Một luồng âm thanh: link + các header cần gửi khi tải. */
    public static final class Audio {
        public final String title, url, ext; public final Map<String, String> headers;
        Audio(String title, String url, String ext, Map<String, String> headers) { this.title = title; this.url = url; this.ext = ext; this.headers = headers; }
    }

    private static volatile boolean inited = false;
    private StreamingService yt;

    /** Thư mục ghi dấu "đang lấy YouTube" (filesDir); null khi chạy kiểm thử trên máy tính. */
    static volatile File stateDir;
    static volatile long disabledUntil = 0;
    static final long TIMEOUT_MS = 60000;

    /**
     * Gọi khi app khởi động: nếu lần trước app bị tắt đột ngột giữa lúc đang lấy nhạc YouTube
     * (dấu còn nguyên), tạm tắt YouTube trên loa 30 phút để không chết lặp lại; dùng NhacCuaTui thay.
     */
    static void checkLastRun(File dir) {
        stateDir = dir;
        File m = new File(dir, "yt-busy");
        if (m.exists()) {
            m.delete();
            disabledUntil = System.currentTimeMillis() + 30 * 60 * 1000L;
            L.i("Lần trước app bị dừng đột ngột khi đang lấy nhạc YouTube: tạm tắt YouTube trên loa 30 phút, dùng NhacCuaTui");
        }
    }

    /**
     * Chạy một việc của thư viện YouTube ở luồng riêng: stack lớn (Rhino đệ quy sâu khi giải mã),
     * giới hạn thời gian, và đổi MỌI lỗi (kể cả Error như NoSuchMethodError, OutOfMemoryError) thành
     * Exception thường — để lỗi trong thư viện không bao giờ làm chết app.
     */
    static <T> T guard(Callable<T> work) throws Exception {
        long wait = disabledUntil - System.currentTimeMillis();
        if (wait > 0) throw new Exception("YouTube trên loa đang tạm tắt (còn " + (wait / 60000 + 1) + " phút) do lần trước bị lỗi");
        File mark = stateDir != null ? new File(stateDir, "yt-busy") : null;
        try { if (mark != null) mark.createNewFile(); } catch (Exception ignored) { }
        FutureTask<T> task = new FutureTask<>(work);
        Thread t = new Thread(null, task, "youtube", 32L << 20);
        t.setDaemon(true);
        t.start();
        try {
            return task.get(TIMEOUT_MS, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            task.cancel(true);
            throw new Exception("YouTube phản hồi quá lâu, thử lại sau");
        } catch (ExecutionException e) {
            Throwable c = e.getCause() != null ? e.getCause() : e;
            if (c instanceof Exception) throw (Exception) c;
            L.e("Thư viện YouTube lỗi trên loa", c);
            throw new Exception("Thư viện YouTube lỗi trên loa (" + c.getClass().getSimpleName() + ")");
        } finally {
            if (mark != null) mark.delete();
        }
    }

    private StreamingService yt() {
        synchronized (YouTubeSource.class) {
            if (!inited) {
                NewPipe.init(new NpDownloader(), new Localization("vi", "VN"), new ContentCountry("VN"));
                inited = true;
            }
        }
        if (yt == null) yt = ServiceList.YouTube;
        return yt;
    }

    /** Tìm bài: trả về danh sách (bài đầu là khớp nhất); link âm thanh lấy khi tới lượt phát. */
    public List<Music.Item> search(final String query, final int max) throws Exception {
        return guard(new Callable<List<Music.Item>>() { @Override public List<Music.Item> call() throws Exception { return doSearch(query, max); } });
    }

    public List<Music.Item> playlist(final String url, final int max) throws Exception {
        return guard(new Callable<List<Music.Item>>() { @Override public List<Music.Item> call() throws Exception { return doPlaylist(url, max); } });
    }

    public Audio audio(final String id) throws Exception {
        return guard(new Callable<Audio>() { @Override public Audio call() throws Exception { return doAudio(id); } });
    }

    private List<Music.Item> doSearch(String query, int max) throws Exception {
        SearchExtractor s = yt().getSearchExtractor(query, Collections.singletonList("videos"), "");
        s.fetchPage();
        List<Music.Item> out = new ArrayList<>();
        for (InfoItem it : s.getInitialPage().getItems()) {
            if (!(it instanceof StreamInfoItem)) continue;
            StreamInfoItem si = (StreamInfoItem) it;
            if (si.getDuration() <= 0 || si.getDuration() > 20 * 60) continue;     // bỏ video trực tiếp / quá dài
            String id = Music.youtubeId(si.getUrl());
            if (id != null) out.add(new Music.Item(si.getName(), "yt:" + id, null).meta(si.getUploaderName(), Music.ytThumb(id), (int) si.getDuration()));
            if (out.size() >= max) break;
        }
        if (out.isEmpty()) throw new Exception("Không tìm thấy bài nào trên YouTube cho “" + query + "”");
        return out;
    }

    /** Các bài trong danh sách phát YouTube (tối đa max). */
    private List<Music.Item> doPlaylist(String url, int max) throws Exception {
        PlaylistExtractor p = yt().getPlaylistExtractor(url);
        p.fetchPage();
        List<Music.Item> out = new ArrayList<>();
        ListExtractor.InfoItemsPage<StreamInfoItem> page = p.getInitialPage();
        while (page != null) {
            for (StreamInfoItem si : page.getItems()) {
                String id = Music.youtubeId(si.getUrl());
                if (id != null) out.add(new Music.Item(si.getName(), "yt:" + id, null).meta(si.getUploaderName(), Music.ytThumb(id), (int) si.getDuration()));
                if (out.size() >= max) return out;
            }
            Page next = page.getNextPage();
            page = Page.isValid(next) ? p.getPage(next) : null;
        }
        if (out.isEmpty()) throw new Exception("Danh sách phát trống");
        return out;
    }

    /** Lấy link âm thanh của một video: ưu tiên M4A (AAC) ~128 kbps — Android 5.1 phát chắc chắn. */
    private Audio doAudio(String id) throws Exception {
        StreamExtractor se = yt().getStreamExtractor("https://www.youtube.com/watch?v=" + id);
        try { se.fetchPage(); }
        catch (org.schabi.newpipe.extractor.exceptions.SignInConfirmNotBotException e) {
            throw new Exception("YouTube tạm chặn mạng này (đòi xác minh không phải robot). Thử lại sau ít phút, hoặc dùng máy chủ nhạc trên máy tính.");
        } catch (org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException e) {
            throw new Exception("Video không xem được ở Việt Nam hoặc đã bị gỡ");
        }
        AudioStream best = null;
        int bestScore = Integer.MIN_VALUE;
        for (AudioStream a : se.getAudioStreams()) {
            if (a.getDeliveryMethod() != DeliveryMethod.PROGRESSIVE_HTTP || !a.isUrl()) continue;
            int kbps = a.getAverageBitrate();
            int score = (a.getFormat() == MediaFormat.M4A ? 100000 : 0) - Math.abs(kbps - 128);
            if (score > bestScore) { bestScore = score; best = a; }
        }
        if (best == null) throw new Exception("Video không có luồng âm thanh phát được");
        String url = best.getContent();
        Map<String, String> h = new LinkedHashMap<>();
        if (YoutubeParsingHelper.isVisionOsStreamingUrl(url)) h.put("User-Agent", YoutubeParsingHelper.getVisionOsUserAgent(null));
        else if (YoutubeParsingHelper.isWebStreamingUrl(url)) {
            h.put("User-Agent", NpDownloader.UA);
            h.put("Origin", "https://www.youtube.com");
            h.put("Referer", "https://www.youtube.com/");
        } else h.put("User-Agent", NpDownloader.UA);
        String ext = best.getFormat() == MediaFormat.M4A ? "m4a" : "webm";
        return new Audio(se.getName(), url, ext, h);
    }
}
