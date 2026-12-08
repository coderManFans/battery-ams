ALTER TABLE battery_asset ADD COLUMN rental_ref VARCHAR(64) NULL;
CREATE TABLE asset_rental_receipt (
 tenant_id BIGINT NOT NULL, rental_ref VARCHAR(64) NOT NULL, action VARCHAR(24) NOT NULL,
 battery_id BIGINT NOT NULL, operator_id BIGINT NOT NULL, created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 PRIMARY KEY(tenant_id,rental_ref,action)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
