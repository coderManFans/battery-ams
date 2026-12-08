ALTER TABLE work_order ADD COLUMN request_id VARCHAR(64) NULL,
 ADD COLUMN linked_risk_id BIGINT NULL, ADD COLUMN hold_risk_id BIGINT NULL,
 ADD COLUMN current_result_id BIGINT NULL, ADD COLUMN started_by BIGINT NULL,
 ADD COLUMN reviewed_by BIGINT NULL, ADD COLUMN last_error VARCHAR(500) NULL,
 ADD COLUMN workflow_updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 ADD UNIQUE KEY uk_workorder_request(tenant_id,request_id),
 ADD KEY idx_workorder_pending(status,workflow_updated_at,id);
CREATE TABLE work_order_result (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,tenant_id BIGINT NOT NULL,work_order_id BIGINT NOT NULL,
 request_id VARCHAR(64) NOT NULL,result VARCHAR(16) NOT NULL,findings VARCHAR(1000) NOT NULL,
 work_performed VARCHAR(1000) NOT NULL,operator_id BIGINT NOT NULL,
 review_status VARCHAR(16) NOT NULL DEFAULT 'PENDING',reviewed_by BIGINT NULL,review_comment VARCHAR(1000) NULL,
 created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),reviewed_at DATETIME(3) NULL,
 UNIQUE KEY uk_work_result_request(tenant_id,work_order_id,request_id),
 KEY idx_work_result_order(tenant_id,work_order_id,id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
