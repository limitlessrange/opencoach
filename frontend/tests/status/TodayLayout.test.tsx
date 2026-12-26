// V5-2 (docs/design/v5/system.md §13, §14; ADR 0024 §4.5 "Amendment V5-2"): the Vandaag layout. One flat stack in phone
// order below the wide breakpoint, two column containers above it (the DOM is the visual order in both), "Er doet iets pijn" as a
// row of the Even checken card in every state of it (BL-265; the card has no Primary, §13.5) and "Vraag je coach" as the first row
// of the doors card. jsdom does no layout, so the CSS is pinned by its rules.
import { act, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { readFileSync } from "node:fs";
import { join } from "node:path";
import { afterEach, describe, expect, it, vi } from "vitest";
import { TodayView } from "@/components/status/TodayView";
import { WIDE_QUERY } from "@/components/status/useWide";
import type { Home, Spot, Status } from "@/lib/api";
import { PreviewSyncContext } from "@/components/onboarding/WeekStrip";
import { fixtures as strengthFixtures } from "../strength/helpers";
import { saveDisplay } from "@/lib/display";
import { setActiveLang } from "@/lib/i18n";
import { MORE_KEY } from "@/lib/todayGoal";
import * as f from "../fixtures/status";
import { nextWeek, weekResponse, workout } from "../week/fixtures";

vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), push: vi.fn() }),
  usePathname: () => "/",
  useSearchParams: () => new URLSearchParams(),
}));

const json = (b: unknown, status = 200) => new Response(JSON.stringify(b), { status, headers: { "content-type": "application/json" } });
const NOTE = { status: "READY", date: "2026-11-30", partOfDay: "MORNING", text: "Rustig aan vandaag.", writtenAt: "2026-11-30T06:00:00Z" };

function serve(s: Status = f.morning, home: Home = f.homeFor(s), note = true) {
  vi.stubGlobal(
    "fetch",
    vi.fn((path: string) =>
      Promise.resolve(
        path === "/api/status"
          ? json(s)
          : path === "/api/home"
            ? json(home)
            : path === "/api/coach/note"
              ? json(note ? NOTE : { status: "NONE" })
              : path.startsWith("/api/week")
                ? json(path.includes("?week=") ? nextWeek() : weekResponse())
                : json({ code: "NOT_MOCKED" }, 404),
      ),
    ),
  );
}

const media = (wide: boolean) =>
  vi.stubGlobal("matchMedia", (q: string) => ({ matches: wide && q === WIDE_QUERY, media: q, addEventListener: () => {}, removeEventListener: () => {} }));

afterEach(() => {
  vi.unstubAllGlobals();
  localStorage.clear();
});

const open = async (note = true) => {
  setActiveLang("nl");
  const view = render(<TodayView />);
  await screen.findByRole("heading", { level: 1 });
  if (note) await screen.findByTestId("coach-note");
  else await act(async () => void (await new Promise((r) => setTimeout(r, 20))));
  return view;
};
const kids = (el: Element | null) => Array.from(el?.children ?? []).map((c) => c.className.split(" ")[0] || c.tagName.toLowerCase());

