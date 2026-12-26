"use client";

import { useCallback, useEffect, useRef, useState } from "react";
import { useT } from "@/components/i18n/LangProvider";
import { PageError, PageLoading } from "@/components/home/PageState";
import { SpotHelp } from "@/components/coach/SpotHelp";
import { SeverityMark } from "@/components/v2/Marks";
import { Track } from "@/components/ui/Track";
import { isOffline, queueDayAnswering, readStarted } from "@/lib/checkinSaver";
import { ApiError, getHealing, getStatus, INVALID_PART, type BodyAnswer, type Healing } from "@/lib/api";
import { useSpotAnswer } from "./useCheckinSaver";
import { partPhrase } from "@/lib/bodyParts";
import { NBSP } from "@/lib/allSpotsRow";
import { ANSWERS } from "@/lib/followUps";
import { nb } from "@/lib/food";
import { patternKey, patternWhat } from "@/lib/painCopy";
import { fill } from "@/lib/planWords";
import { keepRanges, wholeRange } from "@/lib/rangeText";
import { knownProvisional } from "@/lib/lastStatus";
import { isAsked } from "@/lib/spotAsk";
import { useDayChange } from "@/components/useDayChange";
import { healingWord, kindWord, shortDate, weekdayShort } from "@/lib/status";
import { Lede } from "./AllNumbersView";
import { Tick } from "./CheckInPanel";
import { HealCurve } from "./Charts";
import "./status.css";

/**
 * What the page asks (v5 §13.5 "The spot page"): the day of the queue it answers through, the answer the server holds (null: none yet)
 * and when the read of that answer started (`readStarted`, taken before its request left). `provisional`: the status said so.
 */
interface Ask {
  day: string;
  server: BodyAnswer | null;
  readAt: number;
  provisional: boolean;
}

/** `ask`: null = no question (a spot reported for the first time today, or a closed one with no answer of today). */
type State = { kind: "loading" } | { kind: "error"; error: unknown } | { kind: "ready"; h: Healing; ask: Ask | null };

/**
 * ADR 0048 R28: is the verdict of `day` provisional? The last status served for that day says (any page read it); none known: the
 * status is read once, and a failed read (or a status of another day) means not provisional.
 */
async function provisionalOn(day: string): Promise<boolean> {
  const known = knownProvisional(day);
  if (known !== null) return known;
  try {
    const s = await getStatus();
    return s.date === day && s.verdict.provisional;
  } catch {
    return false;
  }
}

/**
 * Which question the page asks, and from which day's queue. An open spot is asked by the shared rule (`isAsked`: open before today, or an
 * answer of today, stored or held). A spot that is not open (closed by "Weg", or removed): the queue's answer of it, else - the web-only
 * line - today's answer from `GET /api/status`; when that read fails there is no question and the head stands.
 */
async function askFor(h: Healing, readAt: number): Promise<Ask | null> {
  const queued = queueDayAnswering(h.part);
  const open = h.open;
  if (open) {
    const todays = open.days[open.days.length - 1];
    const day = todays?.date ?? open.lastEntryDate; // the last day of an open episode is today
    const answered = new Set(queued !== null || open.answeredToday ? [h.part] : []);
    if (!isAsked(open, day, answered)) return null;
    return { day, server: open.answeredToday ? (todays?.answer ?? null) : null, readAt, provisional: await provisionalOn(day) };
  }
  if (queued !== null) return { day: queued, server: null, readAt, provisional: await provisionalOn(queued) };
  const statusAt = readStarted();
  try {
    const s = await getStatus();
    const a = s.verdict.checkin.spotAnswers.find((x) => x.part === h.part);
    return a ? { day: s.date, server: a.answer, readAt: statusAt, provisional: s.verdict.provisional } : null;
  } catch {
    return null;
  }
}

/**
 * Today's question for this spot (D81 section 3, B17): the Vandaag track, the same follow-up record as Even checken's
 * (one answer counts). A tap SAVES (no Opslaan); another tap changes it. The track stays for the rest of the day with today's answer
 * selected ("Weg" too); its line is the card's, from the day's queue: stored, failed with "Opnieuw", or refused for good.
 */
