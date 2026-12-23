# Test Cases — Online Auction System (PROJECT_1)

> **Mục đích:** Bộ kịch bản kiểm thử hồi quy (Regression Test) toàn diện bao phủ gần như toàn bộ hệ thống, dành cho AI Agent hoặc Tester chạy lại mỗi khi có thay đổi mã nguồn.
> **Môi trường:** `http://localhost:8080` | Database: `auction_db` (MySQL/MariaDB)
> **Tài khoản mẫu:**
> - Admin: `admin` / `admin123`
> - Seller: `seller1` / `123456`
> - Buyer: `buyer1` / `123456`

---

## 1. Phân hệ Tài khoản, Hồ sơ & Bảo mật (`user` / `security`)

| ID | Tên Test Case | Loại | Điều kiện tiên quyết | Các bước thực hiện | Kết quả mong đợi |
|---|---|---|---|---|---|
| **TC-AUTH-01** | Đăng nhập thành công theo từng vai trò | Happy | Tài khoản `admin`, `seller1`, `buyer1` tồn tại | 1. Truy cập `/login`<br>2. Nhập username/password hợp lệ<br>3. Nhấn Đăng nhập | Chuyển hướng đúng trang (`/admin` với Admin, trang chủ với Buyer/Seller), hiển thị đúng tên & role trên navbar. |
| **TC-AUTH-02** | Đăng nhập sai mật khẩu | Negative | `buyer1` tồn tại | 1. Truy cập `/login`<br>2. Nhập `buyer1` và mật khẩu sai<br>3. Nhấn Đăng nhập | Giữ nguyên `/login`, báo lỗi thông tin đăng nhập không hợp lệ, không cấp session. |
| **TC-AUTH-03** | Đăng nhập với username không tồn tại | Negative | Không | 1. Nhập username không có trong DB<br>2. Nhấn Đăng nhập | Báo lỗi đăng nhập, không lộ thông tin tài khoản tồn tại hay không. |
| **TC-AUTH-04** | Đăng nhập khi để trống username/password | Validation | Không | 1. Bỏ trống trường input<br>2. Nhấn Đăng nhập | Hiển thị cảnh báo yêu cầu nhập đầy đủ thông tin. |
| **TC-AUTH-05** | Đăng xuất (Logout) thành công | Happy | Đang đăng nhập | 1. Nhấn nút Đăng xuất | Hủy session, redirect về `/login` hoặc trang chủ; nhấn Back không xem lại được trang yêu cầu đăng nhập. |
| **TC-AUTH-06** | Đăng ký tài khoản mới thành công | Happy | Username & email chưa tồn tại | 1. Truy cập `/register`<br>2. Nhập thông tin hợp lệ<br>3. Nhấn Đăng ký | Tạo user thành công, mật khẩu được mã hóa (BCrypt), tự động khởi tạo ví `Wallet` với số dư `0 đ`. |
| **TC-AUTH-07** | Đăng ký trùng username | Negative | `buyer1` đã tồn tại | 1. Nhập username `buyer1` ở `/register` | Từ chối, báo lỗi username đã được sử dụng. |
| **TC-AUTH-08** | Đăng ký trùng email | Negative | Email của `buyer1` đã tồn tại | 1. Nhập email trùng ở `/register` | Từ chối, báo lỗi email đã tồn tại. |
| **TC-AUTH-09** | Đăng ký với mật khẩu quá ngắn / không khớp xác nhận | Validation | Không | 1. Nhập mật khẩu `< 6` ký tự hoặc confirm sai | Báo lỗi validation, không tạo tài khoản. |
| **TC-AUTH-10** | Cập nhật hồ sơ cá nhân | Happy | Đang đăng nhập `buyer1` | 1. Vào trang Hồ sơ<br>2. Sửa họ tên/SĐT/địa chỉ và lưu | Lưu thành công, tải lại trang vẫn giữ thông tin mới. |
| **TC-AUTH-11** | Kiểm tra phân quyền RBAC (Buyer vào `/admin`) | Security | Đăng nhập `buyer1` | 1. Truy cập trực tiếp `/admin` | Trả về `403 Forbidden` hoặc redirect về trang lỗi/trang chủ. |
| **TC-AUTH-12** | Kiểm tra phân quyền RBAC (Chưa đăng nhập vào trang nội bộ) | Security | Chưa đăng nhập | 1. Truy cập `/wallet`, `/orders`, `/items/new`, `/admin` | Redirect về `/login`. |
| **TC-AUTH-13** | Kiểm tra IDOR (Xem/sửa tài nguyên của user khác) | Security | `buyer1` đăng nhập, có đơn hàng của `buyer2` | 1. Truy cập `/orders/{id_của_buyer2}` hoặc sửa sản phẩm của seller khác | Hệ thống từ chối truy cập, không lộ dữ liệu của người khác. |
| **TC-AUTH-14** | Tài khoản bị khóa/đình chỉ bởi Admin | Security | Admin đã khóa `buyer1` | 1. Thử đăng nhập bằng `buyer1` | Từ chối đăng nhập, thông báo tài khoản bị khóa. |
| **TC-AUTH-15** | Kiểm tra XSS trong trường văn bản (tên sản phẩm/bình luận) | Security | Đang đăng nhập | 1. Nhập `<script>alert(1)</script>` vào mô tả/hồ sơ/khiếu nại | HTML được escape khi hiển thị, không chạy mã script. |

