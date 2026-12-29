"use client";

import { useCallback, useEffect, useRef, useState } from "react";
import { ApiError, getEnergyWeek, type EnergyWeek } from "@/lib/api";

export type WeekStatus = "loading" | "error" | "old" | "ok";
/** Which button asked for the read in flight: a step, or "Opnieuw" under the steps. */
export type StepKind = "earlier" | "later" | "retry";

/** What a landed answer came from: a step, the first read, the quiet read when the tab is visible again. */
type From = StepKind | "first" | "return";

/** The title of the period: it takes the focus when the button that was tapped is gone. */
export const PERIOD_ID = "ew-period";

/** What to do with the focus once the answer is drawn. `el` is what had the focus when it landed. */
type Want = { kind: "h1" } | { kind: "tap"; tapped: StepKind; el: HTMLElement | null } | { kind: "return"; el: HTMLElement | null };

/**
 * The reads of "Terugkijken" (design 9; ui-states.md "Reads, writes and polls"). One counter: an answer older than the last one that landed is
 * dropped, and a quiet read also when a newer one was sent after it. One read of the person's at a time: a second tap sends nothing. No poll,
 * nothing stored; the step is not kept and is not in the address.
 *
 * Focus and the live region follow the answer, never the drawing: a move happens only when the page is on show with nothing open over it at the
 * moment the answer lands (else it is dropped, never kept). After a tap the period takes the focus when the button that was tapped is gone and the
 * person has not moved on to an element that is still there; after a read on return only when the element that had the focus is gone, and then
 * without scrolling. `periodOf` is the period as it is said ("2 t/m 8 december").
 */
