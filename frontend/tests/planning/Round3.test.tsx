// ADR 0051 8.1 "leave and come back, a new day", fix round 2: a change of the served date is a new visit although the page was never left
// (an installed web app, a tab left open, scrolled). Only the Date is faked, so real timers (the one second, waitFor) keep running.
import { act, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { refreshFunctions } from "@/lib/functions";
import { dictionaries } from "@/lib/i18n";
import { announceRefresh } from "@/lib/refresh";
import { json, problem, proposal, weekResponse } from "../week/fixtures";
import { askView, FRIDAY, MONDAY, openToday, SATURDAY, server, setVisible, stubObserver, TUESDAY, withPlanning, yesView } from "./harness";

vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), push: vi.fn() }),
  usePathname: () => "/",
  useSearchParams: () => new URLSearchParams(),
}));

const P = () => dictionaries.en.planning.words;
const O = () => dictionaries.en.onboarding.words;
const KEY = "gc-planning-asked";
const NEXT_FRIDAY = "2027-01-15";
const card = () => screen.queryByTestId("planning-once");
const waitCard = () => waitFor(() => expect(card()).toBeInTheDocument());
const asked = (state: { puts: { path: string; body: unknown }[] }) => state.puts.filter((p) => p.path.endsWith("/asked"));
const settle = () => new Promise((r) => setTimeout(r, 80));
const proposalCard = () => document.querySelector(".wk-today-props");
const answered = () => withPlanning(yesView(), { ask: false, chosen: true });

beforeEach(() => {
  localStorage.clear();
  stubObserver();
  vi.useFakeTimers({ toFake: ["Date"] });
  vi.setSystemTime(new Date(`${FRIDAY}T12:00:00`));
  Object.defineProperty(window, "scrollY", { value: 300, configurable: true }); // scrolled: only the day change can end the visit
});
afterEach(() => {
  vi.useRealTimers();
  vi.restoreAllMocks();
  Object.defineProperty(window, "scrollY", { value: 0, configurable: true });
});

/** The clock and the served date move on, Vandaag reads its status again (the page is never left or remounted). */
function setup(extra: { proposals: unknown[] } = { proposals: [] }, over: Parameters<typeof server>[1] = {}) {
  const day = { now: FRIDAY };
  const s = server(askView(), { "GET /api/week": () => json(weekResponse({ view: "NONE", accepted: null, proposals: extra.proposals as never })), ...over }, { date: () => day.now });
  const go = async (date: string) => {
    day.now = date;
    vi.setSystemTime(new Date(`${date}T12:00:00`));
    await act(async () => {
      announceRefresh(["today"]);
    });
    await settle();
  };
  return { ...s, go, extra };
}

describe("a new served day ends the visit", () => {
  it("Friday untouched, Monday says ask false: the card is gone (page scrolled, no remount)", async () => {
    const { state, go } = setup();
    await openToday();
    await waitCard();
    state.view = answered();
    await go(MONDAY);
    await waitFor(() => expect(card()).toBeNull());
  });

  it("Friday answered, then Saturday: no result line any more and the proposal that waited shows", async () => {
    const extra = { proposals: [] as unknown[] };
    const { go } = setup(extra);
    await openToday();
    await waitCard();
    await userEvent.setup().click(screen.getByRole("button", { name: P()["planning.yes"] }));
    await screen.findByText(P()["planning.once.yes.sunday"], { exact: false });
    extra.proposals = [proposal({ workout: { date: SATURDAY, start: "19:30", kind: "BASKETBALL", title: "Basketbal", intensity: "HARD", minutes: 90 } })];
    await act(async () => {
      announceRefresh(["week"]);
    });
    await settle();
    expect(proposalCard()).toBeNull(); // held back while the card stands
    await go(SATURDAY);
    await waitFor(() => expect(card()).toBeNull());
    await waitFor(() => expect(proposalCard()).not.toBeNull());
  });

  it("Friday failed, then Monday: 'Niet opgeslagen' is gone with the card", async () => {
    const { state, go } = setup({ proposals: [] }, { "PUT /api/functions/planning": () => problem(500, "INTERNAL_ERROR") });
    await openToday();
    await waitCard();
    await userEvent.setup().click(screen.getByRole("button", { name: P()["planning.no"] }));
    await screen.findByRole("button", { name: O()["fn.retry"] });
    state.view = answered();
    await go(MONDAY);
    await waitFor(() => expect(card()).toBeNull());
    expect(screen.queryByText(O()["fn.saveFailed"])).toBeNull();
  });

  it("Friday failed, Saturday still says ask: the question is drawn new, without the old 'Niet opgeslagen'", async () => {
    const { go } = setup({ proposals: [] }, { "PUT /api/functions/planning": () => problem(500, "INTERNAL_ERROR") });
    await openToday();
    await waitCard();
    await userEvent.setup().click(screen.getByRole("button", { name: P()["planning.no"] }));
    await screen.findByRole("button", { name: O()["fn.retry"] });
    await go(SATURDAY);
    await waitCard();
    expect(screen.queryByText(O()["fn.saveFailed"])).toBeNull();
    expect(screen.getByRole("button", { name: P()["planning.yes"] })).toBeInTheDocument();
  });

  it("a report lost on Friday is sent again on Tuesday: exactly one more PUT, with that Friday", async () => {
    const { state, go } = setup();
    await openToday();
    await waitCard();
    for (const p of [screen.getByRole("heading", { name: P()["planning.question"] }), screen.getByRole("button", { name: P()["planning.yes"] }), screen.getByRole("button", { name: P()["planning.no"] })]) setVisible(p, true);
    await waitFor(() => expect(asked(state)).toHaveLength(1), { timeout: 3000 }); // the report; the fake server keeps `chosen: false`: it was lost
    expect(localStorage.getItem(KEY)).toBe(FRIDAY);
    state.view = withPlanning(askView(), { ask: false, chosen: false });
    await go(TUESDAY);
    await waitFor(() => expect(asked(state)).toHaveLength(2));
    await settle();
    expect(asked(state)).toHaveLength(2);
    expect(asked(state)[1].body).toEqual({ friday: FRIDAY });
  });

  it("left open until the next Friday, ask still true, a kept older Friday: no card", async () => {
    const { state, go } = setup();
    localStorage.setItem(KEY, FRIDAY);
    await openToday();
    await go(NEXT_FRIDAY);
    state.view = askView();
    await act(async () => {
      announceRefresh(["today"]);
    });
    await settle();
    expect(card()).toBeNull();
  });
});

