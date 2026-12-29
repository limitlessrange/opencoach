// ADR 0051 section 9 (words: help with planning): the web copies every row of 9.1 verbatim into `dictionaries[lang].planning.words`
// (tools/words.mjs --section 9.1 --web-file planning). The test parses the ADR's table and FAILS (never skips) when the file or the
// section is missing or yields no rows. `fn.week.on` (look M3) is held to ADR 0033 section 12 by onboardingWordsParity.test.ts; here the
// two cells of the look are pinned once more, so the change of that row cannot be lost.
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { describe, expect, it } from "vitest";
import { dictionaries } from "@/lib/i18n";
import type { Lang } from "@/lib/i18n";
import { decodeAdrCell } from "./adrCell";

const FILE = resolve(__dirname, "../../docs/adr/0051-help-with-planning.md");
const text = readFileSync(FILE, "utf8"); // throws (the test fails) when the ADR is missing

function table(from = "### 9.1. Words of step 1", to = "### 9.2. "): Record<string, { nl: string; en: string }> {
  const start = text.indexOf(from);
  const end = text.indexOf(to);
  expect(start, `${from} in ADR 0051`).toBeGreaterThanOrEqual(0);
  expect(end, `${to} after it`).toBeGreaterThan(start);
  const rows: Record<string, { nl: string; en: string }> = {};
  for (const line of text.slice(start, end).split("\n")) {
    if (!line.startsWith("|")) continue;
    const c = line.split("|").slice(1, -1).map((x) => x.trim());
    if (c.length !== 3 || c[0] === "key" || /^-+$/.test(c[0])) continue;
    rows[c[0]] = { nl: decodeAdrCell(c[1]), en: decodeAdrCell(c[2]) };
  }
  return rows;
}

describe("ADR 0051 section 9.1 words parity (web)", () => {
  const rows = table();

  it("parses the whole table (a missing or empty table fails, never skips)", () => {
    expect(Object.keys(rows).length).toBe(21);
    expect(Object.keys(rows)).toContain("planning.question");
    expect(Object.keys(rows)).toContain("planning.done.off");
  });

  for (const lang of ["nl", "en"] as Lang[]) {
    const words = () => dictionaries[lang].planning.words as Record<string, string>;
    it(`${lang}: every row is in the dictionary, verbatim`, () => {
      for (const [key, row] of Object.entries(rows)) expect(words()[key], `${lang} ${key}`).toBe(row[lang]);
    });
    it(`${lang}: the dictionary has no key the table lacks`, () => {
      for (const key of Object.keys(words())) expect(rows[key], `${lang} ${key} is not in ADR 0051 section 9.1`).toBeDefined();
    });
  }

  it("fn.week.on is the one text of the look (M3), in both languages", () => {
    expect(dictionaries.nl.onboarding.words["fn.week.on"]).toBe("Je week met je vaste trainingen, op Vandaag en in de tab Week.");
    expect(dictionaries.en.onboarding.words["fn.week.on"]).toBe("Your week with your fixed sessions, on Today and in the Week tab.");
  });
});

// Step 2, the Sunday message: `dictionaries[lang].weekmessage.words` (tools/words.mjs --section 9.2 --web-file weekmessage)
describe("ADR 0051 section 9.2 words parity (web)", () => {
  const rows = table("### 9.2. Words of step 2", "## 10. ");

  it("parses the whole table (a missing or empty table fails, never skips)", () => {
    expect(Object.keys(rows).length).toBe(34);
    expect(Object.keys(rows)).toContain("week.msg.from.coach");
    expect(Object.keys(rows)).toContain("planning.resumed");
  });

  for (const lang of ["nl", "en"] as Lang[]) {
    const words = () => dictionaries[lang].weekmessage.words as Record<string, string>;
    it(`${lang}: every row is in the dictionary, verbatim`, () => {
      for (const [key, row] of Object.entries(rows)) expect(words()[key], `${lang} ${key}`).toBe(row[lang]);
    });
    it(`${lang}: the dictionary has no key the table lacks`, () => {
      for (const key of Object.keys(words())) expect(rows[key], `${lang} ${key} is not in ADR 0051 section 9.2`).toBeDefined();
    });
  }
});
