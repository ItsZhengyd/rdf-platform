import { useEffect, useMemo, useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useLocation, useNavigate } from "react-router";
import {
  ArrowRight,
  Boxes,
  BrainCircuit,
  CalendarDays,
  Check,
  ChevronRight,
  CircleDot,
  FileSearch,
  GitBranch,
  LayoutDashboard,
  LoaderCircle,
  Network,
  Play,
  ShieldCheck,
  Sparkles,
  UploadCloud,
  Users,
} from "lucide-react";
import { ACTOR_ID, api, type Artifact, type Candidate, type SchedulePlan } from "./api";
import GovernanceExplorer from "./GovernanceExplorer";
import ProjectCenter from "./ProjectCenter";
import TeamCapability from "./TeamCapability";

type Tab = "projects" | "workflow" | "my-work" | "team" | "governance";

const flowSteps = [
  { label: "材料接入", helper: "原文与证据" },
  { label: "任务确认", helper: "人对事实负责" },
  { label: "能力匹配", helper: "不受岗位限制" },
  { label: "排程应用", helper: "责任审批" },
];

function App() {
  const location = useLocation();
  const projectKey = location.pathname.match(/^\/projects\/([^/]+)/)?.[1] ?? "projects";
  return <AppWorkspace key={projectKey} />;
}

