"use client";

import type { ReactNode } from "react";
import type { FoodUnit } from "@/lib/api";
import { numField, parseDecimal, type FoodField, type NutritionInput } from "@/lib/food";
import { Field } from "./FoodBits";
import { useF } from "./useF";

/** The text of the fields of one item (name, amount, kcal, macros), as typed. */
export interface NutritionForm {
  name: string;
  amount: string;
  unit: FoodUnit;
  kcal: string;
  protein: string;
  carbs: string;
  fat: string;
  /** ADR 0022 F27: grams of alcohol; the field is only shown for an item that has some (or in the own-product form). */
  alcohol: string;
}

export const emptyForm = (over: Partial<NutritionForm> = {}): NutritionForm => ({ name: "", amount: "1", unit: "serving", kcal: "", protein: "", carbs: "", fat: "", alcohol: "", ...over });

export const formOf = (v: { name: string; amount: number; unit: FoodUnit; kcal: number | null; proteinG: number | null; carbsG: number | null; fatG: number | null; alcoholG?: number | null }): NutritionForm => ({
  name: v.name,
  amount: numField(v.amount),
  unit: v.unit,
  kcal: numField(v.kcal),
  protein: numField(v.proteinG),
  carbs: numField(v.carbsG),
  fat: numField(v.fatG),
  alcohol: numField(v.alcoholG ?? null),
});

/** F27.6: the alcohol field belongs to an item that has alcohol above 0 (it keeps showing while the person edits it). */
export const hasAlcohol = (v: { alcoholG?: number | null }): boolean => (v.alcoholG ?? 0) > 0;

/** Typed text -> S1 input; NaN stays NaN so the validator flags it (a blank macro is unknown, never 0). */
export function inputOf(form: NutritionForm): NutritionInput {
  const n = (s: string) => parseDecimal(s);
  return { name: form.name.trim(), amount: n(form.amount), unit: form.unit, kcal: n(form.kcal), protein: n(form.protein), carbs: n(form.carbs), fat: n(form.fat), alcohol: n(form.alcohol) };
}

type Errors = Partial<Record<FoodField, string>>;

/** Name, optional amount + unit, calories, the three macros: one set of fields for Snel, an estimate item and the entry editor. */
export function NutritionFields({
  idp,
  form,
  onChange,
  errors,
  amount = false,
  nameHint = false,
  macrosHint = false,
  alcohol = false,
  between,
  after,
}: {
  idp: string;
  form: NutritionForm;
  onChange: (next: NutritionForm) => void;
  errors: Errors;
  amount?: boolean;
  nameHint?: boolean;
  macrosHint?: boolean;
  /** Show the alcohol field (F27.6: only for an item that has alcohol; the own-product form always). */
  alcohol?: boolean;
  /** Fields between the name and the calories (the own-product form: brand, barcode, unit and the "per 100" heading). */
  between?: ReactNode;
  /** Under the macro fields and their error (ADR 0022 F32: the editor's "Laat de coach schatten" and its result line). */
  after?: ReactNode;
}) {
  const { f } = useF();
  const set = <K extends keyof NutritionForm>(k: K, v: NutritionForm[K]) => onChange({ ...form, [k]: v });
  const a11y = (field: FoodField) => ({ "aria-invalid": errors[field] ? (true as const) : undefined, "aria-describedby": errors[field] ? `${idp}-${field}-err` : undefined });
  const macro = (field: "protein" | "carbs" | "fat" | "alcohol", label: string) => (
    <div className="fa-field">
      <label htmlFor={`${idp}-${field}`}>{label}</label>
      <input id={`${idp}-${field}`} inputMode="decimal" value={form[field]} {...a11y(field)} onChange={(e) => set(field, e.target.value)} />
    </div>
  );
  const macroError = errors.protein ?? errors.carbs ?? errors.fat ?? errors.alcohol ?? errors.macros;
  const macroErrorId = errors.protein ? `${idp}-protein-err` : errors.carbs ? `${idp}-carbs-err` : errors.fat ? `${idp}-fat-err` : errors.alcohol ? `${idp}-alcohol-err` : `${idp}-macros-err`;
  return (
    <>
      <Field id={`${idp}-name`} label={f("food.quick.name")} hint={nameHint ? f("food.quick.nameHint") : undefined} error={errors.name ?? null}>
        <input id={`${idp}-name`} value={form.name} {...a11y("name")} onChange={(e) => set("name", e.target.value)} />
      </Field>
      {between}
      {amount && (
        <Field id={`${idp}-amount`} label={f("food.amount.title")} error={errors.amount ?? null}>
          <div className="fa-amountrow">
            <input id={`${idp}-amount`} inputMode="decimal" value={form.amount} {...a11y("amount")} onChange={(e) => set("amount", e.target.value)} />
            <select aria-label={f("food.amount.title")} value={form.unit} onChange={(e) => set("unit", e.target.value as FoodUnit)}>
              {(["g", "ml", "serving"] as const).map((u) => (
                <option key={u} value={u}>
                  {f(`food.unit.${u}`)}
                </option>
              ))}
            </select>
          </div>
        </Field>
      )}
      <Field id={`${idp}-kcal`} label={f("food.quick.kcal")} error={errors.kcal ?? null}>
        <input id={`${idp}-kcal`} inputMode="decimal" value={form.kcal} {...a11y("kcal")} onChange={(e) => set("kcal", e.target.value)} />
      </Field>
      <div className="fa-macrowrap">
        <div className={alcohol ? "fa-macros fa-macros4" : "fa-macros"}>
          {macro("protein", f("food.quick.protein"))}
          {macro("carbs", f("food.quick.carbs"))}
          {macro("fat", f("food.quick.fat"))}
          {alcohol && macro("alcohol", f("food.quick.alcohol"))}
        </div>
      </div>
      {macroError && (
        <p className="fa-err" id={macroErrorId}>
          {macroError}
        </p>
      )}
      {macrosHint && <p className="fa-foot3">{f("food.quick.macrosHint")}</p>}
      {after}
    </>
  );
}
