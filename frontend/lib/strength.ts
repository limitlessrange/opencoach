import type { StrengthAdvice, StrengthExerciseSummary, StrengthRecentSet, StrengthSettings } from "@/lib/api";
import { partPhrase } from "@/lib/bodyParts";
import { DASH } from "@/lib/format";
import { activeLocale, type Dict } from "@/lib/i18n";

type T = Dict["strength"];

/** kg as lifters write them: "18", "17,5", "17,25"; null -> DASH. */
export function formatKg(value: number | null | undefined): string {
  if (value == null || !Number.isFinite(value)) return DASH;
  return value.toLocaleString(activeLocale(), { minimumFractionDigits: 0, maximumFractionDigits: 2 });
}

/** `DUMBBELL_BENCH_PRESS` -> "Dumbbell bench press". */
export function humanise(code: string): string {
  const words = code.replace(/[._]+/g, " ").trim().toLowerCase();
  return words === "" ? DASH : words.charAt(0).toUpperCase() + words.slice(1);
}

const has = (map: Record<string, string>, key: string) => Object.prototype.hasOwnProperty.call(map, key);

/** An exercise as words: the name when Garmin gave one, else the category; a code without a table entry is humanised. */
export function exerciseLabel(t: T, category: string, exerciseName: string | null): string {
  const code = exerciseName ?? category;
  return has(t.exercise, code) ? t.exercise[code] : humanise(code);
}

/** Mid-sentence form: "dumbbell bench press". */
export const exerciseInSentence = (label: string) => label.charAt(0).toLowerCase() + label.slice(1);

/** Line 1 of an advice row (ink2): what to do, naming the Garmin workout when there is one. */
export function adviceHead(t: T, a: StrengthAdvice): string {
  // HOLD names the exercise; the change line says to stay and why.
  if (a.kind === "HOLD") return exerciseLabel(t, a.category, a.exerciseName);
  return a.kind === "UPDATE_WORKOUT" && a.workoutName ? t.advice.updateWorkout(a.workoutName) : t.advice.addWeight;
}

/** Line 2, the read (same words as the app): "Dumbbell bench press 18 → 20 kg". */
export function adviceChange(t: T, a: StrengthAdvice): string {
  // A pain/sore hold keeps its part (PART_* wins over the week, ADR 0020 section 5); the week hold says why instead.
  if (a.kind === "HOLD" && !a.part && a.reason === "WEEK_CAREFUL") return t.advice.holdWeek(formatKg(a.toKg));
  if (a.kind === "HOLD") return t.advice.hold(formatKg(a.toKg), a.part ? partPhrase(a.part) : null);
  return t.advice.change(exerciseLabel(t, a.category, a.exerciseName), formatKg(a.fromKg), formatKg(a.toKg));
}

/** One line for a preview (the Vandaag door): the change; a HOLD reads "Romanian deadlift: blijf op 30 kg" (as the app). */
export const advicePreview = (t: T, a: StrengthAdvice) => (a.kind === "HOLD" ? t.advice.holdPreview(adviceHead(t, a), formatKg(a.toKg)) : adviceChange(t, a));

/** Kept for callers that want one sentence (the spoken label): "Werk ‘…’ bij: Dumbbell bench press 18 → 20 kg". */
export const adviceTitle = (t: T, a: StrengthAdvice) => `${adviceHead(t, a)}: ${adviceChange(t, a)}`;

/** The number of distinct Garmin workouts the open advice asks to edit (the page lede's tail). */
export const workoutsToEdit = (advice: StrengthAdvice[]) =>
  new Set(advice.filter((a) => a.kind === "UPDATE_WORKOUT" && a.workoutName).map((a) => a.workoutName)).size;

/** The advice that says "heavier" (everything but HOLD): what the page lede and the Vandaag door count. */
export const heavierAdvice = (advice: StrengthAdvice[]) => advice.filter((a) => a.kind !== "HOLD");

/** An exercise key `CATEGORY.NAME` (or `CATEGORY`) as words. */
export function keyLabel(t: T, key: string): string {
  const dot = key.indexOf(".");
  return exerciseLabel(t, dot < 0 ? key : key.slice(0, dot), dot < 0 ? null : key.slice(dot + 1));
}

