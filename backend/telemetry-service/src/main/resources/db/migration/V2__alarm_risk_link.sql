CREATE TABLE telemetry_battery_watermark (
 tenant_id BIGINT NOT NULL,battery_code VARCHAR(64) NOT NULL,latest_reported_at DATETIME(3) NULL,
 PRIMARY KEY(tenant_id,battery_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
ALTER TABLE telemetry_alarm ADD COLUMN active_slot TINYINT NULL,
 ADD COLUMN risk_link_status VARCHAR(16) NOT NULL DEFAULT 'NONE',
 ADD COLUMN risk_id BIGINT NULL, ADD COLUMN risk_status_snapshot VARCHAR(24) NULL,
 ADD COLUMN risk_link_error VARCHAR(500) NULL,
 ADD COLUMN risk_link_updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 ADD UNIQUE KEY uk_alarm_active_slot(tenant_id,battery_code,alarm_type,active_slot),
 ADD KEY idx_pending_risk_link(risk_link_status,risk_link_updated_at,id);
