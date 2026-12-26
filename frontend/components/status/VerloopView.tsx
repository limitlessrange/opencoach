"use client";

import Link from "next/link";
import { useEffect, useState } from "react";
import { useT } from "@/components/i18n/LangProvider";
import { PageError, PageLoading } from "@/components/home/PageState";
import { useNog, useModeOf } from "@/components/nogarmin/useNog";
import { MetricMark } from "@/components/v2/Marks";
import { getHistory, type History, type Status, type ThenVsNow } from "@/lib/api";
import { nb } from "@/lib/food";
import { DASH, formatNumber } from "@/lib/format";
import { loadError } from "@/lib/errors";
import { rangeLabel } from "@/lib/planWeek";
import { hm, isoWeek, shortDate, sport, sportLines, weekdayShort } from "@/lib/status";
import { weekWord } from "@/lib/week";
import { SHAPE, type MetricId } from "@/lib/v2";
import { Chevron } from "@/components/ui/Chevron";
import { VerloopSegments } from "@/components/ui/VerloopSegments";
import { SevDot } from "./Glyphs";
import { Measured } from "./Minis";
import { TopLine } from "./SyncControl";
import { Doors } from "./TodayView";
import { useStatusOnly } from "./useToday";
import "./status.css";

const SLOPE_METRIC: Record<ThenVsNow["metric"], MetricId | "pain" | "ink"> = {
  RESTING_HR: "rhr",
  HRV: "hrv",
  VO2_MAX: "ink",
  SLEEP_DURATION: "sleep",
  PAIN_DAYS: "pain",
};

function dirWords(t: ReturnType<typeof useT>["status"], m: ThenVsNow["metric"]) {
  return m === "SLEEP_DURATION" ? t.direction.sleep : m === "PAIN_DAYS" ? t.direction.pain : t.direction.default;
}

function value(t: ReturnType<typeof useT>["status"], row: ThenVsNow, v: number | null) {
  if (v == null) return DASH;
  return row.metric === "SLEEP_DURATION" ? hm(t, v).replace(/ (u|h) /, ":") : formatNumber(v, row.metric === "VO2_MAX" ? 0 : 0);
}

type Track = { band: [number, number] | null; min: number; max: number };

/** The scale of one band track: the metric's normal (when we have one), then, now; pain days 0 … max(then, now, 28). */
function trackScale(s: Status, r: ThenVsNow): Track | null {
  if (r.then == null || r.now == null) return null;
  if (r.metric === "PAIN_DAYS") return { band: null, min: 0, max: Math.max(r.then, r.now, 28) };
  let band: [number, number] | null = null;
  if (r.metric === "HRV" || r.metric === "RESTING_HR") {
    const m = s.recovery.metrics.find((x) => x.metric === r.metric);
    if (m && m.range.low != null && m.range.high != null && m.range.status !== "WARMING_UP") band = [m.range.low, m.range.high];
  } else if (r.metric === "VO2_MAX") band = [r.then - 1, r.then + 1];
  else if (r.metric === "SLEEP_DURATION") {
    const needs = s.sleepStress.last7.map((x) => x.needMinutes).filter((v): v is number => v != null);
    if (needs.length) band = [Math.min(...needs), Math.max(...needs)];
  }
  const lo = Math.min(r.then, r.now, band?.[0] ?? Infinity);
  const hi = Math.max(r.then, r.now, band?.[1] ?? -Infinity);
  const pad = Math.max(1, hi - lo) * 0.35;
  return { band, min: lo - pad, max: hi + pad };
}

/**
 * v4 §6 Verloop band track: the metric's normal as `band` (dashed `edge` sides), then = hollow `ink3`, now = the
 * metric's shape (pain: the severity mark), a 1.5 pt ink arrow between; equal = one mark. Drawn at the measured width.
 */
