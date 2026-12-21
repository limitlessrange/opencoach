// ADR 0022 ruling F15: fixed meals in the client (build one from a logged slot, merge it into the profile's list, words).
import { ApiError, WEEKDAYS, getCoachProfile, putCoachProfile, type CoachProfile, type FixedMeal, type FixedMealItem, type FixedMealOut, type FoodEntry, type FoodSlot, type FoodUnit, type MacroEstimate, type MealSlot, type Nova, type Weekday } from "@/lib/api";
import { novaPicked, novaSelected, novaSent } from "@/lib/nova";
import type { FoodKey, FoodWords } from "@/lib/foodWords";
import { kcalN, lowerFirst } from "@/lib/food";
import { cleanMicros, scaleMicros } from "@/lib/micros";
import { activeLocale } from "@/lib/i18n";
import { weekdayLabel } from "@/lib/planWeek";
import type { W } from "@/lib/planWords";

export const FIXED_NAME_MAX = 120;
export const FIXED_ITEMS_MAX = 10;

/** Σ kcal of the items, rounded. */
export const fixedMealKcal = (m: FixedMeal): number => Math.round(m.items.reduce((s, i) => s + i.kcal, 0));

/** One short weekday name for `{days}`: lower case in Dutch (ma, di, ...), as the server's card writes it; English stays Mon, Tue, ... */
const dayName = (d: Weekday): string => (activeLocale().startsWith("nl") ? weekdayLabel(d).toLowerCase() : weekdayLabel(d));

/** `fixedMeal.everyDay` for all seven, else the short weekday names in week order joined with ", ". */
export function daysText(f: FoodWords, days: readonly Weekday[]): string {
  if (WEEKDAYS.every((d) => days.includes(d))) return f("fixedMeal.everyDay");
  return WEEKDAYS.filter((d) => days.includes(d)).map(dayName).join(", ");
}

/** One row of Settings > Coach > Vaste maaltijden (`fixedMeal.line`). */
export const fixedMealLine = (f: FoodWords, w: W, m: FixedMeal): string =>
  f("fixedMeal.line", { slot: w(`meal.${m.slot}`), name: m.name, kcal: kcalN(fixedMealKcal(m)), days: daysText(f, m.weekdays) });

/** `{slot}` mid-sentence: the meal.* word lower-cased. */
export const slotMid = (w: W, slot: MealSlot): string => lowerFirst(w(`meal.${slot}`));

/** ADR 0041 V15 ("Maak dit je vaste ..."): a logged entry's known micros go with its item; none known = no key (a hand-typed item has none). */
const microsPart = (micros: FoodEntry["micros"]): { micros?: Record<string, number> } => {
  const clean = cleanMicros(micros);
  return clean ? { micros: clean } : {};
};

/** ADR 0042 row 21/22: an item's nova as the PUT carries it, `{group, source}` as read (N16); none or one this client does not read = no key. */
export const novaPart = (nova: FixedMealItem["nova"]): { nova?: Nova } => {
  const sent = novaSent(nova);
  return sent ? { nova: sent } : {};
};

/** The item as the editor's PUT sends it: its nova as `{group, source}`, a source this client does not read left out (N17). */
export function withSentNova(item: FixedMealItem): FixedMealItem {
  const { nova, ...rest } = item;
  return { ...rest, ...novaPart(nova) };
}

/**
 * ADR 0042 row 22 (N18): a pick in the fixed meal editor. `original` is the item as the editor opened it: a group sets `{group, USER}`, "Onbekend" (null)
 * sets none, and picking the group the item opened with restores its original `{group, source}` (no change, no USER).
 */
export function withNovaPick(item: FixedMealItem, original: FixedMealItem["nova"], choice: number | null): FixedMealItem {
  const { nova, ...rest } = item;
  void nova;
  const next = choice === novaSelected(original) ? original : novaPicked(choice);
  return next ? { ...rest, nova: next } : rest;
}