---

## 2. Phân hệ Ví tiền & Giao dịch (`wallet`)

| ID | Tên Test Case | Loại | Điều kiện tiên quyết | Các bước thực hiện | Kết quả mong đợi |
|---|---|---|---|---|---|
| **TC-WAL-01** | Nạp tiền vào ví thành công | Happy | Đăng nhập `buyer1` | 1. Vào `/wallet`<br>2. Nhập `5.000.000`<br>3. Xác nhận | Số dư khả dụng tăng `5.000.000 đ`, tạo bản ghi giao dịch `DEPOSIT`. |
| **TC-WAL-02** | Nạp tiền với số âm / `0` / chữ | Negative | Đăng nhập `buyer1` | 1. Nhập `-100000`, `0`, hoặc `abc` | Từ chối, báo lỗi validation, số dư không đổi. |
| **TC-WAL-03** | Rút tiền hợp lệ | Happy | Khả dụng `>= 1.000.000 đ` | 1. Rút `500.000 đ` tại `/wallet` | Khả dụng giảm `500.000 đ`, ghi nhận giao dịch `WITHDRAW`. |
| **TC-WAL-04** | Rút tiền vượt quá số dư khả dụng | Negative | Khả dụng `500.000 đ` (dù có tiền đóng băng) | 1. Rút `600.000 đ` | Từ chối, báo không đủ số dư khả dụng. |
| **TC-WAL-05** | Đóng băng tiền (Escrow) khi đặt giá | Happy | Khả dụng `>= 1.000.000 đ` | 1. Đặt giá `1.000.000 đ` vào phiên `ACTIVE` | Khả dụng giảm `1.000.000 đ`, frozen tăng `1.000.000 đ`, có log giao dịch. |
| **TC-WAL-06** | Nâng giá bởi chính người đang dẫn đầu | Edge | `buyer1` đang dẫn đầu mức `500.000 đ` | 1. `buyer1` nâng giá trần lên `800.000 đ` | Chỉ đóng băng thêm phần chênh lệch `300.000 đ`, không bị đóng băng trùng `1.300.000 đ`. |
| **TC-WAL-07** | Hoàn tiền đóng băng khi bị vượt giá | Happy | `buyer1` đang dẫn đầu | 1. `buyer2` đặt giá cao hơn `buyer1` | Tiền frozen của `buyer1` hoàn về khả dụng ngay lập tức. |
| **TC-WAL-08** | Hoàn tiền đóng băng khi phiên bị Admin hủy (`CANCELED`) | Edge | `buyer1` đang dẫn đầu phiên `ACTIVE` | 1. Admin hủy/đình chỉ phiên | Hoàn trả 100% tiền frozen về khả dụng cho `buyer1`. |
| **TC-WAL-09** | Hoàn tiền khi phiên kết thúc nhưng không đạt `reservePrice` | Edge | `buyer1` bid cao nhất nhưng `< reservePrice` | 1. Chờ phiên hết giờ | Phiên đóng `ENDED_UNSOLD`, tiền frozen của `buyer1` được hoàn lại. |
| **TC-WAL-10** | Giải ngân tiền & thu phí sàn 5% khi hoàn tất đơn | Happy | Đơn hàng chuyển `COMPLETED` | 1. Kiểm tra ví Seller và ví `SYSTEM_REVENUE` | Seller nhận `95%` giá bán (+ phí ship nếu có), `SYSTEM_REVENUE` nhận `5%` phí sàn. |
| **TC-WAL-11** | Tính toàn vẹn lịch sử giao dịch | Audit | Thực hiện nạp, bid, hoàn tiền, rút | 1. Xem lịch sử tại `/wallet` | Tổng các biến động khớp chính xác 100% với số dư khả dụng + đóng băng hiện tại. |

