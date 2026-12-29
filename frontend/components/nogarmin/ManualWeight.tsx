"use client";

import { useRef, useState } from "react";
import { Field } from "@/components/food/FoodBits";
import { useF } from "@/components/food/useF";
import { useNog } from "./useNog";
import { ApiError, deleteManualWeight, getWeight, putManualWeight, type Weight, type WeightPoint } from "@/lib/api";
import { addDays, localToday } from "@/lib/dates";
import { formatNumber } from "@/lib/format";
import { dateInRange, dayLabel, ENTRY_DAYS_BACK, isGarminConnected, parseDecimal, weightErrorWord, weightValid } from "@/lib/nogarmin";
import { joinUnit } from "@/lib/planWords";
import "@/components/food/food.css";
import "./nogarmin.css";

/**
 * D92 "Gewicht, canEnter": an inline form under the readout: kg (decimal keyboard, empty, never prefilled) and the
 * date (today, today - 31 ... today), one Primary. Saved: a polite "Opgeslagen." line, the page's readout takes the
 * answer (the PUT returns the GET /api/weight body), the kg field clears and the date returns to today. Errors are
 * words under their field (E10); 409 GARMIN_CONNECTED re-reads the mode and the form gives way.
 */
export function WeightForm({ onData, onConnected }: { onData: (w: Weight) => void; onConnected: () => void }) {
  const { n, w } = useNog();
  const [today] = useState(() => localToday());
  const [kg, setKg] = useState("");
  const [date, setDate] = useState(today);
  const [errors, setErrors] = useState<{ kg?: string; date?: string; general?: string }>({});
  const [busy, setBusy] = useState(false);
  const [saved, setSaved] = useState(false);
  const kgRef = useRef<HTMLInputElement>(null);
  const dateRef = useRef<HTMLInputElement>(null);

  async function save() {
    setSaved(false);
    const value = parseDecimal(kg);
    const bad: { kg?: string; date?: string } = {};
    if (!weightValid(value)) bad.kg = n("nog.weight.error.kg");
    if (!dateInRange(date, today)) bad.date = n("nog.error.date");
    if (bad.kg || bad.date) {
      setErrors(bad);
      (bad.kg ? kgRef : dateRef).current?.focus();
      return;
    }
    setErrors({});
    setBusy(true);
    try {
      const weight = await putManualWeight(date, Math.round((value as number) * 10) / 10);
      onData(weight);
      setKg("");
      setDate(today);
      setSaved(true);
    } catch (e) {
      if (isGarminConnected(e)) return onConnected();
      const word = e instanceof ApiError && e.status === 400 ? weightErrorWord(n, e.field) : null;
      const field = e instanceof ApiError && e.field === "date" ? "date" : "kg";
      // O3 fix W7: an unmapped or network error says the plan words' "Niet opgeslagen.", never the server's message
      setErrors(word ? { [field]: word } : { general: w("action.notSaved") });
      if (word) (field === "date" ? dateRef : kgRef).current?.focus();
    } finally {
      setBusy(false);
    }
  }

  return (
    <form
      className="ng-form"
      aria-labelledby="ng-weight-h"
      noValidate
      onSubmit={(e) => {
        e.preventDefault();
        void save();
      }}
    >
      <h2 id="ng-weight-h" className="ng-title">
        {n("nog.weight.add")}
      </h2>
      <div className="ng-row2">
        <Field id="ng-kg" label={n("nog.weight.kg")} error={errors.kg ?? null}>
          <input
            id="ng-kg"
            ref={kgRef}
            inputMode="decimal"
            autoComplete="off"
            value={kg}
            aria-invalid={errors.kg ? true : undefined}
            aria-describedby={errors.kg ? "ng-kg-err" : undefined}
            onChange={(e) => setKg(e.target.value)}
          />
        </Field>
        <Field id="ng-date" label={n("nog.weight.date")} error={errors.date ?? null}>
          <input
            id="ng-date"
            ref={dateRef}
            type="date"
            min={addDays(today, -ENTRY_DAYS_BACK)}
            max={today}
            value={date}
            aria-invalid={errors.date ? true : undefined}
            aria-describedby={errors.date ? "ng-date-err" : undefined}
            onChange={(e) => setDate(e.target.value)}
          />
        </Field>
      </div>
      {errors.general && (
        <p className="fa-err" role="alert">
          {errors.general}
        </p>
      )}
      <div className="ng-commit">
        <button type="submit" className="wk-primary" disabled={busy}>
          {n("nog.weight.save")}
        </button>
      </div>
      <p className="ng-result" role="status">
        {saved ? n("nog.weight.saved") : ""}
      </p>
    </form>
  );
}

