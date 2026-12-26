import { readFileSync } from "node:fs";
import { join } from "node:path";
import { describe, expect, it } from "vitest";

const css = readFileSync(join(__dirname, "../app/globals.css"), "utf8");
const settingsCss = readFileSync(join(__dirname, "../app/settings/settings.css"), "utf8");
const uiCss = readFileSync(join(__dirname, "../app/ui.css"), "utf8");

// jsdom does no layout, so overflow can't be measured here. This guards the one rule that prevents it; the real
// check is a 360 px browser run (document.documentElement.scrollWidth === innerWidth on /settings).
describe("page layout CSS", () => {
  it(".page uses a minmax(0, 1fr) column so wide tables scroll inside .tableWrap instead of widening the page", () => {
    const page = /\n\.page\s*\{([^}]*)\}/.exec(css)?.[1] ?? "";
    expect(page).toMatch(/grid-template-columns:\s*minmax\(0,\s*1fr\)/);
    expect(/\.tableWrap\s*\{[^}]*overflow-x:\s*auto/.test(settingsCss)).toBe(true);
  });

  it("/settings keeps its tables in the scroll wrapper inside one disclosure and never widens the page", () => {
    expect(settingsCss).toMatch(/\.settingsData\s*\{\s*min-width:\s*0/);
    expect(settingsCss).toMatch(/\.settingsTables\s*\{[^}]*min-width:\s*0/);
  });
});

// #216: at 200 % text a 228 px column cut "OpenCoach" and "Instellingen". The column grows with the text, and what stands beside it follows.
describe("the sidebar's column", () => {
  const weekCss = readFileSync(join(__dirname, "../components/week/week.css"), "utf8");
  it("is 228 px at the default size, grows with the text, and the week's bar starts where it ends", () => {
    const [, px, sign, rem] = /--rail: calc\((\d+)px \+ (\d+) \* var\(--gl\) \+ (\d+)rem\)/.exec(css) ?? [];
    expect(Number(px) + Number(sign) + Number(rem) * 16).toBe(228); // --gl is 1 px at the default size (signSize.test.ts)
    expect(uiCss).toMatch(/\.ui-shell \{ display: grid; grid-template-columns: var\(--rail\) minmax\(0, 1fr\); \}/);
    expect(weekCss).toMatch(/\.wk-bar \{ left: var\(--rail\); \}/);
  });
});

const dayCss = readFileSync(join(__dirname, "../components/dashboard/day.css"), "utf8");
const metricsCss = readFileSync(join(__dirname, "../components/dashboard/metrics.css"), "utf8");

// v2 §2/§6: one column on a phone; single screens put the answer left and the evidence right from 1100 px, and the
// phone order is restored by `order` while the columns dissolve (reflow, never reorder within a column).
describe("page layout (v2 system.md §2, §6)", () => {
  it("dissolves the two columns below 1100 px and grids them from there", () => {
    expect(uiCss).toMatch(/\.ui-cols > \.ui-col \{ display: contents; \}/);
    const wide = /@media \(min-width: 1100px\)\s*\{([\s\S]*?)\n\}/.exec(uiCss)?.[1] ?? "";
    expect(wide).toMatch(/\.ui-cols \{[^}]*grid-template-columns: minmax\(0, 1fr\) minmax\(0, 1fr\)/);
    expect(wide).toMatch(/\.ui-cols\.ui-wide-l \{[^}]*minmax\(0, 1\.15fr\)/);
  });

  it("groups content in panels (14 px radius, no shadow) under quiet section labels, rows split by hairlines", () => {
    expect(uiCss).toMatch(/\.ui-panel \{[^}]*background: var\(--surface\);[^}]*border-radius: var\(--r-panel\)/);
    expect(/\.ui-panel \{([^}]*)\}/.exec(uiCss)?.[1]).not.toMatch(/box-shadow/);
    expect(uiCss).toMatch(/\.ui-list > li \+ li \{ border-top: 1px solid var\(--hair\); \}/);
    expect(uiCss).toMatch(/\.ui-sec-h h2 \{[^}]*font-size: var\(--fs-subhead\);[^}]*color: var\(--ink2\)/);
  });
});

