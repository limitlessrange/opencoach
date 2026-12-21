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
export function makeFixedShown(slot: FoodSlot, entries: FoodEntry[], planned: FoodPlannedMeal[] = []): boolean {
  // F33.4: also hidden while the slot shows an unlogged fixed meal; one tap would replace the real fixed meal by these entries
  return fixedMealFromEntries(slot, entries) !== null && !holdsFixedEntry(entries) && !planned.some((p) => p.fixedMealId);
}

/** `bare`: the verb (and its failure line) without the row's own wrapper, for the shared verb row of D97 2. */
export function MakeFixed({ slot, entries, planned = [], onMade, bare = false }: { slot: FoodSlot; entries: FoodEntry[]; planned?: FoodPlannedMeal[]; onMade: (slot: FoodSlot, text: string) => void; bare?: boolean }) {
  const { f, w } = useF();
  const [busy, setBusy] = useState(false);
  const [failed, setFailed] = useState(false);
  const meal = fixedMealFromEntries(slot, entries);
  if (meal === null || !makeFixedShown(slot, entries, planned)) return null;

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

  const body = (
    <>
      <button type="button" className="wk-textbtn fa-verb" disabled={busy} onClick={() => void make()}>
        {busy && <Spinner />}
        {f("fixedMeal.makeFromSlot", { slot: slotMid(w, slot) })}
      </button>
      {failed && (
        <p className="fa-err fd-verberr" role="alert">
          {f("food.saveFailed")}
        </p>
      )}
    </>
  );
  return bare ? body : <div className="fd-makefixed">{body}</div>;
}
