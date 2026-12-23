# Bug Report — Online Auction System (PROJECT_1)

> **Mục đích:** Ghi nhận các lỗi đã phát hiện trong quá trình kiểm thử để AI Agent / Developer theo dõi và xác minh lại sau khi sửa.
> **Lần cập nhật gần nhất:** 22/12/2026 — đã sửa và kiểm thử lại toàn bộ các lỗi dưới đây.

---

## Danh sách lỗi đã ghi nhận

### BUG-001: Phiên đấu giá `SCHEDULED` không tự động chuyển sang `ACTIVE` khi đến giờ mở
- **Mức độ nghiêm trọng (Severity):** Critical / High
- **Trạng thái:** Verified (Đã sửa và kiểm thử lại)
- **Test Case liên quan:** `TC-AUC-05`, `TC-AUC-06`, `TC-AUC-07`, `TC-AUC-08`, `TC-ORD-03`
- **Vị trí mã nguồn:** `backend/src/main/java/com/auction/auction/scheduler/AuctionScheduler.java`
  - `processScheduledAuctions()` gọi nội bộ `activateSingleAuction(...)`; `processExpiredAuctions()` gọi nội bộ `closeSingleAuction(...)`.
- **Mô tả lỗi:**
  Khi tạo phiên đấu giá ở trạng thái `SCHEDULED` và đã qua thời gian `startTime`, hệ thống không tự động chuyển phiên sang `ACTIVE` dù người dùng đã F5 hoặc đổi tài khoản.
- **Nguyên nhân gốc rễ (Root Cause):**
  Lời gọi nội bộ cùng class (`this.activateSingleAuction(...)`) bỏ qua Spring AOP proxy nên `@Transactional` không được kích hoạt; khi gọi `auctionRepository.findByIdForUpdate(...)` (khóa bi quan) sẽ lỗi vì không có transaction đang hoạt động, bị `try-catch` nuốt.
- **Cách khắc phục:**
  Dùng self-injection qua proxy (`@Autowired @Lazy AuctionScheduler self`) để gọi `self.activateSingleAuction(...)` / `self.closeSingleAuction(...)` / `self.cancelUnpaidOrder(...)`, đảm bảo `@Transactional` và khóa `PESSIMISTIC_WRITE` hoạt động đúng. Đồng thời bổ sung dọn/hoàn tiền đóng băng (escrow) và xóa cache khi scheduler đổi trạng thái.
- **Cách xác minh:**
  Phiên `SCHEDULED` có `startTime <= now` tự chuyển `ACTIVE` (audit `AUCTION_ACTIVATED`); phiên `ACTIVE` hết hạn tự chuyển `ENDED_SOLD` (tạo Order) hoặc `ENDED_UNSOLD` (không tạo Order, hoàn frozen); đơn quá hạn chuyển `CANCELLED_UNPAID` kèm strike.

---

### BUG-002: Thiếu cơ chế Escrow/đóng băng ví khi đặt giá (Proxy Bidding)
- **Mức độ nghiêm trọng:** Critical
- **Trạng thái:** Verified (Đã sửa và kiểm thử lại)
- **Test Case liên quan:** `TC-WAL-05` → `TC-WAL-09`, `TC-BID-08`, `TC-AUC-08`, `TC-AUC-09`
- **Vị trí mã nguồn:**
  - `backend/src/main/resources/db/migration/V5__add_wallet_frozen_balance.sql`
  - `backend/src/main/java/com/auction/wallet/entity/Wallet.java`
  - `backend/src/main/java/com/auction/wallet/service/WalletService.java`
  - `backend/src/main/java/com/auction/wallet/facade/WalletFacade.java`
  - `backend/src/main/java/com/auction/bidding/service/ProxyBiddingService.java`
  - `backend/src/main/java/com/auction/auction/scheduler/AuctionScheduler.java`
  - `backend/src/main/java/com/auction/order/service/OrderService.java`
  - `backend/src/main/java/com/auction/system/controller/AdminController.java`
- **Mô tả lỗi:**
  Người dùng có số dư `0 đ` vẫn đặt giá thành công; tiền không bị đóng băng khi bid nên không đảm bảo khả năng thanh toán, không có giao dịch `FREEZE_BID`/`UNFREEZE_BID`; khi đơn hàng thanh toán không phân biệt tiền đang đóng băng với số dư khả dụng.
- **Nguyên nhân gốc rễ:**
  Mô hình ví chỉ có `available_balance`, chưa có `frozen_balance` và chưa tích hợp escrow vào luồng bid/close/pay/cancel.
