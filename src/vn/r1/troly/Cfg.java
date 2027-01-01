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
        {"oaEffort", "low"},            // low = dặn model bớt suy nghĩ cho nhanh | auto = để model tự quyết
        {"oaAlt", ""},                  // địa chỉ dịch vụ riêng của người dùng, nhớ lại khi chuyển sang Groq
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
        {"sttUse", "groq"},             // nơi nghe giọng nói: groq | cf | gem; các nơi khác đã có khóa thì để dự phòng (Stt)
        {"cfAccount", ""}, {"cfToken", ""}, {"gemKey", ""},
        {"xzHear", "false"},            // chế độ Xiaozhi: loa cũng nhờ dịch vụ trên nghe lại câu lệnh, đúng hơn chữ máy chủ Xiaozhi nghe ra
        {"ttsMode", "google"},          // google | vivut | azure | pc | system
        {"vvVoice", "kim-thanh"}, {"vvRate", "0"},   // giọng tạo ngay trên loa (Vivut): kim-thanh | mai-anh | adam | duc-tri, nhanh chậm %
        {"pcVoice", ""}, {"pcEngine", "auto"},  // giọng làm trên máy tính (PcVoice): tên giọng ("" = nữ miền Nam), auto | turbo | nano
        {"azKey", ""}, {"azRegion", "southeastasia"}, {"azVoice", "vi-VN-HoaiMyNeural"},    // giọng đọc Microsoft Azure (Azure)
        {"azRate", "0"}, {"azPitch", "0"},      // nhanh chậm, cao thấp (%)
        {"wakeMode", "false"},
        {"wakeEngine", "vosk"},         // vosk = ngay trên loa | xiaozhi = máy chủ Xiaozhi nhận dạng (chế độ Xiaozhi) | groq
        {"wakeConf", "0.40"},           // độ chắc chắn tối thiểu (0..1); thử với mô hình thật: 0.40-0.70 đều 0 nhận nhầm
        {"wakeGain", "6"},              // tự khuếch đại tiếng mic tối đa bao nhiêu lần trước khi nhận "loa ơi" (1 = tắt)
        {"wakeWords", "loa ơi, ơi loa"},
        {"ledOn", "true"},
        {"rimOn", "true"},              // vành 24 bóng trắng
        {"rgbMode", ""},                // bản ≤ 2.16 (chỉ để chuyển sang ledFx)
        {"ledFx", "rainbow"},           // hiệu ứng nền (LedArt.EFFECTS)
        {"ledPal", "auto"},             // dải màu: auto = theo hiệu ứng | mã trong LedArt.PALETTES | custom (ledColors)
        {"ledColors", "ff2d55,ff9500,34c759,0a84ff"},   // dải màu người dùng tự pha, tối đa 8 màu
        {"ledSpeed", "100"},            // tốc độ %
        {"ledBright", "100"},           // độ sáng đế %
        {"ledDir", "1"},                // chiều chạy: 1 | -1
        {"ledRep", "1"},                // dải màu lặp mấy lần quanh vòng
        {"ledAmb", "true"},             // đèn nền (lúc chờ / phát nhạc); tắt thì đèn chỉ sáng khi nghe / nói
        {"ledPlayFx", ""},              // hiệu ứng riêng khi phát nhạc; rỗng = như lúc chờ
        {"ledShuffle", "0"},            // tự đổi hiệu ứng mỗi bao nhiêu phút (0 = không)
        {"ledTalk", "siri"},            // dải màu lúc nghe / nghĩ / nói; mine = theo hiệu ứng nền
        {"ledVol", "true"},             // vành hiện mức âm lượng khi đổi
        {"ledPix", "auto"},             // điều khiển từng bóng: auto | off (kiểu cũ 7 màu)
        {"rimFx", "auto"},              // kiểu vành: auto = theo hiệu ứng | mã trong LedArt.RIMS
        {"rimBright", "70"},            // độ sáng vành %
        {"rimTop", "0"},                // bóng nào ở vị trí 12 giờ (0..23)
        {"ledNightDim", "0"},           // ban đêm: 0 = tắt, khác 0 = giảm còn bấy nhiêu %
        {"rgbNight", "false"},          // tắt đèn ban đêm
        {"rgbNightFrom", "22"},
        {"rgbNightTo", "6"},
        {"ledStatus", "true"},          // lúc nghe / nghĩ / nói thì hiện màu theo trạng thái
        {"wakeSound", "bakayaro"},      // âm báo khi bắt đầu nghe: random | beep | bakayaro | custom | lib (kho âm báo) | mã trong Tones
        {"wakeSkip", ""}, {"endSkip", ""},   // ngẫu nhiên: các tiếng có sẵn người dùng bỏ chọn (mã cách nhau dấu phẩy)
        {"ledIdle", "504"},
        {"ledListening", "501"},
        {"ledThinking", "503,502"},     // đơn sắc: viền + xanh dương (bản ≤2.4: 505,309,503 = hiệu ứng nhiều màu của loa)
        {"ledSpeaking", "503,255"},     // đơn sắc: viền + xanh ngọc (bản ≤2.4: 204 = hiệu ứng)
        {"ledMusic", "309"},
        {"keepFront", "true"},
        {"hostName", "xluc-r1"},        // tên mạng: http://xluc-r1.local:8080          // giữ màn hình app ở trên cùng để nhận nút bấm trên đầu loa
        {"micSource", "1"},             // 1 = MIC, 6 = VOICE_RECOGNITION, 7 = VOICE_COMMUNICATION
        {"sampleRate", "16000"},
        {"xzFollow", "true"},           // trả lời xong thì nghe tiếp, không cần gọi lại (mọi chế độ)
        {"speed", "balanced"},             // tốc độ phản hồi: ultra | balanced | careful (im bao lâu thì coi là nói xong)
        {"vadMin", "300"},              // ngưỡng năng lượng tối thiểu để coi là có tiếng nói
        {"radioUrl", ""},
        {"musicServer", ""},            // http://IP-máy-tính:8765 (tools/r1-music-server.py)
        {"musicPiped", "false"},        // dự phòng cuối: máy chủ YouTube công cộng (Piped, hay bị chặn)
        {"playShuffle", "false"},       // nghe ngẫu nhiên
        {"playRepeat", "0"},            // lặp lại: 0 tắt, 1 cả danh sách, 2 một bài
        {"playSpeed", "1"},             // tốc độ phát 0.5 – 2 (cần ExoPlayer)
        {"weatherCity", "Hà Nội"},      // nơi xem thời tiết khi không nói tên nơi
        {"weatherGeo", ""},             // tọa độ nơi đã chọn trên trang: "tên|vĩ độ|kinh độ" (chỉ dùng khi tên khớp weatherCity)
        {"oneVoice", "true"},           // chế độ Xiaozhi: để trợ lý báo thay giọng Google khi được
        {"voiceDone", "true"},          // làm xong việc thì nói một câu ("mình đã mở bài… cho bạn rồi nhé")
        {"xzTools", "true"},            // cho trợ lý Xiaozhi tự gọi việc trên loa: mở nhạc, thiết bị trong nhà, tìm trên mạng (Tools)
        {"msgOn", "true"},              // hỏi hộp thư của người phát hành app (Inbox)
        {"msgSay", "true"},             // có tin nhắn thì đọc lên
        {"timeZone", "Asia/Ho_Chi_Minh"},   // múi giờ cho hẹn giờ / báo thức (loa R1 có thể để giờ Trung Quốc)
        {"endSound", "chime"},          // âm báo hết hội thoại: random | chime | beep | wake | off | lib | mã trong Tones
        {"eqOn", "false"},              // bộ chỉnh âm
        {"eqPreset", "flat"},
        {"eqBands", ""},                // mức từng dải (millibel), cách nhau dấu phẩy — khi eqPreset = custom
        {"eqBass", "0"},                // tăng bass 0..1000
        {"uiGlass", "liquid"},          // kính mờ trang điều khiển: off | medium | strong | liquid
        {"uiLab", "false"},             // hiện mục ẩn (kho âm thanh): chạm 5 lần vào số phiên bản
        {"uiStyle", ""},                // kiểu giao diện trang điều khiển: "" (Kính lỏng) | loa | to | dai | lich | phong | pixel | truyen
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
        {"apAuto", "true"},             // mất mạng thì loa tự phát WiFi để cài lại
        {"apName", "XLUC-R1"},
        {"keyReport", "true"},          // mỗi ngày báo mã máy, phiên bản cho người phát hành (Report)
        {"dlnaYt", "true"},             // hiện trong nút truyền của app YouTube, YouTube Music
        {"dlnaAir", "true"},            // nhận nhạc AirPlay từ iPhone / iPad / Mac
        {"btOn", "false"},              // chế độ loa Bluetooth
        {"btName", "XLUC R1"},
        {"btAutoOff", "10"},            // phút không có thiết bị kết nối thì tự tắt Bluetooth (0 = không tắt)
        {"btnGrab", "false"},           // giữ riêng nút trên loa: trợ lý gốc và app khác không nhận được
        {"btnScan", ""},                // mã quét nút trên đầu loa do người dùng dạy (trống = theo bảng phím của loa)
        {"alarmBtn", "stop"},           // nút trên loa lúc báo thức kêu: stop = tắt | snooze = báo lại (nhấn đúp mới tắt hẳn)
        {"alarmSnooze", "5"},           // báo lại sau mấy phút
        {"alarmMax", "5"},              // kêu tối đa mấy phút rồi tự báo lại
        {"alarmRamp", "true"},          // to dần
        {"alarmLight", "10"},           // đèn bình minh trước mấy phút (0 = tắt)
        {"alarmBrief", "true"},         // tắt báo thức buổi sáng xong thì đọc ngày, thời tiết, lịch hôm nay
        {"noteTime", "480"},            // giờ nhắc ghi chú cả ngày (phút trong ngày)
        {"sleepMix", "rain:70,thunder:45,wind:20"},   // bộ âm thanh ngủ lần trước
        {"sleepMin", "60"},             // tự tắt sau mấy phút (0 = tới sáng)
        {"sleepVol", "35"},             // âm lượng loa trong chế độ ngủ (0 = giữ nguyên)
        {"sleepDuck", "12"},            // trợ lý nói thì âm thanh ngủ còn mấy %
        {"sleepLight", "fade"},         // đèn khi ngủ: fade = mờ dần rồi tắt | off | keep
        {"sleepMine", ""},              // bộ trộn người dùng lưu: "tên|mã:mức,…" mỗi dòng một bộ
        {"alarmSound", "chime"},        // âm báo thức: chime | digital | bell | soft | custom (file tải lên)
        {"remindSound", "soft"},        // chuông nhắc việc, nhắc lịch: như alarmSound, hoặc same = giống báo thức
        {"remindVol", "60"},            // âm lượng nhắc việc, nhắc lịch (0 = dùng âm lượng hiện tại)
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
    static final String[] SECRET = {"cfToken", "gemKey", "azKey", "claudeKey", "sttKey", "oaKey", "haToken", "mqttPass"};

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
        String old = sp.getString("rgbMode", "");
        if (!old.isEmpty() && !sp.contains("ledFx")) {                      // kiểu đèn cũ → hiệu ứng mới
            if ("off".equals(old)) ed.putString("ledAmb", "false"); else ed.putString("ledFx", LedFx.fromOld(old));
            if ("solid".equals(old)) try { ed.putString("ledColors", LedFx.hex(Integer.parseInt(sp.getString("rgbColor", "255")))); } catch (NumberFormatException ignored) { }
            ed.remove("rgbMode");
            ch = true;
        }
        if (ch) ed.apply();
    }

    static String def(String k) {
        for (String[] kv : KEYS) if (kv[0].equals(k)) return kv[1];
        return "";
    }

    volatile Activation act;                                       // null = không khóa gì
    public String s(String k) { String v = sp.getString(k, def(k)); Activation a = act; return a == null || a.on() ? v : Activation.gate(k, v); }
    /** Giá trị đã lưu, không xét key. */
    String raw(String k) { return sp.getString(k, def(k)); }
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
    public void update(JSONObject o) { set(o); }
    /** Lưu; trả về các mục không đổi được vì chưa có key. */
    java.util.List<String> set(JSONObject o) {
        java.util.List<String> no = new java.util.ArrayList<>();
        Activation a = act;
        boolean shut = a != null && !a.on();
        SharedPreferences.Editor ed = sp.edit();
        for (String[] kv : KEYS) {
            if (!o.has(kv[0])) continue;
            String v = String.valueOf(o.opt(kv[0])).trim();
            if (isSecret(kv[0]) && v.startsWith("****")) continue;
            if (kv[0].equals("systemPrompt") && v.isEmpty()) v = DEFAULT_SYSTEM;
            if (shut) {                                                 // mục cần key: không ghi, để dành giá trị người dùng đã chọn từ trước
                if (!Activation.gate(kv[0], v).equals(v)) { no.add(kv[0]); continue; }
                if (v.equals(s(kv[0]))) continue;
            }
            ed.putString(kv[0], v);
        }
        ed.apply();
        return no;
    }
}
