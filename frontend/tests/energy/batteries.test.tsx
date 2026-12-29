// ADR 0035 (Lichaam, Gevoel, Hoofd) on the Energie day screen: the card, the one-statement-per-screen flow, the three rows, the old
// days, the consent and the reads/writes rules. The days are the contract fixtures (docs/adr/0035-fixtures/ and the regenerated
// docs/adr/0034-fixtures/), read as they are. The fake server keeps one state: a PUT changes it and the next GET shows it, so every
// answer a test gets is one the server could give after the one before it. Clock 2026-12-07 13:55Z (14:55 in Amsterdam).
process.env.TZ = "Europe/Amsterdam";

import { act, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { EnergyDayView } from "@/components/energy/EnergyDayView";
import { CONSENT_VERSION } from "@/components/energy/EnergySheet";
import { ENERGY_METRICS, parseEnergyDay } from "@/lib/api";
import { patternSentence, type Words } from "@/lib/energy";
import { dictionaries } from "@/lib/i18n";
import { json } from "../week/fixtures";
import { clock, fixture, fixture35, type Fixture } from "./dayFixtures";

vi.mock("next/navigation", () => ({ usePathname: () => "/energie", useRouter: () => ({ push: vi.fn(), refresh: vi.fn() }) }));

const e = dictionaries.en.energy.words as Record<string, string>;
const b = dictionaries.en.batteries.words as Record<string, string>;

type Bat = { editable: boolean; items: { key: string; battery: string; anchor: boolean; answer: number | null }[]; scores: Record<string, number | null>; overLimit: boolean | null; answered: number; total: number; complete: boolean; updatedAt: string | null };
type Patch = { answers?: Record<string, number | null>; overLimit?: boolean | null };
type Call = { method: string; path: string; body: Patch | undefined };
type Answer = Response | Error | Promise<Response | Error> | undefined;

const bat = (d: Fixture) => d.batteries as Bat;
/** Group A's nine statements (2026-12-06 is group A; the contract fixture of 2026-12-03 holds them), nothing answered. */
const groupA = () => bat(fixture35("battery-day-past")).items.map((i) => ({ ...i, answer: null }));

/** What the server answers after a write (ADR 0035 1.5 and 5.3, written out here as the oracle): the date's new `batteries`. */
function after(from: Bat, patch: Patch): Bat {
  const items = from.items.map((i) => (patch.answers && i.key in patch.answers ? { ...i, answer: patch.answers[i.key] } : i));
  const overLimit = patch.overLimit !== undefined ? patch.overLimit : from.overLimit;
  const score = (part: string) => {
    const a = items.filter((i) => i.battery === part && i.answer !== null).map((i) => i.answer as number);
    return a.length < 2 ? null : Math.floor((a.reduce((x, y) => x + y, 0) / a.length) * 25 + 0.5);
  };
  const scores = { BODY: score("BODY"), FEELING: score("FEELING"), MIND: score("MIND") };
  return { ...from, items, scores, overLimit, answered: items.filter((i) => i.answer !== null).length + (overLimit === null ? 0 : 1), complete: Object.values(scores).every((s) => s !== null) };
}

function gate() {
  let release: (r: Response | Error) => void = () => undefined;
  const promise = new Promise<Response | Error>((r) => (release = r));
  return { promise, release };
}

/** The fake server of one day. `handler` can answer a call first (a failure, a held answer); otherwise a PUT changes the state and a GET shows it. */
function backend(day: Fixture, handler: (c: Call, state: Bat | null, store: (s: Bat) => void) => Answer = () => undefined) {
  const calls: Call[] = [];
  let state: Bat | null = day.batteries ? bat(day) : null;
  vi.stubGlobal(
    "fetch",
    vi.fn(async (path: string, init?: RequestInit) => {
      const call: Call = { method: init?.method ?? "GET", path, body: init?.body ? (JSON.parse(String(init.body)) as Patch) : undefined };
      calls.push(call);
      const custom = handler(call, state, (s) => (state = s));
      if (custom !== undefined) {
        const r = await custom;
        if (r instanceof Error) throw r;
        return r.clone();
      }
      if (call.method === "GET" && path.startsWith("/api/energy/day")) return json({ ...day, batteries: state });
      if (call.method === "GET" && path === "/api/energy/categories") return json(fixture("energy-categories"));
      if (call.method === "PUT" && path.startsWith("/api/energy/batteries/") && state) {
        state = after(state, call.body ?? {});
        return json(state);
      }
      return json({ code: "NOT_MOCKED" }, 404);
    }),
  );
  return {
    calls,
    puts: () => calls.filter((c) => c.method === "PUT"),
    gets: () => calls.filter((c) => c.method === "GET" && c.path.startsWith("/api/energy/day")),
    state: () => state,
    /** The server stores something on its own (a held write it handles at a moment of the test's choosing). */
    setState: (s: Bat) => void (state = s),
  };
}

const mount = async (date?: string) => {
  const view = render(<EnergyDayView date={date} />);
  await waitFor(() => expect(view.container.querySelector("[aria-busy]")).toBeNull());
  return view;
};
const settle = () => act(async () => undefined);
const dialog = () => within(screen.getByRole("dialog", { name: b["battery.title"] }));
const radio = (name: string) => dialog().getByRole("radio", { name });
const progress = (n: number) => `Question ${n} of 10`;
const open = async (label: string) => {
  fireEvent.click(screen.getByRole("button", { name: label }));
  await screen.findByRole("dialog");
};
const tap = async (answer: number) => {
  fireEvent.click(radio(b[`battery.answer.${answer}`]));
  await settle();
};
const skip = () => fireEvent.click(dialog().getByRole("button", { name: b["battery.step.skip"] }));
/** The filled squares of the dialog's tally (the card behind it draws its own once something is stored). */
const stored = () => document.querySelectorAll('[role="dialog"] .bt-tally i[data-on]').length;

beforeEach(() => clock());
afterEach(() => {
  vi.useRealTimers();
  vi.unstubAllGlobals();
});

describe("the card (ADR 0035 2.5)", () => {
  it("the card starts the check at the first statement", async () => {
    const api = backend(fixture35("battery-day-new"));
    await mount();
    expect(screen.getByRole("heading", { name: b["battery.title"] })).toBeInTheDocument();
    expect(screen.getByText(b["battery.card.intro"])).toBeInTheDocument();
    const start = screen.getByRole("button", { name: b["battery.card.start"] });
    expect(start).toHaveClass("en-secondary", "en-heavy"); // 7.9 B1: a heavy outline, not the ink fill
    await open(b["battery.card.start"]);
    expect(dialog().getByText(progress(1))).toBeInTheDocument();
    expect(dialog().getByRole("heading", { name: b["battery.name.BODY"] })).toBeInTheDocument();
    expect(dialog().getByText(b["battery.item.BODY_STRENGTH"])).toBeInTheDocument(); // the day's first key: the anchor
    expect(dialog().getAllByRole("radio")).toHaveLength(5);
    expect(dialog().queryByRole("button", { name: b["battery.step.back"] })).not.toBeInTheDocument(); // no "Vorige" on screen 1
    expect(api.puts()).toHaveLength(0); // opening saves nothing
  });

  it("the statements are the day's own keys in the day's order (clients never compute the mix)", async () => {
    backend(fixture35("battery-day-partial"));
    await mount();
    await open(b["battery.card.resume"]);
    expect(dialog().getByText(b["battery.item.BODY_PAIN"])).toBeInTheDocument(); // screen 3 = the first without an answer
    fireEvent.click(dialog().getByRole("button", { name: b["battery.step.back"] }));
    expect(dialog().getByText(b["battery.item.BODY_AFTER_BREAK"])).toBeInTheDocument();
  });

  it("the screens follow `items`, not the date's rotation: 2026-12-07 is group B, the served items are group A", async () => {
    // a client that rotated by date would show BODY_AFTER_BREAK on screen 2; the server's items say BODY_WOKE_RESTED
    const day = fixture35("battery-day-new");
    backend({ ...day, batteries: { ...bat(day), items: groupA() } });
    await mount();
    await open(b["battery.card.start"]);
    skip();
    expect(dialog().getByText(b["battery.item.BODY_WOKE_RESTED"])).toBeInTheDocument();
    expect(dialog().queryByText(b["battery.item.BODY_AFTER_BREAK"])).not.toBeInTheDocument();
  });

  it("the old check endpoints are never called", async () => {
    const api = backend(fixture35("battery-day-new"));
    await mount();
    await open(b["battery.card.start"]);
    await tap(2);
    expect(api.calls.some((c) => c.path.startsWith("/api/energy/check"))).toBe(false); // 410 CHECK_RETIRED (ADR 0035 5.4)
  });

  it("a server without batteries and without an old answer shows no card (ADR 0035 5.7)", async () => {
    const day = { ...fixture35("battery-day-new") };
    delete day.batteries;
    backend(day);
    const { container } = await mount();
    expect(container.querySelector(".bt-card")).toBeNull();
    expect(screen.queryByRole("heading", { name: b["battery.title"] })).not.toBeInTheDocument();
  });

  it("a batteries object that breaks the contract draws no card", () => {
    const day = { ...fixture35("battery-day-new") };
    const broken = { ...bat(day), items: bat(day).items.map((i, k) => (k === 0 ? { ...i, answer: 7 } : i)) };
    expect(parseEnergyDay({ ...day, batteries: broken })?.batteries).toBeNull();
    expect(parseEnergyDay(day)?.batteries?.items).toHaveLength(9);
  });
});

describe("one statement per screen (ADR 0035 2.1-2.3)", () => {
  it("one tap saves only that statement and moves on", async () => {
    const api = backend(fixture35("battery-day-new"));
    await mount();
    await open(b["battery.card.start"]);
    await tap(3);
    expect(api.puts()).toHaveLength(1);
    expect(api.puts()[0]).toEqual({ method: "PUT", path: "/api/energy/batteries/2026-12-07", body: { answers: { BODY_STRENGTH: 3 } } }); // that key only
    expect(dialog().getByText(progress(2))).toBeInTheDocument();
    expect(dialog().getByText(b["battery.item.BODY_AFTER_BREAK"])).toBeInTheDocument();
    expect(dialog().getByText(b["battery.step.saved"])).toBeInTheDocument(); // the cue of the saved tap (7.8)
    expect(stored()).toBe(1);
    expect(dialog().getAllByRole("radio").every((r) => r.getAttribute("aria-checked") === "false")).toBe(true); // nothing is pre-selected
    expect(document.activeElement).toBe(document.querySelector(".bt-progress")); // focus follows the screen: progress, part, statement are read
  });

  it("an arrow key never saves", async () => {
    const api = backend(fixture35("battery-day-new"));
    await mount();
    await open(b["battery.card.start"]);
    radio(b["battery.answer.0"]).focus();
    fireEvent.keyDown(radio(b["battery.answer.0"]), { key: "ArrowDown" });
    expect(radio(b["battery.answer.1"])).toHaveFocus();
    fireEvent.keyDown(radio(b["battery.answer.1"]), { key: "ArrowDown" });
    expect(radio(b["battery.answer.2"])).toHaveFocus();
    await settle();
    expect(api.puts()).toHaveLength(0);
    fireEvent.click(radio(b["battery.answer.2"])); // Enter or Space is the button's own click
    await settle();
    expect(api.puts()).toHaveLength(1);
  });

  it("a failed save stays on the screen and says not saved", async () => {
    let fails = 1;
    const api = backend(fixture35("battery-day-new"), (c) => {
      if (c.method === "PUT" && fails-- > 0) return json({ code: "INTERNAL" }, 500);
      return undefined;
    });
    await mount();
    await open(b["battery.card.start"]);
    await tap(4);
    expect(dialog().getByRole("alert")).toHaveTextContent(e["energy.saveFailed"]);
    expect(dialog().getByText(progress(1))).toBeInTheDocument(); // still screen 1
    expect(radio(b["battery.answer.4"])).toHaveAttribute("aria-checked", "false"); // the tapped answer is not shown as stored
    expect(radio(b["battery.answer.4"])).not.toHaveAttribute("aria-disabled"); // and can be tapped again
    expect(dialog().queryByText(b["battery.step.saved"])).not.toBeInTheDocument(); // never "Opgeslagen." next to "Niet opgeslagen."
    fireEvent.click(dialog().getByRole("button", { name: e["energy.retry"] })); // "Opnieuw" sends the same answer
    await settle();
    expect(api.puts().map((c) => c.body)).toEqual([{ answers: { BODY_STRENGTH: 4 } }, { answers: { BODY_STRENGTH: 4 } }]);
    expect(dialog().getByText(progress(2))).toBeInTheDocument();
    expect(dialog().queryByRole("alert")).not.toBeInTheDocument();
  });

  it("the backend not being reachable is the same failure line (ADR 0035 2.2)", async () => {
    backend(fixture35("battery-day-new"), (c) => (c.method === "PUT" ? new TypeError("network") : undefined));
    await mount();
    await open(b["battery.card.start"]);
    await tap(1);
    expect(dialog().getByRole("alert")).toHaveTextContent(e["energy.saveFailed"]);
    expect(dialog().getByText(progress(1))).toBeInTheDocument();
  });

  it("any other 400 stays on the screen as not saved: only a date error closes the flow", async () => {
    backend(fixture35("battery-day-new"), (c) => (c.method === "PUT" ? json(fixture35("battery-put-invalid"), 400) : undefined)); // BATTERY_INVALID field item
    await mount();
    await open(b["battery.card.start"]);
    await tap(1);
    expect(screen.getByRole("dialog")).toBeInTheDocument();
    expect(dialog().getByRole("alert")).toHaveTextContent(e["energy.saveFailed"]);
    expect(screen.queryByText(b["battery.error.date"])).not.toBeInTheDocument();
  });

  it("closing keeps what was answered and the card offers to continue at the first open statement", async () => {
    backend(fixture35("battery-day-new"));
    await mount();
    await open(b["battery.card.start"]);
    await tap(3); // screen 1 stored
    skip(); // screen 2 skipped
    await tap(2); // screen 3 stored
    fireEvent.click(dialog().getByRole("button", { name: e["energy.close"] }));
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
    expect(screen.getByText("2 of 10 answered")).toBeInTheDocument();
    expect(screen.getByText(b["battery.card.kept"])).toBeInTheDocument();
    expect(screen.getByRole("heading", { name: b["battery.title"] })).toHaveFocus(); // focus goes to the card's heading
    await open(b["battery.card.resume"]);
    expect(dialog().getByText(progress(2))).toBeInTheDocument(); // the skipped one is asked again
    expect(dialog().getByText(b["battery.item.BODY_AFTER_BREAK"])).toBeInTheDocument();
  });

  it("Escape closes like Sluiten", async () => {
    backend(fixture35("battery-day-new"));
    await mount();
    await open(b["battery.card.start"]);
    fireEvent.keyDown(screen.getByRole("dialog"), { key: "Escape" });
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
  });

  it("skip stores nothing and moves on", async () => {
    const api = backend(fixture35("battery-day-new"));
    await mount();
    await open(b["battery.card.start"]);
    skip();
    expect(api.puts()).toHaveLength(0);
    expect(dialog().getByText(progress(2))).toBeInTheDocument();
    expect(dialog().queryByText(b["battery.step.saved"])).not.toBeInTheDocument(); // no cue: nothing was saved
    expect(stored()).toBe(0); // the square stays open
  });

  it("back shows the stored answer selected", async () => {
    const api = backend(fixture35("battery-day-partial"));
    await mount();
    await open(b["battery.card.resume"]); // screen 3
    fireEvent.click(dialog().getByRole("button", { name: b["battery.step.back"] }));
    expect(dialog().getByText(progress(2))).toBeInTheDocument();
    expect(radio(b["battery.answer.2"])).toHaveAttribute("aria-checked", "true"); // BODY_AFTER_BREAK is 2 in the fixture
    expect(radio(b["battery.answer.2"]).querySelector("svg")).not.toBeNull(); // shape, not colour alone
    expect(dialog().getByRole("button", { name: b["battery.step.next"] })).toBeInTheDocument(); // "Volgende" with a stored answer
    expect(dialog().queryByRole("button", { name: b["battery.step.skip"] })).not.toBeInTheDocument();
    await tap(0); // a new tap replaces it: the last answer wins
    expect(api.puts()[0].body).toEqual({ answers: { BODY_AFTER_BREAK: 0 } });
  });

  it("tapping the stored answer moves on without a request (7.9 B5) and still says saved", async () => {
    const api = backend(fixture35("battery-day-partial"));
    await mount();
    await open(b["battery.card.resume"]);
    fireEvent.click(dialog().getByRole("button", { name: b["battery.step.back"] }));
    fireEvent.click(radio(b["battery.answer.2"])); // already stored
    await settle();
    expect(api.puts()).toHaveLength(0);
    expect(dialog().getByText(progress(3))).toBeInTheDocument();
    expect(dialog().getByText(b["battery.step.saved"])).toBeInTheDocument();
  });

  it("the tenth screen asks about the limit", async () => {
    const api = backend(fixture35("battery-day-new"));
    await mount();
    await open(b["battery.card.start"]);
    for (let i = 0; i < 9; i++) skip();
    expect(dialog().getByText(progress(10))).toBeInTheDocument();
    expect(dialog().getByRole("heading", { name: e["energy.check.overLimit"] })).toBeInTheDocument();
    expect(dialog().queryByRole("heading", { name: b["battery.name.MIND"] })).not.toBeInTheDocument(); // no part name
    expect(dialog().getAllByRole("radio").map((r) => r.textContent)).toEqual([e["energy.check.yes"], e["energy.check.no"]]);
    fireEvent.click(radio(e["energy.check.no"]));
    await settle();
    expect(api.puts()[0].body).toEqual({ overLimit: false });
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument(); // after the tenth screen the flow closes
    expect(screen.getByRole("heading", { name: b["battery.title"] })).toHaveFocus();
    expect(screen.getByText("1 of 10 answered")).toBeInTheDocument();
  });

  it("yesterday uses the yesterday statements", async () => {
    // 2026-12-06 is group A (ADR 0035 1.3): the server gives that date's own nine, not 2026-12-07's
    const day = fixture35("battery-day-new");
    const api = backend({ ...day, date: "2026-12-06", batteries: { ...bat(day), items: groupA() } });
    await mount("2026-12-06");
    expect(screen.getByText(b["battery.card.introYesterday"])).toBeInTheDocument();
    await open(b["battery.card.start"]);
    expect(dialog().getByText(b["battery.item.BODY_STRENGTH.yesterday"])).toBeInTheDocument();
    expect(dialog().getByText(b["battery.step.hintYesterday"])).toBeInTheDocument();
    await tap(1);
    expect(api.puts()[0].path).toBe("/api/energy/batteries/2026-12-06");
    for (let i = 0; i < 8; i++) skip();
    expect(dialog().getByRole("heading", { name: e["energy.check.overLimitYesterday"] })).toBeInTheDocument();
  });
});

describe("a date error and a refused consent (ADR 0035 2.4, ADR 0034)", () => {
  it("a date error closes the flow and reloads the day", async () => {
    // midnight passed with the flow open: the save is 400 BATTERY_INVALID field date; the day read again is a date that is not editable
    let late = false;
    const api = backend(fixture35("battery-day-new"), (c) => {
      if (c.method === "PUT") {
        late = true;
        return json({ ...fixture35("battery-put-invalid"), field: "date" }, 400);
      }
      if (c.method === "GET" && c.path.startsWith("/api/energy/day") && late) return json({ ...fixture35("battery-day-past"), date: fixture35("battery-day-new").date }); // the same date, now closed, with the answers it holds
      return undefined;
    });
    await mount();
    await open(b["battery.card.start"]);
    const readsBefore = api.gets().length;
    await tap(2);
    await waitFor(() => expect(screen.queryByRole("dialog")).not.toBeInTheDocument());
    expect(api.gets().length).toBeGreaterThan(readsBefore); // the day was read again
    expect(screen.getByRole("alert")).toHaveTextContent(b["battery.error.date"]);
    expect(screen.queryByRole("button", { name: b["battery.card.start"] })).not.toBeInTheDocument(); // no verb: editable false
    expect(screen.queryByRole("button", { name: b["battery.card.change"] })).not.toBeInTheDocument();
    expect(screen.getByRole("heading", { name: b["battery.title"] })).toHaveFocus();
    expect(screen.getAllByText(b["battery.score.none"]).length).toBeGreaterThan(0); // Gevoel of the past day has too few answers
  });

  it("a date error on a date with nothing stored keeps the card: heading, the words, no verb, focus on the heading", async () => {
    // "Gisteren", not started: after midnight the server has no day row and the date is no longer editable, so the same date answers with
    // `batteries: null` and no old check (ADR 0035 5.3 and the BT2 ruling): the card must not vanish without a word
    const day = fixture35("battery-day-new");
    let late = false;
    backend(day, (c) => {
      if (c.method === "PUT") {
        late = true;
        return json({ ...fixture35("battery-put-invalid"), field: "date" }, 400);
      }
      if (c.method === "GET" && c.path.startsWith("/api/energy/day") && late) return json({ ...day, batteries: null, check: null });
      return undefined;
    });
    await mount();
    await open(b["battery.card.start"]);
    await tap(2);
    await waitFor(() => expect(screen.queryByRole("dialog")).not.toBeInTheDocument());
    expect(await screen.findByRole("alert")).toHaveTextContent(b["battery.error.date"]);
    expect(screen.getByRole("heading", { name: b["battery.title"] })).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: b["battery.card.start"] })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: b["battery.card.change"] })).not.toBeInTheDocument();
    expect(screen.getByRole("heading", { name: b["battery.title"] })).toHaveFocus();
  });

  it("an open flow closes when the date passes: the poll after midnight shows the new date's card, not the old flow at its old step", async () => {
    const day = fixture35("battery-day-new");
    let next = false;
    const api = backend(day, (c) => {
      if (c.method === "GET" && c.path.startsWith("/api/energy/day") && next) return json({ ...day, date: "2026-12-08", batteries: { ...bat(day), items: groupA() } });
      return undefined;
    });
    await mount();
    await open(b["battery.card.start"]);
    await tap(1);
    await tap(1);
    expect(dialog().getByText(progress(3))).toBeInTheDocument();
    next = true;
    await act(async () => void (await vi.advanceTimersByTimeAsync(5 * 60_000 + 100))); // the poll reads the next date
    expect(api.gets().length).toBeGreaterThan(1);
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
    expect(screen.getByRole("button", { name: b["battery.card.start"] })).toBeInTheDocument(); // the new date, nothing answered yet
    expect(screen.getByRole("heading", { name: b["battery.title"] })).toHaveFocus(); // not <body>: the dialog he was in is gone
  });

  it("leaving the page with the flow open hands no focus to the next visit (#185)", async () => {
    backend(fixture35("battery-day-new"));
    const first = await mount();
    await open(b["battery.card.start"]);
    first.unmount();
    await mount();
    expect(screen.getByRole("heading", { name: b["battery.title"] })).not.toHaveFocus();
  });

  it("an open flow closes when the date passes: a wake read after the phone was locked overnight", async () => {
    const day = fixture35("battery-day-new");
    let next = false;
    backend(day, (c) => {
      if (c.method === "GET" && c.path.startsWith("/api/energy/day") && next) return json({ ...day, date: "2026-12-08", batteries: { ...bat(day), items: groupA() } });
      return undefined;
    });
    await mount();
    await open(b["battery.card.start"]);
    await tap(1);
    next = true;
    await act(async () => {
      window.dispatchEvent(new Event("focus"));
    });
    await waitFor(() => expect(screen.queryByRole("dialog")).not.toBeInTheDocument());
    expect(screen.getByRole("button", { name: b["battery.card.start"] })).toBeInTheDocument();
    expect(screen.getByRole("heading", { name: b["battery.title"] })).toHaveFocus();
  });

  it("a statement with an unknown key shows no raw key and no empty radiogroup; Sla over moves on", async () => {
    const day = fixture35("battery-day-new");
    const items = [...bat(day).items];
    items.splice(1, 0, { key: "BODY_NEW_THING", battery: "BODY", anchor: false, answer: null });
    backend({ ...day, batteries: { ...bat(day), items } });
    await mount();
    await open(b["battery.card.start"]);
    skip();
    expect(dialog().getByText("Question 2 of 11")).toBeInTheDocument(); // ten statements now
    expect(screen.getByRole("dialog").textContent).not.toContain("BODY_NEW_THING");
    expect(dialog().queryByRole("radiogroup")).not.toBeInTheDocument();
    skip();
    expect(dialog().getByRole("radiogroup")).toBeInTheDocument();
  });

  it("a refused consent (409 ENERGY_CONSENT_REQUIRED) closes the flow and the re-read shows the terms again", async () => {
    let refused = false;
    backend(fixture35("battery-day-new"), (c) => {
      if (c.method === "PUT") {
        refused = true;
        return json({ code: "ENERGY_CONSENT_REQUIRED" }, 409);
      }
      if (c.method === "GET" && c.path.startsWith("/api/energy/day") && refused) return json(fixture("energy-day-consent-missing"));
      return undefined;
    });
    await mount();
    await open(b["battery.card.start"]);
    await tap(2);
    expect(await screen.findByText(e["energy.consentMissing"])).toBeInTheDocument();
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
  });
});