function Question({ h, ask, onSaved }: { h: Healing; ask: Ask; onSaved: () => void }) {
  const { status: t } = useT();
  // §13.5: this page answers through the day's queue, the one the Vandaag card uses: its taps, failures and stored answers are shared.
  const { picked, track, tap, retry } = useSpotAnswer(ask.day, h.part, ask.server, ask.readAt);
  const failed = track?.kind === "failed" ? track : null;
  const refused = track?.kind === "refused";
  const part = partPhrase(h.part);
  // a stored answer, by a tap or by "Opnieuw": the page reads its healing again (the verdict on Vandaag is the queue's re-read);
  // not when it was already stored at the first draw. A refusal does not re-read: its sentence stays until the next visit.
  const kind = track?.kind;
  const was = useRef(kind);
  useEffect(() => {
    if (was.current !== "saved" && kind === "saved") onSaved();
    was.current = kind;
  }, [kind, onSaved]);
  // an answer of today that is stored: the queue's, else the server's. Under way (pending) it is not stored yet and says nothing.
  const stored = picked !== null && track?.kind !== "pending" && !failed && !refused;

  // §13.5 "Spoken": "Opnieuw" stays in place while it sends (aria-disabled, so it keeps the focus) and is not usable. Failed again: it keeps the
  // focus. Stored: the focus goes to the selected word of this track, but only if it was still on "Opnieuw" (the button is gone, so the page has it).
  const focusRetry = useRef(false);
  const card = useRef<HTMLElement>(null);
  useEffect(() => {
    if (!focusRetry.current) return;
    if (failed?.retrying) return;
    focusRetry.current = false;
    if (track?.kind !== "saved") return;
    const at = document.activeElement;
    if (at && at !== document.body) return;
    card.current?.querySelector<HTMLElement>('[role="radio"][aria-checked="true"]')?.focus();
  }, [track, failed]);

  return (
    <section className="v3-panel v3-card" aria-labelledby="v3-spot-q" ref={card}>
      {/* the subject as on the Vandaag card, without a mark (the eyebrow has it); the caption on its own line under it (BL-268) */}
      <p className="v4-q-h v3-spot-q" id="v3-spot-q">
        <span className="v3-spot-q-t">{t.spotPage.question(part)}</span>
      </p>
      <p className="v4-q-sub">{t.checkin.spotQ}</p>
      <Track
        label={t.checkin.spotTrack(part)}
        options={ANSWERS.map((a) => ({ value: a, label: t.strip.answers[a] }))}
        value={picked}
        onSelect={tap}
      />
      {/* the line under the track, its room reserved from the start (a failed or refused line may grow below it) */}
      <p className="v4-saved v4-saved-keep" aria-live="polite">
        {stored && (
          <>
            <Tick />
            {ask.provisional ? t.checkin.savedProvisional : t.checkin.saved}
          </>
        )}
        {failed !== null && (
          <>
            {fill(isOffline(failed.error) ? t.checkin.failedOffline : t.checkin.failed, { answer: t.strip.answers[failed.value as BodyAnswer] })}
            {NBSP}·{" "}
            <button type="button" className="v4-textbtn" aria-disabled={failed.retrying || undefined} onClick={() => {
                if (failed.retrying) return;
                focusRetry.current = true;
                retry();
              }}>
              {t.checkin.retry}
            </button>
          </>
        )}
        {refused && t.checkin.refused}
      </p>
      {/* the closing sentence: "Tik een ander om het te wijzigen." only while an answer is selected; none after a refusal */}
      {!refused && (
        <div className="v3-foot">
          <p>{picked !== null ? `${t.checkin.alsoToday} ${t.checkin.tapOther}` : t.checkin.alsoToday}</p>
        </div>
      )}
    </section>
  );
}

/**
 * The spot page (system.md §3 "Spot", §7, mock `heal`): eyebrow (part · kind · since · healing word) → "Dag N. Bij
 * jou meestal …" → curve + Wat zie je? → today's question → Wat bij jou samenvalt + the physio line (open spots) → Wat
 * je meldde → Eerdere keren (dates + days only). A part with nothing open shows its history; an unknown id says so. A spot closed
 * today by "Weg" keeps its question (v5 §13.5, BL-263) and its head says it is not open.
 */
export function SpotView({ part }: { part: string }) {
  const { status: t, v2 } = useT();
  const [attempt, setAttempt] = useState(0);
  const [state, setState] = useState<State>({ kind: "loading" });

  useEffect(() => {
    let live = true;
    const readAt = readStarted();
    getHealing(part).then(
      (h) =>
        askFor(h, readAt).then((ask) => {
          if (live) setState({ kind: "ready", h, ask });
        }),
      (error: unknown) => {
        if (live) setState({ kind: "error", error });
      },
    );
    return () => {
      live = false;
    };
  }, [part, attempt]);

  const reread = useCallback(() => setAttempt((n) => n + 1), []);
  // ADR 0048 R27: left open over midnight, the page asks again through the new day (its question remounts per day, see below);
  // the answers held for the old day stay in their queue.
  useDayChange(reread);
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
      <span>
        {nb(`${title} · ${kindWord(t, open.kind)} · ${t.spotPage.since(shortDate(open.since))} · `)}
        <span className="v3-w">{healingWord(t, open)}</span>
      </span>
    </>
  ) : (
    title
  );

  return (
    <main className="v3-page" data-state="ready" data-open={open ? "true" : "false"}>
      <Lede
        back="/"
        eyebrow={eyebrow}
        // a spot that is not open: the head says so (the name stays in the eyebrow, not twice), the earlier times are named only when there are any
        title={open ? t.spotPage.day(open.day) : t.spotPage.closed}
        soft={open ? (usual ? keepRanges(t.spotPage.usual(usual.low, usual.high)) : t.spotPage.nth(open.earlierEpisodes + 1)) : h.past.length > 0 ? ` ${t.spotPage.earlierBelow}` : undefined}
        sub={open ? (open.trend ? t.spot.last[open.trend] : undefined) : undefined}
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
          {state.ask && <Question key={state.ask.day} h={h} ask={state.ask} onSaved={reread} />}
          {/* a spot that is not open has no "Wat helpt" and no strength line (§13.5 "The spot page") */}
          {open && (
            <div className="v3-block">
              <SpotHelp part={part} />
            </div>
          )}
        </div>
        <div className="v3-col">
          {/* a closed spot has this section only with patterns, and never the advice to see a physiotherapist "als het niet weg is" */}
          {(open || pattern.length > 0) && (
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
                    <small>{nb(t.spotPage.assocN(p.direction === "WORSE" ? p.worse : p.better, p.n))}</small>
                  </p>
                ))}
                {open && <p className="v3-physio">{t.spotPage.physio}</p>}
              </div>
            </section>
          )}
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
              {h.past.length > 0 && <span>{nb(t.spotPage.pastSub(h.past.length, open === null))}</span>}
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
                    {wholeRange(`${shortDate(p.since)} – ${shortDate(p.until)}`)}
                  </b>
                  <span>
                    {t.spotPage.pastDays(p.days)}
                    {p.closedBy === "LAPSED" ? nb(` · ${t.spotPage.lapsed}`) : ""}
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