---

## 3. Phân hệ Sản phẩm, Ảnh & Tìm kiếm (`catalog`)

| ID | Tên Test Case | Loại | Điều kiện tiên quyết | Các bước thực hiện | Kết quả mong đợi |
|---|---|---|---|---|---|
| **TC-CAT-01** | Seller tạo sản phẩm mới kèm ảnh hợp lệ | Happy | Đăng nhập `seller1` | 1. Vào `/items/new`<br>2. Nhập tên, mô tả, danh mục, tình trạng, upload ảnh (`<= 10MB`) | Tạo thành công, ảnh hiển thị bình thường từ `/uploads/...`. |
| **TC-CAT-02** | Seller tạo sản phẩm không có ảnh (hoặc nhiều ảnh) | Edge | Đăng nhập `seller1` | 1. Upload 0 ảnh hoặc nhiều ảnh (tổng `< 30MB`) | Xử lý mượt, không lỗi 500; ảnh mặc định hiển thị nếu không upload. |
| **TC-CAT-03** | Upload file vượt quá 10MB | Negative | Đăng nhập `seller1` | 1. Upload file ảnh `15MB` | Hệ thống từ chối, báo lỗi vượt quá giới hạn dung lượng. |
| **TC-CAT-04** | Upload file sai định dạng (`.exe`, `.bat`, `.html`) hoặc giả mạo MIME ảnh | Security | Đăng nhập `seller1` | 1. Đính kèm file không phải ảnh<br>2. Thử file `.exe` đổi tên/MIME thành `image/png` | Hệ thống kiểm tra magic bytes, từ chối cả file sai đuôi lẫn file giả mạo MIME; không lưu file thực thi lên thư mục `uploads/`. |
| **TC-CAT-05** | Tạo sản phẩm thiếu trường bắt buộc (tên/danh mục) | Validation | Đăng nhập `seller1` | 1. Bỏ trống tên hoặc danh mục và lưu | Báo lỗi validation, không lưu bản ghi rác. |
| **TC-CAT-06** | Seller xem danh sách "Mặt hàng của tôi" | Happy | `seller1` đã tạo sản phẩm | 1. Truy cập `/items` | Chỉ hiển thị các sản phẩm do `seller1` tạo, kèm trạng thái duyệt đúng; không tự động xóa sản phẩm chưa có phiên đấu giá. |
| **TC-CAT-07** | Seller sửa/xóa sản phẩm chưa lên sàn đấu giá | Happy | Sản phẩm ở trạng thái nháp/chờ duyệt/chưa có phiên | 1. Chỉnh sửa tiêu đề/mô tả qua form trên `/items/{id}` hoặc xóa sản phẩm | Cập nhật/xóa thành công (chỉ chủ sở hữu; chặn IDOR). |
| **TC-CAT-08** | Seller sửa/xóa sản phẩm đang có phiên `ACTIVE`/`SCHEDULED` | Negative | Sản phẩm đang trong phiên đấu giá hoạt động hoặc đã lên lịch | 1. Thử sửa thông tin/ảnh/xóa sản phẩm | Hệ thống chặn thao tác (cả ở controller và service) để bảo vệ tính toàn vẹn phiên đấu giá. |
| **TC-CAT-09** | Tìm kiếm & lọc phiên theo từ khóa / danh mục / trạng thái | Happy | Có nhiều phiên đấu giá | 1. Nhập từ khóa hoặc chọn danh mục ở trang chủ / `/auctions` | Trả về đúng danh sách phù hợp, không lỗi khi từ khóa không có kết quả. |

---

