@echo off
chcp 65001 > nul
title DỪNG HỆ THỐNG ĐẤU GIÁ
echo ===================================================
echo   ĐANG DỪNG HỆ THỐNG ĐẤU GIÁ (CỔNG 8080)
echo ===================================================

REM Sao luu toan bo database va danh dau "tat an toan" truoc khi kill server.
call "%~dp0..\backups\shutdown_backup.bat"

echo Đang tìm và tắt tiến trình Java chạy trên cổng 8080...
powershell -NoProfile -Command "Get-NetTCPConnection -LocalPort 8080 -ErrorAction SilentlyContinue | Select-Object -ExpandProperty OwningProcess -Unique | Where-Object { $_ -gt 0 } | ForEach-Object { Write-Host ('Đang đóng PID: ' + $_); taskkill /F /T /PID $_ | Out-Null }"
timeout /t 2 > nul

REM Tat vong sao luu tu dong neu dang chay.
taskkill /FI "WINDOWTITLE eq Auction DB Auto Backup*" /F > nul 2>&1

echo.
echo [OK] Đã tắt Web Server thành công! Cổng 8080 đã được giải phóng.
echo.
pause