function BandTrack({ r, scale, metric }: { r: ThenVsNow; scale: Track; metric: MetricId | "pain" | "ink" }) {
  const h = 22;
  const cy = 11;
  return (
    <Measured fallback={200} max={2000}>
      {(w) => {
        const x = (v: number) => 6 + ((v - scale.min) / (scale.max - scale.min)) * (w - 12);
        const a = x(r.then as number);
        const b = x(r.now as number);
        const dir = Math.sign(b - a);
        const moved = Math.abs(b - a) > 10;
        const fill = metric === "pain" || metric === "ink" ? "var(--ink)" : `var(--${metric})`;
        const shape = metric === "pain" || metric === "ink" ? "ci" : SHAPE[metric];
        return (
          <svg viewBox={`0 0 ${w} ${h}`} width={w} height={h} aria-hidden="true" className="v4-track">
            {scale.band && (
              <>
                <rect x={x(scale.band[0])} y="3" width={Math.max(2, x(scale.band[1]) - x(scale.band[0]))} height="16" className="v4-tr-band" />
                <line x1={x(scale.band[0])} x2={x(scale.band[0])} y1="3" y2="19" className="v4-tr-edge" />
                <line x1={x(scale.band[1])} x2={x(scale.band[1])} y1="3" y2="19" className="v4-tr-edge" />
              </>
            )}
            <line x1="0" x2={w} y1={cy} y2={cy} className="v4-tr-hair" />
            {moved && (
              <>
                <line x1={a + dir * 6} x2={b - dir * 9} y1={cy} y2={cy} className="v4-tr-arrow" />
                <path d={`M${b - dir * 8} ${cy - 3.5} L${b - dir * 4} ${cy} L${b - dir * 8} ${cy + 3.5}`} className="v4-tr-arrow" />
                <circle cx={a} cy={cy} r="4.5" className="v4-tr-then" />
              </>
            )}
            {metric === "pain" ? (
              <SevDot severity="MODERATE" x={b} y={cy} r={5.5} />
            ) : shape === "di" ? (
              <rect x={b - 4.5} y={cy - 4.5} width="9" height="9" transform={`rotate(45 ${b} ${cy})`} fill={fill} />
            ) : shape === "sq" ? (
              <rect x={b - 4.5} y={cy - 4.5} width="9" height="9" rx="1.5" fill={fill} />
            ) : (
              <circle cx={b} cy={cy} r="5" fill={fill} />
            )}
          </svg>
        );
      }}
    </Measured>
  );
}

/** v4 Verloop "Jij nu, en 4 weken geleden": per metric name + mark … direction word / then · band track · now. */
function Slope({ s }: { s: Status }) {
  const { status: t } = useT();
  const thenFrom = shortDate(addDaysIso(s.date, -34));
  return (
    <section aria-labelledby="v3-slope-h">
      <h2 id="v3-slope-h" className="v4-sec">
        <span>
          <b className="v4-sec-b">{t.verloop.slope}</b>
          {nb(` · ${t.verloop.slopeMean}`)}
        </span>
      </h2>
      <div className="v3-panel v4-slope" role="table" aria-label={t.verloop.slopeA11y}>
        {s.thenVsNow.map((r) => {
          const m = SLOPE_METRIC[r.metric];
          const scale = trackScale(s, r);
          return (
            <div role="row" key={r.metric} className="v4-srow">
              <span role="rowheader" className="v4-sname">
                {m === "pain" || m === "ink" ? null : <MetricMark metric={m} />}
                {t.verloop.metric[r.metric]}
              </span>
              <span role="cell" className="v4-sdir">
                {r.direction ? dirWords(t, r.metric)[r.direction] : t.verloop.notEnough}
              </span>
              <span role="cell" className="v4-sthen num" aria-label={`${thenFrom}: ${value(t, r, r.then)}`}>
                {value(t, r, r.then)}
              </span>
              <span role="cell" className="v4-strk">
                {scale && <BandTrack r={r} scale={scale} metric={m} />}
              </span>
              <span role="cell" className="v4-snow num" aria-label={`${t.verloop.now}: ${value(t, r, r.now)}`}>
                {value(t, r, r.now)}
              </span>
            </div>
          );
        })}
      </div>
      <p className="v4-slope-key" aria-hidden="true">
        <span>
          <i className="v4-k-then" /> {t.verloop.keyThen}
        </span>
        <span>
          <i className="v4-k-now" /> {t.verloop.keyNow}
        </span>
        <span>
          <i className="v4-k-band" /> {t.verloop.keyNormal}
        </span>
      </p>
    </section>
  );
}

