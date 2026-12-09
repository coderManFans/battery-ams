CREATE TABLE billing_reconciliation_difference (
 id BIGINT AUTO_INCREMENT PRIMARY KEY, tenant_id BIGINT NOT NULL,
 business_date DATE NOT NULL, direction VARCHAR(16) NOT NULL, business_ref VARCHAR(64) NOT NULL,
 internal_fen BIGINT NULL, channel_fen BIGINT NULL, difference_type VARCHAR(32) NOT NULL,
 status VARCHAR(16) NOT NULL DEFAULT 'OPEN', resolution VARCHAR(500) NULL, resolved_by BIGINT NULL,
 resolved_at DATETIME(3) NULL, updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
 UNIQUE KEY uk_difference(tenant_id,business_date,direction,business_ref),
 KEY idx_difference_status(tenant_id,status,business_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
