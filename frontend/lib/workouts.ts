// Pure helpers for the workout views (ADR 0007 section 5): wording, zone-time formatting and chart scaling.
import type { HeartRatePoint, WorkoutOverlap } from "@/lib/api";
import { DASH, formatCode, formatDayShort, formatDuration, formatNumber, formatWeekdayShort } from "@/lib/format";
import { T } from "@/lib/i18n";

type Maybe<T> = T | null | undefined;

const has = (map: object, key: string) => Object.prototype.hasOwnProperty.call(map, key);

/** A backend enum code as words in the active language: a name from `map`, else the humanised code. null/"" -> DASH. */
export function codeLabel(map: Readonly<Record<string, string>>, value: Maybe<string>): string {
  if (value == null || value === "") return DASH;
  return has(map, value) ? map[value] : formatCode(value);
}

/** typeKey as words in the active language; null is "Other" (ADR 0007 section 3). */
export function formatTypeKey(typeKey: Maybe<string>): string {
  const w = T().workouts;
  return typeKey == null || typeKey === "" ? w.other : codeLabel(w.types, typeKey);
}

/** The short filter-chip name of a type; any type without one falls back to its words. */
export function chipLabel(typeKey: string): string {
  const chips = T().workouts.chips;
  return has(chips, typeKey) ? chips[typeKey] : formatTypeKey(typeKey);
}

/** "8.4 km" / "8,4 km" from metres; DASH when unknown. */
export function formatDistanceKm(meters: Maybe<number>): string {
  return meters == null ? DASH : `${formatNumber(meters / 1000, 1)} km`;
}

/** Pace as minutes and seconds per km ("5:45"); DASH without a distance or a duration. */
export function formatPace(distanceMeters: Maybe<number>, durationSeconds: Maybe<number>): string {
  if (distanceMeters == null || distanceMeters <= 0 || durationSeconds == null) return DASH;
  return formatDuration(durationSeconds / (distanceMeters / 1000));
}

/**
 * ADR 0014 S16c / D84 (B10): the types that show a pace in Trainingen (PlannedKind RUN + WALK). Never a speed for a ride:
 * one unit ("/km") for the run and walk family.
 */
export const PACE_TYPES: ReadonlySet<string> = new Set(["running", "treadmill_running", "trail_running", "walking", "hiking"]);
/** D84 bounds: a row shows a pace only from 100 m and only up to 30:00 per km (GPS noise, a paused watch, a stroll). */
export const PACE_MIN_METERS = 100;
export const PACE_MAX_SECONDS_PER_KM = 30 * 60;

/** "5:45" for a run/walk-family workout inside the D84 bounds; null otherwise (no pace is shown, never a dash). */
export function rowPace(w: { typeKey: Maybe<string>; distanceMeters: Maybe<number>; durationSeconds: Maybe<number> }): string | null {
  if (w.typeKey == null || !PACE_TYPES.has(w.typeKey)) return null;
  if (w.distanceMeters == null || !(w.distanceMeters >= PACE_MIN_METERS)) return null;
  if (w.durationSeconds == null || !(w.durationSeconds > 0)) return null;
  const secondsPerKm = Math.round(w.durationSeconds / (w.distanceMeters / 1000));
  return secondsPerKm <= PACE_MAX_SECONDS_PER_KM ? formatDuration(secondsPerKm) : null;
}

/** A workout's title: its own name, else its type. */
export function workoutTitle(w: { name: Maybe<string>; typeKey: Maybe<string> }): string {
  return w.name != null && w.name.trim() !== "" ? w.name : formatTypeKey(w.typeKey);
}

const LOCAL = /^(\d{4}-\d{2}-\d{2})[T ](\d{2}:\d{2})/;

/** "2026-11-18T19:05:00" -> "Wed 18 Nov, 19:05". Never shifted by the viewer's zone. null/unparsable -> DASH. */
export function formatWhen(startTimeLocal: Maybe<string>): string {
  const m = startTimeLocal ? LOCAL.exec(startTimeLocal) : null;
  if (!m) return DASH;
  return `${formatWeekdayShort(m[1])} ${formatDayShort(m[1])}, ${m[2]}`;
}

