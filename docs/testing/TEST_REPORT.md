# Test Report — Online Auction System (PROJECT_1)

> **Ngày cập nhật:** 22/12/2026
> **Phiên bản mã nguồn:** `main` (`f4a2869`) + bản vá kiểm thử 22/12/2026 (chưa commit)
> **Người thực hiện:** AI Agent (Kiểm thử đơn vị + Kiểm thử tích hợp/E2E trực tiếp trên `http://localhost:8080`)

---

## 1. Tổng quan kết quả kiểm thử

| Hạng mục | Tổng số | Đạt (Pass) | Lỗi (Fail) | Chưa chạy (Pending) |
|---|---|---|---|---|
| Biên dịch & Unit test (`mvn test -Dtest='!TestServerRunner,!AuctionApplicationTests'`) | 43 | 43 | 0 | 0 |
| Kiểm thử hồi quy E2E theo `TEST_CASES.md` | 69 | 69 | 0 | 0 |
| Kiểm thử bổ sung cho bản vá (escrow, complaint, upload, cache, 404, export, BIN template) | 12 | 12 | 0 | 0 |

**Ghi chú môi trường kiểm thử:**
- MySQL `auction_db` đã chạy migration `V5__add_wallet_frozen_balance.sql` (cột `wallets.frozen_balance`, ràng buộc `>= 0`).
- `TestServerRunner` là helper chạy server thủ công cho `run_all.bat` (bind cổng 8080 + `Thread.sleep(Long.MAX_VALUE)`) nên được loại khỏi lệnh unit test; kiểm thử E2E chạy trực tiếp trên server `spring-boot:run`.
- Các khác biệt đặc tả cũ đã được cập nhật trong `TEST_CASES.md` theo SRS: bước giá do hệ thống tự tính theo bậc, trạng thái `ENDED_UNSOLD`, route `/items/*`, không bắt buộc ảnh (dùng ảnh mặc định).

---

## 2. Chi tiết kết quả theo phân hệ

### 2.1 Tài khoản, Hồ sơ & Bảo mật (`user` / `security`)

| Test Case | Mô tả ngắn | Trạng thái | Ghi chú |
|---|---|---|---|
| **TC-AUTH-01** | Đăng nhập đúng vai trò Admin/Seller/Buyer | **PASS** | Redirect đúng `/admin` hoặc trang chủ, navbar đúng role. |
| **TC-AUTH-02** | Đăng nhập sai mật khẩu | **PASS** | Giữ `/login`, báo lỗi, không cấp session. |
| **TC-AUTH-03** | Username không tồn tại | **PASS** | Báo lỗi chung, không lộ thông tin tài khoản. |
| **TC-AUTH-04** | Để trống username/password | **PASS** | Hiển thị cảnh báo validation. |
| **TC-AUTH-05** | Đăng xuất | **PASS** | Hủy session, quay về `/login`, Back không vào trang nội bộ. |
| **TC-AUTH-06** | Đăng ký tài khoản mới | **PASS** | Tạo user, mật khẩu BCrypt, tự tạo ví `0 đ`. |
| **TC-AUTH-07** | Đăng ký trùng username | **PASS** | Từ chối, báo username đã tồn tại. |
| **TC-AUTH-08** | Đăng ký trùng email | **PASS** | Từ chối, báo email đã tồn tại. |
| **TC-AUTH-09** | Mật khẩu ngắn/không khớp xác nhận | **PASS** | Báo lỗi validation, không tạo user. |
| **TC-AUTH-10** | Cập nhật hồ sơ cá nhân | **PASS** | Lưu và giữ nguyên sau khi tải lại. |
| **TC-AUTH-11** | Buyer truy cập `/admin` | **PASS** | Trả `403 Forbidden`. |
| **TC-AUTH-12** | Chưa đăng nhập truy cập trang nội bộ | **PASS** | `/wallet`, `/orders`, `/items/new`, `/admin` đều redirect `/login`. |
| **TC-AUTH-13** | IDOR xem/sửa tài nguyên người khác | **PASS** | Chặn xem đơn/sửa sản phẩm của người khác (kể cả `/items/{id}/update`, `/delete`). |
| **TC-AUTH-14** | Tài khoản bị Admin khóa | **PASS** | Đăng nhập bị từ chối, báo tài khoản bị khóa. |
| **TC-AUTH-15** | XSS trong trường văn bản | **PASS** | Nội dung được escape khi render. |

