# RDF Platform 纵向闭环设计

日期：2026-08-04
状态：待用户审阅

## 1. 背景与目标

RDF Platform 是一个全新、独立的 FDE 企业执行平台，不依赖现有 PDPS 的运行时、数据库、前端或权限模型。现有 PDPS 仅作为未来的数据迁移来源。

首个版本不追求覆盖完整项目管理，而是交付一个可以端到端运行的纵向闭环：

```text
上传项目材料
→ 识别带来源证据的候选任务
→ 人工确认任务
→ 生成任务能力要求
→ 根据员工能力和可用时间推荐人员
→ 形成个人时间安排
→ 计算项目预计完成时间
→ 管理者确认并应用排程
```

首期成功的核心不是页面数量，而是同一条业务事实可以从原始材料追溯到任务、人员和时间安排，并能解释系统为什么做出该建议。

## 2. 已确认的设计决策

| 主题 | 决策 |
|---|---|
| 项目边界 | 新建完全独立的代码仓库、前端、后端、数据库和部署体系 |
| 产品定位 | 面向公司内部项目执行，首期为单工作空间；所有核心对象保留 `workspaceId` 以支持未来隔离 |
| 人员分配 | 能力驱动，不以组织岗位作为任务候选人的硬过滤条件 |
| 角色语义 | 角色、能力、权限和责任均进入本体；角色是上下文绑定，不是写死枚举 |
| 审批责任 | 由可配置策略解析项目经理、总经理或被授权人员，不绑定固定用户 ID |
| 本体路线 | 采用 RDF/RDFS/OWL 2/SHACL/SPARQL 与 JSON-LD 开放标准 |
| 后端形态 | 独立的模块化单体起步，模块间通过公开 API 和领域事件协作 |
| AI 边界 | AI 提取候选事实和解释，不直接创建正式任务或写入排程 |
| 排程边界 | OR-Tools 负责约束求解；LLM 不直接生成最终时间表 |
| 部署 | 云优先；本地 Docker Compose 支持完整开发；首期不建设离线交付体系 |
| 迁移 | 首个纵向闭环不迁移 PDPS；待新模型验证后建立幂等迁移适配器 |

## 3. 非目标

首个纵向闭环不实现：

- 完整 PPM、多组织 SaaS 计费或客户自助开通。
- 全量 PDPS 数据迁移和双向同步。
- 自建大语言模型或本地 GPU 推理。
- 全功能甘特、挣值管理、财务回款或 ERP 集成。
- 通用低代码本体编辑器；首期治理界面围绕预置类型安全编辑。
- 任意 SPARQL 写操作；治理查询只读，所有写入必须经过应用命令。
- Kubernetes、高可用集群和跨区域容灾。
- 从视频或音频直接转写会议；首期接收文本会议纪要或转写文件。
- 扫描件 OCR；首期 PDF 必须有可提取文本，OCR 作为后续能力。

## 4. 技术架构

### 4.1 技术选型

| 层 | 技术 | 用途 |
|---|---|---|
| Web | React 19、TypeScript strict、Vite、TanStack Router/Query | 独立工作平台与治理界面 |
| Core API | Java 25、Spring Boot 4.1、Spring Modulith、Gradle | 事务、权限、领域编排和对外 API |
| AI/Planning Worker | Python 3.13、FastAPI、Pydantic、OR-Tools | 材料解析、结构化抽取、能力识别和排程求解 |
| Transaction Store | PostgreSQL 18、Flyway、pgvector | 事务状态、任务执行、时间安排、混合检索 |
| Semantic Store | Apache Jena Fuseki/TDB2 | RDF、SHACL、SPARQL 和语义关系 |
| Workflow | Temporal | 可恢复的材料解析、人工确认和排程工作流 |
| Artifact Store | S3；本地开发使用 MinIO | 原始材料及派生文本 |
| Identity | Keycloak/OIDC | 登录和身份认证；语义授权由应用负责 |
| Contracts | OpenAPI 3.1、JSON-LD 1.1、CloudEvents、AsyncAPI 3 | HTTP、语义交换和事件规范 |
| Observability | OpenTelemetry | 日志、指标和链路统一关联 |
| Tests | JUnit、Testcontainers、pytest、Vitest、Playwright | 模块、集成、契约和端到端测试 |

