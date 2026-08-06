import { useState } from "react";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, describe, expect, it, vi } from "vitest";
import { api, type Project } from "./api";
import ProjectCreateDialog from "./ProjectCreateDialog";

const createdProject: Project = {
  id: "project-1",
  uri: "urn:rdf-platform:workspace:default:project:project-1",
  name: "客户交付平台一期",
  description: "完成纵向闭环",
  deadline: "2026-10-30",
  status: "ACTIVE",
};

function createQueryClient() {
  return new QueryClient({ defaultOptions: { queries: { retry: false }, mutations: { retry: false } } });
}

function renderHarness({
  initialOpen = true,
  onCreated = vi.fn(),
}: {
  initialOpen?: boolean;
  onCreated?: (project: Project) => void;
} = {}) {
  const queryClient = createQueryClient();

  function Harness() {
    const [open, setOpen] = useState(initialOpen);
    return (
      <>
        <button onClick={() => setOpen(true)} type="button">打开创建项目</button>
        <ProjectCreateDialog
          onClose={() => setOpen(false)}
          onCreated={onCreated}
          open={open}
        />
      </>
    );
  }

  render(
    <QueryClientProvider client={queryClient}>
      <Harness />
    </QueryClientProvider>,
  );

  return { queryClient, onCreated };
}

afterEach(() => {
  vi.restoreAllMocks();
});

