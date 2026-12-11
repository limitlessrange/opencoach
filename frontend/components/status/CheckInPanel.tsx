"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";
import { useContext, useEffect, useRef, useState } from "react";
import { PreviewSyncContext } from "@/components/onboarding/WeekStrip";
import { useT } from "@/components/i18n/LangProvider";
import { useNog } from "@/components/nogarmin/useNog";
import { SeverityMark } from "@/components/v2/Marks";
import { Chevron } from "@/components/ui/Chevron";
import { CoachIcon } from "@/components/ui/Icons";
import { Track } from "@/components/ui/Track";
import { putCheckin, putFollowUp, type BodyAnswer, type BodyKind, type BodySeverity, type Home, type Status } from "@/lib/api";
import { partPhrase } from "@/lib/bodyParts";
import { ANSWERS } from "@/lib/followUps";
import { isCheckin } from "@/lib/checkinVerdict";
import { callWord, doneSummary, healingWord, kindWord, stripQuestions } from "@/lib/status";
import { useW } from "@/components/week/useW";
import { DayRail } from "./Glyphs";
import { NOTE_REPLY_HREF } from "./CoachNoteCard";

const SHOWN = 2;
/** D2: the re-read of /api/status (and /api/home) waits until 1.2 s after the last tap, so the verdict changes once. */
export const REREAD_DELAY_MS = 1200;

type Question = { id: string; part: string | null; severity: BodySeverity | null; kind: BodyKind | null };
type Value = number | BodyAnswer;
type SaveState = { kind: "saved" } | { kind: "failed"; value: Value };

const Check = () => (
  <svg className="v4-check" viewBox="0 0 12 12" aria-hidden="true" focusable="false">
    <path d="M2 6.5 5 9.5 10 2.5" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" />
  </svg>
);

/**
 * V5-2 §13.2: "Vraag je coach ›", the LAST row of the Even checken card in every state of it (a plain list row, coach glyph,
 * label, chevron; not an outlined field). It opens the Coach page with the composer focused, the door the coach note's
 * "Reageer" uses. The words are the coach chat's own `chat.placeholderShort`.
 */
function AskRow() {
  const { w } = useW();
  return (
    <Link className="v5-ask" href={NOTE_REPLY_HREF}>
      <CoachIcon className="v5-ask-ic" />
      <span>{w("chat.placeholderShort")}</span>
      <Chevron />
    </Link>
  );
}

/** The questions open on THIS visit, frozen at mount: answering never removes a row (D5: no height change while answering). */
function openQuestions(s: Status, home: Home | null): Question[] {
  const spots = stripQuestions(s, home).map((q) => ({ id: q.part, part: q.part, severity: q.severity, kind: q.kind }));
  return [...(s.verdict.checkin.done ? [] : [{ id: "energy", part: null, severity: null, kind: null }]), ...spots];
}

/** Wijzig: the energy question and today's answered spots, with what was saved. */
function editQuestions(s: Status, home: Home | null): { qs: Question[]; picked: Record<string, Value> } {
  const picked: Record<string, Value> = {};
  if (s.verdict.checkin.energy != null) picked.energy = s.verdict.checkin.energy;
  const qs: Question[] = [{ id: "energy", part: null, severity: null, kind: null }];
  for (const a of s.verdict.checkin.spotAnswers) {
    const spot = s.recovery.spots.find((x) => x.part === a.part);
    const f = home?.body.followUps.find((x) => x.part === a.part);
    qs.push({ id: a.part, part: a.part, severity: spot?.severity ?? f?.last.severity ?? null, kind: spot?.kind ?? f?.last.kind ?? null });
    picked[a.part] = a.answer;
  }
  return { qs, picked };
}

/**
 * v4 §5 / D1–D5 "Even checken" (was QuestionStrip): always open while anything is unanswered, one segmented track per
 * question, a tap SAVES through the existing PUTs (energy → /api/checkin/today, spot → /api/body/today/{part}/follow-up).
 * No Antwoorden / Later / Opslaan, no timed undo (change = tap another segment). A failed save reverts the segment and
 * says "Niet opgeslagen · Opnieuw" under that track. When the last question is saved and the debounced re-read landed,
 * the head line becomes "✓ Meegenomen · je advies blijft …" at the same height; the NEXT visit renders collapsed:
 * "Meegenomen: …" + Wijzig. Wide: each spot's subject line carries the day rail (≥ 1000 px, usual + ≥ 2 days).
 */
