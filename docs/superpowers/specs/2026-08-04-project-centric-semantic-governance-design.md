# RDF Platform 项目中心化语义治理重构设计

日期：2026-08-04

状态：已确认，等待规格审阅

## 1. 背景

当前 walking skeleton 已经证明“材料 → 候选任务 → 人工确认 → 能力匹配 → 排程 → 审批 → 个人日历”的纵向闭环，但存在三个产品与模型缺口：

1. 前端固定使用项目列表的第一项，用户看不到清晰的项目入口，材料虽在数据库中归属项目，交互上却像无项目上传。
2. 人员能力保存在 `people.capabilities` JSON 中，只能展示，缺少本人维护、负责人确认、版本与审计语义。
3. 本体治理一次加载整个工作空间的全部节点和时间块，形成不可读的全局关系团，无法服务项目审计与证据回溯。

本设计采用一次性语义化重构，不保留 JSON 能力模型或全量图作为默认业务入口。

## 2. 已确认的产品决策

- 上传前必须明确选择项目；不存在无项目 Artifact。
- 新增“项目”一级导航和全局项目选择器。
- 没有项目时先创建项目，创建成功后自动选中并进入项目工作台。
- 员工本人维护能力和每日容量，工作空间 `RESOURCE_APPROVER` 负责确认。
- 能力优先从受控词表选择；缺失词条通过提案进入审核与发布流程。
- 团队页采用“人员卡片 + 侧边编辑器”，不在卡片内直接编辑。
- 本体治理默认采用“项目证据浏览器”，全局图降为专家模式。
- 事实源按类型划分：PostgreSQL 管理事务事实，Fuseki 管理本体、能力词表和关系定义。
- PostgreSQL 与 Fuseki 不做同步双写，使用事务 Outbox 完成幂等语义投影。

## 3. 目标与非目标

### 3.1 目标

- 让项目成为材料、任务、成员、排程和治理查询的显式上下文。
- 将人员能力从 JSON 展示数据升级为有 URI、版本、状态和审核责任的领域事实。
- 接入 Fuseki 作为实际运行的语义存储，而不再只是 Compose 可选项。
- 通过项目局部图、渐进展开和详情面板提供可读的来源与决策解释。
- 保持业务命令的强事务与 Fuseki 故障时的业务连续性。
- 一次完成旧数据迁移，不在业务代码中保留长期双读或双写。

### 3.2 非目标

- 不建设通用低代码本体编辑器。
- 不允许普通用户执行任意 SPARQL UPDATE。
- 不把审批、排程和时间块改成 RDF 主存储。
- 不在本轮引入 Temporal、OIDC 或 Kubernetes。
- 不实现证书自动验真、能力考试或外部 HR 系统同步。

## 4. 事实源与一致性边界

| 事实类型 | 权威写入方 | 说明 |
|---|---|---|
| 项目、项目成员、上下文角色 | PostgreSQL | 需要事务、权限和并发控制 |
| Artifact、候选任务、正式任务 | PostgreSQL | 业务闭环事实 |
| 能力声明、等级 revision、审核决定 | PostgreSQL | 不可变审核记录；只有确认版本生效 |
| 每日容量变更与审核 | PostgreSQL | 直接影响正式排程 |
| 排程、审批、时间块 | PostgreSQL | 强约束与事务事实 |
| OWL/RDFS/SHACL | Fuseki | 本体定义的唯一事实源 |
| 能力词表、别名、定义、弃用关系 | Fuseki | 通过受控发布流程写入 |
| 业务对象语义关系 | PostgreSQL 事实的 RDF 投影 | Fuseki 用于语义查询，不反向覆盖业务状态 |
| 能力词表只读缓存 | PostgreSQL | Fuseki 的可重建读取模型，不接受业务写入 |

冲突处理规则：

- 业务状态不一致时以 PostgreSQL 为准，并重新投影。
- 词表、关系和 Shape 定义不一致时以 Fuseki 为准，并重建缓存。
- UI 必须展示语义 revision、最后同步时间和投影状态，不把陈旧或失败结果伪装成最新数据。

## 5. 总体架构

```mermaid
flowchart TB
    UI["React Project Shell"] --> API["Spring Modulith Core API"]
    API --> PG[("PostgreSQL 事务事实")]
    API --> OUTBOX["Transactional Outbox"]
    OUTBOX --> PROJECTOR["Semantic Projector"]
    PROJECTOR --> SHACL["SHACL Validation"]
    SHACL --> FUSEKI[("Fuseki Named Graphs")]
    FUSEKI --> QUERY["Governance Query"]
    QUERY --> UI
    API --> WORKER["Python AI / OR-Tools Worker"]
```

Spring Modulith 新增或重构以下模块：

