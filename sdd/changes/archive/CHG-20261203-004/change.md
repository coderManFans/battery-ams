# Specify / Clarify
Goal: reconcile asset projection after direct or reserved warehouse dispatch. Current outbound consumer records inbox only. Proposed: clear current warehouse association on matching outbound, retain AVAILABLE lifecycle until explicit rental activation; record auditable movement. No rental implementation or new lifecycle state in this change. Pending approval: whether AVAILABLE outside warehouse is valid, whether warehouse ID is nullable, handling delayed events after re-inbound, and whether audit needs separate movement history. Do not implement before clarification. Existing observed rules remain unchanged.

## Clarification accepted 2026-12-03
User approved outbound clearing warehouse association while retaining AVAILABLE until rental activation. Existing schema permits NULL location type and ID. This approval does not resolve stale same-warehouse replay or movement audit design; keep proposed until technical policy reviewed.

## Final scoped decision
User approved current-contract outbound location clearing and greenfield scope. Accepted implementation uses per-battery movement revisions and transactional inbox/outbox. New scoped rule IDs distinguish this change from historical observations. See verification.md for evidence and exclusions.
