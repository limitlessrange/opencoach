"use client";

import { useEffect, useEffectEvent, useState } from "react";
import { localToday } from "@/lib/dates";

/** Milliseconds from `now` to the next local midnight (a DST day is 23 or 25 hours: the calendar decides, not 24 h). */
export function msToLocalMidnight(now: Date = new Date()): number {
  return new Date(now.getFullYear(), now.getMonth(), now.getDate() + 1).getTime() - now.getTime();
}

/** A moment after midnight, so a timer that fires a hair early does not find the old day. */
const SLACK_MS = 1000;
export const MINUTE_MS = 60_000;

/**
 * ADR 0048 R27: a page left open over midnight. When the browser's local day differs from the day this page last saw, `onChange`
 * runs: once when the page becomes visible or gets the focus, and once shortly after local midnight while it stays visible (a
 * page hidden at midnight is caught when it shows again). It compares the BROWSER's day only, so a server in another zone
 * cannot make it fire again and again: at most one call per event and one at midnight. Returns the local day, so the caller
 * draws "today" again. Listeners and the timer go with the component.
 */
export function useDayChange(onChange?: () => void): string {
  const [day, setDay] = useState(() => localToday());
  const changed = useEffectEvent(() => onChange?.());

  useEffect(() => {
    let seen = localToday();
    const check = () => {
      const now = localToday();
      if (now === seen) return;
      seen = now;
      setDay(now);
      changed();
    };
    const onShow = () => {
      if (document.visibilityState === "visible") check();
    };
    let timer: ReturnType<typeof setTimeout>;
    const arm = () => {
      timer = setTimeout(() => {
        onShow();
        arm();
      }, msToLocalMidnight() + SLACK_MS);
    };
    arm();
    // A computer that slept may not count the sleep in the midnight timer, and a visible tab on a second screen gets no focus event:
    // once a minute, while visible, the browser's day is compared again (a clock read, no request).
    const minute = setInterval(onShow, MINUTE_MS);
    document.addEventListener("visibilitychange", onShow);
    window.addEventListener("focus", onShow);
    return () => {
      clearTimeout(timer);
      clearInterval(minute);
      document.removeEventListener("visibilitychange", onShow);
      window.removeEventListener("focus", onShow);
    };
  }, []);

  return day;
}
