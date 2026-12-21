// ADR 0029 section 6 "Words": the web copies every row verbatim. Parses the table from the ADR and FAILS (never skips)
// when the file or the table is missing (retro 019 E3).
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { describe, expect, it } from "vitest";
import { dictionaries } from "@/lib/i18n";
import type { Lang } from "@/lib/i18n";

function rows(): Record<string, { nl: string; en: string }> {
  const text = readFileSync(resolve(__dirname, "../../docs/adr/0029-food-from-a-photo.md"), "utf8");
  const from = text.indexOf("- Words (both clients");
  expect(from, "the words table in ADR 0029").toBeGreaterThanOrEqual(0);
  const out: Record<string, { nl: string; en: string }> = {};
  for (const line of text.slice(from).split("\n")) {
    if (!line.startsWith("|")) continue;
    const c = line.split("|").slice(1, -1).map((x) => x.trim());
    if (c.length !== 3 || c[0] === "key" || /^-+$/.test(c[0])) continue;
    out[c[0]] = { nl: c[1], en: c[2] };
  }
  return out;
}

describe("ADR 0029 words parity (web)", () => {
  const table = rows();
  it("parses the fifteen rows", () => {
    expect(Object.keys(table)).toHaveLength(15);
  });
  for (const lang of ["nl", "en"] as Lang[]) {
    it(`${lang}: every row is in the photo dictionary, verbatim, and nothing else`, () => {
      const words = dictionaries[lang].photo.words as Record<string, string>;
      for (const [key, v] of Object.entries(table)) expect(words[key], `${lang} ${key}`).toBe(v[lang]);
      expect(Object.keys(words).sort()).toEqual(Object.keys(table).sort());
    });
  }
});
