import { useState } from "react";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import { ArrowRight, Boxes, CalendarDays, LoaderCircle, Plus } from "lucide-react";
import { api, type Project } from "./api";

export default function ProjectCenter({
  projects,
  loading,
  onOpen,
}: {
  projects: Project[];
  loading: boolean;
  onOpen: (project: Project) => void;
}) {
  const queryClient = useQueryClient();
  const [creating, setCreating] = useState(projects.length === 0);
  const [name, setName] = useState("");
  const [description, setDescription] = useState("");
  const [deadline, setDeadline] = useState("");
  const [error, setError] = useState<string | null>(null);
  const create = useMutation({
    mutationFn: () => api.createProject({ name, description, deadline: deadline || undefined }),
    onSuccess: async (project) => {
      await queryClient.invalidateQueries({ queryKey: ["projects"] });
      setCreating(false);
      onOpen(project);
    },
    onError: (cause: Error) => setError(cause.message),
  });

  return (
    <section className="page-stack">
      <div className="project-center-head">
        <div className="page-intro">
          <span className="section-kicker">PROJECT CONTEXT</span>
          <h2>先确定项目，再接入材料与执行事实。</h2>
          <p>项目是材料、任务、人员责任、排程和语义投影的共同边界。上传入口只在已选项目中开放。</p>
        </div>
        <button className="primary-button" onClick={() => setCreating(true)}>
          <Plus size={16} />创建项目
        </button>
      </div>

      {creating && (
        <section className="panel project-create-panel">
          <div>
            <span className="section-kicker">NEW PROJECT</span>
            <h3>{projects.length === 0 ? "创建第一个项目以继续" : "创建项目"}</h3>
          </div>
          <label>项目名称<input value={name} onChange={(event) => setName(event.target.value)} placeholder="例如：客户交付平台一期" /></label>
          <label>目标与范围<textarea value={description} onChange={(event) => setDescription(event.target.value)} placeholder="说明项目目标、边界与主要交付物" /></label>
          <label>计划截止<input type="date" value={deadline} onChange={(event) => setDeadline(event.target.value)} /></label>
          {error && <p className="form-error">{error}</p>}
          <div className="form-actions">
            {projects.length > 0 && <button className="ghost-button" onClick={() => setCreating(false)}>取消</button>}
            <button className="primary-button" disabled={!name.trim() || create.isPending} onClick={() => create.mutate()}>
              {create.isPending && <LoaderCircle className="spin" size={15} />}创建并进入
            </button>
          </div>
        </section>
      )}

      {loading ? (
        <div className="loading"><LoaderCircle className="spin" size={20} />正在读取项目…</div>
      ) : projects.length === 0 && !creating ? null : (
        <div className="project-grid">
          {projects.map((project) => (
            <article className="project-card" key={project.id}>
              <div className="project-card-icon"><Boxes size={20} /></div>
              <span className="status-badge status-active">{project.status}</span>
              <h3>{project.name}</h3>
              <p>{project.description || "尚未填写项目说明"}</p>
              <div className="project-card-meta"><CalendarDays size={14} />{project.deadline || "未设置截止日期"}</div>
              <button className="ghost-button" onClick={() => onOpen(project)}>进入项目<ArrowRight size={14} /></button>
            </article>
          ))}
        </div>
      )}
    </section>
  );
}
