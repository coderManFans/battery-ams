# Asset — observed specification
Status: mixed — existing rules observed at 3b5955f; CHG-20261203-004 adds the user-approved outbound rule, verified against 485e0ae. CHG-20261204-005 adds verified eligible return at 96daf9d. Unrelated rules remain observed.
| Rule ID | Observed behavior | Source |
|---|---|---|
| AST-BR-001 | Battery code and serial number are independently unique within tenant; duplicate create returns 409. | AssetController.create; V1__create_asset_tables.sql |
| AST-BR-002 | Create requires enabled model in same tenant and SOC/SOH in [0,100]; initial lifecycle REGISTERED, health NORMAL, version 0. | AssetController.create |
| AST-BR-003 | Manual transitions follow the matrix below; illegal transitions return 409. | AssetController.allowed |
| AST-BR-004 | Manual transition locks row, increments version and inserts history in one transaction. | AssetController.transition |
| AST-BR-005 | Inbound event reconciles REGISTERED or AVAILABLE asset to warehouse; REGISTERED becomes AVAILABLE. | ConsumedEventService.applyInbound |
| AST-BR-006 | Transfer event changes warehouse location only for AVAILABLE assets. | ConsumedEventService.applyTransfer |
| AST-BR-007 | Missing or incompatible asset causes inbound/transfer transaction failure. | ConsumedEventService |
| AST-BR-008 | A current versioned outbound event for the matching tenant, battery code and source warehouse clears both location fields, advances asset version and warehouse movement revision, and leaves lifecycle unchanged (AVAILABLE remains AVAILABLE until rental activation). No invented destination or lifecycle history entry. | ConsumedEventService.applyOutbound; CHG-20261203-004 |
| AST-BR-009 | Verified in CHG-20261204-005: a RETURN inbound event requires movement revisions; stale revisions are ignored under EV-BR-005, a new projection must be next in sequence and the asset must be AVAILABLE and unassigned. Restore destination warehouse without lifecycle change. | ConsumedEventService.applyVersionedArrival |
## Manual lifecycle matrix
- REGISTERED → AVAILABLE
- AVAILABLE → IN_SERVICE, FROZEN, UNDER_REPAIR, RETIRED
- IN_SERVICE → FROZEN, UNDER_REPAIR
- FROZEN → AVAILABLE, UNDER_REPAIR, RETIRED
- UNDER_REPAIR → AVAILABLE, RETIRED
- RETIRED → none
All other manual transitions rejected. Inventory status is separate.
## Open decisions
Historical docs/STATE_MACHINE.md includes RESERVED and IN_TRANSIT in lifecycle; implementation does not. Event inbound does not insert status history. Current outbound follows AST-BR-008; versionless outbound is inbox-only, outside greenfield acceptance. Eligible return follows AST-BR-009. Rental activation/termination and dedicated movement history remain separate scope.
