"use client";

import { useCallback, useEffect, useRef, useState } from "react";
import { getHome, type Home } from "@/lib/api";
import { onRefresh } from "@/lib/refresh";

export type HomeState = { kind: "loading" } | { kind: "error"; error: unknown } | { kind: "ready"; home: Home };

/**
 * One read of /api/home for the pages that show the day's body, check-in and call (Today, check-in, body editor).
 * `patch` shows a write's result at once; `reread` is the quiet re-read after it (the page never goes back to
 * loading). Only the newest read may land. `paused` skips the first read (the legacy "?date=" redirect).
 */
export function useHome(paused = false) {
  const [attempt, setAttempt] = useState(0);
  const [state, setState] = useState<HomeState>({ kind: "loading" });
  const [refreshFailed, setRefreshFailed] = useState(false);
  const reads = useRef(0);

  useEffect(() => {
    if (paused) return;
    const latest = reads;
    const read = ++latest.current;
    getHome().then(
      (home) => {
        if (read === latest.current) setState({ kind: "ready", home });
      },
      (error: unknown) => {
        if (read === latest.current) setState({ kind: "error", error });
      },
    );
    return () => {
      latest.current++;
    };
  }, [attempt, paused]);

  /** A quiet re-read; resolves to whether it landed (or was overtaken by a newer read, which will land). */
  const reread = useCallback((): Promise<boolean> => {
    const read = ++reads.current;
    return getHome().then(
      (home) => {
        if (read !== reads.current) return true;
        setRefreshFailed(false);
        setState({ kind: "ready", home });
        return true;
      },
      () => {
        if (read === reads.current) setRefreshFailed(true);
        return read !== reads.current;
      },
    );
  }, []);

  // ADR 0025: a coach card changed the body, the check-in or the day (`body`, `checkin`, `today`): read /api/home again
  useEffect(() => {
    // ADR 0025 A11: a JOURNAL card re-reads the Dagboek (it reads the home's journal days).
    const offs = ["body", "checkin", "today", "journal"].map((n) => onRefresh(n, () => void reread()));
    return () => offs.forEach((off) => off());
  }, [reread]);

  const patch = useCallback((change: Partial<Home>) => {
    setState((s) => (s.kind === "ready" ? { kind: "ready", home: { ...s.home, ...change } } : s));
  }, []);

  const retry = useCallback(() => {
    setState({ kind: "loading" });
    setAttempt((n) => n + 1);
  }, []);

  return { state, refreshFailed, reread, patch, retry };
}
