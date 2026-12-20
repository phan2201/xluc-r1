package vn.r1.troly;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.SequenceInputStream;
import java.io.OutputStream;
import java.security.SecureRandom;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/**
 * Chuyển tiếp âm thanh qua máy chủ nhỏ trong app (http://127.0.0.1/relay/...), như R1BOX làm:
 * trình phát Android chỉ cần đọc HTTP thường, còn app tải nguồn (YouTube...) với đúng header,
 * chia thành từng đoạn 1 MB (YouTube hay bóp tốc độ khi tải một mạch) và hỗ trợ tua (Range).
 */
public final class Relay {
    static final int CHUNK = 1024 * 1024;
    /** PASS: chuyển nguyên. TRANSMUX: M4A chia đoạn -> AAC ADTS. AUTO: xem phần đầu file rồi chọn. */
    static final int PASS = 0, TRANSMUX = 1, AUTO = 2;

    static final class Entry {
        final String url, type; final Map<String, String> headers; final int mode;
        volatile Boolean fragmented;
        Entry(String url, Map<String, String> headers, String type, int mode) { this.url = url; this.headers = headers; this.type = type; this.mode = mode; }
    }

    private static final Map<String, Entry> MAP = new LinkedHashMap<String, Entry>(16, 0.75f, true) {
        @Override protected boolean removeEldestEntry(java.util.Map.Entry<String, Relay.Entry> e) { return size() > 30; }
    };
    private static final SecureRandom RND = new SecureRandom();
    private static OkHttpClient client;

