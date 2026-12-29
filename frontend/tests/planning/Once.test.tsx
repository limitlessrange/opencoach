// ADR 0051 H6-H12, section 8.1 (the card on Vandaag): every cell of the table has its test, named by its row and column.
// The question is drawn only from a live answer, in the next-step place, also while the check-in is open; it is reported after one second
// on the screen; the answer is the store's, so the newest tap wins.
import { act, cleanup, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { TodayView } from "@/components/status/TodayView";
import { refreshFunctions, resetFunctions } from "@/lib/functions";
import { dictionaries } from "@/lib/i18n";
import { announceRefresh } from "@/lib/refresh";
import { json, problem, proposal, weekResponse } from "../week/fixtures";
import { askView, FRIDAY, neverView, noView, openToday, SATURDAY, server, setVisible, stubObserver, SUNDAY, THURSDAY, weekOffView, withFakeTime, withoutPlanning, withPlanning, writes, yesView } from "./harness";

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
const user = () => userEvent.setup();
const link = (name: string) => screen.getByRole("link", { name: new RegExp(name) });
const waitCard = () => waitFor(() => expect(card()).toBeInTheDocument());
const glue = (text: string) => text.replace(/(\S+) (around) (\d{1,2}:\d{2})/g, "$1 $2 $3");

let clock = 10_000;
/** Time passes for the 400 ms rest of new controls (M9; `performance.now`). */
const rest = () => {
  clock += 500;
};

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

describe("when the question is drawn (H7 on the client, H10, H11)", () => {
  it("Friday, a live answer with ask: the question, its text, both buttons and the foot, in the next-step place after the check-in", async () => {
    server(askView());
    await openToday();
    await waitCard();
    const c = within(card() as HTMLElement);
    expect(c.getByRole("heading", { name: P()["planning.question"] })).toBeInTheDocument();
    expect(c.getByText(P()["planning.once.body"])).toBeInTheDocument();
    expect(c.getByText(P()["planning.once.foot"])).toBeInTheDocument();
    expect(c.getAllByRole("button").map((b) => b.textContent)).toEqual([P()["planning.yes"], P()["planning.no"]]);
    // the check-in is open (the morning fixture) and the question still stands, below it
    const checkin = document.querySelector(".v3-la") as HTMLElement;
    expect(checkin.contains(card())).toBe(true);
    expect(checkin.firstElementChild).not.toBe(card());
  });

  it.each([
    ["Saturday", SATURDAY],
    ["Sunday", SUNDAY],
  ])("%s is part of the weekend: the question is drawn", async (_n, date) => {
    server(askView(), {}, { date });
    await openToday();
    await waitCard();
  });

  it("Thursday: no question, whatever the server says", async () => {
    server(askView(), {}, { date: THURSDAY });
    await openToday();
    await new Promise((r) => setTimeout(r, 50));
    expect(card()).toBeNull();
  });

  it("an answer with ask false: no question", async () => {
    server(neverView());
    await openToday();
    expect(card()).toBeNull();
  });

  it("no `planning` in the answer (an older server): nothing is drawn and nothing is sent", async () => {
    const { state } = server(withoutPlanning(askView()));
    await openToday();
    await new Promise((r) => setTimeout(r, 50));
    expect(card()).toBeNull();
    expect(state.puts).toEqual([]);
  });

  it("Weekplan off in the live answer: no question (it is asked only while Weekplan is on)", async () => {
    server(withPlanning(weekOffView(), { ask: true }));
    await openToday();
    await new Promise((r) => setTimeout(r, 50));
    expect(card()).toBeNull();
  });

  it("H11: an answer of an earlier local day is never enough: Vandaag reads again, the card waits for it, and an answer with ask false draws nothing", async () => {
    vi.useFakeTimers({ toFake: ["Date"] });
    try {
      vi.setSystemTime(new Date(`${THURSDAY}T12:00:00`));
      server(askView());
      await act(async () => {
        await refreshFunctions(); // Thursday's answer sits in the store (ask true)
      });
      vi.setSystemTime(new Date(`${FRIDAY}T12:00:00`));
      let release: (r: Response) => void = () => undefined;
      const { fetch } = server(neverView(), {
        "GET /api/functions": () =>
          new Promise<Response>((r) => {
            release = r;
          }) as unknown as Response,
      });
      render(<TodayView />);
      await screen.findByRole("heading", { level: 1 });
      expect(card()).toBeNull(); // the old ask:true is in the store, but it is not today's
      await waitFor(() => expect(fetch.calls()).toContain("GET /api/functions")); // read again, because the answer is from an earlier day
      await act(async () => release(json(neverView())));
      expect(card()).toBeNull();
    } finally {
      vi.useRealTimers();
    }
  });

  it("H11: an answer of today, read earlier in this page (the shell's), is enough and Vandaag does not read again", async () => {
    const { fetch } = server(askView());
    await act(async () => {
      await refreshFunctions();
    });
    render(<TodayView />);
    await screen.findByRole("heading", { level: 1 });
    await waitCard();
    expect(fetch.calls().filter((c) => c === "GET /api/functions")).toHaveLength(1);
  });

  it("H10: a change proposal in the week ranks above the question: the question is not drawn (also not reported)", async () => {
    const { state } = server(askView(), {
      "GET /api/week": json(weekResponse({ proposals: [proposal({ workout: { date: FRIDAY, start: "19:30", kind: "BASKETBALL", title: "Basketbal", intensity: "HARD", minutes: 90 } })] })),
    });
    await openToday();
    await new Promise((r) => setTimeout(r, 50));
    expect(card()).toBeNull();
    expect(state.puts).toEqual([]);
  });
});

describe("8.1 row: tap yes or no", () => {
  it("idle: a tap saves at once (one PUT with the answer) and the tapped one looks chosen while it saves", async () => {
    let release: (r: Response) => void = () => undefined;
    const { state } = server(askView(), {
      "PUT /api/functions/planning": (body, path) => {
        state.puts.push({ path, body });
        return new Promise<Response>((r) => {
          release = r;
        }) as unknown as Response;
      },
    });
    await openToday();
    await waitCard();
    await user().click(yes());
    expect(writes(state)).toEqual(['/api/functions/planning {"on":true}']);
    expect(yes()).toHaveAttribute("aria-pressed", "true");
    expect(no()).toHaveAttribute("aria-pressed", "false");
    await act(async () => release(json(yesView())));
  });

  it("saving: the last tap wins, the earlier result is not shown (the first answer comes late)", async () => {
    const waiting: ((r: Response) => void)[] = [];
    const { state } = server(askView(), {
      "PUT /api/functions/planning": (body, path) => {
        state.puts.push({ path, body });
        return new Promise<Response>((r) => waiting.push(r)) as unknown as Response;
      },
    });
    await openToday();
    await waitCard();
    const u = user();
    await u.click(yes());
    await u.click(no());
    expect(writes(state)).toEqual(['/api/functions/planning {"on":true}', '/api/functions/planning {"on":false}']);
    await act(async () => waiting[1](json(noView()))); // the newest answers first
    rest();
    expect(await screen.findByText(P()["planning.setup.no"])).toBeInTheDocument();
    await act(async () => waiting[0](json(yesView()))); // the older answer lands late
    expect(screen.getByText(P()["planning.setup.no"])).toBeInTheDocument();
    expect(screen.queryByText(glue(P()["planning.once.yes.sunday"]))).toBeNull();
  });

  it("failed: a new tap saves again and the failed line goes", async () => {
    let fail = true;
    const { state } = server(askView(), {
      "PUT /api/functions/planning": (body, path) => {
        state.puts.push({ path, body });
        if (fail) return problem(500, "BOOM");
        return json(yesView());
      },
    });
    await openToday();
    await waitCard();
    const u = user();
    await u.click(yes());
    expect(await screen.findByText(O()["fn.saveFailed"], { exact: false })).toBeInTheDocument();
    fail = false;
    await u.click(yes());
    await waitFor(() => expect(screen.queryByText(O()["fn.saveFailed"], { exact: false })).toBeNull());
    expect(writes(state)).toHaveLength(2);
  });

  it("answered: only the links are there (no buttons), 'Ja' shows 'Maak nu een plan' and 'Toch niet'", async () => {
    server(askView());
    await openToday();
    await waitCard();
    await user().click(yes());
    await screen.findByText(glue(P()["planning.once.yes.sunday"]));
    expect(screen.queryByRole("button", { name: P()["planning.yes"] })).toBeNull();
    expect(screen.queryByRole("button", { name: P()["planning.no"] })).toBeNull();
    expect(link(P()["planning.once.now"])).toHaveAttribute("href", "/week");
    expect(screen.getByRole("button", { name: P()["planning.once.undo"] })).toBeInTheDocument();
  });
});

describe("8.1 row: the answer lands (200)", () => {
  it("saving, card: the result line takes the question's place, with the focus on it", async () => {
    server(askView());
    await openToday();
    await waitCard();
    await user().click(yes());
    const line = await screen.findByText(glue(P()["planning.once.yes.sunday"]));
    expect(screen.queryByRole("heading", { name: P()["planning.question"] })).toBeNull();
    await waitFor(() => expect(document.activeElement).toBe(line.closest("p")));
  });

  it("'Nee' says the no line with 'Wijzig'", async () => {
    server(askView());
    await openToday();
    await waitCard();
    await user().click(no());
    await screen.findByText(P()["planning.setup.no"]);
    expect(screen.getByRole("button", { name: P()["planning.once.change"] })).toBeInTheDocument();
  });

  it("M5: nextOn is today: 'Vanavond'; today is Sunday and nextOn is not today: 'Volgende zondag'; else 'Op zondag'", async () => {
    server(withPlanning(askView(), { nextOn: FRIDAY }), {}, { date: FRIDAY });
    await openToday();
    await waitCard();
    await user().click(yes());
    await screen.findByText(glue(P()["planning.once.yes.tonight"]));
  });

  it("M5: on a Sunday after 18:00 (nextOn a week on): 'Volgende zondag'", async () => {
    server(withPlanning(askView(), { nextOn: "2027-01-17" }), {}, { date: SUNDAY });
    await openToday();
    await waitCard();
    await user().click(yes());
    await screen.findByText(glue(P()["planning.once.yes.next"]));
  });
});

describe("8.1 row: it fails or gets no answer", () => {
  const failing = () => {
    const s = server(askView(), {
      "PUT /api/functions/planning": (body, path) => {
        s.state.puts.push({ path, body });
        return problem(500, "BOOM");
      },
    });
    return s;
  };

  it("saving: both buttons are back with 'Niet opgeslagen.' and 'Opnieuw'; nothing says it was saved", async () => {
    failing();
    await openToday();
    await waitCard();
    await user().click(yes());
    expect(await screen.findByRole("button", { name: O()["fn.retry"] })).toBeInTheDocument();
    expect(screen.getByText(O()["fn.saveFailed"], { exact: false })).toBeInTheDocument();
    expect(yes()).toBeInTheDocument();
    expect(no()).toBeInTheDocument();
    expect(screen.queryByText(glue(P()["planning.once.yes.sunday"]))).toBeNull();
  });

  it("a network error is the same", async () => {
    server(askView(), { "PUT /api/functions/planning": new Error("down") });
    await openToday();
    await waitCard();
    await user().click(no());
    expect(await screen.findByRole("button", { name: O()["fn.retry"] })).toBeInTheDocument();
  });

  it("failed: 'Opnieuw' repeats the last tap", async () => {
    let fail = true;
    const { state } = server(askView(), {
      "PUT /api/functions/planning": (body, path) => {
        state.puts.push({ path, body });
        return fail ? problem(500, "BOOM") : json(noView());
      },
    });
    await openToday();
    await waitCard();
    await user().click(no());
    const retry = await screen.findByRole("button", { name: O()["fn.retry"] });
    fail = false;
    await user().click(retry);
    await screen.findByText(P()["planning.setup.no"]);
    expect(writes(state)).toEqual(['/api/functions/planning {"on":false}', '/api/functions/planning {"on":false}']);
  });

  it("answered: 'Toch niet' that fails keeps the result line and says 'Niet opgeslagen.' under it", async () => {
    let fail = false;
    const { state } = server(askView(), {
      "PUT /api/functions/planning": (body, path) => {
        state.puts.push({ path, body });
        return fail ? problem(500, "BOOM") : json(yesView());
      },
    });
    await openToday();
    await waitCard();
    await user().click(yes());
    await screen.findByText(glue(P()["planning.once.yes.sunday"]));
    rest();
    fail = true;
    await user().click(screen.getByRole("button", { name: P()["planning.once.undo"] }));
    expect(await screen.findByText(O()["fn.saveFailed"], { exact: false })).toBeInTheDocument();
    expect(screen.getByText(glue(P()["planning.once.yes.sunday"]))).toBeInTheDocument(); // the result line stays
  });
});

describe("8.1 row: 'Toch niet' and 'Wijzig'", () => {
  it("'Toch niet' saves no and shows that line", async () => {
    const { state } = server(askView());
    await openToday();
    await waitCard();
    const u = user();
    await u.click(yes());
    await screen.findByText(glue(P()["planning.once.yes.sunday"]));
    rest();
    await u.click(screen.getByRole("button", { name: P()["planning.once.undo"] }));
    await screen.findByText(P()["planning.setup.no"]);
    expect(writes(state).at(-1)).toBe('/api/functions/planning {"on":false}');
  });

  it("'Wijzig' shows the question again without saving, the focus on the button tapped first; leaving then keeps the no", async () => {
    const { state } = server(askView());
    await openToday();
    await waitCard();
    const u = user();
    await u.click(no());
    await screen.findByText(P()["planning.setup.no"]);
    rest();
    await u.click(screen.getByRole("button", { name: P()["planning.once.change"] }));
    expect(question()).toBeInTheDocument();
    expect(writes(state)).toEqual(['/api/functions/planning {"on":false}']); // nothing saved by 'Wijzig'
    await waitFor(() => expect(document.activeElement).toBe(no()));
    expect(state.view.planning).toMatchObject({ on: false, chosen: true }); // leaving here: the server keeps the no
  });

  it("'Wijzig' marks the stored answer until a new tap moves the mark; 'Wijzig' itself saves nothing (design S2)", async () => {
    let hold = false;
    const sent: unknown[] = [];
    server(askView(), {
      "PUT /api/functions/planning": (b: unknown) => {
        sent.push(b);
        return hold ? new Promise<Response>(() => undefined) : json(withPlanning(askView(), { on: (b as { on: boolean }).on, chosen: true, ask: false }));
      },
    });
    await openToday();
    await waitCard();
    const u = user();
    await u.click(no());
    await screen.findByText(P()["planning.setup.no"]);
    rest();
    await u.click(screen.getByRole("button", { name: P()["planning.once.change"] }));
    hold = true; // the second answer stays open: the question is still drawn and shows the mark
    expect(no()).toHaveAttribute("aria-pressed", "true");
    expect(no()).toHaveClass("pl-chosen");
    expect(yes()).toHaveAttribute("aria-pressed", "false");
    expect(sent).toEqual([{ on: false }]); // 'Wijzig' sent nothing
    rest();
    await u.click(yes());
    expect(sent).toEqual([{ on: false }, { on: true }]);
    expect(yes()).toHaveAttribute("aria-pressed", "true"); // the new tap moves the mark
    expect(no()).toHaveAttribute("aria-pressed", "false");
  });

  it("Ja, 'Toch niet', 'Wijzig': the stored no is marked, not the Ja the focus is on (design S2)", async () => {
    server(askView());
    await openToday();
    await waitCard();
    const u = user();
    await u.click(yes());
    await screen.findByText(glue(P()["planning.once.yes.sunday"]));
    rest();
    await u.click(screen.getByRole("button", { name: P()["planning.once.undo"] }));
    await screen.findByText(P()["planning.setup.no"]);
    rest();
    await u.click(screen.getByRole("button", { name: P()["planning.once.change"] }));
    expect(no()).toHaveAttribute("aria-pressed", "true");
    expect(yes()).toHaveAttribute("aria-pressed", "false");
  });

  it("'Wijzig' then 'Ja': the new answer replaces the result line", async () => {
    server(askView());
    await openToday();
    await waitCard();
    const u = user();
    await u.click(no());
    await screen.findByText(P()["planning.setup.no"]);
    rest();
    await u.click(screen.getByRole("button", { name: P()["planning.once.change"] }));
    rest(); // the buttons are new controls: 400 ms without a tap (M9)
    await u.click(yes());
    await screen.findByText(glue(P()["planning.once.yes.sunday"]));
  });
});

describe("M9: new controls take no tap for 400 ms", () => {
  it("a double tap on 'Ja, graag' does not reach 'Maak nu een plan' (the link is inert while it rests)", async () => {
    server(askView());
    await openToday();
    await waitCard();
    await user().click(yes());
    await screen.findByText(glue(P()["planning.once.yes.sunday"]));
    const now = link(P()["planning.once.now"]);
    const click = new MouseEvent("click", { bubbles: true, cancelable: true });
    now.dispatchEvent(click); // the second tap of the double tap, inside the 400 ms
    expect(click.defaultPrevented).toBe(true);
  });

  it("'Toch niet' inside the 400 ms saves nothing", async () => {
    const { state } = server(askView());
    await openToday();
    await waitCard();
    await user().click(yes());
    await screen.findByText(glue(P()["planning.once.yes.sunday"]));
    await user().click(screen.getByRole("button", { name: P()["planning.once.undo"] }));
    expect(writes(state)).toEqual(['/api/functions/planning {"on":true}']);
  });
});

describe("8.1 row: a re-read lands with ask false", () => {
  const readAgain = async () => {
    await act(async () => {
      await refreshFunctions();
    });
  };

  it("idle, at the top, nothing tapped: the card goes", async () => {
    const { state } = server(askView());
    await openToday();
    await waitCard();
    state.view = neverView();
    await readAgain();
    await waitFor(() => expect(card()).toBeNull());
  });

  it("idle, the page scrolled down: the card stays until the next visit", async () => {
    const { state } = server(askView());
    await openToday();
    await waitCard();
    Object.defineProperty(window, "scrollY", { value: 400, configurable: true });
    state.view = neverView();
    await readAgain();
    expect(card()).toBeInTheDocument();
  });

  it("saving: nothing moves", async () => {
    let release: (r: Response) => void = () => undefined;
    const { state } = server(askView(), {
      "PUT /api/functions/planning": () =>
        new Promise<Response>((r) => {
          release = r;
        }) as unknown as Response,
    });
    await openToday();
    await waitCard();
    await user().click(yes());
    state.view = neverView();
    await readAgain();
    expect(card()).toBeInTheDocument();
    await act(async () => release(json(yesView())));
  });

  it("failed: nothing moves", async () => {
    const { state } = server(askView(), { "PUT /api/functions/planning": problem(500, "BOOM") });
    await openToday();
    await waitCard();
    await user().click(yes());
    await screen.findByRole("button", { name: O()["fn.retry"] });
    state.view = neverView();
    await readAgain();
    expect(card()).toBeInTheDocument();
    expect(screen.getByRole("button", { name: O()["fn.retry"] })).toBeInTheDocument();
  });

  it("answered: the line stays", async () => {
    const { state } = server(askView());
    await openToday();
    await waitCard();
    await user().click(yes());
    await screen.findByText(glue(P()["planning.once.yes.sunday"]));
    state.view = withPlanning(yesView(), { ask: false });
    await readAgain();
    expect(screen.getByText(glue(P()["planning.once.yes.sunday"]))).toBeInTheDocument();
  });
});

describe("8.1 row: a change proposal arrives while the question stands", () => {
  const arrives = async (state: { view: unknown }, extra: { proposals: unknown }) => {
    void state;
    extra.proposals = [proposal({ workout: { date: FRIDAY, start: "19:30", kind: "BASKETBALL", title: "Basketbal", intensity: "HARD", minutes: 90 } })];
    await act(async () => {
      announceRefresh(["week"]);
    });
    await new Promise((r) => setTimeout(r, 50));
  };
  const withProposal = () => {
    const extra: { proposals: unknown } = { proposals: [] };
    const s = server(askView(), { "GET /api/week": () => json(weekResponse({ view: "NONE", accepted: null, proposals: extra.proposals as never })) });
    return { ...s, extra };
  };
  const proposalCard = () => document.querySelector(".wk-today-props");

  it("idle: the question stays and the proposal waits for the next visit", async () => {
    const { state, extra } = withProposal();
    await openToday();
    await waitCard();
    await arrives(state, extra);
    expect(card()).toBeInTheDocument();
    expect(proposalCard()).toBeNull();
  });

  it("saving: the same", async () => {
    let release: (r: Response) => void = () => undefined;
    const { state, extra } = withProposal();
    server(askView(), {
      "GET /api/week": () => json(weekResponse({ view: "NONE", accepted: null, proposals: extra.proposals as never })),
      "PUT /api/functions/planning": () =>
        new Promise<Response>((r) => {
          release = r;
        }) as unknown as Response,
    });
    await openToday();
    await waitCard();
    await user().click(yes());
    await arrives(state, extra);
    expect(card()).toBeInTheDocument();
    expect(proposalCard()).toBeNull();
    await act(async () => release(json(yesView())));
  });

  it("failed: the same", async () => {
    const { state, extra } = withProposal();
    server(askView(), {
      "GET /api/week": () => json(weekResponse({ view: "NONE", accepted: null, proposals: extra.proposals as never })),
      "PUT /api/functions/planning": problem(500, "BOOM"),
    });
    await openToday();
    await waitCard();
    await user().click(yes());
    await screen.findByRole("button", { name: O()["fn.retry"] });
    await arrives(state, extra);
    expect(card()).toBeInTheDocument();
    expect(proposalCard()).toBeNull();
  });

  it("answered: the line stays and the proposal still waits", async () => {
    const { state, extra } = withProposal();
    await openToday();
    await waitCard();
    await user().click(yes());
    await screen.findByText(glue(P()["planning.once.yes.sunday"]));
    await arrives(state, extra);
    expect(screen.getByText(glue(P()["planning.once.yes.sunday"]))).toBeInTheDocument();
    expect(proposalCard()).toBeNull();
  });
});

describe("8.1 row: Weekplan turned off elsewhere", () => {
  const readAgain = async () => {
    await act(async () => {
      await refreshFunctions();
    });
  };

  it("idle: as a re-read with ask false (the card goes at the top of the page)", async () => {
    const { state } = server(askView());
    await openToday();
    await waitCard();
    state.view = weekOffView();
    await readAgain();
    await waitFor(() => expect(card()).toBeNull());
  });

  it("saving: the answer decides (H4): the 200 turned Weekplan on too, so the line says both", async () => {
    const { state } = server(askView(), {
      "PUT /api/functions/planning": (body, path) => {
        state.puts.push({ path, body });
        return json(withPlanning(yesView(), { ask: false })); // Weekplan on again, as the server does for a yes (H4)
      },
    });
    await openToday();
    await waitCard();
    // the other device turned Weekplan off: a re-read lands before the tap (the page is scrolled, so the card stays)
    Object.defineProperty(window, "scrollY", { value: 300, configurable: true });
    state.view = weekOffView();
    await readAgain();
    expect(card()).toBeInTheDocument();
    await user().click(yes());
    await screen.findByText(P()["planning.done.on.week"]);
  });

  it("failed: 'Opnieuw' still works", async () => {
    let fail = true;
    const { state } = server(askView(), {
      "PUT /api/functions/planning": (body, path) => {
        state.puts.push({ path, body });
        return fail ? problem(500, "BOOM") : json(yesView());
      },
    });
    await openToday();
    await waitCard();
    await user().click(yes());
    await screen.findByRole("button", { name: O()["fn.retry"] });
    state.view = weekOffView();
    await readAgain();
    fail = false;
    await user().click(screen.getByRole("button", { name: O()["fn.retry"] }));
    await screen.findByText(P()["planning.done.on.week"]); // Weekplan was off when it was tapped; the 200 turned both on (H4)
  });

  it("answered: the line stays", async () => {
    const { state } = server(askView());
    await openToday();
    await waitCard();
    await user().click(yes());
    await screen.findByText(glue(P()["planning.once.yes.sunday"]));
    state.view = weekOffView();
    await readAgain();
    expect(screen.getByText(glue(P()["planning.once.yes.sunday"]))).toBeInTheDocument();
  });
});

describe("8.1 row: leave and come back, a new day, the next device", () => {
  it("idle: the card is there again while the server asks (a new visit)", async () => {
    server(askView());
    const first = await openToday();
    await waitCard();
    first.unmount();
    await openToday();
    await waitCard();
  });

  it("saving: leaving does not stop the PUT; on return the answer is read again", async () => {
    let release: (r: Response) => void = () => undefined;
    const { state } = server(askView(), {
      "PUT /api/functions/planning": (body, path) => {
        state.puts.push({ path, body });
        return new Promise<Response>((r) => {
          release = r;
        }) as unknown as Response;
      },
    });
    const first = await openToday();
    await waitCard();
    await user().click(yes());
    first.unmount();
    state.view = yesView(); // the server stored it
    await act(async () => release(json(yesView())));
    await openToday();
    await new Promise((r) => setTimeout(r, 50));
    expect(card()).toBeNull(); // read again: answered, no question
    expect(writes(state)).toEqual(['/api/functions/planning {"on":true}']);
  });

  it("failed: on return the server still asks and the question is there (nothing was saved)", async () => {
    server(askView(), { "PUT /api/functions/planning": problem(500, "BOOM") });
    const first = await openToday();
    await waitCard();
    await user().click(yes());
    await screen.findByRole("button", { name: O()["fn.retry"] });
    first.unmount();
    await openToday();
    await waitCard();
    expect(question()).toBeInTheDocument();
  });

  it("answered: on return the card is gone (the answer is stored)", async () => {
    server(askView());
    const first = await openToday();
    await waitCard();
    await user().click(yes());
    await screen.findByText(glue(P()["planning.once.yes.sunday"]));
    first.unmount();
    await openToday();
    await new Promise((r) => setTimeout(r, 50));
    expect(card()).toBeNull();
  });
});

describe("8.1 row: a re-read fails", () => {
  it("idle: an open card stays", async () => {
    let fail = false;
    server(askView(), { "GET /api/functions": () => (fail ? problem(500, "BOOM") : json(askView())) });
    await openToday();
    await waitCard();
    fail = true;
    await act(async () => {
      await refreshFunctions();
    });
    expect(card()).toBeInTheDocument();
    expect(yes()).toBeInTheDocument();
  });

  it("idle: a failed answer draws no card that was not there", async () => {
    server(askView(), { "GET /api/functions": problem(500, "BOOM") });
    await openToday();
    await new Promise((r) => setTimeout(r, 50));
    expect(card()).toBeNull();
  });

  it("a tap after a failed re-read still goes out (the last good answer knows `planning`)", async () => {
    let fail = false;
    const { state } = server(askView(), { "GET /api/functions": () => (fail ? problem(500, "BOOM") : json(askView())) });
    await openToday();
    await waitCard();
    fail = true;
    await act(async () => {
      await refreshFunctions();
    });
    await user().click(yes());
    await waitFor(() => expect(writes(state)).toEqual(['/api/functions/planning {"on":true}']));
  });
});

describe("H8, H9: the report", () => {
  const asked = (state: { puts: { path: string; body: unknown }[] }) => state.puts.filter((p) => p.path.endsWith("/asked"));
  const parts = () => [question(), yes(), no()];

  it("each part completely inside the page for one second: one report with the Friday of the weekend, kept on the device BEFORE it is sent", async () => {
    let keptWhenSent: string | null = "unset";
    const { state } = server(askView(), {
      "PUT /api/functions/planning/asked": (body, path) => {
        state.puts.push({ path, body });
        keptWhenSent = localStorage.getItem(KEY);
        return json(askView());
      },
    });
    await openToday();
    await waitCard();
    await withFakeTime(async (tick) => {
      parts().forEach((p) => setVisible(p, true));
      await tick(999);
      expect(asked(state)).toHaveLength(0); // not yet
      await tick(2);
    });
    await waitFor(() => expect(asked(state)).toHaveLength(1));
    expect(asked(state)[0].body).toEqual({ friday: FRIDAY });
    expect(keptWhenSent).toBe(FRIDAY);
  });

  it("Vandaag closed after half a second on the screen: nothing is reported afterwards (the clean-up stops the timers)", async () => {
    const { state } = server(askView());
    await openToday();
    await waitCard();
    await withFakeTime(async (tick) => {
      parts().forEach((p) => setVisible(p, true));
      await tick(500);
      cleanup();
      await tick(2000);
    });
    expect(asked(state)).toHaveLength(0);
    expect(localStorage.getItem(KEY)).toBeNull();
  });

  it("on a Sunday the Friday is two days before (the weekend's Friday)", async () => {
    const { state } = server(askView(), {}, { date: SUNDAY });
    await openToday();
    await waitCard();
    await withFakeTime(async (tick) => {
      parts().forEach((p) => setVisible(p, true));
      await tick(1100);
    });
    await waitFor(() => expect(asked(state)[0]?.body).toEqual({ friday: FRIDAY }));
  });

  it("a part that leaves the page restarts its second: 600 + 600 ms with a break is not a second", async () => {
    const { state } = server(askView());
    await openToday();
    await waitCard();
    await withFakeTime(async (tick) => {
      setVisible(yes(), true);
      setVisible(no(), true);
      setVisible(question(), true);
      await tick(600);
      setVisible(question(), false);
      await tick(100);
      setVisible(question(), true);
      await tick(600); // 700 since the break
      expect(asked(state)).toHaveLength(0);
      await tick(400); // a second since the break
    });
    await waitFor(() => expect(asked(state)).toHaveLength(1));
  });

  it("the parts need not be seen at the same moment (a card taller than the window): still reported", async () => {
    const { state } = server(askView());
    await openToday();
    await waitCard();
    await withFakeTime(async (tick) => {
      setVisible(question(), true);
      await tick(1000);
      setVisible(question(), false);
      setVisible(yes(), true);
      await tick(1000);
      setVisible(yes(), false);
      setVisible(no(), true);
      await tick(1000);
    });
    await waitFor(() => expect(asked(state)).toHaveLength(1));
    expect(asked(state)[0].body).toEqual({ friday: FRIDAY });
  });

  it("a hidden tab does not count: the second starts when the tab is visible again", async () => {
    const { state } = server(askView());
    await openToday();
    await waitCard();
    const visibility = vi.spyOn(document, "visibilityState", "get");
    await withFakeTime(async (tick) => {
      visibility.mockReturnValue("hidden");
      parts().forEach((p) => setVisible(p, true));
      await tick(1500);
      expect(asked(state)).toHaveLength(0);
      visibility.mockReturnValue("visible");
      act(() => {
        document.dispatchEvent(new Event("visibilitychange"));
      });
      await tick(900);
      expect(asked(state)).toHaveLength(0);
      await tick(200);
    });
    await waitFor(() => expect(asked(state)).toHaveLength(1));
  });

  it("once per visit: a second second changes nothing", async () => {
    const { state } = server(askView());
    await openToday();
    await waitCard();
    await withFakeTime(async (tick) => {
      parts().forEach((p) => setVisible(p, true));
      await tick(1100);
      parts().forEach((p) => setVisible(p, false));
      parts().forEach((p) => setVisible(p, true));
      await tick(1100);
    });
    await waitFor(() => expect(asked(state)).toHaveLength(1));
  });

  it("a kept Friday of an earlier weekend: the question is not drawn, and the same Friday is sent again once per visit", async () => {
    localStorage.setItem(KEY, "2027-01-01");
    const { state } = server(askView());
    await openToday();
    await waitFor(() => expect(asked(state)).toHaveLength(1));
    expect(asked(state)[0].body).toEqual({ friday: "2027-01-01" });
    expect(card()).toBeNull();
    await act(async () => {
      await refreshFunctions();
    });
    expect(asked(state)).toHaveLength(1);
  });

  it("a kept Friday of THIS weekend does not hide the question (the same one time; the second device)", async () => {
    localStorage.setItem(KEY, FRIDAY);
    server(askView());
    await openToday();
    await waitCard();
  });

  it("nothing is sent while the question is not drawn (a proposal ranks above it)", async () => {
    const { state } = server(askView(), {
      "GET /api/week": json(weekResponse({ proposals: [proposal({ workout: { date: FRIDAY, start: "19:30", kind: "BASKETBALL", title: "Basketbal", intensity: "HARD", minutes: 90 } })] })),
    });
    await openToday();
    await new Promise((r) => setTimeout(r, 50));
    expect(asked(state)).toHaveLength(0);
    expect(localStorage.getItem(KEY)).toBeNull();
  });

  it("a report that fails is dropped silently: the card stays, the Friday stays kept", async () => {
    server(askView(), { "PUT /api/functions/planning/asked": problem(500, "BOOM") });
    await openToday();
    await waitCard();
    await withFakeTime(async (tick) => {
      parts().forEach((p) => setVisible(p, true));
      await tick(1100);
    });
    await waitFor(() => expect(localStorage.getItem(KEY)).toBe(FRIDAY));
    expect(card()).toBeInTheDocument();
  });

  it("the kept Friday goes with the account's other local data (sign-out)", () => {
    localStorage.setItem(KEY, FRIDAY);
    resetFunctions();
    expect(localStorage.getItem(KEY)).toBeNull();
  });
});

describe("focus and the result line", () => {
  it("the result line is a status the focus lands on; 'Wijzig' brings the focus back to the button tapped first", async () => {
    server(askView());
    await openToday();
    await waitCard();
    const u = user();
    await u.click(yes());
    const line = (await screen.findByText(glue(P()["planning.once.yes.sunday"]))).closest("p") as HTMLElement;
    expect(line).toHaveAttribute("role", "status");
    expect(line).toHaveAttribute("tabindex", "-1");
    await waitFor(() => expect(document.activeElement).toBe(line));
  });

  it("'Wijzig' after 'Ja' and 'Toch niet': the question is back with the focus on 'Ja' (the button tapped first), not on the button that now sits where 'Wijzig' was", async () => {
    server(askView());
    await openToday();
    await waitCard();
    const u = user();
    await u.click(yes());
    await screen.findByText(glue(P()["planning.once.yes.sunday"]));
    rest();
    await u.click(screen.getByRole("button", { name: P()["planning.once.undo"] }));
    await screen.findByText(P()["planning.setup.no"]);
    rest();
    await u.click(screen.getByRole("button", { name: P()["planning.once.change"] }));
    await waitFor(() => expect(document.activeElement).toBe(yes()));
  });
});
