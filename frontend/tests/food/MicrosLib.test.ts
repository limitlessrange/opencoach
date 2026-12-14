// ADR 0041: the fixed server shapes (docs/adr/0041-fixtures/*.json) decode into the client types and the client's copy of section 1 agrees
// with them; the pure helpers (scale, followKcal, number format, day view states, item rows).
import { readdirSync, readFileSync } from "node:fs";
import { resolve } from "node:path";
import { beforeEach, describe, expect, it } from "vitest";
import type { FoodDay, FoodEntry, FoodEntryInput, FoodEstimate } from "@/lib/api";
import { dictionaries, setActiveLang } from "@/lib/i18n";
import { plainText } from "@/lib/food";
import { cleanMicros, dayView, dayViewOf, followKcal, itemRows, itemToggle, makeMicrosWords, MICRO_SET, microAmount, scaleMicros, weightedParts } from "@/lib/micros";

const DIR = resolve(__dirname, "../../../docs/adr/0041-fixtures");
const read = <T,>(name: string): T => JSON.parse(readFileSync(resolve(DIR, name), "utf8")) as T;

beforeEach(() => setActiveLang("nl"));
const M = () => makeMicrosWords(dictionaries.nl);
const ME = () => makeMicrosWords(dictionaries.en);

describe("the ADR 0041 fixtures decode into the client types", () => {
  it("every fixture file parses and every micros key it carries is an id of section 1", () => {
    const files = readdirSync(DIR).filter((f) => f.endsWith(".json"));
    expect(files.sort()).toEqual(["entry-post-estimate.json", "entry.json", "estimate-photo.json", "food-day-none-known.json", "food-day-partial.json"]);
    const ids = new Set(MICRO_SET.map((d) => d.id));
    const walk = (node: unknown): void => {
      if (Array.isArray(node)) return node.forEach(walk);
      if (node && typeof node === "object") {
        for (const [k, v] of Object.entries(node)) {
          if (k === "micros" && v && !("counted" in (v as object))) for (const id of Object.keys(v as object)) expect(ids.has(id), `${k}.${id}`).toBe(true);
          walk(v);
        }
      }
    };
    for (const f of files) walk(read(f));
  });

  it("entry.json is a FoodEntry with its micros as a plain id to number object", () => {
    const e = read<FoodEntry>("entry.json");
    expect(e.micros).toEqual({ vitaminB12: 3.5, vitaminD: 11.0, phosphorus: 300, potassium: 450, selenium: 30, salt: 0.2 });
    expect(Object.values(e.micros ?? {}).every((v) => typeof v === "number")).toBe(true);
  });

  it("estimate-photo.json: items carry micros or null (never {}), the third item has none", () => {
    const est = read<FoodEstimate>("estimate-photo.json");
    expect(est.items.map((i) => i.micros === null || Object.keys(i.micros ?? {}).length > 0)).toEqual([true, true, true]);
    expect(est.items[2].micros).toBeNull();
    expect(itemToggle(est.items[0].micros, M())).toBe("Vitamines en mineralen · 6 bekend");
    expect(itemToggle(est.items[2].micros, M())).toBeNull();
  });

  it("entry-post-estimate.json is a FoodEntryInput for source ESTIMATE", () => {
    const body = read<FoodEntryInput>("entry-post-estimate.json");
    expect(body.source).toBe("ESTIMATE");
    expect(body.micros).toMatchObject({ vitaminD: 11 });
  });

  it("the day fixtures list all 21 nutrients in section 1 order, with the client's unit, reference and kind (the deferred copy check)", () => {
    for (const name of ["food-day-partial.json", "food-day-none-known.json"]) {
      const d = read<FoodDay>(name);
      expect(d.micros?.nutrients.map((n) => n.id)).toEqual(MICRO_SET.map((x) => x.id));
      for (const n of d.micros?.nutrients ?? []) {
        const def = MICRO_SET.find((x) => x.id === n.id);
        expect({ id: n.id, unit: n.unit, reference: n.reference, kind: n.kind }, `${name} ${n.id}`).toEqual({ id: n.id, unit: def?.unit, reference: def?.reference, kind: def?.kind });
        expect(n.amount === null, `${n.id} amount null with known 0`).toBe(n.known === 0);
        expect(n.percent === null).toBe(n.amount === null);
      }
    }
  });
});

describe("number format (section 8)", () => {
  it("g one decimal; mg and µg one decimal below 10, else whole; a number never parts from its unit", () => {
    expect(plainText(microAmount(0.4, "g", M()))).toBe("0,4 g");
    expect(plainText(microAmount(4.5, "g", M()))).toBe("4,5 g");
    expect(plainText(microAmount(11, "g", M()))).toBe("11,0 g");
    expect(plainText(microAmount(3.5, "ug", M()))).toBe("3,5 µg");
    expect(plainText(microAmount(11, "ug", M()))).toBe("11 µg");
    expect(plainText(microAmount(9.96, "mg", M()))).toBe("10 mg");
    expect(plainText(microAmount(1200, "mg", M()))).toBe("1.200 mg");
    expect(microAmount(310, "mg", M())).toContain(String.fromCharCode(0xa0));
  });
  it("English uses a decimal point", () => {
    setActiveLang("en");
    expect(plainText(microAmount(0.4, "g", ME()))).toBe("0.4 g");
  });
});

