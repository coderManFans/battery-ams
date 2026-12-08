ALTER TABLE risk_event ADD COLUMN last_error VARCHAR(500) NULL,
 ADD COLUMN workflow_updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 ADD INDEX idx_risk_pending(status,workflow_updated_at,id);
