"use client";

import { useCallback, useEffect, useRef, useState } from "react";
import { getEnergyDay, type Batteries, type EnergyDay, type EnergyMoment, type EnergyOwnCategory } from "@/lib/api";

/** The poll (ADR 0034 section 11.2): every 5 minutes while the screen is visible. */
export const POLL_MS = 5 * 60_000;
/** A failed background read is tried again after these waits, then the poll stops until the screen comes back. */
const BACKOFF_MS = [10_000, 30_000];

export type DayStatus = "loading" | "ready" | "error";

const byTime = (a: EnergyMoment, b: EnergyMoment) => a.at.localeCompare(b.at);

/**
 * The Energie day of one date (ui-states.md "Reads, writes and polls"): one request counter, a read applies only when it is newer
 * than the last applied one and was sent after the last write finished; a write's 200 body is merged into the view (no
 * follow-up read); a failed write changes nothing locally and sends one read; a failed background read keeps the last view
 * (the error shows only while nothing was ever shown); one poll, running only while the page is visible (a return to it reads at
 * once), backing off 10 s, 30 s, then stopping. `poll` is false for a past day: it does not change by itself.
 */
export function useEnergyDay(date: string | undefined, poll: boolean) {
  const [day, setDay] = useState<EnergyDay | null>(null);
  const [status, setStatus] = useState<DayStatus>("loading");
  const seq = useRef(0);
  const applied = useRef(0);
  const lastWrite = useRef(0);
  const shown = useRef(false);
  const flying = useRef(0);
  const writing = useRef(0);
  /** R25 (#61): a read was dropped because of a write; one read is owed once no write is under way. */
  const owed = useRef(false);
  const settleOwed = useRef<() => void>(() => undefined);
  /** The newest read sent while no write was under way, while it is in flight (0 otherwise): it saw the last write's result. */
  const postWrite = useRef(0);
  /** Per moment: the newest write sent for it; an older answer is dropped. */
  const rowSeq = useRef(new Map<string, number>());

  const read = useCallback((): Promise<boolean> => {
    const mine = ++seq.current;
    // a read sent while one of the person's writes is on its way cannot say whether it saw that write: it never applies
    const duringWrite = writing.current > 0;
    if (!duringWrite) postWrite.current = mine;
    flying.current++;
    return getEnergyDay(date).then(
      (d) => {
        flying.current--;
        if (postWrite.current === mine) postWrite.current = 0;
        // a write finished after this read was sent: its answer would be old
        if (!duringWrite && mine > applied.current && mine > lastWrite.current) {
          applied.current = mine;
          shown.current = true;
          setDay(d);
          setStatus("ready");
        } else if (mine > applied.current) {
          // R25 (#61): dropped because of a write; one read is owed after the last write ended (also when it succeeded)
          owed.current = true;
          if (writing.current === 0) settleOwed.current();
        }
        return true;
      },
      () => {
        flying.current--;
        if (postWrite.current === mine) postWrite.current = 0;
        if (!shown.current) setStatus("error");
        return false;
      },
    );
  }, [date]);

  useEffect(() => {
    void read();
  }, [read]);

  useEffect(() => {
    settleOwed.current = () => {
      if (!owed.current || writing.current > 0) return;
      owed.current = false;
      void read();
    };
  }, [read]);

  const retry = useCallback(() => {
    setStatus("loading");
    void read();
  }, [read]);

  // The poll: owned here, only while visible, one timer at a time.
  useEffect(() => {
    if (!poll) return;
    let timer: ReturnType<typeof setTimeout> | null = null;
    let fails = 0;
    const clear = () => {
      if (timer) clearTimeout(timer);
      timer = null;
    };
    const visible = () => document.visibilityState !== "hidden";
    const tick = async () => {
      timer = null;
      if (!visible()) return;
      const ok = await read();
      if (!visible() || timer) return;
      if (ok) {
        fails = 0;
        timer = setTimeout(() => void tick(), POLL_MS);
      } else if (fails < BACKOFF_MS.length) {
        timer = setTimeout(() => void tick(), BACKOFF_MS[fails++]);
      }
    };
    // Back on the screen (or the window focused): read now and start the rhythm again; hidden: no timer at all.
    const wake = () => {
      if (!visible()) {
        clear();
        return;
      }
      if (flying.current > 0) return;
      fails = 0;
      clear();
      void tick();
    };
    timer = setTimeout(() => void tick(), POLL_MS);
    document.addEventListener("visibilitychange", wake);
    window.addEventListener("focus", wake);
    return () => {
      clear();
      document.removeEventListener("visibilitychange", wake);
      window.removeEventListener("focus", wake);
    };
  }, [poll, read]);

  /**
   * A write of the person's own: no read sent so far may apply after it; a failure sends one read (the server may have stored
   * it) and throws on.
   */
  const write = useCallback(
    async <T,>(run: () => Promise<T>): Promise<T> => {
      lastWrite.current = ++seq.current;
      writing.current++;
      try {
        const out = await run();
        lastWrite.current = ++seq.current;
        writing.current--;
        settleOwed.current(); // the last write ended: the read it made drop is done again, once
        return out;
      } catch (e) {
        writing.current--;
        owed.current = writing.current > 0 && owed.current; // this read covers what was owed when it is the last write
        void read();
        throw e;
      }
    },
    [read],
  );

  /**
   * Puts a moment into the day (an optimistic tap, or the 200 body of its PUT). `momentDate` is the sync-zone date the server
   * answered; a moment whose time moved to the other day leaves this one. `own` adds an own category the day does not list yet.
   */
  const putMoment = useCallback((m: EnergyMoment, own?: EnergyOwnCategory, momentDate?: string) => {
    setDay((d) => {
      if (!d) return d;
      const rest = d.moments.filter((x) => x.id !== m.id);
      if (momentDate !== undefined && momentDate !== d.date) return { ...d, moments: rest };
      const ownCategories = own && !d.ownCategories.some((c) => c.id === own.id) ? [...d.ownCategories, { ...own, archived: false }] : d.ownCategories;
      return { ...d, ownCategories, moments: [...rest, m].sort(byTime) };
    });
  }, []);

  const removeMoment = useCallback((id: string) => {
    setDay((d) => (d ? { ...d, moments: d.moments.filter((m) => m.id !== id) } : d));
  }, []);

  /** Marks the start of a write to one moment; `current()` is true only while no later write was sent for that row. */
  const rowWrite = useCallback((id: string): { current: () => boolean } => {
    const mine = (rowSeq.current.get(id) ?? 0) + 1;
    rowSeq.current.set(id, mine);
    return { current: () => rowSeq.current.get(id) === mine };
  }, []);

  /** The 200 body of a battery PUT is the date's new `batteries` (no follow-up read). */
  const setBatteries = useCallback((batteries: Batteries | null) => {
    setDay((d) => (d ? { ...d, batteries } : d));
  }, []);

  /**
   * One quiet read (no loading state): what a write that was dropped as out of date may have stored. Not sent when a read that
   * was sent after the last write is still on its way (the owed read of a dropped one is that read: one read, not two).
   */
  const reread = useCallback(() => {
    if (postWrite.current > lastWrite.current) return;
    void read();
  }, [read]);

  return { day, status, retry, reread, write, rowWrite, putMoment, removeMoment, setBatteries };
}
