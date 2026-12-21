"use client";

import Link from "next/link";
import { useEffect, useRef, useState, type ReactNode } from "react";
import { peekCheckinQueue, type SaverValue } from "@/lib/checkinSaver";
import { ENERGY_ID, useCheckinSaver } from "./useCheckinSaver";
import { useT } from "@/components/i18n/LangProvider";
import { useNog } from "@/components/nogarmin/useNog";
import { SeverityMark } from "@/components/v2/Marks";
import { Chevron } from "@/components/ui/Chevron";
import { Track } from "@/components/ui/Track";
import type { BodyAnswer, BodyKind, BodySeverity, Home, Spot, Status } from "@/lib/api";
import { partPhrase } from "@/lib/bodyParts";
import { ANSWERS } from "@/lib/followUps";
import { isCheckin } from "@/lib/checkinVerdict";
import { fill } from "@/lib/planWords";
import { callWord, doneSummary, healingWord, kindWord, stripQuestions } from "@/lib/status";
import { NBSP, allMembers, allSpotsStands, allSpotsState, allTargets, isSilent, leavingAt, scrollDelta } from "@/lib/allSpotsRow";
import { DayRail } from "./Glyphs";
import { AllSpotsRow } from "./AllSpotsRow";
import { Tick } from "./Tick";
import { NEW_SPOT_HREF } from "./Answers";

/** The page keeps this much between the row (or the first spot) with its answers and the phone dock when the spots open (v5 §13.5 "When it opens"). */
const SCROLL_MARGIN = 8;

/**
 * The room the phone dock takes at the bottom of the viewport (it floats over the page), 0 where there is none (wide: the bar is a sidebar).
 * Measured from the bar itself, never assumed.
 */
function dockClearance(): number {
  const nav = document.querySelector(".ui-nav")?.getBoundingClientRect();
  return nav && nav.top > window.innerHeight / 2 ? Math.max(0, window.innerHeight - nav.top) : 0;
}

/**
 * When the spots open the page moves up just enough that `top`..`bottom` (the all-spots row, or with one or two spots the first spot with its
 * answers) stands at least 8 above the dock; at large text its title comes to the top. Reduce motion: without movement. Measured in the
 * viewport the page scrolls in; the focus has been placed with `preventScroll`, so this is the only movement.
 */
function scrollSpotsIntoView(top: Element, bottom: Element): void {
  if (typeof window.scrollBy !== "function") return;
  const a = top.getBoundingClientRect();
  const b = bottom.getBoundingClientRect();
  const large = document.documentElement.dataset.display === "large";
  const delta = scrollDelta(a.top, b.bottom, window.innerHeight, dockClearance(), SCROLL_MARGIN, large);
  if (delta === 0) return;
  const calm = window.matchMedia?.("(prefers-reduced-motion: reduce)").matches ?? false;
  window.scrollBy({ top: delta, behavior: calm ? "auto" : "smooth" });
}

type Question = { id: string; part: string | null; severity: BodySeverity | null; kind: BodyKind | null };
type Value = SaverValue;

export { Tick };

/**
 * V5-2 §13.2 (2026-12-17, BL-265): "Er doet iets pijn ›", a plain row of the Even checken card in EVERY state of it: the first thing
 * after the questions (under the status line, the last spot, "Wijzig" or "Check-in aanpassen"), before the evening's journal row.
 * Under the label one line: `spot.newSub`, or, once a spot was reported for the first time today (the served spots on day 1),
 * the drawn tick + `spot.newToday` (the text carries no "✓") with their names, for the rest of the day. It opens the body editor
 * at the region picker, dated today.
 */
function NewSpotRow({ spots }: { spots: Spot[] }) {
  const { status: t } = useT();
  const today = spots.filter((x) => x.day === 1).map((x) => partPhrase(x.part));
  const sub = today.length > 0 ? fill(t.spot.newToday, { spots: today.join(", ") }) : t.spot.newSub;
  return (
    <Link className="v5-new" href={NEW_SPOT_HREF} aria-label={`${t.spot.new}. ${sub}`}>
      <span>
        <b>{t.spot.new}</b>
        {today.length > 0 ? (
          <small className="v5-new-done">
            <Tick />
            <span>{sub}</span>
          </small>
        ) : (
          <small>{sub}</small>
        )}
      </span>
      <Chevron />
    </Link>
  );
}

