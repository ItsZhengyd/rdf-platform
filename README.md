# RDF Platform

RDF Platform 是一个独立的 FDE（Forward Deployed Engineering）企业执行平台。它不再做另一套“任务 CRUD”，而是把项目材料、可信任务、人员能力、个人时间与管理责任连接成一条可解释、可审计的执行闭环。

首个纵向闭环：

```text
上传项目材料
→ 识别带原文证据的候选任务
→ 人工确认或拒绝
→ 形成任务能力要求
→ 根据已确认能力和容量推荐人员
→ OR-Tools 生成个人时间块和项目预计完成时间
→ 项目责任人审批并应用
→ 个人工作日历
```

> 核心原则：AI 可以提取候选事实并解释建议，但不能绕过人工确认创建正式任务；岗位不限制一个人能做什么，审批责任则由项目上下文中的角色绑定解析。

## 当前状态

仓库当前是首个可运行 walking skeleton，目标是验证产品模型与技术边界，而不是伪装成生产完成度。

已实现：

- 独立 React 工作台、Spring Modulith Core API、Python Worker 和 PostgreSQL 数据边界。
- PDF、DOCX、Markdown、TXT 材料上传与 Apache Tika 文本提取。
- 确定性 Fake AI 和 DeepSeek V4 双抽取 Provider。
- 候选任务的原文定位、置信度、模型/Prompt 版本与能力要求。
- 候选确认/拒绝；只有确认后才生成正式任务。
- 项目中心、全局项目上下文，以及“明确选择项目后才能上传”的访问边界。
- 不以岗位硬过滤的人员能力评分与评分分解。
- 受控能力词表、本人能力/容量维护、工作空间资源负责人确认和新增词条提案。
- OR-Tools CP-SAT 容量、最小连续时间块和能力缺口排程。
- 不可变排程草案、提交、责任审批、应用及个人时间块。
- 稳定 URI、RDF/OWL Schema、SHACL Shapes、JSON-LD Context 和治理关系图。
- PostgreSQL Outbox、SHACL 发布门禁、Apache Jena Fuseki 6.1 命名图投影与自动重试。
- 按项目事实类型组织的证据浏览器、渐进式局部关系图和全局专家模式。
- Flyway 事务模型、开发种子数据、领域审计和 Compose 本地环境。

仍属于生产化演进项：

- Temporal 持久工作流与人工 Signal；当前 Core API 同步调用无状态 Worker。
- Outbox 的多实例租约、死信队列和生产告警；当前已具备单实例幂等重试与降级状态。
- S3/MinIO 对象存储适配；当前默认使用 API 容器的持久卷。
- Keycloak/OIDC 与完整策略编辑器；当前仅有绑定回环地址的开发身份。
- 依赖图、不可用时间、锁定时间块和上下文切换成本的完整求解模型。
- 候选合并/拆分、并发编辑、实际工时反馈和滚动重排。

## 架构

```mermaid
flowchart LR
    Web["React 19 工作台"] -->|"HTTP / JSON"| API["Java 25 Core API<br/>Spring Boot 4.1 / Modulith 2.1"]
    API --> PG[("PostgreSQL 18<br/>事务事实")]
    API --> Files[("Artifact Store<br/>本地卷 → S3")]
    API -->|"版本化契约"| Worker["Python 3.13 Worker"]
    Worker --> Fake["Fake Provider<br/>开发 / CI"]
    Worker --> DeepSeek["DeepSeek V4<br/>正式候选抽取"]
    Worker --> Solver["OR-Tools CP-SAT<br/>约束排程"]
    PG -->|"Outbox / SHACL / 稳定 URI"| RDF[("Fuseki 6.1 / RDF<br/>语义定义与项目投影")]
```

为什么不是“全部用一种语言”：

