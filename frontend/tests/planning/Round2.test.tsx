// ADR 0051 step 1, fix round 1 after the independent review: a lost report is sent again on any day (H9), the question waits for the first read
// of the week (H10), a save that runs while Vandaag is left, nothing reported while a tap saves, the report follows the real elements, the
// Friday the card was drawn at, the focus after "Opnieuw" and a late answer. The harness here reads NOTHING by itself (`mountToday`).
import { act, cleanup, fireEvent, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { refreshFunctions } from "@/lib/functions";
import { dictionaries } from "@/lib/i18n";
import { announceRefresh } from "@/lib/refresh";
import { json, problem, proposal, weekResponse } from "../week/fixtures";
import { askView, FakeIO, FRIDAY, heldWeek, mountToday, MONDAY, openToday, server, setVisible, stubObserver, SUNDAY, THURSDAY, TUESDAY, withFakeTime, withoutPlanning, withPlanning, yesView } from "./harness";

vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), push: vi.fn() }),
  usePathname: () => "/",
  useSearchParams: () => new URLSearchParams(),
}));

const P = () => dictionaries.en.planning.words;
const O = () => dictionaries.en.onboarding.words;
const KEY = "gc-planning-asked";
const card = () => screen.queryByTestId("planning-once");
const question = () => screen.getByRole("heading", { name: P()["planning.question"] });
const yes = () => screen.getByRole("button", { name: P()["planning.yes"] });
const no = () => screen.getByRole("button", { name: P()["planning.no"] });
const waitCard = () => waitFor(() => expect(card()).toBeInTheDocument());
const asked = (state: { puts: { path: string; body: unknown }[] }) => state.puts.filter((p) => p.path.endsWith("/asked"));
const parts = () => [question(), yes(), no()];
const read = () =>
  act(async () => {
    await refreshFunctions();
  });
const settle = () => new Promise((r) => setTimeout(r, 60));
const heldPut = () => {
  const h: { release: (r: Response) => void } = { release: () => undefined };
  return { h, route: () => new Promise<Response>((r) => (h.release = r)) };
};

let clock = 10_000;
beforeEach(() => {
  localStorage.clear();
  stubObserver();
  clock = 10_000;
  vi.spyOn(performance, "now").mockImplementation(() => clock);
  Object.defineProperty(window, "scrollY", { value: 0, configurable: true });
});
afterEach(() => {
  vi.restoreAllMocks();
  Object.defineProperty(window, "scrollY", { value: 0, configurable: true });
});

describe("1 a lost report is sent again on any day of the week (H9)", () => {
  const lost = () => withPlanning(askView(), { ask: false, chosen: false });
  it("Tuesday, a kept Friday of an earlier weekend, never answered: one PUT with that Friday, no card, not again in this visit", async () => {
    localStorage.setItem(KEY, "2027-01-01");
    const { state } = server(lost(), {}, { date: TUESDAY });
    await mountToday();
    await read();
    await waitFor(() => expect(asked(state)).toHaveLength(1));
    expect(asked(state)[0].body).toEqual({ friday: "2027-01-01" });
    await read();
    await settle();
    expect(asked(state)).toHaveLength(1);
    expect(card()).toBeNull();
  });

  it("the same with the answer stored (chosen true): nothing is sent", async () => {
    localStorage.setItem(KEY, "2027-01-01");
    const { state } = server(withPlanning(askView(), { ask: false, chosen: true }), {}, { date: TUESDAY });
    await mountToday();
    await read();
    await settle();
    expect(asked(state)).toHaveLength(0);
  });

  it("an older server (no `planning`): nothing is sent", async () => {
    localStorage.setItem(KEY, "2027-01-01");
    const { state } = server(withoutPlanning(askView()), {}, { date: TUESDAY });
    await mountToday();
    await read();
    await settle();
    expect(asked(state)).toHaveLength(0);
  });

  it("a kept Friday of THIS weekend is not sent again", async () => {
    localStorage.setItem(KEY, FRIDAY);
    const { state } = server(lost(), {}, { date: SUNDAY });
    await mountToday();
    await read();
    await settle();
    expect(asked(state)).toHaveLength(0);
  });
});