describe("the three rows, the old days (ADR 0035 3)", () => {
  it("the complete card shows three rows with numbers", async () => {
    backend(fixture35("battery-day-complete"));
    await mount();
    const rows = screen.getAllByRole("listitem").filter((li) => li.classList.contains("bt-row"));
    expect(rows).toHaveLength(3);
    expect(rows.map((r) => r.querySelector(".ed-sr")?.textContent)).toEqual(["Body: 88 of 100", "Feeling: 42 of 100", "Mind: 92 of 100"]);
    expect(rows.map((r) => r.querySelector(".bt-n")?.textContent)).toEqual(["88", "42", "92"]);
    expect((rows[1].querySelector(".bt-track > i") as HTMLElement).style.width).toBe("42%");
    expect(rows.map((r) => r.querySelector(".bt-name")?.textContent)).toEqual([b["battery.name.BODY"], b["battery.name.FEELING"], b["battery.name.MIND"]]);
    expect(screen.getByText(e["energy.check.answer.overYes"])).toBeInTheDocument();
    expect(screen.getByRole("button", { name: b["battery.card.change"] })).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: b["battery.card.start"] })).not.toBeInTheDocument();
  });

  it("Aanpassen opens screen 1 with the stored answers selected", async () => {
    backend(fixture35("battery-day-complete"));
    await mount();
    await open(b["battery.card.change"]);
    expect(dialog().getByText(progress(1))).toBeInTheDocument();
    expect(radio(b["battery.answer.4"])).toHaveAttribute("aria-checked", "true"); // BODY_STRENGTH is 4
    expect(stored()).toBe(9); // eight statements and the limit question
  });

  it("a part with too few answers says so in words, never a zero", async () => {
    backend(fixture35("battery-day-past"));
    const { container } = await mount("2026-12-03");
    const none = container.querySelectorAll(".bt-row .bt-none");
    expect(none).toHaveLength(2); // Feeling has none, Mind one: fewer than two of three answered (ADR 0035 1.5)
    expect(none[0]).toHaveTextContent(b["battery.score.none"]);
    expect(screen.getByText(b["battery.score.noneAlt"].replace("{part}", b["battery.name.FEELING"]))).toBeInTheDocument(); // "Feeling: too few answers"
    expect(container.querySelectorAll(".bt-row .bt-track")).toHaveLength(1); // Body has a score: only its bar is drawn
    expect(screen.queryByRole("button", { name: b["battery.card.change"] })).not.toBeInTheDocument(); // a past date has no verb
  });

  it("an old day shows Moeheid and no card", async () => {
    const api = backend(fixture("energy-day-yesterday")); // the old answer, batteries null
    await mount("2026-12-06");
    expect(screen.getByText(/Tiredness:/)).toHaveTextContent(`Tiredness: ${e["energy.check.3"]}`);
    expect(screen.getByText(b["battery.old.note"])).toBeInTheDocument();
    expect(screen.queryByRole("heading", { name: b["battery.title"] })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: b["battery.card.start"] })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: b["battery.card.change"] })).not.toBeInTheDocument();
    expect(screen.queryByText(b["battery.card.intro"])).not.toBeInTheDocument();
    expect(api.puts()).toHaveLength(0);
  });

  it("the old answer of the deploy day shows under the new card, once", async () => {
    // ok-mixed: an old check (level 4) and three battery answers on the same day (ADR 0035 3.4)
    backend(fixture("energy-day-ok-mixed"));
    const { container } = await mount();
    const card = container.querySelector(".bt-card") as HTMLElement;
    expect(within(card).getByText(b["battery.card.progress"].replace("{n}", "3").replace("{total}", "10"))).toBeInTheDocument();
    expect(within(card).getByText(/Tiredness:/)).toHaveTextContent(`Tiredness: ${e["energy.check.4"]}`);
    expect(within(card).getByText(b["battery.old.note"])).toBeInTheDocument();
    expect(screen.getAllByText(/Tiredness:/)).toHaveLength(1);
  });
});

