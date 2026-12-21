package vn.r1.troly;

import java.net.HttpURLConnection;
import java.util.regex.Pattern;
import org.json.JSONObject;

/**
 * Nối Home Assistant:
 * - Nói "bật đèn phòng khách", "tắt quạt" -> gửi câu cho Assist của Home Assistant (API conversation, cần mã truy cập dài hạn).
 * - MQTT: Home Assistant tự nhận loa (âm lượng, đèn, đọc câu, phát nhạc, dừng, bài tiếp, trạng thái) và điều khiển được loa.
 */
public final class HomeAssistant {
    /** Phần của loa mà Home Assistant điều khiển qua MQTT. */
    public interface Speaker {
        JSONObject state() throws Exception;
        void setVolume(int pct);
        void light(boolean on);
        void say(String text);
        void play(String q);
        void stop();
        void next();
    }

    private final Cfg cfg;
    private final Speaker sp;
    private final Mqtt mqtt = new Mqtt();
    private volatile boolean mqttOn = false;
    private volatile Thread mqttThread;
    volatile String mqttStatus = "tắt";
    private String lastState = "";

    public HomeAssistant(Cfg cfg, Speaker sp) { this.cfg = cfg; this.sp = sp; }

    // ------------------------------------------------------------------ giọng nói -> Assist

    public boolean voiceEnabled() { return !cfg.s("haUrl").trim().isEmpty() && !cfg.s("haToken").trim().isEmpty(); }

    private static final Pattern HOME = Pattern.compile("^(?:(?:hãy|làm ơn|bạn|giúp tôi|giúp mình|cho tôi|cho mình) )*"
            + "(?:bật|tắt|mở|đóng|kéo|hạ|chỉnh|đặt|tăng|giảm|khóa|khoá|dừng|chạy|cho)(?: .*)?$");
    private static final Pattern LOCAL_LIGHT = Pattern.compile("(?:^| )(?:đèn loa|đèn đế|đèn viền|viền|cầu vồng|nhấp nháy|theo nhạc|nhạc|bài|radio|đài|âm lượng|"
            + "loa|bluetooth|báo thức|hẹn giờ|nhắc)(?: |$)");

    /** Câu có thể là lệnh thiết bị trong nhà (không phải lệnh của chính loa). */
    static boolean homeLike(String text) {
        String n = Commands.norm(text).replaceFirst("^(?:(?:loa ơi|ơi loa|này|ê|alo|ok) )+", "");
        if (n.isEmpty() || n.split(" ").length > 14 || !HOME.matcher(n).matches()) return false;
        if (LOCAL_LIGHT.matcher(n).find()) return false;
        // "tắt đèn", "bật đèn", "đèn màu đỏ": đèn của loa; có thêm tên phòng / thiết bị thì gửi Home Assistant
        String rest = n.replaceFirst("^(?:(?:hãy|làm ơn|bạn|giúp tôi|giúp mình|cho tôi|cho mình) )*\\S+ ?", "");
        if (rest.matches("(?:cái )?đèn(?: (?:đi|lên|nhé|nha|màu .*|sang .*|thành .*))?")) return false;
        return !rest.isEmpty();
    }

    /** Câu trả lời của Home Assistant; null nếu Home Assistant không hiểu câu này (để trợ lý khác trả lời). */
    public String process(String text) {
        String base = cfg.s("haUrl").trim().replaceAll("/+$", "");
        try {
            HttpURLConnection c = Net.open(base + "/api/conversation/process", "POST");
            c.setRequestProperty("Authorization", "Bearer " + cfg.s("haToken").trim());
            c.setRequestProperty("Content-Type", "application/json");
            byte[] body = new JSONObject().put("text", text).put("language", "vi").toString().getBytes("UTF-8");
            Net.Resp r = Net.send(c, body, 4000, 8000);
            if (r.code == 401) return "Mã truy cập Home Assistant không đúng.";
            if (r.code != 200) throw new Exception("Home Assistant trả về " + r.code);
            return parse(new JSONObject(r.text()));
        } catch (Exception e) {
            L.e("Home Assistant", e);
            return null;
        }
    }