describe("Vandaag layout: wide (two column containers)", () => {
  it("puts hero, why, plan, Even checken in the left column and note, tiles, Je lijf, doors in the right one", async () => {
    media(true);
    serve();
    const { container } = await open();
    expect(container.querySelector(".v5-stack")).toBeNull();
    const left = container.querySelector(".v5-col-l");
    const right = container.querySelector(".v5-col-r");
    expect(kids(left)).toEqual(["v3-verdict", "v5-card", "v5-plan-sec", "v3-la"]);
    expect(left?.children[1]).toHaveClass("v5-why");
    expect(left?.children[2].querySelector(".v5-card")).toHaveClass("v5-plan");
    expect(left?.children[3].querySelector(".v4-check")).not.toBeNull();
    expect(kids(right)).toEqual(["cn-card", "v3-fits", "v5-card", "v4-doors"]);
    expect(right?.children[1]).toHaveClass("v5-tiles");
    expect(right?.children[2]).toHaveClass("v4-spots-out");
    expect(right?.children[3]).toHaveAttribute("aria-label", "Verder");
    // the right column starts with the note and its reply door
    expect(within(right as HTMLElement).getByRole("link", { name: "Reageer" })).toBeInTheDocument();
  });

  it("the open disclosure spans both columns: it is a sibling after the column grid, not inside a column", async () => {
    media(true);
    localStorage.setItem(MORE_KEY, "1");
    serve();
    const { container } = await open();
    const cols = container.querySelector(".v5-cols") as HTMLElement;
    const body = container.querySelector(".v4-more-body") as HTMLElement;
    expect(body).not.toBeNull();
    expect(cols.contains(body)).toBe(false);
    expect(cols.nextElementSibling).toBe(body);
    expect(within(container.querySelector(".v5-col-r") as HTMLElement).getByRole("button", { name: /Training, herstel en slaap/ })).toBeInTheDocument();
  });

  it("without a note the right column starts with the tiles", async () => {
    media(true);
    serve(f.morning, f.homeFor(f.morning), false);
    const { container } = await open(false);
    expect(container.querySelector(".v5-col-r")?.firstElementChild).toHaveClass("v5-tiles");
  });

  it("sets data-layout after mount: wide on a wide window, phone otherwise", async () => {
    media(true);
    serve();
    const wide = await open();
    expect(wide.container.querySelector("main")).toHaveAttribute("data-layout", "wide");
    wide.unmount();
    media(false);
    const phone = await open();
    expect(phone.container.querySelector("main")).toHaveAttribute("data-layout", "phone");
  });

  it("the phone is one flat stack, no column containers", async () => {
    media(false);
    serve();
    const { container } = await open();
    expect(container.querySelector(".v5-cols")).toBeNull();
    expect(container.querySelector(".v5-stack")).not.toBeNull();
  });
});

