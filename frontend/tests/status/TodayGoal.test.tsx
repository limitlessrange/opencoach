// ADR 0024 4.5 (B6, design D78): Vandaag by the person's goal: the order per direction, the disclosure, the goal line.
import { act, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { TodayView } from "@/components/status/TodayView";
import type { CoachProfile, Home, Status, Weight, WeightDirection } from "@/lib/api";
import { setActiveLang } from "@/lib/i18n";
import { dictionaries } from "@/lib/i18n";
import { DIRECTION_KEY, MORE_KEY, goalLine } from "@/lib/todayGoal";
import { announceRefresh } from "@/lib/refresh";
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import * as f from "../fixtures/status";
import { fixtures } from "../strength/helpers";
import { nextWeek, profile, proposal, weight, weekResponse } from "../week/fixtures";
import { WIDE_QUERY } from "@/components/status/useWide";
import { saveDisplay } from "@/lib/display";

vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), push: vi.fn() }),
  usePathname: () => "/",
  useSearchParams: () => new URLSearchParams(),
}));

const json = (b: unknown, status = 200) => new Response(JSON.stringify(b), { status, headers: { "content-type": "application/json" } });
const plain = (s: string | null) => (s ?? "").replace(/[   ]/g, " ");

afterEach(() => {
  vi.restoreAllMocks();
  Object.defineProperty(window, "scrollY", { value: 0, configurable: true, writable: true });
  localStorage.clear();
});

/** An ADR 0048 fixture, as the server answers it (R35). */
const adrFixture = (name: string): Weight => JSON.parse(readFileSync(resolve(__dirname, `../../../docs/adr/0048-fixtures/${name}.json`), "utf8"));

const NOTE = { status: "READY", date: "2026-11-30", partOfDay: "MORNING", text: "Rustig aan vandaag.", writtenAt: "2026-11-30T06:00:00Z" };

const NEXT = proposal({ workout: { date: f.DATE, start: "19:30", kind: "BASKETBALL", title: "Basketbal", intensity: "HARD", minutes: 90 } });

function serve(opts: { profile?: CoachProfile | "fail"; weight?: Weight; status?: Status; note?: boolean; next?: boolean; bare?: boolean } = {}) {
  const s = opts.status ?? f.morning;
  const full: Home = f.homeFor(s);
  const home: Home = opts.bare ? { ...full, body: { ...full.body, followUps: [] } } : full; // bare: no due spot, so a done check-in collapses
  vi.stubGlobal(
    "fetch",
    vi.fn((path: string) => {
      const r =
        path === "/api/status"
          ? json(s)
          : path === "/api/home"
            ? json(home)
            : path === "/api/coach/note"
              ? json(opts.note ? NOTE : { status: "NONE" })
              : path.startsWith("/api/week")
                ? json(path.includes("?week=") ? nextWeek() : weekResponse(opts.next ? { proposals: [NEXT] } : {}))
            : path === "/api/strength"
              ? json(fixtures.overview)
              : path === "/api/weight"
              ? json(opts.weight ?? weight())
              : path === "/api/coach/profile"
                ? opts.profile === "fail" || opts.profile === undefined
                  ? json({ code: "DOWN" }, 500)
                  : json(opts.profile)
                : json({ code: "NOT_MOCKED" }, 404);
      return Promise.resolve(r);
    }),
  );
}

const ready = async () => {
  await screen.findByRole("heading", { level: 1 });
};
const before = (a: Element, b: Element) => Boolean(a.compareDocumentPosition(b) & Node.DOCUMENT_POSITION_FOLLOWING);

async function today(direction: WeightDirection | null | "old", w?: Weight, more: { note?: boolean; next?: boolean; bare?: boolean; status?: Status } = {}) {
  setActiveLang("nl");
  const p = profile({ weightDirection: direction === "old" ? undefined : direction, weightPaceKgPerWeek: direction === "HOLD" ? 0 : 0.5 });
  if (direction === "old") delete p.weightDirection; // an older server does not send the field
  serve({ profile: p, weight: w, ...more });
  const view = render(<TodayView />);
  await ready();
  // the profile read lands after the status: wait for the order to settle
  await act(async () => {
    await new Promise((r) => setTimeout(r, 20));
  });
  return view;
}

