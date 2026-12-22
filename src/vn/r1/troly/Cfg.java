package vn.r1.troly;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONObject;

/** Cấu hình, lưu trong SharedPreferences. */
public final class Cfg {
    public static final String DEFAULT_SYSTEM =
        "Bạn là trợ lý ảo giọng nói trên một chiếc loa thông minh ở Việt Nam. "
      + "Câu trả lời của bạn sẽ được đọc thành tiếng qua loa, nên: trả lời bằng tiếng Việt; "
      + "ngắn gọn, thường 1 đến 3 câu, trừ khi người dùng yêu cầu dài hơn; dùng văn nói tự nhiên, thân thiện; "
      + "không dùng markdown, gạch đầu dòng, bảng, emoji hay ký hiệu đặc biệt; "
      + "viết số, ngày giờ và đơn vị theo cách đọc lên nghe tự nhiên. "
      + "Câu hỏi đến từ nhận dạng giọng nói nên có thể sai chính tả hoặc thiếu chữ: hãy đoán ý hợp lý nhất, "
      + "nếu thật sự không hiểu thì hỏi lại thật ngắn.";

    // Danh sách khóa: tên, giá trị mặc định
    static final String[][] KEYS = {
        {"mode", "xiaozhi"},            // xiaozhi | openai | claude
        {"xzOtaUrl", "https://api.tenclass.net/xiaozhi/ota/"},
        {"oaUrl", "https://api.groq.com/openai/v1"},
        {"oaKey", ""},
        {"oaModel", ""},                // để trống = tự chọn
        {"claudeKey", ""},
        {"claudeModel", "claude-opus-5-5"},
        {"effort", "low"},
        {"webSearch", "true"},
        {"claudeSearch", "free"},       // Claude tìm web: free = DuckDuckGo trên loa | anthropic = của Anthropic (0,01 $ / lượt)
        {"claudeLimitDay", "0"},        // giới hạn tiền Claude mỗi ngày / tháng ($), 0 = không giới hạn
        {"claudeLimitMonth", "0"},
        {"systemPrompt", DEFAULT_SYSTEM},
        {"sttUrl", "https://api.groq.com/openai/v1/audio/transcriptions"},
        {"sttKey", ""},
        {"sttModel", "whisper-large-v3-turbo"},
        {"ttsMode", "google"},          // google | system
        {"wakeMode", "false"},
        {"wakeEngine", "vosk"},         // vosk = ngay trên loa | xiaozhi = máy chủ Xiaozhi nhận dạng (chế độ Xiaozhi) | groq
        {"wakeConf", "0.40"},           // độ chắc chắn tối thiểu (0..1); thử với mô hình thật: 0.40-0.70 đều 0 nhận nhầm
        {"wakeGain", "6"},              // tự khuếch đại tiếng mic tối đa bao nhiêu lần trước khi nhận "loa ơi" (1 = tắt)
        {"wakeWords", "loa ơi, ơi loa"},
        {"ledOn", "true"},
        {"rimOn", "true"},              // viền sáng mảnh (503 bật / 505 tắt)
        {"rgbMode", "rainbow"},         // đèn đế: off | solid | rainbow | blink | music | status
        {"rgbColor", "255"},            // màu cho solid / blink / music: 500 501 502 252 253 255 202
        {"rgbSpeed", "3"},              // giây mỗi bước đổi màu
        {"ledBright", "100"},           // độ sáng đèn % (thử nghiệm: cần loa có /sys/class/leds và quyền root)
        {"rgbColor2", "502"},           // màu thứ hai cho "xen kẽ"
        {"rgbFw", "309"},               // mã hiệu ứng có sẵn của loa (chế độ fw)
        {"rgbNight", "false"},          // tắt đèn ban đêm
        {"rgbNightFrom", "22"},
        {"rgbNightTo", "6"},
        {"ledStatus", "true"},          // lúc nghe / nghĩ / nói thì hiện màu theo trạng thái
        {"wakeSound", "bakayaro"},      // âm báo khi bắt đầu nghe: beep | bakayaro | custom (file tải lên)
        {"ledIdle", "504"},
        {"ledListening", "501"},
        {"ledThinking", "503,502"},     // đơn sắc: viền + xanh dương (bản ≤2.4: 505,309,503 = hiệu ứng nhiều màu của loa)
        {"ledSpeaking", "503,255"},     // đơn sắc: viền + xanh ngọc (bản ≤2.4: 204 = hiệu ứng)
        {"ledMusic", "309"},
        {"keepFront", "true"},
        {"hostName", "xluc-r1"},        // tên mạng: http://xluc-r1.local:8080          // giữ màn hình app ở trên cùng để nhận nút bấm trên đầu loa
        {"micSource", "1"},             // 1 = MIC, 6 = VOICE_RECOGNITION, 7 = VOICE_COMMUNICATION
        {"sampleRate", "16000"},
        {"speed", "ultra"},             // tốc độ phản hồi: ultra | balanced | careful (im bao lâu thì coi là nói xong)
        {"vadMin", "300"},              // ngưỡng năng lượng tối thiểu để coi là có tiếng nói
        {"radioUrl", ""},
        {"musicServer", ""},            // http://IP-máy-tính:8765 (tools/r1-music-server.py)
        {"musicPiped", "false"},        // dự phòng cuối: máy chủ YouTube công cộng (Piped, hay bị chặn)
        {"playShuffle", "false"},       // nghe ngẫu nhiên
        {"playRepeat", "0"},            // lặp lại: 0 tắt, 1 cả danh sách, 2 một bài
        {"playSpeed", "1"},             // tốc độ phát 0.5 – 2 (cần ExoPlayer)
        {"weatherCity", "Hà Nội"},      // nơi xem thời tiết khi không nói tên nơi
        {"timeZone", "Asia/Ho_Chi_Minh"},   // múi giờ cho hẹn giờ / báo thức (loa R1 có thể để giờ Trung Quốc)
        {"endSound", "chime"},          // âm báo hết hội thoại: chime | beep | wake | off
        {"eqOn", "false"},              // bộ chỉnh âm
        {"eqPreset", "flat"},
        {"eqBands", ""},                // mức từng dải (millibel), cách nhau dấu phẩy — khi eqPreset = custom
        {"eqBass", "0"},                // tăng bass 0..1000
        {"uiGlass", "liquid"},          // kính mờ trang điều khiển: off | medium | strong | liquid
        {"uiAccent", "violet"},         // màu chủ đạo trang điều khiển: violet | blue | teal | green | orange | pink
        {"bgTheme", "auto"},            // trang trí theo mùa: auto | rotate (tự đổi) | tên mẫu trong THM (index.html) | none
        {"bgEvery", "30"},              // rotate: đổi mẫu mỗi bao nhiêu phút
        {"bgImage", "0"},               // hình nền trang điều khiển: 0 = không có, khác 0 = phiên bản ảnh đã tải lên
        {"bgBlur", "0"},                // độ mờ hình nền (px)
        {"bgDim", "45"},                // độ tối phủ lên hình nền (%) để chữ dễ đọc
        {"stockLock", "false"},         // người dùng đã bấm khóa trợ lý gốc
        {"stockReleased", "false"},     // đang tạm mở vì mất mạng lâu (tự khóa lại khi có mạng)
        {"resumeOnBoot", "true"},       // mất điện, bật lại thì phát tiếp bài / đài đang nghe
        {"nightVol", "false"},          // ban đêm tự nhỏ tiếng
        {"nightVolFrom", "22"},
        {"nightVolTo", "6"},
        {"nightVolMax", "30"},          // âm lượng tối đa ban đêm (%)
        {"newsRss", ""},                // để trống = VnExpress tin mới nhất
        {"dlnaOn", "true"},             // nhận nhạc từ điện thoại qua DLNA / UPnP
        {"dlnaName", "XLUC R1"},
        {"btOn", "false"},              // chế độ loa Bluetooth
        {"btName", "XLUC R1"},
        {"btAutoOff", "10"},            // phút không có thiết bị kết nối thì tự tắt Bluetooth (0 = không tắt)
        {"btnScan", ""},                // mã quét nút trên đầu loa do người dùng dạy (trống = theo bảng phím của loa)
        {"alarmSound", "chime"},        // âm báo thức: chime | digital | bell | soft | custom (file tải lên)
        {"alarmVol", "70"},             // âm lượng khi báo thức / hết giờ / nhắc (0 = dùng âm lượng hiện tại)
        {"haUrl", ""},                  // http://IP-Home-Assistant:8123 — nói "bật đèn phòng khách"
        {"haToken", ""},                // mã truy cập dài hạn của Home Assistant
        {"mqttHost", ""},               // máy chủ MQTT (Mosquitto của Home Assistant): HA tự nhận loa
        {"mqttPort", "1883"},
        {"mqttUser", ""},
        {"mqttPass", ""},
        {"mqttPrefix", "homeassistant"},
        {"watchdog", "true"},           // tự phục hồi khi app / nhạc bị treo
        {"autoUpdate", "true"},
        {"updateChannel", "stable"},    // stable = bản ổn định | beta = nhận cả bản thử nghiệm         // tự cập nhật khi có bản mới (lúc loa rảnh)
        {"updateUrl", ""},              // để trống = update.json trên GitHub của app (Updater.REPO)
    };
    static final String[] SECRET = {"claudeKey", "sttKey", "oaKey", "haToken", "mqttPass"};

