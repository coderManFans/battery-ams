# Rental lifecycle — verified CHG-20261208-006
Status: verified for greenfield Demo at ea5ab37c22c0a5a60c7f403015acad8720aee3e6; effective on merge. See archived change for evidence and limitations.
RNT-BR-001: Tenant-scoped rental creation on one previously dispatched battery, positive customer and duration; at most one open rental per battery. Repeated create request ID with identical parameters resumes the same order; different parameters conflict.
RNT-BR-002: ACTIVATING becomes ACTIVE only after warehouse dispatch claim and asset AVAILABLE/unassigned -> IN_SERVICE with matching rental reference; durable idempotent participant commands and recoverable pending state.
RNT-BR-003: ACTIVE rental renews by positive days from contractual end date, with a unique idempotency request ID; no second extension on replay. No automatic termination at expiry.
RNT-BR-004: ACTIVE -> RETURNING -> TERMINATED; target warehouse/location fixed by first termination request. Release asset to AVAILABLE with rental reference retained, accept rental-authorized warehouse return, wait for actual asset projection receipt before marking TERMINATED.
RNT-BR-005: Ordinary return cannot bypass a warehouse rental claim. Asset lifecycle changes cannot bypass active rental ownership; return projection matches the rental reference and atomically clears it. Never access another service's database.
RNT-BR-006: Tenant-scoped detail/list, persisted workflow state and retry; transient failures preserve pending state and error. No payment, real customer master validation, pricing, risk freeze orchestration or production security certification in this slice.

## State ownership and operation constraints
Rental order owns ACTIVATING / ACTIVE / RETURNING / TERMINATED; warehouse claim owns DISPATCHED inventory exclusivity; asset owns lifecycle and rental_ref. UTC contract dates, one battery per order, 1–3650 days per create/renew request; renewal adds to prior end date. Customer ID is external reference. Transient HTTP failures preserve order and lastError; scheduler retries. Permanent participant rejection after partial success requires operator remediation, not blind compensation. Internal participant endpoints are not production-authorized. Risk/freeze coordination and billing are later changes.

Preservation integration (PRS-BR-013): retain rental reference and contract while frozen; renewal allowed, physical termination pending until release unless the return was already committed before freeze.

Workorder-managed hold reuses PRS-BR-013 semantics without changing rental contract or ownership (WO-BR-011/013). Existing rental-freeze E2E covers IN_SERVICE restore; combined active-rental workorder physical operations are not separately accepted.

## Billing integration (CHG-20261208-010)
Billing source is authoritative rental snapshot with monotonic billing_revision on activation/renewal/return intent/confirmed termination. confirmed terminated_date is UTC and only set when actual asset return receipt exists. New renewals allowed on or before contract end date, not after; original renewal replay remains idempotent. Billing independently computes contract fees, overdue, receipts and settlement. Payment does not block physical return; no automatic contract suspension while frozen. See BIL-BR-001–010. Prior renewal rule is qualified by this change.
