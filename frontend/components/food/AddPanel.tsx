"use client";

import { useCallback, useEffect, useEffectEvent, useRef, useState } from "react";
import { Segmented } from "@/components/ui/Segmented";
import type { FoodEntry, FoodEstimate, FoodPlannedMeal, FoodProduct, FoodSlot, SavedMeal } from "@/lib/api";
import { defaultAmount, lowerFirst, slotByClock } from "@/lib/food";
import { portionsText } from "@/lib/savedMeals";
import { ProductStep, RecipeStep } from "./AmountStep";
import { MealEdit } from "./MealEdit";
import { doorOf, MealDoor, MealList, type DoorKind, type MealListNotice } from "./MealList";
import { MealStep } from "./MealStep";
import { knownMeals, mealsSupported, type SavedMealsStore } from "./useSavedMeals";
import type { PhotoBody } from "@/lib/photo";
import { DescribePane, useDescribeAvailable, useDescribeState } from "./DescribePane";
import { clearInput, draftFor, hasKeptInput, updateDraft, type AddMethod } from "./addDraft";
import { EstimateConfirm, type ConfirmItem } from "./EstimateConfirm";
import type { NutritionForm } from "./NutritionFields";
import { OwnProductForm, type OwnMode } from "./OwnProductForm";
import { PlannedRow } from "./PlannedRow";
import { QuickPane } from "./QuickPane";
import { SearchPane, type SearchPick } from "./SearchPane";
import { UndoVerb } from "./UndoVerb";
import type { AddContext } from "./addContext";
import { useF } from "./useF";

type Method = AddMethod;

type Step =
  | { kind: "pick"; pick: Extract<SearchPick, { kind: "product" | "recipe" }> }
  /** F28.6c, d: the own-product form; `from` = the amount step it was opened from (Annuleren goes back there), null = from Zoeken. */
  | { kind: "own"; mode: OwnMode; from: Extract<SearchPick, { kind: "product" }> | null }
  | { kind: "estimate"; result: FoodEstimate; items: ConfirmItem[] | null; handled: string[] }
  /** D97 3: "Mijn maaltijden" (LIST). `meals` is the list as the page opened (null = follow the store, for "niet geladen"). */
  | { kind: "meals"; meals: SavedMeal[] | null; notice: MealListNotice | null; n: number }
  /** D97 4 (MEAL) and 5 (CHANGE): `from` is where it was opened (back goes there), `list` the snapshot of the list page. */
  | { kind: "meal"; meal: SavedMeal; from: "list" | "search"; list: SavedMeal[] | null; changed: string | null }
  | { kind: "mealEdit"; meal: SavedMeal; from: "list" | "search"; list: SavedMeal[] | null };

/** The estimate without the dropped names the person already went to fill in by hand (each leaves the line once). */
function withoutHandled(result: FoodEstimate, handled: string[]): FoodEstimate {
  if (handled.length === 0) return result;
  const names = [...(result.droppedNames ?? [])];
  let gone = 0;
  for (const h of handled) {
    const i = names.indexOf(h);
    if (i >= 0) {
      names.splice(i, 1);
      gone++;
    }
  }
  return { ...result, droppedNames: names, dropped: Math.max(0, result.dropped - gone) };
}

/**
 * The add flow (food.md 4): Gepland / Zoeken / Beschrijven / Snel, then the amount step or the estimate confirm in place of
 * the pane. It stays open after an add and says so in a polite line. `docked` = the right column of the wide day page;
 * otherwise the content of the add page (web below 940).
 */
