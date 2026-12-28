ALTER TABLE orders
    ADD COLUMN shipped_at DATETIME NULL,
    ADD COLUMN dispute_deadline DATETIME NULL;
