// ADR 0035 section 12 (issue #362), the web: something small at a very low score, in the complete card of today. The table of states is section 12.12.
// The days are the server's own `battery-exercise-*` fixtures of docs/adr/0035-fixtures/ (2026-12-07, clock 15:00Z = 16:00 in Amsterdam; a Lichaam of 25) where one
// exists for the state; a state it has no fixture for (another part or number) is its offered day with the `exercise` changed.
// The fake server keeps one state and answers an exercise PUT as the table of §12.6 says; an answer can be held (the write is stored, its 200 comes later),
// lost (stored, no answer) or refused (not stored). A read that was sent before a write carries the day as it was then.
process.env.TZ = "Europe/Amsterdam";

import { act, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { EnergyDayView } from "@/components/energy/EnergyDayView";
import { ApiError, parseBatteries, putEnergyExercise } from "@/lib/api";
import { dictionaries } from "@/lib/i18n";
import { json } from "../week/fixtures";
import { clock, fixture35 } from "./dayFixtures";

vi.mock("next/navigation", () => ({ usePathname: () => "/energie", useRouter: () => ({ push: vi.fn(), refresh: vi.fn() }) }));

const e = dictionaries.en.energy.words as Record<string, string>;
const b = dictionaries.en.batteries.words as Record<string, string>;

type Day = Record<string, unknown>;
type Ex = { part: string; number: number; state: string };
type Call = { method: string; path: string; body: Record<string, unknown> | undefined };
/** An answer that waits (`release`), is lost after it was stored (an Error), or is refused (a Response, nothing stored). */
type Custom = Promise<void> | Error | Response | undefined;

const hold = () => {
  let release: () => void = () => undefined;
  const p = new Promise<void>((r) => (release = () => r()));
  return { p, release };
};

const items = (from: Record<string, unknown>) => from.items as { key: string; battery: string; anchor: boolean; answer: number | null }[];
/** The oracle of ADR 0035 section 1.5: the mean of a part's answers x 25, rounded half up, null below two. */
function afterAnswer(from: Record<string, unknown>, patch: { answers?: Record<string, number | null>; overLimit?: boolean | null }) {
  const list = items(from).map((i) => (patch.answers && i.key in patch.answers ? { ...i, answer: patch.answers[i.key] } : i));
  const overLimit = patch.overLimit !== undefined ? patch.overLimit : (from.overLimit as boolean | null);
  const score = (part: string) => {
    const a = list.filter((i) => i.battery === part).flatMap((i) => (i.answer === null ? [] : [i.answer]));
    return a.length < 2 ? null : Math.floor((a.reduce((sum, x) => sum + x, 0) * 25) / a.length + 0.5);
  };
  const scores = { BODY: score("BODY"), FEELING: score("FEELING"), MIND: score("MIND") };
  return { ...from, items: list, scores, overLimit, answered: list.filter((i) => i.answer !== null).length + (overLimit === null ? 0 : 1), complete: Object.values(scores).every((s) => s !== null) };
}

/** What the server does with a sent state (ADR 0035 section 12.6, the table). */
function applyExercise(ex: Ex, body: Record<string, unknown>): Ex {
  const st = ex.state;
  if (body.state === "OPENED") return st === "NEVER" ? ex : { ...ex, state: "OPENED", number: body.number as number };
  if (body.state === "NOT_NOW") return st === "OFFERED" ? { ...ex, state: "NOT_NOW" } : ex;
  if (body.state === "NEVER") return { ...ex, state: "NEVER" };
  return st === "NOT_NOW" || st === "NEVER" ? { ...ex, state: "OFFERED" } : ex;
}

/** A complete card of today with a Lichaam of 25 and the exercise the server serves for it. `exercise: null` = the server serves none. */
function lowDay(o: { exercise?: Ex | null; reminder?: boolean; over?: boolean } = {}): Day {
  const ex = o.exercise === undefined ? { part: "BODY", number: 1, state: "OFFERED" } : o.exercise;
  // The server's own fixture where it has one for this exercise; anything else is its offered day with the exercise changed.
  const real = REAL.find((r) => ex !== null && r.part === ex.part && r.number === ex.number && r.state === ex.state);
  const d = structuredClone(fixture35(real ? real.file : "battery-exercise-offered")) as Day;
  const bt = d.batteries as Record<string, unknown>;
  if (ex) bt.exercise = ex;
  else delete bt.exercise;
  if (o.reminder) d.askReminderAt = "20:00";
  // the server's fixtures leave "Over your limit" unanswered (the flow then opens on it); `over` answers it, as a person who has been through the check did
  if (o.over) Object.assign(bt, { overLimit: true, answered: 10 });
  return d;
}
/** The server's fixtures of ADR 0035 section 12 (docs/adr/0035-fixtures/battery-exercise-*.json): a card of 2026-12-07 with a Lichaam of 25. */
const REAL = [
  { file: "battery-exercise-offered", part: "BODY", number: 1, state: "OFFERED" },
  { file: "battery-exercise-opened", part: "BODY", number: 2, state: "OPENED" },
  { file: "battery-exercise-not-now", part: "BODY", number: 1, state: "NOT_NOW" },
  { file: "battery-exercise-never", part: "BODY", number: 1, state: "NEVER" },
];
const withExercise = (d: Day, ex: Ex | null): Day => {
  const bt = { ...(d.batteries as Record<string, unknown>) };
  if (ex) bt.exercise = ex;
  else delete bt.exercise;
  return { ...d, batteries: bt };
};

type Opts = {
  /** The answer to the n-th exercise PUT (1-based). */
  exercise?: (body: Record<string, unknown>, n: number) => Custom;
  /** The answer to the n-th PUT of the check's answers. */
  answers?: (body: Record<string, unknown>, n: number) => Custom;
  /** The answer to the n-th read of the day. */
  read?: (n: number) => Promise<void> | undefined;
  /** The answer to the PUT of the reminder. */
  reminder?: Error;
};

function server(first: Day, opts: Opts = {}) {
  const calls: Call[] = [];
  const s = { day: structuredClone(first) };
  let reads = 0;
  let exercisePuts = 0;
  let answerPuts = 0;
  vi.stubGlobal(
    "fetch",
    vi.fn(async (path: string, init?: RequestInit) => {
      const method = init?.method ?? "GET";
      const call: Call = { method, path, body: init?.body ? (JSON.parse(String(init.body)) as Record<string, unknown>) : undefined };
      calls.push(call);
      const custom = async (c: Custom, snapshot: string) => {
        if (c instanceof Error) throw c;
        if (c instanceof Response) return c.clone();
        await c;
        return json(JSON.parse(snapshot));
      };
      if (method === "GET" && path.startsWith("/api/energy/day")) {
        reads++;
        const sent = JSON.stringify(s.day); // the day as it is when the read is sent
        await opts.read?.(reads);
        return json(JSON.parse(sent));
      }
      if (method === "GET" && path === "/api/energy/categories") return json({ fixed: [], own: [], ownMax: 5 });
      if (method === "PUT" && path.startsWith("/api/energy/exercise/")) {
        const n = ++exercisePuts;
        const answer = opts.exercise?.(call.body ?? {}, n);
        const bt = s.day.batteries as Record<string, unknown>;
        if (!(answer instanceof Response) && bt.exercise) bt.exercise = applyExercise(bt.exercise as Ex, call.body ?? {});
        return custom(answer, JSON.stringify(bt));
      }
      if (method === "PUT" && path.startsWith("/api/energy/batteries/")) {
        const n = ++answerPuts;
        const answer = opts.answers?.(call.body ?? {}, n);
        if (!(answer instanceof Response)) {
          const next = afterAnswer(s.day.batteries as Record<string, unknown>, call.body ?? {}) as Record<string, unknown>;
          // the server serves no exercise for a day that is not complete, or whose part is not low any more
          const scores = next.scores as Record<string, number | null>;
          if (!next.complete || (scores.BODY ?? 100) > 25) delete next.exercise;
          s.day.batteries = next;
        }
        return custom(answer, JSON.stringify(s.day.batteries));
      }
      if (method === "PUT" && path === "/api/notifications/day-check") {
        if (opts.reminder) throw opts.reminder;
        delete s.day.askReminderAt;
        return json(fixture35("notifications-day-check-on"));
      }
      return json({ code: "NOT_MOCKED" }, 404);
    }),
  );
  return {
    s,
    calls,
    exercisePuts: () => calls.filter((c) => c.method === "PUT" && c.path.startsWith("/api/energy/exercise/")),
    reads: () => calls.filter((c) => c.method === "GET" && c.path.startsWith("/api/energy/day")),
  };
}

const mount = async (props: { date?: string } = {}) => {
  const view = render(<EnergyDayView {...props} />);
  await waitFor(() => expect(view.container.querySelector("[aria-busy]")).toBeNull());
  return view;
};
const settle = () => act(async () => undefined);
const returnToPage = async () => {
  document.dispatchEvent(new Event("visibilitychange"));
  await settle();
};
const cardEl = () => screen.getByRole("heading", { name: b["battery.title"] }).closest("section") as HTMLElement;
const heading = () => screen.getByRole("heading", { name: b["battery.title"] });
const lead = b["battery.small.lead"];
const group = () => screen.queryByRole("group", { name: lead });
const rowOf = (part: string, n: number) => screen.getByRole("button", { name: new RegExp(`^${b[`battery.small.${part}.${n}.title`]}`) });
const body1 = () => rowOf("BODY", 1);
const verb = (key: string) => screen.getByRole("button", { name: b[`battery.small.${key}`] });
const askGroup = () => screen.queryByRole("group", { name: b["battery.remind.ask"] });
const dialog = () => within(screen.getByRole("dialog", { name: b["battery.title"] }));
const FOLLOWING = Node.DOCUMENT_POSITION_FOLLOWING;
const remindSub = () => screen.queryByText(b["battery.remind.sub"].replace("{time}", "20:00"));

beforeEach(() => {
  clock("2026-12-07T15:00:00Z");
  window.history.replaceState({}, "", "/energie");
});
afterEach(() => {
  vi.restoreAllMocks();
  vi.useRealTimers();
  vi.unstubAllGlobals();
});

describe("the contract (12.5, 12.6): what is read and what is sent", () => {
  const base = () => (lowDay().batteries as Record<string, unknown>) ?? {};
  it("the exercise is read as one object; a part, a state or a number the client does not know leaves it out and never fails the day", () => {
    expect(parseBatteries(base())?.exercise).toEqual({ part: "BODY", number: 1, state: "OFFERED" });
    for (const bad of [{ part: "HEART", number: 1, state: "OFFERED" }, { part: "BODY", number: 1, state: "SEEN" }, { part: "BODY", number: 0, state: "OFFERED" }, { part: "BODY", number: 5, state: "OFFERED" }, { part: "BODY", number: 2.5, state: "OFFERED" }, { part: "BODY", number: "2", state: "OFFERED" }, null, "BODY"]) {
      const parsed = parseBatteries({ ...base(), exercise: bad });
      expect(parsed).not.toBeNull();
      expect(parsed).not.toHaveProperty("exercise");
    }
    expect(parseBatteries({ ...base(), exercise: undefined })).not.toHaveProperty("exercise");
  });

  it("the PUT goes to /api/energy/exercise/{date} with state, part and number, and answers batteries", async () => {
    const api = server(lowDay());
    const saved = await putEnergyExercise("2026-12-07", { state: "OPENED", part: "BODY", number: 2 });
    expect(api.calls[0]).toEqual({ method: "PUT", path: "/api/energy/exercise/2026-12-07", body: { state: "OPENED", part: "BODY", number: 2 } });
    expect(saved.exercise).toEqual({ part: "BODY", number: 2, state: "OPENED" });
  });

  it("the server's own fixtures are read as they are: the five days, the 200 of a PUT, and the two refusals as failures that carry their status", async () => {
    const want: [string, { part: string; number: number; state: string }][] = [
      ["battery-exercise-offered", { part: "BODY", number: 1, state: "OFFERED" }],
      ["battery-exercise-opened", { part: "BODY", number: 2, state: "OPENED" }],
      ["battery-exercise-two", { part: "FEELING", number: 1, state: "OFFERED" }],
      ["battery-exercise-not-now", { part: "BODY", number: 1, state: "NOT_NOW" }],
      ["battery-exercise-never", { part: "BODY", number: 1, state: "NEVER" }],
    ];
    for (const [file, ex] of want) expect(parseBatteries((fixture35(file) as Day).batteries)?.exercise).toEqual(ex);
    expect(parseBatteries(fixture35("battery-exercise-put-200"))?.exercise).toEqual({ part: "BODY", number: 2, state: "OPENED" });
    for (const [file, status] of [["battery-exercise-put-invalid", 400], ["battery-exercise-gone", 409]] as const) {
      vi.stubGlobal("fetch", vi.fn(async () => new Response(JSON.stringify(fixture35(file)), { status, headers: { "content-type": "application/json" } })));
      await expect(putEnergyExercise("2026-12-07", { state: "OPENED", part: "BODY", number: 2 })).rejects.toMatchObject({ status });
    }
  });

  it("it has a time limit of 15 s: out of time is a failure", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn((_path: string, init?: RequestInit) => new Promise((_res, rej) => init?.signal?.addEventListener("abort", () => rej(new DOMException("aborted", "AbortError"))))),
    );
    let failure: unknown = null;
    void putEnergyExercise("2026-12-07", { state: "NOT_NOW", part: "BODY", number: 1 }).catch((x: unknown) => (failure = x));
    await vi.advanceTimersByTimeAsync(14_900);
    expect(failure).toBeNull();
    await vi.advanceTimersByTimeAsync(200);
    expect(failure).toBeInstanceOf(ApiError);
  });
});