describe("the dialog and the request (ADR 0035 2.2, 7.9 B4 and B6)", () => {
  it("everything behind the dialog is inert while it is open and not afterwards", async () => {
    backend(fixture35("battery-day-new"));
    const { container } = await mount();
    await open(b["battery.card.start"]);
    const page = container; // the test's mount point is a child of body, like the app's own root
    expect(page).toHaveAttribute("inert");
    expect(page).not.toHaveAttribute("aria-hidden"); // inert only: both together stop VoiceOver from leaving the dialog
    expect(screen.getByRole("dialog").closest("[inert]")).toBeNull();
    fireEvent.click(dialog().getByRole("button", { name: e["energy.close"] }));
    expect(page).not.toHaveAttribute("inert");
  });

  it("during a request the answers, Vorige and Sla over are aria-disabled, Sluiten stays active, and a second tap sends nothing", async () => {
    const held = gate();
    const api = backend(fixture35("battery-day-partial"), (c) => (c.method === "PUT" ? held.promise : undefined));
    await mount();
    await open(b["battery.card.resume"]); // screen 3, BODY_PAIN
    fireEvent.click(radio(b["battery.answer.1"]));
    await settle();
    expect(api.puts()).toHaveLength(1);
    expect(radio(b["battery.answer.1"])).toHaveAttribute("data-pending");
    for (const r of dialog().getAllByRole("radio")) expect(r).toHaveAttribute("aria-disabled", "true"); // never `disabled`: focus stays
    expect(dialog().getByRole("button", { name: b["battery.step.back"] })).toHaveAttribute("aria-disabled", "true");
    expect(dialog().getByRole("button", { name: b["battery.step.skip"] })).toHaveAttribute("aria-disabled", "true");
    expect(dialog().getByRole("button", { name: e["energy.close"] })).not.toHaveAttribute("aria-disabled");
    fireEvent.click(radio(b["battery.answer.3"]));
    fireEvent.click(dialog().getByRole("button", { name: b["battery.step.skip"] }));
    fireEvent.click(dialog().getByRole("button", { name: b["battery.step.back"] }));
    await settle();
    expect(api.puts()).toHaveLength(1); // one request in flight at a time
    expect(dialog().getByText(progress(3))).toBeInTheDocument(); // and the screen did not move
    held.release(json(after(bat(fixture35("battery-day-partial")), { answers: { BODY_PAIN: 1 } })));
    await settle();
    expect(dialog().getByText(progress(4))).toBeInTheDocument();
  });

  it("Sluiten during a request does not cancel it: the card uses the 200 body when it lands", async () => {
    const held = gate();
    const api = backend(fixture35("battery-day-new"), (c) => (c.method === "PUT" ? held.promise : undefined));
    await mount();
    await open(b["battery.card.start"]);
    fireEvent.click(radio(b["battery.answer.3"]));
    await settle();
    fireEvent.click(dialog().getByRole("button", { name: e["energy.close"] }));
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
    expect(screen.getByText(b["battery.card.intro"])).toBeInTheDocument(); // not landed yet
    held.release(json(after(bat(fixture35("battery-day-new")), { answers: { BODY_STRENGTH: 3 } })));
    await settle();
    expect(screen.getByText("1 of 10 answered")).toBeInTheDocument();
    expect(api.puts()).toHaveLength(1);
  });
});

