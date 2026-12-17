"use client";

import { useCallback, useEffect, useRef, useState } from "react";
import { useT } from "@/components/i18n/LangProvider";
import { PageError, PageLoading } from "@/components/home/PageState";
import { SpotHelp } from "@/components/coach/SpotHelp";
import { SeverityMark } from "@/components/v2/Marks";
import { Track } from "@/components/ui/Track";
import { readStarted } from "@/lib/checkinSaver";
import { ApiError, getHealing, INVALID_PART, NO_FOLLOW_UP, type BodyAnswer, type Healing, type Spot } from "@/lib/api";
import { useSpotAnswer } from "./useCheckinSaver";
import { partPhrase } from "@/lib/bodyParts";
import { ANSWERS } from "@/lib/followUps";
import { patternKey, patternWhat } from "@/lib/painCopy";
import { healingWord, kindWord, shortDate, weekdayShort } from "@/lib/status";
import { Lede } from "./AllNumbersView";
import { HealCurve } from "./Charts";
import "./status.css";

/** `readAt`: when the read started (before its request left), for the day's check-in queue (v5 §13.5). */
type State = { kind: "loading" } | { kind: "error"; error: unknown } | { kind: "ready"; h: Healing; readAt: number };

/**
 * Today's question for this spot (D81 section 3, B17): the Vandaag track, the same follow-up record as Even checken's
 * (one answer counts). A tap SAVES (no Opslaan); another tap changes it; a failed save reverts the segment and says
 * "Niet opgeslagen · Opnieuw". The track stays after an answer, with today's answer selected.
 */
function TodayQuestion({ h, readAt, onSaved }: { h: Healing; readAt: number; onSaved: () => void }) {
  const open = h.open;
  if (!open) return null;
  return <OpenQuestion h={h} open={open} readAt={readAt} onSaved={onSaved} />;
}

function OpenQuestion({ h, open, readAt, onSaved }: { h: Healing; open: Spot; readAt: number; onSaved: () => void }) {
  const { status: t } = useT();
  const todays = open.days[open.days.length - 1];
  const server: BodyAnswer | null = open.answeredToday ? (todays?.answer ?? null) : null;
  // §13.5: this page answers through the day's queue, the one the Vandaag card uses: its taps, failures and stored answers are shared.
  // The last day of an open episode is today.
  const { picked, track, tap, retry } = useSpotAnswer(todays?.date ?? open.lastEntryDate, h.part, server, readAt);
  const failed = track?.kind === "failed" ? track : null;
  const closed = failed?.error instanceof ApiError && failed.error.code === NO_FOLLOW_UP;
  const selected = picked;
  const part = partPhrase(h.part);
  // a stored answer, by a tap or by "Opnieuw": the page reads its healing again (the verdict on Vandaag is the queue's re-read);
  // not when it was already stored at the first draw
  const kind = track?.kind;
  const was = useRef(kind);
  useEffect(() => {
    if (was.current !== "saved" && kind === "saved") onSaved();
    was.current = kind;
  }, [kind, onSaved]);

  return (
    <section className="v3-panel v3-card" aria-labelledby="v3-spot-q">
      <p className="v3-q" id="v3-spot-q" style={{ marginTop: 0 }}>
        <SeverityMark severity={open.severity} />
        {t.spotPage.question(part)}
        <span>{t.spotPage.questionSub}</span>
      </p>
      <Track
        label={t.checkin.spotTrack(part)}
        options={ANSWERS.map((a) => ({ value: a, label: t.strip.answers[a] }))}
        value={selected}
        onSelect={tap}
      />
      <p className="v4-saved" aria-live="polite">
        {failed !== null && !closed && (
          <>
            {t.checkin.notSaved} ·{" "}
            <button type="button" className="v4-textbtn" aria-disabled={failed.retrying || undefined} onClick={() => !failed.retrying && retry()}>
              {t.checkin.retry}
            </button>
          </>
        )}
      </p>
      <div className="v3-foot">
        <p>{t.spotPage.sameRecord}</p>
      </div>
      {closed && (
        <p className="v3-problem" role="alert">
          {t.spotPage.closedSub}
        </p>
      )}
    </section>
  );
}

/**
 * The spot page (system.md §3 "Spot", §7, mock `heal`): eyebrow (part · kind · since · healing word) → "Dag N. Bij
 * jou meestal …" → curve + Wat zie je? → today's question → Wat bij jou samenvalt + the physio line (always) → Wat
 * je meldde → Eerdere keren (dates + days only). A part with nothing open shows its history; an unknown id says so.
 */
