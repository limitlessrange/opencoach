"use client";

import { useEffect, useRef, useState } from "react";
import { Segmented } from "@/components/ui/Segmented";
import { createOwnProduct, deleteOwnProduct, updateOwnProduct, type FoodProduct } from "@/lib/api";
import type { FoodField } from "@/lib/food";
import { emptyOwnForm, ownBody, ownError, ownFormOf, ownLines, validateOwn, type OwnField, type OwnForm } from "@/lib/ownProducts";
import { StepBar } from "./AmountStep";
import { Field, Spinner } from "./FoodBits";
import { NutritionFields, type NutritionForm } from "./NutritionFields";
import { useF } from "./useF";

/** What the form opens with: a new product (the typed barcode or the search words, never data of an Open Food Facts product, F28.5) or one to change. */
export type OwnMode = { kind: "new"; prefill: { name?: string; barcode?: string } } | { kind: "edit"; product: FoodProduct };

/**
 * ADR 0022 F28.6c, d: the own-product form (name, brand, barcode, unit, the values per 100 g or ml, alcohol always shown).
 * Save -> `onSaved(product)` (the amount step opens); an own product being changed also offers delete with a confirm.
 */
export function OwnProductForm({ mode, backLabel, onBack, onSaved, onDeleted, onGone }: { mode: OwnMode; backLabel: string; onBack: () => void; onSaved: (p: FoodProduct) => void; onDeleted: () => void; onGone: (text: string | null) => void }) {
  const { f } = useF();
  const editing = mode.kind === "edit" ? mode.product : null;
  const [form, setForm] = useState<OwnForm>(() => (mode.kind === "edit" ? ownFormOf(mode.product) : emptyOwnForm(mode.prefill)));
  const [errors, setErrors] = useState<Partial<Record<OwnField, string>>>({});
  const [general, setGeneral] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [confirming, setConfirming] = useState(false);
  const well = useRef<HTMLDivElement>(null);
  const set = <K extends keyof OwnForm>(k: K, v: OwnForm[K]) => setForm((cur) => ({ ...cur, [k]: v }));

  // opening the delete confirm moves the focus into it (food.md 12)
  useEffect(() => {
    if (confirming) well.current?.focus();
  }, [confirming]);

  async function save() {
    setGeneral(null);
    const bad = validateOwn(form);
    if (Object.keys(bad).length > 0) return setErrors(ownLines(bad, f));
    setErrors({});
    setBusy(true);
    try {
      const body = ownBody(form);
      const saved = editing && editing.ownProductId != null ? await updateOwnProduct(editing.ownProductId, body) : await createOwnProduct(body);
      onSaved(saved);
    } catch (e) {
      const err = ownError(e, f);
      if (err.gone) return onGone(err.general);
      setErrors(err.fields);
      setGeneral(err.general);
    } finally {
      setBusy(false);
    }
  }

  async function remove() {
    if (!editing || editing.ownProductId == null) return;
    setBusy(true);
    setGeneral(null);
    try {
      await deleteOwnProduct(editing.ownProductId);
      onDeleted();
    } catch (e) {
      const err = ownError(e, f);
      if (err.gone) return onGone(err.general);
      setGeneral(err.general);
      setConfirming(false);
    } finally {
      setBusy(false);
    }
  }

  const unitWord = f(`food.unit.${form.unit}`);
  const a11y = (field: OwnField) => ({ "aria-invalid": errors[field] ? (true as const) : undefined, "aria-describedby": errors[field] ? `fa-own-${field}-err` : undefined });
  const nform: NutritionForm = { name: form.name, amount: "", unit: form.unit, kcal: form.kcal, protein: form.protein, carbs: form.carbs, fat: form.fat, alcohol: form.alcohol };
  const fieldErrors: Partial<Record<FoodField, string>> = { name: errors.name, kcal: errors.kcal, protein: errors.protein, carbs: errors.carbs, fat: errors.fat, alcohol: errors.alcohol, macros: errors.macros };

  return (
    <form
      className="fa-step fa-own"
      aria-labelledby="fa-own-h"
      noValidate
      onSubmit={(e) => {
        e.preventDefault();
        void save();
      }}
    >
      <StepBar back={onBack} backLabel={backLabel} />
      <h3 id="fa-own-h" className="fa-steptitle">
        {f("food.own.formTitle")}
      </h3>
      <NutritionFields
        idp="fa-own"
        form={nform}
        onChange={(n) => setForm((cur) => ({ ...cur, name: n.name, kcal: n.kcal, protein: n.protein, carbs: n.carbs, fat: n.fat, alcohol: n.alcohol }))}
        errors={fieldErrors}
        alcohol
        between={
          <>
            <Field id="fa-own-brand" label={f("food.own.brand")} hint={f("food.quick.nameHint")} error={errors.brand ?? null}>
              <input id="fa-own-brand" value={form.brand} {...a11y("brand")} onChange={(e) => set("brand", e.target.value)} />
            </Field>
            <Field id="fa-own-barcode" label={f("food.own.barcode")} hint={f("food.quick.nameHint")} error={errors.barcode ?? null}>
              <input id="fa-own-barcode" inputMode="numeric" autoComplete="off" value={form.barcode} {...a11y("barcode")} onChange={(e) => set("barcode", e.target.value)} />
            </Field>
            <Segmented
              legend={f("food.own.unit")}
              name="fa-own-unit"
              className="wk-seg fa-unit"
              value={form.unit}
              onChange={(v) => set("unit", v as "g" | "ml")}
              options={[
                { value: "g", label: f("food.unit.g") },
                { value: "ml", label: f("food.unit.ml") },
              ]}
            />
            <h4 className="fa-grouphead">{f("food.own.per100", { unit: unitWord })}</h4>
          </>
        }
      />
      <p className="fa-foot3">{f("food.own.labelHint")}</p>
      {general && (
        <p className="fa-err" role="alert">
          {general}
        </p>
      )}
      <div className="fa-commit">
        <button type="button" className="ui-btn2" disabled={busy} onClick={onBack}>
          {f("food.cancel")}
        </button>
        <button type="submit" className="wk-primary" disabled={busy}>
          {busy && !confirming && <Spinner />}
          {f("food.save")}
        </button>
      </div>
      {editing && (
        <div className="fd-delete">
          {confirming ? (
            <div ref={well} tabIndex={-1} role="group" className="fd-deletewell" aria-label={f("food.edit.deleteConfirm", { name: editing.name })}>
              <p className="fd-deleteq">{f("food.edit.deleteConfirm", { name: editing.name })}</p>
              <p className="fa-foot2">{f("food.own.deleteNote")}</p>
              <div className="fa-commit">
                <button type="button" className="ui-btn2" disabled={busy} onClick={() => setConfirming(false)}>
                  {f("food.cancel")}
                </button>
                <button type="button" className="wk-outline" disabled={busy} onClick={() => void remove()}>
                  {busy && <Spinner />}
                  {f("food.edit.delete")}
                </button>
              </div>
            </div>
          ) : (
            <button type="button" className="wk-textbtn wk-del fd-deleteverb" disabled={busy} onClick={() => setConfirming(true)}>
              {f("food.edit.delete")}
            </button>
          )}
        </div>
      )}
    </form>
  );
}
