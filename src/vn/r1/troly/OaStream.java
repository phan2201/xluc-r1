package vn.r1.troly;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Đọc câu trả lời của AI kiểu OpenAI dạng dòng chảy: báo từng đoạn chữ ngay khi có để loa đọc luôn, cuối cùng trả về
 * message giống câu trả lời thường (content + tool_calls). Máy chủ không biết gửi dòng chảy thì trả JSON một cục: vẫn đọc được.
 */
final class OaStream {
    private OaStream() { }

    static JSONObject read(InputStream is, ClaudeStream.Sink sink) throws Exception {
        BufferedReader in = new BufferedReader(new InputStreamReader(is, "UTF-8"));
        StringBuilder text = new StringBuilder(), whole = new StringBuilder();
        java.util.TreeMap<Integer, JSONObject> calls = new java.util.TreeMap<>();
        Think think = new Think(sink);
        String finish = "", line;
        boolean events = false, done = false;
        while (!done && (line = in.readLine()) != null) {
            if (!line.startsWith("data:")) {
                if (!events && !line.startsWith(":") && !line.startsWith("event:")) whole.append(line).append('\n');
                continue;
            }
            events = true;
            String d = line.substring(5).trim();
            if (d.isEmpty()) continue;
            if (d.equals("[DONE]")) { done = true; continue; }
            JSONObject e = new JSONObject(d);
            if (e.has("error") && !e.isNull("error")) throw new IOException("AI lỗi giữa chừng: " + e.opt("error"));
            JSONArray ch = e.optJSONArray("choices");
            JSONObject c = ch == null ? null : ch.optJSONObject(0);
            if (c == null) continue;
            if (!c.isNull("finish_reason")) finish = c.optString("finish_reason");
            JSONObject m = c.optJSONObject("delta");
            if (m == null) continue;
            if (!m.isNull("content")) {
                String s = m.optString("content", "");
                text.append(s);
                think.text(s);
            }
            JSONArray tc = m.optJSONArray("tool_calls");
            for (int i = 0; tc != null && i < tc.length(); i++) {
                JSONObject t = tc.getJSONObject(i), fn = t.optJSONObject("function");
                int k = t.optInt("index", i);
                JSONObject to = calls.get(k);
                if (to == null) calls.put(k, to = new JSONObject().put("type", "function").put("id", "c" + k)
                        .put("function", new JSONObject().put("name", "").put("arguments", "")));
                if (!t.isNull("id") && !t.optString("id").isEmpty()) to.put("id", t.optString("id"));
                if (fn == null) continue;
                JSONObject f = to.getJSONObject("function");
                if (!fn.isNull("name")) f.put("name", f.optString("name") + fn.optString("name"));
                if (!fn.isNull("arguments")) f.put("arguments", f.optString("arguments") + fn.optString("arguments"));
            }
        }
        if (!events) {                                                      // trả một cục như thường
            JSONObject all = new JSONObject(whole.toString());
            JSONArray ch = all.optJSONArray("choices");
            JSONObject c = ch == null ? null : ch.optJSONObject(0), m = c == null ? null : c.optJSONObject("message");
            if (m == null) throw new IOException("AI trả lời lạ: " + (whole.length() > 200 ? whole.substring(0, 200) : whole));
            if (!m.isNull("content")) { think.text(m.optString("content", "")); think.end(); }
            return m;
        }
        if (!done && finish.isEmpty()) throw new IOException("AI ngắt kết nối giữa chừng");
        if (finish.equals("length")) L.i("AI viết quá dài, câu trả lời bị cắt ở giới hạn");
        think.end();
        JSONObject m = new JSONObject().put("role", "assistant").put("content", text.toString());
        if (!calls.isEmpty()) m.put("tool_calls", new JSONArray(calls.values()));
        return m;
    }

    /** Giữ lại phần suy nghĩ trong thẻ think, chỉ chuyển tiếp lời trả lời (thẻ có thể bị cắt đôi giữa hai đoạn). */
    static final class Think {
        private static final String OPEN = "<think>", CLOSE = "</think>";
        private final ClaudeStream.Sink to;
        private final StringBuilder b = new StringBuilder();
        private boolean in = false;

        Think(ClaudeStream.Sink to) { this.to = to; }

        void text(String s) {
            b.append(s);
            while (true) {
                String tag = in ? CLOSE : OPEN;
                int i = b.indexOf(tag);
                if (i < 0) break;
                if (!in) give(b.substring(0, i));
                b.delete(0, i + tag.length());
                in = !in;
            }
            int keep = tail(in ? CLOSE : OPEN);
            if (!in) give(b.substring(0, b.length() - keep));
            b.delete(0, b.length() - keep);
        }

        void end() { if (!in) give(b.toString()); b.setLength(0); }

        private void give(String s) { if (to != null && !s.isEmpty()) to.text(s); }

        /** Mấy chữ cuối có thể là đầu của thẻ chưa tới hết. */
        private int tail(String tag) {
            for (int n = Math.min(tag.length() - 1, b.length()); n > 0; n--) if (tag.startsWith(b.substring(b.length() - n))) return n;
            return 0;
        }
    }
}