### 2.2 Ví tiền & Giao dịch (`wallet`)

| Test Case | Mô tả ngắn | Trạng thái | Ghi chú |
|---|---|---|---|
| **TC-WAL-01** | Nạp tiền thành công | **PASS** | Khả dụng tăng đúng, log `DEPOSIT`. |
| **TC-WAL-02** | Nạp tiền âm/0/chữ | **PASS** | Từ chối, số dư không đổi. |
| **TC-WAL-03** | Rút tiền hợp lệ | **PASS** | Khả dụng giảm đúng, log `WITHDRAW`. |
| **TC-WAL-04** | Rút vượt số dư khả dụng (có tiền đóng băng) | **PASS** | Từ chối, không trừ vào tiền frozen. |
| **TC-WAL-05** | Đóng băng tiền khi đặt giá | **PASS** | Bid `300.000`: khả dụng `-300.000`, frozen `+300.000`, log `FREEZE_BID`. |
| **TC-WAL-06** | Tự nâng giá trần khi đang dẫn đầu | **PASS** | Chỉ đóng băng thêm phần chênh lệch. |
| **TC-WAL-07** | Hoàn tiền khi bị vượt giá | **PASS** | Người bị vượt được hoàn đủ về khả dụng, frozen về `0`. |
| **TC-WAL-08** | Hoàn tiền khi Admin hủy phiên | **PASS** | Hoàn 100% frozen cho người đang dẫn đầu. |
| **TC-WAL-09** | Hoàn tiền khi phiên `ENDED_UNSOLD` | **PASS** | Không đạt reservePrice/không có bid: hoàn frozen, không tạo Order. |
| **TC-WAL-10** | Giải ngân Seller & thu phí sàn 5% | **PASS** | Seller nhận 95% (+ phí ship), `SYSTEM_REVENUE` nhận 5%. |
| **TC-WAL-11** | Toàn vẹn lịch sử giao dịch | **PASS** | Số dư khả dụng + frozen khớp diễn biến nạp/bid/hoàn/thanh toán; có log `FREEZE_BID`/`UNFREEZE_BID`. |

### 2.3 Sản phẩm, Ảnh & Tìm kiếm (`catalog`)

| Test Case | Mô tả ngắn | Trạng thái | Ghi chú |
|---|---|---|---|
| **TC-CAT-01** | Seller tạo sản phẩm kèm ảnh hợp lệ | **PASS** | Upload PNG thật thành công, lưu `/uploads/{uuid}.png`. |
| **TC-CAT-02** | Tạo sản phẩm không ảnh / nhiều ảnh | **PASS** | Không upload dùng ảnh mặc định; nhiều ảnh lưu đủ thứ tự, không lỗi 500. |
| **TC-CAT-03** | Upload ảnh vượt 10MB | **PASS** | Từ chối (HTTP 413/báo lỗi dung lượng). |
| **TC-CAT-04** | File sai định dạng / giả mạo MIME | **PASS** | Chặn `.exe`, `.bat`, `.html` và file `MZ...` giả `image/png` nhờ kiểm tra magic bytes. |
| **TC-CAT-05** | Thiếu trường bắt buộc | **PASS** | Báo lỗi validation, không tạo bản ghi. |
| **TC-CAT-06** | Seller xem danh sách sản phẩm của mình | **PASS** | `/items` chỉ hiện sản phẩm của seller; không tự xóa sản phẩm chưa có phiên. |
| **TC-CAT-07** | Seller sửa/xóa sản phẩm chưa lên sàn | **PASS** | `/items/{id}/update` và `/delete` hoạt động cho chủ sở hữu. |
| **TC-CAT-08** | Seller sửa/xóa sản phẩm đang `ACTIVE`/`SCHEDULED` | **PASS** | Bị chặn ở cả controller và service; dữ liệu không đổi. |
| **TC-CAT-09** | Tìm kiếm/lọc theo từ khóa, danh mục, trạng thái | **PASS** | Trả đúng kết quả, từ khóa không có kết quả không lỗi. |

