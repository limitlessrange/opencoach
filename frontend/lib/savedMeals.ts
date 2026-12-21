// ADR 0022 F36 / D97 ("Mijn maaltijden"): the pure rules of saved meals in the client. No React, no fetch. The app builder ports the
// same cases: which entries can be saved, the preview of a portion count, the half steps, the filter, the row line, the change page's body.
import type { FoodEntry, FoodUnit, SavedMeal, SavedMealItem, SavedMealItemPut } from "@/lib/api";
import { activeLocale } from "@/lib/i18n";
import { itemAmountOk } from "@/lib/fixedMeals";
import { capCodePoints, kcalN, mealNames, parseDecimal, type F } from "@/lib/food";
import { countBad, portionSize } from "@/lib/portions";
import { fold } from "@/lib/ownProducts";

export const MEAL_NAME_MAX = 120;
export const MEAL_ITEMS_MAX = 30;
/** D97 3: the filter box shows with more than 8 meals. */
export const MEAL_FILTER_OVER = 8;
/** D97 3: Zoeken lists matching meals from 2 characters, at most 5. */
export const MEAL_SEARCH_MIN = 2;
export const MEAL_SEARCH_MAX = 5;
export const PORTIONS_MIN = 0.5;
export const PORTIONS_MAX = 20;

// ---- save (day page) ------------------------------------------------------------------------------------------------------

/** F36.2: an entry can be saved when it is not GARMIN, not hidden, not invalid and its kcal are known. */
export const saveable = (e: FoodEntry): boolean => e.source !== "GARMIN" && !e.hidden && !e.invalid && e.kcal !== null;

/** The entries of a slot that count and are the person's own but have no kcal: "Zonder calorieën, dus niet mee te bewaren". */
export const leftOut = (entries: readonly FoodEntry[]): FoodEntry[] => entries.filter((e) => e.source !== "GARMIN" && !e.hidden && !e.invalid && e.kcal === null);

export const saveableOf = (entries: readonly FoodEntry[]): FoodEntry[] => entries.filter(saveable);

/**
 * The ticks of the save form follow the entries by id: a tick the person set is kept, an entry that is gone drops out, a new one
 * comes in ticked (the stale answer, D97 2).
 */
export function ticksFor(entries: readonly FoodEntry[], set: ReadonlyMap<number, boolean>): { entry: FoodEntry; ticked: boolean }[] {
  return saveableOf(entries).map((entry) => ({ entry, ticked: set.get(entry.id) ?? true }));
}

/** The ids sent: the ticked ones, in row order. */
export const tickedIds = (rows: readonly { entry: FoodEntry; ticked: boolean }[]): number[] => rows.filter((r) => r.ticked).map((r) => r.entry.id);

type Per = { kcal: number | null; protein: number | null; carbs: number | null; fat: number | null; alcohol: number };

/** "Samen": the sum of the ticked entries; a macro is null when any of them does not know it. */
export function entriesTotal(entries: readonly FoodEntry[]): Per {
  const all = (pick: (e: FoodEntry) => number | null): number | null => (entries.every((e) => pick(e) !== null) ? entries.reduce((s, e) => s + (pick(e) as number), 0) : null);
  return { kcal: entries.reduce((s, e) => s + (e.kcal ?? 0), 0), protein: all((e) => e.proteinG), carbs: all((e) => e.carbsG), fat: all((e) => e.fatG), alcohol: entries.reduce((s, e) => s + (e.alcoholG ?? 0), 0) };
}

// ---- portions (the log step) ------------------------------------------------------------------------------------------------

const round2 = (n: number): number => Math.round(n * 100) / 100;

/** The portions text as typed or stepped: locale decimal comma, no grouping, at most 2 decimals. */
export const portionsText = (n: number): string => n.toLocaleString(activeLocale(), { useGrouping: false, maximumFractionDigits: 2 });

/** The portions in a typed text: more than 0 up to 20, rounded to 2 decimals; anything else is null (the preview keeps its last good value). */
export function parsePortions(text: string): number | null {
  const n = parseDecimal(text);
  if (n === null || Number.isNaN(n) || !(n > 0) || n > PORTIONS_MAX) return null;
  const r = round2(n);
  return r > 0 ? r : null;
}

