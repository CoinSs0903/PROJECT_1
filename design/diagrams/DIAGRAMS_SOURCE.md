# Bản Vẽ Nguồn Sơ Đồ (Mermaid) — Cập Nhật Theo Code Hiện Tại (V1–V6)

> File này chứa mã nguồn **Mermaid** bám sát mã nguồn backend hiện tại tại `source/backend/`.  
> Bạn có thể dán từng khối vào [mermaid.live](https://mermaid.live) hoặc VS Code Mermaid Preview để xuất lại các ảnh PNG tương ứng trong `source/design/diagrams/`.

---

## 1. Hình 7.1 — ERD Schema (`Hinh_7_1_ERD_Schema.png`) — Migrations `V1`–`V6`

Đã cập nhật đủ các cột mới từ:
- `V4__add_order_shipping_fee_confirmed.sql`: `orders.shipping_fee_confirmed`
- `V5__add_wallet_frozen_balance.sql`: `wallets.frozen_balance`
- `V6__add_order_dispute_and_shipped_at.sql`: `orders.shipped_at`, `orders.dispute_deadline`

```mermaid
erDiagram
    users ||--o| wallets : "có"
    users ||--o{ items : "đăng bán"
    users ||--o{ proxy_bids : "đặt trần"
    users ||--o{ bids : "đặt giá"
    users ||--o{ orders : "mua / bán"
    users ||--o{ complaints : "khiếu nại"
    users ||--o{ reviews : "đánh giá"
    users ||--o{ notifications : "nhận"
    users ||--o{ audit_logs : "thực hiện"

    categories ||--o{ items : "phân loại"
    items ||--o{ item_images : "có ảnh"
    items ||--o{ auctions : "mở phiên"

    auctions ||--o{ proxy_bids : "có"
    auctions ||--o{ bids : "lịch sử giá"
    auctions ||--o| orders : "tạo đơn"

    wallets ||--o{ transactions : "biến động số dư"
    orders ||--o{ complaints : "có khiếu nại"
    orders ||--o{ reviews : "có đánh giá"

    users {
        bigint id PK
        varchar username UK
        varchar email UK
        varchar password_hash
        varchar role
        varchar status
        int unpaid_strikes
        text shipping_address
    }

    wallets {
        bigint id PK
        bigint user_id FK
        varchar wallet_type
        bigint available_balance
        bigint frozen_balance "V5"
    }

    transactions {
        bigint id PK
        bigint wallet_id FK
        varchar transaction_type
        bigint amount
        bigint balance_before
        bigint balance_after
        varchar idempotency_key UK
        varchar description
        datetime created_at
    }

    categories {
        bigint id PK
        varchar name UK
    }

    items {
        bigint id PK
        bigint seller_id FK
        bigint category_id FK
        varchar title
        text description
        varchar item_condition
        varchar main_image_url
    }

    item_images {
        bigint id PK
        bigint item_id FK
        varchar image_url
        int display_order
    }

    auctions {
        bigint id PK
        bigint item_id FK
        bigint starting_price
        bigint step_price
        bigint reserve_price
        bigint buy_it_now_price
        bigint shipping_fee "V3"
        bigint current_price
        bigint highest_bidder_id FK
        int bid_count
        boolean reserve_met
        varchar status
        datetime start_time
        datetime end_time
    }

    proxy_bids {
        bigint id PK
        bigint auction_id FK
        bigint bidder_id FK
        bigint max_amount
        datetime created_at
    }

    bids {
        bigint id PK
        bigint auction_id FK
        bigint bidder_id FK
        bigint bid_amount
        boolean auto_bid
        datetime bid_time
    }

    orders {
        bigint id PK
        bigint auction_id FK
        bigint buyer_id FK
        bigint seller_id FK
        varchar purchase_type
        bigint final_price
        bigint shipping_fee
        boolean shipping_fee_confirmed "V4"
        bigint total_amount
        text shipping_address
        varchar tracking_number
        varchar status "Có DISPUTED"
        datetime payment_deadline
        datetime shipped_at "V6"
        datetime dispute_deadline "V6"
    }

    complaints {
        bigint id PK
        bigint order_id FK
        bigint complainant_id FK
        varchar complaint_type
        text reason
        varchar evidence_url
        varchar status
        text resolution_note
        datetime resolved_at
    }

    reviews {
        bigint id PK
        bigint order_id FK
        bigint reviewer_id FK
        bigint reviewee_id FK
        int rating
        text comment
    }

    notifications {
        bigint id PK
        bigint user_id FK
        varchar type
        varchar title
        text message
        varchar link_url
        boolean is_read
    }

    system_configs {
        bigint id PK
        varchar config_key UK
        varchar config_value
    }

    audit_logs {
        bigint id PK
        varchar action
        bigint user_id FK
        varchar entity_type
        bigint entity_id
        text details
        datetime created_at
    }
```

---

## 2. Hình 6.1 — Design Class Diagram (`Hinh_6_1_Design_Class_Diagram.png`)

Đã đồng bộ đúng tên hàm trong code (`processBid`, `executeBuyItNow`, `submitAuctionForApproval`, `validateRelistAllowed`, `fileComplaint`, `resolveComplaint`, `processAutoConfirmOrders`).

```mermaid
classDiagram
    class AuctionApiController {
        +search(keyword, categoryId, minPrice, maxPrice, sortBy)
        +getDetail(id, userDetails)
        +create(userDetails, request)
        +buyItNow(id, userDetails)
        +cancel(id, userDetails)
    }

    class AuctionService {
        +submitAuctionForApproval(sellerId, req) Auction
        +createAuction(sellerId, req) Auction
        +getAuctionDetail(auctionId, currentUserId) AuctionDetailDto
        +searchAuctions(keyword, categoryId, minPrice, maxPrice, sortBy)
        +executeBuyItNow(auctionId, buyerId) Order
        +cancelAuction(auctionId, sellerId) void
    }

    class ProxyBiddingService {
        +processBid(auctionId, bidderId, maxAmount) BidResultDto
        +retractBid(auctionId, bidderId, reason) void
    }

    class OrderService {
        +createOrder(auctionId, buyerId, sellerId, purchaseType, finalPrice, shippingFee) Order
        +setShippingFeeByAdmin(orderId, adminId, shippingFee) Order
        +checkoutAndPay(orderId, buyerId, shippingAddress) Order
        +shipOrder(orderId, sellerId, trackingNumber) Order
        +confirmReceived(orderId, buyerId) Order
        +cancelUnpaidOrder(orderId) void
        +relistAuction(auctionId, sellerId) Auction
        +relistAuctionForApproval(auctionId, sellerId) Auction
    }

    class ComplaintService {
        +addReview(orderId, reviewerId, rating, comment) Review
        +fileComplaint(orderId, complainantId, complaintType, reason, evidenceUrl) Complaint
        +resolveComplaint(complaintId, adminId, resolutionNote, refundBuyer) Complaint
    }

    class WalletFacade {
        <<interface>>
        +getAvailableBalance(userId) long
        +getFrozenBalance(userId) long
        +freezeFunds(userId, amount, idempotencyKey) void
        +unfreezeFunds(userId, amount, idempotencyKey) void
        +payOrder(buyerId, orderId, amount, idempotencyKey) void
        +payoutSeller(sellerId, orderId, finalPrice, shippingFee, feePercent, idempotencyKey) void
        +refundOrder(buyerId, orderId, amount, idempotencyKey) void
    }

    class AuctionScheduler {
        +processExpiredAuctions() void
        +processExpiredOrders() void
        +processAutoConfirmOrders() void
        +processScheduledAuctions() void
    }

    AuctionApiController --> AuctionService
    AuctionService --> OrderService
    AuctionService --> WalletFacade
    ProxyBiddingService --> WalletFacade
    OrderService --> WalletFacade
    ComplaintService --> WalletFacade
    AuctionScheduler --> OrderService
    AuctionScheduler --> WalletFacade
```

---

## 3. Hình 3.6 — Sequence Diagram: Proxy Bidding & Buy It Now (`Hinh_3_6_Sequence_Proxy_Bidding.png`)

```mermaid
sequenceDiagram
    actor Bidder
    participant API as BiddingController / AuctionApiController
    participant PB as ProxyBiddingService
    participant AS as AuctionService
    participant WF as WalletFacade
    participant OS as OrderService
    participant WS as AuctionRealtimeNotifier

    Note over Bidder,WS: Luồng 1 — Đặt giá tự động (processBid)
    Bidder->>API: POST /api/auctions/{id}/bids (maxAmount)
    API->>PB: processBid(auctionId, bidderId, maxAmount)
    PB->>WF: freezeFunds(bidderId, maxAmount, key)
    alt Vượt người dẫn đầu cũ
        PB->>WF: unfreezeFunds(oldLeaderId, oldMax, key)
        PB->>WS: broadcastBidUpdate(auctionId, newPrice, ...)
        PB-->>API: BidResultDto(isLeading = true)
    else Bị hệ thống tự động vượt ngay
        PB->>WF: unfreezeFunds(bidderId, maxAmount, key)
        Note right of PB: Ghi lịch sử bid ở mức minBid (không lộ maxAmount - BR-07)
        PB->>WS: broadcastBidUpdate(auctionId, newPrice, ...)
        PB-->>API: BidResultDto(isLeading = false)
    end

    Note over Bidder,WS: Luồng 2 — Mua ngay (executeBuyItNow)
    Bidder->>API: POST /api/auctions/{id}/buy-it-now
    API->>AS: executeBuyItNow(auctionId, buyerId)
    opt Đang có người dẫn đầu cũ
        AS->>WF: unfreezeFunds(previousLeaderId, maxAmount, "BIN_UNFREEZE_...")
    end
    AS->>OS: createOrder(auctionId, buyerId, sellerId, BUY_IT_NOW, price, 0)
    AS-->>API: Order
```

---

## 4. Hình 3.8 — State Machine: Auction & Order (`Hinh_3_8_State_Machine_Auction_Order.png`)

Đã đồng bộ đầy đủ với code hiện tại (`DISPUTED`, tự xác nhận sau 7 ngày từ `SHIPPED`, đối chất 48 giờ).

### 4.1. Auction Status
```mermaid
stateDiagram-v2
    [*] --> PENDING_APPROVAL : submitAuctionForApproval()
    PENDING_APPROVAL --> SCHEDULED : Admin duyệt (startTime > now)
    PENDING_APPROVAL --> ACTIVE : Admin duyệt (startTime <= now)
    PENDING_APPROVAL --> CANCELED : Seller hủy (chưa có bid) / Admin từ chối
    SCHEDULED --> ACTIVE : AuctionScheduler (đến giờ)
    SCHEDULED --> CANCELED : Seller hủy (chưa có bid)
    ACTIVE --> CANCELED : Seller hủy (chưa có bid)
    ACTIVE --> ENDED_SOLD : Hết giờ (đạt reserve) hoặc executeBuyItNow()
    ACTIVE --> ENDED_UNSOLD : Hết giờ (không có bid / chưa đạt reserve)
```

### 4.2. Order Status
```mermaid
stateDiagram-v2
    [*] --> AWAITING_PAYMENT : createOrder()
    AWAITING_PAYMENT --> AWAITING_PAYMENT : Admin chốt phí ship (tính lại hạn 72h)
    AWAITING_PAYMENT --> PAID : checkoutAndPay() (đã chốt phí ship)
    AWAITING_PAYMENT --> CANCELLED_UNPAID : Quá 72h kể từ khi chốt phí ship
    PAID --> SHIPPED : shipOrder() (lưu shippedAt)
    PAID --> DISPUTED : fileComplaint() (đối chất 48h)
    SHIPPED --> COMPLETED : confirmReceived() hoặc tự xác nhận sau 7 ngày
    SHIPPED --> DISPUTED : fileComplaint() (đối chất 48h)
    DISPUTED --> REFUNDED : resolveComplaint(refundBuyer = true)
    DISPUTED --> COMPLETED : resolveComplaint(refundBuyer = false)
    COMPLETED --> [*]
    REFUNDED --> [*]
    CANCELLED_UNPAID --> [*]
```
