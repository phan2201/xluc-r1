package vn.r1.troly;

import java.io.BufferedInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONObject;

/** Máy chủ HTTP nhỏ trên cổng 8080: trang điều khiển + API JSON. */
public final class WebServer {
    public static final int PORT = 8080;
    private static final int[] PORTS = {8080, 8081, 8088, 8090};
    public static volatile int port = PORT;
    private final TroLyService svc;
    private final ExecutorService pool = Executors.newFixedThreadPool(12);
    /** Kết nối chuyển tiếp nhạc (trình phát giữ lâu) chạy riêng, không chiếm luồng của trang điều khiển. */
    private final ExecutorService relayPool = Executors.newCachedThreadPool();
    private static final Set<Socket> relays = Collections.synchronizedSet(new HashSet<Socket>());

    /** Đóng mọi kết nối chuyển tiếp đang mở (khi đổi bài / dừng nhạc). */
    static void closeRelays() {
        Socket[] all;
        synchronized (relays) { all = relays.toArray(new Socket[0]); relays.clear(); }
        for (Socket s : all) try { s.close(); } catch (Exception ignored) { }
    }
    private ServerSocket ss;
    private volatile boolean on = true;

    public WebServer(TroLyService svc) { this.svc = svc; }

    public void start() {
        new Thread(new Runnable() {
            @Override public void run() {
                int attempt = 0;
                while (on) {
                    try {
                        ss = bind();
                        L.i("Trang điều khiển: http://" + Net.ip() + ":" + port);
                        attempt = 0;
                        while (on) {
                            final Socket s = ss.accept();
                            pool.execute(new Runnable() { @Override public void run() { serve(s); } });
                        }
                    } catch (Throwable e) {
                        if (on) { if (attempt++ < 3) L.e("Web server", e); sleep(3000); }
                    }
                }
            }
        }, "web").start();
    }

    /** Thử 8080, nếu app khác đang dùng thì thử cổng kế tiếp. */
    private ServerSocket bind() throws java.io.IOException {
        java.io.IOException last = null;
        for (int p : PORTS) {
            ServerSocket s = new ServerSocket();
            try {
                s.setReuseAddress(true);
                s.bind(new InetSocketAddress(p));
                port = p;
                if (p != PORT) L.i("Cổng " + PORT + " đang bị app khác dùng, chuyển sang cổng " + p);
                return s;
            } catch (java.io.IOException e) {
                last = e;
                try { s.close(); } catch (Exception ignored) { }
            }
        }
        throw last;
    }

    public void stop() {
        on = false;
        try { if (ss != null) ss.close(); } catch (Exception ignored) { }
    }

    private static void sleep(int ms) { try { Thread.sleep(ms); } catch (InterruptedException ignored) { } }

    private static String readLine(InputStream in) throws java.io.IOException {
        StringBuilder sb = new StringBuilder();
        int c;
        while ((c = in.read()) >= 0) {
            if (c == '\n') break;
            if (c != '\r') sb.append((char) c);
            if (sb.length() > 8192) break;
        }
        return sb.toString();
    }

    /** Nội dung gửi theo khúc (Transfer-Encoding: chunked) — vài app truyền nhạc DLNA gửi lệnh kiểu này. */
    static byte[] readChunked(InputStream in) throws java.io.IOException {
        java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
        while (true) {
            String l = readLine(in).replaceAll(";.*$", "").trim();
            int n;
            try { n = Integer.parseInt(l, 16); } catch (NumberFormatException e) { throw new java.io.IOException("chunk hỏng"); }
            if (n <= 0) break;
            if (n > (1 << 20) - o.size()) throw new java.io.IOException("nội dung quá lớn");
            byte[] b = new byte[n];
            int g = 0;
            while (g < n) { int k = in.read(b, g, n - g); if (k < 0) throw new java.io.IOException("đứt giữa chừng"); g += k; }
            o.write(b, 0, n);
            readLine(in);
        }
        while (!readLine(in).isEmpty()) { }
        return o.toByteArray();
    }

