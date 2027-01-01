# XLUC R1 — app trợ lý giọng nói tiếng Việt cho loa Phicomm R1

App Android (5.1, API 22) chạy nền trên loa, điều khiển qua trang web `http://<IP-loa>:8080`
(hoặc `http://xluc-r1.local:8080`) trên điện thoại. Phiên bản 2.45.

> Loa đang kẹt ở 2.11 / 2.12 (báo “ADB: null”): chạy `tools/windows/cap-nhat-xluc.bat` để lên 2.14, hoặc `tools/windows/ve-ban-2.10.bat` để về 2.10.

### Bản 2.45 — nghe bằng Cloudflare, Gemini

- Ngoài Groq, loa nghe được bằng **Cloudflare** (cùng model Whisper, miễn phí 10.000 đơn vị mỗi ngày, khoảng 3 tiếng rưỡi tiếng nói) và **Gemini Transcribe** (miễn phí 300 lượt mỗi ngày). Cài đặt → Mic & nút trên loa → Nghe giọng nói, có hướng dẫn lấy khóa.
- Có khóa của nhiều nơi thì nơi này hết lượt hoặc lỗi, loa tự chuyển sang nơi kia.
- **Nói thử một câu**: các nơi đã có khóa cùng nghe một câu của bạn để so chữ và thời gian.
- **Nghe lại lệnh ở chế độ Xiaozhi** (mặc định tắt): máy chủ Xiaozhi nghe sai tên bài, tên thiết bị thì loa làm theo chữ của dịch vụ bạn chọn.
- Câu nói được gửi tới dịch vụ đang dùng. Gói miễn phí của Gemini cho phép Google dùng tiếng nói để cải thiện sản phẩm.

### Bản 2.44 — Groq hết lượt thì loa vẫn dùng được

- Groq tính lượt nghe theo ngày, gói miễn phí có tài khoản chỉ được 100 lượt. Hết lượt của model này thì loa tự thử model kia; hết cả hai thì loa nói rõ còn bao lâu, không gọi dồn nữa.
- Cách nhận “loa ơi” kiểu “Gửi lên Groq” tốn một lượt cho mỗi tiếng động. Hết lượt trong ngày thì loa tự canh từ đánh thức ngay trên loa; tiếng kéo dài (tivi, người nói chuyện) không gửi đi nữa. Nên chọn “Ngay trên loa”.
- Sửa: lịch để trống ô ngày khi điện thoại và loa lệch nhau sang tháng khác.

### Bản 2.43 — ưu tiên giọng trợ lý, thử giọng đọc tạo ngay trên loa

