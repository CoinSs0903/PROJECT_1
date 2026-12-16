@echo off
chcp 65001 > nul
title HỆ THỐNG ĐẤU GIÁ TRỰC TUYẾN - PROXY BIDDING
echo =======================================================================
echo   🚀 KHỞI ĐỘNG HỆ THỐNG ĐẤU GIÁ TRỰC TUYẾN (ONLINE AUCTION SYSTEM)
echo =======================================================================
echo.

echo [1/3] Kiểm tra kết nối MySQL cổng 3306...
powershell -NoProfile -Command "$c = Get-NetTCPConnection -LocalPort 3306 -State Listen -ErrorAction SilentlyContinue; if ($c) { Write-Host '[OK] MySQL đang hoạt động bình thường trên cổng 3306!' } else { Write-Host '[!] Chưa thấy MySQL chạy trên cổng 3306. Đang thử tự động bật XAMPP MySQL...'; if (Test-Path 'C:\xampp\mysql\bin\mysqld.exe') { Start-Process -FilePath 'C:\xampp\mysql\bin\mysqld.exe' -ArgumentList '--defaults-file=C:\xampp\mysql\bin\my.ini' -WorkingDirectory 'C:\xampp' -WindowStyle Hidden; Start-Sleep -Seconds 4; $c2 = Get-NetTCPConnection -LocalPort 3306 -State Listen -ErrorAction SilentlyContinue; if ($c2) { Write-Host '[OK] Đã tự động bật XAMPP MySQL thành công trên cổng 3306!' } else { Write-Host '[LỖI] Không thể tự bật MySQL! Vui lòng mở XAMPP Control Panel và bấm Start ở dòng MySQL!' } } else { Write-Host '[CẢNH BÁO] Không tìm thấy C:\xampp\mysql\bin\mysqld.exe — hãy đảm bảo dịch vụ MySQL/MariaDB cổng 3306 đã được bật!' } }"

echo.
echo [2/3] Kiểm tra giải phóng cổng 8080 nếu có tiến trình cũ...
powershell -NoProfile -Command "Get-NetTCPConnection -LocalPort 8080 -ErrorAction SilentlyContinue | Select-Object -ExpandProperty OwningProcess -Unique | Where-Object { $_ -gt 0 } | ForEach-Object { Write-Host ('[*] Đang giải phóng cổng 8080 từ PID: ' + $_); taskkill /F /T /PID $_ | Out-Null }"
timeout /t 2 > nul

echo.
echo [3/3] Đang khởi động Server Spring Boot (cổng 8080)...
echo [*] Khởi động chế độ an toàn (tránh lỗi ký tự tiếng Việt Đ trong đường dẫn)...
echo [*] Vui lòng đợi trong giây lát...
echo.
echo -----------------------------------------------------------------------
echo   🌐 SAU KHI SERVER CHẠY XONG, HÃY MỞ TRÌNH DUYỆT TRUY CẬP:
echo      👉 Trang chủ / Đấu giá: http://localhost:8080
echo      👉 Trang quản trị Admin: http://localhost:8080/admin
echo      👉 Đăng nhập Admin: admin / admin123
echo      👉 Đăng nhập Người mua: buyer1 / 123456
echo      👉 Đăng nhập Người bán: seller1 / 123456
echo -----------------------------------------------------------------------
echo.

cd /d "%~dp0backend"
call .\mvnw.cmd test -DforkCount=0 -Dtest=TestServerRunner

pause

