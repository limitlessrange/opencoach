"use client";

import { useCallback, useEffect, useRef, useState } from "react";
import { getFoodDay, type FoodDay } from "@/lib/api";
import { onRefresh, refreshRead } from "@/lib/refresh";

export type FoodState = { kind: "loading" } | { kind: "error"; error: unknown } | { kind: "ready"; day: FoodDay };

type Settled = { key: string; day: FoodDay } | { key: string; error: unknown };

/**
 * One day of the food log. `date` null = today (GET /api/food without a date). A new date or a retry is a new read (back to
 * loading); `reread` is quiet (keeps what is shown, only the newest read may land, a failure changes nothing).
 */
export function useFoodDay(date: string | null) {
  const [attempt, setAttempt] = useState(0);
  const [settled, setSettled] = useState<Settled | null>(null);
  // the key of the read a failed refresh belongs to: another day or a retry (new key) never shows it
  const [failedKey, setFailedKey] = useState<string | null>(null);
  const reads = useRef(0);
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
      (error: unknown) => read === latest.current && setSettled({ key, error }),
    );
    return () => {
      latest.current++;
    };
  }, [key, date]);

  const rereadWith = useCallback(
    /** Resolves with the day that landed; null when the read failed or a newer one took over. */
    async (get: (date?: string) => Promise<FoodDay>): Promise<FoodDay | null> => {
      const read = ++reads.current;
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
    },
    [date, key],
  );
  const reread = useCallback(async () => void (await rereadWith(getFoodDay)), [rereadWith]);
  /** Like `reread`, and resolves with the day that landed (null when the read failed or a newer one took over). */
  const rereadDay = useCallback(() => rereadWith(getFoodDay), [rereadWith]);

  // ADR 0025: a coach action that logged food says `food` changed
  useEffect(() => onRefresh("food", () => void rereadWith((d) => refreshRead(`food:${d ?? "today"}`, () => getFoodDay(d)))), [rereadWith]);

  const retry = useCallback(() => setAttempt((n) => n + 1), []);

  const state: FoodState = settled?.key !== key ? { kind: "loading" } : "day" in settled ? { kind: "ready", day: settled.day } : { kind: "error", error: settled.error };
  return { state, refreshFailed, reread, rereadDay, retry };
}
