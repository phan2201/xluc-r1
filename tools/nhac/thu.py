#!/usr/bin/env python3
"""Bản thu thiên nhiên thật -> tn1/<mã>.xad cho Tapes.java (ADPCM 4 bit, mono 32 kHz, nối vòng liền).
Dùng: python3 thu.py <thư mục file gốc> <thư mục ra> [Tapes.java]
Cần: ffmpeg, numpy, scipy. File gốc và giấy phép: bảng NGUON bên dưới (Wikimedia Commons)."""
import hashlib, os, re, struct, subprocess, sys
import numpy as np
from scipy import signal
R = 32000
from nguon import NGUON
STEP = [7,8,9,10,11,12,13,14,16,17,19,21,23,25,28,31,34,37,41,45,50,55,60,66,73,80,88,97,107,118,130,143,157,173,190,209,230,253,279,307,337,371,408,449,494,544,598,658,724,796,876,963,1060,1166,1282,1411,1552,1707,1878,2066,2272,2499,2749,3024,3327,3660,4026,4428,4871,5358,5894,6484,7132,7845,8630,9493,10442,11487,12635,13899,15289,16818,18500,20350,22385,24623,27086,29794,32767]
MOVE = [-1, -1, -1, -1, 2, 4, 6, 8]

def load(p, t0=0, t1=None, speed=1.0, band=(60, 15000)):
    b = subprocess.run(['ffmpeg', '-v', 'error', '-i', p, '-ac', '1', '-af', f'asetrate={{r}},aresample={R}:resampler=swr:filter_size=64'.format(r=int(rate(p) * speed)), '-f', 'f32le', '-'], capture_output=True, check=True).stdout
    x = np.frombuffer(b, np.float32).astype(np.float64)
    x = x[int(t0 / speed * R):int(t1 / speed * R) if t1 else None]
    return signal.sosfiltfilt(signal.butter(2, [band[0], min(band[1], R / 2 - 100)], 'band', fs=R, output='sos'), x - x.mean())

def rate(p): return int(subprocess.run(['ffprobe', '-v', 'error', '-select_streams', 'a', '-show_entries', 'stream=sample_rate', '-of', 'csv=p=0', p], capture_output=True, text=True).stdout)

def rms(x): return np.sqrt(np.mean(x ** 2)) + 1e-12

def fill(x, n, fade=2.0):
    """Lặp x cho đủ n mẫu, chỗ nối trộn chồng công suất đều."""
    f = min(int(fade * R), len(x) // 3); w = np.linspace(0, np.pi / 2, f); y = np.zeros(n + len(x)); at = 0; first = True
    while at < n:
        z = x.copy()
        if not first: z[:f] *= np.sin(w)
        z[-f:] *= np.cos(w)
        y[at:at + len(z)] += z; at += len(z) - f; first = False
    return y[:n]

def level(x, db):
    x = x * 10 ** (db / 20) / rms(x)
    a = np.abs(x); k = .55                                        # đỉnh cao quá thì ép mềm, không cắt cụt
    return np.where(a > k, np.sign(x) * (k + (.93 - k) * np.tanh((a - k) / (.93 - k))), x)

def loop(x, fade):
    """Trộn đoạn cuối chồng lên đoạn đầu rồi xoay tới chỗ tín hiệu đi qua 0."""
    f = int(fade * R); n = len(x) - f; w = np.linspace(0, np.pi / 2, f)
    y = x[:n].copy(); y[:f] = x[:f] * np.sin(w) + x[n:] * np.cos(w)
    z = np.where((y[:-1] <= 0) & (y[1:] > 0))[0]
    q = z[np.argmin(np.abs(y[z]) + np.abs(y[z + 1]))] if len(z) else 0      # vào vòng ở chỗ êm nhất
    return np.roll(y, -q)

def build(src, v):
    noi = v.get('noi', 4); n = int((v['dai'] + noi) * R); y = np.zeros(n)
    for f, a, b, db, sp, band in v.get('nen', []):
        x = load(os.path.join(src, f), a, b, sp, band); y += fill(x / rms(x) * 10 ** (db / 20), n, 2 if noi > 1 else noi)
    for f, at, db, sp, band in v.get('diem', []):
        x = load(os.path.join(src, f), 0, None, sp, band); e = int(1.5 * R); w = np.linspace(0, 1, e); x[:e] *= w; x[-e:] *= w[::-1]
        x = x / np.max(np.abs(x)) * 10 ** (db / 20) * (9 if v.get('nen') else 1); i = int(at * R); m = min(len(x), n - i); y[i:i + m] += x[:m]
    if v.get('vang'):                                              # vang trong hang
        r = np.random.default_rng(7); t = np.arange(int(2.5 * R)) / R; h = r.standard_normal(len(t)) * np.exp(-t * 6.9 / v['vang']); h = signal.sosfilt(signal.butter(2, 3500, fs=R, output='sos'), h)
        w = signal.fftconvolve(y, h)[:n]; y = y + w / rms(w) * rms(y) * .7
    return loop(level(y, v['muc']), noi)

def adpcm(p):
    o = bytearray((len(p) + 1) // 2); pred = idx = 0
    for i, v in enumerate(p.tolist()):
        s = STEP[idx]; d = v - pred; c = 0
        if d < 0: c = 8; d = -d
        e = s >> 3
        if d >= s: c |= 4; d -= s; e += s
        if d >= s >> 1: c |= 2; d -= s >> 1; e += s >> 1
        if d >= s >> 2: c |= 1; e += s >> 2
        pred = max(-32768, min(32767, pred - e if c & 8 else pred + e))
        idx = max(0, min(88, idx + MOVE[c & 7]))
        o[i >> 1] |= c << ((i & 1) << 2)
    return bytes(o)

if __name__ == '__main__':
    src, out = sys.argv[1], sys.argv[2]; os.makedirs(out, exist_ok=True); sha = {}
    for k, v in NGUON.items():
        if len(sys.argv) > 4 and k not in sys.argv[4].split(','): sha[k] = hashlib.sha256(open(f'{out}/{k}.xad', 'rb').read()).hexdigest(); continue
        x = build(src, v)
        p = np.clip(np.round(x * 32768), -32768, 32767).astype(np.int32)
        b = b'XAD1' + struct.pack('>i', len(p)) + adpcm(p)
        open(f'{out}/{k}.xad', 'wb').write(b); sha[k] = hashlib.sha256(b).hexdigest()
        print(k, round(len(p) / R, 1), 'giây', len(b) // 1024, 'KB', flush=True)
    if len(sys.argv) > 3:
        s = open(sys.argv[3], encoding='utf-8').read()
        t = ''.join(f'        SHA.put("{k}", "{h}");\n' for k, h in sorted(sha.items()))
        s = re.sub(r'(// TAPES-BEGIN.*?\n).*?(        // TAPES-END)', lambda m: m[1] + t + m[2], s, flags=re.S)
        open(sys.argv[3], 'w', encoding='utf-8').write(s)
