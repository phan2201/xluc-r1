package vn.r1.troly;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.net.DatagramPacket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.MulticastSocket;
import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Loa nhận nhạc từ điện thoại qua DLNA / UPnP (MediaRenderer): chọn "XLUC R1" trong app nhạc có nút truyền
 * (BubbleUPnP, VLC, Windows "Cast to device"…). SSDP trên 239.255.255.250:1900, mô tả + điều khiển ở /dlna/ của trang web.
 */
public final class Dlna {
    static final String GROUP = "239.255.255.250";
    static final int SSDP_PORT = 1900;
    static final String DEVICE = "urn:schemas-upnp-org:device:MediaRenderer:1";
    static final String AVT = "urn:schemas-upnp-org:service:AVTransport:1";
    static final String RC = "urn:schemas-upnp-org:service:RenderingControl:1";
    static final String CM = "urn:schemas-upnp-org:service:ConnectionManager:1";
    static final String SINK = "http-get:*:audio/mpeg:*,http-get:*:audio/mp3:*,http-get:*:audio/mp4:*,http-get:*:audio/x-m4a:*,"
            + "http-get:*:audio/aac:*,http-get:*:audio/x-aac:*,http-get:*:audio/flac:*,http-get:*:audio/x-flac:*,http-get:*:audio/wav:*,"
            + "http-get:*:audio/x-wav:*,http-get:*:audio/ogg:*,http-get:*:application/ogg:*,http-get:*:audio/opus:*,http-get:*:audio/webm:*,"
            + "http-get:*:audio/vnd.wave:*,http-get:*:audio/wave:*,http-get:*:audio/x-mp3:*,http-get:*:audio/x-mpeg:*,http-get:*:audio/m4a:*,http-get:*:audio/aacp:*,"
            + "http-get:*:audio/vnd.dlna.adts:*,http-get:*:audio/3gpp:*,http-get:*:audio/amr:*,http-get:*:application/vnd.apple.mpegurl:*,"
            + "http-get:*:audio/x-mpegurl:*,http-get:*:video/mp4:*";
    // Không khai audio/L16 và audio/*: trình phát không mở được PCM trần / WMA, khai ra thì điện thoại gửi đúng loại đó và loa im.

    /** Phần điều khiển loa mà DLNA cần (tách ra để kiểm thử không cần Android). */
    public interface Target {
        void play(String url, String title, String artist, String thumb);
        void resume();
        void pause();
        void stop();
        void seek(long ms);
        void next();
        void prev();
        int volume();
        void setVolume(int pct);
        /** PLAYING | PAUSED_PLAYBACK | STOPPED | TRANSITIONING */
        String state();
        long position();
        long duration();
        String currentUrl();
    }

    private final Target t;
    final String uuid;
    final String name;
    private volatile boolean on = false;
    private volatile MulticastSocket sock;
    private String uri = "", meta = "";
    private int muteVol = -1;
    volatile YtCast yt;                                     // nút truyền của YouTube dùng chung cổng tìm thiết bị
    boolean renderer = true;                                // false: chỉ mở cổng tìm thiết bị cho YouTube, không nhận nhạc DLNA
    private final Map<String, String> subs = new ConcurrentHashMap<>();    // SID -> địa chỉ gọi lại
    private final Map<String, Integer> seq = new ConcurrentHashMap<>();

    public Dlna(Target t, String name, File idFile) {
        this.t = t;
        this.name = name == null || name.trim().isEmpty() ? "XLUC R1" : name.trim();
        this.uuid = loadUuid(idFile);
    }

    static String loadUuid(File f) {
        try {
            if (f != null && f.exists()) {
                FileInputStream in = new FileInputStream(f);
                byte[] b = new byte[64];
                int n = in.read(b);
                in.close();
                String s = new String(b, 0, Math.max(0, n), "UTF-8").trim();
                if (s.matches("[0-9a-f-]{36}")) return s;
            }
            String s = UUID.randomUUID().toString();
            if (f != null) { FileOutputStream o = new FileOutputStream(f); o.write(s.getBytes("UTF-8")); o.close(); }
            return s;
        } catch (Exception e) { return UUID.nameUUIDFromBytes("xluc-r1".getBytes()).toString(); }
    }