export function useEnergyWeek(periodOf: (w: Extract<EnergyWeek, { state: "OK" }>) => string) {
  const [data, setData] = useState<EnergyWeek | null>(null);
  const [status, setStatus] = useState<WeekStatus>("loading");
  /** The read in flight that the person asked for: a step, "Opnieuw" under the steps, or "Opnieuw" of the error page. */
  const [pending, setPending] = useState<StepKind | "first" | null>(null);
  /** 0 = no failed step; else the number of the failure, so that a second one is a new alert and is heard again. */
  const [failId, setFailId] = useState(0);
  /** The same for the error page. */
  const [errorId, setErrorId] = useState(0);
  /** The period said once, politely, after a step has landed and the focus did not move to it. */
  const [said, setSaid] = useState("");
  const seq = useRef(0);
  const applied = useRef(0);
  const busy = useRef(false);
  const quiet = useRef(false);
  const failSeq = useRef(0);
  const dataRef = useRef<EnergyWeek | null>(null);
  /** The step to ask once more: `end` null is the first page (after a 400). */
  const lastStep = useRef<{ end: string | null; kind: "earlier" | "later" } | null>(null);
  const periodRef = useRef(periodOf);
  useEffect(() => {
    periodRef.current = periodOf;
  });
  const focusWant = useRef<Want | null>(null);
  const sayRef = useRef("");

  const eligible = () => document.visibilityState === "visible" && !document.querySelector('[role="dialog"], dialog[open]');

  /** Puts an answer on the page. What it does with the focus and the live region is decided after it is drawn (`settle`). */
  const land = useCallback((w: EnergyWeek, mine: number, from: From, title: boolean) => {
    applied.current = mine;
    // after the agreements the sheet that was answered is still closing: it is not "something open over the page"
    const ok = title ? document.visibilityState === "visible" : eligible();
    const active = document.activeElement as HTMLElement | null;
    const el = active && active !== document.body ? active : null;
    let say = "";
    if (title) {
      if (ok) focusWant.current = { kind: "h1" };
    } else if (w.state === "OK") {
      if (from === "return") {
        if (ok) focusWant.current = { kind: "return", el };
      } else if (from !== "first") {
        if (ok) focusWant.current = { kind: "tap", tapped: from, el };
        say = periodRef.current(w);
      }
    }
    sayRef.current = say;
    dataRef.current = w;
    setData(w);
    setStatus("ok");
    setFailId(0);
    setPending(null);
    setSaid("");
  }, []);

  /** After the answer is drawn: the focus where the rules say, else the period said once. Returns nothing; reads the DOM as it is now. */
  const settle = useCallback(() => {
    const want = focusWant.current;
    focusWant.current = null;
    let moved = false;
    if (want?.kind === "h1") {
      const h = document.querySelector<HTMLElement>(".ui-head h1");
      h?.setAttribute("tabindex", "-1");
      h?.focus();
      moved = true;
    } else if (want) {
      const lost = want.el ? !want.el.isConnected : want.kind === "tap" && document.querySelector(`[data-step="${want.tapped}"]`) === null;
      if (lost) {
        document.getElementById(PERIOD_ID)?.focus({ preventScroll: want.kind === "return" });
        moved = true;
      }
    }
    const say = sayRef.current;
    sayRef.current = "";
    if (!moved && say) setSaid(say);
  }, []);

  /** The first page: on open, on "Opnieuw" of the error page (the title takes the focus), after the agreements (so does the title). */
  const loadFirst = useCallback(
    (kind: "open" | "retry" | "consent") => {
      if (busy.current) return;
      busy.current = true;
      if (kind === "retry") setPending("first");
      const mine = ++seq.current;
      void getEnergyWeek().then(
        (w) => {
          busy.current = false;
          if (mine < applied.current) return;
          land(w, mine, "first", kind !== "open");
        },
        (err: unknown) => {
          busy.current = false;
          setPending(null);
          // nothing was ever shown (or only the agreements, which the person has just agreed to): the error page; else the page that stands stays
          if (mine !== seq.current || (dataRef.current !== null && dataRef.current.state === "OK")) return;
          setErrorId(++failSeq.current);
          setStatus(err instanceof ApiError && err.status === 404 ? "old" : "error");
        },
      );
    },
    [land],
  );

  /** A step, or the same step once more. A 400 goes back to the first page; "Opnieuw" after that asks for the first page again. */
  const step = useCallback(
    (kind: StepKind) => {
      const d = dataRef.current;
      if (busy.current || !d || d.state !== "OK") return;
      const again = kind === "retry" ? lastStep.current : null;
      if (kind === "retry" && !again) return;
      const end = again ? again.end : kind === "earlier" ? d.earlier : d.later;
      if (!again && !end) return;
      lastStep.current = { end: end ?? null, kind: again ? again.kind : kind === "later" ? "later" : "earlier" };
      busy.current = true;
      setPending(kind);
      setSaid("");
      const fail = () => {
        busy.current = false;
        setPending(null);
        setFailId(++failSeq.current);
      };
      const handle = (w: EnergyWeek, n: number) => {
        busy.current = false;
        if (n < applied.current) return setPending(null);
        land(w, n, kind, false);
      };
      const mine = ++seq.current;
      void getEnergyWeek(end ?? undefined).then(
        (w) => handle(w, mine),
        (err: unknown) => {
          if (err instanceof ApiError && err.status === 400) {
            // the date is no longer allowed (a page open over midnight): the first page, without `end`; "Opnieuw" asks for that again
            const first = ++seq.current;
            lastStep.current = { end: null, kind: lastStep.current?.kind ?? "earlier" };
            void getEnergyWeek().then((w) => handle(w, first), fail);
            return;
          }
          fail();
        },
      );
    },
    [land],
  );

  /** The page visible again: the same read as the page that stands there, quiet. The first page can so move to a new yesterday. */
  const returned = useCallback(() => {
    const d = dataRef.current;
    if (!d || d.state !== "OK" || busy.current || quiet.current) return;
    quiet.current = true;
    const mine = ++seq.current;
    void getEnergyWeek(d.later === null ? undefined : d.to).then(
      (w) => {
        quiet.current = false;
        // a step sent after this read is the newer one
        if (mine !== seq.current || mine < applied.current || busy.current) return;
        land(w, mine, "return", false);
      },
      () => {
        quiet.current = false; // nothing changes
      },
    );
  }, [land]);

  return { data, status, pending, stepFailed: failId > 0, failId, errorId, said, loadFirst, step, returned, settle };
}

/** Runs `fn` when the tab is visible again. */
export function useOnVisible(fn: () => void) {
  const ref = useRef(fn);
  useEffect(() => {
    ref.current = fn;
  });
  useEffect(() => {
    const on = () => {
      if (document.visibilityState === "visible") ref.current();
    };
    document.addEventListener("visibilitychange", on);
    return () => document.removeEventListener("visibilitychange", on);
  }, []);
}
