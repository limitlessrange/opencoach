// The three small composition charts on Gewicht (ADR 0037 section 4, C7, C10, C11, D10-D13, amended by ADR 0038): pure
// geometry and the change words, no React. Vet and Spieren share one kg-per-height scale (D10); Vocht keeps its own.
// Each chart draws a time-weighted running average through its values (ADR 0038 E1-E3). The only words are the
// `composition.chart.*` rows (nothing typed here).
import type { Weight } from "@/lib/api";
import type { CompositionW } from "@/lib/composition";
import { formatDayMonth, formatNumber } from "@/lib/format";
import { shortDay } from "@/lib/planWeek";
import { joinUnit } from "@/lib/planWords";

export const CHART_W = 360;
export const CHART_H = 48;
const INSET_X = 5; // as WeightMini (web 5 px)
const INSET_Y = 6; // D11
const PAD_MIN = 0.1; // WeightMini's pad on the web
const PAD_SHARE = 0.12;
const MIN_SPAN = 2; // kg for Vet and Spieren, %-points for Vocht (C11)
const MIN_DOT_GAP = 6;
/** ADR 0038 E1: the running average's time constant in days. */
export const TAU_DAYS = 7;
/** ADR 0038 E3: a segment between values strictly more than this many days apart is dashed. */
export const GAP_DAYS = 14;
const MINUS = String.fromCharCode(0x2212);
const DAY_MS = 86_400_000;

export type CompChartKey = "fat" | "muscle" | "water";

export interface ChartMark {
  date: string;
  value: number;
  x: number;
  y: number;
}

export interface Pt {
  x: number;
  y: number;
}

/** A run of the running-average line: consecutive solid segments as one polyline, or one dashed (gap) segment. */
export interface LineRun {
  dashed: boolean;
  points: Pt[];
}

export interface CompChart {
  key: CompChartKey;
  unit: "kg" | "pct";
  /** How many values the series has (before thinning). */
  count: number;
  /** The values as dots, thinned to >= 6 px apart. */
  dots: ChartMark[];
  /** The running average at every value, oldest first (the first equals the first value). */
  avg: (Pt & { date: string; value: number })[];
  /** The running average as polylines; the dashed runs are the gaps (> GAP_DAYS). */
  runs: LineRun[];
  /** The dashed segments by date. */
  gaps: { from: string; to: string }[];
  /** The solid start level: y of the running average's first value. */
  startY: number;
  /** The now mark: on the running average's last value. */
  now: Pt;
  /** The drawn y-domain (after padding, minimum span and the shared kg scale). */
  domain: { lo: number; hi: number };
  /** The header's change text (short date). */
  change: string;
  /** The same change with the long date, for the spoken text. */
  spokenChange: string;
}

interface Series {
  key: CompChartKey;
  unit: "kg" | "pct";
  values: { date: string; value: number }[];
}

const dayMs = (date: string) => new Date(`${date}T12:00:00Z`).getTime();
const wholeDays = (a: string, b: string) => Math.round((dayMs(b) - dayMs(a)) / DAY_MS);

/** min..max of the values padded by max(span x 0.12, 0.1): the padded domain before the minimum span (C11). */
function padded(s: Series): { lo: number; hi: number } {
  const drawn = s.values.map((v) => v.value);
  const lo = Math.min(...drawn);
  const hi = Math.max(...drawn);
  const pad = Math.max((hi - lo) * PAD_SHARE, PAD_MIN);
  return { lo: lo - pad, hi: hi + pad };
}

/** ADR 0038 E1: t_0 = v_0; t_i = t_(i-1) + (1 - e^(-days/TAU)) x (v_i - t_(i-1)). */
export function runningAverage(values: { date: string; value: number }[]): number[] {
  const t: number[] = [];
  values.forEach((v, i) => {
    if (i === 0) {
      t.push(v.value);
      return;
    }
    const days = wholeDays(values[i - 1].date, v.date);
    t.push(t[i - 1] + (1 - Math.exp(-days / TAU_DAYS)) * (v.value - t[i - 1]));
  });
  return t;
}

/** ADR 0038 E6: `same` when the change rounds to 0.0 from either side, else {sign}{abs} with a real minus sign. */
function changeText(c: CompositionW, s: Series, change: number, long: boolean): string {
  const first = s.values[0].date;
  const date = long ? formatDayMonth(first) : shortDay(first);
  // Round once, HALF_UP with the app's nudge (Format.kt roundHalfUp: floor(x*10 + 0.5 + 1e-9)), so 20.15 - 20.0
  // (0.14999999999999858 in doubles) reads 0,2 in both clients; `same` and the text come from that one value.
  const tenths = Math.floor(Math.abs(change) * 10 + 0.5 + 1e-9);
  if (tenths === 0) return c("composition.chart.same", { date });
  const abs = tenths / 10;
  const sign = change < 0 ? MINUS : "+";
  if (s.unit === "kg") return joinUnit(c("composition.chart.changeKg", { sign, kg: formatNumber(abs, 1), date }));
  return c("composition.chart.changePct", { sign, pct: formatNumber(abs, 1), date });
}