- **Cách khắc phục:**
  - Thêm cột `frozen_balance` (V5, mặc định 0, check `>= 0`), enum `TransactionType.FREEZE_BID`/`UNFREEZE_BID`, các hàm `freezeFunds`/`unfreezeFunds`/`getFrozenBalance` (idempotent theo `idempotencyKey`).
  - Khi bid: đóng băng mức trần (hoặc phần chênh khi tự nâng giá); khi bị vượt giá: hoàn tiền frozen cho người cũ; khi retract: hoàn tiền và đóng băng lại cho leader mới; khi bid thấp hơn leader: kiểm tra đủ số dư rồi hoàn ngay.
  - Khi đóng phiên có người thắng: giữ đúng `current_price` trong frozen, hoàn phần dư; khi `ENDED_UNSOLD` hoặc Admin hủy phiên: hoàn toàn bộ frozen; khi đơn quá hạn/hủy: hoàn frozen (chỉ với đơn `AUCTION_WIN`).
  - Khi thanh toán đơn thắng đấu giá: giải phóng frozen của đơn rồi trừ tổng tiền (giá hàng + phí ship) từ khả dụng; đơn `BUY_IT_NOW` trừ trực tiếp không đụng frozen của phiên khác.
  - Hiển thị số tiền đang đóng băng tại `/wallet`.
- **Cách xác minh (live):**
  Bid `300.000 đ`: khả dụng `-300.000`, frozen `+300.000`. Người khác bid `500.000`: người cũ hoàn đủ, người mới frozen `500.000`. Chốt phiên giá `420.000`: frozen còn đúng `420.000`. Thanh toán kèm phí ship `30.000`: khả dụng chỉ giảm thêm `30.000`, frozen về `0`.

---

### BUG-003: Hoàn tiền khiếu nại sau khi đơn đã `COMPLETED`/đã giải ngân
- **Mức độ nghiêm trọng:** Critical (thất thoát tài chính)
- **Trạng thái:** Verified (Đã sửa và kiểm thử lại)
- **Test Case liên quan:** `TC-ORD-04`, `TC-ORD-05`
- **Vị trí mã nguồn:** `backend/src/main/java/com/auction/complaint/service/ComplaintService.java`, `backend/src/main/java/com/auction/system/controller/AdminController.java`
- **Mô tả lỗi:**
  Đơn đã `COMPLETED` (Seller đã nhận giải ngân) vẫn được Admin chấp nhận hoàn tiền cho Buyer, khiến Buyer nhận thêm tiền ngoài quỹ bảo chứng. Ngoài ra, khi `resolveComplaint` ném lỗi, `/admin/complaints/{id}/resolve` không bắt ngoại lệ nên trả trang lỗi HTTP 200.
- **Cách khắc phục:**
  Chỉ cho hoàn tiền tự động khi đơn ở trạng thái `PAID`/`SHIPPED` (tiền còn trong quỹ bảo chứng); đơn `COMPLETED` hoặc trạng thái khác bị từ chối với thông báo rõ ràng; khi hoàn tiền thành công cập nhật đơn sang `REFUNDED`; bọc try/catch tại controller để redirect flash lỗi thay vì trang lỗi.
- **Cách xác minh:**
  Đơn `COMPLETED` khiếu nại + Admin chọn hoàn tiền: bị chặn, ví Buyer/Seller không đổi, khiếu nại vẫn `PENDING`, hiển thị lỗi. Đơn `PAID` hoàn tiền thành công `+total_amount`, đơn `REFUNDED`, khiếu nại `RESOLVED`; xử lý lại lần 2 không hoàn trùng.

---

### BUG-004: Upload file giả mạo MIME/đuôi ảnh được chấp nhận
- **Mức độ nghiêm trọng:** High (Security)
- **Trạng thái:** Verified (Đã sửa và kiểm thử lại)
- **Test Case liên quan:** `TC-CAT-04`
- **Vị trí mã nguồn:** `backend/src/main/java/com/auction/common/service/FileStorageService.java`
- **Mô tả lỗi:**
  File `.exe` thường bị chặn theo đuôi, nhưng file thực thi đổi đuôi thành `.png` (hoặc gửi kèm `Content-Type: image/png`) vẫn được lưu vào `uploads/`.
- **Cách khắc phục:**
  Kiểm tra magic bytes nội dung file (JPEG/PNG/GIF/BMP/WEBP), chỉ lưu với đuôi tương ứng phát hiện được; vẫn chặn phần mở rộng nguy hiểm, giới hạn 10MB.
- **Cách xác minh:**
  Upload `evil.png` chứa bytes `MZ...`: bị từ chối, không tạo item/file. Upload PNG 1x1 thật: thành công, lưu `/uploads/{uuid}.png`.

