// ADR 0023 section 8 "Words": the web client copies every row verbatim. The test parses the table from the ADR file and
// FAILS (never skips) when the file is missing or yields no rows (retro 019 E3). Same shape as foodWordsParity.
import { readFileSync, readdirSync, statSync } from "node:fs";
import { join, resolve } from "node:path";
import { describe, expect, it } from "vitest";
import { dictionaries } from "@/lib/i18n";
import type { Lang } from "@/lib/i18n";

const ADR = resolve(__dirname, "../../docs/adr/0023-device-calendars.md");

/** Rows only the iPhone/iPad app shows (the web cannot add, pick or repair a device source). */
const NOT_WEB = new Set([
  "calendar.device.title",
  "calendar.device.titleIpad",
  "calendar.device.intro",
  "calendar.device.turnOn",
  "calendar.device.pick",
  "calendar.device.allDayNote",
  "calendar.device.staleHere",
  "calendar.device.denied",
  "calendar.device.allow",
  "calendar.device.none",
  "calendar.device.others",
  "calendar.device.removeNote",
  "calendar.device.usage",
  "err.TOO_MANY_DEVICES",
]);

function parseWords(): { key: string; nl: string; en: string }[] {
  const text = readFileSync(ADR, "utf8"); // throws (test fails) when the file is missing
  const start = text.indexOf("### 8. Words");
  const end8 = text.indexOf("### 9.");
  const start9 = text.indexOf("New words (lead", end8); // section 9 has its own 2-row table (its classification table is not words)
  const end = text.indexOf("## Consequences");
  expect(start, "section 8 in the ADR").toBeGreaterThanOrEqual(0);
  expect(end8, "section 9 after section 8").toBeGreaterThan(start);
  expect(start9, "the section 9 words table").toBeGreaterThan(end8);
  expect(end, "the Consequences heading after section 9").toBeGreaterThan(start9);
  const rows: { key: string; nl: string; en: string }[] = [];
  for (const line of [...text.slice(start, end8).split("\n"), ...text.slice(start9, end).split("\n")]) {
    if (!line.startsWith("|")) continue;
    const c = line.split("|").slice(1, -1).map((x) => x.trim());
    if (c.length !== 3 || c[0].toLowerCase() === "key" || /^-+$/.test(c[0])) continue;
    rows.push({ key: c[0], nl: c[1], en: c[2] });
  }
  return rows;
}

function sourceFiles(dir: string): string[] {
  return readdirSync(dir).flatMap((n) => {
    const p = join(dir, n);
    return statSync(p).isDirectory() ? sourceFiles(p) : /\.tsx?$/.test(n) ? [p] : [];
  });
}

describe("ADR 0023 section 8 words parity (web)", () => {
  const rows = parseWords();

  it("parses the whole table (section 8 and the section 9 rows)", () => {
    expect(rows.length).toBe(22);
    expect(rows.map((r) => r.key)).toEqual(expect.arrayContaining(["busy.sport.OTHER", "busy.sportSpoken"]));
  });

  for (const lang of ["nl", "en"] as Lang[]) {
    const words = dictionaries[lang].calendar.words as Record<string, string>;
    it(`${lang}: every ADR row is in the dictionary, verbatim`, () => {
      for (const r of rows) expect(words[r.key], `${lang} ${r.key}`).toBe(r[lang]);
    });
    it(`${lang}: the dictionary has no key the ADR table lacks (no client-only extras)`, () => {
      const keys = new Set(rows.map((r) => r.key));
      for (const k of Object.keys(words)) expect(keys.has(k), `${lang} ${k} is not in the ADR`).toBe(true);
    });
  }

  it("NOT_WEB names only real ADR rows, and every other row is used by the web code", () => {
    const keys = new Set(rows.map((r) => r.key));
    for (const k of NOT_WEB) expect(keys.has(k), `NOT_WEB ${k} is not in the ADR`).toBe(true);
    const source = [...sourceFiles(resolve(__dirname, "../components")), ...sourceFiles(resolve(__dirname, "../lib"))]
      .filter((f) => !f.includes("/i18n/"))
      .map((f) => readFileSync(f, "utf8"))
      .join("\n");
    for (const r of rows) if (!NOT_WEB.has(r.key)) expect(source, `web uses ${r.key}`).toContain(`"${r.key}"`);
  });
});