- Java Core 负责事务、领域边界、审批、审计和企业 API。
- Python Worker 负责模型生态、结构化抽取和 OR-Tools 求解。
- React 负责独立的执行工作台与治理视图。
- 进程间只交换版本化契约，不共享数据库实体或内部类型。

为什么先做模块化单体：

- 当前团队规模与流量不值得提前承担微服务治理成本。
- Spring Modulith 会验证模块依赖，保持未来拆分所需的边界。
- Python Worker 只有明确的技术与扩缩容理由才独立部署。

详细决策：

- [实施计划](docs/architecture/implementation-plan.md)
- [ADR-0001：模块化单体与独立 Worker](docs/architecture/adr/0001-modular-monolith.md)
- [ADR-0002：事务事实与语义事实分离](docs/architecture/adr/0002-semantic-transaction-ownership.md)

## 技术选型

| 层 | 选型 | 主要原因 |
|---|---|---|
| Web | React 19.2、TypeScript strict、Vite 8、React Router 8、TanStack Query、Cytoscape.js | 内部工作台无需 SSR；显式项目路由、类型安全、交互和关系治理成熟 |
| Core API | Java 25、Spring Boot 4.1、Spring Modulith 2.1、Gradle 9.5 | LTS 运行时、强事务、模块约束、企业生态 |
| Worker | Python 3.13、FastAPI、Pydantic 2 | 文档/模型生态与严格结构化校验 |
| 排程 | OR-Tools CP-SAT | 让求解器负责约束可行性，LLM 只负责识别和解释 |
| 事务存储 | PostgreSQL 18、Flyway | 项目、任务、排程、审批与审计的单一事实源 |
| 语义层 | Apache Jena/Fuseki 6.1、RDF/RDFS/OWL 2、SHACL、SPARQL、JSON-LD | 事务提交后异步投影；发布前验证，失败时业务事实仍可读 |
| 文档提取 | Apache Tika 3 | 在 Core API 统一支持首期文档类型 |
| 部署 | Docker Compose，云上托管容器 | 云优先但不提前引入 Kubernetes |

## 目录

```text
rdf-platform/
├── apps/
│   ├── api/                    # Spring Boot Core API 与业务模块
│   ├── web/                    # React 工作台
│   └── worker/                 # AI Provider 与 OR-Tools Solver
├── modules/
│   └── ontology-core/          # 无 Spring 依赖的 URI、证据值对象
├── contracts/
│   ├── asyncapi/               # 领域事件契约
│   ├── json-schema/            # 模型结构化输出契约
│   └── jsonld-context/         # Web 语义交换
├── ontology/
│   ├── schema/                 # RDF/OWL Schema
│   ├── shapes/                 # SHACL 校验
│   └── seed/                   # 能力词表
├── infrastructure/             # Nginx 与固定校验版本的 Fuseki 镜像
├── examples/                   # 可直接演示的项目材料
└── docs/architecture/          # 实施计划与 ADR
```

Core API 当前模块：

- `source`：Artifact、文本提取、候选任务与来源证据。
- `work`：正式任务、能力要求和人员推荐。
- `capability`：人员、已确认能力、每日容量和角色绑定。
- `semantic`：Outbox 消费、RDF 构建、SHACL 校验和 Fuseki Graph Store。
- `planning`：求解、计划版本、责任审批和时间块。
- `project`：项目边界与截止约束。
- `governance`：关系投影和审计读取。
- `shared`：Worker 契约、错误模型、开发身份和审计设施。

## 一键启动

要求：

- Docker Desktop 或 OrbStack
- 建议至少 16 GB 内存；本机完整开发推荐 32 GB
- 首次构建需要下载基础镜像和依赖

复制环境模板：

```bash
cp .env.example .env
```

默认使用 Fake AI，不需要任何模型 Key：

```bash
docker compose up --build
```

打开：

- Web：<http://localhost:5173>
- Core API 健康检查：<http://localhost:8080/actuator/health>
- Worker 健康检查：<http://localhost:8090/health>
- Fuseki SPARQL：<http://localhost:3030/rdf/sparql>

