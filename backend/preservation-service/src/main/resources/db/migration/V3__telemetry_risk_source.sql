ALTER TABLE risk_event ADD COLUMN source_ref VARCHAR(64) NULL,
 ADD UNIQUE KEY uk_risk_source_ref(tenant_id,source,source_ref);
