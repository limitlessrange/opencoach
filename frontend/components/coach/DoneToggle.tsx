"use client";

import { useT } from "@/components/i18n/LangProvider";
import { shownDone, type DoneMark } from "./useExerciseDone";

/**
 * Gedaan as one toggle (`aria-pressed`): an `edge` outline, never ink-filled (D6); done = `band` fill + ✓, the same
 * object in both states so nothing jumps under the finger. A failed write says "Niet opgeslagen · Opnieuw" under it.
 */
export function DoneToggle({ name, mark, server, onSet, onRetry }: { name: string; mark: DoneMark | undefined; server: boolean; onSet: (want: boolean) => void; onRetry: () => void }) {
  const { coach: t } = useT();
  const done = shownDone(mark, server);
  return (
    <>
      <button type="button" className="wh-done" aria-pressed={done} aria-label={t.row.doneFor(name)} onClick={() => onSet(!done)}>
        <svg className="wh-check" viewBox="0 0 12 12" aria-hidden="true" focusable="false">
          <path d="M2 6.5 5 9.5 10 2.5" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" />
        </svg>
        {t.row.done}
      </button>
      {mark?.failed && (
        <p className="v4-saved wh-saved" aria-live="polite">
          {t.row.notSaved} ·{" "}
          <button type="button" className="v4-textbtn" onClick={onRetry}>
            {t.row.retry}
          </button>
        </p>
      )}
    </>
  );
}
