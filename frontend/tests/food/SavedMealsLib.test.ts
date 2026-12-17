// ADR 0022 F36 / D97: the pure rules of "Mijn maaltijden". The app builder ports the same cases (name them alike).
import { beforeEach, describe, expect, it } from "vitest";
import { dictionaries, setActiveLang } from "@/lib/i18n";
import { makeF } from "@/lib/foodWords";
import { countField } from "@/lib/food";
import {
  entriesTotal,
  filterMeals,
  itemKind,
  leftOut,
  loggedItem,
  mealPreview,
  parseItemSize,
  parsePortions,
  putItems,
  rowLine,
  saveable,
  scaledItem,
  searchMeals,
  sizeText,
  stepPortions,
  steppedPortionsText,
  tickedIds,
  ticksFor,
} from "@/lib/savedMeals";
import { plain } from "../week/fixtures";
import { entry, savedItem, savedMeal } from "./fixtures";

beforeEach(() => setActiveLang("nl"));
const f = makeF(dictionaries.nl);

describe("which entries can be saved (F36.2)", () => {
  it.each([
    ["an OFF entry with kcal", {}, true],
    ["a QUICK entry with kcal", { source: "QUICK" as const }, true],
    ["a GARMIN entry", { source: "GARMIN" as const }, false],
    ["a hidden entry", { hidden: true }, false],
    ["an invalid entry", { invalid: true }, false],
    ["an entry without kcal", { kcal: null }, false],
  ])("%s: %s", (_name, over, expected) => {
    expect(saveable(entry(over))).toBe(expected);
  });

  it("an entry without kcal is named as left out, a Garmin or hidden one is not", () => {
    const list = [entry({ id: 1 }), entry({ id: 2, name: "Soep", kcal: null }), entry({ id: 3, source: "GARMIN", kcal: null }), entry({ id: 4, hidden: true, kcal: null })];
    expect(leftOut(list).map((e) => e.name)).toEqual(["Soep"]);
  });

  it("the ticks follow the entries by id: a set tick stays, a gone entry drops out, a new one comes in ticked", () => {
    const set = new Map([
      [1, false],
      [2, true],
      [9, false], // gone from the day
    ]);
    const rows = ticksFor([entry({ id: 1 }), entry({ id: 2 }), entry({ id: 3 })], set);
    expect(rows.map((r) => [r.entry.id, r.ticked])).toEqual([
      [1, false],
      [2, true],
      [3, true],
    ]);
    expect(tickedIds(rows)).toEqual([2, 3]);
  });

  it("the total of the ticked entries drops a macro when one of them does not know it", () => {
    const total = entriesTotal([entry({ kcal: 100, proteinG: 5 }), entry({ kcal: 50, proteinG: null })]);
    expect(total.kcal).toBe(150);
    expect(total.protein).toBeNull();
    expect(total.carbs).toBe(76);
  });
});

describe("portions: the half steps and the typed text (D97 4)", () => {
  it.each([
    [1, 1, 1.5],
    [1.5, 1, 2],
    [2, 1, 2.5],
    [0.5, 1, 1],
    [1, -1, 0.5],
    [2, -1, 1.5],
    [0.5, -1, 0.5], // - at 0,5 does nothing
    [20, 1, 20], // + at 20 does nothing
    [19.5, 1, 20],
    [1.3, 1, 1.5], // off the grid it lands on the grid first
    [1.3, -1, 1],
    [0.7, -1, 0.5],
  ])("from %s, direction %s goes to %s", (from, dir, to) => {
    expect(stepPortions(from, dir as 1 | -1)).toBe(to);
  });

  it("a blank or bad text steps from 1, and the text is written with the decimal comma", () => {
    expect(steppedPortionsText("", 1)).toBe("1,5");
    expect(steppedPortionsText("abc", -1)).toBe("0,5");
    expect(steppedPortionsText("1,5", 1)).toBe("2");
  });

  it.each([
    ["1", 1],
    ["1,5", 1.5],
    ["0,5", 0.5],
    ["20", 20],
    ["1,239", 1.24], // rounded to 2 decimals before sending
    ["0", null],
    ["0,001", null],
    ["20,1", null],
    ["-1", null],
    ["abc", null],
    ["", null],
  ])("the text %j is %s portions", (text, n) => {
    expect(parsePortions(text)).toBe(n);
  });

  it("the preview is the stored meal times the portions, an unknown macro stays unknown", () => {
    const p = mealPreview(savedMeal({ fatG: null }), 1.5);
    expect(p.kcal).toBeCloseTo(618, 5);
    expect(p.protein).toBeCloseTo(21, 5);
    expect(p.carbs).toBeCloseTo(93, 5);
    expect(p.fat).toBeNull();
  });

  it("a counted item shows its count times the portions, a QUICK item only its kcal grows", () => {
    expect(loggedItem(savedMeal().items[1], 1.5)).toMatchObject({ amount: 180, count: 1.5, kcal: 157.5 });
    expect(loggedItem(savedMeal().items[2], 2)).toMatchObject({ count: null, kcal: 164 });
  });
});

