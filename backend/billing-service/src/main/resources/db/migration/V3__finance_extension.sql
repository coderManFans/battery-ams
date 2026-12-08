CREATE TABLE billing_refund_request (
 id BIGINT AUTO_INCREMENT PRIMARY KEY, tenant_id BIGINT NOT NULL, account_id BIGINT NOT NULL,
 payment_id BIGINT NOT NULL, request_ref VARCHAR(64) NOT NULL, amount_fen BIGINT NOT NULL,
 reason VARCHAR(500) NOT NULL, requested_by BIGINT NOT NULL, reviewed_by BIGINT NULL, executed_by BIGINT NULL, executed_at DATETIME(3) NULL,
 status VARCHAR(16) NOT NULL DEFAULT 'REQUESTED', created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
 UNIQUE KEY uk_refund_request(tenant_id,request_ref), KEY idx_refund_payment(tenant_id,payment_id,status),
 CHECK (amount_fen > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE billing_refund_allocation (
 id BIGINT AUTO_INCREMENT PRIMARY KEY, tenant_id BIGINT NOT NULL, request_id BIGINT NOT NULL,
 allocation_id BIGINT NOT NULL, amount_fen BIGINT NOT NULL,
 UNIQUE KEY uk_refund_allocation(tenant_id,request_id,allocation_id),
 KEY idx_refund_original(tenant_id,allocation_id),
 CHECK (amount_fen > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE billing_channel_record (
 id BIGINT AUTO_INCREMENT PRIMARY KEY, tenant_id BIGINT NOT NULL, channel_code VARCHAR(32) NOT NULL,
 external_ref VARCHAR(64) NOT NULL, business_ref VARCHAR(64) NOT NULL,
 direction VARCHAR(16) NOT NULL, amount_fen BIGINT NOT NULL, business_date DATE NOT NULL,
 operator_id BIGINT NOT NULL, created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 UNIQUE KEY uk_channel_record(tenant_id,channel_code,external_ref),
 KEY idx_channel_date(tenant_id,business_date,direction,business_ref),
 CHECK (amount_fen > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
