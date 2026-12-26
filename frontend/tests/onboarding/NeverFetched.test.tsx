// ADR 0048 R22 (#54, amends ADR 0033 section 4): Vandaag of a CONNECTED person with `lastSyncedAt` null and the first sync not active
// draws the strip: `strip.failed` after a failed last run, else `strip.waiting` (never ran, or the server's sync is off), no sub line, no
// ticks, the button `strip.retry`. One statement about fetching on the page; a refusal shows the sync-disabled words; the polling starts
// again after the button started a run. After a run that succeeded nothing changes.
import { act, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { TodayView } from "@/components/status/TodayView";
import { resetFirstSyncSession, STRIP_POLL_MS } from "@/components/onboarding/WeekStrip";
import type { Backfill, Status, SyncStatus } from "@/lib/api";
import { forgetGarminMode } from "@/lib/api";
import { resetFunctions } from "@/lib/functions";
import { dictionaries } from "@/lib/i18n";
import { neverFetched } from "@/lib/onboarding";
import { openToday } from "../ui/openToday";
import * as f from "../fixtures/status";
import { functionsAllOn, functionsNone, functionsPending } from "../functions/fixtures";

vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), push: vi.fn() }),
  usePathname: () => "/",
  useSearchParams: () => new URLSearchParams(),
}));

const O = dictionaries.en.onboarding.words;
const BUSY = dictionaries.en.status.fetch.busy;
const json = (b: unknown, status = 200) => new Response(JSON.stringify(b), { status, headers: { "content-type": "application/json" } });
const run = (status: string, over = {}) => ({ id: 1, trigger: "MANUAL", status, startedAt: "2026-11-22T06:00:00Z", finishedAt: status === "RUNNING" ? null : "2026-11-22T06:01:00Z", error: null, ...over });
const sync = (over: Partial<SyncStatus> = {}): SyncStatus => ({ enabled: true, disabledReason: null, running: false, lastRun: null, streams: [], backfill: null, ...over });
const bf = (over: Partial<Backfill> = {}): Backfill => ({ daysPlanned: 180, daysIn: 30, daysWithData: 3, normalNeeds: 14, complete: false, active: true, ...over });

const never: Status = { ...f.learning, lastSyncedAt: null };
const fetched: Status = { ...f.learning, lastSyncedAt: "2026-11-22T06:12:00Z" };
let served: Status;
let status: SyncStatus;
let post: () => Response;

function serve() {
  const fn = vi.fn((path: string, init?: RequestInit) => {
    const method = init?.method ?? "GET";
    const r =
      path === "/api/status" ? json(served)
      : path === "/api/home" ? json(f.homeFor(served))
      : path === "/api/functions" ? json(functionsAllOn())
      : path === "/api/sync/status" ? json(status)
      : path === "/api/sync" && method === "POST" ? post()
      : path === "/api/onboarding" ? json({ show: false, step: "COACH", completedAt: null, completedVia: null })
      : json({ code: "NOT_MOCKED" }, 404);
    return Promise.resolve(r);
  });
  vi.stubGlobal("fetch", fn);
  return fn;
}
const reads = (fn: ReturnType<typeof serve>, path: string, method = "GET") => fn.mock.calls.filter((c) => c[0] === path && ((c[1] as RequestInit | undefined)?.method ?? "GET") === method).length;
const tick = (ms: number) => act(async () => void (await vi.advanceTimersByTimeAsync(ms)));

beforeEach(() => {
  vi.useFakeTimers({ shouldAdvanceTime: true });
  openToday();
  forgetGarminMode();
  resetFunctions();
  resetFirstSyncSession();
  served = never;
  status = sync();
  post = () => new Response(null, { status: 202 });
});
afterEach(() => {
  vi.useRealTimers();
  vi.unstubAllGlobals();
  localStorage.clear();
});

const open = async () => {
  const fn = serve();
  const { refreshFunctions } = await import("@/lib/functions");
  await act(async () => void (await refreshFunctions()));
  const view = render(<TodayView />);
  await screen.findByRole("heading", { level: 1 });
  return { ...view, fn };
};
const strip = (c: HTMLElement) => c.querySelector(".ob-strip");