describe("reads and writes (agent-os/standards/frontend/ui-states.md)", () => {
  it("a GET during a PUT: a read sent before the write finished never applies after it", async () => {
    const heldPut = gate();
    const heldGet = gate();
    let reads = 0;
    const api = backend(fixture35("battery-day-new"), (c) => {
      if (c.method === "PUT") return heldPut.promise;
      if (c.method === "GET" && c.path.startsWith("/api/energy/day") && ++reads === 2) return heldGet.promise; // the poll's read, sent during the write
      return undefined;
    });
    await mount();
    await open(b["battery.card.start"]);
    fireEvent.click(radio(b["battery.answer.3"]));
    await settle();
    await act(async () => void (await vi.advanceTimersByTimeAsync(5 * 60_000 + 100))); // the 5-minute poll fires while the PUT is on its way
    expect(api.gets()).toHaveLength(2);
    const stored = after(bat(fixture35("battery-day-new")), { answers: { BODY_STRENGTH: 3 } });
    api.setState(stored); // the server holds the write once it answers
    heldPut.release(json(stored));
    await settle();
    heldGet.release(json(fixture35("battery-day-new"))); // the older read answers last, with the state before the write
    await settle();
    fireEvent.click(dialog().getByRole("button", { name: e["energy.close"] }));
    expect(screen.getByText("1 of 10 answered")).toBeInTheDocument(); // the write's state stays
    // R25 (#61): the dropped read is done again once, after the write ended, and says what the server holds
    await waitFor(() => expect(api.gets()).toHaveLength(3));
    await settle();
    expect(api.gets()).toHaveLength(3);
  });

  it("responses out of order: the older write's body never replaces the newer one", async () => {
    const first = gate();
    let n = 0;
    const api = backend(fixture35("battery-day-new"), (c, state, store) => {
      if (c.method !== "PUT") return undefined;
      n++;
      // the server handles them in the order sent: the second body contains both answers, the first only its own
      if (n === 1) {
        store(after(state as Bat, c.body ?? {}));
        return first.promise;
      }
      const both = after(state as Bat, c.body ?? {});
      store(both);
      return json(both);
    });
    await mount();
    await open(b["battery.card.start"]);
    fireEvent.click(radio(b["battery.answer.3"])); // write 1, held
    await settle();
    fireEvent.click(dialog().getByRole("button", { name: e["energy.close"] }));
    await open(b["battery.card.start"]); // still the old card: write 1 has not landed
    skip();
    await tap(2); // write 2 (screen 2) lands first
    fireEvent.click(dialog().getByRole("button", { name: e["energy.close"] }));
    expect(screen.getByText("2 of 10 answered")).toBeInTheDocument();
    first.release(json(after(bat(fixture35("battery-day-new")), { answers: { BODY_STRENGTH: 3 } }))); // write 1's body lands late
    await settle();
    expect(screen.getByText("2 of 10 answered")).toBeInTheDocument(); // and does not move the card back to one
    expect(api.puts()).toHaveLength(2);
  });

  /** Write 1 is slow and held; he closes, reopens and answers screen 2 (write 2). */
  const secondWrite = async () => {
    await mount();
    await open(b["battery.card.start"]);
    fireEvent.click(radio(b["battery.answer.3"])); // write 1, held
    await settle();
    fireEvent.click(dialog().getByRole("button", { name: e["energy.close"] }));
    await open(b["battery.card.start"]); // still the old card: write 1 has not landed
    skip();
    fireEvent.click(radio(b["battery.answer.2"])); // write 2
    await settle();
  };

  it("write 2 fails while write 1 is on its way: write 1's answer, stored by the server, shows after one read (B10)", async () => {
    const first = gate();
    let n = 0;
    const api = backend(fixture35("battery-day-new"), (c) => {
      if (c.method !== "PUT") return undefined;
      if (++n === 1) return first.promise; // the server stores write 1 when its answer is released below
      return json({ code: "INTERNAL" }, 500); // write 2 stores nothing
    });
    await secondWrite();
    expect(dialog().getByRole("alert")).toHaveTextContent(e["energy.saveFailed"]);
    fireEvent.click(dialog().getByRole("button", { name: e["energy.close"] }));
    expect(screen.queryByText("1 of 10 answered")).not.toBeInTheDocument(); // nothing known yet: the re-read of write 2 was dropped while write 1 ran
    const readsBefore = api.gets().length;
    const stored1 = after(bat(fixture35("battery-day-new")), { answers: { BODY_STRENGTH: 3 } });
    api.setState(stored1);
    first.release(json(stored1));
    await settle();
    await settle();
    expect(api.gets().length).toBe(readsBefore + 1); // one read, not one per dropped body
    expect(screen.getByText("1 of 10 answered")).toBeInTheDocument();
  });

  it("the server handles write 2 first: write 1's body is the full state but arrives last, and the card ends with both answers (B10)", async () => {
    const one = gate();
    const two = gate();
    let n = 0;
    const api = backend(fixture35("battery-day-new"), (c, state, store) => {
      if (c.method !== "PUT") return undefined;
      n++;
      if (n === 2) {
        // write 2 is handled first: only its own answer is stored
        const s = after(state as Bat, c.body ?? {});
        store(s);
        return two.promise.then((r) => (r instanceof Error ? r : json(s)));
      }
      return one.promise;
    });
    await secondWrite();
    // write 1 is handled second: its body holds both answers
    const both = after(after(bat(fixture35("battery-day-new")), { answers: { [bat(fixture35("battery-day-new")).items[1].key]: 2 } }), { answers: { BODY_STRENGTH: 3 } });
    two.release(json({}));
    await settle();
    fireEvent.click(dialog().getByRole("button", { name: e["energy.close"] }));
    expect(screen.getByText("1 of 10 answered")).toBeInTheDocument(); // write 2's own body: only its answer (the newest sent applies)
    // the server now stores write 1 as well and answers it last
    const readsBefore = api.gets().length;
    api.setState(both);
    one.release(json(both));
    await settle();
    await settle();
    expect(api.gets().length).toBe(readsBefore + 1);
    expect(screen.getByText("2 of 10 answered")).toBeInTheDocument();
  });
});