- `project`：项目生命周期、成员关系和当前项目可访问性。
- `capability`：能力声明 revision、容量变更、资源负责人审核。
- `vocabulary`：能力词条查询缓存、词条提案与发布状态。
- `semantic`：Outbox 消费、RDF 映射、SHACL 校验和投影状态。
- `governance`：项目摘要、局部 neighborhood 和专家查询。
- `source`、`work`、`planning`：改为显式依赖项目上下文和规范化能力读取端口。

模块之间通过公开应用服务或领域事件通信，不直接访问其他模块的内部表模型。

本地 Compose 中 Fuseki 从可选 profile 调整为默认服务；API 即使在 Fuseki 暂时不可用时仍可按降级规则启动并处理 PostgreSQL 业务命令。

## 6. 项目上下文与材料接入

### 6.1 导航与路由

- 侧边栏新增“项目”。
- 顶部始终显示当前项目选择器和“新建项目”。
- 业务路由使用 `/projects/{projectId}/workflow`、`/projects/{projectId}/governance` 等显式路径。
- `localStorage` 只记录最后访问项目，用于登录后的重定向；URL 中的 `projectId` 才是当前页面上下文。
- 项目不存在、无访问权或已归档时，不静默切换到列表第一项。

### 6.2 项目创建

创建项目要求：

- 名称必填。
- 项目负责人默认当前用户，可在有权限时改选。
- 描述与截止日期可选。
- 创建成功后自动建立负责人项目成员关系，选中新项目并进入工作台。

### 6.3 上传约束

- 上传端点改为 `POST /api/projects/{projectId}/artifacts`。
- 服务端验证项目存在、状态允许接收材料且当前人员拥有访问权。
- Artifact 保持 `project_id NOT NULL`。
- 去重约束从工作空间级 SHA-256 改为 `(project_id, sha256)`，允许同一文件被不同项目独立引用与审计。
- 未选择项目时前端不展示可操作上传区，而展示项目选择/创建引导。

## 7. 能力与容量治理

### 7.1 能力声明模型

`person_capability_claims` 每条记录表示一个不可变 revision，至少包含：

- `id`、`uri`、`workspace_id`
- `person_id`
- `capability_uri`
- `level`，范围 1–5
- `status`：`PENDING_REVIEW`、`CONFIRMED`、`REJECTED`、`SUPERSEDED`
- `revision`
- `supersedes_claim_id`
- `submitted_by`、`submitted_at`、`submission_reason`
- `reviewed_by`、`reviewed_at`、`review_comment`
- `version`，用于乐观并发控制

规则：

- 员工只能为本人提交能力声明或等级更新。
- 更新已确认能力时创建新 revision，旧 `CONFIRMED` revision 在审核期间继续生效。
- 资源负责人批准后，在同一 PostgreSQL 事务中把旧 revision 标记为 `SUPERSEDED`，把新 revision 标记为 `CONFIRMED`。
- 拒绝不会修改当前生效能力。
- 每名人员、每个能力 URI 最多存在一个 `CONFIRMED` revision 和一个待审核 revision。
- 推荐与排程只读取 `CONFIRMED` revision。

### 7.2 每日容量

每日容量影响正式排程，使用 `profile_change_requests` 管理：

- 本人提交新容量和原因。
- 资源负责人确认后更新人员当前容量。
- 审核期间旧容量继续参与排程。
- 修改、决定和生效均写入审计与 Outbox。

姓名等不影响排程的基础资料可直接修改，但仍产生审计事件。

### 7.3 受控能力词表

Fuseki 中的 `CapabilityTerm` 至少包含 URI、首选名称、别名、定义、状态和版本。

找不到能力时，员工提交 `capability_term_proposals`：

1. `PENDING_REVIEW`：等待资源负责人审核。
2. `APPROVED_PENDING_PUBLICATION`：审核通过，等待 Outbox 投影。
3. 投影器写入词表 Named Graph 并执行 SHACL。
4. 通过后进入 `PUBLISHED`，刷新 PostgreSQL 只读缓存。
5. 失败进入 `PUBLICATION_FAILED`，保留验证报告并可重试。

引用新词条的能力声明在词条 `PUBLISHED` 前不能进入 `CONFIRMED`。

### 7.4 编辑交互

- 团队页保持人员卡片浏览布局。
- 本人点击自己的卡片打开右侧编辑器。
- 编辑器展示已确认能力、待审核 revision、每日容量和审核历史。
- 添加能力优先搜索受控词表；找不到时进入新增提案。
- 资源负责人看到独立待审核队列，可查看差异、来源和历史后批准或拒绝。

## 8. 项目证据浏览器

### 8.1 默认视图

本体治理默认绑定当前项目，首屏包括：

- 项目摘要：材料、候选、正式任务、人员、计划数量。
- 主干关系：`Project → Artifact → TaskCandidate → Task → SchedulePlan`。
- 类型、状态和名称/URI 搜索。
- 右侧对象详情：业务字段、证据定位、审核记录、稳定 URI 和语义 revision。

