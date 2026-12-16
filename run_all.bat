@echo off
chcp 65001 > nul
title HỆ THỐNG ĐẤU GIÁ TRỰC TUYẾN - ONLINE AUCTION SYSTEM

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
powershell -NoProfile -Command "Get-NetTCPConnection -LocalPort 8080 -ErrorAction SilentlyContinue | Select-Object -ExpandProperty OwningProcess -Unique | Where-Object { $_ -gt 0 } | ForEach-Object { Write-Host ('[*] Đang giải phóng cổng 8080 từ PID: ' + $_); taskkill /F /T /PID $_ | Out-Null }"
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

start "" "http://localhost:8080"

cd /d "%~dp0backend"
call .\mvnw.cmd test -DforkCount=0 -Dtest=TestServerRunner

pause