/** The clock time of a local date-time ("19:05"), or DASH. */
export function formatClock(startTimeLocal: Maybe<string>): string {
  const m = startTimeLocal ? LOCAL.exec(startTimeLocal) : null;
  return m ? m[2] : DASH;
}

/** "You also did Strength on Wed at 21:30": the overlap note in plain words; day and time come from startTimeLocal. */
export function overlapSentence(o: Pick<WorkoutOverlap, "name" | "typeKey" | "startTimeLocal">): string {
  const what = workoutTitle(o);
  const m = o.startTimeLocal ? LOCAL.exec(o.startTimeLocal) : null;
  const f = T().workouts.fmt;
  return m ? f.overlapAt(what, formatWeekdayShort(m[1]), m[2]) : f.overlap(what);
}

/** Time in a zone: "45 s", "25 min", "1 h 05 min" ("1 u 05 min" in Dutch). null -> DASH. */
export function formatZoneTime(seconds: Maybe<number>): string {
  if (seconds == null || !Number.isFinite(seconds) || seconds < 0) return DASH;
  const total = Math.round(seconds);
  const f = T().workouts.fmt;
  if (total < 60) return f.zoneSeconds(total);
  const minutes = Math.round(total / 60);
  if (minutes < 60) return f.zoneMinutes(minutes);
  return f.zoneHours(Math.floor(minutes / 60), String(minutes % 60).padStart(2, "0"));
}

export interface ZoneRow {
  zone: number;
  /** Lower bound in bpm, null when unknown. */
  floor: number | null;
  seconds: number | null;
  /** Share of the zone time that is known, 0..1; null when the zone is null or nothing is known. */
  share: number | null;
  /** Bar length as the zone's share of the session's known zone time, 0..1 (the same number as `share`); null when the zone is null. */
  barFraction: number | null;
}

/** One row per zone 1..5 (or as many as there are entries), for the time-in-zone bars. */
export function zoneRows(
  timeInZone: Maybe<readonly (number | null)[]>,
  floors: Maybe<readonly (number | null)[]>,
): ZoneRow[] {
  if (!timeInZone) return [];
  const known = timeInZone.filter((s): s is number => s != null && s >= 0);
  const total = known.reduce((a, b) => a + b, 0);
  return timeInZone.map((seconds, i) => ({
    zone: i + 1,
    floor: floors?.[i] ?? null,
    seconds,
    share: seconds != null && total > 0 ? seconds / total : null,
    barFraction: seconds != null ? (total > 0 ? seconds / total : 0) : null,
  }));
}

// --- Chart scaling ---

export interface ChartBox {
  width: number;
  height: number;
  left: number;
  right: number;
  top: number;
  bottom: number;
}

export const HR_CHART_BOX: ChartBox = { width: 420, height: 200, left: 30, right: 8, top: 8, bottom: 22 };

export interface HrChartModel {
  box: ChartBox;
  /** SVG path data, one per run of points; a gap in the series breaks the line. */
  paths: string[];
  /** Zone floors that fall inside the drawn range. `zone` is 1-based (the floor of zone 2 is floors[1]). */
  floors: { zone: number; bpm: number; y: number }[];
  yMin: number;
  yMax: number;
  /** Last t, in seconds. */
  xMax: number;
  yFor: (bpm: number) => number;
  xFor: (t: number) => number;
}

/** An SVG coordinate with one decimal: "12.3". */
export const fix = (n: number) => n.toFixed(1);

/**
 * Scales the downsampled series to an SVG viewBox. x = t seconds from 0 to the last point; y = bpm over the range of
 * the series padded by 5 bpm and rounded out to 5. A pause longer than 2.5 times the typical spacing breaks the line
 * (the backend omits empty buckets, so gaps are real). Floors outside the range are not drawn. null for no points.
 */