/** The page's blocks in DOM order (V5-2 §13.1): each landmark by its selector, sorted by document position. */
const BLOCKS: [string, string][] = [
  ["date", ".v3-top"],
  ["hero", ".v3-verdict"],
  ["tiles", ".v5-tiles"],
  ["plan", ".v5-plan"],
  ["check", ".v4-check"],
  ["pain", ".v5-new"],
  ["next", ".wk-today-props"],
  ["note", "[data-testid=coach-note]"],
  ["why", ".v5-why"],
  ["body", ".v4-spots-out"],
  ["doors", "nav.v4-doors"],
  ["more", ".v4-more-body"],
];
function order(c: HTMLElement): string[] {
  return BLOCKS.map(([name, sel]) => [name, c.querySelector(sel)] as const)
    .filter((x): x is readonly [string, Element] => x[1] !== null)
    .sort((a, b) => (a[1].compareDocumentPosition(b[1]) & Node.DOCUMENT_POSITION_FOLLOWING ? -1 : 1))
    .map((x) => x[0]);
}

describe("Vandaag order by the weight direction (V5-2: the verdict first, only the tiles move)", () => {
  for (const d of ["LOSE", "GAIN"] as const) {
    it(`${d}: date, hero, Eten │ Gewicht, plan, Even checken (ending in Er doet iets pijn), note, why, Je lijf, doors`, async () => {
      const { container } = await today(d, undefined, { note: true });
      await screen.findByTestId("coach-note");
      await waitFor(() => expect(container.querySelector(".v5-plan")).not.toBeNull());
      expect(order(container)).toEqual(["date", "hero", "tiles", "plan", "check", "pain", "note", "why", "body", "doors"]);
      const tiles = container.querySelector(".v5-tiles") as HTMLElement;
      expect(Array.from(tiles.querySelectorAll("dt")).map((x) => x.textContent)).toEqual(["Eten", "Gewicht"]);
      expect(container.querySelector(".v5-stack")).toHaveAttribute("data-order", "goal");
      // the readouts are not repeated in the hero or the plan card
      expect(container.querySelector(".v3-verdict")).not.toHaveTextContent("Gewicht");
      expect(container.querySelector(".v5-plan")).not.toHaveTextContent("Gewicht");
    });
  }

  for (const d of ["HOLD", null] as const) {
    it(`${d ?? "not chosen"}: date, hero, plan, Eten │ Gewicht, Even checken, note, why, Je lijf, doors; no goal line`, async () => {
      const { container } = await today(d, undefined, { note: true });
      await screen.findByTestId("coach-note");
      await waitFor(() => expect(container.querySelector(".v5-plan")).not.toBeNull());
      expect(order(container)).toEqual(["date", "hero", "plan", "tiles", "check", "pain", "note", "why", "body", "doors"]);
      const tiles = container.querySelector(".v5-tiles") as HTMLElement;
      expect(container.querySelector(".v5-stack")).toHaveAttribute("data-order", "day");
      expect(tiles).toHaveTextContent("Gewicht");
      expect(plain(tiles.textContent)).toContain("84,2 kg");
      expect(plain(container.textContent)).not.toContain("tot 80,0 kg");
      expect(plain(container.textContent)).not.toContain("streefgewicht bereikt");
    });
  }

  it("without a note the order is the same minus the note (both cases)", async () => {
    const lose = await today("LOSE");
    await waitFor(() => expect(lose.container.querySelector(".v5-plan")).not.toBeNull());
    expect(order(lose.container)).toEqual(["date", "hero", "tiles", "plan", "check", "pain", "why", "body", "doors"]);
    lose.unmount();
    const hold = await today("HOLD");
    await waitFor(() => expect(hold.container.querySelector(".v5-plan")).not.toBeNull());
    expect(order(hold.container)).toEqual(["date", "hero", "plan", "tiles", "check", "pain", "why", "body", "doors"]);
  });

  it("with the disclosure open the content follows the doors card, in both cases", async () => {
    localStorage.setItem(MORE_KEY, "1");
    for (const d of ["LOSE", "HOLD"] as const) {
      const { container, unmount } = await today(d, undefined, { note: true });
      await screen.findByTestId("coach-note");
      expect(order(container).slice(-3)).toEqual(["body", "doors", "more"]);
      expect(order(container)[order(container).indexOf("hero") + 1]).toBe(d === "LOSE" ? "tiles" : "plan");
      unmount();
    }
  });

  it("'Vraag je coach' is the FIRST row of the doors card, a link to the Coach composer; 'Er doet iets pijn' is the last row of the check-in card", async () => {
    const { container } = await today("HOLD");
    const card = container.querySelector(".v4-check") as HTMLElement;
    expect(within(card).queryByRole("link", { name: "Vraag je coach" })).toBeNull();
    const ask = container.querySelector("nav.v4-doors")?.firstElementChild as HTMLElement;
    expect(ask).toHaveAttribute("href", "/coach?focus=composer");
    expect(ask).toHaveTextContent("Vraag je coach");
    expect(container.querySelectorAll('a[href="/coach?focus=composer"]')).toHaveLength(1); // no note here: this door only
    expect(card.lastElementChild).toBe(container.querySelector(".v5-new"));
    expect(container.querySelectorAll(".v5-new")).toHaveLength(1);
  });

  it("the weight direction moves only the tiles: the other blocks keep their order in both cases", async () => {
    const lose = await today("LOSE", undefined, { note: true });
    await screen.findByTestId("coach-note");
    const a = order(lose.container).filter((x) => x !== "tiles");
    lose.unmount();
    const hold = await today("HOLD", undefined, { note: true });
    await screen.findByTestId("coach-note");
    expect(order(hold.container).filter((x) => x !== "tiles")).toEqual(a);
  });

  it("a profile of an older server (no direction, pace > 0) reads as LOSE", async () => {
    const { container } = await today("old");
    expect(container.querySelector('[data-order="goal"]')).not.toBeNull();
  });

  it("the profile read failing falls back to day order", async () => {
    setActiveLang("nl");
    serve({ profile: "fail" });
    const { container } = render(<TodayView />);
    await ready();
    await act(async () => {
      await new Promise((r) => setTimeout(r, 20));
    });
    expect(container.querySelector('[data-order="goal"]')).toBeNull();
  });

  it("uses the direction this device last saw until the profile answers (no jump), and stores the fresh one", async () => {
    localStorage.setItem(DIRECTION_KEY, "GAIN");
    setActiveLang("nl");
    serve({ profile: "fail" });
    const { container } = render(<TodayView />);
    await ready();
    expect(container.querySelector('[data-order="goal"]')).not.toBeNull();
    const view = await today("HOLD"); // a fresh read says HOLD
    expect(view.container.querySelector('[data-order="goal"]')).toBeNull();
    expect(localStorage.getItem(DIRECTION_KEY)).toBe("HOLD");
  });

  it("a changed direction is applied only at the top of the page (scroll 0)", async () => {
    localStorage.setItem(DIRECTION_KEY, "HOLD");
    Object.defineProperty(window, "scrollY", { value: 300, configurable: true, writable: true });
    const { container } = await today("LOSE");
    expect(container.querySelector('[data-order="goal"]')).toBeNull(); // scrolled: the page keeps its order
    expect(localStorage.getItem(DIRECTION_KEY)).toBe("LOSE");
    await act(async () => {
      Object.defineProperty(window, "scrollY", { value: 0, configurable: true, writable: true });
      window.dispatchEvent(new Event("scroll"));
    });
    expect(container.querySelector('[data-order="goal"]')).not.toBeNull();
  });
});

