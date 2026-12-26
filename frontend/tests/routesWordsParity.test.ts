// ADR 0046 section 2.4 "Words" (#41): the web copies the five strings of the table verbatim. The test parses the table from the ADR and FAILS
// (never skips) when the file or the rows are missing.
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { describe, expect, it } from "vitest";
import { dictionaries, type Dict, type Lang } from "@/lib/i18n";

const ADR = resolve(__dirname, "../../docs/adr/0046-less-data-to-leak.md");

function rows(): { key: string; nl: string; en: string }[] {
  const text = readFileSync(ADR, "utf8");
  const out: { key: string; nl: string; en: string }[] = [];
  for (const line of text.split("\n")) {
    const cells = line.trim().startsWith("|") ? line.trim().split("|").slice(1, -1).map((c) => c.trim()) : [];
    if (cells.length === 3 && /^routes?\./.test(cells[0])) out.push({ key: cells[0], nl: cells[1], en: cells[2] });
  }
  return out;
}

const client: Record<string, (d: Dict) => string> = {
  "route.cut": (d) => d.workouts.route.cut,
  "routes.title": (d) => d.keep.routes.title,
  "routes.note": (d) => d.keep.routes.note,
  "routes.confirm": (d) => d.keep.routes.confirm,
  "routes.confirmVerb": (d) => d.keep.routes.confirmVerb,
};

describe("ADR 0046 section 2.4 words parity (web)", () => {
  it("the table holds exactly the five keys the web draws", () => {
    expect(rows().map((r) => r.key).sort()).toEqual(Object.keys(client).sort());
  });
  it.each(["nl", "en"] as Lang[])("%s: every string is the table's, verbatim", (lang) => {
    for (const r of rows()) expect(client[r.key](dictionaries[lang]), r.key).toBe(r[lang]);
  });
});
