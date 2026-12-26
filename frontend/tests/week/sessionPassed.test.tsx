// ADR 0048 R32 (#96): a planned session of today that is not done, skipped or moved, and whose start + minutes has passed on the
// clock, ends in `status.inline.PASSED`; it stays a link to the same page and keeps its order. The clock is read when the page is drawn
// and when it becomes visible again. A session that ends after midnight has not passed today. The Week page keeps its own form.
import { act, render, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { plannedRow } from "@/components/week/TodayPlan";
import { TodayView } from "@/components/status/TodayView";
import { WIDE_QUERY } from "@/components/status/useWide";
import { dictionaries, setActiveLang } from "@/lib/i18n";
import { sessionPassed } from "@/lib/planWeek";
import { makeW } from "@/lib/planWords";
import { nb } from "@/lib/food";
import * as f from "../fixtures/status";
import { json, nextWeek, weekResponse, workout } from "./fixtures";

vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), push: vi.fn() }),
  usePathname: () => "/",
  useSearchParams: () => new URLSearchParams(),
}));

afterEach(() => {
  vi.useRealTimers();
  vi.unstubAllGlobals();
});

/** The clock of the page's day (the browser's local day is that day). */
const at = (h: number, m = 0) => ({ now: new Date(2026, 11, 1, h, m), today: "2026-12-01" });
const PASSED = dictionaries.nl.week.words["status.inline.PASSED"];

describe("sessionPassed", () => {
  const item = (over: Partial<Parameters<typeof sessionPassed>[0]> = {}) => ({ status: "PLANNED" as const, start: "19:30", minutes: 90, ...over });
  it("is false before start + minutes, true from it", () => {
    expect(sessionPassed(item(), at(20, 59))).toBe(false);
    expect(sessionPassed(item(), at(21, 0))).toBe(true);
    expect(sessionPassed(item(), at(23, 59))).toBe(true);
  });
  it("is only for a session still planned", () => {
    for (const status of ["DONE", "SKIPPED", "MOVED"] as const) expect(sessionPassed(item({ status }), at(23, 0))).toBe(false);
  });
  it("a page that shows another day than the browser's says nothing", () => {
    expect(sessionPassed(item(), { now: at(23, 0).now, today: "2026-11-30" })).toBe(false);
  });
  it("a session that ends after midnight has not passed today", () => {
    expect(sessionPassed(item({ start: "23:30", minutes: 60 }), at(23, 59))).toBe(false);
    expect(sessionPassed(item({ start: "23:00", minutes: 59 }), at(23, 59))).toBe(true);
  });
});

describe("the Gepland row of Vandaag", () => {
  const w = makeW(dictionaries.nl);
  const session = (over = {}) => workout({ id: 82, kind: "BASKETBALL", title: "Basketbal", intensity: "HARD", start: "19:30", minutes: 90, workoutId: 7, ...over });

  it("one passed session: the row line and the session row end in 'tijd voorbij', the link stays", () => {
    const row = plannedRow(w, weekResponse({ acceptedToday: [session()] }), undefined, at(21, 30));
    expect(row?.rich.join(" ")).toContain(PASSED);
    expect(row?.workouts?.[0].rest).toContain(PASSED);
    expect(row?.href).toBe("/workouts/template/7");
    expect(row?.workouts?.[0].href).toBe("/workouts/template/7");
  });

  it("before the end, or without a clock, nothing is said", () => {
    expect(plannedRow(w, weekResponse({ acceptedToday: [session()] }), undefined, at(20, 0))?.rich.join(" ")).not.toContain(PASSED);
    expect(plannedRow(w, weekResponse({ acceptedToday: [session()] }))?.rich.join(" ")).not.toContain(PASSED);
    expect(plannedRow(w, weekResponse({ acceptedToday: [session()] }), undefined, at(20, 0))?.workouts?.[0].rest).not.toContain(PASSED);
  });

  it("the advice for beforehand ('Zwaarder dan je advies') goes once the time is over, also for a moved session (ADR 0048 R37)", () => {
    const sign = () => ({ text: "Zwaarder dan je advies", mark: null });
    const signAt = (h: number, over = {}) => plannedRow(w, weekResponse({ acceptedToday: [session(over)] }), sign, at(h))?.workouts?.[0].sign;
    expect(signAt(20)).toEqual(sign());
    expect(signAt(21)).toBeUndefined();
    expect(signAt(20, { status: "MOVED" })).toEqual(sign());
    expect(signAt(21, { status: "MOVED" })).toBeUndefined();
    expect(plannedRow(w, weekResponse({ acceptedToday: [session()] }), sign)?.workouts?.[0].sign).toEqual(sign());
  });

  it("two sessions: only the one whose time is over says it, the order is kept; a done one keeps its own word", () => {
    const early = session({ id: 1, start: "07:00", minutes: 45, workoutId: null });
    const late = session({ id: 2, start: "19:30", minutes: 90 });
    const done = session({ id: 3, start: "08:00", minutes: 30, status: "DONE", activityId: 5, workoutId: null });
    const row = plannedRow(w, weekResponse({ acceptedToday: [early, done, late] }), undefined, at(12, 0));
    expect(row?.workouts?.map((x) => x.start)).toEqual(["07:00", "08:00", "19:30"]);
    expect(row?.workouts?.[0].rest).toContain(PASSED);
    expect(row?.workouts?.[1].rest).not.toContain(PASSED);
    expect(row?.workouts?.[1].rest).toContain(nb(dictionaries.nl.week.words["status.inline.DONE"])); // "✓" and its word stay on one line (#319)
    expect(row?.workouts?.[2].rest).not.toContain(PASSED);
    expect(row?.rich.join(" ")).toMatch(/07:00 .*tijd voorbij, 08:00 .*gedaan, 19:30/);
  });
});

