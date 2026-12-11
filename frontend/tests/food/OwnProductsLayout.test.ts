// jsdom does no layout, so "200 % at 320 CSS px without horizontal scroll" (ADR 0022 F28, batch 4 brief) is measured with
// tools/screenshot.mjs (exit 1 on overflow, run at 320 for the own-product form and the fixed-meal editor). These guards keep
// the rules that make it hold: wrapping rows, shrinkable grid children, long words that break.
import { readFileSync } from "node:fs";
import { join } from "node:path";
import { describe, expect, it } from "vitest";

const settingsCss = readFileSync(join(__dirname, "../../components/settings/coach-settings.css"), "utf8");
const foodCss = readFileSync(join(__dirname, "../../components/food/food.css"), "utf8");
const rule = (css: string, selector: string): string => new RegExp(`(?:^|\\n)${selector.replace(/[.*+?^${}()|[\]\\]/g, "\\$&")}\\s*\\{([^}]*)\\}`).exec(css)?.[1] ?? "";

describe("the fixed-meal items editor wraps instead of overflowing (F28.7)", () => {
  it("the amount row wraps and its line can shrink and break long words", () => {
    expect(rule(settingsCss, ".cs-fitemamt")).toMatch(/flex-wrap:\s*wrap/);
    expect(rule(settingsCss, ".cs-fitemamt")).toMatch(/min-width:\s*0/);
    expect(rule(settingsCss, ".cs-fitemline")).toMatch(/min-width:\s*0/);
    expect(rule(settingsCss, ".cs-fitemline")).toMatch(/overflow-wrap:\s*anywhere/);
    expect(rule(settingsCss, ".cs-fitemname")).toMatch(/overflow-wrap:\s*anywhere/);
    expect(rule(settingsCss, ".cs-fitemtotal")).toMatch(/overflow-wrap:\s*anywhere/);
  });
  it("the amount box has a fixed width that never exceeds the row", () => {
    expect(rule(settingsCss, ".cs-fitemamt input")).toMatch(/width:\s*6rem/);
    expect(rule(settingsCss, ".cs-fitemamt input")).toMatch(/max-width:\s*100%/);
  });
});

describe("the own-product form is a shrinkable single column (F28.6c)", () => {
  it("the step is a grid whose children may shrink", () => {
    expect(rule(foodCss, ".fa-step")).toMatch(/display:\s*grid/);
    expect(rule(foodCss, ".fa-step")).toMatch(/min-width:\s*0/);
    expect(rule(foodCss, ".fa-field")).toMatch(/min-width:\s*0/);
  });
  it("the macros are one per row, 2 x 2 with alcohol from 18rem and 3 across from 25rem of their own box (S4); the unit pair never breaks (M3)", () => {
    expect(rule(foodCss, ".fa-macrowrap")).toMatch(/container-type:\s*inline-size/);
    expect(rule(foodCss, ".fa-macros")).toMatch(/grid-template-columns:\s*minmax\(0,\s*1fr\)/);
    expect(foodCss).toMatch(/@container \(min-width: 18rem\)\s*\{\s*\.fa-macros\.fa-macros4\s*\{[^}]*repeat\(2,/);
    expect(foodCss).toMatch(/@container \(min-width: 25rem\)\s*\{\s*\.fa-macros:not\(\.fa-macros4\)\s*\{[^}]*repeat\(3,/);
    expect(rule(settingsCss, ".cs-fitemfield")).toMatch(/white-space:\s*nowrap/);
    expect(rule(settingsCss, ".cs-fitemfield")).toMatch(/inline-flex/);
  });
  it("'Per 100 g' is a group head, 'Gemeten in' a field label, the own rows are parted from the results (S5, S6), the step is capped (nit)", () => {
    expect(rule(foodCss, ".fa-grouphead")).toMatch(/font-weight:\s*600/);
    expect(rule(foodCss, ".fa-grouphead")).toMatch(/color:\s*var\(--ink\)/);
    expect(rule(foodCss, ".ui-seg.fa-unit legend")).toMatch(/color:\s*var\(--ink2\)/);
    expect(rule(foodCss, ".ui-seg.fa-unit legend")).toMatch(/padding:\s*0 0 0 var\(--sp-4\)/);
    expect(rule(foodCss, ".fa-afterown")).toMatch(/border-top:\s*1px solid var\(--hair\)/);
    expect(foodCss).toMatch(/\.fa-step \{ max-width: 36rem; \}/);
  });
});
