"use client";

import { useState } from "react";
import { postFoodEntry, type FoodPlannedMeal, type FoodSlot } from "@/lib/api";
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
}: {
  meal: FoodPlannedMeal;
  date: string;
  variant: "page" | "pane";
  onAdded: (name: string, slot: FoodSlot) => void;
  onNoKcal: (meal: FoodPlannedMeal) => void;
}) {
  const { f, w } = useF();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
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

  return (
    <li className="fd-planned" data-variant={variant}>
      <div className="fd-planned-text">
        <p className="fd-planned-name">
          <span className="fd-planned-label">{w("today.planned")}</span> {meal.recipeName}
        </p>
        <p className="fd-planned-line">{line}</p>
        {error && (
          <p className="fa-err" role="alert">
            {error}
          </p>
        )}
      </div>
      <button type="button" className="wk-outline fd-eat" disabled={busy} aria-label={`${f("food.planned.eat")}: ${meal.recipeName}`} onClick={() => void eat()}>
        {busy ? <Spinner /> : f("food.planned.eat")}
      </button>
    </li>
  );
}
