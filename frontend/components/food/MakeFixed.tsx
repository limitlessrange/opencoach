"use client";

import { useState } from "react";
import { type FoodEntry, type FoodPlannedMeal, type FoodSlot } from "@/lib/api";
import { fixedMealFromEntries, holdsFixedEntry, saveFixedMeals, slotMid, withFixedMeal } from "@/lib/fixedMeals";
import { Spinner } from "./FoodBits";
import { useF } from "./useF";

/**
 * ADR 0022 F15.7(b): under a slot with entries, "Maak dit je vaste ontbijt" makes those entries one fixed meal (every weekday)
 * through the profile PUT. The profile is read fresh first (F15.9), so the other profile fields and the other fixed meals stay
 * as they are; another meal of the same slot loses only the overlapping days. Hidden under a slot that holds an entry
 * logged from a fixed meal.
 */
export function MakeFixed({ slot, entries, planned = [], onMade }: { slot: FoodSlot; entries: FoodEntry[]; planned?: FoodPlannedMeal[]; onMade: (slot: FoodSlot, text: string) => void }) {
  const { f, w } = useF();
  const [busy, setBusy] = useState(false);
  const [failed, setFailed] = useState(false);
  const meal = fixedMealFromEntries(slot, entries);
  // F33.4: also hidden while the slot shows an unlogged fixed meal; one tap would replace the real fixed meal by these entries
  if (meal === null || holdsFixedEntry(entries) || planned.some((p) => p.fixedMealId)) return null;

  async function make() {
    if (meal === null) return;
    setBusy(true);
    setFailed(false);
    try {
      await saveFixedMeals((stored) => withFixedMeal(stored, meal));
      onMade(slot, f("fixedMeal.made", { Slot: w(`meal.${slot}`) }));
    } catch {
      setFailed(true);
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="fd-makefixed">
      <button type="button" className="wk-textbtn fa-verb" disabled={busy} onClick={() => void make()}>
        {busy && <Spinner />}
        {f("fixedMeal.makeFromSlot", { slot: slotMid(w, slot) })}
      </button>
      {failed && (
        <p className="fa-err" role="alert">
          {f("food.saveFailed")}
        </p>
      )}
    </div>
  );
}
