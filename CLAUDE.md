# XLUC R1 — ghi chú cho Claude

App Android trợ lý giọng nói tiếng Việt + nghe nhạc cho loa **Phicomm R1** (Android 5.1, API 22, RK3229 ARMv7,
không màn hình, ADB qua mạng cổng 5555). Gói `vn.r1.troly`, điều khiển qua trang web trong app (cổng 8080, dự phòng
8081/8088/8090; tên mạng `xluc-r1.local`). Người dùng nói tiếng Việt: trả lời bằng tiếng Việt, ngắn gọn.

## Mức kiểm tra mặc định (tiết kiệm token)

- Mặc định: `./build.sh` + `./test.sh` + AppIT; đụng tới `web/index.html` thì chạy thêm `node tools/ui_check.js` (mở mọi thẻ / trang với loa giả `tools/ui_mock.py`, soát tên biến trùng: 2.21 từng khai báo trùng `OFF` làm lịch trống). Chỉ chạy máy ảo khi đụng tới trình phát, TLS, mã native, cập nhật OTA,
  hoặc người dùng ghi "thử kỹ". Không làm lại file Word / zip / ảnh demo trừ khi được nhờ.
- Gom thay đổi, phát hành OTA một lần ở cuối. Đọc phần mã cần sửa, không đọc cả dự án.

## Build và kiểm thử

- `./build.sh` → `R1TroLy.apk`. Các bước: gen_ui.py (nhúng `web/index.html` vào `Ui.java`) → javac (android-23.jar,
  Java 8) → `tools/compat` (ASM) sửa lời gọi hàm Android 5.1 không có trong thư viện → D8/L8 desugaring (min-api 21)
  → **`tools/apicheck.py` dừng build nếu còn gọi hàm thiếu trên API 22** → aapt + .so armeabi-v7a → ký `keystore.jks`.
- `TEST_X86=1 APK_OUT=... ./build.sh`: bản cài lên máy ảo Android 5.1 x86 (Conscrypt x86, không có Vosk).
- `./test.sh`: ~860 bài logic (JVM). `cd robotest && mvn -o test -Dtest=AppIT`: ~33 kịch bản cả app (Robolectric SDK 34,
  máy chủ giả MockWebServer, `r1.engine=mp` để dùng MediaPlayer giả lập). Lần đầu: `robotest/fetch-deps.sh`.
  Thử với Internet thật: `-Dtest=RealNetIT -Dr1.live=true` (chạy riêng).
- `android-22.jar` / `android-34.jar` không nằm trong kho (giấy phép SDK): `tools/fetch-sdk.sh` tự tải.

## Phát hành OTA

1. Tăng `android:versionCode` (bắt buộc) và `versionName` trong `AndroidManifest.xml`; cập nhật đầu `README.md`; commit, push `main`.
2. `tools/release.sh "ghi chú"` → build, test, đẩy `XLUC-R1-<bản>.apk` + `update.json` (và `update-beta.json`) lên nhánh **`ota`**
   (link APK trỏ vào đúng commit). Bản thử: `CHANNEL=beta tools/release.sh` (chỉ `update-beta.json`); chạy ổn thì `tools/promote.sh`. Kiểm tra: `curl -L https://raw.githubusercontent.com/phan2201/xluc-r1/ota/update.json`.
- Loa đọc nhánh `ota` và GitHub Releases. Phiên Claude **không được tạo GitHub Release** (bị chặn), dùng nhánh `ota`.
- **`keystore.jks` (mật khẩu trong build.sh) TUYỆT ĐỐI không commit** (.gitignore đã chặn). Người dùng giữ bản sao;
  ký khác khóa thì loa không nhận bản mới.
- Loa tự cài bằng `pm install -r` qua: cầu shell `ws://127.0.0.1:8080` → ADB nội bộ `127.0.0.1:5555` (`AdbLocal`) → su.
  APK tải về lưu ở bộ nhớ trong nếu thẻ nhớ không ghi được (R1: `/mnt/internal_sd` báo EACCES).

- 22–26/12/2026: 2.11–2.13 từng bị rút; 2.14, 2.15 (42), 2.17 (44), 2.20 (50), 2.22 (53) rồi 2.26.2 (61, bản ổn định đầu tiên có key), 2.27 (62), 2.29 (64), 2.45 (80, 01/01/2027) đã lên kênh ổn định theo yêu cầu người dùng (đưa bản cũ hơn beta: chép `update-beta.json` của commit tương ứng thành `update.json`). GitHub raw nhớ tạm 5 phút: vừa phát xong loa có thể chưa thấy bản mới. Bản sau: phát beta, thử trên loa thật rồi mới `tools/promote.sh`.

## Bản đồ mã (`src/vn/r1/troly`)

- `TroLyService` dịch vụ chính: vòng nghe mic / từ đánh thức, vòng đèn LED, OTA, `localCommand` (lệnh trên loa), `status()`.
- `WebServer` API `/api/*` (status, config, play, search, playitem, queue, pause, seek, prev/next, led, ledscan,
  update, wakeupload…) + cổng chuyển tiếp `/relay/` (`Relay`: tải nguồn theo đoạn 1 MB, đổi M4A chia đoạn sang AAC (`Adts`) khi dùng MediaPlayer).
- `Xiaozhi` (WebSocket Opus với xiaozhi.me; máy chủ đóng kết nối sau mỗi câu trả lời → tự nối lại nghe tiếp),
  `Claude`, `OpenAiChat`, `Stt`, `Speaker` (Google TTS, âm báo "Bakayaro" trong `res-java/`, file tải lên).
- Nhạc: `Music` (thứ tự nguồn, VOV có sẵn), `YouTubeSource` (NewPipe Extractor, chạy trong `guard()`: luồng riêng,
  đổi mọi Error thành Exception), `NctSource` (NhacCuaTui, OkHttp), `Player` (danh sách chờ, ngẫu nhiên, lặp, tốc độ, tua)
  trên `AudioEngine`: `ExoEngine` (Media3 **1.8.1** — bản cuối hỗ trợ Android 5) hoặc `MpEngine` (dự phòng).
- `Commands` nhận lệnh nói (dừng, âm lượng, mở bài/radio, `radioName` cho "VOV một", đèn, ngẫu nhiên/lặp).
- `Led` + `LedFx`: dịch vụ `msgcenter` `sendMsg(4096, mã, 0)`. Đèn đế 7 màu: 500 đỏ, 252 cam, 501 xanh lá, 255 xanh ngọc,
  502 xanh dương, 253 tím, 202 trắng thở; 504 tắt đèn đế; viền 503 bật / 505 tắt (gửi mã viền trước, màu sau).
