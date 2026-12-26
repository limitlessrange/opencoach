import { Fragment, type ReactNode } from "react";
import type { BodySeverity, SpotDay } from "@/lib/api";
import { keepRanges } from "@/lib/rangeText";
import type { Rich } from "@/lib/status";
import { weekdayShort } from "@/lib/status";
import { MetricMark, SeverityMark } from "@/components/v2/Marks";

/** Rich text from lib/status: plain runs, bold words, metric marks and severity marks. */
export function RichText({ rich }: { rich: Rich }) {
  // D89: a mark and the start of the text after it (leading spaces + first word) share one no-wrap span, so the mark
  // never ends a line; the rest of that part follows outside the span. textContent and spoken text are unchanged.
  const out: ReactNode[] = [];
  for (let i = 0; i < rich.length; i++) {
    const p = rich[i];
    if (typeof p === "string") out.push(<Fragment key={i}>{keepRanges(p)}</Fragment>);
    else if ("b" in p) out.push(<b key={i}>{p.b}</b>);
    else if ("ib" in p) out.push(<span key={i} className="v3-ib">{p.ib}</span>);
    else {
      const mark = "mark" in p ? <MetricMark metric={p.mark} /> : <SeverityMark severity={p.sev} />;
      const next = rich[i + 1];
      const nextText = typeof next === "string" ? next : next && "b" in next ? next.b : null;
      if (nextText === null) {
        out.push(<Fragment key={i}>{mark}</Fragment>);
        continue;
      }
      const head = /^ *[^ ]*/.exec(nextText)?.[0] ?? nextText;
      const rest = nextText.slice(head.length);
      const bold = typeof next !== "string";
      out.push(
        <Fragment key={i}>
          <span className="mk-join">
            {mark}
            {bold ? <b>{head}</b> : head}
          </span>
          {rest !== "" && (bold ? <b>{rest}</b> : rest)}
        </Fragment>,
      );
      i++;
    }
  }
  return <>{out}</>;
}

/** One step profile of the stair: from the baseline up to step k (8.5 wide, 4 high per step). */
function profile(k: number): string {
  let p = "M0,17 V13";
  for (let i = 0; i < k; i++) {
    p += ` H${(i + 1) * 8.5}`;
    if (i < k - 1) p += ` V${13 - 4 * (i + 1)}`;
  }
  return `${p} V17 Z`;
}

/**
 * §6 StairGlyph: ONE connected staircase (4 steps) on a 1.5 pt ink baseline, outline in `edge` on `surface2`, filled ink up
 * to today's step; 0 = outline only ("Advies volgt"). Always shown beside its word; spoken "Advies: …, stap n van 4".
 */
export function StairGlyph({ step, label, size = 1, decorative = false }: { step: number; label: string; size?: number; decorative?: boolean }) {
  return (
    <svg
      className="v3-stair"
      viewBox="0 0 34 18.5"
      style={{ width: `calc(${Math.round(34 * size)} * var(--gl))`, height: `calc(${Math.round(18 * size)} * var(--gl))` }}
      {...(decorative ? { "aria-hidden": true, focusable: false } : { role: "img", "aria-label": label })}
      data-step={step}
    >
      <path d={profile(4)} className="v3-stair-out" />
      {step > 0 && <path d={profile(Math.min(4, step))} className="v3-stair-on" />}
      <line x1="0" x2="34" y1="17.75" y2="17.75" className="v3-stair-base" />
    </svg>
  );
}

// ------------------------------------------------------------------ mini trends (§7 MiniTrend; no axes, no numbers)

type Size = { w: number; h: number };

