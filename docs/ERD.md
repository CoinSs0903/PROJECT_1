# TÀI LIỆU THIẾT KẾ CƠ SỞ DỮ LIỆU (ERD) — HỆ THỐNG ĐẤU GIÁ TỰ ĐỘNG

> **Dự án:** Hệ Thống Đấu Giá Trực Tuyến (Online Auction System)  
> **Căn cứ:** `docs/PLAN.md` (Ngày 1) và `docs/SRS.md`  
> **Định hướng:** Tập trung duy nhất vào cơ chế đấu giá thương mại trực tuyến (Listing, Proxy Bidding, Reserve Price, Buy It Now, Relist, Order sau khi thắng).

---

## 1. NGUYÊN TẮC THIẾT KẾ CỐT LÕI (DATABASE CONVENTIONS)

1. **Quy ước đặt tên (Naming Conventions):**
   * Tên bảng dùng `snake_case` số nhiều (`users`, `categories`, `items`, `auctions`, `orders`,...). Tránh từ khóa SQL (dùng `users` thay vì `user`).
   * Khóa chính chuẩn hóa: `id BIGINT AUTO_INCREMENT PRIMARY KEY`.
   * Khóa ngoại theo định dạng: `<tên_thực_thể_số_ít>_id` (ví dụ: `seller_id`, `category_id`, `auction_id`, `buyer_id`).
2. **Tiền tệ chính xác tuyệt đối (Financial Precision):**
   * Sử dụng kiểu `BIGINT` đơn vị đồng (VNĐ). Tuyệt đối không dùng số thực (`FLOAT`/`DOUBLE`) để tránh sai số dấu phẩy động.
   * Ràng buộc: `CHECK (amount >= 0)` trên các cột giá và số dư ví `available_balance >= 0`.
3. **Độ chính xác thời gian mili-giây (Timestamp Precision):**
   * Sử dụng `DATETIME(3)` theo múi giờ chuẩn duy nhất `Asia/Ho_Chi_Minh`. Giúp phân định thứ tự đặt giá công bằng ở các mili-giây cuối phiên.
4. **Trạng thái & Phân loại (Enums):**
   * Lưu dạng `VARCHAR` chứa mã Enum tiếng Anh (ví dụ: `ACTIVE`, `ENDED_SOLD`, `ENDED_UNSOLD`, `AWAITING_PAYMENT`, `PAID`).
5. **Tính bất biến (Append-only Auditability):**
   * Các bảng ghi nhận dòng tiền và lịch sử đấu giá (`transactions`, `bids`, `audit_logs`) là bảng **Chỉ ghi thêm (Append-only)**, không bao giờ `UPDATE` hay `DELETE`.
6. **Bảo mật giá trần tự động (Proxy Bidding Privacy):**
   * Cột `max_amount` trong bảng `proxy_bids` là giá trần bí mật tối đa của bidder, chỉ lưu và xử lý ở phía server, không trả ra API công khai cho người khác.

---

## 2. SƠ ĐỒ THỰC THỂ LIÊN KẾT (MERMAID ER DIAGRAM)