describe("consent energie-2 (ADR 0035 4.1; 7.9 B3)", () => {
  it("this client was built for energie-2", () => {
    expect(CONSENT_VERSION).toBe("energie-2");
  });

  it("the terms sheet says they changed whenever the stored consent is an earlier one", async () => {
    backend(fixture("energy-day-consent-missing"), (c) => (c.path === "/api/energy/consent" ? json(fixture35("energy-consent-outdated")) : undefined));
    await mount();
    fireEvent.click(screen.getByRole("button", { name: e["energy.consentMissing.read"] }));
    expect(await screen.findByText(e["energy.consent.changed"])).toBeInTheDocument();
    expect(within(screen.getByRole("dialog")).getByText(b["battery.consent.what"])).toBeInTheDocument();
  });

  it("a first consent (nothing accepted yet) does not say the terms changed", async () => {
    backend(fixture("energy-day-consent-missing"), (c) => (c.path === "/api/energy/consent" ? json({ version: "energie-2", acceptedVersion: null, acceptedAt: null }) : undefined));
    await mount();
    fireEvent.click(screen.getByRole("button", { name: e["energy.consentMissing.read"] }));
    await screen.findByRole("dialog");
    await settle();
    expect(screen.queryByText(e["energy.consent.changed"])).not.toBeInTheDocument();
  });
});