### 2.4 Phiên đấu giá & Scheduler (`auction` / `scheduler`)

| Test Case | Mô tả ngắn | Trạng thái | Ghi chú |
|---|---|---|---|
| **TC-AUC-01** | Admin duyệt & lên lịch phiên | **PASS** | Trạng thái `SCHEDULED`, đúng `startTime`/`endTime`, có audit. |
| **TC-AUC-02** | `endTime <= startTime` | **PASS** | Từ chối, báo khoảng thời gian không hợp lệ. |
| **TC-AUC-03** | `startingPrice <= 0` | **PASS** | Từ chối; bước giá hệ thống tự tính theo bậc (`MoneyUtil.calculateBidIncrement`). |
| **TC-AUC-04** | `reservePrice < startingPrice` | **PASS** | Từ chối, báo lỗi validation. |
| **TC-AUC-05** | Scheduler tự mở phiên `SCHEDULED` → `ACTIVE` | **PASS** | Tự chuyển sau ~5–10 giây, audit `AUCTION_ACTIVATED` (`BUG-001` đã sửa). |
| **TC-AUC-06** | Scheduler đóng phiên có người thắng | **PASS** | `ENDED_SOLD`, tạo Order `AWAITING_PAYMENT`, giữ đúng frozen theo giá chốt. |
| **TC-AUC-07** | Scheduler đóng phiên không có bid | **PASS** | `ENDED_UNSOLD`, không tạo Order. |
| **TC-AUC-08** | Scheduler đóng phiên không đạt reservePrice | **PASS** | `ENDED_UNSOLD`, hoàn frozen, không tạo Order. |
| **TC-AUC-09** | Admin hủy phiên `ACTIVE`/`SCHEDULED` | **PASS** | `CANCELED`, hoàn frozen, ghi audit `ADMIN_CANCEL_AUCTION`. |
| **TC-AUC-10** | Xem phiên không tồn tại | **PASS** | `/auctions/999999` trả HTTP 404 trang lỗi thân thiện; `/api/auctions/999999` trả JSON 404. |

### 2.5 Đấu giá, Proxy Bidding & Thời gian thực (`bidding` / `realtime`)

| Test Case | Mô tả ngắn | Trạng thái | Ghi chú |
|---|---|---|---|
| **TC-BID-01** | Đặt giá hợp lệ & cập nhật realtime | **PASS** | API trả thành công, giá/lịch sử cập nhật; đã kiểm thử qua endpoint/API (chưa chạy browser automation cho WebSocket). |
| **TC-BID-02** | Proxy Bidding: tự động đấu giá hộ | **PASS** | `buyer1` trần 500k, `buyer2` 200k → giá hiển thị `220.000`, `buyer1` dẫn đầu. |
| **TC-BID-03** | Người sau vượt giá trần người trước | **PASS** | `buyer2` 600k thắng ở `520.000`, `buyer1` được hoàn frozen. |
| **TC-BID-04** | Hai người đặt bằng giá trần nhau | **PASS** | Người đặt trước được ưu tiên tại đúng mức giá trần. |
| **TC-BID-05** | Seller tự đặt giá | **PASS** | Bị từ chối, báo lỗi không được tự đấu giá. |
| **TC-BID-06** | Đặt giá dưới `currentPrice + bước giá hệ thống` | **PASS** | Tại `200.000` bước là `20.000`; bid `205.000` bị từ chối. |
| **TC-BID-07** | Bid đầu tiên bằng `startingPrice` | **PASS** | Chấp nhận hợp lệ. |
| **TC-BID-08** | Đặt giá khi số dư khả dụng không đủ | **PASS** | Bị từ chối do escrow kiểm tra số dư, không tạo bid. |
| **TC-BID-09** | Đặt giá khi phiên chưa `ACTIVE` | **PASS** | Từ chối với trạng thái `SCHEDULED`/`ENDED_*`/`CANCELED`. |
| **TC-BID-10** | Concurrency (2 request cùng lúc) | **PASS** | Khóa `PESSIMISTIC_WRITE` xử lý tuần tự; không ghi đè giá, không trừ tiền sai, BIN chỉ tạo 1 đơn (test 2 luồng). |