describe("where it stands (12.12 'the block appears'): the complete card of today and nowhere else", () => {
  it("offered: lead, the row closed (title, time) and 'Not now'; between the over-limit line and 'Change'; nothing sent, no focus; the reminder question waits", async () => {
    const api = server(lowDay({ reminder: true, over: true }));
    await mount();
    const g = screen.getByRole("group", { name: lead });
    expect(within(g).getByText(lead)).toBeInTheDocument();
    const row = body1();
    expect(row).toHaveAttribute("aria-expanded", "false");
    expect(row).toHaveTextContent(b["battery.small.BODY.1.time"]);
    expect(within(g).getAllByRole("button").map((x) => x.textContent)).toEqual([`${b["battery.small.BODY.1.title"]}${b["battery.small.BODY.1.time"]}`, b["battery.small.notNow"]]);
    expect(within(g).queryByText(b["battery.small.BODY.1.text"])).toBeNull();
    const over = within(cardEl()).getByText(e["energy.check.answer.overYes"]);
    const change = screen.getByRole("button", { name: b["battery.card.change"] });
    expect(over.compareDocumentPosition(g) & FOLLOWING).toBeTruthy();
    expect(g.compareDocumentPosition(change) & FOLLOWING).toBeTruthy();
    expect(document.activeElement).toBe(document.body);
    expect(api.exercisePuts()).toHaveLength(0);
    expect(askGroup()).toBeNull(); // the question about the reminder waits while the block is there
    expect(remindSub()).toBeNull();
  });

  it.each([
    ["Gisteren", () => ({ ...lowDay(), date: "2026-12-06" }), { date: "2026-12-06" }],
    ["a partial card", () => ({ ...lowDay(), batteries: { ...(lowDay().batteries as object), complete: false, answered: 8 } }), {}],
    ["a day that is not editable", () => ({ ...lowDay(), batteries: { ...(lowDay().batteries as object), editable: false } }), {}],
    ["a server without `exercise`", () => lowDay({ exercise: null }), {}],
  ])("nothing is drawn for %s", async (_k, day, props) => {
    const api = server(day() as Day);
    await mount(props);
    expect(group()).toBeNull();
    expect(screen.queryByText(lead)).toBeNull();
    expect(screen.queryByText(b["battery.small.aside"])).toBeNull();
    expect(api.exercisePuts()).toHaveLength(0);
  });

  it("nothing is drawn when the consent is gone: the page asks for it and shows no card", async () => {
    server({ ...lowDay(), state: "CONSENT_MISSING" });
    await mount();
    expect(screen.getByText(e["energy.consentMissing"])).toBeInTheDocument();
    expect(screen.queryByText(lead)).toBeNull();
  });

  it("the block goes with a read that leaves `exercise` out: the question about the reminder comes back; a read with the same exercise changes nothing", async () => {
    const api = server(lowDay({ reminder: true }));
    await mount();
    expect(askGroup()).toBeNull();
    await returnToPage();
    expect(group()).not.toBeNull();
    api.s.day = withExercise(api.s.day, null);
    await returnToPage();
    expect(group()).toBeNull();
    expect(askGroup()).not.toBeNull();
    expect(remindSub()).not.toBeNull();
  });

  it("another date (midnight): the page that was open reads the new day and no block is there", async () => {
    const api = server(lowDay());
    await mount();
    fireEvent.click(body1());
    await settle();
    api.s.day = { ...lowDay({ exercise: null }), date: "2026-12-08" };
    await returnToPage();
    expect(group()).toBeNull();
    expect(screen.queryByText(b["battery.small.BODY.1.text"])).toBeNull();
  });

  it("'What is this?' has the sentence about the exercise as its last, with the block in OFFERED, OPENED and NOT_NOW, but not beside NEVER and not without a block", async () => {
    for (const [state, has] of [["OFFERED", true], ["OPENED", true], ["NOT_NOW", true], ["NEVER", false]] as const) {
      server(lowDay({ exercise: { part: "BODY", number: 1, state } }));
      const view = await mount();
      const explain = within(cardEl()).getByText(e["energy.explain"]).closest("details") as HTMLElement;
      expect(within(explain).queryByText(b["battery.small.explain"]) !== null).toBe(has);
      if (has) expect(explain.querySelector(".ui-explain-body")?.lastElementChild).toHaveTextContent(b["battery.small.explain"]);
      view.unmount();
    }
    server(lowDay({ exercise: null }));
    await mount();
    expect(screen.queryByText(b["battery.small.explain"])).toBeNull();
  });
});