    private final SharedPreferences sp;

    public Cfg(Context c) {
        sp = c.getSharedPreferences("cfg", Context.MODE_PRIVATE);
        migrate();
    }

    /** Mã đèn trạng thái cũ là hiệu ứng nhiều màu của loa (trông như dải RGB chạy): đổi sang màu đơn sắc. */
    private void migrate() {
        SharedPreferences.Editor ed = sp.edit();
        boolean ch = false;
        if ("505,309,503".equals(sp.getString("ledThinking", null))) { ed.remove("ledThinking"); ch = true; }
        if ("204".equals(sp.getString("ledSpeaking", null))) { ed.remove("ledSpeaking"); ch = true; }
        if ("0.45".equals(sp.getString("wakeConf", null))) { ed.remove("wakeConf"); ch = true; }   // mặc định cũ: hạ cho nhạy hơn
        if (ch) ed.apply();
    }

    static String def(String k) {
        for (String[] kv : KEYS) if (kv[0].equals(k)) return kv[1];
        return "";
    }

    public String s(String k) { return sp.getString(k, def(k)); }
    public boolean b(String k) { return "true".equalsIgnoreCase(s(k)); }
    public int i(String k) {
        try { return Integer.parseInt(s(k).trim()); } catch (Exception e) { return Integer.parseInt(def(k)); }
    }

    static boolean isSecret(String k) {
        for (String x : SECRET) if (x.equals(k)) return true;
        return false;
    }

    /** Xuất cấu hình, che khóa API. */
    public JSONObject toJson() throws Exception {
        JSONObject o = new JSONObject();
        for (String[] kv : KEYS) {
            String v = s(kv[0]);
            if (isSecret(kv[0]) && v.length() > 0) {
                v = "****" + (v.length() > 4 ? v.substring(v.length() - 4) : "");
            }
            o.put(kv[0], v);
        }
        return o;
    }

    /** Cập nhật từ JSON; giá trị "****..." của khóa bí mật thì giữ nguyên. */
    public void update(JSONObject o) {
        SharedPreferences.Editor ed = sp.edit();
        for (String[] kv : KEYS) {
            if (!o.has(kv[0])) continue;
            String v = String.valueOf(o.opt(kv[0])).trim();
            if (isSecret(kv[0]) && v.startsWith("****")) continue;
            if (kv[0].equals("systemPrompt") && v.isEmpty()) v = DEFAULT_SYSTEM;
            ed.putString(kv[0], v);
        }
        ed.apply();
    }
}
