// ADR 0036 section 8 (words: Vet en spieren on Gewicht): the web copies every row verbatim into
// `dictionaries[lang].composition.words`. The test parses the ADR's table and FAILS (never skips) when the file or the
// section is missing or yields no rows.
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { describe, expect, it } from "vitest";
import { dictionaries } from "@/lib/i18n";
import type { Lang } from "@/lib/i18n";
import { decodeAdrCell } from "./adrCell";

const FILE = resolve(__dirname, "../../docs/adr/0036-body-composition-weight.md");
const text = readFileSync(FILE, "utf8"); // throws (the test fails) when the ADR is missing

function table(): Record<string, { nl: string; en: string }> {
  const start = text.indexOf("### 8. Words");
  const end = text.indexOf("### 9. ");
  expect(start, "section 8 in ADR 0036").toBeGreaterThanOrEqual(0);
  expect(end, "section 9 after it").toBeGreaterThan(start);
  const rows: Record<string, { nl: string; en: string }> = {};
  for (const line of text.slice(start, end).split("\n")) {
    if (!line.startsWith("|")) continue;
    const c = line.split(" | ").map((x, i, all) => (i === 0 ? x.replace(/^\| /, "") : i === all.length - 1 ? x.replace(/ \|$/, "") : x).trim());
    if (c.length !== 3 || c[0] === "key" || /^-+$/.test(c[0])) continue;
    rows[c[0]] = { nl: decodeAdrCell(c[1]), en: decodeAdrCell(c[2]) };
  }
  return rows;
}

describe("ADR 0036 section 8 words parity (web)", () => {
  const rows = table();

  it("parses the whole table (a missing or empty table fails, never skips)", () => {
    expect(Object.keys(rows).length).toBeGreaterThanOrEqual(27);
    for (const key of ["composition.head", "composition.verdict.UNCLEAR", "composition.course.DIFFERS.GAIN", "composition.measured"]) {
      expect(Object.keys(rows)).toContain(key);
    }
  });

  for (const lang of ["nl", "en"] as Lang[]) {
    const words = () => dictionaries[lang].composition.words as Record<string, string>;
    it(`${lang}: every row is in the dictionary, verbatim`, () => {
      for (const [key, row] of Object.entries(rows)) expect(words()[key], `${lang} ${key}`).toBe(row[lang]);
    });
    it(`${lang}: the dictionary has no key the table lacks`, () => {
      for (const key of Object.keys(words())) expect(rows[key], `${lang} ${key} is not in ADR 0036 section 8`).toBeDefined();
    });
  }
});
