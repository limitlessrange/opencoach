"use client";

import { useWidth } from "@/components/week/useWidth";
import type { TargetHistoryDay } from "@/lib/api";
import { formatDayShort, formatNumber } from "@/lib/format";
import { kcalN, nb, weekSummaries } from "@/lib/food";
import { useF } from "./useF";
import "./food.css";

const LANE = 14;
const WIDE_AT = 480;
/** The narrowest plot that still keeps its labels beside it at a bigger browser text (eight weeks at 3 px a day). */
const MIN_PLOT = 168;
/** ADR 0022 section 10 `target.rounded`: the daily target is rounded to 10 kcal. */
const TARGET_ROUNDING = 10;

/**
 * A series end label in the right gutter. Never truncated (D81 section 2, food.md 9): when "gem. verbrand 2.560" does not fit
 * the gutter it wraps between the name and the number ("gem. verbrand" over "2.560"). The number keeps its unit (no-break space).
 */
function EndLabel({ text, left, top, width }: { text: string; left: number; top: number; width: number }) {
  const cut = text.lastIndexOf(" ");
  return (
    <span className="ft-end ft-end-wrap" style={{ left, top, width }}>
      {cut < 0 ? (
        text
      ) : (
        <>
          <span className="ft-end-part">{text.slice(0, cut)}</span> <span className="ft-end-part">{text.slice(cut + 1)}</span>
        </>
      )}
    </span>
  );
}

/** One y scale: the domain of `values` plus 12 % of its range at both ends (system.md section 6, rule 5). */
function scale(values: number[], top: number, height: number): (v: number) => number {
  const lo = Math.min(...values);
  const hi = Math.max(...values);
  const pad = (hi - lo) * 0.12 || Math.max(Math.abs(hi) * 0.05, 1);
  return (v) => top + (1 - (v - (lo - pad)) / (hi - lo + 2 * pad)) * height;
}

/** Labels at the end of a series, stacked when they would touch (< one line of `line` px apart). */
function stack(labels: { y: number; text: string; key: string }[], line: number): { y: number; text: string; key: string }[] {
  const sorted = [...labels].sort((a, b) => a.y - b.y);
  for (let i = 1; i < sorted.length; i++) if (sorted[i].y - sorted[i - 1].y < line) sorted[i] = { ...sorted[i], y: sorted[i - 1].y + line };
  return sorted;
}

/**
 * "De laatste 8 weken" (food.md 9, D62 as amended): complete days = ink dots on each day's target dash (2 pt ink),
 * expenditure = a solid 1 pt ink2 step line (its end label is the only one), incomplete days = hollow ink3 dots in the lane under the baseline (never at their value), then the weight
 * as a small multiple on the same x positions. No hue, no valence. Both plots are aria-hidden; a hidden list per week follows.
 * Labels are HTML at a fixed size (never SVG text).
 */