## 4. Phân hệ Phiên đấu giá & Scheduler (`auction` / `scheduler`)

| ID | Tên Test Case | Loại | Điều kiện tiên quyết | Các bước thực hiện | Kết quả mong đợi |
|---|---|---|---|---|---|
| **TC-AUC-01** | Admin duyệt & lên lịch phiên đấu giá | Happy | Có sản phẩm chờ duyệt | 1. Admin vào `/admin` duyệt & đặt `startTime` = hiện tại + 1 phút | Phiên có trạng thái `SCHEDULED` với đúng `startTime`, `endTime`. |
| **TC-AUC-02** | Tạo phiên với `endTime <= startTime` | Validation | Đang tạo phiên | 1. Nhập `endTime` sớm hơn hoặc bằng `startTime` | Từ chối, báo lỗi khoảng thời gian không hợp lệ. |
| **TC-AUC-03** | Tạo phiên với giá khởi điểm `<= 0` | Validation | Đang tạo phiên | 1. Nhập `startingPrice = 0` hoặc `-100` | Từ chối, báo lỗi giá khởi điểm phải lớn hơn 0. Bước giá do hệ thống tự tính theo bậc cố định (`MoneyUtil.calculateBidIncrement`), không nhận `stepPrice` tùy ý từ người dùng. |
| **TC-AUC-04** | Tạo phiên với `reservePrice < startingPrice` | Validation | Đang tạo phiên | 1. Nhập giá sàn thấp hơn giá khởi điểm | Từ chối, báo lỗi validation. |
| **TC-AUC-05** | Scheduler tự động mở phiên (`SCHEDULED` → `ACTIVE`) | Happy | Có phiên `SCHEDULED` với `startTime <= now` | 1. Đợi qua `startTime` tối đa 15 giây<br>2. F5 `/admin` và trang chi tiết phiên | Trạng thái tự động chuyển `ACTIVE`, cho phép đặt giá *(xem `BUG-001`)*. |
| **TC-AUC-06** | Scheduler đóng phiên có người thắng (`ENDED_SOLD`) | Happy | Phiên `ACTIVE` có bid & đạt `reservePrice` | 1. Đợi qua `endTime` tối đa 10 giây | Phiên chuyển `ENDED_SOLD`, tự tạo `Order` (`AWAITING_PAYMENT`). |
| **TC-AUC-07** | Scheduler đóng phiên không có bid (`ENDED_UNSOLD`) | Edge | Phiên `ACTIVE` có `bidCount = 0` | 1. Đợi qua `endTime` tối đa 10 giây | Phiên chuyển `ENDED_UNSOLD`, không tạo `Order`. |
| **TC-AUC-08** | Scheduler đóng phiên không đạt `reservePrice` | Edge | Phiên `ACTIVE` có bid nhưng `< reservePrice` | 1. Đợi qua `endTime` tối đa 10 giây | Phiên chuyển `ENDED_UNSOLD`, hoàn tiền frozen, không tạo `Order`. |
| **TC-AUC-09** | Admin đình chỉ/hủy phiên đang `ACTIVE` hoặc `SCHEDULED` | Happy | Có phiên đang chạy | 1. Admin nhấn Đình chỉ tại `/admin` | Phiên chuyển `CANCELED`, hoàn tiền đóng băng (nếu có) và ghi log kiểm toán. |
| **TC-AUC-10** | Xem trang chi tiết phiên không tồn tại (`/auctions/999999`) | Negative | Không | 1. Truy cập ID không tồn tại | Hiển thị trang lỗi 404 thân thiện (`error.html`), không lộ stack trace. |

---

## 5. Phân hệ Đấu giá, Proxy Bidding & Thời gian thực (`bidding` / `realtime`)

