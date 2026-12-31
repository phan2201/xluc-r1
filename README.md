# Nhận giọng nói ngay trên loa (đang đo thử)

Loa chỉ tải thư mục `v1/` khi người dùng bấm “Đo thử” trong Cài đặt → Tình trạng loa. Đổi file thì dùng thư mục mới.

| File | Nguồn | Giấy phép |
|---|---|---|
| `vi.tzf.gz` | Mô hình tiếng Việt của [TinyASR](https://github.com/dkaraush/tinyasr) (Telegram), commit c2e03f2, giữ nguyên | Apache 2.0 (`LICENSE-tinyasr`), học từ YODAS v3 (CC BY 3.0) |
| `silero_vad.onnx.gz` | [Silero VAD](https://github.com/snakers4/silero-vad), lấy từ kho TinyASR | MIT |
| `do` | Dựng từ mã TinyASR và `tools/asr/do.c` bằng `tools/asr/build.sh` (nhánh main), ARMv7 | Apache 2.0, GPLv3; liên kết tĩnh glibc (LGPL) |
| `mau0…3.pcm` | Câu mẫu đọc bằng giọng piper vais1000 | CC BY 4.0 |
