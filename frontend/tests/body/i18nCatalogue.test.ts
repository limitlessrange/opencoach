import { readFileSync } from "node:fs";
import { join } from "node:path";
import { describe, expect, it } from "vitest";
import { WINDOWS, partName } from "@/components/body/body-parts";
import { dictionaries, setActiveLang } from "@/lib/i18n";
import { partLabel, partPhrase } from "@/lib/bodyParts";

const ADR_IDS: string[] = (JSON.parse(readFileSync(join(__dirname, "../../../docs/adr/0009-body-parts.json"), "utf8")) as { parts: { id: string }[] }).parts.map((p) => p.id);
const keyOf = (id: string) => id.replace(/-(left|right)$/, "");
const KEYS = [...new Set(ADR_IDS.map(keyOf))];

describe("body part labels in both languages", () => {
  it.each(["nl", "en"] as const)("%s has a muscle entry for every catalogue key and nothing else", (lang) => {
    const muscles = dictionaries[lang].home.parts.muscles as Record<string, { name: string; plain?: string }>;
    expect(Object.keys(muscles).sort()).toEqual([...KEYS].sort());
    for (const key of KEYS) expect(muscles[key].name.trim(), `${lang} ${key}`).not.toBe("");
  });

  it("nl and en list the same ids, hints and zoom windows", () => {
    const m = (l: "nl" | "en") => dictionaries[l].home.parts.muscles as Record<string, { name: string; plain?: string }>;
    for (const key of KEYS) expect(Boolean(m("nl")[key].plain), key).toBe(Boolean(m("en")[key].plain));
    expect(Object.keys(dictionaries.nl.home.parts.windows).sort()).toEqual(Object.keys(dictionaries.en.home.parts.windows).sort());
    expect(Object.keys(dictionaries.nl.home.parts.windows).sort()).toEqual(WINDOWS.map((w) => w.key).sort());
  });

  it.each(["nl", "en"] as const)("%s labels all 70 ids, sided ones by side, none left as an id", (lang) => {
    setActiveLang(lang);
    for (const id of ADR_IDS) {
      expect(partName(id), `${lang} ${id}`).not.toBe(id);
      expect(partLabel(id), `${lang} ${id}`).toBe(partPhrase(id).charAt(0).toUpperCase() + partPhrase(id).slice(1));
    }
    const sided = ADR_IDS.filter((id) => /-(left|right)$/.test(id));
    expect(sided.length).toBe(66);
    const left = lang === "nl" ? /^Linker/ : /^Left/;
    const right = lang === "nl" ? /^Rechter/ : /^Right/;
    for (const id of sided) expect(partName(id), id).toMatch(id.endsWith("-left") ? left : right);
  });

  it("the two languages differ for the same id", () => {
    setActiveLang("nl");
    const nl = ADR_IDS.map(partName);
    setActiveLang("en");
    const en = ADR_IDS.map(partName);
    expect(nl).toHaveLength(70);
    expect(nl.filter((n, i) => n === en[i])).toEqual([]);
  });
});
