# Verification
NOT_RUN for this change. Tests implemented, CI and real E2E evidence pending. No production or cross-service atomicity claim. Need verify warehouse rollback and unavailable asset path before final convergence.

Warehouse real-MySQL tests added: identity/transaction/outbox, duplicate and invalid requests, unavailable/ineligible asset and injected failure after real outbox write. Stub only the HTTP asset API and injected failure; actual warehouse SQL and transaction manager. CI requires all four test methods to execute. Await run results.

## Final scoped verification — 2026-12-08
PASS at 96daf9d127dfaae13abc74de7349ddeafcb05dda.
- CI: https://github.com/coderManFans/battery-ams/actions/runs/48008364647; backend 29 tests, 0 failures/errors/skips (asset 19, warehouse 7, workorder 1, preservation 1, telemetry 1). Six asset MySQL tests and four warehouse MySQL tests executed. Frontend and Compose config passed.
- SDD: https://github.com/coderManFans/battery-ams/actions/runs/48008364561 and https://github.com/coderManFans/battery-ams/actions/runs/48008354600 passed.
- Real Compose HTTP/MySQL/Redis/RocketMQ smoke: https://github.com/coderManFans/battery-ams/actions/runs/48008364589/job/147279987301. Logs confirm direct dispatch, return to different warehouse and repeat cycle, reserved dispatch, return to same warehouse and repeat cycle. Script checks inventory identity, AVAILABLE/DISPATCHED transitions, invalid destination/identity/duplicate batch rejection, and asset version/location on each cycle.
- Warehouse MySQL tests verify reuse, transaction/outbox, invalid request rejection, asset API unavailable/frozen rejection, and injected late outbox failure rollback; HTTP dependency is stubbed in these tests, actual HTTP verified by Compose.
- User explicitly authorized completion and merge. Agent reviewed scoped implementation and evidence; no independent human code review, production acceptance, full rental termination, distributed atomicity, or historical migration claimed. Asset lifecycle concurrency across services remains a separate rental orchestration concern. Archive commit must pass CI before merge.