    /** Thử kết nối API của Home Assistant. */
    public String check() {
        String base = cfg.s("haUrl").trim().replaceAll("/+$", "");
        try {
            HttpURLConnection c = Net.open(base + "/api/", "GET");
            c.setRequestProperty("Authorization", "Bearer " + cfg.s("haToken").trim());
            Net.Resp r = Net.send(c, null, 4000, 6000);
            return r.code == 200 ? "✓ kết nối được" : r.code == 401 ? "✗ mã truy cập sai" : "✗ Home Assistant trả về " + r.code;
        } catch (Exception e) { return "✗ không kết nối được " + base + " (" + e.getMessage() + ")"; }
    }

    static String parse(JSONObject o) {
        JSONObject r = o.optJSONObject("response");
        if (r == null) return null;
        String type = r.optString("response_type");
        String speech = "";
        JSONObject s = r.optJSONObject("speech");
        if (s != null && s.optJSONObject("plain") != null) speech = s.optJSONObject("plain").optString("speech", "");
        if ("error".equals(type)) {
            String code = r.optJSONObject("data") != null ? r.optJSONObject("data").optString("code") : "";
            if ("no_intent_match".equals(code) || "no_valid_targets".equals(code)) return null;
            return speech.isEmpty() ? null : speech;
        }
        return speech.isEmpty() ? "Xong." : speech;
    }

    // ------------------------------------------------------------------ MQTT

    String node() {
        String n = cfg.s("hostName").toLowerCase(java.util.Locale.US).replaceAll("[^a-z0-9_-]", "");
        return n.isEmpty() ? "xluc-r1" : n;
    }

    String base() { return "xluc/" + node(); }

    /** Cấu hình tự nhận thiết bị của Home Assistant: {topic, nội dung}. */
    String[][] discovery(String version) throws Exception {
        String b = base(), n = node(), pre = cfg.s("mqttPrefix").trim().isEmpty() ? "homeassistant" : cfg.s("mqttPrefix").trim();
        JSONObject dev = new JSONObject().put("identifiers", new org.json.JSONArray().put(n)).put("name", "XLUC R1 (" + n + ")")
                .put("manufacturer", "XLUC").put("model", "Phicomm R1").put("sw_version", version);
        Object[][] ents = {
            {"sensor", "state", new JSONObject().put("name", "Trạng thái").put("state_topic", b + "/state").put("value_template", "{{ value_json.state }}")
                    .put("json_attributes_topic", b + "/state").put("icon", "mdi:speaker")},
            {"sensor", "title", new JSONObject().put("name", "Đang phát").put("state_topic", b + "/state").put("value_template", "{{ value_json.title }}")
                    .put("icon", "mdi:music")},
            {"number", "volume", new JSONObject().put("name", "Âm lượng").put("state_topic", b + "/state").put("value_template", "{{ value_json.volume }}")
                    .put("command_topic", b + "/volume/set").put("min", 0).put("max", 100).put("step", 5).put("unit_of_measurement", "%").put("icon", "mdi:volume-high")},
            {"switch", "light", new JSONObject().put("name", "Đèn loa").put("state_topic", b + "/state").put("value_template", "{{ value_json.light }}")
                    .put("command_topic", b + "/light/set").put("payload_on", "ON").put("payload_off", "OFF").put("icon", "mdi:led-on")},
            {"text", "say", new JSONObject().put("name", "Đọc câu").put("command_topic", b + "/say").put("max", 255).put("icon", "mdi:account-voice")},
            {"text", "play", new JSONObject().put("name", "Phát nhạc").put("command_topic", b + "/play").put("max", 255).put("icon", "mdi:play")},
            {"button", "stop", new JSONObject().put("name", "Dừng").put("command_topic", b + "/stop").put("icon", "mdi:stop")},
            {"button", "next", new JSONObject().put("name", "Bài tiếp").put("command_topic", b + "/next").put("icon", "mdi:skip-next")},
        };
        String[][] out = new String[ents.length][];
        for (int i = 0; i < ents.length; i++) {
            JSONObject c = (JSONObject) ents[i][2];
            c.put("unique_id", n + "_" + ents[i][1]).put("object_id", n + "_" + ents[i][1]).put("device", dev)
             .put("availability_topic", b + "/availability");
            out[i] = new String[]{pre + "/" + ents[i][0] + "/" + n + "/" + ents[i][1] + "/config", c.toString()};
        }
        return out;
    }

