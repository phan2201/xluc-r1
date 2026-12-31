# Giọng đọc cho loa XLUC R1, chạy trên máy tính bằng VieNeu-TTS (https://github.com/pnnbao97/VieNeu-TTS, Apache 2.0).
# Chương trình gọi sang loa hỏi câu cần đọc, tạo giọng rồi gửi lại. Không mở cổng nào, chữ không ra khỏi mạng trong nhà.
import concurrent.futures, http.client, io, json, os, platform, socket, sys, threading, time, traceback

DIR = os.path.dirname(os.path.abspath(__file__))
os.environ.setdefault('HF_HOME', os.path.join(DIR, 'mo-hinh'))
os.environ.setdefault('HF_HUB_DISABLE_SYMLINKS_WARNING', '1')
os.environ.setdefault('HF_HUB_DISABLE_XET', '1')
CONG = (8080, 8081, 8088, 8090)
THU = 'Dạ, mình nghe đây. Hôm nay trời nắng nhẹ, bạn nhớ mang theo áo khoác mỏng nhé.'


def goi(loa, path, data=None, wait=15, raw=False):
    c = http.client.HTTPConnection(loa[0], loa[1], timeout=wait)
    try:
        if data is None: c.request('GET', path)
        else: c.request('POST', path, data if raw else json.dumps(data).encode('utf-8'),
                        {'Content-Type': 'application/octet-stream' if raw else 'application/json'})
        return json.loads(c.getresponse().read().decode('utf-8'))
    finally:
        c.close()


def la_loa(h, p, wait=1.5):
    """Đúng là loa XLUC R1 thì trả (địa chỉ, cổng)."""
    try:
        j = goi((h, p), '/api/giong', None, wait)
        return (h, p) if j.get('ok') and 'voices' in j else None
    except Exception:
        return None


def tim_loa():
    f = os.path.join(DIR, 'loa.txt')
    ds = []
    try:
        with open(f, encoding='utf-8') as x: ds = [t.strip() for t in x if t.strip()]
    except OSError: pass
    for d in ds + ['xluc-r1.local']:
        h, _, p = d.partition(':')
        for q in ([int(p)] if p else []) + list(CONG):
            r = la_loa(h, q)
            if r: break
        if r: break
    else:
        r = None
    if not r:                                                    # loa đổi địa chỉ: hỏi hết các máy trong mạng nhà
        try:
            s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM); s.connect(('192.0.2.1', 9)); ip = s.getsockname()[0]; s.close()
            goc = ip.rsplit('.', 1)[0]
            with concurrent.futures.ThreadPoolExecutor(64) as ex:
                for x in ex.map(lambda a: la_loa(*a), [('%s.%d' % (goc, i), p) for p in CONG[:2] for i in range(1, 255)]):
                    if x: r = x; break
        except OSError: pass
    if r:
        with open(f, 'w', encoding='utf-8') as x: x.write('%s:%d\n' % r)
    return r


def nap_dll():
    """Windows thiếu bộ thư viện Visual C++ thì dùng bản đi kèm (gói msvc-runtime)."""
    if os.name != 'nt': return
    import ctypes, glob
    for goc in (os.path.dirname(sys.executable), sys.prefix):
        try: os.add_dll_directory(goc)
        except OSError: continue
        for n in ('vcruntime140.dll', 'vcruntime140_1.dll', 'msvcp140.dll', 'msvcp140_1.dll'):
            for p in glob.glob(os.path.join(goc, n)):
                try: ctypes.WinDLL(p)
                except OSError: pass


def co_vnni():
    try:
        from numpy._core._multiarray_umath import __cpu_features__ as f
        return bool(f.get('AVX512VNNI'))                         # không có mà chạy int8 thì tiếng bị méo
    except Exception:
        return False


class May:
    """Mô hình đang nạp: 'turbo' = bản chính, 'nano' = bản nhẹ."""
    def __init__(self, loai):
        from vieneu import Vieneu
        self.loai = loai
        self.v = Vieneu(mode='v3nano') if loai == 'nano' else Vieneu(mode='v3turbo', backend='onnx', precision='int8' if co_vnni() else 'fp32')
        ds = [dict(id=n, desc=x.get('description', ''), nu=x.get('gender') == 'female') for n, x in self.v._preset_voices.items()]
        nam = lambda d: '· Nam ·' in d['desc']
        self.giong = sorted(ds, key=lambda d: (not d['nu'], not nam(d)))   # nữ trước, trong đó giọng miền Nam trước
        self.toc = self.do_toc()

    def tao(self, chu, ten):
        if ten not in [g['id'] for g in self.giong]: ten = self.giong[0]['id']
        return self.v.infer(chu, voice=ten, apply_watermark=False), self.v.sample_rate

    def do_toc(self):
        self.tao('Xin chào.', '')
        t = time.time(); x, sr = self.tao(THU, '')
        return (time.time() - t) * sr / max(1, len(x))            # mấy giây để làm một giây tiếng


