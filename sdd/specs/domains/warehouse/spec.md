# Warehouse — observed specification
Status: observed, business approval and acceptance pending. Source revision: 3b5955f.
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
## Open decisions
Expiry currently emits no outbox event. Re-inbound after dispatch, asset existence validation, stocktake/adjustment rules and concurrency integration tests require further review. No warehouse test directory found in source tree.
