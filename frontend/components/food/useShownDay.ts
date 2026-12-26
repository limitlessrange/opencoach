"use client";

import { useRouter } from "next/navigation";
import { useEffect, useRef, useState } from "react";
import { isIsoDate, localToday } from "@/lib/dates";

type Shown = { param: string | null; wasToday: boolean; kept: string | null; visit: number };

/**
 * Which day an Eten page shows for its `?date=` parameter; `date` null = today (the server's, read without a date).
 *
 * `?date=<today>` is today (no parameter), so the stepper and the lede treat it as today. A page opened that way stays today's page over
 * midnight (same key: its open form or editor stays); a parameter that was another day when opened turns into today's at its midnight.
 *
 * `keep(day)` (ADR 0048 R27, #280): something was saved on `day` from a page that was left open over midnight. That day stays in view, as
 * its own dated page and without a new mount, until the person goes elsewhere: jumping to the new day hid what was just saved.
 */
export function useShownDay(param: string | null, today: string, path: "/food" | "/food/add"): { date: string | null; pageKey: string; keep: (day: string) => void } {
  const router = useRouter();
  const [stored, setStored] = useState<Shown>(() => ({ param, wasToday: param === today, kept: null, visit: 0 }));
  let shown = stored;
  if (stored.param !== param) {
    shown =
      stored.kept !== null && param === stored.kept
        ? { ...stored, param } // the address follows the kept day
        : { param, wasToday: param === today, kept: null, visit: stored.kept === null ? stored.visit : stored.visit + 1 }; // left it: a fresh page
    setStored(shown);
  }
  const date = shown.kept ?? (param && isIsoDate(param) && !shown.wasToday && param !== today ? param : null);
  const keep = (day: string) => {
    setStored((s) => ({ ...s, kept: day }));
    // without `scroll: false` Next takes the new parameter for a new page and goes to its top, away from what was saved
    router.replace(`${path}?date=${day}`, { scroll: false });
  };
  return { date, pageKey: `${shown.kept === null ? (date ?? "today") : "today"}#${shown.visit}`, keep };
}

/**
 * For the answer of a write on such a page (`onScreen` = the day it was made on): true when that was yesterday's day after midnight, and the
 * page keeps it (`keepDay`; the dated page then reads it). False = nothing special, the caller reads as always.
 *
 * An answer can come late, so it looks at the page of now, not of the tap: a page the person has left keeps nothing (it would pull them back),
 * and a page that kept its day already reads that day again (the first read may have missed this write).
 */
export function useStayed({ date, onScreen, reread, keepDay }: { date: string | null; onScreen: string | null; reread: () => Promise<void>; keepDay: (day: string) => void }): () => boolean {
  const [openedOn] = useState(localToday); // the old day can still be here with no form open, when the read of the new one failed
  const now = useRef<{ date: string | null; reread: () => Promise<void> } | null>(null); // null = not on screen
  useEffect(() => {
    now.current = { date, reread };
    return () => {
      now.current = null;
    };
  }, [date, reread]);
  return () => {
    const today = localToday();
    if (date !== null || today === openedOn || onScreen === null || onScreen >= today) return false;
    const page = now.current;
    if (page?.date === null) keepDay(onScreen);
    else void page?.reread();
    return true;
  };
}
