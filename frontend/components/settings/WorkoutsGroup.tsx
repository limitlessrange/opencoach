"use client";

import Link from "next/link";
import { useEffect, useState } from "react";
import { announceRefresh, onRefresh } from "@/lib/refresh";
import { useT } from "@/components/i18n/LangProvider";
import { useB } from "@/components/workouts/useB";
import { useQuiet } from "@/components/week/useQuiet";
import { ApiError, closeFocus, deleteWorkoutTemplate, INVALID_WORKOUT, getFocus, getWorkoutTemplate, getWorkoutTemplates, patchWorkoutTemplate, type CoachFocus, type WorkoutStep, type WorkoutTemplate } from "@/lib/api";
import { doseText, moved, stepOut, workoutHref } from "@/lib/builder";
import { nb } from "@/lib/food";
import { shortDay } from "@/lib/planWeek";
import "@/components/workouts/builder.css";

/** A secondary group's failed read: a quiet line with the shared "Probeer opnieuw" (B18). */
function QuietLoadError({ message, onRetry }: { message: string; onRetry: () => void }) {
  const { home } = useT();
  return (
    <p className="cs-hint">
      {message}{" "}
      <button type="button" className="wk-textbtn" onClick={onRetry}>
        {home.retry}
      </button>
    </p>
  );
}

type Dose ="reps" | "holdSeconds" | "durationSeconds";
const doseKey = (s: WorkoutStep): Dose => (s.reps !== null ? "reps" : s.holdSeconds !== null ? "holdSeconds" : "durationSeconds");
const RANGE: Record<Dose, [number, number]> = { reps: [1, 100], holdSeconds: [5, 600], durationSeconds: [10, 3600] };
const inRange = (n: number, [lo, hi]: [number, number]) => Number.isInteger(n) && n >= lo && n <= hi;

