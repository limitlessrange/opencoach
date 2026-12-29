// ADR 0042: the fixed server shapes (docs/adr/0042-fixtures/*.json) decode into the client types, and the pure helpers show the server's
// numbers (section 7 reference values, N13, N17), the chip words and the curated soft hyphens (N19).
import { readdirSync, readFileSync } from "node:fs";
import { resolve } from "node:path";
import { describe, expect, it } from "vitest";
import type { FoodDay, FoodEntry, FoodEntryInput, FoodEntryPatch, FoodEstimate, Nova, NovaDay } from "@/lib/api";
import { dictionaries } from "@/lib/i18n";
import { barFill, chipOf, makeNovaWords, novaDayViewOf, plainNova, softBreaks } from "@/lib/nova";

const DIR = resolve(__dirname, "../../../docs/adr/0042-fixtures");
const read = <T,>(name: string): T => JSON.parse(readFileSync(resolve(DIR, name), "utf8")) as T;
const NL = makeNovaWords(dictionaries.nl);
const EN = makeNovaWords(dictionaries.en);
const NBSP = String.fromCharCode(0xa0);
const SHY = String.fromCharCode(0xad);

const dayWith = (nova: Partial<NovaDay> | null): Pick<FoodDay, "nova"> => ({
  nova: nova === null ? null : { state: "PARTIAL", counted: 4, kcal: 571, knownKcal: 491, upfKcal: 139, percent: 24, knownPercent: 86, ...nova },
});

describe("the ADR 0042 fixtures decode into the client types", () => {
  const files = readdirSync(DIR).filter((f) => f.endsWith(".json")).sort();
  it("lists the nine fixture files", () => {
    expect(files).toEqual(["entry-patch-nova-clear.json", "entry-patch-nova.json", "entry-post-estimate.json", "entry.json", "estimate-photo.json", "food-day-full.json", "food-day-none-known.json", "food-day-partial.json", "product.json"]);
  });
  it("every nova object is {group 1..4, source} and every day block has the seven keys", () => {
    const walk = (node: unknown, file: string): void => {
      if (Array.isArray(node)) return node.forEach((n) => walk(n, file));
      if (node && typeof node === "object") {
        for (const [k, v] of Object.entries(node)) {
          if (k === "nova" && v && file.startsWith("entry-patch")) expect(Object.keys(v)).toEqual(["group"]);
          else if (k === "nova" && v && "state" in v) expect(Object.keys(v).sort(), file).toEqual(["counted", "kcal", "knownKcal", "knownPercent", "percent", "state", "upfKcal"]);
          else if (k === "nova" && v) {
            const n = v as Nova;
            expect([1, 2, 3, 4], file).toContain(n.group);
            expect(["OFF", "ESTIMATE", "USER"], file).toContain(n.source);
          }
          walk(v, file);
        }
      }
    };
    for (const f of files) walk(read(f), f);
  });
  it("entry.json, the estimate items and the POST body carry nova; a null one decodes as null", () => {
    expect(read<FoodEntry>("entry.json").nova).toEqual({ group: 4, source: "ESTIMATE" });
    expect(read<FoodEstimate>("estimate-photo.json").items.map((i) => i.nova)).toEqual([{ group: 4, source: "OFF" }, { group: 1, source: "ESTIMATE" }, null]);
    expect(read<FoodEntryInput>("entry-post-estimate.json").nova).toEqual({ group: 4, source: "ESTIMATE" });
    expect(read<FoodEntryPatch>("entry-patch-nova.json").nova).toEqual({ group: 3 });
    expect(read<FoodEntryPatch>("entry-patch-nova-clear.json").nova).toEqual({ group: null });
  });
  it("the three day blocks are the server's reference values (24/86, 35/100, none)", () => {
    expect(read<FoodDay>("food-day-partial.json").nova).toEqual({ state: "PARTIAL", counted: 4, kcal: 571, knownKcal: 491, upfKcal: 139, percent: 24, knownPercent: 86 });
    expect(read<FoodDay>("food-day-full.json").nova).toEqual({ state: "FULL", counted: 2, kcal: 399, knownKcal: 399, upfKcal: 139, percent: 35, knownPercent: 100 });
    expect(read<FoodDay>("food-day-none-known.json").nova).toEqual({ state: "NONE", counted: 1, kcal: 80, knownKcal: 0, upfKcal: 0, percent: null, knownPercent: 0 });
  });
});

