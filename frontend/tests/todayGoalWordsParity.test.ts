// ADR 0024 section 4.5 (B6): the four Vandaag words are copied verbatim into the web status dictionaries. The test parses the
// table from the ADR file and FAILS (never skips) when the file, the section or a row is missing.
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { describe, expect, it } from "vitest";
import { dictionaries } from "@/lib/i18n";
import type { Lang } from "@/lib/i18n";

function rows(): Record<string, { nl: string; en: string }> {
  const text = readFileSync(resolve(__dirname, "../../docs/adr/0024-app-redesign.md"), "utf8");
  const from = text.indexOf("### 4.5");
  expect(from, "section 4.5 in ADR 0024").toBeGreaterThanOrEqual(0);
  const to = text.indexOf("## 5.", from);
  const out: Record<string, { nl: string; en: string }> = {};
  for (const line of text.slice(from, to < 0 ? undefined : to).split("\n")) {
    if (!line.startsWith("|")) continue;
    const c = line.split("|").slice(1, -1).map((x) => x.trim());
    if (c.length === 3 && c[0].startsWith("today.")) out[c[0]] = { nl: c[1], en: c[2] };
  }
  return out;
}

describe("ADR 0024 section 4.5 words parity (web)", () => {
  const table = rows();
  it("parses exactly the four rows", () => {
    expect(Object.keys(table).sort()).toEqual(["today.goal.reached", "today.goal.toGo", "today.more", "today.more.sub"]);
  });
  for (const lang of ["nl", "en"] as Lang[]) {
    it(`${lang}: the dictionary equals the ADR rows, verbatim`, () => {
      const g = dictionaries[lang].status.todayGoal;
      expect(g.toGo).toBe(table["today.goal.toGo"][lang]);
      expect(g.reached).toBe(table["today.goal.reached"][lang]);
      expect(g.more).toBe(table["today.more"][lang]);
      expect(g.moreSub).toBe(table["today.more.sub"][lang]);
    });
  }
});
