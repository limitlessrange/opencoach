"use client";

import { useT } from "@/components/i18n/LangProvider";
import { endGutter, Measured } from "@/components/status/Minis";
import type { StrengthExercise } from "@/lib/api";
import { formatNumber } from "@/lib/format";
import { wholeRange } from "@/lib/rangeText";
import { shortDate } from "@/lib/status";
import { formatKg } from "@/lib/strength";
import "@/components/status/status.css";

/** Minimum sessions for a chart (system.md section 6 rule 11): below it, text instead. */
export const MIN_SESSIONS = 3;
const GUTTER = 58; // room for the end label "648 kg" (v4 section 6 rule 9 asks 46; the unit needs a little more)
const DAY_MS = 86_400_000;

type Point = { t: number; value: number };

const day = (iso: string) => new Date(`${iso}T12:00:00Z`).getTime();

/** x over the asked range, or from the first session when that comes later (`Sinds 26 sep`); as in the app. */
function xScale(from: number, to: number, plot: number) {
  return (t: number) => 4 + ((Math.min(Math.max(t, from), to) - from) / Math.max(DAY_MS, to - from)) * (plot - 8);
}

/** Top weight: 2 pt ink line, small dots per session, "now" ringed, planned dashed underneath, END labelled in ink. */
function TopLine({ points, planned, from, to, h, kg }: { points: Point[]; planned: Point[]; from: number; to: number; h: number; kg: (v: string) => string }) {
  const values = [...points, ...planned].map((p) => p.value);
  const rawLo = Math.min(...values);
  const rawHi = Math.max(...values);
  const pad = Math.max(1, rawHi - rawLo) * 0.12; // y-domain = union(data, planned) +- 12 % (v4 section 6 rule 5)
  const lo = rawLo - pad;
  const hi = rawHi + pad;
  const last = points[points.length - 1];
  const start = points.length >= 2 && points[0].value !== last.value ? points[0] : null; // #202: where the line begins, without the unit
  const lastPlanned = planned[planned.length - 1];
  return (
    <Measured fallback={320} max={2000}>
      {(W) => {
        const w = Math.max(120, W);
        const plot = w - endGutter(GUTTER);
        const x = xScale(from, to, plot);
        const y = (v: number) => 6 + (1 - (v - lo) / (hi - lo)) * (h - 12);
        const line = (ps: Point[]) => ps.map((p) => `${x(p.t).toFixed(1)},${y(p.value).toFixed(1)}`).join(" ");
        const lastY = y(last.value);
        // The planned end label only when it does not collide with the lifted one.
        const plannedLabel = lastPlanned && Math.abs(y(lastPlanned.value) - lastY) >= 14;
        return (
          <span className="v4-chart-box" style={{ height: h }}>
            <svg viewBox={`0 0 ${w} ${h}`} width={w} height={h} aria-hidden="true" className="v3-mini">
              {planned.length > 1 && <polyline points={line(planned)} className="kr-planned" />}
              <polyline points={line(points)} className="v4-inkline" />
              {points.slice(0, -1).map((p) => (
                <circle key={p.t} cx={x(p.t)} cy={y(p.value)} r="2.5" className="v4-inkdot kr-dot" />
              ))}
              <circle cx={x(last.t)} cy={lastY} r="4.5" className="v4-inkdot" />
              <line x1="0" x2={plot} y1={h - 0.5} y2={h - 0.5} className="v3-axis" />
            </svg>
            {start && (
              <span className="kr-startlab num" style={{ left: x(start.t), top: y(start.value) - 4 }}>
                {formatKg(start.value)}
              </span>
            )}
            <span className="v4-endlab num" style={{ left: x(last.t) + 10, top: lastY }}>
              {kg(formatKg(last.value))}
            </span>
            {plannedLabel && (
              <span className="v4-endlab num kr-planned-lab" style={{ left: x(lastPlanned.t) + 10, top: y(lastPlanned.value) }}>
                {kg(formatKg(lastPlanned.value))}
              </span>
            )}
          </span>
        );
      }}
    </Measured>
  );
}

