@echo off
title Tat / bat tro ly goc cua loa R1
set "SELF=%~f0"
powershell -NoProfile -ExecutionPolicy Bypass -Command "$s=[IO.File]::ReadAllText($env:SELF); Invoke-Expression $s.Substring($s.LastIndexOf('#BAT'+'DAU'))"
echo.
pause
exit /b
#BATDAU
# Tat tro ly goc cua Phicomm (an app bang "pm hide"), khong xoa gi, giu nguyen sau khi rut dien. Chay lai file nay de bat lai.
# Khong dung toi com.phicomm.speaker.launcher va netctl. Ten goi theo github.com/sagan/r1-helper
$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'
try { [Net.ServicePointManager]::SecurityProtocol = 'Tls12' } catch { }
$WebPort = if ($env:XLUC_WEB) { [int]$env:XLUC_WEB } else { 8080 }
$AdbPort = if ($env:XLUC_ADBPORT) { [int]$env:XLUC_ADBPORT } else { 5555 }
$Tmp = [IO.Path]::GetTempPath()
$LogFile = Join-Path $Tmp 'xluc-tro-ly-goc.txt'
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

$Stock = if ($env:XLUC_PKGS) { $env:XLUC_PKGS -split ',' } else { @('com.phicomm.speaker.player', 'com.phicomm.speaker.device', 'com.phicomm.speaker.airskill') }

function Main {
  $ip = if ($env:XLUC_IP) { $env:XLUC_IP } else { Read-Host 'Dia chi IP cua loa (Enter = 192.168.1.3)' }
  $ip = "$ip".Trim() -replace '^https?://', '' -replace '[:/].*$', ''
  if (-not $ip) { $ip = '192.168.1.3' }
  $viec = if ($env:XLUC_VIEC) { $env:XLUC_VIEC } else { Read-Host 'Go 1 = TAT tro ly goc, 2 = BAT LAI (Enter = 1)' }
  $hide = "$viec".Trim() -ne '2'

  $t0 = Get-Date; $held = 0
  while ($true) {
    $why = Connect $ip
    if (-not $why) {
      try { if ((Sh 'echo XLUC_OK').Contains('XLUC_OK')) { break } } catch { }
      WaitPower $ip; continue
    }
    if ($why -match 'giu ket noi') { $held++; if ($held -ge 5) { throw 'Ket noi ADB dang bi giu. Neu loa dang chay XLUC R1 ban 2.11 / 2.12 thi chay file ve-ban-2.10.bat truoc, roi chay lai file nay.' } }
    if (((Get-Date) - $t0).TotalMinutes -gt 5) { throw "Khong noi duoc loa ${ip}: $why" }
    Write-Host -NoNewline ("`rDang cho loa... {0} giay ({1})          " -f [int]((Get-Date) - $t0).TotalSeconds, $why)
    Start-Sleep -Seconds 2
  }
  Say ''; Say 'Da noi duoc loa.' 'Cyan'
  $t0 = Get-Date
  while ((Sh 'getprop sys.boot_completed') -ne '1' -and ((Get-Date) - $t0).TotalMinutes -lt 5) { Write-Host -NoNewline "`rDoi loa khoi dong xong...   "; Start-Sleep -Seconds 2 }

  Add-Content $LogFile (Sh 'id; getprop ro.product.model; pm list packages -u')
  $co = (Sh 'pm list packages -u') -split '\s+'
  $n = 0; $bad = 0
  foreach ($p in $Stock) {
    if ($co -notcontains "package:$p") { Say "  $p : loa nay khong co, bo qua"; continue }
    $n++
    $o = if ($hide) { Sh "am force-stop $p; pm hide $p" } else { Sh "pm unhide $p" }
    Add-Content $LogFile $o
    $con = ((Sh 'pm list packages') -split '\s+') -contains "package:$p"
    if ($con -eq $hide) { $bad++; Say "  $p : KHONG DUOC - $o" 'Red' } else { Say ("  $p : " + $(if ($hide) { 'da tat' } else { 'da bat lai' })) 'Green' }
  }
  Drop
  Say ''
  if (-not $n) { throw 'Khong thay tro ly goc nao tren loa nay.' }
  if ($bad) { throw "$bad goi khong doi duoc." }
  if ($hide) {
    Say 'XONG. Tro ly goc da tat, rut dien cam lai cung khong chay lai.' 'Green'
    Say 'LUU Y: khong cai WiFi bang cach nhan giu nut duoc nua. Truoc khi doi WiFi, hay chay lai file nay va go 2 de bat lai.' 'Yellow'
  } else { Say 'XONG. Rut dien loa roi cam lai de tro ly goc chay.' 'Green' }
}
try { Main } catch { Drop; Say ''; Say ('LOI: ' + $_.Exception.Message) 'Red'; Say 'Hay chup man hinh nay gui lai.' 'Yellow'; if (-not $env:XLUC_IP) { Start-Process notepad $LogFile } }
finally { Drop }
