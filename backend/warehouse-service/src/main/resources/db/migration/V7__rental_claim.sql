ALTER TABLE inventory_item ADD COLUMN rental_ref VARCHAR(64) NULL;
CREATE TABLE warehouse_rental_claim (
 tenant_id BIGINT NOT NULL,rental_ref VARCHAR(64) NOT NULL,battery_id BIGINT NOT NULL,
 battery_code VARCHAR(64) NOT NULL,model_code VARCHAR(64) NOT NULL,status VARCHAR(24) NOT NULL,
 return_warehouse_id BIGINT NULL,return_location_id BIGINT NULL,return_operator_id BIGINT NULL,return_order_no VARCHAR(32) NULL,
 PRIMARY KEY(tenant_id,rental_ref)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
