CREATE TABLE billing_arrears_hold (
 id BIGINT AUTO_INCREMENT PRIMARY KEY, tenant_id BIGINT NOT NULL, account_id BIGINT NOT NULL,
 battery_id BIGINT NOT NULL, battery_code VARCHAR(64) NOT NULL, hold_ref VARCHAR(60) NOT NULL,
 desired_active BOOLEAN NOT NULL DEFAULT TRUE, status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
 last_error VARCHAR(500) NULL, updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
 UNIQUE KEY uk_finance_hold_ref(tenant_id,hold_ref), KEY idx_finance_hold_account(tenant_id,account_id,id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
