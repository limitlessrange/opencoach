"use client";

import { useCallback, useEffect, useState, type FormEvent } from "react";
import {
  ApiError,
  getConnection,
  removeKey,
  saveKey,
  triggerSync,
  type GarminConnection,
} from "@/lib/api";
import { DASH, formatDateTime } from "@/lib/format";
import { nb } from "@/lib/food";
import { useT } from "@/components/i18n/LangProvider";
import { T } from "@/lib/i18n";
import { Note, type NoteKind } from "./Note";
import { Section } from "./ui/Section";

export const TOKEN_URL = "https://connect.garmin.com/app/settings/personalApiToken";
export const EXPIRY_WARNING_DAYS = 14;

type Notice = { kind: NoteKind; text: string };

/** Only fixed messages from lib/api.ts reach the UI; never anything derived from the key. */
function errorText(e: unknown): string {
  const t = T().settings;
  if (e instanceof ApiError) {
    return e.status === null ? t.unreachable : e.message;
  }
  return t.somethingWrong;
}

function expiryWarning(days: number): string {
  const c = T().settings.connection;
  if (days < 0) return c.expiredAgo(-days);
  if (days === 0) return c.expiresToday;
  return c.expiresInDays(days);
}

/**
 * ADR 0033 E55: the card is the web's door to the Garmin key (`/settings#garmin`). Arriving with that hash, the page
 * scrolls the card into view once it has loaded and moves focus to its heading, once. No smooth scroll under Reduce Motion.
 */
