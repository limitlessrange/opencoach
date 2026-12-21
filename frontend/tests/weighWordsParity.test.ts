// D80 (docs/design/v4/weigh-days.md section 6), frozen by ADR 0022 F25 / ADR 0031 A6: the web copies every row verbatim.
// The test parses the table and FAILS (never skips) when the file or the table is missing or yields no rows.
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { describe, expect, it } from "vitest";
import { dictionaries } from "@/lib/i18n";
import type { Lang } from "@/lib/i18n";

const FILE = resolve(__dirname, "../../docs/design/v4/weigh-days.md");
const text = readFileSync(FILE, "utf8"); // throws (the test fails) when the file is missing

function table(): Record<string, { nl: string; en: string }> {
  const start = text.indexOf("## 6. Words");
  const end = text.indexOf("## 7. Data");
  expect(start, "section 6 in weigh-days.md").toBeGreaterThanOrEqual(0);
  expect(end, "section 7 after it").toBeGreaterThan(start);
  const rows: Record<string, { nl: string; en: string }> = {};
  for (const line of text.slice(start, end).split("\n")) {
    if (!line.startsWith("|")) continue;
    const c = line.split("|").slice(1, -1).map((x) => x.trim());
    if (c.length !== 3 || c[0] === "key" || /^-+$/.test(c[0])) continue;
    rows[c[0]] = { nl: c[1], en: c[2] };
  }
  return rows;
}

// The R-1 rewrites ("Only with R-1") are rows of notifications.md 6.1 now: tests/notifyWordsParity.test.ts covers them.
describe("D80 section 6 words parity (web)", () => {
  const rows = table();
  const all = rows;

  it("parses the whole table (a missing or empty table fails, never skips)", () => {
    expect(Object.keys(rows)).toHaveLength(12);
    expect(Object.keys(rows)).toContain("week.weigh.done");
  });

  for (const lang of ["nl", "en"] as Lang[]) {
    const words = () => dictionaries[lang].weigh as Record<string, string>;
    it(`${lang}: every row is in the dictionary, verbatim`, () => {
      for (const [key, row] of Object.entries(all)) expect(words()[key], `${lang} ${key}`).toBe(row[lang]);
    });
    it(`${lang}: the dictionary has no key the table lacks`, () => {
      for (const key of Object.keys(words())) expect(all[key], `${lang} ${key} is not in D80 section 6`).toBeDefined();
    });
  }
});