describe("Vandaag reads the clock when it draws and when it becomes visible again", () => {
  it("the wide layout's session row says 'tijd voorbij' once the clock passes the end and the page comes back", async () => {
    setActiveLang("nl");
    vi.stubGlobal("matchMedia", (q: string) => ({ matches: q === WIDE_QUERY, media: q, addEventListener: () => {}, removeEventListener: () => {} }));
    vi.stubGlobal(
      "fetch",
      vi.fn((path: string) =>
        Promise.resolve(
          path === "/api/status"
            ? json(f.morning)
            : path === "/api/home"
              ? json(f.homeFor(f.morning))
              : path === "/api/coach/note"
                ? json({ status: "NONE" })
                : path.startsWith("/api/week")
                  ? json(path.includes("?week=") ? nextWeek() : weekResponse({ acceptedToday: [workout({ id: 82, kind: "BASKETBALL", title: "Basketbal", intensity: "HARD", start: "19:30", minutes: 90 })] }))
                  : json({ code: "NOT_MOCKED" }, 404),
        ),
      ),
    );
    vi.useFakeTimers({ toFake: ["Date"] });
    vi.setSystemTime(new Date(2026, 10, 22, 20, 0)); // the day of the fixture status (2026-11-22)
    const { container } = render(<TodayView />);
    await screen.findByRole("heading", { level: 1 });
    await waitFor(() => expect(container.querySelector(".v5-plan")).not.toBeNull());
    expect(container.querySelector(".v5-plan")?.textContent).not.toContain(PASSED);
    vi.setSystemTime(new Date(2026, 10, 22, 21, 30));
    act(() => void document.dispatchEvent(new Event("visibilitychange")));
    await waitFor(() => expect(container.querySelector(".v5-plan")?.textContent).toContain(PASSED));
    expect(container.querySelector(".v5-plan a")?.getAttribute("href")).toBe("/week");
  });

  it("and once a minute while it stays visible, with no event: the minute's tick moves the clock; the interval goes with the page", async () => {
    setActiveLang("nl");
    vi.stubGlobal("matchMedia", (q: string) => ({ matches: q === WIDE_QUERY, media: q, addEventListener: () => {}, removeEventListener: () => {} }));
    vi.stubGlobal(
      "fetch",
      vi.fn((path: string) =>
        Promise.resolve(
          path === "/api/status"
            ? json(f.morning)
            : path === "/api/home"
              ? json(f.homeFor(f.morning))
              : path === "/api/coach/note"
                ? json({ status: "NONE" })
                : path.startsWith("/api/week")
                  ? json(path.includes("?week=") ? nextWeek() : weekResponse({ acceptedToday: [workout({ id: 82, kind: "BASKETBALL", title: "Basketbal", intensity: "HARD", start: "19:30", minutes: 90 })] }))
                  : json({ code: "NOT_MOCKED" }, 404),
        ),
      ),
    );
    vi.useFakeTimers({ toFake: ["Date"] });
    vi.setSystemTime(new Date(2026, 10, 22, 20, 0));
    const intervals = vi.spyOn(globalThis, "setInterval");
    const cleared = vi.spyOn(globalThis, "clearInterval");
    const { container, unmount } = render(<TodayView />);
    await screen.findByRole("heading", { level: 1 });
    await waitFor(() => expect(container.querySelector(".v5-plan")).not.toBeNull());
    expect(container.querySelector(".v5-plan")?.textContent).not.toContain(PASSED);
    // every once-a-minute interval of the page (the day compare and this clock): their ticks are what moves it
    const minutes = intervals.mock.calls.map((c, i) => ({ fn: c[0] as () => void, ms: c[1], id: intervals.mock.results[i].value })).filter((c) => c.ms === 60_000);
    expect(minutes.length).toBeGreaterThanOrEqual(2);
    vi.setSystemTime(new Date(2026, 10, 22, 21, 30)); // no event: only the minute ticks
    act(() => minutes.forEach((m) => m.fn()));
    await waitFor(() => expect(container.querySelector(".v5-plan")?.textContent).toContain(PASSED));
    unmount();
    for (const m of minutes) expect(cleared).toHaveBeenCalledWith(m.id);
  });
});
