"use client";

import { useN } from "@/components/notify/useN";
import type { FeelValue } from "@/lib/api";
import "./feel.css";

export const FEEL_CHOICES: FeelValue[] = ["GOOD", "HARD"];

/**
 * The two answers to "Hoe ging het?", equal buttons, on the workout page (D79) and under the coach's note (ADR 0027 N8). While one is being
 * saved (`busy`) both are aria-disabled, not disabled: the pressed button keeps the focus, also when the save fails. `focus`: the answer
 * that gets the focus when the buttons come back.
 */
export function FeelChoices({ busy, onChoose, focus = null }: { busy: boolean | FeelValue; onChoose: (feel: FeelValue) => void; focus?: FeelValue | null }) {
  const { n } = useN();
  const off = busy !== false;
  return (
    <div className="fl-asks">
      {FEEL_CHOICES.map((c) => (
        <button key={c} type="button" className="ui-btn2" autoFocus={focus === c} aria-disabled={off || undefined} aria-busy={busy === c} onClick={() => !off && onChoose(c)}>
          {n(`feel.${c}`)}
        </button>
      ))}
    </div>
  );
}
