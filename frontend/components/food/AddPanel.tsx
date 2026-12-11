"use client";

import { useCallback, useEffect, useRef, useState } from "react";
import { Segmented } from "@/components/ui/Segmented";
import type { FoodEstimate, FoodPlannedMeal, FoodProduct, FoodSlot } from "@/lib/api";
import { defaultAmount, lowerFirst, slotByClock } from "@/lib/food";
import { ProductStep, RecipeStep } from "./AmountStep";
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
  | { kind: "estimate"; result: FoodEstimate; items: ConfirmItem[] | null; handled: string[] };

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
  photoRequest = null,
  pageUndo = null,
}: {
  date: string;
  isToday: boolean;
  /** The day's unlogged planned meals. */
  planned: FoodPlannedMeal[];
  docked: boolean;
  onChanged: () => void;
  onCancel: () => void;
  /** A request from outside to open Snel with these values (a planned meal without calories); a new `n` is a new request. */
  quick?: { n: number; form: Partial<NutritionForm> } | null;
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
  const [seenQuick, setSeenQuick] = useState(quick?.n ?? 0);
  if (quick && quick.n !== seenQuick) {
    // a new request from the page: adjust state while rendering (the React-sanctioned way to follow a changed prop)
    setSeenQuick(quick.n);
    setAside(false);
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
  const say = (text: string, withUndo: { ids: number[]; name: string } | null = null, focus = true) => {
    setResult(text);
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
  const interacted = () => {
    if (chosen === null) setChosenRaw(method); // not the draft: only an explicit pick is remembered
  };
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

  return (
    <div className={`fa-panel${docked ? " fa-docked" : ""}`} onInputCapture={interacted} onClickCapture={interacted}>
      {docked && <h2 className="fa-paneltitle">{f("food.add.title")}</h2>}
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
      <p className="fa-result" role="status" tabIndex={-1} ref={resultRef}>
        {result && (
          <>
            <span aria-hidden="true">✓ </span>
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
          }}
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
              setStep({ kind: "estimate", result: r, items: null, handled: [] });
            }}
            onQuick={() => toQuick({})}
          />
        )}
        {method === "QUICK" && <QuickPane key={prefill.n} ctx={ctx} prefill={prefill.form} docked={docked} />}
      </div>
    </div>
  );
}
