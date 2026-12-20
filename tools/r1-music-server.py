#!/usr/bin/env python3
"""
Máy chủ nhạc cho R1 Trợ Lý.
Lấy âm thanh từ YouTube, Zing MP3, SoundCloud, Mixcloud, Bandcamp, Audiomack, Audius, Jamendo...
(mọi trang yt-dlp hỗ trợ) rồi chuyển tiếp cho loa qua mạng nội bộ.

Gõ tên bài: tìm trên YouTube, không được thì tìm trên SoundCloud.
Link YouTube bị chặn / bài Zing VIP: lấy tên bài rồi tìm ở nguồn miễn phí khác.

Cài (một lần):   pip install -U "yt-dlp[default]"
                 + Deno (yt-dlp cần để đọc YouTube): https://deno.com
                 + ffmpeg (nên có, để phát nhạc SoundCloud mượt): https://ffmpeg.org
Chạy:            python r1-music-server.py
                 python r1-music-server.py --cookies-from-browser chrome   (nếu YouTube đòi đăng nhập)
                 (hoặc để file cookies.txt cạnh file này)
Trên loa:        Cài đặt → "Máy chủ nhạc" = http://<IP-máy-tính>:8765

Chỉ dùng cho mục đích nghe cá nhân. Hãy tuân thủ điều khoản của các nền tảng nhạc.
"""
import argparse
import hashlib
import json
import os
import re
import shutil
import socket
import subprocess
import sys
import threading
import time
import urllib.error
import urllib.parse
import urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

try:
    import yt_dlp
except ImportError:
    print('Chưa cài yt-dlp. Chạy:  pip install -U "yt-dlp[default]"')
    sys.exit(1)

ap = argparse.ArgumentParser(description="Máy chủ nhạc cho loa R1")
ap.add_argument("port", nargs="?", type=int, default=8765)
ap.add_argument("--cookies-from-browser", metavar="TRÌNH_DUYỆT",
                help="lấy cookie đăng nhập YouTube từ trình duyệt: chrome, edge, firefox, brave...")
ap.add_argument("--cookies", metavar="FILE", help="file cookies.txt (định dạng Netscape)")
ARGS = ap.parse_args()

# Ưu tiên link tải thẳng (http) để loa tua được; HLS (m3u8) dùng khi nền tảng chỉ có HLS (SoundCloud)
FMT = ("bestaudio[protocol^=http][ext=m4a]/bestaudio[protocol^=http][acodec^=mp4a]/bestaudio[protocol^=http][ext=mp3]"
       "/bestaudio[protocol^=http]/bestaudio[ext=mp3]/bestaudio/best")
TTL = 3 * 3600                      # link YouTube hết hạn sau vài giờ: lấy lại khi cần
CACHE = {}                          # key -> thông tin bài
LOCK = threading.Lock()
FFMPEG = None if os.environ.get("R1_NO_FFMPEG") else shutil.which("ffmpeg")
PROXY = os.environ.get("https_proxy") or os.environ.get("HTTPS_PROXY") or os.environ.get("http_proxy") or os.environ.get("HTTP_PROXY")
UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Safari/537.36"

BASE = {"quiet": True, "no_warnings": True, "skip_download": True, "noplaylist": True,
        "default_search": "ytsearch1", "socket_timeout": 20}
cookie_file = ARGS.cookies or os.path.join(os.path.dirname(os.path.abspath(__file__)), "cookies.txt")
if ARGS.cookies_from_browser:
    BASE["cookiesfrombrowser"] = (ARGS.cookies_from_browser,)
elif os.path.isfile(cookie_file):
    BASE["cookiefile"] = cookie_file


def flat(q):
    with yt_dlp.YoutubeDL(dict(BASE, extract_flat="in_playlist")) as y:
        return y.extract_info(q, download=False)