function AppWorkspace() {
  const queryClient = useQueryClient();
  const location = useLocation();
  const navigate = useNavigate();
  const pathMatch = location.pathname.match(/^\/projects\/([^/]+)\/(workflow|my-work|team|governance)$/);
  const projectId = pathMatch?.[1] ?? null;
  const tab: Tab = location.pathname === "/projects" ? "projects" : (pathMatch?.[2] as Tab | undefined) ?? "projects";
  const [artifact, setArtifact] = useState<Artifact | null>(null);
  const [selectedTaskId, setSelectedTaskId] = useState<string | null>(null);
  const [plan, setPlan] = useState<SchedulePlan | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  const projects = useQuery({ queryKey: ["projects"], queryFn: api.projects });
  const project = projects.data?.find((item) => item.id === projectId);
  const people = useQuery({ queryKey: ["people"], queryFn: api.people });
  const peopleById = useMemo(
    () => new Map(people.data?.map((person) => [person.id, person.name]) ?? []),
    [people.data],
  );
  const canApproveWorkspace = people.data
    ?.find((person) => person.id === ACTOR_ID)
    ?.roleBindings.some((binding) => binding.role === "RESOURCE_APPROVER" && binding.scopeType === "WORKSPACE")
    ?? false;
  const tasks = useQuery({
    queryKey: ["tasks", project?.id],
    queryFn: () => api.tasks(project!.id),
    enabled: Boolean(project),
  });
  const candidates = useQuery({
    queryKey: ["candidates", artifact?.id],
    queryFn: () => api.candidates(artifact!.id),
    enabled: Boolean(artifact),
  });
  const suggestions = useQuery({
    queryKey: ["suggestions", selectedTaskId],
    queryFn: () => api.suggestions(selectedTaskId!),
    enabled: Boolean(selectedTaskId),
  });
  const myWork = useQuery({
    queryKey: ["my-work"],
    queryFn: api.myWork,
    enabled: tab === "my-work" || plan?.status === "ACTIVE",
  });

  useEffect(() => {
    if (location.pathname === "/" || (!pathMatch && location.pathname !== "/projects")) {
      navigate("/projects", { replace: true });
    }
  }, [location.pathname, navigate, pathMatch]);

  useEffect(() => {
    if (projectId && projects.isSuccess && !project) {
      navigate("/projects", { replace: true });
    }
  }, [navigate, project, projectId, projects.isSuccess]);

  const upload = useMutation({
    mutationFn: async (file: File) => {
      if (!project) throw new Error("示例项目尚未加载");
      setNotice("材料已保存，正在提取文本并识别候选任务…");
      const stored = await api.upload(project.id, file);
      setArtifact(stored);
      const extracted = await api.extract(stored.id);
      return extracted;
    },
    onSuccess: async (result) => {
      setArtifact(result);
      setNotice("识别完成。请逐项核对原文证据，再决定确认或拒绝。");
      await queryClient.invalidateQueries({ queryKey: ["candidates", result.id] });
    },
    onError: (error) => setNotice(error.message),
  });

  const replace = useMutation({
    mutationFn: async ({ artifactId, file, forceRename }: { artifactId: string; file: File; forceRename: boolean }) => {
      if (!project) throw new Error("示例项目尚未加载");
      setNotice("材料已替换，正在提取文本并识别候选任务…");
      const stored = await api.replaceArtifact(artifactId, file, forceRename);
      setArtifact(stored);
      const extracted = await api.extract(stored.id);
      return extracted;
    },
    onSuccess: async (result) => {
      setArtifact(result);
      setNotice("识别完成。请逐项核对原文证据，再决定确认或拒绝。");
      await queryClient.invalidateQueries({ queryKey: ["candidates", result.id] });
    },
    onError: (error) => setNotice(error.message),
  });

  const confirm = useMutation({
    mutationFn: api.confirm,
    onSuccess: async (task) => {
      setSelectedTaskId(task.id);
      setNotice(`“${task.title}”已成为正式任务，正在计算能力匹配。`);
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ["tasks", project?.id] }),
        queryClient.invalidateQueries({ queryKey: ["candidates", artifact?.id] }),
      ]);
    },
    onError: (error) => setNotice(error.message),
  });

  const reject = useMutation({
    mutationFn: api.reject,
    onSuccess: async () => {
      setNotice("候选任务已拒绝；该项不会进入正式项目计划。");
      await queryClient.invalidateQueries({ queryKey: ["candidates", artifact?.id] });
    },
    onError: (error) => setNotice(error.message),
  });

  const simulate = useMutation({
    mutationFn: () => api.simulate(project!.id),
    onSuccess: (result) => {
      setPlan(result);
      setNotice("已生成不可变排程草案。请先提交责任审批，再应用到个人日历。");
    },
    onError: (error) => setNotice(error.message),
  });

  const planAction = useMutation({
    mutationFn: async (action: "submit" | "approve" | "apply") => {
      if (!plan) throw new Error("尚未生成排程计划");
      return api[action](plan.id);
    },
    onSuccess: async (result) => {
      setPlan(result);
      setNotice(
        result.status === "ACTIVE"
          ? "排程已应用，正式时间块已进入个人工作日历。"
          : `计划状态已更新为 ${result.status}。`,
      );
      if (result.status === "ACTIVE") {
        await queryClient.invalidateQueries({ queryKey: ["my-work"] });
      }
    },
    onError: (error) => setNotice(error.message),
  });

  const activeCandidates =
    candidates.data?.filter((candidate) => candidate.status === "NEEDS_REVIEW") ?? [];
  const stage = plan
    ? plan.status === "ACTIVE"
      ? 4
      : 3
    : selectedTaskId || (tasks.data?.length ?? 0) > 0
      ? 2
      : artifact
        ? 1
        : 0;
  const totalHours = useMemo(
    () => tasks.data?.reduce((sum, task) => sum + Number(task.effortHours), 0) ?? 0,
    [tasks.data],
  );

  const handleUpload = (file: File, options?: { forceRename?: boolean }) => {
    if (artifact) {
      replace.mutate({
        artifactId: artifact.id,
        file,
        forceRename: options?.forceRename ?? false,
      });
      return;
    }
    upload.mutate(file);
  };

  return (
    <div className="app-shell">
      <Sidebar
        tab={tab}
        projectId={projectId}
        onChange={(next) => navigate(next === "projects" ? "/projects" : projectId ? `/projects/${projectId}/${next}` : "/projects")}
      />
      <main className="main-content">
        <header className="topbar">
          <div>
            <span className="eyebrow">DEFAULT WORKSPACE / FDE DELIVERY</span>
            <h1>{pageTitle(tab)}</h1>
          </div>
          <div className="topbar-actions">
            {projects.data && projects.data.length > 0 && (
              <select
                className="project-context-select"
                value={projectId ?? ""}
                onChange={(event) => navigate(`/projects/${event.target.value}/workflow`)}
              >
                <option value="" disabled>选择项目</option>
                {projects.data.map((item) => <option key={item.id} value={item.id}>{item.name}</option>)}
              </select>
            )}
            <span className="live-indicator">
              <span />
              LOCAL PROFILE
            </span>
            <div className="avatar" title="开发身份：周明">
              周
            </div>
          </div>
        </header>

        {notice && (
          <div className="notice" role="status">
            <Sparkles size={16} />
            <span>{notice}</span>
            <button onClick={() => setNotice(null)} aria-label="关闭提示">
              ×
            </button>
          </div>
        )}

        {tab === "projects" && (
          <ProjectCenter
            projects={projects.data ?? []}
            loading={projects.isLoading}
            onOpen={(item) => navigate(`/projects/${item.id}/workflow`)}
          />
        )}
        {tab === "workflow" && project && (
          <Workflow
            project={project}
            peopleCount={people.data?.length ?? 0}
            taskCount={tasks.data?.length ?? 0}
            totalHours={totalHours}
            stage={stage}
            artifact={artifact}
            activeCandidates={activeCandidates}
            allCandidates={candidates.data ?? []}
            uploadPending={upload.isPending || replace.isPending}
            onUpload={(file, options) => handleUpload(file, options)}
            onConfirm={(id) => confirm.mutate(id)}
            onReject={(id) => reject.mutate(id)}
            actionPending={confirm.isPending || reject.isPending}
            tasks={tasks.data ?? []}
            selectedTaskId={selectedTaskId}
            uploaderName={artifact?.uploadedBy ? (peopleById.get(artifact.uploadedBy) ?? "未知") : "未知"}
            onSelectTask={setSelectedTaskId}
            suggestions={suggestions.data ?? []}
            suggestionsPending={suggestions.isFetching}
            plan={plan}
            simulatePending={simulate.isPending}
            onSimulate={() => simulate.mutate()}
            planActionPending={planAction.isPending}
            onPlanAction={(action) => planAction.mutate(action)}
          />
        )}
        {tab === "my-work" && <MyWork blocks={myWork.data ?? []} loading={myWork.isLoading} />}
        {tab === "team" && <TeamCapability people={people.data ?? []} canApprove={canApproveWorkspace} />}
        {tab === "governance" && projectId && <GovernanceExplorer projectId={projectId} canUseExpert={canApproveWorkspace} />}
      </main>
    </div>
  );
}

