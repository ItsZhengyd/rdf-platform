# 首个纵向闭环设计摘要

日期：2026-08-04

状态：已确认并实施

## 产品边界

RDF Platform 是完全独立的新项目，拥有独立前端、后端、数据库与部署。PDPS 不属于运行时依赖，只在模型验证后作为迁移来源。

## 闭环

```text
Artifact
→ 带 Evidence 的 TaskCandidate
→ 人工确认后的 Task
→ CapabilityRequirement
→ AssigneeSuggestion
→ SchedulePlan
→ 上下文责任审批
→ ACTIVE TimeBlock
```

## 关键不变量

1. AI 事实必须带来源定位、短原文、模型/Prompt 版本和置信度。
2. `TaskCandidate` 只有经人工确认才能创建正式 `Task`。
3. 岗位不能作为执行人的硬过滤条件；能力、容量、连续性与风险参与评分。
4. LLM 不生成最终时间表；约束求解器负责可行性。
5. 排程是不可变版本，未经责任策略解析和审批不得应用。
6. 每类事实只有一个权威写入方，跨存储使用稳定 URI 与 Outbox，不做分布式事务。
7. 开发身份、Fake Provider 与本地存储都必须有可替换端口，且不得误入生产配置。

## 首期验收

- 从 PDF、DOCX、Markdown 或 TXT 得到带证据候选任务。
- 候选可确认或拒绝，确认后形成正式任务和多项能力要求。
- 返回多名人员、评分分解和能力缺口，岗位不作硬限制。
- 排程满足容量、总工时和最小两小时时间块，返回预计完成时间。
- 责任人审批后才能生成正式个人时间块。
- 治理图可沿 Artifact、Candidate、Task、Plan、Person 和 TimeBlock 回溯。
- README 足以让新开发者理解边界并启动 walking skeleton。
