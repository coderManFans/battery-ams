# Rental lifecycle (verified Demo API)
Port 8086, rental-service; separate rental_db. Tenant and operator supplied in existing Demo style; no real customer master or production authentication.
- POST /api/v1/rentals: tenantId, requestId, batteryId, customerId, days (1–3650), operatorId. Requires previously dispatched AVAILABLE unassigned battery. 201 ACTIVE or 202 ACTIVATING. Same key/same payload resumes; different payload conflicts.
- GET /api/v1/rentals?tenantId=1&page=1&size=20; GET /api/v1/rentals/{rentalRef}?tenantId=1.
- POST /api/v1/rentals/{rentalRef}/renewals: tenantId, requestId, days, operatorId. Extend contractual end date once per key. Explicit termination only; overdue does not auto-return.
- POST /api/v1/rentals/{rentalRef}/terminate: tenantId, requestId, warehouseId, locationId, operatorId. 202 RETURNING until real asset projection receipt; 200 TERMINATED when complete. Same payload resumes.
- POST /api/v1/rentals/{rentalRef}/retry: tenantId. Scheduler also retries pending operations. Inspect lastError. Permanent participant conflict requires operator remediation, not blind compensation.
Warehouse and asset internal participant APIs use durable rentalRef receipts. Do not expose them directly in production. Billing, UI, risk/freeze coordination and real customer validation are later slices.

Internal participants: POST /api/v1/warehouses/rental-claims, POST /api/v1/assets/{id}/rental-activate, POST /api/v1/assets/{id}/rental-release, POST /api/v1/warehouses/rental-returns, GET /api/v1/assets/{id}/rental-return-receipt. Use the rental API for normal operations; do not call participant commands independently. Docker Compose creates rental_db on a fresh demo volume; existing development databases need CREATE DATABASE IF NOT EXISTS rental_db (no historical migration rehearsal). OpenAPI at http://localhost:8086/v3/api-docs. Contract dates are UTC, end date starts from UTC request date plus duration. Permanent failures require operator diagnosis; no automatic compensating cancellation in this slice.

## 计费联动
CHG-20261208-010：新增独立 billing-service :8087，租赁合同的计费快照与确认退租日期通过内部 REST 提供。新续租不得晚于 UTC 到期日（当天允许）；已成功的请求可重放。物理归还不要求先支付，财务结算需全部账单结清。详见 [BILLING_API.md](BILLING_API.md)。
