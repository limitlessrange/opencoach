"use client";

import { Fragment, useEffect, useRef, useState, type ReactNode, type RefObject } from "react";

/**
 * v4 §6 minis (chart grammar deltas): ONE frame per mini, phone 120 × 36 (+ a 14 pt caption with the reference key
 * only), wide = the ledger column × 72 with the plot capped at 360 (extra width = whitespace). Bars ≤ 8 pt phone /
 * ≤ 14 pt wide with a gap ≥ the bar; lines 2 pt; "now" in ink; no numbers in a mini. Drawn at the real pixel width
 * (measured), so shapes are never stretched; colours from CSS (`band`/`edge` on `surface`, `band-bg`/`edge-bg` when the
 * ledger sits on `bg`).
 */

/** The width of the box the mini sits in (ResizeObserver; `fallback` until measured and in jsdom). */
export function useWidth<T extends HTMLElement>(fallback: number, max = 360): [RefObject<T | null>, number] {
  const ref = useRef<T>(null);
  const [w, setW] = useState(fallback);
  useEffect(() => {
    const el = ref.current;
    if (!el || typeof ResizeObserver === "undefined") return;
    const ro = new ResizeObserver(([e]) => {
      const next = Math.round(Math.min(max, e.contentRect.width));
      if (next > 0) setW(next);
    });
    ro.observe(el);
    return () => ro.disconnect();
  }, [max]);
  return [ref, w];
}

/** A wide mini: measures its column and hands the width to the drawing. */
export function Measured({ children, fallback = 300, max = 360 }: { children: (w: number) => ReactNode; fallback?: number; max?: number }) {
  const [ref, w] = useWidth<HTMLSpanElement>(fallback, max);
  return (
    <span ref={ref} className="v4-measure">
      {children(w)}
    </span>
  );
}

/** #319: the room right of a chart for its end label: 10 px beside the last point, and a label that grows with the browser's text. `px` is the room at the usual size. */
export const endGutter = (px: number): number =>
  typeof document === "undefined" ? px : 10 + ((px - 10) * (parseFloat(getComputedStyle(document.documentElement).fontSize) || 16)) / 16;

type Frame = { w: number; h: number; wide?: boolean };
const barW = (w: number, n: number, wide = false) => Math.max(2, Math.min(wide ? 14 : 8, w / Math.max(1, n) / 2));

/** Presteren: weekly load bars, zero-based, solid `load` on the "je normale week" band; this week = 2.5 pt ink cap. */
export function WeekBarsMini({ values, low, high, w, h, wide = false }: { values: number[]; low: number | null; high: number | null } & Frame) {
  const n = values.length;
  const max = Math.max(1, high ?? 0, ...values) * 1.12;
  const y = (v: number) => h - (v / max) * h;
  const bw = barW(w, n, wide);
  const step = n > 1 ? (w - bw) / (n - 1) : 0;
  const band = low != null && high != null && high > 0;
  return (
    <svg viewBox={`0 0 ${w} ${h}`} width={w} height={h} className="v3-mini v4-mini m-load" aria-hidden="true">
      {band && (
        <>
          <rect x="0" y={y(high)} width={w} height={Math.max(0, y(low) - y(high))} className="v3-band" />
          <line x1="0" x2={w} y1={y(high)} y2={y(high)} className="v3-edge" />
          <line x1="0" x2={w} y1={y(low)} y2={y(low)} className="v3-edge" />
        </>
      )}
      {values.map((v, i) =>
        v > 0 ? (
          <Fragment key={i}>
            <rect x={i * step} y={y(v)} width={bw} height={h - y(v)} className="v3-fill" />
            {i === n - 1 && <rect x={i * step - 2} y={y(v) - 3} width={bw + 4} height="2.5" className="v3-cap" />}
          </Fragment>
        ) : null,
      )}
      <line x1="0" x2={w} y1={h - 0.5} y2={h - 0.5} className="v3-axis" />
    </svg>
  );
}

/** The "now" mark of a line: shape r 5, a 2 pt ring in the ground colour, a 1.5 pt ink outline (§6 rule 6). */
function NowMark({ shape, x, y }: { shape: "ci" | "di" | "tr"; x: number; y: number }) {
  if (shape === "di") return <rect x={x - 5} y={y - 5} width="10" height="10" transform={`rotate(45 ${x} ${y})`} className="v4-now" />;
  if (shape === "tr") return <path d={`M${x} ${y - 6} L${x + 6} ${y + 5} L${x - 6} ${y + 5} Z`} className="v4-now" />;
  return (
    <>
      <circle cx={x} cy={y} r="7" className="v4-ring" />
      <circle cx={x} cy={y} r="5" className="v4-now" />
    </>
  );
}

