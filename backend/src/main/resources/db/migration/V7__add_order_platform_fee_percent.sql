ALTER TABLE orders
    ADD COLUMN platform_fee_percent INT NULL;

-- Các đơn cũ chưa có snapshot: chốt theo cấu hình hiện tại (mặc định 5% nếu không đọc được).
UPDATE orders
SET platform_fee_percent = COALESCE(
    (SELECT CAST(config_value AS UNSIGNED)
     FROM system_configs
     WHERE config_key = 'platform_fee_percent'
     LIMIT 1),
    5
)
WHERE platform_fee_percent IS NULL;
