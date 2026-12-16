-- =============================================================================
-- V4__add_order_shipping_fee_confirmed.sql
-- Đánh dấu trạng thái Admin đã ấn định phí vận chuyển trên đơn hàng sau đấu giá
-- =============================================================================
ALTER TABLE orders ADD COLUMN shipping_fee_confirmed BOOLEAN NOT NULL DEFAULT FALSE;
UPDATE orders SET shipping_fee_confirmed = TRUE WHERE status IN ('PAID', 'SHIPPED', 'COMPLETED') OR shipping_fee > 0;
