# CHG-20261203-001 — SDD bootstrap
Status: review pending
Base commit: 3b5955f7cebddc143b2ad2c30633e87380c22f7b
Baseline: baseline-001; governance: 1.0.0
## Proposal
建立试行 SDD 入口、治理、索引、盘点基线和变更模板；不修改业务代码、部署或现有 CI。
## Acceptance
- AGENTS.md 指向真实存在的 SDD 文件。
- 五个现有服务均有索引，明确未完成业务验收。
- 保留原有 docs 和 CI；PR CI 通过后再审核。
## Verification
历史 CI 仅作为源提交证据；本变更 CI 尚未验证。
## Convergence
待审核后收敛；后续补齐领域规则和自动校验器。
