import { useMemo, useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Check, Edit3, LoaderCircle, Plus, ShieldCheck, X } from "lucide-react";
import { ACTOR_ID, api, type Person } from "./api";

export default function TeamCapability({ people, canApprove }: { people: Person[]; canApprove: boolean }) {
  const queryClient = useQueryClient();
  const [selectedId, setSelectedId] = useState<string | null>(null);
  const [reviewOpen, setReviewOpen] = useState(false);
  const [termUri, setTermUri] = useState("");
  const [level, setLevel] = useState(3);
  const [capacity, setCapacity] = useState("");
  const [proposal, setProposal] = useState({ code: "", label: "", definition: "" });
  const [notice, setNotice] = useState<string | null>(null);
  const selected = people.find((person) => person.id === selectedId) ?? null;
  const terms = useQuery({ queryKey: ["capability-terms"], queryFn: () => api.capabilityTerms() });
  const claims = useQuery({
    queryKey: ["capability-claims", selectedId],
    queryFn: () => api.capabilityClaims(selectedId!),
    enabled: Boolean(selectedId),
  });
  const profileChanges = useQuery({
    queryKey: ["profile-changes", selectedId],
    queryFn: () => api.profileChanges(selectedId!),
    enabled: Boolean(selectedId),
  });
  const reviews = useQuery({
    queryKey: ["capability-reviews"],
    queryFn: api.reviewQueue,
    enabled: reviewOpen,
  });
  const pendingReviewCount = useMemo(() => {
    if (!reviews.data) return 0;
    return reviews.data.capabilityClaims.length + reviews.data.profileChanges.length + reviews.data.termProposals.length;
  }, [reviews.data]);

  const refresh = async () => {
    await Promise.all([
      queryClient.invalidateQueries({ queryKey: ["people"] }),
      queryClient.invalidateQueries({ queryKey: ["capability-claims"] }),
      queryClient.invalidateQueries({ queryKey: ["profile-changes"] }),
      queryClient.invalidateQueries({ queryKey: ["capability-reviews"] }),
      queryClient.invalidateQueries({ queryKey: ["capability-terms"] }),
    ]);
  };
  const claim = useMutation({
    mutationFn: () => api.submitCapabilityClaim(selectedId!, { capabilityUri: termUri, level, reason: "本人维护能力档案" }),
    onSuccess: async () => { setNotice("能力变更已提交，等待工作空间资源负责人确认。"); await refresh(); },
    onError: (error: Error) => setNotice(error.message),
  });
  const capacityChange = useMutation({
    mutationFn: () => api.submitCapacity(selectedId!, { value: Number(capacity), reason: "本人更新每日可用容量" }),
    onSuccess: async () => { setNotice("容量变更已提交确认。"); setCapacity(""); await refresh(); },
    onError: (error: Error) => setNotice(error.message),
  });
  const propose = useMutation({
    mutationFn: () => api.proposeCapabilityTerm(proposal),
    onSuccess: async () => { setNotice("新增词条提案已进入治理队列。"); setProposal({ code: "", label: "", definition: "" }); await refresh(); },
    onError: (error: Error) => setNotice(error.message),
  });
  const decide = useMutation({
    mutationFn: async (input: { kind: "claim" | "profile" | "term"; id: string; version: number; approved: boolean }) => {
      if (input.kind === "claim") await api.decideClaim(input.id, input.version, input.approved);
      else if (input.kind === "profile") await api.decideProfileChange(input.id, input.version, input.approved);
      else await api.decideTermProposal(input.id, input.version, input.approved);
    },
    onSuccess: refresh,
    onError: (error: Error) => setNotice(error.message),
  });

  return (
    <section className="page-stack">
      <div className="project-center-head">
        <div className="page-intro">
          <span className="section-kicker">CAPABILITY NETWORK</span>
          <h2>本人维护事实，负责人确认后才参与匹配。</h2>
          <p>能力来自受控词表；找不到的能力通过新增提案进入治理。岗位只表达责任，不作为任务匹配的硬限制。</p>
        </div>
        {canApprove && <button className="ghost-button" onClick={() => setReviewOpen(true)}><ShieldCheck size={16} />治理确认队列</button>}
      </div>
      {notice && <div className="notice"><Check size={16} />{notice}<button onClick={() => setNotice(null)}>×</button></div>}
      <div className="people-grid">
        {people.map((person) => (
          <article className="person-card" key={person.id}>
            <div className="person-card-head">
              <div className="person-avatar large">{person.name.slice(-1)}</div>
              <div><strong>{person.name}</strong><span>{person.title}</span></div>
              <em>{person.dailyCapacity}h/日</em>
            </div>
            <div className="capability-bars">
              {person.capabilities.map((item) => (
                <div key={item.uri}>
                  <span>{item.label}</span><div><i style={{ width: `${item.level * 20}%` }} /></div><strong>L{item.level}</strong>
                </div>
              ))}
            </div>
            <div className="person-card-actions">
              {person.pendingReviewCount > 0 && <span>{person.pendingReviewCount} 项待确认</span>}
              <button className="ghost-button" disabled={person.id !== ACTOR_ID} onClick={() => setSelectedId(person.id)}>
                <Edit3 size={13} />{person.id === ACTOR_ID ? "维护我的档案" : "本人维护"}
              </button>
            </div>
          </article>
        ))}
      </div>

      {selected && (
        <div className="drawer-backdrop" onMouseDown={() => setSelectedId(null)}>
          <aside className="side-drawer" onMouseDown={(event) => event.stopPropagation()}>
            <div className="drawer-head"><div><span className="section-kicker">SELF MAINTENANCE</span><h2>{selected.name}的能力档案</h2></div><button onClick={() => setSelectedId(null)}><X size={20} /></button></div>
            <section className="drawer-section">
              <h3>受控词表能力</h3>
              <div className="form-grid">
                <label>能力<select value={termUri} onChange={(event) => setTermUri(event.target.value)}><option value="">请选择能力</option>{terms.data?.map((term) => <option key={term.uri} value={term.uri}>{term.label}</option>)}</select></label>
                <label>等级<select value={level} onChange={(event) => setLevel(Number(event.target.value))}>{[1,2,3,4,5].map((value) => <option key={value} value={value}>L{value}</option>)}</select></label>
              </div>
              <button className="primary-button" disabled={!termUri || claim.isPending} onClick={() => claim.mutate()}>{claim.isPending && <LoaderCircle className="spin" size={14} />}提交能力变更</button>
              <div className="pending-list">{claims.data?.filter((item) => item.status === "PENDING_REVIEW").map((item) => <span key={item.id}>{item.capabilityLabel} L{item.level} · 等待确认</span>)}</div>
            </section>
            <section className="drawer-section">
              <h3>每日可用容量</h3>
              <div className="inline-form"><input type="number" min="0.5" max="24" step="0.5" value={capacity} onChange={(event) => setCapacity(event.target.value)} placeholder={`${selected.dailyCapacity}`} /><button className="primary-button" disabled={!capacity || capacityChange.isPending} onClick={() => capacityChange.mutate()}>提交确认</button></div>
              {profileChanges.data?.filter((item) => item.status === "PENDING_REVIEW").map((item) => <p className="inline-help" key={item.id}>{item.previousValue}h → {item.proposedValue}h，等待确认</p>)}
            </section>
            <section className="drawer-section">
              <h3>词表中没有？提交新增提案</h3>
              <label>英文编码<input value={proposal.code} onChange={(event) => setProposal({ ...proposal, code: event.target.value })} placeholder="data-modeling" /></label>
              <label>显示名称<input value={proposal.label} onChange={(event) => setProposal({ ...proposal, label: event.target.value })} placeholder="数据建模" /></label>
              <label>定义<textarea value={proposal.definition} onChange={(event) => setProposal({ ...proposal, definition: event.target.value })} /></label>
              <button className="ghost-button" disabled={!proposal.code || !proposal.label || propose.isPending} onClick={() => propose.mutate()}><Plus size={14} />提交词条提案</button>
            </section>
          </aside>
        </div>
      )}

      {reviewOpen && (
        <div className="drawer-backdrop" onMouseDown={() => setReviewOpen(false)}>
          <aside className="side-drawer review-drawer" onMouseDown={(event) => event.stopPropagation()}>
            <div className="drawer-head"><div><span className="section-kicker">RESOURCE APPROVER</span><h2>治理确认队列</h2></div><button onClick={() => setReviewOpen(false)}><X size={20} /></button></div>
            {reviews.isLoading ? <div className="loading"><LoaderCircle className="spin" />读取待办…</div> : pendingReviewCount === 0 ? <p className="inline-help">当前没有待确认事项。</p> : (
              <div className="review-list">
                {reviews.data?.capabilityClaims.map((item) => <ReviewItem key={item.id} title={`${item.personName} · ${item.capabilityLabel} L${item.level}`} kind="能力声明" pending={decide.isPending} onDecision={(approved) => decide.mutate({ kind: "claim", id: item.id, version: item.version, approved })} />)}
                {reviews.data?.profileChanges.map((item) => <ReviewItem key={item.id} title={`${item.personName} · ${item.previousValue}h → ${item.proposedValue}h`} kind="每日容量" pending={decide.isPending} onDecision={(approved) => decide.mutate({ kind: "profile", id: item.id, version: item.version, approved })} />)}
                {reviews.data?.termProposals.map((item) => <ReviewItem key={item.id} title={`${item.proposedLabel} (${item.proposedCode})`} kind={`词条提案 · ${item.status}`} pending={decide.isPending || item.status !== "PENDING_REVIEW"} onDecision={(approved) => decide.mutate({ kind: "term", id: item.id, version: item.version, approved })} />)}
              </div>
            )}
          </aside>
        </div>
      )}
    </section>
  );
}

function ReviewItem({ title, kind, pending, onDecision }: { title: string; kind: string; pending: boolean; onDecision: (approved: boolean) => void }) {
  return <article className="review-item"><span>{kind}</span><strong>{title}</strong><div><button className="ghost-button danger" disabled={pending} onClick={() => onDecision(false)}>拒绝</button><button className="primary-button" disabled={pending} onClick={() => onDecision(true)}>确认</button></div></article>;
}
