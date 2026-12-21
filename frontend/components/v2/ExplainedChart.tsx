"use client";

import { useEffect, useState } from "react";
import { useT } from "@/components/i18n/LangProvider";
import { getHistory, HISTORY_DAYS, type History, type HistoryDays } from "@/lib/api";
import { loadError } from "@/lib/errors";
import { formatDayShort, formatNumber } from "@/lib/format";
import { rollingMean, runs, yScale } from "@/lib/v2";
import { MetricMark } from "./Marks";
import { WatZieJe } from "./WatZieJe";

type Read = { kind: "loading" } | { kind: "error"; error: unknown } | { kind: "ready"; history: History };

const W = 100;
const H = 100;
const PAD_X = 2;
const TOP = 10;
const BOTTOM = 92;

/**
 * §7 ExplainedChart for HRV (§8 grammar): range control 7 d · 4 w · 3 m · 1 j → one takeaway sentence → the plot
 * (your-normal band behind, nightly marks at 50 %, the 7-day mean as a 2.5 px line, the focus night as the one big
 * mark with an ink pill) → "Wat zie je?". Geometry is SVG stretched to the box (strokes do not scale, marks are drawn
 * as round caps so they stay round); every label is HTML at a fixed type size. Fixed ranges only, from /api/history.
 */
export function ExplainedChart({ initial, focusDate, explain = true }: { initial?: History | null; focusDate: string | null; explain?: boolean }) {
  const { v2 } = useT();
  const c = v2.hrvChart;
  const [range, setRange] = useState<HistoryDays>(28);
  const [attempt, setAttempt] = useState(0);
  const [fetched, setFetched] = useState<{ key: string; read: Read } | null>(null);
  // The shared 28-day read is used as is; any other range (or a retry) is read here, keyed so a late answer for an
  // older range never lands.
  const shared = range === 28 && attempt === 0 && initial ? initial : null;
  const key = `${range}:${attempt}`;

  useEffect(() => {
    if (shared) return;
    let live = true;
    getHistory(range).then(
      (history) => live && setFetched({ key, read: { kind: "ready", history } }),
      (error: unknown) => live && setFetched({ key, read: { kind: "error", error } }),
    );
    return () => {
      live = false;
    };
  }, [range, key, shared]);

  const read: Read = shared ? { kind: "ready", history: shared } : fetched?.key === key ? fetched.read : { kind: "loading" };

  const control = (
    <div className="ui-switch" role="group" aria-label={v2.rangeLabel}>
      {HISTORY_DAYS.map((d) => (
        <button key={d} type="button" aria-pressed={d === range} aria-label={v2.rangesA11y[d]} onClick={() => setRange(d)}>
          {v2.ranges[d]}
        </button>
      ))}
    </div>
  );

  let body;
  if (read.kind === "loading") {
    body = <div className="v2-xc-state ui-skel" role="status" aria-label={v2.loading} />;
  } else if (read.kind === "error") {
    body = (
      <div className="v2-xc-state">
        <div>
          <p role="alert">{loadError(read.error, c.error)}</p>
          <button type="button" className="ui-btn2" onClick={() => setAttempt((n) => n + 1)}>
            {v2.retry}
          </button>
        </div>
      </div>
    );
  } else {
    body = <Plot history={read.history} focusDate={focusDate} range={range} explain={explain} />;
  }

  return (
    <div className="v2-xc">
      <div className="v2-xc-top">
        <span className="v2-xc-name">
          <MetricMark metric="hrv" /> {c.title}
        </span>
        {control}
      </div>
      {body}
    </div>
  );
}

