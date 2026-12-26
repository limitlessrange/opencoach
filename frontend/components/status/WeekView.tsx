"use client";

import Link from "next/link";
import type { ReactNode } from "react";
import { useT } from "@/components/i18n/LangProvider";
import { PageError } from "@/components/home/PageState";
import { Chevron } from "@/components/ui/Chevron";
import { MetricMark } from "@/components/v2/Marks";
import type { Status } from "@/lib/api";
import { loadError, plainError, UNREACHABLE } from "@/lib/errors";
import { nb } from "@/lib/food";
import { rangeLabel } from "@/lib/planWeek";
import { isoWeek } from "@/lib/status";
import { effectiveWeek, evidenceRows, weekRange, weekSentence, weekTail, weekWord } from "@/lib/week";
import { Doors } from "./TodayView";
import { useStatusOnly } from "./useToday";
import "./status.css";

/** The Presteren page's lead door (D28): "Fitter of voorzichtig ›" with the effective sentence as its small line. */
export function WeekDoor({ s }: { s: Status }) {
  const { status: t } = useT();
  const sentence = weekSentence(t.week, s.performing.week);
  return (
    <Link className="v4-door" href="/presteren/week">
      <span>
        <b>{t.week.door}</b>
        {sentence && <small>{sentence}</small>}
      </span>
      <Chevron />
    </Link>
  );
}

/** Back only (no domain switcher): a plain link to Vandaag, as on Alle cijfers (W16). */
function Back() {
  const { status: t } = useT();
  return (
    <div className="v4-navbar">
      <Link className="v4-back" href="/" aria-label={t.domainPage.back}>
        <svg viewBox="0 0 11 18" aria-hidden="true" focusable="false">
          <path d="M9.5 1.5 2 9l7.5 7.5" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" />
        </svg>
      </Link>
    </div>
  );
}

/**
 * D28 line 2: the measured numbers in 640 ink, tabular; the fixed windows ("4 weken", "in 12 weken") and the threshold
 * ("boven 1,3×") stay in the line's ink2, so only what was measured stands out. Presentation only: the words are lib/week's.
 */
const NUMBER = /\d+(?:[.,]\d+)?/g;
const FIXED_AFTER = [" weken", " weeks"];
const FIXED_BEFORE = ["boven ", "above "];
function RowText({ text }: { text: string }) {
  const out: ReactNode[] = [];
  let at = 0;
  for (const hit of text.matchAll(NUMBER)) {
    const i = hit.index;
    const end = i + hit[0].length;
    const fixed = FIXED_AFTER.some((w) => text.startsWith(w, end)) || FIXED_BEFORE.some((w) => text.slice(0, i).endsWith(w));
    if (fixed) continue;
    out.push(text.slice(at, i), <b key={i}>{hit[0]}</b>);
    at = end;
  }
  out.push(text.slice(at));
  return <>{out}</>;
}

function Eyebrow({ as: Tag = "p" }: { as?: "p" | "h1" }) {
  const { status: t } = useT();
  return (
    <Tag className="v3-eyebrow2">
      <MetricMark metric="load" />
      {t.week.title}
    </Tag>
  );
}

/** D28 loading: the back link and the eyebrow stay; static `band` blocks at the final positions (no shimmer, no jump). */
function WeekLoading() {
  const { status: t } = useT();
  return (
    <main className="v3-page v4-detail v4-weekpage" data-state="loading" aria-busy="true">
      <Back />
      <p role="status" className="ui-sr">
        {t.loading}
      </p>
      <div className="v4-wkcols">
        <div className="v4-wkleft">
          <header className="v3-lede v4-lede">
            <Eyebrow as="h1" />
            <div className="ui-skel v4-wkskel-lede" />
          </header>
          <div className="ui-skel v4-wkskel-ev" />
        </div>
        <div className="v4-wkright">
          <div className="ui-skel v4-wkskel-weeks" />
        </div>
      </div>
    </main>
  );
}

/** D28 error: one line under the eyebrow and a retry (the web has no pull to refresh); unreachable keeps the shared state. */
function WeekError({ error, onRetry }: { error: unknown; onRetry: () => void }) {
  const { status: t, home } = useT();
  if (plainError(error, t.week.error) === UNREACHABLE)
    return <PageError title={t.week.title} back={{ href: "/", label: t.domainPage.back }} error={error} onRetry={onRetry} fallback={t.week.error} />;
  return (
    <main className="v3-page v4-detail v4-weekpage" data-state="error">
      <Back />
      <header className="v3-lede v4-lede">
        <Eyebrow as="h1" />
        <p className="v4-wk-problem" role="alert">
          {loadError(error, t.week.error)}
        </p>
        <button type="button" className="ui-btn2 v4-wk-retry" onClick={onRetry}>
          {home.retry}
        </button>
      </header>
    </main>
  );
}

