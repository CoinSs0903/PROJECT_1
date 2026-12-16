@echo off
chcp 65001 > nul
title AUTOMATED TEST RUNNER - ONLINE AUCTION SYSTEM
echo =======================================================================
echo    🧪 KIỂM THỬ TỰ ĐỘNG - AUTOMATED JUNIT 5 TEST SUITE
echo    Dự án: Hệ Thống Đấu Giá Trực Tuyến Tự Động (Online Auction System)
echo =======================================================================
echo.
echo [*] Đang thực thi toàn bộ 10 bộ kiểm thử nghiệp vụ tự động (JUnit 5)...
echo [*] Vui lòng đợi trong giây lát...
echo.

set "SCRIPT_DIR=%~dp0"
cd /d "%SCRIPT_DIR%backend"
call .\mvnw.cmd test -DforkCount=0 "-Dtest=*Test"

echo.
if %errorlevel% equ 0 (
    echo [OK] TẤT CẢ BỘ KIỂM THỬ ĐỀU THÀNH CÔNG (100%% PASSED)!
) else (
    echo [!] CÓ LỖI TRONG QUÁ TRÌNH CHẠY KIỂM THỬ — VUI LÒNG XEM CHI TIẾT PHÍA TRÊN.
)
echo =======================================================================
pause
