# OpenAPI

asset-service 启动后提供动态 OpenAPI 3 文档：

- JSON：`http://localhost:8081/v3/api-docs`
- Swagger UI：`http://localhost:8081/swagger-ui/index.html`

将 JSON URL 配置到 AI 研发测试平台的“接口文档管理”中即可导入当前服务 API。接口契约与平台用例建议在 CI 中持续回归。

已实现的 rental-service：JSON `http://localhost:8086/v3/api-docs`，Swagger UI `http://localhost:8086/swagger-ui/index.html`。租赁 API 和端到端测试场景见 `docs/RENTAL_API.md` 与 `sdd/scripts/smoke_rental.py`。

Telemetry and preservation OpenAPI JSON: `http://localhost:8085/v3/api-docs`, `http://localhost:8084/v3/api-docs`. Verified alarm/risk API, policy, and E2E scenarios: `docs/TELEMETRY_RISK_API.md`, `sdd/scripts/smoke_telemetry_risk.py`.

Workorder OpenAPI JSON: `http://localhost:8083/v3/api-docs`. Managed workorder API and acceptance: `docs/WORKORDER_API.md`, `sdd/scripts/smoke_workorder.py`.

Billing OpenAPI JSON: `http://localhost:8087/v3/api-docs`. Fee dictionary, tariff, billing entries, statement and simulated payment/settlement acceptance: `docs/BILLING_API.md`, `sdd/scripts/smoke_billing.py`.
