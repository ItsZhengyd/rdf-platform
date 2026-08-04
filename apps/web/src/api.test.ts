import { afterEach, describe, expect, it, vi } from "vitest";

import { ACTOR_ID, api } from "./api";

describe("API client", () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it("adds the development actor header", async () => {
    const fetchMock = vi.fn().mockResolvedValue(
      new Response(JSON.stringify([]), {
        status: 200,
        headers: { "Content-Type": "application/json" },
      }),
    );
    vi.stubGlobal("fetch", fetchMock);

    await api.projects();

    expect(fetchMock).toHaveBeenCalledWith(
      "/api/projects",
      expect.objectContaining({
        headers: expect.objectContaining({ "X-Actor-Id": ACTOR_ID }),
      }),
    );
  });

  it("surfaces RFC 9457 problem details", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn().mockResolvedValue(
        new Response(JSON.stringify({ detail: "候选任务不存在" }), {
          status: 404,
          headers: { "Content-Type": "application/problem+json" },
        }),
      ),
    );

    await expect(api.projects()).rejects.toThrow("候选任务不存在");
  });
});