describe("the row (12.12 'tap the row', 'Liever iets anders'): silent writes", () => {
  it("a tap opens it at once, sends OPENED with the number, and waits for nothing: nothing is disabled, a second tap closes it, focus stays on the row", async () => {
    const held = hold();
    const api = server(lowDay(), { exercise: () => held.p });
    await mount();
    const row = body1();
    row.focus();
    fireEvent.click(row);
    expect(row).toHaveAttribute("aria-expanded", "true");
    expect(screen.getByText(b["battery.small.BODY.1.text"])).toBeInTheDocument();
    expect(screen.getByText(b["battery.small.free"])).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: b["battery.small.notNow"] })).toBeNull();
    expect(screen.getByRole("button", { name: b["battery.small.other"] })).toBeInTheDocument();
    await waitFor(() => expect(api.exercisePuts()).toHaveLength(1));
    expect(api.exercisePuts()[0].body).toEqual({ state: "OPENED", part: "BODY", number: 1 });
    // the answer has not come: nothing is disabled, and focus is where it was
    expect(row).not.toHaveAttribute("aria-disabled");
    expect(screen.getByRole("button", { name: b["battery.small.other"] })).not.toHaveAttribute("aria-disabled");
    expect(row).toHaveFocus();
    fireEvent.click(row); // closes, sends nothing
    expect(row).toHaveAttribute("aria-expanded", "false");
    expect(screen.queryByText(b["battery.small.BODY.1.text"])).toBeNull();
    expect(row).toHaveFocus();
    expect(api.exercisePuts()).toHaveLength(1);
    await act(async () => held.release());
    // its 200 is silent: still closed, and after opening, 'Not now' is not offered again (lead and row only)
    expect(row).toHaveAttribute("aria-expanded", "false");
    expect(screen.queryByRole("button", { name: b["battery.small.notNow"] })).toBeNull();
    expect(within(group() as HTMLElement).getAllByRole("button")).toHaveLength(1);
    expect(row).toHaveFocus();
  });

  it("in the state OPENED (opened in an earlier visit): lead and row only; opening and closing send nothing", async () => {
    const api = server(lowDay({ exercise: { part: "BODY", number: 2, state: "OPENED" } }));
    await mount();
    const g = group() as HTMLElement;
    expect(within(g).getAllByRole("button")).toHaveLength(1);
    expect(screen.queryByRole("button", { name: b["battery.small.notNow"] })).toBeNull();
    fireEvent.click(rowOf("BODY", 2));
    expect(screen.getByText(b["battery.small.BODY.2.text"])).toBeInTheDocument();
    fireEvent.click(rowOf("BODY", 2));
    expect(screen.queryByText(b["battery.small.BODY.2.text"])).toBeNull();
    await settle();
    expect(api.exercisePuts()).toHaveLength(0);
  });

  it("'Show me something else': the next number at once, it stays open, OPENED goes with it, focus goes to the row; after 4 comes 1", async () => {
    const held = hold();
    const api = server(lowDay({ exercise: { part: "BODY", number: 3, state: "OFFERED" } }), { exercise: (_b, n) => (n === 2 ? held.p : undefined) });
    await mount();
    fireEvent.click(rowOf("BODY", 3));
    await settle();
    const other = screen.getByRole("button", { name: b["battery.small.other"] });
    other.focus();
    fireEvent.click(other);
    expect(screen.getByText(b["battery.small.BODY.4.text"])).toBeInTheDocument(); // before the answer
    expect(rowOf("BODY", 4)).toHaveAttribute("aria-expanded", "true");
    expect(rowOf("BODY", 4)).toHaveFocus();
    await waitFor(() => expect(api.exercisePuts()).toHaveLength(2));
    expect(api.exercisePuts()[1].body).toEqual({ state: "OPENED", part: "BODY", number: 4 });
    fireEvent.click(screen.getByRole("button", { name: b["battery.small.other"] }));
    expect(screen.getByText(b["battery.small.BODY.1.text"])).toBeInTheDocument();
    await waitFor(() => expect(api.exercisePuts()).toHaveLength(3));
    expect(api.exercisePuts()[2].body).toEqual({ state: "OPENED", part: "BODY", number: 1 });
    await act(async () => held.release());
    expect(rowOf("BODY", 1)).toHaveAttribute("aria-expanded", "true"); // the person's own number stays
  });

  it("the row scrolls into view only when it is not in view", async () => {
    const scroll = vi.fn();
    HTMLElement.prototype.scrollIntoView = scroll;
    server(lowDay());
    await mount();
    fireEvent.click(body1());
    await settle();
    fireEvent.click(screen.getByRole("button", { name: b["battery.small.other"] }));
    expect(scroll).not.toHaveBeenCalled(); // jsdom: every box is at 0, in view
    const row = rowOf("BODY", 2);
    vi.spyOn(row, "getBoundingClientRect").mockReturnValue({ top: window.innerHeight + 40, bottom: window.innerHeight + 96, left: 0, right: 100, width: 100, height: 56, x: 0, y: 0, toJSON: () => ({}) });
    fireEvent.click(screen.getByRole("button", { name: b["battery.small.other"] }));
    expect(scroll).toHaveBeenCalledTimes(1);
    expect(scroll.mock.calls[0][0]).toMatchObject({ block: "nearest" });
    Reflect.deleteProperty(HTMLElement.prototype, "scrollIntoView");
  });

  it("a failed OPENED says nothing: no line, no alert, the row stays open; one read follows", async () => {
    const api = server(lowDay(), { exercise: () => new Response(null, { status: 500 }) });
    await mount();
    const reads = api.reads().length;
    fireEvent.click(body1());
    await waitFor(() => expect(api.reads().length).toBe(reads + 1));
    await settle();
    expect(screen.queryByRole("alert")).toBeNull();
    expect(screen.queryByText(e["energy.saveFailed"])).toBeNull();
    expect(body1()).toHaveAttribute("aria-expanded", "true");
    expect(screen.getByText(b["battery.small.BODY.1.text"])).toBeInTheDocument();
    expect(api.exercisePuts()).toHaveLength(1); // and it is not sent again
  });

  it("two silent writes, the second lands first and fails (out of order): the page keeps the person's own number and stays open; the older 200 is dropped and one read follows", async () => {
    const first = hold();
    const api = server(lowDay(), { exercise: (_b, n) => (n === 1 ? first.p : new Response(null, { status: 500 })) });
    await mount();
    fireEvent.click(body1()); // PUT 1: OPENED, number 1, held
    await waitFor(() => expect(api.exercisePuts()).toHaveLength(1));
    fireEvent.click(screen.getByRole("button", { name: b["battery.small.other"] })); // PUT 2: number 2, refused
    await waitFor(() => expect(api.exercisePuts()).toHaveLength(2));
    await settle();
    expect(rowOf("BODY", 2)).toHaveAttribute("aria-expanded", "true");
    const reads = api.reads().length;
    await act(async () => first.release()); // the older 200 lands last: the server holds number 1 now
    await waitFor(() => expect(api.reads().length).toBe(reads + 1));
    await settle();
    expect(rowOf("BODY", 2)).toHaveAttribute("aria-expanded", "true"); // the person's own number, open
    expect(screen.getByText(b["battery.small.BODY.2.text"])).toBeInTheDocument();
    expect(screen.queryByRole("alert")).toBeNull();
    expect(api.exercisePuts()).toHaveLength(2); // nothing is sent again
  });

  it("'Show me something else' overtaken by an answer of the check (out of order): only the newest 200 applies, the older one is dropped, one read follows", async () => {
    const slow = hold();
    const api = server(lowDay({ over: true }), { exercise: (_b, n) => (n === 2 ? slow.p : undefined) });
    await mount();
    fireEvent.click(body1());
    await settle();
    fireEvent.click(screen.getByRole("button", { name: b["battery.small.other"] })); // PUT 2 (number 2), held
    await waitFor(() => expect(api.exercisePuts()).toHaveLength(2));
    // the person changes an answer of the check after it: Mind 75 -> 83
    fireEvent.click(screen.getByRole("button", { name: b["battery.card.change"] }));
    await screen.findByRole("dialog");
    for (let i = 0; i < 6; i++) fireEvent.click(dialog().getByRole("button", { name: b["battery.step.next"] })); // the first six are answered: 'Next' sends nothing
    await settle();
    fireEvent.click(dialog().getAllByRole("radio")[4]); // MIND_CLEAR: 3 -> 4
    await waitFor(() => expect(api.calls.filter((c) => c.path.startsWith("/api/energy/batteries/") && c.method === "PUT")).toHaveLength(1));
    await settle();
    const score = (part: string, n: number) => b["battery.score.alt"].replace("{part}", part).replace("{n}", String(n));
    expect(screen.getByText(score(b["battery.name.MIND"], 83))).toBeInTheDocument();
    const reads = api.reads().length;
    await act(async () => slow.release()); // the older answer lands last: it carries the day before the answer
    expect(screen.getByText(score(b["battery.name.MIND"], 83))).toBeInTheDocument(); // not taken over
    await waitFor(() => expect(api.reads().length).toBe(reads + 1)); // it owes one read
    expect(rowOf("BODY", 2)).toHaveAttribute("aria-expanded", "true");
  });
});

