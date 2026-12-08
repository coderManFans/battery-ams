CREATE TABLE rental_order (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
 tenant_id BIGINT NOT NULL,rental_ref VARCHAR(64) NOT NULL,request_id VARCHAR(64) NOT NULL,
 battery_id BIGINT NOT NULL,active_battery_id BIGINT NULL,battery_code VARCHAR(64) NOT NULL,model_code VARCHAR(64) NOT NULL,
 customer_id BIGINT NOT NULL,initial_days INT NOT NULL,operator_id BIGINT NOT NULL,
 status VARCHAR(24) NOT NULL,start_date DATE NOT NULL,end_date DATE NOT NULL,
 terminate_request_id VARCHAR(64) NULL,return_warehouse_id BIGINT NULL,return_location_id BIGINT NULL,return_operator_id BIGINT NULL,
 return_order_no VARCHAR(32) NULL,last_error VARCHAR(500) NULL,
 created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
 UNIQUE KEY uk_rental_ref(tenant_id,rental_ref),UNIQUE KEY uk_rental_request(tenant_id,request_id),
 UNIQUE KEY uk_active_battery(tenant_id,active_battery_id),KEY idx_rental_pending(status,updated_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE rental_renewal (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,tenant_id BIGINT NOT NULL,rental_ref VARCHAR(64) NOT NULL,
 request_id VARCHAR(64) NOT NULL,days INT NOT NULL,operator_id BIGINT NOT NULL,previous_end_date DATE NOT NULL,new_end_date DATE NOT NULL,
 created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 UNIQUE KEY uk_renewal_request(tenant_id,rental_ref,request_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
