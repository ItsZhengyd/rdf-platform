import { lazy, Suspense, useMemo, useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { Boxes, FileSearch, GitBranch, LoaderCircle, Network, ShieldAlert } from "lucide-react";
import { api } from "./api";

const OntologyGraph = lazy(() => import("./OntologyGraph"));
type Mode = "evidence" | "local" | "expert";

export default function GovernanceExplorer({
  projectId,
  canUseExpert,
}: {
  projectId: string;
  canUseExpert: boolean;
}) {
  const [mode, setMode] = useState<Mode>("evidence");
  const [includeTimeBlocks, setIncludeTimeBlocks] = useState(false);
  const [type, setType] = useState("");
  const [focusUri, setFocusUri] = useState("");
  const project = useQuery({ queryKey: ["project", projectId], queryFn: () => api.project(projectId) });
  const effectiveFocus = focusUri || (mode === "local" ? project.data?.uri ?? "" : "");
  const options = useMemo(() => new URLSearchParams({
    depth: mode === "expert" ? "2" : "1",
    limit: mode === "expert" ? "180" : "60",
    includeTimeBlocks: String(includeTimeBlocks),
    ...(type ? { types: type } : {}),
    ...(effectiveFocus ? { focusUri: effectiveFocus } : {}),
    ...(mode === "expert" ? { scope: "workspace" } : {}),
  }).toString(), [mode, includeTimeBlocks, type, effectiveFocus]);
  const summary = useQuery({ queryKey: ["governance-summary", projectId], queryFn: () => api.projectSummary(projectId) });
  const graph = useQuery({
    queryKey: ["governance-graph", projectId, mode, options],
    queryFn: () => mode === "expert" ? api.expertGraph(options) : api.graph(projectId, options),
    enabled: mode !== "evidence",
  });

  return (
    <section className="page-stack">
      <div className="page-intro">
        <span className="section-kicker">SEMANTIC GOVERNANCE</span>
        <h2>先看项目事实，再按问题展开局部关系。</h2>
        <p>默认视图按材料、任务、人员与计划组织证据；局部图用于解释单个对象，全局图保留给治理专家。</p>
      </div>
      <div className="governance-tabs">
        <button className={mode === "evidence" ? "active" : ""} onClick={() => setMode("evidence")}><FileSearch size={15} />项目证据</button>
        <button className={mode === "local" ? "active" : ""} onClick={() => setMode("local")}><GitBranch size={15} />局部关系</button>
        {canUseExpert && <button className={mode === "expert" ? "active" : ""} onClick={() => setMode("expert")}><Network size={15} />全局专家模式</button>}
      </div>
      {mode === "evidence" ? (
        summary.isLoading ? <Loading /> : summary.error ? <ErrorState text={summary.error.message} /> : summary.data && (
          <>
            <div className="metric-grid governance-metrics">
              {Object.entries(summary.data.counts).map(([key, value]) => <div className="metric-card" key={key}><Boxes size={17} /><span>{factLabel(key)}</span><strong>{value}</strong></div>)}
            </div>
            {!summary.data.projection.fusekiAvailable && <div className="degraded-banner"><ShieldAlert size={18} /><div><strong>语义投影暂不可用</strong><span>项目业务事实仍由 PostgreSQL 正常提供；关系图恢复后会自动追平。</span></div></div>}
            <section className="panel">
              <div className="panel-header"><div className="panel-title-icon"><FileSearch size={18} /></div><div><span>FACTS BY SOURCE</span><h2>最近项目证据</h2></div><div className="panel-action"><span className="policy-note">投影 {summary.data.projection.status}</span></div></div>
              <div className="evidence-list">{summary.data.recentEvidence.length === 0 ? <p className="inline-help">当前项目还没有材料或正式任务。</p> : summary.data.recentEvidence.map((item) => <article key={item.uri}><span>{item.type}</span><strong>{item.label}</strong><em>{item.status}</em><small>{new Date(item.createdAt).toLocaleString("zh-CN")}</small></article>)}</div>
            </section>
          </>
        )
      ) : (
        <section className="panel graph-panel">
          <div className="graph-toolbar">
            <select value={type} onChange={(event) => setType(event.target.value)}><option value="">全部事实类型</option><option value="Artifact,TaskCandidate,Task">材料与任务</option><option value="Person,Capability,CapabilityClaim">人员与能力</option><option value="SchedulePlan">排程计划</option></select>
            <label><input type="checkbox" checked={includeTimeBlocks} onChange={(event) => setIncludeTimeBlocks(event.target.checked)} />显示时间块</label>
            {focusUri && <button className="ghost-button" onClick={() => setFocusUri("")}>清除焦点</button>}
            <span className="policy-note">{graph.data?.nodes.length ?? 0} nodes · {graph.data?.edges.length ?? 0} edges</span>
          </div>
          {graph.isLoading ? <Loading /> : graph.error ? <ErrorState text={graph.error.message} /> : graph.data && !graph.data.available ? <ErrorState text={graph.data.warning || "语义投影不可用"} /> : graph.data && (
            <div className="graph-explorer"><Suspense fallback={<Loading />}><OntologyGraph graph={graph.data} focusUri={effectiveFocus} onSelect={setFocusUri} /></Suspense><aside><span className="section-kicker">VISIBLE OBJECTS</span>{graph.data.nodes.slice(0, 20).map((node) => <button key={node.id} className={effectiveFocus === node.uri ? "active" : ""} onClick={() => setFocusUri(node.uri)}><small>{node.type}</small><strong>{node.label}</strong></button>)}</aside></div>
          )}
        </section>
      )}
    </section>
  );
}

function factLabel(key: string) { return ({ artifacts: "项目材料", candidates: "候选任务", tasks: "正式任务", plans: "排程计划", members: "项目成员" } as Record<string,string>)[key] ?? key; }
function Loading() { return <div className="loading"><LoaderCircle className="spin" size={20} />正在读取治理投影…</div>; }
function ErrorState({ text }: { text: string }) { return <div className="empty-state"><Network size={26} /><strong>关系视图暂不可用</strong><p>{text}</p></div>; }
