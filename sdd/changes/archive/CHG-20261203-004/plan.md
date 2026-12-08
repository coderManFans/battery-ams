# Technical plan (original design; superseded where noted)
- Existing nullable current_location_type/current_location_id permit clearing without schema change.
- Preserve lifecycle, health, ownership; update version on actual location change.
- Match tenant, battery code and source warehouse; do not clear another warehouse or station.
- Inbox and projection remain atomic. Same event ID replay remains deduplicated.
- Same-warehouse re-inbound followed by delayed old outbound cannot be distinguished by source match alone. Investigate producer sequence/version before implementation; timestamps alone are not a guaranteed ordering mechanism.
- Movement audit: evaluate dedicated history versus existing inbox payload; do not write false lifecycle transitions.
- Direct and reserved dispatch share contract. No rental activation in scope.

## Idempotency and ordering design
Keep Redis token lock and authoritative inbox unique event_id. Narrow duplicate handling to inbox insertion only: projection duplicate errors must propagate and roll back. Lock expiry must not permit double committed mutation. Warehouse eventVersion is schema version, not sequence. Proposed per-tenant/per-battery monotonic movement revision allocated transactionally under warehouse ownership; carry per-battery revision in inbound/transfer/outbound (including reserved dispatch). Asset persists last applied warehouse revision atomically with projection and inbox. Stale revision no-op with audit; equal revision with distinct event ID requires conflict policy; gaps require retry/reconciliation, not blind application. Legacy unversioned events require explicit rollout/drain and reconciliation; no timestamp fallback. Existing warehouse unique tenant/battery prevents re-inbound insert; verify return flow separately. Audit initially via inbox and movement revision, not false lifecycle history. No production code until compatibility plan is resolved.

## Final scope
Implemented transactionally allocated per-battery revisions, current+1 projection, stale no-op, equal/gap rejection, matching source and narrow inbox duplicate catch. Greenfield rollout per rollout.md supersedes historical drain/replay proposals. Separate return flow and dedicated movement history are not delivered here.