| ID | Tên Test Case | Loại | Điều kiện tiên quyết | Các bước thực hiện | Kết quả mong đợi |
|---|---|---|---|---|---|
| **TC-BID-01** | Đặt giá hợp lệ & cập nhật Real-time qua WebSocket | Happy | Phiên `ACTIVE`, 2 trình duyệt mở cùng phiên | 1. `buyer1` đặt giá hợp lệ<br>2. Quan sát trình duyệt 2 (không F5) | Giá hiện tại & lịch sử bid trên cả 2 trình duyệt tự động cập nhật ngay lập tức. |
| **TC-BID-02** | Proxy Bidding: Tự động đấu giá hộ | Happy | Phiên `ACTIVE`, giá khởi điểm `100.000`; bước giá hệ thống tại mốc `200.000` là `20.000` (`<=100k: 5k`, `<=1M: 20k`, `<=10M: 100k`, `>10M: 500k`) | 1. `buyer1` đặt trần `500.000`<br>2. `buyer2` đặt `200.000` | Hệ thống tự nâng giá `buyer1` lên `220.000` (`200.000 + bước giá 20.000`), `buyer1` vẫn dẫn đầu; `buyer2` được hoàn/không giữ tiền đóng băng. |
| **TC-BID-03** | Proxy Bidding: Người sau đặt vượt giá trần người trước | Edge | `buyer1` giữ trần `500.000` | 1. `buyer2` đặt `600.000` | `buyer2` dẫn đầu ở mức `520.000` (`500.000 + bước giá 20.000`), hoàn tiền đóng băng cho `buyer1`. |
| **TC-BID-04** | Proxy Bidding: Hai người đặt bằng đúng giá trần của nhau | Edge | `buyer1` đã đặt trần `500.000` trước | 1. `buyer2` đặt `500.000` | Người đặt trước (`buyer1`) được ưu tiên thắng thế tại mức `500.000`. |
| **TC-BID-05** | Seller tự đặt giá cho sản phẩm của chính mình | Negative | Đăng nhập `seller1` (chủ phiên) | 1. Gửi request đặt giá vào phiên của mình | Từ chối, báo lỗi không được tự đấu giá. |
| **TC-BID-06** | Đặt giá thấp hơn `currentPrice + bước giá hệ thống` | Negative | Giá hiện tại `200.000` (bước giá hệ thống `20.000`, tối thiểu `220.000`) | 1. `buyer1` đặt `205.000` | Từ chối, báo lỗi giá đặt chưa đạt mức tối thiểu. |
| **TC-BID-07** | Đặt giá bằng đúng `startingPrice` cho lượt bid đầu tiên | Edge | Phiên `ACTIVE`, `bidCount = 0`, KĐ `100.000` | 1. `buyer1` đặt `100.000` | Chấp nhận hợp lệ (tùy rule dự án: `>= startingPrice`). |
| **TC-BID-08** | Đặt giá khi số dư khả dụng không đủ | Negative | Khả dụng `50.000` | 1. Đặt giá `100.000` | Từ chối, báo không đủ số dư, không tạo bid. |
| **TC-BID-09** | Đặt giá khi phiên chưa `ACTIVE` (`SCHEDULED` / `ENDED_*` / `CANCELED`) | Negative | Phiên không `ACTIVE` | 1. Gửi request đặt giá | Từ chối, báo lỗi trạng thái phiên không hợp lệ. |
| **TC-BID-10** | Kiểm thử đồng thời (Concurrency — 2 người bấm cùng lúc) | Concurrency | Phiên `ACTIVE`, `buyer1` & `buyer2` đủ tiền | 1. Gửi 2 request bid / mua ngay cùng lúc trên 1 `auctionId` | Nhờ `PESSIMISTIC_WRITE`, xử lý tuần tự: không ghi đè giá, không trừ tiền sai, không tạo 2 đơn hàng. |

---

## 6. Phân hệ Thông báo (`notification`)

| ID | Tên Test Case | Loại | Điều kiện tiên quyết | Các bước thực hiện | Kết quả mong đợi |
|---|---|---|---|---|---|
| **TC-NOTI-01** | Nhận thông báo khi bị vượt giá | Happy | `buyer1` đang dẫn đầu | 1. `buyer2` đặt giá cao hơn `buyer1`<br>2. Kiểm tra chuông thông báo `buyer1` | Hiển thị thông báo mới báo đã bị vượt giá, badge chưa đọc tăng +1. |
| **TC-NOTI-02** | Nhận thông báo khi thắng/bán thành công | Happy | Phiên kết thúc `ENDED_SOLD` | 1. Kiểm tra thông báo Buyer & Seller | Cả 2 nhận thông báo kết quả phiên đấu giá. |
| **TC-NOTI-03** | Đánh dấu thông báo đã đọc | Happy | Có thông báo chưa đọc | 1. Vào `/notifications` và bấm đánh dấu đã đọc | Trạng thái chuyển đã đọc, số badge giảm tương ứng. |