- `Timers` (hẹn giờ / báo thức / nhắc / tắt nhạc: hiểu câu nói, lưu `timers.json`, `TroLyService.timerLoop` kiểm tra mỗi giây,
  múi giờ cấu hình `timeZone` vì R1 có thể để giờ Trung Quốc), `Favorites` (`favorites.json`), `Weather` (Open-Meteo,
  đổi địa chỉ khi thử bằng `r1.geoApi`/`r1.weatherApi`). Lệnh này ở chế độ Xiaozhi: loa tự trả lời và bảo máy chủ thôi.
- 2.2: `Lunar` (âm lịch Hồ Ngọc Đức, giờ/ngày/Tết), `News` (RSS), `Resume` (`resume.json`, phát tiếp sau mất điện),
  `Dlna` (SSDP 1900 + `/dlna/*` trên cổng web, SOAP AVTransport/RenderingControl/ConnectionManager, sự kiện GENA bằng socket thô),
  `Mqtt` (MQTT 3.1.1 QoS0 tự viết) + `HomeAssistant` (giọng nói → `/api/conversation/process`; MQTT discovery `xluc/<host>/…`),
  `BtSpeaker` (bật BT + cho tìm thấy bằng phản chiếu, chưa thử trên loa), `TroLyService.watchdog` (tắt bằng `-Dr1.watchdog=off`,
  AppIT đã tắt vì nó giết tiến trình). `Net.ip()` không bao giờ rỗng (trả "IP-cua-loa"): dùng `Net.online()`.
- 2.3: `WebSearch` (DuckDuckGo HTML `r1.ddg`, dự phòng Wikipedia) + `OpenAiChat` gọi công cụ `web_search` (model 400 "tool" thì
  nhớ và hỏi thẳng); `Eq` (Equalizer/BassBoost phiên 0); `Speaker.endSound` + `Commands.isGoodbye` (Xiaozhi: chào tạm biệt thì thôi nghe tiếp);
  `Net.ip()` xếp hạng card mạng (wlan > eth > lạ > p2p/ảo).
- 2.4: `Playlists` (`playlists.json` + chỗ nghe dở `nghe-do.json`, bài ≥10 phút; `Player.setStartAt` tua tới chỗ dở khi mở),
  `Updater`: kênh `updateChannel` (beta đọc thêm `ota/update-beta.json`), giữ APK cũ `xluc-prev.apk` trước khi cài, theo dõi 30 phút
  sau cập nhật (`startupCheck`: ≥4 lần khởi động → `rollback` = `pm install -r -d`, đặt `skipCode` để không tự cập nhật lại bản lỗi).
- 2.5: `KeyService` (trợ năng lọc phím 275, `res/xml/xluc_keys.xml`; build có `-S res`; bật bằng `settings put secure` qua `Root.run`,
  AppIT tắt bằng `-Dr1.keysvc=off`); `Root` (ADB nội bộ / su) + `BtHelper` (chạy bằng `app_process` quyền root: cho tìm thấy, đồng ý ghép đôi);
  `hardwareButton` chờ 0,65 s để đếm số lần bấm (3 lần = Bluetooth; đang trò chuyện thì bấm = tạm dừng; đổi ở 2.11); `Agc` khuếch đại mic trước Vosk (`wakeGain`); hình nền `/api/bgupload` + `/bg` (`background.img`).
- 2.6: `Wifi` (quét / kết nối / quên, 40 giây không vào được thì quay lại mạng cũ; `/api/wifi`).
- 2.7–2.8: màu chủ đạo `uiAccent`, đèn LED làm lại hoàn toàn ở 2.17;
  âm báo thức `alarmSound` (chime|bell|digital|soft|custom; `Speaker.alarmSound`, file `alarm-custom` qua `/api/alarmupload`, `/api/alarmtest`).
- 2.9: kính mờ `uiGlass` (off|medium|strong → `html[data-glass]`, khối CSS cuối `<style>` trong `@supports`, nền màu `#orbs`); ô con trong thẻ chỉ tô `--in`, đừng thêm `backdrop-filter` lồng nhau.
  `Claude`: phần đầu (`buildHead`: system, tools, model) đóng băng tới khi đổi cài đặt / cuộc mới, chỉ NỐI THÊM `history` (khối thinking bị ràng buộc với phần đứng trước);
  giờ nằm trong câu hỏi, không cho vào system. `claudeSearch` free = công cụ `web_search` tự chạy bằng `WebSearch` | anthropic. `ClaudeUsage` (`claude-usage.json`, bảng giá `MODELS`
  — sửa giá thì sửa cả `CLM` trong index.html), giới hạn `claudeLimitDay/Month`, `/api/claudeusage`.
- 2.10: `uiGlass=liquid` (mặc định): `lensFit()` vẽ bản đồ dịch chuyển cho bộ lọc SVG `#lens-tabs`/`#lens-np` dùng trong `backdrop-filter` (chỉ Chromium, qua `--lens`), giọt `.drop`.
- 2.11: `ButtonReader` (cách đọc đổi ở 2.13; mã quét từ *.kl hoặc `btnScan`, `/api/btnlearn`); mọi đường nút gọi `buttonDown(nguồn)` — đếm riêng từng nguồn, nhấn 1 làm ngay, nhấn 2 chờ 0,6 s, nhấn 3 = Bluetooth.
  `Commands.volume` (số bằng chữ `digits`, thang 10); `WakeVosk.feedLive` (kết quả tạm) để gọi "loa ơi" ngắt lời lúc Xiaozhi đang nói; `Xiaozhi.finish` = lệnh kết thúc phiên, rớt kết nối thì nối lại ≤ 2 lần.
  Giao diện 2 cột dùng `.cols/.col` (flex); KHÔNG dùng CSS `columns` với thẻ kính (cắt mảnh → trình duyệt vẽ nhòe thẻ đầu cột sau).
- 2.12 → 2.14: `OtherApps` (pm hide/unhide app cài thêm khi người dùng bấm, `/api/otherapps`). Tự tắt trợ lý gốc (`stockLoop`) đã BỎ ở 2.14 theo yêu cầu người dùng; làm bằng `tools/windows/tat-tro-ly-goc.bat`.
- 2.13: `ButtonReader` + `KeyHelper` (app_process quyền shell, chạy tách, đọc /dev/input, báo về cổng nội bộ kèm token) thay cho `AdbLocal.stream`; `AdbLocal.connect` có khóa một-người-dùng + thử lại; `Root.shell` (không cần root) cho pm/settings.
- 2.15 (tốc độ): `Vad` (ngưỡng thích nghi, `speed` ultra|balanced|careful); `Xiaozhi.preconnect/connectAsync` (mọi lần nối qua luồng `conn`), `drain()` phát nốt bộ đệm, `bufMs` tự dài khi đứt tiếng;
  `WakeVosk.LIKE` + `effective()` (bộ từ nhạy), `wakeLive` (bộ từ chặt) lúc loa đang nói; `ClaudeStream` (SSE) + `Speaker.Talk` đọc theo câu; kho giọng đọc `files/tts`; `svc.latency`. AI kiểu OpenAI chưa đọc theo dòng chảy.
  Đo từ đánh thức: `pip install vosk` + `vosk-model-small-vn-0.4` + Google TTS đổi cao độ bằng ffmpeg.
