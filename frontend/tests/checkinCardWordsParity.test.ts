// ADR 0025 A10.6(a): the answer words the server renders for CHECKIN cards are copied verbatim into the web dictionaries.
// FAILS (never skips) when the file or the rows are missing.
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { describe, expect, it } from "vitest";
import { dictionaries } from "@/lib/i18n";

const ADR = resolve(__dirname, "../../docs/adr/0025-coach-as-hub.md");

function rows(): { key: string; nl: string; en: string }[] {
  const out: { key: string; nl: string; en: string }[] = [];
  for (const line of readFileSync(ADR, "utf8").split("\n")) {
    if (!line.startsWith("|")) continue;
    const c = line.split("|").slice(1, -1).map((x) => x.trim());
    if (c.length === 3 && /^(checkin\.(energy|answer)|body\.(kind|severity))\./.test(c[0])) out.push({ key: c[0], nl: c[1], en: c[2] });
  }
  return out;
}

describe("ADR 0025 A10 check-in card words parity (web)", () => {
  const table = rows();
  it("parses all 15 rows", () => {
    expect(table).toHaveLength(15);
  });
  for (const lang of ["nl", "en"] as const) {
    it(`${lang}: energy, answer, kind and severity words equal the ADR rows`, () => {
      const d = dictionaries[lang];
      const home = d.home as unknown as { checkIn: { answer: Record<string, string> }; kind: Record<string, string>; severity: Record<string, string> };
      for (const r of table) {
        const [group, name] = [r.key.split(".").slice(0, 2).join("."), r.key.split(".")[2]];
        const got =
          group === "checkin.energy" ? d.v2.energyWords[Number(name) - 1] : group === "checkin.answer" ? home.checkIn.answer[name] : group === "body.kind" ? home.kind[name] : home.severity[name];
        expect(got, `${lang} ${r.key}`).toBe(r[lang]);
      }
    });
  }
});