    private static synchronized OkHttpClient client() {
        if (client == null) {
            Tls.install();
            OkHttpClient.Builder b = new OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS);
            if (Tls.socketFactory != null) b.sslSocketFactory(Tls.socketFactory, Tls.trustManager);
            client = b.build();
        }
        return client;
    }

    /** Đăng ký một nguồn; trả về link nội bộ để đưa cho trình phát. */
    public static String register(String url, Map<String, String> headers, String ext) {
        return register(url, headers, ext, PASS);
    }

    public static String register(String url, Map<String, String> headers, String ext, int mode) {
        byte[] b = new byte[8];
        RND.nextBytes(b);
        StringBuilder t = new StringBuilder();
        for (byte x : b) t.append(String.format("%02x", x & 0xff));
        String type = "m4a".equals(ext) ? "audio/mp4" : "webm".equals(ext) ? "audio/webm" : "mp3".equals(ext) ? "audio/mpeg"
                : "aac".equals(ext) ? "audio/aac" : "application/octet-stream";
        synchronized (MAP) { MAP.put(t.toString(), new Entry(url, headers, type, mode)); }
        return "http://127.0.0.1:" + WebServer.port + "/relay/" + t + "." + ext;
    }

    /** "bytes=a-b" -> {a, b} (b = -1 nếu không có); null nếu không hợp lệ. */
    static long[] parseRange(String h) {
        if (h == null) return null;
        Matcher m = Pattern.compile("bytes=(\\d*)-(\\d*)").matcher(h.trim());
        if (!m.matches() || m.group(1).isEmpty()) return null;
        return new long[]{Long.parseLong(m.group(1)), m.group(2).isEmpty() ? -1 : Long.parseLong(m.group(2))};
    }

    /** Tổng dung lượng từ "bytes a-b/total". */
    static long totalOf(String contentRange) {
        if (contentRange == null) return -1;
        int i = contentRange.lastIndexOf('/');
        try { return i < 0 ? -1 : Long.parseLong(contentRange.substring(i + 1).trim()); } catch (NumberFormatException e) { return -1; }
    }

    private static Response fetch(Entry e, long from, long to) throws IOException {
        Request.Builder rb = new Request.Builder().url(e.url).header("Range", "bytes=" + from + "-" + to);
        for (Map.Entry<String, String> h : e.headers.entrySet()) rb.header(h.getKey(), h.getValue());
        IOException last = null;
        for (int i = 0; i < 2; i++) {                            // thử lại một lần nếu rớt mạng
            try { return client().newCall(rb.build()).execute(); } catch (IOException ex) { last = ex; }
        }
        throw last;
    }

    /** Trả lời yêu cầu GET/HEAD /relay/<token>. */
    static void serve(String token, boolean head, String rangeHeader, OutputStream out) throws IOException {
        Entry e;
        synchronized (MAP) { e = MAP.get(token); }
        if (e == null) { WebServer.write(out, 404, "text/plain", "Het han".getBytes("UTF-8")); return; }
        long[] rg = parseRange(rangeHeader);
        if (e.mode == TRANSMUX || (e.mode == AUTO && !Boolean.FALSE.equals(e.fragmented))) {
            if (rg != null && rg[0] > 0) {
                if (e.mode == TRANSMUX || Boolean.TRUE.equals(e.fragmented)) {   // luồng đã đổi định dạng không tua được
                    out.write("HTTP/1.1 416 Range Not Satisfiable\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".getBytes("UTF-8"));
                    return;
                }
            } else {
                serveConverted(e, head, out);
                return;
            }
        }
        long start = rg == null ? 0 : rg[0], want = rg == null ? -1 : rg[1];
        long first = want >= 0 ? Math.min(want, start + CHUNK - 1) : start + CHUNK - 1;
        Response r;
        try { r = fetch(e, start, first); }
        catch (IOException ex) {                                  // báo lỗi rõ để trình phát chuyển bài, không thử lại mãi
            L.i("Không tải được nguồn nhạc: " + ex.getMessage());
            WebServer.write(out, 502, "text/plain", "Khong tai duoc nguon".getBytes("UTF-8"));
            return;
        }
        try {
            if (r.code() != 206 && r.code() != 200) {
                L.i("Nguồn nhạc trả về " + r.code());
                WebServer.write(out, 502, "text/plain", ("Nguon tra ve " + r.code()).getBytes("UTF-8"));
                return;
            }
            long total = r.code() == 206 ? totalOf(r.header("Content-Range")) : (r.body() != null ? r.body().contentLength() : -1);
            long end = total > 0 ? (want >= 0 ? Math.min(want, total - 1) : total - 1) : -1;
            StringBuilder h = new StringBuilder();
            if (rg != null && total > 0) {
                h.append("HTTP/1.1 206 Partial Content\r\nContent-Range: bytes ").append(start).append('-').append(end).append('/').append(total).append("\r\n");
                h.append("Content-Length: ").append(end - start + 1).append("\r\n");
            } else {
                h.append("HTTP/1.1 200 OK\r\n");
                if (total > 0) h.append("Content-Length: ").append(total - start).append("\r\n");
            }
            h.append("Content-Type: ").append(e.type).append("\r\nAccept-Ranges: bytes\r\nConnection: close\r\n\r\n");
            out.write(h.toString().getBytes("UTF-8"));
            if (head) return;
            long pos = copy(r, out, start);
            r.close();
            r = null;
            if (r == null && total > 0) {
                while (pos <= end) {                              // các đoạn tiếp theo
                    Response n = fetch(e, pos, Math.min(pos + CHUNK - 1, end));
                    try {
                        if (n.code() != 206) { L.i("Nguồn nhạc dừng giữa chừng (" + n.code() + ")"); break; }
                        long next = copy(n, out, pos);
                        if (next == pos) break;
                        pos = next;
                    } finally { n.close(); }
                }
            }
        } finally {
            if (r != null) r.close();
        }
    }

    /** Đọc nguồn tuần tự từ đầu, theo từng đoạn 1 MB (YouTube bóp tốc độ khi tải một mạch). */
    static final class Chunked extends InputStream {
        private final Entry e; private final long total; private long pos = 0;
        private Response cur; private InputStream in;
        Chunked(Entry e, Response first, long total) { this.e = e; this.total = total; this.cur = first; this.in = first.body().byteStream(); }
        @Override public int read() throws IOException { byte[] b = new byte[1]; int n = read(b, 0, 1); return n < 0 ? -1 : b[0] & 0xFF; }
        @Override public int read(byte[] b, int off, int len) throws IOException {
            while (true) {
                int n = in.read(b, off, len);
                if (n > 0) { pos += n; return n; }
                cur.close();
                if (total <= 0 || pos >= total) return -1;
                cur = fetch(e, pos, Math.min(pos + CHUNK - 1, total - 1));
                if (cur.code() != 206 || cur.body() == null) throw new IOException("Nguồn nhạc dừng giữa chừng (" + cur.code() + ")");
                in = cur.body().byteStream();
            }
        }
        @Override public void close() { try { cur.close(); } catch (Exception ignored) { } }
    }

    /** Trả lời bằng luồng AAC ADTS (nguồn là M4A chia đoạn); với AUTO, nguồn không chia đoạn thì chuyển nguyên. */
    private static void serveConverted(Entry e, boolean head, OutputStream out) throws IOException {
        Response r;
        try { r = fetch(e, 0, CHUNK - 1); }
        catch (IOException ex) {
            L.i("Không tải được nguồn nhạc: " + ex.getMessage());
            WebServer.write(out, 502, "text/plain", "Khong tai duoc nguon".getBytes("UTF-8"));
            return;
        }
        if ((r.code() != 206 && r.code() != 200) || r.body() == null) {
            L.i("Nguồn nhạc trả về " + r.code());
            r.close();
            WebServer.write(out, 502, "text/plain", ("Nguon tra ve " + r.code()).getBytes("UTF-8"));
            return;
        }
        long total = r.code() == 206 ? totalOf(r.header("Content-Range")) : r.body().contentLength();
        InputStream src = r.code() == 206 ? new Chunked(e, r, total) : r.body().byteStream();
        try {
            byte[] first = new byte[64 * 1024];
            int n = 0, k;
            while (n < first.length && (k = src.read(first, n, first.length - n)) > 0) n += k;
            boolean frag = e.mode == TRANSMUX || Adts.isFragmented(first, n);
            e.fragmented = frag;
            InputStream all = new SequenceInputStream(new ByteArrayInputStream(first, 0, n), src);
            if (frag) {
                out.write("HTTP/1.1 200 OK\r\nContent-Type: audio/aac\r\nConnection: close\r\n\r\n".getBytes("UTF-8"));
                if (head) return;
                long frames = Adts.transmux(all, out);
                if (frames == 0) L.i("Nguồn M4A không có khung âm thanh nào");
            } else {
                StringBuilder h = new StringBuilder("HTTP/1.1 200 OK\r\n");
                if (total > 0) h.append("Content-Length: ").append(total).append("\r\n");
                h.append("Content-Type: ").append(e.type).append("\r\nAccept-Ranges: bytes\r\nConnection: close\r\n\r\n");
                out.write(h.toString().getBytes("UTF-8"));
                if (head) return;
                byte[] buf = new byte[32 * 1024];
                while ((k = all.read(buf)) > 0) out.write(buf, 0, k);
            }
        } finally {
            try { src.close(); } catch (Exception ignored) { }
        }
    }

    private static long copy(Response r, OutputStream out, long pos) throws IOException {
        if (r.body() == null) return pos;
        InputStream in = r.body().byteStream();
        byte[] buf = new byte[32 * 1024];
        int n;
        while ((n = in.read(buf)) > 0) { out.write(buf, 0, n); pos += n; }
        return pos;
    }
}