TimeBlock 不进入首屏图。计划节点只显示聚合数量，用户展开计划或人员时才加载时间块。

### 8.2 渐进查询

- 首屏最多返回 60 个节点。
- `neighborhood` 请求按节点 URI、深度和类型过滤逐层展开。
- 单次局部展开最多返回 200 个节点；超限时返回 `truncated=true` 和继续查询游标。
- 前端保留用户已展开的局部状态，不在每次点击后重跑全局 COSE 布局。
- 布局优先使用分层/主干方向布局；局部关系可在稳定位置增量加入。

### 8.3 专家模式

- 全局工作空间图、完整时间块和 SPARQL 查询只在专家模式显式开启。
- 普通项目成员只能查看有权限项目的语义子图。
- 工作空间资源负责人可以进入跨项目专家视图。

## 9. RDF 图与稳定 URI

继续使用：

```text
urn:rdf-platform:workspace:{workspaceId}:{resourceType}:{uuid}
```

Named Graph 划分：

- `urn:rdf-platform:graph:ontology`
- `urn:rdf-platform:graph:workspace:{workspaceId}:vocabulary`
- `urn:rdf-platform:graph:workspace:{workspaceId}:people`
- `urn:rdf-platform:graph:workspace:{workspaceId}:project:{projectId}`

项目图引用人员 URI，但人员能力声明的权威投影位于 people graph，避免跨项目复制能力事实。

Outbox 事件至少包含：

- 全局唯一事件 ID
- 聚合 URI 与聚合版本
- 事件类型和发生时间
- JSON-LD 兼容 payload
- 投影尝试次数、最后错误与完成时间

投影器按事件 ID 幂等，按聚合版本拒绝旧事件覆盖新事实。

## 10. API 契约

### 10.1 项目

- `GET /api/projects`
- `POST /api/projects`
- `GET /api/projects/{projectId}`
- `PATCH /api/projects/{projectId}`
- `GET /api/projects/{projectId}/members`
- `POST /api/projects/{projectId}/members`
- `POST /api/projects/{projectId}/artifacts`

### 10.2 能力与容量

- `GET /api/capability-terms?q={query}`
- `GET /api/me/capability-claims`
- `POST /api/me/capability-claims`
- `POST /api/me/profile-change-requests`
- `POST /api/capability-term-proposals`
- `GET /api/capability-review-queue`
- `POST /api/capability-claims/{claimId}/decisions`
- `POST /api/profile-change-requests/{requestId}/decisions`
- `POST /api/capability-term-proposals/{proposalId}/decisions`

所有 revision 写操作携带 `expectedVersion`。审核命令支持幂等键，防止重复点击产生重复决定。

### 10.3 治理

- `GET /api/projects/{projectId}/governance/summary`
- `GET /api/projects/{projectId}/governance/neighborhood?nodeUri={uri}&depth={n}&types={types}&cursor={cursor}`
- `GET /api/governance/projection-status`
- `GET /api/governance/expert/graph`，仅资源负责人可用

图响应包含 `nodes`、`edges`、`semanticRevision`、`lastProjectedAt`、`projectionStatus`、`truncated` 和可选 `nextCursor`。

## 11. 权限与并发

- 员工只能修改本人档案和提交本人能力声明。
- `RESOURCE_APPROVER` 审核能力、容量和词条提案。
- 项目负责人管理项目成员，但不能直接确认或覆盖全局能力。
- 访问 Artifact、任务和项目图前必须校验项目成员关系或工作空间责任。
- 过期 `expectedVersion` 返回 `409 VERSION_CONFLICT`，响应包含当前版本供前端刷新差异。
- 未授权审核返回 `403 APPROVAL_RESPONSIBILITY_REQUIRED`。
- 所有审核和角色变更写不可变审计事件。

## 12. 故障与降级

- Fuseki 不可用时，PostgreSQL 业务命令正常提交，Outbox 保留待投影事件。
- 治理页面显示 `LAGGING` 或 `FAILED`，附最后成功 revision 和时间，不返回误导性空图。
- 能力词表查询降级到最后成功同步的 PostgreSQL 只读缓存，并标记 `stale=true`。
- 新词条在 Fuseki 写入且通过 SHACL 前不能发布或被确认能力引用。
- SHACL 失败保存验证报告，投影事件进入可重试失败状态，不回滚已经提交的业务事实。
- 没有可用语义结果且无缓存时返回 `503 SEMANTIC_STORE_UNAVAILABLE`。
- 项目不存在返回 `404 PROJECT_NOT_FOUND`；项目不接受新材料返回 `422 PROJECT_NOT_ACTIVE`。

## 13. 数据迁移与切换

