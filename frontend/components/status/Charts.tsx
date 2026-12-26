"use client";

import { useT } from "@/components/i18n/LangProvider";
import type { BodySeverity, Healing, Performing } from "@/lib/api";
import { partPhrase } from "@/lib/bodyParts";
import { formatNumber } from "@/lib/format";
import { SHAPE, type MetricId } from "@/lib/v2";
import { LoadMultiples, Vo2Band } from "./DetailCharts";
import { SevDot, ShapeMark } from "./Glyphs";

/**
 * §7 LoadTwoLines, v4 §6 rule 12: no dual axis, so the two lines are two small multiples (the 7-day sum on the
 * normal-week band; the daily bars below on their own scale). `days` = the page's range (default 4 weeks).
 */
export function LoadTwoLines({ p, days = 28 }: { p: Performing; days?: number }) {
  const { status: t } = useT();
  if (p.days.length === 0) return null;
  return <LoadMultiples days={p.days.slice(-days)} normal={p.normalWeek} span={t.detail.rangeSpoken[days]} label={t.cijfers.chartA11y(formatNumber(p.load7d), formatNumber(p.loadWeekAvg28d))} />;
}

/** §7 VO2Trend, v4: weekly points, ink line, the "gelijk" band (first value ± 1), plot 96 high, end label. */
export function Vo2Trend({ series, label }: { series: { date: string; value: number | null }[]; label: string }) {
  return <Vo2Band series={series} label={label} />;
}

/** AllNumbersRow strip: the usual band with solid edges and today's metric shape on a padded scale. */
export function BandStrip({ value, low, high, metric }: { value: number | null; low: number | null; high: number | null; metric: MetricId }) {
  if (value == null) return null;
  const lo = low ?? value;
  const hi = high ?? value;
  const width = Math.max(hi - lo, Math.abs(value) * 0.1, 1);
  const min = Math.min(lo - width * 0.75, value - width * 0.2);
  const max = Math.max(hi + width * 0.75, value + width * 0.2);
  const pct = (v: number) => ((v - min) / (max - min)) * 100;
  return (
    <span className={`v3-strip m-${metric}`} aria-hidden="true">
      {low != null && high != null && <span className="v3-strip-band" style={{ left: `${pct(lo)}%`, width: `${pct(hi) - pct(lo)}%` }} />}
      <span className={`v3-strip-dot ${SHAPE[metric]}`} style={{ left: `${pct(value)}%` }} />
    </span>
  );
}

/** One slope: 4 weeks ago (hollow) -> now (the metric's shape, or a severity mark for pain days). */
export function SlopeMini({ then, now, metric }: { then: number | null; now: number | null; metric: MetricId | "pain" | "ink" }) {
  const w = 64;
  const h = 22;
  if (then == null || now == null) return <svg viewBox={`0 0 ${w} ${h}`} width={w} height={h} aria-hidden="true" />;
  const lo = Math.min(then, now);
  const hi = Math.max(then, now);
  const span = Math.max(hi - lo, Math.abs(hi) * 0.08, 1);
  const y = (v: number) => h - 5 - ((v - (lo - span * 0.5)) / (span * 2)) * (h - 10);
  return (
    <svg viewBox={`0 0 ${w} ${h}`} width={w} height={h} aria-hidden="true" className={metric === "pain" || metric === "ink" ? "m-ink" : `m-${metric}`}>
      <line x1="6" x2={w - 7} y1={y(then)} y2={y(now)} className="v3-seg-line" />
      <circle cx="6" cy={y(then)} r="3.5" className="v3-then" />
      {metric === "pain" ? (
        <SevDot severity="MODERATE" x={w - 7} y={y(now)} />
      ) : (
        <ShapeMark shape={metric === "ink" ? "ci" : SHAPE[metric] === "ba" ? "sq" : SHAPE[metric]} x={w - 7} y={y(now)} r={4.2} />
      )}
    </svg>
  );
}

const LEVEL_Y: Record<BodySeverity | "GONE", number> = { BAD: 0, MODERATE: 1, MILD: 2, GONE: 3 };

/**
 * §7 Spot page curve: severity (ernstig … weg) × days since onset. This episode 3 pt ink with SeverityMarks, earlier
 * episodes 1.25 pt ink3 (their day count only: their per-day ratings are not served), "meestal weg" band; today
 * dashed hollow + "vandaag?" until answered. Labels in HTML at a fixed size.
 */
