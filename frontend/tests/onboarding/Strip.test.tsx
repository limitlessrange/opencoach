// ADR 0033 section 4 (the state table of the first-sync week strip) and D94: the pure table, the drawn strip, and where it shows.
import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it } from "vitest";
import { WeekStrip } from "@/components/onboarding/WeekStrip";
import type { Backfill, SyncRun, SyncStatus } from "@/lib/api";
import { dictionaries } from "@/lib/i18n";
import { firstSyncHeadline, stripState, tickCount, type StripInput } from "@/lib/onboarding";
import { json, serve } from "../week/fixtures";

const o = dictionaries.en.onboarding.words;
const bf = (over: Partial<Backfill> = {}): Backfill => ({ daysPlanned: 180, daysIn: 40, daysWithData: 20, normalNeeds: 14, complete: false, active: true, ...over });
const run = (status: string): SyncRun => ({ id: 1, trigger: "MANUAL", status, startedAt: "2026-12-06T10:00:00Z", finishedAt: null, error: null });
const input = (over: Partial<StripInput> = {}): StripInput => ({ mode: "CONNECTED", backfill: bf(), running: true, lastRun: null, where: "flow", ...over });
const status = (over: Partial<SyncStatus> = {}): SyncStatus => ({ enabled: true, disabledReason: null, running: true, lastRun: null, streams: [], backfill: bf(), ...over });

describe("stripState: the table, first match wins", () => {
  it("PENDING: the no-key line in the flow only", () => {
    expect(stripState(o, input({ mode: "PENDING", backfill: null, where: "flow" }))).toMatchObject({ kind: "noKey", line: o["strip.noKey"], ticks: 0 });
    expect(stripState(o, input({ mode: "PENDING", backfill: null, where: "today" }))).toBeNull();
  });

  it("NONE: no strip anywhere, whatever the backfill says", () => {
    expect(stripState(o, input({ mode: "NONE" }))).toBeNull();
    expect(stripState(o, input({ mode: "NONE", where: "today" }))).toBeNull();
  });

  it("no backfill object (an older server): nothing", () => {
    expect(stripState(o, input({ backfill: null }))).toBeNull();
    expect(stripState(o, input({ backfill: undefined }))).toBeNull();
  });

  it("ticks are ceil(daysPlanned / 7) and fill from the right", () => {
    expect(tickCount(180)).toBe(26);
    expect(tickCount(14)).toBe(2);
    expect(tickCount(1)).toBe(1);
    const s = stripState(o, input({ backfill: bf({ daysPlanned: 28, daysIn: 14 }) }))!;
    expect([s.ticks, s.filled]).toEqual([4, 2]);
  });

  it.each([
    ["no day with data yet", { daysWithData: 0 }, o["strip.sub.start"], false],
    ["fewer days than the normal needs", { daysWithData: 5 }, "Your normal needs 14 days, there are 5. How you feel already counts.", false],
    ["the normal is known", { daysWithData: 14 }, o["strip.sub.known"], true],
  ])("progress, %s", (_n, over, sub, announce) => {
    expect(stripState(o, input({ backfill: bf(over) }))).toMatchObject({ kind: "progress", line: "Fetching · 40 of 180 days", sub, announce });
  });

  it("a failed last run with days missing and nothing running: failed, with the retry", () => {
    expect(stripState(o, input({ lastRun: run("FAILED"), running: false }))).toMatchObject({ kind: "failed", line: o["strip.failed"], announce: false });
  });

  it("a failed run that is being retried (running) is progress again", () => {
    expect(stripState(o, input({ lastRun: run("FAILED"), running: true }))!.kind).toBe("progress");
  });

  it("all days in but not complete: rest", () => {
    expect(stripState(o, input({ backfill: bf({ daysIn: 180, complete: false }) }))).toMatchObject({ kind: "rest", line: o["strip.rest"], sub: o["strip.sub.rest"], announce: false });
  });

  it("complete with enough days: All in, announced, every tick filled", () => {
    const s = stripState(o, input({ backfill: bf({ daysIn: 180, complete: true, active: false, daysWithData: 120 }) }))!;
    expect(s).toMatchObject({ kind: "done", line: "All in · 120 days", sub: null, announce: true });
    expect(s.filled).toBe(s.ticks);
  });

  it("complete with one day: the singular line and the singular tomorrow sub", () => {
    const s = stripState(o, input({ backfill: bf({ daysIn: 180, complete: true, active: false, daysWithData: 1, normalNeeds: 2 }) }))!;
    expect(s).toMatchObject({ line: o["strip.doneOne"], sub: o["strip.sub.shortOne"] });
  });

  it("complete with fewer than the normal needs: the short sub with the days left", () => {
    const s = stripState(o, input({ backfill: bf({ daysIn: 180, complete: true, active: false, daysWithData: 9 }) }))!;
    expect(s.sub).toBe("Garmin doesn't have more of you yet. We'll know your normal in 5 days.");
  });

  it("only known and done announce", () => {
    const kinds = [bf({ daysWithData: 0 }), bf({ daysWithData: 3 }), bf({ daysIn: 180 })].map((b) => stripState(o, input({ backfill: b }))!.announce);
    expect(kinds).toEqual([false, false, false]);
  });
});