/** Volume per session: ink bars from 0 (a sum per session is a bar, not a line), <= 8 px phone / 14 px wide, end labelled. */
function VolumeBars({ points, from, to, h, kg }: { points: Point[]; from: number; to: number; h: number; kg: (v: string) => string }) {
  const max = Math.max(1, ...points.map((p) => p.value)) * 1.12;
  const last = points[points.length - 1];
  return (
    <Measured fallback={320} max={2000}>
      {(W) => {
        const w = Math.max(120, W);
        const plot = w - endGutter(GUTTER);
        // Ink budget (v4 section 6 rule 2): bar <= 8 px phone / 14 px wide AND gap >= bar between the closest sessions.
        const probe = xScale(from, to, plot);
        const closest = points.slice(1).reduce((m, p, i) => Math.min(m, probe(p.t) - probe(points[i].t)), plot);
        const bw = Math.max(2, Math.min(w >= 600 ? 14 : 8, closest / 2));
        const x = xScale(from, to, plot - bw);
        const y = (v: number) => h - (v / max) * h;
        return (
          <span className="v4-chart-box" style={{ height: h }}>
            <svg viewBox={`0 0 ${w} ${h}`} width={w} height={h} aria-hidden="true" className="v3-mini">
              {points.map((p) => (
                <rect key={p.t} x={x(p.t)} y={y(p.value)} width={bw} height={h - y(p.value)} className="kr-bar" />
              ))}
              <line x1="0" x2={plot} y1={h - 0.5} y2={h - 0.5} className="v3-axis" />
            </svg>
            <span className="v4-endlab num" style={{ left: x(last.t) + bw + 8, top: Math.max(8, y(last.value)) }}>
              {kg(formatNumber(last.value))}
            </span>
          </span>
        );
      }}
    </Measured>
  );
}

/**
 * v4 section 6 for strength (ADR 0015 section 6): two cards, as in the app. Top weight (ink line, the planned weight of the
 * Garmin workout dashed) and volume per session (ink bars), each with a one-line takeaway and its end labelled; both on
 * the same range, so the small multiples share an x axis. Below 3 sessions: a sentence instead.
 */
export function StrengthCharts({ exercise, span, busy = false }: { exercise: StrengthExercise; span: string; busy?: boolean }) {
  const { strength } = useT();
  const t = strength.exercisePage;
  const { sessions } = exercise;
  const from = day(exercise.from);
  const to = Math.max(day(exercise.to), from + DAY_MS);
  const top: Point[] = sessions.flatMap((s) => (s.topKg === null ? [] : [{ t: day(s.date), value: s.topKg }]));
  const planned: Point[] = sessions.flatMap((s) => (s.plannedKg === null ? [] : [{ t: day(s.date), value: s.plannedKg }]));
  const volume: Point[] = sessions.map((s) => ({ t: day(s.date), value: s.volumeKg }));
  const plannedSame = planned.length > 0 && sessions.every((s) => s.plannedKg === null || s.plannedKg === s.topKg);
  // #202: sessions that start later than the asked range say since when, in place of the range, and the axis starts there too:
  // the label stands under its left edge
  const firstDate = sessions.map((s) => s.date).sort()[0];
  const late = firstDate !== undefined && firstDate > exercise.from;
  const axisFrom = late ? day(firstDate) : from;
  const caption = (
    <small className="v4-capt kr-capt">
      <span>{late ? t.since(shortDate(firstDate)) : wholeRange(`${shortDate(exercise.from)} – ${shortDate(exercise.to)}`)}</span>
    </small>
  );
  const first = top[0];
  const last = top[top.length - 1];
  const lastVolume = volume[volume.length - 1];
  return (
    <div className="kr-charts" aria-busy={busy}>
      {top.length > 0 && (
        <section className="v3-panel v3-card kr-chart" aria-label={t.chartLabel(t.topTitle, span)}>
          <h2 className="v4-card-h">{t.topTitle}</h2>
          {top.length < MIN_SESSIONS ? (
            <p className="v4-take">{t.tooFew}</p>
          ) : (
            <>
              <p className="v4-take">
                {first.value === last.value ? t.topSteady(formatKg(last.value)) : t.topTakeaway(formatKg(first.value), formatKg(last.value))}
              </p>
              <div className="v4-chart" role="img" aria-label={t.topSpoken(formatKg(first.value), formatKg(last.value), top.length)}>
                <TopLine points={top} planned={planned} from={axisFrom} to={to} h={96} kg={strength.kg} />
              </div>
              <div className="kr-capt-row">
                {caption}
                {planned.length > 0 && (
                  <small className="v4-capt kr-key">
                    <span className="kr-dash" aria-hidden="true" /> {plannedSame ? t.plannedSame : t.planned}
                  </small>
                )}
              </div>
            </>
          )}
        </section>
      )}
      <section className="v3-panel v3-card kr-chart" aria-label={t.chartLabel(t.volumeTitle, span)}>
        <h2 className="v4-card-h">{t.volumeTitle}</h2>
        {volume.length < MIN_SESSIONS ? (
          <p className="v4-take">{t.tooFew}</p>
        ) : (
          <>
            <p className="v4-take">{t.volumeTakeaway(formatNumber(lastVolume.value))}</p>
            <div className="v4-chart" role="img" aria-label={t.volumeSpoken(formatNumber(lastVolume.value), volume.length)}>
              <VolumeBars points={volume} from={axisFrom} to={to} h={72} kg={strength.kg} />
            </div>
            <div className="kr-capt-row">{caption}</div>
          </>
        )}
      </section>
    </div>
  );
}
