CREATE TABLE warehouse_asset_gate (
 tenant_id BIGINT NOT NULL,battery_id BIGINT NOT NULL,hold_count INT NOT NULL DEFAULT 0,
 PRIMARY KEY(tenant_id,battery_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE warehouse_risk_hold (
 tenant_id BIGINT NOT NULL,risk_id BIGINT NOT NULL,battery_id BIGINT NOT NULL,battery_code VARCHAR(64) NOT NULL,
 status VARCHAR(16) NOT NULL,created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 released_at DATETIME(3) NULL,PRIMARY KEY(tenant_id,risk_id),KEY idx_warehouse_risk_battery(tenant_id,battery_id,status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
