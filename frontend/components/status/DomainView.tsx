"use client";

import Link from "next/link";
import { useEffect, useRef, useState, type RefObject } from "react";
import { useT } from "@/components/i18n/LangProvider";
import { PageError, PageLoading } from "@/components/home/PageState";
import { RangeControl } from "@/components/ui/RangeControl";
import { MetricMark } from "@/components/v2/Marks";
import { getHistory, type History, type HistoryDays, type RecoveryMetric, type Status } from "@/lib/api";
import { loadError } from "@/lib/errors";
import { formatNumber } from "@/lib/format";
import { wholeRange } from "@/lib/rangeText";
import {
  performingLine,
  performingWord,
  plain,
  recoveryLine,
  recoveryMetricId,
  recoveryWord,
  sleepLine,
  sleepWord,
  type DomainWord,
  type Rich,
} from "@/lib/status";
import { lastSevenDaysClause } from "@/lib/todayLine";
import { place, type MetricId } from "@/lib/v2";
import { PresterenCard, SleepRows, Vo2Card } from "./AllNumbersView";
import { RangeLine, SleepRange, WeeksChart } from "./DetailCharts";
import { Doors } from "./TodayView";
import { WeightRow } from "@/components/week/WeightRow";
import { WeekDoor } from "./WeekView";
import { useStatusOnly } from "./useToday";
import "./status.css";

export type Domain = "PERFORMING" | "RECOVERY" | "SLEEP_STRESS";

const METRIC: Record<Domain, MetricId> = { PERFORMING: "load", RECOVERY: "hrv", SLEEP_STRESS: "sleep" };
const HREF: Record<Domain, string> = { PERFORMING: "/presteren", RECOVERY: "/herstel", SLEEP_STRESS: "/slaap" };
const ORDER: Domain[] = ["PERFORMING", "RECOVERY", "SLEEP_STRESS"];
/** Presteren's daily data is 56 days (ADR 0014), so its range stops at 8 weeks; the others read /api/history. */
const RANGES: Record<Domain, number[]> = { PERFORMING: [7, 28, 56], RECOVERY: [7, 28, 90, 365], SLEEP_STRESS: [7, 28, 90, 365] };
const HISTORY_KEY: Record<RecoveryMetric, "hrv" | "restingHr" | "bodyBatteryAtWake"> = { HRV: "hrv", RESTING_HR: "restingHr", BODY_BATTERY_AT_WAKE: "bodyBatteryAtWake" };
const SHAPE: Record<RecoveryMetric, "ci" | "di" | "tr"> = { HRV: "ci", RESTING_HR: "di", BODY_BATTERY_AT_WAKE: "tr" };

function words(d: Domain, t: ReturnType<typeof useT>["status"], s: Status): { word: DomainWord; line: Rich } {
  if (d === "PERFORMING") return { word: performingWord(t, s), line: performingLine(t, s, true) };
  if (d === "RECOVERY") return { word: recoveryWord(t, s), line: recoveryLine(t, s, true) };
  return { word: sleepWord(t, s), line: sleepLine(t, s) };
}

/** v4 D23 nav bar: back ‹ (to Today, always) + the domain switcher; switching replaces the page. */
function NavBar({ domain }: { domain: Domain }) {
  const { status: t } = useT();
  return (
    <div className="v4-navbar">
      <Link className="v4-back" href="/" aria-label={t.domainPage.back}>
        <svg viewBox="0 0 11 18" aria-hidden="true" focusable="false">
          <path d="M9.5 1.5 2 9l7.5 7.5" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" />
        </svg>
      </Link>
      <nav className="ui-switch4 v4-switcher" aria-label={t.detail.switcher}>
        {ORDER.map((d) => (
          <Link key={d} href={HREF[d]} aria-current={d === domain ? "page" : undefined} replace>
            {t.domain[d]}
          </Link>
        ))}
      </nav>
    </div>
  );
}

