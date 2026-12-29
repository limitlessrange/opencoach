"use client";

import { useRouter, useSearchParams } from "next/navigation";
import { useEffect, useRef, useState, type ReactNode, type RefObject } from "react";
import { OptIn } from "@/components/chat/OptIn";
import { onRefresh } from "@/lib/refresh";
import { rereadFunctions } from "@/lib/functions";
import { withoutFixedMeals } from "@/lib/fixedMeals";
import { DayGrid } from "./DayGrid";
import { FixedMealsGroup } from "./FixedMealsGroup";
import { FocusGroup, WorkoutsGroup } from "./WorkoutsGroup";
import { isLinked, ModelGroup, ModelUnlink } from "./ModelGroup";
import { SettingsLoadError, SettingsSkeleton } from "./SettingsSkeleton";
import { Segmented } from "@/components/ui/Segmented";
import { Track } from "@/components/ui/Track";
import { useQuiet } from "@/components/week/useQuiet";
import { useF } from "@/components/food/useF";
import { useW } from "@/components/week/useW";
import { useV } from "@/components/week/useV";
import { useFunctions } from "@/lib/functions";
import { hasWeighDays, sameDays, toggleDay, weighDaysOf, weighDaysText } from "@/lib/weigh";
import {
  ApiError,
  getCoachConnection,
  getCoachProfile,
  getIntegrations,
  getWeight,
  INVALID_PROFILE,
  putCoachProfile,
  WEEKDAYS,
  type CoachConnection,
  type CoachProfile,
  type FixedSession,
  type MealSlot,
  type PlannedKind,
  type PlanIntensity,
  type Weekday,
  type WeightDirection,
  type WeightPace,
} from "@/lib/api";
import { DASH, formatNumber } from "@/lib/format";
import { DEFAULT_PACE, directionOf, directionValue, goalReached, nb, paceText, PACES_BY_DIRECTION } from "@/lib/food";
import { fixedLine, maxSessionMinutes, MIN_SESSION_MINUTES, minutesOf, shortDay, stepSessionMinutes, weekdayLabel } from "@/lib/planWeek";
import { joinUnit } from "@/lib/planWords";
import { goalDiffersInGarmin } from "@/lib/weightGoal";
import "@/components/week/week.css";
import "./coach-settings.css";

const SLOTS: MealSlot[] = ["BREAKFAST", "LUNCH", "DINNER", "SNACK"];
const DIRECTIONS: readonly WeightDirection[] = ["LOSE", "HOLD", "GAIN"];
const KINDS: PlannedKind[] = ["STRENGTH", "RUN", "BASKETBALL", "YOGA", "CYCLING", "WALK", "MOBILITY", "SWIM", "OTHER"];
const TIME = /^([01]\d|2[0-3]):[0-5]\d$/;

interface Form {
  goalText: string;
  weightGoalKg: string;
  weightGoalDate: string;
  /** ADR 0022 section 5: kg per week as text ("0", "0.25", "0.5", "0.75"); the stored value, never a client pre-pick. */
  pace: string;
  /** ADR 0022 F23: the chosen direction, null = not chosen (no segment selected). */
  direction: WeightDirection | null;
  /** ADR 0022 F22: the carb guide switch, saved with Opslaan. */
  carbGuide: boolean;
  /** ADR 0022 F25: the planned weigh days (ISO weekdays), [] = no plan. */
  weighDays: number[];
  sessionsPerWeek: string;
  fixedSessions: FixedSession[];
  earliest: string;
  latestEnd: string;
  bufferMinutes: number;
  mealSlots: MealSlot[];
  dislikes: string;
  notes: string;
}

const toForm = (p: CoachProfile): Form => ({
  goalText: p.goalText ?? "",
  weightGoalKg: p.weightGoalKg === null ? "" : String(p.weightGoalKg).replace(".", ","),
  weightGoalDate: p.weightGoalDate ?? "",
  pace: String(p.weightPaceKgPerWeek),
  direction: directionOf(p),
  carbGuide: p.carbGuide === true,
  weighDays: weighDaysOf(p),
  sessionsPerWeek: p.sessionsPerWeek === null ? "" : String(p.sessionsPerWeek),
  fixedSessions: p.fixedSessions,
  earliest: p.earliest,
  latestEnd: p.latestEnd,
  bufferMinutes: p.bufferMinutes,
  mealSlots: p.mealSlots,
  dislikes: p.dislikes ?? "",
  notes: p.notes ?? "",
});

const parseKg = (s: string): number | null => (s.trim() === "" ? null : Number(s.replace(",", ".")));