describe("ProjectCreateDialog", () => {
  it("focuses the required project name when opened", async () => {
    renderHarness();

    const nameInput = screen.getByLabelText("项目名称 必填");
    await waitFor(() => expect(document.activeElement).toBe(nameInput));
    expect((screen.getByRole("button", { name: "创建并进入" }) as HTMLButtonElement).disabled).toBe(true);
  });

  it("clears form state when cancelled and reopened", async () => {
    const user = userEvent.setup();
    renderHarness();

    await user.type(screen.getByLabelText("项目名称 必填"), "临时项目");
    await user.type(screen.getByLabelText("目标与范围 选填"), "临时说明");
    await user.click(screen.getByRole("button", { name: "取消" }));

    expect(screen.queryByRole("dialog")).toBeNull();
    await user.click(screen.getByRole("button", { name: "打开创建项目" }));
    expect((screen.getByLabelText("项目名称 必填") as HTMLInputElement).value).toBe("");
    expect((screen.getByLabelText("目标与范围 选填") as HTMLTextAreaElement).value).toBe("");
  });

  it("closes with Escape or a backdrop click when idle", async () => {
    const user = userEvent.setup();
    const onClose = vi.fn();
    const { container } = render(
      <QueryClientProvider client={createQueryClient()}>
        <ProjectCreateDialog onClose={onClose} onCreated={vi.fn()} open />
      </QueryClientProvider>,
    );

    await user.keyboard("{Escape}");
    expect(onClose).toHaveBeenCalledTimes(1);

    const backdrop = container.querySelector<HTMLElement>(".project-dialog-backdrop");
    expect(backdrop).not.toBeNull();
    fireEvent.mouseDown(backdrop!);
    expect(onClose).toHaveBeenCalledTimes(2);
  });

  it("traps keyboard focus inside the dialog", async () => {
    const user = userEvent.setup();
    renderHarness();
    await user.type(screen.getByLabelText("项目名称 必填"), "有效项目");

    const closeButton = screen.getByRole("button", { name: "关闭创建项目弹窗" });
    const submitButton = screen.getByRole("button", { name: "创建并进入" });
    submitButton.focus();
    await user.tab();
    expect(document.activeElement).toBe(closeButton);

    closeButton.focus();
    await user.tab({ shift: true });
    expect(document.activeElement).toBe(submitButton);
  });

  it("keeps input and shows an alert when the API fails", async () => {
    const user = userEvent.setup();
    vi.spyOn(api, "createProject").mockRejectedValue(new Error("项目名称已存在"));
    renderHarness();

    const nameInput = screen.getByLabelText("项目名称 必填") as HTMLInputElement;
    await user.type(nameInput, "重复项目");
    await user.click(screen.getByRole("button", { name: "创建并进入" }));

    expect((await screen.findByRole("alert")).textContent).toContain("项目名称已存在");
    expect(nameInput.value).toBe("重复项目");
  });

  it("locks closing and duplicate submission while the request is pending", async () => {
    const user = userEvent.setup();
    let resolveProject: (project: Project) => void = () => undefined;
    const pending = new Promise<Project>((resolve) => {
      resolveProject = resolve;
    });
    const createProject = vi.spyOn(api, "createProject").mockReturnValue(pending);
    const onCreated = vi.fn();
    renderHarness({ onCreated });

    await user.type(screen.getByLabelText("项目名称 必填"), "待创建项目");
    await user.click(screen.getByRole("button", { name: "创建并进入" }));
    await waitFor(() => expect(createProject).toHaveBeenCalledTimes(1));

    expect((screen.getByRole("button", { name: "取消" }) as HTMLButtonElement).disabled).toBe(true);
    expect((screen.getByRole("button", { name: "关闭创建项目弹窗" }) as HTMLButtonElement).disabled).toBe(true);
    const dialog = screen.getByRole("dialog", { name: "创建项目" });
    await waitFor(() => expect(document.activeElement).toBe(dialog));
    await user.tab();
    expect(document.activeElement).toBe(dialog);
    await user.keyboard("{Escape}");
    expect(screen.queryByRole("dialog")).not.toBeNull();
    expect(createProject).toHaveBeenCalledTimes(1);

    resolveProject(createdProject);
    await waitFor(() => expect(onCreated).toHaveBeenCalledWith(createdProject));
  });

  it("keeps the operation locked until project query invalidation finishes", async () => {
    const user = userEvent.setup();
    const createProject = vi.spyOn(api, "createProject").mockResolvedValue(createdProject);
    const onCreated = vi.fn();
    const { queryClient } = renderHarness({ onCreated });
    let releaseInvalidation: () => void = () => undefined;
    const invalidation = new Promise<void>((resolve) => {
      releaseInvalidation = resolve;
    });
    const invalidate = vi.spyOn(queryClient, "invalidateQueries").mockReturnValue(invalidation);

    await user.type(screen.getByLabelText("项目名称 必填"), "刷新期间锁定");
    await user.click(screen.getByRole("button", { name: "创建并进入" }));
    await waitFor(() => expect(invalidate).toHaveBeenCalledWith({ queryKey: ["projects"] }));

    expect((screen.getByRole("button", { name: "正在创建…" }) as HTMLButtonElement).disabled).toBe(true);
    expect((screen.getByRole("button", { name: "取消" }) as HTMLButtonElement).disabled).toBe(true);
    const form = screen.getByRole("dialog", { name: "创建项目" }).querySelector("form");
    expect(form).not.toBeNull();
    fireEvent.submit(form!);
    await user.keyboard("{Escape}");
    expect(createProject).toHaveBeenCalledTimes(1);
    expect(onCreated).not.toHaveBeenCalled();
    expect(screen.queryByRole("dialog")).not.toBeNull();

    releaseInvalidation();
    await waitFor(() => expect(onCreated).toHaveBeenCalledWith(createdProject));
  });

  it("submits trimmed values, refreshes projects, and returns the created project", async () => {
    const user = userEvent.setup();
    const createProject = vi.spyOn(api, "createProject").mockResolvedValue(createdProject);
    const onCreated = vi.fn();
    const { queryClient } = renderHarness({ onCreated });
    const invalidate = vi.spyOn(queryClient, "invalidateQueries");

    await user.type(screen.getByLabelText("项目名称 必填"), "  客户交付平台一期  ");
    await user.type(screen.getByLabelText("目标与范围 选填"), "  完成纵向闭环  ");
    fireEvent.change(screen.getByLabelText("计划截止 选填"), { target: { value: "2026-10-30" } });
    await user.click(screen.getByRole("button", { name: "创建并进入" }));

    await waitFor(() => expect(onCreated).toHaveBeenCalledWith(createdProject));
    expect(createProject).toHaveBeenCalledWith({
      name: "客户交付平台一期",
      description: "完成纵向闭环",
      deadline: "2026-10-30",
    });
    expect(invalidate).toHaveBeenCalledWith({ queryKey: ["projects"] });
    expect(screen.queryByRole("dialog")).toBeNull();
  });
});