选择 Java 核心与 Python Worker 是有边界的多语言设计：Java 承担强事务、模块边界与企业权限；Python 承担文档/模型生态和快速迭代的约束求解。双方只能通过版本化契约通信，不共享数据库实体或内部类型。

### 4.2 代码结构

```text
rdf-platform/
├── apps/
│   ├── web/                         # React 前端
│   ├── api/                         # Spring Boot 启动与模块装配
│   └── worker/                      # Python Temporal Worker
├── modules/
│   ├── ontology-core/               # URI、类型、关系、证据与值对象
│   ├── ontology-runtime/            # Schema、SHACL、RDF 查询与投影
│   ├── identity-organization/       # 人员、组织、上下文角色
│   ├── capability/                  # 能力词库、人员能力和任务能力要求
│   ├── policy-reasoner/             # 权限、责任、审批与推理轨迹
│   ├── source-intelligence/         # Artifact、解析作业和候选事实
│   ├── work-management/             # 项目、任务、依赖和验收条件
│   ├── planning-engine/             # 容量、匹配、时间块和计划版本
│   └── audit-explanation/           # 领域事件、决策和解释
├── contracts/
│   ├── openapi/
│   ├── asyncapi/
│   ├── json-schema/
│   └── jsonld-context/
├── ontology/
│   ├── schema/                      # Turtle/OWL Schema
│   ├── shapes/                      # SHACL Shapes
│   └── seed/                        # 首期能力与角色词表
├── infrastructure/
│   ├── compose/
│   ├── database/
│   └── observability/
├── docs/
│   ├── architecture/
│   └── superpowers/specs/
└── README.md
```

### 4.3 模块依赖规则

1. `ontology-core` 不依赖 Spring、JPA、Fuseki 或具体业务模块。
2. 业务模块只依赖其他模块公开的 `api` 包和事件契约。
3. Spring Modulith 与 ArchUnit 在 CI 中验证无循环依赖和内部类型泄漏。
4. Python Worker 不直接连接 Core API 的业务表，只通过 Temporal payload 或版本化 API 工作。
5. Fuseki、S3、模型供应商和 Temporal 均通过端口适配器访问。
6. 前端类型从 OpenAPI 生成，禁止复制手写 DTO。
7. RDF 治理写入走应用命令；不允许页面直接发送 SPARQL UPDATE。

## 5. 数据所有权与语义模型

### 5.1 单一事实所有者

本体不是把所有业务数据复制为三元组。每类事实只有一个权威写入方：

| 事实 | 权威存储 | RDF 中的表达 |
|---|---|---|
| 类型、关系、能力词库、角色定义 | Semantic Store | 原生 RDF |
| 人员能力、角色绑定、任务能力要求 | Semantic Store | 原生 RDF，带证据和有效期 |
| Artifact 元数据、解析作业、候选任务状态 | PostgreSQL | 以稳定 URI 投影关系 |
| 正式项目、任务、依赖和验收条件 | PostgreSQL | 只投影语义身份与关键关系 |
| 日容量、时间块、计划版本和审批 | PostgreSQL | 投影 assignment/approval 关系 |
| 原始文件和提取文本 | S3/MinIO | RDF 保存 Artifact URI 与证据定位 |
| Embedding | PostgreSQL/pgvector | RDF 不存向量本体值 |

PostgreSQL 对象与 RDF 资源共享不可变 URI，例如：

```text
urn:rdf-platform:workspace:default:person:01J...
urn:rdf-platform:workspace:default:artifact:01J...
urn:rdf-platform:workspace:default:task:01J...
```

### 5.2 跨存储一致性

系统不尝试对 PostgreSQL、Fuseki 和对象存储实施分布式事务。所有写入都先进入应用命令，并遵守以下规则：