---

## 7. Phân hệ Đơn hàng, Xử phạt & Khiếu nại (`order` / `complaint`)

| ID | Tên Test Case | Loại | Điều kiện tiên quyết | Các bước thực hiện | Kết quả mong đợi |
|---|---|---|---|---|---|
| **TC-ORD-01** | Thanh toán, giao hàng & hoàn tất đơn hàng | Happy | Có đơn `AWAITING_PAYMENT` | 1. Buyer thanh toán<br>2. Seller xác nhận giao hàng<br>3. Buyer xác nhận nhận hàng | Đơn chuyển `COMPLETED`, giải ngân cho Seller (trừ 5% phí sàn). |
| **TC-ORD-02** | Xác nhận phí vận chuyển (`shipping_fee_confirmed`) | Edge | Đơn có phí ship | 1. Kiểm tra hiển thị & xác nhận phí ship trước khi thanh toán | Tổng tiền thanh toán khớp `giá thắng + phí ship`. |
| **TC-ORD-03** | Quá hạn thanh toán 72h (`Unpaid Item Strike`) | Edge | Đơn `AWAITING_PAYMENT` có `paymentDeadline < now` | 1. Đợi `AuctionScheduler.processExpiredOrders` (10s) | Đơn tự hủy, phạt 1 strike cho Buyer. |
| **TC-ORD-04** | Buyer gửi khiếu nại & Admin chấp nhận hoàn tiền | Happy | Có đơn đã thanh toán | 1. Buyer gửi khiếu nại kèm lý do<br>2. Admin chấp nhận hoàn tiền tại `/admin` | Trạng thái khiếu nại & đơn cập nhật, tiền hoàn về ví Buyer. |
| **TC-ORD-05** | Admin từ chối khiếu nại | Edge | Có khiếu nại chờ xử lý | 1. Admin từ chối khiếu nại tại `/admin` | Đóng khiếu nại, đơn tiếp tục luồng bình thường. |
| **TC-ORD-06** | Buyer gửi đánh giá uy tín (`Review`) sau khi hoàn tất đơn | Happy | Đơn hàng `COMPLETED` | 1. Buyer chấm sao & viết nhận xét cho Seller | Lưu đánh giá thành công, hiển thị đúng nội dung. |

---

## 8. Phân hệ Quản trị, Nhật ký & Xuất báo cáo (`admin` / `audit`)

| ID | Tên Test Case | Loại | Điều kiện tiên quyết | Các bước thực hiện | Kết quả mong đợi |
|---|---|---|---|---|---|
| **TC-ADM-01** | Quản lý danh mục hàng hóa (`categories`) | Happy | Đăng nhập `admin` | 1. Thêm/sửa/ẩn danh mục tại `/admin` | Cập nhật đúng và đồng bộ sang trang tạo sản phẩm/tìm kiếm. |
| **TC-ADM-02** | Ghi nhận Nhật ký kiểm toán (`audit_logs`) | Happy | Thực hiện duyệt/hủy phiên, xử lý khiếu nại | 1. Vào mục Nhật ký kiểm toán tại `/admin` | Ghi đầy đủ: người thực hiện, hành động, thời gian, đối tượng. |
| **TC-ADM-03** | Thống kê Dashboard Admin | Happy | Có dữ liệu phiên, đơn, doanh thu | 1. Mở `/admin` | Các số liệu (Chờ kiểm duyệt, Kho mặt hàng, Tổng phiên, Tổng đơn, Quỹ bảo chứng, Doanh thu 5%) khớp chính xác với DB. |
| **TC-ADM-04** | Xuất báo cáo Excel (`.xlsx`) | Happy | Đăng nhập `admin` | 1. Bấm xuất báo cáo Excel | Tải về file `.xlsx` hợp lệ, mở được bằng Excel không lỗi font tiếng Việt. |
| **TC-ADM-05** | Xuất báo cáo PDF (`.pdf`) | Happy | Đăng nhập `admin` | 1. Bấm xuất báo cáo PDF | Tải về file `.pdf` hợp lệ, nội dung rõ ràng, không lỗi font. |
