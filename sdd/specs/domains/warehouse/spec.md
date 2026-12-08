# Warehouse — observed specification
Status: mixed — existing rules observed at 3b5955f; CHG-20261203-004 adds the verified movement-event requirement at 485e0ae. CHG-20261204-005 adds verified eligible return at 96daf9d. Other rules remain observed.
| Rule ID | Observed behavior | Source |
|---|---|---|
| WH-BR-001 | Inbound requires active tenant warehouse and active matching location; 1–200 distinct battery IDs and codes. | WarehouseController.inbound |
| WH-BR-002 | Inbound creates AVAILABLE inventory, transaction rows and outbox in one transaction; duplicate key returns 409. | WarehouseController.inbound |
| WH-BR-003 | Direct outbound requires AVAILABLE inventory in tenant warehouse, locks rows, changes to DISPATCHED, records transaction and outbox. | WarehouseController.outbound |
| WH-BR-004 | Transfer requires AVAILABLE source inventory and active destination warehouse/location; changes location and writes transaction/outbox. | WarehouseController.transfer |
| WH-BR-005 | Reservation requires AVAILABLE inventory; TTL defaults to 30 minutes, valid 1–1440; inventory becomes RESERVED and reservation ACTIVE. | WarehouseController.reserve |
| WH-BR-006 | Release requires ACTIVE reservation, restores RESERVED inventory to AVAILABLE; repeated RELEASED request returns alreadyApplied. | WarehouseController.releaseReservation |
| WH-BR-007 | Dispatch requires ACTIVE unexpired reservation with RESERVED items; inventory and reservation become DISPATCHED; outbound order COMPLETED. | WarehouseController.dispatchReservation |
| WH-BR-008 | Expiry job locks up to 100 ACTIVE expired reservations, restores RESERVED inventory and marks reservation/items EXPIRED. Default delay 30 seconds. | ReservationExpiryJob |
| WH-BR-009 | Direct outbound, transfer and reserve accept 1–200 distinct battery codes. | WarehouseController.validateBatteryCodes |
| WH-BR-010 | Direct and reserved dispatch both publish warehouse.outbound.completed with the source warehouse and per-battery movement revisions through transactional outbox; reserved dispatch also identifies the reservation. Both leave inventory DISPATCHED and trigger the same asset location projection. | WarehouseController; OutboxService; CHG-20261203-004 |
| WH-BR-011 | Verified in CHG-20261204-005: POST /api/v1/warehouses/returns accepts 1–200 distinct previously DISPATCHED inventory identities, matching tenant/code/model, and active destination. Asset service must confirm AVAILABLE and unassigned; reuse inventory identity and atomically persist inbound order, RETURN transaction and versioned outbox. Repeated return rejected. | WarehouseController.returnBatteries |
## Open decisions
Expiry currently emits no outbox event. Eligible re-inbound and asset identity precheck are covered by WH-BR-011. General initial inbound asset existence validation, stocktake/adjustment rules and cross-service lifecycle coordination remain separate. Warehouse outbox and return MySQL tests exist.

## Rental ownership (CHG-20261208-006)
Claim only matching DISPATCHED inventory with no existing claim; store durable rental reference. Ordinary returns reject claimed inventory. Rental-authorized return reuses inventory row and persists return order, transaction, movement revision, outbox and replay receipt atomically. Identical replay returns original order; different destination conflicts. See rental spec rules RNT-BR-002/004/005.

Risk gate (PRS-BR-011) independently blocks new inventory movements, reservation/dispatch, return, claim, and loss adjustment; reservation release/expiry permitted. Inventory state unchanged by hold; riskHoldCount exposed.

Workorder-owned risk hold reuses existing warehouse risk gate (WO-BR-011/013). New stock movement remains blocked while any independent hold remains.
