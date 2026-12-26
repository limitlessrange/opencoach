"use client";

import { createContext, useContext, useEffect, useRef, useState } from "react";
import { useT } from "@/components/i18n/LangProvider";
import Link from "next/link";
import { getConnection, getSyncStatus, triggerSync, type ConnectionState, type GarminMode, type SyncStatus } from "@/lib/api";
import { nb } from "@/lib/food";
import { neverFetched, stripState, type Strip } from "@/lib/onboarding";
import "./strip.css";

/** The existing sync-status read, polled while the first sync runs (no new endpoint, no second poll rhythm: 5 s). */
export const STRIP_POLL_MS = 5000;
/** E61: a failed read is tried again after 10 s, then 30 s, then not until the next load or foreground. */
export const STRIP_BACKOFF_MS: readonly number[] = [10_000, 30_000];

/** E63: inside the flow's preview the sync status is pushed in by the flow: no read, no poll of its own. */
export const PreviewSyncContext = createContext<{ status: SyncStatus | null } | null>(null);

// E61: "Alles binnen" is remembered for the page session, across Vandaag mounts (memory only).
let sessionSawDone = false;
/** Tests: a new page session. */
export const resetFirstSyncSession = (): void => {
  sessionSawDone = false;
};

/**
 * GET /api/sync/status once, then again every 5 s while the first sync is running (`backfill.active`). `sawDone` is true
 * for the rest of this session once `active` turned false with `complete` true (Vandaag's "Alles binnen"). A failed read
 * keeps what is shown and backs off (10 s, 30 s, then stops). `onProgress` runs (and is awaited) when `daysWithData`
 * changed or `active` turned false, before the new status is applied, so Vandaag's own read lands with it (E61).
 */
export function useFirstSync(
  enabled: boolean,
  onProgress?: () => Promise<unknown> | void,
): { status: SyncStatus | null; sawDone: boolean; reread: () => Promise<void> } {
  const pushed = useContext(PreviewSyncContext);
  const [status, setStatus] = useState<SyncStatus | null>(null);
  const [sawDone, setSawDone] = useState(sessionSawDone);
  const wasActive = useRef(false);
  const wasRunning = useRef(false);
  /** R22: beats still owed after the strip's button started a run that the status does not show yet. */
  const armed = useRef(0);
  const lastDays = useRef<number | null>(null);
  const failures = useRef(0);
  const live = useRef(true);
  const timer = useRef<ReturnType<typeof setTimeout> | null>(null);
  const run = useRef<() => Promise<void>>(() => Promise.resolve());
  const progress = useRef(onProgress);
  useEffect(() => {
    progress.current = onProgress;
  }, [onProgress]);

  useEffect(() => {
    live.current = true;
    if (!enabled || pushed) return;
    const read = async () => {
      if (timer.current) clearTimeout(timer.current);
      let s: SyncStatus | null = null;
      try {
        s = await getSyncStatus();
      } catch {
        // keep what is shown
      }
      if (!live.current) return;
      if (s) {
        failures.current = 0;
        const b = s.backfill;
        // R22: a run the person started with the strip's button ends too (the first sync need not be active): Vandaag reads again
        const runEnded = wasRunning.current && !s.running;
        const changed = runEnded || (lastDays.current !== null && b != null && (b.daysWithData !== lastDays.current || (wasActive.current && !b.active)));
        if (changed) {
          try {
            await progress.current?.();
          } catch {
            // Vandaag keeps what it shows
          }
          if (!live.current) return;
        }
        lastDays.current = b ? b.daysWithData : null;
        setStatus(s);
        if (wasActive.current && b && !b.active && b.complete) {
          sessionSawDone = true;
          setSawDone(true);
        }
        wasActive.current = !!b?.active;
        wasRunning.current = s.running;
        // R22: polling also follows a run that is going (the strip's button started one), and waits a few beats for it to show
        if (b?.active || s.running) {
          armed.current = 0;
          timer.current = setTimeout(() => void read(), STRIP_POLL_MS);
        } else if (armed.current > 0) {
          armed.current -= 1;
          timer.current = setTimeout(() => void read(), STRIP_POLL_MS);
        }
      } else {
        const wait = STRIP_BACKOFF_MS[failures.current];
        failures.current += 1;
        if (wait !== undefined) timer.current = setTimeout(() => void read(), wait);
      }
    };
    run.current = read;
    void read();
    return () => {
      live.current = false;
      if (timer.current) clearTimeout(timer.current);
    };
  }, [enabled, pushed]);

  if (pushed) return { status: pushed.status, sawDone: false, reread: () => Promise.resolve() };
  return {
    status,
    sawDone,
    reread: () => {
      armed.current = 3;
      return run.current();
    },
  };
}

