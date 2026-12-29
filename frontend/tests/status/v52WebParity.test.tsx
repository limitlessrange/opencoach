// V5-2 web parity with the app (docs/design/v5/audit-2026-12-08.md "Round 3"): the Eten tile's meter, the Gewicht tile's sparkline, the
// Gepland row's badge + stair + subline, the one-line phone header, the Reageer link, the wide switcher.
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { CoachNoteCard } from "@/components/status/CoachNoteCard";
import { TodayView } from "@/components/status/TodayView";
import { Fits } from "@/components/status/VerdictHeader";
import { SportIcon, WorkoutsIcon } from "@/components/ui/Icons";
import { setActiveLang } from "@/lib/i18n";
import { openToday } from "../ui/openToday";
import * as f from "../fixtures/status";
import { day as foodDay, emptyDay } from "../food/fixtures";
import { json, nextWeek, plain, serve, weekResponse, weight, workout, type Routes } from "../week/fixtures";

vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), push: vi.fn() }),
  usePathname: () => "/",
  useSearchParams: () => new URLSearchParams(),
}));

const css = (file: string) => readFileSync(resolve(__dirname, "../../", file), "utf8");

beforeEach(() => {
  setActiveLang("nl");
  openToday();
});
afterEach(() => {
  vi.unstubAllGlobals();
  Reflect.deleteProperty(HTMLElement.prototype, "scrollWidth");
  Reflect.deleteProperty(HTMLElement.prototype, "clientWidth");
});

describe("tiles: words wrap, figures step down", () => {
  it("a value with no digit ('Nog niets vandaag') wraps at body size, never steps down and does not pull its neighbour's numeral down", () => {
    // only the words would overflow; without the rule they would step to the floor and drag "84,2 kg" down through the shared scale
    Object.defineProperty(HTMLElement.prototype, "scrollWidth", { configurable: true, get(this: HTMLElement) { return this.textContent === "Nog niets vandaag" ? 200 : 100; } });
    Object.defineProperty(HTMLElement.prototype, "clientWidth", { configurable: true, get: () => 150 });
    const rows = [
      { term: "Eten", rich: [{ b: "Nog niets vandaag" }], domain: "food" as const },
      { term: "Gewicht", rich: [{ b: "84,2 kg" }], domain: "weight" as const },
    ];
    const { container } = render(<Fits rows={rows} className="v5-tiles" tile />);
    const bigs = Array.from(container.querySelectorAll(".v5-tile-big"));
    expect(bigs[0]).toHaveClass("v5-tile-words");
    expect(bigs[1]).not.toHaveClass("v5-tile-words");
    expect(bigs.map((e) => e.getAttribute("data-scale"))).toEqual(["1", "1"]);
    expect(css("components/status/status.css")).toMatch(/\.v5-tile-big\.v5-tile-words \{ white-space: normal; overflow: visible; font-size: var\(--fs-body\); font-weight: 640; text-wrap: balance; \}/);
  });
});

describe("tiles level, dock at large text, Reageer gap", () => {
  it("the tile grid stretches its dd (beats the old centring), so tiles are level", () => {
    expect(css("components/status/status.css")).toMatch(/\.v5-tiles \.v3-fit\[data-domain\] \{ grid-template-rows: auto 1fr; align-items: stretch; \}/);
  });
  it("at large text a dock item takes its label's width with tight padding; the default is untouched", () => {
    const ui = css("app/ui.css");
    expect(ui).toMatch(/\n  html\[data-display="large"\] \.ui-tabs li \{ flex: 1 1 auto; \}/);
    expect(ui).toMatch(/\n  html\[data-display="large"\] \.ui-tabs a \{ padding-inline: 6px; \}/);
    expect(ui).toMatch(/\n\.ui-tabs li \{ flex: 1; min-width: 0; \}/);
  });
  it("Reageer and its › have a gap; the Gepland subline aligns to its first line", () => {
    expect(css("components/status/coach-note.css")).toMatch(/\.cn-reply \{[^}]*gap: 0\.25em;/);
    const status = css("components/status/status.css");
    expect(status).toMatch(/\.v5-plan-sub \{[^}]*align-items: flex-start;/);
    // #324: the stair sits on the middle of the first line at every text size, not a fixed bit under its top
    expect(status).toMatch(/\.v5-plan-sub > svg:first-child \{ margin-block: calc\(0\.5lh - 0\.5 \* var\(--mk-h, 12px\)\) 0; \}/);
  });
});

