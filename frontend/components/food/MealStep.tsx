"use client";

import { useEffect, useRef, useState } from "react";
import type { FoodEntry, FoodSlot, SavedMeal } from "@/lib/api";
import { amountText, kcalOrDash, nb, previewText } from "@/lib/food";
import { loggedItem, mealPreview, parsePortions, PORTIONS_MAX, portionsText, steppedPortionsText } from "@/lib/savedMeals";
import { StepBar } from "./AmountStep";
import { CountStepper } from "./CountStepper";
import { Field, Nums, SlotPicker, Spinner } from "./FoodBits";
import type { AddContext } from "./addContext";
import { logMeal } from "./mealLog";
import { useF } from "./useF";
import { usePortions } from "./usePortions";

/**
 * D97 4 (MEAL): a saved meal's log step: the portions (own half steps), the meal of the day, the live preview, the one Primary, and the
 * items below it as plain rows (times the portions: what will land). The choice comes before the contents.
 */
export function MealStep({
  ctx,
  meal,
  backLabel,
  changedLine,
  initialPortions,
  onPortions,
  onBack,
  onLogged,
  onGone,
  onChange,
  onStored,
  lost,
}: {
  /** A 2xx: the list is read again, also when the step was left meanwhile. */
  onStored: () => void;
  /** A re-read of the list no longer holds this meal: treated as a 404 (D97 6) unless her own add is on its way. */
  lost?: boolean;
  ctx: AddContext;
  meal: SavedMeal;
  backLabel: string;
  /** `food.meals.changed` after a save on the change page: a polite line under the title, the focus on it. */
  changedLine: string | null;
  initialPortions: string;
  /** The typed portions are kept by the panel, so a visit to the change page returns to what she chose. */
  onPortions: (text: string) => void;
  onBack: () => void;
  onLogged: (meal: SavedMeal, slot: FoodSlot, entries: FoodEntry[]) => void;
  onGone: () => void;
  onChange: () => void;
}) {
  const { f, w } = useF();
  const portions = usePortions();
  const [text, setTextRaw] = useState(initialPortions);
  const [slot, setSlotRaw] = useState<FoodSlot | null>(ctx.chosenSlot ?? ctx.defaultSlot);
  const [slotMissing, setSlotMissing] = useState(false);
  const [busy, setBusy] = useState(false);
  const [fieldError, setFieldError] = useState<string | null>(null);
  const [failed, setFailed] = useState(false);
  // the preview keeps its last good value while the text is not a usable count
  const [good, setGood] = useState(parsePortions(initialPortions) ?? 1);
  const heading = useRef<HTMLHeadingElement>(null);
  const line = useRef<HTMLParagraphElement>(null);
  const alive = useRef(true);

  useEffect(() => {
    alive.current = true;
    return () => {
      alive.current = false;
    };
  }, []);
  useEffect(() => {
    if (lost && !busy) onGone();
    // eslint-disable-next-line react-hooks/exhaustive-deps -- when the store loses the meal
  }, [lost, busy]);
  useEffect(() => {
    (changedLine ? line.current : heading.current)?.focus();
    // eslint-disable-next-line react-hooks/exhaustive-deps -- once per opening
  }, []);

  const p = parsePortions(text);
  const shown = p ?? good;
  const setText = (t: string) => {
    setTextRaw(t);
    const next = parsePortions(t);
    if (next !== null) setGood(next);
    setFieldError(null);
    onPortions(t);
  };
  const preview = mealPreview(meal, shown);
  const servings = shown === 1 ? w("meal.servings.one") : w("meal.servings.other", { n: portionsText(shown) });

  async function commit() {
    if (busy) return; // aria-disabled: the focus stays on the button
    if (p === null) {
      setFieldError(f("error.INVALID_NUTRITION.amountServing"));
      document.getElementById("fa-meal-portions")?.focus();
      return;
    }
    if (slot === null) {
      setSlotMissing(true);
      document.getElementById("fa-meal-slot")?.focus();
      return;
    }
    setFailed(false);
    setFieldError(null);
    setBusy(true);
    const r = await logMeal(ctx.date, meal.id, slot, p);
    if (!alive.current) {
      // the step was left while the answer was on its way: the flow stays where it is, the day and the list (what was used last moves) are read again
      if (r.ok) onStored();
      if (r.ok || r.why === "failed") ctx.onChanged();
      return;
    }
    setBusy(false);
    if (r.ok) return onLogged(meal, slot, r.entries);
    if (r.why === "gone") return onGone();
    if (r.why === "tooMuch") {
      setFieldError(f("food.meals.tooMuch"));
      document.getElementById("fa-meal-portions")?.focus();
      return;
    }
    setFailed(true);
    ctx.onChanged(); // a meal that did land shows before a second try
  }

  return (
    <form
      className="fa-step fa-mealstep"
      aria-labelledby="fa-meal-h"
      noValidate
      onSubmit={(e) => {
        e.preventDefault();
        void commit();
      }}
    >
      <StepBar back={() => !busy && onBack()} backLabel={backLabel} />
      <h3 id="fa-meal-h" className="fa-steptitle" tabIndex={-1} ref={heading}>
        {meal.name}
      </h3>
      {changedLine && (
        <p className="fa-result fa-meals-notice" role="status" tabIndex={-1} ref={line}>
          {changedLine}
        </p>
      )}
      <Field id="fa-meal-portions" label={f("food.edit.servings")} error={fieldError}>
        <CountStepper
          id="fa-meal-portions"
          label={f("food.edit.servings")}
          value={text}
          count={p}
          max={PORTIONS_MAX}
          valueText={servings}
          describedBy={fieldError ? "fa-meal-portions-err" : undefined}
          invalid={fieldError !== null}
          onText={setText}
          onStep={(dir) => setText(steppedPortionsText(text, dir))}
        />
      </Field>
      <SlotPicker
        id="fa-meal-slot"
        value={slot}
        onChange={(s) => {
          setSlotRaw(s);
          setSlotMissing(false);
          ctx.onSlot(s);
        }}
        missing={slotMissing && slot === null}
      />
      <p className="fa-preview" aria-live="polite">
        <Nums text={previewText(f, preview)} />
      </p>
      {failed && (
        <p className="fa-err" role="alert">
          {f("food.saveFailed")} ·{" "}
          <button
            type="button"
            className="wk-textbtn fa-verb"
            onClick={() => {
              document.getElementById("fa-meal-add")?.focus(); // the retry verb goes away under her focus: Toevoegen takes it
              void commit();
            }}
          >
            {f("food.saveRetry")}
          </button>
        </p>
      )}
      <div className="fa-commit">
        <button type="button" className="ui-btn2" aria-disabled={busy || undefined} onClick={() => !busy && onBack()}>
          {f("food.cancel")}
        </button>
        <button type="submit" id="fa-meal-add" className="wk-primary" aria-disabled={busy || undefined}>
          {busy && <Spinner />}
          {f("food.amount.add")}
        </button>
      </div>
      <div className="fd-itemshead">
        <h4 className="fa-grouphead" id="fa-meal-items-h">
          {f("food.fixedItems.title")}
        </h4>
        <button type="button" className="wk-textbtn fa-verb" id="fa-meal-change" aria-disabled={busy || undefined} onClick={() => !busy && onChange()}>
          {f("food.meals.edit")}
        </button>
      </div>
      <ul className="fd-mealitems" aria-labelledby="fa-meal-items-h">
        {meal.items.map((item) => {
          const l = loggedItem(item, shown);
          const amount = item.source === "QUICK" ? "" : item.portion && l.count !== null ? portions.countText(item.portion.name, l.count, portionsText(l.count)) : amountText(f, w, Math.round(l.amount * 100) / 100, item.unit);
          return (
            <li key={item.id} className="fd-itemli">
              <div className="fd-itemrow">
                {/* one stop for a screen reader: the visible cells are hidden, one sentence stands in their place */}
                <span className="fd-checkname" aria-hidden="true">{item.name.trim() || f("food.entry.unnamed")}</span>
                <span className="fd-checkamt" aria-hidden="true">{nb(amount)}</span>
                <span className="fd-checkkcal num" aria-hidden="true">{kcalOrDash(f, l.kcal)}</span>
                <span className="ui-sr">{[item.name.trim() || f("food.entry.unnamed"), amount, kcalOrDash(f, l.kcal)].filter(Boolean).join(", ")}</span>
              </div>
            </li>
          );
        })}
      </ul>
    </form>
  );
}
