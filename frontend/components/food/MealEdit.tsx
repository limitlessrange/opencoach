"use client";

import { useEffect, useRef, useState } from "react";
import { ApiError, deleteSavedMeal, putSavedMeal, SAVED_MEAL_NAME_TAKEN, SAVED_MEAL_NOT_FOUND, type SavedMeal } from "@/lib/api";
import { itemMacroNote, nb, previewText } from "@/lib/food";
import { steppedText } from "./portionForm";
import { capName, itemKind, itemMaxCount, itemsSum, parseItemSize, putItems, scaledItem, sizeText, type EditRow } from "@/lib/savedMeals";
import { StepBar } from "./AmountStep";
import { CountStepper } from "./CountStepper";
import { Field, Nums, Spinner } from "./FoodBits";
import { useF } from "./useF";
import { usePortions } from "./usePortions";

type Target = { n: number; id: string };

/** The id of the first control of an item's row: its field, or its remove verb (a QUICK item has no field). */
const firstControl = (row: EditRow, removable: boolean): string | null => (itemKind(row.item) === "quick" ? (removable ? `fa-medit-${row.item.id}-rm` : null) : `fa-medit-${row.item.id}`);

/**
 * D97 5 (CHANGE): "Maaltijd aanpassen": the name, each item's size, remove an item (not the last), the live total, Opslaan, and
 * Verwijderen after a hairline. Nothing is stored before Opslaan; Annuleren and ‹ drop the changes. A food is added by logging the
 * meal, adding the food and saving the meal under the same name (the hint says so).
 */