describe("dashboard CSS vocabulary", () => {
  it("styles the drawings of the metric rows and the date controls", () => {
    for (const sel of [".spark", ".sparkPartial", ".stackSeg[data-rank", ".mrow-value"]) expect(metricsCss, sel).toContain(sel);
    expect(dayCss).toContain(".dayStep");
    expect(css).not.toMatch(/\.factor-(SLEEP|HRV|RESTING_HR|BODY_BATTERY|LOAD)|\.contribSegment|\.tileSeg|\.tone-(good|warn|bad)/);
  });

  it("gives the date controls a 44 x 44 px target", () => {
    const step = /\.dayStep\s*\{([^}]*)\}/.exec(dayCss)?.[1] ?? "";
    expect(step).toMatch(/width:\s*var\(--tap-min\)/); // 44 px, 56 px under large text
    expect(step).toMatch(/height:\s*var\(--tap-min\)/);
  });

  it("has no uppercase micro-labels anywhere (dashboard, settings, shared ui)", () => {
    for (const sheet of [css, settingsCss, uiCss, dayCss, metricsCss]) {
      expect(sheet).not.toMatch(/text-transform:\s*uppercase/);
      expect(sheet).not.toMatch(/letter-spacing/);
    }
  });

  it("no longer carries the legacy card, pill, notice or callout rules", () => {
    expect(css).not.toMatch(/\n\.(card|badge|badges|callout|notice|keyForm|hint|brand)\b[^{]*\{/);
    expect(css).not.toMatch(/--(muted|good-bg|bad-bg|warn-bg|accent-strong):/);
  });
});

describe("motion", () => {
  it("has a prefers-reduced-motion rule that zeroes the motion token", () => {
    const block = /@media \(prefers-reduced-motion: reduce\)\s*\{([\s\S]*?\n\})/.exec(css)?.[1] ?? "";
    expect(block).toMatch(/--motion:\s*0ms/);
    expect(block).toMatch(/scroll-behavior:\s*auto/);
  });
});

describe("wide screens", () => {
  it("scales the root size from 100 % to a 125 % cap from 120rem only", () => {
    const wide = /@media \(min-width: 120rem\)\s*\{([\s\S]*?)\n\}/.exec(css)?.[1] ?? "";
    expect(wide).toMatch(/html\s*\{[^}]*font-size:\s*clamp\(100%,[^)]*vw,\s*125%\)/);
    expect(css.replace(/@media \(min-width: 120rem\)\s*\{[\s\S]*?\n\}/g, "")).not.toMatch(/\nhtml\s*\{[^}]*font-size/);
  });
});