/** /api/history for the chosen range (Herstel, Slaap); quiet: the page never goes back to loading. */
function useRangeHistory(days: number, enabled: boolean) {
  const [state, setState] = useState<{ days: number; h: History } | { days: number; error: unknown } | null>(null);
  useEffect(() => {
    if (!enabled) return;
    let live = true;
    getHistory(days as HistoryDays).then(
      (h) => live && setState({ days, h }),
      (error: unknown) => live && setState({ days, error }),
    );
    return () => {
      live = false;
    };
  }, [days, enabled]);
  return state;
}

/**
 * ADR 0014 S9a: "/herstel#herstel-hrv" scrolls to that metric card and focuses it, once per mount. Rendered next to the
 * cards, so its effect runs after they are in the DOM (the cards only render once the history has loaded).
 */
function HashFocus({ doneRef }: { doneRef: RefObject<boolean> }) {
  useEffect(() => {
    // the Charts skeleton on a range change unmounts and remounts this with the hash still in the URL: the ref (owned by the page) keeps it to one focus
    if (doneRef.current) return;
    let id: string;
    try {
      id = decodeURIComponent(window.location.hash.slice(1));
    } catch {
      return; // a malformed hash ("#%E0%A4%A") is no anchor
    }
    if (!id.startsWith("herstel-")) return;
    const card = document.getElementById(id);
    if (!card) return;
    doneRef.current = true;
    const reduced = typeof window.matchMedia === "function" && window.matchMedia("(prefers-reduced-motion: reduce)").matches;
    card.scrollIntoView?.({ behavior: reduced ? "auto" : "smooth", block: "start" });
    card.focus({ preventScroll: true });
  }, [doneRef]);
  return null;
}

function Charts({ d, s, days, focused }: { d: Domain; s: Status; days: number; focused: RefObject<boolean> }) {
  const { status: t, v2 } = useT();
  const history = useRangeHistory(days, d !== "PERFORMING");
  const span = t.detail.rangeSpoken[days];
  const waiting = d !== "PERFORMING" && (history === null || history.days !== days);
  const failed = history && "error" in history ? history.error : null;
  const hdays = history && "h" in history ? history.h.days : [];

  if (d === "PERFORMING") {
    const p = s.performing;
    return (
      <>
        <section className="v3-panel v3-card">
          <h2 className="v4-card-h">
            <MetricMark metric="load" /> {t.domainPage.weekTake(performingWord(t, s).word)}
          </h2>
          <WeeksChart weeks={p.weeks} normal={p.normalWeek} span={t.ledger.weeks(p.weeks.length)} />
        </section>
        <PresterenCard s={s} days={days} />
        <Vo2Card s={s} />
      </>
    );
  }
  if (waiting && !failed) return <div className="ui-skel v4-skel-card" aria-busy="true" />;
  if (failed) return <p className="v3-problem" role="alert">{loadError(failed, t.loadError)}</p>;

  if (d === "RECOVERY") {
    return (
      <>
        {s.recovery.metrics.map((m) => {
          const band = m.range.low != null && m.range.high != null && m.range.status !== "WARMING_UP" ? m.range : null;
          const id = recoveryMetricId(m.metric);
          const pl = place(m.value, m.range);
          const unit = m.metric === "HRV" ? "ms" : undefined;
          const week = m.last7.map((x) => x.value).filter((v): v is number => v != null);
          const avg = week.length ? week.reduce((a, b) => a + b, 0) / week.length : null;
          return (
            <section key={m.metric} id={`herstel-${id}`} tabIndex={-1} className={`v3-panel v3-card m-${id}`}>
              <h2 className="v4-card-h">
                <MetricMark metric={id} /> {t.rec.metric[m.metric]}
              </h2>
              <p className="v4-take">
                <b className="num">
                  {formatNumber(m.value)}
                  {unit && <>&nbsp;{unit}</>}
                </b>{" "}
                {t.detail.lastNight}
                {pl ? `, ${pl.word}` : ""}
                {band ? ` (${wholeRange(`${formatNumber(band.low)}–${formatNumber(band.high)}`)})` : ""}
                {/* S32: in the 28-day range but worse than the last 7 days: say so, and never call it "onder je normaal" */}
                {lastSevenDaysClause(t, m)}.
              </p>
              <RangeLine
                points={hdays.map((x) => ({ date: x.date, value: x[HISTORY_KEY[m.metric]] }))}
                low={band?.low ?? null}
                high={band?.high ?? null}
                metric={id}
                shape={SHAPE[m.metric]}
                unit={unit}
                span={span}
                label={`${t.rec.metric[m.metric]}, ${span}`}
              />
              {m.metric === "HRV" && (
                <div className="v3-see">
                  <b>{v2.watZieJe}</b>
                  {t.domainPage.recSee}
                </div>
              )}
              <dl className="v4-kv">
                {band && (
                  <div>
                    <dt>{t.detail.normalNights}</dt>
                    <dd className="num">
                      {wholeRange(`${formatNumber(band.low)}–${formatNumber(band.high)}`)}
                      {unit && <>&nbsp;{unit}</>}
                    </dd>
                  </div>
                )}
                <div>
                  <dt>{t.detail.weekAvg}</dt>
                  <dd className="num">{formatNumber(avg)}</dd>
                </div>
              </dl>
            </section>
          );
        })}
        <HashFocus doneRef={focused} />
      </>
    );
  }
  const need = new Map(s.sleepStress.last7.map((x) => [x.date, x.needMinutes]));
  const nights = hdays.map((x) => ({ date: x.date, sleep: x.sleepSeconds == null ? null : Math.round(x.sleepSeconds / 60), need: need.get(x.date) ?? null }));
  return (
    <>
      <section className="v3-panel v3-card">
        <h2 className="v4-card-h">
          <MetricMark metric="sleep" /> {t.cijfers.sleep}
        </h2>
        <p className="v4-take">{plain(sleepLine(t, s))}</p>
        <SleepRange nights={nights} span={span} label={`${t.cijfers.sleep}, ${span}`} />
        <div className="v3-see">
          <b>{v2.watZieJe}</b>
          {t.domainPage.sleepSee}
        </div>
      </section>
      <SleepRows s={s} />
    </>
  );
}

