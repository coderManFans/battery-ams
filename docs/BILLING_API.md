# 租赁计费及结算 — Demo
独立 billing-service (8087) / billing_db，租赁服务仍拥有合同及物理退租。CNY 金额统一整数分（Fen）；示例 1000 = 10.00 元。此模块所有支付、收款、退款均为模拟业务记录，绝不连接真实银行/支付渠道。

## 费用项目字典
每个费用子类型对应一个稳定的费用项目编码 feeItemCode；feeType 是上层分类。GET /api/v1/billing/fee-types 返回项目中文名、类型、子类型、方向、自动/手动入口、计费单位。
| 类型 | 子类型/项目编码 | 项目 | 计算入口 |
|---|---|---|---|
| RENTAL | INITIAL_RENT | 首租租金 | 合同天数 × 日单价，确认 ACTIVE 后 |
| RENTAL | RENEWAL_RENT | 续租租金 | 续租天数 × 合同日单价 |
| RENTAL | OVERDUE_RENT | 逾期占用费 | 已结束的 UTC 逾期日 × 逾期日单价 |
| DEPOSIT | SECURITY_DEPOSIT | 履约押金 | 合同一次，独立可退负债 |
| SERVICE | ACTIVATION | 开通服务费 | 合同一次 |
| SERVICE | TRANSPORT / DELIVERY / PICKUP | 运输 / 配送 / 取回 | 人工金额与凭据，不能自动推断 |
| SERVICE | MAINTENANCE / INSPECTION / REPAIR | 维护 / 巡检 / 维修 | 人工金额与凭据，工单结束不自动收费 |
| SERVICE | CHARGING / BATTERY_SWAP | 充电 / 换电服务 | 人工金额与凭据；无真实充换电流水 |
| COMPENSATION | DAMAGE / LOSS | 损坏 / 丢失赔偿 | 人工确认金额，不按告警自动推断 |
| ADJUSTMENT | DISCOUNT / WAIVER | 优惠 / 减免 | 仅冲减指定未付非押金账单，非现金退款 |

## 计费规则与入口
默认单价：日租1000分、逾期1500分、押金20000分、开通1000分。POST /api/v1/billing/tariffs: tenantId, modelCode, effectiveDate, dailyFen, overdueDailyFen, depositFen, activationFen, operatorId。只新增未来 UTC 日期的不可变版本；合同开始日选择版本，账户固化费率。GET /tariffs?tenantId=1 查询。零押金/零开通费不出账。默认价是 Demo 技术假设，不是真实商业报价。
- SCHEDULED：5 秒固定延迟循环，每页最多50份合同，通过租赁内部 API 读取权威快照；已确认首租、续租自动出账，逾期按日补计。单次补计最多366日，catchupPending=true 需继续补计，结算和订单支付暂不允许。游标重启从头扫描，幂等账单避免重复收费；并非生产级大规模调度。
- MANUAL_SYNC：POST /api/v1/billing/rentals/{ref}/sync {tenantId}，按单重新核算，不能自由覆盖金额。
- MANUAL_BATCH：POST /api/v1/billing/batches {tenantId,afterId,size,operatorId}，每批1–10份、按租户隔离，从 afterId=0 开始，按 nextCursor/hasMore 续批，允许再次运行。返回 SUCCESS/PARTIAL/FAILED 和处理计数；错误明细 GET /sync-errors。失败不会回滚其他合同已经完成的计费。
- MANUAL：POST /api/v1/billing/rentals/{ref}/fees {tenantId,requestId,feeSubtype,amountFen,reason,operatorId}，追加正向人工项目；同请求同内容只一次。
- ORDER_PAYMENT：POST /api/v1/billing/rentals/{ref}/order-payments {tenantId,paymentRef,amountFen,status,operatorId}；先按合同同步未生成费用，再按账单 ID 先后分摊模拟成功付款，支持部分付款。FAILED 记录不改变现金和余额；状态/金额等变化需新 paymentRef，重复成功事件不再扣账。
- MANUAL_RECEIPT：POST /api/v1/billing/rentals/{ref}/bills/{billId}/receipts，字段同支付，针对指定账单模拟收款。
- CREDIT：POST /api/v1/billing/rentals/{ref}/credits {tenantId,requestId,billId,feeSubtype,amountFen,reason,operatorId}，DISCOUNT/WAIVER；不能超过非押金未付金额，不冲减已支付金额。

