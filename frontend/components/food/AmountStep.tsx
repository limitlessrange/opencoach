"use client";

import { useState } from "react";
import { Segmented } from "@/components/ui/Segmented";
import { postFoodEntry, type FoodProduct, type FoodRecipe, type FoodSlot, type FoodUnit } from "@/lib/api";
import {
  capCodePoints,
  kcalN,
  nb,
  numField,
  parseDecimal,
  previewText,
  productNutrition,
  validateNutrition,
  validationLines,
  writeError,
  type FoodField,
} from "@/lib/food";
import { countBad, maxCount, portionSize } from "@/lib/portions";
import { CountStepper } from "./CountStepper";
import { RowNova } from "./Nova";
import { Attribution, Field, Nums, Spinner, SlotPicker } from "./FoodBits";
import { countOf, steppedText } from "./portionForm";
import type { AddContext } from "./addContext";
import { useF } from "./useF";
import { usePortions } from "./usePortions";

const round1 = (n: number | null): number | null => (n === null ? null : Math.round(n * 10) / 10);

/** `per100` line of a product: "Huismerk · 120 kcal per 100 g" or "… · calorieën onbekend". */
export function productLine(f: ReturnType<typeof useF>["f"], p: Pick<FoodProduct, "brand" | "per100" | "unit">): string {
  const per100 = p.per100.kcal === null ? f("food.search.noKcal") : nb(f("food.search.per100", { kcal: kcalN(p.per100.kcal), unit: p.unit }));
  return f("food.search.resultLine", { brand: p.brand, per100 });
}

function Preview({ kcal, protein, carbs, fat, alcohol }: { kcal: number | null; protein: number | null; carbs: number | null; fat: number | null; alcohol: number | null }) {
  const { f } = useF();
  const text = previewText(f, { kcal, protein, carbs, fat, alcohol });
  return (
    <p className="fa-preview" aria-live="polite">
      <Nums text={text} />
    </p>
  );
}

export function StepBar({ back, backLabel }: { back: () => void; backLabel: string }) {
  return (
    <button type="button" className="fa-back" onClick={back}>
      <span aria-hidden="true">‹&nbsp;</span>
      {backLabel}
    </button>
  );
}

export function CommitRow({ busy, onCancel, label }: { busy: boolean; onCancel: () => void; label: string }) {
  const { f } = useF();
  return (
    <div className="fa-commit">
      <button type="button" className="ui-btn2" disabled={busy} onClick={onCancel}>
        {f("food.cancel")}
      </button>
      <button type="submit" className="wk-primary" disabled={busy}>
        {busy && <Spinner />}
        {label}
      </button>
    </div>
  );
}

