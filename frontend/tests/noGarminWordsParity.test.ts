// ADR 0033 section 13 (words: without a Garmin): the web copies every row verbatim into `dictionaries[lang].nogarmin`.
// The test parses the ADR's tables and FAILS (never skips) when the file or the section is missing or yields no rows.
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { describe, expect, it } from "vitest";
import { dictionaries } from "@/lib/i18n";
import type { Lang } from "@/lib/i18n";
import { decodeAdrCell } from "./adrCell";

const FILE = resolve(__dirname, "../../docs/adr/0033-onboarding-and-functions.md");
const text = readFileSync(FILE, "utf8"); // throws (the test fails) when the ADR is missing

function table(): Record<string, { nl: string; en: string }> {
  const start = text.indexOf("### 13. Words: without a Garmin");
  const end = text.indexOf("### 14. ");
  expect(start, "section 13 in ADR 0033").toBeGreaterThanOrEqual(0);
  expect(end, "section 14 after it").toBeGreaterThan(start);
  const rows: Record<string, { nl: string; en: string }> = {};
  for (const line of text.slice(start, end).split("\n")) {
    if (!line.startsWith("|")) continue;
    const c = line.split("|").slice(1, -1).map((x) => x.trim());
    if (c.length !== 3 || c[0] === "key" || /^-+$/.test(c[0])) continue;
    rows[c[0]] = { nl: decodeAdrCell(c[1]), en: decodeAdrCell(c[2]) };
  }
  return rows;
}

describe("ADR 0033 section 13 words parity (web)", () => {
  const rows = table();

  it("parses the whole table (a missing or empty table fails, never skips)", () => {
    expect(Object.keys(rows).length).toBeGreaterThanOrEqual(60);
    expect(Object.keys(rows)).toContain("nog.honest");
    expect(Object.keys(rows)).toContain("nog.target.none");
  });

  it("E46: an escaped cell decodes to the real character (U+00A0), so the comparison is with the rendered text", () => {
    expect(decodeAdrCell("zelf\\u00A0ingevoerd")).toBe(`zelf${String.fromCharCode(0xa0)}ingevoerd`);
    expect(rows["nog.weight.manual"].nl).toBe(`zelf${String.fromCharCode(0xa0)}ingevoerd`);
    expect(rows["nog.weight.manual"].nl).not.toContain("\\u");
  });

  for (const lang of ["nl", "en"] as Lang[]) {
    const words = () => dictionaries[lang].nogarmin.words as Record<string, string>;
    it(`${lang}: every row is in the dictionary, verbatim`, () => {
      for (const [key, row] of Object.entries(rows)) expect(words()[key], `${lang} ${key}`).toBe(row[lang]);
    });
    it(`${lang}: the dictionary has no key the table lacks`, () => {
      for (const key of Object.keys(words())) expect(rows[key], `${lang} ${key} is not in ADR 0033 section 13`).toBeDefined();
    });
  }
});