## 账单、收款、对账、结算
GET /api/v1/billing/rentals/{ref}?tenantId=1: 账单、支付、分摊、减免、退款、价格快照及汇总。GET /accounts?tenantId=1&page=1&size=20 列表；GET /job-runs?tenantId=1 最近200次定时/手动批任务，状态 RUNNING/SUCCESS/PARTIAL/FAILED，崩溃中断的 RUNNING 供排查。GET /sync-errors?tenantId=1 待恢复错误。
账单余额 = 原始应收 - 已分摊成功付款 - 减免。UNPAID/PARTIAL/PAID/CLEARED（有减免且余额0）。账单不可修改、删除；减免和付款另存审计记录。totalChargeFen = revenueChargeFen + depositChargeFen = paidFen + creditFen + outstandingFen。revenueChargeFen 是业务非押金毛应收，不等于会计收入确认；netRevenueReceivableFen 扣减减免，revenuePaidFen 不含押金，revenueOutstandingFen 是非押金未付；depositLiabilityFen = depositPaidFen - refundedFen；netReceivedFen = paidFen - refundedFen。
POST /api/v1/billing/rentals/{ref}/settlements {tenantId,settlementRef,operatorId}: 只有租赁真实 TERMINATED、逾期补计完成、未付余额0才可结算；原收押金一次全额模拟退回，关账 SETTLED。禁止新增收费/付款/减免，原请求可重放。赔偿费另行付清，不自动抵扣押金。付款失败不阻断实际归还；欠费阻断结算。 
UTC 半开区间 [startDate,endDate)，首租和续租预付整段合同；提前退租不退未使用租金，冻结不暂停收费。逾期按 [endDate,confirmedTerminationDate/currentUTCDate) 已结束日收费；新续租必须在到期日当天或之前完成，避免与逾期重叠。已成功续租请求仍可重放。该规则较此前租赁变更新增限制，需生产业务确认。
内部租赁快照 API GET /api/v1/rentals/{ref}/billing-snapshot?tenantId=1 和 GET /api/v1/rentals/billing-scan?afterId=0&size=50 仅供 Demo 内部服务，跨服务无直接 SQL。账单来源记录首次出账入口。禁止把失败的模拟支付当作现金到账。无真实支付单签名、税票、总账、收款账户、会计收入分摊、退款审批、分期欠款催收、计费暂停或多币种。
OpenAPI: http://localhost:8087/v3/api-docs。全量 Compose 启动前旧本地开发卷如缺库需 CREATE DATABASE IF NOT EXISTS billing_db；不要求历史业务回放或迁移演练。

## 验收与本地运行
Verified Demo 178afbc8b7dc5ce9e1a194b8ba6d84b14178ba17。完整证据：[SDD archive](../sdd/changes/archive/CHG-20261208-010/verification.md)。从仓库根目录 `docker compose -f deploy/docker-compose.yml -f deploy/docker-compose.full.yml up --build -d asset-service warehouse-service rental-service preservation-service telemetry-service workorder-service billing-service`；仅在可丢弃 Demo 数据运行 `python3 sdd/scripts/smoke_billing.py`。逾期 fixture 脚本仅限 disposable CI，禁止在已有业务库运行。定时运行记录 SUCCESS 表示本次同步成功，不表示所有账款结清或补计全部完成；以账单余额和 catchupPending 为准。手动批次失败需查 sync-errors，重跑相同游标或单笔 sync；已生成账单不会重复。账单的 feeItemCode 与 feeSubtype 相同，保留稳定编码；人工费用的证据由操作人填写，不代表实际支付/损失已验证。