function Sidebar({ tab, projectId, onChange }: { tab: Tab; projectId: string | null; onChange: (tab: Tab) => void }) {
  const items: Array<{ id: Tab; label: string; icon: typeof LayoutDashboard }> = [
    { id: "projects", label: "项目中心", icon: Boxes },
    { id: "workflow", label: "项目执行", icon: LayoutDashboard },
    { id: "my-work", label: "我的工作", icon: CalendarDays },
    { id: "team", label: "团队与能力", icon: Users },
    { id: "governance", label: "本体治理", icon: Network },
  ];
  return (
    <aside className="sidebar">
      <div className="brand">
        <div className="brand-mark">
          <GitBranch size={22} />
        </div>
        <div>
          <strong>RDF</strong>
          <span>PLATFORM</span>
        </div>
      </div>
      <p className="sidebar-caption">企业执行操作系统</p>
      <nav>
        <span className="nav-label">工作空间</span>
        {items.map((item) => (
          <button
            key={item.id}
            className={tab === item.id ? "nav-item active" : "nav-item"}
            disabled={item.id !== "projects" && !projectId}
            onClick={() => onChange(item.id)}
          >
            <item.icon size={18} />
            <span>{item.label}</span>
            {item.id === "projects" && <em>00</em>}
          </button>
        ))}
      </nav>
      <div className="sidebar-boundary">
        <ShieldCheck size={18} />
        <div>
          <strong>人保留最终责任</strong>
          <span>AI 只生成候选与解释</span>
        </div>
      </div>
      <div className="sidebar-footer">
        <span className="system-dot" />
        <div>
          <strong>Walking skeleton</strong>
          <span>v0.1.0 · local</span>
        </div>
      </div>
    </aside>
  );
}

