// ADR 0027 section 8 "Words": the web copies the two coach-note rows verbatim. The test parses the table from the ADR file and
// FAILS (never skips) when the file or the section is missing or yields no rows (retro 019 E3). `verloop.overview` is
// the app's ADR 0024 section 6 row, copied for the Verloop segments (ADR 0028 section 2).
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { describe, expect, it } from "vitest";
import { dictionaries } from "@/lib/i18n";
import type { Lang } from "@/lib/i18n";

function rowsOf(file: string, start: string, end: string): Record<string, { nl: string; en: string }> {
  const text = readFileSync(resolve(__dirname, "../../docs/adr", file), "utf8"); // throws (test fails) when missing
  const from = text.indexOf(start);
  expect(from, `${start} in ${file}`).toBeGreaterThanOrEqual(0);
  const to = text.indexOf(end, from);
  const section = text.slice(from, to < 0 ? undefined : to);
  const rows: Record<string, { nl: string; en: string }> = {};
  for (const line of section.split("\n")) {
    if (!line.startsWith("|")) continue;
    const c = line.split("|").slice(1, -1).map((x) => x.trim());
    if (c.length !== 3 || c[0] === "Key" || /^-+$/.test(c[0])) continue;
    rows[c[0]] = { nl: c[1], en: c[2] };
  }
  return rows;
}

describe("ADR 0027 section 8 words parity (web)", () => {
  const rows = rowsOf("0027-daily-coach-note.md", "### 8. Words", "### 9.");

  it("parses exactly the two rows", () => {
    expect(Object.keys(rows).sort()).toEqual(["note.reply", "note.title"]);
  });

  for (const lang of ["nl", "en"] as Lang[]) {
    it(`${lang}: note.title and note.reply are in the dictionary, verbatim`, () => {
      const note = dictionaries[lang].common.note;
      expect(note.title).toBe(rows["note.title"][lang]);
      expect(note.reply).toBe(rows["note.reply"][lang]);
      expect(Object.keys(note).sort()).toEqual(["reply", "title"]);
    });
  }
});

describe("ADR 0024 section 6 verloop.overview parity (web)", () => {
  const rows = rowsOf("0024-app-redesign.md", "## 6.", "## 7.");
  for (const lang of ["nl", "en"] as Lang[]) {
    it(`${lang}: the first Verloop segment is the app's word`, () => {
      expect(rows["verloop.overview"], "the row in ADR 0024 section 6").toBeDefined();
      expect(dictionaries[lang].common.nav.overview).toBe(rows["verloop.overview"][lang]);
    });
  }
});