/** D92: the newest seven, then "Toon alle {n}" opens the rest in place. */
const SHOWN = 7;

/**
 * "Zelf ingevoerd" on Gewicht: the 90-day window's points with `source: MANUAL`, newest first, "di 1 dec · 81,4 kg" and a
 * Plain "Verwijderen" per row. Deleting confirms inline in that row (E33: "Dit weegmoment verwijderen?", the row's label,
 * Annuleren first, then the outline verb). Shown after
 * connecting a Garmin as well (the form is gone, the list is not). Nothing to list = nothing drawn.
 */
export function OwnWeights({ points, onData }: { points: WeightPoint[]; onData: (w: Weight) => void }) {
  const { n, w } = useNog();
  const { f } = useF();
  const manual = points.filter((p) => p.source === "MANUAL").sort((a, b) => (a.date < b.date ? 1 : -1));
  const [all, setAll] = useState(false);
  const [confirming, setConfirming] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [done, setDone] = useState(false);
  const [failed, setFailed] = useState(false);
  if (manual.length === 0 && !done) return null;
  const rows = all ? manual : manual.slice(0, SHOWN);

  async function remove(date: string) {
    setBusy(true);
    setFailed(false);
    try {
      await deleteManualWeight(date);
      onData(await getWeight());
      setConfirming(null);
      setDone(true);
    } catch {
      setFailed(true);
    } finally {
      setBusy(false);
    }
  }

  return (
    <section className="ng-own" aria-labelledby="ng-own-h">
      <h2 id="ng-own-h" className="ng-title">
        {n("nog.workout.manual")}
      </h2>
      <ul className="ng-list">
        {rows.map((p) => {
          const kgText = joinUnit(`${formatNumber(p.kg, 1)} kg`);
          // E33 (O3 fix B14): the confirm asks with its title, names the row as the list shows it, then Annuleren | Verwijderen
          if (confirming === p.date) {
            return (
              <li key={p.date} className="ng-item ng-item-confirm">
                <div className="ng-confirm-row" role="group" aria-labelledby={`ng-del-${p.date}`} aria-describedby={`ng-del-${p.date}-m`}>
                  <p id={`ng-del-${p.date}`}>{n("nog.weight.deleteConfirm")}</p>
                  <p id={`ng-del-${p.date}-m`} className="ng-when">{`${dayLabel(p.date)} · ${kgText}`}</p>
                  <span className="ng-confirm">
                    <button type="button" className="wk-textbtn" disabled={busy} onClick={() => setConfirming(null)} autoFocus>
                      {f("food.cancel")}
                    </button>
                    <button type="button" className="wk-outline" disabled={busy} onClick={() => void remove(p.date)}>
                      {n("nog.weight.delete")}
                    </button>
                  </span>
                </div>
              </li>
            );
          }
          return (
            <li key={p.date} className="ng-item">
              <span className="ng-when">
                <span>{dayLabel(p.date)}</span>
                <span aria-hidden="true"> · </span>
                <b className="num">{kgText}</b>
              </span>
              <button type="button" className="wk-textbtn wk-del ng-del" aria-label={`${n("nog.weight.delete")}: ${dayLabel(p.date)}`} onClick={() => { setDone(false); setConfirming(p.date); }}>
                {n("nog.weight.delete")}
              </button>
            </li>
          );
        })}
      </ul>
      {manual.length > SHOWN && !all && (
        <button type="button" className="wk-textbtn ng-more" onClick={() => setAll(true)}>
          {n("nog.weight.showAll", { n: manual.length })}
        </button>
      )}
      {failed && (
        <p className="fa-err" role="alert">
          {w("action.notSaved")}
        </p>
      )}
      <p className="ng-result" role="status">
        {done ? n("nog.weight.deleted") : ""}
      </p>
    </section>
  );
}
