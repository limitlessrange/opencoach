// ADR 0022 section 10 "Words": the web client copies every row verbatim. The test parses the table from the ADR file and
// FAILS (never skips) when the file is missing or yields no rows (retro 019 E3). Same shape as weekWordsParity.
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { describe, expect, it } from "vitest";
import { dictionaries } from "@/lib/i18n";
import type { Lang } from "@/lib/i18n";
import { fill } from "@/lib/planWords";
import { decodeAdrCell } from "./adrCell";

const ADR = resolve(__dirname, "../../docs/adr/0022-food-log-and-target.md");

type Row = { key: string; nl: string; en: string };

function rowsOf(block: string): Row[] {
  const rows: Row[] = [];
  for (const line of block.split("\n")) {
    if (!line.startsWith("|")) continue;
    const c = line.split("|").slice(1, -1).map((x) => x.trim());
    if (c.length !== 3 || c[0].toLowerCase() === "key" || /^-+$/.test(c[0])) continue;
    rows.push({ key: c[0], nl: decodeAdrCell(c[1]), en: decodeAdrCell(c[2]) });
  }
  return rows;
}

/** The F15.8 words table (ruling F15, end of the ADR). */
function parseFixedMealWords(): Row[] {
  const text = readFileSync(ADR, "utf8");
  const start = text.indexOf("8. Words (both clients");
  expect(start, "F15.8 in the ADR").toBeGreaterThanOrEqual(0);
  return rowsOf(text.slice(start));
}

function parseWords(): Row[] {
  const text = readFileSync(ADR, "utf8"); // throws (test fails) when the file is missing
  const start = text.indexOf("## 10. Words");
  const end = text.indexOf("## 11. Order");
  expect(start, "section 10 in the ADR").toBeGreaterThanOrEqual(0);
  expect(end, "section 11 in the ADR").toBeGreaterThan(start);
  return [...rowsOf(text.slice(start, end)), ...parseFixedMealWords()];
}

describe("ADR 0022 section 10 words parity (web)", () => {
  const rows = parseWords();

  it("reads the 12 rows of the F15.8 fixed-meal table, first and last included, with the reworded made and the new overlap row", () => {
    const fixed = parseFixedMealWords();
    expect(fixed).toHaveLength(12);
    expect(fixed[0].key).toBe("fixedMeal.title");
    expect(fixed[11].key).toBe("food.entry.note.FIXED");
    const byKey = Object.fromEntries(fixed.map((r) => [r.key, r]));
    expect(byKey["fixedMeal.made"].nl).toBe("{Slot} staat nu als vaste maaltijd in je plan.");
    expect(byKey["fixedMeal.overlap"].nl).toBe("Op {days} vervangt dit {name}.");
    expect(rows.map((r) => r.key)).toContain("fixedMeal.makeFromSlot");
  });

  it("parses the whole table", () => {
    expect(rows.length).toBeGreaterThan(200);
  });

  for (const lang of ["nl", "en"] as Lang[]) {
    const words = dictionaries[lang].food.words as Record<string, string>;
    it(`${lang}: every ADR row is in the dictionary, verbatim`, () => {
      for (const r of rows) expect(words[r.key], `${lang} ${r.key}`).toBe(r[lang]);
    });
    it(`${lang}: the dictionary has no key the ADR table lacks (no client-only extras)`, () => {
      const keys = new Set(rows.map((r) => r.key));
      for (const k of Object.keys(words)) expect(keys.has(k), `${lang} ${k} is not in the ADR`).toBe(true);
    });
  }

  it("the ADR words reuse ADR 0021 keys that exist in the week dictionary", () => {
    const week = dictionaries.nl.week.words as Record<string, string>;
    for (const key of ["meal.BREAKFAST", "meal.LUNCH", "meal.DINNER", "meal.SNACK", "meal.servings.one", "meal.servings.other", "meal.kcal", "today.planned", "chat.connect", "optin.title", "provider.unknown"]) {
      expect(week[key], key).toBeTruthy();
    }
  });

  it("resolves templates: optional parts drop out when empty", () => {
    const line = dictionaries.nl.food.words["food.row.line"];
    expect(fill(line, { kcal: "Nog 820 kcal", protein: "nog 48 g eiwit" })).toBe("Nog 820 kcal · nog 48 g eiwit");
    expect(fill(line, { kcal: "Op je doel", protein: null })).toBe("Op je doel");
    expect(fill(dictionaries.nl.food.words["food.search.resultLine"], { brand: "Huismerk", per100: "120 kcal per 100 g" })).toBe("Huismerk · 120 kcal per 100 g");
    expect(fill(dictionaries.nl.food.words["food.search.resultLine"], { brand: null, per100: "calorieën onbekend" })).toBe("calorieën onbekend");
  });
});
