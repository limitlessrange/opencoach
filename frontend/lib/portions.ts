// Natural portions (ADR 0030): the fixed list of words, the count stepper arithmetic and the proportional preview. No React, no fetch.
import type { FoodPortion, FoodPortionWords } from "@/lib/api";
import type { Lang } from "@/lib/i18n/lang";

/** The fixed list of ADR 0030 section 1 as a local copy, used for the first render and when `GET /api/food/portions` fails. */
export const FALLBACK_PORTIONS: readonly FoodPortionWords[] = [
  { name: "plakje", singular: { nl: "plakje", en: "slice" }, plural: { nl: "plakjes", en: "slices" } },
  { name: "stuk", singular: { nl: "stuk", en: "piece" }, plural: { nl: "stuks", en: "pieces" } },
  { name: "boterham", singular: { nl: "boterham", en: "slice of bread" }, plural: { nl: "boterhammen", en: "slices of bread" } },
  { name: "eetlepel", singular: { nl: "eetlepel", en: "tablespoon" }, plural: { nl: "eetlepels", en: "tablespoons" } },
  { name: "theelepel", singular: { nl: "theelepel", en: "teaspoon" }, plural: { nl: "theelepels", en: "teaspoons" } },
  { name: "kopje", singular: { nl: "kopje", en: "cup" }, plural: { nl: "kopjes", en: "cups" } },
  { name: "glas", singular: { nl: "glas", en: "glass" }, plural: { nl: "glazen", en: "glasses" } },
  { name: "schaaltje", singular: { nl: "schaaltje", en: "small bowl" }, plural: { nl: "schaaltjes", en: "small bowls" } },
  { name: "bord", singular: { nl: "bord", en: "plate" }, plural: { nl: "borden", en: "plates" } },
  { name: "portie", singular: { nl: "portie", en: "serving" }, plural: { nl: "porties", en: "servings" } },
];

/** The word of a portion for a count: the singular for exactly 1, else the plural. An unknown name is shown as it is. */
export function portionWord(list: readonly FoodPortionWords[], name: string, count: number, lang: Lang): string {
  const entry = list.find((p) => p.name === name);
  if (!entry) return name;
  return count === 1 ? entry.singular[lang] : entry.plural[lang];
}

export const MIN_COUNT = 0.5;
/** The amount of an entry never exceeds 3000 g/ml (S1), so the count stops there. */
export const MAX_AMOUNT = 3000;

/** What ONE portion weighs or holds, and in which unit. */
export function portionSize(p: FoodPortion): { size: number; unit: "g" | "ml" } | null {
  if (p.grams !== null && p.grams > 0) return { size: p.grams, unit: "g" };
  if (p.ml !== null && p.ml > 0) return { size: p.ml, unit: "ml" };
  return null;
}

const round2 = (n: number): number => Math.round(n * 100) / 100;

/**
 * The next count of a - / + stepper: steps of 0.5 up to 1, steps of 1 above it, never below 0.5. A count that is not on the
 * grid (a typed 2.5) first lands on it: down goes to 2, up goes to 3.
 */
export function stepCount(count: number, dir: 1 | -1): number {
  if (dir === 1) return round2(count < 1 ? Math.floor(count * 2) / 2 + 0.5 : Math.floor(count) + 1);
  if (count <= 1) return Math.max(MIN_COUNT, round2(Math.ceil(count * 2) / 2 - 0.5));
  return Number.isInteger(count) ? count - 1 : Math.floor(count);
}

export const MAX_COUNT = 100;

/** PO2: the largest count: at most 100, and the amount stays within the S1 limit for a portion of `size`. */
export const maxCount = (size: number): number => Math.max(MIN_COUNT, Math.min(MAX_COUNT, Math.floor(MAX_AMOUNT / size)));

/** PO1 c / PO2: what one portion may weigh or hold: 500, or 1000 for a bord or a portie. */
export const maxSize = (name: string): number => (name === "bord" || name === "portie" ? 1000 : 500);

/** True when `size` is not a number above 0 and within the bound of the portion. */
export const sizeBad = (name: string, size: number | null): boolean => size === null || !Number.isFinite(size) || size <= 0 || size > maxSize(name);

/** True when a count is not above 0 or passes the cap for a portion of `size`. */
export const countBad = (count: number | null, size: number): boolean => count === null || count <= 0 || count > maxCount(size);

/** A value scaled to another count; null (unknown) stays null. */
export const scaled = (v: number | null, from: number, to: number): number | null => (v === null || from <= 0 ? v : (v * to) / from);
