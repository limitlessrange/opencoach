"use client";

import { useEffect, useId, useRef } from "react";
import { useT } from "@/components/i18n/LangProvider";
import type { BatteryExercise } from "@/lib/api";
import type { Words } from "@/lib/energy";
import "./energy.css";
import "./batteries.css";

/** What a person's tap on a verb of the line asks for: "Niet nu", "Nooit meer tonen" or "Ongedaan maken" (ADR 0035 section 12.12 `a`). */
export type SmallAct = "notNow" | "never" | "undo";
export type SmallActState = { k: "none" } | { k: "busy"; a: SmallAct; id: number } | { k: "failed"; a: SmallAct; id: number };
/** A request for focus, said once by the page and taken (or refused) by the block: `row`, the `NOT_NOW`/`NEVER` line, or the verb of an act. */
export type SmallFocus = { to: "row" } | { to: "line" } | { to: "verb"; a: SmallAct };

/**
 * What the visit holds about something small (ADR 0035 section 12.12 "What is held"): `open` (the row is open), `number` (what the person chose,
 * null = the served one), `opened` (opened in this visit) and `act`. The rest is `batteries.exercise` of the day as last applied. Lives in the
 * page beside the reminder's state, never in the card (which is replaced per date).
 */
export interface Small {
  open: boolean;
  number: number | null;
  opened: boolean;
  act: SmallActState;
  focus: (SmallFocus & { n: number }) | null;
}
export const SMALL_START: Small = { open: false, number: null, opened: false, act: { k: "none" }, focus: null };

/** The verb of `a` is on the page in this state of the block (the closed row of an offer that was not opened, or one of the lines). */
export function actDrawn(a: SmallAct, state: BatteryExercise["state"], s: Pick<Small, "open" | "opened">): boolean {
  if (a === "notNow") return state === "OFFERED" && !s.open && !s.opened;
  if (a === "never") return state === "NOT_NOW";
  return state === "NOT_NOW" || state === "NEVER";
}

const Chev = ({ up }: { up: boolean }) => (
  <svg className="bs-chev" viewBox="0 0 24 24" width="22" height="22" aria-hidden="true" focusable="false" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round">
    <path d={up ? "m6 15 6-6 6 6" : "m6 9 6 6 6-6"} />
  </svg>
);

/**
 * Something small at a very low score (ADR 0035 section 12; design something-small.md): in the complete card of today, between the over-limit line
 * and "Aanpassen", a hairline above and below. One row (title, time, chevron) that opens in its place; open: the text, "free" and "Liever iets anders".
 * After "Niet nu" or "Nooit meer tonen" the line of that answer and its verbs. Busy: every verb and the row are `aria-disabled` (never `disabled`, so
 * focus stays on the tapped one) and ignore taps; it looks as it did. The page owns the state and the writes.
 */
export function BatterySmall({
  exercise,
  small,
  quiet,
  onRow,
  onOther,
  onVerb,
  onFocused,
}: {
  exercise: BatteryExercise;
  small: Small;
  /** A sheet or the check is open: focus does not move. */
  quiet: boolean;
  onRow: () => void;
  onOther: () => void;
  onVerb: (a: SmallAct, again: boolean) => void;
  /** The block took or refused the focus request in `small.focus`. */
  onFocused: () => void;
}) {
  const t = useT();
  const w = t.batteries.words as Words;
  const e = t.energy.words as Words;
  const id = useId();
  const root = useRef<HTMLDivElement>(null);
  const row = useRef<HTMLButtonElement>(null);
  const line = useRef<HTMLParagraphElement>(null);
  const verbs = useRef<Partial<Record<SmallAct, HTMLButtonElement | null>>>({});
  const { part, state } = exercise;
  const number = small.number ?? exercise.number;
  const busy = small.act.k === "busy";
  const disabled = busy ? true : undefined;
  const failedAct = small.act.k === "failed" && actDrawn(small.act.a, state, small) ? small.act.a : null;

  // a request for focus: only while the page is on show, no sheet or check is open, and focus is on the block or on nothing (the verb that held it is gone)
  const request = small.focus;
  useEffect(() => {
    if (!request) return;
    onFocused();
    if (quiet || document.visibilityState === "hidden") return;
    const a = document.activeElement;
    if (!(a === null || a === document.body || root.current?.contains(a))) return;
    const target = request.to === "row" ? row.current : request.to === "line" ? line.current : verbs.current[request.a];
    target?.focus({ preventScroll: true });
    // eslint-disable-next-line react-hooks/exhaustive-deps -- one request, one run
  }, [request]);

  const verb = (a: SmallAct, label: string, describedBy: string) => (
    <button
      key={a}
      ref={(el) => void (verbs.current[a] = el)}
      type="button"
      className="en-textbtn"
      aria-disabled={disabled}
      aria-describedby={describedBy}
      onClick={() => onVerb(a, false)}
    >
      {label}
    </button>
  );
  const failure = failedAct && (
    <p className="bt-fail" role="alert">
      {e["energy.saveFailed"]}
      <button type="button" className="en-textbtn" onClick={() => onVerb(failedAct, true)}>
        {e["energy.retry"]}
      </button>
    </p>
  );
  if (state === "NOT_NOW" || state === "NEVER") {
    return (
      <div ref={root} className="bs bs-line">
        <p ref={line} id={`${id}-line`} className="en-p" role="status" tabIndex={-1}>
          {w[state === "NOT_NOW" ? "battery.small.aside" : "battery.small.off"]}
        </p>
        <div className="bs-verbs">
          {verb("undo", w["battery.small.undo"], `${id}-line`)}
          {state === "NOT_NOW" && verb("never", w["battery.small.never"], `${id}-line`)}
        </div>
        {failure}
      </div>
    );
  }

  const lead = w["battery.small.lead"];
  const title = w[`battery.small.${part}.${number}.title`];
  const time = w[`battery.small.${part}.${number}.time`];
  const showNotNow = !small.open && state === "OFFERED" && !small.opened;
  const other = () => {
    onOther();
    const r = row.current;
    if (!r) return;
    r.focus({ preventScroll: true });
    const box = r.getBoundingClientRect();
    if (box.top < 0 || box.bottom > window.innerHeight) r.scrollIntoView?.({ block: "nearest", behavior: "instant" });
  };
  return (
    <div ref={root} className="bs" role="group" aria-labelledby={`${id}-lead`}>
      <p className="en-p2" id={`${id}-lead`}>
        {lead}
      </p>
      <button ref={row} id={`${id}-row`} type="button" className="bs-row" aria-expanded={small.open} aria-controls={small.open ? `${id}-body` : undefined} aria-disabled={disabled} onClick={onRow}>
        <span>
          <b>{title}</b>
          <small>{time}</small>
        </span>
        <Chev up={small.open} />
      </button>
      {small.open && (
        <div id={`${id}-body`} className="bs-body">
          <p className="en-p">{w[`battery.small.${part}.${number}.text`]}</p>
          <p className="en-p2">{w["battery.small.free"]}</p>
        </div>
      )}
      {(showNotNow || small.open) && (
        <div className="bs-verbs">
          {small.open ? (
            <button type="button" className="en-textbtn" aria-disabled={disabled} aria-describedby={`${id}-row`} onClick={other}>
              {w["battery.small.other"]}
            </button>
          ) : (
            verb("notNow", w["battery.small.notNow"], `${id}-row`)
          )}
        </div>
      )}
      {failure}
    </div>
  );
}