describe("R22 the states of the strip when nothing was ever fetched", () => {
  it("never ran: strip.waiting, no sub line, no ticks, one button strip.retry, and the top line is the date only", async () => {
    const { container } = await open();
    await waitFor(() => expect(strip(container)).not.toBeNull());
    expect(strip(container)).toHaveAttribute("data-kind", "waiting");
    expect(container.querySelector(".ob-strip-line")).toHaveTextContent(O["strip.waiting"]);
    expect(container.querySelector(".ob-strip-sub")).toBeNull();
    expect(container.querySelector(".ob-ticks")).toBeNull();
    expect(screen.getByRole("button", { name: O["strip.retry"] })).toBeEnabled();
    // O5 V7: one statement about fetching: no second "Not fetched yet" with a refresh beside it
    expect(screen.queryByText(dictionaries.en.status.sync.never)).toBeNull();
    expect(container.querySelector(".v4-sync")).toBeNull();
  });

  it("the server's sync is off: the same waiting strip", async () => {
    status = sync({ enabled: false, disabledReason: "no key file" });
    const { container } = await open();
    await waitFor(() => expect(strip(container)).toHaveAttribute("data-kind", "waiting"));
    expect(container.querySelector(".ob-strip-line")).toHaveTextContent(O["strip.waiting"]);
  });

  it("the last run FAILED (none running): strip.failed, as now, not strip.waiting", async () => {
    status = sync({ lastRun: run("FAILED", { error: "boom" }) });
    const { container } = await open();
    await waitFor(() => expect(strip(container)).toHaveAttribute("data-kind", "failed"));
    expect(container.textContent).not.toContain(O["strip.waiting"]);
  });

  it("after a run that succeeded nothing changes: no strip", async () => {
    status = sync({ lastRun: run("SUCCEEDED") });
    const { container, fn } = await open();
    await waitFor(() => expect(reads(fn, "/api/sync/status")).toBeGreaterThan(0));
    await tick(50);
    expect(strip(container)).toBeNull();
  });

  it("a fetched day (lastSyncedAt set): no strip", async () => {
    served = fetched;
    const { container, fn } = await open();
    await waitFor(() => expect(reads(fn, "/api/sync/status")).toBeGreaterThan(0));
    await tick(50);
    expect(strip(container)).toBeNull();
  });

  it("the first sync is active: its own progress strip, not the waiting one", async () => {
    status = sync({ running: true, backfill: bf(), lastRun: run("RUNNING") });
    const { container } = await open();
    await waitFor(() => expect(strip(container)).toHaveAttribute("data-kind", "progress"));
    expect(container.textContent).not.toContain(O["strip.waiting"]);
  });

  it("neverFetched: PENDING and NONE never, an unknown status never", () => {
    expect(neverFetched({ mode: "PENDING", lastSyncedAt: null, status: sync() })).toBeNull();
    expect(neverFetched({ mode: "NONE", lastSyncedAt: null, status: sync() })).toBeNull();
    expect(neverFetched({ mode: "CONNECTED", lastSyncedAt: null, status: null })).toBeNull();
    expect(neverFetched({ mode: "CONNECTED", lastSyncedAt: null, status: sync() })).toBe("waiting");
  });

  it("PENDING and NONE draw no strip of this kind", async () => {
    served = { ...never, verdict: { ...never.verdict, call: { ...never.verdict.call, basis: "CHECKIN" } } };
    for (const fns of [functionsPending(), functionsNone()]) {
      forgetGarminMode();
      resetFunctions();
      const fn = serve();
      vi.stubGlobal("fetch", (p: string, i?: RequestInit) => (p === "/api/functions" ? Promise.resolve(json(fns)) : fn(p, i)));
      const { refreshFunctions } = await import("@/lib/functions");
      await act(async () => void (await refreshFunctions()));
      const view = render(<TodayView />);
      await screen.findByRole("heading", { level: 1 });
      await tick(50);
      expect(strip(view.container)).toBeNull();
      view.unmount();
    }
  });
});

