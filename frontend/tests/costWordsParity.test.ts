// ADR 0043 section 6 "Words": the web copies every row verbatim. Parses the table from the ADR (from the line starting "- Words (both clients")
// and FAILS (never skips) when the file or the table is missing (retro 019 E3). Pattern of novaWordsParity.test.ts.
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { describe, expect, it } from "vitest";
import { dictionaries } from "@/lib/i18n";
import type { Lang } from "@/lib/i18n";
import { decodeAdrCell } from "./adrCell";

function rows(): Record<string, { nl: string; en: string }> {
  const text = readFileSync(resolve(__dirname, "../../docs/adr/0043-coach-cost-estimate.md"), "utf8");
  const from = text.indexOf("- Words (both clients");
  expect(from, "the words table in ADR 0043").toBeGreaterThanOrEqual(0);
  const out: Record<string, { nl: string; en: string }> = {};
  for (const line of text.slice(from).split("\n")) {
    if (!line.startsWith("|")) continue;
    const c = line.split("|").slice(1, -1).map((x) => x.trim());
    if (c.length !== 3 || c[0] === "key" || /^-+$/.test(c[0])) continue;
    out[c[0]] = { nl: decodeAdrCell(c[1]), en: decodeAdrCell(c[2]) };
  }
  return out;
}

describe("ADR 0043 words parity (web)", () => {
  const table = rows();
  it("parses the 21 rows", () => {
    expect(Object.keys(table)).toHaveLength(21);
  });
  it("keeps the placeholders and the plain space of the amount", () => {
    expect(table["model.cost.amount"]).toEqual({ nl: "≈ € {amount} per maand", en: "≈ €{amount} a month" });
    expect(table["model.cost.amount"].nl).not.toContain(String.fromCharCode(0xa0));
    expect(table["model.cost.prices"].nl).toContain("{date}");
    expect(table["model.cost.prices"].nl).toContain("{rate}");
    expect(table["model.cost.measuredNote"].nl).toContain("{days}");
  });
  for (const lang of ["nl", "en"] as Lang[]) {
    it(`${lang}: every row is in the cost dictionary, verbatim, and nothing else`, () => {
      const words = dictionaries[lang].cost.words as Record<string, string>;
      for (const [key, v] of Object.entries(table)) expect(words[key], `${lang} ${key}`).toBe(v[lang]);
      expect(Object.keys(words).sort()).toEqual(Object.keys(table).sort());
    });
  }
});