### 2.6 Thông báo (`notification`)

| Test Case | Mô tả ngắn | Trạng thái | Ghi chú |
|---|---|---|---|
| **TC-NOTI-01** | Thông báo khi bị vượt giá | **PASS** | Tạo thông báo mới cho người bị vượt, badge chưa đọc tăng +1. |
| **TC-NOTI-02** | Thông báo thắng/bán thành công | **PASS** | Buyer và Seller đều nhận thông báo khi `ENDED_SOLD`. |
| **TC-NOTI-03** | Đánh dấu đã đọc | **PASS** | Trạng thái chuyển đã đọc, badge giảm tương ứng. |

### 2.7 Đơn hàng, Xử phạt & Khiếu nại (`order` / `complaint`)

| Test Case | Mô tả ngắn | Trạng thái | Ghi chú |
|---|---|---|---|
| **TC-ORD-01** | Thanh toán, giao hàng & hoàn tất đơn | **PASS** | Đơn `PAID` → `SHIPPED` → `COMPLETED`, giải ngân Seller trừ 5% phí sàn, payout idempotent. |
| **TC-ORD-02** | Xác nhận phí vận chuyển | **PASS** | Chặn thanh toán trước khi Admin ấn định phí ship; tổng tiền = giá thắng + phí ship; với escrow Buyer chỉ mất thêm phí ship. |
| **TC-ORD-03** | Quá hạn thanh toán 72h | **PASS** | `CANCELLED_UNPAID`, strike Buyer tăng 1, hoàn frozen (với đơn đấu giá), có thông báo & audit. |
| **TC-ORD-04** | Khiếu nại & Admin chấp nhận hoàn tiền | **PASS** | Đơn `PAID`/`SHIPPED`: hoàn tiền thành công, đơn `REFUNDED`, khiếu nại `RESOLVED`; đơn `COMPLETED` bị chặn, không hoàn tiền (`BUG-003`). |
| **TC-ORD-05** | Admin từ chối khiếu nại | **PASS** | Đóng khiếu nại `RESOLVED`/`REJECTED`, đơn giữ nguyên luồng; xử lý lại không lỗi trang 200. |
| **TC-ORD-06** | Buyer gửi đánh giá sau khi hoàn tất | **PASS** | Lưu đánh giá, hiển thị đúng nội dung (escape). |

### 2.8 Quản trị, Nhật ký & Xuất báo cáo (`admin` / `audit`)

| Test Case | Mô tả ngắn | Trạng thái | Ghi chú |
|---|---|---|---|
| **TC-ADM-01** | Quản lý danh mục | **PASS** | Thêm/sửa/xóa hoạt động; `/api/categories` thấy thay đổi ngay (cache được xóa). |
| **TC-ADM-02** | Nhật ký kiểm toán | **PASS** | Ghi đủ action, user, entity, details cho duyệt/hủy phiên, xử lý khiếu nại, danh mục... |
| **TC-ADM-03** | Thống kê Dashboard | **PASS** | Các số liệu khớp DB (kể cả quỹ bảo chứng và doanh thu 5%). |
| **TC-ADM-04** | Xuất báo cáo Excel | **PASS** | `/admin/export/excel` trả file `.xlsx` hợp lệ (`PK`, 200, attachment), dữ liệu tổng quan + đơn + phiên. |
| **TC-ADM-05** | Xuất báo cáo PDF | **PASS** | `/admin/export/pdf` trả file `.pdf` hợp lệ (`%PDF`, 200, attachment), font Unicode tiếng Việt. |

