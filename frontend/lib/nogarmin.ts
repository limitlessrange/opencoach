// The words of ADR 0033 section 13 (lib/i18n/{nl,en}/nogarmin.ts), the field -> word maps of ruling E10 and the
// client-side checks that mirror the server's ranges (the server decides; these only save a round trip and keep the
// person's values). No string in this file is shown to a person: every word comes from the dictionary.
import { ApiError, GARMIN_CONNECTED, MANUAL_WORKOUT_NOT_FOUND, type BodyInput, type ManualWorkoutInput } from "@/lib/api";
import { addDays } from "@/lib/dates";
import type { Dict } from "@/lib/i18n";
import { noBreak } from "@/lib/planWeek";
import { fill, type Vars } from "@/lib/planWords";
import { shortDate, weekdayShort } from "@/lib/status";

export type NogKey = keyof Dict["nogarmin"]["words"];
export type N = (key: NogKey, vars?: Vars) => string;

export const makeN =
  (dict: Dict): N =>
  (key, vars) =>
    fill(dict.nogarmin.words[key], vars);

/** The body form: a route under /food, so it is hidden with Eten off (section 3.3). */
export const BODY_HREF = "/food/body";

/** The newest entry date the server accepts is today; the oldest is today minus 31 days (sections 5.3, 5.5). */
export const ENTRY_DAYS_BACK = 31;
export const dateInRange = (date: string, today: string): boolean => /^\d{4}-\d{2}-\d{2}$/.test(date) && date <= today && date >= addDays(today, -ENTRY_DAYS_BACK);

/** A decimal typed the Dutch way ("81,4") or the plain way; null when it is not a number. */
export function parseDecimal(text: string): number | null {
  const s = text.trim().replace(",", ".");
  if (s === "" || !/^\d+(\.\d+)?$/.test(s)) return null;
  const n = Number(s);
  return Number.isFinite(n) ? n : null;
}

/** A whole number; null for anything else (also "81,4"). */
export function parseWhole(text: string): number | null {
  const s = text.trim();
  return /^\d+$/.test(s) ? Number(s) : null;
}

/** The kg field value with one decimal, as the server stores it (30.0-300.0). */
export const weightValid = (kg: number | null): kg is number => kg !== null && kg >= 30 && kg <= 300;

// ------------------------------------------------------------------ errors per field

/** "di 1 dec" (D92): the weekday and the day as one unbreakable run. */
export const dayLabel = (date: string): string => noBreak(`${weekdayShort(date)} ${shortDate(date)}`);

export type FieldErrors<K extends string> = Partial<Record<K, string>>;

export type WeightField = "kg" | "date";
export const weightErrorWord = (n: N, field: string | null): string | null => (field === "kg" ? n("nog.weight.error.kg") : field === "date" ? n("nog.error.date") : null);

export type WorkoutField = "date" | "kind" | "minutes" | "intensity" | "distanceKm" | "title" | "planItem";
export const WORKOUT_FIELDS: readonly WorkoutField[] = ["kind", "date", "minutes", "intensity", "distanceKm", "title", "planItem"];
export function workoutErrorWord(n: N, field: string | null): string | null {
  switch (field) {
    case "date":
      return n("nog.error.date");
    case "kind":
      return n("nog.workout.error.kind");
    case "intensity":
      return n("nog.workout.error.intensity");
    case "minutes":
      return n("nog.workout.error.minutes");
    case "distanceKm":
      return n("nog.workout.error.distance");
    case "title":
      return n("nog.workout.error.title");
    case "planItem":
      return n("nog.workout.error.planItem");
    default:
      return null;
  }
}

export type BodyField = "heightCm" | "birthYear" | "activity" | "weight";
export const BODY_FIELDS: readonly BodyField[] = ["heightCm", "birthYear", "activity", "weight"];
/** `BODY_INVALID` carries a `field`; `BODY_UNDER_18` is its own code and sits under Geboortejaar. `sex` cannot occur from these clients (E15). */
export function bodyErrorWord(n: N, code: string | null, field: string | null): { field: BodyField; word: string } | null {
  if (code === "BODY_UNDER_18") return { field: "birthYear", word: n("nog.body.error.BODY_UNDER_18") };
  switch (field) {
    case "heightCm":
      return { field: "heightCm", word: n("nog.body.error.height") };
    case "birthYear":
      return { field: "birthYear", word: n("nog.body.error.birthYear") };
    case "activity":
      return { field: "activity", word: n("nog.body.error.activity") };
    default:
      return null;
  }
}

