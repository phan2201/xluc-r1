package vn.r1.troly;

import java.io.File;
import java.net.InetAddress;
import java.nio.file.Files;
import java.util.Calendar;
import java.util.HashMap;
import java.util.Map;
import java.util.TimeZone;
import org.json.JSONArray;
import org.json.JSONObject;

/** Dò thiết bị trong nhà: đọc đúng gói trả lời của từng hãng (gói mẫu ở test/thiet-bi.json, tạo bằng thư viện gốc của hãng). */
final class DeviceTests {
    static void eq(String n, Object want, Object got) { Tests.eq(n, want, got); }
    static String d(Devices.Round r, String ip) { Devices.Dev x = r.byIp.get(ip); return x == null ? "không có" : x.get("kind") + "|" + x.title() + "|" + x.get("brand") + "|" + x.get("model") + "|" + x.get("state") + "|" + x.get("local") + "|" + x.mac; }

    static Devices.Dev dev(String via, String kind, String label) { Devices.Dev d = new Devices.Dev(); d.ip = "10.9.0." + label.hashCode() % 200; d.mac = label; d.label = label; d.via.add(via); d.set("kind", kind, 5); return d; }
    static final java.util.List<Devices.Dev> HOME = new java.util.ArrayList<>();
    static String say(String t) {
        Control.Ask a = Control.parse(t, HOME);
        if (a == null) return "-";
        StringBuilder b = new StringBuilder();
        for (Devices.Dev d : a.to) b.append(b.length() > 0 ? "+" : "").append(d.label);
        Control.Cmd c = a.cmd;
        return b + (c.on == null ? "" : c.on ? " bật" : " tắt") + (c.ch >= 0 ? " nút" + (c.ch + 1) : "") + (c.bright > 0 ? " " + c.bright + "%" : "") + (c.delta != 0 ? " " + c.delta : "") + (c.rgb >= 0 ? String.format(" #%06x", c.rgb) : "") + (c.temp > 0 ? " " + c.temp + "K" : "");
    }
    static Control.Cmd cmd(Boolean on, int bright, int rgb, int temp) { Control.Cmd c = new Control.Cmd(); c.on = on; c.bright = bright; c.rgb = rgb; c.temp = temp; return c; }

