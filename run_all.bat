@echo off
chcp 65001 > nul
title HỆ THỐNG ĐẤU GIÁ TRỰC TUYẾN - ONLINE AUCTION SYSTEM
set "CONTAINER_DIR=%~dp0..\"
:: 0. Chi cho phep MOT cua so khoi chay (tranh mo 2 tab localhost / 2 server cung luc)
set "TOOLS_DIR=%CONTAINER_DIR%tools"
set "BOOT_LOCK=%TEMP%\auction_system_boot.lock"
mkdir "%BOOT_LOCK%" 2>nul && goto :lock_ready
powershell -NoProfile -ExecutionPolicy Bypass -File "%TOOLS_DIR%\check-launcher.ps1" -LockDir "%BOOT_LOCK%"
if %errorlevel% equ 0 (
    echo.
    echo [!] He thong dang duoc khoi dong hoac dang chay o mot cua so khac.
    echo [*] Khong mo them trinh duyet de tranh trung lap. Hay dung cua so hien co.
    echo.
    timeout /t 3 > nul
    exit /b 0
)
mkdir "%BOOT_LOCK%" 2>nul
if errorlevel 1 exit /b 0
:lock_ready

echo =======================================================================
echo     🏛️ HỆ THỐNG ĐẤU GIÁ TRỰC TUYẾN TỰ ĐỘNG (ONLINE AUCTION SYSTEM)
echo     Môn học: Phát Triển Phần Mềm Hướng Đối Tượng (PTPMHĐT)
echo =======================================================================
echo.

:: 1. Kiểm tra MySQL cổng 3306
echo [1/3] Đang kiểm tra kết nối MySQL trên cổng 3306...
powershell -NoProfile -Command "$c = Get-NetTCPConnection -LocalPort 3306 -State Listen -ErrorAction SilentlyContinue; if ($c) { Write-Host '[OK] MySQL đang hoạt động sẵn sàng trên cổng 3306.' } else { Write-Host '[!] Chưa phát hiện dịch vụ MySQL chạy trên cổng 3306. Đang tự động khởi động XAMPP MySQL...'; if (Test-Path 'C:\xampp\mysql\bin\mysqld.exe') { Start-Process -FilePath 'C:\xampp\mysql\bin\mysqld.exe' -ArgumentList '--defaults-file=C:\xampp\mysql\bin\my.ini' -WorkingDirectory 'C:\xampp' -WindowStyle Hidden; Start-Sleep -Seconds 4; $c2 = Get-NetTCPConnection -LocalPort 3306 -State Listen -ErrorAction SilentlyContinue; if ($c2) { Write-Host '[OK] Đã khởi động XAMPP MySQL thành công!' } else { Write-Host '[CẢNH BÁO] Vui lòng mở XAMPP Control Panel và bấm Start tại dòng MySQL trước!' } } else { Write-Host '[CẢNH BÁO] Vui lòng bật dịch vụ MySQL/MariaDB trên cổng 3306 trước!' } }"

:: 2. Dọn dẹp cổng 8080 nếu đang bị chiếm
echo [2/3] Kiểm tra giải phóng cổng 8080...
set "HAD_OLD_SERVER=0"
powershell -NoProfile -Command "if (Get-NetTCPConnection -LocalPort 8080 -State Listen -ErrorAction SilentlyContinue) { exit 0 } else { exit 1 }"
if %errorlevel% equ 0 set "HAD_OLD_SERVER=1"
powershell -NoProfile -Command "Get-NetTCPConnection -LocalPort 8080 -ErrorAction SilentlyContinue | Select-Object -ExpandProperty OwningProcess -Unique | Where-Object { $_ -gt 0 } | ForEach-Object { Write-Host ('[*] Đang giải phóng cổng 8080 từ PID: ' + $_); taskkill /F /T /PID $_ | Out-Null }"

if "%HAD_OLD_SERVER%"=="1" (
    echo [*] Phát hiện server cũ - sao lưu dữ liệu trước khi khởi động lại...
    call "%CONTAINER_DIR%backups\shutdown_backup.bat"
)
REM Nếu lần chạy trước bị sập bất thường -> khôi phục bản sao lưu gần nhất.
call "%CONTAINER_DIR%backups\startup_check.bat"
REM Vòng sao lưu tự động mỗi 3 giờ (cửa sổ thu nhỏ).
start "Auction DB Auto Backup (3h)" /min cmd /c "%CONTAINER_DIR%backups\backup_loop.bat"
timeout /t 2 > nul

:: 3. Khởi động Backend Spring Boot & mở Web Portal
echo [3/3] Đang khởi động máy chủ Spring Boot (cổng 8080)...
echo -----------------------------------------------------------------------
echo   🌐 HỆ THỐNG SẼ CHẠY TẠI ĐỊA CHỈ:
echo      👉 Trang chủ: http://localhost:8080
echo      👉 Trang quản trị: http://localhost:8080/admin
echo      👉 Tài khoản Admin: admin / admin123
echo      👉 Tài khoản Seller: seller1 / 123456
echo      👉 Tài khoản Buyer: buyer1 / 123456
echo -----------------------------------------------------------------------
echo.

start "" /b powershell -NoProfile -ExecutionPolicy Bypass -File "%TOOLS_DIR%\wait-and-open.ps1" -Url "http://localhost:8080" -LockDir "%BOOT_LOCK%" > nul 2>&1

cd /d "%~dp0backend"
set "AUCTION_TIME_STATE_FILE=%CONTAINER_DIR%backups\time_state.txt"
call .\mvnw.cmd test -DforkCount=0 -Dtest=TestServerRunner

if exist "%BOOT_LOCK%" rmdir /s /q "%BOOT_LOCK%" > nul 2>&1

pause
