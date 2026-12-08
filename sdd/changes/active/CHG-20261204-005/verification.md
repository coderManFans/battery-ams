# Verification
NOT_RUN for this change. Tests implemented, CI and real E2E evidence pending. No production or cross-service atomicity claim. Need verify warehouse rollback and unavailable asset path before final convergence.

Warehouse real-MySQL tests added: identity/transaction/outbox, duplicate and invalid requests, unavailable/ineligible asset and injected failure after real outbox write. Stub only the HTTP asset API and injected failure; actual warehouse SQL and transaction manager. CI requires all four test methods to execute. Await run results.
