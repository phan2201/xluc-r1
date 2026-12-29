# Nhạc nền theo chủ đề

24 bản, tự soạn cho dự án này (riêng Giáng sinh dùng Jingle Bells 1857 và Deck the Halls dân ca xứ Wales, đều hết bản quyền).
Tiếng nhạc cụ: FluidR3 GM của Frank Wen (giấy phép MIT). Bản nhạc phát hành theo GPLv3 như cả dự án.

    apt-get install fluidsynth fluid-soundfont-gm ffmpeg && pip install numpy scipy mido pyloudnorm
    mkdir -p w wav && python3 bai2.py check                       # soát nhịp, nốt lệch hợp âm
    for t in tet moon rain fairy; do python3 bai1.py $t wav/$t.wav; done
    python3 bai2.py xmas halloween … && mv *.wav wav/
    python3 xuat.py wav v1 ../../src/vn/r1/troly/Bgm.java         # MP3 + bảng mã kiểm tra trong app

Đẩy thư mục `v1/` lên nhánh `nhac`. **Đổi nhạc thì dùng thư mục mới (`v2/`) và sửa `Bgm.BASE`**: loa bản cũ vẫn cần file cũ khớp mã kiểm tra.

## Bản thu thiên nhiên (`tn1/`)

`thu.py` trộn các bản thu CC0 theo công thức trong `nguon.py` thành file `.xad` cho `Tapes.java`; tác giả từng bản gốc ghi ở `tn1/README.md` trên nhánh `nhac`.

    python3 thu.py <thư mục file gốc> tn1 ../../src/vn/r1/troly/Tapes.java

Đổi tiếng thì dùng thư mục mới (`tn2/`) và sửa `Tapes.BASE`.
