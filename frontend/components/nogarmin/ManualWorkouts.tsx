"use client";

import { useState } from "react";
import { Chevron } from "@/components/ui/Chevron";
import { deleteManualWorkout, getManualWorkouts, type GarminMode, type ManualWorkout } from "@/lib/api";
import { nb } from "@/lib/food";
import { formatHoursMinutes, formatNumber } from "@/lib/format";
import { dayLabel, isManualWorkoutGone } from "@/lib/nogarmin";
import { useT } from "@/components/i18n/LangProvider";
import { useNog } from "./useNog";
import { WorkoutSheet } from "./WorkoutSheet";
import "./nogarmin.css";

/** "5,2 km" (one unbreakable run), or null without a distance (never a made-up value). */
const distanceOf = (m: ManualWorkout): string | null => (m.distanceKm === null ? null : `${formatNumber(m.distanceKm, 1)}\xA0km`);

/**
 * "di 1 dec · 0:45 · Gewoon": date, duration, how hard. `withDistance` (the inline delete confirm, which has no columns)
 * adds " · 5,2 km" when there is one; a list row shows it in the Afstand column (O3 fix 2 W5).
 */
function rowLine(w: ReturnType<typeof useNog>["w"], m: ManualWorkout, withDistance = false): string {
  const parts = [dayLabel(m.date), formatHoursMinutes(m.minutes * 60), w(`intensity.${m.intensity}`)];
  const km = distanceOf(m);
  if (withDistance && km !== null) parts.push(km);
  return parts.join(nb(" · ")); // the dot stays with the part before it: no line starts with it
}

/** Newest day first; within a day the last entered first. */
export const newestFirst = (items: ManualWorkout[]): ManualWorkout[] => [...items].sort((a, b) => (a.date === b.date ? b.id - a.id : a.date < b.date ? 1 : -1));

/** E41: the newest 20, then "Toon alle {n}" reveals the rest of what was fetched (at most 200; no extra request). */
export const MANUAL_SHOWN = 20;

/**
 * ADR 0033 section 5.5 / D92: the group "Zelf ingevoerd" in Verloop > Trainingen: the person's own workouts newest first.
 * While the mode is not CONNECTED: "Training invoeren" as a capsule under the header and a row opens the edit sheet. With a
 * connected Garmin the group is only drawn when there is something in it, without the add button, and each row has no
 * chevron and a Plain "Verwijderen" with an inline confirm (editing is closed, deleting is not; O3 fix W3). `items` null =
 * not read (yet) or the read failed: nothing is drawn. `garminNone`: the Garmin list has no rows at all (E39: only then
 * does an empty group say `nog.workout.empty`).
 */
