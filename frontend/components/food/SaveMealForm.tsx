"use client";

import { useEffect, useRef, useState } from "react";
import { ApiError, MEAL_STALE, postSavedMeal, SAVED_MEAL_LIMIT, SAVED_MEAL_NAME_TAKEN, type FoodDay, type FoodEntry, type FoodSlot } from "@/lib/api";
import { amountText, countField, kcalOrDash, mealNames, previewText } from "@/lib/food";
import { capName, entriesTotal, leftOut, MEAL_ITEMS_MAX, saveableOf, ticksFor, tickedIds } from "@/lib/savedMeals";
import { Field, Nums, Spinner } from "./FoodBits";
import { entryName } from "./Entries";
import { useF } from "./useF";
import { usePortions } from "./usePortions";

/** "Bewaar maaltijd" (D97 2): the verb of a slot with something to save; it shares the row of "Maak dit je vaste ...". */
export function SaveMealVerb({ slot, onOpen }: { slot: FoodSlot; onOpen: () => void }) {
  const { f, w } = useF();
  return (
    <button type="button" className="wk-textbtn fa-verb" id={`fd-savemeal-${slot}`} aria-label={f("food.meals.save.spoken", { slot: w(`meal.${slot}`).toLowerCase() })} onClick={onOpen}>
      {f("food.meals.save")}
    </button>
  );
}

type Target = "name" | "count" | "ask" | "line";

/**
 * D97 2: the save form of one slot, in place of the verb row. The ticks follow the slot's entries by id, so a stale answer keeps what
 * the person ticked, drops entries that are gone and ticks new ones. Opslaan always asks first (name, 1 to 30 items), then POSTs.
 */