describe("Vandaag with 'Grote letters en veel contrast' on: the check-in card goes directly under the hero, nothing else moves (BL-210, v5 §13.1, §14)", () => {
  const checkin = (c: Status["verdict"]["checkin"]): Status => ({ ...f.morning, verdict: { ...f.morning.verdict, checkin: c } });
  const STATES: [string, { status: Status; bare: boolean }][] = [
    ["open (spots due)", { status: f.morning, bare: false }],
    ["answered (Meegenomen · Wijzig)", { status: checkin({ done: true, energy: 3, spotAnswers: [] }), bare: true }],
    ["one row (nothing to ask, nothing answered)", { status: checkin({ done: true, energy: null, spotAnswers: [] }), bare: true }],
  ];
  const setWide = (wide: boolean) =>
    vi.stubGlobal("matchMedia", (q: string) => ({ matches: wide && q === WIDE_QUERY, media: q, addEventListener: () => {}, removeEventListener: () => {} }));
  const settled = async (c: HTMLElement) => {
    await screen.findByTestId("coach-note");
    await waitFor(() => expect(c.querySelector(".v5-plan")).not.toBeNull());
    await waitFor(() => expect(c.querySelector(".wk-today-props")).not.toBeNull());
  };
  afterEach(() => {
    delete document.documentElement.dataset.display;
    vi.unstubAllGlobals();
  });

  for (const [name, state] of STATES) {
    it(`phone, ${name}, goal order: date, hero, check-in, Eten │ Gewicht, plan, next-step card, note, why, Je lijf, doors`, async () => {
      document.documentElement.dataset.display = "large";
      const { container } = await today("LOSE", undefined, { note: true, next: true, ...state });
      await settled(container);
      expect(order(container)).toEqual(["date", "hero", "check", "pain", "tiles", "plan", "next", "note", "why", "body", "doors"]);
    });
    it(`phone, ${name}, day order: date, hero, check-in, plan, Eten │ Gewicht, next-step card, note, why, Je lijf, doors`, async () => {
      document.documentElement.dataset.display = "large";
      const { container } = await today("HOLD", undefined, { note: true, next: true, ...state });
      await settled(container);
      expect(order(container)).toEqual(["date", "hero", "check", "pain", "plan", "tiles", "next", "note", "why", "body", "doors"]);
    });
    it(`wide, ${name}: left column hero, check-in, why, plan, next-step card; right column note, tiles, Je lijf, doors (both directions)`, async () => {
      document.documentElement.dataset.display = "large";
      setWide(true);
      for (const d of ["LOSE", "HOLD"] as const) {
        const { container, unmount } = await today(d, undefined, { note: true, next: true, ...state });
        await settled(container);
        expect(order(container)).toEqual(["date", "hero", "check", "pain", "why", "plan", "next", "note", "tiles", "body", "doors"]);
        expect(container.querySelector(".v5-col-l")?.children[0]).toHaveClass("v3-verdict");
        expect(container.querySelector(".v5-col-l")?.children[1].querySelector(".v4-check")).not.toBeNull();
        unmount();
      }
    });
    it(`normal text, ${name}: the order is unchanged (the card after the plan and the tiles, the next-step card right under it)`, async () => {
      const { container } = await today("LOSE", undefined, { note: true, next: true, ...state });
      await settled(container);
      expect(order(container)).toEqual(["date", "hero", "tiles", "plan", "check", "pain", "next", "note", "why", "body", "doors"]);
    });
  }

  it("the card and the next-step cards are in separate blocks at large text: the card directly after the hero, the proposal after the plan", async () => {
    document.documentElement.dataset.display = "large";
    const { container } = await today("HOLD", undefined, { note: true, next: true });
    await settled(container);
    const stack = container.querySelector(".v5-stack") as HTMLElement;
    expect(stack.children[0]).toHaveClass("v3-verdict");
    expect(stack.children[1].querySelector(".v4-check")).not.toBeNull();
    expect(stack.children[1].querySelector(".wk-today-props")).toBeNull();
    // day order: plan, tiles, then the block of the next-step cards (its own wrapper, not the card's)
    expect(container.querySelector(".wk-today-props")?.closest(".v3-la")?.previousElementSibling).toHaveClass("v5-tiles");
  });

  it("turning the switch on elsewhere and coming back shows the new order at once; turning it off shows the old one", async () => {
    const first = await today("HOLD", undefined, { note: true, next: true });
    await settled(first.container);
    expect(order(first.container).slice(0, 4)).toEqual(["date", "hero", "plan", "tiles"]);
    first.unmount();
    document.documentElement.dataset.display = "large"; // the switch was turned on on another page
    const second = await today("HOLD", undefined, { note: true, next: true });
    await settled(second.container);
    expect(order(second.container).slice(0, 4)).toEqual(["date", "hero", "check", "pain"]);
    second.unmount();
    delete document.documentElement.dataset.display;
    const third = await today("HOLD", undefined, { note: true, next: true });
    await settled(third.container);
    expect(order(third.container).slice(0, 4)).toEqual(["date", "hero", "plan", "tiles"]);
  });

  it("the page moves its card when the switch is answered while it is open (the display store publishes)", async () => {
    const { container } = await today("HOLD", undefined, { note: true, next: true });
    await settled(container);
    expect(order(container).slice(0, 3)).toEqual(["date", "hero", "plan"]);
    vi.stubGlobal(
      "fetch",
      vi.fn((p: string, init?: RequestInit) =>
        Promise.resolve(p === "/api/display" && init?.method === "PUT" ? json({ largeText: true, startScreen: "TODAY", storedStartScreen: "TODAY", colourMode: "SYSTEM", accent: "VOLT" }) : json({ code: "NOT_MOCKED" }, 404)),
      ),
    );
    await act(async () => {
      await saveDisplay({ largeText: true });
    });
    expect(order(container).slice(0, 4)).toEqual(["date", "hero", "check", "pain"]);
  });
});

