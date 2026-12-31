#!/usr/bin/env python3
"""Thử doc / doc-may: thu.py <chương trình> [16] -> thời gian từng câu, file wav. Biến MAU=<thư mục wav gốc> thì so sóng tiếng."""
import subprocess, struct, sys, time, wave, os
T = ["Dạ, mình nghe đây.", "Hôm nay trời Hà Nội nắng nhẹ, nhiệt độ khoảng hai mươi lăm độ, bạn nhớ mang theo áo khoác mỏng nhé.",
     "Bây giờ là 7h30, thứ 2 ngày 25/12. Mình mở bài Lạc Trôi của Sơn Tùng M-TP cho bạn nhé."]
cmd = sys.argv[1:]
t0 = time.time(); p = subprocess.Popen(cmd, stdin=subprocess.PIPE, stdout=subprocess.PIPE)
dau = p.stdout.read(4); print('sẵn sàng' if dau == b'SAN\n' else dau + p.stdout.read(300), '%.2fs' % (time.time() - t0), flush=True)
for v in ('kim-thanh', 'mai-anh'):
    for i, t in enumerate(T):
        t1 = time.time(); p.stdin.write(f'{v}\t1\t{t}\n'.encode()); p.stdin.flush(); pcm = b''; dau = None
        while True:
            n = struct.unpack('<i', p.stdout.read(4))[0]
            if n == 0: break
            if n < 0: print('LỖI', p.stdout.read(struct.unpack('<i', p.stdout.read(4))[0]).decode()); break
            pcm += p.stdout.read(2 * n)
            if dau is None: dau = time.time() - t1
        d = time.time() - t1; L = len(pcm) / 48000
        so = ''
        if os.environ.get('MAU'):
            import numpy as np
            w = wave.open(f"{os.environ['MAU']}/{v}-{i}.wav"); a = np.frombuffer(w.readframes(w.getnframes()), '<i2').astype(float); b = np.frombuffer(pcm, '<i2').astype(float)
            m = min(len(a), len(b)); so = 'dài %d/%d, sai lệch %.1f dB' % (len(b), len(a), 10 * np.log10(((a[:m] - b[:m]) ** 2).mean() / (a[:m] ** 2).mean() + 1e-12))
        if os.environ.get('RA'):
            w = wave.open(f"{os.environ['RA']}/{v}-{i}.wav", 'wb'); w.setparams((1, 2, 24000, 0, 'NONE', '')); w.writeframes(pcm); w.close()
        print(f'{v} {i}: {L:.2f}s tiếng, {d*1000:.0f} ms, mẩu đầu {(dau or 0)*1000:.0f} ms', so, flush=True)
p.stdin.close(); p.wait()
