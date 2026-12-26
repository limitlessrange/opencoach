// ADR 0046 "Words" table (section 5): the web client copies every client-owned string verbatim. The test parses the
// table from the ADR file and FAILS (never skips) when the file is missing or yields no rows.
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { describe, expect, it } from "vitest";
import { dictionaries, type Dict, type Lang } from "@/lib/i18n";

const ADR = resolve(__dirname, "../../docs/adr/0046-less-data-to-leak.md");

interface Row {
  key: string;
  nl: string;
  en: string;
}

function parseWords(): Row[] {
  const text = readFileSync(ADR, "utf8"); // throws (test fails) when the file is missing
  const start = text.indexOf("### Words");
  expect(start, "Words section in the ADR").toBeGreaterThanOrEqual(0);
  const rows: Row[] = [];
  for (const line of text.slice(start).split("\n")) {
    if (!line.startsWith("|")) continue;
    const cells = line.split("|").slice(1, -1).map((c) => c.trim());
    if (cells.length !== 3 || cells[0] === "Key" || /^-+$/.test(cells[0])) continue;
    rows.push({ key: cells[0], nl: cells[1], en: cells[2] });
  }
  return rows;
}

/** Table key -> the web client's string; templates keep their {date} / {n} / {version} placeholders and the page fills them. */
const CLIENT: Record<string, (d: Dict) => string> = {
  "security.title": (d) => d.admin.security.title,
  "security.intro": (d) => d.admin.security.intro,
  "security.guide.disk": (d) => d.admin.security.guide.disk,
  "security.guide.https": (d) => d.admin.security.guide.https,
  "security.guide.loginRole": (d) => d.admin.security.guide.loginRole,
  "security.guide.backup": (d) => d.admin.security.guide.backup,
  "security.guide.version": (d) => d.admin.security.guide.version,
  "security.summary.ok": (d) => d.admin.security.summary.ok,
  "security.summary.actOne": (d) => d.admin.security.summary.actOne,
  "security.summary.act": (d) => d.admin.security.summary.act,
  "security.summary.unknown": (d) => d.admin.security.summary.unknown,
  "security.state.ok": (d) => d.admin.security.state.ok,
  "security.state.act": (d) => d.admin.security.state.act,
  "security.state.unknown": (d) => d.admin.security.state.unknown,
  "security.state.notAvailable": (d) => d.admin.security.state.notAvailable,
  "security.unknownState": (d) => d.admin.security.unknownState,
  "security.https.title": (d) => d.admin.security.https.title,
  "security.https.ok": (d) => d.admin.security.https.ok,
  "security.https.act": (d) => d.admin.security.https.act,
  "security.https.unknown": (d) => d.admin.security.https.unknown,
  "security.loginRole.title": (d) => d.admin.security.loginRole.title,
  "security.loginRole.ok": (d) => d.admin.security.loginRole.ok,
  "security.loginRole.act": (d) => d.admin.security.loginRole.act,
  "security.loginRole.unknown": (d) => d.admin.security.loginRole.unknown,
  "security.backup.title": (d) => d.admin.security.backup.title,
  "security.backup.ok": (d) => d.admin.security.backup.ok,
  "security.backup.act": (d) => d.admin.security.backup.act,
  "security.backup.unknown": (d) => d.admin.security.backup.unknown,
  "security.secondFactor.title": (d) => d.admin.security.secondFactor.title,
  "security.secondFactor.notAvailable": (d) => d.admin.security.secondFactor.notAvailable,
  "security.version.title": (d) => d.admin.security.version.title,
  "security.version.text": (d) => d.admin.security.version.text,
};

describe("ADR 0046 Words parity (web)", () => {
  const rows = parseWords();

  it("parses the whole table (and fails on 0 rows)", () => {
    expect(rows.length).toBeGreaterThan(0);
    expect(rows.length).toBe(Object.keys(CLIENT).length);
  });

  it("every row is a web string under test, and none of ours is gone from the ADR", () => {
    for (const r of rows) expect(r.key in CLIENT, `unhandled Words row ${r.key}`).toBe(true);
    for (const key of Object.keys(CLIENT)) expect(rows.some((r) => r.key === key), `row ${key} is gone from the ADR`).toBe(true);
  });

  for (const lang of ["nl", "en"] as Lang[]) {
    it(`${lang}: every web string equals the table`, () => {
      for (const r of rows) expect(CLIENT[r.key](dictionaries[lang]), `${lang} ${r.key}`).toBe(r[lang]);
    });
  }
});
