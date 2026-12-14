// ADR 0042 section 8 "Words": the web copies every row verbatim. Parses the table from the ADR and FAILS (never skips) when the file or the
// table is missing (retro 019 E3). Pattern of microsWordsParity.test.ts.
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { describe, expect, it } from "vitest";
import { dictionaries } from "@/lib/i18n";
import type { Lang } from "@/lib/i18n";
import { decodeAdrCell } from "./adrCell";

function rows(): Record<string, { nl: string; en: string }> {
  const text = readFileSync(resolve(__dirname, "../../docs/adr/0042-nova-processing.md"), "utf8");
  const from = text.indexOf("- Words (both clients");
  expect(from, "the words table in ADR 0042").toBeGreaterThanOrEqual(0);
  const out: Record<string, { nl: string; en: string }> = {};
  for (const line of text.slice(from).split("\n")) {
    if (!line.startsWith("|")) continue;
    const c = line.split("|").slice(1, -1).map((x) => x.trim());
    if (c.length !== 3 || c[0] === "key" || /^-+$/.test(c[0])) continue;
    out[c[0]] = { nl: decodeAdrCell(c[1]), en: decodeAdrCell(c[2]) };
  }
  return out;
}

describe("ADR 0042 words parity (web)", () => {
  const table = rows();
  it("parses the 29 rows", () => {
    expect(Object.keys(table)).toHaveLength(29);
  });
  it("has the chip words and a name for each of the four groups", () => {
    expect(table["food.nova.chip"]).toEqual({ nl: "NOVA {group}", en: "NOVA {group}" });
    expect(table["food.nova.chipEstimate"].nl).toBe("± NOVA {group}");
    for (const g of [1, 2, 3, 4]) expect(table[`food.nova.group.${g}`], String(g)).toBeDefined();
  });
  for (const lang of ["nl", "en"] as Lang[]) {
    it(`${lang}: every row is in the nova dictionary, verbatim, and nothing else`, () => {
      const words = dictionaries[lang].nova.words as Record<string, string>;
      for (const [key, v] of Object.entries(table)) expect(words[key], `${lang} ${key}`).toBe(v[lang]);
      expect(Object.keys(words).sort()).toEqual(Object.keys(table).sort());
    });
  }
});