停止服务：

```bash
docker compose down
```

默认不会删除 PostgreSQL、Artifact 等命名卷。只有你明确需要丢弃全部本地开发数据时才运行 `docker compose down -v`。

## Fake AI 与 DeepSeek

### Fake AI 是什么

Fake Provider 是确定性的开发替身：它不联网、不消耗 Token，按固定规则识别材料中的明确行动项。相同输入永远产生相同输出，因此适合：

- 本地第一启动。
- CI 和端到端回归测试。
- 模型 API 不可用时验证业务闭环。
- 比较真实模型相对固定基线带来的增益。

Fake AI 不代表正式模型质量，也不会取代真实模型评测。

### 切换 DeepSeek

不要把 Key 写入 Git。先在 DeepSeek 控制台创建一枚未暴露的新 Key，然后只写入本机 `.env`：

```dotenv
AI_PROVIDER=deepseek
DEEPSEEK_API_KEY=your-rotated-key
DEEPSEEK_MODEL=deepseek-v4-flash
```

重新构建/启动 Worker：

```bash
docker compose up --build worker api web
```

当前默认是 `deepseek-v4-flash`。旧的 `deepseek-chat` 与 `deepseek-reasoner` 别名已于 2026-07-24 停用，不应继续写入配置。Worker 使用官方 OpenAI 兼容 Chat Completions 接口与 JSON Output，返回后仍由 Pydantic 做二次校验：

