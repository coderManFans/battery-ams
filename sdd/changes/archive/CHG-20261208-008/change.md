# Specify / Clarify
Roadmap item 05. Preserve existing demo threshold values. Engineering defaults: HIGH creates risk; CRITICAL automatically requests managed freeze; MEDIUM local only. One unresolved episode per battery/type; no automatic thaw, separate alarm and risk resolution. Older/equal timestamp reading retained but not eligible to create alarms. No device protocol, billing, workorder, or frontend scope. Defaults not separately user-confirmed.

## Convergence
Scoped acceptance passed at bf76c80564b1be6c959b35839077371550dc3293. User requested full delivery of item 05; implemented Demo severity policy is a technical default. Critical auto-freeze uses the existing preservation owner and is never a physical device shutdown command. HIGH creates reviewable risk, MEDIUM telemetry-only. Equal/late readings retained for history, no new alarm; raw reading deduplication not claimed. No automatic thaw or production readiness. See verification and API docs.