export function MealEdit({
  meal,
  backLabel,
  onBack,
  onSaved,
  onDeleted,
  onGone,
  onStored,
  lost,
}: {
  /** A 2xx on the PUT (with the saved meal: it goes into the store at once) or the DELETE: the list is read again. */
  onStored: (saved?: SavedMeal) => void;
  /** A re-read of the list no longer holds this meal: treated as a 404 (D97 6) unless a write of her own is on its way. */
  lost?: boolean;
  meal: SavedMeal;
  backLabel: string;
  onBack: () => void;
  onSaved: (meal: SavedMeal) => void;
  /** 204, or 404 (already gone): the list with `food.deleted` at its top. */
  onDeleted: (name: string) => void;
  /** 404 on the PUT: the list is read again with `error.SAVED_MEAL_NOT_FOUND`. */
  onGone: () => void;
}) {
  const { f, w } = useF();
  const portions = usePortions();
  const [name, setName] = useState(meal.name);
  const [rows, setRows] = useState<EditRow[]>(() => meal.items.map((item) => ({ item, text: sizeText(item), opened: sizeText(item) })));
  const [nameError, setNameError] = useState<string | null>(null);
  const [itemErrors, setItemErrors] = useState<Record<number, string>>({});
  const [general, setGeneral] = useState<string | null>(null);
  const [busy, setBusy] = useState<"save" | "delete" | null>(null);
  const [confirming, setConfirming] = useState(false);
  const [focus, setFocus] = useState<Target | null>(null);
  const heading = useRef<HTMLHeadingElement>(null);
  const well = useRef<HTMLDivElement>(null);
  const alive = useRef(true);

  useEffect(() => {
    alive.current = true;
    heading.current?.focus();
    return () => {
      alive.current = false;
    };
  }, []);
  useEffect(() => {
    if (lost && busy === null) onGone();
    // eslint-disable-next-line react-hooks/exhaustive-deps -- when the store loses the meal
  }, [lost, busy]);
  useEffect(() => {
    if (focus) document.getElementById(focus.id)?.focus();
  }, [focus]);
  useEffect(() => {
    if (confirming) well.current?.focus();
  }, [confirming]);
  const go = (id: string) => setFocus((p) => ({ n: (p?.n ?? 0) + 1, id }));

  // The page follows the store (D97 3, rulings): when the meal's items are no longer the ones the rows were built from, the rows are
  // rebuilt from the meal as it is now (a typed name stays), nothing is sent for the old ones, and food.meals.stale says so.
  const idsKey = meal.items.map((i) => i.id).join(",");
  const [seenIds, setSeenIds] = useState(idsKey);
  const [stale, setStale] = useState(false);
  const [staleN, setStaleN] = useState(0);
  const staleLine = useRef<HTMLParagraphElement>(null);
  if (idsKey !== seenIds) {
    setSeenIds(idsKey);
    setRows(meal.items.map((item) => ({ item, text: sizeText(item), opened: sizeText(item) })));
    setItemErrors({});
    setConfirming(false);
    setStale(true);
    setStaleN((n) => n + 1);
  }
  useEffect(() => {
    if (staleN > 0) staleLine.current?.focus();
  }, [staleN]);

  /** The item as it reads now: scaled from its stored values while the size is usable, else as stored. */
  const live = rows.map((r) => {
    if (r.text === r.opened) return r.item; // an untouched size is the stored one (its text shows at most 2 decimals)
    const size = itemKind(r.item) === "quick" ? null : parseItemSize(r.item, r.text);
    return size === null ? r.item : scaledItem(r.item, size);
  });
  const total = itemsSum(live);

  function remove(i: number) {
    if (busy !== null || rows.length < 2) return;
    const next = rows.filter((_, k) => k !== i);
    setRows(next);
    setItemErrors((cur) => {
      const { [rows[i].item.id]: _gone, ...rest } = cur;
      void _gone;
      return rest;
    });
    // focus: the next item's first control, else the previous item's
    const after = next.slice(i).map((r) => firstControl(r, next.length > 1)).find((id) => id !== null);
    const before = next.slice(0, i).reverse().map((r) => firstControl(r, next.length > 1)).find((id) => id !== null);
    go(after ?? before ?? "fa-medit-items-h"); // a last QUICK item has no field and no verb: the focus stays on the Onderdelen heading
  }

  async function save() {
    if (busy !== null) return;
    setGeneral(null);
    setStale(false);
    const trimmed = name.trim();
    const bad: Record<number, string> = {};
    let firstBad: string | null = null;
    for (const r of rows) {
      if (itemKind(r.item) === "quick" || r.text === r.opened || parseItemSize(r.item, r.text) !== null) continue;
      bad[r.item.id] = f(r.item.unit === "serving" && itemKind(r.item) !== "count" ? "error.INVALID_NUTRITION.amountServing" : "error.INVALID_NUTRITION.amount");
      firstBad ??= `fa-medit-${r.item.id}`;
    }
    setItemErrors(bad);
    if (trimmed === "") {
      setNameError(f("food.meals.nameMissing"));
      return go("fa-medit-name");
    }
    setNameError(null);
    if (firstBad) return go(firstBad);
    setBusy("save");
    try {
      const saved = await putSavedMeal(meal.id, trimmed, putItems(rows));
      onStored(saved); // the answer goes into the store at once, then the list is read again; also when the page was left meanwhile
      if (!alive.current) return;
      onSaved(saved);
    } catch (e) {
      if (!alive.current) return;
      const code = e instanceof ApiError ? e.code : null;
      if (code === SAVED_MEAL_NOT_FOUND) return onGone();
      if (e instanceof ApiError && e.status === 400 && code === "INVALID_PARAMETER") {
        // the items it holds are not the meal's any more: the list is read again and the page fills in the meal as it is now
        onStored();
        setStale(true);
        setStaleN((n) => n + 1);
        return;
      }
      if (code === SAVED_MEAL_NAME_TAKEN) {
        setNameError(f("error.SAVED_MEAL_NAME_TAKEN"));
        go("fa-medit-name");
      } else if (e instanceof ApiError && e.status === 400 && code === "INVALID_NUTRITION") {
        if (e.field === "name") {
          setNameError(f("error.INVALID_NUTRITION.name"));
          go("fa-medit-name");
        } else {
          setGeneral(f("error.INVALID_NUTRITION"));
          go("fa-medit-line");
        }
      } else {
        setGeneral(f("food.saveFailed"));
      }
    } finally {
      if (alive.current) setBusy(null);
    }
  }

  async function del() {
    if (busy !== null) return;
    setBusy("delete");
    setGeneral(null);
    try {
      await deleteSavedMeal(meal.id);
      onStored(); // the list is read again after the 204, also when the page was left meanwhile
      if (alive.current) onDeleted(meal.name);
    } catch (e) {
      if (!alive.current) return;
      if (e instanceof ApiError && e.code === SAVED_MEAL_NOT_FOUND) {
        onStored(); // only this code means "already gone"; the list is read again like after a 204
        return onDeleted(meal.name);
      }
      // the well stays open under her focus: its Verwijderen is the retry
      setGeneral(f("food.saveFailed"));
    } finally {
      if (alive.current) setBusy(null);
    }
  }

  const readOnly = busy !== null;
  return (
    <form
      className="fa-step fa-mealedit"
      aria-labelledby="fa-medit-h"
      noValidate
      onSubmit={(e) => {
        e.preventDefault();
        void save();
      }}
    >
      <StepBar back={() => !readOnly && onBack()} backLabel={backLabel} />
      <h3 id="fa-medit-h" className="fa-steptitle" tabIndex={-1} ref={heading}>
        {f("food.meals.edit")}
      </h3>
      <Field id="fa-medit-name" label={f("food.quick.name")} error={nameError}>
        <input
          id="fa-medit-name"
          value={name}
          autoComplete="off"
          readOnly={readOnly}
          aria-invalid={nameError ? true : undefined}
          aria-describedby={nameError ? "fa-medit-name-err" : undefined}
          onChange={(e) => {
            setName(capName(e.target.value));
            setNameError(null);
          }}
        />
      </Field>
      <h4 className="fa-grouphead" id="fa-medit-items-h" tabIndex={-1}>
        {f("food.fixedItems.title")}
      </h4>
      <ul className="fd-meditems" aria-labelledby="fa-medit-items-h">
        {rows.map((r, i) => {
          const item = r.item;
          const kind = itemKind(item);
          const it = live[i];
          const err = itemErrors[item.id];
          const label = item.name.trim() || f("food.entry.unnamed");
          const unitWord = item.unit === "serving" ? (w("meal.servings.other", { n: "" }).trim()) : f(`food.unit.${item.unit}`);
          const lineText = nb([previewText(f, { kcal: it.kcal, protein: it.proteinG, carbs: it.carbsG, fat: it.fatG, alcohol: it.alcoholG }), itemMacroNote(f, { proteinG: it.proteinG, carbsG: it.carbsG, fatG: it.fatG })].filter(Boolean).join(" · "));
          const setText = (text: string) => {
            setRows((cur) => cur.map((c) => (c.item.id === item.id ? { ...c, text } : c)));
            setItemErrors(({ [item.id]: _fixed, ...rest }) => {
              void _fixed;
              return rest; // she is correcting the number: its error goes
            });
          };
          const count = kind === "count" ? (r.text === r.opened ? item.count : parseItemSize(item, r.text)) : null;
          return (
            <li key={item.id} className="fd-meditem">
              <p className="fd-meditemname">{label}</p>
              {kind === "quick" && <p className="fa-itemline">{lineText}</p>}
              {kind === "amount" && (
                <div className="fd-meditemamt">
                  <span className="fa-itemfield">
                    <input
                      id={`fa-medit-${item.id}`}
                      inputMode="decimal"
                      readOnly={readOnly}
                      aria-label={`${label}, ${f("food.amount.title")} (${unitWord})`}
                      aria-invalid={err ? true : undefined}
                      aria-describedby={err ? `fa-medit-${item.id}-err` : undefined}
                      value={r.text}
                      onChange={(e) => setText(e.target.value)}
                    />
                    <span aria-hidden="true">{unitWord}</span>
                  </span>
                  <span className="fa-itemline">{lineText}</span>
                </div>
              )}
              {kind === "count" && item.portion && (
                <div className="fd-meditemamt">
                  <CountStepper
                    id={`fa-medit-${item.id}`}
                    label={`${portions.word(item.portion.name, count ?? 2)} ${label}`}
                    value={r.text}
                    count={count}
                    max={itemMaxCount(item)}
                    describedBy={err ? `fa-medit-${item.id}-err` : undefined}
                    readOnly={readOnly}
                    untouched={r.text === r.opened}
                    valueText={portions.countText(item.portion.name, count ?? 2, r.text)}
                    word={portions.word(item.portion.name, count ?? 2)}
                    onText={setText}
                    onStep={(dir) => setText(steppedText(r.text, dir, itemMaxCount(item)))}
                  />
                  <span className="fa-itemline">{lineText}</span>
                </div>
              )}
              {err && (
                <p className="fa-err" id={`fa-medit-${item.id}-err`}>
                  {err}
                </p>
              )}
              {rows.length > 1 && (
                <button type="button" className="wk-textbtn wk-del fa-verb" id={`fa-medit-${item.id}-rm`} aria-disabled={readOnly || undefined} onClick={() => remove(i)}>
                  {f("food.fixedItems.remove", { name: label })}
                </button>
              )}
            </li>
          );
        })}
      </ul>
      <p className="fa-foot2" aria-live="polite">
        <Nums text={f("food.fixedItems.total", { preview: previewText(f, total) })} />
      </p>
      <p className="fa-foot2">{f("food.meals.addHint")}</p>
      {stale && (
        <p className="fa-err" id="fa-medit-stale" role="alert" tabIndex={-1} ref={staleLine}>
          {f("food.meals.stale")}
        </p>
      )}
      {general && (
        <p className="fa-err" id="fa-medit-line" role="alert" tabIndex={-1}>
          {general}
        </p>
      )}
      <div className="fa-commit">
        <button type="button" className="ui-btn2" aria-disabled={readOnly || undefined} onClick={() => !readOnly && onBack()}>
          {f("food.cancel")}
        </button>
        <button type="submit" className="wk-primary" aria-disabled={readOnly || undefined}>
          {busy === "save" && <Spinner />}
          {f("food.save")}
        </button>
      </div>
      <div className="fd-delete">
        {confirming ? (
          <div ref={well} tabIndex={-1} role="group" className="fd-deletewell" aria-label={f("food.edit.deleteConfirm", { name: meal.name })}>
            <p className="fd-deleteq">{f("food.edit.deleteConfirm", { name: meal.name })}</p>
            <p className="fa-foot2">{f("food.own.deleteNote")}</p>
            <div className="fa-commit">
              <button
                type="button"
                className="ui-btn2"
                aria-disabled={readOnly || undefined}
                onClick={() => {
                  if (readOnly) return;
                  setConfirming(false);
                  go("fa-medit-delete"); // the well goes away under her focus: the Verwijderen verb takes it
                }}
              >
                {f("food.cancel")}
              </button>
              <button type="button" className="wk-outline" aria-disabled={readOnly || undefined} onClick={() => void del()}>
                {busy === "delete" && <Spinner />}
                {f("food.edit.delete")}
              </button>
            </div>
          </div>
        ) : (
          <button type="button" id="fa-medit-delete" className="wk-textbtn wk-del fd-deleteverb" aria-disabled={readOnly || undefined} onClick={() => !readOnly && setConfirming(true)}>
            {f("food.edit.delete")}
          </button>
        )}
      </div>
    </form>
  );
}