/** One workout opened for change (ADR 0026 section 4): rename, a step's dose, remove a step, reorder, or remove the workout. Adding steps goes through the coach (documented limit). */
function WorkoutEditor({ workout, onSaved, onRemoved, onCancel }: { workout: WorkoutTemplate; onSaved: (w: WorkoutTemplate) => void; onRemoved: () => void; onCancel: () => void }) {
  const { b, w, x } = useB();
  const [name, setName] = useState(workout.name);
  const [steps, setSteps] = useState<WorkoutStep[]>(workout.steps);
  const [busy, setBusy] = useState(false);
  /** The save error line: "Niet opgeslagen." plus the offending field of a 400 INVALID_WORKOUT (B1). */
  const [failed, setFailed] = useState<string | null>(null);
  const valid = name.trim().length >= 1 && name.trim().length <= 80 && steps.length >= 1 && steps.every((s) => inRange(s.sets, [1, 10]) && inRange(s[doseKey(s)] ?? NaN, RANGE[doseKey(s)]));
  const setStep = (i: number, patch: Partial<WorkoutStep>) => setSteps((cur) => cur.map((s, j) => (j === i ? { ...s, ...patch } : s)));

  async function run(action: () => Promise<void>) {
    setBusy(true);
    setFailed(null);
    try {
      await action();
    } catch (e) {
      // an open spot (field steps[i].exerciseId, B1) names the part when the step carries it (B13); never a raw field path
      const spot = e instanceof ApiError && e.code === INVALID_WORKOUT ? /^steps\[(\d+)\]\.exerciseId$/.exec(e.field ?? "") : null;
      const part = spot ? steps[Number(spot[1])]?.loadsSpot : null;
      setFailed(part ? b("workout.loadsSpot", { part }) : w("action.notSaved"));
      setBusy(false);
    }
  }

  return (
    <form
      className="cs-sub wb-edit"
      aria-label={b("workout.edit")}
      onSubmit={(e) => {
        e.preventDefault();
        if (!valid) return;
        void run(async () => onSaved(await patchWorkoutTemplate(workout.id, { name: name.trim(), steps: steps.map(stepOut) })));
      }}
    >
      <div className="cs-field">
        <label htmlFor={`wb-name-${workout.id}`}>{b("workout.rename")}</label>
        <input id={`wb-name-${workout.id}`} value={name} maxLength={80} onChange={(e) => setName(e.target.value)} />
      </div>
      <ol className="wb-steps">
        {steps.map((s, i) => {
          const key = doseKey(s);
          return (
            <li key={`${s.exerciseId ?? "own"}-${i}`} className="wb-editstep">
              <b>
                {nb(`${s.name} · ${doseText(b, s)}`)}
              </b>
              <div className="wb-dosein">
                <input
                  inputMode="numeric"
                  aria-label={`${s.name}: ${b("workout.sets")}`}
                  value={String(s.sets)}
                  onChange={(e) => setStep(i, { sets: Number(e.target.value) })}
                />
                <span aria-hidden="true">×</span>
                <input
                  inputMode="numeric"
                  aria-label={`${s.name}: ${key === "reps" ? b("workout.reps") : b("workout.seconds")}`}
                  value={String(s[key] ?? "")}
                  onChange={(e) => setStep(i, { [key]: Number(e.target.value) })}
                />
                {key !== "reps" && <span aria-hidden="true">s</span>}
              </div>
              <div className="wb-btns">
                <button type="button" className="ui-btn2" disabled={i === 0} aria-label={`${b("workout.reorder")}: ${s.name} ↑`} onClick={() => setSteps(moved(steps, i, -1))}>
                  ↑
                </button>
                <button type="button" className="ui-btn2" disabled={i === steps.length - 1} aria-label={`${b("workout.reorder")}: ${s.name} ↓`} onClick={() => setSteps(moved(steps, i, 1))}>
                  ↓
                </button>
                <button type="button" className="wk-textbtn wk-del" disabled={steps.length <= 1} aria-label={`${b("workout.removeStep")}: ${s.name}`} onClick={() => setSteps(steps.filter((_, j) => j !== i))}>
                  {b("workout.removeStep")}
                </button>
              </div>
            </li>
          );
        })}
      </ol>
      {failed && (
        <p className="cs-err" role="alert">
          {failed}
        </p>
      )}
      <div className="cs-row">
        <button type="button" className="ui-btn2" disabled={busy} onClick={onCancel}>
          {x.cancel}
        </button>
        <button type="submit" className="wk-primary" disabled={busy || !valid}>
          {x.save}
        </button>
      </div>
      <button type="button" className="wk-textbtn wk-del wk-flush" disabled={busy} onClick={() => void run(async () => { await deleteWorkoutTemplate(workout.id); onRemoved(); announceRefresh(["profile"]); })}>
        {b("workout.remove")}
      </button>
      <p className="cs-hint">{b("workout.removeNote")}</p>
    </form>
  );
}

