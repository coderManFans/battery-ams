# preservation observed specification
Status: observed; approval and per-rule acceptance pending. Source revision: 3b5955f.
Source: backend/preservation-service/src/main/java/me/coderman/batteryams/preservation/api/PreservationController.java

- PRS-BR-001: createRisk: severity LOW/MEDIUM/HIGH/CRITICAL
- PRS-BR-002: createRisk: source BMS/MANUAL/INSPECTION/SYSTEM
- PRS-BR-003: createRisk: response OPEN
- PRS-BR-004: freeze: linked battery and OPEN required
- PRS-BR-005: freeze: insert freeze record and update risk in transaction
- PRS-BR-006: resolve: OPEN or FROZEN only
- PRS-BR-007: resolve: release ACTIVE records for same tenant and risk
- PRS-BR-008: inspect: PASS/ATTENTION/FAIL only

## Open decisions
Freeze/resolve only updates local database in reviewed controller; cross-service asset lifecycle and multiple simultaneous freezes need design.