describe("the day view shows the server's numbers", () => {
  it("PARTIAL (24 / 86): 'Minstens 24 %', the bar draws 24, coverage 86 %", () => {
    const v = novaDayViewOf(read<FoodDay>("food-day-partial.json"), NL);
    expect(v).toMatchObject({ state: "PARTIAL", title: "Ultrabewerkt eten", bar: 24 });
    expect(v?.main).toBe(`Minstens 24${NBSP}% van je kcal kwam uit ultrabewerkt eten`);
    expect(v?.coverage).toBe(`NOVA-groep bekend voor 86${NBSP}% van je kcal`);
  });
  it("FULL (35): the share line and 'voor al je kcal', in English too", () => {
    const v = novaDayViewOf(read<FoodDay>("food-day-full.json"), NL);
    expect(v?.main).toBe(`35${NBSP}% van je kcal kwam uit ultrabewerkt eten`);
    expect(v?.coverage).toBe("NOVA-groep bekend voor al je kcal");
    expect(v?.bar).toBe(35);
    expect(novaDayViewOf(read<FoodDay>("food-day-full.json"), EN)?.main).toBe(`35${NBSP}% of your kcal came from ultra-processed food`);
  });
  it("NONE: only food.nova.none, no bar, no coverage", () => {
    const v = novaDayViewOf(read<FoodDay>("food-day-none-known.json"), NL);
    expect(v?.main).toBe(dictionaries.nl.nova.words["food.nova.none"]);
    expect(v).toMatchObject({ state: "NONE", bar: null, coverage: null });
  });
  it("N13: a day of 0 kcal is a NONE block (kcal 0, percent null) and reads food.nova.none", () => {
    const v = novaDayViewOf(dayWith({ state: "NONE", counted: 2, kcal: 0, knownKcal: 0, upfKcal: 0, percent: null, knownPercent: 0 }), NL);
    expect(v).toMatchObject({ state: "NONE", main: dictionaries.nl.nova.words["food.nova.none"], bar: null });
  });
  it("0 %: FULL says zeroFull and PARTIAL (upfKcal 0) zeroPartial, neither draws a bar", () => {
    expect(novaDayViewOf(dayWith({ state: "FULL", upfKcal: 0, percent: 0, knownPercent: 100 }), NL)).toMatchObject({ main: "Geen ultrabewerkt eten op deze dag", bar: null });
    expect(novaDayViewOf(dayWith({ upfKcal: 0, percent: 0, knownPercent: 60 }), NL)).toMatchObject({ main: "Geen ultrabewerkt eten bij wat bekend is", bar: null });
  });
  it("N17: a missing or null block and a state this client does not know draw no section", () => {
    expect(novaDayViewOf({}, NL)).toBeNull();
    expect(novaDayViewOf(dayWith(null), NL)).toBeNull();
    expect(novaDayViewOf(dayWith({ state: "SOMETHING_NEW" as NovaDay["state"] }), NL)).toBeNull();
  });
  it("N17: FULL or PARTIAL without a percent reads as NONE", () => {
    expect(novaDayViewOf(dayWith({ state: "FULL", percent: null }), NL)).toMatchObject({ state: "NONE", bar: null });
    expect(novaDayViewOf(dayWith({ state: "PARTIAL", percent: null }), NL)).toMatchObject({ state: "NONE", coverage: null });
  });
  it("N17: a PARTIAL block without a usable knownPercent reads as NONE, never 'NaN'", () => {
    for (const bad of [undefined, null, Number.NaN, Number.POSITIVE_INFINITY]) {
      const v = novaDayViewOf(dayWith({ knownPercent: bad as unknown as number }), NL);
      expect(v).toMatchObject({ state: "NONE", bar: null, coverage: null, main: dictionaries.nl.nova.words["food.nova.none"] });
    }
    const raw = dayWith({});
    delete (raw.nova as Partial<NovaDay>).knownPercent;
    const v = novaDayViewOf(raw, NL);
    expect(v?.state).toBe("NONE");
    expect(`${v?.main} ${v?.coverage}`).not.toContain("NaN");
  });
  it("a PARTIAL block with no ultra-processed kcal at all (upfKcal 0 or below) says zeroPartial", () => {
    expect(novaDayViewOf(dayWith({ upfKcal: -1, percent: 0, knownPercent: 60 }), NL)?.main).toBe("Geen ultrabewerkt eten bij wat bekend is");
  });
  it("the share's number with its percent sign is the strong part of the main line; NONE has none", () => {
    const v = novaDayViewOf(dayWith({}), NL);
    expect(v?.strong).toEqual([`24${NBSP}%`]);
    expect(v?.main).toContain(v?.strong[0]);
    expect(novaDayViewOf(read<FoodDay>("food-day-full.json"), NL)?.strong).toEqual([`35${NBSP}%`]);
    expect(novaDayViewOf(read<FoodDay>("food-day-none-known.json"), NL)?.strong).toEqual([]);
  });
  it("the bar is the server's percent with the sliver floor (1 % draws 2 %), capped at 100", () => {
    expect(novaDayViewOf(dayWith({ percent: 1 }), NL)?.bar).toBe(2);
    expect(novaDayViewOf(dayWith({ percent: 99 }), NL)?.bar).toBe(99);
    expect(barFill(100)).toBe(100);
  });
  it("the explain rows weight the part up to the colon", () => {
    const rows = novaDayViewOf(dayWith({}), NL)?.explain ?? [];
    expect(rows.map((r) => r.lead)).toEqual(["1 Onbewerkt of weinig bewerkt:", "2 Keukeningrediënten:", "3 Bewerkt:", "4 Ultrabewerkt:"]);
    expect(rows[3].rest.startsWith(" in de fabriek")).toBe(true);
  });
});

