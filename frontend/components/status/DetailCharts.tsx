"use client";

import { Fragment } from "react";
import { useT } from "@/components/i18n/LangProvider";
import type { PerformingDay } from "@/lib/api";
import { formatNumber } from "@/lib/format";
import { shortDate } from "@/lib/status";
import type { MetricId } from "@/lib/v2";
import { endGutter, Measured, MiniCaption } from "./Minis";

/**
 * v4 §6 detail charts: they fill their card (no 360 cap), ≤ 3 y-ticks, no gridlines but the baseline, the END labelled
 * (ink; HTML at a fixed size, never viewBox-scaled text) in a 46 pt right gutter, y-domain = union(band, data) ± 12 %
 * so an outlier sits visibly outside. No chart below 3 points (text instead). Drawn at the measured pixel width.
 */
const GUTTER = 46;

function domain(values: number[], low: number | null, high: number | null): [number, number] {
  const lo = Math.min(...values, low ?? Infinity);
  const hi = Math.max(...values, high ?? -Infinity);
  const pad = Math.max(1, hi - lo) * 0.12;
  return [lo - pad, hi + pad];
}

/** One metric over the chosen range on its band ("je normaal"); now = shape with ink outline, end label in ink. */
export function RangeLine({
  points,
  low,
  high,
  metric,
  shape,
  unit,
  span,
  h = 112,
  label,
}: {
  points: { date: string; value: number | null }[];
  low: number | null;
  high: number | null;
  metric: MetricId;
  shape: "ci" | "di" | "tr";
  unit?: string;
  span: string;
  h?: number;
  label: string;
}) {
  const { status: t } = useT();
  const known = points.filter((p): p is { date: string; value: number } => p.value != null);
  if (known.length < 3) return <p className="v3-sub2">{t.detail.noHistory}</p>;
  const [lo, hi] = domain(
    known.map((p) => p.value),
    low,
    high,
  );
  return (
    <div className={`v4-chart m-${metric}`} role="img" aria-label={label}>
      <Measured fallback={320} max={2000}>
        {(W) => {
          const w = Math.max(120, W);
          const plot = w - endGutter(GUTTER);
          const n = points.length;
          const x = (i: number) => 4 + (i * (plot - 8)) / Math.max(1, n - 1);
          const y = (v: number) => 6 + (1 - (v - lo) / (hi - lo)) * (h - 12);
          const segs: string[][] = [[]];
          points.forEach((p, i) => {
            if (p.value == null) segs.push([]);
            else segs[segs.length - 1].push(`${x(i).toFixed(1)},${y(p.value).toFixed(1)}`);
          });
          const lastI = points.map((p) => p.value != null).lastIndexOf(true);
          const lv = points[lastI].value as number;
          const cx = x(lastI);
          const cy = y(lv);
          return (
            <span className="v4-chart-box" style={{ height: h }}>
              <svg viewBox={`0 0 ${w} ${h}`} width={w} height={h} aria-hidden="true" className="v3-mini">
                {low != null && high != null && (
                  <>
                    <rect x="0" y={y(high)} width={plot} height={Math.max(0, y(low) - y(high))} className="v3-band" />
                    <line x1="0" x2={plot} y1={y(high)} y2={y(high)} className="v3-edge" />
                    <line x1="0" x2={plot} y1={y(low)} y2={y(low)} className="v3-edge" />
                  </>
                )}
                {segs.filter((sg) => sg.length > 1).map((sg, i) => (
                  <polyline key={i} points={sg.join(" ")} className="v3-stroke" />
                ))}
                {shape === "di" ? (
                  <rect x={cx - 5} y={cy - 5} width="10" height="10" transform={`rotate(45 ${cx} ${cy})`} className="v4-now" />
                ) : shape === "tr" ? (
                  <path d={`M${cx} ${cy - 6} L${cx + 6} ${cy + 5} L${cx - 6} ${cy + 5} Z`} className="v4-now" />
                ) : (
                  <>
                    <circle cx={cx} cy={cy} r="7" className="v4-ring" />
                    <circle cx={cx} cy={cy} r="5" className="v4-now" />
                  </>
                )}
              </svg>
              <span className="v4-endlab num" style={{ left: cx + 10, top: cy }}>
                {formatNumber(lv)}
                {unit && <>&nbsp;{unit}</>}
              </span>
            </span>
          );
        }}
      </Measured>
      <MiniCaption span={span} normal={low != null && high != null ? t.ledger.keyNormal : undefined} />
    </div>
  );
}