/**
 * A domain page (v4 §5 "Detail page", D23/D24; mock `final/herstel.html`): nav bar (‹ + switcher) → eyebrow + lede
 * (the same words as Today: word in 760, line in 440) → the range control → cards (wide: 2 columns) → the doors, grouped,
 * last. Pushed from Today; back always returns to Today.
 */
export function DomainView({ domain }: { domain: Domain }) {
  const { status: t } = useT();
  const { state, retry } = useStatusOnly();
  const [days, setDays] = useState(28);
  const focused = useRef(false);
  const title = t.domain[domain];
  const back = { href: "/", label: t.domainPage.back };
  if (state.kind === "loading") return <PageLoading title={title} back={back} text={t.loading} />;
  if (state.kind === "error") return <PageError title={title} back={back} error={state.error} onRetry={retry} fallback={t.loadError} />;
  const s = state.status;
  const { word, line } = words(domain, t, s);
  return (
    <main className="v3-page v4-detail" data-state="ready" data-domain={domain}>
      <NavBar domain={domain} />
      <header className="v3-lede v4-lede">
        <p className="v3-eyebrow2">
          <MetricMark metric={METRIC[domain]} />
          {title}
        </p>
        <h1>
          <span className="v4-l1">{word.word}.</span> <span className="v4-l2">{plain(line)}</span>
        </h1>
      </header>
      <RangeControl options={RANGES[domain]} value={days} onChange={setDays} />
      <div className="v4-cards">
        <Charts d={domain} s={s} days={days} focused={focused} />
        {domain === "PERFORMING" && <WeightRow card />}
        <Doors s={s} works={false} inVerloop boxed lead={domain === "PERFORMING" ? <WeekDoor s={s} /> : undefined} />
      </div>
    </main>
  );
}