- 2.16: `OtherApps.lockStock/stock` (nút khóa trợ lý gốc, `/api/otherapps` action=stock), `stockLock`/`stockReleased` + `stockSafetyLoop` (chỉ khi người dùng đã khóa: mất mạng >10 phút tạm mở, có mạng khóa lại). Không tự khóa nếu người dùng chưa bấm.
  `buttonDown`: 2 lần = `toggleWake` (cách xử lý đổi ở 2.17). `Device` (`/api/device`, action=reboot = `reboot` quyền shell).
  Chat: `newQuestion` tăng `turn`; chữ trả lời hiện theo tiếng: `Speaker.caption` (từng đoạn đọc), Xiaozhi giữ chữ trong `caps` tới khi loa phát tới vị trí đó (`reveal`); trang hỏi `/api/chat` mỗi 350 ms lúc bận. Đừng gán thẳng `lastA`, dùng `sayAnswer`/`showAnswer`.
  `Dlna.ssdpRound`: vào nhóm multicast trên `Net.iface()`, mở lại mỗi 2 phút; `Item.cast` = hết bài thì dừng (điện thoại tự gửi bài kế). Thử bằng `async_upnp_client` (PyPI) qua `adb forward`.
  Hình nền: `THM` (mẫu), `ACT`/`DEF` (hình → 'cử động|tiếng|mảnh|câu nói'), `SFX`, `TAP` (chạm chỗ trống), `ROT` (thứ tự tự đổi, `bgTheme=rotate` + `bgEvery` phút). Thêm mẫu: THM + ROT + option + DEF cho hình mới.
  Nhạc nền: làm lại ở 2.20. Chỉ dùng giai điệu hết bản quyền hoặc tự soạn.
  Bẫy: đừng gán `CFG.x` trong `onchange` của ô cài đặt, `autosave` so với CFG nên sẽ không lưu (bgTheme từng lỗi vậy).
- 2.17 (đèn): `/sys/class/leds/multi_leds0/led_color` nhận `<mặt nạ hex> <rrggbb>`: bit 0–14 = 15 bóng RGB ở đế, bit 15–38 = 24 bóng vành (chỉ trắng). Shell ghi được, app bị SELinux chặn (theo TriTue2011/assist-phicom-R1, đo trên loa thật).
  `Lights` (chọn cảnh, vòng vẽ, chuyển mờ) → `LedArt` (toán hiệu ứng, bảng `EFFECTS`/`PALETTES`/`RIMS`) → `LedPort` (ghi phần đổi) chạy ngay trong app nếu ghi được, không thì trong `KeyHelper` (cùng tiến trình đọc nút, lệnh 1/2/3) → lùi về `LedFx.nearest` + msgcenter 7 màu.
  `LedArt` có bản JS giữa `/*LED-ART-BEGIN*/…END` trong index.html để xem trước: sửa cả hai rồi chạy `node tools/led_golden.js`, Tests so khớp. `LedEar` = Visualizer phiên 0. Chốt an toàn: loa khởi động lại trong 2 phút sau lần mở đầu tiên → `ledPix=off`.
  Cài đặt cũ `rgbMode` chuyển sang `ledFx` trong `Cfg.migrate`. Nút: chờ hết nhịp 0,45 s rồi làm đúng một việc. Trạng thái gửi cho trang phải qua `stateNow()`.
  Thử trên máy ảo: `mount -t tmpfs tmpfs /sys/class/leds`, tạo file `multi_leds0/led_color` chủ `shell` quyền 660.
- 2.18: `Ambient` (24 tiếng tổng hợp, `SOUNDS`/`PRESETS`, `Mix`) + `SleepMode` (chế độ ngủ: phát, nhường trợ lý qua `Env.busy`, `parse` câu nói; `hush` = im tiếng nhưng còn trong giờ ngủ, `stop` = thoát và trả âm lượng; `Commands.ambientOn` cho nói tắt "tắt mưa").
  `Days` (ngày / thứ trong câu nói, `mask` MON=1…SUN=64), `Notes` (`notes.json`, lặp cả âm lịch, `due`), `Timers.Entry.days/on/opt` + `saveAlarm/toggle/skip/snooze/alarmsOn`. "tắt báo thức" = tắt tạm (Spec.label "off"), "hủy" = xóa, đang kêu thì chỉ tắt lần đó.
  `TroLyService.ringAlarm` chạy ở luồng riêng, KHÔNG dùng `brain` (chiếm `brain` là gọi "loa ơi" lúc đang kêu không ai trả lời); việc khác tới giờ lúc đang kêu xếp vào `afterRing`. OTA đợi khi đang ngủ hoặc sắp báo thức 20 phút.
  `Tones` (âm báo tự tổng hợp) + `Sounds` (kho người dùng `files/sounds`, vai trò wake/bye, `wakeSound`/`endSound` = `lib` hoặc `random` (bỏ chọn ở `wakeSkip`/`endSkip`); 2.18.1: `Sounds.role` gán vai trò theo thư mục trong zip, trùng tên thì thay; báo thức `lib:<mã>`). Các tiếng anime người dùng đưa KHÔNG được cho vào kho mã hay APK.
  Giao diện: 5 thẻ (home, music, sleep, cal, set); cài đặt = `SETP` (danh sách) + `.pg` (`p-…`), mở bằng `go('set','grp-…')`/`setOpen`, `pageOn(id)` để biết trang đang mở; bảng nhập nổi `shOpen/shClose`; nút quay lại của điện thoại qua `navOpen/navDone`. Thêm cài đặt mới: ô trong `.pg` + `F` (+ `BOOL`) + `Cfg`.
  Kho âm thanh (`Sounds`, tiếng gọi / tạm biệt) là tính năng ẩn theo yêu cầu người dùng: đừng nhắc trong README hay ghi chú phát hành; trên trang chỉ hiện khi `uiLab=true` (chạm 5 lần vào số phiên bản, phần tử `.labo`).
