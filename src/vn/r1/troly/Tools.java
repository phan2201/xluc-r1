package vn.r1.troly;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Việc trên loa mà trợ lý Xiaozhi được tự gọi (giao thức MCP qua WebSocket, loa là phía cung cấp công cụ). Nhờ vậy câu nói không đúng mẫu
 * ("nóng quá", "kiếm bài nào có câu…") vẫn làm được: máy chủ hiểu ý rồi gọi về đây. Chỉ có tác dụng khi máy chủ hỏi tới; công tắc xzTools.
 */
final class Tools {
    /** Làm việc thật; tách ra để kiểm thử được. */
    interface Do { String run(String name, JSONObject args) throws Exception; }

    private static JSONObject str(String d) throws Exception { return new JSONObject().put("type", "string").put("description", d); }
    private static JSONObject num(int a, int b, String d) throws Exception { return new JSONObject().put("type", "integer").put("minimum", a).put("maximum", b).put("description", d); }
    private static JSONObject tool(String n, String d, JSONObject props, String... need) throws Exception {
        JSONObject in = new JSONObject().put("type", "object").put("properties", props);
        if (need.length > 0) in.put("required", new JSONArray(java.util.Arrays.asList(need)));
        return new JSONObject().put("name", n).put("description", d).put("inputSchema", in);
    }

    static JSONArray list() throws Exception {
        return new JSONArray()
            .put(tool("self.music.play", "Mở bài hát, nhạc, truyện, podcast trên loa. Luôn gọi khi người dùng muốn nghe nhạc; xong thì báo một câu ngắn là đã mở bài gì.", new JSONObject().put("query", str("Tên bài, có thể kèm ca sĩ")), "query"))
            .put(tool("self.music.play_by_lyrics", "Mở bài hát theo một câu trong lời bài.", new JSONObject().put("lyrics", str("Câu hát người dùng đọc")), "lyrics"))
            .put(tool("self.radio.play", "Mở đài phát thanh (VOV1, VOV3, VOV Giao thông...).", new JSONObject().put("station", str("Tên đài")), "station"))
            .put(tool("self.music.control", "Điều khiển nhạc đang phát.", new JSONObject().put("action", str("pause | resume | next | previous | stop")), "action"))
            .put(tool("self.audio_speaker.set_volume", "Đặt âm lượng loa.", new JSONObject().put("volume", num(0, 100, "Phần trăm")), "volume"))
            .put(tool("self.home.get_devices", "Xem các thiết bị thông minh trong nhà, cái nào đang bật, đang tắt.", new JSONObject()))
            .put(tool("self.home.control", "Bật, tắt hoặc chỉnh sáng một thiết bị trong nhà (đèn, quạt, ổ cắm, máy lạnh...). Chỉ gọi khi người dùng thật sự muốn đổi trạng thái thiết bị.", new JSONObject().put("device", str("Tên thiết bị, ví dụ: quạt, đèn phòng khách")).put("on", new JSONObject().put("type", "boolean").put("description", "true = bật, false = tắt")).put("brightness", num(0, 100, "Độ sáng, 0 = không đổi")), "device", "on"))
            .put(tool("self.web.search", "Tìm thông tin mới trên Internet: cấu hình và giá sản phẩm, tin tức, kết quả, sự kiện. Luôn dùng khi câu hỏi cần thông tin mới hoặc bạn không chắc.", new JSONObject().put("query", str("Từ khóa tìm kiếm")), "query"))
            .put(tool("self.info.get", "Giờ, ngày, âm lịch, tin tức, báo thức đã đặt. Luôn gọi khi được hỏi, không tự đoán.", new JSONObject().put("what", str("time | date | lunar | news | alarms")), "what"))
            .put(tool("self.weather.get", "Xem thời tiết. Luôn gọi khi được hỏi, không tự đoán.", new JSONObject().put("place", str("Tỉnh, thành phố; để trống = nơi đã lưu trên loa")).put("day", num(0, 6, "0 = hôm nay, 1 = ngày mai...")), "day"))
            .put(tool("self.speaker.command", "Lệnh khác của loa bằng tiếng Việt: đặt báo thức, hẹn giờ, nhắc việc, chế độ đi ngủ, bật tiếng mưa, đổi đèn loa, bật Bluetooth, nhắn tin cho người phát hành.", new JSONObject().put("command", str("Câu lệnh, ví dụ: đặt báo thức 6 giờ sáng")), "command"));
    }

    /** Thiếu gì để gọi được {name, arguments}; null = đủ. */
    static String missing(JSONObject call) {
        try {
            JSONArray l = list();
            for (int i = 0; i < l.length(); i++) {
                if (!l.getJSONObject(i).getString("name").equals(call.optString("name"))) continue;
                JSONArray need = l.getJSONObject(i).getJSONObject("inputSchema").optJSONArray("required");
                for (int k = 0; need != null && k < need.length(); k++) if (call.optJSONObject("arguments") == null || !call.getJSONObject("arguments").has(need.getString(k))) return need.getString(k);
                return null;
            }
        } catch (Exception ignored) { }
        return "name";
    }

    /** Trả lời một tin JSON-RPC; null = không cần trả lời (thông báo). */
    static JSONObject handle(JSONObject q, String version, Do run) {
        try {
            Object id = q.opt("id");
            if (id == null || id == JSONObject.NULL) return null;
            JSONObject r = new JSONObject().put("jsonrpc", "2.0").put("id", id), p = q.optJSONObject("params");
            if (p == null) p = new JSONObject();
            switch (q.optString("method")) {
                case "initialize": return r.put("result", new JSONObject().put("protocolVersion", "2024-11-05").put("capabilities", new JSONObject().put("tools", new JSONObject())).put("serverInfo", new JSONObject().put("name", "xluc-r1").put("version", version)));
                case "ping": return r.put("result", new JSONObject());
                case "tools/list": return r.put("result", new JSONObject().put("tools", list()));
                case "tools/call": {
                    String n = p.optString("name");
                    JSONArray l = list();
                    JSONObject t = null;
                    for (int i = 0; i < l.length(); i++) if (l.getJSONObject(i).getString("name").equals(n)) t = l.getJSONObject(i);
                    if (t == null) return r.put("error", new JSONObject().put("code", -32602).put("message", "Unknown tool: " + n));
                    JSONObject a = p.optJSONObject("arguments");
                    if (a == null) a = new JSONObject();
                    JSONArray need = t.getJSONObject("inputSchema").optJSONArray("required");
                    for (int i = 0; need != null && i < need.length(); i++) if (!a.has(need.getString(i))) return r.put("error", new JSONObject().put("code", -32602).put("message", "Missing argument: " + need.getString(i)));
                    try { return r.put("result", said(run.run(n, a), false)); }
                    catch (Throwable e) { return r.put("result", said("Không làm được: " + e.getMessage(), true)); }
                }
                default: return r.put("error", new JSONObject().put("code", -32601).put("message", "Method not found"));
            }
        } catch (Exception e) { return null; }
    }
    private static JSONObject said(String t, boolean bad) throws Exception {
        return new JSONObject().put("content", new JSONArray().put(new JSONObject().put("type", "text").put("text", t == null || t.isEmpty() ? "Đã làm xong." : t))).put("isError", bad);
    }
}
