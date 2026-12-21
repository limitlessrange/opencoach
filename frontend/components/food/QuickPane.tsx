"use client";

import { useState } from "react";
import { postFoodEntry, type FoodSlot } from "@/lib/api";
import { validateNutrition, validationLines, writeError, type FoodField } from "@/lib/food";
import { CommitRow } from "./AmountStep";
import { SlotPicker } from "./FoodBits";
import { emptyForm, inputOf, NutritionFields, type NutritionForm } from "./NutritionFields";
import type { AddContext } from "./addContext";
import { useF } from "./useF";

/** food.md 4.7 Snel: name optional, calories, macros optional; POST {source: QUICK, amount: 1, unit: serving} (F1.4). */
export function QuickPane({ ctx, prefill, docked }: { ctx: AddContext; prefill: Partial<NutritionForm>; docked: boolean }) {
  const { f } = useF();
  const [form, setForm] = useState<NutritionForm>(() => emptyForm(prefill));
  const [slot, setSlotRaw] = useState<FoodSlot | null>(ctx.chosenSlot ?? ctx.defaultSlot);
  const setSlot = (s: FoodSlot) => {
    setSlotRaw(s);
    ctx.onSlot(s);
  };
  const [slotMissing, setSlotMissing] = useState(false);
  const [errors, setErrors] = useState<Partial<Record<FoodField, string>>>({});
  const [general, setGeneral] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  async function commit() {
    if (slot === null) return setSlotMissing(true);
    const input = { ...inputOf(form), amount: 1, unit: "serving" as const };
    const bad = validateNutrition(input);
    setGeneral(null);
    if (Object.keys(bad).length > 0) return setErrors(validationLines(bad, f, "serving"));
    setErrors({});
    setBusy(true);
    try {
      const entry = await postFoodEntry({ date: ctx.date, slot, source: "QUICK", name: input.name, amount: 1, unit: "serving", kcal: input.kcal, proteinG: input.protein, carbsG: input.carbs, fatG: input.fat });
      setForm(emptyForm());
      ctx.onAdded(entry.name, slot);
    } catch (e) {
      const err = writeError(e, f, "serving");
      setErrors(err.fields);
      // Snel has no amount field (it is always 1 serving, F1.4): an amount line goes above the commit
      setGeneral(err.general ?? err.fields.amount ?? null);
    } finally {
      setBusy(false);
    }
  }

  return (
    <form
      className="fa-step fa-quick"
      aria-label={f("food.method.QUICK")}
      noValidate
      onSubmit={(e) => {
        e.preventDefault();
        void commit();
      }}
    >
      <NutritionFields idp="fa-q" form={form} onChange={setForm} errors={errors} nameHint macrosHint />
      <SlotPicker id="fa-q-slot" value={slot} onChange={setSlot} missing={slotMissing && slot === null} />
      {general && (
        <p className="fa-err" role="alert">
          {general}
        </p>
      )}
      {docked ? (
        <div className="fa-commit fa-commit-end">
          <button type="submit" className="wk-primary" disabled={busy}>
            {f("food.amount.add")}
          </button>
        </div>
      ) : (
        <CommitRow busy={busy} onCancel={ctx.onCancel} label={f("food.amount.add")} />
      )}
    </form>
  );
}
