"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";
import { Fragment, useCallback, useEffect, useLayoutEffect, useRef, useState, useSyncExternalStore, type FocusEvent, type ReactNode } from "react";
import { useT } from "@/components/i18n/LangProvider";
import { Chevron } from "@/components/ui/Chevron";
import { Disclosure } from "@/components/ui/Disclosure";
import { PageHeader } from "@/components/ui/PageHeader";
import {
  deleteEnergyMoment,
  deleteEnergyQuestionNothing,
  getEnergyCategories,
  postEnergyCategory,
  putDayCheck,
  putEnergyBatteries,
  putEnergyExercise,
  putEnergyMoment,
  putEnergyQuestionNothing,
  type Batteries,
  type BatteriesWrite,
  type BatteryExercise,
  type ExerciseState,
  type EnergyCategories,
  type EnergyDay,
  type EnergyCategory,
  type EnergyIcon as IconName,
  type EnergyMoment,
  type EnergyMomentSaved,
  type EnergyQuestion,
} from "@/lib/api";
import { localToday } from "@/lib/dates";
import {
  ageText,
  aroundTime,
  categoryName,
  checkIsDue,
  durationText,
  hhmm,
  listItems,
  newMomentId,
  nowMs,
  questionMinutes,
  questionSentence,
  yesterdayOf,
  type Words,
} from "@/lib/energy";
import { glueKey } from "@/lib/energyWeek";
import { DASH, formatDayHeading } from "@/lib/format";
import { fill } from "@/lib/planWords";
import { BatteryCard } from "./BatteryCard";
import { BatteryRemind, NOTIFY_HREF, type Remind } from "./BatteryRemind";
import { actDrawn, SMALL_START, type Small, type SmallAct, type SmallFocus } from "./BatterySmall";
import { ConsentAgainSheet } from "./ConsentAgainSheet";
import { EnergyIcon, QuestionSign } from "./EnergyIcons";
import { LogGridSheet, MomentSheet, OwnCategorySheet, QuestionSheet, type LogTarget } from "./EnergyLogSheets";
import { EnergyPlot, hasPlot } from "./EnergyPlot";
import { AheadSentence, OutlookLine, OutlookSheet } from "./Insights";
import { useEnergyDay } from "./useEnergyDay";
import "./day.css";

/** A result line's undo verb stays this long, then goes; the line stays (design section 3.4). */
export const UNDO_MS = 10_000;
/** A tap that failed or is still on its way is the same write when tapped again within this time (same client id). */
const RETRY_MS = 60_000;
/** More moments than this and the list shows the first ones and "Nog {n}". */
const LIST_CAP = 8;

type Hook = ReturnType<typeof useEnergyDay>;
/** `question`: the sheet's own copy of the question, from the tap until it closes (ADR 0034 section 20.14). `own` with a question: the own-activity sheet that holds it. */
type Sheet =
  | { k: "grid" }
  | { k: "own"; question?: EnergyQuestion }
  | { k: "question"; question: EnergyQuestion }
  | { k: "outlook"; ahead: boolean } // `ahead`: the look-ahead sentence was there when it opened; a later read does not change the open sheet
  | { k: "moment"; moment: EnergyMoment | null; target: LogTarget | null }
  | { k: "consent" }
  | null;
/** Where a question's line stands in the list: under a moment's row, or under (in place of) a question's row. */
type Anchor = { m: string } | { q: string; start: string };
type Result =
  | { kind: "logged"; id: string; text: string; undo: boolean; stamp: number }
  | { kind: "deleted"; moment: EnergyMoment; text: string; undo: boolean; stamp: number }
  /** A question answered with an activity: "Vastgelegd: ..." under the new moment's row. */
  | { kind: "answered"; id: string; question: EnergyQuestion; text: string; undo: boolean; stamp: number }
  /** "Niets bijzonders": "Goed, deze vraag is weg." in the row's place. */
  | { kind: "dismissed"; question: EnergyQuestion; undo: boolean; stamp: number }
  | { kind: "undone"; anchor?: Anchor }
  | { kind: "failed" }
  | { kind: "error"; anchor?: Anchor };

/** Question lines stand in the list; today's lines under "Wat deed je?". */
const anchorOf = (r: Result | null): Anchor | null =>
  !r ? null : r.kind === "answered" ? { m: r.id } : r.kind === "dismissed" ? { q: r.question.id, start: r.question.start } : r.kind === "undone" || r.kind === "error" ? (r.anchor ?? null) : null;
const strip = ({ id, category, ownCategory, at, minutes, asked }: EnergyMomentSaved): EnergyMoment => ({ id, category, ownCategory, at, minutes, asked });
/** A question's row, a moment's row, or the list's heading: where focus goes after an action. */
const rowKey = { m: (id: string) => `m:${id}`, q: (id: string) => `q:${id}`, head: "head" } as const;

/** The DELETE of an undo is tracked per question, with every earlier one still open, so that a "Niets bijzonders" after it waits for them all. */
function trackUndo(map: Map<string, Promise<unknown>>, id: string, run: Promise<unknown>) {
  const tracked = Promise.allSettled([map.get(id), run]);
  map.set(id, tracked);
  void tracked.then(() => {
    if (map.get(id) === tracked) map.delete(id);
  });
}

/** Moves the page, without animation, just far enough that `el` ends above the tab bar of a phone (design section 4: an undo nobody sees is no undo). */
function clearOfTabBar(el: Element | null, keep: Element | null = null) {
  if (!el) return;
  const nav = document.querySelector(".ui-nav");
  const bar = nav?.getBoundingClientRect();
  const barTop = bar && bar.width > window.innerWidth / 2 && bar.top > window.innerHeight / 2 ? bar.top : window.innerHeight;
  let over = el.getBoundingClientRect().bottom + 8 - barTop;
  // never so far that `keep` (the row's or the line's own top) leaves the screen (ADR 0035 section 12.12 "Scrolling")
  if (keep) over = Math.min(over, keep.getBoundingClientRect().top);
  if (over > 0) window.scrollBy({ top: over, behavior: "instant" });
}

const WIDE = "(min-width: 1100px)";
const subscribeWide = (cb: () => void) => {
  const mq = typeof window !== "undefined" ? window.matchMedia?.(WIDE) : undefined;
  mq?.addEventListener("change", cb);
  return () => mq?.removeEventListener("change", cb);
};
/** From 1100 px the screen has two columns; the DOM order has to equal the visual order in both layouts. */
const useWide = () => useSyncExternalStore(subscribeWide, () => window.matchMedia?.(WIDE).matches ?? false, () => false);

const cap = (s: string) => (s === "" ? s : s.charAt(0).toUpperCase() + s.slice(1));
const bodyOf = (m: EnergyMoment, question?: string) => ({ category: m.category, ownCategory: m.ownCategory, at: m.at, minutes: m.minutes, ...(question ? { question } : {}) });

/** `/energie` and `/energie?date=<yesterday>`: the day at a glance (ADR 0034 section 6, design section 3). Replaces the E8a placeholder. */
export function EnergyDayView({ date }: { date?: string }) {
  const { energy } = useT();
  const e = energy.words as Words;
  const today = localToday();
  const yesterday = date !== undefined && date < today;
  // `?check=1` is read once from the address, when the page mounts (ADR 0035 section 11.13); the hook holds the flag
  const hook = useEnergyDay(date, !yesterday);
  return (
    <>
      <PageHeader title={yesterday ? e["energy.yesterday"] : e["energy.title"]} back={yesterday ? { href: "/energie", label: e["energy.backToday"] } : undefined} backClass="ed-back" actions={!yesterday} actionsClass="ed-actions" noPlus />
      {hook.day ? <DayBody day={hook.day} hook={hook} yesterday={yesterday} /> : hook.status === "error" ? <LoadError onRetry={hook.retry} /> : <Loading />}
    </>
  );
}