/** 409 GARMIN_CONNECTED on any manual write: the entry gives way (the caller re-reads the mode). */
export const isGarminConnected = (e: unknown): boolean => e instanceof ApiError && e.status === 409 && e.code === GARMIN_CONNECTED;
export const isManualWorkoutGone = (e: unknown): boolean => e instanceof ApiError && e.status === 404 && e.code === MANUAL_WORKOUT_NOT_FOUND;

// ------------------------------------------------------------------ checks that mirror the server

export const DISTANCE_KINDS: readonly string[] = ["RUN", "CYCLING", "WALK", "SWIM"];
export const MANUAL_KINDS = ["STRENGTH", "RUN", "BASKETBALL", "YOGA", "CYCLING", "WALK", "MOBILITY", "SWIM", "OTHER"] as const;

export interface WorkoutDraft {
  date: string;
  kind: ManualWorkoutInput["kind"];
  minutes: string;
  intensity: ManualWorkoutInput["intensity"];
  distance: string;
  title: string;
}

/** The first problems the form can see itself, in field order; an empty object = send it. */
export function workoutProblems(d: WorkoutDraft, today: string): FieldErrors<WorkoutField> {
  const out: FieldErrors<WorkoutField> = {};
  if (d.kind === null) out.kind = "kind";
  if (!dateInRange(d.date, today)) out.date = "date";
  const minutes = parseWhole(d.minutes);
  if (minutes === null || minutes < 1 || minutes > 600) out.minutes = "minutes";
  if (d.intensity === null) out.intensity = "intensity";
  if (d.kind !== null && DISTANCE_KINDS.includes(d.kind) && d.distance.trim() !== "") {
    const km = parseDecimal(d.distance);
    if (km === null || km < 0.1 || km > 300) out.distanceKm = "distanceKm";
  }
  if (d.title.length > 60) out.title = "title";
  return out;
}

export function workoutInput(d: WorkoutDraft, planItem?: number): ManualWorkoutInput {
  const withDistance = d.kind !== null && DISTANCE_KINDS.includes(d.kind) && d.distance.trim() !== "";
  return {
    date: d.date,
    kind: d.kind,
    title: d.title.trim() === "" ? null : d.title.trim(),
    minutes: parseWhole(d.minutes),
    intensity: d.intensity,
    distanceKm: withDistance ? parseDecimal(d.distance) : null,
    ...(planItem === undefined ? {} : { planItem }),
  };
}

export interface BodyDraft {
  height: string;
  birthYear: string;
  sex: BodyInput["sex"] | null;
  activity: BodyInput["activity"];
  weight: string;
  /** The weight field is part of the form (mode not CONNECTED and no weigh-in in the last 30 days). */
  withWeight: boolean;
}

/** Age 18-100 at save (section 5.4): year(today) - birthYear. Under 18 has its own word. */
export function bodyProblems(d: BodyDraft, thisYear: number): Partial<Record<BodyField, "under18" | "invalid">> {
  const out: Partial<Record<BodyField, "under18" | "invalid">> = {};
  const h = parseWhole(d.height);
  if (h === null || h < 120 || h > 230) out.heightCm = "invalid";
  const y = parseWhole(d.birthYear);
  if (y === null || d.birthYear.trim().length !== 4) out.birthYear = "invalid";
  else if (thisYear - y < 18 && thisYear - y >= 0) out.birthYear = "under18";
  else if (thisYear - y > 100 || thisYear - y < 0) out.birthYear = "invalid";
  if (d.activity === null) out.activity = "invalid";
  if (d.withWeight && d.weight.trim() !== "" && !weightValid(parseDecimal(d.weight))) out.weight = "invalid";
  return out;
}

export function bodyInput(d: BodyDraft): BodyInput {
  return { heightCm: parseWhole(d.height), birthYear: parseWhole(d.birthYear), sex: d.sex ?? "UNSAID", activity: d.activity };
}
