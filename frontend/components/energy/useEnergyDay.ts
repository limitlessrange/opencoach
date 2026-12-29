"use client";

import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { getEnergyDay, type Batteries, type EnergyDay, type EnergyMoment, type EnergyOwnCategory, type EnergyQuestion } from "@/lib/api";

/** The poll (ADR 0034 section 11.2): every 5 minutes while the screen is visible. */
export const POLL_MS = 5 * 60_000;
/** A failed background read is tried again after these waits, then the poll stops until the screen comes back. */
const BACKOFF_MS = [10_000, 30_000];

export type DayStatus = "loading" | "ready" | "error";

const byTime = (a: EnergyMoment, b: EnergyMoment) => a.at.localeCompare(b.at);

/**
 * What the page holds (ADR 0034 section 20.14 "Who owns what"): the day, the questions the server last served and `known`, the ids of
 * the questions the person has been shown in this visit. They change in the same update; the shown ones are `served` within `known`.
 */
interface View {
  day: EnergyDay;
  served: EnergyQuestion[];
  known: string[];
}

/**
 * The Energie day of one date (ui-states.md "Reads, writes and polls"): one request counter, a read applies only when it is newer
 * than the last applied one and was sent after the last write finished; a write's 200 body is merged into the view (no
 * follow-up read); a failed write changes nothing locally and sends one read; a failed background read keeps the last view
 * (the error shows only while nothing was ever shown); one poll, running only while the page is visible (a return to it reads at
 * once), backing off 10 s, 30 s, then stopping. `poll` is false for a past day: it does not change by itself.
 *
 * Questions (ADR 0034 section 20.14): `askOwed` is a flag. Opening the page, "Opnieuw", a consent given again and a return
 * (`visibilitychange` to visible, never a bare focus) set it, also while a read is in flight. While it is set, the next read, whatever
 * sends it, carries `questions=new`; it is cleared only when such a read was applied. An asking read replaces the questions and `known`;
 * every other answer shows only what is both served and known, so a row never appears under a finger.
 */