export function CheckInPanel({
  s,
  home,
  onSaved,
  firstSync = false,
  canAskCoach = true,
}: {
  s: Status;
  home: Home | null;
  onSaved: () => Promise<boolean>;
  firstSync?: boolean;
  /** The app's `canAskCoach` (coach on, a model, available; only a known "off" is false): without it "Zelf invullen" is the one Primary and "Vertel het de coach" is absent. */
  canAskCoach?: boolean;
}) {
  const { status: t, v2 } = useT();
  const inPreview = useContext(PreviewSyncContext) !== null; // O5 V1: the flow's picture draws the ask as the outline capsule, never an ink
  const { n } = useNog();
  const [questions, setQuestions] = useState<Question[]>(() => openQuestions(s, home));
  const [picked, setPicked] = useState<Record<string, Value>>({});
  const [saves, setSaves] = useState<Record<string, SaveState>>({});
  const [all, setAll] = useState(false);
  // ADR 0033 5.2 / D92: a call from the check-in alone has no night to wait for, and the check-in is its first read: the
  // tracks are open from the start and stay open for the visit (never the compact card under CHECKIN, O3 fix W2).
  const checkin = isCheckin(s);
  const [expanded, setExpanded] = useState(checkin);
  // While the headline still asks (INSUFFICIENT_DATA) it already says "Hoe voel je je vandaag?": no count line and no
  // visible question over the track (the track keeps it as its accessible name), fixed for the visit as the app does.
  const [askAtStart] = useState(() => checkin && s.verdict.call.level === null);
  const router = useRouter();
  const [complete, setComplete] = useState(false);
  const [initialCall] = useState(() => s.verdict.call.level);
  const timer = useRef<ReturnType<typeof setTimeout> | null>(null);
  // The latest answers, read by quick successive taps (state in the closure could be one tap behind).
  const latest = useRef<Record<string, Value>>({});
  const pending = !checkin && s.night.status !== "IN";

  useEffect(
    () => () => {
      if (timer.current) clearTimeout(timer.current);
    },
    [],
  );

  const scheduleReread = (done: boolean) => {
    if (timer.current) clearTimeout(timer.current);
    timer.current = setTimeout(() => {
      timer.current = null;
      void onSaved().then((ok) => ok && done && setComplete(true));
    }, REREAD_DELAY_MS);
  };

  async function save(q: Question, value: Value) {
    const before = latest.current[q.id];
    const next = { ...latest.current, [q.id]: value };
    latest.current = next;
    setPicked(next);
    setSaves((x) => {
      const y = { ...x };
      delete y[q.id];
      return y;
    });
    try {
      if (q.part === null) await putCheckin({ energy: value as number });
      else await putFollowUp(q.part, value as BodyAnswer);
      setSaves((x) => ({ ...x, [q.id]: { kind: "saved" } }));
      scheduleReread(questions.every((x) => next[x.id] !== undefined));
    } catch {
      const r = { ...latest.current };
      if (before === undefined) delete r[q.id];
      else r[q.id] = before;
      latest.current = r;
      setPicked(r);
      setSaves((x) => ({ ...x, [q.id]: { kind: "failed", value } }));
    }
  }

  const journalRow =
    s.phase === "EVENING" ? (
      <Link className="v3-extra" href="/journal?from=check-in">
        <span>
          <b>{t.strip.journal}</b>
          {t.strip.journalSub}
        </span>
        <b aria-hidden="true">›</b>
      </Link>
    ) : null;

  // The next visit with everything answered: collapsed to the Meegenomen line + Wijzig (a cut, no animation).
  if (questions.length === 0) {
    const hasFacts = s.verdict.checkin.energy != null || s.verdict.checkin.spotAnswers.length > 0;
    // nothing to show of the check-in: the card is still the home of "Vraag je coach" (V5-2 §13.1), a one-row card
    if (!hasFacts && !journalRow)
      return (
        <div className="v4-check v4-check-done v4-check-askonly">
          <AskRow />
        </div>
      );
    const edit = () => {
      const e = editQuestions(s, home);
      setQuestions(e.qs);
      latest.current = e.picked;
      setPicked(e.picked);
      setComplete(false);
      setExpanded(true);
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
        {journalRow}
        <AskRow />
      </section>
    );
  }

  // ADR 0024 4.3: open, the check-in is ONE compact card; the controls come with "Zelf invullen"
  if (!expanded) {
    return (
      <section className="v4-check v4-check-compact" aria-labelledby="v4-check-h">
        <div className="v4-check-h">
          <h2 id="v4-check-h">{t.checkin.title}</h2>
          <p>{t.checkin.count(questions.length, pending)}</p>
        </div>
        <div className="v4-check-ask">
          {/* D6: while the night is PENDING, "Nu ophalen" in the verdict block is the screen's one ink button; the ask
              then steps down to the outline capsule (ADR 0028 item 12: no view with two ink primaries). */}
          {canAskCoach ? (
            <>
              <button type="button" className={inPreview || (!checkin && s.night.status === "PENDING" && !firstSync) ? "ui-btn2" : "ui-btn"} onClick={() => router.push("/coach?intent=checkin")}>
                {t.checkin.askCoach}
              </button>
              <button type="button" className="v4-textbtn v4-check-self" onClick={() => setExpanded(true)}>
                {t.checkin.self}
              </button>
            </>
          ) : (
            // the app's coach-off card: "Zelf invullen" alone, as the one Primary (an outline while "Nu ophalen" holds the ink)
            <button type="button" className={inPreview || (!checkin && s.night.status === "PENDING" && !firstSync) ? "ui-btn2 v4-check-self" : "ui-btn v4-check-self"} onClick={() => setExpanded(true)}>
              {t.checkin.self}
            </button>
          )}
        </div>
        {journalRow}
        <AskRow />
      </section>
    );
  }

  const visible = all ? questions : questions.slice(0, SHOWN + (questions[0]?.part === null ? 1 : 0));
  const hidden = questions.length - visible.length;
  const word = callWord(t, s.verdict.call.level);

  return (
    <section className="v4-check" aria-labelledby="v4-check-h">
      <div className="v4-check-h">
        <h2 id="v4-check-h">{t.checkin.title}</h2>
        <p aria-live="polite">
          {complete ? (
            <span className="v4-taken">
              <Check />
              {t.checkin.taken(word, word !== null && s.verdict.call.level !== initialCall)}
            </span>
          ) : askAtStart ? null : (
            t.checkin.count(questions.length, pending)
          )}
        </p>
      </div>
      {visible.map((q) => {
        const state = saves[q.id];
        const value = picked[q.id] ?? null;
        const feedback = (
          <p className="v4-saved" aria-live="polite">
            {state?.kind === "saved" && (
              <>
                <Check />
                {t.checkin.saved}
              </>
            )}
            {state?.kind === "failed" && (
              <>
                {t.checkin.notSaved} ·{" "}
                <button type="button" className="v4-textbtn" onClick={() => void save(q, state.value)}>
                  {t.checkin.retry}
                </button>
              </>
            )}
          </p>
        );
        if (q.part === null) {
          return (
            <div key={q.id} className="v4-q" data-q="energy">
              {!askAtStart && (
                <p className="v4-q-h" id="v4-q-energy">
                  {t.checkin.energyQ}
                </p>
              )}
              <Track
                label={t.checkin.energyQ}
                size={56}
                options={v2.energyWords.map((w, i) => ({ value: i + 1, label: w }))}
                value={typeof value === "number" ? value : null}
                onSelect={(v) => void save(q, v)}
              />
              {feedback}
            </div>
          );
        }
        const spot = s.recovery.spots.find((x) => x.part === q.part);
        const name = t.cap(partPhrase(q.part));
        const answer = typeof value === "string" ? value : null;
        return (
          <div key={q.id} className="v4-q v4-q-row" data-q={q.part}>
            <p className="v4-q-h">
              <SeverityMark severity={spot?.severity ?? q.severity} />
              <Link className="v4-q-name" href={`/body/${q.part}`}>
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
                  label={t.checkin.rail(partPhrase(q.part), spot.day, spot.usual.low, spot.usual.high)}
                  usualWord={t.spot.usualGone}
                  dayWord={t.checkin.railDay(spot.day)}
                />
              </span>
            )}
            <Track
              label={t.checkin.spotTrack(partPhrase(q.part))}
              options={ANSWERS.map((a) => ({ value: a, label: t.strip.answers[a] }))}
              value={answer}
              onSelect={(v) => void save(q, v)}
            />
            {feedback}
          </div>
        );
      })}
      {hidden > 0 && (
        <button type="button" className="v3-linkbtn v3-moreplaces" onClick={() => setAll(true)}>
          {t.strip.morePlaces(hidden)}
        </button>
      )}
      {journalRow}
      <AskRow />
    </section>
  );
}