describe("Vandaag layout: 'Er doet iets pijn' is a row of the Even checken card in every state (BL-265, v5 §13.5)", () => {
  /** The one pain row of the card: exactly once, linking to the region picker. */
  const link = (card: Element | null) => {
    const rows = (card as HTMLElement).querySelectorAll<HTMLAnchorElement>(".v5-new");
    expect(rows).toHaveLength(1);
    expect(rows[0]).toHaveAttribute("href", "/body?from=today");
    expect(rows[0].querySelector("b")?.textContent).toBe("Er doet iets pijn");
    return rows[0];
  };
  const answered: Status = { ...f.morning, verdict: { ...f.morning.verdict, checkin: { done: true, energy: 3, spotAnswers: [] } } };
  const noFollowUps = (s: Status) => {
    const home = f.homeFor(s);
    return { ...home, body: { ...home.body, followUps: [] } };
  };

  it("first view: under the status line, the last row of the card", async () => {
    serve(f.morning, noFollowUps(f.morning));
    const { container } = await open();
    const card = container.querySelector(".v4-check") as HTMLElement;
    expect(card.querySelector(".v5-feel-st")).toHaveTextContent("Telt mee in je advies");
    expect(card.lastElementChild).toBe(link(card));
    expect(card.querySelector(".v5-feel-foot")?.nextElementSibling).toBe(link(card));
    expect(link(card).querySelector("small")?.textContent).toBe("Een nieuwe plek, ook stijf of met spierpijn");
  });

  it("sore spots due: under the status line with the spots link; after the link opened them, under the last spot", async () => {
    serve();
    const { container } = await open();
    const card = container.querySelector(".v4-check") as HTMLElement;
    expect(within(card).getByRole("button", { name: "Nog 2 zere plekken" })).toBeInTheDocument();
    expect(card.querySelector(".v5-feel-foot")?.nextElementSibling).toBe(link(card));
    await userEvent.click(within(card).getByRole("button", { name: "Nog 2 zere plekken" }));
    const rows = card.querySelectorAll(".v4-q");
    expect(rows.length).toBeGreaterThan(1);
    expect(link(card).previousElementSibling).toBe(rows[rows.length - 1]);
    expect(card.lastElementChild).toBe(link(card));
  });

  it("answered (Meegenomen · Wijzig): under the answered line, with the evening's journal row after it", async () => {
    serve(f.evening);
    const { container } = await open();
    const card = container.querySelector(".v4-check") as HTMLElement;
    expect(card).toHaveTextContent(/Meegenomen/);
    expect(link(card).previousElementSibling).toBe(card.querySelector(".v3-qs-done"));
    expect(link(card).nextElementSibling).toBe(within(card).getByRole("link", { name: /Iets dat je dag kleurde/ }));
    expect(card.lastElementChild).toBe(within(card).getByRole("link", { name: /Iets dat je dag kleurde/ }));
  });

  it("answered in the morning (collapsed): under 'Wijzig', the last row; after 'Wijzig' it stays once, under the last track", async () => {
    serve(answered, noFollowUps(answered));
    const { container } = await open();
    const card = container.querySelector(".v4-check") as HTMLElement;
    expect(card).toHaveAttribute("data-collapsed");
    expect(link(card).previousElementSibling).toBe(card.querySelector(".v3-qs-done"));
    expect(card.lastElementChild).toBe(link(card));
    await userEvent.click(within(card).getByRole("button", { name: "Wijzig" }));
    const open2 = container.querySelector(".v4-check") as HTMLElement;
    expect(open2.querySelector(".v5-feel-foot")?.nextElementSibling).toBe(link(open2));
    expect(open2.lastElementChild).toBe(link(open2));
  });

  it("nothing of the check-in to show: a one-row card of this row alone, no hairline", async () => {
    const s: Status = { ...f.morning, verdict: { ...f.morning.verdict, checkin: { ...f.morning.verdict.checkin, done: true, energy: null, spotAnswers: [] } } };
    serve(s, noFollowUps(s));
    const { container } = await open();
    const card = container.querySelector(".v4-check") as HTMLElement;
    expect(card).toHaveClass("v4-check-askonly");
    expect(card.children).toHaveLength(1);
    expect(link(card).parentElement).toBe(card);
    expect(link(card).previousElementSibling).toBeNull();
    expect(link(card)).toHaveAttribute("href", "/body?from=today");
  });

  it("nothing answered in the evening: the row first, the journal row under it", async () => {
    const s: Status = { ...f.evening, verdict: { ...f.evening.verdict, checkin: { done: true, energy: null, spotAnswers: [] } } };
    serve(s, noFollowUps(s));
    const { container } = await open();
    const card = container.querySelector(".v4-check") as HTMLElement;
    expect(card.firstElementChild).toBe(link(card));
    expect(link(card).nextElementSibling).toBe(within(card).getByRole("link", { name: /Iets dat je dag kleurde/ }));
  });

  it("coach off: no 'Vertel het de coach' in the card, the row is there all the same, and 'Vraag je coach' is still the first door", async () => {
    serve();
    const base = globalThis.fetch as unknown as (p: string, i?: RequestInit) => Promise<Response>;
    vi.stubGlobal("fetch", (p: string, i?: RequestInit) =>
      p.startsWith("/api/week") && p === "/api/week" ? Promise.resolve(json(weekResponse({ coach: { available: false, enabled: false, providerName: null } }))) : base(p, i),
    );
    const { container } = await open();
    const card = container.querySelector(".v4-check") as HTMLElement;
    await waitFor(() => expect(within(card).queryByRole("link", { name: "Vertel het de coach" })).toBeNull());
    expect(link(card)).toBeInTheDocument();
    expect(container.querySelector(".v4-doors-box")?.firstElementChild).toHaveTextContent("Vraag je coach");
  });

  it("the card's pain row stands once in the onboarding preview too (the preview is inert as a whole)", async () => {
    serve();
    setActiveLang("nl");
    const { container } = render(
      <PreviewSyncContext.Provider value={{ status: null }}>
        <TodayView />
      </PreviewSyncContext.Provider>,
    );
    await screen.findByRole("heading", { level: 1 });
    link(container.querySelector(".v4-check"));
  });

  it("the line says what came of it: the drawn tick + 'Vandaag gemeld: …' with the spots on day 1 joined by a comma, none from an earlier start", async () => {
    const day1 = (x: Spot) => ({ ...x, day: 1 });
    const cases: [string, Spot[], string, boolean][] = [
      ["none", [f.calf, f.knee], "Een nieuwe plek, ook stijf of met spierpijn", false],
      ["one", [day1(f.knee), f.calf], "Vandaag gemeld: linkerknie. Morgen vragen we hoe het gaat.", true],
      ["two", [day1(f.knee), day1(f.calf), f.shoulder], "Vandaag gemeld: linkerknie, rechter bovenste kuit. Morgen vragen we hoe het gaat.", true],
      ["one from yesterday (day 2) and none on day 1", [{ ...f.knee, day: 2 }], "Een nieuwe plek, ook stijf of met spierpijn", false],
    ];
    for (const [name, spots, text, ticked] of cases) {
      const s: Status = { ...f.morning, recovery: { ...f.morning.recovery, spots } };
      serve(s, noFollowUps(s));
      const { container, unmount } = await open();
      const row = container.querySelector(".v5-new") as HTMLElement;
      expect(row.querySelector("small")?.textContent, name).toBe(text); // no typed ✓
      expect(row.querySelector("small > svg.v4-tick") !== null, name).toBe(ticked);
      unmount();
    }
  });

  it("large text on or off while the spots are open: the card moves, it is not mounted anew (the same node, the spots still open)", async () => {
    serve();
    const base = globalThis.fetch as unknown as (p: string, i?: RequestInit) => Promise<Response>;
    const display = (largeText: boolean) => ({ largeText, startScreen: "TODAY", storedStartScreen: "TODAY", colourMode: "SYSTEM", accent: "VOLT" });
    let large = true;
    vi.stubGlobal("fetch", (p: string, i?: RequestInit) => (p === "/api/display" && i?.method === "PUT" ? Promise.resolve(json(display(large))) : base(p, i)));
    try {
      const { container } = await open();
      const card = container.querySelector(".v4-check") as HTMLElement;
      const stack = container.querySelector(".v5-stack") as HTMLElement;
      await userEvent.click(within(card).getByRole("button", { name: "Nog 2 zere plekken" }));
      const spots = card.querySelectorAll(".v4-q").length;
      expect(spots).toBeGreaterThan(1);
      expect(stack.children[1].contains(card)).toBe(false); // normal text: after the plan and the tiles
      await act(async () => {
        await saveDisplay({ largeText: true });
      });
      expect(stack.children[1].contains(card)).toBe(true); // large text: directly under the hero
      expect(container.querySelector(".v4-check")).toBe(card);
      expect(card.querySelectorAll(".v4-q")).toHaveLength(spots);
      large = false;
      await act(async () => {
        await saveDisplay({ largeText: false });
      });
      expect(stack.children[1].contains(card)).toBe(false);
      expect(container.querySelector(".v4-check")).toBe(card);
      expect(card.querySelectorAll(".v4-q")).toHaveLength(spots);
    } finally {
      delete document.documentElement.dataset.display;
    }
  });

  it("the card has no Primary: the old 'Vraag je coach' row (with its glyph) is not in it any more", async () => {
    serve();
    const { container } = await open();
    const card = container.querySelector(".v4-check") as HTMLElement;
    expect(within(card).queryByRole("link", { name: "Vraag je coach" })).toBeNull();
    expect(card.querySelector("svg.v5-ask-ic")).toBeNull();
  });

  it("the tick icon does not carry the card's class", async () => {
    const s: Status = { ...f.morning, recovery: { ...f.morning.recovery, spots: [] } };
    const home = f.homeFor(s);
    serve(s, { ...home, body: { ...home.body, followUps: [] } });
    const base = globalThis.fetch as unknown as (p: string, i?: RequestInit) => Promise<Response>;
    vi.stubGlobal("fetch", (p: string, i?: RequestInit) => (i?.method === "PUT" ? Promise.resolve(json({ date: f.DATE, energy: 2, updatedAt: s.now })) : base(p, i)));
    const { container } = await open();
    await userEvent.click(screen.getByRole("radio", { name: "Moe" }));
    const tick = await waitFor(() => {
      const t = container.querySelector(".v5-feel-st svg");
      expect(t).not.toBeNull();
      return t as SVGElement;
    });
    expect(tick).toHaveClass("v4-tick");
    expect(tick).not.toHaveClass("v4-check");
    expect(container.querySelectorAll(".v4-check")).toHaveLength(1); // the card only
  });

});

