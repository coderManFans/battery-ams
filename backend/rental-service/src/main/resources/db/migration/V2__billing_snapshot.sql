ALTER TABLE rental_order ADD COLUMN billing_revision BIGINT NOT NULL DEFAULT 0,
 ADD COLUMN terminated_date DATE NULL;
