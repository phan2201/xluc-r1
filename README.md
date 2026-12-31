# Giọng đọc tạo ngay trên loa (đang đo thử)

Loa chỉ tải thư mục `v1/` khi người dùng bấm “Đo thử” trong Cài đặt → Âm báo & giọng đọc. Đổi file thì dùng thư mục mới.

`v1/doc` (ARMv7, liên kết tĩnh) dựng bằng `tools/vivut/build.sh` ở nhánh main, gồm:

| Phần | Nguồn | Giấy phép |
|---|---|---|
| Mô hình, giọng, phần xử lý chữ | [ViVút](https://github.com/toantranct/vivut-tts), commit 5e29044, giữ nguyên dữ liệu; phần tính nặng viết lại bằng C cho chip của loa | Apache 2.0 (`LICENSE-vivut`, `NOTICE-vivut`) |
| Bộ chạy JavaScript | [QuickJS-ng](https://github.com/quickjs-ng/quickjs), commit 56499f4, sửa một dòng trong libregexp.c | MIT (`LICENSE-quickjs`) |
| `doc.c`, `nhan.h`, `ma.js`, `truoc.js` | `tools/vivut` | GPLv3 |
| Thư viện C | glibc | LGPL |