export function SaveMealForm({
  slot,
  entries,
  reread,
  onClose,
  onSaved,
  onStored,
  onStale,
  onStaleClosed,
}: {
  /** A stale answer came (true): the page keeps the line if another read closes the form first. A new request takes it back (false). */
  onStale: (on: boolean) => void;
  /** A 2xx: the list is read again (also when the form was closed meanwhile). */
  onStored: () => void;
  slot: FoodSlot;
  /** The slot's counted entries, as the day shows them now. */
  entries: readonly FoodEntry[];
  reread: () => Promise<FoodDay | null>;
  /** Annuleren: back to the verb, focus on it. */
  onClose: () => void;
  /** 201: the form closed, the result line says where to find it. */
  onSaved: (name: string) => void;
  /** A stale save left nothing to save: the form closed, the line moves to the slot head. */
  onStaleClosed: (text: string) => void;
}) {
  const { f, w } = useF();
  const portions = usePortions();
  const [name, setName] = useState("");
  const [set, setSet] = useState<ReadonlyMap<number, boolean>>(new Map());
  const [busy, setBusy] = useState<"save" | "replace" | null>(null);
  // the replace question holds for exactly the name and the ticked ids it was asked for (a replaced meal has no undo)
  const [ask, setAsk] = useState<{ name: string; ids: string } | null>(null);
  const [nameError, setNameError] = useState<string | null>(null);
  const [countError, setCountError] = useState<string | null>(null);
  const [line, setLine] = useState<{ text: string; stale: boolean } | null>(null);
  const [focus, setFocus] = useState<{ n: number; to: Target }>({ n: 0, to: "name" });
  const nameRef = useRef<HTMLInputElement>(null);
  const firstBox = useRef<HTMLInputElement>(null);
  const askRef = useRef<HTMLDivElement>(null);
  const lineRef = useRef<HTMLParagraphElement>(null);
  const alive = useRef(true);
  const done = useRef(false);

  useEffect(() => {
    alive.current = true;
    return () => {
      alive.current = false;
    };
  }, []);
  // the form starts in the name field; every later request moves the focus to the place the answer names
  useEffect(() => {
    const el = focus.to === "name" ? nameRef.current : focus.to === "count" ? firstBox.current : focus.to === "ask" ? askRef.current : lineRef.current;
    el?.focus();
  }, [focus]);
  const go = (to: Target) => setFocus((p) => ({ n: p.n + 1, to }));

  const rows = ticksFor(entries, set);
  const out = leftOut(entries);
  const ticked = rows.filter((r) => r.ticked).map((r) => r.entry);
  const askShown = ask !== null && ask.name === name.trim() && ask.ids === tickedIds(rows).join(",");

  // a stale save whose re-read left nothing to save: the form closes, the line goes to the slot head
  const nothingLeft = line?.stale === true && rows.length === 0;
  useEffect(() => {
    if (nothingLeft && !done.current) {
      done.current = true;
      onStaleClosed(line?.text ?? "");
    }
  }, [nothingLeft, line, onStaleClosed]);

  const toggle = (id: number, on: boolean) => {
    setSet((cur) => new Map(cur).set(id, on));
    setCountError(null);
  };

  async function submit(replace: boolean) {
    if (busy !== null) return; // aria-disabled, not disabled: the focus stays where it is
    const trimmed = name.trim();
    if (trimmed === "") {
      setNameError(f("food.meals.nameMissing"));
      return go("name");
    }
    const ids = tickedIds(rows);
    if (ids.length === 0 || ids.length > MEAL_ITEMS_MAX) {
      setCountError(f("food.meals.itemCount"));
      return go("count");
    }
    setNameError(null);
    setCountError(null);
    setLine(null);
    onStale(false); // an earlier stale answer no longer stands for this request
    setBusy(replace ? "replace" : "save");
    try {
      const meal = await postSavedMeal(trimmed, ids, replace);
      onStored(); // after every 2xx the list is read again, whether or not the form is still there
      if (!alive.current) return;
      done.current = true;
      onSaved(meal.name);
    } catch (e) {
      if (!alive.current) return;
      const code = e instanceof ApiError ? e.code : null;
      if (code !== SAVED_MEAL_NAME_TAKEN) setAsk(null); // any other answer takes the question away
      if (e instanceof ApiError && e.status === 400 && code === "INVALID_NUTRITION" && e.field === "name") {
        setNameError(f("error.INVALID_NUTRITION.name"));
        go("name");
      } else if (code === SAVED_MEAL_NAME_TAKEN) {
        setAsk({ name: trimmed, ids: ids.join(",") });
        go("ask");
      } else if (code === MEAL_STALE) {
        setLine({ text: f("error.MEAL_STALE"), stale: true });
        onStale(true);
        go("line");
        const day = await reread();
        if (!alive.current || day === null) return;
        const left = saveableOf(day.entries.filter((x) => x.slot === slot && x.date === day.date));
        if (left.length === 0 && !done.current) {
          done.current = true;
          onStaleClosed(f("error.MEAL_STALE"));
        }
      } else if (code === SAVED_MEAL_LIMIT) {
        setLine({ text: f("error.SAVED_MEAL_LIMIT"), stale: false });
        go("line");
      } else {
        setLine({ text: f("food.saveFailed"), stale: false });
        if (replace) go("line"); // the question (with the focused Vervangen) went away: the focus follows to the line
      }
    } finally {
      if (alive.current) setBusy(null);
    }
  }

  const sum = entriesTotal(ticked);
  const readOnly = busy !== null;
  return (
    <form
      className="fa-step fd-saveform"
      aria-labelledby={`fd-savemeal-h-${slot}`}
      noValidate
      onSubmit={(e) => {
        e.preventDefault();
        void submit(false);
      }}
    >
      <h3 id={`fd-savemeal-h-${slot}`} className="fa-steptitle">
        {f("food.meals.save")}
      </h3>
      <Field id="fd-meal-name" label={f("food.quick.name")} error={nameError}>
        <input
          id="fd-meal-name"
          ref={nameRef}
          value={name}
          placeholder={f("food.meals.nameHint")}
          autoComplete="off"
          readOnly={readOnly}
          aria-invalid={nameError ? true : undefined}
          aria-describedby={nameError ? "fd-meal-name-err" : undefined}
          onChange={(e) => {
            setName(capName(e.target.value));
            setNameError(null);
            setAsk(null); // typing a name takes the question away
          }}
        />
      </Field>
      {askShown && (
        <div className="fd-mealask" ref={askRef} tabIndex={-1} role="group" aria-label={f("food.meals.replaceAsk")}>
          <p>{f("food.meals.replaceAsk")}</p>
          <button type="button" className="wk-outline" aria-disabled={readOnly || undefined} onClick={() => void submit(true)}>
            {busy === "replace" && <Spinner />}
            {f("food.meals.replace")}
          </button>
        </div>
      )}
      <h4 className="fa-grouphead" id={`fd-meal-items-${slot}`}>
        {f("food.fixedItems.title")}
      </h4>
      <ul className="fd-checklist" aria-labelledby={`fd-meal-items-${slot}`}>
        {rows.map(({ entry: e, ticked: on }, i) => {
          const amount = e.portion && e.count ? portions.countText(e.portion.name, e.count, countField(e.count)) : e.source === "QUICK" ? "" : amountText(f, w, e.amount, e.unit);
          const kcal = kcalOrDash(f, e.kcal);
          return (
            <li key={e.id} className="fd-itemli">
              <label className="fd-checkrow">
                <input
                  type="checkbox"
                  ref={i === 0 ? firstBox : undefined}
                  checked={on}
                  disabled={readOnly}
                  aria-label={[entryName(f, e), amount, kcal].filter(Boolean).join(", ")}
                  aria-invalid={countError ? true : undefined}
                  onChange={(ev) => toggle(e.id, ev.target.checked)}
                />
                <span className="fd-checkname">{entryName(f, e)}</span>
                <span className="fd-checkamt">{amount}</span>
                <span className="fd-checkkcal num">{kcal}</span>
              </label>
            </li>
          );
        })}
      </ul>
      {countError && (
        <p className="fa-err" role="alert">
          {countError}
        </p>
      )}
      <p className="fa-foot2" aria-live="polite">
        <Nums text={f("food.fixedItems.total", { preview: previewText(f, sum) })} />
      </p>
      {out.length > 0 && <p className="fa-foot2">{f("food.meals.leftOut", { names: mealNames(f, out) })}</p>}
      {line && (
        <p className="fa-err" role="alert" tabIndex={-1} ref={lineRef}>
          {line.text}
        </p>
      )}
      <div className="fa-commit">
        <button type="button" className="ui-btn2" aria-disabled={readOnly || undefined} onClick={() => !readOnly && onClose()}>
          {f("food.cancel")}
        </button>
        <button type="submit" className="wk-primary" aria-disabled={readOnly || undefined}>
          {busy === "save" && <Spinner />}
          {f("food.save")}
        </button>
      </div>
    </form>
  );
}