export function ManualWorkouts({
  items,
  mode,
  garminNone,
  onItems,
  onConnected,
}: {
  items: ManualWorkout[] | null;
  mode: GarminMode | null;
  garminNone: boolean;
  onItems: (next: ManualWorkout[]) => void;
  onConnected: () => void;
}) {
  const { n, w, x } = useNog();
  const { workouts: wt } = useT();
  const [sheet, setSheet] = useState<{ edit?: ManualWorkout } | null>(null);
  const [all, setAll] = useState(false);
  const [gone, setGone] = useState(false);
  const [confirming, setConfirming] = useState<number | null>(null);
  const [busy, setBusy] = useState(false);
  const [failed, setFailed] = useState(false);
  const canEnter = mode !== null && mode !== "CONNECTED";
  if (items === null || (!canEnter && items.length === 0)) return null;
  const sorted = newestFirst(items);
  const rows = all ? sorted : sorted.slice(0, MANUAL_SHOWN);
  const change = (next: ManualWorkout[]) => {
    onItems(next);
    setSheet(null);
  };
  // B11 (D92 :1423): the edited workout is gone: the sheet closes, the line is over the list, the list reloads
  const reload = () => {
    setSheet(null);
    setGone(true);
    void getManualWorkouts().then((r) => onItems(r.workouts), () => undefined);
  };

  async function remove(id: number) {
    setBusy(true);
    setFailed(false);
    try {
      await deleteManualWorkout(id);
      setConfirming(null);
      onItems(sorted.filter((m) => m.id !== id));
    } catch (e) {
      if (isManualWorkoutGone(e)) {
        setConfirming(null);
        reload();
      } else setFailed(true);
    } finally {
      setBusy(false);
    }
  }

  return (
    <section className="ng-own ng-manual" aria-labelledby="ng-manual-h">
      <h2 id="ng-manual-h" className="ng-title">
        {n("nog.workout.manual")}
      </h2>
      {/* D92 (O3 fix W9): a Secondary capsule under the header, full width on a phone, its own width from 700 */}
      {canEnter && (
        <button type="button" className="wk-outline ng-add" aria-haspopup="dialog" onClick={() => setSheet({})}>
          {n("nog.workout.add")}
        </button>
      )}
      {gone && (
        <p className="ng-result" role="status">
          {n("nog.workout.error.MANUAL_WORKOUT_NOT_FOUND")}
        </p>
      )}
      {sorted.length === 0 ? (
        garminNone && <p className="ng-empty">{n("nog.workout.empty")}</p>
      ) : (
        // O3 fix 2 W5: a table of shared columns (subgrid): Training | Afstand | the chevron or Verwijderen, under a head row
        <div className="ng-wtable">
        <div className="ng-whead" aria-hidden="true">
          <span>{wt.list.headWorkout}</span>
          <span>{wt.list.headDistance}</span>
          <span />
        </div>
        <ul className="ng-list">
          {rows.map((m) => {
            const name = m.title ?? w(`kind.${m.kind}`);
            const km = distanceOf(m);
            const distance = (
              <span className="ng-dist">
                {km}
                {km === null && <span className="ui-sr">{wt.list.noDistance}</span>}
              </span>
            );
            if (canEnter) {
              return (
                <li key={m.id}>
                  <button type="button" className="ng-rowbtn" aria-haspopup="dialog" onClick={() => setSheet({ edit: m })}>
                    <span className="ng-rowtxt">
                      <b>{name}</b>
                      <span className="ui-sub">{rowLine(w, m)}</span>
                    </span>
                    {distance}
                    <Chevron />
                  </button>
                </li>
              );
            }
            if (confirming === m.id) {
              return (
                <li key={m.id} className="ng-item ng-item-confirm">
                  <div className="ng-confirm-row" role="group" aria-labelledby={`ng-mdel-${m.id}`} aria-describedby={`ng-mdel-${m.id}-m`}>
                    <p id={`ng-mdel-${m.id}`}>{n("nog.workout.deleteConfirm")}</p>
                    <p id={`ng-mdel-${m.id}-m`} className="ng-when">{`${name} · ${rowLine(w, m, true)}`}</p>
                    <span className="ng-confirm">
                      <button type="button" className="wk-textbtn" disabled={busy} onClick={() => setConfirming(null)} autoFocus>
                        {x.cancel}
                      </button>
                      <button type="button" className="wk-outline" disabled={busy} onClick={() => void remove(m.id)}>
                        {n("nog.workout.delete")}
                      </button>
                    </span>
                  </div>
                </li>
              );
            }
            return (
              <li key={m.id} className="ng-item">
                <span className="ng-rowtxt">
                  <b>{name}</b>
                  <span className="ui-sub">{rowLine(w, m)}</span>
                </span>
                {distance}
                <button type="button" className="wk-textbtn wk-del ng-del" aria-label={`${n("nog.workout.delete")}: ${name}, ${dayLabel(m.date)}`} onClick={() => setConfirming(m.id)}>
                  {n("nog.workout.delete")}
                </button>
              </li>
            );
          })}
        </ul>
        </div>
      )}
      {sorted.length > MANUAL_SHOWN && !all && (
        <button type="button" className="wk-textbtn ng-more" onClick={() => setAll(true)}>
          {n("nog.workout.showAll", { n: sorted.length })}
        </button>
      )}
      {failed && (
        <p className="fa-err" role="alert">
          {w("action.notSaved")}
        </p>
      )}
      {sheet && (
        <WorkoutSheet
          edit={sheet.edit}
          onSaved={(saved) => {
            setGone(false);
            change([...sorted.filter((m) => m.id !== saved.id), saved]);
          }}
          onDeleted={(id) => change(sorted.filter((m) => m.id !== id))}
          onConnected={onConnected}
          onGone={reload}
          onClose={() => setSheet(null)}
        />
      )}
    </section>
  );
}
