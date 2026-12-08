# Plan
1. Reuse inbound request with explicit returns endpoint, validate destination and identity, precheck asset API before inventory locks.
2. Lock inventory by tenant/id in deterministic order; update only DISPATCHED, write inbound order and RETURN transaction, allocate movement revision and append outbox in one transaction.
3. Consumer applies RETURN only to AVAILABLE unassigned asset at current+1 revision; rollback on conflict. Same event ID deduplicated. Cross-service concurrent lifecycle changes may still cause projection failure; no rental orchestration or distributed atomicity claimed.
4. Verify real MySQL projection and actual Compose HTTP/RocketMQ cycles; review evidence and converge.