export function AddPanel({
  date,
  isToday,
  planned,
  docked,
  onChanged,
  onCancel,
  quick = null,
  onQuickLeft,
  photoRequest = null,
  pageUndo = null,
  savedMeals = null,
  mealSavedN = 0,
}: {
  /** D97 3: bumped by the day page after a save of a meal; the door freeze ends (a save is her own act, not a late answer). */
  mealSavedN?: number;
  /** D97: the saved-meals store of the page; absent = no door, no list, no group in Zoeken (an older server behaves the same). */
  savedMeals?: SavedMealsStore | null;
  date: string;
  isToday: boolean;
  /** The day's unlogged planned meals. */
  planned: FoodPlannedMeal[];
  docked: boolean;
  onChanged: () => void;
  onCancel: () => void;
  /** A request from outside to open Snel with these values (a planned meal without calories); a new `n` is a new request. */
  quick?: { n: number; form: Partial<NutritionForm> } | null;
  /** The panel went from Snel to another method: the form of a `quick` request is gone (ADR 0048 R27: it held the page's day). */
  onQuickLeft?: () => void;
  /** A request from outside (the "Foto" button) to open Beschrijven and ask for the picture at once; a new `n` is a new request. */
  photoRequest?: { n: number } | null;
  /** The page's own undo (a copy row), as a key; when a new one appears this panel's "+" undo goes (one undo at a time). */
  pageUndo?: string | null;
}) {
  const { f, w } = useF();
  const canDescribe = useDescribeAvailable();
  const describeState = useDescribeState();
  // ADR 0022 F17.3: unsent input comes back when the panel opens again on the same date within 3 hours (addDraft.ts, memory only)
  const [saved] = useState(() => {
    // "Foto" always starts on Beschrijven: a kept unconfirmed estimate is dropped (a new photo is a new estimate), the text stays
    if (photoRequest && draftFor(date).estimate) updateDraft(date, { estimate: null });
    const d = draftFor(date);
    // meal and method only come back together with kept input (F17.6)
    return hasKeptInput(d) ? d : { ...d, method: null, slot: null };
  });
  const [chosen, setChosenRaw] = useState<Method | null>(quick ? "QUICK" : photoRequest ? "DESCRIBE" : saved.method);
  const setChosen = (m: Method) => {
    setChosenRaw(m);
    updateDraft(date, { method: m });
  };
  const [text, setTextRaw] = useState(saved.text);
  const [photo, setPhotoRaw] = useState<PhotoBody | null>(saved.photo);
  const [chosenSlot, setChosenSlot] = useState<FoodSlot | null>(saved.slot);
  const [step, setStep] = useState<Step | null>(saved.estimate ? { kind: "estimate", ...saved.estimate } : null);
  // an estimate answers long after the click that asked for it: it reads the step of the moment it lands, not of the click
  const stepNow = useRef(step);
  useEffect(() => {
    stepNow.current = step;
  });
  const [seenPhoto, setSeenPhoto] = useState(photoRequest?.n ?? 0);
  const [pickPending, setPickPending] = useState(photoRequest !== null);
  // the Snel detour from a kept estimate ("{name} zelf invullen"): a add or Annuleren there returns to the estimate
  const [aside, setAside] = useState(false);
  if (photoRequest && photoRequest.n !== seenPhoto) {
    setSeenPhoto(photoRequest.n);
    if (draftFor(date).estimate) updateDraft(date, { estimate: null }); // idempotent: a new photo is a new estimate
    setAside(false);
    setStep(null);
    setChosenRaw("DESCRIBE");
    setPickPending(true);
  }
  const setText = (t: string) => {
    setTextRaw(t);
    updateDraft(date, { text: t, method: "DESCRIBE" }); // text only exists in Beschrijven; it keeps the method with it
  };
  const setPhoto = (p: PhotoBody | null) => {
    setPhotoRaw(p);
    updateDraft(date, { photo: p, ...(p ? { method: "DESCRIBE" as const } : {}) });
  };
  const onPickRequested = useCallback(() => setPickPending(false), []);
  const onItems = useCallback(
    (items: ConfirmItem[]) => {
      const d = draftFor(date);
      if (d.estimate) updateDraft(date, { estimate: { ...d.estimate, items } });
    },
    [date],
  );
  const leaveEstimate = () => {
    updateDraft(date, { estimate: null });
    setStep(null);
  };
  const [prefill, setPrefill] = useState<{ n: number; form: Partial<NutritionForm> }>({ n: 0, form: quick?.form ?? {} });
  /** Back from the Snel detour to the kept estimate (F17.6); the Beschrijven pane is the method behind it again. */
  const backToEstimate = () => {
    const e = draftFor(date).estimate;
    setAside(false);
    if (!e) return;
    setChosen("DESCRIBE");
    setStep({ kind: "estimate", ...e });
  };
  /** "{name} zelf invullen": Snel with the name, the estimate stays kept; the name leaves the dropped line. */
  const ownQuick = (name?: string) => {
    const e = draftFor(date).estimate;
    if (!e) return toQuick(name ? { name } : {});
    updateDraft(date, { estimate: { ...e, handled: name ? [...e.handled, name] : e.handled } });
    setAside(true);
    setStep(null);
    setPrefill((p) => ({ n: p.n + 1, form: name ? { name } : {} }));
    setChosen("QUICK");
  };
  // an estimate that landed while a meal page was open waits in the draft and shows at the next return to the root. Handlers and answers read the
  // ref AT THE MOMENT of the return (an answer asked for before the estimate landed must see it); the render-time close reads the state mirror of it
  const lateEstimate = useRef(false);
  const [lateShown, setLateShown] = useState(false);
  const [seenQuick, setSeenQuick] = useState(quick?.n ?? 0);
  if (quick && quick.n !== seenQuick) {
    // a new request from the page: adjust state while rendering (the React-sanctioned way to follow a changed prop)
    setSeenQuick(quick.n);
    // an estimate that waits (on screen, or landed behind "Mijn maaltijden", #232) is kept: this is the Snel detour, back to it after the add
    setAside(draftFor(date).estimate !== null);
    setLateShown(false);
    setStep(null);
    setPrefill((p) => ({ n: p.n + 1, form: quick.form }));
    setChosenRaw("QUICK");
  }
  const [result, setResult] = useState<string>("");
  const [describeKey, setDescribeKey] = useState(0);
  /** A successful add: the typed text, the photo, an unconfirmed estimate, the meal and the method are gone from the draft (F17.6). */
  const resetInput = () => {
    clearInput(date);
    setTextRaw("");
    setPhotoRaw(null);
    setChosenSlot(null); // the next add starts from the clock again
    setAside(false);
    setStep(null);
    setDescribeKey((k) => k + 1);
  };
  const [limited, setLimited] = useState(false);
  // The clock suggests the slot for today only; another day has no default (a guessed slot would be fake data).
  // Recomputed on every render, so a pane or step that opens later in the day starts from the clock of that moment.
  const defaultSlot: FoodSlot | null = isToday ? slotByClock(new Date()) : null;
  const resultRef = useRef<HTMLParagraphElement>(null);
  // after an add the focus goes to the result line (food.md 12)
  const [resultN, setResultN] = useState(0);
  // F20: the ids the last "+" created; the undo lives as long as the result line (no timer, D3) and goes with the next line
  const [undo, setUndo] = useState<{ ids: number[]; name: string } | null>(null);
  const [resultErr, setResultErr] = useState(false);
  const say = (text: string, withUndo: { ids: number[]; name: string } | null = null, focus = true, failure = false) => {
    setResult(text);
    setResultErr(failure);
    setUndo(withUndo);
    if (focus) setResultN((n) => n + 1); // the same sentence twice (the same item added twice) still moves the focus
  };
  useEffect(() => {
    if (resultN > 0) resultRef.current?.focus();
  }, [resultN]);
  const [seenPageUndo, setSeenPageUndo] = useState(pageUndo);
  if (pageUndo !== seenPageUndo) {
    setSeenPageUndo(pageUndo);
    if (pageUndo !== null) setUndo(null);
  }

  const hasPlanned = planned.length > 0;
  // ADR 0022 F31.2 (D95): until the person picks: Gepland when a meal waits, else Beschrijven when describing is available, else Zoeken
  // F31.2(a): unknown availability counts as available. (b): the first interaction freezes what the person sees.
  const fallback: Method = describeState === "unavailable" ? "SEARCH" : "DESCRIBE";
  const method: Method = chosen === "PLANNED" && !hasPlanned ? fallback : (chosen ?? (hasPlanned ? "PLANNED" : fallback));
  const quickLeft = useEffectEvent(() => onQuickLeft?.());
  const onQuick = method === "QUICK";
  useEffect(() => {
    if (!onQuick) quickLeft();
  }, [onQuick]);
  // D97 3: the door never jumps in. A later answer of the list adds or removes it only before the first interaction; after that it waits for the next return to the root.
  const liveDoor: DoorKind = savedMeals ? doorOf(savedMeals) : null;
  // only the PRESENCE of the door is frozen: a door that shows always shows the live count
  const [frozenDoor, setFrozenDoor] = useState<{ present: boolean } | null>(null);
  const door: DoorKind = aside ? null : (frozenDoor && !frozenDoor.present ? null : liveDoor); // F17.6: hidden while a kept estimate waits behind Snel
  const interacted = () => {
    if (chosen === null) setChosenRaw(method); // not the draft: only an explicit pick is remembered
    if (frozenDoor === null) setFrozenDoor({ present: liveDoor !== null });
  };
  // every return to the root (a step closes) and every save on the day page (her own act) takes the freeze away
  const [hadStep, setHadStep] = useState(step !== null);
  if ((step !== null) !== hadStep) {
    setHadStep(step !== null);
    if (step === null) setFrozenDoor(null);
  }
  const [seenMealSaved, setSeenMealSaved] = useState(mealSavedN);
  // the freeze also ends when the list that the save asked for lands (a click in the panel before that must not freeze "no door" again)
  const [awaitingList, setAwaitingList] = useState<SavedMealsStore["state"] | null>(null);
  if (mealSavedN !== seenMealSaved) {
    setSeenMealSaved(mealSavedN);
    setFrozenDoor(null);
    setAwaitingList(savedMeals?.state ?? null);
  }
  if (awaitingList !== null && savedMeals && savedMeals.state !== awaitingList) {
    setAwaitingList(null);
    setFrozenDoor(null);
  }
  const slotWord = (slot: FoodSlot) => lowerFirst(w(`meal.${slot}`));

  const ctx: AddContext = {
    date,
    defaultSlot,
    chosenSlot,
    onSlot: (slot) => {
      setChosenSlot(slot);
      updateDraft(date, { slot });
    },
    onAdded: (name, slot) => {
      // an add from the Snel detour keeps the estimate: back on its step; any other add ends the input
      if (aside) backToEstimate();
      else resetInput();
      say(f("food.added", { name: name.trim() || f("food.entry.unnamed"), slot: slotWord(slot) }));
      onChanged();
    },
    onChanged,
    onCancel: () => (aside ? backToEstimate() : onCancel()),
  };

  const toQuick = (form: Partial<NutritionForm>) => {
    leaveEstimate();
    setPrefill((p) => ({ n: p.n + 1, form }));
    setChosen("QUICK");
  };

  const options: { value: Method; label: string }[] = [
    ...(hasPlanned ? [{ value: "PLANNED" as const, label: f("food.method.PLANNED") }] : []),
    { value: "DESCRIBE", label: f("food.method.DESCRIBE") },
    { value: "SEARCH", label: f("food.method.SEARCH") },
    { value: "QUICK", label: f("food.method.QUICK") },
  ];

  /** F18 "Laat de coach schatten": Beschrijven with the search words or product name; the chosen meal stays. */
  const toDescribe = (words: string) => {
    leaveEstimate();
    setAside(false);
    setTextRaw(words);
    updateDraft(date, { text: words });
    setDescribeKey((k) => k + 1);
    setChosen("DESCRIBE");
  };
  const onPick = (pick: SearchPick) =>
    pick.kind === "quick" ? toQuick(pick.prefill) : pick.kind === "own" ? setStep({ kind: "own", mode: { kind: "new", prefill: pick.prefill }, from: null }) : setStep({ kind: "pick", pick });
  /** F28.6d: the own list is read again (a product was saved, deleted or found gone). */
  const [ownRev, setOwnRev] = useState(0);
  const ownSaved = (product: FoodProduct) => {
    setOwnRev((n) => n + 1);
    say(f("food.own.saved", { name: product.name }), null, false);
    setStep({ kind: "pick", pick: { kind: "product", product, initial: defaultAmount(product) } });
  };
  const ownLeft = (text?: string | null) => {
    setOwnRev((n) => n + 1);
    if (text) say(text, null, false);
    else {
      setResult("");
      setUndo(null);
    }
    setStep(null);
  };
  const stepActive = step !== null;

  // ---- D97: Mijn maaltijden (the door, LIST, MEAL, CHANGE) ----
  const [mealPortions, setMealPortions] = useState<{ id: number; text: string } | null>(null);
  const [focusBack, setFocusBack] = useState<{ n: number; id: string } | null>(null);
  // back returns to what opened the page: the door, the row, the Zoeken row, the verb (no step drops the focus to the top)
  useEffect(() => {
    if (!focusBack) return;
    // "fa-panel-h": the heading of the add flow (the docked panel's title, or the add page's own title)
    const el = document.getElementById(focusBack.id) ?? (focusBack.id === "fa-panel-h" ? document.querySelector<HTMLElement>("h1") : null);
    if (el && !el.hasAttribute("tabindex")) el.setAttribute("tabindex", "-1");
    el?.focus();
  }, [focusBack]);
  const backTo = (id: string) => setFocusBack((p) => ({ n: (p?.n ?? 0) + 1, id }));
  /** The root of the add flow again: a door that changed meanwhile shows now. */
  const toRootWith = (waiting: boolean): boolean => {
    const e = waiting ? draftFor(date).estimate : null;
    setLateShown(false);
    setStep(e ? { kind: "estimate", ...e } : null);
    setFrozenDoor(null);
    return e !== null;
  };
  useEffect(() => {
    if (!lateShown) lateEstimate.current = false; // the estimate was shown (by a handler or by the render-time close): nothing waits any more
  }, [lateShown]);
  const waitingNow = (): boolean => {
    const w = lateEstimate.current;
    lateEstimate.current = false;
    return w;
  };
  const toRoot = (): boolean => toRootWith(waitingNow());
  /** Back at the root: the focus goes to `id`, or to the heading of the estimate that was waiting (the door is not there then). */
  const leaveWith = (id: string, waiting: boolean) => backTo(toRootWith(waiting) ? "fa-est-h" : id);
  const leaveTo = (id: string) => leaveWith(id, waitingNow());
  /** A new opening of the list page (a new key, so the focus goes to its line or title). */
  const listOpenings = useRef(0);
  const listStep = (meals: SavedMeal[] | null, notice: MealListNotice | null): Step => ({ kind: "meals", meals, notice, n: ++listOpenings.current });
  const [listQ, setListQ] = useState("");
  const openList = () => {
    if (!savedMeals) return;
    setListQ("");
    setStep(listStep(knownMeals(savedMeals.state), null));
  };
  /** The meal as the store has it now (a save beside the panel, another device); the step's own copy when the store lost it. */
  const liveMeal = (m: SavedMeal): SavedMeal => (savedMeals ? knownMeals(savedMeals.state)?.find((x) => x.id === m.id) : undefined) ?? m;
  /** A list that was read and no longer holds the meal (another device deleted it): the open page treats it as a 404. */
  const mealLost = (id: number): boolean => {
    const known = savedMeals ? knownMeals(savedMeals.state) : null;
    return known !== null && !known.some((m) => m.id === id);
  };
  // a list that turns out empty (a retry, or the last meal deleted elsewhere) leaves the list page for the root, focus on its heading
  if (step?.kind === "meals" && savedMeals && knownMeals(savedMeals.state)?.length === 0) {
    // a line that the list page was showing (a meal that was gone, a delete) is not lost with the page, and then the focus goes to it
    if (step.notice) {
      toRootWith(lateShown);
      say(step.notice.text, null, true, step.notice.kind === "gone");
    } else leaveWith("fa-panel-h", lateShown);
  }
  const closeList = () => leaveTo("fa-door-meals");
  const rootLine = (text: string, withUndo: { ids: number[]; name: string } | null = null, failure = false) => {
    toRoot();
    say(text, withUndo, true, failure);
  };
  const mealLogged = (meal: SavedMeal, slot: FoodSlot, entries: FoodEntry[]) => {
    setMealPortions(null);
    setChosenSlot(null); // F17.6: a successful add clears the chosen meal of the day; the next add starts from the default again
    updateDraft(date, { slot: null });
    // the kept text, photo and method stay as they are (as with a recent "+"); the answer stands at the root, in view
    rootLine(f("food.added", { name: meal.name.trim() || f("food.entry.unnamed"), slot: slotWord(slot) }), { ids: entries.map((e) => e.id), name: meal.name });
    onChanged();
    void savedMeals?.reload();
  };
  /** 404 SAVED_MEAL_NOT_FOUND: the list is read again and says so at its top; no meals left, the same line at the root. */
  const leaveForList = (id: number, kind: "gone" | "deleted", text: string, reload: boolean) => {
    // acts at once: the meal leaves the store here, the page closes, and the list GET behind it moves nobody
    const rest = (savedMeals ? (knownMeals(savedMeals.state) ?? []) : []).filter((m) => m.id !== id);
    savedMeals?.drop(id);
    if (reload) void savedMeals?.reload();
    if (rest.length > 0) setStep(listStep(rest, { kind, text }));
    else rootLine(text, null, kind === "gone"); // a failure: no check mark, an alert
  };
  const mealGone = (id: number) => leaveForList(id, "gone", f("error.SAVED_MEAL_NOT_FOUND"), true);
  /** The DELETE already read the list again (onStored): no second read here. */
  const mealDeleted = (id: number, name: string) => leaveForList(id, "deleted", f("food.deleted", { name }), false);

  return (
    <div className={`fa-panel${docked ? " fa-docked" : ""}`} onInputCapture={interacted} onClickCapture={interacted}>
      {docked && (
        <h2 className="fa-paneltitle" id="fa-panel-h" tabIndex={-1}>
          {f("food.add.title")}
        </h2>
      )}
      {!stepActive && door && <MealDoor door={door} onOpen={openList} />}
      {!stepActive && (
        <Segmented
          legend={f("food.add.title")}
          hideLegend
          name="fa-method"
          className={`wk-seg fa-method${hasPlanned ? " fa-method-4" : ""}`}
          value={method}
          onChange={(v) => {
            setResult("");
            setUndo(null);
            setAside(false);
            setChosen(v as Method);
          }}
          options={options}
        />
      )}
      <p className="fa-result" role={resultErr && result ? "alert" : "status"} tabIndex={-1} ref={resultRef}>
        {result && (
          <>
            {!resultErr && <span aria-hidden="true">✓ </span>}
            {result}
          </>
        )}
      </p>
      {undo && (
        <UndoVerb
          key={undo.ids.join(",")}
          ids={undo.ids}
          name={undo.name}
          onUndone={() => {
            say(f("food.deleted", { name: undo.name }), null, false);
            onChanged();
            void savedMeals?.reload(); // an undo of a saved meal changes what was used last
          }}
        />
      )}

      {step?.kind === "meals" && savedMeals && (
        <MealList
          key={step.n} // every opening is new, also a second "gone" line in a row: the focus goes to its line
          ctx={ctx}
          store={savedMeals}
          meals={step.meals}
          notice={step.notice}
          q={listQ}
          onQ={setListQ}
          onBack={closeList}
          onOpen={(meal, list) => {
            setMealPortions(null); // an abandoned count does not come back; only the trip to the change page keeps it
            setStep({ kind: "meal", meal, from: "list", list, changed: null });
          }}
          onLogged={mealLogged}
          onGone={mealGone}
        />
      )}
      {step?.kind === "meal" && (
        <MealStep
          key={step.meal.id}
          ctx={ctx}
          meal={liveMeal(step.meal)}
          backLabel={step.from === "list" ? f("food.meals.title") : f("food.method.SEARCH")}
          changedLine={step.changed}
          initialPortions={mealPortions?.id === step.meal.id ? mealPortions.text : portionsText(1)}
          onPortions={(text) => setMealPortions({ id: step.meal.id, text })}
          onBack={() => {
            if (step.from === "list") {
              setStep(listStep(step.list, null));
              backTo(`fa-mealrow-${step.meal.id}`);
            } else leaveTo(`fa-zmeal-${step.meal.id}`);
          }}
          onLogged={mealLogged}
          onGone={() => mealGone(step.meal.id)}
          onStored={() => void savedMeals?.reload()}
          lost={mealLost(step.meal.id)}
          onChange={() => setStep({ kind: "mealEdit", meal: step.meal, from: step.from, list: step.list })}
        />
      )}
      {step?.kind === "mealEdit" && (
        <MealEdit
          key={step.meal.id}
          meal={liveMeal(step.meal)}
          backLabel={step.meal.name}
          onBack={() => {
            setStep({ kind: "meal", meal: step.meal, from: step.from, list: step.list, changed: null });
            backTo("fa-meal-change");
          }}
          onSaved={(saved) => {
            // the list was already read again by onStored
            setStep({ kind: "meal", meal: saved, from: step.from, list: step.list && step.list.map((m) => (m.id === saved.id ? saved : m)), changed: f("food.meals.changed", { name: saved.name }) });
          }}
          onStored={(saved) => {
            if (saved) savedMeals?.changed(saved); // the PUT answer first, so nothing shows the old meal while the list is read again
            void savedMeals?.reload();
          }}
          lost={mealLost(step.meal.id)}
          onDeleted={(name) => mealDeleted(step.meal.id, name)}
          onGone={() => mealGone(step.meal.id)}
        />
      )}

      {step?.kind === "pick" && step.pick.kind === "product" && (
        <ProductStep
          ctx={ctx}
          product={step.pick.product}
          initial={step.pick.initial}
          backLabel={f("food.method.SEARCH")}
          onBack={() => setStep(null)}
          onEstimate={canDescribe ? toDescribe : undefined}
          onEditOwn={(product) => setStep({ kind: "own", mode: { kind: "edit", product }, from: step.pick as Extract<SearchPick, { kind: "product" }> })}
        />
      )}
      {step?.kind === "own" && (
        <OwnProductForm
          mode={step.mode}
          backLabel={step.from ? step.from.product.name : f("food.method.SEARCH")}
          onBack={() => setStep(step.from ? { kind: "pick", pick: step.from } : null)}
          onSaved={ownSaved}
          onDeleted={() => ownLeft()}
          onGone={ownLeft}
        />
      )}
      {step?.kind === "pick" && step.pick.kind === "recipe" && (
        <RecipeStep ctx={ctx} recipe={step.pick.recipe} initialServings={step.pick.servings} backLabel={f("food.method.SEARCH")} onBack={() => setStep(null)} />
      )}
      {step?.kind === "estimate" && (
        <EstimateConfirm
          ctx={ctx}
          result={withoutHandled(step.result, step.handled)}
          initialItems={step.items}
          onItems={onItems}
          onBack={() => {
            // back to Beschrijven: the unconfirmed estimate is dropped (a new "Schat in" is a new call), the text and photo stay
            leaveEstimate();
            setDescribeKey((k) => k + 1);
          }}
          onSaved={(count, slot) => {
            resetInput();
            say(count === 1 ? f("estimate.saved.one", { slot: slotWord(slot) }) : f("estimate.saved.other", { n: count, slot: slotWord(slot) }));
          }}
          onQuick={ownQuick}
        />
      )}

      <div hidden={stepActive}>
        {method === "PLANNED" && (
          <section aria-label={f("food.method.PLANNED")}>
            <ul className="fd-plannedlist">
              {planned.map((m) => (
                <PlannedRow key={m.fixedMealId ?? m.plannedMealId} meal={m} date={date} variant="pane" onAdded={ctx.onAdded} onNoKcal={(meal) => toQuick({ name: meal.recipeName })} />
              ))}
            </ul>
            <p className="fa-foot2">{f("food.planned.paneNote")}</p>
          </section>
        )}
        {method === "SEARCH" && (
          <SearchPane
            ctx={ctx}
            ownRev={ownRev}
            savedMeals={savedMeals && mealsSupported(savedMeals.state) ? knownMeals(savedMeals.state) : null}
            onPickMeal={(meal) => {
              setMealPortions(null);
              setStep({ kind: "meal", meal, from: "search", list: null, changed: null });
            }}
            onPick={onPick}
            onEstimate={canDescribe ? toDescribe : undefined}
            onPlusAdded={(entry, slot) => {
              // the "+" keeps the focus, the picker its value and the list its order (no re-read of the recent list)
              const name = entry.name.trim() || f("food.entry.unnamed");
              say(f("food.added", { name, slot: slotWord(slot) }), { ids: [entry.id], name }, false);
              onChanged();
            }}
          />
        )}
        {method === "DESCRIBE" && (
          <DescribePane
            key={describeKey}
            text={text}
            onText={setText}
            photo={photo}
            onPhoto={setPhoto}
            pickRequest={pickPending}
            onPickRequested={onPickRequested}
            limited={limited}
            onLimit={() => setLimited(true)}
            onResult={(r) => {
              // ADR 0029: the photo leaves memory once its request is answered; a reopen or a second "Schat in" never has it
              setPhotoRaw(null);
              updateDraft(date, { photo: null, estimate: { result: r, items: null, handled: [] } });
              // a meal page (list, meal, change) is open: the estimate waits in the draft and shows at the next return to the root
              const open = stepNow.current?.kind;
              if (open === "meals" || open === "meal" || open === "mealEdit") {
                lateEstimate.current = true;
                setLateShown(true);
              }
              else setStep({ kind: "estimate", result: r, items: null, handled: [] });
            }}
            onQuick={() => toQuick({})}
          />
        )}
        {method === "QUICK" && <QuickPane key={prefill.n} ctx={ctx} prefill={prefill.form} docked={docked} />}
      </div>
    </div>
  );
}