/** Presteren: weekly load bars, zero-based, solid `load` on "je normale week" band; this week = 2.5 pt ink cap. */
export function WeekBars({ values, low, high, w, h }: { values: number[]; low: number | null; high: number | null } & Size) {
  const vmax = Math.max(1, ...values, high ?? 0) * 1.12;
  const n = Math.max(1, values.length);
  const gap = w / n;
  const bw = Math.min(14, gap * 0.55);
  const y = (v: number) => h - 2 - (v / vmax) * (h - 8);
  return (
    <svg viewBox={`0 0 ${w} ${h}`} width={w} height={h} className="v3-mini m-load" aria-hidden="true" preserveAspectRatio="none">
      {low != null && high != null && high > 0 && (
        <>
          <rect x="0" y={y(high)} width={w} height={Math.max(0, y(low) - y(high))} rx="2" className="v3-band" />
          <line x1="0" x2={w} y1={y(high)} y2={y(high)} className="v3-edge" />
          <line x1="0" x2={w} y1={y(low)} y2={y(low)} className="v3-edge" />
        </>
      )}
      {values.map((v, i) => {
        const x = gap * i + (gap - bw) / 2;
        return v > 0 ? (
          <Fragment key={i}>
            <rect x={x} y={y(v)} width={bw} height={h - 2 - y(v)} rx="1" className="v3-fill" />
            {i === n - 1 && <rect x={x - 1.5} y={y(v) - 3} width={bw + 3} height="2.5" rx="1" className="v3-cap" />}
          </Fragment>
        ) : null;
      })}
      <line x1="0" x2={w} y1={h - 1.5} y2={h - 1.5} className="v3-axis" />
    </svg>
  );
}

/** Herstel: 7-night band line; today = the big metric shape, or the dashed hollow mark while the night is pending. */
export function BandLine({
  values,
  low,
  high,
  w,
  h,
  shape = "ci",
  pending = false,
}: { values: (number | null)[]; low: number | null; high: number | null; shape?: "ci" | "di" | "tr"; pending?: boolean } & Size) {
  const vals = pending ? values.slice(0, -1) : values;
  const known = vals.filter((v): v is number => v != null);
  const lo = Math.min(...known, low ?? Infinity);
  const hi = Math.max(...known, high ?? -Infinity);
  const pad = Math.max(2, (hi - lo) * 0.25);
  const vmin = lo - pad;
  const vmax = hi + pad;
  const n = values.length;
  const x = (i: number) => 6 + (i * (w - 16)) / Math.max(1, n - 1);
  const y = (v: number) => h - 5 - ((v - vmin) / Math.max(1e-6, vmax - vmin)) * (h - 10);
  const pts = vals.map((v, i) => (v == null ? null : `${x(i).toFixed(1)},${y(v).toFixed(1)}`)).filter(Boolean).join(" ");
  const last = vals.length - 1;
  const lastV = vals[last];
  return (
    <svg viewBox={`0 0 ${w} ${h}`} width={w} height={h} className="v3-mini" aria-hidden="true">
      {low != null && high != null && (
        <>
          <rect x="0" y={y(high)} width={w} height={Math.max(0, y(low) - y(high))} rx="2" className="v3-band" />
          <line x1="0" x2={w} y1={y(high)} y2={y(high)} className="v3-edge" />
          <line x1="0" x2={w} y1={y(low)} y2={y(low)} className="v3-edge" />
        </>
      )}
      {known.length > 0 && <polyline points={pts} className="v3-stroke" />}
      {vals.map((v, i) => (v != null && (pending || i < last) ? <circle key={i} cx={x(i)} cy={y(v)} r="1.9" className="v3-fill" /> : null))}
      {pending ? (
        <circle cx={x(n - 1)} cy={h / 2} r="4.5" className="v3-pending" />
      ) : lastV != null ? (
        <ShapeMark shape={shape} x={x(last)} y={y(lastV)} r={4.5} />
      ) : null}
    </svg>
  );
}

export function ShapeMark({ shape, x, y, r }: { shape: "ci" | "di" | "tr" | "sq"; x: number; y: number; r: number }) {
  if (shape === "di") return <polygon points={`${x},${y - r * 1.25} ${x + r * 1.25},${y} ${x},${y + r * 1.25} ${x - r * 1.25},${y}`} className="v3-mark" />;
  if (shape === "tr") return <polygon points={`${x},${y - r * 1.2} ${x + r * 1.2},${y + r} ${x - r * 1.2},${y + r}`} className="v3-mark" />;
  if (shape === "sq") return <rect x={x - r} y={y - r} width={2 * r} height={2 * r} rx="1.5" className="v3-mark" />;
  return <circle cx={x} cy={y} r={r} className="v3-mark" />;
}

