// ADR 0021 section 10 "Words": the web client copies every row verbatim. The test parses the table from the ADR file and
// FAILS (never skips) when the file is missing or yields no rows (retro 019 E3).
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { describe, expect, it } from "vitest";
import { dictionaries } from "@/lib/i18n";
import type { Lang } from "@/lib/i18n";
import { fill } from "@/lib/planWords";

const ADR = resolve(__dirname, "../../docs/adr/0021-week-planner-coach.md");

function parseWords(): { key: string; nl: string; en: string }[] {
  const text = readFileSync(ADR, "utf8"); // throws (test fails) when the file is missing
  const start = text.indexOf("## 10. Words");
  const end = text.indexOf("## 11. Clients");
  expect(start, "section 10 in the ADR").toBeGreaterThanOrEqual(0);
  expect(end, "section 11 in the ADR").toBeGreaterThan(start);
  const rows: { key: string; nl: string; en: string }[] = [];
  for (const line of text.slice(start, end).split("\n")) {
    if (!line.startsWith("|")) continue;
    const c = line.split("|").slice(1, -1).map((x) => x.trim());
    if (c.length !== 3 || c[0] === "key" || /^-+$/.test(c[0])) continue;
    rows.push({ key: c[0], nl: c[1], en: c[2] });
  }
  return rows;
}

describe("ADR 0021 section 10 words parity (web)", () => {
  const rows = parseWords();

  it("parses the whole table", () => {
    expect(rows.length).toBeGreaterThan(200);
  });

  for (const lang of ["nl", "en"] as Lang[]) {
    const words = dictionaries[lang].week.words as Record<string, string>;
    it(`${lang}: every ADR row is in the dictionary, verbatim`, () => {
      for (const r of rows) expect(words[r.key], `${lang} ${r.key}`).toBe(r[lang]);
    });
    it(`${lang}: the dictionary has no key the ADR table lacks`, () => {
      const keys = new Set(rows.map((r) => r.key));
      for (const k of Object.keys(words)) expect(keys.has(k), `${lang} ${k} is not in the ADR`).toBe(true);
    });
  }

  it("resolves templates: optional parts drop out when empty, placeholders fill", () => {
    const line = dictionaries.nl.week.words["workout.line"];
    expect(fill(line, { intensity: "Zwaar", minutes: "90 min", fixed: "vaste training", "status.inline": "" })).toBe("Zwaar · 90 min · vaste training");
    expect(fill(line, { intensity: "Rustig", minutes: "30 min", fixed: "", "status.inline": "✓ gedaan" })).toBe("Rustig · 30 min · ✓ gedaan");
    expect(fill(dictionaries.nl.week.words["proposal.item"], { start: "19:30", name: "Basketbal", intensity: "Gewoon", minutes: "60 min" })).toBe("19:30 Basketbal · Gewoon · 60 min");
    expect(fill(dictionaries.nl.week.words["proposal.item"], { day: "Vandaag", start: "19:30", name: "X", intensity: "Y", minutes: "Z" })).toBe("Vandaag 19:30 X · Y · Z");
  });
});
