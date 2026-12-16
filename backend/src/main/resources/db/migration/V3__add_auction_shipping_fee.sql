-- =============================================================================
-- V3__add_auction_shipping_fee.sql - Bổ sung phí vận chuyển công khai trên phiên đấu giá
-- =============================================================================
ALTER TABLE auctions ADD COLUMN shipping_fee BIGINT NOT NULL DEFAULT 0;
