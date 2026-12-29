"use client";

import { useCallback, useEffect, useRef, useState } from "react";
import { getFoodDay, type FoodDay } from "@/lib/api";
import { onRefresh, refreshRead } from "@/lib/refresh";

export type FoodState = { kind: "loading" } | { kind: "error"; error: unknown } | { kind: "ready"; day: FoodDay };

type Settled = { key: string; day: FoodDay } | { key: string; error: unknown };

/**
 * One day of the food log. `date` null = today (GET /api/food without a date). A new date or a retry is a new read (back to
 * loading), except when that very day is on screen already; `reread` is quiet (keeps what is shown, only the newest read may land, a failure changes nothing).
 */
export function useFoodDay(date: string | null) {
  const [attempt, setAttempt] = useState(0);
  const [settled, setSettled] = useState<Settled | null>(null);
  // the key of the read a failed refresh belongs to: another day or a retry (new key) never shows it
  const [failedKey, setFailedKey] = useState<string | null>(null);
  const reads = useRef(0);
  const newest = useRef<Promise<boolean>>(Promise.resolve(false)); // the latest reread: did it land
  const key = `${date ?? "today"}#${attempt}`;
  const refreshFailed = failedKey === key;

  useEffect(() => {
    const latest = reads;
    const read = ++latest.current;
    getFoodDay(date ?? undefined).then(
      (day) => {
        if (read !== latest.current) return;
        setSettled({ key, day });
        setFailedKey(null);
      },
      (error: unknown) => {
        if (read !== latest.current) return;
        // the day itself is on screen already (#280): keep it and say so, like a failed reread
        setSettled((cur) => (cur !== null && "day" in cur && cur.day.date === date ? cur : { key, error }));
        setFailedKey(key);
      },
    );
    return () => {
      latest.current++;
    };
  }, [key, date]);

  const rereadWith = useCallback(
    /** Resolves with the day that landed; null when the read failed or a newer one took over. */
    (get: (date?: string) => Promise<FoodDay>): Promise<FoodDay | null> => {
      const read = ++reads.current;
      const run = async () => {
        try {
          const day = await get(date ?? undefined);
          if (read !== reads.current) return null;
          setSettled({ key, day });
          setFailedKey(null);
          return day;
        } catch {
          // keep what is shown, say so
          if (read === reads.current) setFailedKey(key);
          return null;
        }
      };
      const result = run();
      newest.current = result.then((day) => day !== null);
      return result;
    },
    [date, key],
  );
  const reread = useCallback(async () => void (await rereadWith(getFoodDay)), [rereadWith]);
  /** Like `reread`, and resolves with the day that landed (null when the read failed or a newer one took over). */
  const rereadDay = useCallback(() => rereadWith(getFoodDay), [rereadWith]);
  /**
   * The read after a stored statement (F40): true when a day read after it is on screen. A read that a newer one took over
   * waits for that newer one, so it never reports a failure that is none.
   */
  const rereadStored = useCallback(async () => {
    if ((await rereadWith(getFoodDay)) !== null) return true;
    for (;;) {
      const latest = newest.current;
      const landed = await latest;
      if (landed || latest === newest.current) return landed;
    }
  }, [rereadWith]);

  // ADR 0025: a coach action that logged food says `food` changed
  useEffect(() => onRefresh("food", () => void rereadWith((d) => refreshRead(`food:${d ?? "today"}`, () => getFoodDay(d)))), [rereadWith]);

  const retry = useCallback(() => setAttempt((n) => n + 1), []);

  // today's page that goes on as the page of that same date (#280) never shows a loading state: its day is there
  const onScreen = settled !== null && (settled.key === key || ("day" in settled && settled.day.date === date));
  const state: FoodState = !onScreen ? { kind: "loading" } : "day" in settled ? { kind: "ready", day: settled.day } : { kind: "error", error: settled.error };
  return { state, refreshFailed, reread, rereadDay, rereadStored, retry };
}
