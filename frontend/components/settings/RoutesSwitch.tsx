"use client";

import { useEffect, useEffectEvent, useId, useRef, useState } from "react";
import { useT } from "@/components/i18n/LangProvider";
import { Toggle } from "@/components/notify/Toggle";
import { accountErrorText } from "@/lib/account";
import { ApiError } from "@/lib/api";
import { getRoutes, putRoutes } from "@/lib/retention";
// No css imports here on purpose: the page (RetentionSettings) imports them in its own order, and a second import earlier in the graph would put own-data.css before appearance.css.

type Read = { kind: "loading" } | { kind: "absent" } | { kind: "failed"; message: string } | { kind: "ready"; on: boolean };

/** A write that ended without a definite answer from the server (no network, a gateway error, a timeout): what it did is not known. */
const undecided = (err: unknown): boolean => err instanceof ApiError && (err.status === null || err.status === 408 || err.status === 502 || err.status === 503 || err.status === 504);

/**
 * ADR 0046 section 2.3 (#41), on the page "Hoe lang bewaren": the switch "Routes bewaren". Turning it off first asks (Annuleren first, then the
 * danger verb) and sends `{"on":false,"confirmed":true}`; turning it on sends `{"on":true}` without a question. The switch moves only when the server
 * answered 200: a failed write leaves the old value and says so. A write with no definite answer is followed by a read, and the switch is set from it
 * (the line stays); the same read runs when the tab becomes visible again. An older server (404 without a code) has no such row: nothing is drawn.
 * Any other failed read draws one line with a retry and no switch (a switch whose state is unknown would lie). The demo's refusal is a line.
 */
export function RoutesSwitch() {
  const { keep, account, admin, home } = useT();
  const t = keep.routes;
  const headId = useId();
  const [read, setRead] = useState<Read>({ kind: "loading" });
  const [attempt, setAttempt] = useState(0);
  const [asking, setAsking] = useState(false);
  const [busy, setBusy] = useState(false);
  const [line, setLine] = useState<string | null>(null);
  const [focusTick, setFocusTick] = useState(0);
  const alive = useRef(true);
  const busyRef = useRef(false);
  const writes = useRef(0); // one per PUT: a read that began before one is stale
  const card = useRef<HTMLDivElement>(null);
  const row = useRef<HTMLDivElement>(null);
  const hadCard = useRef(false);
  const ready = read.kind === "ready";

  useEffect(() => {
    alive.current = true;
    let live = true;
    getRoutes().then(
      (value) => {
        if (live && alive.current) setRead(value === null ? { kind: "absent" } : { kind: "ready", on: value });
      },
      (err: unknown) => {
        if (live && alive.current) setRead({ kind: "failed", message: accountErrorText(err, account) });
      },
    );
    return () => {
      live = false;
      alive.current = false;
    };
    // `account` only supplies words; a new attempt is a retry
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [attempt]);

  /** A re-read that sets the switch from the server; dropped when a write began after it, or the row is not drawn. */
  async function reread() {
    const mine = writes.current;
    try {
      const value = await getRoutes();
      if (!alive.current || writes.current !== mine) return; // a write began after this read: its answer is newer
      if (value === null) {
        setRead({ kind: "absent" }); // the server has no such row (any more): nothing to switch, nothing to ask
        setAsking(false);
        return;
      }
      setRead({ kind: "ready", on: value });
      if (value === false) setAsking(false); // someone turned them off meanwhile: nothing left to ask
    } catch {
      /* the next visit or write tries again */
    }
  }

  const onVisible = useEffectEvent(() => {
    if (document.visibilityState === "visible" && ready && !busyRef.current) void reread();
  });
  useEffect(() => {
    const on = () => onVisible();
    document.addEventListener("visibilitychange", on);
    return () => document.removeEventListener("visibilitychange", on);
  }, []);

  useEffect(() => {
    // the question takes the focus (Annuleren first); closing it gives it back to the switch
    if (asking) card.current?.querySelector<HTMLElement>("button")?.focus();
    else if (hadCard.current) row.current?.querySelector<HTMLElement>('[role="switch"]')?.focus();
    hadCard.current = asking;
  }, [asking]);

  useEffect(() => {
    // a switch that was disabled while saving lost the focus: it gets it back (turning on has no question to carry it)
    if (focusTick > 0) row.current?.querySelector<HTMLElement>('[role="switch"]')?.focus();
  }, [focusTick]);

  if (read.kind === "loading" || read.kind === "absent") return null;
  if (read.kind === "failed") {
    return (
      <section className="es-group kp-routes" aria-labelledby={headId}>
        <h2 id={headId}>{t.title}</h2>
        <p className="auth-notice auth-notice-error od-line" role="alert">
          {read.message}
        </p>
        <button type="button" className="st-outline" aria-describedby={headId} onClick={() => { setRead({ kind: "loading" }); setAttempt((n) => n + 1); }}>
          {home.retry}
        </button>
      </section>
    );
  }
  const on = read.on;

  async function save(next: boolean) {
    if (busyRef.current) return;
    busyRef.current = true;
    setBusy(true);
    setLine(null);
    writes.current++;
    let unknown = false;
    try {
      const value = await putRoutes(next);
      if (alive.current) {
        setRead({ kind: "ready", on: value });
        setAsking(false);
      }
    } catch (err) {
      unknown = undecided(err);
      if (alive.current) {
        setLine(accountErrorText(err, account)); // the old value stays until a read says otherwise
        setAsking(false);
      }
    }
    busyRef.current = false;
    if (alive.current) {
      setBusy(false);
      setFocusTick((n) => n + 1);
    }
    if (unknown) await reread();
  }

  function change(next: boolean) {
    if (busyRef.current) return;
    setLine(null);
    if (next) void save(true);
    else setAsking(true); // turning off deletes stored routes: asked first
  }

  return (
    <section className="es-group kp-routes" ref={row} aria-label={t.title}>
      <Toggle label={t.title} sub={t.note} checked={on} disabled={busy} onChange={change} />
      {line && (
        <p className="auth-notice auth-notice-error od-line" role="alert">
          {line}
        </p>
      )}
      {asking && (
        <div ref={card} className="st-confirm" role="alertdialog" aria-label={t.title}>
          <p className="od-consequence">{t.confirm}</p>
          <div className="od-confirm-actions">
            <button type="button" className="ui-btn2" disabled={busy} onClick={() => setAsking(false)}>
              {admin.users.extra.cancel}
            </button>
            <button type="button" className="st-outline" disabled={busy} aria-busy={busy || undefined} onClick={() => void save(false)}>
              {t.confirmVerb}
            </button>
          </div>
        </div>
      )}
    </section>
  );
}