    static void control() throws Exception {
        for (String l : new String[]{"Đèn phòng khách", "Đèn phòng ngủ 1", "Đèn phòng ngủ 2", "Bếp", "Đèn bàn"}) HOME.add(dev("WiZ", "light", l));
        for (String l : new String[]{"Quạt", "Công tắc sân", "Ổ cắm máy bơm"}) HOME.add(dev("Tasmota", "plug", l));
        String[][] t = {
                {"bật đèn phòng khách", "Đèn phòng khách bật"}, {"Loa ơi, tắt đèn phòng khách đi nhé!", "Đèn phòng khách tắt"}, {"mở đèn bếp", "Bếp bật"}, {"bật đèn ở bếp", "Bếp bật"},
                {"bật đèn phòng ngủ", "Đèn phòng ngủ 1+Đèn phòng ngủ 2 bật"}, {"tắt đèn phòng ngủ hai", "Đèn phòng ngủ 2 tắt"}, {"tắt đèn phòng ngủ 1", "Đèn phòng ngủ 1 tắt"},
                {"để đèn bàn ba mươi phần trăm", "Đèn bàn 30%"}, {"chỉnh độ sáng đèn bàn xuống 20%", "Đèn bàn 20%"}, {"cho đèn bàn sáng hơn một chút", "Đèn bàn 25"}, {"giảm độ sáng đèn bàn", "Đèn bàn -25"}, {"cho đèn bàn tối đi", "Đèn bàn -25"},
                {"đổi đèn phòng khách sang màu đỏ", "Đèn phòng khách #ff0000"}, {"chuyển đèn phòng khách sang màu xanh lá cây", "Đèn phòng khách #00ff28"}, {"đổi đèn bếp sang trắng ấm", "Bếp 2700K"}, {"bật đèn bếp màu vàng", "Bếp bật #ffc800"},
                {"tắt hết đèn", "Đèn phòng khách+Đèn phòng ngủ 1+Đèn phòng ngủ 2+Bếp+Đèn bàn tắt"}, {"tắt tất cả đèn trong nhà", "Đèn phòng khách+Đèn phòng ngủ 1+Đèn phòng ngủ 2+Bếp+Đèn bàn tắt"},
                {"tắt quạt", "Quạt tắt"}, {"bật công tắc sân", "Công tắc sân bật"}, {"bật công tắc sân nút số 2", "Công tắc sân bật nút2"}, {"tắt ổ cắm máy bơm", "Ổ cắm máy bơm tắt"},
                // không phải lệnh cho thiết bị, hoặc còn điều chưa hiểu: không làm bừa
                {"bật đèn", "-"}, {"tắt đèn", "-"}, {"đổi đèn màu đỏ", "-"}, {"bật đèn phòng khách lúc 7 giờ", "-"}, {"tắt đèn phòng khách sau 10 phút", "-"}, {"đèn phòng khách có bật không", "-"}, {"bật đèn hành lang", "-"}, {"tắt tiếng quạt", "-"},
                {"tắt tất cả đèn phòng khách", "-"}, {"mở bài đèn bàn", "-"}, {"tắt đèn phòng khách 30%", "-"}, {"để đèn bàn 300 phần trăm", "-"}, {"hôm nay trời thế nào", "-"}, {"tắt hết thiết bị", "-"}, {"bật nhạc phòng khách", "-"}};
        for (String[] x : t) eq("câu nói: " + x[0], x[1], say(x[0]));

        // Tuya: đời mới, đời cũ, công tắc nhiều nút
        Control.St a = Tuya.state(new JSONObject("{\"20\":true,\"21\":\"white\",\"22\":505,\"23\":500,\"24\":\"000003e803e8\"}"));
        eq("đèn Tuya đời mới", "bật 51% 4600", a.text() + " " + a.temp);
        eq("đèn Tuya: màu", "{\"20\":true,\"21\":\"colour\",\"24\":\"000003e801fe\"}", Tuya.dpsFor(a, cmd(true, -1, 0xff0000, -1)).toString());
        eq("đèn Tuya: 1% là mức thấp nhất", 10, Tuya.dpsFor(a, cmd(true, 1, -1, -1)).getInt("22"));
        eq("đèn Tuya: 100%", 1000, Tuya.dpsFor(a, cmd(true, 100, -1, -1)).getInt("22"));
        Control.St b = Tuya.state(new JSONObject("{\"1\":true,\"2\":\"colour\",\"3\":255,\"4\":0,\"5\":\"7f00000000ff7f\"}"));
        eq("đèn Tuya đời cũ", true, b.old && b.on);
        Control.St s = Tuya.state(new JSONObject("{\"1\":true,\"2\":false,\"9\":0,\"10\":0}"));
        eq("công tắc Tuya hai nút", "plug bật 1/2", s.kind + " " + s.text());
        eq("tắt cả công tắc hai nút", false, Tuya.dpsFor(s, cmd(false, -1, -1, -1)).getBoolean("2"));
        eq("điều hòa Tuya: vẫn bật tắt được, không coi là ổ cắm", "", Tuya.state(new JSONObject("{\"1\":true,\"2\":26,\"3\":27,\"4\":\"cold\"}")).kind);
        eq("rèm Tuya: chưa điều khiển", null, Tuya.state(new JSONObject("{\"1\":\"open\",\"2\":50}")));
        eq("khóa cửa, cửa cuốn: không đụng tới", "true true false", Tuya.risky("ms") + " " + Tuya.risky("ckmkzq") + " " + Tuya.risky("dj"));
        eq("base64", "TWE=|TWFu|Ma", new String(Tuya.android64("Ma".getBytes())) + "|" + new String(Tuya.android64("Man".getBytes())) + "|" + new String(Tuya.un64("TWE=")));

        // gói gốc từ thư viện aiolifx và flux_led
        Control.St l = new Control.St(); l.bright = 5; l.temp = 3500; l.rgb = -1;
        byte[] c = Control.lifxColor(l, cmd(null, 5, -1, 3500));
        eq("LIFX: có byte dự trữ rồi mới tới màu", "00" + "0000" + "0000" + "CD0C" + "AC0D" + "2C010000", Devices.hex(c, 0, c.length));
        Control.St g = Control.magicState(Devices.unhex("813323610101ff0000000600003f")); g.bright = 30;
        eq("Magic Home: đỏ 30%", "314C000000000F8C", Devices.hex(Control.magicCmds(g, cmd(null, 30, 0xff0000, -1)).get(0), 0, 8));
        Control.St w = Control.wizState(new JSONObject("{\"state\":true}"), "ESP10_SOCKET_06");
        try { Control.fit(w, cmd(null, 50, -1, -1)); eq("ổ cắm không chỉnh sáng", "báo lỗi", "không báo"); } catch (Exception e) { eq("ổ cắm không chỉnh sáng", "thiết bị không chỉnh được độ sáng", e.getMessage()); }

        // khóa không lọt ra trang; khóa tay nhập sai độ dài thì không nhận
        File dir = Files.createTempDirectory("thiet-bi").toFile();
        Files.write(new File(dir, "tuya-keys.json").toPath(), "{\"bf1\":{\"key\":\"0123456789abcdef\",\"name\":\"Đèn sân\",\"cat\":\"dj\"},\"cua\":{\"key\":\"0123456789abcdef\",\"name\":\"Cửa cuốn\",\"cat\":\"ckmkzq\"}}".getBytes("UTF-8"));
        Devices v = new Devices(new File(dir, "devices.json"));
        Devices.Round r = new Devices.Round();
        int k = 60; for (String id : new String[]{"bf1", "cua", "la"}) { Devices.Dev d = r.dev("10.0.0." + k++); d.via.add("Tuya"); d.id = "tuya" + id; d.set("kind", "smart", 3).set("brand", "Tuya", 4); }
        v.done(r, System.currentTimeMillis() - 5);
        String all = v.json().toString();
        eq("khóa Tuya không gửi ra trang", false, all.contains("0123456789abcdef"));
        eq("còn một thiết bị chưa có khóa", 1, v.json().getInt("noKey"));
        String can = ""; JSONArray ls = v.json().getJSONArray("list");
        for (int i = 0; i < ls.length(); i++) can += ls.getJSONObject(i).getString("title") + "=" + ls.getJSONObject(i).getBoolean("can") + ";";
        eq("có khóa thì điều khiển được, trừ cửa cuốn", "Đèn sân=true;Cửa cuốn=false;Thiết bị Tuya / Smart Life=false;", can);
        for (File f : dir.listFiles()) f.delete(); dir.delete();
    }

