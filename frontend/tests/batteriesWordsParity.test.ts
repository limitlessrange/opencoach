// ADR 0035 section 7 (words: Lichaam, Gevoel, Hoofd): the web copies every row of 7.1-7.8 verbatim into
// `dictionaries[lang].batteries.words`. The test parses the ADR's tables and FAILS (never skips) when the file or the
// section is missing or yields no rows.
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { describe, expect, it } from "vitest";
import { dictionaries } from "@/lib/i18n";
import type { Lang } from "@/lib/i18n";
import { decodeAdrCell } from "./adrCell";

const FILE = resolve(__dirname, "../../docs/adr/0035-three-batteries.md");
const text = readFileSync(FILE, "utf8"); // throws (the test fails) when the ADR is missing

function table(): Record<string, { nl: string; en: string }> {
  const start = text.indexOf("### 7. Words");
  const end = text.indexOf("### 8. ");
  expect(start, "section 7 in ADR 0035").toBeGreaterThanOrEqual(0);
  expect(end, "section 8 after it").toBeGreaterThan(start);
  const rows: Record<string, { nl: string; en: string }> = {};
  for (const line of text.slice(start, end).split("\n")) {
    if (!line.startsWith("|")) continue;
    const c = line.split(" | ").map((x, i, all) => (i === 0 ? x.replace(/^\| /, "") : i === all.length - 1 ? x.replace(/ \|$/, "") : x).trim());
    if (c.length !== 3 || c[0] === "key" || /^-+$/.test(c[0])) continue;
    rows[c[0]] = { nl: decodeAdrCell(c[1]), en: decodeAdrCell(c[2]) };
  }
  return rows;
}

describe("ADR 0035 section 7 words parity (web)", () => {
  const rows = table();

  it("parses the whole table (a missing or empty table fails, never skips)", () => {
    expect(Object.keys(rows).length).toBeGreaterThanOrEqual(90);
    for (const key of ["battery.name.BODY", "battery.answer.4", "battery.item.MIND_READ_TV.yesterday", "energy.patterns.MIND_SAME.BETTER", "battery.step.saved"]) {
      expect(Object.keys(rows)).toContain(key);
    }
  });

  for (const lang of ["nl", "en"] as Lang[]) {
    const words = () => dictionaries[lang].batteries.words as Record<string, string>;
    it(`${lang}: every row is in the dictionary, verbatim`, () => {
      for (const [key, row] of Object.entries(rows)) expect(words()[key], `${lang} ${key}`).toBe(row[lang]);
    });
    it(`${lang}: the dictionary has no key the table lacks`, () => {
      for (const key of Object.keys(words())) expect(rows[key], `${lang} ${key} is not in ADR 0035 section 7`).toBeDefined();
    });
  }
});