def extract(q):
    with yt_dlp.YoutubeDL(dict(BASE, format=FMT)) as y:
        info = y.extract_info(q, download=False)
    if info.get("_type") == "playlist":                      # kết quả tìm kiếm: lấy bài đầu
        entries = [e for e in (info.get("entries") or []) if e]
        if not entries:
            raise RuntimeError("Không tìm thấy bài nào")
        info = entries[0]
    if not info.get("url"):
        raise RuntimeError("Không lấy được link âm thanh")
    return info


def short(e):
    m = str(e).replace("ERROR: ", "")
    return m.split(". Use --cookies")[0].split("; please report")[0][:200]


def youtube_title(url):
    """Tên bài từ link YouTube qua oEmbed (vẫn dùng được khi YouTube chặn lấy âm thanh)."""
    try:
        api = "https://www.youtube.com/oembed?format=json&url=" + urllib.parse.quote(url, safe="")
        o = json.load(urllib.request.urlopen(urllib.request.Request(api, headers={"User-Agent": UA}), timeout=15))
        author = re.sub(r"\s*-\s*Topic$", "", o.get("author_name", ""))
        return (o.get("title", "") + " " + author).strip()
    except Exception:                                         # noqa: BLE001
        return None


def zing_title(url):
    path = urllib.parse.urlparse(url).path
    segs = [s for s in path.split("/") if s and not s.endswith(".html")
            and s not in ("bai-hat", "album", "playlist", "nghe-si", "video-clip", "embed")]
    return max(segs, key=len).replace("-", " ").strip() if segs else None


def full(q):
    """Lấy thông tin bài kèm link âm thanh, có phương án dự phòng."""
    try:
        return extract(q)
    except Exception as e:                                    # noqa: BLE001
        err = short(e)
        alt = None
        if "://" not in q and not q.startswith("scsearch"):
            alt = "scsearch1:" + q                            # tên bài: YouTube lỗi -> SoundCloud
        elif re.search(r"(youtube\.com|youtu\.be)/", q):
            t = youtube_title(q)
            alt = ("scsearch1:" + t) if t else None           # link YouTube bị chặn -> tìm tên bài trên SoundCloud
        elif "zingmp3.vn/" in q:
            t = zing_title(q)
            alt = t                                           # bài Zing VIP / lỗi -> tìm tên bài (YouTube rồi SoundCloud)
        if not alt:
            raise RuntimeError(err) from None
        print(f"[{err[:90]}] -> thử: {alt}")
        return full(alt)


def remember(q, info):
    key = hashlib.sha1((info.get("webpage_url") or q).encode()).hexdigest()[:16]
    proto = info.get("protocol") or ""
    acodec = info.get("acodec") or ""
    ext = info.get("ext") or "m4a"
    if "m3u8" in proto:                                       # HLS: loa nhận luồng liền mạch
        ext = "mp3" if acodec.startswith("mp3") or ext == "mp3" else ("aac" if FFMPEG else "m4a")
    with LOCK:
        CACHE[key] = {"q": info.get("webpage_url") or q, "title": info.get("title") or q, "url": info["url"],
                      "headers": dict(info.get("http_headers") or {}), "ext": ext, "proto": proto,
                      "acodec": acodec, "t": time.time()}
    return key


def resolve(q):
    entries = None
    first = q
    f = None
    try:
        f = flat(q)
    except Exception:                                         # noqa: BLE001 - để full() xử lý dự phòng
        pass
    if f and f.get("_type") == "playlist" and not str(f.get("extractor_key", "")).endswith("Search"):
        items = [e for e in (f.get("entries") or []) if e]
        entries = [{"title": e.get("title") or "", "q": e.get("url") or e.get("webpage_url") or e.get("id")}
                   for e in items][:100]
        if not entries:
            raise RuntimeError("Danh sách phát trống")
        first = entries[0]["q"]
    info = full(first)
    key = remember(first, info)
    c = CACHE[key]
    src = info.get("extractor_key") or info.get("extractor") or ""
    print(f"[nhạc] {c['title']}  ({src}{', HLS' if 'm3u8' in c['proto'] else ''})"
          + (f"  (+{len(entries) - 1} bài trong danh sách)" if entries else ""))
    return {"ok": True, "title": c["title"], "source": src, "stream": f"/stream/{key}.{c['ext']}", "entries": entries}


