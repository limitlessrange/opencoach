// ADR 0041 section 8 "Words": the web copies every row verbatim. Parses the table from the ADR and FAILS (never skips) when the file or the
// table is missing (retro 019 E3). Pattern of photoWordsParity.test.ts.
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { describe, expect, it } from "vitest";
import { dictionaries } from "@/lib/i18n";
import type { Lang } from "@/lib/i18n";
import { MICRO_SET } from "@/lib/micros";
import { decodeAdrCell } from "./adrCell";

function rows(): Record<string, { nl: string; en: string }> {
  const text = readFileSync(resolve(__dirname, "../../docs/adr/0041-vitamins-and-minerals.md"), "utf8");
  const from = text.indexOf("- Words (both clients");
  expect(from, "the words table in ADR 0041").toBeGreaterThanOrEqual(0);
  const out: Record<string, { nl: string; en: string }> = {};
  for (const line of text.slice(from).split("\n")) {
    if (!line.startsWith("|")) continue;
    const c = line.split("|").slice(1, -1).map((x) => x.trim());
    if (c.length !== 3 || c[0] === "key" || /^-+$/.test(c[0])) continue;
    out[c[0]] = { nl: decodeAdrCell(c[1]), en: decodeAdrCell(c[2]) };
  }
  return out;
}

describe("ADR 0041 words parity (web)", () => {
  const table = rows();
  it("parses the 38 rows", () => {
    expect(Object.keys(table)).toHaveLength(38);
  });
  it("has the percent word of a day row (food.micros.pct)", () => {
    expect(table["food.micros.pct"]).toEqual({ nl: "{pct} %", en: "{pct} %" });
  });
  it("has a name for every nutrient of the set (food.micro.<id>)", () => {
    for (const d of MICRO_SET) expect(table[`food.micro.${d.id}`], d.id).toBeDefined();
  });
  for (const lang of ["nl", "en"] as Lang[]) {
    it(`${lang}: every row is in the micros dictionary, verbatim, and nothing else`, () => {
      const words = dictionaries[lang].micros.words as Record<string, string>;
      for (const [key, v] of Object.entries(table)) expect(words[key], `${lang} ${key}`).toBe(v[lang]);
      expect(Object.keys(words).sort()).toEqual(Object.keys(table).sort());
    });
  }
});