export function useEnergyDay(date: string | undefined, poll: boolean) {
  const [view, setView] = useState<View | null>(null);
  /**
   * `?check=1` (ADR 0035 section 11.13): the tap leaves one flag, `after` = the read counter at that moment. The first APPLIED read of today that was
   * sent after it takes the flag, whatever it says; a failed read leaves it; the visit's end (this hook's unmount) takes it too. `autoOpen` is the
   * verdict (the card opens the check at its first statement) until the card has taken it.
   */
  const tap = useRef<{ after: number } | null>(null);
  const tapped = useRef(false);
  const [autoOpen, setAutoOpen] = useState(false);
  const viewRef = useRef<View | null>(null);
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
  /** A dropped read did not owe its read because `postWrite` is on its way and covers it. */
  const covered = useRef(false);
  /** Set by the poll: after a failed read nobody else will retry, its one timer tries again (`poll` false: nothing). */
  const handOver = useRef<() => void>(() => undefined);
  /** Per moment: the newest write sent for it; an older answer is dropped. */
  const rowSeq = useRef(new Map<string, number>());
  /**
   * Section 20.14 "What the server has": per moment the newest of the answer to a write and the moment in an applied read, with its date. A DELETE does not
   * clear it: it is what a failed delete or undo brings back, and what putting a deleted moment back sends.
   */
  const serverHas = useRef(new Map<string, { moment: EnergyMoment; date: string }>());
  /** Section 20.14: the next read carries `questions=new`. `askGen` counts the times it was set: a read clears it only when it was not set again while it was on its way. */
  const askOwed = useRef(true);
  const askGen = useRef(0);
  /** The newest `read` (the date may have changed since the one that is landing was sent). */
  const readAgain = useRef<() => Promise<boolean>>(() => Promise.resolve(false));
  const owe = useCallback(() => {
    askOwed.current = true;
    askGen.current++;
  }, []);

  const commit = useCallback((next: View | null) => {
    viewRef.current = next;
    setView(next);
  }, []);
  const setDay = useCallback(
    (f: (d: EnergyDay) => EnergyDay) => {
      const v = viewRef.current;
      if (v) commit({ ...v, day: f(v.day) });
    },
    [commit],
  );

  const read = useCallback((): Promise<boolean> => {
    const mine = ++seq.current;
    // a read sent while one of the person's writes is on its way cannot say whether it saw that write: it never applies
    const duringWrite = writing.current > 0;
    if (!duringWrite) postWrite.current = mine;
    const asks = askOwed.current;
    const gen = askGen.current;
    flying.current++;
    return getEnergyDay(date, asks).then(
      (d) => {
        flying.current--;
        if (postWrite.current === mine) {
          postWrite.current = 0;
          covered.current = false;
        }
        // a write finished after this read was sent: its answer would be old
        if (!duringWrite && mine > applied.current && mine > lastWrite.current) {
          applied.current = mine;
          owed.current = false; // sent after the last write, so it pays what was owed
          shown.current = true;
          for (const m of d.moments) serverHas.current.set(m.id, { moment: m, date: d.date });
          const served = d.questions ?? [];
          const before = viewRef.current;
          // an asking read shows what it brings; another answer shows only what was known, and another date knows nothing
          const known = asks ? served.map((q) => q.id) : before && before.day.date === d.date ? before.known : [];
          commit({ day: d, served, known });
          setStatus("ready");
          if (asks && askGen.current === gen) askOwed.current = false;
          // the tap's flag: this read was sent after it (a read sent before the tap may land but never takes it)
          if (tap.current && mine > tap.current.after) {
            tap.current = null;
            const b = d.batteries;
            setAutoOpen(b !== null && b.editable && b.answered === 0);
            // so that a reload does not open it again: the address loses `check`, whatever the verdict
            const url = new URL(window.location.href);
            if (url.searchParams.has("check")) {
              url.searchParams.delete("check");
              window.history.replaceState(window.history.state, "", url.pathname + url.search + url.hash);
            }
          }
        } else if (mine > applied.current) {
          // R25 (#61): dropped because of a write; one read is owed after the last write ended (also when it succeeded). A read sent
          // after that write and still on its way is that read: one quiet read, not two (if it fails, the debt is taken back below)
          if (postWrite.current > lastWrite.current) covered.current = true;
          else {
            owed.current = true;
            if (writing.current === 0) settleOwed.current();
          }
        }
        // a read that did not ask landed while the flag is set (a return came while it was on its way): one asking read follows
        if (askOwed.current && flying.current === 0 && !owed.current) void readAgain.current();
        return true;
      },
      () => {
        flying.current--;
        if (postWrite.current === mine) {
          postWrite.current = 0;
          // the read that was to settle a dropped one failed: the debt stays (the next write's end or drop pays it)
          if (covered.current) owed.current = true;
          covered.current = false;
        }
        if (!shown.current) setStatus("error");
        // a failed read while the asking flag is set and nothing else is on its way: the poll's own timer tries again (10 s, then 30 s);
        // a debt with a write still open waits for that write's end instead
        if (askOwed.current && flying.current === 0 && !(owed.current && writing.current > 0)) handOver.current();
        return false;
      },
    );
  }, [date, commit]);

  useEffect(() => {
    owe(); // opening the page ("Gisteren" too) asks
    // the tap of `?check=1` (today only): the flag is set once, before the first read is sent, so that read is after it
    // (read from the address once, here: a prop would be the value of the server's render, not of this visit)
    if (date === undefined && !tapped.current) {
      tapped.current = true;
      if (new URLSearchParams(window.location.search).get("check") === "1") tap.current = { after: seq.current };
    }
    void read();
  }, [read, owe, date]);

  useEffect(() => {
    readAgain.current = read;
    settleOwed.current = () => {
      if (!owed.current || writing.current > 0) return;
      owed.current = false;
      void read();
    };
  }, [read]);

  const retry = useCallback(() => {
    owe(); // "Opnieuw" on the error page, and a consent given again
    setStatus("loading");
    void read();
  }, [read, owe]);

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
    // true while the tick's own read is open: its failure is followed by the backoff below, not by a hand-over
    let ticking = false;
    const tick = async () => {
      timer = null;
      if (!visible()) return;
      ticking = true;
      const ok = await read();
      ticking = false;
      if (!visible() || timer) return;
      if (ok) {
        fails = 0;
        timer = setTimeout(() => void tick(), POLL_MS);
      } else if (fails < BACKOFF_MS.length) {
        timer = setTimeout(() => void tick(), BACKOFF_MS[fails++]);
      }
    };
    const restart = () => {
      if (flying.current > 0) return;
      fails = 0;
      clear();
      void tick();
    };
    // Back on the screen: it asks (also while a read is in flight: that read's landing sends the asking one), read now and start the
    // rhythm again; hidden: no timer at all.
    const onVisibility = () => {
      if (!visible()) {
        clear();
        return;
      }
      owe();
      restart();
    };
    // The window focused: a bare focus comes with a click, so it reads but never asks.
    const onFocus = () => {
      if (!visible()) {
        clear();
        return;
      }
      restart();
    };
    // a read that did not come from the tick failed: the one timer is set to the first backoff step (10 s, then 30 s, then it stops)
    handOver.current = () => {
      if (ticking || !visible()) return;
      clear();
      fails = 1;
      timer = setTimeout(() => void tick(), BACKOFF_MS[0]);
    };
    timer = setTimeout(() => void tick(), POLL_MS);
    document.addEventListener("visibilitychange", onVisibility);
    window.addEventListener("focus", onFocus);
    return () => {
      handOver.current = () => undefined;
      clear();
      document.removeEventListener("visibilitychange", onVisibility);
      window.removeEventListener("focus", onFocus);
    };
  }, [poll, read, owe]);

  /**
   * A write of the person's own: no read sent so far may apply after it; a failure sends one read (the server may have stored
   * it) and throws on. `quiet` (a write of a moment, of `nothing` or of its undo): while a question is known, one read follows when the
   * last write has ended, the same one a failure or R25 owes, because the 200 does not say what became of the questions.
   */
  const write = useCallback(
    async <T,>(run: () => Promise<T>, opts?: { quiet?: boolean }): Promise<T> => {
      lastWrite.current = ++seq.current;
      writing.current++;
      try {
        const out = await run();
        lastWrite.current = ++seq.current;
        writing.current--;
        if (opts?.quiet && (viewRef.current?.known.length ?? 0) > 0 && !(postWrite.current > lastWrite.current)) owed.current = true;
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
  const putMoment = useCallback(
    (m: EnergyMoment, own?: EnergyOwnCategory, momentDate?: string) => {
      setDay((d) => {
        const rest = d.moments.filter((x) => x.id !== m.id);
        if (momentDate !== undefined && momentDate !== d.date) return { ...d, moments: rest };
        const ownCategories = own && !d.ownCategories.some((c) => c.id === own.id) ? [...d.ownCategories, { ...own, archived: false }] : d.ownCategories;
        return { ...d, ownCategories, moments: [...rest, m].sort(byTime) };
      });
    },
    [setDay],
  );

  const removeMoment = useCallback(
    (id: string) => {
      setDay((d) => ({ ...d, moments: d.moments.filter((m) => m.id !== id) }));
    },
    [setDay],
  );

  /** A question the person just answered goes at once (dot and row); the quiet read after the write says what became of it. */
  const hideQuestion = useCallback(
    (id: string) => {
      const v = viewRef.current;
      if (v) commit({ ...v, served: v.served.filter((q) => q.id !== id) });
    },
    [commit],
  );
  /** A question whose answer failed or was undone is back, in its place by time, and known. */
  const restoreQuestion = useCallback(
    (q: EnergyQuestion) => {
      const v = viewRef.current;
      if (!v) return;
      const served = [...v.served.filter((x) => x.id !== q.id), q].sort((a, b) => a.start.localeCompare(b.start));
      commit({ ...v, served, known: v.known.includes(q.id) ? v.known : [...v.known, q.id] });
    },
    [commit],
  );

  /** Marks the start of a write to one moment; `current()` is true only while no later write was sent for that row. */
  const rowWrite = useCallback((id: string): { current: () => boolean } => {
    const mine = (rowSeq.current.get(id) ?? 0) + 1;
    rowSeq.current.set(id, mine);
    return { current: () => rowSeq.current.get(id) === mine };
  }, []);

  /** The 200 body of a battery PUT is the date's new `batteries` (no follow-up read). */
  const setBatteries = useCallback(
    (batteries: Batteries | null) => {
      setDay((d) => ({ ...d, batteries }));
    },
    [setDay],
  );

  /**
   * One quiet read (no loading state): what a write that was dropped as out of date may have stored. Not sent when a read that
   * was sent after the last write is still on its way (the owed read of a dropped one is that read: one read, not two).
   */
  const reread = useCallback(() => {
    if (postWrite.current > lastWrite.current) return;
    void read();
  }, [read]);

  const day = view?.day ?? null;
  const served = view?.served;
  const known = view?.known;
  const questions = useMemo(() => (served && known ? served.filter((q) => known.includes(q.id)) : []), [served, known]);

  /** The card took the verdict of `?check=1`. */
  const autoOpened = useCallback(() => setAutoOpen(false), []);

  return { day, questions, known: known ?? [], status, autoOpen, autoOpened, retry, reread, write, rowWrite, serverHas, putMoment, removeMoment, setBatteries, hideQuestion, restoreQuestion };
}
