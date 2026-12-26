// ADR 0048 R27: Vandaag and Verloop left open over midnight read again, quietly (the page never goes back to loading, so what is open
// stays open), when the tab becomes visible on a new local day; the focus that comes with it reads nothing more.
import { act, render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { openToday } from "../ui/openToday";
import { TodayView } from "@/components/status/TodayView";
import { VerloopView } from "@/components/status/VerloopView";
import { setActiveLang } from "@/lib/i18n";
import * as f from "../fixtures/status";

vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), push: vi.fn() }),
  usePathname: () => "/",
  useSearchParams: () => new URLSearchParams(),
}));

const json = (b: unknown, status = 200) => new Response(JSON.stringify(b), { status, headers: { "content-type": "application/json" } });

function serve() {
  const fn = vi.fn((path: string) => {
    if (path === "/api/status") return Promise.resolve(json(f.morning));
    if (path === "/api/home") return Promise.resolve(json(f.homeFor(f.morning)));
    if (path.startsWith("/api/history")) return Promise.resolve(json({ from: f.DATE, to: f.DATE, days: [], bands: {} }));
    return Promise.resolve(json({ code: "NOT_MOCKED" }, 404));
  });
  vi.stubGlobal("fetch", fn);
  return fn;
}
const reads = (fn: ReturnType<typeof serve>, path: string) => fn.mock.calls.filter((c) => c[0] === path).length;
const ready = () => waitFor(() => expect(screen.getByRole("heading", { level: 1 })).toBeInTheDocument());
const newDay = async () => {
  vi.setSystemTime(new Date(2026, 10, 23, 0, 5, 0)); // the morning fixture is 2026-11-22
  await act(async () => void document.dispatchEvent(new Event("visibilitychange")));
  await act(async () => void window.dispatchEvent(new Event("focus")));
};

beforeEach(() => {
  setActiveLang("nl");
  openToday();
  Object.defineProperty(document, "visibilityState", { configurable: true, get: () => "visible" });
  vi.useFakeTimers({ toFake: ["Date"], now: new Date(2026, 10, 22, 23, 59, 50) });
});
afterEach(() => {
  vi.unstubAllGlobals();
  vi.useRealTimers();
  localStorage.clear();
});

describe("pages left open over midnight (R27)", () => {
  it("Vandaag reads its status, home and Eten again once, without a loading state", async () => {
    const fn = serve();
    render(<TodayView />);
    await ready();
    const before = { status: reads(fn, "/api/status"), home: reads(fn, "/api/home"), food: reads(fn, "/api/food"), week: reads(fn, "/api/week") };
    await newDay();
    await waitFor(() => expect(reads(fn, "/api/status")).toBe(before.status + 1));
    expect(reads(fn, "/api/home")).toBe(before.home + 1);
    expect(reads(fn, "/api/food")).toBe(before.food + 1);
    expect(reads(fn, "/api/week")).toBe(before.week + 1); // the plan's "today"
    expect(screen.getByRole("heading", { level: 1 })).toBeInTheDocument(); // never back to loading
  });

  it("Verloop: an older quiet read that lands after a newer one never replaces it (deferred answers out of order)", async () => {
    const held: ((r: Response) => void)[] = [];
    let statusCalls = 0;
    vi.stubGlobal(
      "fetch",
      vi.fn((path: string) => {
        if (path !== "/api/status") return Promise.resolve(json({ code: "NOT_MOCKED" }, 404));
        statusCalls++;
        if (statusCalls === 1) return Promise.resolve(json(f.morning)); // the first read
        if (statusCalls === 2) return new Promise<Response>((res) => held.push(res)); // the first day change: slow
        return Promise.resolve(json(f.morning)); // the second day change: quick
      }),
    );
    const { container } = render(<VerloopView />);
    await ready();
    const synced = () => container.querySelector(".v4-sync span")?.textContent;
    const before = synced();
    await newDay();
    vi.setSystemTime(new Date(2026, 10, 24, 0, 5, 0));
    await act(async () => void document.dispatchEvent(new Event("visibilitychange")));
    expect(statusCalls).toBe(3);
    await act(async () => held[0](json(f.nightPending))); // the slow, older answer lands last
    expect(synced()).toBe(before);
  });

  it("Verloop reads its status again once", async () => {
    const fn = serve();
    render(<VerloopView />);
    await ready();
    const before = reads(fn, "/api/status");
    await newDay();
    await waitFor(() => expect(reads(fn, "/api/status")).toBe(before + 1));
    expect(screen.getByRole("heading", { level: 1 })).toBeInTheDocument();
  });
});
