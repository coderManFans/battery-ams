ALTER TABLE battery_asset ADD COLUMN pre_freeze_status VARCHAR(24) NULL;
CREATE TABLE asset_risk_hold (
 tenant_id BIGINT NOT NULL,risk_id BIGINT NOT NULL,battery_id BIGINT NOT NULL,battery_code VARCHAR(64) NOT NULL,
 freeze_reason VARCHAR(500) NOT NULL,frozen_by BIGINT NOT NULL,status VARCHAR(16) NOT NULL,
 released_by BIGINT NULL,created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 released_at DATETIME(3) NULL,PRIMARY KEY(tenant_id,risk_id),KEY idx_asset_risk_hold(tenant_id,battery_id,status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