    static void youtube() throws Exception {
        // ---- nút truyền của YouTube
        {
            java.util.List<YtCast.Msg> ms = YtCast.parse("[[4,[\"setPlaylist\",{\"videoId\":\"dQw4w9WgXcQ\"}]]\n,[5,[\"noop\"]]]\n");
            eq("YouTube: đọc gói lệnh", "4 setPlaylist dQw4w9WgXcQ 5 noop", ms.get(0).aid + " " + ms.get(0).name + " " + ms.get(0).obj().optString("videoId") + " " + ms.get(1).aid + " " + ms.get(1).name);
            java.io.Reader rd = new java.io.StringReader("5\n[[1]\n12\n[\"Đèn bếp\"]\n");
            eq("YouTube: cắt khối theo số ký tự", "[[1]\n|[\"Đèn bếp\"]\n|null", YtCast.chunk(rd) + "|" + YtCast.chunk(rd) + "|" + YtCast.chunk(rd));
            YtCast yc = new YtCast(null, "Loa <bếp>", null);
            java.util.Map<String, String> yh = new java.util.HashMap<>();
            YtCast.Resp y1 = yc.handle("GET", "/dial/desc.xml", yh, "", "192.168.1.3:8080");
            eq("YouTube: trang mô tả", true, y1.body.contains("Loa &lt;bếp&gt;") && y1.headers[0].equals("Application-URL: http://192.168.1.3:8080/dial/apps"));
            eq("YouTube: chưa ai dùng thì chưa nối ra ngoài", true, yc.handle("GET", "/dial/apps/YouTube", yh, "", "x").body.contains("<state>stopped</state>"));
            eq("YouTube: app lạ", 404, yc.handle("GET", "/dial/apps/Netflix", yh, "", "x").code);
            yh.put("origin", "https://evil.example");
            eq("YouTube: trang web lạ không mở được", 403, yc.handle("POST", "/dial/apps/YouTube", yh, "pairingCode=1", "x").code);
            Dlna dy = new Dlna(null, "x", null); dy.yt = yc; dy.renderer = false;
            java.util.List<String> an = dy.answers("M-SEARCH * HTTP/1.1\r\nST: urn:dial-multiscreen-org:service:dial:1\r\n\r\n", "192.168.1.3", 8080);
            eq("YouTube: trả lời máy tìm TV", true, an.size() == 1 && an.get(0).contains("LOCATION: http://192.168.1.3:8080/dial/desc.xml") && an.get(0).contains(yc.uuid));
            eq("tắt DLNA thì không trả lời là loa DLNA", 0, dy.answers("M-SEARCH * HTTP/1.1\r\nST: " + Dlna.DEVICE + "\r\n\r\n", "192.168.1.3", 8080).size());
        }
    }