    private void serve(Socket s) {
        try {
            s.setSoTimeout(20000);
            InputStream in = new BufferedInputStream(s.getInputStream());
            String reqLine = readLine(in);
            if (reqLine.isEmpty()) { s.close(); return; }
            String[] parts = reqLine.split(" ");
            String method = parts[0];
            String target = parts.length > 1 ? parts[1] : "/";
            int len = 0;
            String range = null;
            String h;
            Map<String, String> heads = new HashMap<>();
            if (Net.hotspot && !s.getInetAddress().isLoopbackAddress()) svc.hotspot.used = Net.up();
            while (!(h = readLine(in)).isEmpty()) {
                int i = h.indexOf(':');
                if (i <= 0) continue;
                String name = h.substring(0, i).trim();
                if (heads.size() < 64) heads.put(name.toLowerCase(java.util.Locale.US), h.substring(i + 1).trim());
                if (name.equalsIgnoreCase("content-length")) len = Integer.parseInt(h.substring(i + 1).trim());
                else if (name.equalsIgnoreCase("range")) range = h.substring(i + 1).trim();
            }
            if (target.startsWith("/relay/")) {                       // chuyển tiếp âm thanh cho trình phát
                final String token = target.substring(7).replaceAll("[.?].*$", ""), rg = range;
                final boolean head = "HEAD".equals(method);
                relays.add(s);
                relayPool.execute(new Runnable() {
                    @Override public void run() {
                        try {
                            s.setSoTimeout(60000);
                            OutputStream o = s.getOutputStream();
                            try { Relay.serve(token, head, rg, o); }
                            catch (java.io.IOException ignored) { }    // trình phát ngắt (dừng / tua)
                            o.flush();
                        } catch (Throwable ignored) {
                        } finally {
                            relays.remove(s);
                            try { s.close(); } catch (Exception ignored) { }
                        }
                    }
                });
                return;
            }
            if (!svc.key.on() && target.matches("/api/(bgupload|alarmupload|soundupload|wakeupload).*")) {
                byte[] skip = new byte[16384];
                for (int g = 0, n; g < len && g < 64 << 20 && (n = in.read(skip, 0, Math.min(skip.length, len - g))) > 0; ) g += n;       // đọc hết rồi mới trả lời, không thì trình duyệt báo mất kết nối
                write(s.getOutputStream(), 200, "application/json; charset=utf-8", new JSONObject().put("ok", false).put("need", true).put("error", Activation.NEED + ".").toString().getBytes("UTF-8"));
                s.close();
                return;
            }
            if (target.startsWith("/api/bgupload")) {                // hình nền trang điều khiển (ảnh / ảnh động GIF)
                OutputStream o = s.getOutputStream();
                JSONObject r;
                try { r = bgUpload(in, len); }
                catch (Throwable e) { r = new JSONObject().put("ok", false).put("error", String.valueOf(e.getMessage())); }
                write(o, 200, "application/json; charset=utf-8", r.toString().getBytes("UTF-8"));
                o.flush();
                s.close();
                return;
            }
            if (target.startsWith("/api/apkupload")) {               // loa không có Internet: điện thoại gửi file cập nhật
                OutputStream o = s.getOutputStream();
                JSONObject r;
                try { r = ok().put("version", svc.updater.receive(in, len)); }
                catch (Throwable e) { r = new JSONObject().put("ok", false).put("error", String.valueOf(e.getMessage())); }
                write(o, 200, "application/json; charset=utf-8", r.toString().getBytes("UTF-8"));
                o.flush();
                s.close();
                return;
            }
            if (target.startsWith("/api/giongup?id=")) {              // máy tính gửi câu vừa đọc xong
                OutputStream o = s.getOutputStream();
                JSONObject r = ok();
                try { svc.speaker.pc.done(target.substring(16), in, len); }
                catch (Throwable e) { r = new JSONObject().put("ok", false).put("error", String.valueOf(e.getMessage())); }
                write(o, 200, "application/json; charset=utf-8", r.toString().getBytes("UTF-8"));
                o.flush();
                s.close();
                return;
            }
            if (target.startsWith("/XLUC-Giong.bat")) {               // chương trình giọng đọc cho máy tính Windows, ghi sẵn địa chỉ loa
                OutputStream o = s.getOutputStream();
                write(o, 200, "application/octet-stream", PcVoice.bat(Net.ip() + ":" + port));
                o.flush();
                s.close();
                return;
            }
            if (target.startsWith("/airart")) {                       // ảnh bìa bài đang truyền qua AirPlay
                OutputStream o = s.getOutputStream();
                AirPlay a = svc.air;
                byte[] b = a == null ? null : a.art();
                if (b == null) write(o, 404, "text/plain", "Không có ảnh".getBytes("UTF-8")); else write(o, 200, a.artType(), b);
                o.flush();
                s.close();
                return;
            }
            if (target.startsWith("/f/")) {                           // phông chữ của các kiểu giao diện
                OutputStream o = s.getOutputStream();
                byte[] b = font(target.substring(3));
                if (b == null) write(o, 404, "text/plain", "Không có".getBytes("UTF-8")); else writeCached(o, "font/woff2", b);
                o.flush();
                s.close();
                return;
            }
            if (target.startsWith("/bg")) {                           // trả ảnh nền đã tải lên
                OutputStream o = s.getOutputStream();
                java.io.File f = bgFile();
                if (!f.exists()) write(o, 404, "text/plain", "Chưa có hình nền".getBytes("UTF-8"));
                else {
                    java.io.FileInputStream fi = new java.io.FileInputStream(f);
                    byte[] b = new byte[(int) f.length()];
                    int n = 0, r2;
                    while (n < b.length && (r2 = fi.read(b, n, b.length - n)) > 0) n += r2;
                    fi.close();
                    write(o, 200, imageType(b), b);
                }
                o.flush();
                s.close();
                return;
            }
            if (target.startsWith("/api/soundupload")) {             // thêm âm báo vào kho: file âm thanh / video hoặc zip nhiều file (?name=)
                OutputStream o = s.getOutputStream();
                JSONObject r;
                java.io.File t = new java.io.File(svc.getFilesDir(), "sound-up" + System.nanoTime() + ".tmp");
                try {
                    if (len <= 0) throw new Exception("Chưa chọn file");
                    if (len > 40 << 20) throw new Exception("File quá lớn (tối đa 40 MB)");
                    java.io.FileOutputStream fo = new java.io.FileOutputStream(t);
                    try { byte[] b = new byte[16384]; int g = 0; while (g < len) { int n = in.read(b, 0, Math.min(b.length, len - g)); if (n < 0) break; fo.write(b, 0, n); g += n; } } finally { fo.close(); }
                    int q = target.indexOf("name=");
                    String name = q < 0 ? "Âm thanh" : java.net.URLDecoder.decode(target.substring(q + 5).replaceAll("&.*$", ""), "UTF-8");
                    int w0 = svc.speaker.sounds.count("wake"), b0 = svc.speaker.sounds.count("bye"), n0 = svc.speaker.sounds.add(name, t);
                    useLibrary(svc.speaker.sounds.count("wake") > w0, svc.speaker.sounds.count("bye") > b0);
                    r = ok().put("added", n0).put("wake", svc.speaker.sounds.count("wake") - w0).put("bye", svc.speaker.sounds.count("bye") - b0)
                            .put("list", svc.speaker.sounds.json()).put("wakeSound", svc.cfg.s("wakeSound")).put("endSound", svc.cfg.s("endSound"));
                } catch (Throwable e) { r = new JSONObject().put("ok", false).put("error", "Loa không nhận được file này: " + e.getMessage()); }
                finally { t.delete(); }
                write(o, 200, "application/json; charset=utf-8", r.toString().getBytes("UTF-8"));
                o.flush();
                s.close();
                return;
            }
            if (target.startsWith("/api/soundfile")) {               // nghe thử một tiếng trong kho ngay trên điện thoại
                OutputStream o = s.getOutputStream();
                java.io.File f = svc.speaker.sounds.file(target.replaceAll("^.*[?&]id=([a-z0-9]*).*$", "$1"));
                if (!f.exists()) write(o, 404, "text/plain", "Không có".getBytes("UTF-8")); else write(o, 200, "audio/wav", Sounds.read(new java.io.FileInputStream(f), 4 << 20));
                o.flush();
                s.close();
                return;
            }
            if (target.startsWith("/api/bgmfile")) {                 // điện thoại lấy bản nhạc nền từ loa (?id=chủ đề)
                OutputStream o = s.getOutputStream();
                try { write(o, 200, "audio/mpeg", Sounds.read(new java.io.FileInputStream(svc.bgm.file(target.replaceAll("^.*[?&]id=([a-z]*).*$", "$1"))), Bgm.MAX)); }
                catch (Exception e) { write(o, 404, "text/plain; charset=utf-8", String.valueOf(e.getMessage()).getBytes("UTF-8")); }
                o.flush();
                s.close();
                return;
            }
            if (target.startsWith("/api/alarmupload")) {            // file âm báo thức (mp3, m4a, wav…)
                OutputStream o = s.getOutputStream();
                JSONObject r;
                try {
                    if (len <= 0) throw new Exception("Chưa chọn file");
                    if (len > 15 << 20) throw new Exception("File quá lớn (tối đa 15 MB)");
                    java.io.File tmp = new java.io.File(svc.getFilesDir(), "alarm-upload.tmp");
                    java.io.FileOutputStream fo = new java.io.FileOutputStream(tmp);
                    try { byte[] buf = new byte[16384]; int got = 0; while (got < len) { int n = in.read(buf, 0, Math.min(buf.length, len - got)); if (n < 0) break; fo.write(buf, 0, n); got += n; } }
                    finally { fo.close(); }
                    double sec;
                    try { sec = svc.speaker.saveAlarmFile(tmp); }
                    catch (Exception e) { tmp.delete(); throw new Exception("Loa không phát được file này: " + e.getMessage()); }
                    svc.cfg.update(new JSONObject().put("alarmSound", "custom"));
                    L.i("Đã lưu âm báo thức tự chọn (" + String.format(java.util.Locale.US, "%.0f", sec) + " giây)");
                    r = new JSONObject().put("ok", true).put("seconds", sec).put("alarmSound", "custom");
                } catch (Throwable e) { r = new JSONObject().put("ok", false).put("error", String.valueOf(e.getMessage())); }
                write(o, 200, "application/json; charset=utf-8", r.toString().getBytes("UTF-8"));
                o.flush();
                s.close();
                return;
            }
            if (target.startsWith("/api/wakeupload")) {              // tải file âm báo khi gọi (nhạc, meme...)
                OutputStream o = s.getOutputStream();
                JSONObject r;
                try { r = wakeUpload(in, len); }
                catch (Throwable e) { r = new JSONObject().put("ok", false).put("error", String.valueOf(e.getMessage())); }
                write(o, 200, "application/json; charset=utf-8", r.toString().getBytes("UTF-8"));
                o.flush();
                s.close();
                return;
            }
            if ("100-continue".equalsIgnoreCase(heads.get("expect"))) { s.getOutputStream().write("HTTP/1.1 100 Continue\r\n\r\n".getBytes("UTF-8")); s.getOutputStream().flush(); }
            String te = heads.get("transfer-encoding");
            byte[] body = te != null && te.toLowerCase(java.util.Locale.US).contains("chunked") ? readChunked(in) : new byte[Math.min(len, 1 << 20)];
            int got = te != null && body.length > 0 && len == 0 ? body.length : 0;
            while (got < body.length) {
                int n = in.read(body, got, body.length - got);
                if (n < 0) break;
                got += n;
            }
            String path = target, query = "";
            int q = target.indexOf('?');
            if (q >= 0) { path = target.substring(0, q); query = target.substring(q + 1); }
            Map<String, String> params = parseQuery(query);
            JSONObject json = new JSONObject();
            String bodyStr = new String(body, 0, got, "UTF-8").trim();
            if (bodyStr.startsWith("{")) {
                try { json = new JSONObject(bodyStr); } catch (Exception e) { L.i("Dữ liệu gửi lên không phải JSON hợp lệ"); }
            }
            for (Map.Entry<String, String> e : params.entrySet()) if (!json.has(e.getKey())) json.put(e.getKey(), e.getValue());

            OutputStream out = s.getOutputStream();
            if (method.equals("OPTIONS")) { write(out, 204, "text/plain", new byte[0]); }
            else if (path.equals("/") || path.equals("/index.html")) {
                svc.updater.peek();
                write(out, 200, "text/html; charset=utf-8", Ui.HTML.getBytes("UTF-8"));
            } else if (path.equals("/chu") && svc.key.owner()) {   // bảng của chủ app: tạo key, xem các loa đang dùng
                write(out, 200, "text/html; charset=utf-8", Ui.KEYTOOL.replace("/*XLUC*/", "window.XLUC=" + new JSONObject().put("pub", Activation.PUB).put("url", Report.url()).put("gs", Ui.GS).put("hop", new JSONObject().put("c", svc.key.code()).put("t", svc.inbox.token())) + ";").getBytes("UTF-8"));
            } else if (path.startsWith("/dial/")) {                // nút truyền trong app YouTube
                YtCast y = svc.yt;
                String host = heads.get("host");
                if (host == null || !host.matches("[\\w.:-]+")) host = Net.ip() + ":" + port;
                YtCast.Resp r = y == null ? new YtCast.Resp(404, "text/plain", "") : y.handle(method, path, heads, bodyStr, host);
                byte[] b = r.body.getBytes("UTF-8");
                StringBuilder hd = new StringBuilder("HTTP/1.1 ").append(r.code).append(r.code == 200 ? " OK" : r.code == 201 ? " Created" : r.code == 204 ? " No Content" : " Error")
                        .append("\r\nContent-Type: ").append(r.type).append("\r\nContent-Length: ").append(b.length).append("\r\nConnection: close\r\n");
                for (String x : r.headers) hd.append(x).append("\r\n");
                out.write(hd.append("\r\n").toString().getBytes("UTF-8"));
                out.write(b);
            } else if (path.startsWith("/dlna/")) {                // điện thoại truyền nhạc tới loa (DLNA / UPnP)
                Dlna d = svc.dlna;
                heads.put("remote-addr", s.getInetAddress() == null ? "" : s.getInetAddress().getHostAddress());
                Dlna.Resp r = d == null ? new Dlna.Resp(404, "text/plain", "DLNA đang tắt") : d.handle(method, path, heads, bodyStr);
                byte[] b = r.body.getBytes("UTF-8");
                StringBuilder hd = new StringBuilder("HTTP/1.1 ").append(r.code).append(r.code == 200 ? " OK" : r.code == 500 ? " Internal Server Error" : " Error")
                        .append("\r\nContent-Type: ").append(r.type).append("\r\nContent-Length: ").append(b.length)
                        .append("\r\nServer: Android/5.1 UPnP/1.0 XLUC-R1/2\r\nEXT:\r\nConnection: close\r\n");
                for (String x : r.headers) hd.append(x).append("\r\n");
                out.write(hd.append("\r\n").toString().getBytes("UTF-8"));
                if (!"HEAD".equals(method)) out.write(b);
            } else if (path.equals("/api/report")) {             // tải file nhật ký để gửi đi
                byte[] rep = svc.report().getBytes("UTF-8");
                String head = "HTTP/1.1 200 OK\r\nContent-Type: text/plain; charset=utf-8\r\nContent-Length: " + rep.length
                        + "\r\nContent-Disposition: attachment; filename=\"xluc-r1-nhat-ky.txt\"\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n";
                out.write(head.getBytes("UTF-8"));
                out.write(rep);
            } else if (path.startsWith("/api/")) {
                JSONObject r;
                try { r = api(path.substring(5), json); }
                catch (Activation.NeedKey e) { r = new JSONObject().put("ok", false).put("need", true).put("error", e.getMessage()); }
                catch (Throwable e) { L.e("API " + path, e); r = new JSONObject().put("ok", false).put("error", e instanceof Exception ? String.valueOf(e.getMessage()) : "Lỗi trong app: " + e); }
                if (r == null) write(out, 200, "text/plain; charset=utf-8", L.dump().getBytes("UTF-8"));
                else write(out, 200, "application/json; charset=utf-8", r.toString().getBytes("UTF-8"));
            } else {
                write(out, 404, "text/plain", "Not found".getBytes("UTF-8"));
            }
            out.flush();
            s.close();
        } catch (Throwable e) {
            try { s.close(); } catch (Exception ignored) { }
        }
    }