function addDaysIso(date: string, days: number): string {
  const d = new Date(`${date}T00:00:00Z`);
  d.setUTCDate(d.getUTCDate() + days);
  return d.toISOString().slice(0, 10);
}

/**
 * §7 WeekRow: the week + the Presteren word · "N van 7 ochtenden hersteld" · "N keer kort geslapen" (counts, no new words;
 * D81 S21). `sportsOnly` (ADR 0033 E42, mode NONE): the week and its sport lines only, no week word, no Garmin marks, no
 * dash for a missing metric, no "geen ochtenden", and no sub line that promises the three answers.
 */
function Weeks({ s, sportsOnly = false, emptyWord }: { s: Status; sportsOnly?: boolean; /** E45 (mode NONE): the line under a week without a session. */ emptyWord?: string }) {
  const { status: t } = useT();
  const rows = [...s.weeks].reverse().slice(0, 4);
  return (
    <section aria-labelledby="v3-wk-h" className="v3-block">
      <h2 id="v3-wk-h" className="v4-sec v4-sec-gap">
        {sportsOnly ? (
          <b className="v4-sec-b">{t.verloop.weeks}</b>
        ) : (
          <span>
            <b className="v4-sec-b">{t.verloop.weeks}</b>
            {nb(` · ${t.verloop.weeksSub}`)}
          </span>
        )}
      </h2>
      <ul className="v3-panel v3-weeks">
        {rows.map((w, i) => {
          const word = weekWord(t.week, w.fitness, i === 0);
          const lines = sportLines(t, w);
          return (
          <li key={w.from}>
            <div>
              <span className="v3-wk">
                {i === 0 ? t.verloop.thisWeek : i === 1 ? t.verloop.lastWeek : t.verloop.weekN(isoWeek(w.from))}
                <span>{nb(` · ${rangeLabel(w.from, w.to)}`)}</span>
              </span>
              {!sportsOnly && (
              <span className="v4-wword" data-tone={word.tone}>
                <span aria-hidden="true">{word.word}</span>
                <span className="ui-sr">{word.spoken}</span>
              </span>
              )}
              {!sportsOnly && (
              <span className="v3-w3">
                <span>
                  <MetricMark metric="load" />
                  <b>{w.performingState ? t.performing[w.performingState] : DASH}</b>
                </span>
                <span>
                  <MetricMark metric="hrv" />
                  {w.judgedMornings > 0 ? t.verloop.recovered(w.recoveredMornings, w.judgedMornings) : t.verloop.noMornings}
                </span>
                <span>
                  <MetricMark metric="sleep" />
                  {w.nights > 0 ? t.verloop.shortNights(w.shortNights) : t.verloop.noNights}
                </span>
              </span>
              )}
              {lines.length > 0 ? (
                <ul className="v3-sports">
                  {lines.map((line) => (
                    <li key={line}>{line}</li>
                  ))}
                </ul>
              ) : (
                // ADR 0033 E45 (O3 fix 2 C3): a week without a manual session keeps its heading and says so (ink3); the four
                // weeks stay a fixed frame (D84)
                emptyWord && <p className="v3-wk-empty">{emptyWord}</p>
              )}
            </div>
          </li>
          );
        })}
      </ul>
    </section>
  );
}