    /** Lệnh từ Home Assistant. */
    void onCommand(String topic, String payload) {
        String b = base(), p = payload.trim();
        if (topic.equals(b + "/volume/set")) { try { sp.setVolume((int) Math.round(Double.parseDouble(p))); } catch (NumberFormatException ignored) { } }
        else if (topic.equals(b + "/light/set")) sp.light("ON".equalsIgnoreCase(p));
        else if (topic.equals(b + "/say")) { if (!p.isEmpty()) sp.say(p); }
        else if (topic.equals(b + "/play")) { if (!p.isEmpty()) sp.play(p); }
        else if (topic.equals(b + "/stop")) sp.stop();
        else if (topic.equals(b + "/next")) sp.next();
        else return;
        L.i("Home Assistant: " + topic.substring(b.length() + 1) + (p.isEmpty() || p.equals("PRESS") ? "" : " " + p));
        lastState = "";
    }

    public boolean mqttEnabled() { return !cfg.s("mqttHost").trim().isEmpty(); }

    /** Bật / tắt MQTT theo cài đặt (gọi lại khi đổi cài đặt). */
    public synchronized void apply(final String version) {
        mqttOn = false;
        mqtt.close();
        Thread old = mqttThread;
        if (old != null) old.interrupt();
        mqttThread = null;
        if (!mqttEnabled()) { mqttStatus = "tắt"; return; }
        mqttOn = true;
        Thread t = new Thread(new Runnable() { @Override public void run() { mqttLoop(version); } }, "mqtt");
        mqttThread = t;
        t.start();
    }

    private void mqttLoop(String version) {
        int fails = 0;
        Thread me = Thread.currentThread();
        while (mqttOn && mqttThread == me) {
            try {
                String host = cfg.s("mqttHost").trim();
                int port = 1883;
                try { port = Integer.parseInt(cfg.s("mqttPort").trim()); } catch (Exception ignored) { }
                mqttStatus = "đang kết nối " + host;
                mqtt.connect(host, port, "xluc-" + node(), cfg.s("mqttUser").trim(), cfg.s("mqttPass"), base() + "/availability", "offline");
                for (String[] d : discovery(version)) mqtt.publish(d[0], d[1], true);
                mqtt.publish(base() + "/availability", "online", true);
                mqtt.subscribe(base() + "/#");
                mqttStatus = "đã kết nối " + host;
                L.i("MQTT: đã nối " + host + ", Home Assistant sẽ tự nhận loa");
                fails = 0;
                lastState = "";
                Thread pub = new Thread(new Runnable() { @Override public void run() { publishLoop(); } }, "mqtt-pub");
                pub.start();
                try {
                    mqtt.readLoop(new Mqtt.Listener() { @Override public void onMessage(String t, String p) { onCommand(t, p); } });
                } finally { pub.interrupt(); }
            } catch (Throwable e) {
                if (!mqttOn || mqttThread != me) break;
                mqttStatus = "lỗi: " + e.getMessage();
                if (fails++ < 3) L.e("MQTT", e);
            }
            mqtt.close();
            try { Thread.sleep(Math.min(120000, 5000L * Math.max(1, fails))); } catch (InterruptedException e) { break; }
        }
    }

    private void publishLoop() {
        long lastPing = System.currentTimeMillis();
        while (!Thread.currentThread().isInterrupted() && mqtt.connected()) {
            try {
                String s = sp.state().toString();
                if (!s.equals(lastState)) { mqtt.publish(base() + "/state", s, true); lastState = s; }
                if (System.currentTimeMillis() - lastPing > 45000) { mqtt.ping(); lastPing = System.currentTimeMillis(); }
                Thread.sleep(2000);
            } catch (InterruptedException e) { return;
            } catch (Throwable e) { mqtt.close(); return; }
        }
    }

    public void stop() {
        mqttOn = false;
        try { if (mqtt.connected()) mqtt.publish(base() + "/availability", "offline", true); } catch (Exception ignored) { }
        mqtt.close();
    }
}