    /** Các cài đặt đổi nhanh (bấm là áp dụng): không cần nối lại máy chủ Xiaozhi hay khởi động lại vòng nghe. */
    /** Vừa gán tiếng cho lúc gọi / tạm biệt thì chuyển luôn sang dùng kho (đang để "ngẫu nhiên" thì giữ nguyên). */
    private void useLibrary(boolean wake, boolean bye) throws Exception {
        JSONObject u = new JSONObject();
        if (wake && !svc.cfg.s("wakeSound").matches("lib|random")) u.put("wakeSound", "lib");
        if (bye && !svc.cfg.s("endSound").matches("lib|random")) u.put("endSound", "lib");
        if (u.length() > 0) svc.cfg.update(u);
    }

    static boolean quickOnly(JSONObject in) {
        java.util.Iterator<String> it = in.keys();
        while (it.hasNext()) {
            String k = it.next();
            if (!(k.startsWith("led") || k.startsWith("sleep") || k.startsWith("note") || k.startsWith("rgb") || k.startsWith("rim") || k.startsWith("play")
                    || k.equals("wakeSound") || k.equals("wakeSkip") || k.equals("endSkip") || k.equals("autoUpdate") || k.equals("weatherCity") || k.equals("weatherGeo") || k.equals("voiceDone") || k.equals("oneVoice") || k.equals("xzFollow") || k.startsWith("msg") || k.equals("timeZone")
                    || k.startsWith("night") || k.startsWith("dlna") || k.equals("keyReport") || k.equals("apAuto") || k.equals("apName") || k.startsWith("bt") || k.startsWith("ha") || k.startsWith("mqtt")
                    || k.equals("resumeOnBoot") || k.equals("newsRss") || k.equals("watchdog") || k.startsWith("eq") || k.equals("endSound") || k.equals("updateChannel") || k.startsWith("alarm") || k.startsWith("remind") || k.startsWith("bg") || k.startsWith("claudeLimit") || k.equals("claudeSearch") || k.equals("claudeModel") || k.equals("btnScan") || k.equals("speed") || k.startsWith("ui") || k.startsWith("az") || k.startsWith("stt") || k.equals("cfAccount") || k.equals("cfToken") || k.equals("gemKey") || k.equals("xzHear") || k.startsWith("pc") || k.startsWith("vv") || k.equals("ttsMode"))) return false;
        }
        return true;
    }

