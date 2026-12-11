"use client";

import { useRef, useState } from "react";
import { ApiError, PIN_LIMIT, pinExercise, unpinExercise, type StrengthExercise } from "@/lib/api";
import { useT } from "@/components/i18n/LangProvider";
import { Toggle } from "@/components/notify/Toggle";
import "@/components/notify/notify.css";

/**
 * ADR 0015 K17 / D86 (B19): "Vastzetten bovenaan Kracht" as a switch row. A tap IS the save (D2): the switch moves at once and
 * the PUT/DELETE follows; a failure puts it back with "Niet opgeslagen · Opnieuw" (the advice rows' words); a 409 PIN_LIMIT
 * puts it back and says `pin.limit` under the row. `onChanged` gets the exercise each write answers.
 */
export function PinRow({ exerciseKey, pinned: initial, onChanged }: { exerciseKey: string; pinned: boolean; onChanged?: (e: StrengthExercise) => void }) {
  const { strength: t } = useT();
  const [pinned, setPinned] = useState(initial === true);
  const [problem, setProblem] = useState<{ kind: "limit" } | { kind: "failed"; wanted: boolean } | null>(null);

  const latest = useRef(0);

  async function save(next: boolean) {
    const mine = ++latest.current; // last tap wins: an answer to an earlier tap that arrives late changes nothing
    setPinned(next);
    setProblem(null);
    try {
      const saved = await (next ? pinExercise(exerciseKey) : unpinExercise(exerciseKey));
      if (mine !== latest.current) return;
      setPinned(typeof saved.pinned === "boolean" ? saved.pinned : next);
      onChanged?.(saved);
    } catch (e) {
      if (mine !== latest.current) return;
      setPinned(!next);
      setProblem(e instanceof ApiError && e.code === PIN_LIMIT ? { kind: "limit" } : { kind: "failed", wanted: next });
    }
  }

  return (
    <div className="kr-pin">
      <Toggle label={t.pin.toggle} checked={pinned} onChange={(next) => void save(next)} />
      <p className="v4-saved kr-pin-note" role="status">
        {problem?.kind === "limit" && t.pin.limit}
        {problem?.kind === "failed" && (
          <>
            {t.advice.notSaved} ·{" "}
            <button type="button" className="v4-textbtn" onClick={() => void save(problem.wanted)}>
              {t.advice.retry}
            </button>
          </>
        )}
      </p>
    </div>
  );
}