1. PostgreSQL 权威事实在本地事务中同时写入领域事件与 Outbox，随后幂等投影到 RDF。
2. RDF 权威事实先在 PostgreSQL 记录 mutation request，再执行 SHACL 校验和 RDF 提交；只有提交成功后请求才变为 `APPLIED`。
3. 排程、审批和授权读取必须携带所依赖的 semantic revision；RDF 投影落后或 mutation request 未完成时禁止生成可应用计划。
4. 每次 RDF mutation 和 projection 均携带幂等键、预期 revision 和来源事件 URI。
5. 治理界面展示 Outbox、mutation request、重试次数和最后错误，支持安全重试，不支持跳过验证强制生效。

这样既保持单一事实所有者，也明确处理跨存储失败，而不依赖脆弱的双写。

### 5.3 首期本体类型

```text
Organization
Workspace
Person
Capability
RoleDefinition
RoleBinding
AuthorityPolicy
Project
Artifact
SourceFragment
TaskCandidate
Task
TaskDependency
CapabilityRequirement
CapacityCalendar
SchedulePlan
TimeBlock
Decision
Evidence
```

### 5.4 关键关系

```text
Person              HAS_CAPABILITY       Capability
Person              BINDS_ROLE           RoleBinding
RoleBinding         ROLE_TYPE            RoleDefinition
RoleBinding         SCOPED_TO            Project | Organization | Task
Artifact            CONTAINS              SourceFragment
TaskCandidate       DERIVED_FROM          SourceFragment
Task                CONFIRMED_FROM        TaskCandidate
Task                REQUIRES              CapabilityRequirement
Task                DEPENDS_ON            Task
Task                ASSIGNED_TO           Person
SchedulePlan        CONTAINS              TimeBlock
TimeBlock           ALLOCATES             Person + Task
Decision            APPROVES              SchedulePlan
Decision            MADE_BY               Person
```

### 5.5 证据与时间语义

所有 AI 生成的候选事实必须包含：

- `sourceArtifactUri`
- `sourceFragmentUri`
- `locator`：PDF 页码、DOCX 段落号或文本行号
- `excerpt`：受长度限制的原文片段
- `extractorVersion`
- `modelId`
- `promptVersion`
- `confidence`
- `createdAt`

人员能力与角色绑定还必须包含有效期、来源和确认状态。AI 可以建议能力，但只有人工确认后才能参与正式排程。

## 6. 纵向闭环

### 6.1 材料接入

首期支持：

- 可提取文本的 PDF。
- DOCX。
- Markdown、TXT。
- 作为文本文件上传的会议纪要或会议转写。

上传后创建 `Artifact`，计算 SHA-256，保存原始文件，执行病毒扫描接口（本地开发可使用 no-op adapter），并创建 Temporal `ArtifactIngestionWorkflow`。

工作流步骤：

```text
store → extract text → segment → index → extract candidates
→ validate structured output → persist draft → wait for human review
```

人工确认、拒绝、合并或拆分候选时，Core API 向对应 Temporal Workflow 发送 signal；Workflow 不轮询数据库。

任一步骤失败都可重试；重复上传相同哈希时提示复用已有 Artifact，不重复生成正式任务。

### 6.2 候选任务识别

模型输出必须符合版本化 JSON Schema。每个候选任务至少包含：

- 标题与工作描述。
- 预期交付物。
- 验收条件。
- 计划工时区间。
- 建议优先级与截止约束。
- 前置任务线索。
- 所需能力及最低等级。
- 来源片段与置信度。

候选状态：

```text
DRAFT → NEEDS_REVIEW → CONFIRMED | REJECTED
```

人工可以合并、拆分、修改或拒绝候选。只有 `CONFIRMED` 才创建正式 `Task`。确认操作保存修改前后差异与确认人。

### 6.3 能力模型

能力不是固定 `WorkKind` 枚举，而是可版本化的本体词汇：

