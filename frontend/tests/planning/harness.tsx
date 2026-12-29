// ADR 0051 step 1 test harness: the contract fixtures of docs/adr/0051-fixtures, Vandaag on a Friday, a fake IntersectionObserver.
import { act, render, screen } from "@testing-library/react";
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { vi } from "vitest";
import { TodayView } from "@/components/status/TodayView";
import type { FunctionsView, PlanningView, Status } from "@/lib/api";
import { refreshFunctions } from "@/lib/functions";
import * as s from "../fixtures/status";
import { json, serve, weekResponse, type Routes } from "../week/fixtures";

export const FRIDAY = "2027-01-08";
export const SATURDAY = "2027-01-09";
export const SUNDAY = "2027-01-10";
export const THURSDAY = "2027-01-07";
export const MONDAY = "2027-01-11";
export const TUESDAY = "2027-01-12";

const fixture = (name: string): FunctionsView => JSON.parse(readFileSync(resolve(__dirname, "../../../docs/adr/0051-fixtures", `functions-planning-${name}.json`), "utf8")) as FunctionsView;
export const askView = (): FunctionsView => fixture("ask");
export const neverView = (): FunctionsView => fixture("never");
export const yesView = (): FunctionsView => fixture("yes");
export const noView = (): FunctionsView => fixture("no");
export const weekOffView = (): FunctionsView => fixture("week-off");
/** `view` with other `planning` values (the server's answer after something else happened). */
export const withPlanning = (view: FunctionsView, over: Partial<PlanningView>): FunctionsView => ({ ...view, planning: { ...(view.planning as PlanningView), ...over } });
/** An older server: no `planning` key at all. */
export const withoutPlanning = (view: FunctionsView): FunctionsView => {
  const { planning: _drop, ...rest } = view;
  void _drop;
  return rest as FunctionsView;
};

/** The served status of Vandaag on a given date (the check-in stays open, as the morning fixture has it). */
export const statusOn = (date: string): Status => ({ ...s.morning, date });

/** Stateful fake of the two writes: PUT planning answers what `view` says after it, PUT asked answers `view` unchanged. */
export interface FakeServer {
  view: FunctionsView;
  puts: { path: string; body: unknown }[];
  /** Resolvers of PUT /api/functions/planning that wait (see `hold`). */
  held: ((r: Response) => void)[];
}

export function server(initial: FunctionsView, over: Routes = {}, opts: { date?: string | (() => string) } = {}) {
  const state: FakeServer = { view: initial, puts: [], held: [] };
  const dateOf = () => (typeof opts.date === "function" ? opts.date() : (opts.date ?? FRIDAY));
  const fetch = serve({
    "GET /api/status": () => json(statusOn(dateOf())),
    "GET /api/home": () => json(s.homeFor(statusOn(dateOf()))),
    "GET /api/week": json(weekResponse({ view: "NONE", accepted: null })),
    "GET /api/functions": () => json(state.view),
    "PUT /api/functions/planning": (body, path) => {
      state.puts.push({ path, body });
      const on = (body as { on: boolean }).on;
      state.view = withPlanning(state.view, { on, chosen: true, ask: false });
      return json(state.view);
    },
    "PUT /api/functions/planning/asked": (body, path) => {
      state.puts.push({ path, body });
      return json(state.view);
    },
    ...over,
  });
  return { state, fetch };
}

export const writes = (state: FakeServer): string[] => state.puts.map((p) => `${p.path} ${JSON.stringify(p.body)}`);

/** Vandaag, rendered and loaded; the functions answer has landed (the shell would have read it). */
export async function openToday(): Promise<ReturnType<typeof render>> {
  const r = render(<TodayView />);
  await screen.findByRole("heading", { level: 1 });
  await act(async () => {
    await refreshFunctions();
  });
  return r;
}

/** Vandaag rendered and loaded, and NOTHING read of the functions (the test decides when the answer lands, or whether the store has one). */
export async function mountToday(): Promise<ReturnType<typeof render>> {
  const r = render(<TodayView />);
  await screen.findByRole("heading", { level: 1 });
  return r;
}

/** A GET /api/week that waits: `release(body)` answers it (the next-week read after it answers at once). */
export function heldWeek() {
  const h: { release: (r: Response) => void } = { release: () => undefined };
  let n = 0;
  const route = () => {
    if (++n > 1) return json(weekResponse({ view: "NONE", accepted: null }));
    return new Promise<Response>((r) => {
      h.release = r;
    });
  };
  return { route, h };
}

// ---- IntersectionObserver ------------------------------------------------------------------------------------------------

type Callback = (entries: Pick<IntersectionObserverEntry, "target" | "intersectionRatio" | "isIntersecting">[]) => void;
export class FakeIO {
  static all: FakeIO[] = [];
  targets: Element[] = [];
  constructor(
    private cb: Callback,
    public options: IntersectionObserverInit = {},
  ) {
    FakeIO.all.push(this);
  }
  observe(el: Element) {
    this.targets.push(el);
  }
  unobserve() {}
  disconnect() {
    this.targets = [];
  }
  takeRecords() {
    return [];
  }
  fire(el: Element, ratio: number) {
    this.cb([{ target: el, intersectionRatio: ratio, isIntersecting: ratio > 0 }]);
  }
}

export function stubObserver(): void {
  FakeIO.all = [];
  vi.stubGlobal("IntersectionObserver", FakeIO);
}

/** Tell every live observer that `el` is (ratio 1) or is not (0) completely inside the visible part of the page. */
export function setVisible(el: Element, visible: boolean): void {
  act(() => {
    for (const io of FakeIO.all) if (io.targets.includes(el)) io.fire(el, visible ? 1 : 0);
  });
}

/** Run `fn` under fake timers (`tick(ms)` lets time pass), then back to real ones (RTL's waitFor needs real timers). */
export async function withFakeTime(fn: (tick: (ms: number) => Promise<void>) => void | Promise<void>): Promise<void> {
  vi.useFakeTimers();
  try {
    await fn(async (ms) => {
      await act(async () => {
        await vi.advanceTimersByTimeAsync(ms);
      });
    });
  } finally {
    vi.useRealTimers();
  }
}
