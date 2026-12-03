# telemetry observed specification
Status: observed; approval and per-rule acceptance pending. Source revision: 3b5955f.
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
Latest all-battery query uses MAX(id), single battery uses reported_at; out-of-order readings can differ. Alarm deduplication and risk integration not observed. Batch nested validation requires tenantId before replacement; confirm intended API.
