import type { CallReason, EffectMetric, FactorKey, FactorRange, HistoryDay, Home, TodaysCall } from "@/lib/api";
import { T } from "@/lib/i18n";
import { reasonLine, type ReasonContext } from "@/lib/call";
import { formatHoursMinutes, formatNumber } from "@/lib/format";
import { partLabel } from "@/lib/bodyParts";
import { formatTypeKey } from "@/lib/workouts";

// Design v2 (docs/design/v2/system.md §7, §8): pure helpers that turn contract fields into the instrument's words and
// geometry. Same logic as the iOS app's TodayText / chart code; the backend's values and ranges are never re-derived.

/** Metric identity (§4, §7 MetricMark): one colour class + one shape per metric. */
export type MetricId = "sleep" | "hrv" | "rhr" | "bb" | "load";
export type Shape = "sq" | "ci" | "di" | "tr" | "ba";
export const SHAPE: Record<MetricId, Shape> = { sleep: "sq", hrv: "ci", rhr: "di", bb: "tr", load: "ba" };
export const FACTOR_METRIC: Record<FactorKey, MetricId> = {
  SLEEP: "sleep",
  HRV: "hrv",
  RESTING_HR: "rhr",
  BODY_BATTERY: "bb",
  LOAD: "load",
};
const EFFECT_FACTOR: Record<EffectMetric, FactorKey> = {
  SLEEP_SCORE: "SLEEP",
  SLEEP_DURATION: "SLEEP",
  HRV: "HRV",
  RESTING_HR: "RESTING_HR",
  BODY_BATTERY_AT_WAKE: "BODY_BATTERY",
};
export const effectMetricId = (m: EffectMetric): MetricId => FACTOR_METRIC[EFFECT_FACTOR[m]];

/** Where a value sits against its band, in the neutral v2 words, with an arrow direction (−1, 0, +1). */
export interface BandPlace {
  word: string;
  direction: -1 | 0 | 1;
}

/**
 * Outside the band by less than a quarter of its width is "iets"; a band that is still warming up, or no value, gives
 * no word (§10: warming up = no band, no word).
 */
export function place(value: number | null | undefined, range: FactorRange | null | undefined): BandPlace | null {
  const w = T().v2.bands;
  if (value == null || !range || range.low == null || range.high == null) return null;
  if (range.status === "WARMING_UP" || range.status === "NO_DATA") return null;
  const slack = (range.high - range.low) / 4;
  if (value < range.low) return { word: range.low - value < slack ? w.slightlyBelow : w.below, direction: -1 };
  if (value > range.high) return { word: value - range.high < slack ? w.slightlyAbove : w.above, direction: 1 };
  return { word: w.within, direction: 0 };
}

/** The step of the call on the 4-word scale (0 = Rustdag … 3 = Goed om te gaan); null without a call. */
export function callStep(call: Pick<TodaysCall, "status" | "level">): number | null {
  if (call.status !== "OK" || call.level === null) return null;
  const i = T().v2.wordScale.indexOf(call.level);
  return i >= 0 ? i : null;
}

/** A reason line in v2 form: what leads it (a metric mark, the body glyph or nothing), the bold fact, the rest. */
export interface V2Reason {
  metric: MetricId | null;
  body: boolean;
  bold: string;
  rest: string;
}

type Range = FactorRange & { key: FactorKey };

export function v2Reason(r: CallReason, ctx: ReasonContext, ranges: readonly Range[] | undefined): V2Reason {
  const v2 = T().v2;
  const line = reasonLine(r, ctx);
  switch (r.code) {
    case "SIGN_WORSE": {
      const factor = r.metric ? EFFECT_FACTOR[r.metric] : null;
      const metric = factor ? FACTOR_METRIC[factor] : null;
      const range = ranges?.find((x) => x.key === factor);
      const value = r.value ?? null;
      if (r.metric && r.metric !== "SLEEP_DURATION" && value !== null && range && range.low !== null && range.high !== null) {
        const where = place(value, range);
        if (where) {
          const unit = r.metric === "HRV" ? " ms" : r.metric === "RESTING_HR" ? " bpm" : "";
          const name = factor ? v2.readout[factor] : "";
          return {
            metric,
            body: false,
            bold: `${name} ${formatNumber(value)}${unit}`,
            rest: `, ${where.word} (${formatNumber(range.low)}–${formatNumber(range.high)})`,
          };
        }
      }
      if (r.metric === "SLEEP_DURATION" && value !== null) return { metric, body: false, bold: line.lead, rest: line.rest || ` (${formatHoursMinutes(value)})` };
      return { metric, body: false, bold: line.lead, rest: line.rest };
    }
    case "COMPLAINT":
      return { metric: null, body: true, bold: r.part ? partLabel(r.part) : line.lead, rest: r.part ? complaintRest(line.lead, r.part) + line.rest : line.rest };
    case "HARD_YESTERDAY":
      return { metric: "load", body: false, bold: v2.hardBold(r.typeKey ? formatTypeKey(r.typeKey) : T().day.call.session), rest: v2.hardRest + line.rest };
    case "LOAD_HIGH":
      return { metric: "load", body: false, bold: line.lead, rest: line.rest };
    case "READINESS":
    case "REST_PAID_OFF":
    case "ENERGY_LOW":
    case "ALL_IN_LINE":
    case "WEEK_CAREFUL":
    case "WEEK_FITTER":
      return { metric: null, body: false, bold: line.lead, rest: line.rest };
  }
}

