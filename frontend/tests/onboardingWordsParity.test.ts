// ADR 0033 section 12 (words: the flow and Functies): the web copies every row verbatim into
// `dictionaries[lang].onboarding`. The no-Garmin screens read `fn.bodyData` and `fn.error.GARMIN_CONNECTED` from it.
// The test parses the ADR's tables and FAILS (never skips) when the file or the section is missing or yields no rows.
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { describe, expect, it } from "vitest";
import { dictionaries } from "@/lib/i18n";
import type { Lang } from "@/lib/i18n";
import { sendsText } from "@/lib/consent";
import { decodeAdrCell } from "./adrCell";

const FILE = resolve(__dirname, "../../docs/adr/0033-onboarding-and-functions.md");
const text = readFileSync(FILE, "utf8"); // throws (the test fails) when the ADR is missing

function table(): Record<string, { nl: string; en: string }> {
  const start = text.indexOf("### 12. Words: the flow and Functies");
  const end = text.indexOf("### 13. ");
  expect(start, "section 12 in ADR 0033").toBeGreaterThanOrEqual(0);
  expect(end, "section 13 after it").toBeGreaterThan(start);
  const rows: Record<string, { nl: string; en: string }> = {};
  for (const line of text.slice(start, end).split("\n")) {
    if (!line.startsWith("|")) continue;
    const c = line.split("|").slice(1, -1).map((x) => x.trim());
    if (c.length !== 3 || c[0] === "key" || /^-+$/.test(c[0])) continue;
    rows[c[0]] = { nl: decodeAdrCell(c[1]), en: decodeAdrCell(c[2]) };
  }
  return rows;
}

describe("ADR 0033 section 12 words parity (web)", () => {
  const rows = table();

  it("parses the whole table (a missing or empty table fails, never skips)", () => {
    expect(Object.keys(rows).length).toBeGreaterThanOrEqual(100);
    expect(Object.keys(rows)).toContain("fn.bodyData");
    expect(Object.keys(rows)).toContain("fn.error.GARMIN_CONNECTED");
  });

  for (const lang of ["nl", "en"] as Lang[]) {
    const words = () => dictionaries[lang].onboarding.words as Record<string, string>;
    it(`${lang}: every row is in the dictionary, verbatim`, () => {
      for (const [key, row] of Object.entries(rows)) expect(words()[key], `${lang} ${key}`).toBe(row[lang]);
    });
    it(`${lang}: the dictionary has no key the table lacks`, () => {
      for (const key of Object.keys(words())) expect(rows[key], `${lang} ${key} is not in ADR 0033 section 12`).toBeDefined();
    });
  }
});

// ADR 0033 section 3.4: the twelve parts of 12.4, joined with ", " and the last with " " + list.and + " ", ARE ADR 0021's
// `optin.sends` (section 10). Both texts come from the ADR tables (the \uXXXX escapes decoded), never from the dictionaries.
describe("ADR 0033 section 12.4: the twelve consent parts compose to ADR 0021's optin.sends", () => {
  const PARTS = ["RECOVERY", "FEEL", "WORKOUTS", "WEIGHT", "SPOTS", "JOURNAL", "GOALS", "FREE_TIME", "RECIPES", "FOOD", "ESTIMATES", "CHAT"] as const;
  const rows = table();
  const adr21 = readFileSync(resolve(__dirname, "../../docs/adr/0021-week-planner-coach.md"), "utf8"); // throws when missing
  const sends = (): { nl: string; en: string } => {
    const line = adr21.split("\n").find((l) => l.startsWith("| optin.sends |"));
    expect(line, "optin.sends row in ADR 0021 section 10").toBeDefined();
    const c = (line as string).split("|").slice(1, -1).map((x) => x.trim());
    return { nl: decodeAdrCell(c[1]), en: decodeAdrCell(c[2]) };
  };

  for (const lang of ["nl", "en"] as Lang[]) {
    it(`${lang}: the parts joined with ", " and list.and equal optin.sends`, () => {
      const parts = PARTS.map((p) => rows[`optin.part.${p}`]?.[lang]);
      expect(parts.every((p) => typeof p === "string" && p.length > 0)).toBe(true);
      const and = rows["list.and"][lang];
      const composed = `${parts.slice(0, -1).join(", ")} ${and} ${parts[parts.length - 1]}`;
      expect(composed).toBe(sends()[lang]);
    });
    it(`${lang}: the code (sendsText over all twelve parts) gives the same text`, () => {
      expect(sendsText(dictionaries[lang].onboarding.words, [...PARTS])).toBe(sends()[lang]);
    });
    it(`${lang}: E54, Weekplan and Eten off: GOALS before the last part reads as its beforeLast variant, from the ADR cells`, () => {
      const left = PARTS.filter((p) => !["FREE_TIME", "RECIPES", "FOOD", "ESTIMATES"].includes(p));
      const cell = (p: string) => rows[`optin.part.${p}`][lang];
      const expected = [...left.slice(0, -2).map(cell), rows["optin.part.GOALS.beforeLast"][lang], cell("CHAT")];
      const and = rows["list.and"][lang];
      expect(sendsText(dictionaries[lang].onboarding.words, [...left])).toBe(`${expected.slice(0, -1).join(", ")} ${and} ${expected[expected.length - 1]}`);
    });
    it(`${lang}: E52, the composed Details line with both kinds equals notify.details.sub`, () => {
      const n = dictionaries[lang].notify;
      const o = dictionaries[lang].onboarding.words;
      const list = `${n["notify.type.T1"]} ${o["list.and"]} ${n["notify.type.T5"]}`;
      expect(o["fn.notify.details"].replace("{list}", list)).toBe(n["notify.details.sub"]);
    });
  }
});
