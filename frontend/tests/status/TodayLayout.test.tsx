// V5-2 (docs/design/v5/system.md §13, §14; ADR 0024 §4.5 "Amendment V5-2"): the Vandaag layout. One flat stack in phone
// order below the wide breakpoint, two column containers above it (the DOM is the visual order in both), "Vraag je coach" as the
// last row of the Even checken card in every state of it, the Primary hugging its label. jsdom does no layout, so the CSS is
// pinned by its rules.
import { act, render, screen, within } from "@testing-library/react";
import { readFileSync } from "node:fs";
import { join } from "node:path";
import { afterEach, describe, expect, it, vi } from "vitest";
import { TodayView } from "@/components/status/TodayView";
import { WIDE_QUERY } from "@/components/status/useWide";
import type { Home, Status } from "@/lib/api";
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

describe("Vandaag layout: 'Vraag je coach' is the last row of the Even checken card in every state", () => {
  const link = (card: Element | null) => within(card as HTMLElement).getByRole("link", { name: "Vraag je coach" });

  it("open question, compact: after the actions", async () => {
    serve();
    const { container } = await open();
    const card = container.querySelector(".v4-check") as HTMLElement;
    expect(card.lastElementChild).toBe(link(card));
    expect(card.querySelector(".v4-check-ask")?.nextElementSibling).toBe(link(card));
  });

  it("the row carries the coach (speech bubble) icon, never a sparkle", async () => {
    serve();
    const { container } = await open();
    const icon = container.querySelector(".v4-check .v5-ask svg.v5-ask-ic") as SVGElement;
    expect(icon).not.toBeNull();
    expect(icon.getAttribute("viewBox")).toBe("0 0 24 24");
    expect(icon.innerHTML).toContain("M5 5.5h14"); // CoachIcon's bubble outline
    expect(icon.getAttribute("fill")).toBe("none"); // the sparkle was a filled glyph
  });

  it("answered (Meegenomen · Wijzig): below the answered line", async () => {
    serve(f.evening);
    const { container } = await open();
    const card = container.querySelector(".v4-check") as HTMLElement;
    expect(card).toHaveTextContent(/Meegenomen/);
    expect(card.lastElementChild).toBe(link(card));
  });

  it("nothing of the check-in to show: a one-row card that is still the home of the row", async () => {
    const s: Status = { ...f.morning, verdict: { ...f.morning.verdict, checkin: { ...f.morning.verdict.checkin, done: true, energy: null, spotAnswers: [] } } };
    const home = f.homeFor(s);
    serve(s, { ...home, body: { ...home.body, followUps: [] } });
    const { container } = await open();
    const card = container.querySelector(".v4-check") as HTMLElement;
    expect(card).not.toBeNull();
    expect(card.children).toHaveLength(1);
    expect(link(card)).toHaveAttribute("href", "/coach?focus=composer");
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
  const rule = (sel: string) => css.match(new RegExp(`(?:^|\\})\\s*${sel.replace(/[.[\]]/g, "\\$&")}\\s*\\{([^}]*)\\}`))?.[1] ?? "";

  it("the Primary hugs its label at every width: auto width, never the full-width bar of ui.css", () => {
    const primary = rule(".v4-check-ask .ui-btn");
    expect(primary).toMatch(/width: auto;/);
    expect(primary).toMatch(/flex: none;/);
    // no rule for the check card's actions stretches it again (any width, any breakpoint)
    for (const m of css.matchAll(/([^{}]*\.v4-check-ask[^{}]*)\{([^}]*)\}/g)) expect(m[2], m[1]).not.toMatch(/width: 100%|align-items: stretch|flex-direction: column/);
    expect(rule(".v4-check-ask")).toMatch(/display: flex;/);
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
    expect(css).toMatch(/@container v5tiles \(max-width: 319px\) \{[^}]*grid-column: 1 \/ -1;/);
  });

  it("card rows are centred and inset (plan, Je lijf), the ask row divider is the card's own width", () => {
    expect(rule(".v5-plan")).toMatch(/padding: 0 16px;/);
    expect(rule(".v5-plan .v3-fit-link")).toMatch(/align-items: center;/);
    expect(rule(".v5-plan .v3-fit-link")).toMatch(/min-height: max\(52px, var\(--tap-min\)\);/);
    expect(rule(".v4-spots-out .v3-spot, .v4-spots-out .v3-more, .v4-spots-out .v3-newspot")).toMatch(/padding: 8px 0;/);
    expect(rule(".v5-ask")).toMatch(/margin: 8px 0 -10px;/);
    expect(rule(".v5-ask")).toMatch(/padding: 0;/);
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
