"use client";

import { useEffect, useEffectEvent, useRef, useState } from "react";
import { useDayChange } from "@/components/useDayChange";
import { getCoachNote, type FeelValue } from "@/lib/api";
import { localToday } from "@/lib/dates";
import { onRefresh } from "@/lib/refresh";

/** ADR 0027 section 3: WRITING means the server is generating the note; the client reads once more after 6 s. */
export const NOTE_REREAD_MS = 6000;
/** Scrolled further than this (px) = the person is reading; the card is not inserted then (ADR 0027 section 6). */
const TOP_SLACK = 24;

export type NoteTimer = (fn: () => void, ms: number) => () => void;
const defaultTimer: NoteTimer = (fn, ms) => {
  const id = setTimeout(fn, ms);
  return () => clearTimeout(id);
};

const atTop = () => window.scrollY <= TOP_SLACK;

/** What was tapped under the note for one workout (ADR 0027 N8): the stored answer, or null = the server takes none (404, 409). */
export type NoteAnswer = { activityId: number; feel: FeelValue | null };
/** The note as the server sent it; `feelAsk` is the workout it asks about (N8), null when it asks nothing. */
type ReadNote = { text: string; writtenAt: string | null; feelAsk: number | null };
/**
 * The note on show with the answer given under it. The page keeps the answer, not the card: the card is built anew when the window crosses
 * the wide layout (a tablet is turned), and must not ask again then.
 */
export type ShownNote = ReadNote & { answer: NoteAnswer | null; onAnswer: (answer: NoteAnswer | null) => void };

/**
 * The coach note on Vandaag (ADR 0028 section 3, ADR 0027): the note when the server says READY, else null
 * (NONE, a failure, an unknown status: no card and no message). WRITING reads once more after 6 s, never a third time.
 * Re-reads on a visible tab and on the `note` refresh token. An answer is applied only while the page is at the top
 * (Vandaag never jumps while the person reads); when scrolled, the newest one is kept and shown once the page is back at the
 * top, without another read (#345; not on a later day). Only the newest read may land; one that began after the answer and still asks means that the answer was taken back elsewhere: ask again.
 * A page left open over midnight reads once for the new day (ADR 0048 R27), so at the top of the page the evening note does not
 * stand in the morning; a hidden one reads when it shows again, as always.
 * `timer` is injectable for tests.
 */
export function useCoachNote(timer: NoteTimer = defaultTimer): ShownNote | null {
  const [note, setNote] = useState<ReadNote | null>(null);
  const [answered, setAnswered] = useState<NoteAnswer | null>(null);
  const changes = useRef(0);
  const readNewDay = useRef<() => void>(() => undefined);
  const startTimer = useEffectEvent((fn: () => void, ms: number) => timer(fn, ms));

  useEffect(() => {
    let reads = 0;
    let day = "";
    let cancel: (() => void) | null = null;
    /** The newest answer that landed while the page was scrolled, and the day it was read on. */
    let held: { day: string; show: () => void } | null = null;
    const read = (isRetry: boolean) => {
      const readOn = (day = localToday());
      cancel?.();
      cancel = null;
      const mine = ++reads;
      const before = changes.current;
      getCoachNote().then(
        (answer) => {
          if (mine !== reads) return;
          if (answer.status === "WRITING") {
            // one re-read only: a retry that is still WRITING ends the chain (the next trigger starts a new one)
            if (!isRetry) cancel = startTimer(() => read(true), NOTE_REREAD_MS);
            return;
          }
          const show = () => {
            if (before === changes.current) setAnswered((a) => (a?.feel ? null : a));
            setNote(answer.status === "READY" ? { text: answer.text, writtenAt: answer.writtenAt ?? null, feelAsk: answer.feelAsk?.activityId ?? null } : null);
          };
          held = atTop() ? null : { day: readOn, show };
          if (!held) show();
        },
        () => undefined, // failures are silent: no card, no banner
      );
    };
    read(false);
    const onVisible = () => {
      if (document.visibilityState === "visible") read(false);
    };
    document.addEventListener("visibilitychange", onVisible);
    const onScroll = () => {
      if (!held || !atTop()) return;
      const { day: readOn, show } = held;
      held = null;
      if (readOn === localToday()) show(); // yesterday's evening note is no news this morning
    };
    window.addEventListener("scroll", onScroll, { passive: true });
    const off = onRefresh("note", () => read(false));
    // the tab that shows again on a new day has just read above: not a second time
    readNewDay.current = () => {
      if (day !== localToday()) read(false);
    };
    return () => {
      document.removeEventListener("visibilitychange", onVisible);
      window.removeEventListener("scroll", onScroll);
      off();
      cancel?.();
      reads++; // a late answer after unmount is dropped
    };
  }, []);
  // after the effect above, so that its own reader of a visible tab goes first
  useDayChange(() => readNewDay.current());

  const onAnswer = (answer: NoteAnswer | null) => {
    changes.current++;
    setAnswered(answer);
  };
  return note && { ...note, answer: answered?.activityId === note.feelAsk ? answered : null, onAnswer };
}