/** Slaap: 7 sleep bars + the dashed ink "nodig" rule; tonight pending = a dashed hollow bar at the need. */
export function SleepBars({ values, need, w, h, pending = false }: { values: (number | null)[]; need: number | null; pending?: boolean } & Size) {
  const vals = pending ? values.slice(0, -1) : values;
  const n = vals.length + (pending ? 1 : 0);
  const vmax = Math.max(540, ...vals.map((v) => v ?? 0), need ?? 0);
  const gap = w / Math.max(1, n);
  const bw = Math.min(12, gap * 0.55);
  const y = (v: number) => h - 2 - (v / vmax) * (h - 6);
  const lastX = gap * (n - 1) + (gap - bw) / 2;
  const lastV = vals[vals.length - 1];
  return (
    <svg viewBox={`0 0 ${w} ${h}`} width={w} height={h} className="v3-mini m-sleep" aria-hidden="true" preserveAspectRatio="none">
      {vals.map((v, i) =>
        v != null && v > 0 ? <rect key={i} x={gap * i + (gap - bw) / 2} y={y(v)} width={bw} height={h - 2 - y(v)} rx="1.5" className="v3-fill" /> : null,
      )}
      {pending && need != null && <rect x={lastX} y={y(need)} width={bw} height={h - 2 - y(need)} rx="1.5" className="v3-pending" />}
      {!pending && lastV != null && lastV > 0 && <rect x={lastX - 1.5} y={y(lastV) - 3} width={bw + 3} height="2.5" rx="1" className="v3-cap" />}
      {need != null && <line x1="0" x2={w} y1={y(need)} y2={y(need)} className="v3-need" />}
      <line x1="0" x2={w} y1={h - 1.5} y2={h - 1.5} className="v3-axis" />
    </svg>
  );
}

/** Evening Slaap & stress: Body Battery today (0–100), today's sessions as `band` blocks, "nu" = the big triangle. */
export function BbDay({ points, blocks, w, h }: { points: { ts: string; level: number }[]; blocks: { start: string; end: string }[] } & Size) {
  if (points.length === 0) return null;
  const t = (iso: string) => new Date(iso).getTime();
  const t0 = t(points[0].ts);
  const t1 = Math.max(t(points[points.length - 1].ts), t0 + 3600_000);
  const x = (iso: string) => 4 + ((t(iso) - t0) / (t1 - t0)) * (w - 12);
  const y = (v: number) => h - 4 - (v / 100) * (h - 10);
  const last = points[points.length - 1];
  return (
    <svg viewBox={`0 0 ${w} ${h}`} width={w} height={h} className="v3-mini m-bb" aria-hidden="true">
      {blocks.map((b, i) => {
        const a = Math.max(4, x(b.start));
        const z = Math.min(w - 4, x(b.end));
        return z > a ? <rect key={i} x={a} y="2" width={z - a} height={h - 6} rx="1.5" className="v3-sess" /> : null;
      })}
      <polyline points={points.map((p) => `${x(p.ts).toFixed(1)},${y(p.level).toFixed(1)}`).join(" ")} className="v3-stroke" />
      <ShapeMark shape="tr" x={x(last.ts)} y={y(last.level)} r={4.2} />
      <line x1="0" x2={w} y1={y(0)} y2={y(0)} className="v3-axis" />
    </svg>
  );
}

const SEV_RANK: Record<BodySeverity, number> = { BAD: 0, MODERATE: 1, MILD: 2 };

/** One SeverityMark in SVG: ring = licht, half = matig, full = ernstig; dashed hollow = pending. */
export function SevDot({ severity, x, y, r = 5, pending = false }: { severity: BodySeverity | "GONE" | null; x: number; y: number; r?: number; pending?: boolean }) {
  if (pending || severity === null) return <circle cx={x} cy={y} r={r} className="v3-sev-pend" />;
  if (severity === "GONE") return <circle cx={x} cy={y} r={r - 2} className="v3-sev-gone" />;
  if (severity === "BAD") return <circle cx={x} cy={y} r={r} className="v3-sev-full" />;
  return (
    <>
      <circle cx={x} cy={y} r={r - 1} className="v3-sev-ring" />
      {severity === "MODERATE" && <path d={`M${x},${y - r + 1} A${r - 1},${r - 1} 0 0 0 ${x},${y + r - 1} Z`} className="v3-sev-half" />}
    </>
  );
}

/**
 * §7 HealMini (wide): one cell per day since onset with that day's SeverityMark, today dashed hollow until answered,
 * the usual end days as `band` with a dashed `edge` start; weekday labels in HTML (no viewBox-scaled text).
 */
