// ADR 0051 step 2 test harness: a small server for the message about the week, built only from the contract fixtures of
// docs/adr/0051-fixtures. It keeps one truth (`state`), so an answer that follows another is one the real server can give after it.
// It never reads anything by itself: a test decides when Vandaag opens, comes back or gets an answer.
import { act, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { expect, vi } from "vitest";
import { TodayView } from "@/components/status/TodayView";
import type { CoachProposal, FunctionsView, WeekDay, WeekResponse } from "@/lib/api";
import { addDays } from "@/lib/dates";
import { dictionaries } from "@/lib/i18n";
import { day, empty, json, proposal, weekResponse, type Routes } from "../week/fixtures";
import { MONDAY, server, SUNDAY, withPlanning, yesView } from "./harness";

export type Fixture = "open" | "open-rules" | "monday" | "taken" | "skipped" | "empty" | "fixed" | "fixed-one" | "pause" | "running" | "none" | "meals";
const raw = (name: string): string => readFileSync(resolve(__dirname, "../../../docs/adr/0051-fixtures", `week-message-${name}.json`), "utf8");
export const weekFixture = (name: Fixture): WeekResponse => JSON.parse(raw(name)) as WeekResponse;
/** A 409 of section 6.3 with its own body. */
export const refusal = (name: "in-use" | "undo-over" | "draft-exists") => new Response(raw(name), { status: 409, headers: { "content-type": "application/problem+json" } });
export const notADraft = () => json({ title: "Conflict", status: 409, code: "NOT_A_DRAFT" }, 409);

const blank = (week: string, from: string): WeekResponse =>
  weekResponse({ week, from, to: addDays(from, 6), view: "NONE", accepted: null, draft: null, message: null, days: Array.from({ length: 7 }, (_, i): WeekDay => day(addDays(from, i))) });
const W01 = () => blank("2027-W01", "2027-01-04");
const W03 = () => blank("2027-W03", "2027-01-18");

export const W = () => dictionaries.en.weekmessage.words;
export const P = () => dictionaries.en.planning.words;
export const O = () => dictionaries.en.onboarding.words;
export const WK = () => dictionaries.en.week.words;
/** No-break spaces read as plain ones, word joiners as nothing. */
export const plain = (s: string | null | undefined): string => (s ?? "").replaceAll(String.fromCharCode(0xa0), " ").replaceAll(String.fromCharCode(0x2060), "");

export interface WeekServerState {
  /** Week 2027-W02, the week the message is about. */
  week: WeekResponse;
  /** The server's own day: which of the two reads is "this week". */
  today: string;
  help: FunctionsView;
  /** Reads of the weeks that fail now: only the message's own week, or both. */
  down: "none" | "next" | "both";
}

/**
 * The server of two weeks. Accept, skip, reopen and PUT planning change `state.week` to the fixture of the state after it; `over` replaces a
 * route (a failure, a held answer).
 */
export function weekServer(first: Fixture | WeekResponse, over: Routes = {}, opts: { today?: string; proposals?: CoachProposal[] } = {}) {
  const state: WeekServerState = { week: typeof first === "string" ? weekFixture(first) : first, today: opts.today ?? SUNDAY, help: yesView(), down: "none" };
  const sunday = () => state.today <= SUNDAY;
  const current = () => (sunday() ? W01() : { ...state.week, proposals: opts.proposals ?? [] });
  const become = (name: Fixture) => {
    state.week = weekFixture(name);
    return state.week;
  };
  const s = server(
    state.help,
    {
      "GET /api/week": () => (state.down === "both" ? new Error("network") : json(current())),
      "GET /api/week?week=2027-W02": () => (state.down !== "none" ? new Error("network") : json(state.week)),
      "GET /api/week?week=2027-W03": () => json(W03()),
      "GET /api/functions": () => json(state.help),
      "POST /api/week/plans/412/accept": () => json(become("taken")),
      "POST /api/week/plans/412/skip": () => {
        become("skipped");
        return empty(204);
      },
      "POST /api/week/plans/412/reopen": () => json(become("open")),
      "PUT /api/week/plans/412/looked": () => empty(204),
      "PUT /api/functions/planning": (body) => {
        const on = (body as { on: boolean }).on;
        state.help = withPlanning(state.help, { on, chosen: true, ask: false, paused: false });
        // help off: the message is not served; on again: what the plan's row says (H16, H26)
        state.week = { ...state.week, message: on ? weekFixture("skipped").message : null };
        return json(state.help);
      },
      ...over,
    },
    { date: () => state.today },
  );
  const calls = () => s.fetch.calls().filter((c) => /plans\/412|functions\/planning/.test(c));
  const bodies = (path: string) => s.fetch.mock.calls.filter((c) => c[0] === path).map((c) => JSON.parse(String((c[1] as RequestInit).body)) as unknown);
  const reads = () => s.fetch.calls().filter((c) => c.startsWith("GET /api/week")).length;
  return { state, become, calls, bodies, reads, fetch: s.fetch };
}

// ---- time ----------------------------------------------------------------------------------------------------------------

let clock = 10_000;
/** `performance.now` in the test's hands (the 400 ms rest of new controls). Call in beforeEach. */
export function stubClock(at = `${SUNDAY}T18:30:00`): void {
  clock = 10_000;
  vi.useFakeTimers({ toFake: ["Date"] });
  vi.setSystemTime(new Date(at));
  vi.spyOn(performance, "now").mockImplementation(() => clock);
}
export const rest = (ms = 500): void => {
  clock += ms;
};
export const scrollTo = (y: number): void => {
  Object.defineProperty(window, "scrollY", { value: y, configurable: true });
};
export const setHidden = (hidden: boolean): void => {
  Object.defineProperty(document, "visibilityState", { value: hidden ? "hidden" : "visible", configurable: true });
};
export const settle = (ms = 30) => act(async () => void (await new Promise((r) => setTimeout(r, ms))));

// ---- Vandaag -------------------------------------------------------------------------------------------------------------

/** Vandaag opened; waits until the first weeks have landed. */
export async function visit(): Promise<ReturnType<typeof render>> {
  const r = render(<TodayView />);
  await screen.findByRole("heading", { level: 1 });
  await settle();
  rest();
  return r;
}
/** The tab goes away and comes back (H22): both weeks are read again. */
export async function comeBack(at?: string): Promise<void> {
  setHidden(true);
  document.dispatchEvent(new Event("visibilitychange"));
  if (at) vi.setSystemTime(new Date(at));
  setHidden(false);
  await act(async () => void document.dispatchEvent(new Event("visibilitychange")));
  await settle();
  rest();
}

export const card = (): HTMLElement | null => screen.queryByTestId("week-message");
export const face = (): string | undefined => card()?.dataset.face;
export const inCard = () => within(card() as HTMLElement);
export const text = (): string => plain(card()?.textContent);
export const btn = (name: string) => inCard().getByRole("button", { name });
export const noBtn = (name: string) => inCard().queryByRole("button", { name });
export const link = (name: string) => inCard().getByRole("link", { name: new RegExp(name) });
export const tap = async (el: HTMLElement) => {
  await userEvent.setup().click(el);
  await settle();
  rest();
};
export const line = () => card()?.querySelector(".pl-done") as HTMLElement | null;
export const failed = () => card()?.querySelector(".pl-fail") ?? null;
export const waitFace = (f: string) => waitFor(() => expect(face()).toBe(f));

/** A route that waits; `release` answers it. */
export function held() {
  const h: { release: (r: Response | Error) => Promise<void>; asked: number } = { release: async () => undefined, asked: 0 };
  const route = () =>
    new Promise<Response>((res, rej) => {
      h.asked += 1;
      h.release = async (r) => {
        await act(async () => {
          if (r instanceof Error) rej(r);
          else res(r);
        });
        await settle();
        rest();
      };
    });
  return { h, route };
}

/** A change proposal of this week's plan, for the day the page is on. */
export const changeProposal = (): CoachProposal => proposal({ workout: { date: MONDAY, start: "18:00", kind: "RUN", title: "Hardlopen", intensity: "EASY", minutes: 35 } });