- 2.18.2: `AdbLocal.Refused` = adbd nhận kết nối nhưng trả CLSE ngay (kẹt), trước đây tưởng là lệnh không in gì. `ButtonReader.exec` chạy lệnh quyền shell qua `KeyHelper` (lệnh 6), `svc.shell` ưu tiên đường này rồi mới tới ADB; `Updater.helper` dùng khi ADB hỏng.
  `OtherApps.Lister` đọc trạng thái gói bằng PackageManager. `btnGrab`: `KeyHelper` lệnh 4/5 = EVIOCGRAB / nhả (nhả = đóng rồi mở lại file, vì vậy đọc bằng poll). Chưa thử trên loa thật.
  `WakeVosk`: bộ từ nhiễu gọn hơn (`LIKE`), cụm gọi phải ở đầu câu trừ khi conf ≥ 0,95; `VoicePrint` (MFCC + DTW, `voice.json`, `/api/wakelearn`) so câu ngắn không khớp chữ với mẫu đã dạy.
  `Denoise` (trừ phổ) chỉ dùng cho vòng chờ từ đánh thức khi `sleep.on()`: lúc yên tĩnh nó làm nhận kém đi. Khử vọng bằng tín hiệu tham chiếu (AEC) chưa làm.
  Đo lại: giọng piper VIVOS (sherpa-onnx 1.10.46, tts-models trên GitHub) + điều kiện gần / vang / ồn, chạy mã Java thật với `com.alphacephei:vosk:0.3.45` + JNA (`-Djna.encoding=UTF-8`).
  `Timers.saveAlarm` nhận `kind: remind`; `remindSound`/`remindVol` cho nhắc việc và nhắc lịch (hết giờ đếm ngược vẫn dùng `alarm*`).
- 2.19 (AirPlay đời 1): `Raop` (RTSP cổng 5000+, UDP tiếng / điều khiển / giờ, xin lại gói, canh giờ phát, chỉnh lệch đồng hồ từng mẫu; không đụng Android nên thử được trên JVM), `Alac` (giải mã ALAC), `AirPlay` (AudioTrack, âm lượng, nối với app).
  `Player.Cast`: khi điện thoại đang phát thì `isPlaying/title/next/togglePause…` của `Player` chuyển sang nó, loa tự mở nhạc thì `dropCast`. Bên trong `Player` gọi `advance/halt`, đừng gọi `next/stop`. Điều khiển ngược về điện thoại qua DACP (`Mdns.dacpPort`).
  `Mdns.publish(loại, Service)` thêm dịch vụ. Khóa RSA trong `Raop` là khóa AirPort Express mà mọi máy nhận mã nguồn mở dùng chung, không phải bí mật của app.
  Thử: `AirTests` (máy phát giả); `pyatv` và PulseAudio `module-raop-sink` làm máy phát thật, `iptables -m statistic` để làm mất gói. Âm lượng gọi `rawVolume` khi lệnh tới từ điện thoại, `setVolume` khi từ loa.
- 2.20 (nhạc nền): bỏ `MP`/`mseg`/`musWav`/`/api/bgmupload` và `Bgm` cũ. 24 bản MP3 nằm trên nhánh **`nhac`** (`v1/<chủ đề>.mp3`), `Bgm.SONGS` giữ số khung + SHA-256, loa tải khi cần vào `files/bgm`; soạn và xuất ở `tools/nhac` (README ở đó).
  `Bgm.Loop` giải mã bằng MediaCodec và nối đúng mẫu nhờ lề PRE; điện thoại dùng `loopStart/loopEnd` của WebAudio với file lấy từ `/api/bgmfile`. Thêm hình nền mới thì phải thêm bản nhạc (Tests kiểm tra). Thử: `-Dr1.nhac=<địa chỉ>`, `-Dr1.bgm=mp`.
- 2.21: `/api/apkupload` → `Updater.receive` (nhận file, `genuine` kiểm tra gói / khóa / phiên bản, `apply` cài ở luồng riêng). Trang: `OTF`/`offGet` (điện thoại tự đọc `urls` từ GitHub, giữ blob, chờ có lại WiFi loa thì gửi). Thử máy ảo: bật adbd2, gửi bằng `curl --data-binary`.
  `Hotspot` (phát WiFi khi mất mạng, mạng mở không mật khẩu theo ý người dùng; `Plan` = lịch phát / nghỉ, thử được; `setWifiApEnabled` gọi qua phản chiếu, cần CHANGE_NETWORK_STATE; `join` = tắt phát → vào WiFi nhà → hỏng thì phát lại). Nút 4 lần = `hotspot.toggle`, 3 lần giờ cũng chờ hết nhịp nhấn. `Net.hotspot` làm `Net.online()` = false.
  Câu đọc khi mất mạng: `Speaker.prepare` (giọng Google tải sẵn, `files/giong`) → `Speaker.clip` (dự phòng `res-java/…/giong`, piper vais1000, CC BY 4.0). Máy ảo không có chip WiFi: chỉ thử được tới bước gọi hàm; AppIT dùng `Hotspot.radio` giả. **Chưa thử trên loa thật.**
- 2.22: `Devices` (dò thiết bị trong WiFi, chỉ hỏi chứ không điều khiển; `Round.packet/tuya/upnp/service` đọc gói thuần, thử được; `Dev.set(khóa, giá trị, hạng)` nguồn hạng cao thắng; `/api/devices` action scan|rename|forget; `devices.json`; bảng `hang.txt`, `broadlink.txt` tạo bằng `tools/hang.py`). Trang `p-nha`, hàm JS `dv*`, lớp CSS `nhv*` (`.dv` đã dùng cho Tình trạng loa).
  Gói mẫu `test/thiet-bi.json`; `-Dr1.devself=on` để nhận cả trả lời từ chính máy khi thử với thiết bị giả. Chưa thử với thiết bị thật.
- 2.23 (điều khiển): `Control` (mỗi hãng một cặp get/set, `St` trạng thái chung, `Cmd` lệnh, `fit` kiểm tra khả năng, `parse` câu nói → thiết bị, còn chữ chưa hiểu thì trả null), `Tuya` (cổng 6668, đời 3.1–3.5, `state`/`dpsFor` đổi dps, `fetch` lấy khóa từ đám mây, đổi địa chỉ thử bằng `-Dr1.tuya`), `Devices.can/control/voice/refresh/setKey/cloud`.
  Khóa ở `tuya-keys.json`, không bao giờ gửi ra trang. `Tuya.risky` = khóa cửa, cửa cuốn: không điều khiển. `tryHome` thử thiết bị của loa trước rồi mới tới Home Assistant. Thử: thiết bị giả nghe ở 127.0.0.x (AppIT `controlHomeLight`). Chưa thử với thiết bị thật.