function Evidence({ s }: { s: Status }) {
  const { status: t } = useT();
  const e = effectiveWeek(s.performing.week);
  const rows = evidenceRows(t.week, e.evidence);
  const marked = rows.some((r) => r.mark !== null); // R23 (#55): no mark in the list = no mark column and no key
  return (
    <section aria-labelledby="v4-wk-ev-h">
      <h2 id="v4-wk-ev-h" className="v4-sec v4-sec-gap">
        <span>
          <b className="v4-sec-b">{t.week.evidence}</b>
          {nb(` · ${t.week.evidenceSub}`)}
        </span>
      </h2>
      <ul className="v3-panel v4-ev" data-unmarked={marked ? undefined : ""}>
        {rows.map((r) => (
          <li key={r.signal} className="v4-evr" data-muted={r.muted ? "" : undefined} data-signal={r.signal}>
            {marked && (
              <span className="v4-evm" aria-hidden="true">
                {r.mark}
              </span>
            )}
            <span className="v4-evn" aria-hidden="true">
              {r.name}
            </span>
            {r.push && (
              <span className="v4-evp" data-leaning={r.leaning ? "" : undefined} aria-hidden="true">
                {r.push}
              </span>
            )}
            <span className="v4-evt" aria-hidden="true">
              {r.muted ? nb(r.text) : <RowText text={nb(r.text)} />}
            </span>
            {r.detail && (
              <span className="v4-evd" aria-hidden="true">
                {nb(r.detail)}
              </span>
            )}
            <span className="ui-sr">{r.spoken}</span>
          </li>
        ))}
      </ul>
      {marked && ( // R23 (#55): the key explains the marks, so it is drawn only when a row has one
        <p className="v4-ev-key" aria-hidden="true">
          {nb(t.week.key)}
        </p>
      )}
      <p className="v4-ev-foot">{t.week.lede}</p>
      <p className="v4-ev-foot">{t.week.cadence}</p>
    </section>
  );
}

/** The newest 8 of `weeks[]`, newest first; words, not links (Verloop's week rows are not links either). */
function WeekList({ s }: { s: Status }) {
  const { status: t } = useT();
  const rows = [...s.weeks].reverse().slice(0, 8);
  return (
    <section aria-labelledby="v4-wk-list-h">
      <h2 id="v4-wk-list-h" className="v4-sec v4-sec-gap">
        {t.week.weeks}
      </h2>
      <ul className="v3-panel v4-wlist">
        {rows.map((w, i) => {
          const word = weekWord(t.week, w.fitness, i === 0);
          const label = i === 0 ? t.verloop.thisWeek : i === 1 ? t.verloop.lastWeek : t.verloop.weekN(isoWeek(w.from));
          const range = weekRange(w.from, w.to);
          return (
            <li key={w.from}>
              <span className="v3-wk" aria-hidden="true">
                {label}
                <span>{nb(` · ${rangeLabel(w.from, w.to)}`)}</span>
              </span>
              <span className="v4-wword" data-tone={word.tone} aria-hidden="true">
                {word.word}
              </span>
              <span className="ui-sr">{`${label}, ${range}: ${word.listSpoken}`}</span>
            </li>
          );
        })}
      </ul>
    </section>
  );
}

/**
 * ADR 0020 D28, "Fitter of voorzichtig": the effective sentence + its tail, the range line, "Wat meetelt" (the 6 evidence
 * rows of the evaluation shown: early when non-null, else settled), the lede and cadence, "De laatste 8 weken", doors.
 * Wide: two columns 7 : 4.
 */
export function WeekView() {
  const { status: t } = useT();
  const { state, retry } = useStatusOnly();
  if (state.kind === "loading") return <WeekLoading />;
  if (state.kind === "error") return <WeekError error={state.error} onRetry={retry} />;
  const s = state.status;
  const week = s.performing.week;
  const e = effectiveWeek(week);
  const sentence = weekSentence(t.week, week);
  const tail = weekTail(t.week, week);
  const range = rangeLabel(e.from, e.to);
  return (
    <main className="v3-page v4-detail v4-weekpage" data-state="ready" data-verdict={e.verdict ?? "NONE"} data-early={e.early ? "" : undefined}>
      <Back />
      <div className="v4-wkcols">
        <div className="v4-wkleft">
          <header className="v3-lede v4-lede">
            <Eyebrow />
            <h1 className={sentence ? undefined : "ui-sr"}>
              {sentence ? <span className="v4-l1">{sentence}</span> : t.week.title}
              {sentence && tail && (
                <>
                  {" "}
                  <span className="v4-l2">{tail}</span>
                </>
              )}
            </h1>
            <p className="v4-wk-range">{nb(e.early ? t.week.earlyRange(range) : t.week.range(range))}</p>
          </header>
          <Evidence s={s} />
        </div>
        <div className="v4-wkright">
          <WeekList s={s} />
          <Doors s={s} works={false} inVerloop boxed />
        </div>
      </div>
    </main>
  );
}
