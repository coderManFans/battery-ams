# Warehouse → Asset event contract (observed)
Status: observed, not an approved compatibility contract. Source revision: 3b5955f.
Topic default: battery-warehouse-events. Producer OutboxService envelope: eventId, eventType, eventVersion=1, occurredAt, tenantId, aggregateType, aggregateId, data. Outbox row starts PENDING.
| Event type | Observed producer data | Asset consumer |
|---|---|---|
| warehouse.inbound.completed | warehouseId, batteryCodes, itemCount | reconcile location and lifecycle |
| warehouse.transfer.completed | fromWarehouseId, toWarehouseId, batteryCodes | reconcile location |
| warehouse.outbound.completed | warehouseId, batteryCodes; reservationNo on reserved dispatch | inbox only |
| warehouse.inventory.reserved | warehouseId, batteryCodes, ttlMinutes | inbox only |
| warehouse.inventory.reservation.released | itemCount | inbox only |
| warehouse.inventory.adjusted | producer payload not yet reviewed | inbox only |
EV-BR-001: consumer requires nonblank eventId, eventType, aggregateType, aggregateId and positive tenantId; unknown type throws.
EV-BR-002: Redis lock TTL 60 seconds; lock contention throws; duplicate-key exception acknowledged; inbox insert and projection share transaction.
EV-BR-003: inbound/transfer require positive destination warehouse ID and nonempty batteryCodes; incompatible asset throws.
Open: version enforcement, ordering, retry/DLQ, dispatch destination, expiry event and adjustment payload. Do not infer guarantees.
