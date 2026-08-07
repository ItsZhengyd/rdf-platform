import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen } from "@testing-library/react";
import { MemoryRouter } from "react-router";
import { afterEach, describe, expect, it, vi } from "vitest";
import App from "./App";
import { api, type Project } from "./api";

const project: Project = {
  id: "project-1",
  uri: "urn:rdf-platform:workspace:default:project:project-1",
  name: "仓储交付项目",
  description: "验证项目执行信息架构",
  deadline: "2026-10-31",
  status: "ACTIVE",
};

function mockWorkspaceApi() {
  vi.spyOn(api, "projects").mockResolvedValue([project]);
  vi.spyOn(api, "people").mockResolvedValue([]);
  vi.spyOn(api, "tasks").mockResolvedValue([]);
  vi.spyOn(api, "myWork").mockResolvedValue([]);
}

function renderApp(path: string) {
  const client = new QueryClient({
    defaultOptions: {
      queries: { retry: false },
      mutations: { retry: false },
    },
  });

  render(
    <QueryClientProvider client={client}>
      <MemoryRouter initialEntries={[path]}>
        <App />
      </MemoryRouter>
    </QueryClientProvider>,
  );
}

afterEach(() => {
  vi.restoreAllMocks();
});

describe("App information architecture", () => {
  it("opens project execution directly on the operational workflow", async () => {
    mockWorkspaceApi();
    renderApp(`/projects/${project.id}/workflow`);

    expect(await screen.findByRole("heading", { level: 1, name: "项目执行" })).not.toBeNull();
    expect(screen.getByRole("button", { name: "项目执行" })).not.toBeNull();
    expect(await screen.findByText("材料接入")).not.toBeNull();
    expect(screen.getByRole("main").querySelector(":scope > section")?.className).toBe("flow-stepper");
    expect(screen.queryByText("VERTICAL SLICE 01")).toBeNull();
    expect(screen.queryByText("让每一个个人时间块，都能追溯到项目材料。")).toBeNull();
    expect(screen.queryByText("闭环成熟度")).toBeNull();
  });

  it("uses project language in the empty personal work state", async () => {
    mockWorkspaceApi();
    renderApp(`/projects/${project.id}/my-work`);

    expect(await screen.findByText("暂无正式时间块")).not.toBeNull();
    expect(screen.getByText("应用项目计划后，个人承诺会出现在这里。")).not.toBeNull();
    expect(screen.queryByText("完成纵向闭环并应用计划后，个人承诺会出现在这里。")).toBeNull();
  });
});
