# Phase 1 delivery boundary

User-approved scope: complete items 01–09 through the full SDD lifecycle, verify and merge each change, then stop new Battery AMS feature development. Item 10 is a separate guided integration phase performed with the user on their local development/testing platform.

| ID | Scope | Priority |
|---|---|---|
| 01 | Outbound asset synchronization acceptance and merge (merged PR #3; CHG-20261203-004 archived) | P0 |
| 02 | Battery return and re-inbound (merged PR #4; CHG-20261204-005 archived) | P0 |
| 03 | Rental, renewal and termination (merged PR #5; CHG-20261208-006 archived) | P0 |
| 04 | Asset preservation and freeze integration (merged PR #6; CHG-20261208-007 archived) | P0 |
| 05 | Telemetry alarm and risk integration (merged PR #7; CHG-20261208-008 archived) | P0 |
| 06 | Repair, inspection and maintenance work orders (merged PR #8; CHG-20261208-009 archived) | P1 |
| 07 | Rental billing and settlement (verified at 178afbc; CHG-20261208-010 archived; PR #9 merge gated by CI) | P1 |
| 08 | Complete frontend business flows | P1 |
| 09 | Operations statistics and dashboard | P2 |
| 10 | Guided local development/testing platform integration | Separate phase |

Each change follows Specify, Clarify, Plan, Checklist, Tasks, Analyze, Implement, Verify, Converge, with evidence and approval as required by governance. Do not expand historical migration or legacy replay work. Preserve normal transaction and message idempotency checks. Stop after 09; do not autonomously expand feature scope. Prepare API contracts, test data, startup instructions, business scenarios and acceptance evidence for guided integration. Confirm actual local platform interfaces with user at handoff.