describe("the goal line in the Gewicht row (D78 section 3)", () => {
  const row = (c: HTMLElement) => plain(c.querySelector(".v5-tiles")!.textContent);

  it("LOSE, not reached: the distance to the goal from the weight the tile shows, not the 7-day average", async () => {
    const { container } = await today("LOSE");
    expect(row(container)).toContain("84,2 kg · nog 4,2 kg tot 80,0 kg");
    const links = within(container.querySelector(".v5-tiles") as HTMLElement).getAllByRole("link");
    expect(plain(links[1].getAttribute("aria-label"))).toBe("84,2 kg, nog 4,2 kg tot 80,0 kg"); // spoken = shown
    expect(links[1]).toHaveAttribute("href", "/gewicht");
  });

  it("GAIN: reads the same, with the goal above the weight", async () => {
    const { container } = await today("GAIN", weight({ avg7Kg: 77.5, latestKg: 78, goalKg: 80, toGoalKg: 2, goalReached: false }));
    expect(row(container)).toContain("78,0 kg · nog 2,0 kg tot 80,0 kg");
  });

  it("reached: the server's goalReached says streefgewicht bereikt (by the shown weight, whatever the average)", async () => {
    const { container } = await today("LOSE", weight({ avg7Kg: 80.4, latestKg: 79.9, toGoalKg: 0.1, goalReached: true }));
    expect(row(container)).toContain("79,9 kg · streefgewicht bereikt");
  });

  it("goalReached is read before the distance: reached with a distance still sent says reached, not unreached with the same numbers", async () => {
    const reached = await today("GAIN", weight({ goalKg: 80, toGoalKg: 4.2, goalReached: true }));
    expect(row(reached.container)).toContain("streefgewicht bereikt");
    expect(row(reached.container)).not.toContain("nog");
    reached.unmount();
    const lose = await today("LOSE", weight({ goalKg: 90, toGoalKg: 5.8, goalReached: true }));
    expect(row(lose.container)).toContain("streefgewicht bereikt");
  });

  it("ADR fixture weight-to-goal (R35): 'nog 4,1 kg tot 90,0 kg'; weight-beyond-goal: 'streefgewicht bereikt', not 'nog 0,6'", async () => {
    const to = await today("LOSE", adrFixture("weight-to-goal"));
    expect(row(to.container)).toContain("94,1 kg · nog 4,1 kg tot 90,0 kg");
    to.unmount();
    const beyond = await today("LOSE", adrFixture("weight-beyond-goal"));
    expect(row(beyond.container)).toContain("89,4 kg · streefgewicht bereikt");
    expect(row(beyond.container)).not.toContain("0,6");
  });

  it("HOLD: no goal line on Vandaag, whatever the server says", async () => {
    const { container } = await today("HOLD", adrFixture("weight-beyond-goal"));
    expect(row(container)).toContain("89,4 kg");
    expect(row(container)).not.toContain("bereikt");
    expect(row(container)).not.toContain("tot 90,0");
  });

  it("an older server (no toGoalKg, goalReached): the weight and no goal line, nothing breaks", async () => {
    const { toGoalKg: _d, goalReached: _r, ...older } = weight();
    const { container } = await today("LOSE", older);
    expect(row(container)).toContain("84,2 kg");
    expect(row(container)).not.toContain("tot 80,0");
    expect(row(container)).not.toContain("bereikt");
  });

  it("a saved goal weight or direction (the 'profile' refresh) re-reads the weight: the line follows without a reload", async () => {
    const view = await today("LOSE");
    expect(row(view.container)).toContain("84,2 kg · nog 4,2 kg tot 80,0 kg");
    serve({ profile: profile({ weightDirection: "LOSE" }), weight: weight({ goalKg: 90, toGoalKg: 5.8, goalReached: true }) });
    await act(async () => {
      announceRefresh(["profile"]);
      await new Promise((r) => setTimeout(r, 20));
    });
    expect(row(view.container)).toContain("streefgewicht bereikt");
    expect(row(view.container)).not.toContain("nog 4,2");
    // only the direction: with GAIN the same weight is below the goal and not there yet
    serve({ profile: profile({ weightDirection: "GAIN" }), weight: weight({ goalKg: 90, toGoalKg: 5.8, goalReached: false }) });
    await act(async () => {
      announceRefresh(["profile"]);
      await new Promise((r) => setTimeout(r, 20));
    });
    expect(row(view.container)).toContain("84,2 kg · nog 5,8 kg tot 90,0 kg");
    serve({ profile: profile({ weightDirection: "HOLD" }), weight: weight({ goalKg: 90, toGoalKg: 5.8, goalReached: false }) });
    await act(async () => {
      announceRefresh(["profile"]);
      await new Promise((r) => setTimeout(r, 20));
    });
    expect(row(view.container)).not.toContain("tot 90,0");
  });

  it("no goal weight: just the weight, no goal line", async () => {
    const { container } = await today("LOSE", weight({ goalKg: null, goalSource: null }));
    expect(row(container)).toContain("84,2 kg");
    expect(row(container)).not.toContain("tot");
    expect(row(container)).not.toContain("bereikt");
  });

  it("never judges: no pace comparison, schema or colour words", async () => {
    const { container } = await today("LOSE");
    expect(plain(container.querySelector(".v5-tiles")!.textContent)).not.toMatch(/schema|achter|goed bezig|weken/i);
  });
});