/** The x-axis' two ends (C10, E7): the weight points' first and last date as the visible short day; null without points. */
export function chartDates(weight: Weight): { first: string; last: string } | null {
  const dates = chartSpan(weight);
  return dates ? { first: shortDay(dates[0]), last: shortDay(dates[1]) } : null;
}

function chartSpan(weight: Weight): [string, string] | null {
  const pts = weight.composition?.points ?? [];
  const dates = weight.points.length > 0 ? weight.points.map((p) => p.date) : pts.map((p) => p.date);
  return dates.length === 0 ? null : [dates[0], dates[dates.length - 1]];
}

/**
 * Vet, Spieren, Vocht in that order, each only with >= 2 values (C7). x runs over the weight points' first to last date
 * (C10), so the charts line up with the weight chart above them.
 */
export function compositionCharts(weight: Weight, c: CompositionW): CompChart[] {
  const comp = weight.composition;
  const pts = comp?.points ?? [];
  const span = chartSpan(weight);
  if (!comp || pts.length === 0 || !span) return [];
  const t0 = dayMs(span[0]);
  const t1 = dayMs(span[1]);
  const x = (date: string) => INSET_X + (t1 === t0 ? 0.5 : (dayMs(date) - t0) / (t1 - t0)) * (CHART_W - 2 * INSET_X);

  const all: Series[] = [
    { key: "fat", unit: "kg", values: pts.map((p) => ({ date: p.date, value: p.fatKg })) },
    { key: "muscle", unit: "kg", values: pts.map((p) => ({ date: p.date, value: p.muscleKg })) },
    { key: "water", unit: "pct", values: pts.flatMap((p) => (p.waterPct == null ? [] : [{ date: p.date, value: p.waterPct }])) },
  ];
  const series = all.filter((s) => s.values.length >= 2);
  const doms = new Map(series.map((s) => [s.key, padded(s)]));
  // D10: one kg-per-height scale for Vet and Spieren; Vocht its own
  const kgSpan = Math.max(MIN_SPAN, ...series.filter((s) => s.unit === "kg").map((s) => (doms.get(s.key)?.hi ?? 0) - (doms.get(s.key)?.lo ?? 0)));

  return series.map((s) => {
    const d = doms.get(s.key) ?? { lo: 0, hi: 0 };
    const spanY = s.unit === "kg" ? kgSpan : Math.max(MIN_SPAN, d.hi - d.lo);
    const mid = (d.lo + d.hi) / 2;
    const domain = { lo: mid - spanY / 2, hi: mid + spanY / 2 };
    const y = (v: number) => INSET_Y + (1 - (v - domain.lo) / (domain.hi - domain.lo)) * (CHART_H - 2 * INSET_Y);
    const dots: ChartMark[] = [];
    let lastX = -Infinity;
    for (const v of s.values) {
      const vx = x(v.date);
      if (vx - lastX >= MIN_DOT_GAP) {
        dots.push({ date: v.date, value: v.value, x: vx, y: y(v.value) });
        lastX = vx;
      }
    }
    const t = runningAverage(s.values);
    const avg = s.values.map((v, i) => ({ date: v.date, value: t[i], x: x(v.date), y: y(t[i]) }));
    const runs: LineRun[] = [];
    const gaps: { from: string; to: string }[] = [];
    for (let i = 1; i < avg.length; i++) {
      const dashed = wholeDays(avg[i - 1].date, avg[i].date) > GAP_DAYS;
      const seg = [{ x: avg[i - 1].x, y: avg[i - 1].y }, { x: avg[i].x, y: avg[i].y }];
      const open = runs[runs.length - 1];
      if (dashed) {
        runs.push({ dashed: true, points: seg });
        gaps.push({ from: avg[i - 1].date, to: avg[i].date });
      } else if (open && !open.dashed) {
        open.points.push(seg[1]);
      } else {
        runs.push({ dashed: false, points: seg });
      }
    }
    const change = t[t.length - 1] - t[0];
    const last = avg[avg.length - 1];
    return {
      key: s.key,
      unit: s.unit,
      count: s.values.length,
      dots,
      avg,
      runs,
      gaps,
      startY: avg[0].y,
      now: { x: last.x, y: last.y },
      domain,
      change: changeText(c, s, change, false),
      spokenChange: changeText(c, s, change, true),
    };
  });
}
