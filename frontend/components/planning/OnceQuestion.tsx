"use client";

import Link from "next/link";
import { useCallback, useEffect, useId, useRef, useState, type ReactNode } from "react";
import { useT } from "@/components/i18n/LangProvider";
import { SWAP_REST_MS } from "@/components/status/NoteFeel";
import { Tick } from "@/components/status/Tick";
import { putPlanningAsked } from "@/lib/api";
import { localToday } from "@/lib/dates";
import { lastFunctionsView, refreshFunctions, retryPlanning, savePlanning, useFunctions } from "@/lib/functions";
import { glueTime, keepFriday, keptFriday, nextWords, planningOf, weekendFriday, type NextOn } from "@/lib/planning";
import { useSeenOneSecond } from "./useSeen";
import "./planning.css";

/** What the result line says: the first proposal's moment (H12, look M5), or both switches (H5). */
type Said = { on: boolean; words: NextOn | "week" };

/**
 * ADR 0051 H6-H12 and section 8.1: the one question about help with planning, on Vandaag in the next-step place. It lives in
 * TodayView's hook order: `today` is the served date (null until the page is read), `higher` says that a change proposal is
 * drawn (it ranks above the question, so the question waits for the next Friday, H10) and `weekReady` that the first read of the week
 * has ended, well or badly (before that nobody knows whether a proposal exists: the question is not drawn).
 *
 * The question is drawn only from an answer of /api/functions that the server gave today in this page (H11: never the cookie, a cached
 * view or a default; an answer of an earlier day is read again first) and only when that answer says `ask`. Once drawn it stays for the
 * visit; an answer that says `ask: false` takes it away only when the page is at its top and nothing was tapped (8.1). Every part is
 * reported after one second on the screen (H8), the Friday kept on the device before it is sent (H9). `drawn` tells the page to hold a
 * change proposal that arrives meanwhile until the next visit.
 */
