"use client";

import { useCallback, useId, useLayoutEffect, useRef, useState, type CSSProperties } from "react";
import { useF } from "@/components/food/useF";
import { useWidth } from "@/components/week/useWidth";
import type { TargetHistory, TargetHistoryDay } from "@/lib/api";
import { barMax, dayView, isStacked, LABEL_SEP, lastDate, meanOf, neighbours, resolveMonday, sendsOf, shortDate, weekDays, weekLabelParts, weekOf, type DayView } from "@/lib/burned";
import { ifLeft } from "@/lib/leftFocus";
import { DASH } from "@/lib/format";
import { kcalN, nb } from "@/lib/food";
import type { DayLog } from "./useDayLog";
import "./burned.css";

function Bar({ pct, open, kind }: { pct: number | null; open: boolean; kind: "eaten" | "burned" }) {
  return pct === null ? null : <span className={`be-bar be-bar-${kind}${open ? " be-open-bar" : ""}`} style={{ "--len": (pct / 100).toFixed(4) } as CSSProperties} />;
}

function Num({ text, bar }: { text: string; bar: boolean }) {
  return <span className={`be-num${bar ? "" : " be-num-null"}`}>{text}</span>;
}

/** One row's four cells, all hidden from speech: the row's own spoken text is the `.ui-sr` span (design 5). */
function Cells({ v, stacked, eatenText, burnedText, chevron }: { v: DayView; stacked: boolean; eatenText: string | null; burnedText: string | null; chevron: "none" | "closed" | "open" }) {
  return (
    <>
      <span className="ui-sr">{v.spoken}</span>
      <span className="be-date" aria-hidden="true">
        {shortDate(v.date)}
      </span>
      {stacked ? null : (
        <span className="be-bars" aria-hidden="true">
          <span className="be-line">
            <Bar pct={v.eatenPct} open={v.eatenOpen} kind="eaten" />
            <Num text={v.eaten} bar={v.eatenPct !== null} />
          </span>
          <span className="be-line">
            <Bar pct={v.burnedPct} open={v.burnedOpen} kind="burned" />
            <Num text={v.burned} bar={v.burnedPct !== null} />
          </span>
        </span>
      )}
      <span className={`be-word${v.strong ? " be-word-strong" : ""}`} aria-hidden="true">
        {v.word}
      </span>
      <span className={`be-chev${chevron === "open" ? " be-chev-open" : ""}`} aria-hidden="true">
        {chevron === "none" ? null : (
          <svg width="18" height="18" viewBox="0 0 18 18" focusable="false">
            <polyline points="3.5,6.5 9,12 14.5,6.5" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" />
          </svg>
        )}
      </span>
      {stacked ? (
        <span className="be-parts" aria-hidden="true">
          {eatenText !== null && <span>{eatenText}</span>}
          {burnedText !== null && <span>{burnedText}</span>}
        </span>
      ) : null}
    </>
  );
}

/**
 * Design 8: the reason an open day gives and its one button. The line is a polite live region; the button is the same element
 * through confirm, busy, "Opnieuw" and missing, so focus never moves (busy = aria-disabled + aria-busy, never `disabled`).
 */
function LogBlock({ d, v, log, onFocus, onBlur }: { d: TargetHistoryDay; v: DayView; log: DayLog; onFocus: () => void; onBlur: (e: React.FocusEvent<HTMLButtonElement>) => void }) {
  const { f } = useF();
  const kind = v.log;
  if (kind === null) return null;
  const mine = log.saving !== null && log.saving.date === v.date ? log.saving : null;
  const saveFailed = mine?.phase === "SAVE_FAILED";
  const readFailed = mine?.phase === "READ_FAILED";
  const reason =
    kind === "low" ? nb(f("burned.log.low", { kcal: d.intakeKcal === null ? DASH : kcalN(d.intakeKcal) })) : f(kind === "marked" ? "burned.log.marked" : "burned.log.confirmed");
  const words = saveFailed || readFailed ? f("food.saveRetry") : f(kind === "confirmed" ? "burned.log.missing" : "burned.log.confirm");
  return (
    <div className="be-log">
      <div className="be-logstatus" role="status">
        {readFailed ? (
          <p className="be-logline">{f("burned.log.readFailed")}</p>
        ) : (
          <>
            <p className="be-logline">{reason}</p>
            {saveFailed && <p className="be-logline be-logfail">{f("burned.log.saveFailed")}</p>}
          </>
        )}
      </div>
      <button
        type="button"
        className="wk-textbtn fa-verb be-logbtn"
        data-log={v.date}
        aria-disabled={log.busy || undefined}
        aria-busy={log.busy || undefined}
        onFocus={onFocus}
        onBlur={onBlur}
        onClick={() => {
          if (!log.busy) log.press(v.date, mine !== null ? mine.sends : sendsOf(kind));
        }}
      >
        {words}
      </button>
    </div>
  );
}