/** D97 4: ± goes to the next half (0,5 · 1 · 1,5 · 2 ...), from 0,5 to 20; − at 0,5 and + at 20 do nothing. Off the grid it lands on the grid first. */
export function stepPortions(current: number, dir: 1 | -1): number {
  const c = Number.isFinite(current) && current > 0 ? current : 1;
  if (dir === 1) return c >= PORTIONS_MAX ? PORTIONS_MAX : Math.min(PORTIONS_MAX, round2(Math.floor(c * 2) / 2 + 0.5));
  return c <= PORTIONS_MIN ? PORTIONS_MIN : Math.max(PORTIONS_MIN, round2(Math.ceil(c * 2) / 2 - 0.5));
}

/** The text after a - / + press; a blank or bad text steps from 1. */
export function steppedPortionsText(text: string, dir: 1 | -1): string {
  const n = parseDecimal(text);
  return portionsText(stepPortions(n === null || Number.isNaN(n) ? 1 : n, dir));
}

const times = (v: number | null, p: number): number | null => (v === null ? null : v * p);

/** What `p` portions hold, from the stored values (the live preview of the log step); an unknown macro stays unknown. */
export function mealPreview(meal: SavedMeal, p: number): Per {
  return {
    kcal: meal.kcal * p,
    protein: times(meal.proteinG, p),
    carbs: times(meal.carbsG, p),
    fat: times(meal.fatG, p),
    alcohol: meal.items.reduce((s, i) => s + (i.alcoholG ?? 0), 0) * p,
  };
}

/** The contents list of the log step: each item times the portions, as it will land (a QUICK item keeps no amount of its own). */
export function loggedItem(item: SavedMealItem, p: number): { amount: number; count: number | null; kcal: number } {
  return { amount: item.amount * p, count: item.count === null ? null : item.count * p, kcal: item.kcal * p };
}

// ---- the list: filter and row line -----------------------------------------------------------------------------------------

/** D97 3 (on the device, accents and case ignored): the meals whose name or an item's name contains the text; empty text keeps all. */
export function filterMeals(meals: readonly SavedMeal[], q: string): SavedMeal[] {
  const needle = fold(q.trim());
  if (needle === "") return [...meals];
  return meals.filter((m) => fold(m.name).includes(needle) || m.items.some((i) => fold(i.name).includes(needle)));
}

/**
 * An open list follows the store (rulings after the reviews): the rows on screen stay in their order, each takes the store's
 * current numbers, a meal the store no longer has leaves, a new one comes at the end.
 */
export function followOrder(shown: readonly SavedMeal[], live: readonly SavedMeal[]): SavedMeal[] {
  const byId = new Map(live.map((m) => [m.id, m]));
  const kept = shown.flatMap((m) => {
    const now = byId.get(m.id);
    return now ? [now] : [];
  });
  const have = new Set(shown.map((m) => m.id));
  return [...kept, ...live.filter((m) => !have.has(m.id))];
}

/** D97 3, Zoeken: from 2 characters, at most 5, in the server's order. */
export function searchMeals(meals: readonly SavedMeal[], q: string): SavedMeal[] {
  const needle = fold(q.trim());
  if (Array.from(needle).length < MEAL_SEARCH_MIN) return [];
  return filterMeals(meals, q).slice(0, MEAL_SEARCH_MAX);
}

/** "412 kcal · Havermout, Banaan, Melk en 1 andere"; one item named as the meal: kcal only. */
export function rowLine(f: F, meal: SavedMeal): string {
  const same = meal.items.length === 1 && fold(meal.items[0].name.trim()) === fold(meal.name.trim());
  const line = f("food.meals.rowLine", { kcal: f("food.kcal", { n: kcalN(meal.kcal) }), names: same ? "" : mealNames(f, meal.items) });
  // "en 6 andere" must not break inside the count: a no-break space joins the number and the word
  return line.replace(/(\s(?:en|and)) (\d+) (\S+)$/, `$1 $2${String.fromCharCode(0xa0)}$3`);
}

