import { beforeEach, describe, expect, it } from "vitest";
import { dictionaries, setActiveLang } from "@/lib/i18n";
import { makeF } from "@/lib/foodWords";
import {
  chartDays,
  completeDays28,
  dayLede,
  fieldOf,
  floorExtra,
  garminGroups,
  hasUnknownMacros,
  isBarcodeQuery,
  macroLine,
  mealFirst,
  meter,
  nb,
  plainText,
  productNutrition,
  rowValue,
  slotByClock,
  slotGroups,
  validateNutrition,
  weekSummaries,
} from "@/lib/food";
import { day, emptyDay, entry, history, target } from "./fixtures";

beforeEach(() => setActiveLang("nl"));
const f = makeF(dictionaries.nl);
const row = (d = day()) => plainText(rowValue(f, d));

describe("mealFirst (ADR 0022 F29, D87)", () => {
  const it0 = (name: string, slots?: string[]) => ({ name, brand: null, source: "QUICK", productCode: null, recipeId: null, amount: 1, unit: "serving", kcal: 1, proteinG: null, carbsG: null, fatG: null, per100: null, ...(slots ? { slots } : {}) }) as unknown as Parameters<typeof mealFirst>[0][number];
  const list = [it0("A", ["BREAKFAST"]), it0("B", ["BREAKFAST", "DINNER"]), it0("C", ["LUNCH"]), it0("D", ["BREAKFAST", "SNACK"]), it0("E", ["SNACK"]), it0("F", ["SNACK"])];
  const names = (r: { item: { name: string } }[]) => r.map((x) => x.item.name).join("");

  it("puts the picked meal's items first, keeps the server order in both groups and labels the rest", () => {
    const r = mealFirst(list, "BREAKFAST");
    expect(names(r.mine)).toBe("ABD");
    expect(names(r.rest)).toBe("CEF");
    expect([...r.mine, ...r.rest].map((x) => x.index)).toEqual([0, 1, 3, 2, 4, 5]);
    expect(r.label).toBe(true);
    const d = mealFirst(list, "DINNER");
    expect(names(d.mine)).toBe("B");
    expect(names(d.rest)).toBe("ACDEF");
  });

  it("no meal picked: the server's order in one group, no label", () => {
    const r = mealFirst(list, null);
    expect(names(r.mine)).toBe("ABCDEF");
    expect(r.rest).toEqual([]);
    expect(r.label).toBe(false);
  });

  it("no label when every item matches; an empty picked group still labels the rest", () => {
    expect(mealFirst(list, "SNACK").label).toBe(true);
    const all = mealFirst([list[4], list[5]], "SNACK");
    expect(all.label).toBe(false);
    expect(all.rest).toEqual([]);
    const none = mealFirst([list[0], list[1]], "LUNCH");
    expect(none.mine).toEqual([]);
    expect(names(none.rest)).toBe("AB");
    expect(none.label).toBe(true);
  });

  it("no item with meals (older server): one group in the server's order, no label; unknown slot strings never match", () => {
    const old = [it0("X"), it0("Y"), it0("Z", [])];
    const r = mealFirst(old, "LUNCH");
    expect(names(r.mine)).toBe("XYZ");
    expect(r.rest).toEqual([]);
    expect(r.label).toBe(false);
    const mixed = mealFirst([it0("X"), it0("Y", ["LUNCH"]), it0("W", ["WEIRD"])], "LUNCH");
    expect(names(mixed.mine)).toBe("Y");
    expect(names(mixed.rest)).toBe("XW");
    expect(mixed.label).toBe(true);
  });

  it("does not mutate its input and handles an empty list", () => {
    const copy = [...list];
    mealFirst(list, "SNACK");
    expect(list).toEqual(copy);
    expect(mealFirst([], "LUNCH")).toEqual({ mine: [], rest: [], label: false });
  });
});