export function buildHrChart(
  points: readonly HeartRatePoint[],
  floors: Maybe<readonly (number | null)[]>,
  box: ChartBox = HR_CHART_BOX,
): HrChartModel | null {
  if (points.length === 0) return null;
  const sorted = [...points].sort((a, b) => a.t - b.t);
  const xMax = Math.max(sorted[sorted.length - 1].t, 1);
  const bpms = sorted.map((p) => p.bpm);
  const yMin = Math.floor((Math.min(...bpms) - 5) / 5) * 5;
  const yMax = Math.ceil((Math.max(...bpms) + 5) / 5) * 5;
  const plotW = box.width - box.left - box.right;
  const plotH = box.height - box.top - box.bottom;
  const xFor = (t: number) => box.left + (Math.min(Math.max(t, 0), xMax) / xMax) * plotW;
  const yFor = (bpm: number) => box.top + plotH - ((bpm - yMin) / (yMax - yMin)) * plotH;

  const gaps = sorted.slice(1).map((p, i) => p.t - sorted[i].t).sort((a, b) => a - b);
  const median = gaps.length ? gaps[Math.floor(gaps.length / 2)] : 0;
  const maxGap = median > 0 ? median * 2.5 : Number.POSITIVE_INFINITY;

  const runs: HeartRatePoint[][] = [];
  let run: HeartRatePoint[] = [];
  sorted.forEach((p, i) => {
    if (i > 0 && p.t - sorted[i - 1].t > maxGap) {
      runs.push(run);
      run = [];
    }
    run.push(p);
  });
  runs.push(run);
  const paths = runs.map((r) =>
    r.length === 1
      ? `M${fix(xFor(r[0].t) - 0.5)} ${fix(yFor(r[0].bpm))} L${fix(xFor(r[0].t) + 0.5)} ${fix(yFor(r[0].bpm))}`
      : r.map((p, i) => `${i === 0 ? "M" : "L"}${fix(xFor(p.t))} ${fix(yFor(p.bpm))}`).join(" "),
  );

  const visibleFloors = (floors ?? []).flatMap((bpm, i) =>
    bpm != null && bpm >= yMin && bpm <= yMax ? [{ zone: i + 1, bpm, y: yFor(bpm) }] : [],
  );
  return { box, paths, floors: visibleFloors, yMin, yMax, xMax, xFor, yFor };
}

export interface TrendPoint {
  index: number;
  x: number;
  y: number;
}

export interface TrendModel {
  /** One entry per value; null for a missing value (a gap). */
  points: (TrendPoint | null)[];
  /** y of the reference line (the "typical" value), null when there is none. */
  referenceY: number | null;
}

/**
 * Scales a short series to a small sparkline: y over the values and the reference, never narrower than `minSpan` (so
 * day-to-day noise does not look dramatic), padded by 10 %. Same idea as the dashboard sparkline.
 */
export function buildTrend(
  values: readonly Maybe<number>[],
  reference: Maybe<number>,
  minSpan: number,
  width = 120,
  height = 36,
  pad = 4,
): TrendModel {
  const present = values.filter((v): v is number => v != null && Number.isFinite(v));
  if (present.length === 0) return { points: values.map(() => null), referenceY: null };
  const all = reference != null ? [...present, reference] : present;
  const lo0 = Math.min(...all);
  const hi0 = Math.max(...all);
  const span = Math.max(hi0 - lo0, minSpan);
  const mid = (lo0 + hi0) / 2;
  const lo = mid - span / 2 - span * 0.1;
  const hi = mid + span / 2 + span * 0.1;
  const n = values.length;
  const x = (i: number) => (n === 1 ? width / 2 : pad + (i * (width - 2 * pad)) / (n - 1));
  const y = (v: number) => height - pad - ((v - lo) / (hi - lo)) * (height - 2 * pad);
  return {
    points: values.map((v, index) =>
      v != null && Number.isFinite(v) ? { index, x: x(index), y: y(v) } : null,
    ),
    referenceY: reference != null ? y(reference) : null,
  };
}
