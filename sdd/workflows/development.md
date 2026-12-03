# SDD 研发工作流 v1
| 阶段 | 输入 | 输出及退出条件 |
|---|---|---|
| Specify | 需求、索引 | 变更ID、目标、非目标、规则增量 |
| Clarify | 草案 | 歧义、边界、授权及人工确认 |
| Plan | 已确认需求 | 影响分析、技术方案、迁移及回滚 |
| Checklist | 方案 | 安全、并发、异常、兼容性检查 |
| Tasks | 验收条件 | 测试映射、任务及依赖 |
| Analyze | 规格、代码、测试 | 运行校验器，记录差距和冲突 |
| Implement | 已批准方案 | 先失败测试再实现，独立分支 |
| Verify | 实现提交 | 实际 CI、测试及构建证据；缺口不得标通过 |
| Converge | 已验证且获批准 | 更新长期规格，归档变更，保留证据 |
结构检查：python sdd/scripts/validate.py。JUnit 追溯使用 repo-relative Java 文件路径::方法名；--collected 可接收独立生成的节点清单，当前不自动证明 JUnit 执行。
试点允许草案和 gap 作为警告；--strict 用于完整规格验收，不等同于测试通过。禁止自动批准或合并。

## CLI 对照
Specify: new-change；Analyze: validate / analyze；Verify: verify；Converge: archive（只读检查）；全程可用 status / report。CLI 入口为 python sdd/cli.py。审批及归档仍通过人工审核和 PR。