/** Inline validation (one line under the field), checked before the PUT. */
function validate(f: Form, x: ReturnType<typeof useW>["x"]): Record<string, string> {
  const e: Record<string, string> = {};
  if (f.goalText.length > 500) e.goalText = x.val.text500;
  if (f.dislikes.length > 500) e.dislikes = x.val.text500;
  if (f.notes.length > 500) e.notes = x.val.text500;
  const kg = parseKg(f.weightGoalKg);
  if (kg !== null && (!Number.isFinite(kg) || kg < 30 || kg > 300)) e.weightGoalKg = x.val.weight;
  if (f.sessionsPerWeek.trim() !== "") {
    const n = Number(f.sessionsPerWeek);
    if (!Number.isInteger(n) || n < 1 || n > 14) e.sessionsPerWeek = x.val.sessions;
  }
  if (!TIME.test(f.earliest) || !TIME.test(f.latestEnd)) e.times = x.val.time;
  else if (minutesOf(f.earliest) >= minutesOf(f.latestEnd)) e.times = x.val.timeOrder;
  if (f.bufferMinutes < 0 || f.bufferMinutes > 120) e.buffer = x.val.buffer;
  return e;
}

function Field({ id, label, error, children }: { id: string; label: string; error?: string; children: ReactNode }) {
  return (
    <div className="cs-field">
      <label htmlFor={id}>{label}</label>
      {children}
      {error && (
        <p className="cs-err" id={`${id}-err`}>
          {error}
        </p>
      )}
    </div>
  );
}

function Stepper({ id, label, value, min, max, step = 1, stepBy, empty = false, onChange, error }: { id: string; label: string; value: string; min: number; max: number; step?: number; stepBy?: (n: number, direction: 1 | -1) => number; empty?: boolean; onChange: (v: string) => void; error?: string }) {
  const n = Number(value);
  const { x } = useW();
  const bump = (d: 1 | -1) => onChange(String(value.trim() === "" ? min : stepBy ? stepBy(n, d) : Math.min(max, Math.max(min, n + d * step))));
  return (
    <Field id={id} label={label} error={error}>
      <div className="cs-stepper">
        <button type="button" aria-label={`${label}: ${x.less}`} onClick={() => bump(-1)} disabled={!empty && n <= min}>
          −
        </button>
        <input id={id} inputMode="numeric" value={value} aria-invalid={error ? true : undefined} aria-describedby={error ? `${id}-err` : undefined} onChange={(e) => onChange(e.target.value)} />
        <button type="button" aria-label={`${label}: ${x.more}`} onClick={() => bump(1)} disabled={n >= max}>
          +
        </button>
      </div>
    </Field>
  );
}

function SessionForm({ onAdd, onCancel }: { onAdd: (s: FixedSession) => void; onCancel: () => void }) {
  const { w, x } = useW();
  const [s, setS] = useState<FixedSession>({ weekday: "MONDAY", start: "07:00", minutes: 45, kind: "STRENGTH", intensity: "NORMAL", title: "", workoutId: null });
  const [error, setError] = useState<string | null>(null);
  function add() {
    if (!TIME.test(s.start)) return setError(x.val.time);
    if (!Number.isInteger(s.minutes) || s.minutes < MIN_SESSION_MINUTES || s.minutes > maxSessionMinutes(s.kind)) {
      // F22.4: run, ride, swim and walk go to 300 minutes, so their message names that range.
      return setError(maxSessionMinutes(s.kind) > 120 ? x.val.minutesLong : x.val.minutes);
    }
    onAdd(s);
  }
  return (
    <div className="cs-sub" role="group" aria-label={w("profile.fixedAdd")}>
      <Field id="fs-day" label={w("profile.weekday")}>
        <select id="fs-day" value={s.weekday} onChange={(e) => setS({ ...s, weekday: e.target.value as Weekday })}>
          {WEEKDAYS.map((d) => (
            <option key={d} value={d}>
              {weekdayLabel(d, "long")}
            </option>
          ))}
        </select>
      </Field>
      <Field id="fs-start" label={w("profile.start")}>
        <input id="fs-start" type="time" value={s.start} onChange={(e) => setS({ ...s, start: e.target.value })} />
      </Field>
      <Stepper
        id="fs-min"
        label={w("profile.minutes")}
        value={String(s.minutes)}
        min={MIN_SESSION_MINUTES}
        max={maxSessionMinutes(s.kind)}
        stepBy={(n, d) => stepSessionMinutes(n, d, s.kind)}
        onChange={(v) => setS({ ...s, minutes: Number(v) })}
        error={error ?? undefined}
      />
      <Field id="fs-kind" label={w("profile.kind")}>
        <select id="fs-kind" value={s.kind} onChange={(e) => {
          // a kind with a lower maximum clamps the minutes (D76: swim 240 -> yoga 120)
          const kind = e.target.value as PlannedKind;
          setS({ ...s, kind, minutes: Math.min(s.minutes, maxSessionMinutes(kind)) });
        }}>
          {KINDS.map((k) => (
            <option key={k} value={k}>
              {w(`kind.${k}`)}
            </option>
          ))}
        </select>
      </Field>
      <div className="cs-field">
        <span className="cs-lab">{w("profile.intensity")}</span>
        <Track
          label={w("profile.intensity")}
          value={s.intensity}
          onSelect={(v) => setS({ ...s, intensity: v as PlanIntensity })}
          options={(["EASY", "NORMAL", "HARD"] as const).map((i) => ({ value: i, label: w(`intensity.${i}`) }))}
        />
      </div>
      <Field id="fs-title" label={w("profile.sessionTitle")}>
        <input id="fs-title" value={s.title} maxLength={60} onChange={(e) => setS({ ...s, title: e.target.value })} />
      </Field>
      <div className="cs-row">
        <button type="button" className="ui-btn2" onClick={onCancel}>
          {x.cancel}
        </button>
        <button type="button" className="wk-outline" onClick={add}>
          {w("profile.fixedAddShort")}
        </button>
      </div>
    </div>
  );
}

