"use client";

import { useEffect, useRef, useState } from "react";
import { ApiError, postFoodEntry, putFoodSkip, type FoodPlannedMeal, type FoodSlot } from "@/lib/api";
import { kcalN, nb, writeError } from "@/lib/food";
import { Spinner } from "./FoodBits";
import { useF } from "./useF";

/**
 * A planned meal that is not logged yet (food.md 3.1, 4.3): "Gepland  Linzensoep ( Gegeten )". One tap = POST PLANNED with 1
 * serving (the server computes the nutrition from the recipe). Without kcalPerServing the tap opens Snel with the name (F1.6).
 */
export function PlannedRow({
  meal,
  date,
  variant,
  onAdded,
  onNoKcal,
  onChanged,
}: {
  meal: FoodPlannedMeal;
  date: string;
  variant: "page" | "pane";
  onAdded: (name: string, slot: FoodSlot) => void;
  onNoKcal: (meal: FoodPlannedMeal) => void;
  /** F35: reads the day again after a skip or a put-back; the day page passes it, the add flow's pane does not (no skip there). */
  onChanged?: () => Promise<void>;
}) {
  const { f, w } = useF();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  // F35.5c: the failed skip (true) or put-back (false) a retry repeats
  const [skipFailed, setSkipFailed] = useState<boolean | null>(null);
  const eatRef = useRef<HTMLButtonElement>(null);
  const unskipRef = useRef<HTMLButtonElement>(null);
  const focusNext = useRef<"eat" | "unskip" | null>(null);
  const kcal = meal.kcalPerServing === null ? f("food.planned.noKcal") : f("food.kcal", { n: kcalN(meal.kcalPerServing) });
  const servings = w("meal.servings.one");
  const line = nb(
    variant === "pane"
      ? f("food.planned.paneLine", { slot: w(`meal.${meal.slot}`), servings, kcal })
      : f("food.planned.line", { servings, kcal }),
  );

  async function eat() {
    if (meal.kcalPerServing === null) return onNoKcal(meal);
    setBusy(true);
    setError(null);
    try {
      // F21: a fixed meal is logged by its id alone; the server writes one line per item and answers the first, so the
      // result line names the meal itself, never that first item.
      const entry = await postFoodEntry(
        meal.fixedMealId !== null
          ? { date, slot: meal.slot, source: "PLANNED", fixedMealId: meal.fixedMealId }
          : {
              date,
              slot: meal.slot,
              source: "PLANNED",
              name: meal.recipeName,
              amount: 1,
              unit: "serving",
              kcal: meal.kcalPerServing,
              proteinG: meal.proteinPerServingG,
              carbsG: null,
              fatG: null,
              ...(meal.plannedMealId === null ? {} : { plannedMealId: meal.plannedMealId }),
              servings: 1,
            },
      );
      onAdded(meal.fixedMealId !== null ? meal.recipeName : entry.name, meal.slot);
    } catch (e) {
      setError(writeError(e, f, "serving").general);
    } finally {
      setBusy(false);
    }
  }

  /** F35.5c: the skip or the put-back, then the day is read again; the busy state is the row's (shared with Gegeten). */
  async function mark(skipped: boolean) {
    if (busy || !onChanged) return;
    setBusy(true);
    setError(null);
    setSkipFailed(null);
    focusNext.current = null;
    try {
      const target = meal.fixedMealId !== null ? { fixedMealId: meal.fixedMealId } : meal.plannedMealId !== null ? { plannedMealId: meal.plannedMealId } : null;
      if (target === null) throw new ApiError("plan meal without id", null);
      await putFoodSkip(date, target, skipped);
      focusNext.current = skipped ? "unskip" : "eat";
      await onChanged();
    } catch (e) {
      if (e instanceof ApiError && e.status === 404) {
        // the plan changed meanwhile: the row may be gone, so the focus goes to the slot's heading
        await onChanged();
        const head = document.getElementById(`fd-slot-${meal.slot}`);
        if (head) {
          head.tabIndex = -1;
          head.focus();
        }
      } else setSkipFailed(skipped);
    } finally {
      setBusy(false);
    }
  }

  // F35.5c: after a skip the focus goes to Terugzetten, after a put-back to Gegeten (once the re-read has flipped the row)
  const skipped = variant === "page" && meal.skipped;
  useEffect(() => {
    const want = focusNext.current;
    if (want === "unskip" && skipped) unskipRef.current?.focus();
    if (want === "eat" && !skipped) eatRef.current?.focus();
    if ((want === "unskip" && skipped) || (want === "eat" && !skipped)) focusNext.current = null;
  }, [skipped]);

  const failure = skipFailed !== null && (
    <p className="fa-err fd-planned-err" role="status">
      {f("food.saveFailed")} ·{" "}
      <button type="button" className="wk-textbtn fa-verb" aria-disabled={busy || undefined} onClick={() => void mark(skipFailed)}>
        {f("food.saveRetry")}
      </button>
    </p>
  );

  if (skipped) {
    return (
      <li key="skipped" className="fd-planned fd-planned-skipped" data-variant={variant}>
        <div className="fd-planned-text">
          <p className="fd-planned-name fd-planned-skippedname">
            <span className="fd-planned-label">{f("food.planned.skipped")}</span>
            <span className="ui-sr">: </span> {meal.recipeName}
          </p>
        </div>
        <button
          ref={unskipRef}
          type="button"
          className="wk-textbtn fa-verb fd-unskip"
          aria-disabled={busy || undefined}
          aria-label={`${f("food.planned.unskip")}: ${meal.recipeName}`}
          onClick={() => void mark(false)}
        >
          {f("food.planned.unskip")}
        </button>
        {failure}
      </li>
    );
  }

  return (
    <li key="planned" className="fd-planned" data-variant={variant}>
      <div className="fd-planned-text">
        <p className="fd-planned-name">
          <span className="fd-planned-label">{w("today.planned")}</span> {meal.recipeName}
        </p>
        <p className="fd-planned-line">{line}</p>
        {variant === "page" && onChanged && (
          <button
            type="button"
            className="wk-textbtn fa-verb fd-skip"
            aria-disabled={busy || undefined}
            aria-label={`${f("food.planned.skip")}: ${meal.recipeName}`}
            onClick={() => void mark(true)}
          >
            {f("food.planned.skip")}
          </button>
        )}
        {error && (
          <p className="fa-err" role="alert">
            {error}
          </p>
        )}
      </div>
      <button ref={eatRef} type="button" className="wk-outline fd-eat" disabled={busy} aria-label={`${f("food.planned.eat")}: ${meal.recipeName}`} onClick={() => void eat()}>
        {busy ? <Spinner /> : f("food.planned.eat")}
      </button>
      {failure}
    </li>
  );
}
