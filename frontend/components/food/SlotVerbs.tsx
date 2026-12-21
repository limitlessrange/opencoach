"use client";

import type { FoodEntry, FoodPlannedMeal, FoodSlot } from "@/lib/api";
import { saveableOf } from "@/lib/savedMeals";
import { MakeFixed, makeFixedShown } from "./MakeFixed";
import { SaveMealVerb } from "./SaveMealForm";
import { mealsSupported, type SavedMealsState } from "./useSavedMeals";

/**
 * D97 2: under a slot with entries, "Maak dit je vaste ..." (F15.7, first, its place today) and "Bewaar maaltijd" share ONE row that
 * wraps, so a full day grows nothing where both fit. "Bewaar maaltijd" is absent while the first list read runs, on an older server,
 * and when the slot has nothing to save; it stays when the fixed verb hides.
 */
export function SlotVerbs({
  slot,
  entries,
  planned,
  meals,
  onMadeFixed,
  onSave,
}: {
  slot: FoodSlot;
  entries: FoodEntry[];
  planned: FoodPlannedMeal[];
  meals: SavedMealsState;
  onMadeFixed: (slot: FoodSlot, text: string) => void;
  onSave: () => void;
}) {
  const fixed = makeFixedShown(slot, entries, planned);
  const save = mealsSupported(meals) && saveableOf(entries).length > 0;
  if (!fixed && !save) return null;
  return (
    <div className="fd-makefixed fd-verbrow">
      {fixed && <MakeFixed slot={slot} entries={entries} planned={planned} onMade={onMadeFixed} bare />}
      {save && <SaveMealVerb slot={slot} onOpen={onSave} />}
    </div>
  );
}