describe("Vandaag layout: 'Vraag je coach' is the first row of the doors card (BL-265)", () => {
  it("first, before the draft door, plain like the rows under it: its label, no glyph, the same link as before; also while the strength row loads late", async () => {
    serve();
    const base = globalThis.fetch as unknown as (p: string, i?: RequestInit) => Promise<Response>;
    let release: (r: Response) => void = () => {};
    vi.stubGlobal("fetch", (p: string, i?: RequestInit) => (p === "/api/strength" ? new Promise<Response>((r) => (release = r)) : base(p, i)));
    const { container } = await open();
    const doors = container.querySelector(".v4-doors-box") as HTMLElement;
    const first = doors.firstElementChild as HTMLElement;
    expect(first).toHaveClass("v4-door");
    expect(first).toHaveAttribute("href", "/coach?focus=composer");
    expect(first.textContent).toBe("Vraag je coach");
    expect(first.querySelector("svg:not(.ui-chev)")).toBeNull();
    expect(first.querySelector("small")).toBeNull();
    expect(doors.querySelectorAll('a[href="/coach?focus=composer"]')).toHaveLength(1);
    // Kracht arrives late: the row stays first and only what is under it moves
    await act(async () => release(json(strengthFixtures.overview)));
    await screen.findByRole("link", { name: /Kracht: 2 voorstellen/ });
    expect(doors.firstElementChild).toBe(first);
    expect(doors.children[1]).toHaveAttribute("href", "/workouts/strength");
  });
});

