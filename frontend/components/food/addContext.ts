import type { FoodSlot } from "@/lib/api";

/** What every add pane needs from the page or panel around it. */
export interface AddContext {
  date: string;
  /** The slot the clock suggests for today; null for another day (no guess, food.md 4.2). */
  defaultSlot: FoodSlot | null;
  /** The meal the person last chose in this panel (kept in memory, ADR 0022 F17.3); wins over the clock. */
  chosenSlot: FoodSlot | null;
  onSlot: (slot: FoodSlot) => void;
  /** An entry was saved: the panel shows food.added and the day re-reads. */
  onAdded: (name: string, slot: FoodSlot) => void;
  /** Something was saved without a message of its own (a partly saved estimate): the day re-reads. */
  onChanged: () => void;
  /** Annuleren of a form on the add page (web below 940): back to the day. */
  onCancel: () => void;
}
