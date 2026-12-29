"""Bản thu dùng trong app: mỗi tiếng là vài lớp chồng nhau (nền lặp độ dài khác nhau cho khỏi nghe ra vòng, và tiếng lẻ đặt ở chỗ định trước).
nen  = (file, từ giây, tới giây, dB, tốc độ, lọc (thấp, cao) Hz)       lặp liền cho đầy bản
diem = (file, đặt ở giây, dB, tốc độ, lọc)                              phát một lần
muc  = mức RMS chung (dB), bằng cỡ tiếng tự tạo cũ để bộ trộn người dùng đã lưu không đổi độ to."""
NGUON = {
    'rain': dict(dai=84, muc=-21, nen=[('Mid-Rain-On-Canopy.ogg', 1, 26, 0, 1, (150, 15000)), ('Mid-Rain-Steady-Close.ogg', 9, 19, -17, 1, (200, 15000)), ('Rain-Window.ogg', 2, 80, -14, 1, (400, 12000))]),
    'roof': dict(dai=78, muc=-22, nen=[('Rain-Window.ogg', 2, 80, 0, 1, (120, 12000)), ('Mid-Rain-Indoor-Cabin-Roof.ogg', 0, 16, 8, 1, (90, 9000)), ('Mid-Rain-Steady-Close.ogg', 0, 32, -8, 1, (300, 15000))]),
    'thunder': dict(dai=132, muc=-21, nen=[('Mid-Rain-On-Canopy.ogg', 1, 26, 0, .8, (150, 2500))], diem=[('Thunder-Distant-Rumble.ogg', 3, 19, 1, (30, 1800)), ('Bed-Storm-Rain-Thunder.ogg', 46, 18, .92, (30, 1500)), ('Thunder-Mid-Crack-Rumble.ogg', 80, 15, .8, (30, 700)), ('Thunder-Distant-Rumble.ogg', 97, 17, .88, (30, 1400))]),
    'storm': dict(dai=96, muc=-20.5, nen=[('Mid-Rain-Steady-Close.ogg', 0, 32, 0, 1, (80, 15000)), ('Wind-Gust-Corridor.ogg', 2, 15.5, -5, .8, (60, 9000)), ('Rain-Window.ogg', 2, 80, -2, 1, (150, 12000))], diem=[('Thunder-Mid-Crack-Rumble.ogg', 14, 5, .9, (30, 7000)), ('Thunder-Distant-Rumble.ogg', 50, 5, 1, (30, 3000))]),
    'wind': dict(dai=80, muc=-23, nen=[('Wind-Gust-Corridor.ogg', 2, 15.5, 0, .72, (50, 7000)), ('Wind-Gust-Corridor.ogg', 3, 15, -5, .55, (50, 5000)), ('Bed-Wind.ogg', 4, 30, -15, .6, (200, 4000))]),
    'drip': dict(dai=61, muc=-30, vang=1.6, nen=[('Detail-Drip.ogg', 1.6, 11.8, 0, .62, (300, 12000)), ('Detail-Drip.ogg', 2.4, 10.2, -13, .47, (300, 6000))]),
    'fire': dict(dai=75, muc=-25, nen=[('Detail-Fire-Crackles.ogg', .5, 26.5, 0, 1, (60, 15500)), ('Detail-Fire-Crackles.ogg', 3, 25, -3, .84, (60, 15500))]),
    'waves': dict(dai=104, muc=-22, nen=[('Pebble-Beach.ogg', 13, 39.5, 0, .82, (110, 13000)), ('Pebble-Beach.ogg', 17, 38.5, -4, .6, (90, 7000))]),
    'stream': dict(dai=80, muc=-24, nen=[('Bed-Stream.ogg', .5, 29.5, 0, 1, (120, 15500)), ('Bed-Stream.ogg', 4, 27, -5, .86, (120, 15500))]),
    'cricket': dict(dai=56, muc=-29.5, nen=[('Bed-Crickets-Night.ogg', 2, 60, 0, 1, (200, 15500))]),
    'birds': dict(dai=82, muc=-28, nen=[('Bed-Forest-Birds-Wind.ogg', .5, 29.5, 0, 1, (500, 15500)), ('Bed-Forest-Birds-Wind.ogg', 6, 29, -3, .93, (900, 15500))]),
    'train': dict(dai=47, muc=-21.5, nen=[('Mid-Train-Rumble-Loop.ogg', 0, 51, 0, 1, (40, 6000))]),
    'clock': dict(dai=35.3, muc=-36, nen=[('Detail-Clock-Ticking.ogg', 0, 5.88, 0, 1, (150, 15500))], noi=.05),
}