describe("the verbs (12.12): said writes", () => {
  it("'Not now': busy at once (verb and row announced as disabled, still focusable, taps ignored, focus stays), the line only when the day says so, then focus goes to the line", async () => {
    const held = hold();
    const api = server(lowDay(), { exercise: () => held.p });
    await mount();
    const notNow = verb("notNow");
    notNow.focus();
    fireEvent.click(notNow);
    expect(notNow).toHaveAttribute("aria-disabled", "true");
    expect(body1()).toHaveAttribute("aria-disabled", "true");
    expect(notNow).toHaveFocus();
    expect(screen.queryByText(b["battery.small.aside"])).toBeNull(); // said only when the day says so
    fireEvent.click(notNow); // ignored
    fireEvent.click(body1()); // ignored: still closed
    expect(body1()).toHaveAttribute("aria-expanded", "false");
    await waitFor(() => expect(api.exercisePuts()).toHaveLength(1));
    expect(api.exercisePuts()[0].body).toEqual({ state: "NOT_NOW", part: "BODY", number: 1 });
    expect(notNow).toHaveFocus();
    await act(async () => held.release());
    const line = screen.getByText(b["battery.small.aside"]);
    expect(line).toHaveFocus();
    expect(line).toHaveAttribute("role", "status");
    expect(within(line.parentElement as HTMLElement).getAllByRole("button").map((x) => x.textContent)).toEqual([b["battery.small.undo"], b["battery.small.never"]]);
    expect(screen.queryByText(b["battery.small.BODY.1.title"])).toBeNull();
    expect(api.exercisePuts()).toHaveLength(1);
  });

  it("'Not now' opened elsewhere meanwhile: the 200 says OPENED, so that is drawn: the row, focus to it", async () => {
    const api = server(lowDay(), { exercise: () => undefined });
    await mount();
    api.s.day = withExercise(api.s.day, { part: "BODY", number: 1, state: "OPENED" }); // another device opened it: the server keeps that over a late 'Not now'
    const notNow = verb("notNow");
    notNow.focus();
    fireEvent.click(notNow);
    await waitFor(() => expect(body1()).toHaveFocus());
    expect(screen.queryByText(b["battery.small.aside"])).toBeNull();
    expect(within(group() as HTMLElement).getAllByRole("button")).toHaveLength(1);
  });

  it("from the NOT_NOW line: 'Undo' puts the row back, closed, focus to it; 'Never show again' says so, with 'Undo' only, focus to the line", async () => {
    const api = server(lowDay({ exercise: { part: "BODY", number: 1, state: "NOT_NOW" } }));
    await mount();
    expect(screen.getByText(b["battery.small.aside"])).toBeInTheDocument();
    verb("undo").focus();
    fireEvent.click(verb("undo"));
    await waitFor(() => expect(body1()).toHaveFocus());
    expect(api.exercisePuts()[0].body).toEqual({ state: "OFFERED", part: "BODY", number: 1 });
    expect(body1()).toHaveAttribute("aria-expanded", "false");
    expect(verb("notNow")).toBeInTheDocument();
    // and again to the line, then never
    fireEvent.click(verb("notNow"));
    const line = await screen.findByText(b["battery.small.aside"]);
    await waitFor(() => expect(line).toHaveFocus());
    verb("never").focus();
    fireEvent.click(verb("never"));
    const off = await screen.findByText(b["battery.small.off"]);
    await waitFor(() => expect(off).toHaveFocus());
    expect(api.exercisePuts().map((c) => c.body?.state)).toEqual(["OFFERED", "NOT_NOW", "NEVER"]);
    expect(within(off.parentElement as HTMLElement).getAllByRole("button").map((x) => x.textContent)).toEqual([b["battery.small.undo"]]);
    expect(screen.queryByText(b["battery.small.explain"])).toBeNull(); // the two would contradict
  });

  it("from the NEVER line (switch off): 'Undo' puts the row back, closed, focus to it", async () => {
    const api = server(lowDay({ exercise: { part: "BODY", number: 1, state: "NEVER" } }));
    await mount();
    verb("undo").focus();
    fireEvent.click(verb("undo"));
    await waitFor(() => expect(body1()).toHaveFocus());
    expect(api.exercisePuts()[0].body).toEqual({ state: "OFFERED", part: "BODY", number: 1 });
    expect(screen.queryByText(b["battery.small.off"])).toBeNull();
  });

  it("every verb is described by its row or line ('Undo' can stand on the page twice)", async () => {
    server(lowDay());
    await mount();
    const id = verb("notNow").getAttribute("aria-describedby") as string;
    expect(document.getElementById(id)).toBe(body1());
    fireEvent.click(verb("notNow"));
    await screen.findByText(b["battery.small.aside"]);
    const line = screen.getByText(b["battery.small.aside"]);
    expect(verb("undo").getAttribute("aria-describedby")).toBe(line.id);
    expect(verb("never").getAttribute("aria-describedby")).toBe(line.id);
  });

  it("a failed 'Not now': 'Not saved.' and 'Try again' under the verbs, the row kept, one read follows; 'Try again' sends the same write, busy, focus to the verb; then the line", async () => {
    const held = hold();
    const api = server(lowDay(), { exercise: (_b, n) => (n === 1 ? new Response(null, { status: 500 }) : held.p) });
    await mount();
    const reads = api.reads().length;
    verb("notNow").focus();
    fireEvent.click(verb("notNow"));
    const alert = await screen.findByRole("alert");
    expect(alert).toHaveTextContent(e["energy.saveFailed"]);
    await waitFor(() => expect(api.reads().length).toBe(reads + 1));
    expect(body1()).toBeInTheDocument();
    expect(verb("notNow")).not.toHaveAttribute("aria-disabled");
    expect(alert.parentElement?.lastElementChild).toBe(alert); // last in the block, under the verbs
    expect(within(alert).getByRole("button", { name: e["energy.retry"] })).toBeInTheDocument();
    fireEvent.click(within(alert).getByRole("button", { name: e["energy.retry"] }));
    await waitFor(() => expect(api.exercisePuts()).toHaveLength(2));
    expect(api.exercisePuts()[1].body).toEqual(api.exercisePuts()[0].body);
    expect(screen.queryByRole("alert")).toBeNull();
    expect(verb("notNow")).toHaveAttribute("aria-disabled", "true");
    expect(verb("notNow")).toHaveFocus();
    await act(async () => held.release());
    expect(screen.getByText(b["battery.small.aside"])).toBeInTheDocument();
    expect(screen.queryByRole("alert")).toBeNull();
  });

  it("any other tap in the block while it says 'Not saved.': the failure goes, the tap does what it does", async () => {
    const api = server(lowDay(), { exercise: (_b, n) => (n === 1 ? new Response(null, { status: 500 }) : undefined) });
    await mount();
    fireEvent.click(verb("notNow"));
    await screen.findByRole("alert");
    fireEvent.click(body1());
    expect(screen.queryByRole("alert")).toBeNull();
    expect(body1()).toHaveAttribute("aria-expanded", "true");
    await waitFor(() => expect(api.exercisePuts().map((c) => c.body?.state)).toEqual(["NOT_NOW", "OPENED"]));
  });

  it("'Not now' stored but its answer lost (out of order): the read that follows shows the line, and no failure is said", async () => {
    const api = server(lowDay(), { exercise: () => new Error("network") });
    await mount();
    verb("notNow").focus();
    fireEvent.click(verb("notNow"));
    expect(await screen.findByText(b["battery.small.aside"])).toBeInTheDocument();
    await settle();
    expect(screen.queryByText(e["energy.saveFailed"])).toBeNull();
    expect(screen.queryByRole("alert")).toBeNull();
    expect(api.exercisePuts()).toHaveLength(1);
  });

  it("a read under way when 'Not now' is tapped (out of order) never takes the line away: it was sent before the write", async () => {
    const slowRead = hold();
    const api = server(lowDay(), { read: (n) => (n === 2 ? slowRead.p : undefined) });
    await mount();
    await returnToPage(); // read 2 is sent and held: it carries the day as it is now, OFFERED
    expect(api.reads()).toHaveLength(2);
    fireEvent.click(verb("notNow"));
    expect(await screen.findByText(b["battery.small.aside"])).toBeInTheDocument();
    await act(async () => slowRead.release());
    expect(screen.getByText(b["battery.small.aside"])).toBeInTheDocument();
    expect(screen.queryByText(b["battery.small.BODY.1.title"])).toBeNull();
  });

  it("its 200 dropped as older (an answer of the check was sent after it): the busy ends, no failure line; the line comes with what lands last", async () => {
    const heldExercise = hold();
    const heldAnswer = hold();
    const api = server(lowDay({ over: true }), { exercise: () => heldExercise.p, answers: () => heldAnswer.p });
    await mount();
    fireEvent.click(verb("notNow"));
    await waitFor(() => expect(api.exercisePuts()).toHaveLength(1));
    fireEvent.click(screen.getByRole("button", { name: b["battery.card.change"] }));
    await screen.findByRole("dialog");
    for (let i = 0; i < 6; i++) fireEvent.click(dialog().getByRole("button", { name: b["battery.step.next"] }));
    fireEvent.click(dialog().getAllByRole("radio")[4]); // MIND_CLEAR 3 -> 4 (Lichaam stays 25): sent after the exercise write, held
    await waitFor(() => expect(api.calls.some((c) => c.path.startsWith("/api/energy/batteries/") && c.method === "PUT")).toBe(true));
    await act(async () => heldExercise.release()); // lands older: dropped
    expect(verb("notNow")).not.toHaveAttribute("aria-disabled");
    expect(screen.queryByText(e["energy.saveFailed"])).toBeNull();
    expect(screen.queryByText(b["battery.small.aside"])).toBeNull(); // not from this answer
    await act(async () => heldAnswer.release());
    expect(await screen.findByText(b["battery.small.aside"])).toBeInTheDocument(); // the answer's body is the day as the server has it
    expect(screen.queryByText(e["energy.saveFailed"])).toBeNull();
  });
});

