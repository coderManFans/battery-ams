# workorder observed specification
Status: observed; approval and per-rule acceptance pending. Source revision: 3b5955f.
Source: backend/workorder-service/src/main/java/me/coderman/batteryams/workorder/api/WorkOrderController.java

- WO-BR-001: create: types REPAIR, INSPECTION, MAINTENANCE, EXCEPTION
- WO-BR-002: create: priorities LOW, NORMAL, HIGH, URGENT
- WO-BR-003: create: PENDING and creation log
- WO-BR-004: assign: PENDING or ASSIGNED only
- WO-BR-005: allowed: PENDING→CANCELLED; ASSIGNED→ACCEPTED/CANCELLED; ACCEPTED→IN_PROGRESS/CANCELLED; IN_PROGRESS→WAITING_REVIEW/CANCELLED; WAITING_REVIEW→COMPLETED/IN_PROGRESS; otherwise reject
- WO-BR-006: transition: row lock and version check
- WO-BR-007: create/assign/transition: log in same transaction
- WO-BR-008: list: tenant filter, page size 1–200

## Open decisions
Historical DRAFT not implemented by create; actor authorization and asset linkage not verified.
