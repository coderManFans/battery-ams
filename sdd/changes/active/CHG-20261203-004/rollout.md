# Movement revision rollout (draft, not production approval)

## Preconditions
- Stop all warehouse movement writers and asset location writers; keep old consumers and relay running until drained.
- Verify pending/failed outbox, broker consumer lag, retries and dead-letter messages. Resolve outstanding events before cutover; do not blindly replay legacy messages.
- Reconcile inventory and asset location by tenant and battery code. Dispatched inventory must not retain a warehouse location; resolve mismatches with reviewed corrections, not lifecycle transitions.
- Back up both databases and record reconciliation evidence. Verify no duplicate tenant/battery codes and no existing revision divergence.

## Deployment
1. With writes paused, apply additive Flyway migrations to both services. For a first cutover, both producer and consumer revisions must start at zero; never reset an already versioned deployment.
2. Deploy compatible asset consumer before warehouse producer. Legacy inbound/transfer may update only revision-zero assets; legacy outbound remains inbox-only. This is a transition limitation, not a safe replay mechanism.
3. Deploy warehouse producer. Run inbound/transfer/direct and reserved dispatch smoke on disposable environment before enabling business writes.
4. Resume writes only after reconciliation and smoke approval. Monitor outbox backlog, consumer retry/DLQ, revision gaps and source mismatches.

## Failure handling
- Pause writes on revision gaps or mismatches; investigate missing predecessor events and replay in order using original event IDs.
- Do not reset revisions, delete inbox entries, or synthesize lifecycle transitions to force success.
- After versioned events have been emitted, rollback to legacy binaries is unsafe. Prefer forward repair; any coordinated restore requires both databases and broker/outbox recovery plan and explicit approval.

## Open evidence
- Existing-data reconciliation script and dry run not yet implemented.
- Legacy replay, real broker duplicate delivery and operational recovery not yet verified.
- Demo only; production rollout requires separate review.