一次性重构使用维护窗口完成，不要求旧版本与新版本并行写入。

1. 备份 PostgreSQL 与 Artifact 卷，记录迁移前数量和 URI 清单。
2. Flyway 创建 `project_memberships`、`workspace_role_assignments`、能力声明、档案变更、词条提案、Outbox 和投影状态表。
3. 将 `role_bindings` JSON 转为 `project_memberships` 与工作空间角色记录。
4. 将 `capabilities` JSON 转为 `CONFIRMED` 能力声明；迁移记录使用系统迁移 actor，并保留原始创建时间可得信息。
5. 将现有能力代码映射为稳定能力 URI，装载 OWL、SHACL 和能力词表到 Fuseki。
6. 为现有项目、材料、候选、任务、人员、计划和时间块生成全量快照 Outbox。
7. 投影完成后执行关系数量、URI 唯一性和 SHACL 对账。
8. 切换 API 与前端到规范化模型，删除旧 JSON 读取与写入代码。
9. 对账通过后以新的 Flyway migration 删除 `people.capabilities` 和 `people.role_bindings` 字段。

任何数量、URI 或 SHACL 对账失败都会中止切换；数据库备份用于恢复，而不是在应用中维持双写回退。

## 14. 前端结构调整

当前大型 `App.tsx` 拆分为：

- `ProjectShell`：路由、当前项目、项目切换器和全局通知。
- `ProjectCenter`：项目列表、创建和状态管理。
- `Workflow`：当前纵向闭环。
- `TeamCapability`：人员卡片与审核队列入口。
- `CapabilityEditorDrawer`：本人能力、容量与词条提案编辑。
- `GovernanceExplorer`：摘要、主干、过滤、局部展开和详情面板。
- `ExpertGraph`：懒加载的跨项目全局图。

TanStack Query 的 key 必须包含 `projectId`；切换项目时清除当前 Artifact、Task、Plan 选择，避免跨项目状态泄漏。

## 15. 测试策略

### 15.1 Java 单元与模块测试

- 能力声明状态机和 revision 唯一性。
- 旧确认能力在待审核期间继续生效。
- 资源负责人审核权限与员工自助边界。
- 项目成员访问控制。
- Spring Modulith 模块依赖无环。

### 15.2 集成与迁移测试

- Testcontainers 启动 PostgreSQL 与 Fuseki。
- 业务事实与 Outbox 同事务提交。
- 重复投影不产生重复 triple。
- 乱序旧事件不能覆盖新聚合版本。
- SHACL 失败被记录并可重试。
- 从当前 V2 种子数据迁移后，人员、项目、角色和能力数量一致。
- Fuseki 停机、恢复后 Outbox 自动追平。

### 15.3 前端测试

- 没有项目时上传入口不可操作。
- 创建项目后路由和所有 Query key 切换到新项目。
- 编辑侧栏正确区分确认值与待审核值。
- 普通员工看不到审核操作，资源负责人可以处理队列。
- 项目证据浏览器首屏节点数、渐进展开和截断提示正确。

### 15.4 端到端验收

Playwright 覆盖：

1. 创建项目并自动进入工作台。
2. 上传材料、确认任务并生成排程。
3. 员工提交能力等级更新，验证推荐仍使用旧等级。
4. 资源负责人批准，验证推荐使用新 revision。
5. 查看项目主干，逐层展开到原文证据和时间块。
6. 停止 Fuseki 后提交业务命令，看到投影延迟；恢复后验证自动追平。

## 16. 验收标准

- 系统不存在无项目材料，用户不会被静默绑定到列表第一项。
- 项目切换不会泄漏前一项目的 Artifact、任务、计划或治理图状态。
- 能力和项目角色不再存储于 JSON。
- 只有 `CONFIRMED` 能力与容量进入推荐和排程。
- 词表提案未发布前不能成为正式能力。
- 本体治理首屏不超过 60 节点且不加载 TimeBlock。
- 单次局部展开最多 200 节点，并正确报告截断。
- Fuseki 故障不阻塞 PostgreSQL 业务命令，恢复后投影自动收敛。
- 迁移前后业务对象数量一致，全部稳定 URI 唯一且 RDF 通过 SHACL。
- Java、Python、React、契约、迁移和 Playwright 门禁全部通过。

## 17. 实施分层

虽然这是一次性语义化重构，执行仍按同一切换目标分为四个可独立验证的层：

1. 语义内核：规范化 schema、Fuseki、Outbox、SHACL、迁移与对账。
2. 项目中心：全局项目上下文、项目路由、成员和项目内上传。
3. 能力治理：能力声明、容量变更、词表提案、审核队列和推荐切换。
4. 治理体验：项目证据浏览器、局部查询、详情面板和专家模式。

四层在同一个重构版本中交付；任何一层未通过验收，不执行旧 JSON 字段删除和最终切换。