---

### BUG-005: Danh sách mặt hàng tự động xóa sản phẩm & thiếu chức năng sửa/xóa
- **Mức độ nghiêm trọng:** High
- **Trạng thái:** Verified (Đã sửa và kiểm thử lại)
- **Test Case liên quan:** `TC-CAT-06`, `TC-CAT-07`, `TC-CAT-08`
- **Vị trí mã nguồn:** `backend/src/main/java/com/auction/catalog/controller/ItemController.java`, `backend/src/main/java/com/auction/catalog/service/CatalogService.java`, `backend/src/main/resources/templates/catalog/item-detail.html`
- **Mô tả lỗi:**
  `GET /items` tự động xóa mọi sản phẩm chưa có phiên đấu giá khỏi DB; Seller không có chức năng sửa/xóa sản phẩm; có thể sửa ảnh/thông tin sản phẩm đang trong phiên `ACTIVE`/`SCHEDULED`.
- **Cách khắc phục:**
  Bỏ logic auto-delete; thêm `/items/{id}/update` và `/items/{id}/delete` (chỉ chủ sở hữu); chặn cập nhật/xóa/ảnh khi sản phẩm có phiên `ACTIVE`/`SCHEDULED` ở cả controller và service; bổ sung form sửa/xóa trên trang chi tiết sản phẩm.
- **Cách xác minh:**
  Sản phẩm không có phiên vẫn tồn tại sau khi mở `/items`; sửa/xóa thành công bởi chủ; người khác (IDOR) bị chặn; sản phẩm có phiên `ACTIVE` không sửa/xóa được.

---

### BUG-006: Validation giá khởi điểm `0`/âm và lỗi xử lý ngoại lệ 404/500
- **Mức độ nghiêm trọng:** Medium
- **Trạng thái:** Verified (Đã sửa và kiểm thử lại)
- **Test Case liên quan:** `TC-AUC-03`, `TC-AUC-10`, `TC-CAT-05`
- **Vị trí mã nguồn:** `backend/src/main/java/com/auction/catalog/controller/ItemController.java`, `backend/src/main/java/com/auction/auction/service/AuctionService.java`, `backend/src/main/java/com/auction/system/controller/AdminController.java`, `backend/src/main/java/com/auction/common/exception/GlobalExceptionHandler.java`
- **Mô tả lỗi:**
  `startingPrice = 0` được chấp nhận; `/auctions/999999` và `/orders/999999` trả HTTP 200 kèm trang lỗi; `/api/auctions/999999` trả HTTP 500 thay vì 404.
- **Cách khắc phục:**
  Validate `startingPrice > 0` (bước giá hệ thống tự tính theo bậc, bỏ qua `stepPrice` tùy ý); `GlobalExceptionHandler` phân loại lỗi not-found/business theo `AppException`, `IllegalArgumentException`, `IllegalStateException`: API trả JSON đúng HTTP 404/400, web trả `error.html` với HTTP status 404/400 tương ứng.
- **Cách xác minh:**
  Tạo sản phẩm với `startingPrice=0` bị từ chối, không tạo bản ghi; `/auctions/999999` và `/orders/999999` trả HTTP 404; `/api/auctions/999999` và `/api/items/999999` trả HTTP 404 JSON.

---

### BUG-007: Cache danh mục/phiên đấu giá bị cũ sau khi Admin cập nhật
- **Mức độ nghiêm trọng:** Medium
- **Trạng thái:** Verified (Đã sửa và kiểm thử lại)
- **Test Case liên quan:** `TC-ADM-01`, `TC-CAT-09`
- **Vị trí mã nguồn:** `backend/src/main/java/com/auction/common/config/CacheInvalidator.java` (mới), `AdminController.java`, `AuctionService.java`, `ProxyBiddingService.java`, `AuctionScheduler.java`, `OrderService.java`
- **Mô tả lỗi:**
  Danh mục mới tạo không xuất hiện ngay ở `/api/categories` do cache `CATEGORIES` TTL 300s; cache tìm kiếm/phiên `SCHEDULED` cũng không được xóa khi tạo/duyệt/bid/đóng phiên.
- **Cách khắc phục:**
  Thêm `CacheInvalidator` chủ động xóa cache `CATEGORIES` sau create/update/delete danh mục và xóa cache `AUCTION_SEARCH`/`SCHEDULED_AUCTIONS` sau các thao tác làm thay đổi dữ liệu phiên (tạo, gửi duyệt, duyệt/từ chối, hủy, bid/retract, chuyển trạng thái, relist, mua ngay).