export function GarminConnectionCard({ onChanged }: { onChanged: () => void }) {
  const { settings: t } = useT();
  const c = t.connection;
  const [conn, setConn] = useState<GarminConnection | null>(null);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [apiKey, setApiKey] = useState("");
  const [expiresOn, setExpiresOn] = useState("");
  const [busy, setBusy] = useState(false);
  const [replacing, setReplacing] = useState(false);
  const [confirmRemove, setConfirmRemove] = useState(false);
  const [justSaved, setJustSaved] = useState(false);
  const [notice, setNotice] = useState<Notice | null>(null);

  const refresh = useCallback(async () => {
    try {
      setConn(await getConnection());
      setLoadError(null);
    } catch (e) {
      setLoadError(errorText(e));
    }
  }, []);

  useEffect(() => {
    let cancelled = false;
    getConnection().then(
      (c) => !cancelled && setConn(c),
      (e) => !cancelled && setLoadError(errorText(e)),
    );
    return () => {
      cancelled = true;
    };
  }, []);

  const loaded = conn !== null;
  useEffect(() => {
    if (!loaded) return;
    let touched = false; // the person scrolled themselves: never take the page back
    const touch = () => {
      touched = true;
    };
    const arrive = (smooth: boolean) => {
      if (window.location.hash !== "#garmin") return;
      const el = document.getElementById("garmin");
      if (!el) return;
      const calm = window.matchMedia?.("(prefers-reduced-motion: reduce)").matches ?? false;
      // the first jump is instant so the browser's scroll anchoring holds it while content above still grows
      el.scrollIntoView({ block: "start", behavior: smooth && !calm ? "smooth" : "auto" });
      const heading = el.querySelector("h2");
      heading?.setAttribute("tabindex", "-1");
      heading?.focus({ preventScroll: true });
    };
    const onHash = () => arrive(true);
    arrive(false); // once, when the card has rendered
    // the content above may have grown since: once more when the card's top moved and the person has not scrolled
    const top0 = document.getElementById("garmin")?.getBoundingClientRect().top ?? null;
    const timer = setTimeout(() => {
      const top = document.getElementById("garmin")?.getBoundingClientRect().top ?? null;
      if (!touched && top0 !== null && top !== null && Math.abs(top - top0) > 8) arrive(false);
    }, 700);
    window.addEventListener("wheel", touch, { passive: true });
    window.addEventListener("touchstart", touch, { passive: true });
    window.addEventListener("keydown", touch);
    window.addEventListener("hashchange", onHash); // and by a same-page navigation
    return () => {
      clearTimeout(timer);
      window.removeEventListener("wheel", touch);
      window.removeEventListener("touchstart", touch);
      window.removeEventListener("keydown", touch);
      window.removeEventListener("hashchange", onHash);
    };
  }, [loaded]);

  async function handleSave(e: FormEvent) {
    e.preventDefault();
    setBusy(true);
    setNotice(null);
    try {
      await saveKey(apiKey, expiresOn || undefined);
      setReplacing(false);
      setExpiresOn("");
      setJustSaved(true);
      setNotice({ kind: "ok", text: c.keySaved });
      await refresh();
      onChanged();
    } catch (err) {
      setJustSaved(false);
      setNotice({ kind: "error", text: errorText(err) });
    } finally {
      setApiKey("");
      setBusy(false);
    }
  }

  async function handleRemove() {
    setBusy(true);
    setNotice(null);
    try {
      await removeKey();
      setJustSaved(false);
      setNotice({ kind: "ok", text: c.keyRemoved });
      await refresh();
      onChanged();
    } catch (err) {
      setNotice({ kind: "error", text: errorText(err) });
    } finally {
      setConfirmRemove(false);
      setBusy(false);
    }
  }

  async function handleFirstSync() {
    setBusy(true);
    setNotice(null);
    try {
      const outcome = await triggerSync();
      setNotice(
        outcome.result === "STARTED"
          ? { kind: "ok", text: c.syncStarted }
          : outcome.result === "ALREADY_RUNNING"
            ? { kind: "warn", text: c.alreadyRunning }
            : { kind: "error", text: c.syncDisabled(outcome.reason) },
      );
      onChanged();
    } catch (err) {
      setNotice({ kind: "error", text: errorText(err) });
    } finally {
      setBusy(false);
    }
  }

  if (!conn) {
    return (
      <Section title={c.title} className="ui-s6" anchor="garmin">
        {loadError ? (
          <>
            <Note kind="error" role="alert">
              {loadError}
            </Note>
            <div className="settingsButtons">
              <button type="button" className="ui-btn2" onClick={() => void refresh()}>
                {t.retry}
              </button>
            </div>
          </>
        ) : (
          <p className="settingsEmpty">{t.loading}</p>
        )}
      </Section>
    );
  }

  const managed = conn.managedByEnvironment;
  const problem = conn.state === "INVALID" || conn.state === "EXPIRED";
  const formOpen = !managed && (conn.state === "NOT_CONNECTED" || problem || replacing);
  const days = conn.daysUntilExpiry;
  const warn = days !== null && days <= EXPIRY_WARNING_DAYS && conn.state !== "EXPIRED";
  const statusLine = nb(
    [
      c.statusLine(c.states[conn.state]),
      ...(days !== null && days >= 0 && conn.state !== "EXPIRED" && !warn
        ? [c.expiresIn(days)]
        : []),
    ].join(" · "),
  );

  return (
    <>
    <Section title={c.title} className="ui-s6" anchor="garmin">
      <p className="settingsStatusLine">{statusLine}</p>

      {conn.state === "INVALID" && (
        <div className="settingsNote settingsNote-error" role="alert">
          <p>
            <strong>{t.note.error}</strong> {c.invalidKey}
          </p>
          {conn.rejectedReason && <p>{conn.rejectedReason}</p>}
        </div>
      )}
      {conn.state === "EXPIRED" && (
        <div className="settingsNote settingsNote-error" role="alert">
          <p>
            <strong>{t.note.error}</strong> {c.expiredKey}
          </p>
        </div>
      )}
      {warn && days !== null && (
        <Note kind="warn" role="status">
          {expiryWarning(days)}
        </Note>
      )}

      {conn.state === "NOT_CONNECTED" ? (
        <p className="settingsEmpty">{c.noKey}</p>
      ) : (
        <dl className="settingsFacts">
          <dt>{c.factSource}</dt>
          <dd>{conn.source ? c.sources[conn.source] : DASH}</dd>
          <dt>{c.factSet}</dt>
          <dd>{formatDateTime(conn.keySetAt)}</dd>
          {conn.expiresOn && (
            <>
              <dt>{c.factExpires}</dt>
              <dd>{conn.expiresOn}</dd>
            </>
          )}
        </dl>
      )}

      {managed && <p className="settingsHint">{c.managed}</p>}

      {formOpen && (
        <form className="settingsForm" onSubmit={(e) => void handleSave(e)}>
          <label htmlFor="garmin-key">{c.keyLabel}</label>
          <input
            id="garmin-key"
            name="garminKey"
            type="password"
            autoComplete="new-password"
            spellCheck={false}
            value={apiKey}
            onChange={(e) => setApiKey(e.target.value)}
          />
          <label htmlFor="garmin-expiry">{c.expiryLabel}</label>
          <input
            id="garmin-expiry"
            name="expiresOn"
            type="date"
            value={expiresOn}
            onChange={(e) => setExpiresOn(e.target.value)}
          />
          <p className="settingsHint">
            {c.hintBefore}
            <a href={TOKEN_URL} target="_blank" rel="noopener noreferrer">
              {c.hintLink}
            </a>
            {c.hintAfter}
          </p>
          {/* v4 §5 web forms: bottom row, Annuleren left, Opslaan right. Settings has no ink button (D6; D49: a sub-form
              commits with the outline capsule), the same pair as the remove confirm (D12). */}
          <div className="st-formrow">
            {replacing && (
              <button type="button" className="ui-btn2" disabled={busy} onClick={() => setReplacing(false)}>
                {c.cancel}
              </button>
            )}
            <button type="submit" className="ui-btn2 st-save" disabled={busy || apiKey === ""}>
              {busy ? c.saving : problem ? c.replaceKey : c.saveKey}
            </button>
          </div>
        </form>
      )}

      {!managed && conn.state !== "NOT_CONNECTED" && !formOpen && (
        <button type="button" className="st-row st-act" disabled={busy} onClick={() => setReplacing(true)}>
          <span>{c.replaceKey}</span>
          <span aria-hidden="true" className="st-chev">
            ›
          </span>
        </button>
      )}
      {justSaved && (
        <div className="settingsButtons">
          <button
            type="button"
            className="ui-btn2"
            disabled={busy}
            onClick={() => void handleFirstSync()}
          >
            {c.firstSync}
          </button>
        </div>
      )}

      {notice && (
        <Note kind={notice.kind} role={notice.kind === "error" ? "alert" : "status"}>
          {notice.text}
        </Note>
      )}
      {loadError && (
        <Note kind="error" role="alert">
          {loadError}
        </Note>
      )}
    </Section>
    {/* v4 D12: the destructive action is an ink verb in its own group, LAST, after a hairline and >= 24 px, with its
        consequence; the inline confirm puts Annuleren first and the verb as an outline button (never ink-filled). */}
    {!managed && conn.state !== "NOT_CONNECTED" && (
      <section className="st-danger" aria-label={c.dangerTitle}>
        {confirmRemove ? (
          <div className="st-confirm" role="alertdialog" aria-label={c.confirmLabel}>
            <p>
              <strong>{t.confirmWord}</strong> {c.confirmText}
            </p>
            <div className="st-formrow st-formrow-start">
              <button type="button" className="ui-btn2" disabled={busy} onClick={() => setConfirmRemove(false)}>
                {c.cancel}
              </button>
              <button type="button" className="st-outline" disabled={busy} onClick={() => void handleRemove()}>
                {c.confirmRemove}
              </button>
            </div>
          </div>
        ) : (
          <button type="button" className="st-verb" disabled={busy} onClick={() => setConfirmRemove(true)}>
            {c.removeKey}
          </button>
        )}
        <p className="st-note">{c.removeNote}</p>
      </section>
    )}
    </>
  );
}
