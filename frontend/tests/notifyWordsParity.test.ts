// D79 (docs/design/v4/notifications.md sections 6.1 and 6.2), frozen by ADR 0031 section 10: the web copies every row verbatim.
// The test parses both tables and FAILS (never skips) when the file or a section is missing or yields no rows (retro 019 E3).
// It also checks the feel words equal the push action words of ADR 0031 section 9 (push.workout.actionGood / actionHard).
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { describe, expect, it } from "vitest";
import { dictionaries } from "@/lib/i18n";
import type { Lang } from "@/lib/i18n";

type Rows = Record<string, { nl: string; en: string }>;

function rowsOf(file: string, start: string, end: string): Rows {
  const text = readFileSync(resolve(__dirname, "../..", file), "utf8"); // throws (the test fails) when the file is missing
  const from = text.indexOf(start);
  expect(from, `${start} in ${file}`).toBeGreaterThanOrEqual(0);
  const to = text.indexOf(end, from + start.length);
  expect(to, `${end} after ${start} in ${file}`).toBeGreaterThan(from);
  const rows: Rows = {};
  for (const line of text.slice(from, to).split("\n")) {
    if (!line.startsWith("|")) continue;
    const c = line.split("|").slice(1, -1).map((x) => x.trim());
    if (c.length !== 3 || c[0].toLowerCase() === "key" || /^-+$/.test(c[0])) continue;
    rows[c[0]] = { nl: c[1], en: c[2] };
  }
  return rows;
}

const DESIGN = "docs/design/v4/notifications.md";
const settings = rowsOf(DESIGN, "### 6.1 Settings", "### 6.2 Feel block");
const feel = rowsOf(DESIGN, "### 6.2 Feel block", "### 6.3 Push templates");
const all: Rows = { ...settings, ...feel };

describe("D79 sections 6.1 and 6.2 words parity (web)", () => {
  it("parses the two tables (a missing or empty table fails, never skips)", () => {
    expect(Object.keys(settings).length).toBeGreaterThan(80);
    expect(Object.keys(feel).sort()).toEqual(["feel.GOOD", "feel.HARD", "feel.count", "feel.delete", "feel.deleteConfirm", "feel.note", "feel.noteAdd", "feel.saved", "feel.title"]);
    expect(Object.keys(settings).every((k) => k.startsWith("notify."))).toBe(true);
  });

  for (const lang of ["nl", "en"] as Lang[]) {
    const words = () => dictionaries[lang].notify as Record<string, string>;
    it(`${lang}: every row of the tables is in the dictionary, verbatim`, () => {
      for (const [key, row] of Object.entries(all)) expect(words()[key], `${lang} ${key}`).toBe(row[lang]);
    });
    it(`${lang}: the dictionary has no key the tables lack`, () => {
      for (const key of Object.keys(words())) expect(all[key], `${lang} ${key} is not in D79 6.1 or 6.2`).toBeDefined();
    });
  }

  it("the feel words equal the push action words of ADR 0031 section 9", () => {
    const push = rowsOf("docs/adr/0031-push-notifications.md", "### 9. Push words", "### 10.");
    expect(push["push.workout.actionGood"], "the row in ADR 0031 section 9").toBeDefined();
    expect(push["push.workout.actionHard"], "the row in ADR 0031 section 9").toBeDefined();
    for (const lang of ["nl", "en"] as Lang[]) {
      const words = dictionaries[lang].notify;
      expect(words["feel.GOOD"]).toBe(push["push.workout.actionGood"][lang]);
      expect(words["feel.HARD"]).toBe(push["push.workout.actionHard"][lang]);
    }
  });
});
