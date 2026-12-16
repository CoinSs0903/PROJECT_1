# BẢN GHI CÁC QUYẾT ĐỊNH THIẾT KẾ (DECISIONS LOG)

> **Dự án:** Hệ Thống Đấu Giá Trực Tuyến (Online Auction System)  
> **Căn cứ:** `docs/PLAN.md` (Ngày 1) và `docs/ERD.md`  
> **Mục đích:** Ghi nhận các quyết định kiến trúc, giả định nghiệp vụ cốt lõi khi áp dụng cơ chế đấu giá tự động (Proxy Bidding).

---

## 1. CÁC QUYẾT ĐỊNH NGHIỆP VỤ ĐÃ CHỐT

| # | Vấn đề nghiệp vụ | Quyết định áp dụng | Căn cứ & Lý do |
| :---: | :--- | :--- | :--- |
| **1** | **Rào cản tham gia (Instant Bidding)** | **Không yêu cầu đăng ký trước và không thu tiền đặt cọc.** Bất kỳ tài khoản người dùng hợp lệ nào cũng có thể vào đặt giá ngay. | Tối đa hóa tỷ lệ chuyển đổi và tính thanh khoản cho phiên đấu giá. |
| **2** | **Cơ chế Đấu giá tự động (Proxy Bidding)** | **Người dùng nhập giá trần bí mật (Max Bid).** Hệ thống tự động nâng giá của người dẫn đầu theo bước giá tối thiểu đủ để vượt qua đối thủ. | Tránh việc người mua phải canh màn hình 24/7. |
| **3** | **Bảo mật Giá trần (Max Bid Privacy)** | **Bí mật tuyệt đối ở phía Server.** Không bao giờ gửi giá trị `max_amount` qua API công khai hay WebSocket. | Chống lộ bài để bidder khác không thể dò giá. |
| **4** | **Quy tắc Giá sàn ẩn (Reserve Price)** | Người mua chỉ thấy trạng thái: **"Chưa đạt giá sàn"** hoặc **"Đã đạt giá sàn"**, không bao giờ thấy số tiền cụ thể cho đến khi kết thúc phiên. | Bảo vệ mức giá tối thiểu mà người bán kỳ vọng mà không làm mất tính hấp dẫn của giá khởi điểm thấp. |
| **5** | **Thời điểm nút Mua ngay (Buy It Now) biến mất** | Chia rõ 2 trường hợp: **(1) Phiên không cài giá sàn:** nút Mua ngay ẩn ngay khi có lượt bid hợp lệ đầu tiên; **(2) Phiên có giá sàn:** nút Mua ngay ẩn khi giá hiện tại đạt/vượt giá sàn (`current_price >= reserve_price`, `is_reserve_met = true`). Khi bấm Mua ngay, phiên đóng ngay và hủy hiệu lực các lượt bid trước đó. | Đảm bảo khi đấu giá đã bước vào vùng bán được thì khóa mua đứt để cạnh tranh công bằng. |
| **6** | **Quy tắc kết thúc phiên (Sniping vs Extension)** | Áp dụng **Hard-close**: Phiên kết thúc chính xác tại thời điểm `end_time` đã định trước, không gia hạn thêm thời gian. Tranh chấp giây cuối được bảo vệ bằng Khóa bi quan Database (`SELECT ... FOR UPDATE`). | Giải quyết xung đột giây cuối bằng kỹ thuật Concurrency Control. |
| **7** | **Thời hạn thanh toán đơn hàng (Payment Deadline)** | Người thắng cuộc có tối đa **72 giờ (3 ngày)** để tiến hành thanh toán đơn hàng trúng đấu giá. | Cho phép người mua có thời gian chuẩn bị tiền và xác nhận địa chỉ giao hàng. |
| **8** | **Xử lý người thắng bùng hàng (Non-paying Bidder)** | Đơn hàng quá 72 giờ không thanh toán sẽ chuyển sang `CANCELLED_UNPAID`. Người mua bị cộng **1 gậy vi phạm (Unpaid Item Strike)**. Nếu tích lũy đủ 3 gậy sẽ bị cấm tham gia đấu giá. | Cơ chế răn đe thay thế cho việc tịch thu tiền đặt cọc. |
| **9** | **Quyền lợi của Người bán khi bị bùng hàng** | Người bán được chọn 1 trong 2 phương án: (1) **Relist** (mở phiên mới từ món hàng cũ); hoặc (2) **Second Chance Offer** — chào bán cho người về nhì ở **mức giá trần cao nhất mà chính người thứ 2 đã đặt** (phải $\ge$ giá sàn nếu có), người thứ 2 có **24 giờ** để Đồng ý hoặc Từ chối. | Không ép người về nhì trả mức giá ảo do người thứ 1 đẩy lên rồi bỏ cọc. |
| **10** | **Đăng lại món hàng (Relist Capability)** | Bảng `auctions` không đặt khóa `UNIQUE(item_id)` để 1 món hàng (`Item`) có thể trải qua nhiều phiên đấu giá khác nhau nếu các phiên trước không thành công. | Cho phép tái sử dụng thông tin món hàng và hình ảnh mà không cần tạo lại từ đầu. |
| **11** | **Phí vận chuyển ấn định sau đấu giá & Giải ngân gộp qua Admin** | Không nhập phí vận chuyển lúc đăng bài. Khi phiên chốt người thắng (`ENDED_SOLD`), **Admin** ấn định mức **Phí vận chuyển (`shipping_fee`)** trên đơn hàng và thông báo cho 2 bên. Buyer chuyển gộp **Tổng tiền = Giá chốt sản phẩm + Phí vận chuyển** cho Admin bảo chứng. Khi hoàn tất, sàn chỉ thu **5% hoa hồng trên Giá chốt sản phẩm**, giải ngân gộp cho Seller **95% Giá chốt sản phẩm + 100% Phí vận chuyển**. | Phù hợp thực tế (chỉ tính phí ship khi đã biết người thắng và địa chỉ nhận); không đánh phí hoa hồng sàn đè lên tiền vận chuyển của Seller. |
| **12** | **Bước giá cố định theo bậc của sàn** | Hệ thống tự động áp dụng bảng bậc bước giá cố định (**5k / 20k / 100k / 500k**) dựa trên mức giá hiện tại; Seller không tự nhập bước giá tùy ý. | Tránh mâu thuẫn cấu hình và ngăn người bán đặt bước giá bất hợp lý. |
| **13** | **Quy trình Khiếu nại & Thời hạn đối chất** | Buyer khiếu nại trong **7 ngày** $\rightarrow$ Đơn chuyển **Đang tranh chấp (`DISPUTED`)**, tạm khóa giải ngân ví bảo chứng $\rightarrow$ Seller có **48 giờ** nộp bằng chứng đối chất (video đóng gói, vận đơn) $\rightarrow$ Quá 48 giờ không phản hồi thì xử Buyer thắng và hoàn tiền. | Bảo vệ công bằng cho cả hai bên với mốc thời gian phản hồi rõ ràng. |
| **14** | **Kiểm duyệt mặt hàng & Xếp lịch mở phiên không trùng giờ** | Mặt hàng Seller đăng lên mang trạng thái `PENDING_APPROVAL` chuyển sang Admin kiểm duyệt chất lượng và tự động gợi ý / xếp khung giờ trống (`SCHEDULED` / `ACTIVE`) không trùng với các mặt hàng khác cùng danh mục. | Bảo đảm chất lượng hàng hóa đầu vào và phân bổ lưu lượng người mua hợp lý giữa các phiên. |