```mermaid
erDiagram
    users ||--o{ items : "đăng bán"
    users ||--o{ proxy_bids : "cài đặt giá trần"
    users ||--o{ bids : "lịch sử bước giá"
    users ||--o{ orders : "mua / bán"
    users ||--o| wallets : "sở hữu ví"
    users ||--o{ notifications : "nhận thông báo"
    users ||--o{ reviews : "đánh giá uy tín"
    users ||--o{ audit_logs : "ghi vết thao tác"

    categories ||--o{ categories : "danh mục cha - con"
    categories ||--o{ items : "phân loại"
    items ||--o{ item_images : "album ảnh"
    items ||--o{ auctions : "được đấu giá (1-N hỗ trợ Relist)"

    auctions ||--o{ proxy_bids : "nhận mức giá trần"
    auctions ||--o{ bids : "ghi nhận bước giá"
    auctions ||--o| orders : "chốt đơn hàng (1-1)"

    orders ||--o{ reviews : "đánh giá đơn hàng"
    orders ||--o{ complaints : "khiếu nại đơn hàng"
    wallets ||--o{ transactions : "biến động số dư"

    users {
        bigint id PK
        varchar username "UK"
        varchar email "UK"
        varchar password_hash
        varchar full_name
        varchar phone_number
        text shipping_address
        varchar bank_name
        varchar bank_account_number
        varchar role "ROLE_USER, ROLE_ADMIN"
        int unpaid_strikes_count
        varchar status "ACTIVE, RESTRICTED_BIDDING, BANNED"
        datetime created_at
        datetime updated_at
    }

    categories {
        bigint id PK
        bigint parent_id FK "NULL nếu là danh mục gốc"
        varchar name "Tên danh mục"
        varchar slug "UK"
        int display_order
    }

    items {
        bigint id PK
        bigint seller_id FK "Tham chiếu users(id)"
        bigint category_id FK "Tham chiếu categories(id)"
        varchar title "Tên món hàng"
        text description "Mô tả chi tiết"
        varchar item_condition "NEW, LIKE_NEW, USED, FOR_PARTS"
        varchar main_image_url
        datetime created_at
        datetime updated_at
    }

    item_images {
        bigint id PK
        bigint item_id FK
        varchar image_url
        int display_order
        datetime created_at
    }

    auctions {
        bigint id PK
        bigint item_id FK "1-N hỗ trợ Relist nhiều lần"
        bigint starting_price "Giá khởi điểm"
        bigint step_price "Bước giá tối thiểu"
        bigint reserve_price "Giá sàn ẩn (NULL nếu không đặt)"
        bigint buy_it_now_price "Giá mua đứt ngay (NULL nếu không có)"
        bigint shipping_fee "Mặc định 0 (Phí ship ấn định trên đơn sau đấu giá)"
        boolean is_reserve_met "Đã chạm giá sàn chưa"
        bigint current_price "Giá công khai hiện tại"
        bigint highest_bidder_id FK "Người đang dẫn đầu"
        int bid_count "Số lượt bid"
        datetime start_time "Giờ bắt đầu"
        datetime end_time "Giờ kết thúc (Hard-close)"
        varchar status "PENDING_APPROVAL, SCHEDULED, ACTIVE, ENDED_SOLD, ENDED_UNSOLD, REJECTED, CANCELED"
        text rejection_reason "Lý do từ chối / đình chỉ của Admin"
        datetime created_at
        datetime updated_at
    }

    proxy_bids {
        bigint id PK
        bigint auction_id FK "UK (auction_id, bidder_id)"
        bigint bidder_id FK "UK (auction_id, bidder_id)"
        bigint max_amount "Giá trần tối đa bí mật"
        datetime created_at
        datetime updated_at
    }

    bids {
        bigint id PK
        bigint auction_id FK
        bigint bidder_id FK
        bigint bid_amount "Mức giá công khai tại thời điểm này"
        boolean is_auto_bid "TRUE: hệ thống Proxy tự nhảy, FALSE: đặt thủ công"
        datetime bid_time "Thời điểm ghi nhận mili-giây"
    }

    orders {
        bigint id PK
        bigint auction_id FK "UK - Mỗi phiên chỉ sinh 1 đơn hàng"
        bigint buyer_id FK
        bigint seller_id FK
        varchar purchase_type "AUCTION_WIN, BUY_IT_NOW"
        bigint final_price "Giá chốt món hàng"
        bigint shipping_fee "Phí vận chuyển do Admin ấn định sau đấu giá"
        boolean shipping_fee_confirmed "Admin đã ấn định phí ship & báo 2 bên"
        bigint total_amount "final_price + shipping_fee"
        text shipping_address "Địa chỉ nhận hàng"
        varchar tracking_number "Mã vận đơn giao hàng"
        varchar status "AWAITING_PAYMENT, PAID, SHIPPED, DELIVERED, COMPLETED, DISPUTED, REFUNDED, CANCELLED_UNPAID"
        datetime payment_deadline "Hạn chót thanh toán (mặc định 72h sau khi chốt phí ship)"
        datetime shipped_at "Thời điểm chuyển sang SHIPPED (V6 - tính tự xác nhận 7 ngày)"
        datetime dispute_deadline "Hạn đối chất 48h khi đơn DISPUTED (V6)"
        datetime created_at
        datetime updated_at
    }

    wallets {
        bigint id PK
        bigint user_id FK "UK (NULL với ví hệ thống)"
        varchar wallet_type "USER, SYSTEM_REVENUE"
        bigint available_balance "Số dư khả dụng (CHECK >= 0)"
        bigint frozen_balance "Số dư đóng băng/Escrow khi đặt giá (CHECK >= 0)"
        datetime created_at
        datetime updated_at
    }

    transactions {
        bigint id PK
        bigint wallet_id FK
        varchar transaction_type "TOPUP, WITHDRAW, PAYMENT, PAYOUT, SERVICE_FEE, REFUND, FREEZE_BID, UNFREEZE_BID"
        bigint amount "Số tiền biến động"
        bigint balance_before
        bigint balance_after
        varchar reference_type "ORDER, TOPUP, WITHDRAW"
        bigint reference_id
        varchar idempotency_key "UK - Chống lặp giao dịch"
        datetime created_at
    }

    reviews {
        bigint id PK
        bigint order_id FK "UK (order_id, reviewer_id)"
        bigint reviewer_id FK
        bigint reviewee_id FK
        int rating "1 - 5 sao"
        text comment
        datetime created_at
    }

    notifications {
        bigint id PK
        bigint user_id FK
        varchar notification_type "OUTBID, AUCTION_ENDING, AUCTION_WON, ITEM_SOLD"
        varchar title
        text content
        varchar action_url
        boolean is_read
        datetime created_at
    }

    complaints {
        bigint id PK
        bigint order_id FK
        bigint complainant_id FK
        varchar complaint_type "ITEM_NOT_AS_DESCRIBED, ITEM_NOT_RECEIVED"
        text reason
        text resolution_note
        varchar status "PENDING, RESOLVED_REFUND, RESOLVED_PAYOUT, REJECTED"
        datetime created_at
        datetime resolved_at
    }

    system_configs {
        bigint id PK
        varchar config_key "UK"
        varchar config_value
        text description
        datetime updated_at
    }

    audit_logs {
        bigint id PK
        varchar action
        bigint user_id FK
        varchar entity_name
        bigint entity_id
        text details
        varchar ip_address
        datetime created_at
    }
```