describe("the Vandaag row value (food.md 2)", () => {
  it("target and nothing logged: the target and the protein target", () => {
    expect(row(emptyDay())).toBe("Doel 2.250 kcal · 144 g eiwit");
  });
  it("kcal left and protein left", () => expect(row()).toBe("Nog 820 kcal · nog 48 g eiwit"));
  it("exactly on target: 'Op je dagdoel'", () => expect(row(day({ remaining: { kcal: 0, proteinG: 10 } }))).toBe("Op je dagdoel · nog 10 g eiwit"));
  it("over the target: the overshoot as a plain number, 'genoeg eiwit' when protein is met", () => {
    expect(row(day({ remaining: { kcal: -190, proteinG: -6 } }))).toBe("190 kcal boven je doel · genoeg eiwit");
  });
  it("no target, intake: what was eaten, protein only when known", () => {
    expect(row(day({ target: null, remaining: null }))).toBe("1.430 kcal gegeten · 96 g eiwit");
    expect(row(day({ target: null, remaining: null, totals: { kcal: 300, proteinG: null, carbsG: null, fatG: null } }))).toBe("300 kcal gegeten");
  });
  it("no target, nothing logged", () => expect(row(emptyDay({ target: null, remaining: null }))).toBe("Nog niets vandaag"));
  it("remaining protein null (F8: no entry states protein) leaves the protein part out", () => {
    expect(row(day({ remaining: { kcal: 820, proteinG: null } }))).toBe("Nog 820 kcal");
  });
  it("English words come from the same table", () => {
    setActiveLang("en");
    expect(plainText(rowValue(makeF(dictionaries.en), day()))).toBe("820 kcal left · 48 g protein to go");
  });
});

describe("the day lede (food.md 3.3)", () => {
  const lede = (d = day(), today = true) => {
    const l = dayLede(f, d, today);
    return plainText(`${l.head}${l.tail ? ` ${l.tail}` : ""}`);
  };
  it("today, nothing logged, target: the target is the start", () => expect(lede(emptyDay())).toBe("2.250 kcal is je doel voor vandaag."));
  it("today, nothing logged, no target", () => expect(lede(emptyDay({ target: null, remaining: null }))).toBe("Nog niets bijgehouden."));
  it("today, left", () => expect(lede()).toBe("Nog 820 kcal voor vandaag."));
  it("today, over: a sentence of its own, then what was eaten", () => {
    expect(lede(day({ remaining: { kcal: -190, proteinG: 0 }, totals: { kcal: 2440, proteinG: 150, carbsG: null, fatG: null } }))).toBe("190 kcal boven je doel. Je at 2.440 kcal.");
  });
  it("today, exactly on target", () => expect(lede(day({ remaining: { kcal: 0, proteinG: 0 } }))).toBe("Op je dagdoel. Je at 1.430 kcal."));
  it("today, logged, no target: eaten only", () => expect(lede(day({ target: null, remaining: null }))).toBe("1.430 kcal gegeten."));
  it("another day: eaten and that day's target; nothing logged says so", () => {
    expect(lede(day(), false)).toBe("1.430 kcal gegeten. Je doel was 2.250 kcal.");
    expect(lede(emptyDay(), false)).toBe("Niets bijgehouden. Je doel was 2.250 kcal.");
    expect(lede(emptyDay({ target: null, remaining: null }), false)).toBe("Niets bijgehouden.");
  });
});

