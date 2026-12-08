# Verification
NOT_RUN. Proposal only.

First implementation slice: scope duplicate acknowledgement to inbox insert; add mocked unit tests. CI pending. Outbound projection and ordering remain unimplemented; no acceptance claim.

Second implementation slice: versioned outbound consumer and asset revision column. Legacy outbound remains inbox-only. Producer and inbound/transfer revision support are pending; not deployable as a complete feature. CI pending.

Third slice: producer revision allocation in existing outbox transaction; versioned inbound/transfer projection; legacy arrival restricted to revision zero. CI and real DB tests pending. Rollout requires drain and reconcile before enabling versioned producer; legacy messages must not be replayed across cutover. No production acceptance.

Fourth slice: added five mocked asset projection tests for outbound, stale revisions, gaps/equal revisions, source mismatch, and versioned arrival. Prior commit CI passed; new tests pending. Real transaction and producer tests still pending.

Fifth slice: warehouse outbox mock tests and explicit Surefire version. Prior CI green, actual test counts not inspected. New CI and real database evidence pending.

Verified commit ff0ecd385e77a059d92aef7068dae58cde71f3a7: CI https://github.com/coderManFans/battery-ams/actions/runs/47268451057/job/144824840712, Surefire 3.5.4, asset 13, warehouse 3, workorder 1, preservation 1, telemetry 1; 19 tests, zero failures/errors/skips. SDD runs 47268451178 and 47268445442 successful. Added CI report gate and artifact retention; new CI pending. Real DB/broker acceptance still pending.

CI gate commit 410d45e passed runs 47268801340/47268801345/47268791920. Added isolated MySQL 8 CI service and three integration tests using Flyway and explicit Spring JDBC transactions; require report and no skipped integration tests in CI. New CI pending; Redis/RocketMQ end-to-end not yet covered.

CI 47274000005 failed: all three MySQL tests errored in seed due to fk_asset_model; 13 asset unit tests passed. Corrected tenant-scoped model fixture before inserting assets; no production schema changes. Retest pending.

Verified b5adb21: 22 tests passed, 3 real MySQL tests, zero skipped/errors/failures. CI 47274194976 job 144843860232. Added disposable Compose smoke workflow covering inbound, transfer, direct and reserved dispatch via real HTTP and asynchronous asset projection. New workflow not yet verified.

Commit 10896e2: regular CI 47277032855 and SDD 47277032850/47277026327 passed; smoke 47277032944 in progress at inspection. Added draft rollout and rollback constraints; no production approval.

User scope decision: greenfield project; historical data migration rehearsal, legacy replay and existing-data reconciliation are not acceptance gates. Prioritize normal business closure and current-contract E2E. Retain idempotency and transaction tests.

Current-contract E2E evidence: commit 8fbc5c296f2c72103f04007906d083b5766ab274; CI https://github.com/coderManFans/battery-ams/actions/runs/47290867195; SDD https://github.com/coderManFans/battery-ams/actions/runs/47290867098; real Compose smoke https://github.com/coderManFans/battery-ams/actions/runs/47290867202 all successful. Direct and reserved dispatch flow verified by smoke workflow. Formal trace mapping and review remain pending; no production acceptance.

## Convergence review — 2026-12-08
PASS for scoped current-contract acceptance, verified source 485e0aea3f575a4bc053a5aee3e3cfaa1a51e18f.
- CI: https://github.com/coderManFans/battery-ams/actions/runs/47981493024 (backend, frontend, docker-config all successful).
- SDD: https://github.com/coderManFans/battery-ams/actions/runs/47981493052 and https://github.com/coderManFans/battery-ams/actions/runs/47981485608 successful.
- Real Compose smoke: https://github.com/coderManFans/battery-ams/actions/runs/47981492926 successful; both inbound-transfer-direct dispatch and inbound-transfer-reserved dispatch.
- Reviewed Java test methods and actual production code. Scoped new rule IDs replace misleading mappings to historical manual-transition rules; those historical rules remain observed. Warehouse smoke is additional evidence, not a fabricated JUnit test node.
- Limitations: concurrent database deduplication is proven, Redis lock expiry itself is not; stale projection uses a simulated newer position, not a full return cycle. Actual return/re-inbound belongs to next change. No historical migration, replay, production acceptance or independent human code review claimed. User authorized convergence and requested completion. Final archive/merge requires green CI on the convergence commit and review per governance.

## Archive decision
Convergence commit c253213bead0d087c67494cafc2f32108015df3f passed SDD (48006802116, 48006794170), CI (48006801933), and real Compose smoke (48006801968). User requested completion of convergence and merge. Agent reviewed the scoped evidence; no independent human code review claimed. Archived change only; baseline-001 and unrelated observations remain unverified. Merge awaits checks on archive commit.