describe("scaleMicros and followKcal (V8: the micros follow the kcal)", () => {
  const m = { vitaminC: 120, salt: 0.2 };
  it("scale: new / old amount, rounded to 0.001; same unit only", () => {
    expect(scaleMicros(m, 150, "g", 75, "g")).toEqual({ vitaminC: 60, salt: 0.1 });
    expect(scaleMicros({ iron: 1 }, 3, "g", 1, "g")).toEqual({ iron: 0.333 });
    expect(scaleMicros(m, 150, "g", 150, "g")).toEqual(m);
  });
  it("scale: a unit change, an amount not above 0 or an old amount of 0 drops them", () => {
    expect(scaleMicros(m, 150, "g", 1, "serving")).toBeNull();
    expect(scaleMicros(m, 150, "g", 0, "g")).toBeNull();
    expect(scaleMicros(m, 150, "g", null, "g")).toBeNull();
    expect(scaleMicros(m, 0, "g", 10, "g")).toBeNull();
  });
  it("scale: unknown ids, negatives and junk are ignored; none left = null, never {}", () => {
    expect(cleanMicros({ nonsense: 5, iron: -1, zinc: Number.NaN })).toBeNull();
    expect(scaleMicros({ nonsense: 5 }, 100, "g", 50, "g")).toBeNull();
    expect(scaleMicros(null, 100, "g", 50, "g")).toBeNull();
    expect(scaleMicros({ iron: 2, nonsense: 5 }, 100, "g", 50, "g")).toEqual({ iron: 1 });
  });
  it("followKcal: scaled by new kcal / opened kcal; an amount edit that leaves the kcal alone leaves them alone", () => {
    expect(followKcal(m, 100, 50, 150, "g", 150, "g")).toEqual({ vitaminC: 60, salt: 0.1 });
    expect(followKcal(m, 100, 100, 150, "g", 300, "g")).toEqual(m);
  });
  it("followKcal: opened kcal 0 or unknown falls back to the amount ratio; a unit change or a new kcal of 0 drops them", () => {
    expect(followKcal(m, 0, 0, 100, "g", 200, "g")).toEqual({ vitaminC: 240, salt: 0.4 });
    expect(followKcal(m, null, 10, 100, "g", 50, "g")).toEqual({ vitaminC: 60, salt: 0.1 });
    expect(followKcal(m, 100, 100, 100, "g", 1, "serving")).toBeNull();
    expect(followKcal(m, 100, 0, 100, "g", 100, "g")).toBeNull();
    expect(followKcal(m, 100, null, 100, "g", 100, "g")).toBeNull();
  });
});

describe("item rows (section 8)", () => {
  it("name, amount and the full percent sentence; salt reads 'van max.' and has no percent", () => {
    const rows = itemRows({ vitaminD: 11, salt: 0.2 }, M());
    expect(rows.map((r) => [r.id, plainText(r.name), plainText(r.amount), r.percent && plainText(r.percent)])).toEqual([
      ["vitaminD", "Vitamine D", "11 µg", "220 % van de dagwaarde"],
      ["salt", "Zout", "0,2 g van max. 6 g", null],
    ]);
    expect(plainText(rows[1].spoken)).toBe("Zout, 0,2 g van max. 6 g");
  });
  it("ignores an id the server sends that this client does not know", () => {
    expect(itemRows({ nonsense: 5, iron: 3 }, M()).map((r) => r.id)).toEqual(["iron"]);
  });
  it("only the quantities are bold: 'van max.' stays regular (design review W1 S2)", () => {
    const [d, salt] = itemRows({ vitaminD: 11, salt: 0.2 }, M());
    const bold = (r: { amount: string; strong: string[] }) => weightedParts(r.amount, r.strong).filter((p) => p.strong).map((p) => plainText(p.text));
    expect(bold(d)).toEqual(["11 µg"]);
    expect(bold(salt)).toEqual(["0,2 g", "6 g"]);
  });
});