/** The items a slot's entries make: only the person's own, visible entries that have kcal (S1 needs it); at most 10. */
export function itemsOf(entries: readonly FoodEntry[]): FixedMealItem[] {
  return entries
    .filter((e) => e.source !== "GARMIN" && !e.hidden && !e.invalid && e.kcal !== null)
    .slice(0, FIXED_ITEMS_MAX)
    .map((e) => ({ name: e.name.trim() || "-", amount: e.amount, unit: e.unit, kcal: e.kcal as number, proteinG: e.proteinG, carbsG: e.carbsG, fatG: e.fatG, ...(e.alcoholG != null ? { alcoholG: e.alcoholG } : {}), ...microsPart(e.micros), ...novaPart(e.nova) }));
}

// ---- ADR 0022 F28.7: the items of a fixed meal in the editor (amount, scaling, the total) ----------------------------------

/** S1's amount bounds, checked locally: more than 0 and at most 3000 g or ml, or 20 servings. */
export const itemAmountOk = (unit: FoodUnit, n: number | null): n is number => n !== null && Number.isFinite(n) && n > 0 && n <= (unit === "serving" ? 20 : 3000);

const round1 = (n: number): number => Math.round(n * 10) / 10;

/**
 * F28.7b: the item at another amount, its kcal, protein, carbs, fat and alcohol scaled linearly from the values it had when the
 * editor opened (new / opened amount). Exact, not rounded (the lines and the total follow at once); {@link roundItem} on save.
 * An unknown value (null) stays unknown; an item opened at amount 0 cannot be scaled and keeps its values.
 */
export function scaleItem(opened: FixedMealItem, amount: number): FixedMealItem {
  const by = opened.amount > 0 ? amount / opened.amount : 1;
  const s = (v: number | null): number | null => (v === null ? null : v * by);
  return {
    ...opened,
    amount,
    kcal: opened.kcal * by,
    proteinG: s(opened.proteinG),
    carbsG: s(opened.carbsG),
    fatG: s(opened.fatG),
    ...(opened.alcoholG === undefined ? {} : { alcoholG: s(opened.alcoholG) }),
    // ADR 0041 V15: the micros scale with the amount, the same helper as the estimate list (a unit change, not possible here, would drop them)
    ...(opened.micros === undefined ? {} : { micros: scaleMicros(opened.micros, opened.amount, opened.unit, amount, opened.unit) }),
  };
}

/** F28.7b: "rounded to 0.1 on save". */
export function roundItem(item: FixedMealItem): FixedMealItem {
  const r = (v: number | null): number | null => (v === null ? null : round1(v));
  return { ...item, kcal: round1(item.kcal), proteinG: r(item.proteinG), carbsG: r(item.carbsG), fatG: r(item.fatG), ...(item.alcoholG === undefined ? {} : { alcoholG: r(item.alcoholG) }) };
}

/**
 * F28.7a: the total line's numbers: a macro only when every item knows it (as `FixedMeal.proteinG`); alcohol is the sum,
 * a null alcohol meaning none (it only shows above 0 anyway).
 */
export function itemsTotal(items: readonly FixedMealItem[]): { kcal: number; protein: number | null; carbs: number | null; fat: number | null; alcohol: number } {
  const all = (pick: (i: FixedMealItem) => number | null): number | null => (items.every((i) => pick(i) !== null) ? items.reduce((s, i) => s + (pick(i) as number), 0) : null);
  return { kcal: items.reduce((s, i) => s + i.kcal, 0), protein: all((i) => i.proteinG), carbs: all((i) => i.carbsG), fat: all((i) => i.fatG), alcohol: items.reduce((s, i) => s + (i.alcoholG ?? 0), 0) };
}

/** F15.9: makeFromSlot is hidden under a slot that already holds an entry logged from a fixed meal. */
export const holdsFixedEntry = (entries: readonly FoodEntry[]): boolean => entries.some((e) => !!e.fixedMealId);

/** F15.7(b): the fixed meal a slot's entries make: name = the names joined with " + " (max 120), every weekday. */
export function fixedMealFromEntries(slot: FoodSlot, entries: readonly FoodEntry[]): FixedMeal | null {
  const items = itemsOf(entries);
  if (items.length === 0) return null;
  const joined = items.map((i) => i.name).join(" + ");
  const name = joined.length > FIXED_NAME_MAX ? `${joined.slice(0, FIXED_NAME_MAX - 1).trimEnd()}…` : joined;
  return { slot, name, weekdays: [...WEEKDAYS], items, since: null, madeFrom: null };
}