- 工作能力：需求分析、方案编写、任务拆解、开发、测试、部署。
- 技术能力：Java、React、数据库、数据架构、AI 等。
- 领域能力：政务、银行、电力及具体客户域。
- 协作能力：技术写作、客户沟通、评审和会议主持。

`PersonCapability` 包含等级、证据、最近使用时间、确认人和本人意愿。岗位名称不参与硬过滤；法律、合同或审批授权由 `AuthorityPolicy` 单独判断。

### 6.4 人员推荐

候选人必须满足的硬约束：

- 人员启用且在计划窗口内有容量。
- 必需能力达到最低可接受等级，或计划明确允许能力缺口。
- 不违反不可用时间和已锁定时间块。
- 有权访问对应项目和 Artifact。

推荐评分包含：

```text
能力匹配
+ 相似任务证据
+ 项目上下文连续性
+ 成长机会
- 当前负荷
- 项目切换成本
- 能力缺口风险
```

系统返回多个候选人、评分分解和证据，不只返回一个姓名。角色只用于确定主责、评审和审批职责，不限制谁可以执行任务。

### 6.5 排程求解

OR-Tools CP-SAT 输入：

- 已确认 Task 与依赖。
- 每项任务的计划工时区间和截止约束。
- 人员能力、每日容量、不可用时间和已锁定时间块。
- 项目优先级和上下文切换成本。
- 最小连续工作块；首期默认 2 小时，可按任务覆盖。

硬约束优先保证：依赖顺序、人员容量、不可用时间、任务总工时和锁定时间块。软目标按配置权重最小化：延期、能力缺口、跨项目切换、负荷不均和计划碎片。

求解结果保存为不可变 `SchedulePlan` 版本，不直接覆盖当前计划。结果包含：

- 每人每日任务时间块。
- 项目预计完成时间。
- 迟交任务和不可满足约束。
- 目标函数分解。
- 每项人员推荐和时间安排的解释。

### 6.6 审批与应用

首期预置两级策略，但通过本体配置解析责任人：

1. 目标项目的项目经理确认任务与人员安排。
2. 当计划跨项目调动人员、影响关键里程碑或存在能力缺口时，由组织范围的资源审批责任人确认；种子数据可将该责任绑定给总经理。

策略解析不到责任人时计划进入 `BLOCKED_POLICY`，不得应用。审批通过后才将 `SchedulePlan` 标记为 `ACTIVE` 并生成正式个人 `TimeBlock`。

## 7. 前端设计

### 7.1 首期导航

```text
工作空间
├── 任务识别中心
├── 项目计划
├── 我的工作
├── 团队排程
└── 审批中心

平台治理
├── 本体 Schema
├── 对象与关系
├── 能力词库
├── 人员能力
├── 角色与责任
├── 权限策略
├── 数据来源
└── 推理与审计
```

### 7.2 纵向闭环页面

1. **材料上传**：上传文件、选择项目、设置密级和 AI 处理策略。
2. **识别审阅**：左侧原文定位，右侧候选任务；支持确认、拒绝、修改、合并和拆分。
3. **能力补充**：展示 AI 建议能力及来源，允许补充最低等级和任务工时。
4. **排程模拟**：展示人员候选、评分解释、每日时间块和预计完成时间。
5. **审批中心**：展示变更摘要、约束冲突和审批链。
6. **我的工作**：按天展示已确认时间块，并允许记录实际工时和完成状态。
7. **本体治理**：使用 Cytoscape.js 查看对象关系，显示来源、版本和推理轨迹。

“项目计划”首期支持创建项目、维护截止日期、确认任务依赖和查看预计完成时间；“平台治理”支持创建人员、维护每日容量，并配置项目范围的角色绑定。

本体图是治理工具，不替代业务页面。普通用户通过稳定投影查看任务和排程，不直接编写 SPARQL。

## 8. API 与工作流边界

首期核心 HTTP API：

