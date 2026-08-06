import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it, vi } from "vitest";
import type { Project } from "./api";
import ProjectCenter from "./ProjectCenter";

const project: Project = {
  id: "project-1",
  uri: "urn:rdf-platform:workspace:default:project:project-1",
  name: "FDE 纵向闭环示例项目",
  description: "验证材料识别与排程审批",
  deadline: "2026-09-03",
  status: "ACTIVE",
};

function renderProjectCenter(projects: Project[], loading = false) {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false }, mutations: { retry: false } } });
  const onOpen = vi.fn();
  render(
    <QueryClientProvider client={client}>
      <ProjectCenter loading={loading} onOpen={onOpen} projects={projects} />
    </QueryClientProvider>,
  );
  return { onOpen };
}

describe("ProjectCenter", () => {
  it("keeps the project list visible and opens the create dialog from the primary action", async () => {
    const user = userEvent.setup();
    const { onOpen } = renderProjectCenter([project]);

    expect(screen.getByText(project.name)).not.toBeNull();
    expect(screen.queryByRole("dialog")).toBeNull();
    await user.click(screen.getByRole("button", { name: "创建项目" }));
    expect(screen.getByRole("dialog", { name: "创建项目" })).not.toBeNull();

    await user.click(screen.getByRole("button", { name: "取消" }));
    await user.click(screen.getByRole("button", { name: /进入项目/ }));
    expect(onOpen).toHaveBeenCalledWith(project);
  });

  it("shows an intentional empty state without opening the dialog automatically", async () => {
    const user = userEvent.setup();
    renderProjectCenter([]);

    expect(screen.getByText("还没有项目")).not.toBeNull();
    expect(screen.queryByRole("dialog")).toBeNull();
    expect(screen.queryByRole("button", { name: "创建项目" })).toBeNull();

    await user.click(screen.getByRole("button", { name: "创建第一个项目" }));
    expect(screen.getByRole("dialog", { name: "创建项目" })).not.toBeNull();
  });

  it("does not show creation affordances before project loading finishes", () => {
    renderProjectCenter([], true);

    expect(screen.getByText("正在读取项目…")).not.toBeNull();
    expect(screen.queryByText("还没有项目")).toBeNull();
    expect(screen.queryByRole("button", { name: /创建/ })).toBeNull();
  });
});