// v4 D20/D22 + V5-2: one nav per breakpoint; a floating stadium dock below 700 px, the 220 px floating sidebar from 700 px.
describe("shared shell (app/ui.css)", () => {
  const rule = (selector: string) => new RegExp(`\\n${selector.replace(/[.[\]]/g, "\\$&")}\\s*\\{([^}]*)\\}`).exec(uiCss)?.[1] ?? "";

  it("floats the phone tab bar as a stadium dock: inset from the edges, above the safe-area bottom, a hair ring, no glow", () => {
    expect(rule(".ui-nav")).toMatch(/position: fixed/);
    expect(rule(".ui-nav")).toMatch(/env\(safe-area-inset-bottom\)/);
    const dock = /\n  \.ui-nav \{([^}]*)\}/.exec(uiCss)?.[1] ?? "";
    expect(dock).toMatch(/inset: auto 12px calc\(8px \+ env\(safe-area-inset-bottom\)\) 12px;/); // inset from the edges, above the safe area
    expect(dock).toMatch(/border-radius: 999px;/); // the full pill
    expect(dock).toMatch(/box-shadow: 0 0 0 1px var\(--hair\);/); // a ring, not a shadow
    expect(dock).not.toMatch(/blur|gradient|rgba/);
    expect(uiCss).toMatch(/\n  \.ui-tabs a \{ border-radius: 999px; \}/); // every item is a stadium, so the selected one is the volt pill
    expect(uiCss).toMatch(/\n  \.ui-content \{ padding-bottom: calc\(var\(--dock-h\) \+ 20px\); \}/); // room above the dock
    expect(rule(".ui-tabs")).not.toMatch(/box-shadow|border-radius/);
    expect(uiCss).toMatch(/\.ui-tabs a\[aria-current\] \{[^}]*background: var\(--accent\); color: var\(--on-accent\);[^}]*font-weight: 640/); // v5 §2.7: the selected tab is the accent fill
    expect(rule(".ui-tabs a")).toMatch(/min-height: var\(--tab-h\)/);
    expect(css).toMatch(/--tab-h: max\(52px, var\(--tap-min\), calc\(10px \+ 24 \* var\(--gl\) \+ 1\.1 \* min\(var\(--fs-tab\), 4\.75vw\)\)\);/); // #314: the icon and a much bigger word fit in the pill
    expect(rule(".ui-tabs a")).toMatch(/font-size: var\(--fs-tab\)/); // 11 px, 16 px with large text (ADR 0034 section 1.5)
    expect(css).toMatch(/--fs-tab: 0\.6875rem;/);
  });

  it("turns the same nav into the floating 220 px sidebar from 700 px with a wordmark, and hides the corner Settings button there", () => {
    const side = /@media \(min-width: 43\.75rem\)\s*\{([\s\S]*?)\n\}/.exec(uiCss)?.[1] ?? "";
    expect(side).toMatch(/\.ui-shell \{[^}]*grid-template-columns: var\(--rail\)/);
    expect(side).toMatch(/\.ui-nav \{[^}]*position: sticky/);
    expect(side).toMatch(/\.ui-nav \{[^}]*margin: 8px 0 8px 8px/);
    expect(side).toMatch(/\.ui-nav \{[^}]*border-radius: var\(--r-sheet\)/);
    expect(side).not.toMatch(/999px/); // the dock's pill is phone only
    expect(side).toMatch(/\.ui-brand \{[^}]*font-weight: 720/);
    expect(side).toMatch(/\.ui-tabs a\[aria-current\], \.ui-nav-settings\[aria-current\] \{[^}]*background: var\(--accent\)/);
    expect(side).toMatch(/\.ui-setbtn \{ display: none; \}/);
    // ADR 0028 item 7: only Instellingen leaves the header; the + stays on a wide screen
    expect(side).not.toMatch(/\.ui-addbtn \{[^}]*display: none/);
    expect(side).toMatch(/\.ui-nav-settings \{[^}]*display: flex/);
    expect(rule(".ui-brand, .ui-nav-settings")).toMatch(/display: none/);
    expect(rule(".ui-setbtn, .ui-addbtn")).toMatch(/width: var\(--tap-min\); height: var\(--tap-min\)/);
  });

  it("uses no token that globals.css or the body map does not define", () => {
    const bodyMap = readFileSync(join(__dirname, "../components/body/body-map.css"), "utf8");
    const defined = new Set([...(css + bodyMap).matchAll(/(--[a-z0-9-]+):/g)].map((m) => m[1]));
    const local = new Set(["--m", "--mt"]); // the per-metric hue / tint set by the .m-<metric> classes
    const used = [...uiCss.matchAll(/var\((--[a-z0-9-]+)/g)].map((m) => m[1]);
    expect(used.length).toBeGreaterThan(20);
    for (const token of used) expect(defined.has(token) || local.has(token), token).toBe(true);
  });

  it("zeroes motion under prefers-reduced-motion", () => {
    expect(uiCss).toMatch(/@media \(prefers-reduced-motion: reduce\)\s*\{[^}]*transition:\s*none/);
  });
});