```text
POST   /api/artifacts
GET    /api/artifacts/{id}
POST   /api/artifacts/{id}/extract
GET    /api/artifacts/{id}/task-candidates
PATCH  /api/task-candidates/{id}
POST   /api/task-candidates/{id}/confirm
POST   /api/task-candidates/{id}/reject
POST   /api/task-candidates/merge
POST   /api/task-candidates/{id}/split

GET    /api/projects
POST   /api/projects
GET    /api/people
POST   /api/people
GET    /api/capabilities
PUT    /api/people/{id}/capabilities
PUT    /api/people/{id}/capacity-calendar
PUT    /api/role-bindings/{id}
GET    /api/tasks/{id}/assignee-suggestions

POST   /api/schedule-plans/simulate
GET    /api/schedule-plans/{id}
POST   /api/schedule-plans/{id}/submit
POST   /api/schedule-plans/{id}/decisions
POST   /api/schedule-plans/{id}/apply

GET    /api/me/time-blocks
PUT    /api/me/time-blocks/{id}/actuals

GET    /api/governance/ontology/schema
GET    /api/governance/ontology/resources/{uri}
POST   /api/governance/ontology/query-templates/{name}
GET    /api/governance/reasoning-traces/{id}
```

OpenAPI 是 HTTP 契约事实源。跨模块/跨进程事件使用 CloudEvents envelope，并通过 AsyncAPI 描述。所有外部命令需要幂等键。

## 9. 错误处理与一致性

- 文件类型不支持或无法提取文本：作业进入 `FAILED_INPUT`，保留 Artifact，不产生候选任务。
- 模型超时或限流：Temporal 指数退避重试；超过策略后进入可人工重试状态。
- 模型输出不符合 Schema：保存原始响应的安全摘要，进入 `FAILED_VALIDATION`，不得写正式事实。
- SHACL 校验失败：返回违反的 Shape、资源 URI 和属性路径。
- 候选重复确认：使用版本号和幂等键返回原结果。
- 并发编辑：PostgreSQL 乐观锁；冲突返回 409 和当前版本。
- 排程不可行：返回 infeasible constraints，不创建可提交计划。
- 审批人无法解析：进入 `BLOCKED_POLICY`，不得绕过策略。
- PostgreSQL 提交成功但 RDF 投影失败：通过事务 Outbox 重试，投影状态可在治理界面查看。
- RDF 是关系投影时，禁止反向直接修改 PostgreSQL 权威字段。

## 10. 安全与数据治理

- Keycloak 负责认证；应用策略引擎负责上下文授权。
- Artifact 必须携带密级、模型使用范围、保存期限和访问范围。
- 未经允许的材料不得发送给公共模型。
- 下载使用短期签名 URL；服务端检查项目和 Artifact 权限。
- Prompt、模型、来源片段和人工修改均进入审计。
- 日志禁止记录完整原文、模型密钥、访问令牌和个人敏感信息。
- 所有外部调用使用超时、重试上限和熔断策略。
- Secrets 不进入 Git、镜像或前端构建产物。

## 11. 测试策略

### 11.1 架构测试

- Spring Modulith 验证模块依赖无环。
- ArchUnit 验证模块只能引用公开 API。
- Python Worker 契约测试验证 payload 和 JSON Schema 兼容。

### 11.2 本体测试

- Schema 和种子数据通过 SHACL。
- 每个关键关系提供正向与违规 fixture。
- URI 稳定性、版本升级和废弃策略测试。
- 推理结果必须返回可验证的依据链。

### 11.3 领域测试

- 同一岗位但不同能力的人员推荐排序正确。
- 技术经理可以被推荐开发任务，开发人员可以被推荐方案任务。
- 能力不足、无容量和无权限人员被正确排除或标记风险。
- 依赖、容量、不可用时间和锁定时间块均被求解器遵守。
- 无可行计划时返回明确冲突，不生成伪排程。

### 11.4 集成与端到端测试

- Testcontainers 启动 PostgreSQL、Fuseki、MinIO 和必要基础设施。
- AI 使用确定性 Fake Provider，CI 不依赖外部模型和密钥。
- E2E 覆盖上传样例需求文档、确认任务、维护人员能力、模拟排程、审批和查看个人时间块。
- 真实模型评测使用独立、脱敏的数据集，不阻塞普通 PR 测试。

