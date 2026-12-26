// ADR 0048 R27 (#72, #86): a day page left open over midnight reads the server's today again: once when the tab becomes visible or
// gets the focus on a new local day, once at local midnight while it stays visible. A page on a chosen date keeps that date and only
// learns "today" again. A server in another zone makes no loop.
import { act, fireEvent, render, screen } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { DailyDashboard } from "@/components/dashboard/DailyDashboard";
import { dashboardOk } from "../fixtures/dashboard";
import { history, historyDays, isHistory } from "../fixtures/history";

const nav = vi.hoisted(() => ({ date: null as string | null }));
vi.mock("next/navigation", () => ({
  useRouter: () => ({ push: vi.fn() }),
  useSearchParams: () => new URLSearchParams(nav.date !== null ? `date=${nav.date}` : ""),
  usePathname: () => "/",
}));
vi.mock("next/headers", () => ({ cookies: async () => ({ get: () => ({ value: "en" }) }) }));

const json = (body: unknown) => new Response(JSON.stringify(body), { status: 200 });
const local = (day: number, h: number, m = 0, s = 0) => new Date(2026, 10, day, h, m, s); // local time, November 2026

/** Dashboard reads are answered by `serve(path)`; the history charts on the side; `reads` is what was asked of /api/dashboard. */
function stub(serve: (path: string) => unknown) {
  const reads: string[] = [];
  vi.stubGlobal(
    "fetch",
    vi.fn((path: string) => {
      if (isHistory(path)) return Promise.resolve(json(history(historyDays(path))));
      reads.push(path);
      return Promise.resolve(json(serve(path)));
    }),
  );
  return reads;
}
const visible = () => act(async () => void document.dispatchEvent(new Event("visibilitychange")));
const focus = () => act(async () => void window.dispatchEvent(new Event("focus")));
const heading = () => screen.getByRole("heading", { level: 1 }).querySelector(".dayLong")?.textContent;

beforeEach(() => {
  nav.date = null;
  Object.defineProperty(document, "visibilityState", { configurable: true, get: () => "visible" });
  vi.useFakeTimers();
  vi.setSystemTime(local(19, 23, 59, 50));
});
afterEach(() => vi.useRealTimers());

const open = async () => {
  render(<DailyDashboard />);
  await act(async () => void (await vi.advanceTimersByTimeAsync(0)));
};

