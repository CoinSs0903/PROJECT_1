# TỔNG HỢP KIẾN THỨC CẦN NHỚ — ĐỒ ÁN `PROJECT_1`
**Đề tài:** Hệ Thống Đấu Giá Trực Tuyến Tự Động (Online Auction System)  
**Học phần:** Phát Triển Phần Mềm Hướng Đối Tượng (PTPMHĐT / OOAD)

---

## 1. TỔNG QUAN & CÔNG NGHỆ SỬ DỤNG
- **Ngôn ngữ & Framework:** Java 17, Spring Boot 4.1 (Hibernate 7), Spring Security 6.
- **Cơ sở dữ liệu:** MariaDB / MySQL (XAMPP cổng `3306`), quản lý schema bằng **Flyway Migration** (`V1`, `V2`, `V3`).
- **Realtime:** WebSocket (**STOMP over SockJS**) tại endpoint `/ws-auction`.
- **Giao diện (Frontend):** Thymeleaf + Bootstrap 5 (Sakai Workspace UI, `border-radius: 0`, bảng màu `#0f5c57` / `#1e2328` / `#d97706`).
- **Kiểm thử:** 12 bộ kiểm thử JUnit 5 trong `backend/src/test/` (chạy qua `run-tests.bat`).
- **Khởi chạy nhanh:** `start-web.bat` (tự bật MySQL, giải phóng port `8080`, chạy web).

---

## 2. KIẾN TRÚC HỆ THỐNG: MODULAR MONOLITH
Hệ thống được tổ chức thành **12 module** theo domain trong `com.auction.*`:
- **Nghiệp vụ chính:** `auction`, `bidding`, `catalog`, `order`, `wallet`, `user`, `complaint`
- **Hỗ trợ & Hạ tầng:** `notification`, `realtime`, `audit`, `system`, `common`

**Quy tắc giao tiếp liên module:**
1. **Facade Pattern:** Các module chỉ gọi nhau qua interface Facade (`WalletFacade`, `NotificationFacade`, `SystemConfigFacade`, `AuditLogFacade`), **không** phụ thuộc trực tiếp vào `Repository` của module khác.
2. **Domain Events (`ApplicationEventPublisher`):** Giao tiếp bất đồng bộ qua sự kiện (`AuctionCreatedEvent`, `ProxyBidPlacedEvent`, `OutbidEvent`, `AuctionSoldEvent`, `AuctionUnsoldEvent`, `OrderPaidEvent`, `OrderDefaultedEvent`).

---

## 3. CÁC CƠ CHẾ NGHIỆP VỤ CỐT LÕI (TRỌNG TÂM BẢO VỆ)

### 3.1. Instant Bidding & Chống gian lận
- **Instant Bidding (`BR-01`):** Không thu tiền cọc và không yêu cầu đăng ký hồ sơ trước; mọi tài khoản hợp lệ đều có thể đặt giá ngay.
- **Cấm Self-bidding (`BR-02`):** Seller không được đặt giá hoặc Mua ngay trên chính phiên do mình tạo.
- **Ẩn danh lịch sử bid (`BR-24`):** Tên người đặt giá hiển thị công khai dạng che giấu `u***1` (`StringUtil`).

### 3.2. Thuật toán Proxy Bidding (Đấu giá tự động)
- Người mua nhập **Max Bid (`max_amount`)** bí mật. Server **không bao giờ** trả `max_amount` ra API công khai hay WebSocket (`BR-04`).
- Hệ thống tự động so khớp `max_amount` mới với `max_amount` cao nhất hiện tại:
  - Nếu `Max Bid mới <= Max Bid người dẫn đầu`: Người cũ vẫn dẫn đầu, giá công khai nhảy lên `Max Bid mới + bước giá`.
  - Nếu `Max Bid mới > Max Bid người dẫn đầu`: Người mới dẫn đầu, giá công khai nhảy lên `Max Bid người cũ + bước giá`.
- **Bằng giá trần (`BR-06`):** Nếu 2 người đặt cùng `max_amount`, người gửi lệnh trước (theo `DATETIME(3)` mili-giây) được ưu tiên dẫn đầu.
- **Bảng bước giá cố định 4 bậc (`BR-03` - `MoneyUtil`):**
  - $\le$ 100.000 đ: bước **5.000 đ**
  - > 100.000 – 1.000.000 đ: bước **20.000 đ**
  - > 1.000.000 – 10.000.000 đ: bước **100.000 đ**
  - > 10.000.000 đ: bước **500.000 đ**

