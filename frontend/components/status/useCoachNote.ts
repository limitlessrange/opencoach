"use client";

import { useEffect, useEffectEvent, useRef, useState } from "react";
import { getCoachNote, type FeelValue } from "@/lib/api";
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
 * (Vandaag never jumps while the person reads); when scrolled, it appears on the next read at the top. Only the newest
 * read may land; one that began after the answer and still asks means that the answer was taken back elsewhere: ask again.
 * `timer` is injectable for tests.
 */
export function useCoachNote(timer: NoteTimer = defaultTimer): ShownNote | null {
  const [note, setNote] = useState<ReadNote | null>(null);
  const [answered, setAnswered] = useState<NoteAnswer | null>(null);
  const changes = useRef(0);
  const startTimer = useEffectEvent((fn: () => void, ms: number) => timer(fn, ms));

  useEffect(() => {
    let reads = 0;
    let cancel: (() => void) | null = null;
    const read = (isRetry: boolean) => {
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
          if (!atTop()) return;
          if (before === changes.current) setAnswered((a) => (a?.feel ? null : a));
          setNote(answer.status === "READY" ? { text: answer.text, writtenAt: answer.writtenAt ?? null, feelAsk: answer.feelAsk?.activityId ?? null } : null);
        },
        () => undefined, // failures are silent: no card, no banner
      );
    };
    read(false);
    const onVisible = () => {
      if (document.visibilityState === "visible") read(false);
    };
    document.addEventListener("visibilitychange", onVisible);
    const off = onRefresh("note", () => read(false));
    return () => {
      document.removeEventListener("visibilitychange", onVisible);
      off();
      cancel?.();
      reads++; // a late answer after unmount is dropped
    };
  }, []);

  const onAnswer = (answer: NoteAnswer | null) => {
    changes.current++;
    setAnswered(answer);
  };
  return note && { ...note, answer: answered?.activityId === note.feelAsk ? answered : null, onAnswer };
}