describe("focus (12.12 'Focus moves only on the person's own action or its answer')", () => {
  it("focus that is elsewhere when the 200 lands stays there", async () => {
    const held = hold();
    server(lowDay(), { exercise: () => held.p });
    await mount();
    fireEvent.click(verb("notNow"));
    const change = screen.getByRole("button", { name: b["battery.card.change"] });
    change.focus();
    await act(async () => held.release());
    expect(screen.getByText(b["battery.small.aside"])).toBeInTheDocument();
    expect(change).toHaveFocus();
  });

  it("the check is open when the 200 lands: the line is drawn behind it, focus stays in the check, the block stays", async () => {
    const held = hold();
    server(lowDay(), { exercise: () => held.p });
    await mount();
    verb("notNow").focus();
    fireEvent.click(verb("notNow"));
    fireEvent.click(screen.getByRole("button", { name: b["battery.card.change"] }));
    await screen.findByRole("dialog");
    const before = document.activeElement;
    await act(async () => held.release());
    expect(screen.getByText(b["battery.small.aside"])).toBeInTheDocument();
    expect(document.activeElement).toBe(before);
    expect(screen.getByText(b["battery.small.aside"])).not.toHaveFocus();
  });

  it("the page is not on show when the 200 lands: the day takes it, focus does not move", async () => {
    const held = hold();
    server(lowDay(), { exercise: () => held.p });
    await mount();
    verb("notNow").focus();
    fireEvent.click(verb("notNow"));
    vi.spyOn(document, "visibilityState", "get").mockReturnValue("hidden");
    await act(async () => held.release());
    expect(screen.getByText(b["battery.small.aside"])).toBeInTheDocument();
    expect(screen.getByText(b["battery.small.aside"])).not.toHaveFocus();
    expect(document.activeElement).toBe(document.body);
  });

  it("the visit ended when the 200 lands: nothing happens on the page that is left", async () => {
    const held = hold();
    server(lowDay(), { exercise: () => held.p });
    const view = await mount();
    verb("notNow").focus();
    fireEvent.click(verb("notNow"));
    view.unmount();
    await act(async () => held.release());
    expect(document.activeElement).toBe(document.body);
  });

  it("the block goes with a read and focus was on it: the card's heading takes it; focus on something else stays", async () => {
    const api = server(lowDay());
    await mount();
    body1().focus();
    api.s.day = withExercise(api.s.day, null);
    await returnToPage();
    expect(group()).toBeNull();
    expect(heading()).toHaveFocus();
    // again, with focus on "Change"
    api.s.day = withExercise(api.s.day, { part: "BODY", number: 1, state: "OFFERED" });
    await returnToPage();
    expect(group()).not.toBeNull();
    expect(heading()).toHaveFocus(); // a block that comes moves nothing
    const change = screen.getByRole("button", { name: b["battery.card.change"] });
    change.focus();
    api.s.day = withExercise(api.s.day, null);
    await returnToPage();
    expect(change).toHaveFocus();
  });
});

