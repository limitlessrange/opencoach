"use client";

import { useCallback, useEffect, useRef, useState } from "react";
import { putFoodDayStatement, type TargetHistory } from "@/lib/api";
import { lastDate, logLine, saysSent } from "@/lib/burned";

export type LogSends = "complete" | "incomplete";
export type LogPhase = "SAVING" | "READING" | "SAVE_FAILED" | "READ_FAILED";
/** Design 8 rule 1: the one `saving` of the section; none = IDLE. */
export interface Saving {
  date: string;
  sends: LogSends;
  phase: LogPhase;
  /** READ_FAILED only: the answer on screen when the read failed; any other answer that lands ends the failure. */
  at?: TargetHistory | null;
}

export interface DayLog {
  saving: Saving | null;
  /** SAVING or READING: every button of the section is busy (aria-disabled), a tap does nothing. */
  busy: boolean;
  /** The button of a day: confirm / missing / "Opnieuw" (a failed save sends the same PUT again, a failed read only reads). */
  press: (date: string, sends: LogSends) => void;
  /** A day is closed (or ‹ › closes all: no date): a failure is gone; a running save goes on. */
  clearFailure: (date?: string) => void;
}

/**
 * The saving state of "Is this day complete?" (design D98 section 8). It lives in the page, not in the section, so it survives
 * closing the day and changing the week, and goes with the page. `reread` is the history's read after a stored answer: it
 * starts even while another read runs and reports landed or failed. `dropped` (the mode became "no Garmin") drops the state;
 * an answer that comes back after that changes nothing.
 */
export function useDayLog(reread: () => Promise<boolean>, history: TargetHistory | null, dropped: boolean): DayLog {
  const [saving, setSaving] = useState<Saving | null>(null);
  const now = useRef<Saving | null>(null);
  const alive = useRef(true);
  // a new epoch (the state was dropped) makes every answer still on its way change nothing
  const epoch = useRef(0);

  const put = useCallback((next: Saving | null) => {
    now.current = next;
    setSaving(next);
  }, []);

  useEffect(() => {
    alive.current = true;
    return () => {
      alive.current = false;
    };
  }, []);

  // The mode became "no Garmin": the state ends for good (when the mode is back it is IDLE) and every answer still on its way
  // changes nothing.
  const [wasDropped, setWasDropped] = useState(dropped);
  if (dropped !== wasDropped) {
    setWasDropped(dropped);
    if (dropped) setSaving(null);
  }
  useEffect(() => {
    if (!dropped) return;
    epoch.current += 1;
    now.current = null;
  }, [dropped]);
  const historyNow = useRef<TargetHistory | null>(history);
  useEffect(() => {
    historyNow.current = history;
  });
  // what the render derived (a failure that ended) reaches the ref the handlers read
  useEffect(() => {
    now.current = saving;
  }, [saving]);

  const readAgain = useCallback(
    async (date: string, sends: LogSends, mine: number) => {
      put({ date, sends, phase: "READING" });
      const landed = await reread();
      if (!alive.current || mine !== epoch.current) return;
      put(landed ? null : { date, sends, phase: "READ_FAILED", at: historyNow.current });
    },
    [put, reread],
  );

  const press = useCallback(
    (date: string, sends: LogSends) => {
      const cur = now.current;
      if (cur !== null && (cur.phase === "SAVING" || cur.phase === "READING")) return;
      const mine = epoch.current;
      if (cur !== null && cur.phase === "READ_FAILED" && cur.date === date) {
        void readAgain(date, cur.sends, mine);
        return;
      }
      put({ date, sends, phase: "SAVING" });
      putFoodDayStatement(date, sends === "complete" ? { complete: true } : { incomplete: true }).then(
        () => {
          if (!alive.current || mine !== epoch.current) return;
          void readAgain(date, sends, mine);
        },
        () => {
          if (!alive.current || mine !== epoch.current) return;
          put({ date, sends, phase: "SAVE_FAILED" });
        },
      );
    },
    [put, readAgain],
  );

  const clearFailure = useCallback(
    (date?: string) => {
      const cur = now.current;
      if (cur === null || (cur.phase !== "SAVE_FAILED" && cur.phase !== "READ_FAILED")) return;
      if (date !== undefined && cur.date !== date) return;
      put(null);
    },
    [put],
  );

  // A failure ends when the answer already says what was sent, or the day has no line any more (it is today, or food was deleted).
  const day = saving === null || history === null ? undefined : history.days.find((d) => d.date === saving.date);
  // READ_FAILED ends when any read lands (a return on a later day, a pull, another page): the numbers are fresh now.
  if (saving !== null && saving.phase === "READ_FAILED" && saving.at !== undefined && saving.at !== history) setSaving(null);
  if (saving !== null && history !== null && (saving.phase === "SAVE_FAILED" || saving.phase === "READ_FAILED")) {
    if (day === undefined || logLine(day, day.date === lastDate(history)) === null || (saving.phase === "SAVE_FAILED" && saysSent(day, saving.sends))) setSaving(null);
  }

  const shown = dropped ? null : saving;
  return { saving: shown, busy: shown !== null && (shown.phase === "SAVING" || shown.phase === "READING"), press, clearFailure };
}
