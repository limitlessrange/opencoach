"use client";

import { useEffect, useEffectEvent, useState } from "react";
import { getCoachNote } from "@/lib/api";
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

/**
 * The coach note on Vandaag (ADR 0028 section 3, ADR 0027): `text` is the note when the server says READY, else null
 * (NONE, a failure, an unknown status: no card and no message). WRITING reads once more after 6 s, never a third time.
 * Re-reads on a visible tab and on the `note` refresh token. An answer is applied only while the page is at the top
 * (Vandaag never jumps while the person reads); when scrolled, it appears on the next read at the top. Only the newest
 * read may land. `timer` is injectable for tests.
 */
export function useCoachNote(timer: NoteTimer = defaultTimer): { text: string; writtenAt: string | null } | null {
  const [text, setText] = useState<{ text: string; writtenAt: string | null } | null>(null);
  const startTimer = useEffectEvent((fn: () => void, ms: number) => timer(fn, ms));

  useEffect(() => {
    let reads = 0;
    let cancel: (() => void) | null = null;
    const read = (isRetry: boolean) => {
      cancel?.();
      cancel = null;
      const mine = ++reads;
      getCoachNote().then(
        (note) => {
          if (mine !== reads) return;
          if (note.status === "WRITING") {
            // one re-read only: a retry that is still WRITING ends the chain (the next trigger starts a new one)
            if (!isRetry) cancel = startTimer(() => read(true), NOTE_REREAD_MS);
            return;
          }
          if (!atTop()) return;
          setText(note.status === "READY" ? { text: note.text, writtenAt: note.writtenAt ?? null } : null);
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

  return text;
}
