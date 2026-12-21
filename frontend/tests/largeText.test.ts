// ADR 0034 section 1.5 and ruling D1: "Grote letters en veel contrast" is a token switch on <html data-display="large">.
// The increased-contrast palette is copied from the two prefers-contrast blocks (CSS cannot join a media query and a plain
// selector); this test fails when the copies drift apart, and pins the tokens the large block must set.
import { readFileSync } from "node:fs";
import { join } from "node:path";
import { describe, expect, it } from "vitest";

const css = readFileSync(join(__dirname, "../app/globals.css"), "utf8");

/** The declarations of the first `selector { ... }` block found after `from` (custom properties only). */
function block(selector: string, from: number): { decls: Record<string, string>; end: number } {
  const open = css.indexOf(`${selector} {`, from);
  expect(open, `${selector} not found`).toBeGreaterThanOrEqual(0);
  const body = css.slice(open + selector.length + 2, css.indexOf("}", open));
  const decls: Record<string, string> = {};
  for (const m of body.matchAll(/(--[a-z0-9-]+):\s*([^;]+);/g)) decls[m[1]] = m[2].trim();
  return { decls, end: css.indexOf("}", open) };
}

const after = (marker: string) => css.indexOf(marker);

describe("large text tokens", () => {
  const palette = (d: Record<string, string>) => d;
  it("the light high-contrast palette under data-display=large equals the first prefers-contrast block", () => {
    const os = block(":root", after("@media (prefers-contrast: more) {")).decls;
    const large = block(':root[data-display="large"]', after("the increased-contrast palette, light")).decls;
    expect(Object.keys(os).length).toBeGreaterThan(10);
    expect(palette(large)).toEqual(palette(os));
  });

  it("the dark high-contrast palette under data-display=large equals the prefers-contrast + dark block", () => {
    const os = block(":root", after("@media (prefers-contrast: more) and (prefers-color-scheme: dark) {")).decls;
    const large = block(':root[data-display="large"]', after("... and dark (copy of the second one)")).decls;
    expect(Object.keys(os).length).toBeGreaterThan(10);
    expect(large).toEqual(os);
  });

  it("the large block sets the type roles, --tap-min 56 and the Energie sizes (D1)", () => {
    const large = block(':root[data-display="large"]', after("an attribute selector") >= 0 ? 0 : 0).decls;
    expect(large["--tap-min"]).toBe("56px");
    expect(large["--fs-text"]).toBe("1.3125rem");
    expect(large["--fs-tab"]).toBe("1rem");
    expect(large["--en-text"]).toBe("1.5rem");
    expect(large["--en-small"]).toBe("1.25rem");
    for (const k of ["--fs-body", "--fs-sub", "--fs-foot", "--fs-cap", "--fs-readout", "--fs-chart"]) expect(large[k], k).toBeTruthy();
  });

  it("the normal tokens exist: --tap-min is 44px, --fs-tab 11px", () => {
    const root = block(":root", 0).decls;
    expect(root["--tap-min"]).toBe("44px");
    expect(root["--fs-tab"]).toBe("0.6875rem");
  });

  it("the large block holds tokens only: no property that is not a custom property", () => {
    const open = css.indexOf(':root[data-display="large"] {');
    const body = css.slice(open, css.indexOf("}", open));
    expect(body.replace(/\/\*[\s\S]*?\*\//g, "")).not.toMatch(/\n\s+(?!--)[a-z-]+:/);
  });
});