describe("macro line, meter and groups", () => {
  it("protein of the target, carbs and fat; null parts drop out", () => {
    expect(plainText(macroLine(f, day()) ?? "")).toBe("Eiwit 96 van 144 g · koolhydraten 150 g · vet 48 g");
    expect(plainText(macroLine(f, day({ totals: { kcal: 10, proteinG: 5, carbsG: null, fatG: null } })) ?? "")).toBe("Eiwit 5 van 144 g");
    expect(macroLine(f, day({ target: null, remaining: null, totals: { kcal: 10, proteinG: null, carbsG: null, fatG: null } }))).toBeNull();
  });
  it("nothing logged: the protein target; no target and nothing: no line", () => {
    expect(macroLine(f, emptyDay())).toBe("Eiwitdoel 144 g");
    expect(macroLine(f, emptyDay({ target: null, remaining: null }))).toBeNull();
  });
  it("the meter scale is max(target, eaten): the tick sits at the end until you are over, then moves left", () => {
    expect(meter(day())).toEqual({ fill: 1430 / 2250, tick: 1 });
    const over = meter(day({ totals: { kcal: 3000, proteinG: null, carbsG: null, fatG: null } }));
    expect(over?.fill).toBe(1);
    expect(over?.tick).toBeCloseTo(0.75);
    expect(meter(day({ target: null }))).toBeNull();
  });
  it("unknown macros: only counted entries count, Garmin items outside the total do not", () => {
    expect(hasUnknownMacros(day())).toBe(false);
    expect(hasUnknownMacros(day({ entries: [entry({ fatG: null })] }))).toBe(true);
    expect(hasUnknownMacros(day({ entries: [entry(), entry({ id: 2, source: "GARMIN", proteinG: null })] }))).toBe(false);
  });
  it("Garmin items: outside the total while GarminCoach entries count; hidden and invalid in their own group", () => {
    const g = (id: number, over = {}) => entry({ id, source: "GARMIN", ...over });
    const d = day({ entries: [entry(), g(2), g(3, { hidden: true }), g(4, { invalid: true })] });
    const groups = garminGroups(d);
    expect(groups.notCounted.map((e) => e.id)).toEqual([2]);
    expect(groups.hidden.map((e) => e.id)).toEqual([3, 4]);
    expect(slotGroups(d).flatMap((s) => s.entries.map((e) => e.id))).toEqual([31]);
    // GARMIN intake: the visible Garmin items are the log
    const gd = day({ intakeSource: "GARMIN", entries: [g(2), g(3, { hidden: true })] });
    expect(garminGroups(gd).notCounted).toEqual([]);
    expect(slotGroups(gd).flatMap((s) => s.entries.map((e) => e.id))).toEqual([2]);
  });
  it("a slot with an entry has a total, a slot with only a planned meal has none, empty slots are absent", () => {
    const d = day({
      entries: [entry({ slot: "LUNCH", kcal: 100 }), entry({ id: 2, slot: "LUNCH", kcal: null })],
      plannedMeals: [
        { plannedMealId: 1, fixedMealId: null, slot: "DINNER", recipeName: "X", kcalPerServing: 1, proteinPerServingG: null, logged: false, skipped: false },
        { plannedMealId: 2, fixedMealId: null, slot: "SNACK", recipeName: "Y", kcalPerServing: 1, proteinPerServingG: null, logged: true, skipped: false },
      ],
    });
    expect(slotGroups(d).map((g) => [g.slot, g.total])).toEqual([
      ["LUNCH", 100],
      ["DINNER", null],
    ]);
  });
});

describe("the slot by the clock (food.md 4.2)", () => {
  const at = (h: number, m: number) => slotByClock(new Date(2026, 11, 1, h, m));
  it.each([
    [7, 0, "BREAKFAST"],
    [10, 29, "BREAKFAST"],
    [10, 30, "LUNCH"],
    [14, 59, "LUNCH"],
    [15, 0, "SNACK"],
    [16, 59, "SNACK"],
    [17, 0, "DINNER"],
    [20, 59, "DINNER"],
    [21, 0, "SNACK"],
    [23, 30, "SNACK"],
  ] as const)("%i:%i -> %s", (h, m, slot) => expect(at(h, m)).toBe(slot));
});