function Plot({ history, focusDate, range, explain }: { history: History; focusDate: string | null; range: HistoryDays; explain: boolean }) {
  const { v2 } = useT();
  const c = v2.hrvChart;
  const values = history.days.map((d) => d.hrv);
  const n = values.length;
  const known = values.filter((v): v is number => v !== null);
  const rawBand = history.bands.HRV ?? null;
  const band = rawBand && rawBand.status !== "WARMING_UP" && rawBand.low !== null && rawBand.high !== null ? rawBand : null;
  if (known.length === 0) {
    return <p className="v2-xc-state">{c.empty}</p>;
  }
  const s = yScale(values, band, TOP, BOTTOM);
  const x = (i: number) => PAD_X + (n <= 1 ? 0 : (i * (W - 2 * PAD_X)) / (n - 1));
  const mean = rollingMean(values);
  let fi = focusDate ? history.days.findIndex((d) => d.date === focusDate) : -1;
  if (fi < 0) fi = n - 1;
  const fv = values[fi];
  const fx = x(fi);

  let takeaway: string;
  if (fv === null) takeaway = c.takeawayNone;
  else if (known.length >= 5 && fv === Math.min(...known)) takeaway = c.takeawayLowest(formatNumber(fv), c.span[range]);
  else if (known.length >= 5 && fv === Math.max(...known)) takeaway = c.takeawayHighest(formatNumber(fv), c.span[range]);
  else if (band && fv < band.low!) takeaway = c.takeawayBelow(formatNumber(fv));
  else if (band && fv > band.high!) takeaway = c.takeawayAbove(formatNumber(fv));
  else takeaway = c.takeawayWithin(formatNumber(fv));

  const bandText = band ? `${formatNumber(band.low)}–${formatNumber(band.high)}` : null;
  const label = c.a11y(c.span[range], bandText, fv !== null ? `${formatNumber(fv)} ${v2.unitA11y.ms}` : null);
  const pct = (v: number) => `${v}%`;
  const dotW = n > 120 ? 3 : n > 40 ? 4 : 6;

  return (
    <>
      <p className="ui-takeaway">{takeaway}</p>
      <div className="v2-xc-plot m-hrv" role="img" aria-label={label}>
        <svg className="ui-chart" viewBox={`0 0 ${W} ${H}`} preserveAspectRatio="none" aria-hidden="true" focusable="false">
          {band && (
            <>
              <rect className="bandr" x="0" width={W} y={s.y(band.high!)} height={s.y(band.low!) - s.y(band.high!)} />
              <line className="edge" x1="0" x2={W} y1={s.y(band.high!)} y2={s.y(band.high!)} />
              <line className="edge" x1="0" x2={W} y1={s.y(band.low!)} y2={s.y(band.low!)} />
            </>
          )}
          {values.map((v, i) =>
            v === null || i === fi ? null : (
              <path key={i} d={`M${x(i).toFixed(2)},${s.y(v).toFixed(2)}h0`} className="v2-xc-dot" strokeWidth={dotW} />
            ),
          )}
          {runs(mean, x, s.y).map((pts) => (
            <polyline key={pts} className="line" points={pts} />
          ))}
          {fv !== null && <line className="leader" x1={fx} x2={fx} y1={s.y(fv)} y2={4} />}
        </svg>
        {band && (
          <>
            <span className="v2-xc-lab v2-xc-band" style={{ top: pct(s.y(band.high!)) }}>
              {v2.yourNormal(formatNumber(band.low), formatNumber(band.high))}
            </span>
            <span className="v2-xc-lab v2-xc-ax" style={{ top: pct(s.y(band.high!)) }}>
              {formatNumber(band.high)}
            </span>
            <span className="v2-xc-lab v2-xc-ax" style={{ top: pct(s.y(band.low!)) }}>
              {formatNumber(band.low)}
            </span>
          </>
        )}
        {fv !== null && (
          <>
            <i className="mk ci v2-xc-today" style={{ left: pct(fx), top: pct(s.y(fv)) }} />
            <span className="v2-xc-lab v2-xc-pill" style={{ left: `calc(${pct(Math.max(fx, 30))} + 1px)`, top: pct(4) }}>
              {fi === n - 1 ? v2.tonight(`${formatNumber(fv)} ms`) : `${formatDayShort(history.days[fi].date)} ${formatNumber(fv)} ms`}
            </span>
          </>
        )}
        <span className="v2-xc-lab v2-xc-x" style={{ left: pct(x(0)), transform: "none" }}>
          {formatDayShort(history.days[0].date)}
        </span>
        <span className="v2-xc-lab v2-xc-x" style={{ right: 0, transform: "none" }}>
          {formatDayShort(history.days[n - 1].date)}
        </span>
      </div>
      <div className="v2-xc-axis" aria-hidden="true" />
      {explain && (
        <WatZieJe
          sentences={c.see(known.length)}
          keys={[
            { mark: <i className="mk ci m-hrv v2-key-dot" />, label: v2.nightMarks },
            { mark: <i className="v2-key-line m-hrv" />, label: v2.sevenDayLine },
            { mark: <i className="v2-key-band" />, label: v2.bandKey },
            { mark: <i className="v2-key-pill" />, label: v2.todayMark },
          ]}
        />
      )}
    </>
  );
}