describe("Vandaag layout: the plan section", () => {
  it("a Gepland header with a Je week link above the plan card; the row inside has no term and one link", async () => {
    serve();
    const base = globalThis.fetch;
    vi.stubGlobal("fetch", (path: string, ...rest: unknown[]) =>
      path === "/api/week" ? Promise.resolve(json(weekResponse({ acceptedToday: [workout({ id: 82, start: "19:30" })] }))) : (base as (p: string, ...r: unknown[]) => Promise<Response>)(path, ...rest),
    );
    const { container } = await open();
    const sec = container.querySelector(".v5-plan-sec") as HTMLElement;
    expect(sec).not.toBeNull();
    expect(sec.firstElementChild).toHaveClass("v5-sec-h");
    expect(within(sec).getByRole("heading", { level: 2, name: "Gepland" })).toBeInTheDocument();
    expect(within(sec.querySelector(".v5-sec-h") as HTMLElement).getByRole("link", { name: "Je week" })).toHaveAttribute("href", "/week");
    const card = sec.querySelector(".v5-card.v5-plan") as HTMLElement;
    expect(sec.lastElementChild).toBe(card);
    expect(card.querySelector("dt")).toBeNull();
    expect(card.querySelectorAll("a.v3-fit-link")).toHaveLength(1);
    const time = card.querySelector("b.num");
    expect(time?.textContent).toMatch(/^\d{1,2}:\d{2}$/);
  });
});