/** What adding `meal` takes from the others: per other meal of the same slot, the overlapping days (F15.9). */
export function overlapsOf(list: readonly FixedMeal[], meal: Pick<FixedMeal, "slot" | "weekdays">, selfId?: string): { name: string; days: Weekday[] }[] {
  return list
    .filter((m) => m.id !== selfId && m.slot === meal.slot)
    .map((m) => ({ name: m.name, days: WEEKDAYS.filter((d) => m.weekdays.includes(d) && meal.weekdays.includes(d)) }))
    .filter((o) => o.days.length > 0);
}

/**
 * The list with `meal` added (F15.9): another meal of the same slot loses only the overlapping days and goes when none are
 * left; nothing else is dropped.
 */
export function withFixedMeal(list: readonly FixedMeal[], meal: FixedMeal): FixedMeal[] {
  const rest = list
    .filter((m) => m.id === undefined || m.id !== meal.id)
    .map((m) => (m.slot === meal.slot ? { ...m, weekdays: m.weekdays.filter((d) => !meal.weekdays.includes(d)) } : m))
    .filter((m) => m.weekdays.length > 0);
  return [...rest, meal];
}

/** `since` and `madeFrom` are server-set and read-only: never sent back. */
export const outgoing = (list: readonly FixedMeal[]): FixedMealOut[] =>
  list.map((m) => ({ ...(m.id === undefined ? {} : { id: m.id }), slot: m.slot, name: m.name, weekdays: m.weekdays, items: m.items }));

/**
 * F15.9: the general profile form and the coach toggle leave `fixedMeals` out of their PUT (absent keeps the stored list).
 * ADR 0031 A7.6: the same for `weighDays`; only the profile form adds it back, and only when the person changed it.
 */
export function withoutFixedMeals(profile: CoachProfile): Omit<CoachProfile, "fixedMeals"> {
  const { fixedMeals, weighDays, ...rest } = profile;
  void fixedMeals;
  void weighDays;
  return rest;
}

/**
 * F15.9: a fixed-meal action sends `fixedMeals` only after a fresh GET of the profile, so a stale page never wipes or
 * resurrects a meal. `change` receives the stored list; the saved profile comes back.
 */
export async function saveFixedMeals(change: (stored: FixedMeal[]) => FixedMeal[]): Promise<CoachProfile> {
  const profile = await getCoachProfile();
  return putCoachProfile({ ...profile, fixedMeals: outgoing(change(profile.fixedMeals ?? [])) });
}

/** ADR 0022 F34.1: a named item with a kcal and an unknown protein, carbs or fat. A null alcohol never makes an item eligible. */
export const itemMacrosEstimable = (item: FixedMealItem): boolean => item.name.trim().length > 0 && Number.isFinite(item.kcal) && (item.proteinG === null || item.carbsG === null || item.fatG === null);

/** F34.6d: the item as it was sent, with the fields named in `filled` set (a field not named keeps its value). */
export function withItemFill(sent: FixedMealItem, answer: MacroEstimate): FixedMealItem {
  const next = { ...sent };
  for (const key of answer.filled) next[key] = answer[key];
  return next;
}

/**
 * F34.6f: what a refused fill says and whether the link stays. `key` is an ADR 0022 food word, or the ADR 0021 `error.MODEL_BUSY`;
 * null = an older server without the route (404 without a code): the link goes, silently.
 */
export function itemFillFailure(e: unknown): { key: FoodKey | "error.MODEL_BUSY"; keep: boolean } | null {
  const code = e instanceof ApiError ? e.code : null;
  if (e instanceof ApiError && e.status === 404 && code === null) return null;
  switch (code) {
    case "MODEL_BUSY":
      return { key: "error.MODEL_BUSY", keep: true };
    case "MACROS_KNOWN":
    case "COACH_DISABLED":
    case "COACH_UNAVAILABLE":
    case "ESTIMATE_DAILY_LIMIT":
    case "INVALID_NUTRITION":
      return { key: `error.${code}`, keep: false };
    case "MACROS_NOT_ESTIMATED":
      return { key: "food.fixedItems.notEstimated", keep: false };
    default:
      return { key: "food.entry.estimateFailed", keep: true };
  }
}
