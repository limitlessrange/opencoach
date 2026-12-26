"use client";

import { useRef, useState } from "react";
import { dismissAdvice, markAdviceDone, type Strength, type StrengthAdvice } from "@/lib/api";
import { nb } from "@/lib/food";
import { shortDate } from "@/lib/status";
import { adviceChange, adviceHead, adviceReason, exerciseInSentence, exerciseLabel } from "@/lib/strength";
import { useT } from "@/components/i18n/LangProvider";

type Action = "done" | "dismiss";
/** `hidden`: the tap was taken (row gone at once); `failed`: the write did not land, the row is back with its retry. */
type Mark = { kind: "hidden"; action: Action } | { kind: "failed"; action: Action };

/**
 * ADR 0015 section 6: advice rows with Gedaan (outline) and Negeren (text). Three lines, as in the app: what to do
 * (ink2, names the Garmin workout), the change itself (the read), and why (sets × reps reached, date). A tap IS the save (D2/D3): the row goes at
 * once and the PUT follows; a failure brings the row back with "Niet opgeslagen · Opnieuw" (no toast). `onSaved` gets
 * the GET /api/strength body of each successful write, newest request only.
 */
export function AdviceList({ advice, onSaved }: { advice: StrengthAdvice[]; onSaved?: (s: Strength) => void }) {
  const { strength: t } = useT();
  const [marks, setMarks] = useState<Record<string, Mark>>({});
  const [spoken, setSpoken] = useState("");
  const started = useRef(0);
  const applied = useRef(0);

  async function decide(id: string, action: Action) {
    const seq = ++started.current;
    setSpoken("");
    setMarks((m) => ({ ...m, [id]: { kind: "hidden", action } }));
    try {
      const body = await (action === "done" ? markAdviceDone(id) : dismissAdvice(id));
      if (seq > applied.current) {
        applied.current = seq;
        onSaved?.(body);
      }
    } catch {
      setMarks((m) => ({ ...m, [id]: { kind: "failed", action } }));
      setSpoken(t.advice.notSavedSpoken);
    }
  }

  const shown = advice.filter((a) => marks[a.id]?.kind !== "hidden");
  return (
    <>
      <p className="ui-sr" role="status">
        {spoken}
      </p>
      {shown.length === 0 ? (
        <p className="ui-sub kr-none">{t.advice.none}</p>
      ) : (
        <ul className="kr-advice">
          {shown.map((a) => {
            const mark = marks[a.id];
            const label = exerciseInSentence(exerciseLabel(t, a.category, a.exerciseName));
            return (
              <li key={a.id}>
                <div className="kr-advice-text">
                  <span className="kr-advice-head">{adviceHead(t, a)}</span>
                  <b className="kr-advice-change">{adviceChange(t, a)}</b>
                  <span className="kr-advice-why">
                    {nb(`${adviceReason(t, a)} · ${shortDate(a.sessionDate)}`)}
                  </span>
                  <p className="v4-saved kr-saved" aria-live="polite">
                    {mark?.kind === "failed" && (
                      <>
                        {t.advice.notSaved} ·{" "}
                        <button type="button" className="v4-textbtn" onClick={() => void decide(a.id, mark.action)}>
                          {t.advice.retry}
                        </button>
                      </>
                    )}
                  </p>
                </div>
                <div className="kr-advice-actions">
                  <button type="button" className="kr-done" aria-label={t.advice.doneFor(label)} onClick={() => void decide(a.id, "done")}>
                    {t.advice.done}
                  </button>
                  <button type="button" className="kr-dismiss" aria-label={t.advice.dismissFor(label)} onClick={() => void decide(a.id, "dismiss")}>
                    {t.advice.dismiss}
                  </button>
                </div>
              </li>
            );
          })}
        </ul>
      )}
    </>
  );
}
