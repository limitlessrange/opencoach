import { fireEvent, screen } from "@testing-library/react";
import { vi } from "vitest";
import type { FoodDay, FoodEntry, FoodPlannedMeal, FoodProduct, FoodTarget, SavedMeal, SavedMealItem, TargetHistoryDay } from "@/lib/api";
import { addDays } from "@/lib/dates";

export { empty, json, plain, problem, serve, type Routes } from "../week/fixtures";

/** ADR 0022 F31.2: the add flow opens on Beschrijven unless describing is known unavailable; tests about Zoeken pick it (an interaction). */
export const onZoeken = <R,>(rendered: R): R => {
  fireEvent.click(screen.getByRole("radio", { name: /^(Zoeken|Search)$/ }));
  return rendered;
};

export const TODAY = "2026-12-01";

export const target = (over: Partial<FoodTarget> = {}): FoodTarget => ({
  kcal: 2250,
  proteinG: 144,
  source: "GARMIN",
  expenditureKcal: 2600,
  deficitKcal: 550,
  trainingAdjustKcal: 200,
  floorApplied: false,
  direction: "LOSE",
  paceKgPerWeek: 0.5,
  surplusKcal: 0,
  paceCap: null,
  weightGrip: { state: "OK", weighIns: 5 },
  ...over,
});

export const entry = (over: Partial<FoodEntry> = {}): FoodEntry => ({
  id: 31,
  date: TODAY,
  slot: "BREAKFAST",
  source: "OFF",
  name: "Havermout",
  brand: "Huismerk",
  amount: 60,
  unit: "g",
  kcal: 225,
  proteinG: 8,
  carbsG: 38,
  fatG: 4,
  productCode: "8710400000001",
  recipeId: null,
  plannedMealId: null,
  fixedMealId: null,
  per100: { kcal: 375, proteinG: 13.3, carbsG: 63.3, fatG: 6.7 },
  servingG: null,
  servingLabel: null,
  editable: true,
  hidden: false,
  invalid: false,
  ...over,
});

export const planned = (over: Partial<FoodPlannedMeal> = {}): FoodPlannedMeal => ({ plannedMealId: 40, fixedMealId: null, slot: "DINNER", recipeName: "Linzensoep", kcalPerServing: 420, proteinPerServingG: 22, logged: false, skipped: false, ...over });

/** A day with 1430 kcal eaten against a 2250 target (food.md fixture `food-day`, shortened). */
export const day = (over: Partial<FoodDay> = {}): FoodDay => ({
  date: TODAY,
  target: target(),
  totals: { kcal: 1430, proteinG: 96, carbsG: 150, fatG: 48 },
  remaining: { kcal: 820, proteinG: 48 },
  intakeSource: "GARMINCOACH",
  incomplete: false,
  entries: [
    entry(),
    entry({ id: 32, name: "Halfvolle melk", brand: null, amount: 200, unit: "ml", kcal: 92 }),
    entry({ id: 33, slot: "LUNCH", source: "ESTIMATE", name: "Boterham met kaas", brand: null, amount: 2, unit: "serving", kcal: 420, productCode: null, per100: null }),
  ],
  plannedMeals: [],
  offAttribution: true,
  ...over,
});

export const emptyDay = (over: Partial<FoodDay> = {}): FoodDay =>
  day({ totals: { kcal: 0, proteinG: null, carbsG: null, fatG: null }, remaining: { kcal: 2250, proteinG: 144 }, intakeSource: "NONE", entries: [], offAttribution: false, ...over });

export const product = (over: Partial<FoodProduct> = {}): FoodProduct => ({
  code: "8710400000001",
  name: "Griekse yoghurt 10%",
  brand: "Huismerk",
  per100: { kcal: 120, proteinG: 6, carbsG: 4, fatG: 10 },
  servingG: 150,
  servingLabel: "1 bakje (150 g)",
  unit: "g",
  ...over,
});

/** `n` days ending the day before TODAY; every `incompleteEvery`-th day is incomplete. */
export function history(n = 56, over: (i: number, d: TargetHistoryDay) => Partial<TargetHistoryDay> = () => ({})): { days: TargetHistoryDay[] } {
  const days = Array.from({ length: n }, (_, i): TargetHistoryDay => {
    const base: TargetHistoryDay = {
      date: addDays(TODAY, i - n),
      intakeKcal: 2200 + (i % 5) * 20,
      complete: i % 6 !== 0,
      weightAvg7Kg: 86.1 - (i / n) * 1.9,
      expenditureKcal: 2600,
      source: "GARMIN",
      targetKcal: 2250,
    };
    return { ...base, ...over(i, base) };
  });
  return { days };
}

/** Pins the page's own width: every observed element reports `width` (day and target page switch on it). */
export function pageWidth(width: number) {
  vi.stubGlobal(
    "ResizeObserver",
    class {
      constructor(private cb: (e: { contentRect: { width: number } }[]) => void) {}
      observe() {
        this.cb([{ contentRect: { width } }]);
      }
      disconnect() {}
    },
  );
  vi.spyOn(Element.prototype, "getBoundingClientRect").mockReturnValue({ width, height: 0, x: 0, y: 0, top: 0, left: 0, right: width, bottom: 0, toJSON: () => ({}) });
}

// ---- ADR 0022 F36 / D97: saved meals ---------------------------------------------------------------------------------------------

export const savedItem = (over: Partial<SavedMealItem> = {}): SavedMealItem => ({
  id: 9,
  source: "OFF",
  name: "Havermout",
  brand: "Huismerk",
  amount: 60,
  unit: "g",
  portion: null,
  count: null,
  kcal: 225,
  proteinG: 8,
  carbsG: 38,
  fatG: 4,
  alcoholG: null,
  ...over,
});

/** "Havermout met banaan": 412 kcal in ONE portion, three items (grams, a counted portion, a QUICK one). */
export const savedMeal = (over: Partial<SavedMeal> = {}): SavedMeal => ({
  id: 3,
  name: "Havermout met banaan",
  kcal: 412,
  proteinG: 14,
  carbsG: 62,
  fatG: 9,
  items: [
    savedItem(),
    savedItem({ id: 10, name: "Banaan", brand: null, source: "ESTIMATE", amount: 120, portion: { name: "stuk", grams: 120, ml: null }, count: 1, kcal: 105, proteinG: 1, carbsG: 27, fatG: 0 }),
    savedItem({ id: 11, name: "Koffie met melk", brand: null, source: "QUICK", amount: 1, unit: "serving", kcal: 82, proteinG: 5, carbsG: 8, fatG: 5 }),
  ],
  ...over,
});

/** A name/text matcher where every space also matches a no-break space (the clients join number and unit with one). */
export const rx = (text: string, anchor: "both" | "start" = "both"): RegExp => new RegExp(`^${text.replace(/[.*+?^${}()|[\]\\]/g, "\\$&").replace(/ /g, "\\s")}${anchor === "both" ? "$" : ""}`);
