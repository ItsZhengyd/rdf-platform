# 项目中心化语义治理重构实施计划

日期：2026-08-04

依据：[项目中心化语义治理重构设计](../specs/2026-08-04-project-centric-semantic-governance-design.md)

## 交付策略

本次按一个重构版本交付，但每一阶段都必须独立通过测试。旧 JSON 能力与角色字段只在 Flyway 数据迁移中读取，应用代码切换后不保留双读或双写。

## 阶段 1：规范化事务模型

### 数据库

- 新增 Flyway migration：
  - `project_memberships`
  - `workspace_role_assignments`
  - `capability_term_cache`
  - `capability_term_proposals`
  - `person_capability_claims`
  - `profile_change_requests`
  - `outbox_events`
  - `semantic_projection_state`
- 把现有 `role_bindings` 转为项目成员和工作空间角色。
- 把现有 `capabilities` 转为 `CONFIRMED` 能力声明。
- Artifact 去重约束调整为 `(project_id, sha256)`。
- 删除旧 JSON 字段，并补充唯一索引与状态约束。

### Java 领域

- `project` 模块增加成员关系、项目更新和项目访问检查。
- `capability` 模块增加声明、容量变更、审核和有效能力查询。
- 所有状态切换使用事务与 `expectedVersion`。
- 推荐与排程改为只读取确认能力和确认容量。

### 测试

- Flyway 从 V2 种子数据升级成功。
- 迁移前后项目、人员、角色和能力数量一致。
- 待审核 revision 不影响有效能力；批准后旧 revision 被替代。
- 非资源负责人不能审核；过期版本返回 409。

## 阶段 2：语义内核

### Fuseki 与本体

- Compose 中 Fuseki 改为默认服务并增加健康检查。
- 扩展 OWL/SHACL：ProjectMembership、CapabilityClaim、CapabilityTermProposal、revision 和审核关系。
- 使用 workspace vocabulary、people、project Named Graph。

### Outbox 与投影

- 业务事务内写 `outbox_events`。
- Spring 定时投影器幂等消费事件并写入 Fuseki。
- 投影前执行 SHACL；失败记录错误并可重试。
- 提供投影状态、revision 与延迟查询。
- Fuseki 不可用时业务命令继续提交。

### 测试

- 重复事件不产生重复 triple。
- 旧聚合版本不能覆盖新版本。
- Fuseki 停机时 Outbox 保留，恢复后自动追平。
- SHACL 失败进入失败状态并保留报告。

## 阶段 3：项目中心与项目上下文

### API

- 完善项目 CRUD 与项目成员端点。
- 上传改为 `POST /api/projects/{projectId}/artifacts`。
- 项目访问、状态和去重均在服务端校验。

### Web

- 引入 React Router，路由以 `/projects/{projectId}` 为上下文。
- 拆出 `ProjectShell`、`ProjectCenter` 与 `Workflow`。
- 顶部增加全局项目选择器与新建项目入口。
- 没有项目时只显示项目创建/选择引导。
- 项目切换清理 Artifact、任务、建议和排程的页面状态。

### 测试

- 没有项目无法上传。
- 创建项目后自动选中并进入工作台。
- 切换项目不会显示前一项目数据。
- 同文件可属于不同项目，同项目内保持幂等。

## 阶段 4：能力与容量治理

### API

- 能力词表搜索和缓存端点。
- 本人能力声明、等级更新和容量变更端点。
- 新能力词条提案和发布状态端点。
- 资源负责人审核队列与决定端点。
- API 响应同时提供生效值和待审核 revision。

### Web

- 拆出 `TeamCapability` 与 `CapabilityEditorDrawer`。
- 员工卡片显示已确认能力、待审核数量和容量。
- 侧边编辑器支持受控词表搜索、等级调整、容量修改和新词条提案。
- 资源负责人拥有待审核队列和差异视图。

### 测试

- 本人只能修改本人档案。
- 审核前推荐使用旧等级，审核后使用新等级。
- 新词条发布前不能确认相关能力。
- 重复审核命令幂等。

## 阶段 5：项目证据浏览器

### API

- 项目治理摘要端点。
- 基于稳定 URI 的 neighborhood 查询。
- 返回语义 revision、投影状态、截断与游标。
- 首屏 60 节点、单次展开 200 节点硬限制。

### Web

- 拆出 `GovernanceExplorer` 与懒加载 `ExpertGraph`。
- 默认展示项目摘要、主干关系、筛选和对象详情。
- TimeBlock 按计划/人员显式展开。
- 局部节点使用稳定分层布局，不重跑全局毛球布局。
- 投影延迟和语义不可用状态有独立提示。

### 测试

- 首屏不包含 TimeBlock 且不超过 60 节点。
- 局部展开尊重类型、深度和 200 节点限制。
- 普通成员不能查看无权限项目或专家全局图。

## 阶段 6：契约、文档与端到端验收

- 更新 OpenAPI、AsyncAPI、JSON-LD Context、OWL 与 SHACL。
- README 更新项目入口、能力审核、Fuseki、故障降级和迁移说明。
- Compose 默认启动 PostgreSQL、Fuseki、Worker、API、Web。
- CI 增加迁移、Fuseki 集成和 Playwright 门禁。
- 更新 `scripts/smoke.sh`：创建项目 → 上传 → 确认 → 能力变更审核 → 排程 → 项目证据回溯。
- 执行 Java、Python、Web、契约、Compose 和真实 HTTP 全量回归。

## 完成定义

- 设计规格中的全部验收标准通过。
- 旧 JSON 能力和角色字段不再存在。
- 默认治理页不再呈现全局毛球图。
- 当前运行环境可从新建项目开始完成完整纵向闭环。
- Git 工作区干净，提交信息说明迁移与行为变化。
