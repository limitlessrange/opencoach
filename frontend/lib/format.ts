import type { HrvBand, MetricUnit } from "@/lib/api";
import { activeLocale, T } from "@/lib/i18n";

export const DASH = "—";

type Maybe<T> = T | null | undefined;

function valid(n: Maybe<number>): n is number {
  return n != null && Number.isFinite(n) && n >= 0;
}

/** Seconds to h:mm (27000 -> "7:30"). */
export function formatHoursMinutes(seconds: Maybe<number>): string {
  if (!valid(seconds)) return DASH;
  const totalMinutes = Math.round(seconds / 60);
  const h = Math.floor(totalMinutes / 60);
  const m = totalMinutes % 60;
  return `${h}:${String(m).padStart(2, "0")}`;
}

/** Seconds to m:ss under an hour, h:mm:ss otherwise. */
export function formatDuration(seconds: Maybe<number>): string {
  if (!valid(seconds)) return DASH;
  const total = Math.round(seconds);
  const h = Math.floor(total / 3600);
  const m = Math.floor((total % 3600) / 60);
  const ss = String(total % 60).padStart(2, "0");
  return h > 0 ? `${h}:${String(m).padStart(2, "0")}:${ss}` : `${m}:${ss}`;
}

export function formatNumber(value: Maybe<number>, fractionDigits = 0): string {
  if (value == null || !Number.isFinite(value)) return DASH;
  return value.toLocaleString(activeLocale(), {
    minimumFractionDigits: fractionDigits,
    maximumFractionDigits: fractionDigits,
  });
}

export function formatText(value: Maybe<string>): string {
  return value == null || value === "" ? DASH : value;
}

/** A fraction as a whole percent (0.45 -> "45%"). null -> DASH. */
export function formatPercent(fraction: Maybe<number>): string {
  if (fraction == null || !Number.isFinite(fraction)) return DASH;
  return `${formatNumber(Math.round(fraction * 100))}%`;
}

const pad = (n: number) => String(n).padStart(2, "0");

/**
 * The calendar date and clock time of an ISO timestamp as "YYYY-MM-DD" and "HH:mm". Instants (with Z or an offset)
 * are read in the viewer's zone; local date-times without offset are read as-is, never shifted. null if unparsable.
 */
function dateTimeParts(iso: string): { date: string; time: string } | null {
  const hasZone = /(Z|[+-]\d{2}:?\d{2})$/.test(iso);
  if (!hasZone) {
    const m = /^(\d{4}-\d{2}-\d{2})[T ](\d{2}:\d{2})/.exec(iso);
    return m ? { date: m[1], time: m[2] } : null;
  }
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return null;
  return {
    date: `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`,
    time: `${pad(d.getHours())}:${pad(d.getMinutes())}`,
  };
}

/** The clock time "HH:mm" of an ISO timestamp (zone rules: see dateTimeParts). null/unparsable -> DASH. */
export function formatTime(iso: Maybe<string>): string {
  if (!iso) return DASH;
  return dateTimeParts(iso)?.time ?? DASH;
}

/** "YYYY-MM-DD HH:mm" (zone rules: see dateTimeParts). Unparsable text is passed through. */
export function formatDateTime(iso: Maybe<string>): string {
  if (!iso) return DASH;
  const parts = dateTimeParts(iso);
  return parts ? `${parts.date} ${parts.time}` : iso;
}

/**
 * The sync line (C10): "Synced 07:31" when the sync happened on `today` (the viewer's local day, R3),
 * "Synced 18 Nov, 21:10" otherwise.
 */
export function formatSynced(iso: Maybe<string>, today: string | null): string {
  if (!iso) return DASH;
  const parts = dateTimeParts(iso);
  const c = T().common.fmt;
  if (!parts) return c.synced(iso);
  return parts.date === today ? c.synced(parts.time) : c.syncedOn(formatDayShort(parts.date), parts.time);
}

export function formatCoverage(
  oldest: Maybe<string>,
  newest: Maybe<string>,
): string {
  if (!oldest && !newest) return DASH;
  return `${oldest ?? DASH} → ${newest ?? DASH}`;
}

/** Signed number with a real minus sign: 3.6 -> "+3.6", -2.1 -> "−2.1", 0 -> "0.0". null -> DASH. */
export function formatSigned(value: Maybe<number>, fractionDigits = 1): string {
  if (value == null || !Number.isFinite(value)) return DASH;
  const abs = formatNumber(Math.abs(value), fractionDigits);
  const zero = Number(Math.abs(value).toFixed(fractionDigits)) === 0;
  if (zero) return abs;
  return value > 0 ? `+${abs}` : `−${abs}`;
}

