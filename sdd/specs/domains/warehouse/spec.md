# Warehouse — observed specification
Status: mixed — existing rules observed at 3b5955f; CHG-20261203-004 adds the verified movement-event requirement at 485e0ae. Other rules remain observed.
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
| WH-BR-011 | Proposed in CHG-20261204-005: POST /warehouses/returns accepts 1–200 distinct previously DISPATCHED inventory identities, matching tenant/code/model, and active destination. Asset service must confirm AVAILABLE and unassigned; reuse inventory identity and atomically persist inbound order, RETURN transaction and versioned outbox. Repeated return rejected. | WarehouseController.returnBatteries |
## Open decisions
Expiry currently emits no outbox event. Re-inbound after dispatch, asset existence validation, stocktake/adjustment rules and concurrency integration tests require further review. Warehouse outbox tests now exist; stocktake and return coverage remain separate.
