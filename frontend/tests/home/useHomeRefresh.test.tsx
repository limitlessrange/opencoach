import { act, renderHook, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { useHome } from "@/components/home/useHome";
import { announceRefresh } from "@/lib/refresh";
import * as f from "../fixtures/status";

afterEach(() => vi.unstubAllGlobals());

describe("useHome re-reads /api/home when a coach card changed the day (ADR 0025 refresh tokens)", () => {
  it.each(["body", "checkin", "today", "journal"])("on '%s'", async (token) => {
    const fetch = vi.fn(() => Promise.resolve(new Response(JSON.stringify(f.homeFor(f.morning)), { status: 200, headers: { "content-type": "application/json" } })));
    vi.stubGlobal("fetch", fetch);
    const { result } = renderHook(() => useHome());
    await waitFor(() => expect(result.current.state.kind).toBe("ready"));
    expect(fetch).toHaveBeenCalledTimes(1);
    act(() => announceRefresh([token]));
    await waitFor(() => expect(fetch).toHaveBeenCalledTimes(2));
  });

  it("not on an unrelated token", async () => {
    const fetch = vi.fn(() => Promise.resolve(new Response(JSON.stringify(f.homeFor(f.morning)), { status: 200, headers: { "content-type": "application/json" } })));
    vi.stubGlobal("fetch", fetch);
    const { result } = renderHook(() => useHome());
    await waitFor(() => expect(result.current.state.kind).toBe("ready"));
    act(() => announceRefresh(["food"]));
    await new Promise((r) => setTimeout(r, 20));
    expect(fetch).toHaveBeenCalledTimes(1);
  });
});