/** The year, month and day of a calendar date "YYYY-MM-DD", or null for anything else. */
const dayParts = (date: Maybe<string>) => (date ? /^(\d{4})-(\d{2})-(\d{2})$/.exec(date) : null);

/** A calendar date as midnight UTC, so it is never shifted by the viewer's zone. */
const utcDay = (m: RegExpExecArray) => new Date(Date.UTC(Number(m[1]), Number(m[2]) - 1, Number(m[3])));

type DayStyle = { weekday: "short" | "long"; month: "short" | "long" };

/** Intl text of a calendar date (read as UTC, so never shifted by the viewer's zone). Dutch short forms lose the dot ("nov."). */
function intlDay(d: Date, opts: Intl.DateTimeFormatOptions): string {
  return new Intl.DateTimeFormat(activeLocale(), { ...opts, timeZone: "UTC" }).format(d).replace(/\./g, "");
}

function dayHeading(date: Maybe<string>, currentYear: number, style: DayStyle): string {
  const m = dayParts(date);
  if (!m) return formatText(date);
  const d = utcDay(m);
  const weekday = intlDay(d, { weekday: style.weekday });
  const month = intlDay(d, { month: style.month });
  const year = d.getUTCFullYear() === currentYear ? "" : ` ${d.getUTCFullYear()}`;
  return `${weekday} ${d.getUTCDate()} ${month}${year}`;
}

/**
 * The page heading (C1, R4): "2026-11-19" -> "Thursday 19 November" / "donderdag 19 november", with the year when it is
 * not `currentYear`. Never shifted by the viewer's zone.
 */
export function formatDayHeading(date: Maybe<string>, currentYear: number = new Date().getFullYear()): string {
  return dayHeading(date, currentYear, { weekday: "long", month: "long" });
}

/** The short page heading for narrow screens: "Thu 19 Nov" / "do 19 nov", with the year when not `currentYear`. */
export function formatDayHeadingShort(date: Maybe<string>, currentYear: number = new Date().getFullYear()): string {
  return dayHeading(date, currentYear, { weekday: "short", month: "short" });
}

/** "2026-11-13" -> "Fri" / "vr". Never shifted by the viewer's zone. */
export function formatWeekdayShort(date: Maybe<string>): string {
  const m = dayParts(date);
  if (!m) return formatText(date);
  return intlDay(utcDay(m), { weekday: "short" });
}

/** Calendar date "2026-11-13" -> "13 Nov" / "13 nov". Never shifted by the viewer's zone. */
export function formatDayShort(date: Maybe<string>): string {
  const m = dayParts(date);
  if (!m) return formatText(date);
  // The label names the month as written (an impossible "02-30" stays "30 Feb"), so the month is read on its own.
  const month = Number(m[2]) >= 1 && Number(m[2]) <= 12 ? intlDay(new Date(Date.UTC(2000, Number(m[2]) - 1, 1)), { month: "short" }) : m[2];
  return `${Number(m[3])} ${month}`;
}

/** Calendar date "2026-11-07" -> "7 November" / "7 november" (the month in full, no weekday). Never shifted by the viewer's zone. */
export function formatDayMonth(date: Maybe<string>): string {
  const m = dayParts(date);
  if (!m) return formatText(date);
  const d = utcDay(m);
  return `${d.getUTCDate()} ${intlDay(d, { month: "long" })}`;
}

/** A metric value with its unit: seconds as h:mm, "58 ms", "55 bpm", "50 min", steps with separators, bare otherwise. */
export function formatMetricValue(
  value: Maybe<number>,
  unit: MetricUnit,
): string {
  if (value == null || !Number.isFinite(value)) return DASH;
  switch (unit) {
    case "seconds":
      return formatHoursMinutes(value);
    case "ms":
      return `${formatNumber(value)} ms`;
    case "bpm":
      return `${formatNumber(value)} bpm`;
    case "minutes":
      return `${formatNumber(value)} min`;
    case "ratio":
      return formatNumber(value, 2);
    default:
      return formatNumber(value);
  }
}

/** Count units (steps, minutes) are shown as integers, everything else with one decimal. */
function fractionDigitsFor(unit: MetricUnit): number {
  return unit === "steps" || unit === "minutes" ? 0 : 1;
}

/** The size of a delta against the baseline, no sign: h:mm for seconds, an integer for counts, one decimal otherwise. */
export function formatMetricDelta(
  delta: Maybe<number>,
  unit: MetricUnit,
): string {
  if (delta == null || !Number.isFinite(delta)) return DASH;
  return unit === "seconds"
    ? formatHoursMinutes(Math.round(Math.abs(delta) / 60) * 60)
    : formatNumber(Math.abs(delta), fractionDigitsFor(unit));
}

