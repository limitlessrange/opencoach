// ADR 0034 section 12 (words: Energie, display, start screen): the web copies every row of 12.1-12.12 verbatim into
// `dictionaries[lang].energy.words`. The test parses the ADR's tables and FAILS (never skips) when the file or the
// section is missing or yields no rows.
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { describe, expect, it } from "vitest";
import { dictionaries } from "@/lib/i18n";
import type { Lang } from "@/lib/i18n";
import { decodeAdrCell } from "./adrCell";

const FILE = resolve(__dirname, "../../docs/adr/0034-energy-balance.md");
const text = readFileSync(FILE, "utf8"); // throws (the test fails) when the ADR is missing

function table(): Record<string, { nl: string; en: string }> {
  const start = text.indexOf("### 12. Words");
  const end = text.indexOf("### 13. ");
  expect(start, "section 12 in ADR 0034").toBeGreaterThanOrEqual(0);
  expect(end, "section 13 after it").toBeGreaterThan(start);
  const rows: Record<string, { nl: string; en: string }> = {};
  // V5-2 (ADR 0034 section 17): the display.mode / display.accent words live in the energy dictionary too
  const start17 = text.indexOf("### 17. Amendment");
  const end17 = text.indexOf("## Consequences", start17);
  expect(start17, "section 17 in ADR 0034").toBeGreaterThanOrEqual(0);
  expect(end17, "the end of section 17").toBeGreaterThan(start17);
  for (const line of [...text.slice(start, end).split("\n"), ...text.slice(start17, end17).split("\n")]) {
    if (!line.startsWith("|")) continue;
    const c = line.split(" | ").map((x, i, all) => (i === 0 ? x.replace(/^\| /, "") : i === all.length - 1 ? x.replace(/ \|$/, "") : x).trim());
    if (c.length !== 3 || c[0] === "key" || c[0] === "Key" || /^-+$/.test(c[0])) continue;
    rows[c[0]] = { nl: decodeAdrCell(c[1]), en: decodeAdrCell(c[2]) };
  }
  return rows;
}

describe("ADR 0034 section 12 words parity (web)", () => {
  const rows = table();

  it("parses the whole table (a missing or empty table fails, never skips)", () => {
    expect(Object.keys(rows).length).toBeGreaterThanOrEqual(250);
    for (const key of ["fn.energy", "settings.functions.valueAll", "display.large", "energy.consent.agree", "energy.med.unsure", "energy.wipe.confirm"]) {
      expect(Object.keys(rows)).toContain(key);
    }
  });

  for (const lang of ["nl", "en"] as Lang[]) {
    const words = () => dictionaries[lang].energy.words as Record<string, string>;
    it(`${lang}: every row is in the dictionary, verbatim`, () => {
      for (const [key, row] of Object.entries(rows)) expect(words()[key], `${lang} ${key}`).toBe(row[lang]);
    });
    it(`${lang}: the dictionary has no key the table lacks`, () => {
      for (const key of Object.keys(words())) expect(rows[key], `${lang} ${key} is not in ADR 0034 section 12`).toBeDefined();
    });
  }
});