const ENERGY: Question = { id: ENERGY_ID, part: null, severity: null, kind: null };

/**
 * The questions of THIS visit, frozen at mount: answering never removes a row (D5: no height change while answering). The
 * energy question stays while spots are due, with its stored word selected (§13.5 "Energy known from an earlier visit").
 */
function openQuestions(s: Status, home: Home | null): Question[] {
  const spots = stripQuestions(s, home).map((q) => ({ id: q.part, part: q.part, severity: q.severity, kind: q.kind }));
  return !s.verdict.checkin.done || spots.length > 0 ? [ENERGY, ...spots] : [];
}

/** A spot that is no longer open: only its name, track and line (§13.5). Open spots get their mark, kind and day from the status. */
const nameOnly = (part: string): Question => ({ id: part, part, severity: null, kind: null });

/** Wijzig: the energy question and today's answered spots (the queue holds what was answered). */
const editQuestions = (s: Status): Question[] => [ENERGY, ...s.verdict.checkin.spotAnswers.map((a) => nameOnly(a.part))];

/** What the server holds as today's answers (§13.5 "A newer served status fills in"): the energy word and every answered spot. */
function servedAnswers(s: Status): Record<string, Value> {
  const served: Record<string, Value> = s.verdict.checkin.energy != null ? { energy: s.verdict.checkin.energy } : {};
  for (const a of s.verdict.checkin.spotAnswers) served[a.part] = a.answer;
  return served;
}

/**
 * v5 §13.5 "Hoe voel je je?" (was QuestionStrip, then the compact card): the five words stand open on the first view, nothing
 * selected, a tap SAVES through the existing PUTs (energy → /api/checkin/today, spot → /api/body/today/{part}/follow-up).
 * No Primary in any state. The status line under the words has its full height from the first view and tells what the tap
 * did; sore spots that are due wait behind one link ("Nog 3 zere plekken ›") and open all at once (three or more: with the
 * all-spots row above them). "Er doet iets pijn ›" is the first row after the questions in every state. A failed save reverts the
 * segment to the stored answer and says "‘Moe’ is niet opgeslagen · Opnieuw" under that track. When the last question is
 * saved and the debounced re-read landed, the status line becomes "✓ Meegenomen · je advies blijft …" at the same height;
 * the NEXT visit renders collapsed: "Meegenomen: …" + Wijzig. Wide: each spot's subject line carries the day rail.
 */