- 2.24 (YouTube): `YtCast` = DIAL (`/dial/*` trên cổng web, tìm qua SSDP của `Dlna`: `Dlna.yt`, `renderer=false` khi tắt DLNA) + phiên “lounge” của YouTube (`begin` xin mã màn hình, `loop` nghe lệnh, `sender` báo trạng thái, `watch` so mỗi nửa giây). Theo yt-cast-receiver (MIT).
  Từ giữa 12/2026 YouTube đòi `screenIdSecret` (xin mã kèm `enable_screen_id_secret_generation=true`, gửi ở mọi bind / register / get_pairing_code); báo 403 thì xem máy chủ trả lời gì trước. Chỉ nối khi có điện thoại dùng (nối bằng mã TV thì giữ luôn, `linked` trong `ytcast.json`). `Item.phone` = danh sách do YouTube gửi: không theo ngẫu nhiên / lặp của loa. `ytTarget` nối với `Player`.
  Thử: `pyytlounge` (PyPI) làm điện thoại, nối máy chủ thật; đổi địa chỉ bằng `-Dr1.lounge`. Tự phát bài gợi ý khi hết danh sách chưa làm.
- 2.25 (key): `Activation`, `PUB` = khóa công khai của người phát hành (đổi là mọi key đã phát mất hiệu lực; trống = không khóa gì). Người dùng giữ khóa bí mật, tạo key bằng `tools/tao-key.html`, KHÔNG xin file khóa bí mật. Mã máy = băm MAC WiFi. Mọi loa: 7 ngày đủ tính năng (cách tính đổi ở 2.27), sau đó phần cơ bản: Xiaozhi, 5 bài / ngày từng bài một, VOV, 1 báo thức, Bluetooth, đèn một màu.
  Người dùng yêu cầu khóa cả loa cũ (2.25.1; bản 2.25 từng miễn). Dấu nhớ sau khi gỡ app: `Settings.System` `xluc_r1`. Chỗ chặn: `Cfg.s` qua `gate` (giá trị đã lưu giữ nguyên, `raw` để đọc), `Cfg.set`, `needs` (API), `needsKey` (giọng nói), `Player.allow` (nhạc), `allowAlarm`. `NeedKey` → `need:true` → trang mở `keySheet`. Thêm tính năng mới thì quyết định có cần key không. Thử: `-Dr1.keypub=<hex>`; cập nhật, WiFi, báo thức đã đặt không bao giờ khóa.
- 2.26: `Activation.OWNER` = mã máy loa chủ app: không cần key, có `/chu` (`Ui.KEYTOOL` sinh từ `tools/tao-key.html`, `window.XLUC` = chế độ bảng chủ), thấy phần tử `.chu` (đường dẫn GitHub). Khóa bí mật chỉ nằm trong trình duyệt của chủ (localStorage nếu bấm Nhớ), không bao giờ gửi sang loa.
  `Report` báo mỗi ngày {mã máy, phiên bản, trạng thái key} vào Google Sheet của chủ (`tools/thong-ke.gs`), công tắc `keyReport`; `Report.URL` trống = tắt hẳn; bật từ 2.26.2 (AppIT đặt `r1.report` rỗng để không gửi mã giả lên bảng thật). Phải giữ dòng thông báo + công tắc trên trang Key và ghi rõ trong README. Mật khẩu xem nằm trong Apps Script, không đưa vào kho.
  YouTube 403 sau ~1 MB đầu (từ khoảng 11/2026, nhiều app dùng client VISIONOS cùng bị, chặn theo từng đường dẫn): `Relay.fetch` xin lại qua `Renew` (chỉ nối nếu tổng dung lượng trùng, tối đa `ROUND`/`MAX` lần), hỏng thì `Player.swap` → `Music.instead` (NhacCuaTui, `sameSong` khớp cả tên lẫn ca sĩ). Nhật ký ghi `[c= itag= siu=]` để dò lỗi. googlevideo bị chặn ở môi trường Claude: phải xem nhật ký loa thật.
- 2.26.1: `Streak` đếm ngày dùng liên tục, đủ 15 ngày thì tự bật `uiLab` + thẻ `labBar` trên trang (`labNew`, `/api/labseen`), chỉ một lần. Vẫn là tính năng ẩn: không nhắc trong README / ghi chú phát hành.
- 2.27: đuôi tên “Premium” / “Free” trên trang (`tierDraw`; Free = `key==='off'`), gọi phần cơ bản là “bản Free”. 7 ngày tính theo lịch: `Activation.start` + `ran(ms, now, online)` (chỉ tin đồng hồ khi có mạng, qua `REAL`, chạy đều), `run` = đã qua bao lâu. `end()`, `note()` = mục “Hết bản Premium” trong lịch, đưa vào qua `Notes.auto` / `view()` (`sys`, id −1, không lưu); nhắc bằng giọng nói do `remind()` lo, không qua `Notes.due`.
- 2.28 (kiểu giao diện): `uiStyle` ("" Kính lỏng | loa | to | dai | lich | phong | pixel | truyen). JS: `STYS`, `FACE[k]` (`html()` dựng mặt màn hình chính trong `#face`, `draw(e,V)`; chữ qua `data-f` + `swapT`), `styApply` (máy này có kiểu riêng thì theo localStorage `styleMine`), `STPV` = ô xem trước. CSS: khối `html[data-style=k][data-style]{--page…}` đổi màu mọi mục; có kiểu thì bỏ data-glass / data-accent, tắt hình nền.
  Phông ở `res-java/…/f/<tên>-la|vi.woff2`, phục vụ ở `/f/`. Free: loa, to (`Activation.gate` + cột 3 của `STYS`). Thêm kiểu: STYS + FACE + STPV + STCOL + CSS (+ `STDK` và chỗ đặt sớm ở đầu trang nếu nền tối); `ui_check` tự thử mọi kiểu.
- 2.29 (quản lý loa): bảng `/chu` có đặt tên / khóa / xóa (`lam()` gửi `{w, name|lock|del|add}`), cần `thong-ke.gs` có `BAN` ≥ 2; bảng tự nhắc chủ app dán lại mã (`gsBox`, mã nằm trong `Ui.GS`). Đổi `thong-ke.gs` thì tăng `BAN` và `j2()`, giữ được bảng cũ ít cột hơn.
  Khóa: `doGet` trả danh sách `Activation.tag(mã)` (băm "khoa|"+mã), loa tải về tự so (`Report.locks`, 3 giờ / lần, mở trang Key thì xem ngay), KHÔNG gửi mã đi; `Activation.lock/locked`. Trả lời lạ (null) thì giữ nguyên trạng thái. Từ 2.32 loa chủ app cũng khóa được (xem 2.32).
  `FreeTest` (`/api/freetest`, trang `p-free`, chỉ loa chủ): luồng kiểm tra đặt `Activation.AS_FREE` nên riêng nó thấy bản Free; `Activation.sim` = cả loa chạy thử bản Free 30 phút. Mọi chỗ Premium bật / tắt đi qua `svc.keyChanged()`. Thêm tính năng cần key thì thêm một dòng trong `FreeTest` và `FTC`.