### 3.3. Reserve Price (Giá sàn ẩn) & Buy It Now (Mua ngay)
- **Reserve Price (`BR-07`, `BR-08`):** Người mua chỉ thấy nhãn *"Chưa đạt giá sàn"* hoặc *"Đã đạt giá sàn"*. Hết giờ mà `is_reserve_met = FALSE` $\rightarrow$ phiên kết thúc `ENDED_UNSOLD`.
- **Buy It Now (`BR-09`, `BR-10`):** Mua đứt tức thì, đóng phiên sang `ENDED_SOLD` và sinh `Order`. Nút Mua ngay ẩn đi trong 2 trường hợp:
  1. Phiên **không** cài giá sàn: ẩn ngay sau lượt bid hợp lệ đầu tiên.
  2. Phiên **có** cài giá sàn: chỉ ẩn khi có lượt bid đạt/vượt ngưỡng giá sàn.

### 3.4. Hard-close & Xử lý đồng thời (Concurrency Control)
- **Hard-close (`BR-12`):** Phiên kết thúc đúng `end_time`, không gia hạn thêm giờ.
- **Chống Sniping giây cuối:** Dùng khóa bi quan Database `PESSIMISTIC_WRITE` (`SELECT ... FOR UPDATE`) trên dòng phiên đấu giá.
- **Lưu ý kỹ thuật MariaDB:** Phải cấu hình `org.hibernate.dialect.MariaDBDialect` để Hibernate sinh `FOR UPDATE` chuẩn (tránh `FOR UPDATE OF <alias>` của MySQL 8+ gây lỗi trên MariaDB XAMPP).

### 3.5. Ví bảo chứng (Escrow Wallet) & Dòng tiền
- Tiền lưu kiểu **`BIGINT`** (đơn vị VNĐ) để tránh sai số dấu phẩy động; ràng buộc `CHECK (available_balance >= 0)`.
- **Idempotency:** Cột `idempotency_key UNIQUE` trong `transactions` chống trừ/cộng tiền 2 lần khi mạng retry.
- **Append-only:** Các bảng `transactions`, `bids`, `audit_logs` chỉ thêm mới, không `UPDATE`/`DELETE`.
- **Công thức tài chính (`BR-22`, `BR-23`):**
  - Buyer thanh toán vào ví bảo chứng: `total_amount = final_price + shipping_fee`.
  - Khi đơn `COMPLETED`, sàn thu **5% hoa hồng trên `final_price`** (vào ví `SYSTEM_REVENUE`), giải ngân cho Seller: **`95% * final_price + 100% * shipping_fee`** (không đánh phí sàn lên tiền ship).

### 3.6. Xử lý sau phiên, Bùng hàng & Khiếu nại
- **Hạn thanh toán (`BR-16`, `BR-18`):** 72 giờ. Quá hạn $\rightarrow$ `CANCELLED_UNPAID` + phạt **1 gậy (Unpaid Item Strike)**. Tích lũy **3 gậy** bị cấm tham gia đấu giá.
- **Quyền của Seller khi bị bùng hàng:**
  1. **Relist (`BR-19`):** Tạo phiên mới từ `item_id` cũ (bảng `auctions` bỏ `UNIQUE(item_id)` để 1 Item có quan hệ 1-N với Auctions).
  2. **Second Chance Offer (`BR-20`):** Chào bán người về nhì ở mức `max_amount` mà chính người thứ 2 đã đặt ($\ge$ giá sàn nếu có), hạn phản hồi **24 giờ**.
- **Khiếu nại (`BR-23`):** Buyer khiếu nại trong **7 ngày** $\rightarrow$ đơn chuyển `DISPUTED` (khóa giải ngân) $\rightarrow$ Seller có **48 giờ** nộp bằng chứng đối chất $\rightarrow$ quá 48h không phản hồi thì xử Buyer thắng và hoàn `total_amount`.

---

## 4. MÁY TRẠNG THÁI (STATE MACHINES)
1. **`AuctionStateMachine`:**
   - `DRAFT` $\rightarrow$ `SCHEDULED` / `ACTIVE`
   - `SCHEDULED` $\rightarrow$ `ACTIVE` (Scheduler) / `CANCELED`
   - `ACTIVE` (có sub-state `RESERVE_NOT_MET` $\rightarrow$ `RESERVE_MET`) $\rightarrow$ `ENDED_SOLD` / `ENDED_UNSOLD` / `CANCELED` (chỉ khi `bid_count = 0` hoặc Admin hủy)
   - `ENDED_UNSOLD` $\rightarrow$ `ACTIVE` (Relist phiên mới)
