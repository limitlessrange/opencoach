"use client";

import { useEffect, useRef, useState } from "react";
import { Chevron } from "@/components/ui/Chevron";
import type { FoodEntry, FoodSlot, SavedMeal } from "@/lib/api";
import { nb } from "@/lib/food";
import { spokenRange } from "@/lib/rangeText";
import { filterMeals, followOrder, MEAL_FILTER_OVER, rowLine } from "@/lib/savedMeals";
import { StepBar } from "./AmountStep";
import { SlotPicker, Spinner } from "./FoodBits";
import type { AddContext } from "./addContext";
import { logMeal } from "./mealLog";
import { knownMeals, type SavedMealsStore } from "./useSavedMeals";
import { useF } from "./useF";

/** D97 3: the door on the root of the add flow: label, count (or "niet geladen"), chevron. `null` = no door. */
export type DoorKind = { kind: "count"; n: number } | { kind: "unavailable" } | null;

export function doorOf(store: SavedMealsStore): DoorKind {
  const s = store.state;
  if (s.status === "list") return s.meals.length > 0 ? { kind: "count", n: s.meals.length } : null;
  if (s.status === "failed") return s.meals === null ? { kind: "unavailable" } : s.meals.length > 0 ? { kind: "count", n: s.meals.length } : null;
  return null;
}

export function MealDoor({ door, onOpen }: { door: Exclude<DoorKind, null>; onOpen: () => void }) {
  const { f } = useF();
  const title = f("food.meals.title");
  const value = door.kind === "count" ? String(door.n) : f("food.row.unavailable");
  return (
    <button type="button" className="fd-door fa-door" id="fa-door-meals" aria-label={`${title}, ${value}`} onClick={onOpen}>
      <b>{title}</b>
      <span>{value}</span>
      <Chevron />
    </button>
  );
}

/** What stands at the top of the list page: the deleted meal, or the meal that is no longer there. */
export type MealListNotice = { kind: "deleted"; text: string } | { kind: "gone"; text: string };

/**
 * D97 3 (LIST): "Mijn maaltijden" as a page of the add flow. `meals` is the list as it was when the page opened (rows never reorder
 * under the finger); null = follow the store (the "niet geladen" state with its retry). The round "+" logs ONE portion at once.
 */