function Workflow(props: {
  project?: { id: string; name: string; deadline: string; description: string };
  peopleCount: number;
  taskCount: number;
  totalHours: number;
  stage: number;
  artifact: Artifact | null;
  activeCandidates: Candidate[];
  allCandidates: Candidate[];
  uploadPending: boolean;
  onUpload: (file: File, options?: { forceRename?: boolean }) => void;
  uploaderName: string;
  onConfirm: (id: string) => void;
  onReject: (id: string) => void;
  actionPending: boolean;
  tasks: Array<{
    id: string;
    title: string;
    effortHours: number;
    requirements: Array<{ code: string; label: string; minLevel: number }>;
  }>;
  selectedTaskId: string | null;
  onSelectTask: (id: string) => void;
  suggestions: Array<{
    personId: string;
    personName: string;
    jobTitle: string;
    score: number;
    capabilityMatch: number;
    gaps: string[];
    explanation: { summary: string };
  }>;
  suggestionsPending: boolean;
  plan: SchedulePlan | null;
  simulatePending: boolean;
  onSimulate: () => void;
  planActionPending: boolean;
  onPlanAction: (action: "submit" | "approve" | "apply") => void;
}) {
  const [pendingReplaceFile, setPendingReplaceFile] = useState<File | null>(null);
  const clearPendingReplace = () => setPendingReplaceFile(null);

  const triggerReplace = (file: File) => {
    if (!props.artifact) {
      return;
    }
    if (file.name !== props.artifact.filename) {
      setPendingReplaceFile(file);
      return;
    }
    props.onUpload(file);
  };

  const confirmReplace = (forceRename: boolean) => {
    if (!pendingReplaceFile) {
      return;
    }
    props.onUpload(pendingReplaceFile, { forceRename });
    clearPendingReplace();
  };

  return (
    <>
      <section className="flow-stepper">
        {flowSteps.map((item, index) => (
          <div key={item.label} className={index < props.stage ? "flow-step done" : index === props.stage ? "flow-step current" : "flow-step"}>
            <div className="step-index">{index < props.stage ? <Check size={15} /> : index + 1}</div>
            <div>
              <strong>{item.label}</strong>
              <span>{item.helper}</span>
            </div>
            {index < flowSteps.length - 1 && <ChevronRight className="step-arrow" size={18} />}
          </div>
        ))}
      </section>

      <section className="metric-grid">
        <Metric label="当前项目" value={props.project?.name ?? "加载中"} icon={Boxes} />
        <Metric label="正式任务" value={String(props.taskCount)} suffix={`${props.totalHours}h`} icon={CircleDot} />
        <Metric label="可用人员" value={String(props.peopleCount)} suffix="能力驱动" icon={Users} />
        <Metric label="计划截止" value={props.project?.deadline ?? "—"} suffix="动态预测" icon={CalendarDays} />
      </section>

      <div className="workspace-grid">
        <section className="panel">
          <PanelHeader
            icon={FileSearch}
            eyebrow="01 / SOURCE INTELLIGENCE"
            title="材料与候选任务"
            action={<StatusBadge value={props.artifact?.status ?? "WAITING"} />}
          />
          {!props.artifact ? (
            <UploadZone pending={props.uploadPending} onUpload={props.onUpload} />
          ) : (
            <div className="artifact-strip">
              <div className="file-icon">MD</div>
              <div>
                <strong>{props.artifact.filename}</strong>
                <span>URI: {compactUri(props.artifact.uri)}</span>
                <span className="artifact-uploader">上传人：{props.uploaderName}</span>
              </div>
              <div className="artifact-strip-actions">
                <StatusBadge value={props.artifact.status} />
                <label className="ghost-button">
                  <input
                    type="file"
                    accept=".pdf,.docx,.md,.markdown,.txt"
                    disabled={props.uploadPending}
                    onChange={(event) => {
                      const file = event.target.files?.[0];
                      event.currentTarget.value = "";
                      if (file) triggerReplace(file);
                    }}
                  />
                  重新上传
                </label>
              </div>
            </div>
          )}

          {pendingReplaceFile && props.artifact && (
            <div className="upload-confirm-backdrop">
              <div className="upload-confirm-dialog">
                <h3>文件名与现有文件不同</h3>
                <p>
                  当前文件为“{props.artifact.filename}”，你选择上传的文件为“{pendingReplaceFile.name}”。
                </p>
                <div className="upload-confirm-actions">
                  <button className="ghost-button" onClick={clearPendingReplace}>中止上传</button>
                  <button className="primary-button" onClick={() => confirmReplace(true)}>继续上传并修改文件名</button>
                </div>
              </div>
            </div>
          )}

          {props.activeCandidates.length > 0 ? (
            <div className="candidate-list">
              {props.activeCandidates.map((candidate) => (
                <CandidateCard
                  key={candidate.id}
                  candidate={candidate}
                  pending={props.actionPending}
                  onConfirm={() => props.onConfirm(candidate.id)}
                  onReject={() => props.onReject(candidate.id)}
                />
              ))}
            </div>
          ) : props.artifact && props.allCandidates.length > 0 ? (
            <EmptyState
              icon={Check}
              title="本批候选均已处理"
              text="确认项已进入正式任务；拒绝项继续保留证据和审计记录。"
            />
          ) : props.artifact && props.artifact.status === "REVIEW_READY" ? (
            <EmptyState
              icon={FileSearch}
              title="未识别到候选任务"
              text="请检查材料中是否包含明确行动项，或切换 DeepSeek Provider 后重试。"
            />
          ) : null}
        </section>

        <section className="panel">
          <PanelHeader
            icon={BrainCircuit}
            eyebrow="02 / CAPABILITY MATCH"
            title="任务与人员建议"
            action={<span className="policy-note">岗位 ≠ 能力</span>}
          />
          {props.tasks.length === 0 ? (
            <EmptyState
              icon={BrainCircuit}
              title="等待正式任务"
              text="只有人工确认的候选事实才会进入人员推荐。"
            />
          ) : (
            <>
              <div className="task-tabs">
                {props.tasks.map((task) => (
                  <button
                    key={task.id}
                    className={props.selectedTaskId === task.id ? "task-tab selected" : "task-tab"}
                    onClick={() => props.onSelectTask(task.id)}
                  >
                    <span>{task.title}</span>
                    <em>{task.effortHours}h</em>
                  </button>
                ))}
              </div>
              {!props.selectedTaskId ? (
                <p className="inline-help">选择一个正式任务，查看评分分解与能力缺口。</p>
              ) : props.suggestionsPending ? (
                <Loading label="正在计算能力、容量与风险评分…" />
              ) : (
                <div className="suggestion-list">
                  {props.suggestions.map((person, index) => (
                    <div className="suggestion" key={person.personId}>
                      <div className="rank">{String(index + 1).padStart(2, "0")}</div>
                      <div className="person-avatar">{person.personName.slice(-1)}</div>
                      <div className="suggestion-main">
                        <div>
                          <strong>{person.personName}</strong>
                          <span>{person.jobTitle}</span>
                        </div>
                        <p>{person.explanation.summary}</p>
                        {person.gaps.length > 0 && (
                          <div className="gap-list">
                            {person.gaps.map((gap) => <span key={gap}>{gap}</span>)}
                          </div>
                        )}
                      </div>
                      <div className="score">
                        <strong>{Math.round(person.score * 100)}</strong>
                        <span>综合分</span>
                        <small>{Math.round(person.capabilityMatch * 100)}% 匹配</small>
                      </div>
                    </div>
                  ))}
                </div>
              )}
            </>
          )}
        </section>
      </div>

      <section className="panel schedule-panel">
        <PanelHeader
          icon={CalendarDays}
          eyebrow="03 / CONSTRAINT PLANNING"
          title="排程、责任审批与应用"
          action={
            props.plan ? (
              <StatusBadge value={props.plan.status} />
            ) : (
              <button
                className="primary-button"
                disabled={props.tasks.length === 0 || props.simulatePending}
                onClick={props.onSimulate}
              >
                {props.simulatePending ? <LoaderCircle className="spin" size={16} /> : <Play size={16} />}
                生成排程草案
              </button>
            )
          }
        />
        {!props.plan ? (
          <div className="schedule-placeholder">
            <div>
              <GitBranch size={28} />
              <strong>约束由求解器负责，解释由系统保留</strong>
              <p>硬约束：人员容量、任务总工时、最小连续 2 小时时间块。</p>
            </div>
            <div className="constraint-tags">
              <span>能力匹配</span><span>每日容量</span><span>截止风险</span><span>计划碎片</span>
            </div>
          </div>
        ) : (
          <ScheduleBoard
            plan={props.plan}
            pending={props.planActionPending}
            onAction={props.onPlanAction}
          />
        )}
      </section>
    </>
  );
}