/** Slaap page: absolute bars per night, the night's need as an ink tick, the gap to it as a `band` box (§6 rule 7). */
export function SleepRange({ nights, span, label }: { nights: { date: string; sleep: number | null; need: number | null }[]; span: string; label: string }) {
  const { status: t } = useT();
  const known = nights.filter((d) => d.sleep != null);
  if (known.length < 3) return <p className="v3-sub2">{t.detail.noHistory}</p>;
  const h = 112;
  const max = Math.max(540, ...nights.map((d) => Math.max(d.sleep ?? 0, d.need ?? 0))) * 1.08;
  const hasNeed = nights.some((d) => d.need != null);
  return (
    <div className="v4-chart m-sleep" role="img" aria-label={label}>
      <Measured fallback={320} max={2000}>
        {(W) => {
          const w = Math.max(120, W);
          const plot = w - endGutter(GUTTER);
          const n = nights.length;
          const bw = Math.max(2, Math.min(14, plot / n / 2));
          const step = n > 1 ? (plot - bw) / (n - 1) : 0;
          const y = (v: number) => h - (v / max) * h;
          const last = nights[n - 1];
          return (
            <span className="v4-chart-box" style={{ height: h }}>
              <svg viewBox={`0 0 ${w} ${h}`} width={w} height={h} aria-hidden="true" className="v3-mini">
                {nights.map((d, i) => {
                  const xx = i * step;
                  return (
                    <Fragment key={d.date}>
                      {d.need != null && d.sleep != null && d.sleep < d.need && <rect x={xx} y={y(d.need)} width={bw} height={y(d.sleep) - y(d.need)} className="v3-band" />}
                      {d.sleep != null && <rect x={xx} y={y(d.sleep)} width={bw} height={h - y(d.sleep)} className="v3-fill" />}
                      {d.need != null && <rect x={xx - 2} y={y(d.need) - 0.75} width={bw + 4} height="1.5" className="v3-cap" />}
                    </Fragment>
                  );
                })}
                <line x1="0" x2={plot} y1={h - 0.5} y2={h - 0.5} className="v3-axis" />
              </svg>
              {last.sleep != null && (
                <span className="v4-endlab num" style={{ left: (n - 1) * step + bw + 8, top: y(last.sleep) }}>
                  {t.hm(Math.floor(last.sleep / 60), last.sleep % 60)}
                </span>
              )}
            </span>
          );
        }}
      </Measured>
      <MiniCaption span={span} need={hasNeed ? t.ledger.keyNeed : undefined} />
    </div>
  );
}

/**
 * v4 §6 rule 12: no dual axis. LoadTwoLines becomes two small multiples sharing the x: the 7-day sum (2 pt ink) on the
 * normal-week band, end-labelled; below, the daily load bars on their own scale.
 */