- 2.30: `Done` = câu báo khi xong việc (`voiceDone`); nhạc mở bằng lời nói đi qua `playAsync(input, how, asked)`, `opening` để khỏi nói hai lần. `Commands` có LYRIC (`Music.byLyrics`) và MAIL.
  `Control.parse` = `parseStrict` (đúng tên) rồi `loose` (nói thoáng: `match` khớp mọi chữ có nghĩa với tên; nhiều cái khớp thì `ask`, `Devices.waiting` + `choose` đợi trả lời 45 giây); `Control.query/tell` = hỏi trạng thái. Lỡ tay nới `loose` thì chạy lại các câu “không phải thiết bị” trong `NewTests`.
  `Tools` = công cụ MCP cho Xiaozhi (loa là phía cung cấp, `features.mcp` trong hello, công tắc `xzTools`; danh sách phải < 8000 byte), việc thật ở `TroLyService.tool`; mở nhạc xong đặt `xiaozhi.endAfter`. **Chưa thử với xiaozhi.me thật.**
  `WebSearch`: DuckDuckGo hay đòi xác minh (mã 202) → Bing (đừng thêm `cc=vn`, sẽ rỗng) → Wikipedia; luôn qua `relevant`; `deep` mở trang lấy đoạn liên quan; `searchAny` chỉ dùng khi có AI đọc kết quả.
  `Weather.PLACES` (63 tỉnh cũ + nơi thuộc về sau 7/2025), `weatherGeo` = "tên|vĩ độ|kinh độ".
  `Tapes` + `tools/nhac/thu.py`, `nguon.py`: bản thu thật ở nhánh `nhac`, thư mục `tn1/` (đổi file thì dùng thư mục mới, loa bản cũ còn cần file cũ). Nguồn chỉ lấy hết bản quyền / CC0 / CC BY, ghi tác giả ở `tn1/README.md`.
  `Inbox` + `thong-ke.gs` `BAN` ≥ 3: tin nhắn người dùng ↔ chủ app. Mã hộp thư (`token`) do loa tự tạo, nơi nhận ghi băm ở lần đầu; loa chủ app phải được `/chu` đăng ký (`hop`, có mật khẩu). `Report.ban` < 3 thì không gửi gì (bản cũ sẽ ghi đè dòng của loa). `Updater.newer/news` = thẻ báo bản mới / vừa lên bản mới.
- 2.31 (web quản lý): `tools/quan-ly.html` nằm trong `thong-ke.gs` (`TRANG`, `gen_ui.py` ghép; `python3 tools/gen_ui.py <file>` xuất bản đủ để dán), mở bằng `Report.URL?web=1`, gọi `goi()` qua `google.script.run`. **Mọi hàm khác trong `.gs` phải có `_` ở cuối tên**, không thì ai mở trang cũng gọi được không cần mật khẩu.
  `BAN` = 4. Tin “KEY: …” từ chủ app → `Activation.gift` tự nhận key (vẫn kiểm tra chữ ký). Không làm lệnh điều khiển từ xa loa của người khác.
- 2.32: loa chủ app do **bạn của người dùng giữ**, người dùng quản lý từ web. `Activation.owner()` = đúng mã `OWNER` và không bị khóa: khóa là mất luôn quyền chủ. `Inbox.boss` = đã đăng ký nhận thư của mọi loa (nơi nhận trả về `ten`); chưa đăng ký thì loa chủ nhắn như loa thường. Web có nút bỏ đăng ký (`thoi`). `BAN` = 5.
- 2.33: `Report.URL` là bảng tính mới của người dùng (29/12/2026, `BAN` 5). Loa từ 2.32 trở xuống vẫn báo về bảng cũ (`BAN` 2, người dùng không vào được). Web quản lý chỉ người dùng biết: không thêm đường dẫn mới trong app, không nhắc trong ghi chú phát hành; nút cũ ở trang Key của loa chủ app giữ nguyên.
  `SleepMode.second` (mỗi giây): nhạc mở trong giờ ngủ cũng tắt theo giờ (`Env.ended`), 2 phút cuối `Player.fade`; `night()` = còn giờ ngủ (≤ 5 tiếng hoặc còn hẹn giờ); `Say.op = music` + `also` = “bật chế độ ngủ và mở …”. `greet` = nói khi mở nhạc trên trang, chỉ lúc loa đang im. `Updater.peek` (tắt bằng `-Dr1.peek=off`), `newsUntold`.
- 2.34: `WakeVosk.feedLive` (canh “loa ơi” lúc loa đang nói / đang nghĩ): bộ từ nhạy, chốt kết quả lấy độ chắc chắn rồi đòi tiếng gọi nổi hơn 0,4 giây trước và sau 1,6 lần (`ALONE`). Đừng quay lại kiểu chỉ xem kết quả tạm (nhầm ~2 lần / phút).
  Xiaozhi nghe kiểu `manual` (loa tự báo nói xong, `Vad.endSilence`), hai lần không ra chữ thì về `auto` (`serverEnds`); có `stt` là thôi gửi mic, `taken` = bỏ câu tới muộn; `xzFollow` = nghe tiếp sau khi trả lời. **Chưa thử với xiaozhi.me thật.**
- 2.35: `micHeld()` = loa còn phải nói (`pendingSay` > 0) thì `micLoop` / `waitWakeVosk` đóng hẳn mic (tối đa `HOLD_MAX`), `stateNow()` hiện `prep` (“đang tìm bài”) thay cho “sẵn sàng”; việc nào sẽ nói sau phải đi qua `tracked` / `sayAsync` / `sayAnswer`. `playSeq/playHush/playCut` = bấm nút lúc đang tìm bài.
  `Xiaozhi.working` = đang chạy công cụ hoặc chờ trợ lý nói sau đó: không gửi mic, không `startListening`.
- 2.36: `Xiaozhi.heard` chạy ở luồng WebSocket, vòng nghe ở luồng khác: phải ghi `finish` / `localReplied` TRƯỚC khi đặt `closed`, không thì loa (chậm) tưởng rớt mạng và nối lại nghe tiếp (lỗi thật trên loa người dùng, 30/12/2026). `settle()` = đợi xét xong câu vừa nghe. Loa chậm hơn máy này nhiều: nghi lỗi do thứ tự thì thử với `TroLyService.lag`.
- 2.37: hai giọng không chồng nhau: `sayNow` gọi `waitTurn` (đợi phiên Xiaozhi đóng / trợ lý nói xong), `streamMic` ngừng gửi mic khi `sayingNow()`; công cụ `self.speaker.command` đặt `hushed` để loa không đọc thêm. Muốn loa nói thì luôn qua `sayAsync` / `sayAnswer`, đừng gọi thẳng `speaker.say`.
  `oneVoice` (hạn chế giọng Google, theo yêu cầu người dùng): lệnh mở nhạc / thiết bị thì loa làm ngay (`Xiaozhi.begin` → `TroLyService.quietly`), không abort máy chủ, để trợ lý báo; công cụ trợ lý gọi cho cùng việc nhận kết quả `Act` có sẵn, không làm lần hai. Chỉ khi máy chủ đã hỏi `tools/list`; trợ lý nói “không thể…” thì `refused` = về giọng Google. **Chưa thử với xiaozhi.me thật.**
  Web quản lý: `MAT_KHAU_2` = người quản lý cùng (bạn của người dùng), đủ quyền trên loa người dùng nhưng không thấy loa có cột `Ẩn…` = x (loa chủ app mặc định ẩn); lọc ở `chuApp_`, thêm lệnh mới thì phải lọc `an` theo. `BAN` = 6.