---

## 3. DANH MỤC 15 BẢNG CHUẨN HÓA (FLYWAY V1 – V5)

| STT | Tên bảng | Phân hệ | Khóa / Ràng buộc trọng tâm |
| :-: | :--- | :--- | :--- |
| 1 | `users` | Người dùng | `UNIQUE(username)`, `UNIQUE(email)`, `role`, `unpaid_strikes_count`, `status` |
| 2 | `categories` | Danh mục | `parent_id` tự tham chiếu, `UNIQUE(slug)`, `display_order` |
| 3 | `items` | Hàng hóa | `seller_id`, `category_id`, `item_condition`, `main_image_url` |
| 4 | `item_images` | Hàng hóa | `item_id` (`ON DELETE CASCADE`), `display_order` |
| 5 | `auctions` | Đấu giá | `item_id` (1-N), `reserve_price`, `buy_it_now_price`, `status`, `rejection_reason` |
| 6 | `proxy_bids` | Đấu giá tự động | `UNIQUE(auction_id, bidder_id)`, `max_amount > 0` |
| 7 | `bids` | Đấu giá tự động | Append-only, `bid_amount > 0`, `is_auto_bid`, `bid_time DATETIME(3)` |
| 8 | `orders` | Đơn hàng | `UNIQUE(auction_id)`, `shipping_fee_confirmed`, `total_amount = final_price + shipping_fee` |
| 9 | `wallets` | Tài chính | `UNIQUE(user_id)`, `wallet_type` (`USER`, `SYSTEM_REVENUE`), `CHECK(available_balance >= 0)`, `CHECK(frozen_balance >= 0)` (V5) |
| 10 | `transactions` | Tài chính | Append-only, `UNIQUE(idempotency_key)`, `balance_before`, `balance_after`, `FREEZE_BID` / `UNFREEZE_BID` |
| 11 | `reviews` | Uy tín | `UNIQUE(order_id, reviewer_id)`, `CHECK(rating BETWEEN 1 AND 5)` |
| 12 | `notifications` | Vận hành | `user_id`, `notification_type`, `is_read`, `action_url` |
| 13 | `complaints` | Khiếu nại | `order_id`, `complainant_id`, `evidence_url`, `status`, `resolution_note` |
| 14 | `system_configs` | Cấu hình | `UNIQUE(config_key)`, `config_value` (`platform_fee_percent`, `payment_deadline_hours`, `max_unpaid_strikes`) |
| 15 | `audit_logs` | Kiểm toán | Append-only, `action`, `user_id`, `entity_name`, `entity_id`, `details` |