/** food.md 4.5: an Open Food Facts product, amount in g/ml or servings, the slot, a live preview. */
export function ProductStep({
  ctx,
  product,
  initial,
  backLabel,
  onBack,
  onEstimate,
  onEditOwn,
}: {
  ctx: AddContext;
  product: FoodProduct;
  initial: { amount: number; unit: FoodUnit };
  backLabel: string;
  onBack: () => void;
  /** F18: opens Beschrijven with the product name; absent = describing is unavailable. */
  onEstimate?: (text: string) => void;
  /** ADR 0022 F28.6d: an own product's "Product aanpassen" verb opens the form filled in. */
  onEditOwn?: (product: FoodProduct) => void;
}) {
  const { f } = useF();
  const portions = usePortions();
  // F28: an own product posts source OWN with its id (the server computes from its per 100); no Open Food Facts words or attribution
  const own = product.source === "OWN" && product.ownProductId != null;
  const [amountText, setAmountText] = useState(numField(initial.amount));
  const [unit, setUnit] = useState<FoodUnit>(initial.unit);
  const [slot, setSlot] = useState<FoodSlot | null>(ctx.chosenSlot ?? ctx.defaultSlot);
  const [slotMissing, setSlotMissing] = useState(false);
  const [errors, setErrors] = useState<Partial<Record<FoodField, string>>>({});
  const [general, setGeneral] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  // ADR 0030: a product that carries a portion is added as a count of it, with a switch to grams
  const pSize = product.portion ? portionSize(product.portion) : null;
  const hasPortion = pSize !== null && product.portion != null && product.count != null && product.count > 0;
  const [asPortion, setAsPortion] = useState(hasPortion);
  const [countText, setCountText] = useState(numField(product.count ?? 1));
  const portionMode = hasPortion && asPortion;
  const count = countOf(countText);
  const sizeUnit: FoodUnit = pSize?.unit ?? unit;

  const typed = parseDecimal(amountText);
  const amount = portionMode ? (count !== null && pSize && !countBad(count, pSize.size) ?Math.round(count * pSize.size * 100) / 100 : null) : typed;
  const valid = amount !== null && !Number.isNaN(amount);
  const effUnit: FoodUnit = portionMode ? sizeUnit : unit;
  const nutrition = valid ? productNutrition(product.per100, amount, effUnit, product.servingG) : null;
  const kcal = nutrition?.kcal ?? null;
  const units: { value: string; label: string }[] = [
    { value: product.unit, label: f(`food.unit.${product.unit}`) },
    ...(product.servingG !== null ? [{ value: "serving", label: f("food.unit.serving") }] : []),
  ];

  async function commit() {
    if (slot === null) return setSlotMissing(true);
    const input = {
      name: capCodePoints(product.name, 120),
      amount: valid ? amount : null,
      unit: effUnit,
      kcal: kcal === null ? null : Math.round(kcal),
      protein: round1(nutrition?.protein ?? null),
      carbs: round1(nutrition?.carbs ?? null),
      fat: round1(nutrition?.fat ?? null),
    };
    // Name, amount and kcal only: converted OFF macros that fail the 4/4/9 rule are stored as unknown by the server (F6.2)
    const bad = validateNutrition({ ...input, protein: null, carbs: null, fat: null });
    setGeneral(null);
    if (Object.keys(bad).length > 0) {
      const lines = validationLines(bad, f, effUnit);
      setErrors(lines);
      if (bad.name) setGeneral(lines.name ?? f("error.INVALID_NUTRITION"));
      return;
    }
    setErrors({});
    setBusy(true);
    try {
      const entry = await postFoodEntry({
        date: ctx.date,
        slot,
        source: own ? "OWN" : "OFF",
        name: input.name,
        amount: input.amount as number,
        unit: effUnit,
        kcal: input.kcal,
        proteinG: input.protein,
        carbsG: input.carbs,
        fatG: input.fat,
        ...(own ? { ownProductId: product.ownProductId as number } : { productCode: product.code }),
        ...(portionMode && product.portion && count !== null ? { portion: product.portion, count } : {}),
      });
      ctx.onAdded(entry.name, slot);
    } catch (e) {
      const err = writeError(e, f, effUnit);
      setErrors(err.fields);
      setGeneral(err.general ?? err.fields.macros ?? null);
    } finally {
      setBusy(false);
    }
  }

  return (
    <form
      className="fa-step"
      aria-labelledby="fa-amount-h"
      noValidate
      onSubmit={(e) => {
        e.preventDefault();
        void commit();
      }}
    >
      <StepBar back={onBack} backLabel={backLabel} />
      <h3 id="fa-amount-h" className="fa-steptitle">
        {product.name}
      </h3>
      <p className="fa-foot2">{productLine(f, product)}</p>
      <RowNova nova={product.nova} alone />
      {own && onEditOwn && (
        <span className="fa-verbs">
          <button type="button" className="wk-textbtn fa-verb" onClick={() => onEditOwn(product)}>
            {f("food.own.edit")}
          </button>
        </span>
      )}
      {product.per100.kcal === null && (
        <>
          <p className="fa-foot2">{f("food.amount.kcalMissing")}</p>
          {onEstimate && (
            <span className="fa-verbs">
              <button type="button" className="wk-textbtn fa-verb" onClick={() => onEstimate(product.name)}>
                {f("food.search.estimate")}
              </button>
            </span>
          )}
        </>
      )}
      {hasPortion && product.portion && pSize && (
        <Segmented
          legend={f("food.amount.title")}
          hideLegend
          name="fa-mode"
          className="wk-seg fa-unit"
          value={asPortion ? "portion" : "amount"}
          onChange={(v) => {
            if (v === "amount") {
              setAmountText(numField(amount));
              setUnit(sizeUnit);
            } else {
              setCountText(numField(product.count ?? 1));
            }
            setErrors({});
            setAsPortion(v === "portion");
          }}
          options={[
            { value: "portion", label: portions.word(product.portion.name, 2) },
            { value: "amount", label: portions.p("portion.toGrams") },
          ]}
        />
      )}
      {portionMode && product.portion ? (
        <Field id="fa-count" label={portions.p("portion.countLabel")} error={errors.amount ?? null}>
          <CountStepper
            id="fa-count"
            label={`${portions.word(product.portion.name, count ?? 2)} ${product.name}`}
            value={countText}
            count={count}
            max={maxCount(pSize?.size ?? 1)}
            valueText={portions.countText(product.portion.name, count ?? 2, countText)}
            word={portions.word(product.portion.name, count ?? 2)}
            onText={setCountText}
            onStep={(dir) => setCountText(steppedText(countText, dir, maxCount(pSize?.size ?? 1)))}
          />
        </Field>
      ) : (
      <Field id="fa-amount" label={f("food.amount.title")} error={errors.amount ?? null}>
        <div className="fa-amountrow">
          <input id="fa-amount" inputMode="decimal" value={amountText} aria-invalid={errors.amount ? true : undefined} aria-describedby={errors.amount ? "fa-amount-err" : undefined} onChange={(e) => setAmountText(e.target.value)} />
          {units.length === 1 && <span className="fa-unitstatic">{units[0].label}</span>}
          {units.length > 1 && (
            <Segmented
              legend={f("food.amount.title")}
              hideLegend
              name="fa-unit"
              className="wk-seg fa-unit"
              value={unit}
              onChange={(v) => {
                const next = v as FoodUnit;
                // keep the grams the person typed meaningful: a switch to servings starts at 1, back to g/ml at 100
                setUnit(next);
                setAmountText(numField(next === "serving" ? 1 : 100));
              }}
              options={units}
            />
          )}
        </div>
      </Field>
      )}
      {portionMode && product.portion && pSize && <p className="fa-foot3">{nb(portions.p(pSize.unit === "g" ? "portion.grams" : "portion.ml", { grams: numField(pSize.size), ml: numField(pSize.size), portion: portions.word(product.portion.name, 1) }))}</p>}
      {product.servingLabel && <p className="fa-foot3">{nb(f("food.amount.serving", { label: product.servingLabel }))}</p>}
      <SlotPicker id="fa-amount-slot" value={slot} onChange={setSlot} missing={slotMissing && slot === null} />
      <Preview kcal={nutrition?.kcal ?? null} protein={nutrition?.protein ?? null} carbs={nutrition?.carbs ?? null} fat={nutrition?.fat ?? null} alcohol={nutrition?.alcohol ?? null} />
      {!own && <p className="fa-foot2">{f("off.note")}</p>}
      {!own && <Attribution code={product.code} />}
      {general && (
        <p className="fa-err" role="alert">
          {general}
        </p>
      )}
      <CommitRow busy={busy} onCancel={onBack} label={f("food.amount.add")} />
    </form>
  );
}