---

## 2. CÁC QUYẾT ĐỊNH KỸ THUẬT & CƠ SỞ DỮ LIỆU

1. **Chuẩn hóa 14 bảng dữ liệu:**
   - Người dùng & Ví: `users`, `wallets`, `transactions`.
   - Danh mục & Hàng hóa: `categories`, `items`, `item_images`.
   - Đấu giá: `auctions`, `proxy_bids`, `bids`.
   - Đơn hàng & Đánh giá: `orders`, `reviews`.
   - Vận hành: `notifications`, `complaints`, `system_configs`.
2. **Loại bỏ hoàn toàn các bảng cọc và thủ tục hành chính:**
   - Xóa bỏ: `registrations`, `deposits`, `holidays`, `auction_minutes`, `listing_change_requests`, `seller_profiles`.
3. **Tiền tệ & Toàn vẹn:** Kiểu `BIGINT` đơn vị VNĐ, `CHECK (available_balance >= 0)`.
4. **Idempotency:** Cột `idempotency_key UNIQUE` trong `transactions` chống trừ tiền hoặc cộng tiền 2 lần khi mạng retry.
5. **Tương thích MariaDB (XAMPP) & Hibernate Dialect:** Chỉ định tường minh `org.hibernate.dialect.MariaDBDialect` (`spring.jpa.database-platform` & `hibernate.dialect`) để `PESSIMISTIC_WRITE` sinh `FOR UPDATE` thay vì `FOR UPDATE OF <alias>` (vốn chỉ hỗ trợ trên MySQL 8+). Entity `Complaint` không kế thừa `BaseEntity` để khớp chính xác bảng `complaints` (chỉ có `created_at`, `resolved_at`, không có `updated_at`).
6. **Giao diện Workspace & Phân tách UI theo Role:** Áp dụng thống nhất UI form vuông phẳng (`border-radius: 0`, bảng màu `#0f5c57` / `#1e2328` / `#d97706`), tách trang `/login` và `/register` thành thẻ độc lập, và ẩn các menu mua/bán đối với tài khoản `ROLE_ADMIN` để chỉ hiển thị đúng nghiệp vụ quản trị.
