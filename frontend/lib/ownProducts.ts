// ADR 0022 F28 (B8): the person's own products per 100 g or ml. Pure helpers: the local filter above the search results,
// the form's local checks (they mirror F28.2; the server stays the authority), the body, and the server error mapping.
// An own product is never filled from Open Food Facts data (F28.5): nothing in here reads an OFF product.
import { ApiError, BARCODE_TAKEN, INVALID_NUTRITION, OWN_PRODUCT_LIMIT, OWN_PRODUCT_NOT_FOUND, type FoodProduct, type OwnProductInput } from "@/lib/api";
import { codePoints, numField, parseDecimal, validateNutrition } from "@/lib/food";
import type { FoodKey, FoodWords } from "@/lib/foodWords";

export const OWN_MIN_QUERY = 2;
export const OWN_MAX_ROWS = 5;
export const OWN_TEXT_MAX = 120;

/** Lower case without accents: "Crème" matches "creme". */
export const fold = (s: string): string => s.normalize("NFD").replace(/\p{M}/gu, "").toLowerCase();

/** F28.6a: from 2 code points (trimmed), the own products whose name or brand contains the text, at most 5, in the server's order. */
export function ownMatches(own: readonly FoodProduct[], q: string): FoodProduct[] {
  const needle = fold(q.trim());
  if (codePoints(needle) < OWN_MIN_QUERY) return [];
  return own.filter((p) => fold(p.name).includes(needle) || (p.brand !== null && fold(p.brand).includes(needle))).slice(0, OWN_MAX_ROWS);
}

/** The form's text, as typed. */
export interface OwnForm {
  name: string;
  brand: string;
  barcode: string;
  unit: "g" | "ml";
  kcal: string;
  protein: string;
  carbs: string;
  fat: string;
  alcohol: string;
}

export type OwnField = "name" | "brand" | "barcode" | "kcal" | "protein" | "carbs" | "fat" | "alcohol" | "macros";
export const OWN_FIELDS: readonly OwnField[] = ["name", "brand", "barcode", "kcal", "protein", "carbs", "fat", "alcohol", "macros"];

export const emptyOwnForm = (over: Partial<OwnForm> = {}): OwnForm => ({ name: "", brand: "", barcode: "", unit: "g", kcal: "", protein: "", carbs: "", fat: "", alcohol: "", ...over });

const text = (n: number | null | undefined): string => numField(n ?? null);

/** An own product opened for change: the form filled in from the product (`own:<id>` is a client key, not a barcode). */
export const ownFormOf = (p: FoodProduct): OwnForm => ({
  name: p.name,
  brand: p.brand ?? "",
  barcode: p.code.startsWith("own:") ? "" : p.code,
  unit: p.unit,
  kcal: text(p.per100.kcal),
  protein: text(p.per100.proteinG),
  carbs: text(p.per100.carbsG),
  fat: text(p.per100.fatG),
  alcohol: text(p.per100.alcoholG),
});

const hasControl = (s: string): boolean => /[\u0000-\u001f\u007f]/.test(s);
const num = (s: string): number | null => parseDecimal(s);
const outside = (n: number | null, min: number, max: number): boolean => n !== null && (!Number.isFinite(n) || n < min || n > max);

/** F28.2 as local checks: the fields that fail, by the server's `field` names. Blank brand and barcode mean none. */
export function validateOwn(form: OwnForm): Partial<Record<OwnField, true>> {
  const bad: Partial<Record<OwnField, true>> = {};
  const name = form.name.trim();
  if (name === "" || codePoints(name) > OWN_TEXT_MAX || hasControl(name)) bad.name = true;
  const brand = form.brand.trim();
  if (codePoints(brand) > OWN_TEXT_MAX || hasControl(brand)) bad.brand = true;
  const barcode = form.barcode.trim();
  if (barcode !== "" && !/^[0-9]{6,14}$/.test(barcode)) bad.barcode = true;
  const kcal = num(form.kcal);
  if (kcal === null || outside(kcal, 0, 900)) bad.kcal = true;
  const macros = { protein: num(form.protein), carbs: num(form.carbs), fat: num(form.fat), alcohol: num(form.alcohol) } as const;
  for (const k of ["protein", "carbs", "fat", "alcohol"] as const) if (outside(macros[k], 0, 100)) bad[k] = true;
  // then S1 on 100 g or ml with origin ENTERED: the energy balance with alcohol (field macros), and 7 x alcohol against the kcal
  if (!bad.kcal && !bad.protein && !bad.carbs && !bad.fat && !bad.alcohol && kcal !== null) {
    const s1 = validateNutrition({ name: "x", amount: 100, unit: form.unit, kcal, protein: macros.protein, carbs: macros.carbs, fat: macros.fat, alcohol: macros.alcohol });
    if (s1.alcohol) bad.alcohol = true;
    if (s1.macros) bad.macros = true;
  }
  return bad;
}

/** The POST/PUT body of a form that passed {@link validateOwn}. */
export function ownBody(form: OwnForm): OwnProductInput {
  return {
    name: form.name.trim(),
    brand: form.brand.trim() === "" ? null : form.brand.trim(),
    barcode: form.barcode.trim() === "" ? null : form.barcode.trim(),
    unit: form.unit,
    per100: { kcal: num(form.kcal) as number, proteinG: num(form.protein), carbsG: num(form.carbs), fatG: num(form.fat), alcoholG: num(form.alcohol) },
  };
}

/** F28.6c: the word of each field's line. */
export function ownFieldKey(field: OwnField): FoodKey {
  switch (field) {
    case "kcal":
      return "error.INVALID_NUTRITION.kcalPer100";
    case "protein":
    case "carbs":
    case "fat":
    case "alcohol":
      return "error.INVALID_NUTRITION.macroPer100";
    case "macros":
      return "error.INVALID_NUTRITION.macros";
    case "name":
    case "brand":
      return "error.INVALID_NUTRITION.name";
    case "barcode":
      return "error.INVALID_NUTRITION.barcode";
  }
}

export const ownLines = (bad: Partial<Record<OwnField, true>>, f: FoodWords): Partial<Record<OwnField, string>> =>
  Object.fromEntries((Object.keys(bad) as OwnField[]).map((k) => [k, f(ownFieldKey(k))]));

export interface OwnError {
  /** A line above the buttons. */
  general: string | null;
  fields: Partial<Record<OwnField, string>>;
  /** OWN_PRODUCT_NOT_FOUND: the product is gone; the own list is read again. */
  gone?: true;
}

/** Maps a failed POST, PUT or DELETE of an own product to its words (F28.6c, d); any other failure is "Niet opgeslagen". */
export function ownError(e: unknown, f: FoodWords): OwnError {
  if (e instanceof ApiError) {
    if (e.status === 400 && e.code === INVALID_NUTRITION) {
      const field = OWN_FIELDS.find((k) => k === e.field);
      return field ? { general: null, fields: { [field]: f(ownFieldKey(field)) } } : { general: f("error.INVALID_NUTRITION"), fields: {} };
    }
    if (e.code === BARCODE_TAKEN) return { general: null, fields: { barcode: f("error.BARCODE_TAKEN") } };
    if (e.code === OWN_PRODUCT_LIMIT) return { general: f("error.OWN_PRODUCT_LIMIT"), fields: {} };
    if (e.code === OWN_PRODUCT_NOT_FOUND) return { general: f("error.OWN_PRODUCT_NOT_FOUND"), fields: {}, gone: true };
  }
  return { general: f("food.saveFailed"), fields: {} };
}