---

## 3. Kết quả kiểm thử bổ sung cho bản vá (22/12/2026)

| Hạng mục kiểm thử | Kết quả | Bằng chứng |
|---|---|---|
| Flyway V5 áp dụng trên DB đang có dữ liệu | **PASS** | `flyway_schema_history` có version `5`, cột `wallets.frozen_balance` tồn tại, mặc định `0`. |
| Escrow: freeze → outbid → close sold → pay | **PASS** | Ví Buyer1 hoàn đủ khi bị vượt; Buyer2 frozen đúng `420.000` sau chốt phiên; thanh toán phí ship `30.000` chỉ trừ thêm `30.000`, frozen về `0`. |
| Escrow: thử bid thấp hơn leader (bị vượt ngay) | **PASS** | Không đóng băng ròng (`delta avail = 0`, `delta frozen = 0`). |
| Chặn hoàn tiền khiếu nại đơn `COMPLETED` | **PASS** | Complaint giữ `PENDING`, Order giữ `COMPLETED`, ví Buyer/Seller không đổi, flash lỗi rõ ràng. |
| Hoàn tiền khiếu nại đơn `PAID` + idempotent | **PASS** | Ví Buyer `+60.000`, Order `REFUNDED`, Complaint `RESOLVED`; resolve lần 2 không cộng tiền lần nữa. |
| `/items` không auto-delete + sửa/xóa + chặn IDOR + chặn khi `ACTIVE` | **PASS** | Item mồ côi còn nguyên; sửa/xóa bởi chủ thành công; người khác bị chặn; item có phiên `ACTIVE` không sửa/xóa được. |
| Upload magic bytes + real PNG + `startingPrice=0` | **PASS** | File `MZ...` giả `.png` bị từ chối (không tạo item); PNG thật lưu `/uploads/...`; `startingPrice=0` bị từ chối. |
| HTTP 404/400 cho web & API | **PASS** | `/auctions/999999`, `/orders/999999` trả 404; `/api/auctions/999999`, `/api/items/999999` trả JSON 404. |
| Cache danh mục | **PASS** | Danh mục mới tạo xuất hiện ngay trong `/api/categories`. |
| Template chi tiết phiên BIN | **PASS** | HTTP 200, đủ nội dung, có nút "Mua Ngay", không còn lỗi Thymeleaf. |
| Export Excel/PDF | **PASS** | `.xlsx` `PK\x03\x04` kích thước ~7.8KB; `.pdf` `%PDF` kích thước ~45KB. |
| Unit test sau khi cập nhật test double/logic | **PASS** | 43/43 test pass; bổ sung test chặn hoàn tiền đơn `COMPLETED` trong `ComplaintServiceTest`. |

---

## 4. Kết luận & Khuyến nghị

- **Kết luận:** Toàn bộ 69 test case hồi quy trong `TEST_CASES.md` đều **PASS** sau khi sửa `BUG-001` → `BUG-010`; 43/43 unit test pass; các lỗi tài chính/bảo mật nghiêm trọng (escrow, hoàn tiền sau giải ngân, upload giả mạo MIME, IDOR/sửa sản phẩm đang đấu giá) đã được khắc phục và kiểm thử lại.
- **Khuyến nghị:**
  1. Commit bản vá cùng migration V5 và tài liệu kiểm thử đã cập nhật.
  2. Khi vận hành/CI: chạy `mvn test -Dtest='!TestServerRunner,!AuctionApplicationTests'` cho unit test; dùng `run_all.bat` hoặc `spring-boot:run` cho server thủ công/E2E (không chạy `TestServerRunner` trong CI).
  3. Nên bổ sung kiểm thử tự động end-to-end (Selenium/Playwright) cho WebSocket realtime và giao diện các luồng chính.