describe("input rules", () => {
  it("a typed 6-14 digit query is a barcode (F28.2), nothing else is", () => {
    expect(isBarcodeQuery("8710400000001")).toBe(true);
    expect(isBarcodeQuery(" 12345678 ")).toBe(true);
    expect(isBarcodeQuery("12345678901234")).toBe(true);
    expect(isBarcodeQuery("123456")).toBe(true);
    expect(isBarcodeQuery("1234567")).toBe(true);
    expect(isBarcodeQuery("12345")).toBe(false);
    expect(isBarcodeQuery("123456789012345")).toBe(false);
    expect(isBarcodeQuery("melk 1,5")).toBe(false);
  });
  it("S1 before a POST: kcal, amount, macros, the 4/4/9 rule, name", () => {
    const ok = { name: "X", amount: 1, unit: "serving" as const, kcal: 100, protein: 5, carbs: 10, fat: 4 };
    expect(validateNutrition(ok)).toEqual({});
    expect(validateNutrition({ ...ok, kcal: 3001 })).toEqual({ kcal: true });
    expect(validateNutrition({ ...ok, kcal: null })).toMatchObject({ kcal: true });
    expect(validateNutrition({ ...ok, amount: 21 })).toMatchObject({ amount: true });
    expect(validateNutrition({ ...ok, amount: 21, unit: "g" })).toEqual({});
    expect(validateNutrition({ ...ok, amount: 3001, unit: "ml" })).toMatchObject({ amount: true });
    expect(validateNutrition({ ...ok, amount: 0 })).toMatchObject({ amount: true });
    expect(validateNutrition({ ...ok, protein: -1 })).toMatchObject({ protein: true });
    expect(validateNutrition({ ...ok, kcal: 500 })).toEqual({ macros: true });
    expect(validateNutrition({ ...ok, protein: null, kcal: 500 })).toEqual({}); // the rule needs all three
    expect(validateNutrition({ ...ok, name: "x".repeat(121) })).toEqual({ name: true });
    expect(validateNutrition({ ...ok, name: "a" + String.fromCharCode(7) + "b" })).toEqual({ name: true });
    expect(validateNutrition({ ...ok, name: "" })).toEqual({}); // a QUICK name may be empty
  });
  it("the server's field names map to form fields (F1.3 and the proteinG style)", () => {
    expect(["kcal", "protein", "proteinG", "carbs", "fat", "macros", "amount", "name"].map(fieldOf)).toEqual(["kcal", "protein", "protein", "carbs", "fat", "macros", "amount", "name"]);
    expect(fieldOf("bogus")).toBeNull();
    expect(fieldOf(null)).toBeNull();
  });
  it("a product's nutrition is per100 x amount / 100 (servings x servingG); unknown stays unknown", () => {
    const per100 = { kcal: 120, proteinG: 6, carbsG: null, fatG: 10 };
    expect(productNutrition(per100, 150, "g", null)).toEqual({ kcal: 180, protein: 9, carbs: null, fat: 15, alcohol: null });
    expect(productNutrition(per100, 2, "serving", 30)).toEqual({ kcal: 72, protein: 3.6, carbs: null, fat: 6, alcohol: null });
    expect(productNutrition({ ...per100, alcoholG: 3.9 }, 500, "ml", null).alcohol).toBeCloseTo(19.5, 5);
  });
  it("a number never parts from its unit, a sign never from its number", () => {
    const NB = String.fromCharCode(0xa0);
    const MINUS = String.fromCharCode(0x2212);
    const sentence = ["820 kcal", "48 g", "0,5 kg", `${MINUS} 550 kcal`, "+ 200 kcal", "1 portie"].join(" · ");
    expect(nb(sentence)).toBe(["820" + NB + "kcal", "48" + NB + "g", "0,5" + NB + "kg", MINUS + NB + "550" + NB + "kcal", "+" + NB + "200" + NB + "kcal", "1" + NB + "portie"].join(NB + "· "));
    expect(nb("100 gram")).toBe("100 gram");
  });
  it("a separator dot never starts a line and a part's word stays with its value (S2)", () => {
    const NB = String.fromCharCode(0xa0);
    expect(nb("120 kcal · eiwit 12 g · koolhydraten 9 g · vet 9 g")).toBe(
      `120${NB}kcal${NB}· eiwit${NB}12${NB}g${NB}· koolhydraten${NB}9${NB}g${NB}· vet${NB}9${NB}g`,
    );
  });
});

describe("the target page numbers", () => {
  it("the floor row is what the floor added to expenditure - deficit + training", () => {
    expect(floorExtra(target({ kcal: 1450, expenditureKcal: 1700, deficitKcal: 550, trainingAdjustKcal: 0 }))).toBe(300);
  });
  it("complete days count within the 28 days that end on the newest day", () => {
    // the newest day is index 55; the window covers indexes 28..55
    expect(completeDays28(history(56, (i) => ({ complete: i >= 50 })).days)).toBe(6);
    expect(completeDays28(history(56, (i) => ({ complete: i < 28 })).days)).toBe(0);
    expect(completeDays28(history(56, (i) => ({ complete: i === 28 || i === 27 })).days)).toBe(1);
    expect(completeDays28([])).toBe(0);
  });
  it("the chart never plots the day that is still running", () => {
    const h = history(10);
    const withToday = [...h.days, { ...h.days[9], date: "2026-12-01" }];
    expect(chartDays(withToday, "2026-12-01")).toHaveLength(10);
    expect(chartDays(withToday, null)).toHaveLength(11);
  });
  it("week summaries: mean intake over complete days, mean target, complete count; 8 ISO weeks at most", () => {
    const h = history(56);
    const weeks = weekSummaries(h.days);
    expect(weeks.length).toBeLessThanOrEqual(8);
    expect(weeks.length).toBeGreaterThanOrEqual(8);
    for (const w of weeks) {
      expect(w.complete).toBeLessThanOrEqual(7);
      if (w.complete > 0) expect(w.meanIntake).toBeGreaterThan(2000);
    }
    expect(weekSummaries(history(7, () => ({ complete: false })).days)[0].meanIntake).toBeNull();
  });
});