/** The evidence line: what was reached, or that you already lifted more than planned. */
export function adviceReason(t: T, a: StrengthAdvice): string {
  if (a.kind === "HOLD") return t.advice.holdWhy(a.evidence.sets, a.evidence.repHigh, formatKg(a.evidence.weightKg));
  return a.reason === "LIFTED_HEAVIER"
    ? t.advice.liftedHeavier(formatKg(a.evidence.weightKg), formatKg(a.fromKg))
    : t.advice.targetReached(a.evidence.sets, a.evidence.repHigh);
}

const NB = " ";

/** ADR 0015 K17: "18 kg × 12" / "Eigen gewicht × 12", one unbreakable part (the unit stays with its number). */
export const recentPart = (t: T, set: StrengthRecentSet): string =>
  `${set.kg === null ? t.list.bodyweight : t.kg(formatKg(set.kg))} × ${set.reps}`.replaceAll(" ", NB);

/** A pinned row's recent line: the parts, oldest to newest, each with its dot kept to the part before it. Older servers send no `recent`. */
export const recentLine = (t: T, recent: StrengthRecentSet[] | undefined): string => (recent ?? []).map((s) => recentPart(t, s)).join(`${NB}· `);

/**
 * The same read aloud ("Laatste 5 trainingen: 18 kg × 12, …"); one single training uses the ruling's own row
 * `recent.spokenOne` ("Laatste training: {list}.").
 */
export function recentSpoken(t: T, recent: StrengthRecentSet[] | undefined): string {
  const sets = recent ?? [];
  const parts = sets.map((s) => recentPart(t, s).replaceAll(NB, " "));
  if (parts.length === 0) return "";
  return parts.length === 1 ? t.recent.spokenOne(parts[0]) : t.recent.spoken(parts.length, parts.join(", "));
}

/** K16: pinned exercises (their served order, `pinned_at`) and the rest; a pinned exercise is not repeated in the list. */
export function splitPinned(exercises: StrengthExerciseSummary[]): { pinned: StrengthExerciseSummary[]; rest: StrengthExerciseSummary[] } {
  return { pinned: exercises.filter((e) => e.pinned === true), rest: exercises.filter((e) => e.pinned !== true) };
}

export type SettingsForm = Record<keyof StrengthSettings, string>;
export type SettingsErrors = Partial<Record<keyof StrengthSettings, true>>;

const number = (raw: string) => {
  const s = raw.trim().replace(",", ".");
  return s === "" ? NaN : Number(s);
};

/** ADR 0015 bounds: 1 <= repLow <= repHigh <= 50, 1 <= sets <= 10, stepKg in [0.25, 20] in steps of 0.25. */
export function validateSettings(form: SettingsForm): { value: StrengthSettings | null; errors: SettingsErrors } {
  const repLow = number(form.repLow);
  const repHigh = number(form.repHigh);
  const sets = number(form.sets);
  const stepKg = number(form.stepKg);
  const whole = (v: number, lo: number, hi: number) => Number.isInteger(v) && v >= lo && v <= hi;
  const errors: SettingsErrors = {};
  if (!whole(repLow, 1, 50)) errors.repLow = true;
  if (!whole(repHigh, 1, 50) || (!errors.repLow && repHigh < repLow)) errors.repHigh = true;
  if (!whole(sets, 1, 10)) errors.sets = true;
  if (!(stepKg >= 0.25 && stepKg <= 20 && Math.abs(stepKg * 4 - Math.round(stepKg * 4)) < 1e-9)) errors.stepKg = true;
  return Object.keys(errors).length > 0 ? { value: null, errors } : { value: { repLow, repHigh, sets, stepKg }, errors };
}

export const settingsToForm = (s: StrengthSettings): SettingsForm => ({
  repLow: String(s.repLow),
  repHigh: String(s.repHigh),
  sets: String(s.sets),
  stepKg: String(s.stepKg).replace(".", activeLocale().startsWith("nl") ? "," : "."),
});

/** The key in the URL is encoded; a malformed escape is used as it is (the backend answers 404). */
export const decodeKey = (raw: string) => {
  try {
    return decodeURIComponent(raw);
  } catch {
    return raw;
  }
};

export const STRENGTH_HREF = "/workouts/strength";
export const exerciseHref = (key: string) => `${STRENGTH_HREF}/${encodeURIComponent(key)}`;
