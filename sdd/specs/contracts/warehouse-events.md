# Warehouse → Asset event contract (observed)
Status: mixed — original envelope observed at 3b5955f; current greenfield movement contract verified at 485e0ae (CHG-20261203-004). Eligible return contract verified at 96daf9d (CHG-20261204-005). No historical replay or production compatibility claim.
Topic default: battery-warehouse-events. Producer OutboxService envelope: eventId, eventType, eventVersion=1, occurredAt, tenantId, aggregateType, aggregateId, data. Outbox row starts PENDING.
| Event type | Observed producer data | Asset consumer |
|---|---|---|
| warehouse.inbound.completed | warehouseId, batteryCodes, itemCount, movementRevisions | reconcile location and lifecycle |
| warehouse.transfer.completed | fromWarehouseId, toWarehouseId, batteryCodes, movementRevisions | reconcile location |
| warehouse.outbound.completed | warehouseId, batteryCodes, movementRevisions; reservationNo on reserved dispatch | clear matching source warehouse location without lifecycle change |
| warehouse.inventory.reserved | warehouseId, batteryCodes, ttlMinutes | inbox only |
| warehouse.inventory.reservation.released | itemCount | inbox only |
| warehouse.inventory.adjusted | producer payload not yet reviewed | inbox only |
EV-BR-001: consumer requires nonblank eventId, eventType, aggregateType, aggregateId and positive tenantId; unknown type throws.
EV-BR-002: Redis lock TTL 60 seconds; lock contention throws; only duplicate-key exception from inbox insertion acknowledged; inbox insert and projection share transaction.
EV-BR-003: inbound/transfer require positive destination warehouse ID and nonempty batteryCodes; incompatible asset throws.
EV-BR-004: Current inbound, transfer and outbound producers allocate a positive per-tenant/per-battery movement revision in the same warehouse transaction as outbox insertion; eventVersion remains schema version 1. Reservation alone does not allocate a movement revision.
EV-BR-005: Versioned movement projection locks the asset row. Older revisions are ignored; equal revision for a new event ID and gaps fail; only current+1 may advance. Transfer and outbound require matching source warehouse. Versioned inbound/transfer apply the destination and lifecycle eligibility rules. Do not infer broker-level global ordering.
EV-BR-006: Same event ID commits projection at most once, including concurrent database delivery; projection failure rolls back inbox and earlier asset updates in the batch. Redis lock is an additional defense, not the authoritative deduplication gate.
EV-BR-007: Verified in CHG-20261204-005: RETURN uses warehouse.inbound.completed with data.operation=RETURN, mandatory movementRevisions, transactional inbox and current revision rules. Reject incompatible asset location/lifecycle and roll back inbox. No distributed atomicity guarantee.
Versionless arrival is restricted to revision zero; versionless outbound is inbox-only. Historical migration and replay excluded by user decision. Open: schema version enforcement, broker retry/DLQ policy, dispatch destination, expiry event and adjustment payload. Redis lock-expiry behavior not independently tested.

## Rental return extension (CHG-20261208-006)
The current RETURN payload optionally carries rentalRef for a rental-authorized return. Asset projection requires the same reference and eligible AVAILABLE unassigned asset; atomically clears ownership and inserts a durable RETURNED receipt. Ordinary inbound/return cannot overwrite a rental-owned asset. Existing eventVersion=1 and per-battery revision/inbox rules remain. See rental spec RNT-BR-004/005.

Managed freeze (PRS-BR-011): already committed versioned movement can project with captured AVAILABLE state without removing FROZEN; rental return can clear rental reference and persist receipt while preserving freeze.
