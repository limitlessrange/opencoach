import { readdirSync, readFileSync } from "node:fs";
import { join, relative } from "node:path";
import { describe, expect, it } from "vitest";

/**
 * #320 (owner, 2026-12-24): icons, arrows, switches and marks grow with the browser's text, half as fast as the words (1.5 times at 200 %). Their
 * sizes are `calc(N * var(--gl))`; a new sign in plain px stays small beside a big word, so this test names it.
 */
const root = join(__dirname, "..");
const cssFiles = (dir: string): string[] =>
  readdirSync(dir, { withFileTypes: true }).flatMap((e) => (e.isDirectory() ? cssFiles(join(dir, e.name)) : e.name.endsWith(".css") ? [join(dir, e.name)] : []));

const SIGN = /(svg|chev|icon|-ic|-ico|\.sev|\.mk|glyph|tick|switch|spin|badge|check|knob|stair|swatch|radio)/;
/** A checkbox's own `input`, and a caret drawn as a turned corner (`summary::after`), whatever the row is called. */
const CHECKBOX = /-check input$/;
const CARET = /border-width: 0 \S+[\s\S]*rotate\(45deg\)/;

/** Drawings and boxes that a sign's name happens to match: `file :: selector`, each with its reason. */
const FIXED: Record<string, string> = {
  "components/week/week.css :: .wk-mini svg": "a mini chart: its px are data",
  "components/energy/day.css :: .ed-limitkey svg": "the key of the day chart draws the chart's own line",
  "components/energy/day.css :: .ed-marker svg": "a marker in the day chart, placed on its px scale",
  "components/energy/day.css :: .ed-qdot svg": "the dot of a question in the day chart, placed on the same px scale (24 px, ADR 0034 section 20.14)",
  "components/onboarding/strip.css :: .ob-ticks": "the height of a week strip across the whole width",
  "components/route/route.css :: .rl-swatch-line": "the key of the route map draws the map's own line",
  'components/route/route.css :: .rl-swatch-line[data-tone="5"]': "the key of the route map draws the map's own line",
};

describe("the size of the signs (#320)", () => {
  it("one sign px is 1 px at 16 px text and 1.5 px at 32 px text", () => {
    const [, px, rem] = /--gl: calc\(([\d.]+)px \+ ([\d.]+)rem\);/.exec(readFileSync(join(root, "app/globals.css"), "utf8")) ?? [];
    const at = (text: number) => Number(px) + Number(rem) * text;
    expect(at(16)).toBe(1);
    expect(at(32)).toBe(1.5);
  });

  it("no icon, arrow, switch or mark has a size in plain px", () => {
    const found: string[] = [];
    for (const file of [...cssFiles(join(root, "app")), ...cssFiles(join(root, "components"))]) {
      const css = readFileSync(file, "utf8").replace(/\/\*[\s\S]*?\*\//g, "");
      for (const [, selector, body] of css.matchAll(/([^{};]+)\{([^{}]*)\}/g)) {
        const own = selector.trim().split(",").filter((s) => SIGN.test(s.trim().split(/[\s>+~]+/).pop() ?? "") || CHECKBOX.test(s.trim()) || CARET.test(body));
        // a sign is as wide as it is high in px, or nearly: a hairline (1 px) and a bar's height are not signs
        const width = /(?:^|[;\s])width: (\d+)px/.exec(body)?.[1];
        const height = /(?:^|[;\s])height: (\d+)px/.exec(body)?.[1];
        const sized = [width, height].some((v) => v !== undefined && Number(v) > 3);
        if (own.length > 0 && sized) found.push(`${relative(root, file)} :: ${selector.trim().replace(/\s+/g, " ")}`);
      }
    }
    expect(found.filter((f) => !(f in FIXED))).toEqual([]);
    expect(Object.keys(FIXED).filter((f) => !found.includes(f))).toEqual([]);
  });

  it("a sign that is centred by hand hangs on its grown size, not on half of the old one", () => {
    const found = [...cssFiles(join(root, "app")), ...cssFiles(join(root, "components"))].filter((f) => /(?:top|left): calc\(50% - \d+px\)/.test(readFileSync(f, "utf8")));
    expect(found.map((f) => relative(root, f))).toEqual([]);
  });

  it("a marker in a plot keeps the plot's px", () => {
    expect(readFileSync(join(root, "components/v2/v2.css"), "utf8")).toMatch(/\.v2-mini-today \{ --gl: 1px;/);
  });

  it("just under the sidebar's step the page stands in the middle, as the tab bar does", () => {
    const ui = readFileSync(join(root, "app/ui.css"), "utf8");
    expect(ui).toMatch(/@media \(max-width: 43\.749rem\) \{[^@]*\n {2}\.ui-content \{ max-width: 1240px; margin-inline: auto; \}/);
    // Instellingen's narrow column and the draft week's fixed bar go along with it
    const step = "@media (min-width: 1240px) and (max-width: 43.749rem)";
    expect(ui).toContain(`${step} { .ui-main.fn-hidden { max-width: none; } }`);
    expect(readFileSync(join(root, "app/settings/settings.css"), "utf8")).toContain(`${step} { .ui-main.st-main { max-width: none; } }`);
    expect(readFileSync(join(root, "components/week/week.css"), "utf8")).toContain(
      "@media (max-width: 43.749rem) { .wk-bar > .wk-barrow, .wk-bar > .wk-confirm { max-width: calc(1240px - 2 * var(--gutter)); margin-inline: auto; } }",
    );
  });
});