    static String esc(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    static String unesc(String s) {
        if (s.contains("&#")) {                                    // &#38; &#x26;
            Matcher m = Pattern.compile("&#(x[0-9a-fA-F]{1,6}|[0-9]{1,7});").matcher(s);
            StringBuffer b = new StringBuffer();
            while (m.find()) {
                String g = m.group(1);
                int c = g.charAt(0) == 'x' ? Integer.parseInt(g.substring(1), 16) : Integer.parseInt(g);
                m.appendReplacement(b, Matcher.quoteReplacement(Character.isValidCodePoint(c) ? c == '&' ? "&amp;" : new String(Character.toChars(c)) : ""));
            }
            s = m.appendTail(b).toString();
        }
        return s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&");
    }

    /** Giá trị trong thẻ <name>...</name> (bỏ tiền tố namespace). */
    static String arg(String xml, String name) {
        Matcher m = Pattern.compile("(?s)<(?:\\w+:)?" + name + "(?:\\s[^>]*)?>(.*?)</(?:\\w+:)?" + name + ">").matcher(xml);
        if (!m.find()) return "";
        String v = m.group(1).trim();
        return v.startsWith("<![CDATA[") && v.endsWith("]]>") ? esc(v.substring(9, v.length() - 3)) : v;
    }

    /** Nhiều app gửi nguyên tên file ("Bài hát 1 [MV].mp3") trong địa chỉ: mã hóa phần không hợp lệ, giữ nguyên chỗ đã mã hóa. */
    static String cleanUrl(String u) {
        int host = u.indexOf('/', u.indexOf("://") + 3);
        if (host < 0) return u;
        StringBuilder b = new StringBuilder(u.substring(0, host));
        try {
            for (int i = host; i < u.length(); ) {
                int c = u.codePointAt(i), n = Character.charCount(c);
                boolean bad = c <= 0x20 || c > 0x7e || "\"<>\\^`{|}[]#".indexOf(c) >= 0 || c == '%' && !u.substring(i + 1, Math.min(u.length(), i + 3)).matches("[0-9a-fA-F]{2}");
                if (!bad) b.append((char) c); else for (byte x : u.substring(i, i + n).getBytes("UTF-8")) b.append(String.format(Locale.US, "%%%02X", x & 255));
                i += n;
            }
        } catch (java.io.UnsupportedEncodingException e) { return u; }
        return b.toString();
    }

    static String hms(long ms) {
        long s = Math.max(0, ms / 1000);
        return String.format(Locale.US, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60);
    }

    static long parseHms(String s) {
        try {
            String[] p = s.trim().split(":");
            double sec = 0;
            for (String x : p) sec = sec * 60 + Double.parseDouble(x);
            return Math.round(sec * 1000);
        } catch (Exception e) { return -1; }
    }

    // ------------------------------------------------------------------ SSDP

    String location(String ip, int port) { return "http://" + ip + ":" + port + "/dlna/desc.xml"; }

    /** Các loại mà loa trả lời / quảng bá: {ST/NT, USN, trang mô tả}. */
    List<String[]> targets() {
        List<String[]> l = new ArrayList<>();
        YtCast y = yt;
        if (y != null) { String v = "uuid:" + y.uuid, d = "/dial/desc.xml"; for (String s : new String[]{YtCast.SERVICE, YtCast.DEVICE, "upnp:rootdevice"}) l.add(new String[]{s, v + "::" + s, d}); l.add(new String[]{v, v, d}); }
        if (!renderer) return l;
        String u = "uuid:" + uuid;
        l.add(new String[]{"upnp:rootdevice", u + "::upnp:rootdevice"});
        l.add(new String[]{u, u});
        l.add(new String[]{DEVICE, u + "::" + DEVICE});
        for (String s : new String[]{AVT, RC, CM}) l.add(new String[]{s, u + "::" + s});
        return l;
    }

    /** Trả lời M-SEARCH; rỗng nếu không hỏi loại thiết bị này. */
    List<String> answers(String msearch, String ip, int port) {
        List<String> out = new ArrayList<>();
        if (!msearch.startsWith("M-SEARCH")) return out;
        Matcher m = Pattern.compile("(?im)^ST:\\s*(.+?)\\s*$").matcher(msearch);
        if (!m.find()) return out;
        String st = m.group(1);
        for (String[] x : targets()) {
            if (st.equals("ssdp:all") || st.equalsIgnoreCase(x[0])) {
                out.add("HTTP/1.1 200 OK\r\nCACHE-CONTROL: max-age=1800\r\nEXT:\r\nLOCATION: " + (x.length > 2 ? "http://" + ip + ":" + port + x[2] : location(ip, port))
                        + "\r\nSERVER: Android/5.1 UPnP/1.0 XLUC-R1/2\r\nST: " + x[0] + "\r\nUSN: " + x[1] + "\r\n\r\n");
            }
        }
        return out;
    }

    String notify(String nt, String usn, boolean alive, String ip, int port) { return notify(new String[]{nt, usn}, alive, ip, port); }
    private String notify(String[] x, boolean alive, String ip, int port) {
        String nt = x[0], usn = x[1];
        return "NOTIFY * HTTP/1.1\r\nHOST: " + GROUP + ":" + SSDP_PORT + "\r\n"
                + (alive ? "CACHE-CONTROL: max-age=1800\r\nLOCATION: " + (x.length > 2 ? "http://" + ip + ":" + port + x[2] : location(ip, port)) + "\r\nSERVER: Android/5.1 UPnP/1.0 XLUC-R1/2\r\n" : "")
                + "NT: " + nt + "\r\nNTS: ssdp:" + (alive ? "alive" : "byebye") + "\r\nUSN: " + usn + "\r\n\r\n";
    }

    public void start() {
        if (on) return;
        on = true;
        new Thread(new Runnable() { @Override public void run() { ssdpLoop(); } }, "dlna-ssdp").start();
    }

    public void stop() {
        if (!on) return;
        on = false;
        try { announce(false); } catch (Exception ignored) { }
        try { if (sock != null) sock.close(); } catch (Exception ignored) { }
    }

    public boolean running() { return on; }

    private volatile String problem = "", client = "", clientDid = "";
    private volatile long clientAt = 0;
    private volatile long tryAt = 0;                        // lúc bắt đầu mở bài điện thoại gửi, 0 = đã biết kết quả
    private volatile String failed = "";
    private volatile boolean others = false;                // có nghe thấy máy nào khác nói chuyện trong nhóm 239.255.255.250 không
    private volatile long upAt = 0;

    /** Có máy tìm thấy / kết nối tới loa: ghi lại để trang điều khiển cho biết hỏng ở khâu nào. */
    private void seen(String ip, String did) {
        if (ip == null || ip.isEmpty()) return;
        if (!ip.equals(client) || !did.equals(clientDid) && did.contains("kết nối")) L.i("DLNA: máy " + ip + " " + did);
        client = ip; clientDid = did; clientAt = Net.up();
    }

    /** Một câu cho trang điều khiển. */
    public String info() {
        if (!on) return "Đang tắt";
        if (!problem.isEmpty()) return problem;
        if (clientAt == 0) return "Đang bật, chưa có điện thoại nào tìm loa" + (!others && upAt > 0 && Net.up() - upAt > 180000 ? ". Loa cũng không nghe thấy máy nào khác tìm nhau trong WiFi: bộ phát WiFi có thể đang chặn (tắt “AP isolation / cách ly”, đừng dùng mạng khách)" : "");
        if (!failed.isEmpty()) return failed;
        long min = (Net.up() - clientAt) / 60000;
        return "Đang bật · máy " + client + " " + clientDid + (min < 1 ? " vừa xong" : " " + min + " phút trước");
    }

    private void announce(MulticastSocket s, String ip, boolean alive) throws Exception {
        InetAddress g = InetAddress.getByName(GROUP);
        for (String[] x : targets()) {
            byte[] b = notify(x, alive, ip, WebServer.port).getBytes("UTF-8");
            s.send(new DatagramPacket(b, b.length, g, SSDP_PORT));
        }
    }

    private void announce(boolean alive) throws Exception {
        MulticastSocket s = sock;
        if (s != null && Net.online()) announce(s, Net.ip(), alive);
    }

    static final long REJOIN_MS = 120000;

    /**
     * Một lượt mở cổng, tối đa 2 phút hoặc tới khi loa đổi địa chỉ, rồi vào nhóm lại từ đầu: trước đây vào nhóm một lần lúc khởi động
     * (WiFi chưa lên, hoặc nhầm card p2p0) rồi thôi, nên điện thoại tìm không thấy; vài bộ phát WiFi cũng quên thành viên sau vài phút.
     */
    private void ssdpRound(java.net.NetworkInterface ni, String ip, boolean first) throws Exception {
        MulticastSocket s = new MulticastSocket(null);
        sock = s;
        try {
            s.setReuseAddress(true);
            boolean busy = false;
            try { s.bind(new InetSocketAddress(SSDP_PORT)); }
            catch (java.net.BindException e) { busy = true; s.close(); s = new MulticastSocket(null); sock = s; s.bind(new InetSocketAddress(0)); }
            s.setTimeToLive(4);
            if (ni != null) s.setNetworkInterface(ni);
            if (!busy) {
                InetAddress g = InetAddress.getByName(GROUP);
                if (ni != null) s.joinGroup(new InetSocketAddress(g, SSDP_PORT), ni); else s.joinGroup(g);
            }
            s.setSoTimeout(1000);
            problem = busy ? "Cổng 1900 đang bị app khác chiếm: điện thoại có thể tìm loa lâu hơn" : "";
            if (first) L.i("DLNA: loa hiện tên “" + name + "” trong app nhạc có nút truyền tới loa (" + ip + (ni == null ? "" : ", " + ni.getName()) + ")" + (busy ? " — " + problem : ""));
            if (upAt == 0) upAt = Net.up();
            long end = Net.up() + REJOIN_MS, nextNotify = 0, nextIp = Net.up() + 5000, again = 0;
            List<Object[]> later = new ArrayList<>();                 // WiFi hay làm rơi gói UDP: trả lời lại lần nữa sau 0,3 giây
            byte[] buf = new byte[2048];
            while (on) {
                long now = Net.up();
                if (now >= end) return;
                if (!later.isEmpty() && now >= again) { for (Object[] x : later) try { s.send((DatagramPacket) x[0]); } catch (java.io.IOException ignored) { } later.clear(); }
                s.setSoTimeout(later.isEmpty() ? 1000 : 100);
                if (now >= nextIp) { if (!ip.equals(Net.ip())) return; nextIp = now + 5000; }
                if (now >= nextNotify) { announce(s, ip, true); nextNotify = now + (busy ? 8000 : 30000); }
                DatagramPacket p = new DatagramPacket(buf, buf.length);
                try { s.receive(p); } catch (SocketTimeoutException e) { continue; }
                if (!others && !p.getAddress().getHostAddress().equals(ip)) others = true;
                List<String> out = answers(new String(p.getData(), 0, p.getLength(), "UTF-8"), ip, WebServer.port);
                if (out.isEmpty()) continue;
                for (String a : out) {
                    byte[] b = a.getBytes("UTF-8");
                    DatagramPacket re = new DatagramPacket(b, b.length, p.getAddress(), p.getPort());
                    if (later.size() < 60) { if (later.isEmpty()) again = now + 300; later.add(new Object[]{re}); }
                    try { s.send(re); }
                    catch (java.io.IOException e) { L.i("DLNA: không trả lời được " + p.getAddress() + ": " + e.getMessage()); break; }
                }
                seen(p.getAddress().getHostAddress(), "đã tìm loa");
            }
        } finally { try { s.close(); } catch (Exception ignored) { } }
    }

    private void ssdpLoop() {
        int fails = 0;
        String last = "";
        while (on) {
            try {
                java.net.NetworkInterface ni = Net.iface();
                String ip = Net.ip();
                if (ni == null || Net.NO_IP.equals(ip)) { problem = "Chờ loa có mạng"; Thread.sleep(2000); continue; }
                ssdpRound(ni, ip, !ip.equals(last));
                last = ip;
                fails = 0;
            } catch (InterruptedException e) { return;
            } catch (Throwable e) {
                if (!on) return;
                problem = "Lỗi mạng DLNA, đang thử lại: " + e.getMessage();
                if (fails++ < 3) L.e("DLNA", e);
                try { Thread.sleep(Math.min(30000, 3000L * fails)); } catch (InterruptedException ie) { return; }
            }
        }
    }

    // ------------------------------------------------------------------ HTTP

    /** Kết quả trả về cho WebServer. */
    public static final class Resp {
        public final int code;
        public final String type, body;
        public final String[] headers;
        Resp(int code, String type, String body, String... headers) { this.code = code; this.type = type; this.body = body; this.headers = headers; }
    }

    static Resp xml(String body) { return new Resp(200, "text/xml; charset=\"utf-8\"", body); }

    public Resp handle(String method, String path, Map<String, String> h, String body) {
        if (!renderer) return new Resp(404, "text/plain", "DLNA đang tắt");
        seen(h.get("remote-addr"), path.endsWith("/control") ? "đã kết nối tới loa" : "đã thấy loa");
        try {
            if (path.equals("/dlna/desc.xml")) return xml(description());
            if (path.equals("/dlna/AVTransport.xml")) return xml(scpd(AVT_ACTIONS, AVT_VARS));
            if (path.equals("/dlna/RenderingControl.xml")) return xml(scpd(RC_ACTIONS, RC_VARS));
            if (path.equals("/dlna/ConnectionManager.xml")) return xml(scpd(CM_ACTIONS, CM_VARS));
            if (path.endsWith("/event")) return event(method, path, h);
            if (path.endsWith("/control")) {
                String sa = h.get("soapaction");
                if (sa == null) return fault(401, "Invalid Action");
                sa = sa.replace("\"", "").trim();
                int i = sa.indexOf('#');
                if (i < 0) return fault(401, "Invalid Action");
                return control(sa.substring(0, i), sa.substring(i + 1), body);
            }
        } catch (Exception e) {
            L.e("DLNA " + path, e);
            return fault(501, "Action Failed");
        }
        return new Resp(404, "text/plain", "Not found");
    }

    String description() {
        StringBuilder b = new StringBuilder("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<root xmlns=\"urn:schemas-upnp-org:device-1-0\" "
                + "xmlns:dlna=\"urn:schemas-dlna-org:device-1-0\"><specVersion><major>1</major><minor>0</minor></specVersion><device>"
                + "<deviceType>" + DEVICE + "</deviceType><friendlyName>" + esc(name) + "</friendlyName>"
                + "<manufacturer>XLUC</manufacturer><manufacturerURL>https://github.com/phan2201/xluc-r1</manufacturerURL>"
                + "<modelDescription>Loa Phicomm R1 chạy XLUC R1</modelDescription><modelName>XLUC R1</modelName><modelNumber>2</modelNumber>"
                + "<presentationURL>/</presentationURL><UDN>uuid:" + uuid + "</UDN><dlna:X_DLNADOC>DMR-1.50</dlna:X_DLNADOC><serviceList>");
        for (String[] s : new String[][]{{AVT, "AVTransport"}, {RC, "RenderingControl"}, {CM, "ConnectionManager"}}) {
            b.append("<service><serviceType>").append(s[0]).append("</serviceType><serviceId>urn:upnp-org:serviceId:").append(s[1])
             .append("</serviceId><SCPDURL>/dlna/").append(s[1]).append(".xml</SCPDURL><controlURL>/dlna/").append(s[1])
             .append("/control</controlURL><eventSubURL>/dlna/").append(s[1]).append("/event</eventSubURL></service>");
        }
        return b.append("</serviceList></device></root>").toString();
    }

    // Hành động: "Tên|vào:biến,...|ra:biến,..." — biến là tên trạng thái liên quan
    static final String[] AVT_ACTIONS = {
        "SetAVTransportURI|InstanceID:A_ARG_TYPE_InstanceID,CurrentURI:AVTransportURI,CurrentURIMetaData:AVTransportURIMetaData|",
        "GetMediaInfo|InstanceID:A_ARG_TYPE_InstanceID|NrTracks:NumberOfTracks,MediaDuration:CurrentMediaDuration,CurrentURI:AVTransportURI,"
            + "CurrentURIMetaData:AVTransportURIMetaData,NextURI:NextAVTransportURI,NextURIMetaData:NextAVTransportURIMetaData,"
            + "PlayMedium:PlaybackStorageMedium,RecordMedium:RecordStorageMedium,WriteStatus:RecordMediumWriteStatus",
        "GetTransportInfo|InstanceID:A_ARG_TYPE_InstanceID|CurrentTransportState:TransportState,CurrentTransportStatus:TransportStatus,CurrentSpeed:TransportPlaySpeed",
        "GetPositionInfo|InstanceID:A_ARG_TYPE_InstanceID|Track:CurrentTrack,TrackDuration:CurrentTrackDuration,TrackMetaData:CurrentTrackMetaData,"
            + "TrackURI:CurrentTrackURI,RelTime:RelativeTimePosition,AbsTime:AbsoluteTimePosition,RelCount:RelativeCounterPosition,AbsCount:AbsoluteCounterPosition",
        "GetDeviceCapabilities|InstanceID:A_ARG_TYPE_InstanceID|PlayMedia:PossiblePlaybackStorageMedia,RecMedia:PossibleRecordStorageMedia,RecQualityModes:PossibleRecordQualityModes",
        "GetTransportSettings|InstanceID:A_ARG_TYPE_InstanceID|PlayMode:CurrentPlayMode,RecQualityMode:CurrentRecordQualityMode",
        "GetCurrentTransportActions|InstanceID:A_ARG_TYPE_InstanceID|Actions:CurrentTransportActions",
        "Stop|InstanceID:A_ARG_TYPE_InstanceID|",
        "Play|InstanceID:A_ARG_TYPE_InstanceID,Speed:TransportPlaySpeed|",
        "Pause|InstanceID:A_ARG_TYPE_InstanceID|",
        "Seek|InstanceID:A_ARG_TYPE_InstanceID,Unit:A_ARG_TYPE_SeekMode,Target:A_ARG_TYPE_SeekTarget|",
        "Next|InstanceID:A_ARG_TYPE_InstanceID|",
        "Previous|InstanceID:A_ARG_TYPE_InstanceID|",
    };
    static final String[] AVT_VARS = {
        "TransportState|string|STOPPED,PLAYING,PAUSED_PLAYBACK,TRANSITIONING,NO_MEDIA_PRESENT", "TransportStatus|string|OK,ERROR_OCCURRED",
        "PlaybackStorageMedium|string|NONE,NETWORK", "RecordStorageMedium|string|NOT_IMPLEMENTED", "PossiblePlaybackStorageMedia|string|",
        "PossibleRecordStorageMedia|string|", "CurrentPlayMode|string|NORMAL", "TransportPlaySpeed|string|1", "RecordMediumWriteStatus|string|NOT_IMPLEMENTED",
        "CurrentRecordQualityMode|string|NOT_IMPLEMENTED", "PossibleRecordQualityModes|string|", "NumberOfTracks|ui4|", "CurrentTrack|ui4|",
        "CurrentTrackDuration|string|", "CurrentMediaDuration|string|", "CurrentTrackMetaData|string|", "CurrentTrackURI|string|",
        "AVTransportURI|string|", "AVTransportURIMetaData|string|", "NextAVTransportURI|string|", "NextAVTransportURIMetaData|string|",
        "RelativeTimePosition|string|", "AbsoluteTimePosition|string|", "RelativeCounterPosition|i4|", "AbsoluteCounterPosition|i4|",
        "CurrentTransportActions|string|", "*LastChange|string|", "A_ARG_TYPE_SeekMode|string|REL_TIME,ABS_TIME,TRACK_NR",
        "A_ARG_TYPE_SeekTarget|string|", "A_ARG_TYPE_InstanceID|ui4|",
    };
    static final String[] RC_ACTIONS = {
        "ListPresets|InstanceID:A_ARG_TYPE_InstanceID|CurrentPresetNameList:PresetNameList",
        "SelectPreset|InstanceID:A_ARG_TYPE_InstanceID,PresetName:A_ARG_TYPE_PresetName|",
        "GetMute|InstanceID:A_ARG_TYPE_InstanceID,Channel:A_ARG_TYPE_Channel|CurrentMute:Mute",
        "SetMute|InstanceID:A_ARG_TYPE_InstanceID,Channel:A_ARG_TYPE_Channel,DesiredMute:Mute|",
        "GetVolume|InstanceID:A_ARG_TYPE_InstanceID,Channel:A_ARG_TYPE_Channel|CurrentVolume:Volume",
        "SetVolume|InstanceID:A_ARG_TYPE_InstanceID,Channel:A_ARG_TYPE_Channel,DesiredVolume:Volume|",
    };
    static final String[] RC_VARS = {
        "PresetNameList|string|", "A_ARG_TYPE_PresetName|string|FactoryDefaults", "Mute|boolean|", "Volume|ui2|0..100",
        "A_ARG_TYPE_Channel|string|Master", "A_ARG_TYPE_InstanceID|ui4|", "*LastChange|string|",
    };
    static final String[] CM_ACTIONS = {
        "GetProtocolInfo||Source:SourceProtocolInfo,Sink:SinkProtocolInfo",
        "GetCurrentConnectionIDs||ConnectionIDs:CurrentConnectionIDs",
        "GetCurrentConnectionInfo|ConnectionID:A_ARG_TYPE_ConnectionID|RcsID:A_ARG_TYPE_RcsID,AVTransportID:A_ARG_TYPE_AVTransportID,"
            + "ProtocolInfo:A_ARG_TYPE_ProtocolInfo,PeerConnectionManager:A_ARG_TYPE_ConnectionManager,PeerConnectionID:A_ARG_TYPE_ConnectionID,"
            + "Direction:A_ARG_TYPE_Direction,Status:A_ARG_TYPE_ConnectionStatus",
    };
    static final String[] CM_VARS = {
        "*SourceProtocolInfo|string|", "*SinkProtocolInfo|string|", "*CurrentConnectionIDs|string|",
        "A_ARG_TYPE_ConnectionStatus|string|OK,ContentFormatMismatch,InsufficientBandwidth,UnreliableChannel,Unknown",
        "A_ARG_TYPE_ConnectionManager|string|", "A_ARG_TYPE_Direction|string|Input,Output", "A_ARG_TYPE_ProtocolInfo|string|",
        "A_ARG_TYPE_ConnectionID|i4|", "A_ARG_TYPE_AVTransportID|i4|", "A_ARG_TYPE_RcsID|i4|",
    };

    static String scpd(String[] actions, String[] vars) {
        StringBuilder b = new StringBuilder("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<scpd xmlns=\"urn:schemas-upnp-org:service-1-0\">"
                + "<specVersion><major>1</major><minor>0</minor></specVersion><actionList>");
        for (String a : actions) {
            String[] p = a.split("\\|", -1);
            b.append("<action><name>").append(p[0]).append("</name><argumentList>");
            for (int dir = 1; dir <= 2; dir++) {
                if (p[dir].isEmpty()) continue;
                for (String x : p[dir].split(",")) {
                    String[] nv = x.split(":");
                    b.append("<argument><name>").append(nv[0]).append("</name><direction>").append(dir == 1 ? "in" : "out")
                     .append("</direction><relatedStateVariable>").append(nv[1]).append("</relatedStateVariable></argument>");
                }
            }
            b.append("</argumentList></action>");
        }
        b.append("</actionList><serviceStateTable>");
        for (String v : vars) {
            String[] p = v.split("\\|", -1);
            boolean ev = p[0].startsWith("*");
            String n = ev ? p[0].substring(1) : p[0];
            b.append("<stateVariable sendEvents=\"").append(ev ? "yes" : "no").append("\"><name>").append(n)
             .append("</name><dataType>").append(p[1]).append("</dataType>");
            if (p[2].contains("..")) {
                String[] r = p[2].split("\\.\\.");
                b.append("<allowedValueRange><minimum>").append(r[0]).append("</minimum><maximum>").append(r[1]).append("</maximum><step>1</step></allowedValueRange>");
            } else if (!p[2].isEmpty()) {
                b.append("<allowedValueList>");
                for (String x : p[2].split(",")) b.append("<allowedValue>").append(x).append("</allowedValue>");
                b.append("</allowedValueList>");
            }
            b.append("</stateVariable>");
        }
        return b.append("</serviceStateTable></scpd>").toString();
    }

    static Resp soap(String service, String action, String... kv) {
        StringBuilder b = new StringBuilder("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" "
                + "s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\"><s:Body><u:" + action + "Response xmlns:u=\"" + service + "\">");
        for (int i = 0; i + 1 < kv.length; i += 2) b.append('<').append(kv[i]).append('>').append(esc(kv[i + 1])).append("</").append(kv[i]).append('>');
        b.append("</u:").append(action).append("Response></s:Body></s:Envelope>");
        return xml(b.toString());
    }

    static Resp fault(int code, String desc) {
        return new Resp(500, "text/xml; charset=\"utf-8\"", "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" "
                + "s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\"><s:Body><s:Fault><faultcode>s:Client</faultcode><faultstring>UPnPError</faultstring>"
                + "<detail><UPnPError xmlns=\"urn:schemas-upnp-org:control-1-0\"><errorCode>" + code + "</errorCode><errorDescription>" + desc
                + "</errorDescription></UPnPError></detail></s:Fault></s:Body></s:Envelope>");
    }

    /** Lấy tên bài / ca sĩ / ảnh từ DIDL-Lite (đã bỏ mã hóa XML một lần). */
    static String[] didl(String meta) {
        String m = unesc(meta);
        return new String[]{unesc(arg(m, "title")), unesc(arg(m, "artist").isEmpty() ? arg(m, "creator") : arg(m, "artist")), unesc(arg(m, "albumArtURI"))};
    }

    synchronized Resp control(String service, String action, String body) {
        switch (action) {
            case "SetAVTransportURI": {
                String u = unesc(arg(body, "CurrentURI"));
                if (!u.matches("(?i)https?://.+")) return fault(716, "Resource not found");
                uri = u;
                failed = ""; tryAt = Net.up();
                meta = unesc(arg(body, "CurrentURIMetaData"));
                String[] d = didl(meta);
                L.i("DLNA: nhận bài " + (d[0].isEmpty() ? u : d[0]));
                t.play(cleanUrl(uri), d[0].isEmpty() ? "Phát từ điện thoại" : d[0], d[1], d[2]);
                return soap(service, action);
            }
            case "SetNextAVTransportURI": return fault(602, "Optional Action Not Implemented");   // nhận mà không làm thì điện thoại chờ mãi, hết bài đầu là im
            case "Play":
                if ("PAUSED_PLAYBACK".equals(t.state())) t.resume();
                else if ("STOPPED".equals(t.state()) && !uri.isEmpty()) { String[] d = didl(meta); failed = ""; tryAt = Net.up(); t.play(cleanUrl(uri), d[0].isEmpty() ? "Phát từ điện thoại" : d[0], d[1], d[2]); }
                return soap(service, action);
            case "Pause": if ("PLAYING".equals(t.state())) t.pause(); return soap(service, action);
            case "Stop": tryAt = 0; t.stop(); return soap(service, action);
            case "Next": t.next(); return soap(service, action);
            case "Previous": t.prev(); return soap(service, action);
            case "Seek": {
                String unit = arg(body, "Unit");
                long ms = parseHms(arg(body, "Target"));
                if (!(unit.equals("REL_TIME") || unit.equals("ABS_TIME")) || ms < 0) return fault(710, "Seek mode not supported");
                t.seek(ms);
                return soap(service, action);
            }
            case "GetTransportInfo":
                return soap(service, action, "CurrentTransportState", t.state(), "CurrentTransportStatus", failed.isEmpty() ? "OK" : "ERROR_OCCURRED", "CurrentSpeed", "1");
            case "GetPositionInfo": {
                long d = t.duration(), p = t.position();
                return soap(service, action, "Track", "1", "TrackDuration", hms(d), "TrackMetaData", mine() ? meta : "",
                        "TrackURI", mine() ? uri : "", "RelTime", hms(p), "AbsTime", hms(p), "RelCount", "2147483647", "AbsCount", "2147483647");
            }
            case "GetMediaInfo":
                return soap(service, action, "NrTracks", mine() ? "1" : "0", "MediaDuration", hms(t.duration()), "CurrentURI", mine() ? uri : "",
                        "CurrentURIMetaData", mine() ? meta : "", "NextURI", "", "NextURIMetaData", "", "PlayMedium", "NETWORK",
                        "RecordMedium", "NOT_IMPLEMENTED", "WriteStatus", "NOT_IMPLEMENTED");
            case "GetDeviceCapabilities": return soap(service, action, "PlayMedia", "NETWORK", "RecMedia", "NOT_IMPLEMENTED", "RecQualityModes", "NOT_IMPLEMENTED");
            case "GetTransportSettings": return soap(service, action, "PlayMode", "NORMAL", "RecQualityMode", "NOT_IMPLEMENTED");
            case "GetCurrentTransportActions": return soap(service, action, "Actions", "Play,Pause,Stop,Seek,Next,Previous");
            case "GetVolume": return soap(service, action, "CurrentVolume", String.valueOf(t.volume()));
            case "SetVolume": {
                int v = Integer.parseInt(arg(body, "DesiredVolume").trim());
                t.setVolume(Math.max(0, Math.min(100, v)));
                muteVol = -1;
                return soap(service, action);
            }
            case "GetMute": return soap(service, action, "CurrentMute", muteVol >= 0 ? "1" : "0");
            case "SetMute": {
                boolean m = arg(body, "DesiredMute").matches("(?i)1|true|yes");
                if (m && muteVol < 0) { muteVol = t.volume(); t.setVolume(0); }
                else if (!m && muteVol >= 0) { t.setVolume(muteVol); muteVol = -1; }
                return soap(service, action);
            }
            case "ListPresets": return soap(service, action, "CurrentPresetNameList", "FactoryDefaults");
            case "SelectPreset": return soap(service, action);
            case "GetProtocolInfo": return soap(service, action, "Source", "", "Sink", SINK);
            case "GetCurrentConnectionIDs": return soap(service, action, "ConnectionIDs", "0");
            case "GetCurrentConnectionInfo":
                return soap(service, action, "RcsID", "0", "AVTransportID", "0", "ProtocolInfo", "", "PeerConnectionManager", "",
                        "PeerConnectionID", "-1", "Direction", "Input", "Status", "OK");
            default: return fault(401, "Invalid Action");
        }
    }

    /** Bài đang phát là bài điện thoại gửi tới. */
    private boolean mine() { String c = t.currentUrl(); return !uri.isEmpty() && (c.isEmpty() || cleanUrl(uri).equals(c)); }   // rỗng = vừa phát xong bài đó

    // ------------------------------------------------------------------ sự kiện (GENA)

    String lastChange(String service) {
        String inner;
        if (service.contains("ConnectionManager")) {
            return "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<e:propertyset xmlns:e=\"urn:schemas-upnp-org:event-1-0\"><e:property><SourceProtocolInfo></SourceProtocolInfo></e:property>"
                    + "<e:property><SinkProtocolInfo>" + SINK + "</SinkProtocolInfo></e:property><e:property><CurrentConnectionIDs>0</CurrentConnectionIDs></e:property></e:propertyset>";
        }
        if (service.contains("RenderingControl")) {
            inner = "<Event xmlns=\"urn:schemas-upnp-org:metadata-1-0/RCS/\"><InstanceID val=\"0\"><Volume channel=\"Master\" val=\""
                    + t.volume() + "\"/><Mute channel=\"Master\" val=\"" + (muteVol >= 0 ? 1 : 0) + "\"/></InstanceID></Event>";
        } else {
            inner = "<Event xmlns=\"urn:schemas-upnp-org:metadata-1-0/AVT/\"><InstanceID val=\"0\"><TransportState val=\"" + t.state()
                    + "\"/><CurrentTransportActions val=\"Play,Pause,Stop,Seek\"/><CurrentTrackDuration val=\"" + hms(t.duration())
                    + "\"/><AVTransportURI val=\"" + esc(mine() ? uri : "") + "\"/></InstanceID></Event>";
        }
        return "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<e:propertyset xmlns:e=\"urn:schemas-upnp-org:event-1-0\"><e:property><LastChange>"
                + esc(inner) + "</LastChange></e:property></e:propertyset>";
    }

    private Resp event(String method, String path, Map<String, String> h) {
        String service = path.replace("/dlna/", "").replace("/event", "");
        if (method.equals("UNSUBSCRIBE")) { String sid = h.get("sid"); if (sid != null) { subs.remove(sid); seq.remove(sid); } return new Resp(200, "text/plain", ""); }
        if (!method.equals("SUBSCRIBE")) return new Resp(405, "text/plain", "");
        String sid = h.get("sid");
        if (sid == null || !subs.containsKey(sid)) {
            String cb = h.get("callback");
            if (cb == null) return new Resp(412, "text/plain", "");
            Matcher m = Pattern.compile("<(http://[^>]+)>").matcher(cb);
            if (!m.find()) return new Resp(412, "text/plain", "");
            sid = "uuid:" + UUID.randomUUID();
            subs.put(sid, service + " " + m.group(1));
            seq.put(sid, 0);
            final String s = sid;
            new Thread(new Runnable() { @Override public void run() {
                try { Thread.sleep(300); } catch (InterruptedException ignored) { }
                send(s);
            } }, "dlna-event").start();
        }
        return new Resp(200, "text/plain", "", "SID: " + sid, "TIMEOUT: Second-1800");
    }

    private void send(String sid) {
        String v = subs.get(sid);
        if (v == null) return;
        int sp = v.indexOf(' ');
        String service = v.substring(0, sp), url = v.substring(sp + 1);
        Integer n = seq.get(sid);
        int k = n == null ? 0 : n;
        seq.put(sid, k + 1);
        try {
            java.net.URL u = new java.net.URL(url);
            byte[] b = lastChange(service).getBytes("UTF-8");
            String head = "NOTIFY " + (u.getFile().isEmpty() ? "/" : u.getFile()) + " HTTP/1.1\r\nHOST: " + u.getHost() + ":" + u.getPort()
                    + "\r\nCONTENT-TYPE: text/xml; charset=\"utf-8\"\r\nNT: upnp:event\r\nNTS: upnp:propchange\r\nSID: " + sid
                    + "\r\nSEQ: " + k + "\r\nCONTENT-LENGTH: " + b.length + "\r\nCONNECTION: close\r\n\r\n";
            java.net.Socket so = new java.net.Socket();               // HttpURLConnection không cho phương thức NOTIFY
            try {
                so.connect(new InetSocketAddress(u.getHost(), u.getPort() < 0 ? 80 : u.getPort()), 3000);
                so.setSoTimeout(3000);
                java.io.OutputStream o = so.getOutputStream();
                o.write(head.getBytes("UTF-8"));
                o.write(b);
                o.flush();
                so.getInputStream().read();
            } finally { so.close(); }
        } catch (Exception e) {
            if (k > 2) { subs.remove(sid); seq.remove(sid); }
        }
    }

    private volatile String lastState = "";
    private final java.util.concurrent.atomic.AtomicBoolean sending = new java.util.concurrent.atomic.AtomicBoolean();

    /** Gọi định kỳ: trạng thái phát đổi thì báo cho app trên điện thoại. */
    public void tick() {
        if (tryAt > 0) {
            String st = t.state();
            if ("PLAYING".equals(st)) tryAt = 0;
            else if ("STOPPED".equals(st) && Net.up() - tryAt > 1500) {
                tryAt = 0;
                failed = "Loa nhận được bài từ điện thoại nhưng không mở được: " + (uri.length() > 90 ? uri.substring(0, 90) + "…" : uri);
                L.i("DLNA: " + failed);
            }
        }
        if (subs.isEmpty()) return;
        String s = t.state() + "|" + t.volume() + "|" + t.currentUrl();
        if (s.equals(lastState)) return;
        lastState = s;
        if (!sending.compareAndSet(false, true)) { lastState = ""; return; }      // lượt trước chưa gửi xong: giây sau gửi lại
        new Thread(new Runnable() { @Override public void run() {                 // điện thoại đi mất thì chờ 3 giây: không để kẹt vòng hẹn giờ
            try { for (String sid : new ArrayList<>(subs.keySet())) if (!subs.get(sid).startsWith("ConnectionManager")) send(sid); }
            catch (RuntimeException ignored) { }
            finally { sending.set(false); }
        } }, "dlna-event").start();
    }
}
