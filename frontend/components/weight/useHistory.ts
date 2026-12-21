"use client";

import { useCallback, useEffect, useRef, useState } from "react";
import { getTargetHistory, type TargetHistory } from "@/lib/api";
import { localToday } from "@/lib/dates";

export type HistoryRead = { state: "loading" } | { state: "failed" } | { state: "ready"; data: TargetHistory };

/**
 * The 8-week history of Gewicht (design D98 section 4). One request counter: an answer applies only if no newer one applied
 * before it. A failed read keeps what is shown (it only turns FAILED while nothing was ever known). The one re-read "when the
 * page is shown on a later day than the last day of the answer" starts per RETURN (tab back, page restored), never from the
 * state, so a server that still answers yesterday cannot make a loop. `busy` = a read is running after Probeer opnieuw.
 */
export type HistoryHook = HistoryRead & {
  retry: () => void;
  busy: boolean;
  /**
   * D98 section 8: the read after a stored answer (the 204 of a day's statement). It starts even when another read is in flight,
   * makes every read sent before it stale (such a read never applies, even after this one), and says whether the new answer is
   * here (true) or the read failed (false; a read that was left unmounted says false).
   */
  reread: () => Promise<boolean>;
};

export function useHistory(): HistoryHook {
  const [answer, setAnswer] = useState<TargetHistory | null>(null);
  const [failed, setFailed] = useState(false);
  const [busy, setBusy] = useState(false);
  const counter = useRef(0);
  const applied = useRef(0);
  // a read numbered below this was sent before a stored answer (reread) and never applies
  const floor = useRef(0);
  const inFlight = useRef(0);
  const known = useRef<TargetHistory | null>(null);
  const failedNow = useRef(false);
  const alive = useRef(true);

  const read = useCallback((): Promise<boolean> => {
    const mine = ++counter.current;
    inFlight.current += 1;
    return getTargetHistory(8).then(
      (data) => {
        inFlight.current -= 1;
        if (!alive.current) return false;
        // dropped: true when an answer sent after the last stored answer is on screen
        if (mine < applied.current || mine < floor.current) return applied.current >= floor.current;
        applied.current = mine;
        known.current = data;
        failedNow.current = false;
        setAnswer(data);
        setFailed(false);
        if (inFlight.current === 0) setBusy(false);
        return true;
      },
      () => {
        inFlight.current -= 1;
        if (!alive.current) return false;
        if (inFlight.current === 0) setBusy(false);
        if (known.current === null) {
          failedNow.current = true;
          setFailed(true);
        }
        return false;
      },
    );
  }, []);

  const reread = useCallback((): Promise<boolean> => {
    floor.current = counter.current + 1;
    return read();
  }, [read]);

  useEffect(() => {
    alive.current = true;
    void read();
    const back = () => {
      if (document.visibilityState === "hidden" || inFlight.current > 0) return;
      const last = known.current?.days[known.current.days.length - 1]?.date;
      if (known.current === null ? failedNow.current : last !== undefined && last < localToday()) {
        if (known.current === null) setBusy(true);
        void read();
      }
    };
    document.addEventListener("visibilitychange", back);
    window.addEventListener("pageshow", back);
    window.addEventListener("focus", back);
    return () => {
      alive.current = false;
      document.removeEventListener("visibilitychange", back);
      window.removeEventListener("pageshow", back);
      window.removeEventListener("focus", back);
    };
  }, [read]);

  const retry = useCallback(() => {
    if (inFlight.current > 0) return;
    setBusy(true);
    void read();
  }, [read]);

  if (answer !== null) return { state: "ready", data: answer, retry, busy, reread };
  return { state: failed ? "failed" : "loading", retry, busy, reread };
}