export function usePlanningOnce(today: string | null, higher: boolean, weekReady: boolean): { drawn: boolean; node: ReactNode } {
  const { planning: p } = useT();
  const { onboarding } = useT();
  const w = p.words;
  const o = onboarding.words;
  const { view, liveSeq, liveDay, planningTap: tap } = useFunctions();
  const friday = today === null ? null : weekendFriday(today);
  // H11: only an answer of the server read today, in this page; never the cookie or a default (they leave `view` null). An answer of an
  // earlier local day is read again first (on any day; not in the preview, where `today` is null)
  const live = view !== null && liveDay === localToday();
  const stale = view !== null && !live && today !== null;
  useEffect(() => {
    if (stale) void refreshFunctions();
  }, [stale]);
  const planning = live ? planningOf(view) : null;
  const kept = live ? keptFriday() : null;
  const keptOther = kept !== null && friday !== null && kept !== friday; // a report of an earlier weekend: never shown again (H9)
  const wanted = !!planning && planning.ask && friday !== null;

  const [tapped, setTapped] = useState(false);
  const savingElsewhere = !tapped && tap?.state === "saving"; // left while the save ran and came back: the answer is on its way
  const [latched, setLatched] = useState(false);
  const [drawnFriday, setDrawnFriday] = useState<string | null>(null);
  if (!latched && wanted && !higher && weekReady && !keptOther && !savingElsewhere) {
    setLatched(true);
    setDrawnFriday(friday);
  }

  const [result, setResult] = useState<Said | null>(null);
  const [editing, setEditing] = useState(false);
  const [settledN, setSettledN] = useState(0);
  const first = useRef<"yes" | "no" | null>(null);
  const reported = useRef(false);
  const focusLine = useRef(false);
  const swapped = useRef(Number.NEGATIVE_INFINITY);
  const resting = () => performance.now() - swapped.current < SWAP_REST_MS;
  const headId = useId();
  const lineRef = useRef<HTMLParagraphElement>(null);
  const cardRef = useRef<HTMLElement>(null);
  const undoRef = useRef<HTMLButtonElement>(null);
  const yesRef = useRef<HTMLButtonElement>(null);
  const noRef = useRef<HTMLButtonElement>(null);
  // the three parts the report waits for, as real elements (state): a layout change puts the card in another wrapper and they are new ones
  const [qEl, setQEl] = useState<HTMLElement | null>(null);
  const [yesEl, setYesEl] = useState<HTMLElement | null>(null);
  const [noEl, setNoEl] = useState<HTMLElement | null>(null);
  const setYes = useCallback((el: HTMLButtonElement | null) => {
    yesRef.current = el;
    setYesEl(el);
  }, []);
  const setNo = useCallback((el: HTMLButtonElement | null) => {
    noRef.current = el;
    setNoEl(el);
  }, []);

  // an older answer lands: only a page at its top, with nothing tapped, loses the card (8.1)
  const [seenSeq, setSeenSeq] = useState(liveSeq);
  if (liveSeq !== seenSeq) {
    setSeenSeq(liveSeq);
    if (latched && !wanted && !tapped && window.scrollY <= 0) setLatched(false);
  }

  // the newest tap settled: its answer is the result line, in place of the question
  if (tapped && tap && tap.state === "done" && tap.n !== settledN) {
    const nextOn = lastFunctionsView()?.planning?.nextOn;
    const words: Said["words"] = !tap.on ? "sunday" : tap.weekWasOff ? "week" : nextOn && today ? nextWords(nextOn, today) : "sunday";
    setSettledN(tap.n);
    setResult({ on: tap.on, words });
    setEditing(false);
  }
  // 8.1 "a new day": a change of the served date is a new visit, also when the page was never left (an installed web app, a tab left open).
  // It takes effect with the first answer of the new day (until then the card stays and reports the Friday it was drawn at; a failed read
  // changes nothing) and after a save that still runs. Then the tap, the line and the editing state go, the report may be sent again and
  // `ask` of the new answer decides, wherever the page is scrolled. A tap made on the new day itself, before its reads had landed, belongs to
  // the new visit: its card, line or failure stays.
  const [tapDay, setTapDay] = useState<string | null>(null);
  const [visitDay, setVisitDay] = useState<string | null>(null);
  const [visitLive, setVisitLive] = useState<string | null>(null);
  const [visitN, setVisitN] = useState(0);
  if (today !== null && visitDay === null) setVisitDay(today);
  if (live && visitLive === null) setVisitLive(liveDay);
  if (today !== null && visitDay !== null && today !== visitDay && live && liveDay !== visitLive && tap?.state !== "saving") {
    setVisitDay(today);
    setVisitLive(liveDay);
    if (!tapped || tapDay !== liveDay) {
      setVisitN((n) => n + 1);
      setLatched(false);
      setDrawnFriday(null);
      setTapped(false);
      setResult(null);
      setEditing(false);
    }
  }
  useEffect(() => {
    first.current = null;
    reported.current = false;
  }, [visitN]);

  // the line has just replaced the question: it rests for 400 ms (M9) and takes the focus
  useEffect(() => {
    if (settledN === 0) return;
    swapped.current = performance.now();
    focusLine.current = true;
  }, [settledN]);
  // the result line is on screen now: the focus goes to it and it scrolls into view (look §2)
  useEffect(() => {
    if (!focusLine.current || !lineRef.current) return;
    focusLine.current = false;
    // a late answer moves nothing when the person is working elsewhere (typing in the check-in): only from the card or from nowhere
    const at = document.activeElement;
    if (at && at !== document.body && !cardRef.current?.contains(at)) return;
    lineRef.current.focus({ preventScroll: true });
    lineRef.current.scrollIntoView?.({ block: "nearest" });
  }, [result, editing]);

  // "Wijzig": the question is back, with the focus on the button tapped first
  useEffect(() => {
    if (!editing) return;
    (first.current === "no" ? noRef : yesRef).current?.focus({ preventScroll: true });
  }, [editing]);

  // H9: a report of an earlier weekend was lost and today's answer still says "never answered": the same Friday again, once per visit, on any
  // day of the week (not in the preview)
  const neverAnswered = live && view?.planning?.chosen === false;
  useEffect(() => {
    if (!neverAnswered || today === null || reported.current) return;
    const k = keptFriday();
    if (k !== null && k !== friday) {
      reported.current = true;
      void putPlanningAsked(k).catch(() => undefined);
    }
  }, [neverAnswered, today, friday, liveSeq]);

  const showQuestion = result === null || editing;
  const savingHere = tapped && tap?.state === "saving";
  // while a tap is saving nothing is reported (the report could undo the answer in the store); a failure starts the watch again
  useSeenOneSecond([qEl, yesEl, noEl], latched && showQuestion && !savingHere, () => {
    const f = drawnFriday ?? friday; // the Friday at which the card was drawn: a card seen after Sunday midnight counts for that weekend
    if (reported.current || f === null) return;
    reported.current = true;
    keepFriday(f); // on the device BEFORE it is sent
    void putPlanningAsked(f).catch(() => undefined);
  });

  if (!latched) return { drawn: false, node: null };

  const tap1 = tapped ? tap : null;
  const failed = tap1?.state === "failed";
  const saving = tap1?.state === "saving";

  function choose(on: boolean) {
    if (resting()) return;
    first.current ??= on ? "yes" : "no";
    setTapped(true);
    setTapDay(localToday());
    void savePlanning(on);
  }
  const retry = () => {
    if (resting()) return;
    // the "Opnieuw" button goes as the retry starts: the focus stays in the card, on the tapped half or on the undo button
    (showQuestion ? (tap1?.on ? yesRef : noRef) : undoRef).current?.focus({ preventScroll: true });
    setTapDay(localToday());
    void retryPlanning();
  };
  const failLine = (
    <p className="pl-fail" role="alert">
      {o["fn.saveFailed"]}{" "}
      <button type="button" className="wk-textbtn pl-retry" onClick={retry}>
        {o["fn.retry"]}
      </button>
    </p>
  );

  let body: ReactNode;
  if (showQuestion) {
    const mark = saving ? tap1?.on : editing && !failed ? result?.on : null; // "Wijzig": the stored answer stays marked until a new tap (nothing is saved by it)
    body = (
      <>
        <h2 className="pl-h" id={headId} ref={setQEl}>
          {w["planning.question"]}
        </h2>
        <p className="pl-text">{w["planning.once.body"]}</p>
        <div className="pl-btns">
          <button type="button" ref={setYes} className={`ui-btn2 pl-btn${mark === true ? " pl-chosen" : ""}`} aria-pressed={mark === true} onClick={() => choose(true)}>
            {w["planning.yes"]}
          </button>
          <button type="button" ref={setNo} className={`ui-btn2 pl-btn${mark === false ? " pl-chosen" : ""}`} aria-pressed={mark === false} onClick={() => choose(false)}>
            {w["planning.no"]}
          </button>
        </div>
        {failed && failLine}
        <p className="pl-foot">{w["planning.once.foot"]}</p>
      </>
    );
  } else {
    const said = result as Said;
    const text = !said.on ? w["planning.setup.no"] : said.words === "week" ? w["planning.done.on.week"] : w[`planning.once.yes.${said.words}`];
    body = (
      <>
        <p className="pl-done" ref={lineRef} tabIndex={-1} role="status">
          <Tick />
          <span>{glueTime(text)}</span>
        </p>
        {failed && failLine}
        <div className="pl-links">
          {said.on && (
            <Link
              className="cn-reply pl-now"
              href="/week"
              onClick={(e) => {
                if (resting()) e.preventDefault(); // a double tap on "Ja, graag" never reaches the link that took its place (M9)
              }}
            >
              {w["planning.once.now"]}
              <span aria-hidden="true">{" ›"}</span>
            </Link>
          )}
          <button
            type="button"
            ref={undoRef}
            className="wk-textbtn pl-undo"
            onClick={() => {
              if (resting()) return;
              if (said.on) choose(false); // "Toch niet" saves no and shows that line
              else {
                swapped.current = performance.now();
                setEditing(true); // "Wijzig" shows the question again, saving nothing
              }
            }}
          >
            {said.on ? w["planning.once.undo"] : w["planning.once.change"]}
          </button>
        </div>
      </>
    );
  }
  return {
    drawn: true,
    node: (
      <section ref={cardRef} className="cn-card pl-card" aria-labelledby={showQuestion ? headId : undefined} data-testid="planning-once">
        {body}
      </section>
    ),
  };
}