export function HealMini({ days, usual, label }: { days: SpotDay[]; usual: { low: number; high: number }; label: string }) {
  const n = Math.max(days.length, usual.high + 1);
  const cw = 24;
  const w = cw * n;
  const h = 22;
  return (
    <span className="v3-healmini" role="img" aria-label={label} style={{ width: w }}>
      <svg viewBox={`0 0 ${w} ${h}`} width={w} height={h} aria-hidden="true">
        <rect x={cw * (usual.low - 1)} y="2" width={cw * (usual.high - usual.low + 1)} height={h - 4} rx="2" className="v3-band" />
        <line x1={cw * (usual.low - 1)} x2={cw * (usual.low - 1)} y1="1" y2={h - 1} className="v3-edge" />
        <line x1="2" x2={w - 2} y1={h / 2} y2={h / 2} className="v3-hair" />
        {days.map((d, i) => {
          const today = i === days.length - 1;
          const sev = d.answer === "GONE" ? "GONE" : d.severity;
          return <SevDot key={d.date} severity={sev} x={cw * i + cw / 2} y={h / 2} pending={today && d.severity === null && d.answer === null} />;
        })}
      </svg>
      <span className="v3-healmini-days" aria-hidden="true">
        {days.map((d, i) => (
          <span key={d.date} style={{ width: cw }} data-today={i === days.length - 1 || undefined}>
            {weekdayShort(d.date)}
          </span>
        ))}
      </span>
    </span>
  );
}

/**
 * v4 §6 day rail (wide row 3, Even checken; only with `usual` and ≥ 2 days, shown from 1000 px by CSS): 16 pt cells
 * day 1 … max(day, usual.high + 1), each day's SeverityMark; today dashed hollow until answered, then filled in the
 * same frame (the last known mark; Weg = the gone mark); "meestal weg" as a bracket above the usual days (no fill: in a rail
 * this low a grey field looked like a day that was not loaded; p1-app-rulings #91, #282), its label right-aligned to the
 * bracket, "dag N" under today. Labels are HTML (never viewBox-scaled SVG text).
 */
export function DayRail({
  days,
  usual,
  answered,
  label,
  usualWord,
  dayWord,
}: {
  days: SpotDay[];
  usual: { low: number; high: number };
  answered: "GONE" | "OTHER" | null;
  label: string;
  usualWord: string;
  dayWord: string;
}) {
  const cw = 16;
  const n = Math.max(days.length, usual.high + 1);
  const w = cw * n;
  // the bracket stands 2 inside the outer usual cells and is 5 high; 2 under it the cells of 16 (the app's DayRailBracket)
  const from = cw * (usual.low - 1) + 2;
  const to = cw * usual.high - 2;
  const cells = 7;
  const h = cells + cw;
  const mid = cells + cw / 2;
  const known = [...days].reverse().find((d) => d.severity !== null)?.severity ?? null;
  const today = days.length - 1;
  return (
    <span className="v4-rail" role="img" aria-label={label}>
      <span className="v4-rail-usual" aria-hidden="true" style={{ width: to }}>
        {usualWord}
      </span>
      <svg viewBox={`0 0 ${w} ${h}`} width={w} height={h} aria-hidden="true">
        <path d={`M${from + 0.5} 5V0.5H${to - 0.5}V5`} className="v4-rail-bracket" />
        <line x1="0" x2={w} y1={mid} y2={mid} className="v3-hair" />
        {days.map((d, i) => {
          const isToday = i === today;
          if (isToday && answered === null && d.answer === null) return <SevDot key={d.date} severity={null} x={cw * i + cw / 2} y={mid} r={5.5} pending />;
          const sev = (isToday && answered === "GONE") || d.answer === "GONE" ? "GONE" : (d.severity ?? (isToday ? known : null));
          if (sev === null) return null; // a day without a row: only the rail line
          return <SevDot key={d.date} severity={sev} x={cw * i + cw / 2} y={mid} r={5.5} />;
        })}
      </svg>
      <span className="v4-rail-day" aria-hidden="true" style={{ left: cw * today + cw / 2 }}>
        {dayWord}
      </span>
    </span>
  );
}

export const sevRank =(s: BodySeverity | null): number => (s ? SEV_RANK[s] : 3);