describe("goalLine (unit)", () => {
  const g = dictionaries.nl.status.todayGoal;
  it("HOLD and not chosen have none; reached by goalReached; the distance as the server gives it; none without the keys (R35)", () => {
    expect(goalLine(g, weight(), "HOLD")).toBeNull();
    expect(goalLine(g, weight(), null)).toBeNull();
    expect(goalLine(g, weight({ latestKg: 80.05, goalKg: 80, toGoalKg: 0, goalReached: true }), "LOSE")).toBe("streefgewicht bereikt");
    // reached is read before the distance
    expect(goalLine(g, weight({ latestKg: 78, goalKg: 80, toGoalKg: 2, goalReached: true }), "LOSE")).toBe("streefgewicht bereikt");
    // the distance is toGoalKg, not a subtraction of the two weights (the unit test runs in the en number locale)
    expect(plain(goalLine(g, weight({ latestKg: 80.2, goalKg: 80, toGoalKg: 0.7, goalReached: false }), "LOSE"))).toBe("nog 0.7 kg tot 80.0 kg");
    // owner 2026-12-12: the tile shows 94,1, so the distance is 4,1 (the 7-day average 94,9 said 4,9)
    expect(plain(goalLine(g, weight({ latestKg: 94.1, avg7Kg: 94.9, goalKg: 90, toGoalKg: 4.1, goalReached: false }), "LOSE"))).toBe("nog 4.1 kg tot 90.0 kg");
    expect(goalLine(g, weight({ avg7Kg: null, latestKg: null, toGoalKg: null, goalReached: null }), "LOSE")).toBeNull();
    // missing or null: no sentence (an older server sends neither)
    const { toGoalKg: _d, goalReached: _r, ...older } = weight();
    expect(goalLine(g, older, "LOSE")).toBeNull();
    expect(goalLine(g, weight({ toGoalKg: null }), "LOSE")).toBeNull();
    expect(goalLine(g, weight({ goalReached: null }), "GAIN")).toBeNull();
    expect(goalLine(g, weight({ goalKg: null, goalSource: null }), "LOSE")).toBeNull();
  });
});