export function MealList({
  ctx,
  store,
  meals,
  notice,
  q,
  onQ,
  onBack,
  onOpen,
  onLogged,
  onGone,
}: {
  ctx: AddContext;
  store: SavedMealsStore;
  meals: SavedMeal[] | null;
  /** The filter text lives in the panel: it is still there after back from a meal. */
  q: string;
  onQ: (q: string) => void;
  notice: MealListNotice | null;
  onBack: () => void;
  onOpen: (meal: SavedMeal, list: SavedMeal[]) => void;
  onLogged: (meal: SavedMeal, slot: FoodSlot, entries: FoodEntry[]) => void;
  onGone: (id: number) => void;
}) {
  const { f, w } = useF();
  const [plusBusy, setPlusBusy] = useState<number | null>(null);
  const [plusMissing, setPlusMissing] = useState(false);
  const [plusError, setPlusError] = useState<{ id: number; retry: boolean } | null>(null);
  const [retrying, setRetrying] = useState(false);
  const heading = useRef<HTMLHeadingElement>(null);
  const line = useRef<HTMLParagraphElement>(null);
  const alive = useRef(true);
  const slot = ctx.chosenSlot ?? ctx.defaultSlot;
  const live = knownMeals(store.state);
  // the rows follow the store: the order on screen stays, the numbers are the store's, new meals come at the end
  const list = live === null ? meals : followOrder(meals ?? live, live);
  const unreadable = list === null;

  useEffect(() => {
    alive.current = true;
    return () => {
      alive.current = false;
    };
  }, []);
  // opening the page puts the focus on its heading, or on the line that says what just happened
  useEffect(() => {
    (notice ? line.current : heading.current)?.focus();
    // eslint-disable-next-line react-hooks/exhaustive-deps -- once per opening
  }, []);

  async function plus(meal: SavedMeal) {
    if (plusBusy !== null) return;
    if (slot === null) {
      setPlusMissing(true);
      document.getElementById("fa-meals-slot")?.focus();
      return;
    }
    setPlusMissing(false);
    setPlusError(null);
    setPlusBusy(meal.id);
    const r = await logMeal(ctx.date, meal.id, slot, 1);
    if (!alive.current) {
      if (r.ok) void store.reload(); // after every 2xx the list is read again, whatever page she is on
      if (r.ok || r.why === "failed") ctx.onChanged();
      return;
    }
    setPlusBusy(null);
    if (r.ok) return onLogged(meal, slot, r.entries);
    if (r.why === "gone") return onGone(meal.id);
    setPlusError({ id: meal.id, retry: r.why === "failed" });
    if (r.why === "failed") ctx.onChanged(); // a meal that did land shows before a second try
  }

  async function retry() {
    setRetrying(true);
    const got = await store.reload();
    if (!alive.current) return;
    setRetrying(false);
    if (got !== null) heading.current?.focus(); // no meals: the panel leaves this page for the root (it watches the store)
  }

  const shown = list === null ? [] : filterMeals(list, q);
  return (
    <section className="fa-step fa-meals" aria-labelledby="fa-meals-h">
      <StepBar back={() => plusBusy === null && onBack()} backLabel={f("food.add.title")} />
      <h3 id="fa-meals-h" className="fa-steptitle" tabIndex={-1} ref={heading}>
        {f("food.meals.title")}
      </h3>
      {notice && (
        <p className="fa-result fa-meals-notice" role={notice.kind === "gone" ? "alert" : "status"} tabIndex={-1} ref={line}>
          {notice.text}
        </p>
      )}
      {unreadable ? (
        <div className="fa-state">
          <p>{f("food.meals.loadError")}</p>
          <button type="button" className="wk-outline" aria-disabled={retrying || undefined} onClick={() => !retrying && void retry()}>
            {retrying && <Spinner />}
            {f("food.retry")}
          </button>
        </div>
      ) : (
        <>
          {list.length > MEAL_FILTER_OVER && (
            <input type="search" className="fa-mealfilter" aria-label={f("food.meals.filter")} placeholder={f("food.meals.filter")} autoComplete="off" value={q} onChange={(e) => onQ(e.target.value)} />
          )}
          <SlotPicker id="fa-meals-slot" value={slot} onChange={(s) => { setPlusMissing(false); ctx.onSlot(s); }} missing={plusMissing && slot === null} />
          {shown.length === 0 && q.trim() !== "" ? (
            <p className="fa-state" role="status">
              {f("food.search.none", { q: q.trim() })}
            </p>
          ) : (
            <ul className="fa-rows">
              {shown.map((m) => (
                <li key={m.id}>
                  <div className="fa-recentrow">
                    <button type="button" className="fa-row" id={`fa-mealrow-${m.id}`} aria-label={spokenRange(`${m.name}, ${nb(rowLine(f, m)).replace(/\s· /g, ", ")}`)} onClick={() => plusBusy === null && onOpen(m, list)}>
                      <span className="fa-rowtext">
                        <span className="fa-rowname">{m.name}</span>
                        <span className="fa-rowline">{nb(rowLine(f, m))}</span>
                      </span>
                      <Chevron />
                    </button>
                    <button type="button" className="fa-plus" id={`fa-mealplus-${m.id}`} aria-disabled={plusBusy !== null || undefined} aria-label={spokenRange(nb(f("food.recent.add", { name: m.name, amount: w("meal.servings.one") })))} onClick={() => void plus(m)}>
                      {plusBusy === m.id ? <Spinner /> : <span aria-hidden="true">+</span>}
                    </button>
                  </div>
                  {plusError?.id === m.id && (
                    <p className="fa-err" role="alert">
                      {f("food.saveFailed")}
                      {plusError.retry && (
                        <>
                          {" · "}
                          <button
                            type="button"
                            className="wk-textbtn fa-verb"
                            onClick={() => {
                              document.getElementById(`fa-mealplus-${m.id}`)?.focus(); // the retry verb goes away under her focus: the row's + takes it
                              void plus(m);
                            }}
                          >
                            {f("food.saveRetry")}
                          </button>
                        </>
                      )}
                    </p>
                  )}
                </li>
              ))}
            </ul>
          )}
        </>
      )}
    </section>
  );
}
