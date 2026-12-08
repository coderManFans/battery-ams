CREATE TABLE billing_job_run (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,tenant_id BIGINT NOT NULL,run_no VARCHAR(64) NOT NULL,
 trigger_type VARCHAR(24) NOT NULL,operator_id BIGINT NOT NULL,start_cursor BIGINT NOT NULL,next_cursor BIGINT NOT NULL,
 scanned INT NOT NULL DEFAULT 0,succeeded INT NOT NULL DEFAULT 0,failed INT NOT NULL DEFAULT 0,
 status VARCHAR(16) NOT NULL,last_error VARCHAR(500) NULL,
 started_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),finished_at DATETIME(3) NULL,
 UNIQUE KEY uk_billing_run(tenant_id,run_no),KEY idx_billing_run(tenant_id,id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