export function SpotView({ part }: { part: string }) {
  const { status: t, v2 } = useT();
  const [attempt, setAttempt] = useState(0);
  const [state, setState] = useState<State>({ kind: "loading" });

  useEffect(() => {
    let live = true;
    const readAt = readStarted();
    getHealing(part).then(
      (h) => live && setState({ kind: "ready", h, readAt }),
      (error: unknown) => live && setState({ kind: "error", error }),
    );
    return () => {
      live = false;
    };
  }, [part, attempt]);

  const reread = useCallback(() => setAttempt((n) => n + 1), []);
  const title = t.cap(partPhrase(part));
  const back = { href: "/", label: t.spotPage.back };
  if (state.kind === "loading") return <PageLoading title={title} back={back} text={t.loading} />;
  if (state.kind === "error") {
    const invalid = state.error instanceof ApiError && state.error.code === INVALID_PART;
    return <PageError title={title} back={back} error={state.error} onRetry={reread} fallback={invalid ? t.spotPage.invalid : t.spotPage.loadError} />;
  }
  const h = state.h;
  const open = h.open;
  const usual = h.usual;
  const pattern = h.patterns?.patterns.filter((p) => p.status === "OK" && (p.direction === "WORSE" || p.direction === "BETTER")) ?? [];

  const eyebrow = open ? (
    <>
      <SeverityMark severity={open.severity} />
      {title} · {kindWord(t, open.kind)} · {t.spotPage.since(shortDate(open.since))} · <span className="v3-w">{healingWord(t, open)}</span>
    </>
  ) : (
    title
  );

  return (
    <main className="v3-page" data-state="ready" data-open={open ? "true" : "false"}>
      <Lede
        back="/"
        eyebrow={eyebrow}
        title={open ? t.spotPage.day(open.day) : t.spotPage.closed}
        soft={open ? (usual ? t.spotPage.usual(usual.low, usual.high) : t.spotPage.nth(open.earlierEpisodes + 1)) : undefined}
        sub={open ? (open.trend ? t.spot.last[open.trend] : undefined) : t.spotPage.closedSub}
      />
      <div className="v3-cols">
        <div className="v3-col">
          {open && (
            <section className="v3-panel v3-card">
              <p className="v3-take">{h.past.length > 0 ? t.spotPage.take(h.past.length) : t.spotPage.takeFirst}</p>
              <HealCurve h={h} todayAnswered={open.answeredToday} />
              <div className="v3-see">
                <b>{v2.watZieJe}</b>
                {t.spotPage.see}
              </div>
            </section>
          )}
          <TodayQuestion h={h} readAt={state.readAt} onSaved={reread} />
          <div className="v3-block">
            <SpotHelp part={part} />
          </div>
        </div>
        <div className="v3-col">
          <section aria-labelledby="v3-assoc-h">
            <div className="v3-sechead">
              <h2 id="v3-assoc-h">{t.spotPage.assoc}</h2>
              <span>{t.spotPage.assocSub}</span>
            </div>
            <div className="v3-panel v3-card v3-assoc">
              {pattern.length === 0 && <p className="v3-sub2">{t.spotPage.assocNone}</p>}
              {pattern.map((p) => (
                <p key={patternKey(h.part, p)}>
                  {p.direction === "WORSE" ? t.spotPage.assocWorse(patternWhat(p)) : t.spotPage.assocBetter(patternWhat(p))}
                  <small>{t.spotPage.assocN(p.direction === "WORSE" ? p.worse : p.better, p.n)}</small>
                </p>
              ))}
              <p className="v3-physio">{t.spotPage.physio}</p>
            </div>
          </section>
          {open && (
            <section aria-labelledby="v3-rep-h">
              <div className="v3-sechead">
                <h2 id="v3-rep-h">{t.spotPage.reports}</h2>
                <span>{t.spotPage.reportsSub}</span>
              </div>
              <ul className="v3-panel v3-reports">
                {h.reports.map((r) => (
                  <li key={r.date}>
                    <span className="v3-d num">
                      {weekdayShort(r.date)} {shortDate(r.date)}
                    </span>
                    {r.severity ? <SeverityMark severity={r.severity} /> : <span aria-hidden="true" />}
                    <span>
                      <b>{r.answer ? t.strip.answers[r.answer] : t.spotPage.reportRating(kindWord(t, r.kind), r.severity ? t.severity[r.severity] : "")}</b>
                      <span className="v3-s">
                        {r.sessionsThatDay.length > 0 ? r.sessionsThatDay.map((x) => x.name ?? x.typeKey ?? "").join(", ").toLowerCase() : t.spotPage.rest}
                      </span>
                    </span>
                  </li>
                ))}
                {!open.answeredToday && (
                  <li>
                    <span className="v3-d num">
                      {weekdayShort(open.days[open.days.length - 1]?.date ?? open.lastEntryDate)} {shortDate(open.days[open.days.length - 1]?.date ?? open.lastEntryDate)}
                    </span>
                    <span className="v3-pend" aria-hidden="true" />
                    <span>
                      <b>{t.spotPage.notYet}</b>
                      <span className="v3-s">{t.spot.today}</span>
                    </span>
                  </li>
                )}
              </ul>
            </section>
          )}
          <section aria-labelledby="v3-past-h">
            <div className="v3-sechead">
              <h2 id="v3-past-h">{t.spotPage.past}</h2>
              {h.past.length > 0 && <span>{t.spotPage.pastSub(h.past.length)}</span>}
            </div>
            <ul className="v3-panel v3-eps">
              {h.past.length === 0 && (
                <li>
                  <span>{t.spotPage.pastNone}</span>
                </li>
              )}
              {h.past.map((p) => (
                <li key={p.since}>
                  <b className="num">
                    {shortDate(p.since)} – {shortDate(p.until)}
                  </b>
                  <span>
                    {t.spotPage.pastDays(p.days)}
                    {p.closedBy === "LAPSED" ? ` · ${t.spotPage.lapsed}` : ""}
                  </span>
                </li>
              ))}
            </ul>
          </section>
        </div>
      </div>
    </main>
  );
}
