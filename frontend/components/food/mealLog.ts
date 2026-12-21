import { ApiError, logSavedMeal, SAVED_MEAL_NOT_FOUND, type FoodEntry, type FoodSlot } from "@/lib/api";

/** What one POST /api/food/days/{date}/meals came to (D97 6): the entries, the meal gone, an item too large, or any other failure. */
export type MealLogResult = { ok: true; entries: FoodEntry[] } | { ok: false; why: "gone" | "tooMuch" | "failed" };

export async function logMeal(date: string, mealId: number, slot: FoodSlot, portions: number): Promise<MealLogResult> {
  try {
    return { ok: true, entries: (await logSavedMeal(date, mealId, slot, portions)).entries };
  } catch (e) {
    if (e instanceof ApiError && e.code === SAVED_MEAL_NOT_FOUND) return { ok: false, why: "gone" };
    if (e instanceof ApiError && e.status === 400 && e.code === "INVALID_NUTRITION") return { ok: false, why: "tooMuch" };
    return { ok: false, why: "failed" };
  }
}
