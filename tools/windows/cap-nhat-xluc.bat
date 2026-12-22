@echo off
setlocal enabledelayedexpansion
title Cap nhat XLUC R1
rem Cai ban XLUC R1 moi nhat len loa tu may tinh Windows. Giu nguyen cai dat tren loa.
rem Can cho ban 2.11 va 2.12: hai ban nay giu ket noi ADB nen loa khong tu cap nhat duoc.
cd /d "%TEMP%"
set IP=192.168.1.3
set /p IP=Dia chi IP cua loa [%IP%]: 
set T=%IP%:5555

set ADB=adb
where adb >nul 2>&1
if errorlevel 1 (
  set "ADB=%TEMP%\platform-tools\adb.exe"
  if not exist "!ADB!" (
    echo Dang tai ADB cua Google...
    powershell -NoProfile -Command "[Net.ServicePointManager]::SecurityProtocol='Tls12'; Invoke-WebRequest 'https://dl.google.com/android/repository/platform-tools-latest-windows.zip' -OutFile pt.zip; Expand-Archive pt.zip -DestinationPath . -Force"
  )
  if not exist "!ADB!" ( echo Khong tai duoc ADB. & pause & exit /b 1 )
)

echo Dang tai ban XLUC R1 moi nhat...
del xluc-r1.apk >nul 2>&1
powershell -NoProfile -Command "[Net.ServicePointManager]::SecurityProtocol='Tls12'; $j=Invoke-RestMethod 'https://raw.githubusercontent.com/phan2201/xluc-r1/ota/update.json'; Invoke-WebRequest $j.apk -OutFile xluc-r1.apk; if((Get-FileHash xluc-r1.apk -Algorithm SHA256).Hash -ne $j.sha256){Remove-Item xluc-r1.apk}else{Write-Host ('Da tai ban '+$j.versionName)}"
if not exist xluc-r1.apk ( echo Khong tai duoc ban moi. & pause & exit /b 1 )

echo.
echo  ===  BAY GIO RUT DIEN LOA, DOI 5 GIAY ROI CAM LAI  ===
echo  Cu de cua so nay mo, may tinh se tu noi khi loa len.
echo.
set /a N=0
:loop
"%ADB%" disconnect %T% >nul 2>&1
"%ADB%" connect %T% >nul 2>&1
"%ADB%" -s %T% get-state 2>nul | find "device" >nul
if not errorlevel 1 goto ok
set /a N+=1
if %N%==60 echo Lau qua chua noi duoc: rut dien loa cam lai lan nua, kiem tra dia chi IP.
if %N%==60 set /a N=0
ping -n 2 127.0.0.1 >nul
goto loop

:ok
echo Da noi duoc loa. Dang cai, mat vai phut, dung rut dien...
"%ADB%" -s %T% wait-for-device
"%ADB%" -s %T% install -r xluc-r1.apk
if errorlevel 1 ( echo CAI KHONG DUOC: hay chup man hinh nay. & pause & exit /b 1 )
"%ADB%" -s %T% shell am start -n vn.r1.troly/.MainActivity
"%ADB%" disconnect %T% >nul 2>&1
echo.
echo XONG. Tu ban nay loa tu cap nhat duoc nhu cu.
pause