describe("H11: an answer of an earlier day, read again, that still says ask draws the card", () => {
  it("Thursday's answer sits in the store; on Friday Vandaag reads again and the question comes", async () => {
    vi.useFakeTimers({ toFake: ["Date"] });
    try {
      vi.setSystemTime(new Date(`${THURSDAY}T12:00:00`));
      server(askView());
      await read();
      vi.setSystemTime(new Date(`${FRIDAY}T12:00:00`));
      const { fetch } = server(askView());
      await mountToday();
      await waitFor(() => expect(fetch.calls()).toContain("GET /api/functions"));
      await waitCard();
      expect(question()).toBeInTheDocument();
    } finally {
      vi.useRealTimers();
    }
  });

  it("also on a Tuesday: an answer of an earlier day is read again (no weekday limit), once", async () => {
    vi.useFakeTimers({ toFake: ["Date"] });
    try {
      vi.setSystemTime(new Date(`2027-01-04T12:00:00`));
      server(askView());
      await read();
      vi.setSystemTime(new Date(`${TUESDAY}T12:00:00`));
      const { fetch } = server(askView(), {}, { date: TUESDAY });
      await mountToday();
      await waitFor(() => expect(fetch.calls().filter((c) => c === "GET /api/functions")).toHaveLength(1));
      await settle();
      expect(fetch.calls().filter((c) => c === "GET /api/functions")).toHaveLength(1);
    } finally {
      vi.useRealTimers();
    }
  });
});

describe("2 the question waits for the first read of the week (H10)", () => {
  const proposalWeek = () => json(weekResponse({ proposals: [proposal({ workout: { date: FRIDAY, start: "19:30", kind: "BASKETBALL", title: "Basketbal", intensity: "HARD", minutes: 90 } })] }));

  it("the week is still being read: no card; a proposal arrives: the proposal shows, no card, no report", async () => {
    const w = heldWeek();
    const { state } = server(askView(), { "GET /api/week": w.route });
    await mountToday();
    await read();
    await settle();
    expect(card()).toBeNull();
    await act(async () => w.h.release(proposalWeek()));
    await screen.findAllByText(/Basketbal/);
    await settle();
    expect(card()).toBeNull();
    expect(asked(state)).toHaveLength(0);
  });

  it("the week arrives without a proposal: the card comes", async () => {
    const w = heldWeek();
    server(askView(), { "GET /api/week": w.route });
    await mountToday();
    await read();
    await settle();
    expect(card()).toBeNull();
    await act(async () => w.h.release(json(weekResponse({ view: "NONE", accepted: null }))));
    await waitCard();
  });

  it("the week read fails: the card still comes", async () => {
    const w = heldWeek();
    server(askView(), { "GET /api/week": w.route });
    await mountToday();
    await read();
    await settle();
    expect(card()).toBeNull();
    await act(async () => w.h.release(problem(500, "INTERNAL_ERROR")));
    await waitCard();
  });
});

describe("3 a save runs while Vandaag is left", () => {
  beforeEach(() => Object.defineProperty(window, "scrollY", { value: 300, configurable: true })); // below the fold: only the new mount can decide
  const leave = async (put: ReturnType<typeof heldPut>) => {
    const { state } = server(askView(), { "PUT /api/functions/planning": put.route });
    const first = await openToday();
    await waitCard();
    await userEvent.setup().click(yes());
    first.unmount();
    await mountToday(); // nobody reads the functions for it: the store holds ask true and the PUT is open
    await settle();
    return state;
  };

  it("back while the PUT is open: no question", async () => {
    const put = heldPut();
    await leave(put);
    expect(card()).toBeNull();
  });

  it("then the 200 of the answer: still none", async () => {
    const put = heldPut();
    const state = await leave(put);
    state.view = yesView();
    await act(async () => put.h.release(json(yesView())));
    await settle();
    expect(card()).toBeNull();
  });

  it("then a failure: the question is there (nothing was saved)", async () => {
    const put = heldPut();
    await leave(put);
    await act(async () => put.h.release(problem(500, "INTERNAL_ERROR")));
    await waitCard();
    expect(question()).toBeInTheDocument();
  });
});

describe("4 nothing is reported while a tap saves", () => {
  it("tap at 0.9 s, the held save outlasts the second: no report; a failure starts the watch again: one report", async () => {
    const put = heldPut();
    const { state } = server(askView(), { "PUT /api/functions/planning": put.route });
    await openToday();
    await waitCard();
    await withFakeTime(async (tick) => {
      parts().forEach((p) => setVisible(p, true));
      await tick(900);
      fireEvent.click(yes());
      await tick(300);
      expect(asked(state)).toHaveLength(0);
      await act(async () => put.h.release(problem(500, "INTERNAL_ERROR")));
      await tick(10);
      parts().forEach((p) => setVisible(p, true)); // the watch was rebuilt
      await tick(1100);
    });
    await waitFor(() => expect(asked(state)).toHaveLength(1));
  });
});

describe("5 the report follows the real elements when the layout changes", () => {
  it("the card moves to the wide layout before the second is over: the new elements decide, one report", async () => {
    let matches = false;
    const listeners = new Set<() => void>();
    vi.stubGlobal("matchMedia", () => ({
      get matches() {
        return matches;
      },
      media: "",
      addEventListener: (_: string, f: () => void) => listeners.add(f),
      removeEventListener: (_: string, f: () => void) => listeners.delete(f),
    }));
    const { state } = server(askView());
    await openToday();
    await waitCard();
    const before = yes();
    await withFakeTime(async (tick) => {
      parts().forEach((p) => setVisible(p, true));
      await tick(500);
      matches = true;
      await act(async () => listeners.forEach((f) => f()));
      expect(yes()).not.toBe(before); // other wrapper, new elements
      parts().forEach((p) => setVisible(p, true));
      await tick(1100);
    });
    await waitFor(() => expect(asked(state)).toHaveLength(1));
    vi.unstubAllGlobals();
  });
});

