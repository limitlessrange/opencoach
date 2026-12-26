"use client";

import { useCallback, useEffect, useRef, useState } from "react";
import { MINUTE_MS } from "@/components/useDayChange";
import { useKeyedRead } from "@/components/useKeyedRead";
import { getWeek, type WeekResponse } from "@/lib/api";
import { weekAfter } from "@/lib/planWeek";
import { onRefresh, refreshRead } from "@/lib/refresh";

export type WeekState = { kind: "loading" } | { kind: "error"; error: unknown } | { kind: "ready"; current: WeekResponse; next: WeekResponse | null };

export const POLL_MS = 3000;

type WeekGetter = (start?: string) => Promise<WeekResponse>;
/** getWeek for a re-read triggered by a coach announcement: the week hooks that are mounted share one request per week. */
const sharedWeek: WeekGetter = (start) => refreshRead(`week:${start ?? "current"}`, () => getWeek(start));
const generating = (w: WeekResponse | null) => w?.draft?.status === "GENERATING";

/**
 * This week and next week (two GETs, so the switch is instant). While a draft is GENERATING the page polls that week
 * every 3 s (ADR 0021 section 9), skips ticks while the tab is hidden, catches up when it is visible again, and stops
 * on unmount. Only the newest read may land.
 */
export function useWeekPair() {
  const [attempt, setAttempt] = useState(0);
  const [state, setState] = useState<WeekState>({ kind: "loading" });
  // the attempt a failed refresh belongs to: a retry never shows it
  const [failedAttempt, setFailedAttempt] = useState<number | null>(null);
  const refreshFailed = failedAttempt === attempt;
  const reads = useRef(0);

  const readBoth = useCallback(async (get: WeekGetter = getWeek) => {
    const current = await get();
    const next = await get(weekAfter(current.week)).catch(() => null);
    return { current, next };
  }, []);

  useEffect(() => {
    const latest = reads;
    const read = ++latest.current;
    readBoth().then(
      (v) => {
        if (read !== latest.current) return;
        setState({ kind: "ready", ...v });
        setFailedAttempt(null);
      },
      (error: unknown) => read === latest.current && setState({ kind: "error", error }),
    );
    return () => {
      latest.current++;
    };
  }, [attempt, readBoth]);

  /** A quiet re-read of both weeks (never back to loading); resolves when it has landed or been overtaken. */
  const rereadWith = useCallback(
    async (get: WeekGetter) => {
      const read = ++reads.current;
      try {
        const v = await readBoth(get);
        if (read === reads.current) {
          setState({ kind: "ready", ...v });
          setFailedAttempt(null);
        }
      } catch {
        // keep what is shown, say so; the next action or poll tries again
        if (read === reads.current) setFailedAttempt(attempt);
      }
    },
    [readBoth, attempt],
  );
  const reread = useCallback(() => rereadWith(getWeek), [rereadWith]);

  /** Show a week response an action returned (accept, proposal accept) at once. */
  const replace = useCallback((week: WeekResponse) => {
    setFailedAttempt(null);
    setState((s) => (s.kind !== "ready" ? s : week.week === s.current.week ? { ...s, current: week } : s.next && week.week === s.next.week ? { ...s, next: week } : s));
  }, []);

  const retry = useCallback(() => {
    setState({ kind: "loading" });
    setAttempt((n) => n + 1);
  }, []);

  // ADR 0022 F15.9: a coach action (the FIXED_MEAL card) says `week` changed
  useEffect(() => onRefresh("week", () => void rereadWith(sharedWeek)), [rereadWith]);

  const polling = state.kind === "ready" && (generating(state.current) || generating(state.next));
  useEffect(() => {
    if (!polling) return;
    const tick = () => {
      if (document.visibilityState === "hidden") return;
      void reread();
    };
    const id = setInterval(tick, POLL_MS);
    document.addEventListener("visibilitychange", tick);
    return () => {
      clearInterval(id);
      document.removeEventListener("visibilitychange", tick);
    };
  }, [polling, reread]);

  return { state, refreshFailed, reread, replace, retry };
}

/**
 * Vandaag's quiet read of the current week: silent while loading and on any failure (the page has no use for an error
 * here). `rereadAfterCheckIn` re-reads at +3 s and +15 s, then stops (D40: a T3 proposal lands seconds later).
 */
export function useWeekToday() {
  const readPair = useCallback(async (get: WeekGetter = getWeek) => {
    const week = await get();
    const next = await get(weekAfter(week.week)).catch(() => null);
    return { week, next };
  }, []);
  const first = useKeyedRead<{ week: WeekResponse; next: WeekResponse | null }>("week-today", readPair);
  const [fresh, setFresh] = useState<{ week: WeekResponse; next: WeekResponse | null } | null>(null);
  const live = useRef(true);
  const timers = useRef<ReturnType<typeof setTimeout>[]>([]);
  const settled = first.outcome;
  const loaded = settled !== null && !(typeof settled === "object" && "ok" in settled && (settled as { ok: unknown }).ok === false) ? (settled as { week: WeekResponse; next: WeekResponse | null }) : null;
  const shown = fresh ?? loaded;
  const week = shown?.week ?? null;
  const next = shown?.next ?? null;

  const rereadWith = useCallback(
    async (get: WeekGetter) => {
      try {
        const v = await readPair(get);
        if (live.current) setFresh(v);
      } catch {
        // silent
      }
    },
    [readPair],
  );
  const reread = useCallback(() => rereadWith(getWeek), [rereadWith]);

  const setWeek = useCallback((w: WeekResponse) => setFresh((cur) => ({ week: w, next: cur?.next ?? loaded?.next ?? null })), [loaded]);

  useEffect(() => onRefresh("week", () => void rereadWith(sharedWeek)), [rereadWith]);

  useEffect(() => {
    live.current = true;
    const pending = timers.current;
    return () => {
      live.current = false;
      pending.forEach(clearTimeout);
    };
  }, []);

  const rereadAfterCheckIn = useCallback(() => {
    timers.current.forEach(clearTimeout);
    timers.current = [3000, 15000].map((ms) => setTimeout(() => void reread(), ms));
  }, [reread]);

  // R32 (#96): the clock for "tijd voorbij" is read when the page is drawn, when it becomes visible again, and once a minute while it is
  // visible (a page that stays open when a session ends). A clock read, no request.
  const [now, setNow] = useState(() => new Date());
  useEffect(() => {
    const tick = () => {
      if (document.visibilityState !== "hidden") setNow(new Date());
    };
    document.addEventListener("visibilitychange", tick);
    const minute = setInterval(tick, MINUTE_MS);
    return () => {
      document.removeEventListener("visibilitychange", tick);
      clearInterval(minute);
    };
  }, []);

  return { week, next, setWeek, reread, rereadAfterCheckIn, now };
}
