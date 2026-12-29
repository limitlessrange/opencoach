"use client";

import Link from "next/link";
import { useEffect, useId, useRef } from "react";
import { useT } from "@/components/i18n/LangProvider";
import { Chevron } from "@/components/ui/Chevron";
import type { Words } from "@/lib/energy";
import { fill } from "@/lib/planWords";
import "./energy.css";
import "./batteries.css";

/**
 * What the visit to today's page holds about the reminder question (ADR 0035 section 11.12): `open` (nothing sent), `busy` (the PUT of answer `a` is
 * on its way; `at` = the time the sub line says, `focus` = focus goes to the verb of `a` once, after "Opnieuw"), `failed` (that PUT did not
 * come back with a 200), `on` (yes was stored and a device is reached: the line that says so, `at` = the `dayCheckAt` of the 200), `done` (nothing
 * to show). It lives in the page, never in the card, which is replaced per date.
 */
export type Remind =
  | { k: "open" }
  | { k: "busy"; a: boolean; at: string; focus?: boolean }
  | { k: "failed"; a: boolean; at: string }
  | { k: "on"; at: string }
  | { k: "done" };

/** Where the line after "Ja, graag" leads (the notification settings). */
export const NOTIFY_HREF = "/settings/meldingen";

/**
 * The question about the evening reminder, the last block of the battery card in every kind of card: after a hairline, plain text and two text
 * verbs. Busy: both verbs are `aria-disabled` (never `disabled`, so focus stays on the tapped one) and ignore taps. After a 200 for yes with a device
 * that is reached the same place says what happens, as a link to Meldingen, and takes focus.
 */
export function BatteryRemind({
  state,
  at,
  onAnswer,
}: {
  state: Remind;
  /** The day's `askReminderAt`, for `open`; `busy` and `failed` carry their own. */
  at: string;
  onAnswer: (answer: boolean, again: boolean) => void;
}) {
  const t = useT();
  const w = t.batteries.words as Words;
  const e = t.energy.words as Words;
  const qid = useId();
  const yes = useRef<HTMLButtonElement>(null);
  const no = useRef<HTMLButtonElement>(null);
  const line = useRef<HTMLAnchorElement>(null);
  const root = useRef<HTMLDivElement>(null);
  const focusVerb = state.k === "busy" && state.focus ? (state.a ? "yes" : "no") : null;
  // "Opnieuw" goes when the PUT is sent again: focus goes to the verb of that answer
  useEffect(() => {
    if (focusVerb === "yes") yes.current?.focus({ preventScroll: true });
    if (focusVerb === "no") no.current?.focus({ preventScroll: true });
  }, [focusVerb]);
  // after "Ja, graag" the line that says what happens takes focus, once, when it comes, but only when focus was on the block (its tapped verb is gone,
  // so focus is on <body>): a person who went on to the check or elsewhere keeps what they have
  const isOn = state.k === "on";
  useEffect(() => {
    if (!isOn) return;
    const a = document.activeElement;
    if (a === null || a === document.body || root.current?.contains(a)) line.current?.focus({ preventScroll: true });
  }, [isOn]);

  if (state.k === "done") return null;
  if (state.k === "on") {
    return (
      <div className="br-ask" ref={root}>
        <p className="en-p" role="status">
          <Link ref={line} className="br-on" href={NOTIFY_HREF}>
            <span>{fill(w["battery.remind.on"], { time: state.at })}</span>
            <Chevron />
          </Link>
        </p>
      </div>
    );
  }
  const busy = state.k === "busy";
  const time = state.k === "open" ? at : state.at;
  return (
    <div className="br-ask" role="group" aria-labelledby={qid}>
      <p className="en-p" id={qid}>
        {w["battery.remind.ask"]}
      </p>
      <p className="en-p2">{fill(w["battery.remind.sub"], { time })}</p>
      <div className="br-verbs">
        <button ref={yes} type="button" className="en-textbtn" aria-disabled={busy ? true : undefined} onClick={() => onAnswer(true, false)}>
          {w["battery.remind.yes"]}
        </button>
        <button ref={no} type="button" className="en-textbtn" aria-disabled={busy ? true : undefined} onClick={() => onAnswer(false, false)}>
          {w["battery.remind.no"]}
        </button>
      </div>
      {state.k === "failed" && (
        <p className="bt-fail" role="alert">
          {e["energy.saveFailed"]}
          <button type="button" className="en-textbtn" onClick={() => onAnswer(state.a, true)}>
            {e["energy.retry"]}
          </button>
        </p>
      )}
    </div>
  );
}