## 12. 开发与部署

### 12.1 本地 Profile

```text
core      Web + API + PostgreSQL + Fuseki
ai        Worker + Temporal
identity  Keycloak
storage   MinIO
observe   OpenTelemetry + 可选本地后端
```

默认 `core + ai + storage` 可在 Apple M1 Pro 32 GB 上运行。身份和完整可观测组件按需启动。AI 默认使用 Fake Provider；开发者配置密钥后切换云模型。

本地默认启用仅绑定回环地址的 `dev-auth`，提供预置项目经理和总经理测试身份；任何非 `local` Profile 启动时检测到 `dev-auth` 都必须失败。`identity` Profile 用于验证真实 Keycloak/OIDC 流程。

### 12.2 云部署

首期使用容器化部署和托管 PostgreSQL/S3。应用保持无状态，Worker 独立扩缩容。部署必须包含自动迁移、健康检查、数据库备份、Artifact 生命周期策略和 OpenTelemetry 导出。

## 13. 实施顺序

1. 建立独立仓库、README、ADR、契约目录、CI 和本地 Compose。
2. 建立 ontology-core、Schema、SHACL、URI 与证据模型。
3. 建立 Artifact 上传、文本提取和确定性 Fake AI 抽取链路。
4. 建立候选任务审阅与正式任务确认。
5. 建立能力词库、人员能力和任务能力要求。
6. 建立人员推荐解释。
7. 建立 OR-Tools 排程、计划版本和不可行约束返回。
8. 建立上下文角色、审批策略和计划应用。
9. 建立“我的工作”时间块与实际反馈。
10. 完成纵向 E2E、架构文档和本地运行验证。

## 14. README 必须覆盖的内容

项目根 README 必须包含：

- 产品定位和纵向闭环。
- 架构图和模块职责。
- 技术选型及选择理由。
- 本体标准、数据所有权和 URI 规则。
- 本地资源要求与启动命令。
- 云模型与 Fake Provider 配置。
- 数据安全说明。
- 开发、测试、代码质量和提交约定。
- 当前能力、非目标和演进路线。
- PDPS 未来迁移原则。

## 15. 验收标准

首个纵向闭环完成必须同时满足：

1. 新项目拥有独立前端、后端、数据库配置、Git 历史和 README。
2. 本地一条命令可启动纵向闭环所需基础设施与应用；缺少云模型密钥时使用 Fake Provider。
3. 用户可上传 PDF、DOCX、Markdown 或 TXT，并看到解析状态。
4. 系统生成带原文定位、置信度、模型和 Prompt 版本的候选任务。
5. 用户可修改、确认或拒绝候选；只有确认后生成正式任务。
6. 任务包含交付物、验收条件、工时、依赖线索和多项能力要求。
7. 人员能力不受岗位硬限制，并携带等级、证据和确认状态。
8. 系统返回多名候选人以及能力、负荷、上下文和风险评分解释。
9. OR-Tools 生成满足依赖、容量、不可用时间和最小时间块约束的计划版本。
10. 页面展示个人每日时间块和项目预计完成时间。
11. 计划必须通过本体策略解析出的责任人审批后才能应用。
12. 治理界面可查看 Task、Person、Capability、Artifact、Evidence 和 SchedulePlan 的关系及推理轨迹。
13. SHACL、模块边界、领域、集成和端到端测试通过。
14. README 能让一名新开发者在不阅读源码的情况下理解架构并启动项目。

## 16. 后续演进

纵向闭环验证后再依次加入：

- PDPS 幂等迁移与对账。
- 会议音频转写和扫描件 OCR。
- 更丰富的工作日历、请假和跨项目优先级。
- 项目进度反馈、实际工时和滚动重排。
- 变更影响分析、风险预测和项目组合管理。
- 企业 SSO、细粒度策略编辑和多工作空间隔离。
- RDF Store、模型供应商和云资源的生产基准测试。