function UploadZone({ pending, onUpload }: { pending: boolean; onUpload: (file: File) => void }) {
  return (
    <label className={pending ? "upload-zone pending" : "upload-zone"}>
      <input
        type="file"
        accept=".pdf,.docx,.md,.markdown,.txt"
        disabled={pending}
        onChange={(event) => {
          const file = event.target.files?.[0];
          if (file) onUpload(file);
        }}
      />
      {pending ? <LoaderCircle className="spin" size={28} /> : <UploadCloud size={28} />}
      <strong>{pending ? "正在解析材料" : "上传项目材料"}</strong>
      <span>PDF / DOCX / Markdown / TXT · 最大 20 MB</span>
      <small>可直接使用 examples/sample-requirements.md</small>
    </label>
  );
}

function CandidateCard({
  candidate,
  pending,
  onConfirm,
  onReject,
}: {
  candidate: Candidate;
  pending: boolean;
  onConfirm: () => void;
  onReject: () => void;
}) {
  return (
    <article className="candidate-card">
      <div className="candidate-topline">
        <span className="confidence">{Math.round(candidate.confidence * 100)}% 置信度</span>
        <span>{candidate.modelId}</span>
      </div>
      <h3>{candidate.title}</h3>
      <p>{candidate.description}</p>
      <div className="candidate-meta">
        <div><span>交付物</span><strong>{candidate.deliverable}</strong></div>
        <div><span>计划工时</span><strong>{candidate.effortHours} 小时</strong></div>
      </div>
      <blockquote>
        <span>{candidate.evidenceLocator}</span>
        “{candidate.evidenceExcerpt}”
      </blockquote>
      <div className="capability-tags">
        {candidate.requirements.map((item) => (
          <span key={item.code}>{item.label} · L{item.minLevel}</span>
        ))}
      </div>
      <div className="candidate-actions">
        <button className="ghost-button danger" disabled={pending} onClick={onReject}>拒绝</button>
        <button className="primary-button" disabled={pending} onClick={onConfirm}>
          <Check size={15} />确认并创建任务
        </button>
      </div>
    </article>
  );
}