- **Cách xác minh:**
  Gọi `/api/categories` (làm đầy cache) → Admin tạo danh mục mới → gọi `/api/categories` thấy danh mục mới ngay lập tức.

---

### BUG-008: Thiếu chức năng xuất báo cáo Excel & PDF
- **Mức độ nghiêm trọng:** High (thiếu tính năng theo SRS)
- **Trạng thái:** Verified (Đã sửa và kiểm thử lại)
- **Test Case liên quan:** `TC-ADM-04`, `TC-ADM-05`
- **Vị trí mã nguồn:** `backend/pom.xml` (Apache POI 5.3.0, OpenPDF 2.0.3), `backend/src/main/java/com/auction/system/service/ReportExportService.java` (mới), `AdminController.java`, `templates/admin/dashboard.html`
- **Mô tả lỗi:**
  Admin không có chức năng/nút xuất báo cáo Excel/PDF; dashboard chỉ hiển thị số liệu trên web.
- **Cách khắc phục:**
  Thêm `GET /admin/export/excel` và `GET /admin/export/pdf` (yêu cầu role ADMIN, trả `Content-Disposition: attachment`), xuất tổng quan (chờ duyệt, kho hàng, phiên, đơn, quỹ bảo chứng, doanh thu phí sàn), danh sách đơn hàng và phiên đấu giá; PDF dùng font Unicode hỗ trợ tiếng Việt (Arial/Segoe UI/DejaVu); thêm nút trên dashboard.
- **Cách xác minh:**
  `/admin/export/excel` trả 200, `application/vnd.openxmlformats-officedocument.spreadsheetml.sheet`, magic `PK`; `/admin/export/pdf` trả 200, `application/pdf`, magic `%PDF`, file hợp lệ.

---

### BUG-009: Trang chi tiết phiên có Buy It Now bị lỗi Thymeleaf
- **Mức độ nghiêm trọng:** High
- **Trạng thái:** Verified (Đã sửa và kiểm thử lại)
- **Test Case liên quan:** `TC-AUC-10`, `TC-BID-10`
- **Vị trí mã nguồn:** `backend/src/main/resources/templates/auction/detail.html`
- **Mô tả lỗi:**
  Khi phiên `ACTIVE` có cấu hình `buyItNowPrice` (`buyItNowAvailable = true`), render trang chi tiết phiên ném `TemplateProcessingException` tại dòng `th:data-price="${T(com.auction.common.util.MoneyUtil).formatVnd(...)}"`, làm response bị cắt ngang/lỗi.
- **Cách khắc phục:**
  Truyền giá trị số trực tiếp `th:data-price="${auction.buyItNowPrice}"` (không gọi static `T()` trong attribute dữ liệu), hiển thị giá đã format ở thẻ `<h4>` như cũ.
- **Cách xác minh:**
  `GET /auctions/{id}` với phiên có Buy It Now trả HTTP 200, đầy đủ nội dung, có nút "Mua Ngay", không có trang lỗi.

---

### BUG-010: `mvn test` bị treo bởi test helper chạy server thủ công
- **Mức độ nghiêm trọng:** Low (test tooling)
- **Trạng thái:** Verified (Đã xử lý khi chạy kiểm thử)
- **Vị trí mã nguồn:** `backend/src/test/java/com/auction/TestServerRunner.java`
- **Mô tả lỗi:**
  `TestServerRunner` bind cổng 8080 cố định và `Thread.sleep(Long.MAX_VALUE)`, được `run_all.bat` gọi riêng bằng `-Dtest=TestServerRunner`; nếu chạy `mvn test` toàn bộ sẽ bị treo/xung đột cổng. Ngoài ra `AuctionApplicationTests` giữ context cache với scheduler thread.
- **Cách xử lý:**
  Không thay đổi hành vi `run_all.bat`; khi chạy unit test sử dụng `mvn test -Dtest='!TestServerRunner,!AuctionApplicationTests'` (43/43 test pass), còn kiểm thử tích hợp chạy trực tiếp server qua `spring-boot:run` hoặc `run_all.bat`.

---

## Mẫu ghi nhận lỗi mới (Dành cho AI Agent thêm khi test)

```markdown
### BUG-XXX: [Tiêu đề ngắn gọn]
- **Mức độ nghiêm trọng (Severity):** Critical / High / Medium / Low
- **Trạng thái:** Open / Fixed / Verified
- **Test Case liên quan:** TC-XXX-XX
- **Vị trí mã nguồn:** `đường/dẫn/file.java`
- **Mô tả lỗi:** ...
- **Nguyên nhân gốc rễ:** ...
- **Cách tái hiện:** ...
```
