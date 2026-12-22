@echo off
title Dua XLUC R1 ve ban 2.10
set "SELF=%~f0"
set "XLUC_BAN=2.10"
powershell -NoProfile -ExecutionPolicy Bypass -Command "$s=[IO.File]::ReadAllText($env:SELF); Invoke-Expression $s.Substring($s.LastIndexOf('#BAT'+'DAU'))"
echo.
pause
exit /b
#BATDAU
# Cai ban XLUC R1 moi nhat len loa tu may tinh Windows, giu nguyen cai dat tren loa. Khong can adb, khong can rut dien.
# Ban 2.11 va 2.12 giu ket noi ADB (Android 5.1 chi nhan MOT ket noi) nen loa khong tu cap nhat duoc.
# Cach lam: neu app dang giu ADB thi lam trang dieu khien ban ron ~2 phut -> tinh nang "tu phuc hoi" mo lai app sau 3 giay -> noi vao luc do.
# KHONG thu noi don dap: moi lan bi tu choi, adbd cua Android 5.1 ro mot tai nguyen, vai tram lan la ADB cua loa ket toi khi rut dien.
# Noi duoc roi thi lam het (dung app, chep file, cai, mo lai app) trong DUNG MOT ket noi; hong o dau cung mo lai app.
$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'
try { [Net.ServicePointManager]::SecurityProtocol = 'Tls12' } catch { }
$WebPort = if ($env:XLUC_WEB) { [int]$env:XLUC_WEB } else { 8080 }
$AdbPort = if ($env:XLUC_ADBPORT) { [int]$env:XLUC_ADBPORT } else { 5555 }
$Json = if ($env:XLUC_JSON) { $env:XLUC_JSON } else { 'https://raw.githubusercontent.com/phan2201/xluc-r1/ota/update.json' }
$Tmp = [IO.Path]::GetTempPath()
$Pkg = 'vn.r1.troly'
$Ban210 = if ($env:XLUC_JSON210) { Invoke-RestMethod $env:XLUC_JSON210 } else { @{ versionCode = 37; versionName = '2.10'; apk = 'https://raw.githubusercontent.com/phan2201/xluc-r1/906e85f48c78896893e37359d7815b0c757d7a37/XLUC-R1-2.10.apk'; sha256 = '6492de3b4b5e7eb762fa2100a5d90301455912073dba158914bf4054494ee901' } }
$LogFile = Join-Path $Tmp 'xluc-cap-nhat.txt'
"XLUC R1 $(Get-Date)" | Set-Content $LogFile
function Say($m, $color = 'Gray') { Write-Host $m -ForegroundColor $color; Add-Content $LogFile $m }

# ---------- ADB toi gian: mot ket noi, moi luc mot luong ----------
$CNXN = 0x4e584e43; $OPEN = 0x4e45504f; $OKAY = 0x59414b4f; $CLSE = 0x45534c43; $WRTE = 0x45545257
$Adb = @{ c = $null; st = $null; id = 0 }
$None = New-Object byte[] 0

