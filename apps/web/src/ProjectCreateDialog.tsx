import { useCallback, useEffect, useRef, useState, type FormEvent, type KeyboardEvent } from "react";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import { AlertCircle, LoaderCircle, X } from "lucide-react";
import { api, type Project } from "./api";

type ProjectCreateDialogProps = {
  open: boolean;
  onClose: () => void;
  onCreated: (project: Project) => void;
};

const focusableSelector = [
  "button:not([disabled])",
  "input:not([disabled])",
  "textarea:not([disabled])",
  "[href]",
  '[tabindex]:not([tabindex="-1"])',
].join(",");

export default function ProjectCreateDialog({ open, onClose, onCreated }: ProjectCreateDialogProps) {
  const queryClient = useQueryClient();
  const dialogRef = useRef<HTMLElement>(null);
  const nameRef = useRef<HTMLInputElement>(null);
  const pendingRef = useRef(false);
  const onCloseRef = useRef(onClose);
  const [name, setName] = useState("");
  const [description, setDescription] = useState("");
  const [deadline, setDeadline] = useState("");
  const [error, setError] = useState<string | null>(null);

  const create = useMutation({
    mutationFn: (input: { name: string; description: string; deadline?: string }) => api.createProject(input),
  });

  const resetForm = useCallback(() => {
    setName("");
    setDescription("");
    setDeadline("");
    setError(null);
  }, []);

  useEffect(() => {
    pendingRef.current = create.isPending;
  }, [create.isPending]);

  useEffect(() => {
    onCloseRef.current = onClose;
  }, [onClose]);

  const requestClose = () => {
    if (pendingRef.current) return;
    resetForm();
    onClose();
  };

  useEffect(() => {
    if (!open) return;

    const previouslyFocused = document.activeElement instanceof HTMLElement ? document.activeElement : null;
    const previousOverflow = document.body.style.overflow;
    const focusTimer = window.setTimeout(() => nameRef.current?.focus(), 0);

    document.body.style.overflow = "hidden";

    const handleDocumentKeyDown = (event: globalThis.KeyboardEvent) => {
      if (event.key === "Escape") {
        if (!pendingRef.current) {
          resetForm();
          onCloseRef.current();
        }
        return;
      }

      if (event.key !== "Tab") return;
      const dialog = dialogRef.current;
      if (!dialog) return;
      const focusable = Array.from(dialog.querySelectorAll<HTMLElement>(focusableSelector));
      if (focusable.length === 0) return;

      const first = focusable[0];
      const last = focusable[focusable.length - 1];
      const active = document.activeElement;

      if (event.shiftKey && (active === first || !dialog.contains(active))) {
        event.preventDefault();
        last.focus();
      } else if (!event.shiftKey && active === last) {
        event.preventDefault();
        first.focus();
      }
    };

    document.addEventListener("keydown", handleDocumentKeyDown);
    return () => {
      window.clearTimeout(focusTimer);
      document.removeEventListener("keydown", handleDocumentKeyDown);
      document.body.style.overflow = previousOverflow;
      previouslyFocused?.focus();
    };
  }, [open, resetForm]);

  const handleDescriptionKeyDown = (event: KeyboardEvent<HTMLTextAreaElement>) => {
    if (event.key === "Enter") event.stopPropagation();
  };

  const handleSubmit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    const trimmedName = name.trim();
    if (!trimmedName || create.isPending) return;

    setError(null);
    try {
      const project = await create.mutateAsync({
        name: trimmedName,
        description: description.trim(),
        deadline: deadline || undefined,
      });
      await queryClient.invalidateQueries({ queryKey: ["projects"] });
      resetForm();
      onClose();
      onCreated(project);
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : "项目创建失败，请稍后重试");
    }
  };

  if (!open) return null;

  return (
    <div
      className="project-dialog-backdrop"
      onMouseDown={(event) => {
        if (event.target === event.currentTarget) requestClose();
      }}
    >
      <section
        aria-describedby="project-create-description"
        aria-labelledby="project-create-title"
        aria-modal="true"
        className="project-create-dialog"
        ref={dialogRef}
        role="dialog"
      >
        <header className="project-dialog-head">
          <div>
            <span className="section-kicker">NEW PROJECT</span>
            <h2 id="project-create-title">创建项目</h2>
            <p id="project-create-description">创建后将直接进入项目工作台。</p>
          </div>
          <button
            aria-label="关闭创建项目弹窗"
            className="project-dialog-close"
            disabled={create.isPending}
            onClick={requestClose}
            type="button"
          >
            <X size={17} />
          </button>
        </header>

        <form onSubmit={handleSubmit}>
          <div className="project-dialog-body">
            <label htmlFor="project-name">
              <span>项目名称 <em>必填</em></span>
              <input
                autoComplete="off"
                disabled={create.isPending}
                id="project-name"
                onChange={(event) => setName(event.target.value)}
                placeholder="例如：客户交付平台一期"
                ref={nameRef}
                value={name}
              />
            </label>

            <label htmlFor="project-description">
              <span>目标与范围 <em>选填</em></span>
              <textarea
                disabled={create.isPending}
                id="project-description"
                onChange={(event) => setDescription(event.target.value)}
                onKeyDown={handleDescriptionKeyDown}
                placeholder="说明项目目标、边界与主要交付物"
                value={description}
              />
            </label>

            <label htmlFor="project-deadline">
              <span>计划截止 <em>选填</em></span>
              <input
                disabled={create.isPending}
                id="project-deadline"
                onChange={(event) => setDeadline(event.target.value)}
                type="date"
                value={deadline}
              />
            </label>

            {error && (
              <div className="project-dialog-error" role="alert">
                <AlertCircle size={16} />
                <span>{error}</span>
              </div>
            )}
          </div>

          <footer className="project-dialog-actions">
            <button className="ghost-button" disabled={create.isPending} onClick={requestClose} type="button">
              取消
            </button>
            <button className="primary-button" disabled={!name.trim() || create.isPending} type="submit">
              {create.isPending && <LoaderCircle aria-hidden="true" className="spin" size={15} />}
              {create.isPending ? "正在创建…" : "创建并进入"}
            </button>
          </footer>
        </form>
      </section>
    </div>
  );
}
