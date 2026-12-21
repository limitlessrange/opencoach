import { useCallback, useRef, useState } from "react";
import { markExerciseDone, undoExerciseDone, type PartSuggestions } from "@/lib/api";

/** What the user asked for an exercise (`want`: done or not) and whether that write failed. */
export type DoneMark = { want: boolean; failed: boolean };

/** Gedaan as shown: the user's wish while it stands; after a failed write, what the server last said. */
export const shownDone = (mark: DoneMark | undefined, server: boolean) => (mark && !mark.failed ? mark.want : server);

/**
 * Gedaan for exercises of one part (ADR 0016 section 4, D2/D3): one toggle, a tap IS the save. The mark shows at once
 * and the PUT (done) or DELETE (not done) follows; a failure shows the server state again and `failed` says
 * "Niet opgeslagen · Opnieuw" ([retry] repeats the wish). Tapping a done mark takes it back: a mis-tap would otherwise
 * leave a STRETCHING journal entry that feeds the effect cards. Same rule as the app's `BodyCoachStore.toggle`.
 * `onSaved` gets the body of each successful write, newest request only.
 */
export function useExerciseDone(part: string, onSaved?: (body: PartSuggestions) => void) {
  const [marks, setMarks] = useState<Record<string, DoneMark>>({});
  const started = useRef(0);
  const applied = useRef(0);
  const latest = useRef<Record<string, number>>({});

  const set = useCallback(
    async (id: string, want: boolean) => {
      const seq = ++started.current;
      latest.current[id] = seq;
      setMarks((m) => ({ ...m, [id]: { want, failed: false } }));
      try {
        const body = want ? await markExerciseDone(id, part) : await undoExerciseDone(id, part);
        if (seq > applied.current) {
          applied.current = seq;
          onSaved?.(body);
        }
      } catch {
        if (latest.current[id] === seq) setMarks((m) => ({ ...m, [id]: { want, failed: true } }));
      }
    },
    [part, onSaved],
  );
  const retry = useCallback((id: string) => {
    const m = marks[id];
    if (m) void set(id, m.want);
  }, [marks, set]);
  return { marks, set, retry };
}