function Send([uint32]$cmd, [uint32]$a, [uint32]$b, [byte[]]$d) {
  $sum = [uint32]0; if ($d.Length) { $sum = [uint32][Linq.Enumerable]::Sum([int[]]$d) }
  $p = New-Object byte[] (24 + $d.Length); $i = 0
  foreach ($v in @($cmd, $a, $b, [uint32]$d.Length, $sum, ($cmd -bxor [uint32]4294967295))) { [Array]::Copy([BitConverter]::GetBytes([uint32]$v), 0, $p, $i, 4); $i += 4 }
  if ($d.Length) { [Array]::Copy($d, 0, $p, 24, $d.Length) }
  $Adb.st.Write($p, 0, $p.Length)
}
function ReadN([int]$n) {
  $b = New-Object byte[] $n; $i = 0
  while ($i -lt $n) { $k = $Adb.st.Read($b, $i, $n - $i); if ($k -le 0) { throw 'loa dong ket noi' }; $i += $k }
  return , $b
}
function Recv {
  $h = ReadN 24; $n = [BitConverter]::ToInt32($h, 12); $d = $None
  if ($n -gt 0) { $d = ReadN $n }
  return @{ cmd = [BitConverter]::ToUInt32($h, 0); a0 = [BitConverter]::ToUInt32($h, 4); a1 = [BitConverter]::ToUInt32($h, 8); data = $d }
}
function Drop { if ($Adb.c) { $Adb.c.Close(); $Adb.c = $null } }
# '' = noi duoc; khac = ly do chua noi duoc
function Connect($ip) {
  Drop
  $c = New-Object Net.Sockets.TcpClient
  try {
    $r = $c.BeginConnect($ip, $AdbPort, $null, $null)
    if (-not $r.AsyncWaitHandle.WaitOne(900)) { $c.Close(); return 'khong thay loa o dia chi nay' }
    try { $c.EndConnect($r) } catch { $c.Close(); return 'loa co mang nhung chua mo cong ADB' }
    $c.NoDelay = $true; $Adb.c = $c; $Adb.st = $c.GetStream(); $Adb.id = 0
    $Adb.st.ReadTimeout = 1200
    Send $CNXN 0x01000000 4096 ([Text.Encoding]::ASCII.GetBytes("host::`0"))
    $m = Recv
    if ($m.cmd -ne $CNXN) { Drop; return 'loa doi xac nhan ADB' }
    $Adb.st.ReadTimeout = 60000
    return ''
  } catch { $c.Close(); $Adb.c = $null; return 'app tren loa dang giu ket noi' }
}
function OpenStream($what) {
  $Adb.id++; Send $OPEN $Adb.id 0 ([Text.Encoding]::UTF8.GetBytes("$what`0"))
  while ($true) {
    $m = Recv
    if ($m.a1 -ne $Adb.id) { continue }
    if ($m.cmd -eq $OKAY) { return $m.a0 }
    if ($m.cmd -eq $CLSE) { throw "loa tu choi: $what" }
  }
}
function Sh($cmd) {
  $peer = OpenStream "shell:$cmd"; $o = New-Object Text.StringBuilder
  while ($true) {
    $m = Recv
    if ($m.a1 -ne $Adb.id) { continue }
    if ($m.cmd -eq $WRTE) { [void]$o.Append([Text.Encoding]::UTF8.GetString($m.data)); Send $OKAY $Adb.id $m.a0 $None }
    if ($m.cmd -eq $CLSE) { Send $CLSE $Adb.id $peer $None; return $o.ToString().Trim() }
  }
}
# Chep file len loa bang giao thuc sync cua ADB
function Push($file, $remote) {
  $peer = OpenStream 'sync:'
  $script:inbox = New-Object IO.MemoryStream
  function WaitOk { while ($true) { $m = Recv; if ($m.a1 -ne $Adb.id) { continue }
      if ($m.cmd -eq $OKAY) { return }
      if ($m.cmd -eq $WRTE) { $script:inbox.Write($m.data, 0, $m.data.Length); Send $OKAY $Adb.id $m.a0 $None }
      if ($m.cmd -eq $CLSE) { throw 'loa dung nhan file' } } }
  function Put([byte[]]$d) { Send $WRTE $Adb.id $peer $d; WaitOk }
  function Head($tag, [int]$n) { return , ([byte[]]([Text.Encoding]::ASCII.GetBytes($tag) + [BitConverter]::GetBytes($n))) }
  $name = [Text.Encoding]::ASCII.GetBytes("$remote,33188")
  Put ([byte[]]((Head 'SEND' $name.Length) + $name))
  $f = [IO.File]::OpenRead($file); $buf = New-Object byte[] 4088; $done = 0; $last = -1
  try {
    while (($n = $f.Read($buf, 0, 4088)) -gt 0) {
      $d = New-Object byte[] ($n + 8)
      [Array]::Copy((Head 'DATA' $n), 0, $d, 0, 8); [Array]::Copy($buf, 0, $d, 8, $n)
      Put $d
      $done += $n; $pc = [int](100 * $done / $f.Length)
      if ($pc -ne $last) { $last = $pc; Write-Host -NoNewline "`rDang chep len loa... $pc%   " }
    }
  } finally { $f.Close() }
  Write-Host ''
  Put (Head 'DONE' ([int]([DateTime]::UtcNow - [DateTime]'1970-01-01').TotalSeconds))
  while ($script:inbox.Length -lt 8) { $m = Recv; if ($m.a1 -eq $Adb.id -and $m.cmd -eq $WRTE) { $script:inbox.Write($m.data, 0, $m.data.Length); Send $OKAY $Adb.id $m.a0 $None } elseif ($m.cmd -eq $CLSE) { break } }
  $r = [Text.Encoding]::ASCII.GetString($script:inbox.ToArray())
  if (-not $r.StartsWith('OKAY')) { throw "chep file loi: $r" }
  Send $CLSE $Adb.id $peer $None
}

