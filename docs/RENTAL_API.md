# Rental lifecycle (proposed Demo API)
Port 8086, rental-service; separate rental_db. Tenant and operator supplied in existing Demo style; no real customer master or production authentication.
- POST /api/v1/rentals: tenantId, requestId, batteryId, customerId, days (1–3650), operatorId. Requires previously dispatched AVAILABLE unassigned battery. 201 ACTIVE or 202 ACTIVATING. Same key/same payload resumes; different payload conflicts.
- GET /api/v1/rentals?tenantId=1&page=1&size=20; GET /api/v1/rentals/{rentalRef}?tenantId=1.
- POST /api/v1/rentals/{rentalRef}/renewals: tenantId, requestId, days, operatorId. Extend contractual end date once per key. Explicit termination only; overdue does not auto-return.
- POST /api/v1/rentals/{rentalRef}/terminate: tenantId, requestId, warehouseId, locationId, operatorId. 202 RETURNING until real asset projection receipt; 200 TERMINATED when complete. Same payload resumes.
- POST /api/v1/rentals/{rentalRef}/retry: tenantId. Scheduler also retries pending operations. Inspect lastError. Permanent participant conflict requires operator remediation, not blind compensation.
Warehouse and asset internal participant APIs use durable rentalRef receipts. Do not expose them directly in production. Billing, UI, risk/freeze coordination and real customer validation are later slices.