/** A Mealie recipe from the search (food.md 4.4, F1.1): servings, the slot; the server computes the nutrition. */
export function RecipeStep({ ctx, recipe, initialServings, backLabel, onBack }: { ctx: AddContext; recipe: FoodRecipe; initialServings: number; backLabel: string; onBack: () => void }) {
  const { f, w } = useF();
  const [servingsText, setServingsText] = useState(numField(initialServings));
  const [slot, setSlot] = useState<FoodSlot | null>(ctx.defaultSlot);
  const [slotMissing, setSlotMissing] = useState(false);
  const [errors, setErrors] = useState<Partial<Record<FoodField, string>>>({});
  const [general, setGeneral] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const servings = parseDecimal(servingsText);
  const valid = servings !== null && !Number.isNaN(servings) && servings > 0 && servings <= 20;
  const kcal = valid && recipe.kcalPerServing !== null ? recipe.kcalPerServing * (servings as number) : null;

  async function commit() {
    if (slot === null) return setSlotMissing(true);
    if (!valid) return setErrors({ amount: f("error.INVALID_NUTRITION.amountServing") });
    setErrors({});
    setGeneral(null);
    setBusy(true);
    try {
      const entry = await postFoodEntry({
        date: ctx.date,
        slot,
        source: "MEALIE",
        name: capCodePoints(recipe.name, 120),
        amount: servings as number,
        unit: "serving",
        kcal: kcal === null ? null : Math.round(kcal),
        proteinG: null,
        carbsG: null,
        fatG: null,
        recipeId: recipe.recipeId,
        servings: servings as number,
      });
      ctx.onAdded(entry.name, slot);
    } catch (e) {
      const err = writeError(e, f, "serving");
      setErrors(err.fields);
      setGeneral(err.general);
    } finally {
      setBusy(false);
    }
  }

  return (
    <form
      className="fa-step"
      aria-labelledby="fa-amount-h"
      noValidate
      onSubmit={(e) => {
        e.preventDefault();
        void commit();
      }}
    >
      <StepBar back={onBack} backLabel={backLabel} />
      <h3 id="fa-amount-h" className="fa-steptitle">
        {recipe.name}
      </h3>
      <Field id="fa-servings" label={f("food.edit.servings")} error={errors.amount ?? null}>
        <input id="fa-servings" inputMode="decimal" value={servingsText} aria-invalid={errors.amount ? true : undefined} aria-describedby={errors.amount ? "fa-servings-err" : undefined} onChange={(e) => setServingsText(e.target.value)} />
      </Field>
      <SlotPicker id="fa-amount-slot" value={slot} onChange={setSlot} missing={slotMissing && slot === null} />
      <p className="fa-foot2">{f("food.edit.recipeNote")}</p>
      {kcal !== null && <p className="fa-preview">{nb(w("meal.kcal", { n: kcalN(kcal) }))}</p>}
      {general && (
        <p className="fa-err" role="alert">
          {general}
        </p>
      )}
      <CommitRow busy={busy} onCancel={onBack} label={f("food.amount.add")} />
    </form>
  );
}