/**
 * "Gegeten en verbrand" (design D98): one ISO week of day rows, eaten above burned, the difference as a word, the week's mean on
 * top, a tap on a day for resting and active. Every decision lives in `lib/burned.ts`; this draws it. State kept here: the picked
 * week (its Monday) and the open days (dates), never an index (design 4).
 */
export function BurnedEaten({ history, toHeading, log }: { history: TargetHistory; toHeading: () => void; log: DayLog }) {
  const { f, w } = useF();
  const [ref, width] = useWidth();
  // The week is set once, when the section mounts with the first answer; after that only ‹ › moves it (design 4). A re-read
  // cannot move it: only a week gone from `weeks` falls back to the default week (resolveMonday).
  const [picked, setPicked] = useState<string>(() => resolveMonday(null, history));
  const [open, setOpen] = useState<ReadonlySet<string>>(new Set());
  const root = useRef<HTMLElement | null>(null);
  // kept after the node is detached: the unmount cleanup below still asks where the focus is
  const rootRef = useCallback(
    (el: HTMLElement | null) => {
      if (el) root.current = el;
      ref(el);
    },
    [ref],
  );
  const toHeadingNow = useRef(toHeading);
  useLayoutEffect(() => {
    toHeadingNow.current = toHeading;
  });
  // The section goes (the mode became "no Garmin", an answer without burned values) while a day row or ‹ › has focus: the
  // focus goes to the heading, never to the page top.
  useLayoutEffect(
    () => () => {
      if (root.current?.contains(document.activeElement)) toHeadingNow.current();
    },
    [],
  );
  const prevRef = useRef<HTMLButtonElement>(null);
  const nextRef = useRef<HTMLButtonElement>(null);
  const focusedDay = useRef<string | null>(null);
  const focusedLog = useRef<string | null>(null);
  const listRef = useRef<HTMLUListElement>(null);
  const idBase = useId();

  const monday = resolveMonday(picked, history);
  const { prev, next } = neighbours(history, monday);
  const last = lastDate(history);
  const max = barMax(history);
  const views = weekDays(history, monday).map((d) => ({ d, v: dayView(f, d, d.date === last, max) }));

  // A day that can not open any more (no burned value and no line of design 8) closes; it stays closed if that comes back.
  const stale = [...open].filter((date) => !views.some(({ v }) => v.date === date && v.canOpen));
  if (stale.length > 0) setOpen(new Set([...open].filter((date) => !stale.includes(date))));

  // Focus that was on a row that is no button any more goes to the heading, never to the page top.
  useLayoutEffect(() => {
    const date = focusedDay.current;
    if (date !== null && !listRef.current?.querySelector(`button[data-date="${date}"]`)) {
      focusedDay.current = null;
      toHeading();
    }
    // The button of a day's line goes (the day is today now, its food was deleted): focus goes to the day's row, else the heading.
    const logDate = focusedLog.current;
    if (logDate !== null && !listRef.current?.querySelector(`button[data-log="${logDate}"]`)) {
      focusedLog.current = null;
      const row = listRef.current?.querySelector<HTMLButtonElement>(`button[data-date="${logDate}"]`);
      if (row) row.focus();
      else toHeading();
    }
  });

  const go = (target: string | null, other: React.RefObject<HTMLButtonElement | null>) => {
    if (target === null) return;
    const around = neighbours(history, target);
    focusedDay.current = null;
    focusedLog.current = null;
    log.clearFailure();
    setPicked(target);
    setOpen(new Set());
    // at an end that button is gone: focus goes to the other one
    if ((target === prev && around.prev === null) || (target === next && around.next === null)) other.current?.focus();
  };

  const toggle = (date: string) => {
    if (open.has(date)) log.clearFailure(date);
    setOpen((now) => (now.has(date) ? new Set([...now].filter((x) => x !== date)) : new Set([...now, date])));
  };

  const label = weekLabelParts(f, w, history, monday);
  const mean = meanOf(f, weekOf(history, monday));
  const rem = typeof document === "undefined" ? 16 : parseFloat(getComputedStyle(document.documentElement).fontSize) || 16;
  const large = typeof document !== "undefined" && document.documentElement.dataset.display === "large";
  const stacked = isStacked(width, rem, large);

  return (
    <div className={`be${stacked ? " be-stacked" : ""}${width >= 30 * rem ? " be-wide" : ""}`} ref={rootRef}>
      <div className="be-pager">
        {prev === null ? (
          <span className="be-nav be-nav-gap" />
        ) : (
          <button type="button" className="be-nav" ref={prevRef} aria-label={f("burned.prevWeek")} onClick={() => go(prev, nextRef)}>
            <span aria-hidden="true">‹</span>
          </button>
        )}
        <p className="be-label" aria-live="polite" aria-atomic="true">
          {label.name === null ? (
            label.range
          ) : (
            <>
              <span className="be-label-name">{label.name}</span>
              <span className={stacked ? "ui-sr" : undefined}>{LABEL_SEP}</span>
              <span className="be-label-range">{label.range}</span>
            </>
          )}
        </p>
        {next === null ? (
          <span className="be-nav be-nav-gap" />
        ) : (
          <button type="button" className="be-nav" ref={nextRef} aria-label={f("burned.nextWeek")} onClick={() => go(next, prevRef)}>
            <span aria-hidden="true">›</span>
          </button>
        )}
      </div>
      {mean?.kind === "lead" && (
        <p className="be-mean">
          <b className="be-lead">{mean.lead}</b> <span className="be-tail">{mean.tail}</span>
        </p>
      )}
      {mean?.kind === "few" && <p className="be-mean be-few">{mean.text}</p>}
      {!stacked && (
        <p className="be-key" aria-hidden="true">
          <span>
            <i className="be-sw be-sw-eaten" /> {f("burned.key.eaten")}
          </span>
          <span>
            <i className="be-sw be-sw-burned" /> {f("burned.key.burned")}
          </span>
          <span>{f("burned.key.unit")}</span>
        </p>
      )}
      <ul className="be-days" ref={listRef}>
        {views.map(({ d, v }) => {
          const isOpen = open.has(v.date) && v.canOpen;
          const blockId = `${idBase}-${v.date}`;
          const eatenText = d.intakeKcal === null ? null : nb(f("burned.eaten", { kcal: v.eaten }));
          const burnedText = v.burned === DASH ? null : nb(f("burned.burned", { kcal: v.burned }));
          return (
            <li key={v.date} className="be-day" data-kind={v.kind}>
              {v.canOpen ? (
                <button
                  type="button"
                  className="be-row"
                  data-date={v.date}
                  aria-expanded={isOpen}
                  aria-controls={isOpen ? blockId : undefined}
                  onClick={() => toggle(v.date)}
                  onFocus={() => {
                    focusedDay.current = v.date;
                  }}
                  onBlur={(e) =>
                    ifLeft(e.currentTarget, () => {
                      if (focusedDay.current === v.date) focusedDay.current = null;
                    })
                  }
                >
                  <Cells v={v} stacked={stacked} eatenText={eatenText} burnedText={burnedText} chevron={isOpen ? "open" : "closed"} />
                </button>
              ) : (
                <div className="be-row be-row-plain">
                  <Cells v={v} stacked={stacked} eatenText={eatenText} burnedText={burnedText} chevron="none" />
                </div>
              )}
              {isOpen && (
                <div className="be-open" id={blockId}>
                  {v.first !== null && <p className="be-first">{v.first}</p>}
                  {!v.showParts ? null : v.parts === null ? (
                    <p className="be-noparts">{f("burned.day.noParts")}</p>
                  ) : (
                    <>
                      <p className="be-part">
                        <span>{f("burned.resting")}</span>
                        <b>{v.parts.resting}</b>
                      </p>
                      <p className="be-part">
                        <span>{f("burned.active")}</span>
                        <b>{v.parts.active}</b>
                      </p>
                    </>
                  )}
                  <LogBlock
                    d={d}
                    v={v}
                    log={log}
                    onFocus={() => {
                      focusedLog.current = v.date;
                    }}
                    onBlur={(e) =>
                      ifLeft(e.currentTarget, () => {
                        if (focusedLog.current === v.date) focusedLog.current = null;
                      })
                    }
                  />
                </div>
              )}
            </li>
          );
        })}
      </ul>
      <p className="be-foot">{f("burned.foot")}</p>
    </div>
  );
}