- 2.38: `AsrTest` (`/api/asrtest`, thẻ `grp-asr` ở `p-dev`) = đo TinyASR trên loa thật, chưa gắn vào phần nghe. File ở nhánh **`asr`** (`v1/`), dựng bằng `tools/asr/build.sh` (ELF tĩnh, chạy tiến trình riêng). Trên máy này: gợi ý tên bài (`set_context`, cần beam 4) sửa được “lạc trâu” → “lạc trôi”; kiểu nghe liên tục (session) nặng gấp ~15 lần, coi như không dùng được. Chờ số đo từ loa người dùng rồi mới quyết định.
  Đo thật trên loa người dùng (31/12/2026): 6,5 giây / câu 2 giây (4 luồng), RAM loa chỉ 489 MB → quá chậm, giữ Groq. sherpa-onnx zipformer-vi-30M nhanh gấp ~3 trên máy này, chưa thử trên loa.
- 2.39 (chế độ AI / Claude): `OaStream` (SSE kiểu OpenAI, lọc thẻ think, ghép tool_calls, máy chủ trả một cục vẫn đọc) → `Speaker.Talk`; `Net.warm` nối sẵn; `Mic.recordUtterance` dùng `Vad` (khung 60 ms); `followUp()` / `aiTold` = nghe tiếp (dùng chung `xzFollow`), `Stt.madeUp` bỏ câu Whisper bịa từ tiếng ồn; `slow()` = chậm ở khâu nào (`latency`).
  AppIT: máy phát giả chỉ chạy hết file khi đồng hồ Android giả tiến (`tick()`); `/tts` luôn lỗi trừ khi `ttsWorks`.
- 2.40: `Azure` (giọng Hoài My / Nam Minh, `ttsMode=azure`, key người dùng `azKey`; lỗi thì nghỉ 1–30 phút rồi thử lại, `Speaker.fetch` lùi về Google; đổi địa chỉ thử bằng `-Dr1.azure`). Người dùng muốn giọng nữ miền Nam, ngọt ngào. **Chưa thử với Azure thật.**
- 2.41: `PcVoice` (`ttsMode=pc`) + `res-java/…/pc/giong.bat|giong.py` (loa ghép thành `/XLUC-Giong.bat`, ghi sẵn địa chỉ loa) = giọng VieNeu-TTS chạy trên laptop người dùng. Máy tính gọi sang loa: `/api/giong` action cho (hỏi việc, giữ 5 giây) | loi | test, gửi tiếng về `/api/giongup?id=`. `Speaker.Source` = nguồn giọng ngoài Google (Azure, PcVoice).
  int8 chỉ dùng khi CPU có AVX512VNNI (không có thì tiếng méo). Đổi gói Python thì tăng `$Ban` trong .bat. Thử thật: `R1_GIONG="cd <thư mục có giong.py, loa.txt> && exec python giong.py"` rồi chạy AppIT `pcVoiceAndFallback`; phần .bat thử bằng pwsh. **Chưa thử trên Windows thật.**
- 2.42: `OpenAiChat.chat` gửi `reasoning_effort: low` (`oaEffort`), model báo 400 thì hỏi lại và nhớ `noEffort`; `OaSpeed` (`/api/oaspeed` start | use) đo model nhanh, `oaAlt` = địa chỉ dịch vụ riêng khi chuyển sang Groq. Người dùng dùng key trung gian (NhubCode), than chậm: xem dòng “Phản hồi: bắt đầu đọc sau…” và “Đo tốc độ model:” trong nhật ký.
- 2.43: `Vivut` (`ttsMode=vivut`, `/api/vivut` start | nghe | delete) = giọng ViVút chạy ngay trên loa: chương trình `doc` (mã JS gốc trong QuickJS + nhân tính C/NEON `tools/vivut/nhan.h`), tiến trình riêng ~20 MB RAM, ở nhánh **`giong`** (`v1/doc`; đổi thì thư mục mới + sửa `BASE/SHA/SIZE`). Dựng `tools/vivut/build.sh`, thử `tools/vivut/thu.py doc-may` (biến `MAU` = wav gốc để so) hoặc `qemu-arm -cpu cortex-a7 doc`; thử cả app: `R1_VIVUT=<doc-may>` + AppIT `vivutVoiceOnSpeaker`.
  Chỉ dùng khi đo `rtf` ≤ 0,95. Đo ở qemu: 16 bit nhanh hơn 32 bit; TinyASR thật nhanh gấp đôi qemu → đoán rtf ~0,5 trên loa. **Chờ số đo từ loa người dùng**; kịp thì làm tiếp: phát dần từng mẩu, thay câu báo mất mạng.
  Ưu tiên giọng Xiaozhi: `Act.info` + `TroLyService.canInform` = câu hỏi loa vốn tự đọc thì lấy sẵn kết quả, để trợ lý nói (`self.info.get`); `agrees` so số trong câu của trợ lý với số liệu loa, sai / im thì `takeOver` = loa đọc; sai 2 lần liền (`strikes`) thì thôi nhường câu có số liệu. `LEAK` / `leak` = trợ lý đọc to tên công cụ: tắt tiếng câu đó, làm giúp nếu `Tools.missing` = null. **Chưa thử với xiaozhi.me thật.**
- 2.44: `Stt.Quota` (429: `retry` đọc thời gian đợi, `models` = turbo ↔ large-v3, chỉ với api.groq.com; thử bằng `-Dr1.groq`), `tired()` = hết lượt trong ngày → `useVosk()` thay cho canh từ đánh thức bằng Groq. Tài khoản Groq của người dùng: 100 lượt / ngày (`whisper-large-v3-turbo`), từng để `wakeEngine=groq` nên hết lượt rất nhanh.
  Đo nhận giọng 01/01/2027 (64 câu lệnh giọng ViVút, vang + quạt ồn 10 dB, mic nhỏ; câu đúng hoàn toàn): Whisper turbo 48 (thêm `prompt` tên ca sĩ 51), large-v3 24/32 (turbo cùng 32 câu đó: 25), Zipformer 30M 53 (thêm từ gợi ý 55), VietASR 68M (`zzasdf`, Apache 2.0) 44, VietNote 48, viet-asr 86M 34. Vosk small nhận câu tự do gần như hỏng hẳn: chỉ dùng cho từ đánh thức.
  Zipformer 30M (`hynt`) là CC BY-NC-ND, VietNote CC BY-NC-SA: không đóng gói vào app (app có bán key). `prompt` cho Whisper lợi ít và có lần chép lại gợi ý (“6 giờ rưỡi” → “6 giờ”): chưa đưa vào.