function Loading() {
  return (
    <main className="ui-main ed-main" aria-busy="true" data-state="loading">
      <div className="ed-col">
        <div className="ed-now">
          <div className="ed-skel" style={{ height: 40, maxWidth: "16rem" }} />
          <div className="ed-skel" style={{ height: 96, maxWidth: "20rem" }} />
          <div className="ed-skel" style={{ height: 64 }} />
        </div>
        <div className="ed-skel" style={{ height: 300 }} />
      </div>
      <div className="ed-col">
        <div className="ed-skel" style={{ height: 56, borderRadius: 999 }} />
        <div className="ed-skel" style={{ height: 380 }} />
      </div>
    </main>
  );
}

/** Nothing was ever shown and the read failed (also: the backend is not reachable): one sentence, "Opnieuw", and the door to the settings. */
function LoadError({ onRetry }: { onRetry: () => void }) {
  const { energy } = useT();
  const e = energy.words as Words;
  return (
    <main className="ui-main ed-narrow" data-state="error">
      <div className="ed-error-box">
        <p className="en-p" role="alert">
          {e["energy.error"]}
        </p>
        <button type="button" className="en-secondary" onClick={onRetry}>
          {e["energy.retry"]}
        </button>
      </div>
      <Doors />
    </main>
  );
}

function Doors({ patterns = false }: { patterns?: boolean }) {
  const { energy } = useT();
  const e = energy.words as Words;
  return (
    <nav className="ed-doors">
      {patterns && (
        <Link className="en-door" href="/energie/terugkijken">
          <span>{e["energy.week.door"]}</span>
          <Chevron />
        </Link>
      )}
      {patterns && (
        <Link className="en-door" href="/energie/gegevens">
          <span>{e["energy.patterns.title"]}</span>
          <Chevron />
        </Link>
      )}
      <Link className="en-door" href="/settings/energie">
        <span>{e["energy.settingsDoor"]}</span>
        <Chevron />
      </Link>
    </nav>
  );
}