    /** Phông chữ kèm trong app; null nếu tên không đúng. */
    static byte[] font(String name) {
        if (!name.matches("[a-z0-9]{1,16}-(la|vi)\\.woff2")) return null;
        try (java.io.InputStream i = WebServer.class.getResourceAsStream("/vn/r1/troly/f/" + name)) { return i == null ? null : Net.readAll(i); }
        catch (Exception e) { return null; }
    }

    java.io.File bgFile() { return new java.io.File(svc.getFilesDir(), "background.img"); }

    /** Kiểu ảnh theo mấy byte đầu; null nếu không phải ảnh. */
    static String imageType(byte[] b) {
        if (b.length > 3 && (b[0] & 0xff) == 0xff && (b[1] & 0xff) == 0xd8) return "image/jpeg";
        if (b.length > 8 && (b[0] & 0xff) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G') return "image/png";
        if (b.length > 6 && b[0] == 'G' && b[1] == 'I' && b[2] == 'F') return "image/gif";
        if (b.length > 12 && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F' && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P') return "image/webp";
        return null;
    }

    private JSONObject bgUpload(InputStream in, int len) throws Exception {
        if (len <= 0) {                                              // gửi rỗng = xóa hình nền
            bgFile().delete();
            svc.cfg.update(new JSONObject().put("bgImage", "0"));
            return ok().put("bgImage", "0");
        }
        if (len > 12 << 20) throw new Exception("Ảnh quá lớn (tối đa 12 MB)");
        byte[] b = new byte[len];
        int got = 0;
        while (got < len) { int n = in.read(b, got, len - got); if (n < 0) break; got += n; }
        if (got < len) throw new Exception("Tải lên bị ngắt giữa chừng");
        if (imageType(b) == null) throw new Exception("Chỉ nhận ảnh JPG, PNG, WebP hoặc ảnh động GIF");
        java.io.File tmp = new java.io.File(svc.getFilesDir(), "background.tmp");
        java.io.FileOutputStream o = new java.io.FileOutputStream(tmp);
        try { o.write(b); } finally { o.close(); }
        if (!tmp.renameTo(bgFile())) { bgFile().delete(); if (!tmp.renameTo(bgFile())) throw new Exception("Không lưu được ảnh"); }
        String v = String.valueOf(System.currentTimeMillis() / 1000);
        svc.cfg.update(new JSONObject().put("bgImage", v));
        L.i("Đã đổi hình nền trang điều khiển (" + (len >> 10) + " KB, " + imageType(b) + ")");
        return ok().put("bgImage", v);
    }

    private JSONObject wakeUpload(InputStream in, int len) throws Exception {
        if (len <= 0) throw new Exception("Chưa chọn file");
        if (len > 40 << 20) throw new Exception("File quá lớn (tối đa 40 MB)");
        java.io.File tmp = new java.io.File(svc.getFilesDir(), "wake-upload.tmp");
        java.io.FileOutputStream o = new java.io.FileOutputStream(tmp);
        try {
            byte[] buf = new byte[16384];
            int got = 0;
            while (got < len) {
                int n = in.read(buf, 0, Math.min(buf.length, len - got));
                if (n < 0) break;
                o.write(buf, 0, n);
                got += n;
            }
        } finally { o.close(); }
        double sec;
        try { sec = svc.speaker.saveWakeFile(tmp); }
        catch (Exception e) { throw new Exception("Không đọc được âm thanh trong file: " + e.getMessage()); }
        finally { tmp.delete(); }
        svc.cfg.update(new JSONObject().put("wakeSound", "custom"));
        L.i("Đã lưu âm báo tự chọn (" + String.format(java.util.Locale.US, "%.1f", sec) + " giây)");
        return ok().put("seconds", sec).put("wakeSound", "custom");
    }

    private static Map<String, String> parseQuery(String q) {
        Map<String, String> m = new HashMap<>();
        if (q.isEmpty()) return m;
        for (String kv : q.split("&")) {
            int i = kv.indexOf('=');
            try {
                if (i > 0) m.put(URLDecoder.decode(kv.substring(0, i), "UTF-8"), URLDecoder.decode(kv.substring(i + 1), "UTF-8"));
                else m.put(URLDecoder.decode(kv, "UTF-8"), "");
            } catch (Exception ignored) { }
        }
        return m;
    }

    /** Thứ không bao giờ đổi trong một bản app: cho điện thoại giữ lại 30 ngày. */
    private static void writeCached(OutputStream out, String type, byte[] body) throws java.io.IOException {
        out.write(("HTTP/1.1 200 OK\r\nContent-Type: " + type + "\r\nContent-Length: " + body.length + "\r\nCache-Control: max-age=2592000\r\nConnection: close\r\n\r\n").getBytes("UTF-8"));
        out.write(body);
    }

    static void write(OutputStream out, int code, String type, byte[] body) throws java.io.IOException {
        String head = "HTTP/1.1 " + code + (code == 200 ? " OK" : code == 204 ? " No Content" : code == 502 ? " Bad Gateway" : " Not Found") + "\r\n"
                + "Content-Type: " + type + "\r\n"
                + "Content-Length: " + body.length + "\r\n"
                + "Access-Control-Allow-Origin: *\r\n"
                + "Access-Control-Allow-Headers: Content-Type\r\n"
                + "Cache-Control: no-store\r\n"
                + "Connection: close\r\n\r\n";
        out.write(head.getBytes("UTF-8"));
        out.write(body);
    }

    private static JSONObject ok() throws Exception { return new JSONObject().put("ok", true); }

    /** Trả về null nghĩa là gửi nhật ký dạng văn bản. */
    private FreeTest free;
    JSONObject api(String name, JSONObject in) throws Exception {
        if (!svc.key.on() && Activation.needs(name, in.optString("action"), in.optBoolean("add") || in.has("bands"))) throw new Activation.NeedKey();
        switch (name) {
            case "status": return svc.status();
            case "chat": return svc.chat();
            case "asrtest": {                                      // đo thử nhận giọng nói ngay trên loa
                String act = in.optString("action");
                if (act.equals("start")) svc.asr.start(false);
                else if (act.equals("mic")) svc.asr.start(true);
                else if (act.equals("delete")) svc.asr.delete();
                return svc.asr.json();
            }
            case "device":
                if ("reboot".equals(in.optString("action"))) { svc.rebootDevice(); return ok(); }
                return svc.device.json(svc.getFilesDir()).put("ok", true);
            case "config":
                if (in.length() > 0) {
                    java.util.List<String> no = svc.cfg.set(in);
                    if (!no.isEmpty()) { if (quickOnly(in)) svc.onQuickChange(); else svc.onConfigChanged(); return svc.cfg.toJson().put("_need", new org.json.JSONArray(no)); }
                    if (quickOnly(in)) svc.onQuickChange();     // đèn, ngẫu nhiên / lặp lại...: áp dụng ngay, không nối lại Xiaozhi
                    else { L.i("Đã lưu cài đặt"); svc.onConfigChanged(); }
                }
                return svc.cfg.toJson();
            case "listen": svc.requestListen(); return ok();
            case "stoplisten": svc.stopAll(); return ok();
            case "toggle": svc.toggleListen(); return ok();
            case "interrupt": if (!svc.interruptAndListen()) svc.stopAll(); return ok();   // đang nói: ngắt lời, nghe câu mới
            case "button": svc.hardwareButton(); return ok();                 // giống bấm nút trên đầu loa
            case "wakelearn":                                                  // dạy loa nhận giọng gọi của người dùng
                if ("start".equals(in.optString("action"))) svc.learnVoice();
                else if ("clear".equals(in.optString("action"))) svc.forgetVoice();
                return ok().put("now", svc.learnNow).put("samples", svc.voice().count());
            case "btnlearn": {                                                 // dạy loa nhận nút: chờ bấm nút trong 15 giây
                if ("reset".equals(in.optString("action"))) { svc.cfg.update(new JSONObject().put("btnScan", "")); return ok(); }
                int code = svc.btnReader.learn(15000);
                if (code < 0) throw new Exception("Không thấy nút nào được bấm trong 15 giây");
                svc.cfg.update(new JSONObject().put("btnScan", String.valueOf(code)));
                L.i("Đã ghi nhớ nút trên loa: mã quét " + code);
                return ok().put("code", code);
            }
            case "led": {                                                      // xem thử một mã/hiệu ứng đèn
                String code = in.optString("code").trim();
                if (!code.matches("[0-9]+(\\s*,\\s*[0-9]+)*")) throw new Exception("Mã đèn phải là số, ví dụ 501 hoặc 505,309,503");
                svc.led.show(code, true);
                return ok().put("available", svc.led.available);
            }
            case "ask": {
                String t = in.optString("text").trim();
                if (t.isEmpty()) throw new Exception("Hãy nhập câu hỏi");
                String a = svc.askAndWait(t);
                return ok().put("answer", a).put("turn", svc.turn);
            }
            case "vivut": {                                         // giọng đọc tạo ngay trên loa (ViVút): đo, nghe thử, xóa
                String a = in.optString("action");
                Vivut v = svc.speaker.vivut;
                if (a.equals("start")) v.start();
                else if (a.equals("nghe")) v.hear("Chào bạn, mình là trợ lý trên loa. Giọng này được tạo ngay trên loa, không cần mạng.");
                else if (a.equals("delete")) v.delete();
                return v.json();
            }
            case "giong": {                                         // giọng đọc làm trên máy tính trong nhà (VieNeu-TTS)
                String a = in.optString("action");
                PcVoice pc = svc.speaker.pc;
                if (a.equals("cho")) return pc.poll(in);
                if (a.equals("loi")) { pc.fail(in.optString("id"), in.optString("error")); return ok(); }
                if (a.equals("test")) {
                    if (!pc.on()) throw new Exception("Chưa thấy máy tính sẵn sàng. Mở chương trình giọng đọc trên máy tính, đợi nó báo “Xong” rồi bấm lại");
                    svc.sayAsync("Chào bạn, mình là trợ lý trên loa. Từ giờ mình đọc bằng giọng này nhé.");
                }
                return pc.json();
            }
            case "azure":                                          // giọng đọc Microsoft Azure: tình trạng, nghe thử
                if ("test".equals(in.optString("action"))) {
                    if (svc.cfg.s("azKey").trim().isEmpty()) throw new Exception("Hãy dán key Azure trước");
                    svc.speaker.azure.retry();
                    long t0 = Net.up();
                    try { svc.speaker.azure.get("Dạ, mình nghe đây."); } catch (Exception e) { throw new Exception(svc.speaker.azure.error); }
                    long ms = Net.up() - t0;
                    svc.sayAsync("Chào bạn, mình là trợ lý trên loa. Từ giờ mình đọc bằng giọng này nhé.");
                    return svc.speaker.azure.json().put("ms", ms);
                }
                return svc.speaker.azure.json();
            case "say": {
                String t = in.optString("text").trim();
                if (t.isEmpty()) throw new Exception("Hãy nhập câu cần đọc vào ô trước khi bấm Đọc");
                svc.sayAsync(t);
                return ok();
            }
            case "play": {
                String u = in.optString("url").trim();
                if (u.isEmpty()) u = svc.cfg.s("radioUrl");
                if (u.isEmpty()) throw new Exception("Hãy nhập tên bài hát hoặc dán link vào ô trước khi bấm Phát");
                boolean idle = svc.quietNow();
                String title = svc.player.playInput(u);
                if (idle) svc.greet(u.startsWith("radio:"));
                return ok().put("title", title);
            }
            case "bgm":                                            // nhạc nền trên loa
                if ("stop".equals(in.optString("action"))) { svc.bgm.stop(); return ok().put("bgm", ""); }
                if ("get".equals(in.optString("action"))) {      // điện thoại sắp phát: loa tải sẵn, cho biết chỗ lặp (giây)
                    svc.bgm.file(in.optString("id"));
                    return ok().put("from", Bgm.PRE / (double) Bgm.RATE).put("len", Bgm.SONGS.get(in.optString("id")).frames / (double) Bgm.RATE);
                }
                svc.bgm.play(in.optString("id"));
                return ok().put("bgm", svc.bgm.playing());
            case "stop": svc.player.stop(); svc.bgm.stop(); svc.speaker.stop(); return ok();
            case "next": svc.player.next(); return ok();
            case "prev": svc.player.prev(); return ok();
            case "pause": return ok().put("playing", svc.player.togglePause());
            case "seek": svc.player.seek(in.optLong("ms", 0)); return ok();
            case "jump": svc.player.jumpTo(in.optInt("index", 0)); return ok();
            case "search": {                                       // tìm để hiện danh sách có ảnh bìa
                String q = in.optString("q").trim();
                if (q.isEmpty()) throw new Exception("Hãy nhập tên bài hát");
                org.json.JSONArray a = new org.json.JSONArray();
                for (Music.Item it : svc.music.searchList(q, in.optString("src", "youtube"))) a.put(it.json());
                return ok().put("items", a);
            }
            case "playitem": {                                     // bấm "Phát" / "+" trên danh sách kết quả
                org.json.JSONArray a = in.optJSONArray("items");
                if (a == null || a.length() == 0) throw new Exception("Chưa chọn bài");
                java.util.List<Music.Item> list = new java.util.ArrayList<>();
                for (int i = 0; i < a.length(); i++) list.add(Music.Item.from(a.getJSONObject(i)));
                if (in.optBoolean("add")) return ok().put("position", svc.player.enqueue(list.get(0)));
                boolean idle = svc.quietNow();
                svc.player.playList(list, in.optInt("index", 0));
                if (idle) svc.greet(false);
                return ok().put("title", list.get(Math.max(0, Math.min(in.optInt("index", 0), list.size() - 1))).title);
            }
            case "queue": {
                org.json.JSONArray a = new org.json.JSONArray();
                for (Music.Item it : svc.player.queue()) a.put(it.json());
                return ok().put("items", a).put("index", svc.player.index());
            }
            case "ledscan": {                                      // dò mã hiệu ứng đèn có sẵn của loa
                java.util.List<Integer> codes = new java.util.ArrayList<>();
                for (String part : in.optString("codes", "200-212,250-256,300-312,500-506").split(",")) {
                    String p = part.trim();
                    if (p.isEmpty()) continue;
                    String[] ab = p.split("-");
                    int a = Integer.parseInt(ab[0].trim()), b = ab.length > 1 ? Integer.parseInt(ab[1].trim()) : a;
                    for (int c = a; c <= b && codes.size() < 400; c++) codes.add(c);
                }
                svc.ledScan(codes, Math.max(1000, Math.min(10000, in.optInt("ms", 3000))));
                return ok().put("scanning", svc.ledScanning).put("count", codes.size());
            }
            case "otherapps": {                                     // app cài thêm có thể tranh mic
                if ("set".equals(in.optString("action"))) svc.others.set(in.optString("pkg"), in.optBoolean("off"));
                if ("stock".equals(in.optString("action"))) {
                    svc.others.lockStock(in.optBoolean("off"));
                    svc.cfg.update(new JSONObject().put("stockLock", String.valueOf(in.optBoolean("off"))).put("stockReleased", "false"));
                    if (in.optBoolean("off")) svc.mic.abort = true;      // trợ lý gốc vừa nhả mic: mở lại mic
                }
                return ok().put("stock", svc.others.stock()).put("others", svc.others.list());
            }
            case "silenceothers": svc.silenceOthers(); return ok().put("still", svc.otherAppPlaying());
            case "musiccheck": {                                  // kiểm tra máy chủ nhạc trên máy tính
                String ms = svc.cfg.s("musicServer").trim().replaceAll("/+$", "");
                if (ms.isEmpty()) throw new Exception("Chưa nhập địa chỉ máy chủ nhạc");
                try {
                    Net.Resp r = Net.send(Net.open(ms + "/health", "GET"), null, 4000, 8000);
                    JSONObject h = new JSONObject(r.text());
                    return ok().put("yt_dlp", h.optString("yt_dlp")).put("ffmpeg", h.optBoolean("ffmpeg"))
                            .put("cookies", h.optBoolean("cookies"));
                } catch (Exception e) {
                    throw new Exception("Không kết nối được máy chủ nhạc ở " + ms
                            + ". Kiểm tra máy tính đang bật, đang chạy máy chủ nhạc và cùng mạng WiFi với loa.");
                }
            }
            case "volume":
                if (in.has("percent")) svc.setVolume(in.optInt("percent", svc.getVolume()));
                return ok().put("volume", svc.getVolume());
            case "reset": svc.claude.reset(); svc.oa.reset(); return ok();
            case "oaspeed":                                        // đo model nào trả lời nhanh, chọn model vừa đo
                if ("start".equals(in.optString("action"))) svc.oaSpeed.start();
                else if ("use".equals(in.optString("action"))) { svc.oaSpeed.use(in.optString("base"), in.optString("model")); svc.onQuickChange(); }
                return svc.oaSpeed.json();
            case "models": {
                org.json.JSONArray arr = new org.json.JSONArray();
                for (String m : svc.oa.listModels()) arr.put(m);
                return ok().put("models", arr);
            }
            case "stt": {                                          // nói thử một câu, mọi dịch vụ đã có khóa cùng nghe để so
                if (!svc.stt.any()) throw new Exception("Hãy dán khóa của ít nhất một dịch vụ trước");
                if (svc.xiaozhi.isActive() || svc.sayingNow()) throw new Exception("Loa đang trò chuyện, đợi xong rồi thử lại");
                svc.micPaused = true;
                svc.mic.abort = true;
                try {
                    svc.player.duck(true);
                    Thread.sleep(300);                                // vòng chờ "loa ơi" nhả mic xong mới ghi
                    svc.mic.abort = false;
                    svc.speaker.beep(true);
                    byte[] w = svc.mic.recordUtterance(8000, 1000, 10000);
                    if (w == null) throw new Exception("Không nghe thấy bạn nói gì, thử lại gần loa hơn");
                    return ok().put("rows", svc.stt.compare(w)).put("sec", Math.round((w.length - 44) / 3200.0) / 10.0);
                } finally { svc.micPaused = false; svc.player.duck(false); }
            }
            case "mictest": {
                svc.micPaused = true;
                svc.mic.abort = true;
                try {
                    Object[] r = svc.mic.recordFixed(3000);
                    if (r == null) throw new Exception("Không mở được mic với nguồn " + svc.cfg.s("micSource"));
                    if (in.optBoolean("play") || "1".equals(in.optString("play"))) svc.speaker.playWav((byte[]) r[0]);
                    return ok().put("rate", svc.mic.lastRate).put("avg", r[1]).put("max", r[2])
                            .put("vadMin", svc.cfg.i("vadMin"));
                } finally {
                    svc.micPaused = false;
                }
            }
            case "update": {                                       // tự cập nhật (OTA)
                final Updater u = svc.updater;
                String act = in.optString("action");
                if (act.equals("seen")) { u.newsSeen(); return ok(); }
                if (act.equals("check")) u.check();
                else if (act.equals("install")) {
                    if (!u.hasNewer()) u.check();
                    if (!u.hasNewer()) throw new Exception("Đang dùng bản mới nhất (" + u.currentName() + ")");
                    new Thread(new Runnable() { @Override public void run() {
                        try { u.installLatest(); } catch (Throwable e) { L.i("Cập nhật lỗi: " + e.getMessage()); }
                    } }, "ota-now").start();
                } else if (act.equals("rollback")) {
                    if (!u.canRollback()) throw new Exception("Không có bản trước để quay về");
                    new Thread(new Runnable() { @Override public void run() {
                        try { u.rollback("người dùng bấm quay về"); } catch (Throwable e) { L.i("Quay về bản trước lỗi: " + e.getMessage()); }
                    } }, "rollback-now").start();
                } else if (act.equals("method")) {
                    return ok().put("method", u.method());
                }
                Updater.Info i = u.latest;
                JSONObject r = ok().put("current", u.currentName()).put("currentCode", u.currentCode())
                        .put("status", u.status).put("working", u.working).put("percent", u.percent)
                        .put("url", u.url()).put("defaultUrl", Updater.urlsFor(svc.cfg.s("updateChannel"))[0]).put("newer", u.hasNewer())
                        .put("channel", svc.cfg.s("updateChannel")).put("canRollback", u.canRollback()).put("prevName", u.prevName());
                r.put("urls", new org.json.JSONArray(java.util.Arrays.asList(u.sources())));
                if (i != null) r.put("latest", i.versionName).put("latestCode", i.versionCode).put("notes", i.notes);
                return r;
            }
            case "wakesound": {                                    // nghe thử âm báo đang chọn
                new Thread(new Runnable() { @Override public void run() { svc.speaker.wakeSound(); } }, "wake-test").start();
                return ok().put("wakeSound", svc.cfg.s("wakeSound")).put("custom", svc.speaker.customWakeFile().exists());
            }
            case "log": return null;
            case "ping": return ok();
            case "claudeusage":                                    // token / tiền Claude đã dùng + bảng giá model
                return svc.claude.usage.json(System.currentTimeMillis(), svc.claude.tz()).put("ok", true)
                        .put("limitDay", svc.claude.dayLimit()).put("limitMonth", svc.claude.monthLimit());
            case "alarmtest": {                                    // nghe thử âm báo thức
                new Thread(new Runnable() { @Override public void run() { svc.speaker.alarmSound(); } }, "alarm-test").start();
                return ok().put("custom", svc.speaker.alarmFile().exists());
            }
            case "sleep": {                                        // chế độ ngủ, âm thanh thư giãn
                String act = in.optString("action");
                if (act.equals("catalog")) return SleepMode.catalog();
                if (act.equals("start") || act.equals("play")) {
                    svc.bgm.stop();
                    java.util.Map<String, Integer> m = Ambient.mix(in.optString("mix"));
                    int min = in.has("min") ? in.optInt("min") : -1;
                    if (act.equals("start")) { svc.sleep.start(m, min); if (svc.cfg.b("voiceDone")) svc.sayAsync(svc.goodNight()); } else { if (m.isEmpty()) throw new Exception("Chưa chọn âm thanh nào"); svc.sleep.play(m, min); }
                } else if (act.equals("set")) svc.sleep.set(in.optString("id"), in.optInt("vol"));
                else if (act.equals("timer")) svc.sleep.timer(in.optInt("min"));
                else if (act.equals("stop")) svc.sleep.stop(2);
                else if (act.equals("hush")) svc.sleep.hush(1.5);
                Commands.ambientOn = svc.sleep.on();
                return svc.sleep.json().put("ok", true);
            }
            case "notes": {                                        // lịch và ghi chú
                String act = in.optString("action");
                if (act.equals("save")) { Notes.Note n = svc.notes.put(Notes.Note.from(in.getJSONObject("note"))); return ok().put("id", n.id).put("message", Notes.confirm(n, System.currentTimeMillis(), svc.tz())); }
                if (act.equals("delete")) { if (!svc.notes.delete(in.optInt("id"))) throw new Exception("Không còn ghi chú này"); return ok(); }
                if (act.equals("read")) { int d = in.optInt("date"); svc.sayAsync(svc.notes.describe(d, d, System.currentTimeMillis(), svc.tz())); return ok(); }
                int y = in.optInt("y"), mo = in.optInt("m");
                if (y < 1900 || y > 2100 || mo < 1 || mo > 12) throw new Exception("Tháng không hợp lệ");
                int first = Days.key(y, mo, 1), k0 = Days.plus(first, -Days.dow(Days.cal(first, svc.tz())), svc.tz());
                org.json.JSONArray days = new org.json.JSONArray();
                java.util.List<Notes.Note> all = svc.notes.view();
                for (int i = 0, k = k0; i < 42; i++, k = Days.plus(k, 1, svc.tz())) {
                    int[] l = Lunar.fromSolar(k % 100, k / 100 % 100, k / 10000);
                    org.json.JSONArray ids = new org.json.JSONArray();
                    for (Notes.Note n : all) if (n.on(k, svc.tz())) ids.put(n.id);
                    days.put(new org.json.JSONArray().put(k).put(l[0]).put(l[1]).put(l[3]).put(ids));
                }
                org.json.JSONArray list = new org.json.JSONArray();
                for (Notes.Note n : all) list.put(n.json());
                return ok().put("today", Days.today(System.currentTimeMillis(), svc.tz())).put("days", days).put("notes", list);
            }
            case "sounds": {                                       // kho âm báo
                String act = in.optString("action"), id = in.optString("id");
                final Sounds so = svc.speaker.sounds;
                if (act.equals("edit")) {
                    so.edit(id, in);
                    useLibrary(in.optBoolean("wake"), in.optBoolean("bye"));
                } else if (act.equals("end")) new Thread(new Runnable() { @Override public void run() { svc.speaker.endSound(); } }, "end-test").start();
                else if (act.equals("alarm")) { final String m = id.isEmpty() || id.equals("same") ? svc.cfg.s("alarmSound") : id; svc.speaker.stop(); new Thread(new Runnable() { @Override public void run() { svc.speaker.alarmSound(m, null); } }, "alarm-test").start(); }
                else if (act.equals("delete")) so.delete(id);
                else if (act.equals("clear")) so.clear();
                else if (act.equals("play")) {
                    final String pid = id;
                    if (Tones.make(pid) == null && !so.file(pid).exists()) throw new Exception("Không còn âm thanh này");
                    new Thread(new Runnable() { @Override public void run() { try { svc.speaker.preview(pid, so.file(pid)); } catch (Throwable e) { L.i("Nghe thử: " + e); } } }, "preview").start();
                }
                return ok().put("list", so.json()).put("wakeSound", svc.cfg.s("wakeSound")).put("endSound", svc.cfg.s("endSound"));
            }
            case "ledfx": return Lights.catalog();                  // danh sách hiệu ứng, dải màu, kiểu vành
            case "ledtest":
                if ("retry".equals(in.optString("action"))) { svc.cfg.update(new JSONObject().put("ledPix", "auto")); svc.lights.retry(); }
                else if ("next".equals(in.optString("action"))) svc.lights.next();
                else svc.lights.test();
                return ok().put("info", svc.lights.info());
            case "devices": {                                      // thiết bị thông minh trong nhà
                String act = in.optString("action"), key = in.optString("key");
                if (act.equals("scan")) svc.devices.scan();
                else if (act.equals("rename")) { if (!svc.devices.rename(key, in.optString("name"))) throw new Exception("Không còn thiết bị này"); }
                else if (act.equals("forget")) svc.devices.forget(key);
                else if (act.equals("refresh")) svc.devices.refresh();
                else if (act.equals("key")) svc.devices.setKey(key, in.optString("secret"));
                else if (act.equals("tuya")) { int[] n = svc.devices.cloud(in.optString("id"), in.optString("secret"), in.optString("region")); return svc.devices.json().put("keys", n[0]).put("match", n[1]); }
                else if (act.equals("lights")) { String a = svc.devices.voice(in.optBoolean("on") ? "bật tất cả đèn" : "tắt tất cả đèn"); if (a == null) throw new Exception("Chưa có đèn nào điều khiển được"); return svc.devices.json().put("message", a); }
                else if (act.equals("set")) {
                    Control.Cmd c = new Control.Cmd();
                    if (in.has("on")) c.on = in.optBoolean("on");
                    c.bright = Math.min(100, in.optInt("bright", -1)); c.temp = in.optInt("temp", -1); c.ch = in.optInt("ch", -1);
                    String col = in.optString("rgb");
                    if (col.matches("#[0-9a-fA-F]{6}")) c.rgb = Integer.parseInt(col.substring(1), 16);
                    if (c.on == null && !c.level()) throw new Exception("Thiếu lệnh");
                    svc.devices.control(key, c);
                }
                return svc.devices.json();
            }
            case "freetest": {                                     // loa của chủ app: xem bản Free dùng được gì
                if (!svc.key.owner()) throw new Exception("Chỉ có trên loa của chủ app");
                synchronized (this) { if (free == null) free = new FreeTest(svc, this); }
                String act = in.optString("action");
                if (act.equals("start")) free.start();
                if (act.equals("sim") || act.equals("unsim")) { svc.key.sim(act.equals("sim")); svc.keyChanged(); }
                return free.json();
            }
            case "labseen": svc.streak.fresh(false); return ok();
            case "key": {                                          // key của loa
                if (!in.optString("key").trim().isEmpty()) { svc.key.enter(in.optString("key")); svc.onConfigChanged(); }
                else if (in.optString("action").equals("report")) svc.report.now(svc.key.code(), svc.updater.currentName(), svc.keyState(), svc.key.end());
                else svc.lockCheck(true);
                return svc.key.json().put("sent", svc.report.sent).put("sentErr", svc.report.problem).put("web", svc.key.owner() && Report.ban >= 4 ? Report.url() + "?web=1" : "");
            }
            case "mail": {                                         // tin nhắn với người phát hành app
                String act = in.optString("action");
                if (act.equals("send")) svc.inbox.send(in.optString("text"), in.optString("to", "*"));
                else if (act.equals("read")) svc.inbox.read();
                else svc.inbox.look();
                return svc.inbox.json();
            }
            case "ytcode": { YtCast y = svc.yt; if (y == null) throw new Exception("Hãy bật “Nút truyền của YouTube” trước"); return ok().put("code", y.tvCode()); }      // mã TV để nối bằng tay
            case "wifi": {                                         // tìm và kết nối WiFi
                String act = in.optString("action");
                JSONObject r = ok();
                switch (act) {
                    case "scan": r.put("list", svc.wifi.scan()); break;
                    case "ap": svc.hotspot.toggle(); break;             // bật / tắt loa phát WiFi
                    case "connect": if (Net.hotspot) { svc.hotspot.join(in.optString("ssid").trim(), in.optString("password"), in.optString("sec", "psk")); break; }
                        svc.wifi.connect(in.optString("ssid").trim(), in.optString("password"), in.optString("sec", "psk")); break;
                    case "forget": if (!svc.wifi.forget(in.optString("ssid"))) throw new Exception("Không quên được mạng này (mạng đang dùng thì không quên)"); break;
                    default: break;
                }
                return r.put("info", svc.wifi.info()).put("saved", svc.wifi.saved());
            }
            case "playlists": {                                    // danh sách phát tự tạo + nghe dở
                String act = in.optString("action"), plName = in.optString("name").trim();
                String msg = null;
                switch (act) {
                    case "save": {
                        java.util.List<Music.Item> q = svc.player.queue();
                        if (q.isEmpty() || svc.player.title().isEmpty()) throw new Exception("Chưa có bài nào đang phát để lưu");
                        msg = "Đã lưu " + q.size() + " bài vào “" + svc.playlists.put(plName, q) + "”";
                        break;
                    }
                    case "import": {
                        String link = in.optString("url").trim();
                        if (!link.matches("(?i)https?://.+")) throw new Exception("Hãy dán link playlist YouTube hoặc NhacCuaTui");
                        java.util.List<Music.Item> items = svc.music.resolve(link);
                        if (plName.isEmpty()) plName = items.size() > 0 ? "Playlist " + (svc.playlists.json().length() + 1) : "";
                        msg = "Đã nhập " + items.size() + " bài vào “" + svc.playlists.put(plName, items) + "”";
                        break;
                    }
                    case "play": {
                        java.util.List<Music.Item> l = svc.playlists.get(plName);
                        if (l == null) throw new Exception("Không có danh sách này");
                        boolean idle = svc.quietNow();
                        svc.player.playList(l, in.optInt("index", 0));
                        if (idle) svc.greet(false);
                        break;
                    }
                    case "delete": svc.playlists.remove(plName); break;
                    case "resume": {
                        Music.Item m = svc.playlists.markItem(in.optString("q"));
                        if (m == null) throw new Exception("Không còn bài này");
                        java.util.List<Music.Item> one = new java.util.ArrayList<>();
                        one.add(m);
                        svc.player.playList(one, 0);
                        break;
                    }
                    case "unmark": svc.playlists.unmark(in.optString("q")); break;
                    default: break;
                }
                JSONObject r = ok().put("lists", svc.playlists.json()).put("marks", svc.playlists.marksJson());
                return msg == null ? r : r.put("message", msg);
            }
            case "eq": {                                           // bộ chỉnh âm
                org.json.JSONArray b = in.optJSONArray("bands");
                if (b != null) {
                    StringBuilder sb = new StringBuilder();
                    for (int i = 0; i < b.length() && i < 32; i++) sb.append(i > 0 ? "," : "").append(b.optInt(i));
                    svc.cfg.update(new JSONObject().put("eqBands", sb.toString()).put("eqPreset", "custom").put("eqOn", "true"));
                    svc.eq.apply(svc.cfg);
                }
                return ok().put("eq", svc.eq.info(svc.cfg)).put("eqPreset", svc.cfg.s("eqPreset")).put("eqOn", svc.cfg.s("eqOn"));
            }
            case "hatest": {                                       // thử nối Home Assistant
                JSONObject r = ok().put("mqtt", svc.ha.mqttStatus);
                if (svc.ha.voiceEnabled()) r.put("voice", svc.ha.check());
                else r.put("voice", "chưa nhập địa chỉ và mã truy cập");
                String t = in.optString("text").trim();
                if (!t.isEmpty()) { String a = svc.tryHome(t); r.put("answer", a == null ? "(Home Assistant không hiểu câu này)" : a); }
                return r;
            }
            case "errors":                                         // lỗi đã lưu (còn sau khi khởi động lại)
                if ("clear".equals(in.optString("action"))) { L.clearErrors(); L.i("Đã xóa nhật ký lỗi"); }
                return ok().put("text", L.errors()).put("count", L.errorCount());
            case "timers": {                                       // hẹn giờ / báo thức / nhắc việc
                String act = in.optString("action");
                String msg = null;
                if (act.equals("add")) {
                    String t = in.optString("text").trim();
                    if (t.isEmpty()) throw new Exception("Hãy nhập câu hẹn giờ, ví dụ: báo thức 6 giờ 30 sáng");
                    Timers.Spec sp = Timers.parse(t, System.currentTimeMillis(), svc.tz());
                    if (sp == null || !"add".equals(sp.op))
                        throw new Exception("Chưa hiểu câu này. Ví dụ: “hẹn giờ 10 phút”, “báo thức 6 giờ sáng mở VOV”, “nhắc tôi uống thuốc lúc 8 giờ tối”, “tắt nhạc sau 30 phút”");
                    if (Timers.ALARM.equals(sp.kind) || Timers.REMIND.equals(sp.kind)) svc.allowAlarm();
                    msg = svc.timerCommand(t);
                } else if (act.equals("cancel")) {
                    if (!svc.timers.cancelId(in.optInt("id", -1))) throw new Exception("Không còn mục này");
                } else if (act.equals("alarm")) {                     // tạo / sửa báo thức bằng bảng chọn
                    if (in.getJSONObject("alarm").optInt("id") <= 0) svc.allowAlarm();
                    if (!svc.key.on() && in.getJSONObject("alarm").optJSONObject("opt") != null) in.getJSONObject("alarm").getJSONObject("opt").remove("sound");
                    Timers.Entry e = svc.timers.saveAlarm(in.getJSONObject("alarm"), System.currentTimeMillis(), svc.tz());
                    msg = (Timers.REMIND.equals(e.kind) ? "Nhắc " + e.label + " " : "Báo thức ") + Timers.speakTime(e.at, System.currentTimeMillis(), svc.tz()) + (e.days != 0 ? ", " + Days.maskText(e.days) : "") + ".";
                } else if (act.equals("toggle")) svc.timers.toggle(in.optInt("id"), in.optBoolean("on"), System.currentTimeMillis(), svc.tz());
                else if (act.equals("skip")) svc.timers.skip(in.optInt("id"), svc.tz());
                else if (act.equals("snooze")) { if (!svc.snoozeNow(Math.max(1, in.optInt("min", svc.cfg.i("alarmSnooze"))))) throw new Exception("Không có báo thức nào đang kêu"); }
                else if (act.equals("stop")) {
                    if (svc.ringing) { svc.ringing = false; svc.speaker.stop(); } else svc.stopAll();
                }
                JSONObject r = ok().put("items", svc.timers.json(System.currentTimeMillis(), svc.tz()));
                return msg != null ? r.put("message", msg) : r;
            }
            case "fav": {                                          // bài yêu thích
                String act = in.optString("action");
                if (act.equals("add")) {
                    Music.Item cur = svc.player.current();
                    if (cur == null) throw new Exception("Chưa phát bài nào");
                    svc.favs.add(cur);
                } else if (act.equals("toggle")) {
                    Music.Item cur = svc.player.current();
                    if (cur == null) throw new Exception("Chưa phát bài nào");
                    if (!svc.favs.remove(cur.q)) svc.favs.add(cur);
                } else if (act.equals("remove")) {
                    svc.favs.remove(in.optString("q"));
                } else if (act.equals("play")) {
                    java.util.List<Music.Item> l = svc.favs.list();
                    if (l.isEmpty()) throw new Exception("Danh sách yêu thích còn trống");
                    boolean idle = svc.quietNow();
                    svc.player.playList(l, in.optInt("index", 0));
                    if (idle) svc.greet(false);
                }
                return ok().put("items", svc.favs.json()).put("fav", svc.favs.has(svc.player.current()));
            }
            case "weather": {                                      // xem thử thời tiết (trang cài đặt)
                if (in.optString("action").equals("page")) return svc.weather.page();
                if (in.optString("action").equals("places")) return ok().put("list", Weather.places());
                if (in.optString("action").equals("find")) return ok().put("list", Weather.find(in.optString("q").trim()));
                String a = svc.weather.answer(in.optString("place").trim(), in.optInt("day", 0), false);
                if (in.optBoolean("say")) svc.sayAsync(a);
                return ok().put("text", a);
            }
            default: throw new Exception("Không có API: " + name);
        }
    }
}
