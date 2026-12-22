@echo off
title Cap nhat XLUC R1
set "SELF=%~f0"
powershell -NoProfile -ExecutionPolicy Bypass -Command "$s=[IO.File]::ReadAllText($env:SELF); Invoke-Expression $s.Substring($s.LastIndexOf('#BAT'+'DAU'))"
echo.
pause
exit /b
#BATDAU
# Cai ban XLUC R1 moi nhat len loa tu may tinh Windows, giu nguyen cai dat tren loa. Khong can rut dien.
# Ban 2.11 va 2.12 giu ket noi ADB (Android 5.1 chi nhan MOT ket noi) nen loa khong tu cap nhat duoc.
# Cach lam: lam trang dieu khien ban ron ~2 phut -> tinh nang "tu phuc hoi" mo lai app sau 3 giay -> may tinh noi vao luc do.
$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'
try { [Net.ServicePointManager]::SecurityProtocol = 'Tls12' } catch { }
$WebPort = if ($env:XLUC_WEB) { [int]$env:XLUC_WEB } else { 8080 }
$AdbPort = if ($env:XLUC_ADBPORT) { [int]$env:XLUC_ADBPORT } else { 5555 }
$Json = if ($env:XLUC_JSON) { $env:XLUC_JSON } else { 'https://raw.githubusercontent.com/phan2201/xluc-r1/ota/update.json' }
$Tmp = [IO.Path]::GetTempPath()

function Pack([uint32]$c, [uint32]$a, [uint32]$b, [byte[]]$d) {
  $sum = [uint32]0; foreach ($x in $d) { $sum += $x }
  $m = New-Object IO.MemoryStream
  foreach ($v in @($c, $a, $b, [uint32]$d.Length, $sum, ($c -bxor [uint32]4294967295))) { $m.Write([BitConverter]::GetBytes([uint32]$v), 0, 4) }
  $m.Write($d, 0, $d.Length); return , $m.ToArray()
}
function ReadN($st, [int]$n) {
  $b = New-Object byte[] $n; $i = 0
  while ($i -lt $n) { $k = $st.Read($b, $i, $n - $i); if ($k -le 0) { throw 'dong' }; $i += $k }
  return , $b
}
function ReadMsg($st) {
  $h = ReadN $st 24; $n = [BitConverter]::ToInt32($h, 12); $d = New-Object byte[] 0
  if ($n -gt 0) { $d = ReadN $st $n }
  return @{ cmd = [BitConverter]::ToUInt32($h, 0); a0 = [BitConverter]::ToUInt32($h, 4); data = $d }
}
# Thu gianh ket noi ADB; duoc thi tat app tren loa ngay de no khong gianh lai. Tra ve $true neu xong.
function Grab($ip) {
  $c = New-Object Net.Sockets.TcpClient
  try {
    $r = $c.BeginConnect($ip, $AdbPort, $null, $null)
    if (-not $r.AsyncWaitHandle.WaitOne(700)) { return $false }
    $c.EndConnect($r); $c.NoDelay = $true
    $st = $c.GetStream(); $st.ReadTimeout = 900
    $p = Pack 0x4e584e43 0x01000000 4096 ([Text.Encoding]::ASCII.GetBytes("host::`0")); $st.Write($p, 0, $p.Length)
    if ((ReadMsg $st).cmd -ne 0x4e584e43) { return $false }
    $st.ReadTimeout = 15000
    $p = Pack 0x4e45504f 1 0 ([Text.Encoding]::ASCII.GetBytes("shell:am force-stop vn.r1.troly; echo XLUC_OK`0")); $st.Write($p, 0, $p.Length)
    $out = ''
    while ($true) {
      $m = ReadMsg $st
      if ($m.cmd -eq 0x45545257) { $out += [Text.Encoding]::ASCII.GetString($m.data); $p = Pack 0x59414b4f 1 $m.a0 (New-Object byte[] 0); $st.Write($p, 0, $p.Length); if ($out.Contains('XLUC_OK')) { return $true } }
      if ($m.cmd -eq 0x45534c43) { return $out.Contains('XLUC_OK') }
    }
  } catch { return $false } finally { $c.Close() }
}
$Busy = New-Object Collections.ArrayList
function KeepBusy($ip) {
  $line = [Text.Encoding]::ASCII.GetBytes("X-A: 1`r`n")
  foreach ($c in @($Busy)) { try { $c.GetStream().Write($line, 0, $line.Length) } catch { $c.Close(); $Busy.Remove($c) } }
  while ($Busy.Count -lt 40) {
    $c = New-Object Net.Sockets.TcpClient
    $r = $c.BeginConnect($ip, $WebPort, $null, $null)
    if (-not $r.AsyncWaitHandle.WaitOne(300) -or -not $c.Connected) { $c.Close(); break }
    try { $g = [Text.Encoding]::ASCII.GetBytes("GET / HTTP/1.1`r`n"); $c.GetStream().Write($g, 0, $g.Length); [void]$Busy.Add($c) } catch { $c.Close(); break }
  }
}
function Api($ip, $name, $body) {
  return Invoke-RestMethod -Uri "http://${ip}:$WebPort/api/$name" -Method Post -Body $body -ContentType 'application/json' -TimeoutSec 8
}

