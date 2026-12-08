# Telemetry alarm and preservation linkage — Demo
Telemetry port 8085, preservation 8084. Existing reading and batch APIs remain compatible. POST /api/v1/readings accepts tenantId, batteryCode, reportedAt (local datetime interpreted as UTC by convention), optional SOC/SOH/voltage/currentAmp/temperatureC/cycleCount/source. The watermark uses millisecond precision. Older/equal timestamps are stored for history, not alarm generation; repeated samples can still appear in history. Latest uses reportedAt then id. No clock skew tolerance or real BMS protocol in this slice.

| Condition | Severity | Action |
|---|---|---|
| temperatureC >= 55 | CRITICAL | Create risk and request managed freeze |
| SOC <= 5 | MEDIUM | Local alarm only |
| SOH < 70 | HIGH | Create OPEN risk |
| voltage < 40 | HIGH | Create OPEN risk |

Thresholds are demo defaults, not production battery safety limits. One unresolved episode per tenant/battery/type, first observed metric retained. Normal reading does not resolve an episode. Acknowledgement then explicit resolution frees the slot. Later abnormal readings may create a new episode. Alarm resolution never resolves preservation risk or thaws the battery.

- GET /api/v1/alarms/{id}?tenantId=1 and GET /api/v1/alarms expose riskId, riskLinkStatus (NONE/PENDING/LINKED), riskStatusSnapshot, riskLinkError.
- POST /api/v1/alarms/{id}/risk-retry accepts tenantId, operatorId; scheduled retry also runs. Snapshot describes last link acknowledgement, not live risk status; query preservation GET /api/v1/risk-events/{riskId}?tenantId=1 for current state.
- Internal POST /api/v1/risk-events/telemetry-link accepts tenantId, alarmNo, batteryCode, alarmType, severity, description. Unique tenant/BMS/alarmNo ensures replay. Exact asset lookup by tenant and code. Unknown assets and unavailable dependencies remain PENDING. CRITICAL waits for confirmed FROZEN or explicitly RESOLVED risk; HIGH links after creation. No automatic release. Use preservation resolve API for explicit risk disposition.
- Risk source BMS identifies telemetry origin including SIMULATOR data. Internal commands are Demo-only without production authentication. No distributed transaction, real device validation or historical replay migration.