/** D80 section 2: seven independent toggles in an equal-width grid (4 + 3 below 38rem, one row of 7 from it, rows with the long names when very narrow); never a flowing row. */
function WeighDaysPicker({ days, onChange, fieldRef }: { days: number[]; onChange: (days: number[]) => void; fieldRef: RefObject<HTMLFieldSetElement | null> }) {
  const { v } = useV();
  return (
    <fieldset className="cs-field cs-weigh" ref={fieldRef} aria-describedby="cs-weigh-note">
      <legend>{v("profile.weighDays")}</legend>
      <DayGrid selected={days} onToggle={(d) => onChange(toggleDay(days, d))} name="weighDays" />
      <p className="cs-hint" id="cs-weigh-note">
        {v("profile.weighDays.note")}
      </p>
    </fieldset>
  );
}

function ProfileForm({ profile, goalGarmin, garminDiffers, avg7, focusPace, focusCarbs, focusWeigh, focusFixed, onSaved, onCancel }: { profile: CoachProfile; goalGarmin: number | null; garminDiffers: number | null; avg7: number | null; focusPace: boolean; focusCarbs: boolean; focusWeigh: boolean; focusFixed: boolean; onSaved: (p: CoachProfile) => void; onCancel: () => void }) {
  const { w, x } = useW();
  const { f: fw } = useF();
  const { flags } = useFunctions(); // E51: the rows of an off function are not drawn (their values are kept)
  const paceRef = useRef<HTMLDivElement>(null);
  const carbRef = useRef<HTMLInputElement>(null);
  const weighRef = useRef<HTMLFieldSetElement>(null);
  const fixedRef = useRef<HTMLDivElement>(null);
  // "Tempo aanpassen" on the Dagdoel page opens this form at the direction control (food.md 10): focus the stored choice
  useEffect(() => {
    // the direction control comes first: its stored choice, or its first option when nothing is chosen yet (F23)
    if (focusPace) (paceRef.current?.querySelector<HTMLInputElement>("input:checked") ?? paceRef.current?.querySelector<HTMLInputElement>("input"))?.focus();
    else if (focusCarbs) carbRef.current?.focus(); // the OFFER door on the Dagdoel page (D76)
    else if (focusWeigh) {
      // D80 section 1: the Weegdagen door (Gewicht, Meldingen) opens the form at the picker, scrolled and focused
      const field = weighRef.current;
      (field?.querySelector<HTMLInputElement>("input:checked") ?? field?.querySelector<HTMLInputElement>("input"))?.focus();
    } else if (focusFixed) {
      // ADR 0051 section 9.2: "Kies dagen" on Vandaag opens the form at "Vaste trainingen": its add button, or the first remove button of a full list
      const field = fixedRef.current;
      (field?.querySelector<HTMLButtonElement>(".cs-addverb") ?? field?.querySelector<HTMLButtonElement>("button"))?.focus({ preventScroll: true });
      field?.scrollIntoView?.({ block: "center" });
    }
  }, [focusPace, focusCarbs, focusWeigh, focusFixed]);
  const [f, setF] = useState<Form>(() => toForm(profile));
  const [errors, setErrors] = useState<Record<string, string>>({});
  const [adding, setAdding] = useState(false);
  const [busy, setBusy] = useState(false);
  const [saveError, setSaveError] = useState<"invalid" | "failed" | null>(null);
  const set = <K extends keyof Form>(k: K, v: Form[K]) => setF((cur) => ({ ...cur, [k]: v }));

  async function save() {
    const found = validate(f, x);
    setErrors(found);
    if (Object.keys(found).length > 0) return;
    setBusy(true);
    setSaveError(null);
    try {
      const saved = await putCoachProfile({
        ...withoutFixedMeals(profile), // `enabled` and `language` stay as saved: the toggle commits on its own; F15.9: no `fixedMeals` (absent keeps the list)
        goalText: f.goalText.trim(),
        // E51: the fields of an off function are not on the form: their stored values go back unchanged (the spread above)
        ...(flags.weight ? { weightGoalKg: parseKg(f.weightGoalKg), weightGoalDate: f.weightGoalDate || null } : {}),
        weightPaceKgPerWeek: Number(f.pace) as WeightPace, // follows a direction change, else the stored pace
        ...(profile.weightDirection === undefined ? {} : { weightDirection: f.direction }), // an older server has no such field; null = not chosen
        ...(profile.carbGuide === undefined || !flags.food ? {} : { carbGuide: f.carbGuide }), // an older server has no such field
        // ADR 0031 A7.6: absent keeps the stored days, so send them only when changed (an older server has no such field)
        ...(flags.weight && hasWeighDays(profile) && !sameDays(f.weighDays, weighDaysOf(profile)) ? { weighDays: f.weighDays } : {}),
        ...(flags.week
          ? {
              sessionsPerWeek: f.sessionsPerWeek.trim() === "" ? null : Number(f.sessionsPerWeek),
              fixedSessions: f.fixedSessions,
              earliest: f.earliest,
              latestEnd: f.latestEnd,
              bufferMinutes: f.bufferMinutes,
            }
          : {}),
        ...(flags.food ? { mealSlots: f.mealSlots, dislikes: f.dislikes.trim() } : {}),
        notes: f.notes.trim(),
      });
      onSaved(saved);
    } catch (e) {
      setSaveError(e instanceof ApiError && e.code === INVALID_PROFILE ? "invalid" : "failed");
    } finally {
      setBusy(false);
    }
  }

  const area = (id: string, key: "goalText" | "dislikes" | "notes", label: string, hint?: string) => (
    <Field id={id} label={label} error={errors[key]}>
      <textarea
        id={id}
        rows={2}
        value={f[key]}
        aria-invalid={errors[key] ? true : undefined}
        aria-describedby={[hint ? `${id}-hint` : null, errors[key] ? `${id}-err` : null].filter(Boolean).join(" ") || undefined}
        onChange={(e) => set(key, e.target.value)}
      />
      {hint && (
        <p className="cs-hint" id={`${id}-hint`}>
          {hint}
        </p>
      )}
    </Field>
  );

  return (
    <form
      className="cs-form"
      aria-label={w("profile.title")}
      onSubmit={(e) => {
        e.preventDefault();
        void save();
      }}
    >
      {area("cs-goal", "goalText", w("profile.goal"))}
      {flags.weight && (
        <>
          <Field id="cs-kg" label={w("profile.weightGoal")} error={errors.weightGoalKg}>
            <div className="cs-unit">
              <input id="cs-kg" inputMode="decimal" value={f.weightGoalKg} onChange={(e) => set("weightGoalKg", e.target.value)} aria-invalid={errors.weightGoalKg ? true : undefined} aria-describedby={errors.weightGoalKg ? "cs-kg-err" : goalGarmin !== null || garminDiffers !== null ? "cs-kg-note" : undefined} />
              <span aria-hidden="true">{x.kgUnit}</span>
            </div>
            {goalGarmin !== null && (
              <p className="cs-hint" id="cs-kg-note">
                {joinUnit(w("profile.weightGoalGarmin", { kg: formatNumber(goalGarmin, 1) }))}
              </p>
            )}
            {garminDiffers !== null && (
              <p className="cs-hint" id="cs-kg-note">
                {joinUnit(w("profile.weightGoalGarminDiffers", { kg: formatNumber(garminDiffers, 1) }))}
              </p>
            )}
          </Field>
          <Field id="cs-kgdate" label={w("profile.weightGoalDate")}>
            <input id="cs-kgdate" type="date" value={f.weightGoalDate} onChange={(e) => set("weightGoalDate", e.target.value)} />
          </Field>
        </>
      )}
      {(flags.food || flags.weight) && (
      <div className="cs-field cs-pace" ref={paceRef}>
        <Segmented
          legend={fw("profile.pace")}
          name="cs-direction"
          className="cs-direction"
          value={f.direction}
          onChange={(v) => {
            // switching keeps the pace when the new direction allows it, else pre-selects that direction's default (the server's rule)
            const d = v as WeightDirection;
            setF((cur) => ({ ...cur, direction: d, pace: (PACES_BY_DIRECTION[d] as readonly number[]).includes(Number(cur.pace)) ? cur.pace : String(DEFAULT_PACE[d]) }));
          }}
          options={DIRECTIONS.filter((d) => d !== "GAIN" || profile.weightDirection !== undefined).map((d) => ({ value: d, label: fw(`profile.direction.short.${d}`) }))}
        />
        {flags.food && f.direction !== null && f.direction !== "HOLD" && (
          <>
            <Segmented
              legend={fw("profile.paceHow")}
              spokenLegend={`${fw("profile.paceHow")}, ${fw("profile.pace.unit")}`}
              name="cs-pace"
              className="cs-pacehow"
              describedBy="cs-pace-note"
              value={f.pace}
              onChange={(v) => set("pace", v)}
              options={PACES_BY_DIRECTION[f.direction].map((p) => ({ value: String(p), label: paceText(p), spoken: fw("profile.pace.spoken", { kg: paceText(p) }) }))}
            />
            <span className="cs-paceunit">{fw("profile.pace.unit")}</span>
          </>
        )}
        {flags.food && f.direction !== null && (
          <p className="cs-hint" id="cs-pace-note">
            {fw(f.direction === "LOSE" ? "profile.paceNote" : `profile.paceNote.${f.direction}`)}
          </p>
        )}
        {flags.food && goalReached(f.direction, avg7, parseKg(f.weightGoalKg) ?? goalGarmin) && (
          <p className="cs-hint" data-testid="goal-reached">
            {nb(fw("profile.goalReached", { goal: formatNumber(parseKg(f.weightGoalKg) ?? goalGarmin ?? 0, 1) }))}
          </p>
        )}
      </div>
      )}
      {flags.weight && hasWeighDays(profile) && <WeighDaysPicker days={f.weighDays} onChange={(d) => set("weighDays", d)} fieldRef={weighRef} />}
      {flags.food && profile.carbGuide !== undefined && (
        <div className="cs-field cs-carbs">
          <label className="cs-check">
            <input ref={carbRef} type="checkbox" checked={f.carbGuide} aria-describedby="cs-carbs-note" onChange={(e) => set("carbGuide", e.target.checked)} />
            <span>{fw("profile.carbGuide")}</span>
          </label>
          <p className="cs-hint" id="cs-carbs-note">
            {fw("profile.carbGuideNote")}
          </p>
        </div>
      )}
      {flags.week && (
        <>
      <Stepper id="cs-spw" label={w("profile.sessionsPerWeek")} value={f.sessionsPerWeek} min={1} max={14} empty onChange={(v) => set("sessionsPerWeek", v)} error={errors.sessionsPerWeek} />
      <div className="cs-field" ref={fixedRef}>
        <span className="cs-lab">{w("profile.fixedSessions")}</span>
        <ul className="cs-fixed">
          {f.fixedSessions.map((s, i) => (
            <li key={i}>
              <span>{fixedLine(w, s)}</span>
              <button type="button" className="wk-textbtn wk-del wk-flushr" onClick={() => set("fixedSessions", f.fixedSessions.filter((_, j) => j !== i))}>
                {x.removeSession}
              </button>
            </li>
          ))}
        </ul>
        {adding ? (
          <SessionForm
            onCancel={() => setAdding(false)}
            onAdd={(s) => {
              set("fixedSessions", [...f.fixedSessions, s]);
              setAdding(false);
            }}
          />
        ) : f.fixedSessions.length >= 10 ? (
          <p className="cs-hint">{x.fixedMax}</p>
        ) : (
          <button type="button" className="wk-textbtn wk-flush cs-addverb" onClick={() => setAdding(true)}>
            {w("profile.fixedAdd")}
          </button>
        )}
      </div>
      <Field id="cs-earliest" label={w("profile.earliest")} error={errors.times}>
        <input id="cs-earliest" type="time" value={f.earliest} aria-invalid={errors.times ? true : undefined} aria-describedby={errors.times ? "cs-earliest-err" : undefined} onChange={(e) => set("earliest", e.target.value)} />
      </Field>
      <Field id="cs-latest" label={w("profile.latestEnd")}>
        <input id="cs-latest" type="time" value={f.latestEnd} onChange={(e) => set("latestEnd", e.target.value)} />
      </Field>
      <Stepper id="cs-buffer" label={w("profile.buffer")} value={String(f.bufferMinutes)} min={0} max={120} step={15} onChange={(v) => set("bufferMinutes", Number(v))} error={errors.buffer} />
        </>
      )}
      {flags.food && (
        <>
      <fieldset className="cs-field cs-slots">
        <legend>{w("profile.mealSlots")}</legend>
        {SLOTS.map((slot) => (
          <label key={slot} className="cs-check">
            <input type="checkbox" checked={f.mealSlots.includes(slot)} onChange={(e) => set("mealSlots", e.target.checked ? [...f.mealSlots, slot] : f.mealSlots.filter((s) => s !== slot))} />
            <span>{w(`meal.${slot}`)}</span>
          </label>
        ))}
      </fieldset>
      {area("cs-dislikes", "dislikes", w("profile.dislikes"))}
        </>
      )}
      {area("cs-notes", "notes", w("profile.notes"), w("profile.notesHint"))}
      {saveError && (
        <p className="cs-err" role="alert">
          {saveError === "invalid" ? w("profile.invalid") : w("action.notSaved")}
        </p>
      )}
      <div className="cs-row">
        <button type="button" className="ui-btn2" disabled={busy} onClick={onCancel}>
          {x.cancel}
        </button>
        <button type="submit" className="wk-primary" disabled={busy}>
          {x.save}
        </button>
      </div>
    </form>
  );
}