- [DeepSeek JSON Output](https://api-docs.deepseek.com/guides/json_mode)
- [DeepSeek V4 更新说明](https://api-docs.deepseek.com/updates/)

无论使用哪种 Provider，模型输出都只进入 `NEEDS_REVIEW`，不会直接创建任务或应用排程。

## 演示闭环

1. 打开“项目中心”，进入示例项目（没有项目时先创建）。
2. 在已选项目的“纵向闭环”上传 [示例需求材料](examples/sample-requirements.md)。
3. 对照每个候选的行号与原文片段，确认或拒绝。
4. 选择一个正式任务，检查人员排名、能力匹配与缺口。
5. 生成排程草案，检查每天的人员、任务与工时。
6. 依次“提交项目责任人审批”“批准”“应用到个人日历”。
7. 打开“我的工作”查看正式时间块。
8. 打开“团队与能力”，从本人档案提交能力或容量变更，再以资源负责人确认。
9. 打开“本体治理”：先查看按事实类型归档的项目证据，再按需展开局部图或专家图。

开发种子身份：

| 人员 | 岗位 | 能力特点 | 上下文责任 |
|---|---|---|---|
| 周明 | 技术经理 | 方案、Java、需求、写作 | 示例项目经理、工作空间资源审批人 |
| 林悦 | 开发工程师 | React、需求、写作、方案 | 项目成员 |
| 陈航 | 全栈工程师 | Java、React、测试、部署 | 项目成员 |

这组数据故意让“开发工程师也能被推荐方案任务”，用于验证能力驱动而非岗位过滤。

## 本体与数据所有权

不是所有数据都应复制成 RDF。每类事实只有一个权威写入方：

| 事实 | 权威写入 | 语义层 |
|---|---|---|
| 项目、Artifact 状态、候选、正式任务 | PostgreSQL | 使用稳定 URI 投影 |
| 排程、审批、个人时间块 | PostgreSQL | 投影计划与分配关系 |
| 类型、关系、能力词表定义 | RDF Store | 提案在 PostgreSQL 审批，通过 SHACL 后原子发布并回填只读缓存 |
| 原始文件与提取文本 | Artifact Store | RDF 只保留 URI 与证据定位 |

URI 规则：

```text
urn:rdf-platform:workspace:{workspaceId}:{resourceType}:{uuid}
```

例如：

```text
urn:rdf-platform:workspace:default:task:59ca7fd3-74a8-453f-96fe-5fc07d258a57
```

PostgreSQL、JSON-LD 与 RDF 必须复用该 URI。未来的 Outbox 投影失败可以幂等重试，而不尝试 PostgreSQL/Fuseki 分布式事务。

## 本地开发

不使用 Compose 运行应用时，需要：

- JDK 25
- Python 3.13
- Node.js 22
- PostgreSQL 18

启动 PostgreSQL 和 Worker 后：

```bash
./gradlew :apps:api:bootRun
```

```bash
cd apps/worker
python -m venv .venv
source .venv/bin/activate
pip install -e '.[dev]'
uvicorn rdf_worker.main:app --reload --port 8090
```

```bash
cd apps/web
npm install
npm run dev
```

## 测试与质量

全栈启动后，可用示例材料执行一次真实 HTTP 纵向闭环冒烟测试（需要 `curl` 与 `jq`）：

```bash
./scripts/smoke.sh
```

```bash
./gradlew test
```

```bash
./scripts/test-migrations.sh
```

```bash
cd apps/worker
pytest
ruff check .
```

```bash
cd apps/web
npm run build
npm test
```

测试重点：

- URI 与证据值对象不能接受越界数据。
- 同一岗位但不同能力的人应按能力评分排序。
- 开发人员可以承担方案任务，技术经理也可以承担开发任务。
- 每人每日容量和最小连续时间块必须被求解器满足。
- 无可行排程时返回明确冲突，不生成伪计划。
- 未审批计划不得进入个人工作日历。
- Spring Modulith 模块依赖必须无环。
- 旧权限 JSON 只有在项目、工作空间角色和能力声明逐项对账后才允许删除；无效绑定必须让迁移整体回滚。

提交前至少执行受影响语言的构建和测试。数据库变更只能通过新的 Flyway migration，已发布 migration 不得原地改写。

## 安全边界

- `.env`、API Key、访问令牌和客户材料不得提交到 Git。
- 聊天、Issue 或日志中暴露的 Key 应立即撤销并轮换。
- Artifact 带项目边界；生产化会继续增加密级、模型允许范围、保存期限和下载授权。
- 模型 Prompt 只发送业务允许的材料；不允许发送给公共模型的资料必须使用 Fake 或合规区域内模型。
- 模型输出必须保留模型、Prompt、证据、置信度和人工修改记录。
- `DEV_AUTH_ENABLED=true` 只允许本地回环开发；非本地环境必须切换 OIDC。
- 日志禁止记录完整原文和模型密钥。

## 当前非目标

- 完整 PPM、财务回款、ERP 或多组织 SaaS 计费。
- 全功能甘特和挣值管理。
- 音视频转写与扫描件 OCR。
- 任意 SPARQL UPDATE 或通用低代码本体编辑器。
- 本地大模型/GPU 推理。
- Kubernetes、高可用集群与跨区域容灾。
- 首期直接迁移或双写 PDPS。

## 演进路线

1. 用当前纵向闭环和脱敏真实材料验证任务识别准确率、人工纠正率和排程可用性。
2. 接入 Temporal、S3/MinIO、OIDC，并为现有 Fuseki Outbox 增加多实例租约和生产告警。
3. 加入依赖、会议、请假、锁定时间块、项目优先级与滚动重排。
4. 建立实际工时、状态反馈、延期传播与项目组合资源冲突。
5. 最后建设 PDPS 幂等迁移适配器：

```text
PDPS 快照
→ 标准迁移包
→ 暂存与映射
→ URI/SHACL 校验
→ 幂等导入
→ 数量、关系、工时与权限对账
→ 影子运行
→ 分领域切换事实源
```

FDE 平台正式运行时不查询 PDPS 数据库；PDPS 只作为可删除的数据迁移来源。

## 许可

当前为内部孵化项目，尚未声明开源许可。