describe("R22 the strip's button", () => {
  it("a refusal (503) shows the existing sync-disabled words and starts nothing", async () => {
    post = () => json({ reason: "no key file" }, 503);
    const { container, fn } = await open();
    fireEvent.click(await screen.findByRole("button", { name: O["strip.retry"] }));
    expect(await screen.findByRole("alert")).toHaveTextContent(dictionaries.en.settings.connection.syncDisabled("no key file"));
    expect(strip(container)).toHaveAttribute("data-kind", "waiting");
    expect(reads(fn, "/api/sync", "POST")).toBe(1);
  });

  it("after the button started a run the polling starts again; when the run ends Vandaag reads again and the strip goes", async () => {
    const { container, fn } = await open();
    await waitFor(() => expect(strip(container)).toHaveAttribute("data-kind", "waiting"));
    expect(reads(fn, "/api/sync/status")).toBe(1);
    status = sync({ running: true, lastRun: run("RUNNING") }); // the server has started the run when the POST answers
    fireEvent.click(screen.getByRole("button", { name: O["strip.retry"] }));
    await waitFor(() => expect(reads(fn, "/api/sync/status")).toBe(2)); // the read after the tap
    await waitFor(() => expect(screen.getByRole("button", { name: BUSY })).toBeDisabled()); // a run is going, and the button says so
    const statusReads = reads(fn, "/api/status");
    await tick(STRIP_POLL_MS + 100);
    expect(reads(fn, "/api/sync/status")).toBe(3); // it polls while the run goes
    status = sync({ running: false, lastRun: run("SUCCEEDED") });
    served = fetched;
    await tick(STRIP_POLL_MS + 100);
    await waitFor(() => expect(reads(fn, "/api/status")).toBeGreaterThan(statusReads)); // the run ended: Vandaag reads again
    await waitFor(() => expect(strip(container)).toBeNull());
    await tick(STRIP_POLL_MS * 2);
    expect(reads(fn, "/api/sync/status")).toBe(4); // and the polling stops again
  });

  it("the strip holds the one fetch button: the verdict's 'Fetch now' is not drawn while it is on (night pending, nothing ever fetched)", async () => {
    served = { ...f.nightPending, lastSyncedAt: null };
    const { container } = await open();
    await waitFor(() => expect(strip(container)).toHaveAttribute("data-kind", "waiting"));
    expect(screen.getByRole("button", { name: O["strip.retry"] })).toBeEnabled(); // the strip's button says the same words ...
    expect(screen.getAllByRole("button", { name: dictionaries.en.status.fetch.now })).toHaveLength(1); // ... and is the only one
    expect(container.querySelector(".v3-fetch")).toBeNull();
  });

  it("R36 (#276): before the first fetch no sentence speaks of the watch or of Garmin Connect, in the morning and after noon", async () => {
    for (const day of [f.nightPendingNoTime, f.nightMissing]) {
      served = { ...day, lastSyncedAt: null };
      const { container, unmount } = await open();
      await waitFor(() => expect(strip(container)).toHaveAttribute("data-kind", "waiting"));
      const heading = screen.getByRole("heading", { level: 1 });
      expect(heading).toHaveTextContent(`${O["today.first"]} ${O["today.waitDeck"]}`);
      expect(container.textContent).toContain(O["night.first.recovery"]);
      expect(container.textContent).toContain(O["night.first.sleep"]);
      expect(container.textContent).not.toMatch(/\bwatch\b/i);
      expect(container.textContent).not.toContain(dictionaries.en.status.fetch.hint);
      unmount();
    }
  });

  it("R36: advice the server has already stays in the hero, and the nights say 'Not in yet'", async () => {
    const call = { ...f.nightMissing.verdict.call, status: "OK" as const, level: "EASY" as const };
    const withCall: Status = { ...f.nightMissing, verdict: { ...f.nightMissing.verdict, call } };
    served = withCall;
    const known = await open();
    const headline = screen.getByRole("heading", { level: 1 }).textContent;
    known.unmount();
    served = { ...withCall, lastSyncedAt: null };
    const { container } = await open();
    await waitFor(() => expect(strip(container)).toHaveAttribute("data-kind", "waiting"));
    expect(screen.getByRole("heading", { level: 1 }).textContent).toBe(headline);
    expect(headline).not.toContain(O["today.first"]);
    expect(container.textContent).toContain(dictionaries.en.status.firstNight);
    expect(container.textContent).not.toContain(dictionaries.en.status.because.missing);
  });

  it("R36: before the first fetch a night that is not in is an empty learning row, never 'works already'", async () => {
    const none = { availability: { status: "NO_DATA" as const, have: null, need: null, unit: null } };
    served = { ...never, night: { ...never.night, status: "MISSING" }, recovery: { ...never.recovery, ...none }, sleepStress: { ...never.sleepStress, ...none } };
    const { container } = await open();
    const rows = [...container.querySelectorAll(".v3-learn li")];
    expect(rows.length).toBeGreaterThan(1);
    expect(rows.filter((r) => r.textContent?.includes(dictionaries.en.status.firstNight))).toHaveLength(2);
    expect(container.querySelector(".v3-learn")?.textContent).not.toContain(dictionaries.en.status.learnRows.sleepWorks);
  });

  it("R36: after a failed run nothing is being read, so the coach's wait line is not drawn", async () => {
    status = sync({ running: true, backfill: bf(), lastRun: run("RUNNING") });
    const going = await open();
    expect(await screen.findByText(O["today.coachReading"])).toBeInTheDocument();
    going.unmount();
    status = sync({ backfill: bf(), lastRun: run("FAILED", { error: "boom" }) });
    const { container } = await open();
    await waitFor(() => expect(strip(container)).toHaveAttribute("data-kind", "failed"));
    expect(screen.queryByText(O["today.coachReading"])).toBeNull();
  });

  it("without the strip (a day that was fetched) the verdict keeps its 'Fetch now' while the night is pending", async () => {
    served = { ...f.nightPending, lastSyncedAt: "2026-11-22T06:12:00Z" };
    const { container } = await open();
    await waitFor(() => expect(container.querySelector(".v3-fetch")).not.toBeNull());
    expect(screen.getByRole("button", { name: dictionaries.en.status.fetch.now })).toBeEnabled();
    expect(strip(container)).toBeNull();
  });

  it("a run the strip's button started ends: Vandaag reads its status once, not twice", async () => {
    served = { ...f.nightPending, lastSyncedAt: null };
    const { container, fn } = await open();
    await waitFor(() => expect(strip(container)).toHaveAttribute("data-kind", "waiting"));
    status = sync({ running: true, lastRun: run("RUNNING") });
    fireEvent.click(screen.getByRole("button", { name: O["strip.retry"] }));
    await waitFor(() => expect(screen.getByRole("button", { name: BUSY })).toBeDisabled());
    const before = reads(fn, "/api/status");
    status = sync({ running: false, lastRun: run("SUCCEEDED") });
    await tick(STRIP_POLL_MS + 100);
    await tick(STRIP_POLL_MS * 3);
    expect(reads(fn, "/api/status")).toBe(before + 1);
  });

  it("a run the status does not show yet is waited for a few beats", async () => {
    const { container, fn } = await open();
    await waitFor(() => expect(strip(container)).toHaveAttribute("data-kind", "waiting"));
    fireEvent.click(screen.getByRole("button", { name: O["strip.retry"] })); // the status still says nothing runs
    await waitFor(() => expect(reads(fn, "/api/sync/status")).toBe(2));
    status = sync({ running: true, lastRun: run("RUNNING") });
    await tick(STRIP_POLL_MS + 100);
    expect(reads(fn, "/api/sync/status")).toBe(3);
    await waitFor(() => expect(screen.getByRole("button", { name: BUSY })).toBeDisabled());
  });
});