/** Herstel: the key metric's 7-night line on its band, NO per-night dots; pending = dashed hollow ink ring on the baseline. */
export function BandLineMini({
  values,
  low,
  high,
  w,
  h,
  shape = "ci",
  pending = false,
}: { values: (number | null)[]; low: number | null; high: number | null; shape?: "ci" | "di" | "tr"; pending?: boolean } & Frame) {
  const vals = pending ? values.slice(0, -1) : values;
  const known = vals.filter((v): v is number => v != null);
  const lo0 = Math.min(...known, low ?? Infinity);
  const hi0 = Math.max(...known, high ?? -Infinity);
  const span = Number.isFinite(lo0) && Number.isFinite(hi0) ? Math.max(1, hi0 - lo0) : 1;
  const lo = (Number.isFinite(lo0) ? lo0 : 0) - span * 0.12;
  const hi = (Number.isFinite(hi0) ? hi0 : 1) + span * 0.12;
  const n = values.length;
  const pad = 6;
  const x = (i: number) => pad + (i * (w - 2 * pad)) / Math.max(1, n - 1);
  const y = (v: number) => h - ((v - lo) / (hi - lo)) * h;
  const pts = vals.map((v, i) => (v == null ? null : `${x(i).toFixed(1)},${y(v).toFixed(1)}`)).filter(Boolean).join(" ");
  const last = vals.length - 1;
  const lastV = vals[last];
  return (
    <svg viewBox={`0 0 ${w} ${h}`} width={w} height={h} className="v3-mini v4-mini" aria-hidden="true">
      {low != null && high != null && (
        <>
          <rect x="0" y={y(high)} width={w} height={Math.max(0, y(low) - y(high))} className="v3-band" />
          <line x1="0" x2={w} y1={y(high)} y2={y(high)} className="v3-edge" />
          <line x1="0" x2={w} y1={y(low)} y2={y(low)} className="v3-edge" />
        </>
      )}
      {known.length > 1 && <polyline points={pts} className="v3-stroke" />}
      {pending ? <circle cx={x(n - 1)} cy={h - 5} r="4.5" className="v3-pending" /> : lastV != null ? <NowMark shape={shape} x={x(last)} y={y(lastV)} /> : null}
    </svg>
  );
}

/**
 * Slaap: each night against THAT night's need (`last7[].needMinutes`): a 1.5 pt ink "nodig" rule, bars down = short,
 * up = more; span ≥ 120 min down / 30 up, so a normal week never looks like a collapse. Last night = ink cap at the bar
 * end; pending = dashed hollow ink ring on the rule. Nights without a need are skipped (no bar).
 */
export function SleepNeedMini({ nights, w, h, pending = false, wide = false }: { nights: { sleep: number | null; need: number | null }[]; pending?: boolean } & Frame) {
  const diffs = nights.map((d) => (d.sleep != null && d.need != null ? d.sleep - d.need : null));
  const shown = pending ? diffs.slice(0, -1) : diffs;
  const known = shown.filter((d): d is number => d != null);
  const down = Math.max(120, ...known.map((d) => -d));
  const up = Math.max(30, ...known);
  const s = h / (up + down);
  const zero = up * s;
  const n = nights.length;
  const bw = barW(w, n, wide);
  const step = n > 1 ? (w - bw) / (n - 1) : 0;
  return (
    <svg viewBox={`0 0 ${w} ${h}`} width={w} height={h} className="v3-mini v4-mini m-sleep" aria-hidden="true">
      {shown.map((d, i) => {
        if (d == null) return null;
        const hh = Math.max(1.5, Math.abs(d) * s);
        const yy = d < 0 ? zero : zero - hh;
        return (
          <Fragment key={i}>
            <rect x={i * step} y={yy} width={bw} height={hh} className="v3-fill" />
            {!pending && i === n - 1 && <rect x={i * step - 2} y={d < 0 ? zero + hh : zero - hh - 2.5} width={bw + 4} height="2.5" className="v3-cap" />}
          </Fragment>
        );
      })}
      <line x1="0" x2={w} y1={zero} y2={zero} className="v4-needrule" />
      {pending && <circle cx={(n - 1) * step + bw / 2} cy={zero} r="4.5" className="v3-pending" />}
    </svg>
  );
}

/** The 14 pt caption under a mini: span (wide only) left, the reference key right ("▭ je normaal" / "— nodig"). */
export function MiniCaption({ span, normal, need }: { span?: string; normal?: string; need?: string }) {
  return (
    <small className="v4-capt">
      {span && <span className="v4-capt-span">{span}</span>}
      {normal && (
        <span className="v4-key">
          <svg width="14" height="8" aria-hidden="true">
            <rect x="0.5" y="0.5" width="13" height="7" className="v4-key-band" />
          </svg>
          {normal}
        </span>
      )}
      {need && (
        <span className="v4-key">
          <svg width="10" height="8" aria-hidden="true">
            <line x1="0" x2="10" y1="4" y2="4" className="v4-key-need" />
          </svg>
          {need}
        </span>
      )}
    </small>
  );
}
