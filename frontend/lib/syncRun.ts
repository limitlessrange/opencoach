// ADR 0048 R29: what the refresh says happened (the failure that is remembered for the visit is lib/syncFailure.ts, R30).
import { getSyncStatus, triggerSync, type SyncStatus } from "@/lib/api";

/** The beat of the status read, and how long a run is followed before the control gives up without a claim (R29). */
export const BEAT_MS = 3000;
export const LIMIT_MS = 60_000;

/** What the person is told: the run ended well (SUCCEEDED or PARTIAL), it failed (FAILED or no start), or nothing can be claimed. */
export type RefreshOutcome = "DONE" | "FAILED" | "UNKNOWN";

/** The id of the run that had ended when the mark was taken; null = none had; undefined = the read failed (the first good beat is the mark). */
type Mark = string | null | undefined;

const endedId = (s: SyncStatus): string | null => (!s.running && s.lastRun && s.lastRun.finishedAt !== null ? String(s.lastRun.id) : null);

/** The outcome of OUR run: over (`running` false, a `lastRun` that ended) and not the one that had ended before the tap. Null = not over. */
function outcomeOf(s: SyncStatus, before: string | null): "DONE" | "FAILED" | null {
  const id = endedId(s);
  if (id === null || id === before) return null;
  const status = s.lastRun?.status;
  if (status === "SUCCEEDED" || status === "PARTIAL") return "DONE";
  if (status === "FAILED") return "FAILED";
  return null; // any other word: no claim, as "not over"
}

/** Waits for `ms`; resolves false when `alive` went false meanwhile (the control is gone). */
const nap = (ms: number, alive: () => boolean) =>
  new Promise<boolean>((resolve) => {
    setTimeout(() => resolve(alive()), ms);
  });

/**
 * One refresh: the mark first (the last run that had ended, read BEFORE the POST), the POST, then the status every 3 s
 * until our own run is over, at most 60 s (the caller then re-reads its page once). DISABLED and a failed POST are failures; STARTED and
 * ALREADY_RUNNING are followed the same way. A failed status read is tried again at the next beat. When `alive` turns false
 * (the control unmounted) it stops and answers null: nothing is claimed about a run that ended while nobody watched.
 */
export async function refreshOnce(
  alive: () => boolean,
  onStart?: (result: "STARTED" | "ALREADY_RUNNING") => void,
): Promise<{ outcome: RefreshOutcome; reason: string | null } | null> {
  let reason: string | null = null;
  let before: Mark;
  try {
    before = endedId(await getSyncStatus());
  } catch {
    before = undefined;
  }
  if (!alive()) return null;
  let outcome: RefreshOutcome = "UNKNOWN";
  try {
    const r = await triggerSync();
    if (!alive()) return null;
    if (r.result === "DISABLED") {
      outcome = "FAILED";
      reason = r.reason;
    } else {
      onStart?.(r.result);
      const startedAt = Date.now();
      let firstRead = true;
      while (Date.now() - startedAt < LIMIT_MS) {
        if (!(await nap(BEAT_MS, alive))) return null;
        let s: SyncStatus;
        try {
          s = await getSyncStatus();
        } catch {
          continue;
        }
        if (!alive()) return null;
        if (before === undefined) {
          before = endedId(s); // no mark before the POST: this beat is the mark, and what it shows is not ours to claim
          continue;
        }
        // 409 ALREADY_RUNNING and the first read after it says: not running, and the same last run as before the tap. The person's
        // own run is not going (`running` is per person), so someone else's run holds the server: nothing to follow, no claim (R29).
        if (r.result === "ALREADY_RUNNING" && firstRead && !s.running && endedId(s) === before) break;
        firstRead = false;
        const o = outcomeOf(s, before);
        if (o !== null) {
          outcome = o;
          break;
        }
      }
    }
  } catch {
    if (!alive()) return null;
    outcome = "FAILED";
  }
  return { outcome, reason };
}