function ProfileSummary({ profile, goalGarmin, garminDiffers, avg7 }: { profile: CoachProfile; goalGarmin: number | null; garminDiffers: number | null; avg7: number | null }) {
  const { w } = useW();
  const { f: fw } = useF();
  const { v } = useV();
  const text = (s: string | null | undefined) => (s && s.trim() ? s : DASH);
  const goal =
    profile.weightGoalKg === null
      ? DASH
      : joinUnit(profile.weightGoalDate ? w("profile.weightGoalLine", { kg: formatNumber(profile.weightGoalKg, 1), date: shortDay(profile.weightGoalDate) }) : `${formatNumber(profile.weightGoalKg, 1)} kg`);
  // E51: the rows of an off function are the profile keys the coach no longer gets; the values stay stored
  const { week, food, weight } = useFunctions().flags;
  const dir = directionOf(profile);
  type Row = [string, ReactNode];
  const rows: Row[] = [
    [w("profile.goal"), text(profile.goalText)],
    ...(weight
      ? ([
          [
            w("profile.weightGoal"),
            <>
              {goal}
              {goalGarmin !== null && <span className="cs-note">{joinUnit(w("profile.weightGoalGarmin", { kg: formatNumber(goalGarmin, 1) }))}</span>}
              {garminDiffers !== null && <span className="cs-note">{joinUnit(w("profile.weightGoalGarminDiffers", { kg: formatNumber(garminDiffers, 1) }))}</span>}
            </>,
          ],
        ] as Row[])
      : []),
    ...(food || weight
      ? ([
          [
            fw("profile.pace"),
            <>
              {/* Eten off: the direction only (the pace and the dagdoel note are about the dagdoel) */}
              {food ? joinUnit(directionValue(fw, dir, profile.weightPaceKgPerWeek)) : dir === null ? fw("profile.direction.unset") : fw(`profile.direction.short.${dir}`)}
              {food && goalReached(dir, avg7, profile.weightGoalKg ?? goalGarmin) && <span className="cs-note">{nb(fw("profile.goalReached", { goal: formatNumber(profile.weightGoalKg ?? goalGarmin ?? 0, 1) }))}</span>}
            </>,
          ],
        ] as Row[])
      : []),
    ...(weight && hasWeighDays(profile) ? ([[v("profile.weighDays"), weighDaysText(v, fw, weighDaysOf(profile))]] as Row[]) : []),
    ...(food && profile.carbGuide !== undefined ? ([[fw("profile.carbGuide"), profile.carbGuide ? w("coach.on") : w("coach.off")]] as Row[]) : []),
    ...(week
      ? ([
          [w("profile.sessionsPerWeek"), profile.sessionsPerWeek === null ? DASH : profile.sessionsPerWeek],
          [
            w("profile.fixedSessions"),
            profile.fixedSessions.length === 0 ? (
              DASH
            ) : (
              <>
                {profile.fixedSessions.map((s, i) => (
                  <span key={i} className="cs-line">
                    {fixedLine(w, s)}
                  </span>
                ))}
              </>
            ),
          ],
          [w("profile.times"), nb(w("profile.timesLine", { earliest: profile.earliest, latestEnd: profile.latestEnd, buffer: profile.bufferMinutes }))],
        ] as Row[])
      : []),
    ...(food
      ? ([
          [w("profile.mealSlots"), profile.mealSlots.length === 0 ? DASH : SLOTS.filter((s) => profile.mealSlots.includes(s)).map((s) => w(`meal.${s}`)).join(", ")],
          [w("profile.dislikes"), text(profile.dislikes)],
        ] as Row[])
      : []),
    [w("profile.notes"), text(profile.notes)],
  ];
  return (
    <>
      <dl className="cs-dl">
        {rows.map(([k, v]) => (
          <div key={k}>
            <dt>{k}</dt>
            <dd>{v}</dd>
          </div>
        ))}
      </dl>
    </>
  );
}