describe("firstSyncHeadline", () => {
  it("only CONNECTED, active and fewer days than the normal needs", () => {
    expect(firstSyncHeadline(bf({ daysWithData: 3 }), "CONNECTED")).toBe(true);
    expect(firstSyncHeadline(bf({ daysWithData: 14 }), "CONNECTED")).toBe(false);
    expect(firstSyncHeadline(bf({ daysWithData: 3, active: false }), "CONNECTED")).toBe(false);
    expect(firstSyncHeadline(bf({ daysWithData: 3 }), "PENDING")).toBe(false);
    expect(firstSyncHeadline(null, "CONNECTED")).toBe(false);
  });
});

describe("WeekStrip drawn", () => {
  it("the ticks are hidden from assistive tech and the line is read as text", () => {
    const { container } = render(<WeekStrip mode="CONNECTED" where="flow" status={status()} />);
    expect(container.querySelector(".ob-ticks")).toHaveAttribute("aria-hidden", "true");
    expect(container.querySelectorAll(".ob-ticks i")).toHaveLength(26);
    expect(container.querySelectorAll(".ob-ticks i[data-on]")).toHaveLength(6);
    expect(container.querySelector(".ob-strip-line")).toHaveTextContent("Fetching · 40 of 180 days");
  });

  it("polite announcement only at known and done: silent while learning", () => {
    const { rerender } = render(<WeekStrip mode="CONNECTED" where="flow" status={status({ backfill: bf({ daysWithData: 5 }) })} />);
    expect(screen.getByRole("status")).toHaveTextContent("");
    rerender(<WeekStrip mode="CONNECTED" where="flow" status={status({ backfill: bf({ daysWithData: 20 }) })} />);
    expect(screen.getByRole("status")).toHaveTextContent(o["strip.sub.known"]); // the state sentence, not the count (E62)
  });

  it("W1: a known-state re-render with daysIn 40 to 47 leaves the live text unchanged", () => {
    const known = (daysIn: number) => status({ backfill: bf({ daysWithData: 20, daysIn }) });
    const { rerender } = render(<WeekStrip mode="CONNECTED" where="flow" status={known(40)} />);
    const before = screen.getByRole("status").textContent;
    expect(before).toBe(o["strip.sub.known"]);
    rerender(<WeekStrip mode="CONNECTED" where="flow" status={known(47)} />);
    expect(screen.getByRole("status").textContent).toBe(before);
    expect(screen.getByRole("status").textContent).not.toMatch(/\d/);
  });

  it("W4: the failed state never prints the backend's lastRun.error", () => {
    const failed = status({ running: false, lastRun: { ...run("FAILED"), error: "Aborted at SLEEP: HTTP 500" } });
    const { container } = render(<WeekStrip mode="CONNECTED" where="flow" status={failed} />);
    expect(container.textContent).toContain(o["strip.failed"]);
    expect(container.textContent).not.toContain("Aborted at SLEEP");
  });

  it("Vandaag shows the strip only while the first sync is active", () => {
    const { container, rerender } = render(<WeekStrip mode="CONNECTED" where="today" status={status()} />);
    expect(container.querySelector(".ob-strip")).not.toBeNull();
    rerender(<WeekStrip mode="CONNECTED" where="today" status={status({ backfill: bf({ daysIn: 180, complete: true, active: false, daysWithData: 120 }) })} />);
    expect(container.querySelector(".ob-strip")).toBeNull(); // done, but this session never saw it run
  });

  it("Vandaag shows All in only in the session that saw the sync finish", () => {
    const done = status({ running: false, backfill: bf({ daysIn: 180, complete: true, active: false, daysWithData: 120 }) });
    render(<WeekStrip mode="CONNECTED" where="today" status={done} sawDone />);
    expect(screen.getAllByText("All in · 120 days").length).toBeGreaterThan(0); // the line and the polite status node
  });

  it("PENDING on Vandaag draws nothing; in the flow it draws the no-key line with Connect", async () => {
    let connected = 0;
    const { container, rerender } = render(<WeekStrip mode="PENDING" where="today" status={null} />);
    expect(container.querySelector(".ob-strip")).toBeNull();
    rerender(<WeekStrip mode="PENDING" where="flow" status={null} onConnect={() => connected++} />);
    await userEvent.click(screen.getByRole("button", { name: o["strip.connect"] }));
    expect(connected).toBe(1);
  });

  it("the failed state offers Fetch now, which triggers one sync", async () => {
    const fetch = serve({ "POST /api/sync": json({}, 202) });
    render(<WeekStrip mode="CONNECTED" where="flow" status={status({ running: false, lastRun: run("FAILED") })} />);
    await userEvent.click(await screen.findByRole("button", { name: o["strip.retry"] })); // after the connection read settled (R3 NIT 3)
    expect(fetch.calls().filter((c) => c === "POST /api/sync")).toHaveLength(1);
  });
});