/** "Je rechterkuit is nog stijf" → " is nog stijf": the lead minus the part phrase, so the part can be the bold fact. */
function complaintRest(lead: string, part: string): string {
  const label = partLabel(part).toLowerCase();
  const i = lead.toLowerCase().indexOf(label);
  if (i < 0) return `: ${lead.charAt(0).toLowerCase()}${lead.slice(1)}`;
  return lead.slice(i + label.length);
}

/** The readiness score a call reason carries (READINESS / REST_PAID_OFF), for "Waarom: gereedheid 66 …". */
export const callScore = (call: TodaysCall): number | null => call.reasons.find((r) => r.score != null)?.score ?? null;

/** The four readouts of Today (§7 ReadoutPanel), in fixed order. */
export const READOUTS: { key: Exclude<FactorKey, "LOAD">; field: keyof Pick<HistoryDay, "sleepScore" | "hrv" | "restingHr" | "bodyBatteryAtWake"> }[] = [
  { key: "SLEEP", field: "sleepScore" },
  { key: "HRV", field: "hrv" },
  { key: "RESTING_HR", field: "restingHr" },
  { key: "BODY_BATTERY", field: "bodyBatteryAtWake" },
];

export const rangeFor = (home: Pick<Home, "ranges">, key: FactorKey): Range | undefined => home.ranges?.find((r) => r.key === key);

// ---------------------------------------------------------------- chart geometry

export interface Scale {
  min: number;
  max: number;
  y: (v: number) => number;
}

/**
 * A y scale over the values and the band (so the band is always in view), padded by 10 %, mapped to [top, bottom].
 * Never starts at zero for these metrics (§8.5: nightly values are marks against a band, not bars).
 */
export function yScale(values: readonly (number | null)[], band: FactorRange | null | undefined, top: number, bottom: number): Scale {
  const xs = values.filter((v): v is number => v !== null);
  if (band && band.low !== null && band.high !== null && band.status !== "WARMING_UP") xs.push(band.low, band.high);
  let min = xs.length ? Math.min(...xs) : 0;
  let max = xs.length ? Math.max(...xs) : 1;
  if (max - min < 1e-9) {
    min -= 1;
    max += 1;
  }
  const pad = (max - min) * 0.12;
  min -= pad;
  max += pad;
  return { min, max, y: (v: number) => bottom - ((v - min) / (max - min)) * (bottom - top) };
}

/** Trailing 7-value mean per point (null until a value exists); the 2.5 pt line of §8.5. */
export function rollingMean(values: readonly (number | null)[], window = 7): (number | null)[] {
  return values.map((_, i) => {
    const xs = values.slice(Math.max(0, i - window + 1), i + 1).filter((v): v is number => v !== null);
    return xs.length >= Math.min(3, window) ? xs.reduce((a, b) => a + b, 0) / xs.length : null;
  });
}

/** Polyline points for the non-null runs of a series ("x,y x,y"), split where a value is missing. */
export function runs(values: readonly (number | null)[], x: (i: number) => number, y: (v: number) => number): string[] {
  const out: string[] = [];
  let cur: string[] = [];
  values.forEach((v, i) => {
    if (v === null) {
      if (cur.length > 1) out.push(cur.join(" "));
      cur = [];
    } else cur.push(`${x(i).toFixed(1)},${y(v).toFixed(1)}`);
  });
  if (cur.length > 1) out.push(cur.join(" "));
  return out;
}

/** The SVG for a metric shape centred at (cx, cy) with half-size r. */
export function shapePath(shape: Shape, cx: number, cy: number, r: number): string {
  switch (shape) {
    case "sq":
      return `M${cx - r},${cy - r}h${2 * r}v${2 * r}h${-2 * r}z`;
    case "ci":
      return `M${cx - r},${cy}a${r},${r} 0 1,0 ${2 * r},0a${r},${r} 0 1,0 ${-2 * r},0z`;
    case "di":
      return `M${cx},${cy - r * 1.2}L${cx + r * 1.2},${cy}L${cx},${cy + r * 1.2}L${cx - r * 1.2},${cy}z`;
    case "tr":
      return `M${cx},${cy - r * 1.1}L${cx + r * 1.1},${cy + r * 0.9}L${cx - r * 1.1},${cy + r * 0.9}z`;
    case "ba":
      return `M${cx - r * 0.5},${cy - r * 1.2}h${r}v${r * 2.4}h${-r}z`;
  }
}
