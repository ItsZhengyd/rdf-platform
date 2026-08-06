import { useState } from "react";
import { ArrowRight, Boxes, CalendarDays, FolderPlus, LoaderCircle, Plus } from "lucide-react";
import type { Project } from "./api";
import ProjectCreateDialog from "./ProjectCreateDialog";

export default function ProjectCenter({
  projects,
  loading,
  onOpen,
}: {
  projects: Project[];
  loading: boolean;
  onOpen: (project: Project) => void;
}) {
  const [creating, setCreating] = useState(false);

  return (
    <section className="page-stack">
      <div className="project-center-head">
        <div className="page-intro">
          <span className="section-kicker">PROJECT CONTEXT</span>
          <h2>选择项目，开始执行闭环。</h2>
          <p>材料、任务、人员责任、排程和语义投影都归属于明确项目。</p>
        </div>
        {!loading && projects.length > 0 && (
          <button className="primary-button project-create-trigger" onClick={() => setCreating(true)}>
            <Plus size={16} />创建项目
          </button>
        )}
      </div>

      {loading ? (
        <div className="loading"><LoaderCircle className="spin" size={20} />正在读取项目…</div>
      ) : projects.length === 0 ? (
        <section className="project-empty-state">
          <div className="project-empty-icon"><FolderPlus size={25} /></div>
          <h3>还没有项目</h3>
          <p>创建第一个项目后，即可上传材料、确认任务并生成排程。</p>
          <button className="primary-button" onClick={() => setCreating(true)}>
            <Plus size={16} />创建第一个项目
          </button>
        </section>
      ) : (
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

      <ProjectCreateDialog
        onClose={() => setCreating(false)}
        onCreated={onOpen}
        open={creating}
      />
    </section>
  );
}