    static void key() throws Exception {
        // key mẫu tạo bằng tools/tao-key.html (khóa bí mật thử nghiệm, không phải của app)
        String pub = "471c3e758c4904285bba7e53118ed0f524adeb0757d25bd2f8e7b0d76dfa714cdd520f7aca8a8b917acc37f51de8f0c9bbe3ad858382e702dc25a12d09f7a858", code = "R1-7K3F-92QD";
        String k = "04001Z-CSF4MR-ADZVDN-GHJNJQ-VWAMX6-600RMP-8CBE1V-FB1949-S0P12P-V87FXA-47DZP6-ANQ9HQ-K4C3DJ-QHCF7T-G6XR8T-XE74XB-KPM71R-77HGR0";
        String k30 = "04519Q-B17SCA-KQ0QF1-5ADD5M-JTZR6N-1MCAJ7-JNGH0P-1JH3N2-SYCX8K-0RJ6CR-54QS58-E00Q31-29333P-MZZDEB-RV3P6C-61NBS7-1A2AAP-8SWPC0";
        eq("key đúng, dùng mãi", 0, Activation.verify(pub, code, k));
        eq("dán cả tin nhắn, chữ thường, xuống dòng", 0, Activation.verify(pub, code, "Key XLUC R1 cho loa " + code + "\nDán vào trang của loa: Cài đặt → Key của loa.\nKEY: " + k.toLowerCase().replace("-", " \n")));
        eq("key của loa khác", -1, Activation.verify(pub, "R1-7K3F-92QE", k));
        eq("sửa một chữ", -1, Activation.verify(pub, code, k.replace("04001Z", "04001Y")));
        eq("chép thiếu", -1, Activation.verify(pub, code, k.substring(0, 100)));
        int e = Activation.verify(pub, code, k30);
        eq("key 30 ngày: hạn 24/1/2027", "false true", Activation.expired(e, 1800748800000L) + " " + Activation.expired(e, 1800900000000L));
        eq("đồng hồ loa sai (20/1/2020) thì chưa coi là hết hạn", false, Activation.expired(e, 1579500000000L));
        eq("mã máy: ổn định, không lộ MAC", true, Activation.codeOf("aa:bb:cc:01:02:03").equals(Activation.codeOf("AA:BB:CC:01:02:03")) && Activation.codeOf("AA:BB:CC:01:02:03").matches("R1-[0-9A-Z]{4}-[0-9A-Z]{4}"));
        eq("địa chỉ giả của Android không dùng", false, Activation.good("02:00:00:00:00:00"));
        eq("đếm bài: sang ngày mới thì lại từ đầu", "20261226 0", Activation.today(20261226, 20261225, 5)[0] + " " + Activation.today(20261226, 20261225, 5)[1]);
        eq("đếm bài: cắm lại điện, đồng hồ lùi thì không được thêm lượt", "20261225 5", Activation.today(20260120, 20261225, 5)[0] + " " + Activation.today(20260120, 20261225, 5)[1]);
        eq("phần cơ bản", "false xiaozhi solid none 70", Activation.gate("dlnaYt", "true") + " " + Activation.gate("mode", "claude") + " " + Activation.gate("ledFx", "aurora") + " " + Activation.gate("bgTheme", "tet") + " " + Activation.gate("alarmVol", "70"));
        eq("xem, dừng, xóa luôn được", "false false false true", Activation.needs("notes", "delete", false) + " " + Activation.needs("sleep", "stop", false) + " " + Activation.needs("playlists", "delete", false) + " " + Activation.needs("playlists", "play", false));
    }

