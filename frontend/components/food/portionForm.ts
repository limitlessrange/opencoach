// The form side of natural portions (ADR 0030): nutrition per ONE portion, and the form text for another count. Pure.
import { numField, parseDecimal } from "@/lib/food";
import { stepCount } from "@/lib/portions";
import type { NutritionForm } from "./NutritionFields";

/** kcal and macros of ONE portion; null = unknown (a blank field), which stays unknown at any count. */
export interface Per {
  kcal: number | null;
  protein: number | null;
  carbs: number | null;
  fat: number | null;
  /** ADR 0022 F27: grams of alcohol of ONE portion (a count edit scales it); absent = none. */
  alcohol?: number | null;
}

const val = (s: string): number | null => {
  const n = parseDecimal(s);
  return n === null || Number.isNaN(n) ? null : n;
};

/** The count in a typed text: a number above 0, else null. */
export const countOf = (text: string): number | null => {
  const n = val(text);
  return n !== null && n > 0 ? n : null;
};

/** What the nutrition fields say for `count` portions, divided back to one portion. */
export const perOf = (form: NutritionForm, count: number): Per => ({
  kcal: scale(val(form.kcal), 1 / count),
  protein: scale(val(form.protein), 1 / count),
  carbs: scale(val(form.carbs), 1 / count),
  fat: scale(val(form.fat), 1 / count),
  alcohol: scale(val(form.alcohol), 1 / count),
});

const scale = (v: number | null, by: number): number | null => (v === null ? null : v * by);

/** Per one portion of a different weight: the nutrition follows the grams (a 15 g plakje has 1.5x the kcal of a 10 g one). */
export const perForSize = (per: Per, from: number, to: number): Per => ({
  kcal: scale(per.kcal, to / from),
  protein: scale(per.protein, to / from),
  carbs: scale(per.carbs, to / from),
  fat: scale(per.fat, to / from),
  alcohol: scale(per.alcohol ?? null, to / from),
});

/** The form for `count` portions of `size` (g or ml) each: amount, kcal and macros proportional to the count. */
export const formWithCount = (form: NutritionForm, per: Per, size: number, count: number): NutritionForm => ({
  ...form,
  amount: numField(count * size),
  kcal: numField(scale(per.kcal, count)),
  protein: numField(scale(per.protein, count)),
  carbs: numField(scale(per.carbs, count)),
  fat: numField(scale(per.fat, count)),
  alcohol: numField(scale(per.alcohol ?? null, count)),
});

/** True when the person typed another kcal or macro (so the per-portion nutrition has to be taken from the form again). */
export const nutritionEdited = (a: NutritionForm, b: NutritionForm): boolean => a.kcal !== b.kcal || a.protein !== b.protein || a.carbs !== b.carbs || a.fat !== b.fat || a.alcohol !== b.alcohol;

/**
 * Issue 26 (as the fixed-meal editor, ADR 0022 F28.7b): the nutrition of an item whose amount and nutrition are both typed (an estimated item, an own
 * entry) at `amount` `unit`. Another amount scales kcal and macros from it; typed nutrition makes a new base. Never from the last scaled text, so no
 * edit compounds.
 */
export interface AmountBase extends Per {
  amount: number;
  unit: NutritionForm["unit"];
}

/**
 * The base the fields say now; null while the amount is not a number above 0. A field whose text still reads as `prev` scaled to this amount keeps
 * that unrounded value (fat 0,6 g at 150 g shows 0 at 7 g; a kcal typed there must not turn it into 0 at 150 g again).
 */
export const amountBaseOf = (form: NutritionForm, prev: AmountBase | null = null): AmountBase | null => {
  const amount = countOf(form.amount);
  if (amount === null) return null;
  const by = prev && prev.unit === form.unit ? amount / prev.amount : null;
  const pick = (text: string, old: number | null | undefined): number | null => {
    if (by !== null && old !== null && old !== undefined && text === numField(old * by)) return old * by;
    const v = val(text);
    return v !== null && v >= 0 ? v : null;
  };
  return { amount, unit: form.unit, kcal: pick(form.kcal, prev?.kcal), protein: pick(form.protein, prev?.protein), carbs: pick(form.carbs, prev?.carbs), fat: pick(form.fat, prev?.fat), alcohol: pick(form.alcohol, prev?.alcohol) };
};

/**
 * `next` with its kcal and macros at its amount, scaled from `base`; unchanged without a base, for another unit (grams do not convert to servings)
 * or while the amount is not a number above 0. An unknown value in the base leaves its field as it is.
 */
export const followAmount = (next: NutritionForm, base: AmountBase | null): NutritionForm => {
  const amount = countOf(next.amount);
  if (!base || amount === null || next.unit !== base.unit) return next;
  const by = amount / base.amount;
  const at = (v: number | null | undefined, text: string): string => (v === null || v === undefined ? text : numField(v * by));
  return { ...next, kcal: at(base.kcal, next.kcal), protein: at(base.protein, next.protein), carbs: at(base.carbs, next.carbs), fat: at(base.fat, next.fat), alcohol: at(base.alcohol, next.alcohol) };
};

/** The text after a - / + press (steps of 0.5 to 1, then 1); a blank or bad text steps from 1. */
export const steppedText = (text: string, dir: 1 | -1, max: number): string => {
  const cur = countOf(text) ?? 1;
  return numField(Math.min(max, stepCount(cur, dir)));
};