function ScheduleBoard({
  plan,
  pending,
  onAction,
}: {
  plan: SchedulePlan;
  pending: boolean;
  onAction: (action: "submit" | "approve" | "apply") => void;
}) {
  const grouped = plan.blocks.reduce<Record<string, SchedulePlan["blocks"]>>((result, block) => {
    (result[block.date] ??= []).push(block);
    return result;
  }, {});
  const nextAction =
    plan.status === "DRAFT"
      ? { key: "submit" as const, label: "提交项目责任人审批" }
      : plan.status === "SUBMITTED"
        ? { key: "approve" as const, label: "以责任人身份批准" }
        : plan.status === "APPROVED"
          ? { key: "apply" as const, label: "应用到个人日历" }
          : null;
  return (
    <div className="schedule-board">
      <div className="plan-summary">
        <div>
          <span>预计完成</span>
          <strong>{plan.expectedFinish}</strong>
        </div>
        <div>
          <span>能力匹配</span>
          <strong>{Math.round((plan.scoreBreakdown.capabilityMatch ?? 0) * 100)}%</strong>
        </div>
        <p>{plan.explanation}</p>
        {nextAction && (
          <button className="primary-button" disabled={pending} onClick={() => onAction(nextAction.key)}>
            {pending ? <LoaderCircle className="spin" size={16} /> : <ArrowRight size={16} />}
            {nextAction.label}
          </button>
        )}
        {plan.status === "ACTIVE" && (
          <span className="active-callout"><Check size={15} />正式时间块已生效</span>
        )}
      </div>
      <div className="timeline">
        {Object.entries(grouped).map(([date, blocks]) => (
          <div className="timeline-day" key={date}>
            <div className="timeline-date">
              <span>{new Date(`${date}T00:00:00`).toLocaleDateString("zh-CN", { weekday: "short" })}</span>
              <strong>{date.slice(5)}</strong>
            </div>
            <div className="timeline-blocks">
              {blocks.map((block) => (
                <div className="time-block" key={block.id}>
                  <span>{block.personName}</span>
                  <strong>{block.taskTitle}</strong>
                  <em>{block.hours}h</em>
                </div>
              ))}
            </div>
          </div>
        ))}
      </div>
    </div>
  );
}

