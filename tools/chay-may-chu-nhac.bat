@echo off
chcp 65001 >nul
title May chu nhac R1
echo Dang cap nhat yt-dlp (lan dau se lau hon)...
python -m pip install -q -U "yt-dlp[default]"
if errorlevel 1 (
  echo Khong tim thay Python. Hay cai Python tu python.org va tick "Add Python to PATH".
  pause
  exit /b
)
set VUACAI=0
where deno >nul 2>nul || (
  echo Chua co Deno - yt-dlp can Deno de doc YouTube. Dang cai...
  winget install --silent --accept-source-agreements --accept-package-agreements DenoLand.Deno
  set VUACAI=1
)
where ffmpeg >nul 2>nul || (
  echo Chua co ffmpeg - can de phat nhac SoundCloud tren loa. Dang cai...
  winget install --silent --accept-source-agreements --accept-package-agreements Gyan.FFmpeg
  set VUACAI=1
)
if "%VUACAI%"=="1" (
  echo.
  echo Da cai xong. Hay DONG cua so nay roi bam lai file nay de chay.
  pause
  exit /b
)
rem Neu YouTube doi dang nhap: them  --cookies-from-browser chrome  vao cuoi dong duoi (hoac edge / firefox)
python "%~dp0r1-music-server.py"
pause