/** Settings > Coach (D43, D45): the toggle commits on its own (off -> on opens the opt-in), the model is linked per user, the profile reads first and edits on purpose. */
export function CoachSettings() {
  const { w, t } = useW();
  const { flags } = useFunctions();
  const integrations = useQuiet("coach-integrations", getIntegrations);
  // ADR 0026 B9: a deleted or rescheduled workout changes the fixed sessions' `workoutId`s: read the profile again
  const loaded = useQuiet("coach-profile", getCoachProfile, "profile");
  const conn = useQuiet("coach-connection", getCoachConnection);
  const weight = useQuiet("coach-weight", getWeight);
  const [profile, setProfile] = useState<CoachProfile | null>(null);
  const [connection, setConnection] = useState<CoachConnection | null>(null);
  const [optIn, setOptIn] = useState(false);
  // ?edit=pace: the "Afvallen of aankomen" door on the Dagdoel page opens the form (the hook is null outside the app router, e.g. in tests)
  const params = useSearchParams();
  const openPace = params?.get("edit") === "pace";
  // ?edit=carbs: the offer door on the Dagdoel page (D76) opens the same form at the carb switch
  const openCarbs = params?.get("edit") === "carbs";
  // ?from=gewicht: the form was opened from /gewicht; Opslaan leaves the saved state there (ADR 0028 item 17, as the app)
  // ?edit=weighDays (D80 section 1): the Weegdagen door on Gewicht and on the Meldingen T2 page; ?from=meldingen returns to Meldingen
  const openWeigh = params?.get("edit") === "weighDays";
  // ?edit=fixed (ADR 0051 step 2): "Kies dagen" in the message about an empty week
  const openFixed = params?.get("edit") === "fixed";
  const fromGewicht = (openPace || openWeigh) && params?.get("from") === "gewicht";
  const fromMeldingen = openWeigh && params?.get("from") === "meldingen";
  const router = useRouter();
  const [editing, setEditing] = useState(openPace || openCarbs || openWeigh || openFixed);
  const [modelOpen, setModelOpen] = useState(false);
  const [done, setDone] = useState<string | null>(null);
  const [toggleError, setToggleError] = useState(false);
  // what this page saved itself must not mask the re-read
  useEffect(() => onRefresh("profile", () => setProfile(null)), []);

  const current = profile ?? (loaded.state === "ready" ? loaded.data : null);
  if (loaded.state === "loading" || integrations.state === "loading" || conn.state === "loading") return <SettingsSkeleton />;
  if (loaded.state === "failed" || !current) return <SettingsLoadError message={w("settings.loadError")} onRetry={loaded.retry} />;
  const connected = connection ?? (conn.state === "ready" ? conn.data : null);
  const coach = integrations.state === "ready" ? integrations.data.coach : null;
  // A linked model is the connection's word when it could be read, else the integrations summary.
  const available = connected ? isLinked(connected) : coach ? coach.available : true;
  const providerName = (connected?.providerName ?? coach?.providerName) || null;
  const provider = providerName ?? w("provider.unknown");
  const goalGarmin = weight.state === "ready" && weight.data.goalSource === "GARMIN" ? weight.data.goalKg : null;
  // ADR 0040 R4.2: Garmin's goal, named only when the app's goal wins and the two differ (the saved state, not the typed value)
  const garminDiffers = weight.state === "ready" && goalDiffersInGarmin(weight.data) ? weight.data.garminGoalKg : null;
  const avg7 = weight.state === "ready" ? weight.data.avg7Kg : null;

  async function setEnabled(enabled: boolean) {
    if (!current) return;
    setToggleError(false);
    try {
      const saved = await putCoachProfile({ ...withoutFixedMeals(current), enabled });
      setProfile(saved);
      void rereadFunctions(); // the consent changes the shared read (coach on/off, the Functies row)
      setDone(enabled ? w("coach.onDone") : w("coach.offDone", { provider }));
      setOptIn(false);
    } catch {
      setToggleError(true);
    }
  }

  return (
    <div className="cs-page" data-state="ready">
      <section className="cs-group" aria-labelledby="cs-coach-h">
        {/* one settings group-head style for every group (W6); the track's own legend is for assistive tech only */}
        <h2 id="cs-coach-h">{w("settings.coach")}</h2>
        {available ? (
          <Segmented
            legend={w("settings.coach")}
            hideLegend
            name="cs-coach"
            value={current.enabled ? "on" : "off"}
            onChange={(v) => {
              setDone(null);
              if (v === "on" && !current.enabled) setOptIn(true);
              else if (v === "off" && current.enabled) void setEnabled(false);
              else if (v === "off") setOptIn(false);
            }}
            options={[
              { value: "off", label: w("coach.off") },
              { value: "on", label: w("coach.on") },
            ]}
          />
        ) : (
          // W7: not linked = the group head, the sentence as a foot line (no bold floating line), then Taalmodel
          <p className="cs-hint">{w("chat.notConfigured")}</p>
        )}
        {optIn && <OptIn providerName={providerName} onCancel={() => setOptIn(false)} onConfirm={() => setEnabled(true)} />}
        {/* the open consent card already says what "off" means: the note would repeat it (it comes back when the card closes) */}
        {available && !optIn && <p className="cs-hint">{current.enabled ? w("settings.coachNote.on", { provider }) : (flags.week ? w("settings.coachNote.off") : t.onboarding.words["settings.coachNote.offNoPlan"])}</p>}
        {done && (
          <p className="cs-hint" role="status">
            {done}
          </p>
        )}
        {toggleError && (
          <p className="cs-err" role="alert">
            {w("action.notSaved")}
          </p>
        )}
      </section>
      {connected && (
        <ModelGroup
          connection={connected}
          onChanged={setConnection}
          open={modelOpen}
          secretsReason={integrations.state === "ready" ? integrations.data.secretsReason : undefined}
          onOpenChange={(o) => {
            setModelOpen(o);
            if (o) setEditing(false); // one form at a time (W5, D6)
          }}
        />
      )}
      <section className="cs-group" aria-labelledby="cs-profile-h">
        <div className="cs-grouphead">
          <h2 id="cs-profile-h">{w("profile.title")}</h2>
          {!editing && (
            <button
              type="button"
              className="wk-textbtn wk-flushr cs-verb"
              onClick={() => {
                setDone(null);
                setEditing(true);
                setModelOpen(false); // one form at a time (W5, D6)
              }}
            >
              {w("profile.edit")}
            </button>
          )}
        </div>
        {editing ? (
          <ProfileForm
            key={current.fixedSessions.map((s) => s.workoutId ?? "-").join(",")}
            profile={current}
            goalGarmin={goalGarmin}
            garminDiffers={garminDiffers}
            avg7={avg7}
            focusPace={openPace}
            focusCarbs={openCarbs}
            focusWeigh={openWeigh}
            focusFixed={openFixed}
            onCancel={() => setEditing(false)}
            onSaved={(p) => {
              setProfile(p);
              setEditing(false);
              if (fromGewicht) router.push("/gewicht?saved=1");
              else if (fromMeldingen) router.push("/settings/meldingen");
              else setDone(w("profile.saved"));
            }}
          />
        ) : (
          <ProfileSummary profile={current} goalGarmin={goalGarmin} garminDiffers={garminDiffers} avg7={avg7} />
        )}
        {!current.intakeDone && !editing && <p className="cs-hint">{w("profile.intakeNote")}</p>}
      </section>
      {flags.food && <FixedMealsGroup profile={current} onSaved={setProfile} />}
      <WorkoutsGroup />
      <FocusGroup />
      {/* W4: the destructive verb is the last group of the page */}
      {connected && <ModelUnlink connection={connected} onChanged={setConnection} />}
    </div>
  );
}
