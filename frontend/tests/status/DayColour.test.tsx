// v5 §4 / §5 (docs/design/v5/system.md): the Today hero carries the day colour (data-day from the call's stair step, absent =
// neutral), nothing outside the hero reads a `--day-*` role, and Eten / Gewicht are domain rows with their shape.
import { readdirSync, readFileSync } from "node:fs";
import { join, relative } from "node:path";
import { render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { TodayView } from "@/components/status/TodayView";
import type { Status } from "@/lib/api";
import { dayState } from "@/lib/dayColour";
import { setActiveLang } from "@/lib/i18n";
import * as s from "../fixtures/status";
import { json, nextWeek, serve, weekResponse, weight, type Routes } from "../week/fixtures";
import { day } from "../food/fixtures";

vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), push: vi.fn() }),
  usePathname: () => "/",
  useSearchParams: () => new URLSearchParams(),
}));

beforeEach(() => setActiveLang("nl"));
afterEach(() => vi.useRealTimers());

const today = (status: Status, extra: Routes = {}): Routes => ({
  "GET /api/status": json(status),
  "GET /api/home": json(s.homeFor(status)),
  "GET /api/week": json(weekResponse()),
  "GET /api/week?week=2026-W50": json(nextWeek()),
  "GET /api/food": json(day()),
  "GET /api/weight": json(weight()),
  ...extra,
});
const hero = async (status: Status): Promise<HTMLElement> => {
  serve(today(status));
  const { container } = render(<TodayView />);
  await screen.findByRole("heading", { level: 1 });
  return container.querySelector(".v3-verdict") as HTMLElement;
};

/** The call with no level: the server could not decide (INSUFFICIENT_DATA), so there is no stair step either. */
const noCall: Status = {
  ...s.morning,
  verdict: { ...s.morning.verdict, step: null, call: { ...s.morning.verdict.call, status: "INSUFFICIENT_DATA", level: null, reasons: [] } },
};

describe("dayState: the stair step -> the hero's day state (v5 §4)", () => {
  it.each([
    [1, "rust"],
    [2, "rustig"],
    [3, "gewoon"],
    [4, "goed"],
  ] as const)("step %i is %s", (step, state) => {
    expect(dayState(step)).toBe(state);
  });

  it.each([[null], [undefined], [0], [5], [-1], [2.5]])("%s is no day state (the hero stays neutral)", (step) => {
    expect(dayState(step as number | null | undefined)).toBeNull();
  });
});

describe("the Today hero's data-day (the readiness call as the stair shows it)", () => {
  it.each([
    ["Rustdag (REST, step 1)", s.restDay, "rust"],
    ["Rustige dag (EASY, step 2)", s.morning, "rustig"],
    ["Gewone dag (NORMAL, step 3)", s.behindNormal, "gewoon"],
    ["Goed om te gaan (GO, step 4)", s.goodDay, "goed"],
  ] as const)("%s", async (_name, status, state) => {
    const h = await hero(status);
    expect(h).toHaveAttribute("data-day", state);
    // the word and the stair step travel with the colour (three carriers, v5 §4)
    expect(h.querySelector(".v3-stair")).toHaveAttribute("data-step", String(status.verdict.step));
  });

  it.each([
    ["the night is still pending (advice follows)", s.nightPending],
    ["the call has no level (INSUFFICIENT_DATA)", noCall],
    ["the verdict is still learning", s.learning],
  ] as const)("stays neutral, with no data-day, when %s", async (_name, status) => {
    const h = await hero(status);
    expect(h).not.toBeNull();
    expect(h).not.toHaveAttribute("data-day");
    expect(h.querySelector(".v3-stair")).toHaveAttribute("data-step", "0");
  });
});

