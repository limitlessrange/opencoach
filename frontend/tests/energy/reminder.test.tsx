// ADR 0035 section 11 (issue #245), the web: the question about an evening reminder at the end of the check's card. The
// days and the notification settings are the contract fixtures (docs/adr/0035-fixtures/: battery-ask-*, notifications-day-check-*), read as
// they are. The fake server keeps one state: what the day shows after an answer is what the server would show (the field is there until the
// answer is stored), and a read that was sent before an answer carries the day as it was then. Clock 2026-12-28 15:00Z (16:00 in Amsterdam).
// The table of states is section 11.12; the sentences of `?check=1` are 11.13. Cells of the table with no test here are named in the hand-back.
process.env.TZ = "Europe/Amsterdam";

import { act, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import EnergiePage from "@/app/energie/page";
import { BatteryCard } from "@/components/energy/BatteryCard";
import { EnergyDayView } from "@/components/energy/EnergyDayView";
import { parseBatteries, parseEnergyDay } from "@/lib/api";
import { dictionaries } from "@/lib/i18n";
import { json } from "../week/fixtures";
import { clock, fixture, fixture35 } from "./dayFixtures";

const push = vi.hoisted(() => vi.fn());
vi.mock("next/navigation", () => ({ usePathname: () => "/energie", useRouter: () => ({ push, refresh: vi.fn() }) }));

const e = dictionaries.en.energy.words as Record<string, string>;
const b = dictionaries.en.batteries.words as Record<string, string>;

type Day = Record<string, unknown>;
type Call = { method: string; path: string; body: Record<string, unknown> | undefined };
type Answer = Response | Error | Promise<Response | Error> | undefined;

const DAY = "2026-12-28";
const dayOf = (name: string): Day => structuredClone(fixture35(name)) as Day;
const settings = (name: "notifications-day-check-on" | "notifications-day-check-on-no-device"): Record<string, unknown> => structuredClone(fixture35(name));
const settingsNo = () => {
  const s = settings("notifications-day-check-on");
  return { ...s, types: { ...(s.types as object), dayCheck: false } };
};
const sub = (time: string) => b["battery.remind.sub"].replace("{time}", time);

function gate() {
  let release: (r: Response | Error) => void = () => undefined;
  const promise = new Promise<Response | Error>((r) => (release = r));
  return { promise, release };
}

/** After one stored answer (the oracle of ADR 0035 section 1.5: the mean of a part's answers x 25, rounded half up, null below two). */
function afterAnswer(from: Record<string, unknown>, patch: { answers?: Record<string, number | null>; overLimit?: boolean | null }) {
  const items = (from.items as { key: string; battery: string; anchor: boolean; answer: number | null }[]).map((i) => (patch.answers && i.key in patch.answers ? { ...i, answer: patch.answers[i.key] } : i));
  const overLimit = patch.overLimit !== undefined ? patch.overLimit : (from.overLimit as boolean | null);
  const score = (part: string) => {
    const a = items.filter((i) => i.battery === part).flatMap((i) => (i.answer === null ? [] : [i.answer]));
    return a.length < 2 ? null : Math.floor((a.reduce((sum, x) => sum + x, 0) * 25) / a.length + 0.5);
  };
  const scores = { BODY: score("BODY"), FEELING: score("FEELING"), MIND: score("MIND") };
  return { ...from, items, scores, overLimit, answered: items.filter((i) => i.answer !== null).length + (overLimit === null ? 0 : 1), complete: Object.values(scores).every((s) => s !== null) };
}

/**
 * The fake server of one visit. `s.day` is what a read shows now (a test changes it to say "answered on another device"). `check` can answer the
 * PUT of the reminder first (a failure, a held answer); `read` can answer a read first (a held one carries the body made when it was sent).
 */
function server(first: Day, opts: { check?: (body: Record<string, unknown>, init: RequestInit) => Answer; read?: (n: number) => Answer; device?: boolean } = {}) {
  const calls: Call[] = [];
  const s = { day: structuredClone(first) };
  let reads = 0;
  vi.stubGlobal(
    "fetch",
    vi.fn(async (path: string, init?: RequestInit) => {
      const method = init?.method ?? "GET";
      const call: Call = { method, path, body: init?.body ? (JSON.parse(String(init.body)) as Record<string, unknown>) : undefined };
      calls.push(call);
      const answer = async (custom: Answer) => {
        const r = await custom;
        if (r instanceof Error) throw r;
        return (r as Response).clone();
      };
      if (method === "GET" && path.startsWith("/api/energy/day")) {
        reads++;
        const sent = JSON.stringify(s.day); // the body of the day as it is when the read is sent
        const custom = opts.read?.(reads);
        if (custom !== undefined) return answer(custom);
        return json(JSON.parse(sent));
      }
      if (method === "GET" && path === "/api/energy/categories") return json(fixture("energy-categories"));
      if (method === "PUT" && path === "/api/notifications/day-check") {
        const custom = opts.check?.(call.body ?? {}, init ?? {});
        if (custom !== undefined) return answer(custom);
        delete s.day.askReminderAt; // stored: the server leaves the field out from now on
        if (call.body?.on !== true) return json(settingsNo());
        return json(settings(opts.device === false ? "notifications-day-check-on-no-device" : "notifications-day-check-on"));
      }
      if (method === "PUT" && path.startsWith("/api/energy/batteries/")) {
        s.day.batteries = afterAnswer(s.day.batteries as Record<string, unknown>, call.body ?? {});
        return json(s.day.batteries);
      }
      return json({ code: "NOT_MOCKED" }, 404);
    }),
  );
  return {
    s,
    calls,
    checkPuts: () => calls.filter((c) => c.method === "PUT" && c.path === "/api/notifications/day-check"),
    reads: () => calls.filter((c) => c.method === "GET" && c.path.startsWith("/api/energy/day")),
  };
}

const mount = async (props: { date?: string } = {}) => {
  const view = render(<EnergyDayView {...props} />);
  await waitFor(() => expect(view.container.querySelector("[aria-busy]")).toBeNull());
  return view;
};
const settle = () => act(async () => undefined);
/** A return to the page: the hook reads at once. */
const returnToPage = async () => {
  document.dispatchEvent(new Event("visibilitychange"));
  await settle();
};
const cardEl = () => screen.getByRole("heading", { name: b["battery.title"] }).closest("section") as HTMLElement;
const group = () => screen.queryByRole("group", { name: b["battery.remind.ask"] });
const yes = () => screen.getByRole("button", { name: b["battery.remind.yes"] });
const no = () => screen.getByRole("button", { name: b["battery.remind.no"] });
const retry = () => within(screen.getByRole("alert")).getByRole("button", { name: e["energy.retry"] });
const heading = () => screen.getByRole("heading", { name: b["battery.title"] });
const dialog = () => within(screen.getByRole("dialog", { name: b["battery.title"] }));
const progress = (n: number) => `Question ${n} of 10`;
const url = (search: string) => window.history.replaceState({}, "", `/energie${search}`);

beforeEach(() => {
  clock("2026-12-28T15:00:00Z");
  push.mockClear();
  url("");
});
afterEach(() => {
  vi.useRealTimers();
  vi.unstubAllGlobals();
  url("");
});

describe("the client counts what the server sends (11.3): nine statements and one question, and nothing fixes that number", () => {
  it("the card says nine sentences and one question, and the check has as many screens (11.17)", async () => {
    const api = server(dayOf("battery-ask-new"));
    await mount();
    expect(within(cardEl()).getByText(b["battery.card.intro"])).toHaveTextContent(/^Nine short sentences and one question\./);
    fireEvent.click(screen.getByRole("button", { name: b["battery.card.start"] }));
    await screen.findByRole("dialog");
    expect(dialog().getByText(progress(1))).toBeInTheDocument();
    expect(Array.from(document.querySelectorAll('[role="dialog"] .bt-tally > span')).map((g) => g.querySelectorAll("i").length)).toEqual([3, 3, 3, 1]);
    for (let i = 0; i < 9; i++) fireEvent.click(dialog().getByRole("button", { name: b["battery.step.skip"] }));
    expect(dialog().getByText(progress(10))).toBeInTheDocument();
    expect(dialog().getByRole("heading", { name: e["energy.check.overLimit"] })).toBeInTheDocument();
    expect(api.calls.filter((c) => c.method === "PUT")).toHaveLength(0);
  });

  it("the total of a `batteries` without one is the list's length + 1, never a fixed ten", () => {
    const day = dayOf("battery-ask-new");
    const bat = { ...(day.batteries as Record<string, unknown>) };
    delete bat.total;
    expect(parseBatteries(bat)?.total).toBe(10);
    expect(parseBatteries({ ...bat, items: (bat.items as unknown[]).slice(0, 3) })?.total).toBe(4);
  });
});

describe("what the day and the settings carry (11.7), tolerant of an older server", () => {
  it("askReminderAt is read when it is a time of day, absent otherwise (an older server, nothing to ask, a value that is no time)", () => {
    expect(parseEnergyDay(dayOf("battery-ask-new"))?.askReminderAt).toBe("20:00");
    expect(parseEnergyDay(dayOf("battery-day-new"))?.askReminderAt).toBeUndefined();
    expect(parseEnergyDay({ ...dayOf("battery-ask-new"), askReminderAt: "evening" })?.askReminderAt).toBeUndefined();
    expect(parseEnergyDay({ ...dayOf("battery-ask-new"), askReminderAt: null })?.askReminderAt).toBeUndefined();
  });
});

describe("the question about the reminder: what a person sees (11.12 'open', 'Place and words')", () => {
  it.each([
    ["not started", "battery-ask-new"],
    ["partial", "battery-ask-partial"],
    ["complete", "battery-ask-complete"],
  ])("%s: the question, its sub line with the day's time, 'Ja, graag' and 'Nee', as the last block of the card under 'Wat is dit?'", async (_k, name) => {
    server(dayOf(name));
    await mount();
    const g = group() as HTMLElement;
    expect(g).toBeInTheDocument();
    expect(within(g).getByText(b["battery.remind.ask"])).toBeInTheDocument();
    expect(within(g).getByText(sub("20:00"))).toBeInTheDocument();
    expect(within(g).getAllByRole("button").map((x) => x.textContent)).toEqual([b["battery.remind.yes"], b["battery.remind.no"]]);
    expect(cardEl().lastElementChild).toBe(g); // the last block, in every kind of card
    expect(g).toHaveClass("br-ask"); // the rule line is the block's own: it is drawn only with it
    const explain = within(cardEl()).getByText(e["energy.explain"]).closest("details") as HTMLElement;
    expect(explain.compareDocumentPosition(g) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
  });

  it("the sub line says the time the day carries", async () => {
    server({ ...dayOf("battery-ask-new"), askReminderAt: "19:30" });
    await mount();
    expect(screen.getByText(sub("19:30"))).toBeInTheDocument();
  });

  it("an older server (no field): no block, the card as it was", async () => {
    server(dayOf("battery-day-new"));
    await mount();
    expect(group()).toBeNull();
    expect(screen.queryByText(b["battery.remind.ask"])).not.toBeInTheDocument();
    expect(cardEl().lastElementChild?.tagName).toBe("DETAILS");
  });

  it("Gisteren never has the block (the page's own date decides, whatever the server sent)", async () => {
    server({ ...dayOf("battery-ask-new"), date: "2026-12-27" });
    await mount({ date: "2026-12-27" });
    expect(screen.getByText(b["battery.card.introYesterday"])).toBeInTheDocument();
    expect(group()).toBeNull();
  });

  it("the page sends no answer by itself: NULL stays NULL through a visit, a return and a whole check", async () => {
    const api = server(dayOf("battery-ask-new"));
    await mount();
    await returnToPage();
    fireEvent.click(screen.getByRole("button", { name: b["battery.card.start"] }));
    await screen.findByRole("dialog");
    for (let i = 0; i < 9; i++) {
      expect(dialog().getByText(progress(i + 1))).toBeInTheDocument();
      fireEvent.click(dialog().getAllByRole("radio")[3]);
      await settle();
    }
    expect(dialog().getByRole("heading", { name: e["energy.check.overLimit"] })).toBeInTheDocument(); // all nine statements were answered
    expect(api.checkPuts()).toHaveLength(0);
  });
});

describe("the answer (11.12 'The PUT', the table's rows)", () => {
  it("'Ja, graag' with a device: PUT {on:true}, both verbs announced as disabled but still focusable, focus stays; then only the line, a link to Meldingen, focus on it; no read follows", async () => {
    const held = gate();
    const api = server(dayOf("battery-ask-new"), { check: () => held.promise });
    await mount();
    const reads = api.reads().length;
    yes().focus();
    fireEvent.click(yes());
    await settle();
    expect(api.checkPuts().map((c) => c.body)).toEqual([{ on: true }]);
    expect(yes()).toHaveAttribute("aria-disabled", "true");
    expect(no()).toHaveAttribute("aria-disabled", "true");
    expect(yes()).not.toBeDisabled();
    expect(document.activeElement).toBe(yes());
    await act(async () => held.release(json(settings("notifications-day-check-on"))));
    const link = screen.getByRole("link", { name: b["battery.remind.on"].replace("{time}", "20:00") });
    expect(link).toHaveAttribute("href", "/settings/meldingen");
    expect(document.activeElement).toBe(link);
    expect(group()).toBeNull(); // the question is gone: only the line
    expect(cardEl().lastElementChild).toContainElement(link);
    expect(api.reads()).toHaveLength(reads); // a plain call: it sends no read of the day
    expect(push).not.toHaveBeenCalled();
  });

  it("the line says the time of the 200 (dayCheckAt), not the one of the question", async () => {
    server(dayOf("battery-ask-new"), { check: () => json({ ...settings("notifications-day-check-on"), dayCheckAt: "19:30" }) });
    await mount();
    fireEvent.click(yes());
    expect(await screen.findByRole("link", { name: b["battery.remind.on"].replace("{time}", "19:30") })).toBeInTheDocument();
  });

  it("the line takes focus without scrolling, and only when focus was on the block: the check is open at statement 2 when the 200 lands, focus stays", async () => {
    const held = gate();
    server(dayOf("battery-ask-new"), { check: () => held.promise });
    await mount();
    yes().focus();
    fireEvent.click(yes());
    await settle();
    fireEvent.click(screen.getByRole("button", { name: b["battery.card.start"] }));
    await screen.findByRole("dialog");
    fireEvent.click(dialog().getByRole("button", { name: b["battery.step.skip"] }));
    expect(dialog().getByText(progress(2))).toBeInTheDocument();
    const before = document.activeElement;
    expect(before).not.toBe(document.body);
    await act(async () => held.release(json(settings("notifications-day-check-on"))));
    const link = document.querySelector("a.br-on") as HTMLElement; // behind the open check
    expect(link).not.toBeNull();
    expect(document.activeElement).toBe(before);
    expect(document.activeElement).not.toBe(link);
    expect(dialog().getByText(progress(2))).toBeInTheDocument();
  });

  it("when the line takes focus it does so with preventScroll", async () => {
    const focus = vi.spyOn(HTMLElement.prototype, "focus");
    server(dayOf("battery-ask-new"));
    await mount();
    yes().focus();
    fireEvent.click(yes());
    const link = await screen.findByRole("link", { name: /reminder/i });
    // The link is in the document one commit before the passive effect that focuses it has run (found red once in a full run:
    // lastIndexOf was -1): wait for the focus itself, then read how it was asked for.
    await waitFor(() => expect(document.activeElement).toBe(link));
    const i = focus.mock.contexts.lastIndexOf(link);
    expect(i).toBeGreaterThanOrEqual(0);
    expect(focus.mock.calls[i][0]).toEqual({ preventScroll: true });
    focus.mockRestore();
  });

  it("the line after 'Ja, graag' is a 56 high row (text in a span, then the chevron), not an underlined block", async () => {
    server(dayOf("battery-ask-new"));
    await mount();
    fireEvent.click(yes());
    const link = await screen.findByRole("link", { name: /reminder/i });
    expect(link.firstElementChild?.tagName).toBe("SPAN");
    expect(link.firstElementChild).toHaveTextContent(b["battery.remind.on"].replace("{time}", "20:00"));
    expect(link.lastElementChild?.getAttribute("class")).toBe("ui-chev");
  });

  it("two quick taps send one PUT", async () => {
    const held = gate();
    const api = server(dayOf("battery-ask-new"), { check: () => held.promise });
    await mount();
    act(() => {
      fireEvent.click(yes());
      fireEvent.click(yes());
      fireEvent.click(no());
    });
    await settle();
    expect(api.checkPuts()).toHaveLength(1);
    expect(api.checkPuts()[0].body).toEqual({ on: true });
    await act(async () => held.release(json(settings("notifications-day-check-on"))));
    expect(api.checkPuts()).toHaveLength(1);
  });

  it("'Ja, graag' without a device: Meldingen opens, and no line shows (it would not be true yet)", async () => {
    server(dayOf("battery-ask-new"), { device: false });
    await mount();
    fireEvent.click(yes());
    await waitFor(() => expect(push).toHaveBeenCalledWith("/settings/meldingen"));
    expect(push).toHaveBeenCalledTimes(1);
    expect(group()).toBeNull();
    expect(screen.queryByRole("link", { name: /reminder/i })).not.toBeInTheDocument();
  });

  it("'Nee': PUT {on:false}, the block goes, focus goes to the card's heading without scrolling", async () => {
    const focus = vi.spyOn(HTMLElement.prototype, "focus");
    const api = server(dayOf("battery-ask-partial"));
    await mount();
    no().focus();
    fireEvent.click(no());
    await waitFor(() => expect(group()).toBeNull());
    expect(api.checkPuts().map((c) => c.body)).toEqual([{ on: false }]);
    expect(document.activeElement).toBe(heading());
    expect(focus.mock.calls[focus.mock.contexts.lastIndexOf(heading())][0]).toEqual({ preventScroll: true });
    focus.mockRestore();
    expect(push).not.toHaveBeenCalled();
  });

  it.each([
    ["a 500", () => json({ code: "BOOM" }, 500)],
    ["a 400", () => json({ code: "INVALID_NOTIFICATION_SETTINGS", field: "on" }, 400)],
    ["no connection", () => new Error("down")],
  ])("%s: 'Niet opgeslagen.' with 'Opnieuw' under the verbs (an alert), focus stays on the verb, nothing is read", async (_k, answer) => {
    const api = server(dayOf("battery-ask-new"), { check: answer });
    await mount();
    const reads = api.reads().length;
    yes().focus();
    fireEvent.click(yes());
    const alert = await screen.findByRole("alert");
    expect(alert).toHaveTextContent(e["energy.saveFailed"]);
    expect(yes()).not.toHaveAttribute("aria-disabled");
    expect(document.activeElement).toBe(yes());
    expect(group()).toBeInTheDocument(); // the question stays, with the failure beneath
    await settle();
    expect(api.reads()).toHaveLength(reads); // no read of the day follows a failed answer
    expect(push).not.toHaveBeenCalled();
  });

  it("out of time (15 s) is failed", async () => {
    server(dayOf("battery-ask-new"), {
      check: (_b, init) =>
        new Promise((_res, rej) => {
          init.signal?.addEventListener("abort", () => rej(new DOMException("aborted", "AbortError")));
        }),
    });
    await mount();
    fireEvent.click(no());
    await settle();
    expect(screen.queryByRole("alert")).not.toBeInTheDocument();
    await act(async () => void (await vi.advanceTimersByTimeAsync(15_000)));
    expect(await screen.findByRole("alert")).toHaveTextContent(e["energy.saveFailed"]);
  });

  it("'Opnieuw' sends the same answer, the failure goes, focus goes to the verb of that answer; then it lands as it would have", async () => {
    let n = 0;
    const api = server(dayOf("battery-ask-new"), { check: () => (++n === 1 ? json({ code: "BOOM" }, 500) : undefined) });
    await mount();
    fireEvent.click(no());
    await screen.findByRole("alert");
    retry().focus();
    fireEvent.click(retry());
    await waitFor(() => expect(group()).toBeNull());
    expect(api.checkPuts().map((c) => c.body)).toEqual([{ on: false }, { on: false }]); // the same answer both times
    expect(screen.queryByRole("alert")).not.toBeInTheDocument();
  });

  it("'Opnieuw' while busy again: the failure is gone, focus is on the verb of the answer", async () => {
    const held = gate();
    let n = 0;
    server(dayOf("battery-ask-new"), { check: () => (++n === 1 ? json({ code: "BOOM" }, 500) : held.promise) });
    await mount();
    fireEvent.click(yes());
    await screen.findByRole("alert");
    fireEvent.click(retry());
    await settle();
    expect(screen.queryByRole("alert")).not.toBeInTheDocument();
    expect(yes()).toHaveAttribute("aria-disabled", "true");
    expect(document.activeElement).toBe(yes());
    await act(async () => held.release(json(settings("notifications-day-check-on"))));
  });

  it("in 'failed' the other verb sends that verb", async () => {
    let n = 0;
    const api = server(dayOf("battery-ask-new"), { check: () => (++n === 1 ? json({ code: "BOOM" }, 500) : undefined) });
    await mount();
    fireEvent.click(yes());
    await screen.findByRole("alert");
    fireEvent.click(no());
    await waitFor(() => expect(group()).toBeNull());
    expect(api.checkPuts().map((c) => c.body)).toEqual([{ on: true }, { on: false }]);
  });
});

describe("which answer wins: reads that land during and after the visit's answer (11.12)", () => {
  it.each([
    ["yes", true],
    ["no", false],
  ])("a read sent before the PUT that lands after the 200 (%s) does not bring the question back, and is still applied", async (_k, answer) => {
    let held: Promise<Response | Error> | undefined;
    const api = server(dayOf("battery-ask-new"), { read: () => { const h = held; held = undefined; return h; } });
    await mount();
    // answered on another device (the check): the page shows it once this read lands
    api.s.day = dayOf("battery-ask-partial");
    const old = gate();
    held = old.promise;
    await returnToPage(); // the read is sent here and carries `askReminderAt`
    const sentBody = structuredClone(api.s.day);
    fireEvent.click(answer ? yes() : no());
    await settle();
    expect(api.checkPuts()).toHaveLength(1);
    await act(async () => old.release(json(sentBody)));
    await waitFor(() => expect(within(cardEl()).getByText(/3 of 10 answered/)).toBeInTheDocument()); // the read was applied
    expect(group()).toBeNull();
    if (answer) expect(screen.getByRole("link", { name: b["battery.remind.on"].replace("{time}", "20:00") })).toBeInTheDocument();
    else expect(screen.queryByText(b["battery.remind.ask"])).not.toBeInTheDocument();
  });

  it("a read that lands with the field again does not change 'done' or 'on' (a late one of the same visit)", async () => {
    const api = server(dayOf("battery-ask-new"));
    await mount();
    fireEvent.click(no());
    await waitFor(() => expect(group()).toBeNull());
    api.s.day = dayOf("battery-ask-new"); // a server that still has it (a lagging replica)
    await returnToPage();
    expect(group()).toBeNull();
  });

  it("a read without the field while open: the block goes, with no failure line and no focus theft from elsewhere", async () => {
    const api = server(dayOf("battery-ask-new"));
    await mount();
    const other = screen.getByRole("button", { name: b["battery.card.start"] });
    other.focus();
    delete api.s.day.askReminderAt; // answered on another device
    await returnToPage();
    expect(group()).toBeNull();
    expect(document.activeElement).toBe(other);
  });

  it("a read without the field while busy: the block stays until the answer lands", async () => {
    const held = gate();
    const api = server(dayOf("battery-ask-new"), { check: () => held.promise });
    await mount();
    fireEvent.click(yes());
    await settle();
    delete api.s.day.askReminderAt;
    await returnToPage();
    expect(group()).toBeInTheDocument();
    expect(yes()).toHaveAttribute("aria-disabled", "true");
    await act(async () => held.release(json(settings("notifications-day-check-on"))));
    expect(screen.getByRole("link", { name: /reminder/i })).toBeInTheDocument();
  });

  it("a read without the field while failed: no block, no failure line, focus (it was on the block) goes to the card's heading", async () => {
    const api = server(dayOf("battery-ask-new"), { check: () => json({ code: "BOOM" }, 500) });
    await mount();
    fireEvent.click(no());
    await screen.findByRole("alert");
    no().focus();
    delete api.s.day.askReminderAt;
    await returnToPage();
    expect(group()).toBeNull();
    expect(screen.queryByRole("alert")).not.toBeInTheDocument();
    expect(document.activeElement).toBe(heading());
  });

  it("a read with the field while failed: the question and the failure line stay", async () => {
    const api = server(dayOf("battery-ask-new"), { check: () => json({ code: "BOOM" }, 500) });
    await mount();
    fireEvent.click(no());
    await screen.findByRole("alert");
    await returnToPage();
    expect(api.reads().length).toBeGreaterThan(1);
    expect(screen.getByRole("alert")).toBeInTheDocument();
    expect(group()).toBeInTheDocument();
  });

  it("another date lands: the question is open again for it (also after 'done'), and a late answer is dropped from the page (nothing opens)", async () => {
    const held = gate();
    let n = 0;
    const api = server(dayOf("battery-ask-new"), { device: false, check: () => (++n === 2 ? held.promise : undefined) });
    await mount();
    fireEvent.click(no()); // the first answer lands: done
    await waitFor(() => expect(group()).toBeNull());
    api.s.day = { ...dayOf("battery-ask-new"), date: "2026-12-29" };
    await returnToPage();
    expect(group()).toBeInTheDocument(); // open again for the other date
    fireEvent.click(yes()); // busy; the answer is held
    await settle();
    expect(yes()).toHaveAttribute("aria-disabled", "true");
    api.s.day = { ...dayOf("battery-ask-new"), date: "2026-12-30" };
    await returnToPage();
    expect(group()).toBeInTheDocument();
    expect(yes()).not.toHaveAttribute("aria-disabled"); // open for the next date
    await act(async () => held.release(json(settings("notifications-day-check-on-no-device"))));
    expect(push).not.toHaveBeenCalled(); // the late answer opens no page
    expect(group()).toBeInTheDocument();
  });

  it("the consent is gone while busy: the question starts again once the card is back, a late answer changes nothing and opens nothing", async () => {
    const held = gate();
    const api = server(dayOf("battery-ask-new"), { device: false, check: () => held.promise });
    await mount();
    fireEvent.click(yes());
    await settle();
    api.s.day = { ...(fixture("energy-day-consent-missing") as Day), date: DAY };
    await returnToPage();
    expect(await screen.findByText(e["energy.consentMissing"])).toBeInTheDocument();
    api.s.day = dayOf("battery-ask-new");
    await returnToPage();
    expect(group()).toBeInTheDocument();
    expect(yes()).not.toHaveAttribute("aria-disabled");
    await act(async () => held.release(json(settings("notifications-day-check-on-no-device"))));
    expect(push).not.toHaveBeenCalled();
    expect(group()).toBeInTheDocument();
  });

  it("the consent is gone while failed: the question starts again once the card is back, without the failure line", async () => {
    const api = server(dayOf("battery-ask-new"), { check: () => json({ code: "BOOM" }, 500) });
    await mount();
    fireEvent.click(yes());
    await screen.findByRole("alert");
    api.s.day = { ...(fixture("energy-day-consent-missing") as Day), date: DAY };
    await returnToPage();
    expect(await screen.findByText(e["energy.consentMissing"])).toBeInTheDocument();
    api.s.day = dayOf("battery-ask-new");
    await returnToPage();
    expect(group()).toBeInTheDocument();
    expect(screen.queryByRole("alert")).not.toBeInTheDocument();
    expect(yes()).not.toHaveAttribute("aria-disabled");
  });

  it("another date lands after 'on': the question is open again for it, the line is gone", async () => {
    const api = server(dayOf("battery-ask-new"));
    await mount();
    fireEvent.click(yes());
    await screen.findByRole("link", { name: /reminder/i });
    api.s.day = { ...dayOf("battery-ask-new"), date: "2026-12-29" };
    await returnToPage();
    expect(await screen.findByRole("group", { name: b["battery.remind.ask"] })).toBeInTheDocument();
    expect(screen.queryByRole("link", { name: /reminder/i })).not.toBeInTheDocument();
  });

  it("another date lands while failed: the question is open again for it, the failure line is gone", async () => {
    const api = server(dayOf("battery-ask-new"), { check: () => json({ code: "BOOM" }, 500) });
    await mount();
    fireEvent.click(yes());
    await screen.findByRole("alert");
    api.s.day = { ...dayOf("battery-ask-new"), date: "2026-12-29" };
    await returnToPage();
    await waitFor(() => expect(screen.queryByRole("alert")).not.toBeInTheDocument());
    expect(group()).toBeInTheDocument();
    expect(yes()).not.toHaveAttribute("aria-disabled");
  });

  it("the consent is gone after 'on': the line stays", async () => {
    const api = server(dayOf("battery-ask-new"));
    await mount();
    fireEvent.click(yes());
    const link = await screen.findByRole("link", { name: /reminder/i });
    expect(link).toBeInTheDocument();
    api.s.day = { ...(fixture("energy-day-consent-missing") as Day), date: DAY };
    await returnToPage();
    await screen.findByText(e["energy.consentMissing"]);
    api.s.day = dayOf("battery-ask-new");
    await returnToPage();
    expect(screen.getByRole("link", { name: /reminder/i })).toBeInTheDocument();
    expect(group()).toBeNull();
  });

  it("the page was left before the answer landed: nothing opens", async () => {
    const held = gate();
    server(dayOf("battery-ask-new"), { device: false, check: () => held.promise });
    const view = await mount();
    fireEvent.click(yes());
    await settle();
    view.unmount();
    await act(async () => held.release(json(settings("notifications-day-check-on-no-device"))));
    expect(push).not.toHaveBeenCalled();
  });

  it("the check opens, saves and closes while the answer is on its way: the question stays, both requests run on", async () => {
    const held = gate();
    const api = server(dayOf("battery-ask-new"), { check: () => held.promise });
    await mount();
    fireEvent.click(yes());
    await settle();
    fireEvent.click(screen.getByRole("button", { name: b["battery.card.start"] }));
    await screen.findByRole("dialog");
    fireEvent.click(dialog().getAllByRole("radio")[3]);
    await settle();
    expect(api.calls.filter((c) => c.method === "PUT" && c.path.startsWith("/api/energy/batteries/"))).toHaveLength(1);
    fireEvent.click(dialog().getByRole("button", { name: e["energy.close"] }));
    await settle();
    expect(group()).toBeInTheDocument();
    expect(yes()).toHaveAttribute("aria-disabled", "true");
    await act(async () => held.release(json(settings("notifications-day-check-on"))));
    expect(screen.getByRole("link", { name: /reminder/i })).toBeInTheDocument();
    expect(api.checkPuts()).toHaveLength(1);
  });
});

describe("/energie?check=1 (11.13)", () => {
  it("nothing answered: the check opens at the first statement, the address loses `check`, the day behind it is the day", async () => {
    url("?check=1");
    server(dayOf("battery-ask-new"));
    await mount();
    expect(await screen.findByRole("dialog", { name: b["battery.title"] })).toBeInTheDocument();
    expect(dialog().getByText(progress(1))).toBeInTheDocument();
    expect(dialog().getByText(b["battery.item.BODY_STRENGTH"])).toBeInTheDocument();
    expect(window.location.search).toBe("");
  });

  it("without `check` the same day opens nothing", async () => {
    server(dayOf("battery-ask-new"));
    await mount();
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
  });

  it("one answer stored: nothing opens, and the flag is gone for the reads that follow", async () => {
    url("?check=1");
    const api = server(dayOf("battery-ask-partial"));
    await mount();
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
    expect(window.location.search).toBe("");
    api.s.day = dayOf("battery-ask-new"); // a later read, nothing answered after all
    await returnToPage();
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
  });

  it("a day that cannot be edited, or has no `batteries` (consent gone), opens nothing", async () => {
    url("?check=1");
    const closed = dayOf("battery-ask-new");
    (closed.batteries as Record<string, unknown>).editable = false;
    server(closed);
    const first = await mount();
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
    first.unmount();
    url("?check=1");
    server({ ...(fixture("energy-day-consent-missing") as Day), date: DAY });
    await mount();
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
    expect(window.location.search).toBe("");
  });

  it("a failed first read, then a good one (Opnieuw), still opens the check", async () => {
    url("?check=1");
    server(dayOf("battery-ask-new"), { read: (n) => (n === 1 ? json({ code: "BOOM" }, 500) : undefined) });
    await mount();
    fireEvent.click(await screen.findByRole("button", { name: e["energy.retry"] }));
    expect(await screen.findByRole("dialog", { name: b["battery.title"] })).toBeInTheDocument();
    expect(dialog().getByText(progress(1))).toBeInTheDocument();
    expect(window.location.search).toBe("");
  });

  it("a read that fails leaves the address as it was", async () => {
    url("?check=1");
    server(dayOf("battery-ask-new"), { read: () => new Error("down") });
    await mount();
    expect(window.location.search).toBe("?check=1");
  });

  it("it opens once per tap: a reload (the address without `check`) and a later visit do not open it", async () => {
    url("?check=1");
    server(dayOf("battery-ask-new"));
    const first = await mount();
    await screen.findByRole("dialog");
    fireEvent.click(dialog().getByRole("button", { name: e["energy.close"] }));
    expect(window.location.search).toBe("");
    first.unmount();
    await mount(); // what a reload of the address as it stands gives the page
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
  });

  it("the page mounted again with an address without `check` opens nothing, whatever the page was given before (the address is read at mount, once)", async () => {
    url("?check=1");
    server(dayOf("battery-ask-new"));
    const first = await mount();
    await screen.findByRole("dialog");
    first.unmount();
    expect(window.location.search).toBe(""); // the address lost `check` when the read was applied
    server(dayOf("battery-ask-new"));
    await mount();
    await settle();
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
  });

  it("the verdict arrives while the check is already open at statement 2: nothing changes, the verdict is still taken", async () => {
    const batteries = parseBatteries((dayOf("battery-ask-new") as { batteries: unknown }).batteries);
    if (batteries === null) throw new Error("fixture");
    const taken = vi.fn();
    const props = { batteries, check: null, yesterday: false, onSave: vi.fn(async () => undefined), focusNext: { current: false }, onAutoOpened: taken };
    const view = render(<BatteryCard {...props} autoOpen={false} />);
    fireEvent.click(screen.getByRole("button", { name: b["battery.card.start"] }));
    await screen.findByRole("dialog");
    fireEvent.click(dialog().getByRole("button", { name: b["battery.step.skip"] }));
    expect(dialog().getByText(progress(2))).toBeInTheDocument();
    view.rerender(<BatteryCard {...props} autoOpen />);
    await settle();
    expect(dialog().getByText(progress(2))).toBeInTheDocument(); // not sent back to the first statement
    expect(taken).toHaveBeenCalled();
  });

  it("after it closes, focus goes where it always goes: the card's heading", async () => {
    url("?check=1");
    server(dayOf("battery-ask-new"));
    await mount();
    await screen.findByRole("dialog");
    fireEvent.click(dialog().getByRole("button", { name: e["energy.close"] }));
    expect(document.activeElement).toBe(heading());
  });

  it("the page passes the date only: `check` is read from the address by the page itself, and only the value 1 counts", async () => {
    const props = async (q: { date?: string }) => ((await EnergiePage({ searchParams: Promise.resolve(q) })) as { props: Record<string, unknown> }).props;
    expect(await props({})).toEqual({ date: undefined });
    expect(await props({ date: "2026-12-27" })).toEqual({ date: "2026-12-27" });
    url("?check=2");
    server(dayOf("battery-ask-new"));
    await mount();
    await settle();
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
    expect(window.location.search).toBe("?check=2");
  });

  it("with a `date` the flag is nothing: Gisteren opens no check and keeps its address", async () => {
    url("?date=2026-12-27&check=1");
    server({ ...dayOf("battery-ask-new"), date: "2026-12-27" });
    await mount({ date: "2026-12-27" });
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
    expect(window.location.search).toBe("?date=2026-12-27&check=1");
  });
});