# ---------- giu trang dieu khien ban ron de app tu mo lai ----------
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
# App tren loa vua tat? (loa dong cung luc nhieu ket noi dang giu)
function AppDied {
  $dead = 0
  foreach ($c in $Busy) { try { if ($c.Client.Poll(0, [Net.Sockets.SelectMode]::SelectRead) -and $c.Client.Available -eq 0) { $dead++ } } catch { $dead++ } }
  return $dead -ge 6
}
function FindWeb($ip) {
  foreach ($p in @($WebPort, 8081, 8088, 8090)) {
    try { $q = Invoke-RestMethod -Uri "http://${ip}:$p/api/update" -Method Post -Body '{}' -ContentType 'application/json' -TimeoutSec 6; if ($q.current) { $script:WebPort = $p; return $q } } catch { }
  }
  return $null
}
function Alive($ip) { try { return (New-Object Net.NetworkInformation.Ping).Send($ip, 1000).Status -eq 'Success' } catch { return $false } }
# ADB cua loa bi ket: chi co rut dien moi sach. Cho rut roi cam lai.
function WaitPower($ip) {
  Drop
  Say ''
  Say 'ADB cua loa dang bi ket. HAY RUT DIEN LOA, DOI 5 GIAY ROI CAM LAI. Cu de cua so nay mo.' 'Yellow'
  $t0 = Get-Date; $miss = 0
  while ($miss -lt 3) { if (Alive $ip) { $miss = 0 } else { $miss++ }; Write-Host -NoNewline ("`rDang cho rut dien... {0} giay   " -f [int]((Get-Date) - $t0).TotalSeconds); Start-Sleep -Seconds 1 }
  Write-Host ''; Say 'Da thay loa tat. Cam dien lai di, may dang cho loa len...' 'Cyan'
  while (-not (Alive $ip)) { Start-Sleep -Seconds 1 }
}
function FreeBusy { foreach ($c in @($Busy)) { $c.Close() }; $Busy.Clear() }
function Api($ip, $name, $body) {
  return Invoke-RestMethod -Uri "http://${ip}:$WebPort/api/$name" -Method Post -Body $body -ContentType 'application/json' -TimeoutSec 8
}
# Tim may mo cong ADB trong mang nha (loa co the da doi dia chi)
function Scan {
  $found = @()
  $mine = [Net.Dns]::GetHostAddresses([Net.Dns]::GetHostName()) | Where-Object { $_.AddressFamily -eq 'InterNetwork' -and "$_" -match '^(192\.168|10|172)\.' }
  foreach ($a in $mine) {
    $net = "$a" -replace '\.\d+$', ''; $try = @()
    foreach ($i in 1..254) { $c = New-Object Net.Sockets.TcpClient; try { $try += @{ ip = "$net.$i"; c = $c; r = $c.BeginConnect("$net.$i", $AdbPort, $null, $null) } } catch { } }
    Start-Sleep -Milliseconds 2500
    foreach ($t in $try) { if ($t.r.IsCompleted -and $t.c.Connected) { $found += $t.ip }; $t.c.Close() }
  }
  return , @($found | Select-Object -Unique)
}

