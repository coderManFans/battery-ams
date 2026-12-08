# Finance extension proposal (07B)
Status: proposal, not implemented or verified. Base: 61fd1e5. Preserve roadmap items 08–10.
## Scope
Extend billing-service and billing_db only. Simulated CNY integer-fen transactions; no external payment, migration rehearsal or real accounting ledger. Tenant-scoped operations with audit and durable idempotency.
## Rules
- Reconciliation: import simulated channel records by tenant/channel/external reference; immutable original records; compare successful receipts and executed refunds by reference, direction and amount. Classify MATCHED, CHANNEL_ONLY, INTERNAL_ONLY, AMOUNT_MISMATCH, DUPLICATE. Resolve differences with operator and reason; never silently create payment or modify original record.
- Refund: separate refund request and allocation records; REQUESTED -> APPROVED/REJECTED -> SUCCEEDED/FAILED. Lock billing account and payment before approval/execution. Reserve pending amounts; total pending and successful refunds cannot exceed original successful payment allocations. Non-deposit refunds reopen receivable unless paired with authorized compensating credit. Preserve existing settlement deposit refund and prevent duplicate return. Failed execution releases reservation. Exact request replays return original result; changed payload conflicts.
- Arrears: derive outstanding from bill minus receipts and credits plus reversed allocations; UTC due date policy for Demo is bill creation date plus seven days, explicitly provisional. Partial payments reduce outstanding; full payment clears it. Never equate overdue physical occupancy fee with arrears. Risk hold only for overdue unpaid balance; use dedicated stable hold identity and release only that hold. Durable retry for cross-service hold synchronization; never write another service database.
- Financial movements: append-only simulated receipt/refund projection, no double counting settlement refunds. Preserve immutable source references and traceability.
## Work sequence
1. Review existing billing transaction locking, preservation API and SDD governance; formalize change manifest, feature and traceability.
2. Add Flyway schema and transactional service implementation; integrate existing billing calculations and settlement restrictions.
3. Add API contracts, scheduler and risk retry, frontend integration aligned with stage 08.
4. Test tenant isolation, duplicate/conflicting requests, concurrent refunds, partial refunds, settlement interaction, missing/duplicate channel records, overdue boundaries, partial/full repayment, unrelated holds, and retry recovery.
5. Run SDD validator, Maven/MySQL tests, compose smoke and CI; archive only verified evidence; merge only green checks.
## Acceptance examples
- Payment 10000 fen; simultaneous refunds 7000 and 4000 cannot both succeed.
- Channel receipt 10000 vs internal 9000 produces amount difference, not an automatic correction.
- Two runs of identical reconciliation produce one logical discrepancy.
- Unpaid 10000, repayment 4000 leaves 6000; final repayment clears arrears and its dedicated hold, not telemetry or maintenance holds.
- Existing deposit settlement refund cannot be repeated via general refund API.
