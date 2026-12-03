# CHG-20261203-002 — Asset and warehouse observed rules
Status: review pending; depends on CHG-20261203-001.
Source revision: 3b5955f7cebddc143b2ad2c30633e87380c22f7b
Baseline: baseline-001; governance: 1.0.0
## Scope
Extract observed rules from AssetController, BatteryStatus, asset V1 migration, WarehouseController, ReservationExpiryJob, WarehouseEventConsumer, ConsumedEventService and OutboxService. No business code change.
## Acceptance
Rules have stable IDs and source references; observed behavior is distinguished from business approval; open discrepancies recorded; no unrun test claimed as passed.
## Verification
Source inspection only. Existing asset messaging tests are candidate evidence, not verified per-rule coverage. Warehouse integration coverage pending. PR CI pending.
## Convergence
Requires review of lifecycle discrepancies and business intent before promotion to approved baseline.
