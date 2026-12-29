"use client";

import { useCallback, useEffect, useRef, useState } from "react";
import { MINUTE_MS } from "@/components/useDayChange";
import { getWeek, type WeekResponse } from "@/lib/api";
import { localToday } from "@/lib/dates";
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

type Weeks = { week: WeekResponse; next: WeekResponse | null };

/** One read of both weeks that landed (ADR 0051 section 8.3): what the Sunday message is decided from. */
export interface WeekLanding {
  week: WeekResponse;
  next: WeekResponse | null;
  /** False when only this week answered: `next` is then what stood there before (or null) and says nothing new. */
  nextRead: boolean;
  /** H22: this read came with opening Vandaag, coming back to it or refreshing, so it may put the message in. */
  front: boolean;
  /** This read was sent as the tab became visible: the coach note is read at that same moment (`useCoachNote`). */
  back: boolean;
  /** The local day on which the read was sent: the first answer of a later day starts a new visit. */
  day: string;
}

/**
 * Vandaag's quiet read of this week and next week: silent while loading and on any failure (the page has no use for an error here).
 * `rereadAfterCheckIn` re-reads at +3 s and +15 s, then stops (D40: a T3 proposal lands seconds later).
 *
 * ADR 0051 section 8.3, "Older answers": ONE counter, raised by every read, every tap (`mark`) and every answer that sets a week
 * (`setWeek`); an answer with an older number than what stands is dropped. A read that a tap or its answer overtook is sent again when no
 * newer read is on its way (it may be the one read of a new day or of coming back). H22: both weeks are read again when the tab becomes
 * visible; `onLand` tells the message about every read that landed.
 */
export function useWeekToday() {
  const [weeks, setWeeks] = useState<Weeks | null>(null);
  // the first read has ended, well or badly (ADR 0051 H10: before that nobody knows whether a change proposal exists)
  const [ready, setReady] = useState(false);
  // R32 (#96): the clock for "tijd voorbij" is read when the page is drawn, with every week that is stored, when it becomes visible again, and
  // once a minute while it is visible (a page that stays open when a session ends). A clock read, no request.
  const [now, setNow] = useState(() => new Date());
  const shown = useRef<Weeks | null>(null);
  const count = useRef(0); // the last number given
  const standing = useRef(0); // the number of what stands now
  const newestRead = useRef(0);
  const frontRead = useRef<number | null>(null); // a front read still on its way: a plain read that lands first takes over its right
  const returning = useRef(false); // true during the tick in which the tab became visible
  const live = useRef(false);
  const timers = useRef<ReturnType<typeof setTimeout>[]>([]);
  const listeners = useRef(new Set<(l: WeekLanding) => void>());

  const put = useCallback((v: Weeks) => {
    shown.current = v;
    setWeeks(v);
    setNow(new Date());
  }, []);

  /** Both weeks; null when the read failed, was overtaken by a newer read, or the page has gone. */
  const readBoth = useCallback(
    async (get: WeekGetter, front: boolean): Promise<WeekLanding | null> => {
      let from = get;
      for (;;) {
        if (!live.current) return null; // an answer that lands after the page has gone sends no read
        const n = ++count.current;
        newestRead.current = n;
        if (front) frontRead.current = n;
        const day = localToday();
        const back = returning.current;
        let week: WeekResponse;
        let next: WeekResponse | null = null;
        let nextRead = true;
        try {
          week = await from();
          const after = weekAfter(week.week);
          try {
            next = await from(after);
          } catch {
            nextRead = false;
          }
        } catch {
          if (frontRead.current === n) frontRead.current = null;
          if (live.current) setReady(true);
          return null; // silent: what is shown stays
        }
        if (!live.current) return null;
        if (n < standing.current) {
          if (newestRead.current !== n) return null;
          from = getWeek; // never the shared request: that one began before the tap
          continue;
        }
        standing.current = n;
        const before = shown.current?.next ?? null;
        if (!nextRead && before?.week === weekAfter(week.week)) next = before;
        const inherited = frontRead.current !== null && frontRead.current <= n;
        if (inherited) frontRead.current = null;
        put({ week, next });
        setReady(true);
        const landing: WeekLanding = { week, next, nextRead, front: front || inherited, back, day };
        listeners.current.forEach((tell) => tell(landing));
        return landing;
      }
    },
    [put],
  );
  /** `front`: the read of coming back or refreshing (H22); those that start in one tick share their requests. */
  const reread = useCallback((front = false) => readBoth(front ? sharedWeek : getWeek, front), [readBoth]);

  /** A tap whose answer will change a week: a read sent before it no longer lands. */
  const mark = useCallback(() => {
    standing.current = ++count.current;
  }, []);

  /** A week an action returned, stored as the week it names (on a Sunday the message's answer is NEXT week). */
  const setWeek = useCallback(
    (w: WeekResponse) => {
      mark();
      const cur = shown.current;
      if (cur === null || w.week === cur.week.week) put({ week: w, next: cur?.next ?? null });
      else if (w.week === weekAfter(cur.week.week)) put({ week: cur.week, next: w });
    },
    [mark, put],
  );

  const onLand = useCallback((tell: (l: WeekLanding) => void) => {
    const all = listeners.current;
    all.add(tell);
    return () => void all.delete(tell);
  }, []);

  useEffect(() => {
    live.current = true;
    void readBoth(getWeek, true);
    const pending = timers;
    return () => {
      live.current = false;
      pending.current.forEach(clearTimeout);
    };
  }, [readBoth]);

  useEffect(() => onRefresh("week", () => void readBoth(sharedWeek, false)), [readBoth]);

  useEffect(() => {
    const back = () => {
      if (document.visibilityState !== "visible") return;
      // for every read of this event: a new day that starts here sends its own, which overtakes this one
      returning.current = true;
      setTimeout(() => {
        returning.current = false;
      }, 0);
      void readBoth(sharedWeek, true);
    };
    document.addEventListener("visibilitychange", back);
    return () => document.removeEventListener("visibilitychange", back);
  }, [readBoth]);

  const rereadAfterCheckIn = useCallback(() => {
    timers.current.forEach(clearTimeout);
    timers.current = [3000, 15000].map((ms) => setTimeout(() => void reread(), ms));
  }, [reread]);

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

  return { week: weeks?.week ?? null, next: weeks?.next ?? null, ready, setWeek, mark, reread, rereadAfterCheckIn, onLand, now };
}
export type WeekToday = ReturnType<typeof useWeekToday>;