function DayBody({ day, hook, yesterday }: { day: EnergyDay; hook: Hook; yesterday: boolean }) {
  const { energy, common, batteries: bt } = useT();
  const e = energy.words as Words;
  const { write, rowWrite, serverHas, putMoment, removeMoment, setBatteries, retry, reread, questions, hideQuestion, restoreQuestion } = hook;
  const wide = useWide();
  const [sheet, setSheet] = useState<Sheet>(null);
  const [result, setResult] = useState<Result | null>(null);
  const [cats, setCats] = useState<EnergyCategories | null>(null);
  const [showAll, setShowAll] = useState(false);
  /** A question whose answer failed: the second line in its own row (`log` = a tile, `save` = "Niets bijzonders"). */
  const [qFail, setQFail] = useState<Record<string, "log" | "save">>({});
  /** Moments that were shown because a line stood under them stay shown until the page is left, past the cap of eight. */
  const [pinned, setPinned] = useState<string[]>([]);
  /** The words of the invisible status region (a question's line or failure, said once). */
  const [said, setSaid] = useState("");
  /** A question was on the page in this visit: `energy.explain.4` and the status region exist from then on. */
  const [seenQuestion, setSeenQuestion] = useState(false);
  // Another day (the page was open past midnight, or the date changed): the question's sheet, lines and failures go with their part of the page.
  const [dateShown, setDateShown] = useState(day.date);
  if (dateShown !== day.date) {
    setDateShown(day.date);
    setSheet((s) => (s?.k === "question" || (s?.k === "own" && s.question) ? null : s));
    setResult((r) => (anchorOf(r) ? null : r));
    setQFail({});
    setPinned([]);
    setSeenQuestion(false);
    setSaid("");
  } else if ((day.state === "CONSENT_MISSING" || day.state === "NO_GARMIN") && (sheet?.k === "question" || (sheet?.k === "own" && sheet.question) || anchorOf(result) !== null)) {
    // The consent or the Garmin link is gone: the page asks nothing, and a question's sheet or line must not come back with the day (section 20.14)
    setSheet(null);
    setResult(null);
    setQFail({});
    setPinned([]);
    setSaid("");
  } else if (!seenQuestion && questions.length > 0) setSeenQuestion(true);
  // A failure line whose question no applied read serves any more does not come back with it (an answer's own hide clears its entry first)
  if (Object.keys(qFail).some((id) => !questions.some((q) => q.id === id))) setQFail((f) => Object.fromEntries(Object.entries(f).filter(([id]) => questions.some((q) => q.id === id))));
  // The card of the three parts moves up under the number from 16:00 until it is complete; decided once the day is readable (not while
  // the consent is missing, so a consent given at 17:00 counts at 17:00), never moved while the page is open (ADR 0035 section 2.6).
  const [up, setUp] = useState<boolean | null>(null);
  if (up === null && day.state !== "CONSENT_MISSING") setUp(!yesterday && checkIsDue(new Date(nowMs())) && day.batteries !== null && !day.batteries.complete);

  const askRef = useRef<HTMLButtonElement>(null);
  const listHead = useRef<HTMLHeadingElement>(null);
  const undoRef = useRef<HTMLButtonElement>(null);
  /** Where focus goes when the focused undo verb goes: "ask" ("Wat deed je?"), a row key, or the list's heading. */
  const refocus = useRef<string | null>(null);
  const batteryFocusNext = useRef(false); // the battery card of the next date takes focus (BatteryCard `focusNext`)
  const catsSeq = useRef(0);
  const attempt = useRef<{ key: string; id: string; at: string; t: number } | null>(null);
  /** ADR 0034 section 20.14 "The writes of one moment go one after the other": the end of the last write of each moment id, and the count of taps per id (the newest act counts). */
  const flight = useRef(new Map<string, Promise<unknown>>());
  const turns = useRef(new Map<string, number>());
  /** Section 20.14: one id per question (question id to moment id), never shared with `attempt`: every tap for it sends the same id until its undo is tapped. */
  const qIds = useRef(new Map<string, string>());
  /** Per moment that answered a question: the question, and whether that answer is still the newest act on it. */
  const answers = useRef(new Map<string, { question: EnergyQuestion; act: { current: () => boolean } }>());
  /** The PUT of a "Niets bijzonders": an undo waits for it. */
  const nothing = useRef(new Map<string, Promise<unknown>>());
  /** The DELETE of the undo of a tile or of "Niets bijzonders", per question while it is on its way. */
  const undoing = useRef(new Map<string, Promise<unknown>>());
  /** The rows by key (`m:<id>`, `q:<id>`), for focus; callback refs, so the DOM carries nothing extra. */
  const rows = useRef(new Map<string, HTMLElement>());
  const refOf = (key: string) => (el: HTMLElement | null) => void (el ? rows.current.set(key, el) : rows.current.delete(key));
  const focusNext = useRef<string | null>(null);
  const scrollNext = useRef(false);
  /** The person's own tap that opened the small row, or whose failure line was just drawn: the page then scrolls just far enough (ADR 0035 section 12.12 "Scrolling"). */
  const smallScroll = useRef<"row" | "line" | null>(null);
  const lineEl = useRef<HTMLDivElement | null>(null);
  const resultRef = useRef<Result | null>(null);
  const batterySeq = useRef(0);
  const batteryOpen = useRef(0); // battery writes on their way
  const batteryDropped = useRef(false); // a 200 body was dropped as out of date: one read once they have all settled (ADR 0035 7.9 B10)

  const loadCats = useCallback(() => {
    const mine = ++catsSeq.current;
    getEnergyCategories().then(
      (c) => {
        if (mine === catsSeq.current) setCats(c);
      },
      () => undefined,
    );
  }, []);
  const consentMissing = day.state === "CONSENT_MISSING";
  useEffect(() => {
    if (!consentMissing) loadCats();
  }, [consentMissing, loadCats]);

  const sheetRef = useRef<Sheet>(null);
  /** The row that holds the focus (`m:`/`q:` key), kept while it stands: when a read takes it away, the focus goes to the list's heading. */
  const focusedRow = useRef<string | null>(null);
  /** A question's or a moment's sheet was closed: when the opener is gone and focus stands on nothing, it goes to this row, else to the list's heading. */
  const closedSheet = useRef<string | null>(null);
  useEffect(() => {
    resultRef.current = result;
    sheetRef.current = sheet;
  });
  useEffect(() => {
    answers.current.clear(); // a question of another day never comes back on this one
  }, [day.date]);
  const trackFocus = (key: string) => ({
    onFocus: () => void (focusedRow.current = key),
    onBlur: (ev: FocusEvent<HTMLElement>) => {
      if (ev.currentTarget.isConnected && focusedRow.current === key) focusedRow.current = null;
    },
  });
  // The undo verb goes after 10 s; the line stays. A focused verb hands the focus to "Wat deed je?" (never to the page top); a question's
  // line hands it to the new row, or the list's heading.
  const stamp = result && "undo" in result && result.undo ? result.stamp : null;
  useEffect(() => {
    if (stamp === null) return;
    const t = setTimeout(() => {
      if (document.activeElement === undoRef.current) {
        const r = resultRef.current;
        refocus.current = r?.kind === "answered" ? rowKey.m(r.id) : r?.kind === "dismissed" ? rowKey.head : "ask";
      }
      setResult((r) => (r && "undo" in r && r.stamp === stamp ? { ...r, undo: false } : r));
    }, UNDO_MS);
    return () => clearTimeout(t);
  }, [stamp]);
  useEffect(() => {
    const to = refocus.current;
    if (stamp === null && to) {
      refocus.current = null;
      (to === "ask" ? askRef.current : to === rowKey.head ? listHead.current : (rows.current.get(to) ?? listHead.current))?.focus();
    }
  }, [stamp]);
  // Focus moves after the update that placed its target; a target that is not on the page: the list's heading (section 20.14 "Focus").
  useEffect(() => {
    const key = focusNext.current;
    if (key !== null) {
      focusNext.current = null;
      (key === rowKey.head ? listHead.current : (rows.current.get(key) ?? listHead.current))?.focus({ preventScroll: true });
    }
    // a sheet closed and its opener is gone (a read took the question, a failed save the moment): focus does not stay on the page's body
    const none = document.activeElement === null || document.activeElement === document.body;
    if (closedSheet.current !== null && sheet === null) {
      const to = rows.current.get(closedSheet.current) ?? listHead.current;
      closedSheet.current = null;
      if (none) to?.focus({ preventScroll: true });
    } else if (focusedRow.current && !rows.current.has(focusedRow.current)) {
      // a read took away the row that held the focus (only then): the list's heading holds it
      if (none) listHead.current?.focus({ preventScroll: true });
      focusedRow.current = null;
    }
    if (scrollNext.current) {
      scrollNext.current = false;
      clearOfTabBar(lineEl.current);
    }
    if (smallScroll.current !== null) {
      const to = smallScroll.current;
      smallScroll.current = null;
      // the end of the block above the tab bar, the row's (or the failure line's) own top kept on the screen; not under a sheet or the check, nor on a page off show
      const keep = document.querySelector(to === "row" ? ".bs-row[aria-expanded='true']" : ".bs .bt-fail");
      if (keep && document.visibilityState !== "hidden" && !document.querySelector("[aria-modal='true']")) clearOfTabBar(document.querySelector(".bs"), keep);
    }
  });
  // Leaving the tab drops a question's line and its undo; a failure stays in its row.
  useEffect(() => {
    const away = () => {
      if (document.visibilityState !== "hidden") return;
      if (anchorOf(resultRef.current)) setSaid("");
      setResult((r) => (anchorOf(r) ? null : r));
    };
    document.addEventListener("visibilitychange", away);
    return () => document.removeEventListener("visibilitychange", away);
  }, []);
  /** A question's line (or an ordinary one): set, and said once when it stands in the list. */
  function line(r: Result | null, text?: string) {
    setResult(r);
    if (r && anchorOf(r) && text) setSaid(text);
  }
  const failQuestion = (id: string, kind: "log" | "save") => {
    setQFail((f) => ({ ...f, [id]: kind }));
    setSaid(e[kind === "log" ? "energy.log.failed" : "energy.saveFailed"]);
  };
  /**
   * After a failed answer focus goes to `key` (its question's row) only when no sheet is open and focus stands on nothing, on the list's
   * heading, or on the row or line that goes (`gone`); a person typing in a sheet or on another control keeps it (section 20.14 "Focus").
   */
  const failFocus = (key: string, gone: HTMLElement | null | undefined) => {
    if (sheetRef.current) return;
    const a = document.activeElement;
    const onGone = a instanceof HTMLElement && ((gone && gone === a) || lineEl.current?.contains(a));
    if (a === null || a === document.body || a === listHead.current || onGone) focusNext.current = key;
  };
  const clearFail = (id: string) => setQFail((f) => (id in f ? Object.fromEntries(Object.entries(f).filter(([k]) => k !== id)) : f));

  const ownList = [...day.ownCategories, ...(cats?.own ?? [])];
  const nameOf = (m: EnergyMoment) => categoryName(e, m, ownList);
  const iconOf = (m: EnergyMoment): EnergyCategory | IconName => m.category ?? ownList.find((c) => c.id === m.ownCategory)?.icon ?? "STAR";

  function openGrid() {
    loadCats();
    setSheet({ k: "grid" });
  }

  /**
   * One line per moment id (ADR 0034 section 20.14): the write goes when every write of this id tapped before it has ended, also when it failed. It is joined at the tap, in
   * the same turn, before any await. `run` learns whether it is still the newest act on the id: an edit that is not does not send.
   */
  function oneAtATime<T>(id: string, run: (newest: () => boolean) => Promise<T>): Promise<T> {
    const n = (turns.current.get(id) ?? 0) + 1;
    turns.current.set(id, n);
    const before = flight.current.get(id);
    const mine = (before ? before.then(() => undefined, () => undefined) : Promise.resolve()).then(() => run(() => turns.current.get(id) === n));
    const end = mine.then(() => undefined, () => undefined);
    flight.current.set(id, end);
    void end.then(() => {
      if (flight.current.get(id) === end) flight.current.delete(id);
    });
    return mine;
  }

  /** Every PUT of a moment: the answer is what the server has (section 20.14). */
  async function putStored(id: string, body: Parameters<typeof putEnergyMoment>[1]) {
    const saved = await write(() => putEnergyMoment(id, body), { quiet: true });
    serverHas.current.set(id, { moment: strip(saved), date: saved.date });
    return saved;
  }

  /** After a delete or undo that failed: the moment as the server has it; when it never answered for this one, the row at the tap. */
  function bringBack(id: string, atTap: EnergyMoment | undefined) {
    const has = serverHas.current.get(id);
    if (has) putMoment(has.moment, undefined, has.date);
    else if (atTap) putMoment(atTap);
  }

  /** The line of this tap still stands, or none does: a late line may take its place (never that of a newer one). */
  const noNewerLine = (then: Result | null) => {
    const now = resultRef.current;
    return now === null || now === then || (then !== null && "stamp" in now && "stamp" in then && now.stamp === then.stamp);
  };

  /**
   * A save from the moment sheet that failed (section 20.14): with the sheet open only the sheet says it; closed, the page's line does. A moment the server never
   * had goes from the list, with the line that said it was logged; when it answered a question, that question is back with the failure in its own row.
   */
  function saveFailed(id: string, closed: boolean) {
    if (serverHas.current.has(id)) {
      bringBack(id, undefined);
      if (closed) setResult({ kind: "error" });
      return;
    }
    const answer = answers.current.get(id);
    if (answer?.act.current()) {
      answerFailed(answer.question, id);
      return;
    }
    removeMoment(id);
    if (closed) setResult({ kind: "failed" });
    else setResult((r) => (r?.kind === "logged" && r.id === id ? null : r));
  }

  /** A question's answer the server does not have: the moment goes, dot and row are back with the failure in the row; another line (a second question's) stays. */
  function answerFailed(q: EnergyQuestion, id: string) {
    failFocus(rowKey.q(q.id), rows.current.get(rowKey.m(id)));
    removeMoment(id);
    restoreQuestion(q);
    failQuestion(q.id, "log");
    setResult((r) => (r?.kind === "answered" && r.id === id ? null : r));
  }

  /** One tap: the moment is at now with a client id; marker and row appear at once; a retry of the same tap is the same row. */
  function logNow(target: LogTarget) {
    const key = target.category ?? `own:${target.ownCategory}`;
    const prev = attempt.current;
    const t = nowMs();
    const again = prev !== null && prev.key === key && t - prev.t < RETRY_MS;
    // a retry keeps the id (one row on the server) but is a new tap: its time is now
    const id = again ? prev.id : newMomentId();
    const at = new Date(t).toISOString();
    attempt.current = { key, id, at, t };
    const moment: EnergyMoment = { id, category: target.category, ownCategory: target.ownCategory, at, minutes: null, asked: false };
    setSheet(null);
    putMoment(moment, target.own);
    const name = target.category ? e[`energy.cat.${target.category}`] : target.own.name;
    setResult({ kind: "logged", id, text: fill(e["energy.log.done"], { category: name, time: hhmm(at) }), undo: true, stamp: t });
    const mine = rowWrite(id);
    const p = oneAtATime(id, () => putStored(id, bodyOf(moment)));
    p.then(
      (saved) => {
        if (attempt.current?.id === id) attempt.current = null;
        if (mine.current()) putMoment(strip(saved), undefined, saved.date);
      },
      () => {
        if (!mine.current()) return;
        removeMoment(id);
        setResult({ kind: "failed" });
      },
    );
  }

  /** A new moment of yesterday has no "now": the moment sheet asks for the time first. */
  const pick = (target: LogTarget) => (yesterday ? setSheet({ k: "moment", moment: null, target }) : logNow(target));

  async function undoLog(r: Extract<Result, { kind: "logged" }>) {
    const kept = day.moments.find((m) => m.id === r.id);
    if (attempt.current?.id === r.id) attempt.current = null;
    removeMoment(r.id);
    const mine = rowWrite(r.id);
    setResult({ kind: "undone" });
    try {
      await oneAtATime(r.id, () => write(() => deleteEnergyMoment(r.id), { quiet: true }));
    } catch {
      if (!mine.current()) return;
      // an edit that went out before the DELETE changed what the server has, a skipped one did not
      bringBack(r.id, kept);
      setResult({ kind: "error" });
    }
  }

  async function deleteMoment(m: EnergyMoment) {
    closedSheet.current = rowKey.head; // its row goes too
    setSheet(null);
    removeMoment(m.id);
    const mine = rowWrite(m.id);
    setResult({ kind: "deleted", moment: m, text: fill(e["energy.moment.deleted"], { category: nameOf(m) }), undo: true, stamp: nowMs() });
    try {
      await oneAtATime(m.id, () => write(() => deleteEnergyMoment(m.id), { quiet: true }));
    } catch {
      if (!mine.current()) return;
      bringBack(m.id, m);
      setResult({ kind: "error" });
    }
  }

  /** The question an asked moment answers, when this page still knows it; else the moment's own id (an id no question has only says "asked", section 20.14). */
  const questionOf = (m: EnergyMoment): string | undefined => (m.asked ? ([...qIds.current].find(([, mid]) => mid === m.id)?.[0] ?? m.id) : undefined);

  async function undoDelete(m: EnergyMoment) {
    bringBack(m.id, m);
    setResult(null);
    const mine = rowWrite(m.id);
    const question = questionOf(m);
    try {
      // put back after the DELETE of the same id has ended (the line of this id), naming its question: the DELETE must not come after the PUT
      const saved = await oneAtATime(m.id, () => putStored(m.id, bodyOf(serverHas.current.get(m.id)?.moment ?? m, question)));
      if (mine.current()) putMoment(strip(saved), undefined, saved.date);
    } catch {
      if (!mine.current()) return;
      removeMoment(m.id);
      setResult({ kind: "error" });
    }
  }

  async function saveMoment(m: EnergyMoment, at: string, minutes: number | null) {
    const mine = rowWrite(m.id);
    // the person gave this moment its own time: the same tile tapped again is a new moment, never a retry that puts "now" over the edit
    if (attempt.current?.id === m.id) attempt.current = null;
    // an answer whose first PUT is still open: its edit names the question too, so it is created as an answer if that PUT failed (only a question this page knows)
    const question = [...qIds.current].find(([, mid]) => mid === m.id)?.[0];
    const sheetThen = sheetRef.current;
    // #355: the edit stands in the line of this id from the tap; an edit that a newer edit, a delete or an undo of the same moment has overtaken is not sent
    const saved = await oneAtATime(m.id, async (newest) =>
      newest() ? putStored(m.id, { category: m.category, ownCategory: m.ownCategory, at, minutes, ...(question ? { question } : {}) }) : null,
    ).catch((err: unknown) => {
      if (mine.current()) saveFailed(m.id, sheetRef.current !== sheetThen);
      throw err; // the sheet, when it is still open, says it
    });
    if (saved && mine.current()) {
      putMoment(strip(saved), undefined, saved.date);
      // "Opslaan" again in the open sheet after answer and edit had both failed: the question is answered after all
      const answer = answers.current.get(m.id);
      if (answer?.act.current()) {
        clearFail(answer.question.id);
        hideQuestion(answer.question.id);
        setSaid((s) => (s === e["energy.log.failed"] ? "" : s)); // it is logged now: the status region no longer says it is not
      }
    }
    // a sheet closed meanwhile stays closed, and another one is not closed
    if (sheetRef.current === sheetThen) {
      closedSheet.current = rowKey.m(m.id);
      setSheet(null);
    }
  }

  async function saveNewMoment(target: LogTarget, at: string, minutes: number | null) {
    const id = newMomentId();
    const mine = rowWrite(id);
    const sheetThen = sheetRef.current;
    const lineThen = resultRef.current;
    const saved = await oneAtATime(id, () => putStored(id, { category: target.category, ownCategory: target.ownCategory, at, minutes })).catch((err: unknown) => {
      saveFailed(id, sheetRef.current !== sheetThen);
      throw err;
    });
    const m = strip(saved);
    if (mine.current()) putMoment(m, target.own, saved.date);
    const name = target.category ? e[`energy.cat.${target.category}`] : target.own.name;
    if (sheetRef.current === sheetThen) setSheet(null);
    if (noNewerLine(lineThen)) setResult({ kind: "logged", id, text: fill(e["energy.log.done"], { category: name, time: hhmm(saved.at) }), undo: true, stamp: nowMs() });
  }

  async function createAndLog(name: string, icon: IconName) {
    const own = sheet;
    const created = await write(() => postEnergyCategory(name, icon));
    setCats((c) => ({ fixed: c?.fixed ?? [], own: [...(c?.own ?? []).filter((x) => x.id !== created.id), created], ownMax: c?.ownMax ?? 5 }));
    const target: LogTarget = { category: null, ownCategory: created.id, own: created };
    // made from a question's sheet, it answers that question, as a tile does, but only while that sheet is still the open one (cancelled: the category stays and answers nothing)
    if (own?.k === "own" && own.question) {
      if (sheetRef.current === own) answerQuestion(own.question, target);
    } else pick(target);
  }

  // ---- a question (ADR 0034 section 20.14) ----

  function openQuestion(q: EnergyQuestion) {
    clearFail(q.id);
    setSaid(""); // the next line's words are new to the status region, also when they are the same words
    loadCats();
    setSheet({ k: "question", question: q });
  }

  /** A tile, today and "Gisteren" alike (never the moment sheet first): the moment takes the question's time and length and names it. */
  function answerQuestion(q: EnergyQuestion, target: LogTarget) {
    const id = qIds.current.get(q.id) ?? newMomentId();
    qIds.current.set(q.id, id);
    const moment: EnergyMoment = { id, category: target.category, ownCategory: target.ownCategory, at: q.start, minutes: questionMinutes(q), asked: true };
    const name = target.category ? e[`energy.cat.${target.category}`] : target.own.name;
    const text = fill(e["energy.log.done"], { category: name, time: hhmm(q.start) });
    setSheet(null);
    clearFail(q.id);
    hideQuestion(q.id);
    putMoment(moment, target.own);
    setPinned((p) => (p.includes(id) ? p : [...p, id]));
    focusNext.current = rowKey.m(id);
    scrollNext.current = true;
    line({ kind: "answered", id, question: q, text, undo: true, stamp: nowMs() }, text);
    const mine = rowWrite(id);
    const act = rowWrite(q.id); // the newest act on this question: a tile, "Niets bijzonders" or an undo
    answers.current.set(id, { question: q, act });
    const p = oneAtATime(id, () => putStored(id, { ...bodyOf(moment), question: q.id }));
    p.then(
      (saved) => {
        if (mine.current()) putMoment(strip(saved), undefined, saved.date);
      },
      () => {
        if (!mine.current() || !act.current()) return;
        answerFailed(q, id);
      },
    );
  }

  /** "Niets bijzonders, of weet ik niet": dot and row go; their place says so, with an undo. */
  function answerNothing(q: EnergyQuestion) {
    setSheet(null);
    clearFail(q.id);
    hideQuestion(q.id);
    focusNext.current = rowKey.head;
    scrollNext.current = true;
    line({ kind: "dismissed", question: q, undo: true, stamp: nowMs() }, e["energy.question.gone"]);
    const act = rowWrite(q.id);
    // the server puts only an OPEN question aside: an undo of this question still on its way is waited for; the screen above did not wait
    const after = undoing.current.get(q.id);
    const p = after ? after.then(() => write(() => putEnergyQuestionNothing(q.id), { quiet: true })) : write(() => putEnergyQuestionNothing(q.id), { quiet: true });
    nothing.current.set(q.id, p.catch(() => undefined));
    p.catch(() => {
      if (!act.current()) return;
      failFocus(rowKey.q(q.id), null);
      restoreQuestion(q);
      failQuestion(q.id, "save");
      setResult((r) => (r?.kind === "dismissed" && r.question.id === q.id ? null : r));
    });
  }

  /** The tap on "Ongedaan maken" of whichever line stands. */
  function undoResult(r: Extract<Result, { undo: boolean }>) {
    if (r.kind === "logged") void undoLog(r);
    else if (r.kind === "answered") void undoAnswer(r);
    else if (r.kind === "dismissed") void undoDismiss(r);
    else void undoDelete(r.moment);
  }

  /** The tap on "Ongedaan maken" after a tile retires the question's id; the DELETE waits for every PUT of it and says it is an undo. */
  async function undoAnswer(r: Extract<Result, { kind: "answered" }>) {
    const q = r.question;
    qIds.current.delete(q.id);
    const kept = day.moments.find((m) => m.id === r.id);
    removeMoment(r.id);
    restoreQuestion(q);
    const mine = rowWrite(r.id);
    const act = rowWrite(q.id);
    focusNext.current = rowKey.q(q.id);
    line({ kind: "undone", anchor: { q: q.id, start: q.start } }, e["energy.log.undone"]);
    const run = oneAtATime(r.id, () => write(() => deleteEnergyMoment(r.id, true), { quiet: true }));
    trackUndo(undoing.current, q.id, run);
    try {
      await run;
    } catch {
      if (!mine.current() || !act.current()) return;
      // the moment is back and the question goes again; its id is back too, unless a newer answer has one
      if (!qIds.current.has(q.id)) qIds.current.set(q.id, r.id);
      bringBack(r.id, kept);
      hideQuestion(q.id);
      setPinned((p) => (p.includes(r.id) ? p : [...p, r.id]));
      line({ kind: "error", anchor: { m: r.id } }, e["energy.saveFailed"]);
    }
  }

  async function undoDismiss(r: Extract<Result, { kind: "dismissed" }>) {
    const q = r.question;
    restoreQuestion(q);
    const act = rowWrite(q.id);
    focusNext.current = rowKey.q(q.id);
    line({ kind: "undone", anchor: { q: q.id, start: q.start } }, e["energy.log.undone"]);
    const run = (async () => {
      await nothing.current.get(q.id);
      await write(() => deleteEnergyQuestionNothing(q.id), { quiet: true });
    })();
    trackUndo(undoing.current, q.id, run);
    try {
      await run;
    } catch {
      if (!act.current()) return;
      hideQuestion(q.id);
      line({ kind: "error", anchor: { q: q.id, start: q.start } }, e["energy.saveFailed"]);
    }
  }

  /** One tap of the check: only that statement (or the over-limit answer) goes. The 200 body is the date's new state; only the newest write's body applies. */
  async function saveBatteries(patch: BatteriesWrite) {
    await batteryWrite(() => putEnergyBatteries(day.date, patch));
  }

  /**
   * The one path of every write whose 200 is the date's `batteries` (the answers and the exercise, ADR 0035 section 12.12): counted in one sequence, only the
   * newest 200 applies. Resolves with the body that was applied, or null when it was dropped as older (what the server holds is then unknown: one read follows
   * once they have all settled); a failure throws, after the one read every failed write sends.
   */
  async function batteryWrite(run: () => Promise<Batteries>): Promise<Batteries | null> {
    const mine = ++batterySeq.current;
    batteryOpen.current++;
    try {
      const saved = await write(run);
      if (mine === batterySeq.current) {
        setBatteries(saved);
        return saved;
      }
      batteryDropped.current = true; // an older write's answer: the newer one failed or came first, so what the server holds is unknown
      return null;
    } finally {
      batteryOpen.current--;
      // a failed newer write's own re-read is thrown away while an older write is still running (B10): read once, when all have settled
      if (batteryOpen.current === 0 && batteryDropped.current) {
        batteryDropped.current = false;
        reread();
      }
    }
  }

  // ---- the question about the evening reminder (ADR 0035 section 11.12) ----
  // The visit's own value, here and not in the card (the card is replaced per date): it starts `open` and ends with the page or with another date.
  const router = useRouter();
  const [remind, setRemind] = useState<Remind>({ k: "open" });
  /** Counts the dates and consent losses that end a question: an answer that lands for an older one changes nothing on the page. */
  const remindGen = useRef(0);
  /** An answer is on its way: another tap sends nothing (also two taps in one frame). */
  const remindSent = useRef(false);
  const remindLive = useRef(true);
  useEffect(() => {
    remindLive.current = true;
    return () => {
      remindLive.current = false; // the page was left: a late answer opens nothing and moves nothing
    };
  }, []);
  const consentGone = day.state === "CONSENT_MISSING";
  const askAt = yesterday ? undefined : day.askReminderAt;
  // Another date: back to `open`. The consent is gone (the card is not drawn): an open, busy or failed question starts again; `on` and `done` stay.
  const [remindDate, setRemindDate] = useState(day.date);
  const [consentSeen, setConsentSeen] = useState(consentGone);
  if (remindDate !== day.date) {
    setRemindDate(day.date);
    setRemind({ k: "open" });
  } else if (consentSeen !== consentGone) {
    setConsentSeen(consentGone);
    if (consentGone) setRemind((r) => (r.k === "busy" || r.k === "failed" ? { k: "open" } : r));
  } else if (remind.k === "failed" && askAt === undefined) {
    // the day as last applied no longer carries the field (answered elsewhere): the failure line goes with the question
    setRemind({ k: "open" });
  }
  // and a late answer of the question that ended is dropped
  useLayoutEffect(() => {
    remindGen.current++;
    remindSent.current = false;
  }, [day.date, consentGone]);
  // something small (ADR 0035 section 12.12): in the complete card of today, with the consent current. The question about the reminder waits while the block is there (`open`
  // is not drawn; `busy`, `failed` and `on` stay: an answer that was not stored must stay on the page).
  const batteriesNow = day.batteries;
  const ex: BatteryExercise | undefined = !yesterday && !consentGone && batteriesNow && batteriesNow.editable && batteriesNow.complete ? batteriesNow.exercise : undefined;
  const remindShown = !yesterday && (remind.k === "busy" || remind.k === "on" || (remind.k === "open" && askAt !== undefined && ex === undefined) || (remind.k === "failed" && askAt !== undefined));

  /** "Ja, graag" / "Nee" / "Opnieuw": a plain call outside the day's own writes (no read is dropped or sent), with a time limit; failed keeps the answer. */
  async function answerRemind(answer: boolean, again: boolean) {
    if (remindSent.current) return;
    if (!(remind.k === "open" || remind.k === "failed")) return; // busy, on, done: nothing to send
    const at = remind.k === "failed" ? remind.at : askAt;
    if (at === undefined) return;
    remindSent.current = true;
    const gen = remindGen.current;
    setRemind({ k: "busy", a: answer, at, ...(again ? { focus: true } : {}) });
    try {
      const saved = await putDayCheck(answer);
      if (gen !== remindGen.current) return;
      remindSent.current = false;
      if (!remindLive.current) return;
      if (!answer) setRemind({ k: "done" });
      else if (saved.reachesDevice === true) setRemind({ k: "on", at: saved.dayCheckAt ?? at });
      else {
        setRemind({ k: "done" }); // coming back shows no line: it would not be true yet
        router.push(NOTIFY_HREF);
      }
    } catch {
      if (gen !== remindGen.current) return;
      remindSent.current = false;
      if (remindLive.current) setRemind({ k: "failed", a: answer, at });
    }
  }

  // ---- something small (ADR 0035 section 12.12) ----
  // The visit's own value, here and not in the card: it starts closed and with no act, and starts again when the date changes, the consent goes, `exercise` is left out,
  // its part changes or its state becomes `NOT_NOW` or `NEVER`. Another state of the same part keeps it; a failure stays only while the verb of its `a` is still drawn.
  const [small, setSmall] = useState<Small>(SMALL_START);
  const [smallSeen, setSmallSeen] = useState<{ date: string; part: BatteryExercise["part"]; state: ExerciseState } | null>(null);
  const exKey = ex ? { date: day.date, part: ex.part, state: ex.state } : null;
  if (smallSeen?.date !== exKey?.date || smallSeen?.part !== exKey?.part || smallSeen?.state !== exKey?.state) {
    setSmallSeen(exKey);
    if (!ex || !smallSeen || smallSeen.date !== day.date || smallSeen.part !== ex.part || ex.state === "NOT_NOW" || ex.state === "NEVER") {
      // a request for focus that came with the answer that ended this state survives it
      setSmall((s) => ({ ...SMALL_START, focus: s.focus }));
    } else {
      setSmall((s) => (s.act.k === "failed" && !actDrawn(s.act.a, ex.state, s) ? { ...s, act: { k: "none" } } : s));
    }
  }
  /** The id of the said act on its way (null = none): a tap on a verb while one is open sends nothing, also two taps in one frame. Not cleared by a reset: the write has not ended. */
  const smallBusy = useRef<number | null>(null);
  const smallId = useRef(0);
  const smallFocusN = useRef(0);
  // an answer that lands for an older date or consent ends nothing on the page (`remindGen` counts both)
  useLayoutEffect(() => {
    smallBusy.current = null;
  }, [day.date, consentGone]);
  const askFocus = (to: SmallFocus) => setSmall((s) => ({ ...s, focus: { ...to, n: ++smallFocusN.current } }));

  /** A write whose answer says nothing visible (`OPENED`, also the next number): shown at once, waits for nothing; a failure is not said and not sent again. */
  function sendSilent(state: ExerciseState, part: BatteryExercise["part"], number: number) {
    const date = day.date;
    batteryWrite(() => putEnergyExercise(date, { state, part, number })).catch(() => undefined);
  }

  /** "Niet nu", "Nooit meer tonen", "Ongedaan maken" and "Opnieuw" (`again`): said ones. The line shows only when the day says so; a failure says "Niet opgeslagen." under the verbs. */
  function sendSaid(e0: BatteryExercise, a: SmallAct, again: boolean) {
    const state: ExerciseState = a === "notNow" ? "NOT_NOW" : a === "never" ? "NEVER" : "OFFERED";
    const id = ++smallId.current;
    smallBusy.current = id;
    const gen = remindGen.current;
    const number = small.number ?? e0.number;
    setSmall((s) => ({ ...s, act: { k: "busy", a, id }, ...(again ? { focus: { to: "verb" as const, a, n: ++smallFocusN.current } } : {}) }));
    const end = (next: (s: Small) => Small) => {
      if (gen !== remindGen.current) return;
      if (smallBusy.current === id) smallBusy.current = null;
      setSmall((s) => (s.act.k !== "none" && s.act.id === id ? next(s) : s));
    };
    batteryWrite(() => putEnergyExercise(day.date, { state, part: e0.part, number })).then(
      (saved) => {
        // dropped as older: the busy ends, no failure; the one read after the last write brings the line
        end((s) => ({ ...s, act: { k: "none" } }));
        if (gen !== remindGen.current || !remindLive.current || saved === null || !saved.exercise) return;
        // the served state is drawn, and focus goes to its line (opened elsewhere: to the row)
        askFocus(saved.exercise.state === "NOT_NOW" || saved.exercise.state === "NEVER" ? { to: "line" } : { to: "row" });
      },
      () => {
        if (gen === remindGen.current && smallBusy.current === id) smallScroll.current = "line";
        end((s) => ({ ...s, act: { k: "failed", a, id } }));
      },
    );
  }

  const smallBlock =
    ex === undefined
      ? null
      : {
          exercise: ex,
          state: small,
          quiet: sheet !== null,
          onRow: () => {
            if (smallBusy.current !== null) return;
            if (small.open) {
              setSmall((s) => ({ ...s, open: false, act: { k: "none" } as const }));
              return; // closing sends nothing
            }
            setSmall((s) => ({ ...s, open: true, opened: true, act: { k: "none" } as const }));
            smallScroll.current = "row";
            if (ex.state !== "OPENED") sendSilent("OPENED", ex.part, small.number ?? ex.number);
          },
          onOther: () => {
            if (smallBusy.current !== null) return;
            const next = ((small.number ?? ex.number) % 4) + 1;
            setSmall((s) => ({ ...s, number: next, act: { k: "none" } as const }));
            sendSilent("OPENED", ex.part, next);
          },
          onVerb: (a: SmallAct, again: boolean) => {
            if (smallBusy.current !== null) return;
            sendSaid(ex, a, again);
          },
          onFocused: () => setSmall((s) => (s.focus ? { ...s, focus: null } : s)),
        };

  // ---- blocks ----
  const dateLine = (
    <div className="ed-date">
      <span>{cap(formatDayHeading(day.date))}</span>
      {!yesterday && (
        <Link className="ed-link" href={`/energie?date=${yesterdayOf(day.date)}`}>
          <EnergyIcon name="chevL" className="ed-ico" />
          {e["energy.yesterday"]}
        </Link>
      )}
    </div>
  );

  if (consentMissing) {
    return (
      <main className="ui-main ed-narrow" data-state="consent-missing">
        <section className="ed-now">
          {dateLine}
          <p className="en-p">{e["energy.consentMissing"]}</p>
          <button type="button" className="en-primary" aria-haspopup="dialog" onClick={() => setSheet({ k: "consent" })}>
            {e["energy.consentMissing.read"]}
          </button>
          <p className="en-p2">{e["energy.consentMissing.kept"]}</p>
        </section>
        {sheet?.k === "consent" && (
          <ConsentAgainSheet
            onAgreed={() => {
              setSheet(null);
              retry();
            }}
            onClose={() => setSheet(null)}
          />
        )}
      </main>
    );
  }

  const stale = day.now?.stale === true;
  // the morning outlook (design 9.1): today only; Gisteren has no block 1
  // D17: while the usual band is still learning, that counter is the only one; the outlook's own LEARNING/WAITING line waits
  const usualLearning = day.usual != null && !day.usual.valid;
  const outlookQuiet = day.outlook != null && day.outlook.state !== "READY";
  // ADR 0034 section 22: today, a fresh reading above the limit; also when a server would send it otherwise
  const ahead = !yesterday && day.state === "OK" && day.now && !stale && day.now.level > day.threshold ? day.lookAhead : null;
  const outlookLine =
    !yesterday && day.outlook && !(usualLearning && outlookQuiet) && !(ahead && outlookQuiet) ? (
      <OutlookLine outlook={day.outlook} onOpen={() => setSheet({ k: "outlook", ahead: ahead !== null })} />
    ) : null;
  const usual = day.usual;
  const cmp = usual?.valid && usual.comparison ? fill(e[`energy.usual.${usual.comparison}`], { low: usual.low, high: usual.high }) : usual && !usual.valid ? fill(e["energy.usual.learning"], { n: usual.days }) : null;
  const numberBlock = yesterday ? (
    <section className="ed-now" aria-label={e["energy.yesterday"]}>
      {dateLine}
    </section>
  ) : day.state === "OK" && day.now ? (
    <section className="ed-now" aria-label={e["energy.now.label"]}>
      {dateLine}
      <div className="ed-read">
        <p className="ed-num">
          <b>{day.now.level}</b>
          <span>{e["energy.unit.of100"]}</span>
        </p>
        <p className={`ed-when${stale ? " ed-stale" : ""}`}>
          <span>{aroundTime(e, day.now.at)}</span>
          <span>{ageText(e, day.now.ageMinutes)}</span>
        </p>
      </div>
      <div className="ed-sentences">
        {stale ? (
          <p className="en-p en-rule">{e["energy.stale"]}</p>
        ) : (
          <>
            {day.now.level <= day.threshold && <p className="en-p ed-strong">{fill(e["energy.belowLimit"], { n: day.threshold })}</p>}
            {cmp && <p className="en-p">{cmp}</p>}
            {ahead && <AheadSentence at={ahead.at} />}
          </>
        )}
      </div>
      {outlookLine}
      <Disclosure tone="explain" className="ed-explain" summary={common.explain}>
        <p>{e["energy.explain.1"]}</p>
        <p>{e["energy.explain.2"]}</p>
        <p>{e["energy.explain.3"]}</p>
        {ahead && <p>{e["energy.explain.ahead"]}</p>}
        {seenQuestion && <p>{e["energy.explain.4"]}</p>}
      </Disclosure>
    </section>
  ) : (
    <section className="ed-now" aria-label={e["energy.now.label"]}>
      {dateLine}
      <p className="en-p">{day.state === "NO_GARMIN" ? (bt.words as Words)["battery.noGarmin"] : e["energy.none"]}</p>
      {outlookLine}
      {day.state === "NO_GARMIN" && (
        <Link className="en-door" href="/settings#garmin">
          <span>{e["energy.noGarmin.connect"]}</span>
          <Chevron />
        </Link>
      )}
    </section>
  );

  const moments = day.moments;
  // The cap of 8 counts moments. A question's row is never hidden behind "Nog {n}", nor is a moment that was shown because a line stood under it.
  const visibleMoment = (m: EnergyMoment, i: number) => showAll || i < LIST_CAP || pinned.includes(m.id);
  const visibleIds = new Set(moments.filter(visibleMoment).map((m) => m.id));
  const hiddenCount = moments.length - visibleIds.size;
  // A question's line stands where its row was; a line that cannot be placed in the list falls back under "Wat deed je?"
  const anchor = anchorOf(result);
  const placed = anchor !== null && ("m" in anchor ? visibleIds.has(anchor.m) : true);
  const ghost = anchor && "q" in anchor && placed && !questions.some((q) => q.id === anchor.q) ? anchor.start : undefined;
  const items = listItems(moments, questions, ghost);
  const plot = (day.state === "OK" || yesterday) && hasPlot(day);
  const panelTitle = e[yesterday ? "energy.chart.titleYesterday" : "energy.chart.title"];
  const listTitle = e[yesterday ? "energy.moments.titleYesterday" : "energy.moments.title"];

  const resultText = (r: Result): string =>
    r.kind === "undone" ? e["energy.log.undone"] : r.kind === "failed" ? e["energy.log.failed"] : r.kind === "error" ? e["energy.saveFailed"] : r.kind === "dismissed" ? e["energy.question.gone"] : r.text;
  /** A question's line in the list: the text is hidden from the status region (it says it once), the verb is not; the verb's room stays when it goes. */
  const undoButton = (r: Extract<Result, { undo: boolean }>) => (
    <button ref={undoRef} type="button" className="en-textbtn" onClick={() => undoResult(r)}>
      {e["energy.log.undo"]}
    </button>
  );
  const lineBody = (r: Result) => (
    <>
      <span aria-hidden="true">{resultText(r)}</span>
      {(r.kind === "answered" || r.kind === "dismissed") &&
        (r.undo ? (
          undoButton(r)
        ) : (
          <span className="ed-undo-room" aria-hidden="true">
            {e["energy.log.undo"]}
          </span>
        ))}
    </>
  );
  const questionLine = (r: Result) => (
    <div ref={lineEl} className="ed-qline">
      {lineBody(r)}
    </div>
  );
  const lineAfterMoment = (m: EnergyMoment) => (placed && result && anchor && "m" in anchor && anchor.m === m.id ? questionLine(result) : null);
  const chartBlock = (
    <section className="ed-panel" aria-label={plot ? panelTitle : listTitle}>
      {plot && (
        <EnergyPlot
          day={day}
          yesterday={yesterday}
          questions={questions}
          nameOf={nameOf}
          iconOf={iconOf}
          onOpen={(m) => setSheet({ k: "moment", moment: m, target: null })}
          onAsk={openQuestion}
          onMore={() => listHead.current?.focus()}
        />
      )}
      <div className={`ed-done${plot ? "" : " ed-first"}`}>
        <h2 ref={listHead} tabIndex={-1}>
          {listTitle}
        </h2>
        {seenQuestion && (
          <p className="ed-sr" role="status">
            {said}
          </p>
        )}
        {items.length === 0 ? (
          <p className="ed-none">{e["energy.moments.none"]}</p>
        ) : (
          items.map((item) => {
            if (item.kind === "ghost") return <Fragment key="ghost">{result && questionLine(result)}</Fragment>;
            if (item.kind === "question") {
              const q = item.question;
              const fail = qFail[q.id];
              return (
                <div key={`q-${q.id}`} className="ed-qitem">
                  <button ref={refOf(rowKey.q(q.id))} type="button" className="ed-mrow ed-qrow" aria-haspopup="dialog" onClick={() => openQuestion(q)} {...trackFocus(rowKey.q(q.id))}>
                    <span className="ed-ic ed-qic">
                      <QuestionSign />
                    </span>
                    <span className="ed-nm">
                      <b>{e["energy.question.ask"]}</b>
                      <span>{questionSentence(e, q)}</span>
                    </span>
                    <span className="ed-tm">{hhmm(q.start)}</span>
                    <Chevron />
                  </button>
                  {fail && <p className="ed-qfail">{e[fail === "log" ? "energy.log.failed" : "energy.saveFailed"]}</p>}
                  {placed && result && anchor && "q" in anchor && anchor.q === q.id ? questionLine(result) : null}
                </div>
              );
            }
            const m = item.moment;
            if (!visibleIds.has(m.id)) return null;
            return (
              <Fragment key={m.id}>
                <button ref={refOf(rowKey.m(m.id))} type="button" className="ed-mrow" aria-haspopup="dialog" onClick={() => setSheet({ k: "moment", moment: m, target: null })} {...trackFocus(rowKey.m(m.id))}>
                  <span className="ed-ic">
                    <EnergyIcon name={iconOf(m)} />
                  </span>
                  <span className="ed-nm" lang="nl">
                    <b>{nameOf(m)}</b>
                    {m.minutes !== null && <span>{durationText(e, m.minutes)}</span>}
                  </span>
                  <span className="ed-tm">{hhmm(m.at)}</span>
                  <Chevron />
                </button>
                {lineAfterMoment(m)}
              </Fragment>
            );
          })
        )}
        {!showAll && hiddenCount > 0 && (
          <button type="button" className="ed-morebtn" onClick={() => setShowAll(true)}>
            <span>{fill(e["energy.moments.more"], { n: hiddenCount })}</span>
            <Chevron />
          </button>
        )}
      </div>
    </section>
  );

  const resultLine = (r: Result | null): ReactNode => {
    if (!r) return null;
    // a question's line that cannot stand in the list is shown here; the list's status region says it, so the words are not read twice
    if (anchorOf(r)) return lineBody(r);
    if (r.kind === "undone") return e["energy.log.undone"];
    if (r.kind === "failed") return e["energy.log.failed"];
    if (r.kind === "error") return e["energy.saveFailed"];
    return (
      <>
        {resultText(r)}
        {r.undo && undoButton(r)}
      </>
    );
  };
  const logBlock = (
    <div className="ed-log">
      <button ref={askRef} type="button" className="en-primary ed-ask" aria-haspopup="dialog" onClick={openGrid}>
        <EnergyIcon name="plus" />
        {e[yesterday ? "energy.log.askYesterday" : "energy.log.ask"]}
      </button>
      <p className="ed-result" role="status">
        {placed ? null : resultLine(result)}
      </p>
    </div>
  );

  const reminder = remindShown ? <BatteryRemind state={remind} at={askAt ?? ""} onAnswer={(a, again) => void answerRemind(a, again)} /> : null;
  const checkBlock = (
    <BatteryCard
      key={day.date}
      batteries={day.batteries}
      check={day.check}
      yesterday={yesterday}
      onSave={saveBatteries}
      focusNext={batteryFocusNext}
      reminder={reminder}
      small={smallBlock}
      autoOpen={hook.autoOpen}
      onAutoOpened={hook.autoOpened}
    />
  );
  const rowsBlock = day.state !== "NO_GARMIN" && hasRows(day) ? <Rows day={day} yesterday={yesterday} /> : null;

  const checkUp = up === true;
  return (
    <main className="ui-main ed-main" data-state={day.state}>
      <div className="ed-col">
        {numberBlock}
        {checkUp && !wide && checkBlock}
        {chartBlock}
      </div>
      <div className="ed-col">
        {checkUp && wide && checkBlock}
        {logBlock}
        {!checkUp && checkBlock}
        {rowsBlock}
        <Doors patterns />
      </div>
      {sheet?.k === "grid" && <LogGridSheet cats={cats} yesterday={yesterday} onPick={pick} onAdd={() => setSheet({ k: "own" })} onClose={() => setSheet(null)} />}
      {sheet?.k === "outlook" && day.outlook && <OutlookSheet outlook={day.outlook} ahead={sheet.ahead} onClose={() => setSheet(null)} />}
      {sheet?.k === "question" && (
        <QuestionSheet
          question={sheet.question}
          yesterday={yesterday}
          cats={cats}
          onPick={(target) => answerQuestion(sheet.question, target)}
          onNothing={() => answerNothing(sheet.question)}
          onAdd={() => setSheet({ k: "own", question: sheet.question })}
          onClose={() => {
            closedSheet.current = rowKey.head;
            setSheet(null);
          }}
        />
      )}
      {sheet?.k === "own" && <OwnCategorySheet onSave={createAndLog} onCancel={() => setSheet(sheet.question ? { k: "question", question: sheet.question } : { k: "grid" })} />}
      {sheet?.k === "moment" && (
        <MomentSheet
          key={sheet.moment?.id ?? "new"}
          title={sheet.moment ? nameOf(sheet.moment) : sheet.target ? (sheet.target.category ? e[`energy.cat.${sheet.target.category}`] : sheet.target.own.name) : ""}
          moment={sheet.moment}
          effect={sheet.moment?.effect}
          date={day.date}
          onSave={(at, minutes) => (sheet.moment ? saveMoment(sheet.moment, at, minutes) : sheet.target ? saveNewMoment(sheet.target, at, minutes) : Promise.resolve())}
          onDelete={sheet.moment ? () => void deleteMoment(sheet.moment as EnergyMoment) : null}
          onCancel={() => {
            const answer = sheet.moment ? answers.current.get(sheet.moment.id) : undefined;
            closedSheet.current = answer ? rowKey.q(answer.question.id) : rowKey.head;
            setSheet(null);
          }}
        />
      )}
    </main>
  );
}