/** Settings > Coach > Workouts: the person's own workouts (open = the workout page), with the editor behind a verb. */
export function WorkoutsGroup() {
  const { b, w } = useB();
  const read = useQuiet("coach-workouts", getWorkoutTemplates, "workouts");
  const [local, setLocal] = useState<WorkoutTemplate[] | null>(null);
  const [openId, setOpenId] = useState<number | null>(null);
  // ADR 0026 B2: a coach card changed the workouts: the quiet re-read wins over what this group edited locally
  useEffect(
    () =>
      onRefresh("workouts", () => {
        setLocal(null);
        setOpenId(null);
      }),
    [],
  );
  const [opening, setOpening] = useState<WorkoutTemplate | null>(null);
  const [loadFailed, setLoadFailed] = useState(false);
  const list = local ?? (read.state === "ready" ? read.data.workouts : null);

  async function open(id: number) {
    setLoadFailed(false);
    try {
      // the list may not carry the enriched steps; the editor works on the stored ones
      setOpening(await getWorkoutTemplate(id));
      setOpenId(id);
    } catch {
      setLoadFailed(true);
    }
  }

  return (
    <section className="cs-group" aria-labelledby="cs-workouts-h">
      <h2 id="cs-workouts-h">{b("workout.list")}</h2>
      {/* a secondary group: its failed read is a quiet line, not an alert over the page's own */}
      {read.state === "failed" && <QuietLoadError message={w("settings.loadError")} onRetry={read.retry} />}
      {list !== null && list.length === 0 && <p className="cs-hint">{b("workout.empty")}</p>}
      {list !== null && list.length > 0 && (
        <ul className="wb-list">
          {list.map((x) => (
            <li key={x.id}>
              {openId === x.id && opening ? (
                <WorkoutEditor
                  workout={opening}
                  onCancel={() => setOpenId(null)}
                  onSaved={(saved) => {
                    setLocal(list.map((o) => (o.id === saved.id ? saved : o)));
                    setOpenId(null);
                  }}
                  onRemoved={() => {
                    setLocal(list.filter((o) => o.id !== x.id));
                    setOpenId(null);
                  }}
                />
              ) : (
                <div className="wb-rowhead">
                  <Link href={workoutHref(x.id)}>{x.name}</Link>
                  <button type="button" className="wk-textbtn wk-flushr" aria-label={`${b("workout.edit")}: ${x.name}`} onClick={() => void open(x.id)}>
                    {b("workout.edit")}
                  </button>
                </div>
              )}
            </li>
          ))}
        </ul>
      )}
      {loadFailed && (
        <p className="cs-err" role="alert">
          {w("settings.loadError")}
        </p>
      )}
    </section>
  );
}

/** Settings > Coach > Focus: what the coach and the person agreed to work on (active, then done); close one. */
export function FocusGroup() {
  const { b, w } = useB();
  const read = useQuiet("coach-focus", getFocus, "focus");
  const [local, setLocal] = useState<CoachFocus[] | null>(null);
  useEffect(() => onRefresh("focus", () => setLocal(null)), []);
  const [failed, setFailed] = useState(false);
  const list = local ?? (read.state === "ready" ? read.data.focus : null);
  const active = (list ?? []).filter((f) => f.status === "ACTIVE");
  const closed = (list ?? []).filter((f) => f.status === "CLOSED");

  async function close(f: CoachFocus) {
    setFailed(false);
    try {
      const saved = await closeFocus(f.id);
      setLocal((list ?? []).map((o) => (o.id === saved.id ? saved : o)));
    } catch {
      setFailed(true);
    }
  }

  return (
    <section className="cs-group" aria-labelledby="cs-focus-h">
      <h2 id="cs-focus-h">{b("focus.title")}</h2>
      {read.state === "failed" && <QuietLoadError message={w("settings.loadError")} onRetry={read.retry} />}
      {list !== null && list.length === 0 && <p className="cs-hint">{b("focus.empty")}</p>}
      {active.length > 0 && (
        <>
          <p className="wb-sub">{b("focus.active")}</p>
          <ul className="wb-list">
            {active.map((f) => (
              <li key={f.id}>
                <div className="wb-rowhead">
                  <span>{f.topic}</span>
                  <button type="button" className="wk-textbtn wk-flushr" aria-label={`${b("focus.close")}: ${f.topic}`} onClick={() => void close(f)}>
                    {b("focus.close")}
                  </button>
                </div>
                <span className="wb-sub">{b("focus.review", { date: shortDay(f.reviewOn) })}</span>
              </li>
            ))}
          </ul>
        </>
      )}
      {closed.length > 0 && (
        <>
          <p className="wb-sub">{b("focus.closed")}</p>
          <ul className="wb-list">
            {closed.map((f) => (
              <li key={f.id}>
                <span>{f.topic}</span>
                {f.outcome && <span className="wb-sub">{f.outcome}</span>}
              </li>
            ))}
          </ul>
        </>
      )}
      {failed && (
        <p className="cs-err" role="alert">
          {w("action.notSaved")}
        </p>
      )}
    </section>
  );
}
