-- V5: Escrow / đóng băng số dư khi đặt giá (Proxy Bidding)
ALTER TABLE wallets
    ADD COLUMN frozen_balance BIGINT NOT NULL DEFAULT 0 AFTER available_balance;

ALTER TABLE wallets
    ADD CONSTRAINT chk_wallets_frozen_balance CHECK (frozen_balance >= 0);
