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

    static void run() throws Exception {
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
