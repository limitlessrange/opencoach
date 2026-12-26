"use client";

import { useEffect, useRef, useState } from "react";
import { useT } from "@/components/i18n/LangProvider";
import { useKeyedRead } from "@/components/useKeyedRead";
import { accountErrorText } from "@/lib/account";
import { ApiError } from "@/lib/api";
import { fill } from "@/lib/planWords";
import { dateText, deviceName, endConfirmText, endOtherSessions, endSession, getSessions, whenText, type DeviceSession } from "@/lib/sessions";
import { SettingsLoadError, SettingsSkeleton } from "./SettingsSkeleton";
import { useStepGate } from "./useStepGate";
import "@/components/auth/auth.css";
import "./own-data.css";

/**
 * Instellingen > Account > Apparaten (ADR 0049 section 3.6): where you are logged in, with an end button per other device and one for all others.
 * Ending asks first (Annuleren first, then the verb). After every answer the list is read again, the newest read wins; a late answer after leaving
 * the page changes nothing. 404 SESSION_NOT_FOUND counts as done (lib), 409 SESSION_IS_CURRENT only re-reads.
 */
export function DevicesSettings() {
  const gate = useStepGate();
  const { account } = useT();
  if (gate.state === "failed") return <SettingsLoadError message={accountErrorText(gate.error, account)} onRetry={gate.retry} />;
  if (gate.state === "loading") return <SettingsSkeleton rows={3} />;
  if (gate.state === "hidden") return null; // login off, or a password change is due: no page
  return <DevicesBody />;
}

type Ask = { kind: "one"; id: number } | { kind: "others" };

function DevicesBody() {
  const { devices: t, account, admin } = useT();
  const { outcome, retry } = useKeyedRead("devices", getSessions);
  const [fresh, setFresh] = useState<DeviceSession[] | null>(null);
  const [ask, setAsk] = useState<Ask | null>(null);
  const [ending, setEnding] = useState<ReadonlySet<number>>(new Set());
  const [endingOthers, setEndingOthers] = useState(false);
  const [line, setLine] = useState<string | null>(null);
  const alive = useRef(true);
  const reads = useRef(0);
  const cardRef = useRef<HTMLDivElement>(null);
  const opener = useRef<HTMLElement | null>(null);
  const hadCard = useRef(false);

  useEffect(() => {
    alive.current = true;
    return () => {
      alive.current = false;
    };
  }, []);

  useEffect(() => {
    // the card takes the focus when it opens (first button: Annuleren); closing it gives the focus back to the button that opened it
    if (ask) cardRef.current?.querySelector<HTMLElement>("button")?.focus();
    else if (hadCard.current) opener.current?.focus();
    hadCard.current = ask !== null;
  }, [ask]);

  const list: DeviceSession[] | null = fresh ?? (outcome !== null && !("ok" in outcome) ? outcome : null);

  if (outcome === null) return <SettingsSkeleton rows={3} />;
  if (list === null) return <SettingsLoadError message={accountErrorText((outcome as { error: unknown }).error, account)} onRetry={retry} />;

  /** After an answer: read the list again. The newest read wins; a read after leaving the page is dropped. */
  async function reread(): Promise<void> {
    if (!alive.current) return;
    const mine = ++reads.current;
    try {
      const next = await getSessions();
      if (!alive.current || reads.current !== mine) return;
      setFresh(next);
      // a card for a device that is gone (or became this one) closes: it would end something that is no longer there
      setAsk((a) => (a?.kind === "one" && !next.some((s) => s.id === a.id && !s.current) ? null : a?.kind === "others" && !next.some((s) => !s.current) ? null : a));
    } catch (err) {
      if (alive.current && reads.current === mine) setLine(accountErrorText(err, account));
    }
  }

  async function endOne(s: DeviceSession) {
    if (ending.has(s.id)) return;
    setAsk(null);
    setLine(null);
    setEnding((set) => new Set(set).add(s.id));
    try {
      await endSession(s.id);
    } catch (err) {
      if (alive.current) setLine(err instanceof ApiError && err.code === "SESSION_IS_CURRENT" ? account.failed : accountErrorText(err, account));
    }
    if (alive.current)
      setEnding((set) => {
        const next = new Set(set);
        next.delete(s.id);
        return next;
      });
    await reread();
  }

  async function endAllOthers() {
    if (endingOthers) return;
    setAsk(null);
    setLine(null);
    setEndingOthers(true);
    try {
      await endOtherSessions();
    } catch (err) {
      if (alive.current) setLine(accountErrorText(err, account));
    }
    if (alive.current) setEndingOthers(false);
    await reread();
  }

  const now = new Date();
  const others = list.some((s) => !s.current);
  const open = (a: Ask, el: HTMLElement) => {
    opener.current = el;
    setLine(null);
    setAsk(a);
  };
  const askedDevice = ask?.kind === "one" ? list.find((s) => s.id === ask.id) : undefined;

  return (
    <div className="ui-panel dv-page" data-state="ready">
      <p className="od-text">{t.intro}</p>
      <ul className="dv-list">
        {list.map((s) => {
          const name = deviceName(s, t);
          const busy = ending.has(s.id) || endingOthers;
          return (
            <li key={s.id} className="dv-row" aria-busy={busy || undefined}>
              <div className="dv-text">
                <p className="dv-name">
                  {name}
                  {s.current && <span className="dv-this"> {t.this}</span>}
                </p>
                <p className="dv-meta">{fill(t.seen, { when: whenText(s.lastUsedAt, now, t) })}</p>
                <p className="dv-meta">{fill(t.since, { date: dateText(s.createdAt) })}</p>
              </div>
              {!s.current && (
                <button type="button" className="st-outline dv-end" disabled={busy} aria-label={`${t.end}: ${name}`} onClick={(e) => open({ kind: "one", id: s.id }, e.currentTarget)}>
                  {t.end}
                </button>
              )}
            </li>
          );
        })}
      </ul>
      {ask && (
        <div ref={cardRef} className="st-confirm" role="alertdialog" aria-label={ask.kind === "one" ? t.end : t.endOthers}>
          <p className="od-consequence">{ask.kind === "one" ? (askedDevice ? endConfirmText(askedDevice, t) : "") : t.endOthersConfirm}</p>
          <div className="od-confirm-actions">
            <button type="button" className="ui-btn2" onClick={() => setAsk(null)}>
              {admin.users.extra.cancel}
            </button>
            <button
              type="button"
              className="st-outline"
              onClick={() => (ask.kind === "one" ? askedDevice && void endOne(askedDevice) : void endAllOthers())}
            >
              {ask.kind === "one" ? t.end : t.endOthers}
            </button>
          </div>
        </div>
      )}
      {line && (
        <p className="auth-notice auth-notice-error od-line" role="alert">
          {line}
        </p>
      )}
      {others ? (
        <div className="od-actions">
          <button type="button" className="st-outline" disabled={ask?.kind === "others" || endingOthers || ending.size > 0} aria-busy={endingOthers || undefined} onClick={(e) => open({ kind: "others" }, e.currentTarget)}>
            {t.endOthers}
          </button>
        </div>
      ) : (
        <p className="od-text od-note">{t.onlyThis}</p>
      )}
    </div>
  );
}
