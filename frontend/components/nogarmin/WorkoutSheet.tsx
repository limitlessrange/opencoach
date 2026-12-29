"use client";

import { useEffect, useRef, useState, type KeyboardEvent } from "react";
import { createPortal } from "react-dom";
import { Field } from "@/components/food/FoodBits";
import { Track } from "@/components/ui/Track";
import { ApiError, deleteManualWorkout, postManualWorkout, putManualWorkout, type ManualWorkout, type PlannedKind } from "@/lib/api";
import { addDays, localToday } from "@/lib/dates";
import {
  DISTANCE_KINDS,
  ENTRY_DAYS_BACK,
  isGarminConnected,
  isManualWorkoutGone,
  MANUAL_KINDS,
  workoutErrorWord,
  workoutInput,
  workoutProblems,
  type WorkoutDraft,
  type WorkoutField,
} from "@/lib/nogarmin";
import { useNog } from "./useNog";
import "@/components/week/week.css";
import "@/components/food/food.css";
import "./nogarmin.css";

type Intensity = "EASY" | "NORMAL" | "HARD";
const INTENSITIES: Intensity[] = ["EASY", "NORMAL", "HARD"];

/** What a plan item hands to the sheet when "Gedaan" opens it (ADR 0033 section 5.5): only what the item has, nothing made up. */
export interface WorkoutPrefill {
  date: string;
  kind: PlannedKind;
  title: string | null;
  minutes: number;
  intensity: string;
  /** The Week item this entry is made from: the server sets it DONE in the same transaction. */
  planItem: number;
}

const draftOf = (today: string, edit: ManualWorkout | undefined, prefill: WorkoutPrefill | undefined): WorkoutDraft => {
  if (edit) {
    return {
      date: edit.date,
      kind: edit.kind,
      minutes: String(edit.minutes),
      intensity: edit.intensity,
      distance: edit.distanceKm === null ? "" : String(edit.distanceKm).replace(".", ","),
      title: edit.title ?? "",
    };
  }
  if (prefill) {
    return {
      date: prefill.date,
      kind: prefill.kind,
      minutes: String(prefill.minutes),
      intensity: INTENSITIES.find((i) => i === prefill.intensity) ?? null,
      distance: "",
      title: prefill.title ?? "",
    };
  }
  return { date: today, kind: null, minutes: "", intensity: null, distance: "", title: "" };
};

/** D92: the title holds at most 60 characters; the counter shows from 50 (the app's `fieldCounter`). */
const TITLE_MAX = 60;
const COUNTER_FROM = 50;

const FIELD_ID: Record<WorkoutField, string> = {
  kind: "ng-w-kind-h",
  date: "ng-w-date",
  minutes: "ng-w-min",
  intensity: "ng-w-feel",
  distanceKm: "ng-w-km",
  title: "ng-w-title",
  planItem: "ng-w-title",
};

/**
 * D92 "Training invoeren / aanpassen": a bottom sheet on a phone, a centred panel wide (the shell of the Week move list).
 * Soort, Datum, Minuten, Hoe zwaar was het?, Afstand (only for run, ride, walk and swim), Naam; errors are words under their
 * field (E10). From "Gedaan" the sheet is prefilled and offers "Alleen afvinken" (the existing PATCH). Editing ends with
 * a set-apart "Verwijderen" (inline confirm). 409 GARMIN_CONNECTED closes it and the caller shows `fn.error.GARMIN_CONNECTED`
 * and re-reads the mode (E30); 404 MANUAL_WORKOUT_NOT_FOUND closes it and the caller says so over the list and reloads (B11).
 */