/**
 * D94 the week strip: ticks that fill from the right (the backfill is newest first), the line and the sub line. Flat, no
 * box, no percentage, no spinner. One element for assistive tech (line + sub line; the ticks are hidden); announced politely
 * only at `strip.sub.known` and `strip.done` through a separate status node. `strip.failed` and `strip.noKey` carry one
 * Plain button each (retry / connect).
 */
export function WeekStrip({
  mode,
  where,
  status,
  sawDone = false,
  lastSyncedAt,
  onConnect,
  onRetried,
}: {
  mode: GarminMode;
  where: "flow" | "today";
  status: SyncStatus | null;
  sawDone?: boolean;
  /** Vandaag (R22): `Status.lastSyncedAt`; null with the first sync not active draws the strip. Absent in the flow. */
  lastSyncedAt?: string | null;
  onConnect?: () => void;
  onRetried?: () => void;
}) {
  const { onboarding, settings, status: st } = useT();
  const o = onboarding.words;
  const [retryNote, setRetryNote] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const never = where === "today" ? neverFetched({ mode, lastSyncedAt, status }) : null;
  const strip: Strip | null = stripState(o, { mode, backfill: status?.backfill, running: status?.running ?? false, lastRun: status?.lastRun ?? null, where, never });
  // O5 V4 / E62: a failed run is explained by the key state (the existing connection read), never by the backend's error text
  const failed = strip?.kind === "failed";
  const [keyState, setKeyState] = useState<ConnectionState | null | undefined>(undefined); // undefined = not read yet, null = the read failed (R3 NIT 3)
  useEffect(() => {
    if (!failed) return;
    let live = true;
    getConnection().then(
      (c) => live && setKeyState(c.state),
      () => live && setKeyState(null),
    );
    return () => {
      live = false;
    };
  }, [failed]);
  if (!strip) return null;
  const keyBad = failed && (keyState === "INVALID" || keyState === "EXPIRED");
  if (failed) {
    strip.line = keyBad || keyState === undefined ? o["strip.failed"] : st.fetch.failed;
    strip.sub = keyState === "INVALID" ? settings.connection.invalidKey : keyState === "EXPIRED" ? settings.connection.expiredKey : null;
  }
  // Vandaag: while the first sync is active, or (done) only in the session that saw it finish
  if (where === "today" && mode === "CONNECTED" && !(status?.backfill?.active || never || (sawDone && strip.kind === "done"))) return null;

  async function retry() {
    setBusy(true);
    setRetryNote(null);
    try {
      const r = await triggerSync();
      if (r.result === "DISABLED") setRetryNote(settings.connection.syncDisabled(r.reason));
      onRetried?.();
    } catch (e) {
      setRetryNote(e instanceof Error ? e.message : settings.somethingWrong);
    } finally {
      setBusy(false);
    }
  }

  // E62: the live region holds the state sentence only (known: the sub; done: the line and its sub), never a count that
  // grows; it is written when the state changes and the same text is not written again.
  const announced = !strip.announce ? "" : strip.kind === "progress" ? (strip.sub ?? "") : [strip.line, strip.sub].filter(Boolean).join(" ");
  return (
    <div className="ob-strip" data-kind={strip.kind} data-where={where}>
      {strip.ticks > 0 && (
        <div className="ob-ticks" aria-hidden="true">
          {Array.from({ length: strip.ticks }, (_, i) => (
            <i key={i} data-on={i >= strip.ticks - strip.filled || undefined} />
          ))}
        </div>
      )}
      <p className="ob-strip-line">{nb(strip.line)}</p>
      {strip.sub && <p className="ob-strip-sub">{strip.sub}</p>}
      {keyBad &&
        (onConnect ? (
          <button type="button" className="wk-textbtn ob-plain" onClick={onConnect}>
            {o["strip.connect"]}
          </button>
        ) : (
          <Link className="wk-textbtn ob-plain" href="/settings#garmin">
            {o["strip.connect"]}
          </Link>
        ))}
      {failed && !keyBad && keyState !== undefined && (
        <button type="button" className="wk-textbtn ob-plain" disabled={busy} onClick={() => void retry()}>
          {busy ? st.fetch.busy : o["strip.retry"]}
        </button>
      )}
      {strip.kind === "waiting" && (
        <button type="button" className="wk-textbtn ob-plain" disabled={busy || !!status?.running} onClick={() => void retry()}>
          {busy || status?.running ? st.fetch.busy : o["strip.retry"]}
        </button>
      )}
      {strip.kind === "noKey" && onConnect && (
        <button type="button" className="wk-textbtn ob-plain" onClick={onConnect}>
          {o["strip.connect"]}
        </button>
      )}
      {retryNote && (
        <p className="ob-strip-sub" role="alert">
          {retryNote}
        </p>
      )}
      <p className="ui-sr" role="status">
        {announced}
      </p>
    </div>
  );
}
