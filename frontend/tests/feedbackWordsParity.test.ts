// ADR 0032 section 8.1: the web copies every row verbatim. Parses the table between `#### 8.1` and `#### 8.2` and FAILS
// (never skips) when the file or the table is missing.
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { describe, expect, it } from "vitest";
import { dictionaries } from "@/lib/i18n";
import type { Lang } from "@/lib/i18n";

function rows(): Record<string, { nl: string; en: string }> {
  const text = readFileSync(resolve(__dirname, "../../docs/adr/0032-feedback-to-github.md"), "utf8");
  const from = text.indexOf("#### 8.1");
  const to = text.indexOf("#### 8.2");
  expect(from, "ADR 0032 section 8.1").toBeGreaterThanOrEqual(0);
  expect(to, "ADR 0032 section 8.2").toBeGreaterThan(from);
  const out: Record<string, { nl: string; en: string }> = {};
  for (const line of text.slice(from, to).split("\n")) {
    if (!line.startsWith("|")) continue;
    const c = line.split("|").slice(1, -1).map((x) => x.trim());
    if (c.length !== 3 || c[0] === "key" || /^-+$/.test(c[0])) continue;
    out[c[0]] = { nl: c[1], en: c[2] };
  }
  return out;
}

describe("ADR 0032 words parity (web)", () => {
  const table = rows();
  it("parses the twenty rows", () => {
    expect(Object.keys(table)).toHaveLength(20);
  });
  for (const lang of ["nl", "en"] as Lang[]) {
    it(`${lang}: every row is in the feedback dictionary, verbatim, and nothing else`, () => {
      const words = dictionaries[lang].feedback.words as Record<string, string>;
      for (const [key, v] of Object.entries(table)) expect(words[key], `${lang} ${key}`).toBe(v[lang]);
      expect(Object.keys(words).sort()).toEqual(Object.keys(table).sort());
    });
  }
});
