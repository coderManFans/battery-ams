# 状态机

电池生命周期主路径：REGISTERED → AVAILABLE → IN_SERVICE；租赁退租命令将 IN_SERVICE → AVAILABLE。RESERVED、DISPATCHED 属于仓储库存状态，不是资产生命周期状态。

风险路径：AVAILABLE/IN_SERVICE → FROZEN → UNDER_REPAIR → AVAILABLE 或 RETIRED。

必须分别建模生命周期、库存、健康状态，不能把所有状态组合塞入单一枚举。

工单：DRAFT → PENDING → ASSIGNED → ACCEPTED → IN_PROGRESS → WAITING_REVIEW → COMPLETED；异常可按权限转 CANCELLED。每次迁移记录原状态、新状态、命令、原因、操作者、时间和 traceId。
租赁订单状态：ACTIVATING → ACTIVE → RETURNING → TERMINATED。续租仅延长 ACTIVE 合同结束日期；退租在真实资产归还投影回执到达后完成。持有租赁引用期间，普通手工生命周期变更拒绝；风险冻结联动由后续独立变更实现。