describe("Vandaag layout: CSS (status.css)", () => {
  const css = readFileSync(join(__dirname, "../../components/status/status.css"), "utf8").replace(/\/\*[\s\S]*?\*\//g, "");
  const rule = (sel: string) => css.match(new RegExp(`(?:^|\\})\\s*${sel.replace(/[.[\]+]/g, "\\$&")}\\s*\\{([^}]*)\\}`))?.[1] ?? "";

  it("the compact check-in card is gone with its CSS (no Primary, no 'Zelf invullen'), the open card has its own rules", () => {
    for (const dead of ["v4-check-compact", "v4-check-ask", "v4-check-self", "v4-check-h"]) expect(css, dead).not.toMatch(new RegExp(`\\.${dead}(?![\\w-])`));
    // the status line's full height from the first view: the box of "Opnieuw" at 44 and at the large-text 56
    expect(rule(".v5-feel-foot")).toMatch(/min-height: calc\(var\(--tap-min\) - 26px\);/);
    expect(rule(".v5-feel-foot")).not.toMatch(/min-height: \d+px/);
    // §13.5 "No jump": a spot's own line is reserved from the moment its track is open, in the Vandaag card only
    expect(rule(".v5-feel .v4-saved, .v5-feel .v4-saved:empty")).toMatch(/min-height: calc\(var\(--tap-min\) - 26px\);/);
    expect(rule(".v4-saved:empty")).toMatch(/min-height: 0;/); // everywhere else the empty line stays flat
    expect(rule(".v5-feel-foot[data-linked]")).toMatch(/min-height: var\(--tap-min\);/);
  });

  it("design review fixes: status line keeps its height before another row, the track fits a selected word, the failed line and the spot heading align, the day row keeps its height", () => {
    expect(css).toContain(".v5-feel-foot:has(+ .v4-q) { min-height: var(--tap-min); margin-top: 0; }"); // M1
    expect(css).not.toContain(".v5-feel-foot:not([data-linked]) + .v3-extra"); // the pain row always stands between the status line and the journal row
    expect(rule(".v5-feel .v3-extra")).toMatch(/margin: 0; padding-inline: 0;/); // S5
    // S1, second round: 375 too ("Slechter" 74-77 in 73) = 18.6 rem of track; 390 = 19.5 has room beside the word. In `rem` since #311, the spot page too
    const phone = css.match(/@container track \(max-width: 19rem\) \{([\s\S]*?)\n\}/)?.[1] ?? "";
    expect(phone).toMatch(/:is\(\.v5-feel, \.v3-panel\) \.ui-track > button svg \{ position: absolute;/);
    expect(phone).toMatch(/:is\(\.v5-feel, \.v3-panel\) \.ui-track > button \{ min-height: 3\.125rem; \}/); // W-S1: room for the tick above the word (56 with the track's inset)
    expect(phone).toMatch(/html\[data-display="large"\] :is\(\.v5-feel, \.v3-panel\) \.ui-track > button \{ font-size: 1\.0625rem; \}/); // W-S1: "Empty" and "Slechter" at 360 large text
    expect(rule(".v5-feel-st > .v4-taken")).toMatch(/align-items: flex-start; text-wrap: balance;/); // W-N1
    expect(rule(".v5-feel-st > .v4-taken > svg")).toMatch(/margin-top: 3px;/);
    expect(css).toMatch(/\.v4-check-done \.v3-extra \{ margin-inline: 16px; padding-inline: 0; \}/); // W-N2: the answered card's dividers are inset
    expect(css).toMatch(/@container track \(max-width: 25rem\) \{\s*html\[data-display="large"\] :is\(\.v5-feel, \.v3-panel\) \.ui-track > button svg \{ position: absolute;/);
    expect(rule(".ui-shell .v5-feel-st .v4-textbtn")).toMatch(/margin-inline: -2px;/); // S2
    expect(rule(".v5-feel-foot[data-linked] .v5-feel-st")).toMatch(/padding-block: 3px;/);
    expect(rule(".v3-verdict .v3-day")).toMatch(/min-height: var\(--tap-min\);/); // S4 (44 px; the token, so large text gets 56)
    expect(rule(".v5-feel .v4-q-h")).toMatch(/padding-inline-start: calc\(8px \+ 12 \* var\(--gl\)\);/); // S6: the mark (12, it grows with the text) and the gap (8)
    expect(rule(".v5-feel-st > .v4-taken, .v5-feel-st > .v4-saved-in")).toMatch(/display: flex;/); // no jump: "Meegenomen" keeps the 18 px line
    expect(rule(".v5-feel .v4-q-h > .sev")).toMatch(/margin-inline-start: calc\(-8px - 12 \* var\(--gl\)\);/);
    expect(rule(".v3-verdict .v5-reason > span")).toMatch(/text-wrap: balance;/); // N1
    expect(rule(".v5-feel .v3-extra .ui-chev, .v4-check-done .v3-extra .ui-chev")).toMatch(/width: calc\(18 \* var\(--gl\)\); height: calc\(18 \* var\(--gl\)\);/); // N2
  });

  it("'Opnieuw' while it sends (aria-disabled) is grey, not underlined and has no pointer (S3)", () => {
    const ui = readFileSync(join(__dirname, "../../app/ui.css"), "utf8");
    expect(ui).toMatch(/\.ui-shell \.v4-textbtn\[aria-disabled="true"\] \{ color: var\(--ink3\); cursor: default; text-decoration: none; \}/);
  });

  it("the tick has a class of its own: the card's class (surface, padding) never lands on the icon; 'Er doet iets pijn' keeps its 16 side padding in the answered card", () => {
    expect(css).toMatch(/svg\.v4-tick \{[^}]*width: calc\(12 \* var\(--gl\)\);/);
    expect(css).not.toMatch(/svg\.v4-check/);
    // BL-268: the door is the card width minus its two 16 px margins; width 100% + the margin pushed the arrow out of the card
    expect(rule(".v4-check-edit")).toMatch(/width: calc\(100% - 32px\);/);
    expect(rule(".v4-check-edit")).not.toMatch(/width: 100%/);
    expect(css).toMatch(/\.v4-check-done \.v3-extra \{ margin-inline: 16px; padding-inline: 0; \}/); // the 16 is now the row's margin, so its divider is inset
    expect(rule(".v4-check-done .v5-new")).toMatch(/margin: 0 16px;/); // the pain row's divider is inset the same way
  });

  it("before the client has measured, only a >= 1176px window hides the page; phones never", () => {
    const raw = readFileSync(join(__dirname, "../../components/status/status.css"), "utf8").replace(/\/\*[\s\S]*?\*\//g, "");
    const m = raw.match(/@media \(min-width: 1176px\) \{\s*\.v5-today:not\(\[data-layout\]\) \{([^}]*)\}\s*\}/);
    expect(m?.[1]).toMatch(/visibility: hidden;/);
    expect(raw.match(/\.v5-today:not\(\[data-layout\]\)/g)).toHaveLength(1); // no unguarded rule
  });

  it("the tiles stack when their container is under 320 px (a 393 phone keeps two columns) and at large text, on the phone stack too", () => {
    expect(css).toMatch(/html\[data-display="large"\] \.v5-tiles \.v3-fit\[data-domain\] \{ grid-column: 1 \/ -1; \}/);
    const sel = css.match(/([^{}]*)\{\s*container: v5tiles \/ inline-size;\s*\}/)?.[1] ?? "";
    expect(sel).toMatch(/\.v5-stack \.v5-tiles/);
    expect(sel).toMatch(/\.v5-col-r \.v5-tiles/);
    expect(css).toMatch(/@container v5tiles \(max-width: 19\.9375rem\) \{[^}]*grid-column: 1 \/ -1;/);
  });

  it("S6: the spot page's question is a title (17/680) with no mark and its caption at the edge; the Vandaag card's caption keeps the mark's indent", () => {
    expect(rule(".v3-spot-q")).toMatch(/align-items: flex-start;/);
    expect(rule(".v3-spot-q")).toMatch(/font-size: var\(--fs-title\);/);
    expect(rule(".v3-spot-q-t")).toMatch(/font-weight: 680;/);
    expect(css).not.toMatch(/\.v3-spot-q > \.sev/); // the question carries no severity mark any more (BL-263)
    expect(rule(".v4-q-sub")).toMatch(/margin: -4px 0 8px calc\(8px \+ 12 \* var\(--gl\)\);/); // the mark (12) and the gap (8)
    expect(rule(".v3-spot-q + .v4-q-sub")).toMatch(/margin-left: 0;/);
  });

  it("every arrow on Vandaag ends on the same edge: no negative right margin on any of the chevrons (design review 2026-12-18)", () => {
    for (const sel of [
      ".v5-new .ui-chev",
      ".v5-feel-coach .ui-chev, .v5-feel-spots .ui-chev",
      ".v5-feel .v3-extra .ui-chev, .v4-check-done .v3-extra .ui-chev",
      ".v4-check-edit .ui-chev",
    ]) {
      expect(rule(sel), sel).toMatch(/width: calc\(18 \* var\(--gl\)\); height: calc\(18 \* var\(--gl\)\);/);
      expect(rule(sel), sel).not.toMatch(/margin-right/);
    }
  });

  it("card rows are centred and inset (plan, Je lijf); the pain row is 62 high with its hairline above, none as the only row, and the spots link never wraps", () => {
    expect(rule(".v5-plan")).toMatch(/padding: 0 16px;/);
    expect(rule(".v5-plan .v3-fit-link")).toMatch(/align-items: center;/);
    expect(rule(".v5-plan .v3-fit-link")).toMatch(/min-height: max\(52px, var\(--tap-min\)\);/);
    expect(rule(".v4-spots-out .v3-spot, .v4-spots-out .v3-more")).toMatch(/padding: 8px 0;/);
    expect(rule(".v5-new")).toMatch(/min-height: max\(62px, var\(--tap-min\)\);/);
    expect(rule(".v5-new")).toMatch(/padding: 10px 0;/);
    expect(rule(".v5-new")).toMatch(/border-top: 1px solid var\(--hair\);/);
    expect(rule(".v5-new:first-child")).toMatch(/border-top: 0;/);
    expect(rule(".v4-check-askonly .v5-new")).toMatch(/border-top: 0;/);
    expect(rule(".v5-new b")).toMatch(/font-size: var\(--fs-title\);[^}]*font-weight: 600;/);
    expect(rule(".v5-new small")).toMatch(/font-size: var\(--fs-foot\);[^}]*color: var\(--ink2\);/);
    expect(rule(".v5-feel-spots")).toMatch(/flex: none; white-space: nowrap;/); // §13.5: the link never wraps or is cut; the status text beside it wraps
    expect(rule(".v5-feel-st")).toMatch(/min-width: 0;/);
    expect(css).not.toMatch(/\.v5-ask/);
  });

  it("the wide page is the 7 : 5 grid with a 40 px column gap, each column its own stack", () => {
    expect(rule(".v5-cols")).toMatch(/grid-template-columns: minmax\(0, 7fr\) minmax\(0, 5fr\);/);
    expect(rule(".v5-cols")).toMatch(/column-gap: 40px;/);
    expect(rule(".v5-stack, .v5-col")).toMatch(/gap: 12px;/);
  });

  it("a card is the surface at the panel radius; the list cards have no card inside them", () => {
    expect(rule(".v5-card")).toMatch(/background: var\(--surface\);/);
    expect(rule(".v5-card")).toMatch(/border-radius: var\(--r-panel\);/);
  });
});