describe("6 the guards of 'really on the screen'", () => {
  it("a part only half inside the window is not seen", async () => {
    const { state } = server(askView());
    await openToday();
    await waitCard();
    await withFakeTime(async (tick) => {
      act(() => {
        for (const io of FakeIO.all) for (const p of parts()) if (io.targets.includes(p)) io.fire(p, 0.5);
      });
      await tick(2000);
    });
    expect(asked(state)).toHaveLength(0);
  });

  it("the floating tab bar's height is taken off the bottom of the window", async () => {
    const nav = document.createElement("nav");
    nav.className = "ui-nav";
    nav.getBoundingClientRect = () => ({ top: window.innerHeight - 70, height: 70 }) as DOMRect;
    document.body.appendChild(nav);
    try {
      server(askView());
      await openToday();
      await waitCard();
      const io = FakeIO.all.find((o) => o.targets.includes(question()));
      expect(io?.options.rootMargin).toBe("0px 0px -70px 0px");
    } finally {
      nav.remove();
    }
  });
});

describe("7 a card drawn on Sunday and first seen after midnight reports the Friday it was drawn at", () => {
  it("the page re-reads on Monday (the served date moves on); the report still says the Friday", async () => {
    let date = SUNDAY;
    const { state } = server(askView(), {}, { date: () => date }); // the served date moves on with the clock
    await openToday();
    await waitCard();
    date = MONDAY;
    announceRefresh(["today"]);
    await settle();
    expect(card()).toBeInTheDocument(); // the card stays: no functions answer of the new day has landed, so nothing ends the visit yet (8.1 "a new day")
    await withFakeTime(async (tick) => {
      parts().forEach((p) => setVisible(p, true));
      await tick(1100);
    });
    await waitFor(() => expect(localStorage.getItem(KEY)).toBe(FRIDAY));
    expect(asked(state)[0].body).toEqual({ friday: FRIDAY });
  });
});

describe("9 'Opnieuw' keeps the focus in the card", () => {
  it("the question: the focus goes to the tapped half before the button goes, and stays there after a second failure", async () => {
    const put = heldPut();
    let fail = true;
    server(askView(), { "PUT /api/functions/planning": () => (fail ? problem(500, "INTERNAL_ERROR") : put.route()) });
    await openToday();
    await waitCard();
    const u = userEvent.setup();
    await u.click(no());
    const retry = await screen.findByRole("button", { name: O()["fn.retry"] });
    fail = false;
    await u.click(retry);
    expect(document.activeElement).toBe(no()); // saving: held
    fail = true;
    await act(async () => put.h.release(problem(500, "INTERNAL_ERROR")));
    await screen.findByRole("button", { name: O()["fn.retry"] });
    expect(document.activeElement).toBe(no());
  });

  it("the result line: after 'Toch niet' failed, 'Opnieuw' leaves the focus on the undo button", async () => {
    let mode: "ok" | "fail" | "hold" = "ok";
    const put = heldPut();
    server(askView(), {
      "PUT /api/functions/planning": (body) =>
        mode === "fail" ? problem(500, "INTERNAL_ERROR") : mode === "hold" ? put.route() : json(withPlanning(askView(), { on: (body as { on: boolean }).on, chosen: true, ask: false })),
    });
    await openToday();
    await waitCard();
    const u = userEvent.setup();
    await u.click(yes());
    await screen.findByText(P()["planning.once.undo"]);
    clock += 500;
    mode = "fail";
    await u.click(screen.getByRole("button", { name: P()["planning.once.undo"] }));
    const retry = await screen.findByRole("button", { name: O()["fn.retry"] });
    clock += 500;
    mode = "hold";
    await u.click(retry);
    expect(document.activeElement).toBe(document.querySelector(".pl-undo")); // the retry runs: the focus did not fall to the page body
  });
});

describe("13 a late answer does not take the focus from the check-in", () => {
  it("typing in a field of Vandaag while the answer lands: the focus stays there", async () => {
    const put = heldPut();
    server(askView(), { "PUT /api/functions/planning": put.route });
    await openToday();
    await waitCard();
    await userEvent.setup().click(yes());
    const field = document.createElement("textarea");
    document.body.appendChild(field);
    field.focus();
    await act(async () => put.h.release(json(withPlanning(askView(), { on: true, chosen: true, ask: false }))));
    await screen.findByText(P()["planning.once.yes.sunday"], { exact: false });
    expect(document.activeElement).toBe(field);
    field.remove();
    cleanup();
  });
});