const hasRows = (day: EnergyDay) => day.wake !== null || day.lowest !== null || (day.rows !== null && Object.values(day.rows).some((v) => v !== null));

/** Cijfers van vandaag (design section 3.6): ruled rows; a null value draws the dash alone and a screen reader hears `energy.row.none` (#374); medication greys the two heart rows and adds the note. */
function Rows({ day, yesterday }: { day: EnergyDay; yesterday: boolean }) {
  const { energy } = useT();
  const e = energy.words as Words;
  const rows = day.rows;
  const grey = (k: string) => day.greyed.includes(k);
  const word = (c: string | null) => (c ? e[`energy.cmp.${c}`] : null);
  // one duration format on this screen: "6 uur 52 min", as the moments' durations
  const sleep = rows?.sleepMinutes != null ? durationText(e, rows.sleepMinutes) : null;
  type Row = { key: string; label: string; value: ReactNode; unit?: string; word: string | null; greyed?: boolean };
  const list: Row[] = [
    { key: "wake", label: e["energy.row.wake"], value: day.wake?.level ?? null, word: word(day.wake?.comparison ?? null) },
    { key: "lowest", label: glueKey(e["energy.row.lowest"]), value: day.lowest?.level ?? null, word: day.lowest ? aroundTime(e, day.lowest.at) : null },
    { key: "sleep", label: e["energy.row.sleep"], value: sleep, word: word(rows?.sleep ?? null) },
    { key: "stress", label: e["energy.row.stress"], value: rows?.stressAvg ?? null, unit: e["energy.unit.of100"], word: word(rows?.stress ?? null) },
    { key: "restingHr", label: e["energy.row.restingHr"], value: rows?.restingHr ?? null, unit: e["energy.unit.perMin"], word: word(rows?.restingHrCmp ?? null), greyed: grey("RESTING_HR") },
    { key: "hrv", label: e["energy.row.hrv"], value: rows?.hrv ?? null, unit: e["energy.unit.ms"], word: word(rows?.hrvCmp ?? null), greyed: grey("HRV") },
  ];
  // before the first data (NO_DATA_YET) only the rows that have a value: a column of dashes says nothing
  const shown = day.state === "NO_DATA_YET" ? list.filter((r) => r.value !== null) : list;
  return (
    <section className="ed-sec" aria-labelledby="ed-rows-h">
      <h2 id="ed-rows-h" className="ed-h2">
        {e[yesterday ? "energy.rows.titleYesterday" : "energy.rows.title"]}
      </h2>
      <dl className="ed-rows">
        {shown.map((r) => (
          <div key={r.key} className={`ed-row${r.greyed ? " ed-greyed" : ""}`} data-row={r.key}>
            <dt>{r.label}</dt>
            <dd>
              {r.value === null ? (
                <>
                  <span aria-hidden="true">{DASH}</span>
                  <span className="ed-sr">{e["energy.row.none"]}</span>
                </>
              ) : (
                r.value
              )}
              {r.value !== null && r.unit && (
                <>
                  {" "}
                  <small>{r.unit}</small>
                </>
              )}
            </dd>
            {r.value !== null && !r.greyed && r.word && <p className="ed-w">{r.word}</p>}
          </div>
        ))}
      </dl>
      {day.greyed.length > 0 && <p className="ed-note">{e["energy.med.note"]}</p>}
    </section>
  );
}