    static void run() throws Exception {
        control();
        key();
        youtube();
        JSONObject fx = new JSONObject(new String(Files.readAllBytes(new File("test/thiet-bi.json").toPath()), "UTF-8"));
        Devices.Round r = new Devices.Round();
        Object[][] in = {{"yee", 1982, 10}, {"wiz", 38899, 11}, {"wizcfg", 38899, 11}, {"kasa", 9999, 12}, {"tapo", 20002, 13}, {"lifx", 56700, 14}, {"miio", 54321, 15}, {"magic", 48899, 16}, {"broadlink", 80, 17}, {"onvif", 3702, 18}};
        for (Object[] x : in) r.packet(Devices.unhex(fx.getString((String) x[0])), "10.0.0." + x[2], (Integer) x[1]);
        eq("Yeelight", "light|Đèn Yeelight|Yeelight|color|bật 100%|open|", d(r, "10.0.0.10"));
        eq("WiZ: ghép hai câu trả lời", "light|Đèn WiZ|WiZ|ESP01_SHRGB1C_31|bật 80%|open|A8:BB:50:AA:BB:CC", d(r, "10.0.0.11"));
        eq("TP-Link Kasa", "plug|Ổ cắm quạt|TP-Link|HS100(EU)|bật|open|50:C7:BF:01:02:03", d(r, "10.0.0.12"));
        eq("TP-Link Tapo", "light|Đèn TP-Link Tapo|TP-Link Tapo|L530E(EU)||key|5C:62:8B:AA:BB:CC", d(r, "10.0.0.13"));
        eq("LIFX", "light|Đèn bàn|LIFX||bật 50%|open|D0:73:D5:01:02:03", d(r, "10.0.0.14"));
        eq("Xiaomi chưa rõ loại", "smart|Thiết bị thông minh Xiaomi|Xiaomi|||key|", d(r, "10.0.0.15"));
        r.service("rockrobo-vacuum-v1_miio12345", "miio", new HashMap<String, String>(), "10.0.0.15");
        eq("Xiaomi rao tên thì biết là robot", "clean|Robot hút bụi Xiaomi|Xiaomi|rockrobo.vacuum.v1||key|", d(r, "10.0.0.15"));
        eq("Magic Home", "light|Đèn Magic Home|Magic Home|HF-LPB100-ZJ200||open|AC:CF:23:A1:B2:C3", d(r, "10.0.0.16"));
        eq("Broadlink", "remote|Điều khiển TV|Broadlink|RM mini 3||key|78:0F:77:01:02:03", d(r, "10.0.0.17"));
        eq("camera ONVIF", "camera|HIKVISION DS-2CD1021G0E-I|HIKVISION|DS-2CD1021G0E-I||key|", d(r, "10.0.0.18"));
        for (String k : new String[]{"tuya31", "tuya33", "tuya35"}) r.tuya(Devices.unhex(fx.getString(k)), "10.0.0.99");
        eq("Tuya thường và mã hóa", "smart|Thiết bị Tuya / Smart Life|Tuya|Tuya 3.3||key|", d(r, "192.168.1.77"));
        eq("Tuya đời 3.5", "smart|Thiết bị Tuya / Smart Life|Tuya|Tuya 3.5||key|", d(r, "192.168.1.78"));
        byte[] ask = Devices.tuyaAsk("10.0.0.2", new byte[12]);
        eq("câu hỏi Tuya 3.5 tự đọc lại được", "{\"from\": \"app\", \"ip\": \"10.0.0.2\"}", Devices.tuyaText(ask));
        int n = r.byIp.size(); r.tuya(ask, "10.0.0.50"); eq("câu hỏi của điện thoại không phải thiết bị", n, r.byIp.size());

        // UPnP, mDNS
        r.upnp("<root><device><deviceType>urn:schemas-upnp-org:device:MediaRenderer:1</deviceType><friendlyName>[TV] Samsung &amp; Phòng ngủ</friendlyName><manufacturer>Samsung Electronics Co., Ltd</manufacturer><modelName>UA55AU7700</modelName></device></root>", "10.0.0.20");
        eq("TV qua UPnP", "tv|[TV] Samsung & Phòng ngủ|Samsung|UA55AU7700|||", d(r, "10.0.0.20"));
        r.upnp("<deviceType>urn:schemas-upnp-org:device:InternetGatewayDevice:1</deviceType><friendlyName>Archer</friendlyName>", "10.0.0.1"); eq("cục phát WiFi", false, r.byIp.get("10.0.0.1").smart());
        Mdns m = new Mdns("may"); m.publish("_googlecast._tcp.local", new Mdns.Service("Nest-1", 8009, new String[]{"fn=Loa bếp", "md=Google Nest Mini"})); Mdns m2 = new Mdns("den"); m2.publish("_wled._tcp.local", new Mdns.Service("Đèn hắt. tủ", 80, new String[]{"mac=aabbccddeeff"}));
        r.packet(m.respond(Mdns.query("_googlecast._tcp.local", 12), new byte[]{10, 0, 0, 21}, 80, false), "10.0.0.21", 5353);
        r.packet(m2.respond(Mdns.query("_wled._tcp.local", 12), new byte[]{10, 0, 0, 22}, 80, false), "10.0.0.22", 5353);
        r.finishMdns();
        eq("loa Google", "speaker|Loa bếp|Google|Google Nest Mini|||", d(r, "10.0.0.21")); eq("WLED, tên có dấu chấm", "Đèn hắt. tủ", r.byIp.get("10.0.0.22") == null ? "không có" : r.byIp.get("10.0.0.22").title());
        Map<String, String> t = new HashMap<>(); t.put("ci", "17"); t.put("md", "C100"); r.service("Camera cửa", "hap", t, "10.0.0.23"); eq("HomeKit theo mã loại", "camera|Camera cửa", d(r, "10.0.0.23").substring(0, 17));
        eq("câu hỏi mDNS nhiều loại", 5, Mdns.parseQuestions(Devices.ask(java.util.Arrays.copyOf(Devices.TYPES, 5))).size());

        // gói hỏng không làm chết
        java.util.Random rnd = new java.util.Random(4);
        for (int i = 0; i < 600; i++) { byte[] b = new byte[rnd.nextInt(200)]; rnd.nextBytes(b); if (i % 3 == 0 && b.length > 4) { b[0] = b[1] = 0; b[2] = i % 2 == 0 ? (byte) 0x55 : 0x66; b[3] = i % 2 == 0 ? (byte) 0xaa : (byte) 0x99; } int[] po = {5353, 80, 9999, 20002, 38899, 48899, 54321, 56700}; r.packet(b, "10.9.9.9", po[i % 8]); r.tuya(b, "10.9.9.9"); }
        r.finishMdns(); eq("gói rác: vẫn chạy", true, true);

        eq("hãng theo MAC", "Tuya|smart", String.join("|", Devices.vendor("D8:1F:12:00:00:01"))); eq("hãng Apple", "Apple", Devices.vendor("F0:18:98:00:00:01")[0]); eq("MAC lạ", null, Devices.vendor("02:00:00:00:00:01"));
        eq("cổng mạng", "192.168.1.1", Devices.gateway("Iface Destination Gateway Flags\nwlan0\t00000000\t0101A8C0\t0003\n"));
        eq("chữ độc hại trong tên bị lọc", "a b script", new Devices.Dev().set("name", "a\nb<script>", 1).get("name").trim());
        Calendar c = Calendar.getInstance(TimeZone.getTimeZone("Asia/Ho_Chi_Minh")); c.setTimeInMillis(1798000000000L);
        byte[] bl = Devices.broadlinkAsk(InetAddress.getByName("192.168.1.3").getAddress(), 0x1234, c); int sum = 0xbeaf; for (int i = 0; i < bl.length; i++) if (i != 0x20 && i != 0x21) sum += bl[i] & 255;
        eq("câu hỏi Broadlink", "7 3.1.168.192 true", bl[8] + " " + (bl[0x18] & 255) + "." + (bl[0x19] & 255) + "." + (bl[0x1a] & 255) + "." + (bl[0x1b] & 255) + " " + ((sum & 0xffff) == ((bl[0x20] & 255) | (bl[0x21] & 255) << 8)));

        // danh sách nhớ giữa các lần dò
        File f = File.createTempFile("thiet-bi", ".json"); f.delete();
        Devices ds = new Devices(f); long now = System.currentTimeMillis();
        ds.done(r, now - 1000); int smart = ds.count(); eq("đếm thiết bị thông minh", true, smart >= 14);
        eq("đặt tên", true, ds.rename("50:C7:BF:01:02:03", " Quạt <b>bếp ")); eq("đặt tên máy lạ", false, ds.rename("x", "y"));
        Devices.Round r2 = new Devices.Round(); r2.packet(Devices.unhex(fx.getString("kasa")), "10.0.0.88", 9999);
        for (Devices.Dev x : r.byIp.values()) x.seen = now - 5000;
        ds.done(r2, now - 100);
        JSONArray l = new Devices(f).json().getJSONArray("list"); String fan = "", cam = ""; boolean router = false;
        for (int i = 0; i < l.length(); i++) { JSONObject o = l.getJSONObject(i); if (o.getString("mac").equals("50:C7:BF:01:02:03")) fan = o.getString("title") + " " + o.getString("ip") + " " + o.getBoolean("on"); if (o.getString("kind").equals("camera")) cam = String.valueOf(o.getBoolean("on")); router |= o.getString("kind").equals("router"); }
        eq("đổi IP vẫn là máy cũ, giữ tên đặt", "Quạt  b bếp 10.0.0.88 true", fan); eq("thiết bị vắng vẫn nhớ", "false", cam); eq("cục phát vắng thì bỏ", false, router);
        eq("bỏ khỏi danh sách", true, ds.forget("50:C7:BF:01:02:03") && !ds.forget("50:C7:BF:01:02:03")); f.delete();
    }
}