function Install($ip, $apk) {
  $t0 = Get-Date                                             # loa vua bat: doi Android len han
  while ((Sh 'getprop sys.boot_completed') -ne '1') { Write-Host -NoNewline "`rDoi loa khoi dong xong...   "; Start-Sleep -Seconds 2; if (((Get-Date) - $t0).TotalMinutes -gt 5) { break } }
  Add-Content $LogFile (Sh "id; getprop ro.product.model; getprop ro.build.version.release; df /data; ls -l /data/local/tmp; pm path $Pkg; dumpsys package $Pkg | grep -i version")
  if (-not (Sh "pm path $Pkg").Contains('package:')) { throw "Thiet bi $ip khong co app XLUC R1. Kiem tra lai dia chi IP." }
  $res = ''
  try {
    [void](Sh "am force-stop $Pkg")
    FreeBusy
    Push $apk '/data/local/tmp/xluc.apk'
    Say 'Dang cai, mat vai phut, DUNG RUT DIEN...' 'Cyan'
    [void](Sh "trap '' HUP; rm -f /data/local/tmp/xluc-pc.log; pm install -r -d /data/local/tmp/xluc.apk > /data/local/tmp/xluc-pc.log 2>&1 < /dev/null &")
    $t0 = Get-Date
    while (((Get-Date) - $t0).TotalMinutes -lt 15) {
      Start-Sleep -Seconds 3
      Write-Host -NoNewline ("`rDang cai... {0} giay   " -f [int]((Get-Date) - $t0).TotalSeconds)
      try { $res = Sh 'cat /data/local/tmp/xluc-pc.log' } catch { while (Connect $ip) { Start-Sleep -Seconds 1; if (((Get-Date) - $t0).TotalMinutes -gt 15) { throw } } }
      if ($res -match 'Success|Failure|Error') { break }
    }
    Write-Host ''
  } finally {
    # Hong o dau cung mo lai app, khong thi loa nam im (Android khong tu chay app da bi dung)
    for ($k = 0; $k -lt 20; $k++) {
      try { if (-not $Adb.c) { if (Connect $ip) { throw 'cho' } }; $o = Sh "rm -f /data/local/tmp/xluc.apk; am start -n $Pkg/.MainActivity"; Add-Content $LogFile $o; break }
      catch { Drop; Start-Sleep -Seconds 1 }
    }
    Drop
  }
  return $res
}