export function HealCurve({ h: healing, todayAnswered }: { h: Healing; todayAnswered: boolean }) {
  const { status: t } = useT();
  const open = healing.open;
  if (!open) return null;
  const usual = healing.usual;
  const pastMax = Math.max(0, ...healing.past.map((p) => p.days));
  const n = Math.max(open.days.length + 1, (usual?.high ?? 0) + 1, Math.min(pastMax, 14), 6);
  const w = 340;
  const hh = 178;
  const l = 52;
  const r = 10;
  const tp = 12;
  const b = 34;
  const cw = (w - l - r) / (n - 1);
  const X = (d: number) => l + (d - 1) * cw;
  const Y = (k: BodySeverity | "GONE") => tp + (LEVEL_Y[k] * (hh - tp - b)) / 3;
  // Earlier episodes as thin lines from the onset severity to "weg" on their last day (no per-day ratings served).
  const past = healing.past.filter((p) => p.closedBy === "GONE" && p.days <= n).slice(0, 5);
  const rows = open.days.map((d, i) => ({ i: i + 1, sev: d.answer === "GONE" ? ("GONE" as const) : d.severity }));
  const known = rows.filter((x): x is { i: number; sev: BodySeverity | "GONE" } => x.sev !== null);
  const todayI = open.days.length;
  const lastKnown = known[known.length - 1];
  const asksToday = !todayAnswered && lastKnown !== undefined;
  const pct = (v: number, of: number) => `${(v / of) * 100}%`;
  const plot = (
    <div className="v3-curve">
      <svg viewBox={`0 0 ${w} ${hh}`} className="v3-chart" role="img" aria-label={t.spotPage.curveA11y(partPhrase(healing.part), open.day)}>
        {usual && <rect x={X(usual.low) - cw / 2} y={tp - 6} width={cw * (usual.high - usual.low + 1)} height={hh - tp - b + 12} rx="2" className="v3-band" />}
        {usual &&
          [X(usual.low) - cw / 2, X(usual.high) + cw / 2].map((xx) => <line key={xx} x1={xx} x2={xx} y1={tp - 6} y2={hh - b + 6} className="v3-edge" />)}
        {(["BAD", "MODERATE", "MILD", "GONE"] as const).map((k) => (
          <line key={k} x1={l - 6} x2={w - r} y1={Y(k)} y2={Y(k)} className="v3-grid" />
        ))}
        {past.map((p, i) => (
          <polyline key={i} points={`${X(1)},${Y(open.onsetSeverity)} ${X(Math.max(2, p.days - 1))},${Y("MILD")} ${X(p.days)},${Y("GONE")}`} className="v3-thin" />
        ))}
        {known.length > 1 && <polyline points={known.map((k) => `${X(k.i)},${Y(k.sev)}`).join(" ")} className="v3-thick" />}
        {known.map((k) => (
          <SevDot key={k.i} severity={k.sev} x={X(k.i)} y={Y(k.sev)} r={6} />
        ))}
        {!todayAnswered && lastKnown && <SevDot severity={null} x={X(todayI)} y={Y(lastKnown.sev)} r={7} pending />}
      </svg>
      {t.spotPage.levels.map((lab, i) => (
        <span key={lab} className="v3-curve-y" style={{ top: pct(tp + (i * (hh - tp - b)) / 3, hh) }}>
          {lab}
        </span>
      ))}
      {usual && (
        <span className="v3-curve-tag" style={{ left: pct(X((usual.low + usual.high) / 2), w), top: pct(tp + 10, hh) }}>
          {t.spot.usualGone}
        </span>
      )}
      {asksToday && (
        <span className="v3-curve-tag" style={{ left: pct(X(todayI), w), top: pct(Y(lastKnown.sev) - 10, hh) }}>
          {t.spotPage.todayQ}
        </span>
      )}
      {Array.from({ length: n }, (_, i) => i + 1).map((d) => (
        <span
          key={d}
          className="v3-curve-x num"
          data-today={d === todayI || undefined}
          data-between={(d - todayI) % 2 !== 0 || undefined}
          style={{ left: pct(X(d), w), top: pct(hh - b + 8, hh) }}
        >
          {d}
        </span>
      ))}
    </div>
  );
  return (
    <div className="v3-chart-wrap v3-curve-box">
      {plot}
      <div className="v3-axislabs" style={{ justifyContent: "flex-end", marginTop: 8 }}>
        <span>{t.spotPage.axis}</span>
      </div>
      {/* #318: a narrow drawing has no room for its two tags; there they stand here, with their marks (status.css shows one of the two, so a screen reader reads them once) */}
      {(usual || asksToday) && (
        <p className="v3-curve-key">
          {usual && (
            <span>
              <i className="v3-curve-band" />
              {t.spot.usualGone}
            </span>
          )}
          {asksToday && (
            <span>
              <i className="v3-curve-ask" />
              {t.spotPage.todayQ}
            </span>
          )}
        </p>
      )}
    </div>
  );
}
