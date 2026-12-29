"use client";

import { useEffect, useMemo, useRef, useState } from "react";
import { useT } from "@/components/i18n/LangProvider";
import type { EnergyDay, EnergyMoment, EnergyQuestion } from "@/lib/api";
import { chartAlt, chartSpots, DOT_PX, lineRuns, LANE_PX, linePoints, MARKER_PX, minutesOfDay, hhmm, questionAloud, runPath, type Words } from "@/lib/energy";
import { fill } from "@/lib/planWords";
import { EnergyIcon, QuestionSign } from "./EnergyIcons";
import "./day.css";

/** Fewer line points than this and there is no plot: the panel holds only the list (design section 3.3). */
export const MIN_PLOT_POINTS = 3;

/** Whether a day has enough line to draw (the same rule the panel uses). */
export const hasPlot = (day: EnergyDay): boolean => linePoints(day.curve.points, day.date).length >= MIN_PLOT_POINTS;

/**
 * The simple chart (design section 3.3): one line on 0-100 for 00:00-24:00 (a gap of more than an hour breaks it), the limit as one
 * dashed line named in a key above the plot, a dot for now on today, and one big icon marker per moment (stacked with a
 * stem when close). The SVG holds only lines; the markers are real buttons placed after the text alternative, which is the
 * figure's caption (the drawing itself is hidden from a screen reader).
 */
export function EnergyPlot({
  day,
  yesterday,
  questions,
  nameOf,
  iconOf,
  onOpen,
  onAsk,
  onMore,
}: {
  day: EnergyDay;
  yesterday: boolean;
  /** The questions shown (ADR 0034 section 20.14): a dot each, where there is room. */
  questions: readonly EnergyQuestion[];
  nameOf: (m: EnergyMoment) => string;
  iconOf: (m: EnergyMoment) => Parameters<typeof EnergyIcon>[0]["name"];
  onOpen: (m: EnergyMoment) => void;
  onAsk: (q: EnergyQuestion) => void;
  /** The count marker ("+N") sends the person to the day's list, where every moment has its row. */
  onMore: () => void;
}) {
  const { energy } = useT();
  const e = energy.words as Words;
  const pts = useMemo(() => linePoints(day.curve.points, day.date), [day.curve.points, day.date]);
  const { source, firstOwnAt } = day.curve;
  const runs = useMemo(
    () => lineRuns(pts, source, firstOwnAt === undefined ? undefined : firstOwnAt === null ? null : minutesOfDay(firstOwnAt, day.date)),
    [pts, source, firstOwnAt, day.date],
  );
  const lines = runs.filter((r) => r.length > 1);
  const dots = runs.filter((r) => r.length === 1).map((r) => r[0]);
  const figure = useRef<HTMLElement>(null);
  const [size, setSize] = useState({ w: 320, h: 168 });
  useEffect(() => {
    const el = figure.current;
    if (!el || typeof ResizeObserver === "undefined") return;
    const ro = new ResizeObserver(() => setSize({ w: el.clientWidth || 320, h: el.clientHeight || 168 }));
    ro.observe(el);
    return () => ro.disconnect();
  }, []);
  const last = pts[pts.length - 1];
  const nowAt = day.now && !yesterday && last ? { left: (minutesOfDay(day.now.at, day.date) / 1440) * 100, top: 100 - day.now.level } : null;
  const spots = chartSpots(day.moments, questions, runs, day.date, size.w, size.h, nowAt ? minutesOfDay(day.now?.at ?? "", day.date) : null);
  const names = [...day.moments].sort((a, b) => a.at.localeCompare(b.at)).map(nameOf);
  const alt = chartAlt(
    e,
    day,
    yesterday,
    names,
    [...questions].sort((a, b) => a.start.localeCompare(b.start)).map((q) => hhmm(q.start)),
  );
  return (
    <>
      <p className="ed-limitkey">
        <svg viewBox="0 0 30 4" aria-hidden="true">
          <line x1="0" y1="2" x2="30" y2="2" />
        </svg>
        {fill(e["energy.threshold.label"], { n: day.threshold })}
      </p>
      <figure className="ed-chart" ref={figure}>
        <svg className="ed-plot" viewBox="0 0 100 100" preserveAspectRatio="none" aria-hidden="true">
          <line className="ed-base" x1="0" y1="100" x2="100" y2="100" />
          <line className="ed-limit" x1="0" y1={100 - day.threshold} x2="100" y2={100 - day.threshold} />
          {lines.map((run, i) => (
            <path key={i} className="ed-line" d={runPath(run)} />
          ))}
        </svg>
        {dots.map((p) => (
          <span key={p.x} className="ed-dot" aria-hidden="true" style={{ left: `${(p.x / 1440) * 100}%`, top: `${100 - p.level}%` }} />
        ))}
        {nowAt && <span className={`ed-nowdot${day.now?.stale ? " ed-hollow" : ""}`} aria-hidden="true" style={{ left: `${nowAt.left}%`, top: `${nowAt.top}%` }} />}
        <figcaption className="ed-sr">{alt}</figcaption>
        {spots.map((s) => {
          if (s.kind === "dot") {
            // a question's dot: the same places as a marker, its own sign; in a data gap it rests on the base line
            const dy = s.gap ? `calc(100% - ${DOT_PX / 2}px + ${s.dy}px)` : `calc(${s.top}% + ${s.dy}px)`;
            return (
              <span key={`q-${s.question.id}`} className="ed-spot">
                {s.place !== "line" && (
                  <span className="ed-stem" aria-hidden="true" style={{ left: `${s.left}%`, top: s.dy < 0 ? `calc(${s.gap ? `100% - ${DOT_PX / 2}px` : `${s.top}%`} - ${LANE_PX}px)` : `${s.top}%`, height: `${LANE_PX + (s.gap ? DOT_PX / 2 : 0)}px` }} />
                )}
                <button type="button" className="ed-qdot" aria-haspopup="dialog" aria-label={questionAloud(e, s.question)} style={{ left: `${s.left}%`, top: dy }} onClick={() => onAsk(s.question)}>
                  <QuestionSign />
                </button>
              </span>
            );
          }
          // a marker in a data gap rests on the base line (its bottom edge on it); the others sit on the line, lane 1 a hit area away
          const y = s.gap ? `calc(100% - ${MARKER_PX / 2}px)` : `calc(${s.top}% + ${s.dy}px)`;
          const count = s.more > 1;
          return (
            <span key={s.moment.id} className="ed-spot">
              {s.lane === 1 && !s.gap && (
                <span className="ed-stem" aria-hidden="true" style={{ left: `${s.left}%`, top: s.dy < 0 ? `calc(${s.top}% - ${LANE_PX}px)` : `${s.top}%`, height: `${LANE_PX}px` }} />
              )}
              <button
                type="button"
                className={`ed-marker${count ? " ed-count" : ""}`}
                aria-label={count ? fill(e["energy.moments.more"], { n: s.more }) : fill(e["energy.marker.label"], { category: nameOf(s.moment), time: hhmm(s.moment.at) })}
                style={{ left: `${s.left}%`, top: y }}
                onClick={() => (count ? onMore() : onOpen(s.moment))}
              >
                {count ? <span aria-hidden="true">+{s.more}</span> : <EnergyIcon name={iconOf(s.moment)} />}
              </button>
            </span>
          );
        })}
      </figure>
      <div className="ed-axis" aria-hidden="true">
        <span style={{ left: "25%" }}>06:00</span>
        <span style={{ left: "50%" }}>12:00</span>
        <span style={{ left: "75%" }}>18:00</span>
      </div>
    </>
  );
}
