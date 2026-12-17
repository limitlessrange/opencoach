"use client";

import { useCallback, useEffect, useRef, useState } from "react";
import { ApiError, getSavedMeals, type SavedMeal } from "@/lib/api";
import { onRefresh } from "@/lib/refresh";

/**
 * D97 3, the add-flow store: UNKNOWN while the first GET runs, UNSUPPORTED on a 404 (an older server: no door, no verb, no group in
 * Zoeken), LIST with the meals, FAILED with the earlier list when one is known (null = nothing known).
 */
export type SavedMealsState = { status: "unknown" } | { status: "unsupported" } | { status: "list"; meals: SavedMeal[] } | { status: "failed"; meals: SavedMeal[] | null };

export interface SavedMealsStore {
  state: SavedMealsState;
  /** Read the list again (quiet: what is shown stays until the answer lands). Resolves with the meals, null when the read did not give a list. */
  reload: () => Promise<SavedMeal[] | null>;
  /** Take a meal out of the known list at once (deleted, or the server said it is gone). */
  drop: (id: number) => void;
  /** The meal as the server answered a PUT: it replaces the known one at once, at the same place. */
  changed: (meal: SavedMeal) => void;
}

/** The meals the store knows (a failed read keeps the earlier list); null = none known. */
export const knownMeals = (state: SavedMealsState): SavedMeal[] | null => (state.status === "list" ? state.meals : state.status === "failed" ? state.meals : null);

/** The verb and the group are offered once the list answered at all (also a failed read of an older, known list). */
export const mealsSupported = (state: SavedMealsState): boolean => state.status === "list" || state.status === "failed";

/**
 * The saved meals of the person, read with the page (a visit, and again on every refresh announcement) and after every 2xx on the
 * meal routes (the callers call `reload`). Only the newest read may land.
 */
export function useSavedMeals(): SavedMealsStore {
  const [state, setState] = useState<SavedMealsState>({ status: "unknown" });
  const reads = useRef(0);
  const live = useRef(true);

  /** One read; the answer lands only when it is the newest and the page is still there. */
  const read = useCallback((): Promise<SavedMeal[] | null> => {
    const mine = ++reads.current;
    return getSavedMeals().then(
      ({ meals }) => {
        if (live.current && mine === reads.current) setState({ status: "list", meals });
        return meals;
      },
      (e: unknown) => {
        if (!live.current || mine !== reads.current) return null;
        // a 404 means "an older server" only while no list was ever read; after a good list it is a failed read (a proxy, a missing route)
        setState((cur) => (e instanceof ApiError && e.status === 404 && knownMeals(cur) === null ? { status: "unsupported" } : { status: "failed", meals: knownMeals(cur) }));
        return null;
      },
    );
  }, []);
  const reload = read;
  /** A meal that was deleted or found gone leaves the store at once (the page does not wait for the list GET). */
  const drop = useCallback((id: number) => {
    setState((cur) => (cur.status === "list" ? { status: "list", meals: cur.meals.filter((m) => m.id !== id) } : cur.status === "failed" && cur.meals ? { status: "failed", meals: cur.meals.filter((m) => m.id !== id) } : cur));
  }, []);

  /** The answer of a PUT goes into the known list at once, in the same place (the list is read again behind it). */
  const changed = useCallback((meal: SavedMeal) => {
    const put = (meals: SavedMeal[]) => meals.map((m) => (m.id === meal.id ? meal : m));
    setState((cur) => (cur.status === "list" ? { status: "list", meals: put(cur.meals) } : cur.status === "failed" && cur.meals ? { status: "failed", meals: put(cur.meals) } : cur));
  }, []);

  useEffect(() => {
    live.current = true;
    void read();
    const off = onRefresh("food", () => void read());
    return () => {
      live.current = false;
      off();
    };
  }, [read]);

  return { state, reload, drop, changed };
}
