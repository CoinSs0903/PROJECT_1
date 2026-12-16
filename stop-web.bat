@echo off
chcp 65001 > nul
title DỪNG HỆ THỐNG ĐẤU GIÁ
echo ===================================================
echo   ĐANG DỪNG HỆ THỐNG ĐẤU GIÁ (CỔNG 8080)
echo ===================================================

echo Đang tìm và tắt tiến trình Java chạy trên cổng 8080...
powershell -NoProfile -Command "Get-NetTCPConnection -LocalPort 8080 -ErrorAction SilentlyContinue | Select-Object -ExpandProperty OwningProcess -Unique | Where-Object { $_ -gt 0 } | ForEach-Object { Write-Host ('Đang đóng PID: ' + $_); taskkill /F /T /PID $_ | Out-Null }"
timeout /t 2 > nul

echo.
echo [OK] Đã tắt Web Server thành công! Cổng 8080 đã được giải phóng.
echo.
pause