export function CheckInPanel({
  s,
  home,
  onSaved,
  canAskCoach = true,
  readAt,
}: {
  s: Status;
  home: Home | null;
  onSaved: () => Promise<boolean>;
  /** The app's `canAskCoach` (coach on, a model, available; only a known "off" is false): without it the card has no "Vertel het de coach" link. */
  canAskCoach?: boolean;
  /** The moment the read of `s` started (`readStarted`, taken before its request left): the queue lets `s` replace only what is older. */
  readAt: number;
}) {
  const { status: t, v2 } = useT();
  const { n } = useNog();
  // §13.5: the card stays open, with its line, while the day's queue has a save running, waiting or failed, whatever the status says
  const [heldAtStart] = useState(() => peekCheckinQueue(s.date)?.held() ?? []);
  const busyAtStart = heldAtStart.length > 0;
  const [questions, setQuestions] = useState<Question[]>(() => {
    const open = openQuestions(s, home);
    if (!busyAtStart) return open;
    // a held spot that neither the follow-ups nor today's answers list any more still gets its row (name, track, line)
    const all = [...open, ...editQuestions(s), ...heldAtStart.map(nameOnly)];
    return all.filter((q, i) => all.findIndex((x) => x.id === q.id) === i);
  });
  // ADR 0033 5.2 / D92: a call from the check-in alone has no night to wait for, and the check-in is its first read: the
  // due spots are open from the start and stay open for the visit.
  const checkin = isCheckin(s);
  const [opened, setOpened] = useState(checkin || busyAtStart);
  // While the headline still asks (INSUFFICIENT_DATA) it already says "Hoe voel je je vandaag?": the card is titled
  // "Even checken" and its status line is empty (but there), fixed for the visit as the app does.
  const [askAtStart] = useState(() => checkin && s.verdict.call.level === null);
  // a CHECKIN call never says "Meegenomen" (§13.5 CHECKIN row), also not in the visit of the answer itself
  const [checkinAtStart] = useState(checkin);
  const [initialCall] = useState(() => s.verdict.call.level);
  // §13.5 "Saving, both clients": the order of saves, the selection and "Meegenomen" live in `lib/checkinSaver.ts`; this draws them.
  // The queue is the day's, outside this card (`checkinQueue`): leaving the card keeps what is under way, and each newer status fills in.
  const { saver, view } = useCheckinSaver(s.date, servedAnswers(s), readAt, {
    ids: () => questions.map((q) => q.id),
    reread: onSaved,
    canComplete: () => !checkinAtStart,
  });
  const { picked, tracks: saves, complete } = view;
  const focusRetry = useRef<string | null>(null);
  const focusSpots = useRef(false);
  const card = useRef<HTMLElement>(null);
  // BL-264 (§13.5 "All sore spots in one tap"): the visit that STARTED with three or more asked spots without an answer has the all-spots
  // row for the whole visit, however many are answered meanwhile; never under "Wijzig".
  // A visit that starts with a SPOT save held (a spot page and back while the row's saves run) counts every spot the card shows with its
  // mark and day: one that stored meanwhile is no longer listed as open, and the row must not go. A held energy save alone does not count
  // (§13.5 "When", lead 2026-12-18).
  const [dueAtStart] = useState(() =>
    heldAtStart.some((id) => id !== ENERGY_ID)
      ? questions.filter((q) => q.part !== null && s.recovery.spots.some((x) => x.part === q.part)).length
      : openQuestions(s, home).filter((q) => q.part !== null).length,
  );
  const [expanded, setExpanded] = useState(false);
  // the spots that left "all" (refused for good at the last tap in the row) and the spots last tapped FROM the row: the row speaks for those, their own lines are silent
  const [leftAll, setLeftAll] = useState<ReadonlySet<string>>(new Set());
  const [quiet, setQuiet] = useState<ReadonlySet<string>>(new Set());
  const shownSpots = opened ? questions.filter((q) => q.part !== null) : [];
  const members = allMembers(
    shownSpots.map((q) => [q.id, s.recovery.spots.some((x) => x.part === q.part)] as const),
    leftAll,
  );
  const allRow = allSpotsStands(dueAtStart, expanded) && members.length > 0;

  // §13.5 focus: "Opnieuw" stays where it is while it sends. Failed again: it keeps the focus. Stored: the focus goes to the selected
  // word of that track, but only if it was still on "Opnieuw" (the button is gone, so the page has it) and not on another control.
  useEffect(() => {
    const id = focusRetry.current;
    if (id === null) return;
    const state = saves[id];
    if (state?.kind === "failed" && state.retrying) return;
    focusRetry.current = null;
    if (state?.kind !== "saved") return;
    const at = document.activeElement;
    if (at && at !== document.body) return;
    card.current?.querySelector<HTMLElement>(`[data-q="${id}"] [role="radio"][aria-checked="true"]`)?.focus();
  }, [saves]);
  useEffect(() => {
    if (!opened || !focusSpots.current) return;
    focusSpots.current = false;
    const root = card.current;
    if (!root) return;
    // the link's focus goes to the first thing that opened: the row's first answer (nothing is chosen by that), else the first spot's
    const firstSpot = root.querySelector<HTMLElement>('[data-q]:not([data-q="energy"])');
    const row = allRow ? root.querySelector<HTMLElement>("[data-all]") : null;
    (row ?? firstSpot)?.querySelector<HTMLElement>('[role="radio"][tabindex="0"]')?.focus({ preventScroll: true });
    const top = row ?? firstSpot;
    const bottom = row ?? firstSpot?.querySelector(".ui-track");
    if (top && bottom) scrollSpotsIntoView(top, bottom);
  }, [opened, allRow]);

  const journalRow =
    s.phase === "EVENING" ? (
      <Link className="v3-extra" href="/journal?from=check-in">
        <span>
          <b>{t.strip.journal}</b>
          {t.strip.journalSub}
        </span>
        <Chevron />
      </Link>
    ) : null;

  // The next visit with everything answered: collapsed to the Meegenomen line + Wijzig (a cut, no animation).
  if (questions.length === 0) {
    const hasFacts = s.verdict.checkin.energy != null || s.verdict.checkin.spotAnswers.length > 0;
    // nothing to show of the check-in: the card is still the home of "Er doet iets pijn" (V5-2 §13.5), a one-row card without a hairline
    if (!hasFacts && !journalRow)
      return (
        <div className="v4-check v4-check-done v4-check-askonly">
          <NewSpotRow spots={s.recovery.spots} />
        </div>
      );
    const edit = () => {
      setQuestions(editQuestions(s));
      setExpanded(true); // under "Wijzig" there is no all-spots row: nobody is one tap from overwriting three answers
      // Wijzig opens the tracks and nothing more: the status is already served (every mount and every newer read serves it), the queue is left alone
      setOpened(true);
    };
    return (
      <section className={`v4-check v4-check-done${checkin && hasFacts ? " v4-check-door" : ""}`} aria-label={t.checkin.title} data-collapsed="">
        {hasFacts &&
          (checkin ? (
            // ADR 0033 E43 (O3 fix 2 C1): on a CHECKIN call the verdict above already IS the check-in, so the card repeats
            // nothing (no "Meegenomen" sentence, no "Je advies …"): one door that opens the check-in for editing
            <button type="button" className="v3-extra v4-check-edit" onClick={edit}>
              <span>
                <b>{n("nog.checkin.edit")}</b>
              </span>
              <Chevron />
            </button>
          ) : (
            <p className="v3-qs-done">
              <span className="v3-ok" aria-hidden="true">
                ✓
              </span>
              <span>
                <b>{t.strip.done}</b> {doneSummary(t, s)}
              </span>
              <button type="button" className="v3-linkbtn" onClick={edit}>
                {t.strip.edit}
              </button>
            </p>
          ))}
        <NewSpotRow spots={s.recovery.spots} />
        {journalRow}
      </section>
    );
  }

  const provisional = s.verdict.provisional;
  const spots = shownSpots;
  const dueSpots = questions.filter((q) => q.part !== null).length;
  const spotsLink = !opened && dueSpots > 0;
  const word = callWord(t, s.verdict.call.level);
  const savedLine = (long: boolean) => (long ? (provisional ? t.checkin.savedProvisional : t.checkin.saved) : t.checkin.savedShort);
  const energyWord = (v: Value) => (typeof v === "number" ? (v2.energyWords[v - 1] ?? "") : "");

  // a spot tapped or retried by itself speaks for itself again (after a tap in the row only the row's line speaks)
  const unquiet = (id: string) => setQuiet((q) => (q.has(id) ? new Set([...q].filter((x) => x !== id)) : q));
  // the row has no answer and no request of its own: a tap is a tap on every one of "all" through the day's queue
  const tapRow = (word: BodyAnswer) => {
    const now = saver.getView();
    const gone = new Set([...leftAll, ...leavingAt(now)]);
    setLeftAll(gone);
    const targets = allTargets(allMembers(shownSpots.map((q) => [q.id, s.recovery.spots.some((x) => x.part === q.part)] as const), gone), now, word);
    setQuiet((q) => new Set([...q, ...targets]));
    for (const id of targets) saver.tap(id, word);
  };

  // "Opnieuw" stays in place while it sends (aria-disabled, not disabled: a disabled button drops the focus)
  const retryButton = (id: string, retrying: boolean) => (
    <button
      type="button"
      className="v4-textbtn"
      aria-disabled={retrying || undefined}
      onClick={() => {
        if (retrying) return;
        focusRetry.current = id;
        unquiet(id);
        saver.retry(id);
      }}
    >
      {t.checkin.retry}
    </button>
  );

  const energy = saves.energy;
  const energyValue = picked.energy;
  let status: ReactNode = null;
  if (complete) {
    status = (
      <span className="v4-taken">
        <Tick />
        {t.checkin.taken(word, word !== null && s.verdict.call.level !== initialCall)}
      </span>
    );
  } else if (energy?.kind === "failed") {
    status = (
      <>
        {fill(t.checkin.failed, { answer: energyWord(energy.value) })}{NBSP}· {retryButton(ENERGY_ID, energy.retrying)}
      </>
    );
  } else if (energyValue !== undefined && energy?.kind !== "pending") {
    status = (
      <span className="v4-saved-in">
        <Tick />
        {savedLine(energy?.kind === "saved" && !spotsLink)}
      </span>
    );
  } else if (!askAtStart) {
    status = provisional ? t.checkin.provisional : t.checkin.counts;
  }

  return (
    // no region name of its own: the heading and the track's name already say it, so it is not read three times (§13.5 "Spoken")
    <section className="v4-check v5-feel" ref={card}>
      <div className="v5-feel-h">
        <h2 id="v4-check-h">{askAtStart ? t.checkin.title : t.checkin.energyQ}</h2>
        {canAskCoach && !checkin && (
          <Link className="v5-feel-coach" href="/coach?intent=checkin">
            {t.checkin.askCoach}
            <Chevron />
          </Link>
        )}
      </div>
      <div data-q="energy">
        <Track
          label={t.checkin.energyQ}
          size={56}
          options={v2.energyWords.map((w, i) => ({ value: i + 1, label: w }))}
          value={typeof energyValue === "number" ? energyValue : null}
          onSelect={(v) => saver.tap(ENERGY_ID, v)}
        />
      </div>
      <div className="v5-feel-foot" data-linked={spotsLink || undefined}>
        <p className="v5-feel-st" aria-live="polite">
          {status}
        </p>
        {spotsLink && (
          <button
            type="button"
            className="v5-feel-spots"
            onClick={() => {
              focusSpots.current = true;
              setOpened(true);
            }}
          >
            {dueSpots === 1 ? t.checkin.moreSpot : fill(t.checkin.moreSpots, { n: dueSpots })}
            <Chevron />
          </button>
        )}
      </div>
      {allRow && <AllSpotsRow state={allSpotsState(members, view)} count={members.length} onTap={tapRow} />}
      {spots.map((q) => {
        const part = q.part as string;
        const state = saves[q.id];
        const value = picked[q.id] ?? null;
        const spot = s.recovery.spots.find((x) => x.part === part);
        const name = t.cap(partPhrase(part));
        const answer = typeof value === "string" ? value : null;
        const severity = spot?.severity ?? q.severity;
        return (
          <div key={q.id} className="v4-q v4-q-row" data-q={part}>
            <p className="v4-q-h">
              {/* no mark for a spot that is no longer open: an empty ring would say "licht" */}
              {severity && <SeverityMark severity={severity} />}
              <Link className="v4-q-name" href={`/body/${part}`}>
                {name} <span aria-hidden="true">›</span>
              </Link>
              <span className="v4-q-d">
                {kindWord(t, spot?.kind ?? q.kind)}
                {spot && t.spot.line(spot.day).trimEnd()}
              </span>
              {spot && <span className="v4-q-w">{healingWord(t, spot)}</span>}
            </p>
            <p className="v4-q-sub">{t.checkin.spotQ}</p>
            {spot?.usual && spot.days.length >= 2 && (
              <span className="v4-q-rail">
                <DayRail
                  days={spot.days}
                  usual={spot.usual}
                  answered={answer === null ? null : answer === "GONE" ? "GONE" : "OTHER"}
                  label={t.checkin.rail(partPhrase(part), spot.day, spot.usual.low, spot.usual.high)}
                  usualWord={t.spot.usualGone}
                  dayWord={t.checkin.railDay(spot.day)}
                />
              </span>
            )}
            <Track
              label={t.checkin.spotTrack(partPhrase(part))}
              options={ANSWERS.map((a) => ({ value: a, label: t.strip.answers[a] }))}
              value={answer}
              onSelect={(v) => {
                unquiet(q.id);
                saver.tap(q.id, v);
              }}
            />
            <p className="v4-saved" aria-live={isSilent(q.id, quiet) ? "off" : "polite"}>
              {state?.kind === "saved" && (
                <>
                  <Tick />
                  {savedLine(true)}
                </>
              )}
              {state?.kind === "refused" && t.checkin.refused /* §13.5 "Refused for good": no "Opnieuw", gone at the next visit */}
              {state?.kind === "failed" && (
                <>
                  {fill(t.checkin.failed, { answer: t.strip.answers[state.value as BodyAnswer] })}{NBSP}· {retryButton(q.id, state.retrying)}
                </>
              )}
            </p>
          </div>
        );
      })}
      <NewSpotRow spots={s.recovery.spots} />
      {journalRow}
    </section>
  );
}
