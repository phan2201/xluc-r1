@echo off
title Giong doc cho loa XLUC R1
chcp 65001 >nul
set "SELF=%~f0"
powershell -NoProfile -ExecutionPolicy Bypass -Command "$s=[IO.File]::ReadAllText($env:SELF); $a=$s.LastIndexOf('#PHAN'+'PS'); $b=$s.LastIndexOf('#PHAN'+'PY'); $PY=$s.Substring($b+8); Invoke-Expression $s.Substring($a,$b-$a)"
echo.
pause
exit /b
#PHANPS
# Lan dau: tai uv (cai Python rieng, khong dung toi Python co san) va VieNeu-TTS vao %LOCALAPPDATA%\XLUC-Giong. Muon go: xoa thu muc do.
$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'
$Loa = '@@LOA@@'
$Ban = '1'
try { [Net.ServicePointManager]::SecurityProtocol = 'Tls12' } catch { }
$D = if ($env:XLUC_DIR) { $env:XLUC_DIR } else { Join-Path $env:LOCALAPPDATA 'XLUC-Giong' }
$Win = $env:OS -eq 'Windows_NT'
New-Item -ItemType Directory -Force $D | Out-Null
$Utf = New-Object Text.UTF8Encoding $false
[IO.File]::WriteAllText((Join-Path $D 'giong.py'), $PY, $Utf)
if ($Loa) { [IO.File]::WriteAllText((Join-Path $D 'loa.txt'), $Loa, $Utf) }
$env:UV_CACHE_DIR = Join-Path $D 'tam'
$env:UV_PYTHON_INSTALL_DIR = Join-Path $D 'python'
$env:PYTHONUTF8 = '1'
$Uv = Join-Path $D $(if ($Win) { 'uv.exe' } else { 'uv' })
$Env1 = Join-Path $D 'moi-truong'
$Py = Join-Path $Env1 $(if ($Win) { 'Scripts\python.exe' } else { 'bin/python' })
$Ok = Join-Path $D 'da-cai.txt'
function Chay { & $Uv @args; if ($LASTEXITCODE -ne 0) { throw "uv $($args[0]) loi $LASTEXITCODE" } }
try {
  if (-not (Test-Path $Ok) -or [IO.File]::ReadAllText($Ok) -ne $Ban) {
    Write-Host 'Lần đầu: đang tải và cài (khoảng 300 MB, cần Internet)…'
    if (-not (Test-Path $Uv)) {
      $Zip = Join-Path $D 'uv.zip'
      Invoke-WebRequest -UseBasicParsing 'https://github.com/astral-sh/uv/releases/download/0.14.0/uv-x86_64-pc-windows-msvc.zip' -OutFile $Zip
      Expand-Archive -Force $Zip $D
      Remove-Item $Zip
      if (-not (Test-Path $Uv)) { throw 'khong thay uv.exe' }
    }
    if (-not (Test-Path $Py)) { Chay venv --python 3.12 --python-preference only-managed $Env1 }
    $Goi = 'sea-g2p==0.13.1','onnxruntime==1.32.0','numpy==2.6.0','soundfile==0.14.0','soxr==1.2.0','kaldi-native-fbank==1.24.0','tokenizers==0.23.3','huggingface-hub==2.9.0'
    if ($Win) { $Goi += 'msvc-runtime==14.51.36231' }
    Chay pip install --python $Py @Goi
    Chay pip install --python $Py --no-deps 'vieneu==3.9.2'
    Remove-Item -Recurse -Force $env:UV_CACHE_DIR -ErrorAction SilentlyContinue
    [IO.File]::WriteAllText($Ok, $Ban)
  }
  if ($Win) {
    $Minh = Join-Path $D 'giong.bat'
    if ($env:SELF -ne $Minh) { Copy-Item -Force $env:SELF $Minh }
    try {
      $L = (New-Object -ComObject WScript.Shell).CreateShortcut((Join-Path ([Environment]::GetFolderPath('Desktop')) 'Giong loa XLUC.lnk'))
      $L.TargetPath = $Minh; $L.WorkingDirectory = $D; $L.Save()
      Write-Host 'Đã có biểu tượng "Giong loa XLUC" ngoài màn hình, lần sau bấm vào đó.'
    } catch { }
  }
  & $Py (Join-Path $D 'giong.py')
} catch {
  Write-Host ''
  Write-Host ('LỖI: ' + $_.Exception.Message) -ForegroundColor Red
  Write-Host 'Kiểm tra Internet rồi mở lại. Vẫn lỗi thì chụp màn hình này.'
}