describe("what a read or an answer does to the block (12.12 table, rows 'a read lands')", () => {
  it("the same part and state: an open row stays open on the person's own number, also after a read", async () => {
    const api = server(lowDay());
    await mount();
    fireEvent.click(body1());
    await settle();
    fireEvent.click(screen.getByRole("button", { name: b["battery.small.other"] }));
    await settle();
    await returnToPage();
    expect(rowOf("BODY", 2)).toHaveAttribute("aria-expanded", "true");
    expect(api.exercisePuts()).toHaveLength(2);
  });

  it("the same part, another state: OPENED keeps it open; NOT_NOW or NEVER from another device draws the line and ends the visit's state", async () => {
    const api = server(lowDay());
    await mount();
    fireEvent.click(body1());
    await settle();
    api.s.day = withExercise(api.s.day, { part: "BODY", number: 1, state: "OPENED" });
    await returnToPage();
    expect(body1()).toHaveAttribute("aria-expanded", "true");
    api.s.day = withExercise(api.s.day, { part: "BODY", number: 1, state: "NOT_NOW" });
    await returnToPage();
    expect(screen.getByText(b["battery.small.aside"])).toBeInTheDocument();
    expect(screen.queryByText(b["battery.small.BODY.1.text"])).toBeNull();
    api.s.day = withExercise(api.s.day, { part: "BODY", number: 1, state: "OFFERED" }); // undone elsewhere: closed, and 'Not now' is offered again
    await returnToPage();
    expect(body1()).toHaveAttribute("aria-expanded", "false");
    expect(verb("notNow")).toBeInTheDocument();
  });

  it("another part: the new part's row, closed, with no failure", async () => {
    const api = server(lowDay(), { exercise: () => new Response(null, { status: 500 }) });
    await mount();
    fireEvent.click(verb("notNow"));
    await screen.findByRole("alert");
    fireEvent.click(body1());
    await settle();
    api.s.day = withExercise(api.s.day, { part: "FEELING", number: 3, state: "OFFERED" });
    await returnToPage();
    const row = rowOf("FEELING", 3);
    expect(row).toHaveAttribute("aria-expanded", "false");
    expect(screen.queryByRole("alert")).toBeNull();
    expect(verb("notNow")).not.toHaveAttribute("aria-disabled");
  });

  it("a failure stays only while the verb of its act is still drawn: another device opened it, the row is open or the offer is OPENED: the failure goes", async () => {
    const api = server(lowDay(), { exercise: () => new Response(null, { status: 500 }) });
    await mount();
    fireEvent.click(verb("notNow"));
    await screen.findByRole("alert");
    api.s.day = withExercise(api.s.day, { part: "BODY", number: 1, state: "OPENED" });
    await returnToPage();
    expect(screen.queryByRole("alert")).toBeNull();
    expect(screen.queryByRole("button", { name: b["battery.small.notNow"] })).toBeNull();
  });
});