// ---- change (the change page) ----------------------------------------------------------------------------------------------

export type ItemKind = "quick" | "count" | "amount";

/** A QUICK item shows its kcal line only; an item with a portion is changed by its count; any other by its amount. */
export function itemKind(item: SavedMealItem): ItemKind {
  if (item.source === "QUICK") return "quick";
  return item.portion !== null && item.count !== null && item.count > 0 && portionSize(item.portion) !== null ? "count" : "amount";
}

/** The size an item is changed by: its count or its amount; null for a QUICK item. */
export const itemSize = (item: SavedMealItem): number | null => (itemKind(item) === "quick" ? null : itemKind(item) === "count" ? item.count : item.amount);

/** The largest count of a portion item (the shared rule: the amount stays within 3.000 g or ml). */
export function itemMaxCount(item: SavedMealItem): number {
  const size = item.portion ? portionSize(item.portion) : null;
  return size === null ? 100 : Math.max(0.5, Math.min(100, Math.floor(3000 / size.size)));
}

/** The client check of the typed size (D97 5): amount above 0 up to 3.000 g/ml or 20 servings; a count up to the portion's maximum. */
export function parseItemSize(item: SavedMealItem, text: string): number | null {
  const n = parseDecimal(text);
  if (n === null || Number.isNaN(n)) return null;
  const kind = itemKind(item);
  if (kind === "count") {
    const size = item.portion ? portionSize(item.portion) : null;
    return size !== null && !countBad(n, size.size) ? n : null;
  }
  return itemAmountOk(item.unit as FoodUnit, n) ? n : null;
}

/** The item at another size, scaled linearly from its stored values (kcal, macros, alcohol); exact, not rounded. */
export function scaledItem(item: SavedMealItem, size: number): SavedMealItem {
  const base = itemSize(item);
  const by = base !== null && base > 0 ? size / base : 1;
  const kind = itemKind(item);
  return {
    ...item,
    amount: kind === "count" ? item.amount * by : size,
    count: kind === "count" ? size : item.count,
    kcal: item.kcal * by,
    proteinG: times(item.proteinG, by),
    carbsG: times(item.carbsG, by),
    fatG: times(item.fatG, by),
    alcoholG: times(item.alcoholG, by),
  };
}

/** "Samen": the live total of the items as they read now; a macro only when every item knows it. */
export function itemsSum(items: readonly SavedMealItem[]): Per {
  const all = (pick: (i: SavedMealItem) => number | null): number | null => (items.every((i) => pick(i) !== null) ? items.reduce((s, i) => s + (pick(i) as number), 0) : null);
  return { kcal: items.reduce((s, i) => s + i.kcal, 0), protein: all((i) => i.proteinG), carbs: all((i) => i.carbsG), fat: all((i) => i.fatG), alcohol: items.reduce((s, i) => s + (i.alcoholG ?? 0), 0) };
}

/** A row of the change page: the stored item, the size text as typed, and the text it opened with (an untouched text sends no size). */
export interface EditRow {
  item: SavedMealItem;
  text: string;
  opened: string;
}

/** The text a size field opens with: the item's count or amount, up to 2 decimals; a QUICK item has none. */
export const sizeText = (item: SavedMealItem): string => {
  const size = itemSize(item);
  return size === null ? "" : portionsText(size);
};

/**
 * The PUT's items in order (D97 5): a size only for an item whose size changed, so an untouched item keeps its exact values;
 * a QUICK item never has one. Rows with a bad size are the caller's to stop before sending.
 */
export function putItems(rows: readonly EditRow[]): SavedMealItemPut[] {
  return rows.map(({ item, text, opened }) => {
    const kind = itemKind(item);
    const size = kind === "quick" || text === opened ? null : parseItemSize(item, text);
    if (kind === "quick" || size === null || size === itemSize(item)) return { id: item.id };
    return kind === "count" ? { id: item.id, count: size } : { id: item.id, amount: size };
  });
}

/** The name as it is sent: trimmed and capped at 120 code points while typing. */
export const capName = (s: string): string => capCodePoints(s, MEAL_NAME_MAX);
