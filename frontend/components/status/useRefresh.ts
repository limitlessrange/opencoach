"use client";

import { useCallback, useEffect, useRef, useState, useSyncExternalStore } from "react";
import { rememberSyncFailure, resetSyncFailure, subscribeSyncFailure, syncFailure } from "@/lib/syncFailure";
import { refreshOnce, type RefreshOutcome } from "@/lib/syncRun";

/**
 * The refresh of one control (ADR 0048 R29/R30): `start` posts the sync, follows its run, re-reads the page once and says what
 * happened. `outcome` is the run of THIS mount (null before and while it runs); `failed` is the remembered failure of the visit,
 * shown while the sync time the page knows is the one it failed with (the next start and a newer time clear it), on every page
 * that draws a refresh control. Unmounting ends the following: nothing is claimed about a run that ended meanwhile.
 * `started`: what the POST answered, while the run is followed; `reason`: the server's words when the answer was DISABLED.
 */
export function useRefresh(lastSyncedAt: string | null, onSynced: () => Promise<boolean>) {
  const [busy, setBusy] = useState(false);
  const [outcome, setOutcome] = useState<RefreshOutcome | null>(null);
  const [started, setStarted] = useState<"STARTED" | "ALREADY_RUNNING" | null>(null);
  const [reason, setReason] = useState<string | null>(null);
  const remembered = useSyncExternalStore(subscribeSyncFailure, syncFailure, () => null);
  const alive = useRef(true);
  const running = useRef(false);
  const latest = useRef({ lastSyncedAt, onSynced });
  useEffect(() => {
    latest.current = { lastSyncedAt, onSynced };
  });
  useEffect(() => {
    alive.current = true;
    return () => {
      alive.current = false;
    };
  }, []);

  const start = useCallback(async () => {
    if (running.current) return; // a ref: two clicks in one frame (before the next render) POST once
    running.current = true;
    setBusy(true);
    setOutcome(null);
    setStarted(null);
    setReason(null);
    resetSyncFailure();
    const done = await refreshOnce(
      () => alive.current,
      (r) => setStarted(r),
    );
    if (done === null) {
      running.current = false;
      return; // unmounted while it ran
    }
    // stored with the sync time known now, before the re-read: a newer time that the re-read brings clears it
    if (done.outcome === "FAILED") rememberSyncFailure(latest.current.lastSyncedAt);
    await latest.current.onSynced().catch(() => false);
    running.current = false;
    if (!alive.current) return;
    setBusy(false);
    setStarted(null);
    setReason(done.reason);
    setOutcome(done.outcome);
  }, []);

  return { busy, outcome, started, reason, failed: remembered !== null && remembered.at === lastSyncedAt, start };
}