describe("a day page left open over midnight", () => {
  it("no date: it reads once when the tab becomes visible on the new day, replaces the page without a loading state, and the focus that comes with it reads nothing more", async () => {
    let served = "2026-11-19";
    const reads = stub(() => ({ ...dashboardOk, date: served }));
    await open();
    expect(reads).toEqual(["/api/dashboard"]);
    expect(heading()).toBe("Thursday 19 November");
    served = "2026-11-20";
    vi.setSystemTime(local(20, 0, 5));
    await visible();
    expect(screen.queryByText(/Reading your sleep/)).toBeNull(); // quiet: nothing open is closed
    await focus();
    expect(reads).toEqual(["/api/dashboard", "/api/dashboard"]);
    expect(heading()).toBe("Friday 20 November");
  });

  it("at local midnight while it stays visible it reads once", async () => {
    let served = "2026-11-19";
    const reads = stub(() => ({ ...dashboardOk, date: served }));
    await open();
    served = "2026-11-20";
    await act(async () => void (await vi.advanceTimersByTimeAsync(11_000)));
    expect(reads).toHaveLength(2);
    expect(heading()).toBe("Friday 20 November");
    await act(async () => void (await vi.advanceTimersByTimeAsync(3 * 3600_000)));
    expect(reads).toHaveLength(2);
  });

  it("a chosen date keeps its date and its body; only its today is read again, and the next day opens", async () => {
    nav.date = "2026-11-19";
    // the no-date answer is another day with another score: it must not replace the page of the chosen date
    const reads = stub((p) => (p.includes("date=") ? dashboardOk : { ...dashboardOk, date: "2026-11-20", readiness: { ...dashboardOk.readiness, score: 55 } }));
    await open();
    expect(reads).toEqual(["/api/dashboard?date=2026-11-19"]);
    expect(screen.getByTestId("readiness-score")).toHaveTextContent("78");
    vi.setSystemTime(local(20, 0, 5));
    await visible();
    expect(reads).toEqual(["/api/dashboard?date=2026-11-19", "/api/dashboard"]);
    expect(heading()).toBe("Thursday 19 November"); // the date it was opened on
    expect(screen.getByTestId("readiness-score")).toHaveTextContent("78"); // and its body
    expect(screen.getByRole("button", { name: "Next day" })).toBeEnabled(); // 19 is no longer today
  });

  it("what the server says is today wins over the browser's day (a server in another zone): the chosen date that is the server's today stays today", async () => {
    nav.date = "2026-11-20";
    const reads = stub(() => ({ ...dashboardOk, date: "2026-11-20" }));
    await open();
    vi.setSystemTime(local(21, 9, 0)); // the browser is on the 21st, the server still on the 20th
    await visible();
    expect(reads).toHaveLength(2);
    expect(screen.getByRole("button", { name: "Next day" })).toBeDisabled();
  });

  it("a quiet read that lands after the person went to another date is dropped: that page stays as it was", async () => {
    let release: (r: Response) => void = () => undefined;
    let noDate = 0;
    vi.stubGlobal(
      "fetch",
      vi.fn((path: string) => {
        if (isHistory(path)) return Promise.resolve(json(history(historyDays(path))));
        if (path.includes("date=")) return Promise.resolve(json({ ...dashboardOk, date: "2026-11-18" }));
        return ++noDate === 1 ? Promise.resolve(json(dashboardOk)) : new Promise<Response>((res) => (release = res)); // the quiet read waits
      }),
    );
    const view = render(<DailyDashboard />);
    await act(async () => void (await vi.advanceTimersByTimeAsync(0)));
    vi.setSystemTime(local(20, 0, 5));
    await visible(); // the quiet read is under way
    nav.date = "2026-11-18";
    view.rerender(<DailyDashboard />);
    await act(async () => void (await vi.advanceTimersByTimeAsync(0)));
    expect(screen.getByTestId("readiness-score")).toHaveTextContent("78");
    await act(async () => release(json({ ...dashboardOk, date: "2026-11-20", readiness: { ...dashboardOk.readiness, score: 55 } })));
    expect(screen.getByTestId("readiness-score")).toHaveTextContent("78");
    expect(heading()).toBe("Wednesday 18 November");
  });

  // The form was opened on the 19th; the PUT is stored by the server on ITS today (PUT /api/checkin/today has no date), the 20th, and
  // answers with that date. The day that waited was read BEFORE the save (no check-in); the page reads it anew.
  function typedOverMidnight(opts: { rereadFails?: boolean } = {}) {
    let served = "2026-11-19";
    let stored: { date: string; energy: number; updatedAt: string } | null = null;
    let putBody = "";
    let afterPut = 0; // reads of /api/dashboard after the save
    vi.stubGlobal(
      "fetch",
      vi.fn((path: string, init?: RequestInit) => {
        if (isHistory(path)) return Promise.resolve(json(history(historyDays(path))));
        if (init?.method === "PUT") {
          putBody = String(init.body);
          stored = { date: "2026-11-20", energy: 4, updatedAt: "2026-11-20T00:01:00Z" };
          return Promise.resolve(json(stored));
        }
        if (stored !== null) {
          afterPut++;
          if (opts.rereadFails) return Promise.resolve(new Response("{}", { status: 502 }));
        }
        return Promise.resolve(json({ ...dashboardOk, date: served, checkin: served === stored?.date ? stored : null }));
      }),
    );
    return {
      newDay: () => (served = "2026-11-20"),
      putBody: () => putBody,
      afterPut: () => afterPut,
    };
  }

  it("while the morning check-in is being typed the page waits with its new day; after the save (stored for that new day) the day is read anew, shows the saved energy and keeps the saved line", async () => {
    const s = typedOverMidnight();
    await open();
    fireEvent.click(screen.getByRole("radio", { name: "4" }));
    s.newDay();
    vi.setSystemTime(local(20, 0, 5));
    await visible(); // the new day is read, and waits
    expect(heading()).toBe("Thursday 19 November");
    expect(screen.getByRole("radio", { name: "4" })).toBeChecked(); // the typed answer is still there
    await act(async () => fireEvent.click(screen.getByRole("button", { name: "Save check-in" })));
    await act(async () => void (await vi.advanceTimersByTimeAsync(0)));
    expect(JSON.parse(s.putBody())).toEqual({ energy: 4 });
    expect(s.afterPut()).toBe(1); // read anew, not the stored one
    expect(heading()).toBe("Friday 20 November");
    expect(screen.getByRole("button", { name: "Edit" })).toBeInTheDocument(); // the new day has its check-in (the one just saved)
    expect(screen.getByText("Check-in saved.")).toBeInTheDocument(); // and the line stays
  });

  it("when the fresh read of the waiting day fails, the day that waited is taken", async () => {
    const s = typedOverMidnight({ rereadFails: true });
    await open();
    fireEvent.click(screen.getByRole("radio", { name: "4" }));
    s.newDay();
    vi.setSystemTime(local(20, 0, 5));
    await visible();
    await act(async () => fireEvent.click(screen.getByRole("button", { name: "Save check-in" })));
    await act(async () => void (await vi.advanceTimersByTimeAsync(0)));
    expect(s.afterPut()).toBe(1);
    expect(heading()).toBe("Friday 20 November");
  });

  it("a day page whose check-in is not being edited takes the new day at once", async () => {
    let served = "2026-11-19";
    stub(() => ({ ...dashboardOk, date: served }));
    await open();
    served = "2026-11-20";
    vi.setSystemTime(local(20, 0, 5));
    await visible();
    expect(heading()).toBe("Friday 20 November");
  });

  it("a server in another zone makes no loop: at most one read per new day, however many events", async () => {
    // the server still says the 19th on the browser's 21st; the browser's day is what is compared
    const reads = stub(() => ({ ...dashboardOk, date: "2026-11-19" }));
    await open();
    vi.setSystemTime(local(21, 9, 0));
    for (let i = 0; i < 3; i++) {
      await visible();
      await focus();
    }
    expect(reads).toHaveLength(2);
  });
});
