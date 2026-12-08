CREATE TABLE billing_tariff (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,tenant_id BIGINT NOT NULL,model_code VARCHAR(64) NOT NULL,
 effective_date DATE NOT NULL, daily_fen BIGINT NOT NULL,overdue_daily_fen BIGINT NOT NULL,deposit_fen BIGINT NOT NULL,activation_fen BIGINT NOT NULL,
 operator_id BIGINT NOT NULL,created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 UNIQUE KEY uk_tariff_version(tenant_id,model_code,effective_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE billing_account (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,tenant_id BIGINT NOT NULL,rental_ref VARCHAR(64) NOT NULL,customer_id BIGINT NOT NULL,model_code VARCHAR(64) NOT NULL,
 tariff_id BIGINT NULL,daily_fen BIGINT NOT NULL,overdue_daily_fen BIGINT NOT NULL,deposit_fen BIGINT NOT NULL,activation_fen BIGINT NOT NULL,
 start_date DATE NOT NULL,end_date DATE NOT NULL,source_revision BIGINT NOT NULL,as_of_date DATE NOT NULL,rental_status VARCHAR(24) NOT NULL,terminated_date DATE NULL,
 next_overdue_date DATE NOT NULL,catchup_pending BOOLEAN NOT NULL DEFAULT FALSE,status VARCHAR(16) NOT NULL DEFAULT 'OPEN',
 settlement_ref VARCHAR(64) NULL,settled_by BIGINT NULL,settled_at DATETIME(3) NULL,
 created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
 UNIQUE KEY uk_billing_account(tenant_id,rental_ref)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE billing_bill (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,tenant_id BIGINT NOT NULL,account_id BIGINT NOT NULL,source_key VARCHAR(150) NOT NULL,
 fee_type VARCHAR(24) NOT NULL,fee_subtype VARCHAR(32) NOT NULL,origin VARCHAR(24) NOT NULL,
 quantity INT NOT NULL,unit_fen BIGINT NOT NULL,amount_fen BIGINT NOT NULL,
 period_start DATE NULL,period_end DATE NULL,reason VARCHAR(500) NOT NULL,operator_id BIGINT NOT NULL,
 created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 UNIQUE KEY uk_bill_source(tenant_id,account_id,source_key),KEY idx_bill_account(tenant_id,account_id,id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE billing_payment (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,tenant_id BIGINT NOT NULL,account_id BIGINT NOT NULL,payment_ref VARCHAR(64) NOT NULL,
 target_bill_id BIGINT NULL,origin VARCHAR(24) NOT NULL,amount_fen BIGINT NOT NULL,status VARCHAR(16) NOT NULL,operator_id BIGINT NOT NULL,
 created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),UNIQUE KEY uk_payment_ref(tenant_id,payment_ref)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE billing_allocation (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,tenant_id BIGINT NOT NULL,account_id BIGINT NOT NULL,payment_id BIGINT NOT NULL,bill_id BIGINT NOT NULL,amount_fen BIGINT NOT NULL,
 UNIQUE KEY uk_payment_bill(tenant_id,payment_id,bill_id),KEY idx_allocation_bill(tenant_id,account_id,bill_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE billing_credit (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,tenant_id BIGINT NOT NULL,account_id BIGINT NOT NULL,bill_id BIGINT NOT NULL,request_id VARCHAR(64) NOT NULL,
 fee_subtype VARCHAR(32) NOT NULL,amount_fen BIGINT NOT NULL,reason VARCHAR(500) NOT NULL,operator_id BIGINT NOT NULL,
 created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),UNIQUE KEY uk_credit_request(tenant_id,account_id,request_id),KEY idx_credit_bill(tenant_id,account_id,bill_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE billing_refund (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,tenant_id BIGINT NOT NULL,account_id BIGINT NOT NULL,settlement_ref VARCHAR(64) NOT NULL,amount_fen BIGINT NOT NULL,
 status VARCHAR(16) NOT NULL DEFAULT 'SIMULATED',operator_id BIGINT NOT NULL,created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 UNIQUE KEY uk_refund_account(tenant_id,account_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE billing_sync_error (
 tenant_id BIGINT NOT NULL,rental_ref VARCHAR(64) NOT NULL,last_error VARCHAR(500) NOT NULL,updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
 PRIMARY KEY(tenant_id,rental_ref)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
