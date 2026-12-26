"use client";

import { useCallback, useEffect, useRef, useState } from "react";
import { getGarminMode, getHome, getStatus, type GarminMode, type Home, type Status } from "@/lib/api";
import { lastFunctionsView } from "@/lib/functions";
import { readStarted } from "@/lib/checkinSaver";
import { onRefresh } from "@/lib/refresh";
import { useDayChange } from "@/components/useDayChange";

export type TodayState =
  | { kind: "loading" }
  | { kind: "error"; error: unknown }
  | { kind: "ready"; status: Status; home: Home | null; homeError: unknown; mode: GarminMode; readAt: number };

/**
 * Today = GET /api/status (the answers) + GET /api/home (the chores: follow-ups, check-in target, journal) in parallel
 * (ADR 0014 S2). Status is required; without home the page still answers, only the questions strip waits. `reread`
 * re-reads both quietly after a write (the page never goes back to loading); only the newest read may land.
 */
export function useToday() {
  const [attempt, setAttempt] = useState(0);
  const [state, setState] = useState<TodayState>({ kind: "loading" });
  const [refreshFailed, setRefreshFailed] = useState(false);
  const reads = useRef(0);

  const readBoth = useCallback(async () => {
    // v5 §13.5: the moment this read started, taken before its requests leave; the check-in queue compares it with when an answer was stored
    const readAt = readStarted();
    const [status, home] = await Promise.allSettled([getStatus(), getHome()]);
    if (status.status === "rejected") throw status.reason;
    // ADR 0033: the mode is only asked when the call came from the check-in alone, so a connected user's reads do not change
    // (the shell's last view answers it: no second GET /api/functions per Vandaag load)
    const known = lastFunctionsView()?.garmin;
    const mode: GarminMode = status.value.verdict.call.basis !== "CHECKIN" ? "CONNECTED" : (known ?? (await getGarminMode()));
    return {
      status: status.value,
      home: home.status === "fulfilled" ? home.value : null,
      homeError: home.status === "rejected" ? home.reason : null,
      mode,
      readAt,
    };
  }, []);

  useEffect(() => {
    const latest = reads;
    const read = ++latest.current;
    readBoth().then(
      (v) => read === latest.current && setState({ kind: "ready", ...v }),
      (error: unknown) => read === latest.current && setState({ kind: "error", error }),
    );
    return () => {
      latest.current++;
    };
  }, [attempt, readBoth]);

  /** A quiet re-read of both; resolves to whether it landed. */
  const reread = useCallback((): Promise<boolean> => {
    const read = ++reads.current;
    return readBoth().then(
      (v) => {
        if (read !== reads.current) return true;
        setRefreshFailed(false);
        setState({ kind: "ready", ...v });
        return true;
      },
      () => {
        if (read === reads.current) setRefreshFailed(true);
        return false;
      },
    );
  }, [readBoth]);

  const retry = useCallback(() => {
    setState({ kind: "loading" });
    setAttempt((n) => n + 1);
  }, []);

  // ADR 0025: a coach card changed the check-in, the body or the day: re-read status + home; `announced` counts them so
  // the check-in (frozen at mount) can start over on fresh data.
  const [announced, setAnnounced] = useState(0);
  useEffect(() => {
    const on = () => {
      setAnnounced((n) => n + 1);
      void reread();
    };
    const offs = ["checkin", "today", "body"].map((n) => onRefresh(n, on));
    return () => offs.forEach((off) => off());
  }, [reread]);

  return { state, refreshFailed, reread, retry, announced };
}

/** GET /api/status alone (Verloop, Alle cijfers, the domain pages). */
export function useStatusOnly() {
  const [attempt, setAttempt] = useState(0);
  const [state, setState] = useState<{ kind: "loading" } | { kind: "error"; error: unknown } | { kind: "ready"; status: Status }>({ kind: "loading" });
  useEffect(() => {
    let live = true;
    getStatus().then(
      (status) => live && setState({ kind: "ready", status }),
      (error: unknown) => live && setState({ kind: "error", error }),
    );
    return () => {
      live = false;
    };
  }, [attempt]);
  const retry = useCallback(() => {
    setState({ kind: "loading" });
    setAttempt((n) => n + 1);
  }, []);
  /** A quiet re-read (the freshness control, a new day); resolves to whether it landed. Only the newest quiet read lands. */
  const quiet = useRef(0);
  const reread = useCallback((): Promise<boolean> => {
    const read = ++quiet.current;
    return getStatus().then(
      (status) => {
        if (read === quiet.current) setState({ kind: "ready", status });
        return true;
      },
      () => false,
    );
  }, []);
  // ADR 0048 R27: left open over midnight, the page reads again (quietly: what is open stays open)
  useDayChange(() => void reread());
  return { state, retry, reread };
}