export function WorkoutSheet({
  edit,
  prefill,
  onSaved,
  onDeleted,
  onJustDone,
  onConnected,
  onGone,
  onClose,
}: {
  edit?: ManualWorkout;
  prefill?: WorkoutPrefill;
  /** The saved workout (from a plan item the item is DONE now: the caller re-reads the week). */
  onSaved: (w: ManualWorkout) => void;
  onDeleted?: (id: number) => void;
  /** "Alleen afvinken": only from "Gedaan". */
  onJustDone?: () => void;
  onConnected?: () => void;
  /** The edited workout is gone (404): the sheet closes; the caller says so over the list and reloads it. */
  onGone?: () => void;
  onClose: () => void;
}) {
  const { n, w, x } = useNog();
  const [today] = useState(() => localToday());
  const [draft, setDraft] = useState<WorkoutDraft>(() => draftOf(today, edit, prefill));
  const [errors, setErrors] = useState<Partial<Record<WorkoutField, string>>>({});
  const [general, setGeneral] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [confirming, setConfirming] = useState(false);
  const panel = useRef<HTMLDivElement>(null);

  useEffect(() => {
    const from = document.activeElement instanceof HTMLElement ? document.activeElement : null;
    panel.current?.querySelector<HTMLElement>("select, input, button")?.focus();
    const overflow = document.body.style.overflow;
    document.body.style.overflow = "hidden";
    return () => {
      document.body.style.overflow = overflow;
      if (from?.isConnected) from.focus();
    };
  }, []);

  const set = <K extends keyof WorkoutDraft>(key: K, value: WorkoutDraft[K]) => {
    // D92 (O3 fix W8): a kind without distance hides the field AND clears it, so a hidden value is never saved
    setDraft((d) => ({ ...d, [key]: value, ...(key === "kind" && !(value !== null && DISTANCE_KINDS.includes(value as string)) ? { distance: "" } : {}) }));
    const field: WorkoutField = key === "distance" ? "distanceKm" : (key as WorkoutField);
    setErrors((e) => {
      const rest = { ...e };
      delete rest[field];
      return rest;
    });
  };

  const withDistance = draft.kind !== null && DISTANCE_KINDS.includes(draft.kind);

  function focusField(field: WorkoutField) {
    const track = field === "intensity" || field === "kind";
    panel.current?.querySelector<HTMLElement>(track ? `[data-field="${field}"] button` : `#${FIELD_ID[field]}`)?.focus();
  }

  async function save() {
    setGeneral(null);
    const problems = workoutProblems(draft, today);
    const keys = Object.keys(problems) as WorkoutField[];
    if (keys.length > 0) {
      setErrors(Object.fromEntries(keys.map((k) => [k, workoutErrorWord(n, k) ?? ""])));
      focusField(keys[0]);
      return;
    }
    setErrors({});
    setBusy(true);
    try {
      const saved = edit ? await putManualWorkout(edit.id, workoutInput(draft)) : await postManualWorkout(workoutInput(draft, prefill?.planItem));
      onSaved(saved);
    } catch (e) {
      if (isGarminConnected(e)) {
        onConnected?.();
        onClose();
        return;
      }
      if (isManualWorkoutGone(e)) {
        // D92 :1423 (O3 fix B11): the sheet closes; the result line is over the list, which reloads
        if (onGone) onGone();
        else setGeneral(n("nog.workout.error.MANUAL_WORKOUT_NOT_FOUND"));
        return;
      }
      const field = e instanceof ApiError && e.status === 400 ? (e.field as WorkoutField | null) : null;
      const word = field ? workoutErrorWord(n, field) : null;
      if (field === "planItem" && word) {
        // E10 (O3 fix W10): the plan item is no field of this form; its word is the form's general line, not under Naam
        setGeneral(word);
      } else if (field && word) {
        setErrors({ [field]: word });
        focusField(field);
      } else setGeneral(w("action.notSaved"));
    } finally {
      setBusy(false);
    }
  }

  async function remove() {
    if (!edit) return;
    setBusy(true);
    setGeneral(null);
    try {
      await deleteManualWorkout(edit.id);
      onDeleted?.(edit.id);
    } catch (e) {
      if (isManualWorkoutGone(e) && onGone) {
        onGone();
        return;
      }
      setGeneral(isManualWorkoutGone(e) ? n("nog.workout.error.MANUAL_WORKOUT_NOT_FOUND") : w("action.notSaved"));
      setConfirming(false);
    } finally {
      setBusy(false);
    }
  }

  function onKeyDown(e: KeyboardEvent<HTMLDivElement>) {
    if (e.key === "Escape") {
      e.stopPropagation();
      onClose();
      return;
    }
    if (e.key !== "Tab") return;
    const items = Array.from(panel.current?.querySelectorAll<HTMLElement>("button:not(:disabled), input:not(:disabled), select:not(:disabled)") ?? []).filter((el) => el.tabIndex >= 0);
    if (items.length === 0) return;
    const first = items[0];
    const last = items[items.length - 1];
    const active = document.activeElement;
    if (e.shiftKey && (active === first || active === panel.current)) {
      e.preventDefault();
      last.focus();
    } else if (!e.shiftKey && active === last) {
      e.preventDefault();
      first.focus();
    }
  }

  const err = (field: WorkoutField) => errors[field] ?? null;
  const invalid = (field: WorkoutField) => (errors[field] ? { "aria-invalid": true as const, "aria-describedby": `${FIELD_ID[field]}-err` } : {});

  return createPortal(
    <div className="wk-scrim" onClick={onClose} role="presentation">
      <div ref={panel} className="wk-sheet ng-sheet" role="dialog" aria-modal="true" aria-labelledby="ng-w-h" tabIndex={-1} onKeyDown={onKeyDown} onClick={(e) => e.stopPropagation()}>
        <h2 id="ng-w-h" className="wk-sheet-title">
          {edit ? n("nog.workout.edit") : n("nog.workout.add")}
        </h2>
        <form
          className="ng-form ng-form-sheet"
          noValidate
          onSubmit={(e) => {
            e.preventDefault();
            void save();
          }}
        >
          {/* D92 / E34 (O3 fix B9): a D72 answer track of the nine kinds, nothing chosen (prefilled only from a plan item);
              3 + 3 + 3, one per row when the track is narrower than 20 rem (nogarmin.css) */}
          <div className="fa-field" data-field="kind">
            <p className="ng-label" id="ng-w-kind-h">
              {n("nog.workout.kind")}
            </p>
            <Track<PlannedKind>
              className="ng-track-grid"
              label={n("nog.workout.kind")}
              options={MANUAL_KINDS.map((k) => ({ value: k, label: w(`kind.${k}`) }))}
              value={draft.kind}
              onSelect={(v) => set("kind", v)}
            />
            {err("kind") && (
              <p className="fa-err" id="ng-w-kind-h-err">
                {err("kind")}
              </p>
            )}
          </div>
          <div className="ng-row2">
            <Field id="ng-w-date" label={n("nog.workout.date")} error={err("date")}>
              <input id="ng-w-date" type="date" min={addDays(today, -ENTRY_DAYS_BACK)} max={today} value={draft.date} {...invalid("date")} onChange={(e) => set("date", e.target.value)} />
            </Field>
            <Field id="ng-w-min" label={n("nog.workout.minutes")} error={err("minutes")}>
              <input id="ng-w-min" inputMode="numeric" autoComplete="off" value={draft.minutes} {...invalid("minutes")} onChange={(e) => set("minutes", e.target.value)} />
            </Field>
          </div>
          <div className="fa-field" data-field="intensity">
            <p className="ng-label" id="ng-w-feel">
              {n("nog.workout.feel")}
            </p>
            <Track className="ng-track-row" label={n("nog.workout.feel")} options={INTENSITIES.map((i) => ({ value: i, label: w(`intensity.${i}`) }))} value={draft.intensity} onSelect={(v) => set("intensity", v)} />
            {err("intensity") && (
              <p className="fa-err" id="ng-w-feel-err">
                {err("intensity")}
              </p>
            )}
          </div>
          {withDistance && (
            <Field id="ng-w-km" label={n("nog.workout.distance")} error={err("distanceKm")}>
              <input id="ng-w-km" inputMode="decimal" autoComplete="off" value={draft.distance} {...invalid("distanceKm")} onChange={(e) => set("distance", e.target.value)} />
            </Field>
          )}
          <Field id="ng-w-title" label={n("nog.workout.title")} error={err("title")}>
            <input id="ng-w-title" autoComplete="off" value={draft.title} {...invalid("title")} onChange={(e) => set("title", e.target.value)} />
            {[...draft.title].length >= COUNTER_FROM && (
              <p className="fa-count" aria-live="polite">
                {`${[...draft.title].length} / ${TITLE_MAX}`}
              </p>
            )}
          </Field>
          {general && (
            <p className="fa-err" role="alert">
              {general}
            </p>
          )}
          <div className="ng-commit">
            <button type="button" className="wk-textbtn" onClick={onClose}>
              {x.cancel}
            </button>
            <button type="submit" className="wk-primary" disabled={busy}>
              {n("nog.workout.save")}
            </button>
          </div>
          {onJustDone && (
            <button type="button" className="wk-textbtn ng-just" disabled={busy} onClick={onJustDone}>
              {n("nog.workout.justDone")}
            </button>
          )}
          {edit &&
            (confirming ? (
              <div className="ng-confirm-row" role="group" aria-label={n("nog.workout.deleteConfirm")}>
                <p>{n("nog.workout.deleteConfirm")}</p>
                <span className="ng-confirm">
                  <button type="button" className="wk-textbtn" disabled={busy} onClick={() => setConfirming(false)}>
                    {x.cancel}
                  </button>
                  <button type="button" className="wk-outline" disabled={busy} onClick={() => void remove()}>
                    {n("nog.workout.delete")}
                  </button>
                </span>
              </div>
            ) : (
              <button type="button" className="wk-textbtn wk-del ng-del-sheet" onClick={() => setConfirming(true)}>
                {n("nog.workout.delete")}
              </button>
            ))}
        </form>
      </div>
    </div>,
    document.body,
  );
}
