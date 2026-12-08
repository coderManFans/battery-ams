# 微服务架构

| 服务 | 职责 | 数据库 |
|---|---|---|
| gateway-service | 统一入口、路由、认证接入 | 无业务库 |
| system-service | 租户、组织、用户、角色、权限 | system_db |
| asset-service | 电池档案、型号、生命周期、状态历史 | asset_db |
| warehouse-service | 仓库、库位、库存、出入库、调拨、盘点 | warehouse_db |
| rental-service | 租赁合同、续租、退租及可恢复跨服务流程 | rental_db |
| billing-service | 价格版本、自动/人工计费、账单、模拟支付分摊、减免、结算与押金退款 | billing_db |
| workorder-service | 工单、任务、派单、执行、审批 | workorder_db |
| preservation-service | 风险、冻结、巡检、资产轨迹 | preservation_db |
| telemetry-service | BMS 适配、遥测、告警 | telemetry_db |
| analytics-service | 指标聚合、报表、读模型 | analytics_db |

同步 REST 用于即时查询和命令；Apache RocketMQ 领域事件用于异步协作。事件至少一次投递，消费者必须幂等。生产采用 Outbox + Relay；当前仓储服务使用 RocketMQ Topic `battery-warehouse-events`，标签区分 INBOUND_COMPLETED、OUTBOUND_COMPLETED、TRANSFER_COMPLETED。Outbox 事件至少一次投递，事件包含 eventId/eventType/eventVersion/tenantId/aggregateId，消费者必须按 eventId 幂等。Asset Service 使用 Redis SET NX + TTL 作为第一层并发互斥，并以 asset_db.consumed_event 的 UNIQUE(event_id) 作为最终幂等约束；Redis 锁释放使用 Lua compare-and-delete，避免误删其他消费者持有的锁。Redis 锁不是正确性的唯一保障，Redis 不可用时消费者失败并等待 RocketMQ 重试。跨服务流程使用 Saga/补偿。每服务独立拥有数据库和凭据，禁止跨服务 SQL JOIN。开发可用一个 MySQL 容器承载多个 schema，生产按服务隔离实例/集群。先交付真实业务垂直切片，不制造空壳服务。

租赁垂直切片：rental-service (8086) 通过 REST 编排 warehouse-service 与 asset-service，退租复用仓储 Outbox/RocketMQ/资产 Inbox；通过持久化命令回执和投影回执确认完成，而非跨库事务。详见 docs/RENTAL_API.md。

计费垂直切片：billing-service (8087) 通过租赁服务权威快照 API 周期扫描合同，并支持手动单笔/批量及订单支付触发同步。同一合同收费来源唯一、账户行锁串行化金额变更，收款/分摊/减免/退款记录保留；独立数据库，不跨库。当前为 Demo 模拟资金流，不接真实支付或会计总账。详见 docs/BILLING_API.md。