export function HistoryChart({ days, noGarmin = false }: { days: TargetHistoryDay[]; noGarmin?: boolean }) {
  const { f } = useF();
  // ADR 0033 E42/E47 (O3 fix 2 C5): for mode != CONNECTED only Garmin's burned calories (source GARMIN) are hidden; ADAPTIVE
  // (learned from the person's own intake and weigh-ins) and BODY days are drawn in every mode.
  const shownExp = (d: TargetHistoryDay): number | null => (noGarmin && d.source === "GARMIN" ? null : d.expenditureKcal);
  // E44 (C2): without a Garmin, a line that equals the target on every drawn day (no deficit, surplus or adjustment; the
  // target is the estimate rounded to 10 kcal) says nothing the dashes do not: neither the line nor its key entry is drawn.
  const drawnExp = days.filter((d) => shownExp(d) !== null);
  const sameAsTarget = noGarmin && drawnExp.length > 0 && drawnExp.every((d) => d.targetKcal !== null && Math.abs((shownExp(d) as number) - d.targetKcal) <= TARGET_ROUNDING / 2);
  const expOf = (d: TargetHistoryDay): number | null => (sameAsTarget ? null : shownExp(d));
  // E44: BODY days are keyed and labelled with their own words ("wat je verbrandt (geschat)", "geschat 2.140"), never the
  // ledger's long sentence; the newest drawn day decides (it is the one the end label sits on).
  const lastExpDay = [...days].reverse().find((d) => expOf(d) !== null) ?? null;
  const bodyExp = lastExpDay?.source === "BODY";
  const [ref, measured] = useWidth();
  const W = measured || 320;
  const wide = W >= WIDE_AT;
  // #318: the end labels grow with the browser's text size, so their gutter does too. When that leaves the plot too little, the plot takes the full
  // width and the labels' words stand in the key under it (6 px stay free for the last dot).
  // `remRef` sits on something 1rem wide: a text size that changes while the page is open draws the chart again at the same width.
  const [remRef] = useWidth();
  const textScale = measured ? (parseFloat(getComputedStyle(document.documentElement).fontSize) || 16) / 16 : 1;
  const line = 14 * textScale;
  const sideGutter = (wide ? 120 : 96) * textScale;
  const labelsUnder = textScale > 1 && W - sideGutter < MIN_PLOT;
  const gutter = labelsUnder ? 6 : sideGutter;
  const lane = labelsUnder ? LANE : LANE * textScale; // #319: as high as its label, which else stood tight against "vandaag" under it
  const plotW = Math.max(W - gutter, 60);
  const H = wide ? 160 : 118;
  const n = days.length;
  const slot = n === 0 ? plotW : plotW / n;
  const x = (i: number) => (i + 0.5) * slot;

  const completeDays = days.filter((d) => d.complete && d.intakeKcal !== null);
  const weights = days.flatMap((d, i) => (d.weightAvg7Kg === null ? [] : [{ i, kg: d.weightAvg7Kg }]));
  const lastOf = (pick: (d: TargetHistoryDay) => number | null): number | null => {
    for (let i = days.length - 1; i >= 0; i--) {
      const v = pick(days[i]);
      if (v !== null) return v;
    }
    return null;
  };

  const values = [...completeDays.map((d) => d.intakeKcal as number), ...days.flatMap((d) => (d.targetKcal === null ? [] : [d.targetKcal])), ...days.flatMap((d) => {
    const e = expOf(d);
    return e === null ? [] : [e];
  })];
  // No reference series (no target and no expenditure in the 56 days): five dots with nothing to be read against are not drawn
  const hasTarget = days.some((d) => d.targetKcal !== null);
  const hasExpenditure = days.some((d) => expOf(d) !== null);
  const showPlot = completeDays.length >= 3 && (hasTarget || hasExpenditure);
  const showWeight = weights.length >= 3;
  const showFew = completeDays.length < 3 || (!showPlot && !showWeight);
  // A week has words only with a target to compare with (the sentence names it); without one the weeks are not read out
  const weeks = weekSummaries(days).filter((wk) => wk.complete === 0 || wk.meanTarget !== null);

  const y = showPlot ? scale(values, 6, H - 12) : () => 0;
  let expenditure = "";
  let prevY: number | null = null;
  days.forEach((d, i) => {
    const e = expOf(d);
    if (e === null) {
      prevY = null;
      return;
    }
    const yy = y(e).toFixed(1);
    expenditure += prevY === null ? `M${(i * slot).toFixed(1)},${yy} H${((i + 1) * slot).toFixed(1)} ` : `V${yy} H${((i + 1) * slot).toFixed(1)} `;
    prevY = e;
  });

  // One end label only: the expenditure. The last plotted target is yesterday's, today's is the lede (food.md 9, F5 review).
  const lastExp = lastOf(expOf);
  const endLabels =
    showPlot && lastExp !== null
      ? stack([{ key: "exp", y: y(lastExp), text: nb(f(bodyExp ? "target.history.expenditure.BODY" : "target.history.expenditure", { kcal: kcalN(lastExp) })) }], line)
      : [];

  const wy = showWeight ? scale(weights.map((p) => p.kg), 6, 72 - 12) : () => 0;
  const wLine = weights.map((p, k) => `${k === 0 ? "M" : "L"}${x(p.i).toFixed(1)},${wy(p.kg).toFixed(1)}`).join(" ");
  const wLast = weights[weights.length - 1];
  const weightEnd = showWeight ? nb(f("target.history.weightEnd", { kg: formatNumber(wLast.kg, 1) })) : "";

  const first = days[0]?.date;
  const mid = days[Math.floor(days.length / 2)]?.date;

  return (
    <div className="ft-chart" ref={ref}>
      <i className="ft-rem" ref={remRef} aria-hidden="true" />
      {showPlot ? (
        <>
          <div className="ft-plot" style={{ height: H + lane }}>
            <svg width={W} height={H + lane} viewBox={`0 0 ${W} ${H + lane}`}aria-hidden="true" focusable="false">
              <line className="ft-base" x1={0} x2={plotW} y1={H} y2={H} />
              {expenditure && <path className="ft-exp" d={expenditure.trim()} />}
              {days.map((d, i) =>
                d.targetKcal === null ? null : <line key={`t${d.date}`} className="ft-dash" x1={x(i) - slot * 0.4} x2={x(i) + slot * 0.4} y1={y(d.targetKcal)} y2={y(d.targetKcal)} />,
              )}
              {days.map((d, i) => (d.complete && d.intakeKcal !== null ? <circle key={`d${d.date}`} className="ft-dot" cx={x(i)} cy={y(d.intakeKcal)} r={2.5} /> : null))}
              {days.map((d, i) => (!d.complete && d.intakeKcal !== null ? <circle key={`h${d.date}`} className="ft-hollow" cx={x(i)} cy={H + lane / 2} r={2.5} /> : null))}
            </svg>
            {!labelsUnder && endLabels.map((l) => <EndLabel key={l.key} text={l.text} left={plotW + 8} top={l.y - line / 2} width={gutter - 8} />)}
            {!labelsUnder && (
              <span className="ft-end ft-lanelabel" style={{ left: plotW + 8, top: H + lane / 2 - line / 2 }}>
                {f("target.history.lane")}
              </span>
            )}
          </div>
          <div className="ft-axis" style={{ width: plotW }} aria-hidden="true">
            <span>{formatDayShort(first)}</span>
            <span>{formatDayShort(mid)}</span>
            <span>{f("target.history.today")}</span>
          </div>
          <p className="ft-key" aria-hidden="true">
            <span>
              <i className="ft-k-dot" /> {f("target.history.keyIntake")}
            </span>
            {hasTarget && (
              <span>
                <i className="ft-k-dash" /> {f("target.history.keyTarget")}
              </span>
            )}
            {hasExpenditure && (
              <span>
                <i className="ft-k-exp" />{" "}
                {/* the end label says what it is ("gem. verbrand 2.560"); the BODY one ("geschat 2.140") does not, so it keeps its key */}
                {(!labelsUnder || bodyExp) && f(bodyExp ? "target.history.keyExpenditure.BODY" : "target.history.keyExpenditure")}
                {labelsUnder && endLabels.length > 0 && ` ${endLabels[0].text}`}
              </span>
            )}
            {labelsUnder && (
              <span>
                <i className="ft-k-hollow" /> {f("target.history.lane")}
              </span>
            )}
          </p>
        </>
      ) : null}
      {showFew && <p className="ft-few">{f("target.history.few")}</p>}
      {showWeight && (
        <div className="ft-weight">
          <div className="ft-plot" style={{ height: 72 }}>
            <svg width={W} height={72} viewBox={`0 0 ${W} 72`} aria-hidden="true" focusable="false">
              <path className="wk-avg" d={wLine} />
              <circle className="wk-nowmark" cx={x(wLast.i)} cy={wy(wLast.kg)} r={5} />
            </svg>
            {!labelsUnder && <EndLabel text={weightEnd} left={plotW + 8} top={wy(wLast.kg) - line / 2} width={gutter - 8} />}
          </div>
          <p className="ft-weightcap" aria-hidden="true">
            {/* ADR 0038 F7: the key is drawn with the line's own stroke (weight hue), not a grey dash character */}
            <svg width="16" height="6" viewBox="0 0 16 6" aria-hidden="true" focusable="false">
              <line x1="0" y1="3" x2="16" y2="3" className="wk-avg" />
            </svg>
            <span>
              {f("target.history.weight")}
              {labelsUnder && <b>{weightEnd}</b>}
            </span>
          </p>
        </div>
      )}
      <ul className="ui-sr">
        {weeks.map((wk) => (
          <li key={wk.week}>
            {wk.complete === 0 || wk.meanIntake === null
              ? f("target.history.weekSpokenNone", { n: wk.week })
              : nb(f("target.history.weekSpoken", { n: wk.week, intake: kcalN(wk.meanIntake), complete: wk.complete, target: kcalN(wk.meanTarget as number) }))}
          </li>
        ))}
      </ul>
    </div>
  );
}