describe("the day view (sections 6 and 7)", () => {
  const partial = () => read<FoodDay>("food-day-partial.json");
  it("partial: coverage line, lower bounds as 'minstens', salt as 'van max.', unknown list, source; groups in order", () => {
    const v = dayViewOf(partial(), M());
    expect(v?.state).toBe("PARTIAL");
    expect(plainText(v?.coverage ?? "")).toBe("Bekend van 3 van 4 items");
    expect(v?.groups.map((g) => g.group)).toEqual(["FIBRE", "VITAMINS", "MINERALS"]);
    const calcium = v?.groups[2].rows.find((r) => r.id === "calcium");
    expect(plainText(calcium?.value ?? "")).toBe("minstens 310 mg");
    expect(plainText(calcium?.pct ?? "")).toBe("39 %");
    expect(calcium?.fraction).toBeCloseTo(310 / 800);
    expect(plainText(calcium?.spoken ?? "")).toBe("Calcium, minstens 310 mg, 39 % van de dagwaarde");
    const salt = v?.groups[2].rows.at(-1);
    expect(salt?.id).toBe("salt");
    expect(plainText(salt?.value ?? "")).toBe("minstens 0,4 g van max. 6 g");
    expect(salt?.pct).toBeNull();
    expect(salt?.max).toBe(true);
    expect(v?.unknownList).toBe("Nog onbekend: Vitamine A, Vitamine B1, Vitamine B2, Vitamine B3, Vitamine B6, Vitamine E, IJzer, Magnesium, Zink, Jodium");
    expect(v?.source).toContain("Dagwaarden: EU-referentie-inname");
  });
  it("full: every counted entry knows a value, so 'Bekend van alle 3 items'; a nutrient all of them know is a plain value, the others stay 'minstens'", () => {
    const d = partial();
    const block = { ...d.micros!, counted: 3, withAny: 3, nutrients: d.micros!.nutrients.map((n) => (n.id === "calcium" ? { ...n, known: 3 } : n)) };
    const v = dayView(block, M());
    expect(v?.state).toBe("FULL");
    expect(plainText(v?.coverage ?? "")).toBe("Bekend van alle 3 items");
    const rows = v?.groups.flatMap((g) => g.rows) ?? [];
    expect(plainText(rows.find((r) => r.id === "calcium")?.value ?? "")).toBe("310 mg");
    expect(rows.find((r) => r.id === "calcium")?.lowerBound).toBe(false);
    expect(plainText(rows.find((r) => r.id === "potassium")?.value ?? "")).toBe("minstens 900 mg");
  });
  it("none known: only the sentence, no rows, no coverage, no source", () => {
    const v = dayViewOf(read<FoodDay>("food-day-none-known.json"), M());
    expect(v?.state).toBe("NONE");
    expect(v?.none).toContain("Nog geen vitamines en mineralen bekend voor deze dag.");
    expect(v?.groups).toEqual([]);
    expect(v?.coverage).toBeNull();
    expect(v?.source).toBeNull();
  });
  it("counted 0, an absent block and a GARMIN or NONE intake: no view at all", () => {
    const d = partial();
    expect(dayView({ ...d.micros!, counted: 0, withAny: 0 }, M())).toBeNull();
    expect(dayView(null, M())).toBeNull();
    expect(dayView(undefined, M())).toBeNull();
    expect(dayViewOf({ ...d, intakeSource: "GARMIN" }, M())).toBeNull();
    expect(dayViewOf({ ...d, intakeSource: "NONE" }, M())).toBeNull();
  });
  it("salt above its maximum adds the neutral 'boven de richtwaarde' line; the bar is capped at full", () => {
    const d = partial();
    const block = { ...d.micros!, nutrients: d.micros!.nutrients.map((n) => (n.id === "salt" ? { ...n, amount: 7.5, known: 4, percent: 125 } : n)) };
    const salt = dayView(block, M())?.groups[2].rows.at(-1);
    expect(salt?.aboveMax).toBe(true);
    expect(salt?.detail).toBe("boven de richtwaarde");
    expect(salt?.fraction).toBe(1);
    expect(plainText(salt?.value ?? "")).toBe("7,5 g van max. 6 g");
  });
  it("an id this client does not know is ignored, and a nutrient with an amount of null is never shown as 0", () => {
    const d = partial();
    const block = { ...d.micros!, nutrients: [...d.micros!.nutrients, { id: "chromium", unit: "ug", amount: 5, known: 1, reference: 40, kind: "GOAL" as const, percent: 13 }] };
    const v = dayView(block, M());
    expect(v?.groups.flatMap((g) => g.rows.map((r) => r.id))).not.toContain("chromium");
    expect(v?.groups.flatMap((g) => g.rows.map((r) => r.id))).not.toContain("vitaminA");
  });
  it("weightedParts bolds the numbers only, in order ('6 g' in '0,4 g van max. 6 g' is the second quantity)", () => {
    expect(weightedParts("minstens 310 mg", ["310 mg"])).toEqual([{ text: "minstens ", strong: false }, { text: "310 mg", strong: true }]);
    expect(weightedParts("0,4 g van max. 6 g", ["0,4 g", "6 g"])).toEqual([{ text: "0,4 g", strong: true }, { text: " van max. ", strong: false }, { text: "6 g", strong: true }]);
  });
});