describe("the list: filter, Zoeken group, row line (D97 3)", () => {
  const meals = [
    savedMeal({ id: 1, name: "Crème brûlée", items: [savedItem({ name: "Crème brûlée" })] }),
    savedMeal({ id: 2, name: "Linzensoep van mama", items: [savedItem({ id: 5, name: "Rode linzen" })] }),
    savedMeal({ id: 3 }),
  ];

  it("the filter ignores accents and case, and looks at the meal's and its items' names", () => {
    expect(filterMeals(meals, "CREME").map((m) => m.id)).toEqual([1]);
    expect(filterMeals(meals, "linzen").map((m) => m.id)).toEqual([2]);
    expect(filterMeals(meals, "banaan").map((m) => m.id)).toEqual([3]);
    expect(filterMeals(meals, "xyz")).toEqual([]);
    expect(filterMeals(meals, "  ")).toHaveLength(3);
  });

  it("'en 1 andere' keeps the number and the word together with a no-break space", () => {
    const line = rowLine(f, savedMeal({ items: [...savedMeal().items, savedItem({ id: 12, name: "Melk" })] }));
    expect(line).toContain(`en 1${String.fromCharCode(0xa0)}andere`);
  });

  it("a count shows at most 2 decimals and no grouping", () => {
    expect(countField(0.125)).toBe("0,13");
    expect(countField(1.5)).toBe("1,5");
    expect(countField(1234)).toBe("1234");
  });

  it("Zoeken lists matching meals from 2 characters, at most 5", () => {
    expect(searchMeals(meals, "l")).toEqual([]);
    expect(searchMeals(meals, "li").map((m) => m.id)).toEqual([2]);
    const many = Array.from({ length: 8 }, (_, i) => savedMeal({ id: i + 10, name: `Soep ${i}` }));
    expect(searchMeals(many, "soep")).toHaveLength(5);
  });

  it("the row line is the kcal first, then the names as the copy row writes them", () => {
    expect(plain(rowLine(f, savedMeal({ items: [...savedMeal().items, savedItem({ id: 12, name: "Melk" })] })))).toBe("412 kcal · Havermout, Banaan, Koffie met melk en 1 andere");
    expect(plain(rowLine(f, savedMeal()))).toBe("412 kcal · Havermout, Banaan en Koffie met melk");
  });

  it("one item named as the meal: kcal only; one item with another name names it", () => {
    expect(plain(rowLine(f, savedMeal({ name: "Linzensoep", kcal: 420, items: [savedItem({ name: "linzensoep" })] })))).toBe("420 kcal");
    expect(plain(rowLine(f, savedMeal({ name: "Lunch", kcal: 420, items: [savedItem({ name: "Linzensoep" })] })))).toBe("420 kcal · Linzensoep");
  });
});

describe("the change page's body (D97 5)", () => {
  const meal = savedMeal();
  const rows = () => meal.items.map((item) => ({ item, text: sizeText(item), opened: sizeText(item) }));

  it("tells an item by what changes it: a portion item by its count, a QUICK one by nothing, any other by its amount", () => {
    expect(meal.items.map(itemKind)).toEqual(["amount", "count", "quick"]);
  });

  it("an untouched item is sent without a size, so it keeps its exact values", () => {
    expect(putItems(rows())).toEqual([{ id: 9 }, { id: 10 }, { id: 11 }]);
  });

  it("only the item whose text changed carries a size: an amount for an amount item, a count for a portion item", () => {
    const r = rows();
    r[0] = { ...r[0], text: "80" };
    r[1] = { ...r[1], text: "2" };
    expect(putItems(r)).toEqual([{ id: 9, amount: 80 }, { id: 10, count: 2 }, { id: 11 }]);
  });

  it("a text typed back to what it was is untouched; a QUICK item never has a size", () => {
    const r = rows();
    r[0] = { ...r[0], text: "60,0" };
    r[2] = { ...r[2], text: "5" };
    expect(putItems(r)).toEqual([{ id: 9 }, { id: 10 }, { id: 11 }]);
  });

  it("the list keeps its order and leaves a removed item out", () => {
    expect(putItems(rows().filter((r) => r.item.id !== 10)).map((i) => i.id)).toEqual([9, 11]);
  });

  it("the client check: an amount above 0 up to 3.000 g, 20 servings, a count up to the portion's maximum", () => {
    const [grams, counted] = meal.items;
    expect(parseItemSize(grams, "3000")).toBe(3000);
    expect(parseItemSize(grams, "3001")).toBeNull();
    expect(parseItemSize(grams, "0")).toBeNull();
    expect(parseItemSize(savedItem({ unit: "serving", amount: 2 }), "21")).toBeNull();
    expect(parseItemSize(savedItem({ unit: "serving", amount: 2 }), "20")).toBe(20);
    expect(parseItemSize(counted, "25")).toBe(25); // 25 x 120 g = 3.000 g
    expect(parseItemSize(counted, "26")).toBeNull();
  });

  it("an item at another size scales from its stored values, a count scales the amount with it", () => {
    expect(scaledItem(meal.items[0], 30)).toMatchObject({ amount: 30, kcal: 112.5, proteinG: 4 });
    expect(scaledItem(meal.items[1], 2)).toMatchObject({ amount: 240, count: 2, kcal: 210 });
  });
});