- 2.45: `Stt.routes()` = các nơi nghe đã có khóa (`sttUse` groq | cf | gem đứng đầu, còn lại dự phòng), `out` = hết lượt, `bad` = vừa lỗi. Cloudflare: `POST /accounts/<id>/ai/run/@cf/openai/whisper-large-v3-turbo`, JSON `audio` base64, chữ ở `result.text`, hết lượt 429 mã 3036 (thực tế hay 4006, có người bị kẹt cả sau 0h UTC). Gemini: `POST /v1beta/interactions` model `gemini-transcribe-1`, `custom_vocabulary` = `WORDS`, chữ ở `steps[].content[]`. Đổi địa chỉ khi thử: `-Dr1.cf`, `-Dr1.gem`. Tài liệu: developers.cloudflare.com, aistudio.google.com/docs/<trang>.md.txt.
  `/api/stt` = nói thử (`Stt.compare`). `xzHear`: `Xiaozhi.ear` giữ tiếng câu lệnh, `better` đợi ≤ 1,8 giây lấy chữ của loa thay chữ máy chủ (chỉ để loa nhận lệnh; máy chủ Xiaozhi không nhận câu hỏi dạng chữ). **Chưa thử với khóa thật.**
- `L`: nhật ký 500 dòng trong bộ nhớ + `L.e` ghi `errors.txt` (64 KB, có vị trí lỗi); `/api/errors`, `/api/report` (tải file).
- `Tls` (Conscrypt 2.5.2 = TLS 1.3; YouTube đòi xác minh robot nếu dùng TLS cũ của Android 5.1), `Crash`
  (lỗi luồng phụ không làm chết app; luồng chính thì tự mở lại), `Updater` + `AdbLocal`, `Mdns`, `WakeVosk`/`VoskModel`.
- Giao diện: `web/index.html` (một file, nền tối mặc định, cài đặt tự lưu chỉ gửi mục đổi); demo: `tools/gen_demo.py` + `web/demo-mock.js`.

## Bẫy đã gặp

- Mọi hàm Java/Android mới hơn API 22 làm app chết (NoSuchMethodError) — tin `apicheck`, đừng tắt nó.
  Bỏ qua có lý do: Media3, Guava, Conscrypt, phần desktop của Rhino/Kotlin/OkHttp (xem `ALLOW` trong apicheck.py).
- R1 không có pin đồng hồ: vừa bật là 20/01, có mạng thì nhảy tới ngày thật. Đo khoảng thời gian phải dùng `Net.up()`, không dùng `currentTimeMillis` (chốt tự phục hồi từng khởi động lại app oan, sửa ở 2.23.1). Thử trên máy ảo: `date` lùi rồi tiến.
- Media3 ≥ 1.9 đòi Android 6: giữ 1.8.x.
- `AudioTrack` MODE_STREAM chỉ ra tiếng khi bộ đệm ĐẦY: ghi thiếu vài trăm khung là câm mà không báo lỗi (`Bgm` 2.20). Thử tiếng trên máy ảo phải xem `getPlaybackHeadPosition` / `dumpsys media.audio_flinger` có tăng, đừng chỉ xem nhật ký.
- OTA qua `AdbLocal`: đóng kết nối ADB là adbd gửi HUP giết `pm`. Lệnh cài phải là `trap '' HUP; … pm install -r … > log &`
  (trap ở shell NGOÀI, trước `&`), rồi đọc log tới khi có `Success`/`Failure`. Không coi hết giờ/rỗng là thành công (lỗi ≤ 2.0).
- `am force-stop` làm app KHÔNG tự chạy lại, kể cả sau khi bật lại loa: tắt app từ ngoài thì phải `am start` lại trong mọi trường hợp (file .bat đầu tiên của 2.13 thiếu bước này).
  `tools/windows/cap-nhat-xluc.bat` tự nói giao thức ADB bằng PowerShell; thử trên Linux bằng `pwsh` với biến `XLUC_IP/WEB/ADBPORT/JSON`.
- **adbd của Android 5.1 chỉ nhận MỘT kết nối**: giữ ADB lâu là hỏng tự cập nhật, Root.run và adb từ máy tính (lỗi 2.11–2.12). Dùng xong đóng ngay. Mỗi kết nối bị từ chối còn làm adbd rò 1 fd vĩnh viễn: thử nối dồn dập vài trăm lần là ADB kẹt (nối được nhưng từ chối `shell:`), phải rút điện. Thử: chạy `adbd` lấy từ ramdisk ảnh
  `x86-22` (vá chuỗi `ro.kernel.qemu` để nó mở TCP 5555) ngay trong máy ảo; máy ảo đặt `dalvik.vm.dex2oat-filter=interpret-only` cho cài nhanh.
- `build.sh` thiếu `keystore.jks` thì TỰ TẠO khóa mới (sai khóa): build thử xong phải xóa, đừng phát hành bằng nó.
- Đổi cài đặt "nhanh" (led*, rgb*, rim*, play*, wakeSound, autoUpdate, weatherCity, timeZone, night*, dlna*, bt*, ha*, mqtt*, resumeOnBoot, newsRss, watchdog, eq*, endSound, updateChannel, alarmVol, bg*) không được nối lại Xiaozhi (`WebServer.quickOnly`).
- Trên loa người dùng còn app **AI BOX / R1BOX** (cổng 8081): tự phát lại nhạc cũ, tranh mic/đèn. Khuyên tắt bằng
  `adb shell pm disable-user --user 0 <gói>`.
- Không dùng máy chủ riêng / khóa bí mật của R1BOX hay DB-Robot; chỉ tham khảo cách làm. Kho công khai, giấy phép GPLv3
  (NewPipe); không đưa nội dung có bản quyền của người khác (clip meme, ảnh…) vào kho.
- Máy ảo (không có trong kho): emulator + image `android-22 default x86`, chạy với `ANDROID_I_WANT_MY_TCG=yes -accel off`;
  mạng qua `settings put global http_proxy 10.0.2.2:<cổng proxy>` (proxy chặn kết nối theo IP; xóa proxy khi thử file cục bộ
  qua `adb reverse`); `app_process` chạy `vn.r1.troly.SelfTest` để thử YouTube trên Android 5.1.
