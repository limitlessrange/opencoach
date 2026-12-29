"use client";

import { useLayoutEffect, useRef, useState } from "react";
import { useT } from "@/components/i18n/LangProvider";
import { useN } from "@/components/notify/useN";
import { useW } from "@/components/week/useW";
import { FeelChoices } from "@/components/workouts/FeelChoices";
import { ApiError, putFeel, type FeelValue } from "@/lib/api";
import type { NoteAnswer } from "./useCoachNote";
import "./coach-note.css";

/** "Wijzig" comes where an answer was, and the other way round: for this long the new one takes no tap, so a double tap does one thing. */
export const SWAP_REST_MS = 400;

/**
 * ADR 0027 N8: the two answers under a note that asks how a workout went. One tap saves the label only (a stored note stays,
 * ADR 0031 A3.4); then "Opgeslagen: …" with "Wijzig" takes the buttons' place, at least as high as they were, and gets the focus the
 * pressed button had. "Wijzig" brings the buttons back. A failed save says so and keeps the buttons; a workout that is gone (404) or
 * closed (409) takes them away. The answer itself is the page's (`useCoachNote`). Give it the activity as its `key`: another workout is
 * another question.
 */
export function NoteFeel({ activityId, answer, onAnswer }: { activityId: number; answer: NoteAnswer | null; onAnswer: (answer: NoteAnswer | null) => void }) {
  const { status: t } = useT();
  const { n } = useN();
  const { w } = useW();
  const [busy, setBusy] = useState<FeelValue | null>(null);
  const [height, setHeight] = useState<number | undefined>(undefined); // of the buttons that were tapped
  const [again, setAgain] = useState<FeelValue | null>(null); // the answer to change: its button gets the focus "Wijzig" had
  const [failed, setFailed] = useState(false);
  const buttons = useRef<HTMLDivElement>(null);
  const line = useRef<HTMLParagraphElement>(null);
  const tapped = useRef(false); // saved by a tap here: the focus moves along (not when the card is only built anew)
  const swapped = useRef(Number.NEGATIVE_INFINITY);
  const resting = () => performance.now() - swapped.current < SWAP_REST_MS;

  // in the same commit as the swap: with a passive effect the page is on screen for a moment with the focus nowhere
  useLayoutEffect(() => {
    if (answer === null || !tapped.current) return;
    tapped.current = false;
    line.current?.focus({ preventScroll: true });
  }, [answer]);

  async function save(feel: FeelValue) {
    if (resting()) return;
    setHeight((buttons.current?.firstElementChild as HTMLElement | null)?.offsetHeight);
    setBusy(feel);
    setAgain(null);
    setFailed(false);
    try {
      const stored = await putFeel(activityId, feel);
      swapped.current = performance.now();
      tapped.current = true;
      onAnswer({ activityId, feel: stored.feel });
    } catch (e) {
      if (e instanceof ApiError && (e.status === 404 || e.status === 409)) onAnswer({ activityId, feel: null });
      else setFailed(true);
    } finally {
      setBusy(null);
    }
  }

  function change(feel: FeelValue) {
    if (resting()) return;
    swapped.current = performance.now();
    setAgain(feel);
    onAnswer(null);
  }

  if (answer !== null) {
    const { feel } = answer;
    if (feel === null) return null;
    return (
      <div className="cn-saved" style={{ minHeight: height }}>
        <p ref={line} tabIndex={-1}>
          {n("feel.saved", { feel: n(`feel.${feel}`) })}
        </p>
        <button type="button" className="wk-textbtn" onClick={() => change(feel)}>
          {t.strip.edit}
        </button>
      </div>
    );
  }
  return (
    <div className="cn-feel" role="group" aria-label={n("feel.title")} ref={buttons}>
      <FeelChoices busy={busy ?? false} onChoose={(feel) => void save(feel)} focus={again} />
      {failed && (
        <p role="alert" className="fl-err">
          {w("action.notSaved")}
        </p>
      )}
    </div>
  );
}
