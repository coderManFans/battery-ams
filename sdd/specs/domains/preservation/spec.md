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
Historical rules 004–007 describe the old local-only behavior; current behavior is governed by verified rules 009–014. Verified at 89955e92c50c9b3bf690df06e62cc7b6a78c0dcf.

## Verified freeze integration (CHG-20261208-007)
- PRS-BR-009: Freeze validates same-tenant linked asset identity, persists FREEZING and one risk-specific freeze record before remote commands. FROZEN only after warehouse hold and asset freeze receipts; duplicate identical request resumes, conflicting parameters reject.
- PRS-BR-010: Asset freeze holds are per risk. First hold captures AVAILABLE or IN_SERVICE lifecycle, moves asset to FROZEN, preserves rental reference/location, records history; multiple holds coexist. Last release restores captured lifecycle; duplicate commands do not repeat effects.
- PRS-BR-011: Warehouse hold gate serializes with new inbound, outbound, transfer, reservation, reserved dispatch, return and rental claim; held batteries cannot move by new commands. Inventory status stays separate; release/expiry of reservations allowed. Previously committed movement may project while frozen without thawing it.
- PRS-BR-012: Resolve OPEN locally; FROZEN -> RESOLVING -> RESOLVED only after asset release and warehouse hold release, preserving remaining holds. Replay is idempotent. Manual asset transitions cannot bypass managed freeze; new manual freeze must use preservation.
- PRS-BR-013: Active rental reference and contractual order remain intact on freeze/unfreeze; new activation or release blocked by frozen asset; pending termination resumes after release. Contract renewal may extend dates without moving assets. No automatic termination or rent suspension.
- PRS-BR-014: Durable pending workflow, error, detail, explicit retry and scheduled retry. Transient participant failure does not falsely mark freeze/resolve complete. Permanent conflict remains pending for operator remediation; no distributed transaction, production authentication or telemetry automation claimed.

## Telemetry linkage (CHG-20261208-008)
Internal telemetry-link command creates one tenant/BMS/alarmNo source reference, validates exact battery code/tenant, rejects changed replay parameters, and reuses preservation workflow for critical managed freeze. HIGH creates OPEN risk for review; critical completion requires FROZEN or explicitly RESOLVED. Telemetry acknowledgement/resolve never releases preservation risk. See TEL-BR-011/012/013/014. Earlier PRS-BR-014 exclusions applied to the original manual freeze slice; this change adds telemetry automation without altering hold semantics.

## Workorder hold ownership (CHG-20261208-009)
Internal workorder-hold and release commands use unique tenant/SYSTEM/WO:<orderNo> and exact battery identity. Workorder hold must be FROZEN before work starts; release must be RESOLVED before completion. Public risk freeze/resolve rejects workorder-owned risk. Other independent risk holds are not resolved by work completion. See WO-BR-011/013; internal endpoints are Demo-only.