export function LoadMultiples({ days, normal, label, span }: { days: PerformingDay[]; normal: { low: number; high: number } | null; label: string; span?: string }) {
  const { status: t } = useT();
  if (days.length < 3) return <p className="v3-sub2">{t.detail.noHistory}</p>;
  const sums = days.map((d) => d.acute7d);
  const knownSums = sums.filter((v): v is number => v != null);
  const [lo, hi] = domain(knownSums.length ? knownSums : [0], normal?.low ?? null, normal?.high ?? null);
  const top = 96;
  const bottom = 48;
  const dmax = Math.max(1, ...days.map((d) => d.load)) * 1.1;
  return (
    <div className="v4-chart m-load" role="img" aria-label={label}>
      <Measured fallback={320} max={2000}>
        {(W) => {
          const w = Math.max(120, W);
          const plot = w - endGutter(GUTTER);
          const n = days.length;
          const bw = Math.max(1.5, Math.min(8, plot / n / 2));
          // V5-2 §15.6: ONE x scale for both plots (day i is at the same x in the line and in the bars); the first and last bar sit inside the plot edges.
          const pad = 4 + bw / 2;
          const x = (i: number) => pad + (i * (plot - 2 * pad)) / Math.max(1, n - 1);
          const y = (v: number) => 6 + (1 - (Math.max(lo, v) - lo) / (hi - lo)) * (top - 12);
          const yb = (v: number) => bottom - (v / dmax) * bottom;
          const pts = sums.map((v, i) => (v == null ? null : `${x(i).toFixed(1)},${y(v).toFixed(1)}`)).filter(Boolean).join(" ");
          const lastI = sums.map((v) => v != null).lastIndexOf(true);
          return (
            <>
              <span className="v4-chart-box" style={{ height: top }}>
                <svg viewBox={`0 0 ${w} ${top}`} width={w} height={top} aria-hidden="true" className="v3-mini">
                  {normal && (
                    <>
                      <rect x="0" y={y(normal.high)} width={plot} height={Math.max(0, y(normal.low) - y(normal.high))} className="v3-band" />
                      <line x1="0" x2={plot} y1={y(normal.high)} y2={y(normal.high)} className="v3-edge" />
                      <line x1="0" x2={plot} y1={y(normal.low)} y2={y(normal.low)} className="v3-edge" />
                    </>
                  )}
                  <polyline points={pts} className="v4-inkline" data-line="sum7" />
                  {lastI >= 0 && <circle cx={x(lastI)} cy={y(sums[lastI] as number)} r="4.5" className="v4-inkdot" />}
                </svg>
                {lastI >= 0 && (
                  <span className="v4-endlab num" style={{ left: x(lastI) + 10, top: y(sums[lastI] as number) }}>
                    {formatNumber(sums[lastI])}
                  </span>
                )}
              </span>
              <span className="v4-chart-box v4-chart-gap" style={{ height: bottom }}>
                <svg viewBox={`0 0 ${w} ${bottom}`} width={w} height={bottom} aria-hidden="true" className="v3-mini">
                  {days.map((d, i) => (d.load > 0 ? <rect key={d.date} x={x(i) - bw / 2} y={yb(d.load)} width={bw} height={bottom - yb(d.load)} className="v3-fill" data-bar={i} /> : null))}
                  {days[n - 1].load > 0 && <rect x={x(n - 1) - bw / 2 - 1} y={yb(days[n - 1].load) - 3} width={bw + 2} height="2.5" className="v3-cap" data-now-cap="" />}
                  <line x1="0" x2={plot} y1={bottom - 0.5} y2={bottom - 0.5} className="v3-axis" />
                </svg>
                <span className="v4-band-lab">{t.detail.daily}</span>
              </span>
              <MiniCaption span={span} normal={normal ? t.ledger.keyNormal : undefined} />
            </>
          );
        }}
      </Measured>
    </div>
  );
}