/** A baseline mean without a unit: h:mm for seconds, an integer for counts, one decimal otherwise. */
export function formatBaselineMean(
  mean: Maybe<number>,
  unit: MetricUnit,
): string {
  return unit === "seconds"
    ? formatHoursMinutes(mean)
    : formatNumber(mean, fractionDigitsFor(unit));
}

/** Minutes as h:mm (495 -> "8:15"). null -> DASH. */
export function minutesToHm(minutes: Maybe<number>): string {
  return formatHoursMinutes(minutes == null ? null : minutes * 60);
}

export type DeltaTone = "better" | "worse" | "neutral";

/** True when the delta is null or rounds to zero in its displayed precision (minute, integer or 0.1). */
export function isZeroDelta(delta: Maybe<number>, unit: MetricUnit): boolean {
  if (delta == null || !Number.isFinite(delta)) return true;
  return unit === "seconds"
    ? Math.round(Math.abs(delta) / 60) === 0
    : Number(Math.abs(delta).toFixed(fractionDigitsFor(unit))) === 0;
}

/** Neutral when the delta is null or rounds to zero in its displayed precision (minute, integer or 0.1). */
export function deltaTone(
  delta: Maybe<number>,
  higherIsBetter: boolean,
  unit: MetricUnit,
): DeltaTone {
  if (isZeroDelta(delta, unit)) return "neutral";
  return (delta as number) > 0 === higherIsBetter ? "better" : "worse";
}

/**
 * The delta line (C8) in neutral words, with no sign (the words carry the direction): "5.6 above your 7-day average (49.4)". A delta that rounds
 * to zero reads "In line with your 7-day average (49.4)". A null delta gives null (the caller shows only the
 * average). The words say where the value is, never whether that is good (U8); colour, where allowed, is the
 * caller's job.
 */
export function formatDeltaVsAverage(
  delta: Maybe<number>,
  mean: Maybe<number>,
  unit: MetricUnit,
  avgLabel = T().common.fmt.avgLabel,
): string | null {
  if (delta == null || !Number.isFinite(delta)) return null;
  const m = formatBaselineMean(mean, unit);
  const c = T().common.fmt;
  if (isZeroDelta(delta, unit)) return c.inLineWith(avgLabel, m);
  return c.vsAverage(formatMetricDelta(delta, unit), delta > 0, avgLabel, m);
}

/** Smallest y-span a sparkline may show per unit, so day-to-day noise doesn't look dramatic (direction §1.5.1). */
export function minSparkSpan(unit: MetricUnit): number {
  switch (unit) {
    case "seconds":
      return 1800;
    case "steps":
      return 2000;
    case "minutes":
      return 30;
    case "bpm":
      return 6;
    case "ratio":
      return 0.5;
    default:
      return 10; // score, level, ms
  }
}

const own = (map: Record<string, string>, key: string) => (Object.prototype.hasOwnProperty.call(map, key) ? map[key] : undefined);

/** Open-set enum from Garmin: known values as "Balanced" / "Uitstekend", unknown ones as the raw text, null as DASH. */
export function formatLabel(
  value: Maybe<string>,
  known: readonly string[],
): string {
  if (value == null || value === "") return DASH;
  if (!known.includes(value)) return value;
  return own(T().day.labels, value) ?? value.charAt(0) + value.slice(1).toLowerCase();
}

/**
 * R9: the codes the generic humaniser gets wrong, because their words are names or acronyms ("Hrv", "Vo2 max",
 * "Body battery"), plus the Dutch names of the codes the UI knows. Everything else ("DAILY_HEART_RATE" ->
 * "Daily heart rate") is humanised. Own-property lookup, so a code like "constructor" can never hit Object.prototype.
 */

/** An API enum code as words (R9): a name from the dictionary, else split on "_", lowercase, capitalise the first word. null/"" -> DASH. */
export function formatCode(value: Maybe<string>): string {
  if (value == null || value === "") return DASH;
  const name = own(T().day.codes, value);
  if (name !== undefined) return name;
  const words = value.split("_").filter((w) => w !== "").join(" ").toLowerCase();
  return words === "" ? value : words.charAt(0).toUpperCase() + words.slice(1);
}

/** True when Garmin has not set any HRV range member (or there is no band at all). */
export function isHrvBandEmpty(band: Maybe<HrvBand>): boolean {
  return band == null || (band.lowUpper == null && band.balancedLow == null && band.balancedUpper == null);
}

/** The HRV range note under the HRV metric: "Balanced 52–71 ms, low below 45 ms", or that Garmin has not set it yet. */
export function hrvBandNote(band: Maybe<HrvBand>): string {
  const c = T().common.fmt;
  if (band == null || isHrvBandEmpty(band)) return c.hrvNoRange;
  return c.hrvRange(formatNumber(band.balancedLow), formatNumber(band.balancedUpper), formatNumber(band.lowUpper));
}