def fetch(url, headers, timeout=20):
    return urllib.request.urlopen(urllib.request.Request(url, headers=dict(headers)), timeout=timeout)


def hls_segments(url, headers):
    """Danh sách (init, [segment...]) của một playlist HLS (chọn luồng đầu nếu là master playlist)."""
    text = fetch(url, headers).read().decode("utf-8", "replace")
    if "#EXT-X-STREAM-INF" in text:
        lines = [l.strip() for l in text.splitlines()]
        for i, l in enumerate(lines):
            if l.startswith("#EXT-X-STREAM-INF") and i + 1 < len(lines):
                return hls_segments(urllib.parse.urljoin(url, lines[i + 1]), headers)
    init = None
    m = re.search(r'#EXT-X-MAP:.*URI="([^"]+)"', text)
    if m:
        init = urllib.parse.urljoin(url, m.group(1))
    segs = [urllib.parse.urljoin(url, l.strip()) for l in text.splitlines() if l.strip() and not l.startswith("#")]
    return init, segs


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, fmt, *args):
        pass

    def send_json(self, code, obj):
        body = json.dumps(obj, ensure_ascii=False).encode()
        self.send_response(code)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        self.handle_req(head=False)

    def do_HEAD(self):
        self.handle_req(head=True)

    def handle_req(self, head):
        u = urllib.parse.urlparse(self.path)
        if u.path == "/health":
            return self.send_json(200, {"ok": True, "yt_dlp": yt_dlp.version.__version__, "ffmpeg": bool(FFMPEG),
                                        "cookies": "cookiefile" in BASE or "cookiesfrombrowser" in BASE})
        if u.path == "/resolve":
            q = urllib.parse.parse_qs(u.query).get("q", [""])[0].strip()
            if not q:
                return self.send_json(400, {"ok": False, "error": "Thiếu q"})
            try:
                return self.send_json(200, resolve(q))
            except Exception as e:                            # noqa: BLE001 - báo lỗi về loa
                print(f"[lỗi] {q}: {short(e)}")
                return self.send_json(200, {"ok": False, "error": short(e)})
        if u.path.startswith("/stream/"):
            self.sent = False
            try:
                return self.stream(u.path[8:].split(".")[0], head)
            except (BrokenPipeError, ConnectionResetError):
                return                                        # loa ngắt kết nối (dừng / tua)
            except Exception as e:                            # noqa: BLE001
                print(f"[lỗi phát] {short(e)}")
                if not self.sent:
                    return self.send_json(502, {"ok": False, "error": "Không tải được âm thanh: " + short(e)})
                self.close_connection = True
                return
        self.send_json(404, {"ok": False, "error": "Không có đường dẫn này"})

    def begin(self, code, headers):
        self.send_response(code)
        for k, v in headers.items():
            self.send_header(k, v)
        self.end_headers()
        self.sent = True

    def stream(self, key, head):
        with LOCK:
            c = CACHE.get(key)
        if not c:
            return self.send_json(404, {"ok": False, "error": "Bài này đã hết hạn, hãy phát lại"})
        if time.time() - c["t"] > TTL:                        # link hết hạn: lấy lại
            remember(c["q"], full(c["q"]))
            with LOCK:
                c = CACHE[key]
        if "m3u8" in c["proto"]:
            return self.stream_hls(c, head)
        for attempt in range(2):
            headers = dict(c["headers"])
            if self.headers.get("Range"):
                headers["Range"] = self.headers["Range"]
            try:
                up = urllib.request.urlopen(urllib.request.Request(c["url"], headers=headers,
                                                                   method="HEAD" if head else "GET"), timeout=20)
            except urllib.error.HTTPError as e:
                if e.code in (403, 410) and attempt == 0:     # link hết hạn sớm: lấy lại một lần
                    remember(c["q"], full(c["q"]))
                    with LOCK:
                        c = CACHE[key]
                    continue
                raise RuntimeError(f"nguồn nhạc trả về {e.code}") from None
            with up:
                hs = {h: up.headers[h] for h in ("Content-Type", "Content-Length", "Content-Range", "Accept-Ranges")
                      if up.headers.get(h)}
                self.begin(up.status, hs)
                if head:
                    return
                while True:
                    chunk = up.read(64 * 1024)
                    if not chunk:
                        break
                    self.wfile.write(chunk)
            return

    def stream_hls(self, c, head):
        """Nền tảng chỉ có HLS (SoundCloud): gửi cho loa một luồng liền mạch."""
        ctype = {"mp3": "audio/mpeg", "aac": "audio/aac"}.get(c["ext"], "audio/mp4")
        self.close_connection = True
        if head:
            return self.begin(200, {"Content-Type": ctype, "Connection": "close"})
        if FFMPEG and c["ext"] in ("aac", "mp3"):
            hdr = "".join(f"{k}: {v}\r\n" for k, v in c["headers"].items())
            fmt = ["-c:a", "copy", "-f", "mp3"] if c["ext"] == "mp3" else (
                ["-c:a", "copy", "-f", "adts"] if c["acodec"].startswith("mp4a") else ["-c:a", "aac", "-b:a", "128k", "-f", "adts"])
            net = ["-http_proxy", PROXY] if PROXY else []           # máy dùng proxy: ffmpeg không tự đọc biến môi trường
            p = subprocess.Popen([FFMPEG, "-loglevel", "error"] + net + ["-headers", hdr, "-i", c["url"], "-vn", "-map", "a:0?"] + fmt + ["pipe:1"],
                                 stdout=subprocess.PIPE, stdin=subprocess.DEVNULL)
            try:
                first = p.stdout.read(16 * 1024)
                if not first:
                    raise RuntimeError("ffmpeg không đọc được luồng HLS")
                self.begin(200, {"Content-Type": ctype, "Connection": "close"})
                self.wfile.write(first)
                while True:
                    chunk = p.stdout.read(64 * 1024)
                    if not chunk:
                        break
                    self.wfile.write(chunk)
            finally:
                p.kill()
            return
        init, segs = hls_segments(c["url"], c["headers"])     # không có ffmpeg: ghép các đoạn
        self.begin(200, {"Content-Type": ctype, "Connection": "close"})
        for s in ([init] if init else []) + segs:
            with fetch(s, c["headers"]) as r:
                while True:
                    chunk = r.read(64 * 1024)
                    if not chunk:
                        break
                    self.wfile.write(chunk)


def local_ip():
    s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    try:
        s.connect(("10.255.255.255", 1))
        return s.getsockname()[0]
    except OSError:
        return "127.0.0.1"
    finally:
        s.close()


if __name__ == "__main__":
    print(f"Máy chủ nhạc R1 đang chạy (yt-dlp {yt_dlp.version.__version__})")
    print("  ffmpeg: " + ("có" if FFMPEG else "CHƯA CÓ — nhạc SoundCloud có thể không phát được trên loa, nên cài ffmpeg"))
    print("  cookie YouTube: " + ("có" if ("cookiefile" in BASE or "cookiesfrombrowser" in BASE) else "không (chỉ cần khi YouTube đòi đăng nhập)"))
    print(f"Trên trang điều khiển của loa, mục Cài đặt → Máy chủ nhạc, nhập:  http://{local_ip()}:{ARGS.port}")
    print("Nhấn Ctrl+C để tắt.")
    ThreadingHTTPServer(("0.0.0.0", ARGS.port), Handler).serve_forever()