/** §7 DayRow: day · sport(s) or "rust" · readiness · ›. No stair or call word: past calls are not served (ADR 0011 U8). */
function Days({ s }: { s: Status }) {
  const { status: t } = useT();
  const [history, setHistory] = useState<{ h: History } | { error: unknown } | null>(null);
  useEffect(() => {
    let live = true;
    getHistory(7).then(
      (h) => live && setHistory({ h }),
      (error: unknown) => live && setHistory({ error }),
    );
    return () => {
      live = false;
    };
  }, []);
  const scores = new Map(history && "h" in history ? history.h.days.map((d) => [d.date, d.readinessScore]) : []);
  const days = [...s.performing.days].reverse().slice(0, 7);
  return (
    <section aria-labelledby="v3-d-h" className="v3-block">
      <h2 id="v3-d-h" className="v4-sec v4-sec-gap">
        {t.verloop.days}
      </h2>
      {history && "error" in history && (
        <p className="v3-sub2" role="alert">
          {loadError(history.error, t.verloop.daysError)}
        </p>
      )}
      <ul className="v3-panel v3-days">
        {days.map((d) => {
          const what = d.date === s.date && d.sessions === 0 ? t.verloop.today : d.typeKeys.length > 0 ? d.typeKeys.map(sport).join(", ") : t.verloop.rest;
          const score = scores.get(d.date);
          const label = `${weekdayShort(d.date)} ${shortDate(d.date, false)}`;
          return (
            <li key={d.date}>
              <Link href={`/day?date=${d.date}`} aria-label={t.verloop.dayA11y(label, what, score == null ? DASH : formatNumber(score))}>
                <span className="v4-dmain">
                  <b className="v3-d">{label}</b>
                  <span className="v3-s">{what}</span>
                </span>
                <span className="v3-r">{history === null ? "" : t.verloop.dayScore(score == null ? DASH : formatNumber(score))}</span>
                <Chevron />
              </Link>
            </li>
          );
        })}
      </ul>
    </section>
  );
}

/**
 * Verloop (v4 §5, mock `final/verloop.html`): top line (the freshness control only) → lede (facts, no grade) → Jij nu,
 * en 4 weken geleden as band tracks + key line → Per week → Per dag (sport · gereedheid N ›) → the v2 day detail.
 * Wide: left lede + table, right the week and day lists.
 */
export function VerloopView() {
  const { status: t } = useT();
  const { state, retry, reread } = useStatusOnly();
  const { n } = useNog();
  const mode = useModeOf(state.kind === "ready" ? state.status : null);
  const bar = <VerloopSegments current="overview" />;
  // Loading and error have no lede, so the bar carries the page's (screen-reader) h1 there.
  const titledBar = <VerloopSegments current="overview" title={t.verloop.title} />;
  if (state.kind === "loading") return <PageLoading title={t.verloop.title} text={t.loading} header={titledBar} />;
  if (state.kind === "error") return <PageError title={t.verloop.title} error={state.error} onRetry={retry} fallback={t.loadError} header={titledBar} />;
  if (mode === null) return <PageLoading title={t.verloop.title} text={t.loading} header={titledBar} />; // a check-in call: the mode is being read
  const s = state.status;
  if (mode === "NONE") {
    // ADR 0033 5.1 / D92 / E32 / E42 (O3 fix B7): no top line and no date (Verloop is not a day page); the lede is the
    // sentence `nog.verloop` in lede style (the bar keeps the screen-reader h1); no slope, bands or Per dag (they cannot
    // be filled); Per week stays with the manual sessions in its sport lines only.
    return (
      <>
        {titledBar}
        <main className="v3-page vs-page" data-state="ready" data-mode="NONE">
          {/* O3 fix 2 W1: one column at every width (lede, then Per week) in the 40rem column: no empty first column */}
          <div className="v4-verloop v4-verloop-nog">
            <p className="ui-sub vs-lede v4-nog-lede">{n("nog.verloop")}</p>
            <Weeks s={s} sportsOnly emptyWord={n("nog.week.empty")} />
          </div>
        </main>
      </>
    );
  }
  const changed = s.thenVsNow.filter((r) => r.direction === "UP" || r.direction === "DOWN");
  const items = changed.map((r) => t.verloop.takeItem(t.verloop.takeParts[r.metric], dirWords(t, r.metric)[r.direction ?? "STABLE"], r.metric === "PAIN_DAYS"));
  return (
    <>
      {bar}
      {/* The segment bar carries the phone's Instellingen button, so the top line here is only the freshness readout. */}
      <main className="v3-page vs-page" data-state="ready">
        <TopLine s={s} onSynced={reread} withDate={false} actions={false} />
        <div className="v3-cols v4-verloop">
          <div className="v3-col">
            <header className="v3-lede">
              <h1>{t.verloop.take(items, changed.length < s.thenVsNow.length)}</h1>
            </header>
            <Slope s={s} />
          </div>
          <div className="v3-col">
            <Weeks s={s} />
            <Days s={s} />
            {/* D33: Wat werkt left the tab bar; its third door is the end of Verloop. */}
            <Doors s={s} method={false} />
          </div>
        </div>
      </main>
    </>
  );
}
