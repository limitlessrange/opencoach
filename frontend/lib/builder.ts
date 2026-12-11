// ADR 0026 section 6: the client words of the workout builder (lib/i18n/{nl,en}/builder.ts) and the dose format.
import type { Weekday, WorkoutStep } from "@/lib/api";
import type { Dict } from "@/lib/i18n";
import { formatNumber } from "@/lib/format";
import { weekdayLabel } from "@/lib/planWeek";
import { fill, type Vars } from "@/lib/planWords";

/** B1 `schedule` as "wo 18:30, vr 18:30": lower-case short weekday, then the start. */
export const scheduleText = (schedule: { weekday: Weekday; start: string }[]): string =>
  schedule.map((s) => `${weekdayLabel(s.weekday).toLowerCase()} ${s.start}`).join(", ");

export type BuilderKey = keyof Dict["builder"]["words"];
export type BuilderWords = (key: BuilderKey, vars?: Vars) => string;

export const makeB =
  (dict: Dict): BuilderWords =>
  (key, vars) =>
    fill(dict.builder.words[key], vars);

/**
 * The dose, one format on both clients: reps `{sets} × {reps}`, hold `{sets} × {holdSeconds} s`, duration `{minutes} min`
 * (whole minutes) or `{seconds} s`, with `{sets} × ` in front when sets > 1 (B11); ` per kant` when perSide;
 * ` · {weightKg} kg` when set, in the language's number format.
 */
export function doseText(b: BuilderWords, s: WorkoutStep): string {
  let dose: string;
  if (s.reps !== null) dose = `${s.sets} × ${s.reps}`;
  else if (s.holdSeconds !== null) dose = `${s.sets} × ${s.holdSeconds} s`;
  else if (s.durationSeconds !== null) {
    // B11: more than one set reads "{sets} × {minutes} min" / "{sets} × {seconds} s"
    dose = `${s.sets > 1 ? `${s.sets} × ` : ""}${s.durationSeconds % 60 === 0 ? `${s.durationSeconds / 60} min` : `${s.durationSeconds} s`}`;
  } else dose = `${s.sets}`;
  if (s.perSide) dose += ` ${b("workout.perSide")}`;
  // B11: the language's number format ("12,5 kg" in Dutch)
  if (s.weightKg !== null) dose += ` · ${formatNumber(s.weightKg, Number.isInteger(s.weightKg) ? 0 : Number.isInteger(s.weightKg * 10) ? 1 : 2)} kg`;
  return dose;
}

/** The enriched read-only fields never go back in a PATCH. */
export function stepOut(step: WorkoutStep): WorkoutStep {
  const out = { ...step };
  delete out.photos;
  delete out.instructions;
  return out;
}

/** A copy of `list` with the item at `from` moved by `by` places (clamped). */
export function moved<T>(list: T[], from: number, by: number): T[] {
  const to = Math.min(list.length - 1, Math.max(0, from + by));
  const next = list.slice();
  const [item] = next.splice(from, 1);
  next.splice(to, 0, item);
  return next;
}

/** `/workouts/template/{id}` : the workout page. */
export const workoutHref = (id: number) => `/workouts/template/${id}`;

/** `/coach?text=...`: the chat with the composer prefilled (nothing is sent). */
export const coachWithText = (text: string) => `/coach?text=${encodeURIComponent(text)}`;