describe("the question about the reminder beside the block (12.12; 11.12)", () => {
  it("a failed answer stays on the page when the block comes: the question, 'Not saved.' and 'Try again' are still there", async () => {
    const api = server(lowDay({ exercise: null, reminder: true }), { reminder: new Error("network") });
    await mount();
    fireEvent.click(screen.getByRole("button", { name: b["battery.remind.yes"] }));
    const failure = await screen.findByRole("alert");
    expect(failure).toHaveTextContent(e["energy.saveFailed"]);
    api.s.day = { ...withExercise(api.s.day, { part: "BODY", number: 1, state: "OFFERED" }), askReminderAt: "20:00" };
    await returnToPage();
    expect(group()).not.toBeNull(); // the block came
    expect(askGroup()).not.toBeNull();
    expect(screen.getByRole("alert")).toHaveTextContent(e["energy.saveFailed"]);
    expect(within(screen.getByRole("alert")).getByRole("button", { name: e["energy.retry"] })).toBeInTheDocument();
    expect(cardEl().lastElementChild).toBe(askGroup()); // after "What is this?", as before
  });

  it("the line after 'Yes please' stays when the block comes", async () => {
    const api = server(lowDay({ exercise: null, reminder: true }));
    await mount();
    fireEvent.click(screen.getByRole("button", { name: b["battery.remind.yes"] }));
    const line = await screen.findByRole("link", { name: /reminder/i });
    api.s.day = withExercise(api.s.day, { part: "BODY", number: 1, state: "OFFERED" });
    await returnToPage();
    expect(group()).not.toBeNull();
    expect(screen.getByRole("link", { name: /reminder/i })).toBe(line);
  });
});

