# telemetry observed specification
Status: mixed — historical observations at 3b5955f; CHG-20261208-008 rules 009–014 verified at bf76c80564b1be6c959b35839077371550dc3293. Unrelated rules remain observed.
Source: backend/telemetry-service/src/main/java/me/coderman/batteryams/telemetry/api/TelemetryController.java

- TEL-BR-001: ReadingRequest: non-null SOC/SOH values constrained to 0–100 by bean validation
- TEL-BR-002: batch: 1–500 readings
- TEL-BR-003: ingest: null source defaults SIMULATOR
- TEL-BR-004: ingest: reading and threshold alarms in transaction
- TEL-BR-005: createThresholdAlarms: temperature >=55 CRITICAL; SOC <=5 MEDIUM; SOH <70 HIGH; voltage <40 HIGH (demo only)
- TEL-BR-006: acknowledge/resolve: OPEN→ACKNOWLEDGED→RESOLVED
- TEL-BR-007: history: limit 1–1000
- TEL-BR-008: batch: outer tenant replaces item tenant

## Open decisions
Latest query inconsistency, alarm episode deduplication and risk linkage are addressed by verified rules 009–014. Batch nested tenantId is still required and replaced by the outer tenant. Raw reading deduplication, clock-skew limits and production safety thresholds remain separate.

## Verified telemetry risk integration (CHG-20261208-008)
- TEL-BR-009: Maintain per-tenant/battery chronological watermark in transaction with reading and alarms. Older/equal reportedAt retained for history but do not open new alarms. Latest queries select reportedAt then id consistently.
- TEL-BR-010: At most one unresolved alarm episode per tenant/battery/type; repeated threshold violations do not create duplicate alarms. Resolve frees episode slot; new later abnormal reading can open new episode. Existing thresholds retained as Demo rules.
- TEL-BR-011: HIGH and CRITICAL alarms persist a pending risk link in the same local transaction. MEDIUM remains telemetry-only. Scheduler/explicit retry creates idempotent preservation risk keyed by alarm number; exact tenant asset code lookup; unknown asset stays pending with error.
- TEL-BR-012: CRITICAL risk automatically invokes managed freeze using preservation workflow; HIGH creates OPEN risk for review. Link completes only on acknowledged risk creation (HIGH) or confirmed FROZEN/explicitly RESOLVED risk (CRITICAL). Risk creation and freeze replay never duplicate holds.
- TEL-BR-013: Acknowledgement and alarm resolution do not resolve risk or unfreeze assets. Risk disposition is explicit in preservation; normal readings do not auto-unfreeze. New unresolved episode after manual alarm resolution may create another independent hold.
- TEL-BR-014: Tenant-scoped alarm detail/list expose risk ID, link status/error; pending link persists on dependency failure and retries. No cross-database transaction or real BMS/production thresholds/authorization claim.

Implementation notes: per-battery watermark uses millisecond precision, only a strictly newer reportedAt can open episodes; latest queries select reportedAt DESC,id DESC. One unresolved episode retains first breach metric. Source BMS labels telemetry-origin risks including simulator. Risk-link status NONE/PENDING/LINKED and last acknowledged risk snapshot are distinct from the live risk lifecycle. See docs/TELEMETRY_RISK_API.md and archived verification.