function MyWork({ blocks, loading }: { blocks: SchedulePlan["blocks"]; loading: boolean }) {
  return (
    <section className="page-stack">
      <div className="page-intro">
        <span className="section-kicker">PERSONAL COMMITMENTS</span>
        <h2>我的工作不是待办清单，而是已确认的时间承诺。</h2>
        <p>这里只出现经过排程与责任审批的正式时间块。每项工作都可回溯到项目、任务与原始材料。</p>
      </div>
      <section className="panel">
        <PanelHeader icon={CalendarDays} eyebrow="ACTIVE TIME BLOCKS" title="周明的工作日历" />
        {loading ? (
          <Loading label="正在读取个人时间块…" />
        ) : blocks.length === 0 ? (
          <EmptyState icon={CalendarDays} title="暂无正式时间块" text="应用项目计划后，个人承诺会出现在这里。" />
        ) : (
          <div className="work-list">
            {blocks.map((block) => (
              <div className="work-item" key={block.id}>
                <div className="work-date">
                  <strong>{block.date.slice(8)}</strong><span>{block.date.slice(5, 7)}月</span>
                </div>
                <div><strong>{block.taskTitle}</strong><span>来自已审批排程 · {block.status}</span></div>
                <em>{block.hours}h</em>
              </div>
            ))}
          </div>
        )}
      </section>
    </section>
  );
}

function Metric({ label, value, suffix, icon: Icon }: { label: string; value: string; suffix?: string; icon: typeof Boxes }) {
  return <div className="metric-card"><Icon size={18} /><span>{label}</span><strong>{value}</strong>{suffix && <em>{suffix}</em>}</div>;
}

function PanelHeader({ icon: Icon, eyebrow, title, action }: { icon: typeof Boxes; eyebrow: string; title: string; action?: React.ReactNode }) {
  return <div className="panel-header"><div className="panel-title-icon"><Icon size={18} /></div><div><span>{eyebrow}</span><h2>{title}</h2></div>{action && <div className="panel-action">{action}</div>}</div>;
}

function StatusBadge({ value }: { value: string }) {
  return <span className={`status-badge status-${value.toLowerCase().replaceAll("_", "-")}`}>{value}</span>;
}

function EmptyState({ icon: Icon, title, text }: { icon: typeof Boxes; title: string; text: string }) {
  return <div className="empty-state"><Icon size={26} /><strong>{title}</strong><p>{text}</p></div>;
}

function Loading({ label }: { label: string }) {
  return <div className="loading"><LoaderCircle className="spin" size={20} /><span>{label}</span></div>;
}

function compactUri(uri: string) {
  const parts = uri.split(":");
  return `…:${parts.at(-2)}:${parts.at(-1)?.slice(0, 8)}`;
}

function pageTitle(tab: Tab) {
  return { projects: "项目中心", workflow: "项目执行", "my-work": "我的工作", team: "团队与能力", governance: "本体治理" }[tab];
}

export default App;