describe("the consent version is this bundle's own (ADR 0035 4.1)", () => {
  const reload = vi.fn();
  const postBodies = (api: { calls: Call[] }) => api.calls.filter((c) => c.method === "POST" && c.path === "/api/energy/consent").map((c) => c.body);
  beforeEach(() => {
    reload.mockReset();
    sessionStorage.clear();
    vi.stubGlobal("location", { ...window.location, reload });
  });
  // the server's text is newer (energie-3) than this bundle (energie-2): the day names it
  const newer = () => ({ ...fixture("energy-day-consent-missing"), consentVersion: "energie-3" });
  const mismatch = (c: Call) => (c.method === "POST" && c.path === "/api/energy/consent" ? json({ code: "CONSENT_VERSION_MISMATCH" }, 400) : undefined);

  it("agreeing posts the built-in version even when the day names another one", async () => {
    const api = backend(newer(), (c) => (c.method === "POST" && c.path === "/api/energy/consent" ? json({ version: "energie-2", acceptedVersion: "energie-2", acceptedAt: "2026-12-07T13:55:00Z" }) : undefined));
    await mount();
    fireEvent.click(screen.getByRole("button", { name: e["energy.consentMissing.read"] }));
    await screen.findByRole("dialog");
    fireEvent.click(screen.getByRole("button", { name: e["energy.consent.agree"] }));
    await settle();
    expect(postBodies(api)).toEqual([{ version: "energie-2" }]);
  });

  it("a mismatch reloads the page once, to fetch the newer bundle", async () => {
    const api = backend(newer(), mismatch);
    await mount();
    fireEvent.click(screen.getByRole("button", { name: e["energy.consentMissing.read"] }));
    await screen.findByRole("dialog");
    fireEvent.click(screen.getByRole("button", { name: e["energy.consent.agree"] }));
    await settle();
    expect(reload).toHaveBeenCalledTimes(1);
    expect(postBodies(api)).toEqual([{ version: "energie-2" }]); // never the server's text
  });

  it("the second mismatch in the session does not reload again: it says the terms changed, with the failure line", async () => {
    sessionStorage.setItem("garmincoach.consentReload", "1");
    const api = backend(newer(), mismatch);
    await mount();
    fireEvent.click(screen.getByRole("button", { name: e["energy.consentMissing.read"] }));
    await screen.findByRole("dialog");
    fireEvent.click(screen.getByRole("button", { name: e["energy.consent.agree"] }));
    await settle();
    expect(reload).not.toHaveBeenCalled();
    expect(screen.getByText(e["energy.consent.changed"])).toBeInTheDocument();
    expect(screen.getByRole("alert")).toBeInTheDocument();
    expect(postBodies(api)).toEqual([{ version: "energie-2" }]); // and still not the server's version
  });
});

describe("the sentences of the insights (ADR 0035 6.1, 7.7)", () => {
  it("every metric of the contract has a sentence for both valences, in the energy or the batteries words", () => {
    for (const metric of ENERGY_METRICS) {
      for (const valence of ["WORSE", "BETTER"]) {
        expect(patternSentence(dictionaries.nl.energy.words as Words, dictionaries.nl.batteries.words as Words, metric, valence), `${metric}.${valence} nl`).toBeTruthy();
        expect(patternSentence(dictionaries.en.energy.words as Words, dictionaries.en.batteries.words as Words, metric, valence), `${metric}.${valence} en`).toBeTruthy();
      }
    }
  });
  it("the metrics are the eleven of ADR 0035 6.1, in its order", () => {
    expect([...ENERGY_METRICS]).toEqual(["BODY_NEXT", "FEELING_NEXT", "MIND_NEXT", "BB_WAKE_NEXT", "OVER_LIMIT_NEXT", "FATIGUE_NEXT", "LOWEST_SAME", "BODY_SAME", "FEELING_SAME", "MIND_SAME", "FATIGUE_SAME"]);
  });
});