- Cài đặt → Âm báo & giọng đọc có thêm giọng **“Ngay trên loa”**: Kim Thanh (nữ, Nam), Mai Anh (nữ, Bắc), Adam (nam, Nam), Đức Trí (nam, Bắc), dùng [ViVút](https://github.com/toantranct/vivut-tts) (Apache 2.0). Không cần mạng, key hay máy tính.
- Bấm **Đo thử** để tải (3 MB) và xem loa có làm kịp không; có nút nghe thử và chép kết quả. Loa làm kịp thì mới dùng giọng này; chưa đo, không kịp hay bị lỗi thì loa đọc bằng giọng Google.

- **Ưu tiên giọng trợ lý** (chế độ Xiaozhi, thay cho “Hạn chế giọng Google”): hỏi giờ, ngày, âm lịch, thời tiết, tin tức, báo thức đã đặt, thiết bị trong nhà… cũng để trợ lý nói, theo số liệu loa đưa. Trợ lý im hoặc nói sai số liệu thì loa tự đọc câu đúng. Báo thức, nhắc việc, tin nhắn và lúc mất mạng vẫn do loa đọc.
- Trợ lý lỡ đọc to tên công cụ (“self.music.play…”) thì loa tắt tiếng câu đó và làm giúp khi đủ thông tin.

### Bản 2.42 — chọn model AI trả lời nhanh

- Chế độ “AI miễn phí”: nút **Đo tốc độ** hỏi thử vài model của dịch vụ bạn dùng, xếp theo thời gian chờ và cho bấm **Dùng** ngay. Có khóa Groq thì so luôn với Groq miễn phí; đổi qua lại không phải nhập lại khóa.
- **Mức suy nghĩ**: mặc định dặn model bớt suy nghĩ để trả lời nhanh. Model không nhận thì loa tự hỏi như thường.

### Bản 2.41 — giọng đọc làm trên máy tính trong nhà

- Thêm giọng [VieNeu-TTS](https://github.com/pnnbao97/VieNeu-TTS) (Apache 2.0): 25 giọng Bắc, Trung, Nam ở bản chính, 11 giọng ở bản nhẹ. **Miễn phí, không cần key**, chữ không gửi ra Internet.
- Loa không đủ sức tự chạy nên cần một máy tính Windows bật cùng lúc: Cài đặt → Âm báo & giọng đọc → chọn “Máy tính trong nhà” → **Tải cho máy tính Windows**. Lần đầu tải khoảng 1 GB, lần sau bấm biểu tượng ngoài màn hình.
- Chương trình tự tìm loa, tự chọn bản chính hay bản nhẹ theo sức máy, không phải mở cổng tường lửa. Gỡ: xóa thư mục `%LOCALAPPDATA%\XLUC-Giong`.
- Tắt máy tính hay máy làm không kịp thì loa tự đọc bằng giọng Google.

### Bản 2.40 — giọng đọc Hoài My

- Thêm giọng của **Microsoft Azure**: Hoài My (nữ), Nam Minh (nam), chỉnh được nhanh chậm và cao thấp. Bật ở Cài đặt → Âm báo & giọng đọc.
- Cần key Azure của bạn (gói Free F0: 500.000 ký tự / tháng; có hướng dẫn lấy key ngay trong trang). Bấm **Nghe thử** để kiểm tra key; trang cho biết tháng này loa đã đọc khoảng bao nhiêu ký tự.
- Key sai, hết lượt hay Azure lỗi thì loa tự đọc bằng giọng Google. Khi bật giọng này, chữ loa đọc được gửi tới Microsoft; key chỉ gửi tới Microsoft, trang chỉ hiện dạng che.
- Giọng này dùng cho chế độ AI, Claude và các thông báo của loa. Chế độ Xiaozhi trò chuyện bằng giọng riêng của Xiaozhi.

### Bản 2.39 — chế độ AI trả lời nhanh hơn và trò chuyện liền mạch

Cho chế độ “AI miễn phí” (Groq, Gemini, dịch vụ kiểu OpenAI) và Claude:

- **AI viết tới đâu loa đọc tới đó**, không đợi viết xong cả câu trả lời (trước đây chỉ Claude có). Loa nối sẵn tới máy chủ ngay lúc bạn còn đang nói.
- **Trả lời xong thì nghe tiếp**: bíp một tiếng rồi chờ câu sau 6 giây, không cần gọi “loa ơi” lại. Tắt ở Cài đặt → Gọi loa.
- **Nói dài không bị cắt**: một câu được tới 30 giây (trước là 12). Phòng ồn loa vẫn biết lúc bạn nói xong, không ghi mãi tới hết giờ.
- **Loa không im giữa chừng** khi một đoạn giọng đọc tải lỗi: tải lại, không được thì đọc tiếp đoạn sau.
- Trang cài đặt ghi rõ lần trả lời gần nhất chậm ở khâu nào: chờ nói xong, nhận giọng nói, AI nghĩ hay tải giọng đọc.

### Bản 2.38 — đo thử nhận giọng nói ngay trên loa

- Cài đặt → Tình trạng loa có nút **“Đo thử”**: xem chip của loa có đủ nhanh để tự hiểu câu nói mà không cần mạng không. Dùng mô hình tiếng Việt của [TinyASR](https://github.com/dkaraush/tinyasr) (Apache 2.0).
- Chỉ tải (khoảng 39 MB) và chạy khi bạn bấm. Có nút nói thử, chép kết quả và xóa. Tiếng nói thử được xử lý ngay trên loa, không gửi đi đâu, xong là xóa.
- Chưa đổi gì cách loa đang nghe.

### Bản 2.37 — mỗi lúc chỉ một giọng nói

- Loa có hai giọng: giọng Google (loa tự đọc) và giọng của trợ lý Xiaozhi. Giờ hai giọng không chồng lên nhau: đang trò chuyện mà loa cần đọc thông báo thì đợi trò chuyện xong.
- Loa đang đọc bằng giọng Google thì không gửi tiếng mic đi, nên trợ lý không trả lời nhầm giọng của chính loa hay lời người nói lúc đó.
- **Hạn chế giọng Google** ở chế độ Xiaozhi: loa mở nhạc, đài, tiếng ngủ hay bật tắt thiết bị xong thì để trợ lý báo bằng giọng của nó. Âm lượng, chuyển bài, tắt nhạc, đèn thì loa làm luôn, không đọc.
  Giờ, thời tiết, tin tức, báo thức, nhắc việc, tin nhắn và thông báo vẫn do loa đọc cho chính xác. Tắt ở Cài đặt → Trợ lý AI. Trợ lý không biết loa đã làm (bảo “không mở được”) thì lần sau loa tự báo như cũ.

### Bản 2.36 — sửa tận gốc lỗi vẫn nghe sau khi nhận lệnh mở nhạc

- Ở chế độ Xiaozhi, nhận lệnh mở nhạc xong loa đáng lẽ đóng phiên trò chuyện, nhưng loa xử lý chậm nên có lúc tưởng là rớt mạng, tự nối lại và nghe tiếp. Lời nói sau đó thành câu hỏi mới, trợ lý trả lời chồng lên câu báo “đã mở bài…”. Giờ phiên đóng hẳn, không nối lại.
- Bật tắt thiết bị trong nhà, âm lượng, thời tiết… cũng mắc lỗi này, đã sửa cùng lúc.

### Bản 2.35 — tắt mic khi loa đang phản hồi

- **Nhận lệnh mở nhạc xong là loa tắt mic** cho tới khi nói xong câu báo “đã mở bài…”, nên lời nói trong lúc đó không thành lệnh mới. Các câu loa tự trả lời khác (thời tiết, tin tức, tìm trên mạng…) cũng vậy.
- Trang điều khiển và đèn hiện đúng “đang tìm bài” rồi “đang nói”, không hiện “sẵn sàng” khi chưa nói xong. Nhạc nhỏ lại cho tới khi loa nói xong.
- Đang tìm bài mà bấm nút trên loa thì loa thôi tìm, không phát nữa. Đang nói mà bấm nút thì loa ngừng nói và nghe câu mới.

### Bản 2.34 — không tự nhận lệnh khi đang trả lời, chờ nói hết câu

- **Loa đang trả lời thì không nhận nhầm lời người trong nhà** thành “loa ơi” hay thành lệnh mới. Muốn ngắt lời thì gọi “loa ơi”, ngừng một nhịp, nghe tiếng bíp rồi nói. Thử với 60 giọng nói mẫu: nhầm từ khoảng 2 lần mỗi phút còn 0–0,2 lần, gọi thật nhận được nhiều hơn trước.
- **Chờ bạn nói hết câu**: ngừng nghĩ khoảng 1 giây giữa câu không còn bị chốt lệnh. Mặc định là “Cân bằng”; chỉnh ở Cài đặt → Gọi loa → Tốc độ phản hồi.
- Thêm công tắc **“Trả lời xong thì nghe tiếp”** (chế độ Xiaozhi). Tắt đi thì mỗi câu phải gọi “loa ơi” lại.

### Bản 2.33 — chúc ngủ ngon, nhạc tự tắt, báo bản mới

- **Mở nhạc, đài hay chế độ ngủ thì loa nói một câu**, kể cả khi bấm trên trang (trước đây chỉ nói khi được nhờ bằng giọng nói). Đang nghe mà đổi bài thì loa không nói. Tắt ở Cài đặt → Trợ lý AI.
- **Vừa ngủ vừa nghe nhạc**: “bật chế độ ngủ 30 phút và mở nhạc nhẹ”, “mở bài lạc trôi rồi bật chế độ ngủ”. Loa báo đã mở bài gì, bao lâu nữa tự tắt rồi chúc ngủ ngon. Nhạc nhỏ dần trong 2 phút cuối rồi tắt.
- **Báo bản mới**: vừa lên bản mới thì loa nói một câu vào ban ngày lúc rảnh; mở trang là loa hỏi lại xem có bản mới không (30 phút một lần); mục Phiên bản có nhãn “Có bản mới”.

### Bản 2.32 — quản lý cả loa chủ app từ web

- Web quản lý khóa, mở, nhắn tin được cho cả loa chủ app, dùng khi loa đó không ở chỗ người phát hành. Bị khóa thì loa chủ app về bản Free và mất bảng tạo key cho tới khi mở lại.
- Tắt được việc loa chủ app đọc lên tin nhắn của mọi loa.

### Bản 2.31 — web quản lý loa

- **Trang web quản lý cho người phát hành**, chạy ngay trong Google Sheet của họ nên mở được ở mọi nơi, vào bằng mật khẩu: xem loa nào đang dùng, còn bao nhiêu ngày Premium, đặt tên, ghi chú, khóa hoặc mở nhiều loa một lúc, nhắn tin, cấp key, xem biểu đồ 30 ngày. Khóa bí mật để tạo key vẫn chỉ được đọc trong trình duyệt.
- **Nhận key từ xa**: người phát hành bấm “Gửi thẳng tới loa”, loa kiểm tra key rồi tự mở Premium, người dùng không phải nhập gì.
- Loa không gửi thêm thông tin nào so với bản 2.30.

### Bản 2.30 — loa biết báo khi làm xong, tiếng thiên nhiên thật, nhắn tin

- **Làm xong thì nói một câu**: “Mình đã mở bài Lạc trôi trên YouTube cho bạn rồi nhé. Chúc bạn nghe nhạc vui vẻ!”, tương tự với đài, chế độ ngủ, thiết bị trong nhà. Tắt ở Cài đặt → Trợ lý AI.
- **Tìm nhạc theo lời**: “tìm bài hát có câu em ơi lên phố”. Loa hỏi các trang lời nhạc, không ra thì tìm câu hát trên YouTube.
- **Thiết bị trong nhà nói thoáng hơn**: “bật cho tôi cái quạt đi”, “trời nóng quá mở quạt lên”. Có nhiều quạt thì loa hỏi lại muốn cái nào. **Hỏi trạng thái**: “quạt đang bật hay tắt”, “tắt hết đèn chưa”, “kiểm tra thiết bị trong nhà”.
- **Xiaozhi tự gọi việc trên loa** (mở nhạc, bật tắt thiết bị, tìm trên mạng, thời tiết…), nên câu nói không đúng mẫu vẫn làm được. Có công tắc ở Cài đặt → Trợ lý AI.
- **Tìm trên mạng** kỹ hơn: thêm nguồn Bing, bỏ kết quả lạc đề, đọc vào trong trang, tự sửa tên hãng hay viết sai.
- **Thời tiết**: chọn tỉnh thành (cả tên cũ lẫn tên sau sáp nhập), huyện, xã rồi lưu lại; trang chủ có thẻ thời tiết, bấm vào xem 24 giờ và 7 ngày. Nói “lưu thời tiết ở Đà Nẵng”, “thứ bảy trời thế nào”.
- **Tiếng thiên nhiên là bản thu thật** (danh sách, tác giả, giấy phép: nhánh `nhac`, `tn1/README.md`). Loa tải lần đầu khi bật tiếng đó, mỗi tiếng 1–2 MB; chưa có mạng thì dùng tiếng tự tạo như trước.
- **Báo bản mới ngay trên trang chủ**, kèm có gì mới; loa vừa lên bản mới cũng hiện những gì đã đổi.
- **Nhắn tin với người phát hành app**: Cài đặt → Tin nhắn, hoặc nói “nhắn cho người phát hành: …”. Có trả lời thì loa đọc lên.
  - Loa hỏi hộp thư 15 phút một lần (sau khi vừa nhắn thì 1 phút một lần), gửi kèm **mã máy và một mã hộp thư** ngẫu nhiên. Tin nhắn lưu trong Google Sheet của người phát hành.
  - Tắt “Nhận tin nhắn”, hoặc tắt “Báo cho người phát hành” ở mục Key, thì loa không hỏi hộp thư nữa.
- Mục Key ghi rõ lần báo gần nhất cho người phát hành, và có nút “Báo ngay”.

### Bản 2.29 — quản lý loa cho người phát hành

- Bảng của người phát hành (chỉ có trên loa của họ): xem từng loa còn bao nhiêu ngày Premium, đặt tên, lọc, tìm, tạo key, **khóa hoặc mở lại Premium của một loa**. Loa bị khóa vẫn dùng bản Free, dữ liệu không mất, và trang của loa ghi rõ là đã bị khóa.
- Loa tải danh sách khóa về rồi tự so mã của mình, khoảng 3 giờ một lần. Việc này **không gửi mã máy hay thông tin gì của loa đi**, nên vẫn chạy khi đã tắt “Báo cho người phát hành”.
- Lần báo mỗi ngày có thêm **ngày hết Premium**, ngoài mã máy, phiên bản và trạng thái key như trước.
- Loa của người phát hành có mục “Loa bản Free”: chạy thử như loa Free trong 30 phút và tự kiểm tra từng tính năng.

### Bản 2.28 — đổi kiểu giao diện

- **8 kiểu giao diện** ở Cài đặt → Giao diện: Kính lỏng (như trước), Mặt loa, Chữ to (cho người lớn tuổi), Đài bán dẫn, Lịch bloc, Căn phòng, Game pixel, Truyện tranh. Mỗi kiểu có màn hình chính riêng, các mục khác đổi màu và chữ theo.
- Kiểu được lưu trên loa nên mọi điện thoại thấy giống nhau. Bật **“Kiểu riêng cho máy này”** thì một điện thoại dùng kiểu khác, ví dụ máy của ông bà để Chữ to.
- Bản Free dùng được Kính lỏng, Mặt loa và Chữ to.
- Chuyển động mượt hơn khi bấm nút, đổi chữ, chuyển mục, theo [transitions.dev](https://github.com/Jakubantalik/transitions.dev) (Jakub Antalik, giấy phép MIT). Phông chữ kèm theo dùng giấy phép SIL OFL, ghi ở `res-java/vn/r1/troly/f/OFL.txt`.

### Bản 2.27 — Premium và Free

- **Tên bản hiện ngay trên đầu trang**: “XLUC R1 Premium” khi loa có key hoặc đang trong 7 ngày đầu, “XLUC R1 Free” khi hết 7 ngày mà chưa có key. Bấm vào tên bản để xem hoặc nhập key.
- **7 ngày Premium tính theo lịch**, kể từ lúc loa chạy app lần đầu (loa đã có app: từ bản đầu tiên dùng key), kể cả những ngày không dùng hoặc rút điện. Trước đây chỉ tính lúc loa đang chạy.
- **Ngày hết Premium nằm sẵn trong lịch**, và loa nhắc bằng giọng nói khi còn 2 ngày, 1 ngày và lúc hết. Key có thời hạn cũng được nhắc như vậy.
- Bản Free gồm: trợ lý Xiaozhi, 5 bài nhạc mỗi ngày, radio VOV, 1 báo thức, giờ, thời tiết, xem lịch, Bluetooth, đèn một màu. Dữ liệu đã lưu không bị xóa.

### Bản 2.26.2 — loa báo đang dùng app

- **Mỗi ngày một lần loa gửi cho người phát hành app: mã máy (`R1-…`), số phiên bản, trạng thái key** (dùng thử / có key / phần cơ bản), để biết app đang chạy trên bao nhiêu loa. Không gửi gì khác: không có câu nói, bài nhạc, địa chỉ mạng hay cài đặt. Dữ liệu nằm trong một Google Sheet của người phát hành.
- **Tắt được**: Cài đặt → Key của loa → “Báo cho người phát hành”. Tắt rồi app vẫn chạy như thường.

### Bản 2.26 — sửa lỗi nhảy bài, bảng tạo key trên loa của người phát hành

- **Sửa lỗi bài YouTube phát khoảng một phút rồi nhảy sang bài khác** (nhật ký báo 403): YouTube chỉ cho tải đoạn đầu rồi chặn đường dẫn đó. Loa tự xin đường dẫn khác và tải tiếp đúng chỗ; vẫn bị chặn thì phát đúng bài đó từ NhacCuaTui nếu có, không có mới sang bài kế.
- Phát lại một bài đã mở từ lâu không còn bị bỏ qua vì đường dẫn cũ hết hạn.
- Loa của người phát hành có bảng tạo key và danh sách loa (Cài đặt → Key của loa). Khóa bí mật chỉ được đọc trong trình duyệt, không gửi sang loa.
- Trang cập nhật gọn hơn, không còn hiện đường dẫn tải. Mã nguồn và file cài vẫn ở kho này.

### Bản 2.25.1 — key của loa

- **Mọi loa, kể cả loa đã cài app từ trước**, dùng đủ mọi tính năng trong 7 ngày kể từ khi lên bản này (tính theo thời gian loa chạy). Sau đó cần key; chưa có key thì còn phần cơ bản: trợ lý Xiaozhi, 5 bài nhạc mỗi ngày, radio VOV, 1 báo thức, giờ, thời tiết, xem lịch, Bluetooth, đèn một màu.
- **Nhập key** ở Cài đặt → Key của loa: chép mã máy, bấm “Liên hệ lấy key”, dán key nhận được. Mỗi key chỉ chạy trên một loa, kiểm tra ngay trên loa, không cần Internet.
- Dữ liệu và cài đặt đã lưu không bị xóa, có key là dùng lại được. Cập nhật, cài WiFi và báo thức đã đặt không bao giờ bị khóa.
- Mã nguồn vẫn mở theo GPLv3 như trước. (Bản 2.25 chỉ có ở kênh thử, cho loa cũ dùng mãi không cần key; từ 2.25.1 không còn như vậy.)

### Bản 2.24 — truyền từ app YouTube sang loa

- **Loa hiện trong nút truyền của YouTube và YouTube Music**: bấm biểu tượng truyền, chọn tên loa. Chọn bài, dừng, tua, chuyển bài, chỉnh âm lượng ngay trên điện thoại; bấm nút hoặc nói với loa thì điện thoại cũng cập nhật theo.
- Loa tự tải nhạc từ Internet nên khóa màn hình hay tắt app vẫn nghe tiếp. Bấm “Ngắt kết nối” thì loa dừng.
- Không thấy loa trong danh sách: Cài đặt → Bluetooth & phát từ điện thoại → **Nối bằng mã TV**.
- Chỉ phát phần tiếng. YouTube không công bố cách nối này, họ đổi thì có thể phải cập nhật app.
- Chọn một bài trong danh sách lúc đang bật ngẫu nhiên thì phát đúng bài đó, trước đây có thể nhảy sang bài khác.

### Bản 2.23.1 — sửa lỗi tự khởi động lại sau khi cắm điện

- **App không còn tự khởi động lại oan** (báo “luồng chính của app bị treo”) lúc loa vừa có mạng và chỉnh lại ngày giờ.
- **Phát tiếp nhạc sau khi mất điện**: đợi loa chỉnh đúng ngày giờ rồi mới xét, trước đây hay bị bỏ qua.
- **DLNA**: mở được bài có tên chứa dấu cách, dấu tiếng Việt, ngoặc (trước đây im lặng); điện thoại dễ tìm thấy loa hơn khi WiFi yếu; dòng trạng thái DLNA ghi rõ hỏng ở khâu nào.
- Mất Internet thì nhật ký lỗi ghi một dòng ngắn dễ hiểu, không còn dồn hàng chục dòng.

### Bản 2.23 — bật tắt đèn, ổ cắm ngay từ loa

- **Trang “Thiết bị trong nhà” có nút bật tắt**, chỉnh độ sáng, đổi màu, từng nút của công tắc nhiều nút, và “Tắt hết đèn”. Không cần Home Assistant.
- **Ra lệnh bằng giọng nói**: “bật đèn phòng khách”, “để đèn bàn 30 phần trăm”, “đổi đèn bếp sang trắng ấm”, “tắt hết đèn”. Đặt tên cho thiết bị trên trang trước rồi gọi đúng tên đó. “Bật đèn”, “tắt đèn” trống không vẫn là đèn của loa.
- Điều khiển thẳng trong WiFi nhà: Yeelight, WiZ, LIFX, TP-Link Kasa đời cũ, Tasmota, Shelly, WLED, Magic Home.
- **Tuya / Smart Life**: cần khóa riêng của từng thiết bị. Trang có hướng dẫn lấy khóa một lần từ tài khoản nhà phát triển Tuya (miễn phí), hoặc nhập khóa bằng tay. Access ID / Secret không lưu trên loa.
- Khóa cửa, cửa cuốn, báo động thì loa không điều khiển. Tapo, Xiaomi, Zigbee vẫn cần Home Assistant.

### Bản 2.22 — xem các thiết bị thông minh trong nhà

- **Trang “Thiết bị trong nhà”** (trang chính → Nhà thông minh, hoặc Cài đặt → Kết nối): loa tự dò các thiết bị chung WiFi và xếp theo nhóm: đèn, ổ cắm, camera, TV, loa, robot hút bụi, điều hòa, điều khiển hồng ngoại, bộ trung tâm…
- Không cần Home Assistant, không gửi gì ra Internet. Nhận được Yeelight, WiZ, TP-Link Kasa / Tapo, LIFX, Tuya / Smart Life, Xiaomi, Broadlink, Magic Home, Sonoff, Shelly, WLED, ESPHome, Tasmota, Philips Hue, camera ONVIF, thiết bị HomeKit, Google Cast, AirPlay, UPnP; loại khác đoán theo hãng.
- Xem trạng thái bật / tắt (đèn và ổ cắm nào chịu báo), hãng, mẫu máy, địa chỉ; đặt tên riêng; thiết bị vắng vẫn nhớ 30 ngày. Bản này chỉ để xem, chưa bật tắt được.

### Bản 2.21.1 — sửa nhạc nền ra loa, sửa lịch, WiFi của loa không cần mật khẩu

- **Sửa lỗi nhạc nền phát ra loa bị câm** (2.20, 2.21): bấm phát mà không nghe thấy gì. Nếu loa vẫn không ra tiếng thì app tự đổi trình phát.
- **Sửa lỗi thẻ Lịch trống trơn** ở bản 2.21 (không hiện ngày, không mở được ghi chú).
- **WiFi do loa phát không còn mật khẩu**: nối vào `XLUC-R1` là mở trang cài mạng được ngay.

### Bản 2.21 — loa tự phát WiFi để cài mạng, cập nhật khi không có Internet

- **Loa tự phát WiFi khi mất mạng**: nối điện thoại vào WiFi `XLUC-R1`, mở `http://192.168.43.1:8080`, chọn WiFi nhà và nhập mật khẩu. Sai mật khẩu thì loa báo và phát lại để nhập lại.
- **Nhấn nhanh nút trên đầu loa 4 lần** để bật / tắt phát WiFi bất cứ lúc nào. Mất mạng 3 phút thì loa tự phát; cứ 5 phút nghỉ một lúc để thử nối lại WiFi cũ. Tắt được ở Cài đặt → WiFi.
- **Loa đọc hướng dẫn bằng giọng nói** dù không có mạng (câu tải sẵn lúc còn mạng, chưa có thì dùng giọng kèm trong app). Tự phát ban đêm hoặc lúc đang ngủ thì không đọc.

- **Loa không có Internet vẫn lên được bản mới** (Cài đặt → Cập nhật phần mềm → “Loa không có Internet?”): bấm **Tải bằng điện thoại này**, điện thoại tải file bằng 4G/5G rồi gửi sang loa qua WiFi. Đang tải mà rời WiFi của loa thì nối lại, trang tự gửi tiếp.
- Hoặc **chọn file đã tải** (`XLUC-R1-….apk` ở nhánh [`ota`](https://github.com/phan2201/xluc-r1/tree/ota)).
- Loa chỉ nhận đúng app này, ký đúng khóa và mới hơn bản đang chạy; bản mới lỗi thì vẫn tự quay về bản trước.

### Bản 2.20 — nhạc nền theo chủ đề soạn lại hoàn toàn

- **24 bản nhạc mới**, mỗi hình nền một bản riêng dài 1,5–2 phút: đàn tranh và trống ngày Tết, sáo trúc làng quê, piano đêm mưa, steel drum bãi biển, saxophone phố đêm, kèn đồng sân bóng, đu quay ở công viên giải trí…
- Tiếng nhạc cụ thu mẫu thật, đủ bè trầm, đệm, trống, độ vang; thêm tiếng sóng, mưa, dế, chim ở bản hợp cảnh. Trước đây là tiếng tổng hợp đơn giản, nốt ngẫu nhiên.
- **Lặp liền tiếng**, không khựng ở chỗ nối. Loa nghe hoặc nói thì nhạc nhỏ dần rồi im, xong thì to dần trở lại.
- Loa tải bản nhạc ở lần phát đầu (khoảng 2,5 MB) rồi giữ lại, lần sau không cần Internet. Điện thoại lấy nhạc từ loa.

### Bản 2.19 — nhận nhạc AirPlay từ iPhone, iPad, Mac

- **AirPlay**: iPhone cùng WiFi mở Trung tâm điều khiển, giữ ô nhạc, bấm biểu tượng AirPlay rồi chọn “XLUC R1”. Nghe được mọi app: Apple Music, YouTube, Spotify, Zing MP3…
- Trang điều khiển hiện tên bài, ca sĩ, ảnh bìa, thời gian. Thanh âm lượng trên điện thoại chỉnh loa; ngắt AirPlay thì loa trả lại âm lượng cũ.
- Nói “dừng”, “bài tiếp theo” hoặc bấm trên trang thì loa bảo điện thoại dừng, chuyển bài. Gọi “loa ơi” thì nhạc nhỏ lại, trả lời xong to lên. Mở nhạc trên loa thì điện thoại tự nhường.
- **WiFi chập chờn không đứt tiếng**: gói bị mất được xin lại; thử với 25% gói mất vẫn đủ tiếng. Mới thử với máy phát giả lập và Android 5.1 giả lập, chưa thử với iPhone thật.
- Bật / tắt và đổi tên loa: Cài đặt → Bluetooth & phát từ điện thoại.
- Tên mạng `.local` tìm lại đúng card WiFi, tự vào lại khi đổi mạng.

### Bản 2.18.2 — gọi “loa ơi” nhạy hơn, sửa khóa trợ lý gốc

- **“Loa ơi” nhạy hơn hẳn**: đo bằng 67 giọng Việt tổng hợp ở ba điều kiện (gần, phòng vang, ồn), số lần bắt được tăng từ khoảng 19% lên 62%; nhận nhầm lúc nói chuyện thường không tăng.
- **Dạy loa nhận giọng bạn** (Cài đặt → Gọi loa): nói từ gọi 5 lần, loa nhớ cách nói của bạn, số lần bắt được lên khoảng 84%. Mẫu giọng chỉ lưu trên loa.
- **Gọi loa lúc đang phát âm thanh ngủ**: loa lọc tiếng mưa, gió khỏi mic trước khi nghe. Tiếng mưa to bằng giọng gọi thì bắt được khoảng 40% (trước là 5%), nhỏ hơn giọng thì khoảng 68% (trước là 46%).
- **Sửa lỗi “pm chưa sẵn sàng” khi khóa trợ lý gốc**: loa kẹt ADB vẫn xem và khóa được, vẫn tự cập nhật được (chạy lệnh qua tiến trình đọc nút). Kẹt hẳn thì báo rõ cách xử lý.
- **Giành riêng nút trên loa** (Cài đặt → Mic & nút trên loa): bật lên thì trợ lý gốc và app khác không nhận được nút nữa. Mất mạng 1 phút thì tự nhả để nhấn giữ nút cài WiFi như cũ.
- **Tách riêng Báo thức, Nhắc việc, Hẹn giờ** ở thẻ Lịch. Nhắc việc có bảng nhập riêng (giờ, thứ lặp lại, bật / tắt), chuông và âm lượng riêng.

### Bản 2.18.1 — đi ngủ, lịch, báo thức mới, cài đặt gọn lại

- **Thẻ Đi ngủ**: 24 âm thanh thư giãn (mưa, mưa mái tôn, sấm, gió, gió bão, bếp củi, sóng biển, suối, dế, ếch, chim, ồn trắng / hồng / nâu, quạt, tàu hỏa, mèo gừ, nhịp tim, chuông xoay, hộp nhạc ru ngủ…),
  trộn nhiều tiếng cùng lúc và chỉnh to nhỏ riêng, 13 bộ có sẵn, lưu được bộ của mình. Mọi âm thanh do app tự tổng hợp ngay trên loa: không cần mạng, không lặp đoạn.
- **Vào chế độ ngủ bằng giọng nói**: “loa ơi, đi ngủ”, “chế độ ngủ 30 phút”, “bật tiếng mưa và tiếng sấm”, “tắt tiếng sấm”, “tiếng mưa nhỏ lại”, “chỉ để tiếng sóng biển”, “tắt hết âm thanh”, “tôi dậy rồi”.
  Đèn mờ dần như ánh nến rồi tắt, loa nhỏ tiếng lại. Gọi trợ lý lúc nào cũng được: âm thanh tự nhỏ xuống nhường lời, nói xong to lại từ từ.
- **Báo thức**: chọn thứ trong tuần hoặc ngày cụ thể, bật / tắt từng cái, tên, 10 kiểu chuông + tiếng riêng, âm lượng riêng, mở nhạc / đài; chuông to dần, **đèn bình minh** sáng dần trước giờ kêu, **báo lại** (nói “báo lại sau 10 phút”, bấm trên trang hoặc nút trên loa), không ai tắt thì tự báo lại 2 lần, tắt xong đọc ngày, thời tiết, lịch hôm nay.
  Nói: “báo thức 6 giờ rưỡi từ thứ hai đến thứ sáu”, “mai không cần báo thức”, “tắt báo thức” (tắt tạm), “bật lại báo thức”, “hủy báo thức” (xóa).
- **Thẻ Lịch**: lịch tháng có âm lịch và ngày lễ, chạm vào ngày để thêm ghi chú (giờ, màu, lặp lại theo ngày / tuần / tháng / năm, cả theo âm lịch), chọn loa nhắc đúng giờ và nhắc trước.
  Nói: “ghi vào lịch họp phụ huynh 8 giờ sáng thứ bảy”, “ngày mai có lịch gì”.
- **Cài đặt làm lại** như trên điện thoại: danh sách mục, bấm vào mở từng trang; thứ ít dùng nằm trong “Nâng cao”; tìm kiếm ra đúng ô cần chỉnh. Nhật ký chuyển vào Cài đặt.

### Bản 2.17 — đèn dải màu thật, từng bóng một

- **Điều khiển riêng từng bóng**: 15 bóng màu ở đế và 24 bóng trắng ở vành, khoảng 30 hình mỗi giây, không cần root. Trước đây cả đế chỉ đổi được 7 màu có sẵn.
- **Hơn 50 hiệu ứng** (cực quang, sóng biển, ngọn lửa, sao chổi, xoắn kép, pháo hoa…), **30 dải màu** ghép với mọi hiệu ứng và dải màu tự pha tới 8 màu. Chỉnh được tốc độ, độ sáng, chiều chạy, độ dày dải; vành có 16 kiểu riêng, có cả đồng hồ kim.
- **Theo nhạc thật**: đèn phân tích âm thanh loa đang phát (phổ âm, nhịp trống, trầm / giữa / cao). **Lúc trò chuyện** đèn có hiệu ứng riêng khi nghe, nghĩ, nói. Đổi âm lượng thì vành sáng tới mức đó.
- Tự đổi hiệu ứng theo phút, hiệu ứng riêng khi phát nhạc, ban đêm tắt hoặc giảm sáng. Nói: “đèn cực quang”, “đổi hiệu ứng đèn”, “đèn sáng hơn”.
- Loa không cho điều khiển từng bóng thì tự dùng kiểu cũ 7 màu. Kiểm tra ở Cài đặt → Đèn LED → Nâng cao → **Thử dải màu trên loa**.
- **Nút trên loa tách riêng**: nhấn 1 lần chỉ gọi trợ lý, nhấn đúp chỉ bật / tắt từ đánh thức (loa chờ 0,45 giây để phân biệt).
- Biểu tượng mic trên trang: hết nhảy màu khi trợ lý nói, có sóng màu nhún theo giọng loa.
- Tài liệu phần cứng đèn: [TriTue2011/assist-phicom-R1](https://github.com/TriTue2011/assist-phicom-R1) (MIT, đo trên loa thật) và [sagan/r1-helper](https://github.com/sagan/r1-helper). Mã trong app tự viết.

### Bản 2.16 — khóa trợ lý gốc, tình trạng loa, sửa DLNA

- **Tình trạng loa** (Cài đặt → Hệ thống & cập nhật): CPU, RAM, bộ nhớ trong, nhiệt độ, thời gian đã bật, và nút **Khởi động lại loa** (không xóa gì).
- **Nhấn nhanh 2 lần nút trên đầu loa: bật / tắt từ đánh thức.** Nhấn 1 lần vẫn là nói chuyện, 3 lần vẫn là Bluetooth. Nhấn khi đang phát nhạc: nhạc im ngay, nhấn đúp thì nhạc phát tiếp.
- **Chữ trong khung chat hiện cùng lúc với tiếng**: hiện từng câu khi loa đọc tới, không nhảy ra trước. Câu trả lời cũng không còn bị nối thêm vào câu của lượt trước.
- **Hình nền chơi được, 24 mẫu** (Cài đặt → Giao diện → Hình nền): Giáng sinh, Tết, Trung thu, Halloween, làng quê, biển, đại dương, vũ trụ, khủng long, ban nhạc, sân bóng… Chạm vào chuông thì nghe Jingle Bells, chạm tên lửa thì phóng, chạm trâu thì “nghé ọ”. Chọn “Tự đổi mẫu liên tục” và nhập số phút (mặc định 30).
- **Nhạc nền theo mẫu**: nút nốt nhạc cạnh nút sáng / tối, chọn phát trên máy đang mở trang hoặc **phát ra loa**. Loa nghe / nói thì nhạc tạm im, mở bài hát hoặc nói “tắt nhạc” là dừng. Mọi âm thanh do trang tự tổng hợp.
- **Sửa DLNA**: tìm loa trên đúng card WiFi và đăng ký lại mỗi 2 phút / khi đổi mạng; hiểu lệnh gửi theo khúc; không còn khai định dạng loa không phát được (L16, WMA); danh sách phát từ điện thoại tự chuyển bài. Mục Kết nối → DLNA cho biết máy nào vừa tìm thấy loa. YouTube và Spotify dùng Chromecast, không phải DLNA.
- **Khóa / Mở khóa trợ lý gốc của Phicomm** ngay trên trang điều khiển: Cài đặt → Hệ thống & cập nhật → “Khóa trợ lý gốc & app khác”. Chỉ chạy khi bấm, giữ nguyên sau khi rút điện, không xóa gì.
- Đang khóa mà loa mất mạng hơn 10 phút thì tạm mở để cài WiFi bằng cách nhấn giữ nút được; có mạng lại tự khóa tiếp.

### Bản 2.15 — phản hồi nhanh

- **Gọi là có tiếng ngay**: âm báo phát song song với việc nối máy chủ (trước đây nối xong mới phát); nghe giống “loa ơi” là loa đã nối trước.
- **Dứt lời là trả lời**: chờ 0,66 giây im lặng thay vì 1,5 giây (câu rất ngắn 0,9 giây); tự thích nghi với tiếng tivi, quạt. Chọn Ultra / Cân bằng / Từ tốn ở
  Cài đặt → Nghe & nút bấm → Tốc độ phản hồi. Hay ngập ngừng giữa câu mà bị cắt lời thì chọn Cân bằng.
- **Tiếng trả lời phát sớm hơn ~0,25 giây** (bộ đệm ngắn, mạng giật thì tự dài ra); nghe câu tiếp ngay khi nói xong; câu cuối không bị cụt đuôi.
- **“Loa ơi” nhạy hơn**: bỏ các từ dễ lẫn khỏi bộ nhận dạng (đo bằng mô hình thật với giọng máy: bắt 13/32 mẫu khó, trước là 5/32, nhận nhầm không tăng).
- **Claude viết tới đâu loa đọc tới đó**; câu ngắn hay dùng (“Đã dừng.”…) lưu sẵn, đọc ngay.
- Trang cài đặt hiện “Lần trả lời gần nhất” mất bao nhiêu giây; Nhật ký ghi rõ chậm ở khâu nào.

### Bản 2.14 — gộp phần sửa của 2.11–2.13

- **Giữ lại:** hết thẻ nhòe trên máy tính; nút trên đầu loa đọc thẳng từ phần cứng và “Dạy loa nhận nút”; âm lượng bằng giọng nói; gọi “loa ơi” giữa cuộc trò chuyện;
  tự nối lại Xiaozhi; xem và tắt app cài thêm (AI BOX…). Không giữ kết nối ADB nên tự cập nhật được bình thường.
- **Bỏ:** tự tắt trợ lý gốc của Phicomm. Ai cần thì tắt / bật bằng `tools/windows/tat-tro-ly-goc.bat` (máy tính Windows cùng WiFi với loa).

### Bản 2.13 — sửa lỗi không tự cập nhật được

- **Bản 2.11 và 2.12 không tự cập nhật được** (báo “Loa không cho app tự cài (ADB: null…)”): app giữ kết nối ADB để đọc nút, mà ADB của Android 5.1 chỉ nhận
  một kết nối một lúc. Bản này đọc nút bằng một tiến trình riêng, dùng xong ADB là trả ngay.
- **Đang ở 2.11 / 2.12:** cài một lần từ máy tính Windows bằng `tools/windows/cap-nhat-xluc.bat` (giữ nguyên cài đặt, không cần rút điện, mất khoảng 5 phút), từ đó loa tự cập nhật như cũ. Bản 2.10 trở về trước tự cập nhật bình thường.
- Tắt trợ lý gốc, bật nhận nút: chạy được cả trên loa không root hoặc có `su` kiểu lạ. Máy tính đang giữ ADB thì loa báo rõ.

### Bản 2.12 — thay hẳn trợ lý gốc của loa

- **Tự tắt trợ lý gốc của Phicomm** (`com.phicomm.speaker.player`, `.device`, `.airskill`): nó tự chạy mỗi lần bật loa, tranh mic và nút làm loa bị đơ.
  Tắt một lần là giữ luôn sau khi khởi động lại; không xóa gì, bật lại ở Cài đặt → Hệ thống → “Trợ lý gốc & app khác trên loa”.
- Trợ lý gốc bị tắt thì cũng không cài WiFi bằng cách nhấn giữ nút được: đổi WiFi thì cài mạng mới ở Cài đặt → Kết nối trước. Loa mất mạng quá 10 phút
  sẽ tự mở lại trợ lý gốc; rút điện cắm lại rồi nhấn giữ nút để cài WiFi, có mạng xong XLUC R1 lại tắt nó.
- Xem và tắt / bật **app khác cài trên loa** (ví dụ AI BOX) ngay trên trang điều khiển.
- Trước khi gỡ XLUC R1: gạt tắt mục “Tắt trợ lý gốc”, hoặc chạy `adb shell pm unhide <tên gói>`.

### Bản 2.11 — sửa lỗi

- **Giao diện trên máy tính**: hết lỗi thẻ ở đầu cột bên phải bị nhòe, không đọc được.
- **Nút trên đầu loa**: loa đọc nút thẳng từ phần cứng (qua ADB nội bộ), không phụ thuộc app khác che hay màn hình ngủ; dịch vụ trợ năng tự bật lại
  sau khi cập nhật; nhấn là làm ngay (trước chờ 0,65 giây). Vẫn không ăn thì Cài đặt → Nghe & nút bấm → **Dạy loa nhận nút**. Nhấn nhanh 3 lần vẫn là Bluetooth (từ 2.16: 2 lần bật / tắt từ đánh thức).
- **Âm lượng bằng giọng nói**: hiểu số đọc bằng chữ (“âm lượng năm mươi”), “mức 5” (= 50 %), “to nhất”, “nhỏ quá”, “tăng thêm 20”, “tắt tiếng”, “âm lượng bao nhiêu”…;
  loa nói lại mức mới rồi nghe tiếp (trước đây im lặng và kết thúc trò chuyện).
- **Gọi “loa ơi” khi đang trò chuyện**: loa bíp và nghe câu mới, không dừng nữa. Trợ lý đang nói cũng ngắt lời được (cần bật từ đánh thức “ngay trên loa”); loa đang kêu to thì có khi phải gọi 2 lần.
- Rớt kết nối Xiaozhi giữa chừng thì tự nối lại; trò chuyện quá 5 phút không bị cắt; xung quanh ồn thì sau 20 giây loa gửi phần đã nghe.

### Bản 2.10 — kiểu Liquid

- **Kiểu kính “Liquid”** (mặc định mới, đổi ở Cài đặt → Giao diện → Hiệu ứng kính mờ): kính trong như giọt nước, viền sáng hai góc, nút tròn
  bấm nảy nhẹ, giọt kính trượt theo thẻ đang mở. Thanh thẻ và thanh “đang phát” bẻ cong hình phía sau ở mép
  (Chrome trên Android và máy tính; Safari trên iPhone chưa vẽ được phần bẻ cong, vẫn có viền sáng và làm mờ).

### Bản 2.9 — giao diện kính mờ, Claude tiết kiệm hơn

- **Hiệu ứng kính mờ** cho toàn bộ trang điều khiển: thẻ, thanh đầu trang, thanh “đang phát” trong suốt và làm mờ nền phía sau;
  thanh thẻ dưới cùng nổi, bo tròn; nền có các mảng màu chuyển động chậm theo màu chủ đạo.
- Chọn **Tắt / Vừa / Mạnh** ở Cài đặt → Giao diện → Hiệu ứng kính mờ (lưu trên loa). Dùng được cùng hình nền và trang trí theo mùa,
  cả nền sáng và tối. Trình duyệt cũ không làm mờ được thì tự dùng giao diện thường.

- **Claude nhớ câu trước tốt hơn**: giờ hiện tại gửi kèm từng câu hỏi thay vì sửa lời dặn mỗi phút (dễ làm máy chủ báo lỗi và loa quên cuộc trò chuyện).
- **Claude tìm web miễn phí**: loa tự tìm bằng DuckDuckGo; vẫn chọn được công cụ tìm của Anthropic (0,01 $ mỗi lượt).
- **Tiền Claude đã dùng** hôm nay và tháng này, đặt **giới hạn** theo ngày / tháng; chạm mức thì loa báo và thôi hỏi Claude. Số tiền là ước tính theo giá niêm yết.
- **Chọn model Claude từ danh sách** kèm giá (Haiku, Sonnet, Opus, Fable), vẫn tự gõ được model khác.

### Bản 2.8 — đèn và báo thức

- **17 hiệu ứng đèn mới** (Cài đặt → Đèn LED): dải màu cầu vồng nhanh / qua lại, cực quang, biển xanh, hoàng hôn, rừng xanh,
  kẹo ngọt, Giáng sinh, Tết, lửa, xe cứu thương, vũ trường, pháo hoa, theo nhịp nhạc, cầu vồng + viền chớp, nhịp tim, chớp nháy.
  Nhiều hiệu ứng cho viền chớp theo nhịp. Đèn đế R1 chỉ sáng một màu một lúc nên “dải màu” là các màu chạy nối tiếp nhau.
- **Độ sáng đèn** (thử nghiệm): thanh kéo 10–100 %; nút “Dò xem loa có chỉnh được không” kiểm tra đèn của loa có nhận độ sáng không.
- **Âm thanh báo thức**: chọn Ting-tong, chuông đồng ngân, đồng hồ điện tử, nhẹ nhàng (đàn hạc), hoặc **tải file của bạn**
  (mp3, m4a, wav… tối đa 15 MB, phát tối đa 30 giây mỗi lần kêu); nút “Nghe thử trên loa”.

### Bản 2.7.1

- **Màu chủ đạo**: tím, xanh dương, xanh ngọc, xanh lá, cam, hồng (Cài đặt → Giao diện); lưu trên loa, mọi điện thoại cùng màu.
- **Xem trước đèn LED**: hình chiếc loa R1 trong mục Đèn LED, đèn đế và viền sáng đổi theo đúng chế độ / màu / tốc độ đang chọn.

### Bản 2.7 — giao diện mới

- **Biểu tượng và chữ XLUC R1 mới** (loa R1 cách điệu với sóng âm, chữ chuyển màu tím → xanh); biểu tượng tab trình duyệt / màn hình chính.
- **Máy tính, máy tính bảng: bố cục 2 cột** (trình phát nhạc đứng yên bên phải khi cuộn danh sách).
- **Thanh “đang phát” nhỏ** ở mọi trang: tên bài, tạm dừng, bài tiếp; bấm vào để mở trang Nhạc.
- **Sóng nhạc** nhảy khi đang phát, vòng sáng quanh nút mic khi loa nghe / nói.
- **Nút nhanh** ở trang Trợ lý: Radio VOV, Nhạc yêu thích, Thời tiết, Tin tức, Bật/tắt đèn, Ngủ sau 30 phút.
- **Hướng dẫn lần đầu**: chọn trợ lý (kích hoạt Xiaozhi / nhập khóa), bật “loa ơi”, địa chỉ mở trang, mẹo dùng; xem lại ở Cài đặt → Hệ thống.
- **Ô tìm trong Cài đặt**: gõ “bluetooth”, “báo thức”, “wifi”… là lọc ra đúng mục.

### Bản 2.6

- **Tìm và kết nối WiFi** từ trang điều khiển (Cài đặt → Kết nối → WiFi): quét mạng xung quanh, vạch sóng, nhập mật khẩu,
  quên mạng đã lưu. Không vào được mạng mới trong 40 giây thì loa tự quay lại mạng cũ.
- **Nút trên đầu loa khi đang trò chuyện**: loa đang nói thì bấm = thôi nói và nghe câu tiếp ngay trong cuộc trò chuyện
  (chỉ bíp ngắn); loa đang nghe / chờ thì bấm = kết thúc trò chuyện.

### Bản 2.5.5

- Sửa lỗi chế độ Xiaozhi: câu loa tự trả lời (giờ, thời tiết, tin tức, tìm trên mạng, báo thức…) trả lời xong là kết thúc
  hội thoại luôn. Giờ loa nói xong vẫn nghe tiếp câu sau như khi máy chủ trả lời; im lặng 8 giây mới thôi.

### Bản 2.5.4

- **“Loa ơi” nhạy hơn**: tự khuếch đại tiếng mic (tối đa 6 lần) trước khi nhận từ đánh thức, nói nhỏ / đứng xa vẫn nhận;
  ngưỡng mặc định hạ 0,45 → 0,40. Chỉnh “Nghe xa” và “Độ nhạy” trong Cài đặt → Nghe & nút bấm.
- **Bấm nút khi đang trò chuyện = tạm dừng**: loa thôi nói, thôi nghe, bíp trầm rồi về chờ; bấm lần nữa để nói câu mới
  (bản 2.5 bấm là mở phiên mới ngay, trông như loa bị reset).

### Bản 2.5.3

- **Tìm trên mạng ở chế độ Xiaozhi** tốt hơn: tự nhận câu hỏi cần thông tin mới (giá vàng, giá xăng, tỷ giá, kết quả bóng đá,
  xổ số, lịch thi đấu… kèm “hôm nay”, “bao nhiêu”, “tối qua”…) mà không cần nói “tìm trên mạng”; có khóa Groq thì AI tóm tắt
  kết quả thành câu trả lời ngắn, không có thì đọc vài kết quả đầu. Nhận thêm “tra google …”.

### Bản 2.5.2

- Sửa bật / tắt Bluetooth bằng giọng nói: nói "bật bluetooth" khi cài đặt đã là bật thì trước đây loa không làm gì
  (dù Bluetooth thật đang tắt) mà vẫn nói "đã bật". Giờ luôn bật lại thật, và loa nói đúng trạng thái: đã bật và điện thoại
  tìm thấy được, đã bật nhưng chưa cho tìm thấy, hoặc không bật được.

### Bản 2.5.1

- Sửa hình nền tải lên không hiện (nền trang vẽ đè lên ảnh). Ảnh tĩnh được thu nhỏ và đổi sang JPG ngay trên điện thoại
  trước khi gửi (ảnh lớn, ảnh HEIC của iPhone đều dùng được); ảnh động GIF giữ nguyên.
- **Trang trí theo mùa** cho trang điều khiển: Giáng sinh (tuyết rơi, cây thông, chuông, dây đèn), Tết (hoa rơi, đèn lồng, lì xì),
  Trung thu (trăng, đèn lồng), bầu trời sao; mặc định tự đổi theo mùa, kèm lời chúc. Cài đặt → Giao diện.

### Bản 2.5

- **Nút trên đầu loa** nhận qua dịch vụ trợ năng (app tự bật qua ADB nội bộ): chạy cả khi app khác che màn hình.
  Đang nói mà bấm nút (hoặc nút mic trên trang web) thì loa ngắt lời và nghe câu mới. **Bấm nhanh 3 lần: bật / tắt Bluetooth.**
- **Bluetooth**: nhận thêm nhiều cách nói (“bật bluetooth lên”, “bờ lu tút”…); loa không màn hình nên nhờ quyền root của loa để
  cho điện thoại tìm thấy và tự đồng ý ghép đôi; tự tắt khi lâu không có thiết bị kết nối (mặc định 10 phút).
- **Báo thức**: nhận thêm “hẹn giờ báo thức 6 giờ”, “6 giờ sáng mai gọi tôi dậy”, “sáng mai 6 giờ báo thức” (trước đây loa
  không hiểu, chuyển cho AI và AI nói đã đặt dù chưa đặt). **Âm lượng báo thức riêng**, kêu xong trả lại âm lượng cũ.
- **Tin tức**: nhận thêm “tin tức hôm nay có gì”, “điểm tin”; nguồn lỗi thì tự thử báo khác.
  **Tìm trên mạng ở chế độ Xiaozhi**: “tìm trên mạng …”, “tra cứu …”.
- **Trang Cài đặt gọn lại** thành các nhóm thu gọn; **hình nền** trang điều khiển: ảnh hoặc ảnh động GIF, chỉnh độ mờ / độ tối.

### Bản 2.4.1

- Sửa lỗi nói “tắt nhạc” (chế độ Xiaozhi) xong loa như bị đơ: phiên hội thoại còn treo chờ nghe tiếp, đèn chạy hiệu ứng “đang nghĩ”.
  Giờ “tắt nhạc”, “dừng”, lệnh âm lượng làm ngay rồi kết thúc phiên. Thêm tự phục hồi khi kẹt trạng thái quá 3 phút.
- Đèn theo trạng thái dùng màu đơn sắc (nghe: xanh lá, nghĩ: xanh dương, nói: xanh ngọc) thay cho hiệu ứng nhiều màu của loa.

### Bản 2.4

- **Danh sách phát tự tạo**: “lưu danh sách này là nhạc ngủ”, “mở danh sách nhạc ngủ”, “thêm bài này vào danh sách nhạc ngủ”,
  “xóa danh sách…”; nhập playlist YouTube / NhacCuaTui bằng link (trang Nhạc → Danh sách).
- **Nghe tiếp podcast / truyện audio / video dài** (từ 10 phút): mở lại là phát tiếp đúng chỗ dở; nói “nghe tiếp”, “nghe lại từ đầu”.
- **Kênh cập nhật**: Ổn định (mặc định) hoặc Thử nghiệm. Bản mới phát cho kênh thử trước (`CHANNEL=beta tools/release.sh`),
  chạy ổn thì đưa sang kênh ổn định (`tools/promote.sh`).
- **Tự quay về bản trước**: trước khi cập nhật, loa giữ lại bản đang chạy; nếu bản mới làm app khởi động lại liên tục
  (4 lần trong 30 phút) thì tự cài lại bản trước và không tự cập nhật lại bản lỗi. Có nút “Quay về bản trước” trong Cài đặt.
  (Hạ phiên bản bằng `pm install -r -d`: chưa thử trên loa thật.)

### Bản 2.3

- Sửa địa chỉ trang điều khiển bị sai trên một số loa (lấy nhầm IP của card mạng ảo như WiFi Direct): giờ ưu tiên WiFi;
  đầu trang hiện IP thật, Cài đặt hiện cả tên `.local` và IP.
- **AI miễn phí tự tìm trên mạng** (DuckDuckGo, dự phòng Wikipedia; không cần khóa) khi hỏi tin mới, giá cả… Model không hỗ trợ thì hỏi thẳng.
- **Âm báo kết thúc hội thoại**: chào tạm biệt (hoặc im lặng) thì loa thôi nghe và phát âm báo (hai nốt nhẹ / bíp / giống âm bắt đầu / tắt).
- **Chỉnh âm (EQ)**: các kiểu Bass mạnh, Giọng nói rõ, Pop, Rock, Bolero, Cổ điển…, kéo từng dải, tăng bass (chưa thử trên loa thật).

### Bản 2.2

- **Phát tiếp sau khi mất điện**: loa bật lại thì phát tiếp bài / đài đang nghe dở, đúng âm lượng cũ (trong vòng 12 tiếng).
- **Hỏi nhanh không cần AI**: “mấy giờ rồi”, “hôm nay thứ mấy”, “hôm nay ngày bao nhiêu âm lịch”, “còn bao nhiêu ngày nữa là Tết”,
  “đọc tin tức” (VnExpress, Tuổi Trẻ, Thanh Niên, Dân trí, VietNamNet).
- **Ban đêm tự nhỏ tiếng** (chọn giờ và mức tối đa), **báo thức bằng nhạc to dần** trong 1 phút.
- **AirPlay từ iPhone, iPad, Mac**: chọn “XLUC R1” trong danh sách loa AirPlay.
- **Phát từ điện thoại qua DLNA**: trong app nhạc có nút truyền (BubbleUPnP, VLC, Windows “Cast to device”…) chọn “XLUC R1”.
- **Loa Bluetooth**: “bật bluetooth” để điện thoại kết nối (chưa thử trên loa thật, tùy phần mềm gốc của R1).
- **Home Assistant**: nói “bật đèn phòng khách”, “tắt quạt” (Assist của HA); qua MQTT, HA tự nhận loa: âm lượng, đèn, đọc câu, phát nhạc, dừng.
- **Tự phục hồi**: app / trang điều khiển treo thì tự mở lại; nhạc đứng 1 phút thì mở lại bài hoặc chuyển bài; sau khi cập nhật tự kiểm tra.
- Đèn chế độ đêm dùng múi giờ trong Cài đặt (trước đây theo giờ hệ thống của loa).

### Bản 2.1

- **Hẹn giờ, báo thức, nhắc việc** chạy ngay trên loa, không cần mạng, loa khởi động lại vẫn còn: “hẹn giờ 10 phút”,
  “tắt nhạc sau 30 phút”, “báo thức 6 giờ 30 sáng mở VOV”, “báo thức 6 giờ sáng hằng ngày”, “nhắc tôi uống thuốc lúc 8 giờ tối”,
  “còn bao lâu”, “hủy báo thức”. Đang kêu thì nói “dừng” hoặc bấm nút trên loa. Xem / thêm / hủy ở trang Trợ lý.
- **Bài yêu thích**: “thích bài này”, “bỏ thích bài này”, “mở nhạc yêu thích”; nút ♥ và mục “Yêu thích” ở trang Nhạc.
- **Thời tiết** (Open-Meteo, miễn phí): “thời tiết hôm nay”, “ngày mai có mưa không”, “thời tiết ở Đà Nẵng” — loa tự trả lời,
  không tốn lượt trợ lý AI. Chọn nơi mặc định và múi giờ trong Cài đặt.
- **Nhật ký lỗi lưu lại** cả khi loa khởi động lại, có vị trí lỗi; nút “Tải file nhật ký” để gửi khi cần hỗ trợ,
  lọc “Chỉ lỗi”, số lỗi hiện trên thanh dưới.

### Bản 2.0.1

- Sửa lỗi cập nhật OTA báo "thành công" nhưng loa vẫn là bản cũ: trước đây app coi lệnh cài chạy quá 3 phút (hoặc không
  có kết quả) là thành công, và khi đóng kết nối ADB thì Android dừng luôn việc cài. Giờ lệnh cài chạy tách khỏi kết nối,
  app đợi tối đa 15 phút và chỉ báo thành công khi Android trả về `Success`.

### Bản 2.0

- **Trình phát ExoPlayer** (Media3 1.8.1, bản cuối hỗ trợ Android 5; R1BOX cũng dùng ExoPlayer trên R1): **tốc độ phát**
  0.5x – 2x (giữ cao độ), **tua** bằng cách bấm vào thanh thời gian, phát thẳng M4A chia đoạn của YouTube (không cần đổi
  sang AAC nữa nên tua được), radio HLS ổn định hơn. Không khởi động được ExoPlayer thì tự dùng trình phát của Android.
  Đã thử trên máy ảo Android 5.1: phát, 2x, tua, M4A chia đoạn, radio VOV1 (HLS).
- **Thanh % khi cập nhật** (Cài đặt → Cập nhật phần mềm).
- **Cài đặt tự lưu**: bỏ nút “Lưu cài đặt”; chỉ gửi mục vừa đổi (ô chữ lưu sau khi ngừng gõ, khóa API lưu khi rời ô).
- APK nặng thêm khoảng 2 MB (ExoPlayer, Guava). Thư viện mới trong `libs/`: media3-*-1.8.1, guava-33.3.1-android,
  failureaccess, androidx-collection, androidx-annotation-jvm (Apache 2.0).

### Bản 1.9.5

- **Trò chuyện liên tục với Xiaozhi**: máy chủ xiaozhi.me đóng kết nối ngay sau mỗi câu trả lời, nên loa “tắt” sau một
  câu. Giờ loa tự nối lại, bíp ngắn và nghe tiếp câu sau (tối đa 6 lượt; im lặng 8 giây hoặc bấm dừng thì thôi).
- **Nghe ngẫu nhiên và lặp lại** (tắt / cả danh sách / một bài): nút trên thẻ đang phát, lưu lại khi tắt loa.
  Nói: “phát ngẫu nhiên”, “lặp lại bài này”, “lặp lại cả danh sách”, “tắt lặp lại”.
- Tìm bài NhacCuaTui dùng OkHttp (TLS Conscrypt) như R1BOX và thử lại một lần (bản trước hay báo EOFException).
- Đổi đèn / chế độ phát không còn nối lại máy chủ Xiaozhi mỗi lần bấm.
- Tốc độ phát: có từ bản 2.0 (ExoPlayer).

### Bản 1.9.4

- Sửa tự cập nhật trên R1: thư mục bộ nhớ ngoài `/mnt/internal_sd/Android/data/vn.r1.troly/cache` báo EACCES khi ghi
  APK tải về. Giờ app thử ghi trước, không được thì lưu ở bộ nhớ trong (thư mục cho phép lệnh `pm` đọc).
  Bản 1.9 đến 1.9.3 không tự lên được vì lỗi này: cài 1.9.4 bằng máy tính một lần.

### Bản 1.9.3

- **Trình phát kiểu AI BOX**: ảnh bìa bài hát (YouTube, NhacCuaTui), tên ca sĩ, thanh thời gian, bài trước / tạm dừng /
  dừng / bài sau. Tìm bài ra danh sách có ảnh: **Phát** (phát bài đó, các bài sau phát tiếp) hoặc **+** (thêm vào danh
  sách chờ). Có mục Danh sách chờ, bấm để nhảy bài. Giao diện tối mặc định, nút góc trên đổi sáng / tối.
- **VOV bằng giọng nói**: hiểu “VOV một / ba / năm”, “vê ô vê”, “đài giao thông (Sài Gòn)”, “đài âm nhạc”, “vê ô hát”,
  và câu không có chữ “đài” (“mở VOV giao thông”).
- **Đèn**: thêm Ngẫu nhiên, Xen kẽ 2 màu, Tông ấm, Tông lạnh, Cảnh sát, Hiệu ứng có sẵn của loa (theo mã), tắt đèn ban
  đêm theo giờ, và **Dò mã** (loa hiện lần lượt từng mã để tìm hiệu ứng có sẵn trong phần mềm loa).
- **Bài cũ tự phát lại khi bật loa** là do app khác (AI BOX / R1BOX lưu và phát tiếp bài đang nghe). XLUC R1 giờ xin
  quyền phát âm thanh khi phát (app nhạc chuẩn sẽ tự dừng), báo “Có app khác đang phát nhạc” kèm nút dừng. Nên tắt hẳn
  app kia: `adb shell pm list packages -3` để xem tên gói, rồi `adb shell pm disable-user --user 0 <tên gói>`.

### Bản 1.9.2

- Âm báo tự chọn nhận cả **video** (mp4 tải từ TikTok…) và file dài: loa lấy phần âm thanh, bỏ đoạn im lặng đầu,
  giữ 4 giây đầu và lưu thành WAV nhỏ (tối đa 40 MB khi tải lên). Clip của người khác chỉ lưu trên loa của bạn.

### Bản 1.9.1

- **Đèn đế RGB bật được** (bản trước lúc chờ gửi mã 504 = tắt đèn đế). Đèn tách 2 vùng như R1BOX: viền (503 bật /
  505 tắt) và đèn đế 7 màu. Chế độ đèn đế: Một màu, Cầu vồng, Nhấp nháy, Theo nhạc, Tắt; chọn màu và tốc độ; lúc nghe /
  nghĩ / nói vẫn hiện màu trạng thái (tắt được). Áp dụng ngay khi bấm. Nói: “đèn màu đỏ”, “đèn cầu vồng”, “tắt đèn”…
- **Mở nhạc / radio bằng giọng nói dễ hơn**: “bật nhạc”, “mở radio” không cần cài nhạc mặc định (nhạc trẻ trên YouTube /
  VOV1); nhận thêm “mở cho tôi bài X”, “mở Lạc Trôi”, “tôi muốn nghe X”, “cho tôi nghe X đi”, “nghe nhạc”.
- **Âm báo khi bắt đầu nghe**: “Bakayaro!” (giọng đọc tiếng Nhật có sẵn trong app), tiếng bíp, hoặc file tự tải lên
  (mp3/mp4/m4a/wav, loa giữ 4 giây đầu) — Cài đặt → Từ đánh thức → Âm báo.

## Tự cập nhật (OTA) từ GitHub — bản 1.9

Cài bản 1.9 bằng máy tính **một lần cuối**; từ đó loa tự lên bản mới:

- Mỗi 6 tiếng (và 3 phút sau khi bật) loa đọc `update.json` ở hai nơi và lấy bản mới nhất:
  nhánh `ota` của kho (`https://raw.githubusercontent.com/phan2201/xluc-r1/ota/update.json`) và
  GitHub Releases (`https://github.com/phan2201/xluc-r1/releases/latest/download/update.json`).
  Có bản mới thì đợi loa rảnh (không phát nhạc, không nói chuyện), báo bằng giọng nói rồi tự cài, tự mở lại.
- Hoặc bấm tay: Cài đặt → **Cập nhật phần mềm** → Kiểm tra bản mới → Cập nhật ngay. Tắt “Tự cập nhật” nếu không muốn.
- An toàn: chỉ cài khi mã SHA-256 khớp, đúng tên gói, số phiên bản lớn hơn, và **chữ ký trùng bản đang chạy**
  (Android cũng tự chặn APK ký khóa khác). Link phải là https (hoặc http trong mạng nhà).
- Cách cài (thử lần lượt): cầu shell `ws://127.0.0.1:8080` có trên một số loa R1 (giống R1BOX) → ADB qua mạng của
  chính loa (`127.0.0.1:5555`, app tự nói chuyện giao thức ADB) → `su` nếu loa đã root. Không có cách nào thì báo
  “phải cài bằng máy tính”. Cài xong, Android gửi `MY_PACKAGE_REPLACED` để app tự mở lại bản mới.
  Xem loa của bạn dùng được cách nào: Cài đặt → Cập nhật phần mềm → Nâng cao → Kiểm tra loa có tự cài được không.
- Đã thử trên máy ảo Android 5.1: app tự kiểm tra, tải, xác minh, cài (`pm install -r` → `Success`), tự mở lại và
  báo “Đã tự cập nhật lên bản 1.9.1”. Máy khách ADB của app đã cài được APK qua ADB thật của Android 5.1.

### Phát hành bản mới (cho người giữ mã nguồn)

1. Tăng `android:versionCode` và `android:versionName` trong `AndroidManifest.xml`, commit và `git push`.
2. Đặt `keystore.jks` (khóa ký app, **không đưa lên GitHub**) vào thư mục gốc dự án.
3. Chạy `tools/release.sh "Ghi chú thay đổi"`: build, kiểm thử, rồi đẩy `XLUC-R1-<bản>.apk` và `update.json`
   lên nhánh `ota` (chỉ cần quyền `git push`). `update.json` trỏ link APK vào đúng commit chứa nó.
   Loa tự cập nhật trong vòng 6 tiếng. File APK mới nhất luôn ở nhánh `ota` để cài bằng máy tính.

Hoặc phát hành bằng tay trên web GitHub: Releases → Draft a new release → tag `v<bản>` → tải lên `XLUC-R1.apk`
và `update.json` (có `versionCode`, `versionName`, `apk` = link tải APK của bản phát hành đó, `sha256`, `size`, `notes`)
→ Publish. Gói cài đặt của mỗi bản có sẵn 2 file này trong thư mục `phat-hanh-github`.

Mất `keystore.jks` thì loa không nhận bản mới được nữa (phải gỡ app, cài lại bằng máy tính, mất cài đặt).
Hãy cất bản sao khóa ở nơi riêng tư (USB, Google Drive cá nhân…).

---

Phiên bản trước: 1.8.1.

### Bản 1.8.1 sửa lỗi app chết khi phát YouTube (bản 1.8)

- **Nguyên nhân:** thư viện NewPipe gọi `URLEncoder.encode(String, Charset)` (Android 13 mới có). Trên Android 5.1,
  bấm phát YouTube làm app chết (`NoSuchMethodError`). Bấm lại trong vòng 1 phút thì Android không tự mở lại app,
  nên trang điều khiển cũng mất. Đã tái hiện đúng lỗi này trên máy ảo Android 5.1.
- **Sửa:** khi build, `tools/compat` sửa thư viện để gọi hàm thay thế (`src-compat/.../Jdk.java`). `tools/apicheck.py`
  dịch ngược dex, so với Android 5.1 và dừng build nếu còn chỗ nào gọi hàm thiếu.
- **YouTube cần TLS mới:** kèm Conscrypt 2.5.2 (cùng bản và cùng file `.so` với R1BOX). Với TLS cũ của Android 5.1,
  YouTube đòi "xác minh không phải robot" cả 3/3 lần thử. Có Conscrypt thì 2 lần đầu lấy được link âm thanh
  (máy ảo 5.1). Sau rất nhiều lần gọi liền, máy chủ thử nghiệm (mạng trung tâm dữ liệu) bị chặn theo đợt; mạng gia đình
  thường không bị như vậy, nhưng chưa thử được trên loa thật.
- **Trình phát Android 5.1 không mở được M4A chia đoạn** (định dạng YouTube trả về). Cổng chuyển tiếp giờ tự đổi
  sang luồng AAC ADTS (`Adts.java`, chỉ ghép khung, không giải mã). Đã thử trên máy ảo: trước không phát, giờ phát được.
- **Chống chết:** mọi việc của thư viện YouTube chạy ở luồng riêng (stack 32 MB, giới hạn 60 giây, đổi mọi lỗi thành lỗi
  thường). Lỗi ở luồng phụ không làm tắt app. Lỗi ở luồng chính thì app tự mở lại sau 3 giây, và lỗi được ghi vào Nhật ký
  ở lần chạy sau. Kết nối chuyển tiếp nhạc chạy ở nhóm luồng riêng, không chiếm luồng của trang điều khiển. Bật `largeHeap`.
- **Tự kiểm tra YouTube ngay trên loa** (in từng bước: mã hóa link, giải mã của Rhino, tìm bài, lấy link):

```bash
adb shell "CLASSPATH=/data/app/vn.r1.troly-1/base.apk app_process -Djava.library.path=/data/app/vn.r1.troly-1/lib/arm:/vendor/lib:/system/lib /system/bin vn.r1.troly.SelfTest"
```

  (Tên thư mục có thể là `vn.r1.troly-2`: xem bằng `adb shell pm path vn.r1.troly`.) Hai bước "giải mã chữ ký" và
  "giải mã tham số n" hiện lỗi giống hệt khi chạy trên máy tính (NewPipe 0.27.2 chưa theo kịp mã YouTube). Link âm thanh
  YouTube trả về (ứng dụng VISIONOS) không cần hai bước này.
Có 2 chế độ:

- **Xiaozhi (mặc định, miễn phí):** loa nói chuyện với máy chủ xiaozhi.me (dự án mã nguồn mở xiaozhi-esp32).
  Không cần khóa API. Máy chủ lo nhận dạng giọng nói, AI và giọng đọc.
- **AI miễn phí khác:** nói → Whisper (Groq) → Groq / Google Gemini / OpenRouter → đọc tiếng Việt.
  Cần khóa miễn phí; dùng Groq thì **một khóa Groq** là đủ cho cả nghe lẫn trả lời.
- **Claude (trả phí):** nói → Whisper (Groq) → Claude → đọc tiếng Việt. Cần khóa API.

## Cài đặt (trên máy tính có `adb`, cùng mạng WiFi với loa)

```bash
adb connect <IP-loa>:5555
adb install -r R1TroLy.apk
adb shell am start -n vn.r1.troly/.MainActivity
```

Lệnh cuối bắt buộc chạy 1 lần sau khi cài: Android không cho app tự chạy khi khởi động nếu chưa từng được mở.
Từ lần bật loa sau, app tự chạy.

Trợ lý gốc của Phicomm có thể tranh mic: tắt bằng `tools/windows/tat-tro-ly-goc.bat` (chạy lại file để bật lại).

## Kích hoạt chế độ Xiaozhi

1. Sau khi cài và mở app, loa sẽ đọc một **mã kích hoạt 6 số** (mã cũng hiện trên trang web `http://<IP-loa>:8080`).
2. Vào **xiaozhi.me** trên điện thoại, đăng nhập, chọn thêm thiết bị và nhập mã đó.
3. Loa báo "Kích hoạt thành công". Bấm **🎤 Nghe** trên web rồi nói.
   Trong một phiên, trợ lý trả lời xong sẽ tự nghe tiếp; im lặng 8 giây thì kết thúc.
4. Tính cách, giọng đọc, ngôn ngữ (chọn tiếng Việt) chỉnh trên trang xiaozhi.me.
5. Gõ câu hỏi ở ô "Hoặc gõ câu hỏi": máy chủ Xiaozhi chính thức không nhận chữ, nên loa đọc câu đó thành giọng nói
   (Google TTS) rồi gửi lên như khi bạn nói. Mất thêm vài giây; cần loa vào được Google.

Dùng máy chủ Xiaozhi tự dựng (ví dụ xiaozhi-esp32-server): đổi "Máy chủ Xiaozhi (địa chỉ OTA)" trong Cài đặt.

## Cấu hình chế độ AI miễn phí khác

Trang web → Cài đặt → bấm một nút **Groq**, **Google Gemini** hoặc **OpenRouter**:

| Dịch vụ | Lấy khóa | Ghi chú |
|---|---|---|
| Groq | console.groq.com | Nhập vào ô "Khóa API nhận dạng giọng nói" là đủ, ô khóa AI để trống |
| Google Gemini | aistudio.google.com | Gói miễn phí có thể dùng dữ liệu để cải thiện sản phẩm |
| OpenRouter | openrouter.ai | Chỉ dùng model đuôi ":free", khoảng 50 lượt/ngày nếu chưa nạp tiền |

Ô **Model** để trống thì loa tự lấy danh sách model của dịch vụ và chọn model phù hợp
(nếu model bị gỡ, loa tự chọn lại). Bấm "Lấy danh sách model" để tự chọn model khác.
Vẫn cần khóa Groq ở mục nhận dạng giọng nói để loa nghe được.

## Cấu hình chế độ Claude

Mở `http://<IP-loa>:8080` → mục **Cài đặt** → chọn chế độ Claude:

| Mục | Lấy ở đâu |
|---|---|
| Khóa API Claude | console.anthropic.com → API Keys |
| Khóa API nhận dạng giọng nói | console.groq.com (có gói miễn phí) — hoặc đổi địa chỉ sang OpenAI |

Sau đó vào **Kiểm tra mic** → “Ghi 3 giây rồi phát lại” để chắc mic hoạt động.
Nếu không nghe thấy gì: đổi “Nguồn mic” sang 6 hoặc 7, “Tần số mẫu” sang 48000 rồi thử lại.

## Từ đánh thức, nút trên đầu loa, đèn LED

- **“Loa ơi” ngay trên loa** (Cài đặt → Từ đánh thức → Cách nhận: Ngay trên loa): dùng Vosk với mô hình tiếng Việt
  (~32 MB, tự tải lần đầu), không cần mạng hay khóa API. Nói “loa ơi”, đợi tiếng bíp rồi nói lệnh.
  Thử với mô hình thật: nói riêng “loa ơi”/“ơi loa” nhận đúng 9/9; 24 câu thường không bị nhận nhầm.
- **Nhờ máy chủ Xiaozhi** (Cách nhận: Máy chủ Xiaozhi, chỉ ở chế độ Xiaozhi): mỗi câu nghe được gửi lên máy chủ Xiaozhi;
  câu không có “loa ơi” bị hủy ngay. Nói liền “loa ơi bật nhạc” cũng được. Không cần tải mô hình.
- **Nút trên đầu loa** (mã phím `KEYCODE_PHICOMM_OK` = 275): bấm để nói, bấm lần nữa để dừng, đang phát nhạc thì tắt nhạc.
  App mở màn hình của nó khi bật loa và giữ ở trên cùng (Cài đặt → Giữ app ở trên cùng) để nhận được phím.
- **Đèn LED** qua dịch vụ hệ thống `msgcenter` (không cần root): hiệu ứng theo trạng thái chờ / nghe / nghĩ / nói / phát nhạc,
  chọn và thử ở Cài đặt → Đèn LED. Màu: 500 đỏ, 501 xanh lá, 502 xanh dương, 252 cam, 253 tím, 255 xanh ngọc,
  202 trắng nhịp thở, 503 viền mờ, 504 tắt đèn màu, 505 tắt hết. Tắt tính năng đèn thì loa gửi 505.
  Cách gọi tham khảo dự án db-robot-phincomR1 (Apache 2.0).
- **Tên trong mạng** `xluc-r1.local` (mDNS, đổi ở Cài đặt → Tên loa trong mạng). Một số điện thoại Android chưa mở được tên .local.

## Cách dùng

- Bấm **🎤 Nghe** trên web rồi nói sau tiếng bíp.
- Bật **Từ đánh thức** để gọi “loa ơi” mà không cần bấm (3 cách nhận, xem mục trên).
- Lệnh xử lý ngay trên loa (chỉ nhận câu ngắn, phân biệt dấu nên “nhớ lại” không bị hiểu là “nhỏ lại”):
  “dừng”, “to lên”, “nhỏ lại”, “âm lượng 50”, “mở nhạc”, “mở bài …”, “bài tiếp theo”, “mở đài …”, “cuộc trò chuyện mới”.
- Nếu cổng 8080 bị app khác chiếm, trang điều khiển tự chuyển sang 8081 / 8088 / 8090 (xem trong nhật ký hoặc thử lần lượt).
- Câu khác gửi cho trợ lý đang chọn (Xiaozhi, AI miễn phí hoặc Claude).

## Phát nhạc (YouTube, NhacCuaTui, Zing MP3, radio…)

Trên trang điều khiển, mục **Nhạc**: gõ tên bài hát, dán link, hoặc gõ `radio: tên đài` (hoặc bấm nút VOV / VOH).
Hoặc nói: “mở bài Lạc trôi”, “mở đài VOV giao thông”, “bài tiếp theo”, “dừng”. Link playlist / album phát lần lượt từng bài.

| Nguồn | Chỉ có loa | Có máy chủ nhạc trên máy tính |
|---|---|---|
| **Tên bài hát** | ✅ tìm trên YouTube (10 bài), YouTube chặn thì tìm NhacCuaTui | ✅ |
| **Link YouTube**, playlist YouTube | ✅ | ✅ |
| **Link NhacCuaTui** (bài, playlist; trừ bài VIP) | ✅ | ✅ (máy tính lỗi thì loa tự lấy) |
| **Radio** VOV1/2/3/5, VOV Giao thông HN / HCM (có sẵn), VOH và đài khác qua Radio Browser | ✅ | ✅ |
| Link file nhạc trực tiếp (.mp3, .aac, .m3u8, radio stream) | ✅ | ✅ |
| **Link Zing MP3** | ⚠️ lấy tên bài trong link rồi tìm trên YouTube | ✅ đúng bài (bài VIP: tìm bản miễn phí cùng tên) |
| Link SoundCloud, Mixcloud, Bandcamp, Audiomack… | ❌ | ✅ |
| Spotify | ❌ | ❌ |

**YouTube ngay trên loa** dùng thư viện NewPipe Extractor (giống app NewPipe): loa tự tìm bài, tự lấy link âm thanh,
rồi phát qua một cổng chuyển tiếp nội bộ (`127.0.0.1/relay/…`, tải từng đoạn 1 MB) để Android 5.1 phát được ổn định.
Đã thử với YouTube thật (12/2026): tìm “lạc trôi” và lấy được link âm thanh trong khoảng 3,7 giây. Gọi nhiều lần liền từ máy chủ
đám mây thì YouTube chặn tạm (“Sign in to confirm you're not a bot”); khi đó loa báo “YouTube tạm chặn mạng này” và tự tìm trên
NhacCuaTui. Mạng gia đình ít bị chặn hơn, nhưng chưa thử được trên loa thật.

**NhacCuaTui** dùng API công khai của ứng dụng (`graph.nhaccuatui.com`). Máy chủ này có vẻ chỉ trả lời từ mạng Việt Nam:
từ máy build ở nước ngoài bị ngắt kết nối nên chưa thử được thật.

Thư viện NewPipe Extractor dùng giấy phép **GPLv3**: chia sẻ file APK cho người khác thì phải kèm mã nguồn.

### Máy chủ nhạc trên máy tính (cho Zing MP3, SoundCloud, hoặc khi YouTube chặn mạng nhà)

Chương trình nhỏ `tools/r1-music-server.py` chạy trên máy tính cùng mạng WiFi, dùng **yt-dlp** để lấy âm thanh rồi chuyển cho loa.
Máy tính phải bật khi muốn nghe.

**Windows:** cài Python từ python.org (tick “Add Python to PATH”), để `r1-music-server.py` và `chay-may-chu-nhac.bat` cùng thư mục,
rồi bấm đúp file `.bat` (tự cài yt-dlp, Deno, ffmpeg; lần đầu cài xong thì đóng cửa sổ và bấm lại).

**Mac / Linux:** cài Deno (deno.com) và ffmpeg, rồi:

```bash
pip install -U "yt-dlp[default]"
```

```bash
python3 tools/r1-music-server.py
```

Cửa sổ hiện địa chỉ, ví dụ `http://192.168.1.10:8765` → nhập vào trang điều khiển của loa: Cài đặt → **Máy chủ nhạc** → Lưu.
Đã nhập thì loa gửi mọi bài qua máy tính trước; máy tính tắt hoặc lỗi thì loa tự lấy nhạc ngay trên loa.

- **ffmpeg nên có**: SoundCloud chỉ còn phát dạng HLS; có ffmpeg thì máy chủ chuyển thành luồng AAC mà Android 5.1 chắc chắn phát được.
- **YouTube đòi đăng nhập** (“Sign in to confirm you're not a bot”): chạy kèm cookie của trình duyệt đã đăng nhập YouTube:

```bash
python3 tools/r1-music-server.py --cookies-from-browser chrome
```

  (hoặc `edge`, `firefox`; hoặc để file `cookies.txt` cạnh file .py). Trên Windows, sửa dòng cuối file .bat như hướng dẫn trong file.
- Không nghe được nữa sau một thời gian: cập nhật yt-dlp (bấm lại file .bat, hoặc chạy lại lệnh pip).

Chỉ dùng để nghe cá nhân; hãy tuân thủ điều khoản của các nền tảng nhạc.

## API cho Home Assistant / Phím tắt điện thoại

```
POST /api/say     {"text": "Đã đến giờ uống thuốc"}   # loa đọc
POST /api/ask     {"text": "..."}                      # hỏi Claude, trả về {"answer": ...}
POST /api/listen                                       # bắt đầu nghe
POST /api/play    {"url": "http://...mp3"}
POST /api/stop
POST /api/volume  {"percent": 60}
GET  /api/status   GET /api/log
```

Ví dụ Home Assistant `configuration.yaml`:

```yaml
rest_command:
  loa_noi:
    url: "http://<IP-loa>:8080/api/say"
    method: POST
    content_type: "application/json"
    payload: '{"text": "{{ text }}"}'
```

## Build lại từ mã nguồn (Ubuntu)

```bash
sudo apt install openjdk-17-jdk android-sdk-platform-23 aapt zipalign apksigner python3 curl unzip zip
```

```bash
./build.sh
```

`build.sh` tự tải 2 file `android.jar` của Android SDK (`tools/fetch-sdk.sh`, từ dl.google.com, có kiểm tra SHA-256) nếu
chưa có. Khóa ký: nếu chưa có `keystore.jks`, `build.sh` tạo khóa mới — bản build đó không cập nhật đè được lên loa đang
chạy bản ký bằng khóa cũ.

`build.sh` dùng D8/L8 (`tools/android/r8.jar`) với core library desugaring (`desugar_jdk_libs` 2.1.5) để chạy được
NewPipe Extractor trên Android 5.1, và `tools/android/android-34.jar` làm thư viện tham chiếu. Sau đó nó sửa các lời gọi hàm
Android 5.1 không có (`tools/compat`, cần ASM trong `tools/asm`), kiểm tra lại bằng `tools/apicheck.py`
(R8 TraceReferences + baksmali, so với `tools/android/android-22.jar`), và chép thêm tài nguyên của Rhino và OkHttp.
`TEST_X86=1 APK_OUT=build/test-x86.apk ./build.sh` tạo bản cài được lên máy ảo Android 5.1 x86 (Conscrypt bản x86,
không có Vosk).

Chạy kiểm thử phần logic (nhận lệnh, từ đánh thức, VOV, NhacCuaTui, cổng chuyển tiếp, đổi M4A sang AAC, mDNS, WAV,
link nhạc, tự cập nhật, gói tin ADB — 149 bài): `./test.sh`

Chạy thử toàn bộ app trên máy tính (Robolectric, thư viện Android thật) với máy chủ giả cho Xiaozhi, Claude,
AI miễn phí, Piped, máy chủ nhạc, NhacCuaTui, cổng chuyển tiếp, đổi M4A sang AAC, thư viện YouTube ném lỗi,
từ đánh thức qua Xiaozhi — 19 kịch bản: `cd robotest && mvn -q test -Dtest=AppIT`
(lần đầu chạy `robotest/fetch-deps.sh` và để Maven tải thư viện; xem `robotest/pom.xml`).
Thử với máy chủ thật (Xiaozhi, radio, máy chủ nhạc, Piped): `mvn -q test -Dtest=RealNetIT -Dr1.live=true`.

Sửa giao diện trong `web/index.html` (tự nhúng vào `Ui.java` khi build).
Thư viện trong `libs/`: Concentus 1.0.2 (Opus thuần Java), OkHttp 3.12.13, Okio 1.17.2, Vosk 0.3.75 + JNA 5.13.0,
NewPipe Extractor 0.27.2 (GPLv3, JitPack) cùng nanojson, jsoup, protobuf-javalite, rhino, kotlin-stdlib;
Conscrypt 2.5.2 (Apache 2.0, Maven Central) cho TLS 1.3.

## Giấy phép

GPLv3 (xem `LICENSE`), vì app dùng NewPipe Extractor (GPLv3). Thư viện khác: OkHttp, Okio, Conscrypt, Vosk, JNA
(Apache 2.0 / LGPL), Concentus (BSD), Rhino (MPL 2.0), jsoup (MIT), protobuf (BSD), Kotlin (Apache 2.0).
Phần truyền từ YouTube theo cách làm của yt-cast-receiver (MIT, Patrick Kan).
Mã hiệu ứng đèn LED và cách gọi `msgcenter` tham khảo dự án db-robot-phincomR1 (Apache 2.0).

## Lưu ý

- Chế độ Xiaozhi gửi giọng nói tới máy chủ Xiaozhi (đặt ở Trung Quốc). Máy chủ miễn phí, điều khoản có thể thay đổi.
- App nhúng sẵn các chứng chỉ gốc mới (thư mục `certs/`) vì Android 5.1 có kho chứng chỉ cũ.

- Trang web không có mật khẩu: ai cùng mạng WiFi cũng mở được. Khóa API được che khi hiển thị.
- Giọng đọc mặc định dùng Google Translate TTS (miễn phí, không chính thức, có thể bị giới hạn).
  Có thể chuyển sang TTS cài trên loa nếu đã cài engine tiếng Việt.
- Claude tính phí theo token; tìm kiếm web tính thêm theo lượt. Đổi model hoặc effort trong Cài đặt nếu muốn.
