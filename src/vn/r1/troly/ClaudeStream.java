package vn.r1.troly;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Đọc câu trả lời Claude dạng dòng chảy (SSE): báo từng đoạn chữ ngay khi có, cuối cùng ghép lại đúng như câu trả lời thường. */
final class ClaudeStream {
    interface Sink { void text(String delta); }

    private ClaudeStream() { }

    static JSONObject read(InputStream is, Sink sink) throws Exception {
        BufferedReader in = new BufferedReader(new InputStreamReader(is, "UTF-8"));
        JSONObject msg = new JSONObject(), usage = new JSONObject();
        JSONArray content = new JSONArray();
        java.util.Map<Integer, StringBuilder> json = new java.util.HashMap<>();
        boolean done = false;
        String line;
        while (!done && (line = in.readLine()) != null) {
            if (!line.startsWith("data:")) continue;
            JSONObject e = new JSONObject(line.substring(5).trim());
            int i = e.optInt("index", -1);
            switch (e.optString("type")) {
                case "message_start":
                    msg = e.getJSONObject("message");
                    merge(usage, msg.optJSONObject("usage"));
                    break;
                case "content_block_start":
                    content.put(i, e.getJSONObject("content_block"));
                    break;
                case "content_block_delta": {
                    JSONObject d = e.getJSONObject("delta"), b = content.getJSONObject(i);
                    switch (d.optString("type")) {
                        case "text_delta":
                            b.put("text", b.optString("text") + d.optString("text"));
                            if (sink != null) sink.text(d.optString("text"));
                            break;
                        case "thinking_delta": b.put("thinking", b.optString("thinking") + d.optString("thinking")); break;
                        case "signature_delta": b.put("signature", b.optString("signature") + d.optString("signature")); break;
                        case "input_json_delta": {
                            StringBuilder s = json.get(i);
                            if (s == null) json.put(i, s = new StringBuilder());
                            s.append(d.optString("partial_json"));
                            break;
                        }
                        case "citations_delta":
                            if (b.optJSONArray("citations") == null) b.put("citations", new JSONArray());
                            b.getJSONArray("citations").put(d.get("citation"));
                            break;
                        default: break;
                    }
                    break;
                }
                case "content_block_stop": {
                    StringBuilder s = json.remove(i);
                    if (s != null && s.length() > 0) try { content.getJSONObject(i).put("input", new JSONObject(s.toString())); } catch (JSONException ignored) { }
                    break;
                }
                case "message_delta": {
                    JSONObject d = e.optJSONObject("delta");
                    if (d != null) for (java.util.Iterator<String> it = d.keys(); it.hasNext(); ) { String k = it.next(); msg.put(k, d.get(k)); }
                    merge(usage, e.optJSONObject("usage"));
                    break;
                }
                case "message_stop": done = true; break;
                case "error": throw new IOException("Claude lỗi giữa chừng: " + e.optJSONObject("error"));
                default: break;
            }
        }
        if (!done) throw new IOException("Claude ngắt kết nối giữa chừng");
        return msg.put("content", content).put("usage", usage);
    }

    /** Số liệu ở cuối là số cộng dồn: ghi đè số đầu. */
    private static void merge(JSONObject to, JSONObject from) throws JSONException {
        if (from == null) return;
        for (java.util.Iterator<String> it = from.keys(); it.hasNext(); ) { String k = it.next(); if (!from.isNull(k)) to.put(k, from.get(k)); }
    }
}
