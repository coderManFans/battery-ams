# Engineering remediation change G01–G07
Status: implementation in progress; user-authorized scope. Base main 61fd1e5; finance PR #10 retained at f6b9894; finance smoke failed (48213433333). No new business features or legacy migration.

| Stage | Deliverable | Acceptance evidence |
|---|---|---|
| G01 | Engineering standards and inventory | reviewed rules, measured baseline |
| G02 | Layer and SQL contract | architecture tests; typed XML mappers |
| G03 | Quality gates | actual CI, formatter, lint, static analysis, coverage, dependency lock |
| G04 | Seven backend services and finance branch | service-by-service regression, no direct business SQL |
| G05 | Frontend decomposition | typed APIs, lint/build/unit/e2e |
| G06 | Full regression | MySQL, RocketMQ, Compose, frontend, coverage evidence |
| G07 | SDD governance and skills | validator, workflow, traceability, zero temporary exceptions |

Specify/clarify: preserve API, schema and behavior; no unapproved business change. Plan: independent PRs; inventory before enforcing full baseline; preserve finance work and integrate after remediation. Checklist: rules E-JAVA-01 through E-GATE-01. Tasks: first establish standards and executable inventory; then implement tool gates and refactor service by service. Analyze: SQL locks, money, events and transaction boundaries are high risk. Verify/converge: pending real evidence; no acceptance yet. Stop after G07 and notify user before resuming business scope.