describe("scrolling (12.12 'Scrolling'): the tap that opens the row and the failure line of a tap, just far enough, without motion", () => {
  const rect = (r: Partial<DOMRect>) => ({ top: 0, bottom: 0, left: 0, right: 0, width: 0, height: 0, x: 0, y: 0, toJSON: () => ({}), ...r }) as DOMRect;
  /** A phone: the tab bar's top at 800; the block ends at `blockBottom`; the row's and the failure line's tops at `top`. */
  const phone = (blockBottom: number, top = 400) => {
    const nav = document.createElement("div");
    nav.className = "ui-nav";
    document.body.append(nav);
    const scrollBy = vi.fn();
    const before = window.scrollBy;
    window.scrollBy = scrollBy as never;
    vi.spyOn(Element.prototype, "getBoundingClientRect").mockImplementation(function (this: Element) {
      if (this.classList.contains("ui-nav")) return rect({ top: 800, width: 900 });
      if (this.classList.contains("bs")) return rect({ bottom: blockBottom });
      if (this.classList.contains("bs-row") || this.classList.contains("bt-fail")) return rect({ top });
      return rect({});
    });
    return {
      scrollBy,
      done: () => {
        nav.remove();
        window.scrollBy = before;
        vi.restoreAllMocks();
      },
    };
  };

  it("a tap that opens the row moves the page by the part of the block below the tab bar, plus 8 px, at once and without motion", async () => {
    const p = phone(850);
    try {
      server(lowDay());
      await mount();
      fireEvent.click(body1());
      await waitFor(() => expect(p.scrollBy).toHaveBeenCalledWith({ top: 58, behavior: "instant" }));
      expect(p.scrollBy).toHaveBeenCalledTimes(1);
    } finally {
      p.done();
    }
  });

  it("never so far that the row's own top leaves the screen: a tall text moves the page only by the row's top", async () => {
    const p = phone(1500, 300);
    try {
      server(lowDay());
      await mount();
      fireEvent.click(body1());
      await waitFor(() => expect(p.scrollBy).toHaveBeenCalledWith({ top: 300, behavior: "instant" }));
    } finally {
      p.done();
    }
  });

  it("a block that is clear of the bar does not move the page; nor does closing the row", async () => {
    const p = phone(700);
    try {
      server(lowDay());
      await mount();
      fireEvent.click(body1());
      await settle();
      fireEvent.click(body1());
      await settle();
      expect(p.scrollBy).not.toHaveBeenCalled();
    } finally {
      p.done();
    }
  });

  it("nothing else scrolls: a block that appears with a read, and a read that lands later, leave the page where it is", async () => {
    const p = phone(850);
    try {
      const api = server(lowDay({ exercise: null }));
      await mount();
      api.s.day = withExercise(api.s.day, { part: "BODY", number: 1, state: "OFFERED" });
      await returnToPage();
      expect(group()).not.toBeNull();
      api.s.day = withExercise(api.s.day, { part: "BODY", number: 1, state: "NOT_NOW" });
      await returnToPage();
      expect(p.scrollBy).not.toHaveBeenCalled();
    } finally {
      p.done();
    }
  });

  it("the failure line of the person's own tap moves the page to it, by the part below the bar plus 8 px", async () => {
    const p = phone(900, 200);
    try {
      server(lowDay(), { exercise: () => new Response(null, { status: 500 }) });
      await mount();
      fireEvent.click(verb("notNow"));
      await screen.findByText(e["energy.saveFailed"]);
      await waitFor(() => expect(p.scrollBy).toHaveBeenCalledWith({ top: 108, behavior: "instant" }));
      expect(p.scrollBy).toHaveBeenCalledTimes(1);
    } finally {
      p.done();
    }
  });

  it("a failure that lands while the check is open leaves the page under it where it is, also after it closes", async () => {
    const p = phone(900, 200);
    const held = hold();
    try {
      const lost = held.p.then<void>(() => {
        throw new TypeError("no connection");
      });
      const api = server(lowDay(), { exercise: () => lost });
      await mount();
      fireEvent.click(verb("notNow"));
      fireEvent.click(screen.getByRole("button", { name: b["battery.card.change"] }));
      await screen.findByRole("dialog");
      api.s.day = lowDay(); // it never reached the server
      await act(async () => held.release());
      await screen.findByText(e["energy.saveFailed"]);
      await settle();
      expect(p.scrollBy).not.toHaveBeenCalled();
      fireEvent.keyDown(screen.getByRole("dialog"), { key: "Escape" });
      await waitFor(() => expect(screen.queryByRole("dialog")).toBeNull());
      await settle();
      expect(p.scrollBy).not.toHaveBeenCalled();
    } finally {
      p.done();
    }
  });

  it("'Show me something else' does not scroll the page by this rule", async () => {
    const p = phone(850);
    try {
      server(lowDay({ exercise: { part: "BODY", number: 2, state: "OPENED" } }));
      await mount();
      fireEvent.click(rowOf("BODY", 2));
      await settle();
      p.scrollBy.mockClear();
      fireEvent.click(screen.getByRole("button", { name: b["battery.small.other"] }));
      await settle();
      expect(p.scrollBy).not.toHaveBeenCalled();
    } finally {
      p.done();
    }
  });

  it("the group is named by the visible lead (aria-labelledby), as the reminder's question is", async () => {
    server(lowDay());
    await mount();
    const g = group();
    expect(g).not.toBeNull();
    expect(g).not.toHaveAttribute("aria-label");
    const id = g?.getAttribute("aria-labelledby") ?? "";
    expect(document.getElementById(id)).toHaveTextContent(lead);
  });
});

describe("looks (sign-off section 3): no word broken, no motion, no new colour", () => {
  const css = readFileSync(resolve(__dirname, "../../components/energy/batteries.css"), "utf8");
  const start = css.indexOf("something small at a very low score");
  const rules = css.slice(start, css.indexOf("after \"Ja, graag\": the line is the link to Meldingen"));
  it("the block breaks a word rather than run out of the card, and never hyphenates", () => {
    expect(rules).toMatch(/\.bs \{[^}]*overflow-wrap: break-word; hyphens: manual;/);
    expect(rules).not.toMatch(/hyphens: auto/);
    expect(rules).toMatch(/\.bs-row > span \{ display: grid; min-width: 0; \}/);
    expect(rules).toMatch(/\.bs-verbs \.en-textbtn \{[^}]*text-align: left; max-width: 100%;/); // "Liever iets anders" at 320 wide with very large text
  });
  it("the verbs and the row are 56 high or more (tokens), and the rules have no motion and no colour of their own", () => {
    expect(rules).toMatch(/\.bs-row \{[^}]*min-height: var\(--en-tap\)/);
    expect(rules).toMatch(/\.bs-verbs \.en-textbtn \{[^}]*min-width: var\(--en-tap\)/);
    expect(rules).not.toMatch(/transition|animation|#[0-9a-f]{3,8}\b|rgb\(|hsl\(/i);
  });
  it("the over-limit line is skipped: the block's hairline is the last row's; a closed row after opening gets its room; the failure line is the reminder's", () => {
    expect(rules).toContain(".bt-rows + .bs { margin-top: calc(-1 * var(--sp-3)); border-top: 0; }");
    expect(rules).toContain(".bs > .bs-row:last-child { margin-bottom: var(--sp-1); }");
    expect(rules).toMatch(/\.bs \.bt-fail \{[^}]*margin: 0 0 var\(--sp-2\);[^}]*border-left: 3px solid var\(--ink\)/);
  });
  it("the card draws the block after the old answer and before 'Change', so the hairline rule holds", () => {
    server(lowDay({ over: true }));
    return mount().then(() => {
      expect(cardEl().querySelector(".bt-lines + .bs")).not.toBeNull();
      expect(cardEl().querySelector(".bs + .bt-verbs")).not.toBeNull();
    });
  });
});