def dong_goi(x, sr):
    import soundfile as sf
    b = io.BytesIO()
    try: sf.write(b, x, sr, format='MP3')
    except Exception:
        b = io.BytesIO(); sf.write(b, x, sr, format='WAV', subtype='PCM_16')
    return b.getvalue()


def chon(muon):
    """Tự chọn: thử bản chính, máy làm không kịp thì dùng bản nhẹ (nhớ lại cho lần sau)."""
    f = os.path.join(DIR, 'tu-chon.txt')
    if muon in ('turbo', 'nano'): return May(muon)
    try:
        with open(f) as x: nho = x.read().strip()
    except OSError: nho = ''
    if nho == 'nano': return May('nano')
    m = May('turbo')
    if m.toc > 0.75:
        print('Máy này chạy bản chính hơi chậm, chuyển sang bản nhẹ.')
        m = May('nano')
    with open(f, 'w') as x: x.write(m.loai)
    return m


def thuc(on):
    """Không cho máy tính tự ngủ trong lúc cửa sổ này mở."""
    if os.name == 'nt':
        import ctypes
        ctypes.windll.kernel32.SetThreadExecutionState(0x80000001 if on else 0x80000000)


class Bao:
    """Trong lúc nạp mô hình (có khi vài phút): báo cho loa biết máy tính vẫn đang chuẩn bị."""
    def __init__(self, loa, ten, chu): self.g = (loa, ten, chu); self.xong = threading.Event()

    def __enter__(self): threading.Thread(target=self.chay, daemon=True).start()

    def __exit__(self, *a): self.xong.set()

    def chay(self):
        while not self.xong.wait(4):
            try: goi(self.g[0], '/api/giong', {'action': 'cho', 'ready': False, 'name': self.g[1], 'note': self.g[2]}, 4)
            except Exception: pass


def main():
    nap_dll()
    ten = platform.node() or 'Máy tính'
    print('Đang tìm loa…')
    loa = tim_loa()
    while not loa:
        print('Chưa thấy loa. Loa phải bật và cùng WiFi với máy tính này, đang tìm lại…')
        time.sleep(4); loa = tim_loa()
    print('Đã thấy loa ở %s:%d' % loa)
    muon = goi(loa, '/api/giong', {'action': 'cho', 'ready': False, 'name': ten, 'note': 'đang mở giọng'}).get('want', 'auto')
    print('Đang mở giọng (lần đầu phải tải vài trăm MB, đợi vài phút)…')
    with Bao(loa, ten, 'đang mở giọng'): may = chon(muon)
    print('Xong. %s, làm 1 giây tiếng mất %.2f giây.' % ('Bản chính' if may.loai == 'turbo' else 'Bản nhẹ', may.toc))
    print('Cứ để cửa sổ này mở (thu nhỏ được). Tắt đi thì loa về giọng Google.')
    thuc(True)
    hong = 0
    while True:
        try:
            j = goi(loa, '/api/giong', {'action': 'cho', 'name': ten, 'engine': may.loai, 'voices': may.giong, 'note': '%.2f' % may.toc}, 20)
            if not j.get('ok'): raise OSError(j.get('error', 'loa từ chối'))
            if hong >= 3: print('Đã nối lại với loa.')
            hong = 0
            if j.get('want', 'auto') != muon and not j.get('job'):
                muon = j['want']
                print('Đổi bản giọng…')
                goi(loa, '/api/giong', {'action': 'cho', 'ready': False, 'name': ten, 'note': 'đang đổi giọng'})
                may = None
                with Bao(loa, ten, 'đang đổi giọng'): may = chon(muon)
                print('Xong.')
                continue
            v = j.get('job')
            if not v: continue
            t = time.time()
            try:
                x, sr = may.tao(v['text'], j.get('voice', ''))
                b = dong_goi(x, sr)
                goi(loa, '/api/giongup?id=' + v['id'], b, 20, True)
                print('%.1fs  %s' % (time.time() - t, v['text'][:90]))
            except (OSError, http.client.HTTPException): raise
            except Exception as e:
                traceback.print_exc()
                goi(loa, '/api/giong', {'action': 'loi', 'id': v['id'], 'error': str(e)[:200]})
        except (OSError, http.client.HTTPException, ValueError) as e:
            hong += 1
            if hong == 3: print('Mất nối với loa (%s), đang nối lại…' % e)
            time.sleep(min(5, hong))
            if hong % 6 == 0: loa = tim_loa() or loa


if __name__ == '__main__':
    try: main()
    except KeyboardInterrupt: pass
    finally: thuc(False)