function Main {
  $ip = if ($env:XLUC_IP) { $env:XLUC_IP } else { Read-Host 'Dia chi IP cua loa (Enter = 192.168.1.3)' }
  $ip = "$ip".Trim() -replace '^https?://', '' -replace '[:/].*$', ''
  if (-not $ip) { $ip = '192.168.1.3' }

  $adb = $env:XLUC_ADB
  if (-not $adb) {
    $adb = Join-Path $Tmp 'platform-tools\adb.exe'
    if (-not (Test-Path $adb)) {
      Write-Host 'Dang tai ADB cua Google...'
      Invoke-WebRequest 'https://dl.google.com/android/repository/platform-tools-latest-windows.zip' -OutFile (Join-Path $Tmp 'pt.zip') -UseBasicParsing
      Expand-Archive (Join-Path $Tmp 'pt.zip') -DestinationPath $Tmp -Force
    }
  }
  $ErrorActionPreference = 'Continue'
  & $adb kill-server 2>&1 | Out-Null
  $ErrorActionPreference = 'Stop'

  Write-Host 'Dang tai ban XLUC R1 moi nhat...'
  $j = Invoke-RestMethod $Json
  $apk = Join-Path $Tmp 'xluc-r1.apk'
  Invoke-WebRequest $j.apk -OutFile $apk -UseBasicParsing
  if ((Get-FileHash $apk -Algorithm SHA256).Hash -ne $j.sha256) { throw 'File tai ve bi hong, hay chay lai.' }
  Write-Host ('Da tai ban ' + $j.versionName)

  $online = $true
  try {
    $u = Api $ip 'update' '{}'
    Write-Host ('Loa dang chay ban ' + $u.current)
    if ([int]$u.currentCode -ge [int]$j.versionCode) { Write-Host 'Loa da o ban moi nhat, khong can lam gi.' -ForegroundColor Green; return }
    [void](Api $ip 'config' '{"watchdog":"true"}')
  } catch { $online = $false; Write-Host "Chua mo duoc http://${ip}:$WebPort - kiem tra loa da cam dien va dung dia chi IP. May van tiep tuc thu..." -ForegroundColor Yellow }

  Write-Host ''
  Write-Host 'KHONG CAN RUT DIEN. App tren loa se tu mo lai, thuong mat 2-4 phut. Cu de cua so nay mo.' -ForegroundColor Cyan
  $t0 = Get-Date; $next = $t0; $said = $false; $ok = $false
  while (-not $ok) {
    $now = Get-Date
    if ($now -ge $next) { KeepBusy $ip; $next = $now.AddSeconds(4) }
    $ok = Grab $ip
    $sec = [int]((Get-Date) - $t0).TotalSeconds
    Write-Host -NoNewline ("`rDang cho loa... {0} giay   " -f $sec)
    if ($sec -gt 360 -and -not $said) {
      $said = $true
      Write-Host ''
      Write-Host 'Hoi lau. Bay gio hay rut dien loa, doi 5 giay roi cam lai, CU DE CUA SO NAY MO.' -ForegroundColor Yellow
    }
    if ($sec -gt 1200) { throw 'Qua 20 phut chua noi duoc loa. Hay chup man hinh nay gui lai.' }
    if (-not $ok) { Start-Sleep -Milliseconds 150 }
  }
  foreach ($c in $Busy) { $c.Close() }
  Write-Host ''
  Write-Host 'Da noi duoc loa. Dang cai, mat vai phut, DUNG RUT DIEN...' -ForegroundColor Cyan
  Start-Sleep -Seconds 2
  $t = "${ip}:$AdbPort"; $out = ''
  $ErrorActionPreference = 'Continue'
  for ($k = 1; $k -le 5; $k++) {
    & $adb disconnect $t 2>&1 | Out-Null
    & $adb connect $t 2>&1 | Out-Null
    if ("$(& $adb -s $t get-state 2>&1)".Trim() -ne 'device') { Start-Sleep -Seconds 2; continue }
    $out = (& $adb -s $t install -r $apk 2>&1 | Out-String)
    if ($out -match 'Success|Failure') { break }
    Start-Sleep -Seconds 2
  }
  & $adb -s $t shell am start -n vn.r1.troly/.MainActivity 2>&1 | Out-Null
  & $adb disconnect $t 2>&1 | Out-Null
  & $adb kill-server 2>&1 | Out-Null
  if ($out -match 'Success') { Write-Host 'XONG. Tu ban nay loa tu cap nhat duoc nhu cu.' -ForegroundColor Green }
  else { Write-Host ('CAI KHONG DUOC: ' + $out) -ForegroundColor Red; Write-Host 'Hay chup man hinh nay gui lai.' }
}
try { Main } catch { Write-Host ''; Write-Host ('LOI: ' + $_.Exception.Message) -ForegroundColor Red; Write-Host 'Hay chup man hinh nay gui lai.' }