const today = (extra: Routes = {}): Routes => ({
  "GET /api/status": json(f.morning),
  "GET /api/home": json(f.homeFor(f.morning)),
  "GET /api/week": json(weekResponse()),
  "GET /api/week?week=2026-W50": json(nextWeek()),
  "GET /api/food": json(foodDay()),
  "GET /api/weight": json(weight()),
  ...extra,
});
const ready = () => screen.findByRole("heading", { level: 1 });

describe("Eten tile: the app's progress bar under its lines", () => {
  it("draws the kcal meter with the Eten page's fill rule: eaten / max(target, eaten), a tick at the target", async () => {
    serve(today());
    const { container } = render(<TodayView />);
    await ready();
    const meter = await waitFor(() => {
      const m = container.querySelector(".v5-tiles .m-food .v5-meter");
      expect(m).not.toBeNull();
      return m as HTMLElement;
    });
    const fill = meter.querySelector("i") as HTMLElement;
    const tick = meter.querySelector("b") as HTMLElement;
    const target = foodDay().target?.kcal ?? 1;
    expect(parseFloat(fill.style.width)).toBeCloseTo((1430 / Math.max(target, 1430)) * 100, 1);
    expect(parseFloat(/calc\(([\d.]+)%/.exec(tick.style.left)?.[1] ?? "")).toBeCloseTo((target / Math.max(target, 1430)) * 100, 1); // calc(P% - 0.75px)
    expect(meter).toHaveAttribute("aria-hidden", "true"); // the tile's own words say it
  });

  it("an overshoot fills the whole bar and puts the tick short of the end", async () => {
    serve(today({ "GET /api/food": json(foodDay({ totals: { kcal: 3000, proteinG: 96, carbsG: 150, fatG: 48 } })) }));
    const { container } = render(<TodayView />);
    await ready();
    const meter = (await waitFor(() => {
      const m = container.querySelector(".v5-tiles .m-food .v5-meter");
      expect(m).not.toBeNull();
      return m;
    })) as HTMLElement;
    expect(parseFloat((meter.querySelector("i") as HTMLElement).style.width)).toBeCloseTo(100, 1);
    const at = /calc\(([\d.]+)%/.exec((meter.querySelector("b") as HTMLElement).style.left)?.[1] ?? "100";
    expect(parseFloat(at)).toBeCloseTo((foodDay().target?.kcal ?? 0) / 3000 * 100, 1);
  });

  it("a day without a target draws no bar", async () => {
    serve(today({ "GET /api/food": json(emptyDay({ target: null, remaining: null })) }));
    const { container } = render(<TodayView />);
    await ready();
    await waitFor(() => expect(container.querySelector(".m-food .v5-tile-big")).not.toBeNull());
    expect(container.querySelector(".v5-meter")).toBeNull();
  });
});

describe("Gewicht tile: the app's sparkline", () => {
  it("draws the weight line (avg7 path), the end dot and the goal rule from the weight the tile already read", async () => {
    serve(today());
    const { container } = render(<TodayView />);
    await ready();
    const mini = await waitFor(() => {
      const m = container.querySelector(".v5-tiles .m-weight .wk-mini");
      expect(m).not.toBeNull();
      return m as HTMLElement;
    });
    expect(mini.querySelector("path.wk-avg")).not.toBeNull();
    expect(mini.querySelector("circle.wk-nowmark")).not.toBeNull();
    expect(mini.querySelector("line.wk-goal")).not.toBeNull();
    expect(mini).toHaveAttribute("aria-hidden", "true");
  });

  it("the end dot is the latest weigh-in, on the side of the goal line the goal sentence says (#296)", async () => {
    const base = weight();
    // Just past the goal of 90 while the average is still above it.
    const points = [
      { ...base.points[0], date: "2026-12-05", kg: 91.5, avg7Kg: 92.2 },
      { ...base.points[0], date: "2026-12-06", kg: 90.6, avg7Kg: 91.8 },
      { ...base.points[0], date: "2026-12-07", kg: 89.4, avg7Kg: 91.3 },
    ];
    serve(today({ "GET /api/weight": json(weight({ points, latestKg: 89.4, latestDate: "2026-12-07", goalKg: 90, toGoalKg: 0.6, goalReached: true })) }));
    const { container } = render(<TodayView />);
    await ready();
    const mini = await waitFor(() => {
      const m = container.querySelector(".v5-tiles .m-weight .wk-mini");
      expect(m).not.toBeNull();
      return m as HTMLElement;
    });
    const dot = Number(mini.querySelector("circle.wk-nowmark")?.getAttribute("cy"));
    const goal = Number(mini.querySelector("line.wk-goal")?.getAttribute("y1"));
    expect(dot).toBeGreaterThan(goal);
  });

  it("fewer than three weigh-ins draw no sparkline", async () => {
    serve(today({ "GET /api/weight": json(weight({ points: weight().points.slice(0, 2) })) }));
    const { container } = render(<TodayView />);
    await ready();
    await waitFor(() => expect(container.querySelector(".m-weight .v5-tile-big")).not.toBeNull());
    expect(container.querySelector(".m-weight .wk-mini")).toBeNull();
  });
});

describe("tiles: the chart reaches the bottom edge, the goal is said once", () => {
  const status = css("components/status/status.css");
  const rule = (sel: string) => new RegExp(`\\n${sel.replace(/[.[\]()]/g, "\\$&")} \\{([^}]*)\\}`).exec(status)?.[1] ?? "";

  it("the tile link stretches with a selector as specific as the `center` rule it must beat", () => {
    const center = ".v3-fit[data-domain] .v3-fit-link";
    expect(rule(center)).toMatch(/align-items: center;/);
    expect(rule(`.v5-tiles ${center}`)).toMatch(/flex: 1; align-items: stretch;/); // `.v5-tiles` + the same compound beats it
    expect(rule(`.v5-tiles ${center} .ui-chev`)).toMatch(/align-self: center;/); // the chevron stays centred
    expect(status.indexOf(`\n.v5-tiles ${center} {`)).toBeGreaterThan(status.indexOf(`\n${center} {`)); // and comes after it
  });

  it("the sparkline's own goal label is hidden in a tile (the goal line says it); the goal rule stays", () => {
    expect(rule(".v5-tiles .wk-goal-l")).toMatch(/display: none;/);
  });
});

describe("the phone dock: what sits above it uses one token", () => {
  it("--dock-h is the tab's min-height + the dock's padding, gap and safe area; the page, .wk-bar, .ch-foot and .ob-tabcap use it", () => {
    expect(css("app/globals.css")).toMatch(/--dock-h: calc\(var\(--tab-h\) \+ 24px \+ env\(safe-area-inset-bottom\)\);/);
    expect(css("app/ui.css")).toMatch(/\.ui-content \{ padding-bottom: calc\(var\(--dock-h\) \+ 20px\); \}/);
    expect(css("components/week/week.css")).toMatch(/\.wk-bar \{[^}]*bottom: 0;[^}]*padding: var\(--sp-3\) var\(--gutter\) calc\(var\(--dock-h,[^}]*\+ var\(--sp-3\)\);/); // sits on the dock's strip
    expect(css("components/chat/chat.css")).toMatch(/\.ch-foot \{[^}]*bottom: var\(--dock-h,/);
    expect(css("components/onboarding/onboarding.css")).toMatch(/\.ob-tabcap \{[^}]*var\(--dock-h,/);
    expect(css("components/chat/chat.css")).toMatch(/@media \(min-width: 43\.75rem\) \{ \.ch-foot \{ bottom: 0; \} \}/); // from 700 px as before
    expect(css("components/week/week.css")).toMatch(/@media \(min-width: 43\.75rem\) \{ \.wk-bar \{ padding-bottom: var\(--sp-3\); \}/); // from 700 px: no dock, the plain padding
  });
});

describe("Gepland row: the app's sport badge, stair and subline", () => {
  const withOne = (over = {}) => today({ "GET /api/week": json(weekResponse({ acceptedToday: [workout({ id: 82, kind: "BASKETBALL", title: "Basketbal", intensity: "HARD", start: "19:30", minutes: 90, fixed: true, ...over })] })) });

  it("one workout is a badge, '19:30 Basketbal', the stair + intensity word + '90 min · vaste training', and a chevron in one link to Week", async () => {
    serve(withOne());
    const { container } = render(<TodayView />);
    await ready();
    const row = (await waitFor(() => {
      const r = container.querySelector(".v5-plan");
      expect(r).not.toBeNull();
      return r;
    })) as HTMLElement;
    const link = within(row).getByRole("link");
    expect(link).toHaveAttribute("href", "/week");
    expect(link.querySelector(".v5-plan-badge svg")).not.toBeNull();
    expect(link.querySelector(".v5-plan-title")?.textContent).toBe("19:30 Basketbal");
    expect(link.querySelector(".v5-plan-sub b")?.textContent).toBe("Zwaar");
    expect(plain(link.querySelector(".v5-plan-sub")?.textContent)).toBe("Zwaar · 90 min · vaste training");
    expect(link.querySelector(".v5-plan-sub .v3-stair")).toHaveAttribute("data-step", "4");
    expect(link.querySelector(".ui-chev")).not.toBeNull();
  });

  it("two workouts are two rows in the same card, each its own link with its own badge (ADR 0014 S29: one row per session)", async () => {
    serve(today({ "GET /api/week": json(weekResponse({ acceptedToday: [workout({ id: 1, start: "07:00", kind: "STRENGTH" }), workout({ id: 2, start: "19:30", kind: "BASKETBALL" })] })) }));
    const { container } = render(<TodayView />);
    await ready();
    await waitFor(() => expect(container.querySelector(".v5-plan")).not.toBeNull());
    const rows = within(container.querySelector(".v5-plan") as HTMLElement).getAllByRole("link");
    expect(rows).toHaveLength(2);
    expect(rows.map((r) => r.querySelector(".v5-plan-title")?.textContent)).toEqual(["07:00 Kracht bovenlichaam", "19:30 Kracht bovenlichaam"]);
    expect(container.querySelectorAll(".v5-plan-badge")).toHaveLength(2);
  });

  it("the ball icon is for BASKETBALL only; yoga, a run and strength carry the general workout icon (S7)", async () => {
    serve(today({ "GET /api/week": json(weekResponse({ acceptedToday: [workout({ id: 1, start: "07:00", kind: "YOGA" }), workout({ id: 2, start: "12:00", kind: "RUN" }), workout({ id: 3, start: "19:30", kind: "BASKETBALL" })] })) }));
    const { container } = render(<TodayView />);
    await ready();
    await waitFor(() => expect(container.querySelector(".v5-plan")).not.toBeNull());
    const html = (el: Element) => el.querySelector("svg")?.innerHTML;
    const ball = render(<SportIcon />).container;
    const general = render(<WorkoutsIcon />).container;
    expect(html(ball)).not.toBe(html(general));
    const badges = Array.from(container.querySelectorAll(".v5-plan-badge"));
    expect(badges.map(html)).toEqual([html(general), html(general), html(ball)]);
  });

  it("the badge is in the load hue (36 x 36), the intensity word is ink 600 and only the stair takes load", () => {
    const status = css("components/status/status.css");
    expect(status).toMatch(/\.v5-plan-badge \{[^}]*width: calc\(36 \* var\(--gl\)\); height: calc\(36 \* var\(--gl\)\);[^}]*background: var\(--load-tint\); color: var\(--load\);/);
    expect(status).toMatch(/\.v5-plan-sub b \{ font-weight: 600; color: var\(--ink\); \}/);
    expect(status).toMatch(/\.v5-plan-sub \.v3-stair-on \{ fill: var\(--load\); \}/);
    const week = css("components/week/week.css");
    expect(week).toMatch(/\.wk-line b \{ font-weight: 600; color: var\(--ink\); \}/);
    expect(week).toMatch(/\.wk-line \.v3-stair-on \{ fill: var\(--load\); \}/);
  });
});

describe("check-in card without a coach: the app's canAskCoach", () => {
  const coach = (c: { available: boolean; enabled: boolean }) => today({ "GET /api/week": json(weekResponse({ coach: { ...c, providerName: "Google Gemini" } })) });
  const card = async () => {
    render(<TodayView />);
    await ready();
    await screen.findByRole("radiogroup", { name: "Hoe voel je je?" });
  };

  it.each([
    ["coach switched off", { available: true, enabled: false }],
    ["coach not available", { available: false, enabled: true }],
  ])("%s: the five words stand there and there is no 'Vertel het de coach' link (and no Primary)", async (_n, c) => {
    serve(coach(c));
    await card();
    await waitFor(() => expect(screen.queryByRole("link", { name: "Vertel het de coach" })).toBeNull());
    expect(screen.getAllByRole("radio").length).toBeGreaterThanOrEqual(5);
    expect(screen.queryByRole("button", { name: "Zelf invullen" })).toBeNull();
    expect(document.querySelector(".v4-check .ui-btn, .v4-check .ui-btn2")).toBeNull();
  });

  it("coach on: 'Vertel het de coach' is a quiet link in the title row, never a button", async () => {
    serve(coach({ available: true, enabled: true }));
    render(<TodayView />);
    await ready();
    const ask = await screen.findByRole("link", { name: "Vertel het de coach" });
    expect(ask.className).toMatch(/v5-feel-coach/);
    expect(ask.className).not.toMatch(/ui-btn/);
    expect(screen.queryByRole("button", { name: "Vertel het de coach" })).toBeNull();
  });
});

describe("phone header: one line, the buttons at its right end", () => {
  it("steps the line down one type role and tightens the gaps below 700 px; the wrap rules stay for narrower phones", () => {
    const status = css("components/status/status.css");
    const phone = /@media \(max-width: 43\.749rem\) \{\s*\.v3-top \.v3-date \{([^}]*)\}\s*\.v3-top \.v4-sync \{([^}]*)\}\s*\.v3-top \.v4-date \{([^}]*)\}[^\n]*\n\s*\.v3-top \.ui-actions \{([^}]*)\}/.exec(status);
    expect(phone).not.toBeNull();
    expect(phone?.[1]).toMatch(/font-size: var\(--fs-foot\); --date-gap: 0\.85em;/); // the column gap and the separator box read the same variable
    expect(phone?.[2]).toMatch(/font-size: inherit;/);
    expect(phone?.[3]).toMatch(/white-space: nowrap;/); // the date never breaks mid-unit
    expect(status).toMatch(/\.v3-date \{[^}]*flex-wrap: wrap;/); // a narrower phone still wraps the second unit whole
    expect(status).toMatch(/\.v4-sync \{[^}]*min-height: var\(--tap-min\)/); // the whole sync control stays a 44 px target
  });
});

describe("Reageer: an accent-text link with its chevron", () => {
  it("is named 'Reageer', shows '›' (hidden from speech) and is drawn in accent-text", () => {
    render(<CoachNoteCard text="Rustig aan vandaag." />);
    const link = screen.getByRole("link", { name: "Reageer" });
    expect(link.textContent).toBe("Reageer ›");
    expect(link.querySelector("[aria-hidden='true']")?.textContent).toBe(" ›");
    expect(css("components/status/coach-note.css")).toMatch(/\.cn-reply \{[^}]*color: var\(--accent-text\);/);
  });
});

describe("wide domain pages: the switcher sits next to the back chevron, not centred", () => {
  it("from 900 px the switcher has no auto margin", () => {
    const status = css("components/status/status.css");
    const wide = /@media \(min-width: 900px\) \{\s*\.v4-verloop \{[\s\S]*?\n\}/.exec(status)?.[0] ?? "";
    expect(wide).toMatch(/\.v4-switcher \{ margin: 0; justify-content: flex-start; \}/);
    expect(wide).not.toMatch(/margin: 0 auto/);
  });
});
