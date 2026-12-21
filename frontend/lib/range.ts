import type { CallReason, EffectMetric, FactorKey, FactorRange, ReadinessFactor } from "@/lib/api";
import { T } from "@/lib/i18n";

/** One contributor's range as the API sends it (ADR 0011 section 1). */
export type RangeEntry = FactorRange & { key: FactorKey };

/** The one plain word for where a value sits against its range. Neutral: position only, never good or bad. */
export function rangeWord(key: FactorKey, range: FactorRange): string | null {
  const w = T().day.bands;
  const safe = range.source === "SAFE_RANGE";
  switch (range.status) {
    case "IN_RANGE":
      return safe ? w.loadWithin : w.within;
    case "BELOW":
      return safe ? w.loadBelow : w.lower;
    case "ABOVE":
      return safe ? w.loadAbove : w.higher;
    case "WARMING_UP":
      return w.warming(range.nightsNeeded ?? 1);
    case "NO_DATA":
      return key === "LOAD" ? null : null;
  }
}

export const rangeOf = (f: ReadinessFactor): RangeEntry | null => (f.range ? { ...f.range, key: f.key } : null);

/** The factor a SIGN_WORSE reason already talks about: its words must not be repeated by the range line (ADR 0011 section 1). */
const SIGN_FACTOR: Partial<Record<EffectMetric, FactorKey>> = {
  SLEEP_SCORE: "SLEEP",
  HRV: "HRV",
  RESTING_HR: "RESTING_HR",
  BODY_BATTERY_AT_WAKE: "BODY_BATTERY",
};

const cap = (s: string) => (s === "" ? s : s.charAt(0).toUpperCase() + s.slice(1));
const MAX_PARTS = 3;

/**
 * The one line under the call (idea 1, idea 10): where the contributors sit against "your usual", out-of-range ones
 * first ("HRV lager dan normaal, slaap binnen je normaal"). A metric the call's reasons already name is left out;
 * when everything is still warming up the line says how many nights are missing. null = nothing worth a line.
 */
export function rangeLine(ranges: readonly RangeEntry[] | undefined, reasons: readonly CallReason[]): string | null {
  if (!ranges || ranges.length === 0) return null;
  const t = T().day;
  const named = new Set(reasons.filter((r) => r.code === "SIGN_WORSE" && r.metric).map((r) => SIGN_FACTOR[r.metric as EffectMetric]));
  const usable = ranges.filter((r) => r.status !== "NO_DATA");
  const warming = usable.filter((r) => r.status === "WARMING_UP");
  if (usable.length > 0 && warming.length === usable.length) {
    return t.bands.warmingLine(Math.max(...warming.map((r) => r.nightsNeeded ?? 1)));
  }
  const judged = usable.filter((r) => r.status !== "WARMING_UP" && !named.has(r.key));
  const out = judged.filter((r) => r.status !== "IN_RANGE");
  // "Everything within your usual" only when nothing was left out: with a named metric it would contradict the reasons.
  if (out.length === 0) return judged.length === usable.length && judged.length >= 3 ? t.bands.allWithin : null;
  const ins = judged.filter((r) => r.status === "IN_RANGE");
  const parts = [...out, ...ins].slice(0, MAX_PARTS).map((r) => `${t.rangeName[r.key]} ${rangeWord(r.key, r)}`);
  return cap(parts.join(", "));
}
