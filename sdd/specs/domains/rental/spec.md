# Rental lifecycle — proposed CHG-20261208-006
Status: proposed until scoped verification and convergence.
RNT-BR-001: Tenant-scoped rental creation on one previously dispatched battery, positive customer and duration; at most one open rental per battery. Repeated create request ID with identical parameters resumes the same order; different parameters conflict.
RNT-BR-002: ACTIVATING becomes ACTIVE only after warehouse dispatch claim and asset AVAILABLE/unassigned -> IN_SERVICE with matching rental reference; durable idempotent participant commands and recoverable pending state.
RNT-BR-003: ACTIVE rental renews by positive days from contractual end date, with a unique idempotency request ID; no second extension on replay. No automatic termination at expiry.
RNT-BR-004: ACTIVE -> RETURNING -> TERMINATED; target warehouse/location fixed by first termination request. Release asset to AVAILABLE with rental reference retained, accept rental-authorized warehouse return, wait for actual asset projection receipt before marking TERMINATED.
RNT-BR-005: Ordinary return cannot bypass a warehouse rental claim. Asset lifecycle changes cannot bypass active rental ownership; return projection matches the rental reference and atomically clears it. Never access another service's database.
RNT-BR-006: Tenant-scoped detail/list, persisted workflow state and retry; transient failures preserve pending state and error. No payment, real customer master validation, pricing, risk freeze orchestration or production security certification in this slice.