describe("the disclosure Training, herstel en slaap (D78 section 2)", () => {
  async function plainToday() {
    setActiveLang("nl");
    serve({ profile: profile({ weightDirection: "HOLD", weightPaceKgPerWeek: 0 }) });
    const view = render(<TodayView />);
    await ready();
    return view;
  }
  const button = () => screen.getByRole("button", { name: /Training, herstel en slaap/ });

  it("is closed by default: no answers, no Bij jou gezien, no Alle cijfers; the verdict, Gereedheid and the open spots stay", async () => {
    localStorage.removeItem(MORE_KEY);
    const { container } = await plainToday();
    expect(button()).toHaveAttribute("aria-expanded", "false");
    expect(button()).toHaveTextContent("De cijfers achter je advies");
    expect(container.querySelector(".v3-answer")).toBeNull();
    expect(screen.queryByRole("heading", { name: "Bij jou gezien" })).toBeNull();
    expect(screen.queryByRole("link", { name: /Alle cijfers en de methode/ })).toBeNull();
    expect(screen.queryByRole("link", { name: /^Wat werkt/ })).toBeNull();
    expect(screen.getByRole("link", { name: /^Gereedheid 66/ })).toBeInTheDocument();
    expect(container.querySelectorAll(".v4-spots-out .v3-spot")).toHaveLength(2);
    // also visible while closed: the reason (ADR 0014 S31: one line in the hero, so no "Vooral door" in the why card), Past / Liever niet, and the door list with Kracht (outside the body)
    expect(container.querySelector(".v5-reason")).toHaveTextContent("Ook door lagere HRV ›");
    expect(container.querySelector(".v3-because")).toBeNull();
    expect(container.querySelector(".v5-why-fits")).toHaveTextContent(/Past/);
    expect(container.querySelector(".v5-why-fits")).toHaveTextContent(/Liever niet/);
    expect(await screen.findByRole("link", { name: /Kracht/ })).toHaveAttribute("href", "/workouts/strength");
    expect(screen.getAllByRole("navigation", { name: "Verder" })).toHaveLength(1);
    // V5-2: the row is the LAST row of the doors card, after Kracht
    const nav = screen.getByRole("navigation", { name: "Verder" });
    expect(nav.lastElementChild).toBe(button());
    expect(before(screen.getByRole("link", { name: /Kracht/ }), button())).toBe(true);
  });

  it("opens on a tap with the three answers, Bij jou gezien and the doors behind it; the tap is remembered", async () => {
    localStorage.removeItem(MORE_KEY);
    const { container } = await plainToday();
    fireEvent.click(button());
    expect(button()).toHaveAttribute("aria-expanded", "true");
    expect(container.querySelectorAll(".v3-answer")).toHaveLength(3);
    expect(screen.getByRole("heading", { name: "Bij jou gezien" })).toBeInTheDocument();
    expect(screen.getByRole("link", { name: /Alle cijfers en de methode/ })).toBeInTheDocument();
    expect(screen.getByRole("link", { name: /^Wat werkt/ })).toBeInTheDocument();
    expect(button().getAttribute("aria-controls")).toBe(container.querySelector(".v4-more-body")!.id);
    expect(localStorage.getItem(MORE_KEY)).toBe("1");
  });

  // #212: the row is the last thing on the page: what it opened stood under the dock and the tap seemed to do nothing.
  it("a tap that opens moves the page up, never past the row; closing and a remembered open row move nothing", async () => {
    localStorage.removeItem(MORE_KEY);
    const scrollBy = vi.fn();
    vi.stubGlobal("scrollBy", scrollBy);
    vi.stubGlobal("innerHeight", 800);
    const rect = (top: number, bottom: number) => ({ top, bottom, left: 0, right: 390, width: 390, height: bottom - top, x: 0, y: top, toJSON: () => ({}) }) as DOMRect;
    let bodyEnd = 900;
    vi.spyOn(Element.prototype, "getBoundingClientRect").mockImplementation(function (this: Element) {
      if (this.classList.contains("v4-more-btn")) return rect(600, 660);
      if (this.classList.contains("v4-more-body")) return rect(672, bodyEnd);
      return rect(0, 0);
    });
    const first = await plainToday();
    fireEvent.click(button());
    // no dock in this page: the content may end at 800 - 8
    expect(scrollBy.mock.calls).toEqual([[{ top: 108, behavior: "smooth" }]]);
    fireEvent.click(button());
    expect(scrollBy).toHaveBeenCalledTimes(1);
    bodyEnd = 2400; // longer than the page: the row stays on it
    fireEvent.click(button());
    expect(scrollBy.mock.calls[1]).toEqual([{ top: 592, behavior: "smooth" }]);
    first.unmount();
    await plainToday();
    expect(button()).toHaveAttribute("aria-expanded", "true");
    expect(scrollBy).toHaveBeenCalledTimes(2);
  });

  it("opened: the three answers are rows of ONE card, Bij jou gezien is its own card, the content is below (not inside) the doors card", async () => {
    localStorage.removeItem(MORE_KEY);
    const { container } = await plainToday();
    fireEvent.click(button());
    const answers = Array.from(container.querySelectorAll(".v3-answer"));
    expect(answers).toHaveLength(3);
    const card = answers[0].closest(".v4-ledger") as HTMLElement;
    expect(card).not.toBeNull();
    expect(answers.every((a) => a.closest(".v4-ledger") === card)).toBe(true);
    expect(card.querySelectorAll(".v4-ledger")).toHaveLength(0); // never a card in a card
    expect(card.closest(".v5-card")).toBeNull();
    const seen = container.querySelector(".v4-seen") as HTMLElement;
    if (seen) {
      expect(seen).toHaveClass("v5-card");
      expect(card.contains(seen)).toBe(false);
    }
    const body = container.querySelector(".v4-more-body") as HTMLElement;
    expect(screen.getByRole("navigation", { name: "Verder" }).contains(body)).toBe(false);
    expect(before(screen.getByRole("navigation", { name: "Verder" }), body)).toBe(true);
    // the method door is a card of its own
    expect(within(body).getByRole("navigation", { name: "Training, herstel en slaap" })).toHaveClass("v4-doors-box");
  });

  it("stays open on the next visit (a new mount) until it is closed again", async () => {
    localStorage.removeItem(MORE_KEY);
    const first = await plainToday();
    fireEvent.click(button());
    first.unmount();
    const second = await plainToday();
    expect(button()).toHaveAttribute("aria-expanded", "true");
    expect(second.container.querySelectorAll(".v3-answer")).toHaveLength(3);
    fireEvent.click(button());
    expect(second.container.querySelector(".v3-answer")).toBeNull();
    expect(localStorage.getItem(MORE_KEY)).toBe("0");
  });

  it("works without storage (private mode): closed, toggles for this visit", async () => {
    vi.spyOn(Storage.prototype, "getItem").mockImplementation(() => {
      throw new Error("blocked");
    });
    vi.spyOn(Storage.prototype, "setItem").mockImplementation(() => {
      throw new Error("blocked");
    });
    const { container } = await plainToday();
    expect(button()).toHaveAttribute("aria-expanded", "false");
    fireEvent.click(button());
    expect(container.querySelectorAll(".v3-answer")).toHaveLength(3);
  });

  it("is the same in goal order", async () => {
    localStorage.removeItem(MORE_KEY);
    setActiveLang("nl");
    serve({ profile: profile({ weightDirection: "LOSE" }) });
    const { container } = render(<TodayView />);
    await ready();
    await act(async () => {
      await new Promise((r) => setTimeout(r, 20));
    });
    expect(container.querySelector('[data-order="goal"]')).not.toBeNull();
    expect(button()).toHaveAttribute("aria-expanded", "false");
    expect(container.querySelector(".v3-answer")).toBeNull();
  });
});
