// ADR 0033 E61: the useFirstSync hook on Vandaag: the "Alles binnen" transition (session memory), the re-read when the
// first sync lands days or ends, and the backoff after a failed read.
import { act, render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { resetFirstSyncSession, STRIP_BACKOFF_MS, STRIP_POLL_MS, useFirstSync, WeekStrip } from "@/components/onboarding/WeekStrip";
import type { Backfill, SyncStatus } from "@/lib/api";
import { dictionaries } from "@/lib/i18n";

const o = dictionaries.en.onboarding.words;
const bf = (over: Partial<Backfill> = {}): Backfill => ({ daysPlanned: 180, daysIn: 100, daysWithData: 20, normalNeeds: 14, complete: false, active: true, ...over });
const st = (backfill: Backfill): SyncStatus => ({ enabled: true, disabledReason: null, running: backfill.active, lastRun: null, streams: [], backfill });
const json = (b: unknown, status = 200) => new Response(JSON.stringify(b), { status, headers: { "content-type": "application/json" } });

let answers: Array<SyncStatus | Error>;
let calls = 0;
const stub = () =>
  vi.stubGlobal(
    "fetch",
    vi.fn(() => {
      const a = answers[Math.min(calls++, answers.length - 1)];
      return Promise.resolve(a instanceof Error ? new Response("x", { status: 500 }) : json(a));
    }),
  );

function Probe({ onProgress }: { onProgress?: () => Promise<unknown> | void }) {
  const sync = useFirstSync(true, onProgress);
  return <WeekStrip mode="CONNECTED" where="today" status={sync.status} sawDone={sync.sawDone} />;
}

beforeEach(() => {
  vi.useFakeTimers({ shouldAdvanceTime: true });
  resetFirstSyncSession();
  calls = 0;
});
afterEach(() => {
  vi.useRealTimers();
  vi.unstubAllGlobals();
});

const tick = (ms: number) => act(async () => void (await vi.advanceTimersByTimeAsync(ms)));

describe("W11 Alles binnen", () => {
  const sequence = () => [st(bf({ daysIn: 170 })), st(bf({ daysIn: 180, daysWithData: 120, complete: true, active: false }))];

  it("a poll that goes from active to inactive with complete shows All in on Vandaag", async () => {
    answers = sequence();
    stub();
    const { container } = render(<Probe />);
    await waitFor(() => expect(container.querySelector(".ob-strip-line")).toHaveTextContent("Fetching"));
    await tick(STRIP_POLL_MS + 100);
    await waitFor(() => expect(container.querySelector(".ob-strip-line")).toHaveTextContent("All in · 120 days"));
  });

  it("a fresh session that only ever sees the finished sync shows nothing", async () => {
    answers = [st(bf({ daysIn: 180, daysWithData: 120, complete: true, active: false }))];
    stub();
    const { container } = render(<Probe />);
    await tick(100);
    expect(container.querySelector(".ob-strip")).toBeNull();
  });

  it("E61: it is remembered across Vandaag mounts of the same session", async () => {
    answers = sequence();
    stub();
    const first = render(<Probe />);
    await tick(STRIP_POLL_MS + 100);
    await waitFor(() => expect(first.container.querySelector(".ob-strip-line")).toHaveTextContent("All in"));
    first.unmount();
    answers = [st(bf({ daysIn: 180, daysWithData: 120, complete: true, active: false }))];
    calls = 0;
    const again = render(<Probe />);
    await waitFor(() => expect(again.container.querySelector(".ob-strip-line")).toHaveTextContent("All in · 120 days"));
  });
});

describe("E61 re-read while the first sync runs", () => {
  it("calls onProgress when daysWithData changes and when active turns false, not for a plain daysIn step", async () => {
    answers = [st(bf({ daysIn: 50, daysWithData: 10 })), st(bf({ daysIn: 60, daysWithData: 10 })), st(bf({ daysIn: 70, daysWithData: 14 })), st(bf({ daysIn: 180, daysWithData: 14, active: false, complete: true }))];
    stub();
    const onProgress = vi.fn(() => Promise.resolve());
    render(<Probe onProgress={onProgress} />);
    await tick(100);
    expect(onProgress).not.toHaveBeenCalled(); // the first read is the baseline
    await tick(STRIP_POLL_MS + 50);
    expect(onProgress).not.toHaveBeenCalled(); // daysIn moved, daysWithData did not
    await tick(STRIP_POLL_MS + 50);
    expect(onProgress).toHaveBeenCalledTimes(1); // 10 to 14 days with data
    await tick(STRIP_POLL_MS + 50);
    expect(onProgress).toHaveBeenCalledTimes(2); // active turned false
  });
});

describe("E61 backoff after a failed read", () => {
  it("tries again after 10 s, then 30 s, then stops", async () => {
    answers = [new Error("down")];
    stub();
    render(<Probe />);
    await tick(100);
    expect(calls).toBe(1);
    await tick(STRIP_BACKOFF_MS[0] - 500);
    expect(calls).toBe(1);
    await tick(600);
    expect(calls).toBe(2);
    await tick(STRIP_BACKOFF_MS[1] - 500);
    expect(calls).toBe(2);
    await tick(600);
    expect(calls).toBe(3);
    await tick(120_000);
    expect(calls).toBe(3);
  });
});

describe("screen: nothing drawn from the hook when the strip has no data", () => {
  it("shows no strip before the first read answers", () => {
    answers = [st(bf())];
    stub();
    const { container } = render(<Probe />);
    expect(container.querySelector(".ob-strip")).toBeNull();
    expect(screen.queryByText(o["strip.noKey"])).toBeNull();
  });
});