describe("the hero is the only place that reads the day colour", () => {
  const frontend = join(__dirname, "../..");
  const files = (dir: string, exts: string[]): string[] =>
    readdirSync(dir, { withFileTypes: true }).flatMap((e) => {
      const p = join(dir, e.name);
      return e.isDirectory() ? files(p, exts) : exts.some((x) => e.name.endsWith(x)) ? [p] : [];
    });
  const roots = ["app", "components", "lib"].map((d) => join(frontend, d));
  const css = roots.flatMap((r) => files(r, [".css"]));
  const code = roots.flatMap((r) => files(r, [".ts", ".tsx"]));
  const rel = (p: string) => relative(frontend, p);

  it("reads at least the stylesheets and sources it guards", () => {
    expect(css.length).toBeGreaterThan(30);
    expect(code.length).toBeGreaterThan(100);
  });

  it("no stylesheet but globals.css (the tokens) and status.css (the hero) mentions a --day- property", () => {
    for (const p of css) {
      if (["app/globals.css", "components/status/status.css"].includes(rel(p))) continue;
      expect(readFileSync(p, "utf8"), rel(p)).not.toMatch(/--day-/);
    }
  });

  it("in status.css every rule that reads or sets a --day- property is scoped to the hero (.v3-verdict)", () => {
    const text = readFileSync(join(frontend, "components/status/status.css"), "utf8").replace(/\/\*[\s\S]*?\*\//g, "");
    const rules = [...text.matchAll(/([^{}]+)\{([^{}]*)\}/g)].map((m) => [m[1].trim(), m[2]] as const);
    const mentioning = rules.filter(([, body]) => /--day-/.test(body));
    expect(mentioning.length).toBeGreaterThanOrEqual(5);
    for (const [selector] of mentioning) {
      for (const one of selector.split(",").map((x) => x.trim())) expect(one, selector).toMatch(/^\.v3-verdict\b/);
    }
  });

  it("no component or lib file other than the hero and the mapping writes data-day or a --day- property", () => {
    const allowed = ["components/status/VerdictHeader.tsx", "lib/dayColour.ts"];
    for (const p of code) {
      if (allowed.includes(rel(p))) continue;
      expect(readFileSync(p, "utf8"), rel(p)).not.toMatch(/data-day(?![\w-])|--day-/);
    }
  });

  it("the day tokens are never read by an element outside the hero (rendered Today: only .v3-verdict has data-day)", async () => {
    const h = await hero(s.goodDay);
    const page = h.closest("main") as HTMLElement;
    expect(Array.from(page.querySelectorAll("[data-day]"))).toEqual([h]);
  });
});

describe("the no-call hero is the same panel, neutral (v5 §4)", () => {
  const text = readFileSync(join(__dirname, "../../components/status/status.css"), "utf8").replace(/\/\*[\s\S]*?\*\//g, "");
  const rules = [...text.matchAll(/([^{}]+)\{([^{}]*)\}/g)].map((m) => [m[1].trim(), m[2]] as const);

  it("the base .v3-verdict rule owns the size (padding, radius) and defaults to a surface fill in ink", () => {
    const base = rules.find(([sel]) => sel === ".v3-verdict")?.[1] ?? "";
    expect(base).toMatch(/--day-fill: var\(--surface\)/);
    expect(base).toMatch(/--day-ink: var\(--ink\)/);
    expect(base).toMatch(/padding: 6px 14px 16px/);
    expect(base).toMatch(/border-radius: 24px/);
  });

  it("no [data-day] rule changes padding, margin or radius: the four states only recolour", () => {
    const states = rules.filter(([sel]) => /^\.v3-verdict\[data-day=/.test(sel));
    expect(states).toHaveLength(4);
    for (const [sel, body] of states) expect(body, sel).not.toMatch(/padding|margin|radius|min-height|height/);
  });
});

describe("Body Battery training blocks are tinted (v5 §4)", () => {
  const text = readFileSync(join(__dirname, "../../components/status/status.css"), "utf8").replace(/\/\*[\s\S]*?\*\//g, "");
  it("v3-sess fills with the metric tint (bb-tint via .m-bb), never a bare surface2", () => {
    const withSess = [...text.matchAll(/([^{}]+)\{([^{}]*)\}/g)].filter(([, sel]) => /v3-sess/.test(sel));
    expect(withSess.length).toBeGreaterThan(0);
    for (const [, sel, body] of withSess) expect(body, sel).toMatch(/fill: var\(--mt, var\(--surface2\)\)/);
    expect(readFileSync(join(__dirname, "../../app/ui.css"), "utf8")).toMatch(/\.m-bb \{ --m: var\(--bb\); --mt: var\(--bb-tint\); \}/);
  });
});

describe("chart explanations do not call a tinted band grey (v5 §4)", () => {
  it("the metric charts' see-sentences name the colour; only the neutral Verloop band may stay grey, in both languages", async () => {
    const lib = join(__dirname, "../../lib/i18n");
    for (const lang of ["nl", "en"]) {
      const hits = readdirSync(join(lib, lang))
        .filter((f) => f.endsWith(".ts"))
        .flatMap((f) => readFileSync(join(lib, lang, f), "utf8").split("\n").filter((l) => /grij|\bgre?[ay]\b/i.test(l)).map((l) => `${f}: ${l.trim().slice(0, 40)}`));
      // the one neutral one: the Verloop "usually over" band (no metric colour)
      expect(hits, lang).toHaveLength(1);
      expect(hits[0], lang).toMatch(/^status\.ts: see: "(De dikke lijn|The thick line)/);
    }
  });
});

describe("domain rows: Eten and Gewicht carry their own shape and tint class (v5 §5)", () => {
  it("draws the hexagon for Eten and the down-triangle for Gewicht, in rows marked data-domain, outside the hero's colour", async () => {
    serve(today(s.morning));
    const { container } = render(<TodayView />);
    await screen.findByRole("heading", { level: 1 });
    const rows = () => Array.from(container.querySelectorAll<HTMLElement>(".v5-tiles .v3-fit[data-domain]"));
    await waitFor(() => expect(rows().map((r) => r.getAttribute("data-domain"))).toEqual(["food", "weight"]));
    const [food, kg] = rows();
    expect(food).toHaveClass("m-food");
    expect(food.querySelector("dt .mk")).toHaveClass("hx");
    expect(food.querySelector("dt")?.textContent).toBe("Eten"); // the mark is decorative, the word is the name
    expect(kg).toHaveClass("m-weight");
    expect(kg.querySelector("dt .mk")).toHaveClass("dn");
    expect(kg.querySelector("dt")?.textContent).toBe("Gewicht");
    // the plain rows stay plain
    for (const r of container.querySelectorAll<HTMLElement>(".v5-plan .v3-fit:not([data-domain]), .v5-why .v3-fit")) expect(r.querySelector("dt .mk")).toBeNull();
  });
});
