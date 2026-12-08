# workorder observed specification
Status: mixed — historical observations at 3b5955f; CHG-20261208-009 rules 009–014 verified at be6cf0de3f28655e5e6d5bc59842fe7c8f56502a. Unrelated rules remain observed.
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
Historical DRAFT not implemented. Managed asset/risk linkage and Demo actor-ID checks now follow verified rules 009–014; production staff authorization remains separate. Historical WO-BR-005 matrix applies to EXCEPTION; managed work orders use WO-BR-010/012/013.

## Verified managed work orders (CHG-20261208-009)
- WO-BR-009: REPAIR, INSPECTION, MAINTENANCE require exact same-tenant asset identity; optional linked risk must match battery. Create requestId (required for these types) is tenant-unique, identical replay returns original order; conflicting payload rejects. EXCEPTION retains generic workflow.
- WO-BR-010: Managed order follows PENDING -> ASSIGNED -> ACCEPTED -> STARTING -> IN_PROGRESS -> WAITING_REVIEW -> COMPLETING -> COMPLETED. Only assignee accepts, starts and submits results. Cancellation permitted before STARTING only; no cancellation that bypasses a hold. EXCEPTION retains prior transitions.
- WO-BR-011: Start durably requests a separate preservation hold keyed by work order number, confirmed before IN_PROGRESS. Workorder-owned hold blocks warehouse movement through existing risk workflow, retains original lifecycle and rental ownership. Existing linked risk is context, not owned by work order.
- WO-BR-012: Execution results retain PASS/ATTENTION/FAIL, mandatory findings and work performed, executor and timestamp. RequestId replay returns same result without new history. Submit only in IN_PROGRESS, moves to WAITING_REVIEW. Review by another operator with current resultId and nonempty comment; failed/attention result cannot approve, rejection requires reason and rework, all attempts retained.
- WO-BR-013: Approve PASS durably enters COMPLETING, resolves only workorder-owned hold, waits for preservation RESOLVED before COMPLETED. Unrelated risk holds remain. No generic risk resolve bypass for workorder-owned risk. No physical device or automatic independent risk disposition.
- WO-BR-014: Pending start/complete persisted with error, explicit retry and scheduler; participant failure cannot mark false completion. Tenant-scoped details/logs/results, version increments and transactional local writes. No cross-DB transaction, actual staff authorization, maintenance schedule or spare-parts inventory in scope.

Implementation notes: managed results remain immutable in their execution content and retain review outcome; retrying a result returns original resultId and original submission acknowledgement. Workorder-owned hold risk uses SYSTEM/WO:<orderNo>. Independent risks require separate disposition. See docs/WORKORDER_API.md and archived evidence.