/** VO2 max: weekly points, ink line, band "gelijk" = first value ± 1, plot 96 high, end label in ink (§6). */
export function Vo2Band({ series, label }: { series: { date: string; value: number | null }[]; label: string }) {
  const { status: t } = useT();
  const known = series.filter((s): s is { date: string; value: number } => s.value != null);
  if (known.length < 3) return null;
  const first = known[0].value;
  const h = 96;
  const [lo, hi] = domain(
    known.map((s) => s.value),
    first - 1,
    first + 1,
  );
  return (
    <div className="v4-chart" role="img" aria-label={label}>
      <Measured fallback={320} max={2000}>
        {(W) => {
          const w = Math.max(120, W);
          const plot = w - endGutter(GUTTER);
          const n = series.length;
          const x = (i: number) => 4 + (i * (plot - 8)) / Math.max(1, n - 1);
          const y = (v: number) => 6 + (1 - (v - lo) / (hi - lo)) * (h - 12);
          const pts = series.map((s, i) => (s.value == null ? null : `${x(i).toFixed(1)},${y(s.value).toFixed(1)}`)).filter(Boolean).join(" ");
          const lastI = series.map((s) => s.value != null).lastIndexOf(true);
          const lv = series[lastI].value as number;
          return (
            <span className="v4-chart-box" style={{ height: h }}>
              <svg viewBox={`0 0 ${w} ${h}`} width={w} height={h} aria-hidden="true" className="v3-mini">
                <rect x="0" y={y(first + 1)} width={plot} height={y(first - 1) - y(first + 1)} className="v3-band" />
                <line x1="0" x2={plot} y1={y(first + 1)} y2={y(first + 1)} className="v3-edge" />
                <line x1="0" x2={plot} y1={y(first - 1)} y2={y(first - 1)} className="v3-edge" />
                <polyline points={pts} className="v4-inkline" />
                <circle cx={x(lastI)} cy={y(lv)} r="4.5" className="v4-inkdot" />
              </svg>
              <span className="v4-band-lab v4-band-key" style={{ top: y(first + 1) + 3 }}>
                {t.detail.vo2Same}
              </span>
              <span className="v4-endlab num" style={{ left: x(lastI) + 10, top: y(lv) }}>
                {formatNumber(lv)}
              </span>
            </span>
          );
        }}
      </Measured>
      <small className="v4-capt">
        <span className="v4-capt-span">{shortDate(series[0].date)}</span>
        <span>{shortDate(series[series.length - 1].date)}</span>
      </small>
    </div>
  );
}

/** Presteren: the 9 weekly loads on the normal-week band, this week = ink cap, end label (the detail version of the mini). */
export function WeeksChart({ weeks, normal, span }: { weeks: { end: string; load: number }[]; normal: { low: number; high: number } | null; span: string }) {
  const { status: t } = useT();
  if (weeks.length < 3) return <p className="v3-sub2">{t.detail.noHistory}</p>;
  const h = 112;
  const max = Math.max(1, normal?.high ?? 0, ...weeks.map((w) => w.load)) * 1.12;
  return (
    <div className="v4-chart m-load" aria-hidden="true">
      <Measured fallback={320} max={2000}>
        {(W) => {
          const w = Math.max(120, W);
          const plot = w - endGutter(GUTTER);
          const n = weeks.length;
          const bw = Math.max(2, Math.min(14, plot / n / 2));
          const step = n > 1 ? (plot - bw) / (n - 1) : 0;
          const y = (v: number) => h - (v / max) * h;
          const last = weeks[n - 1];
          return (
            <span className="v4-chart-box" style={{ height: h }}>
              <svg viewBox={`0 0 ${w} ${h}`} width={w} height={h} className="v3-mini">
                {normal && (
                  <>
                    <rect x="0" y={y(normal.high)} width={plot} height={Math.max(0, y(normal.low) - y(normal.high))} className="v3-band" />
                    <line x1="0" x2={plot} y1={y(normal.high)} y2={y(normal.high)} className="v3-edge" />
                    <line x1="0" x2={plot} y1={y(normal.low)} y2={y(normal.low)} className="v3-edge" />
                  </>
                )}
                {weeks.map((wk, i) => (wk.load > 0 ? <rect key={wk.end} x={i * step} y={y(wk.load)} width={bw} height={h - y(wk.load)} className="v3-fill" /> : null))}
                {last.load > 0 && <rect x={(n - 1) * step - 2} y={y(last.load) - 3} width={bw + 4} height="2.5" className="v3-cap" />}
                <line x1="0" x2={plot} y1={h - 0.5} y2={h - 0.5} className="v3-axis" />
              </svg>
              <span className="v4-endlab num" style={{ left: (n - 1) * step + bw + 8, top: y(last.load) }}>
                {formatNumber(last.load)}
              </span>
            </span>
          );
        }}
      </Measured>
      <MiniCaption span={span} normal={normal ? t.ledger.keyNormal : undefined} />
    </div>
  );
}