describe("the chip", () => {
  it("OFF and USER read 'NOVA 4', ESTIMATE '± NOVA 4'; the spoken text has the group name and 'geschat'", () => {
    expect(chipOf({ group: 4, source: "OFF" }, NL)).toEqual({ text: "NOVA 4", spoken: "NOVA-groep 4, Ultrabewerkt" });
    expect(chipOf({ group: 1, source: "USER" }, NL)?.text).toBe("NOVA 1");
    expect(chipOf({ group: 4, source: "ESTIMATE" }, NL)).toEqual({ text: "± NOVA 4", spoken: "NOVA-groep 4, Ultrabewerkt, geschat" });
    expect(chipOf({ group: 2, source: "ESTIMATE" }, EN)?.spoken).toBe("NOVA group 2, Culinary ingredient, estimated");
  });
  it("no chip for null, undefined, an unknown source (N17) or a group outside 1..4", () => {
    expect(chipOf(null, NL)).toBeNull();
    expect(chipOf(undefined, NL)).toBeNull();
    expect(chipOf({ group: 4, source: "FUTURE" as Nova["source"] }, NL)).toBeNull();
    expect(chipOf({ group: 5, source: "OFF" }, NL)).toBeNull();
    expect(chipOf({ group: 0, source: "OFF" }, NL)).toBeNull();
  });
});

describe("soft hyphens (N19)", () => {
  it("breaks only at on·be·werkt, ultra·bewerkt and keuken·ingrediënt, never touches plain text", () => {
    expect(softBreaks("Onbewerkt")).toBe(`On${SHY}be${SHY}werkt`);
    expect(softBreaks("ultrabewerkt eten")).toBe(`ultra${SHY}bewerkt eten`);
    expect(softBreaks("Keukeningrediënten")).toBe(`Keuken${SHY}ingrediënten`);
    expect(softBreaks("Bewerkt: olie")).toBe("Bewerkt: olie");
    expect(plainNova(softBreaks("Ultrabewerkt"))).toBe("Ultrabewerkt");
  });
});