describe("a save that still runs finishes first", () => {
  it("the day changes while the tap saves: the card stays until the answer is in, then the new day ends the visit", async () => {
    let release: (r: Response) => void = () => undefined;
    const { state, go } = setup({ proposals: [] }, {
      "PUT /api/functions/planning": () =>
        new Promise<Response>((r) => {
          release = r;
        }) as unknown as Response,
    });
    await openToday();
    await waitCard();
    await userEvent.setup().click(screen.getByRole("button", { name: P()["planning.yes"] }));
    state.view = answered();
    await go(SATURDAY);
    expect(card()).toBeInTheDocument();
    expect(screen.getByRole("button", { name: P()["planning.yes"] })).toBeInTheDocument(); // still the question, saving
    await act(async () => release(json(answered())));
    await waitFor(() => expect(card()).toBeNull());
  });
});

describe("a tap on the new day, before that day's reads have landed, belongs to the new visit", () => {
  /** A route that answers at once until `hold` is set, then waits for `open`. */
  const gate = (answer: () => Response) => {
    const g = { hold: false, open: () => undefined as void };
    const route = () => {
      if (!g.hold) return answer();
      return new Promise<Response>((r) => {
        g.open = () => r(answer());
      }) as unknown as Response;
    };
    return { g, route };
  };
  const yes = () => screen.getByRole("button", { name: P()["planning.yes"] });
  const line = () => screen.findByText(P()["planning.once.yes.sunday"], { exact: false });

  it("the functions are still being read: the line of the 200 stands and stays when that read lands", async () => {
    let view = askView();
    const { g, route } = gate(() => json(view));
    const { state, go } = setup({ proposals: [] }, { "GET /api/functions": route });
    await openToday();
    await waitCard();
    g.hold = true;
    await go(SATURDAY);
    await userEvent.setup().click(yes());
    await line();
    view = state.view;
    await act(async () => g.open());
    await settle();
    expect(await line()).toBeInTheDocument();
  });

  it("the functions landed and the status is slower: the line stays when the status lands", async () => {
    const { state, go } = setup();
    await openToday();
    await waitCard();
    vi.setSystemTime(new Date(`${SATURDAY}T12:00:00`)); // the clock has moved, the served date has not
    await act(async () => {
      await refreshFunctions();
    });
    expect(state.view.planning?.ask).toBe(true);
    await userEvent.setup().click(yes());
    await line();
    await go(SATURDAY);
    expect(await line()).toBeInTheDocument();
  });

  it("the save fails: 'Niet opgeslagen' stays, with its retry", async () => {
    const { g, route } = gate(() => json(askView()));
    const { go } = setup({ proposals: [] }, { "GET /api/functions": route, "PUT /api/functions/planning": () => problem(500, "INTERNAL_ERROR") });
    await openToday();
    await waitCard();
    g.hold = true;
    await go(SATURDAY);
    await userEvent.setup().click(yes());
    await act(async () => g.open());
    g.hold = false;
    await screen.findByRole("button", { name: O()["fn.retry"] });
    await go(SATURDAY);
    expect(screen.getByRole("button", { name: O()["fn.retry"] })).toBeInTheDocument();
  });
});

describe("what must keep working", () => {
  it("Friday to Saturday untouched, ask still true: the same card stays, not drawn again", async () => {
    const { go } = setup();
    await openToday();
    await waitCard();
    const before = card();
    await go(SATURDAY);
    expect(card()).toBe(before);
  });

  it("the same day, scrolled, an answer with ask false: the card stays", async () => {
    const { state } = setup();
    await openToday();
    await waitCard();
    state.view = answered();
    await act(async () => {
      announceRefresh(["today"]);
    });
    await settle();
    expect(card()).toBeInTheDocument();
  });

  it("the new day, but the read of the functions fails: the card stays", async () => {
    const down = { on: false };
    const { go } = setup({ proposals: [] }, { "GET /api/functions": () => (down.on ? problem(500, "INTERNAL_ERROR") : json(askView())) });
    await openToday();
    await waitCard();
    const before = card();
    down.on = true;
    await go(MONDAY);
    expect(card()).toBe(before); // no answer of the new day has landed: nothing ended the visit
  });
});
