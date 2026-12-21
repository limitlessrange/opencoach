// ADR 0034 D1 / design G3-G5: large text only works when nothing is a fixed pixel size. Line heights are unitless ratios
// (they grow with the font), tap targets use var(--tap-min) (44 px, 56 px under large text), chart labels --fs-chart.
// This reads every stylesheet of the app and fails on a fixed px line-height or a fixed 44/48 px tap size.
import { readdirSync, readFileSync, statSync } from "node:fs";
import { join, relative } from "node:path";
import { describe, expect, it } from "vitest";

const root = join(__dirname, "..");

function cssFiles(dir: string): string[] {
  return readdirSync(dir).flatMap((name) => {
    const p = join(dir, name);
    if (statSync(p).isDirectory()) return cssFiles(p);
    return name.endsWith(".css") ? [p] : [];
  });
}

const files = [...cssFiles(join(root, "app")), ...cssFiles(join(root, "components"))];

/** Declarations that may stay fixed: `file :: the line's selector start`, each with its reason. */
const ALLOW: Record<string, string> = {
  "components/notify/notify.css :: .nf-switch": "the switch's drawn size (48 x 28), not its row: the row (.nf-toggle) carries the tap size",
  "components/coach/coach.css :: .wh-thumb": "a 72 x 48 picture thumbnail, not a control",
  "components/food/food.css :: .fd-skel-door": "a loading placeholder shaped like the door; it is not tappable",
  "components/food/food.css :: .fd-skel-row": "a loading placeholder shaped like a row; it is not tappable",
  "components/settings/coach-settings.css :: .cs-skel-track": "a loading placeholder; it is not tappable",
  "components/settings/functions.css :: .fn-skel-coach": "a loading placeholder; it is not tappable",
  "components/v2/v2.css :: .v2-mini": "the height of a mini chart (a drawing, not a control)",
  "components/status/status.css :: .v3-ok": "a 20 px circle holding a 12 px check glyph: the glyph is sized to its fixed circle",
};

/** Rules whose px min-height stays below 56: not controls (text rows, headers, drawings), each with its reason. */
const SMALL_REASONS: Record<string, string> = {
  "app/ui.css :: .ui-brand": "the wide sidebar's wordmark, not a control",
  "components/status/status.css :: .v3-top": "the top line row (freshness text); its controls carry their own tap size",
  "components/status/status.css :: .v4-sec": "a section label; the link inside carries min-height var(--tap-min)",
  "components/status/status.css :: .v3-eyebrow": "an eyebrow text row; the controls inside carry their own tap size",
  "components/status/status.css :: .v4-saved": "a status line, not a control",
  "components/status/status.css :: .v4-navbar": "a header row; the back button inside is var(--tap-min)",
  "components/week/week.css :: .wk-weigh": "a text line of weigh-in info, not a control",
  "components/v2/v2.css :: .v2-wscale span": "scale labels of a drawing, not controls",
  "components/v2/v2.css :: .v2-xc-state": "an empty-state box, not a control",
  "components/nogarmin/nogarmin.css :: .ng-result": "a result text line, not a control",
};
const SMALL_OK = Object.keys(SMALL_REASONS);

function offences(pattern: RegExp): string[] {
  const out: string[] = [];
  for (const file of files) {
    const rel = relative(root, file);
    readFileSync(file, "utf8")
      .split("\n")
      .forEach((line, i) => {
        if (!pattern.test(line)) return;
        const selector = line.trim().split("{")[0].trim();
        if (Object.keys(ALLOW).some((key) => key === `${rel} :: ${selector}`)) return;
        out.push(`${rel}:${i + 1} ${line.trim().slice(0, 100)}`);
      });
  }
  return out;
}

describe("large text: no fixed pixel sizes in the stylesheets", () => {
  it("scans the stylesheets (a guard that reads nothing guards nothing)", () => {
    expect(files.length).toBeGreaterThan(30);
  });

  it("no fixed px line-height: use a unitless ratio", () => {
    expect(offences(/line-height:\s*[0-9.]+px/)).toEqual([]);
  });

  it("no fixed 44/48 px min-height, min-width, width or height on a tap target: use var(--tap-min)", () => {
    expect(offences(/(?:^|[\s;{])(?:min-height|min-width|height|width):\s*(?:44|48)px/)).toEqual([]);
  });

  it("no px min-height below the 56 px large-text target on an interactive rule: max(<n>px, var(--tap-min))", () => {
    const found: string[] = [];
    for (const file of files) {
      const rel = relative(root, file);
      const text = readFileSync(file, "utf8").replace(/\/\*[\s\S]*?\*\//g, "");
      for (const m of text.matchAll(/([^{}]+)\{([^{}]*)\}/g)) {
        const selector = m[1].trim().replace(/\s+/g, " ");
        const body = m[2].replace(/max\([^)]*\)/g, "");
        const low = [...body.matchAll(/min-height:\s*(\d+)px/g)].filter((x) => Number(x[1]) < 56);
        if (low.length === 0) continue;
        if (SMALL_OK.some((s) => `${rel} :: ${selector}`.startsWith(s))) continue;
        found.push(`${rel} :: ${selector} (${low.map((x) => x[1]).join(",")}px)`);
      }
    }
    expect(found).toEqual([]);
  });

  it("every SMALL_OK entry still names a real rule (no stale reasons)", () => {
    const text = (rel: string) => readFileSync(join(root, rel), "utf8");
    for (const key of Object.keys(SMALL_REASONS)) {
      const [file, selector] = key.split(" :: ");
      expect(text(file).includes(selector), key).toBe(true);
    }
  });

  it("chart labels and the sport line use the type tokens, not a fixed font size", () => {
    expect(offences(/font-size:\s*(?:11|12)px/)).toEqual([]);
  });

  it("every allowlist entry still matches a real line (no stale reasons)", () => {
    for (const key of Object.keys(ALLOW)) {
      const [file, selector] = key.split(" :: ");
      const text = readFileSync(join(root, file), "utf8");
      expect(text.split("\n").some((l) => l.trim().startsWith(selector)), key).toBe(true);
    }
  });
});