function Main {
  $ip = if ($env:XLUC_IP) { $env:XLUC_IP } else { Read-Host 'Dia chi IP cua loa (Enter = 192.168.1.3)' }
  $ip = "$ip".Trim() -replace '^https?://', '' -replace '[:/].*$', ''
  if (-not $ip) { $ip = '192.168.1.3' }
  Get-Process adb -ErrorAction SilentlyContinue | Where-Object { $_.Path -like "$Tmp*" } | Stop-Process -Force -ErrorAction SilentlyContinue

  Say $(if ($env:XLUC_BAN) { "Dang tai ban XLUC R1 $($env:XLUC_BAN)..." } else { 'Dang tai ban XLUC R1 moi nhat...' })
  $j = if ($env:XLUC_BAN -eq '2.10') { $Ban210 } else { Invoke-RestMethod $Json }
  $apk = Join-Path $Tmp 'xluc-r1.apk'
  Invoke-WebRequest $j.apk -OutFile $apk -UseBasicParsing
  if ((Get-FileHash $apk -Algorithm SHA256).Hash -ne $j.sha256) { throw 'File tai ve bi hong, hay chay lai.' }
  Say ('Da tai ban ' + $j.versionName)

  $why = Connect $ip
  if ($why -match 'khong thay') {
    Say "Khong thay loa o $ip, dang tim trong mang nha..." 'Yellow'
    $f = Scan
    if ($f.Count) {
      Say ('Thay may mo cong loa: ' + ($f -join ', ')) 'Yellow'
      $a = Read-Host "Nhap dia chi loa (Enter = $($f[0]))"; $ip = if ("$a".Trim()) { "$a".Trim() } else { $f[0] }
      $why = Connect $ip
    } else { Say 'Khong tim thay. Kiem tra: loa da cam dien chua, may tinh va loa co cung WiFi khong. May van tiep tuc thu.' 'Yellow' }
  }
  $t0 = Get-Date; $told = $false
  while ($true) {
    if (-not $why) {
      try { if ((Sh 'echo XLUC_OK').Contains('XLUC_OK')) { break } } catch { }
      WaitPower $ip; $why = Connect $ip; continue
    }
    if (((Get-Date) - $t0).TotalMinutes -gt 25) { throw "Lau qua chua noi duoc loa: $why" }
    if ($why -notmatch 'giu ket noi') {
      Write-Host -NoNewline ("`rDang cho loa... {0} giay ({1})          " -f [int]((Get-Date) - $t0).TotalSeconds, $why)
      Start-Sleep -Seconds 1; $why = Connect $ip; continue
    }
    # App dang giu ADB: lam trang dieu khien ban ron, doi app tu mo lai roi moi noi
    $u = FindWeb $ip
    if ($u) {
      if ($u.current -eq $j.versionName -or (-not $env:XLUC_BAN -and [int]$u.currentCode -ge [int]$j.versionCode)) { Say ('Loa da o ban ' + $u.current + ', khong can lam gi.') 'Green'; return }
      if (-not $told) { $told = $true; Say ('Loa dang chay ban ' + $u.current); Say 'KHONG CAN RUT DIEN. App tren loa se tu mo lai, thuong mat 2-4 phut. Cu de cua so nay mo.' 'Cyan' }
      try { [void](Api $ip 'config' '{"watchdog":"true"}') } catch { }
      $t1 = Get-Date; $next = $t1
      while (((Get-Date) - $t1).TotalMinutes -lt 6) {
        if ($Busy.Count -and (AppDied)) { break }
        if ((Get-Date) -ge $next) { KeepBusy $ip; $next = (Get-Date).AddSeconds(4) }
        Write-Host -NoNewline ("`rDang cho app tren loa mo lai... {0} giay   " -f [int]((Get-Date) - $t0).TotalSeconds)
        Start-Sleep -Milliseconds 100
      }
      FreeBusy
      for ($k = 0; $k -lt 12; $k++) { $why = Connect $ip; if (-not $why) { break }; Start-Sleep -Milliseconds 250 }
    } else { Start-Sleep -Seconds 10; $why = Connect $ip }
    Write-Host ''
  }
  Say 'Da noi duoc loa.' 'Cyan'
  $out = Install $ip $apk
  Add-Content $LogFile $out
  if ($out -match 'Success') {
    Say 'Cai xong. Doi app chay lai...' 'Cyan'
    $q = $null; $t0 = Get-Date
    while (-not $q -and ((Get-Date) - $t0).TotalMinutes -lt 3) { Start-Sleep -Seconds 3; $q = FindWeb $ip }
    if ($q) {
      if ($env:XLUC_BAN) { try { [void](Api $ip 'config' '{"autoUpdate":"false"}'); Say 'Da tat tu cap nhat de loa o lai ban nay.' } catch { } }
      Say ("XONG. Loa dang chay ban " + $q.current + ". Mo http://${ip}:$WebPort de dung.") 'Green'
    } else { throw 'Da cai xong nhung chua mo duoc trang dieu khien sau 3 phut' }
  } else { Say 'App cu da duoc mo lai.' 'Yellow'; throw ('CAI KHONG DUOC: ' + $out) }
}
try { Main } catch { Drop; Say ''; Say ('LOI: ' + $_.Exception.Message + ' (dong ' + $_.InvocationInfo.ScriptLineNumber + ')') 'Red'; Say 'Hay chup CA HAI cua so (cua so nay va cua so nhat ky vua mo) gui lai.' 'Yellow'; if (-not $env:XLUC_IP) { Start-Process notepad $LogFile } }
finally { FreeBusy; Drop }
