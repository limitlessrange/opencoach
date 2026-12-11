// ADR 0024 section 4.3 "Words (both clients; verbatim + parity)": FAILS (never skips) when the file or the table is missing.
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { describe, expect, it } from "vitest";
import { dictionaries } from "@/lib/i18n";

const ADR = resolve(__dirname, "../../docs/adr/0024-app-redesign.md");

function rows(): { key: string; nl: string; en: string }[] {
  const text = readFileSync(ADR, "utf8");
  const start = text.indexOf("### 4.3");
  const end = text.indexOf("## 5. Consequences");
  expect(start).toBeGreaterThanOrEqual(0);
  expect(end).toBeGreaterThan(start);
  const out: { key: string; nl: string; en: string }[] = [];
  for (const line of text.slice(start, end).split("\n")) {
    if (!line.startsWith("|")) continue;
    const c = line.split("|").slice(1, -1).map((x) => x.trim());
    if (c.length === 3 && c[0].startsWith("checkin.")) out.push({ key: c[0], nl: c[1], en: c[2] });
  }
  return out;
}

describe("ADR 0024 4.3 check-in words parity (web)", () => {
  const table = rows();
  it("parses both rows", () => {
    expect(table.map((r) => r.key)).toEqual(["checkin.askCoach", "checkin.self"]);
  });
  for (const lang of ["nl", "en"] as const) {
    it(`${lang}: every row is in the status dictionary, verbatim`, () => {
      const checkin = dictionaries[lang].status.checkin as Record<string, unknown>;
      for (const r of table) expect(checkin[r.key.slice("checkin.".length)], `${lang} ${r.key}`).toBe(r[lang]);
    });
  }
});