2. **`OrderStateMachine`:**
   - `AWAITING_PAYMENT` $\rightarrow$ `PAID` (Escrow) / `CANCELLED_UNPAID` (quá 72h)
   - `PAID` $\rightarrow$ `SHIPPED` $\rightarrow$ `DELIVERED` (Buyer xác nhận hoặc auto sau 7 ngày) $\rightarrow$ `COMPLETED` (giải ngân)
   - `SHIPPED` / `DELIVERED` $\rightarrow$ `DISPUTED` $\rightarrow$ `COMPLETED` (Seller thắng) / `REFUNDED` (Buyer thắng)

---

## 5. CƠ SỞ DỮ LIỆU (14 BẢNG CHUẨN HÓA)
1. **Người dùng & Ví:** `users`, `wallets`, `transactions`
2. **Danh mục & Hàng hóa:** `categories` (cây cha-con), `items`, `item_images`
3. **Đấu giá:** `auctions`, `proxy_bids` (`UNIQUE(auction_id, bidder_id)`), `bids`
4. **Đơn hàng & Đánh giá:** `orders` (`UNIQUE(auction_id)`), `reviews` (`rating 1..5`)
5. **Vận hành:** `notifications`, `complaints`, `system_configs`

---

## 6. BẢO MẬT, REALTIME & SCHEDULER
- **Spring Security 6:** Xác thực Session, mật khẩu băm `BCrypt`; phân quyền `ROLE_USER` (kiêm Buyer & Seller) và `ROLE_ADMIN` (ẩn menu mua/bán trên giao diện Admin).
- **Kênh WebSocket STOMP (`/ws-auction`):**
  - Broadcast: `/topic/auctions/{id}` (giá mới, số lượt bid, người dẫn đầu ẩn danh), `/topic/auctions/{id}/ended`.
  - Private: `/user/queue/notifications` (bị vượt giá `OUTBID`, thắng phiên `AUCTION_WON`, thanh toán).
- **5 Scheduler Tasks tự động:**
  1. `OpenScheduledAuctionTask` (mỗi **10 giây**): mở phiên `SCHEDULED` $\rightarrow$ `ACTIVE`.
  2. `CloseExpiredAuctionTask` (mỗi **5 giây**): đóng phiên hết giờ $\rightarrow$ `ENDED_SOLD`/`ENDED_UNSOLD` + sinh `Order`.
  3. `AuctionEndingReminderTask` (mỗi **1 phút**): nhắc phiên còn 14–15 phút.
  4. `OrderPaymentTimeoutTask` (mỗi **1 phút**): hủy đơn quá 72h + cộng 1 Unpaid Strike.
  5. `AutoConfirmDeliveredOrderTask` (mỗi **1 giờ**): tự động hoàn tất & giải ngân đơn `SHIPPED` quá 7 ngày.

---

## 7. CÂU HỎI VẤN ĐÁP THƯỜNG GẶP (GỢI Ý TRẢ LỜI)
1. **Tại sao chọn Modular Monolith thay vì Microservices?**  
   $\rightarrow$ Đảm bảo ranh giới module rõ ràng qua Facade/Event (dễ bảo trì, dễ tách sau này), nhưng vẫn giữ được ACID Transaction giữa Auction–Bidding–Wallet–Order và triển khai 1-click trên Local.
2. **Làm sao chống race condition khi nhiều người đặt giá ở giây cuối?**  
   $\rightarrow$ Khóa bi quan `PESSIMISTIC_WRITE` (`SELECT ... FOR UPDATE`) trên bản ghi `Auction` kết hợp `DATETIME(3)` để phân định thứ tự mili-giây.
3. **Làm sao đảm bảo ví tiền không bị trừ 2 lần hoặc âm số dư?**  
   $\rightarrow$ Dùng `BIGINT` (VNĐ), `CHECK (available_balance >= 0)` ở DB, `@Transactional`, `idempotency_key UNIQUE` và bảng `transactions` chỉ ghi thêm (append-only).
4. **Tại sao bảng `auctions` không đặt `UNIQUE(item_id)`?**  
   $\rightarrow$ Để hỗ trợ tính năng **Relist** (một món hàng có thể đấu giá lại nhiều lần nếu phiên trước `ENDED_UNSOLD` hoặc bị hủy đơn).
