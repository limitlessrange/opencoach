"use client";

import Link from "next/link";
import { useEffect, useRef, useState, type FormEvent } from "react";
import { clearDraft } from "@/components/food/addDraft";
import { useT } from "@/components/i18n/LangProvider";
import { Chevron } from "@/components/ui/Chevron";
import { useKeyedRead } from "@/components/useKeyedRead";
import { accountErrorText, deleteAccount, getAccount } from "@/lib/account";
import { LOGIN_PATH, nav } from "@/lib/authRedirect";
import { SettingsLoadError, SettingsSkeleton } from "./SettingsSkeleton";
import { useLoginRead } from "./useLoginOn";
import { SecondCodeField, useSecondCode } from "./useSecondCode";
import "@/components/auth/auth.css";
import "./own-data.css";

/** Where the browser goes after the account is gone: the login page, which says it once (`delete.done`). */
export const DELETED_URL = `${LOGIN_PATH}?deleted=1`;

/**
 * Instellingen > Account > Account verwijderen (ADR 0049 section 1.4). Reads GET /api/account: the owner and the only admin get one sentence
 * and nothing to tap. Everyone else gets the consequences, a link to the download, the password and a confirmation (Annuleren first). A
 * 204 clears what a logout clears and goes to the login page; no answer clears nothing, the next tap finds out whether it happened.
 */
export function DeleteAccount() {
  const login = useLoginRead();
  const { account: t } = useT();
  if (login.state === "failed") return <SettingsLoadError message={accountErrorText(login.error, t)} onRetry={login.retry} />;
  if (login.state !== "on") return null; // login off, or not known yet: nothing is drawn
  return <DeleteBody />;
}

function DeleteBody() {
  const { account: t, admin, second } = useT();
  const sc = useSecondCode();
  const { outcome, retry } = useKeyedRead("account", getAccount);
  const [password, setPassword] = useState("");
  const [asking, setAsking] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const running = useRef(false);
  const confirmRef = useRef<HTMLDivElement>(null);
  const submitRef = useRef<HTMLButtonElement>(null);
  const wasAsking = useRef(false);

  useEffect(() => {
    // the card takes the focus when it opens (first button: Annuleren); closing it gives the focus back to the button that opened it
    if (asking) confirmRef.current?.querySelector<HTMLElement>("button")?.focus();
    else if (wasAsking.current) submitRef.current?.focus();
    wasAsking.current = asking;
  }, [asking]);

  if (outcome === null) return <SettingsSkeleton rows={3} />;
  if ("ok" in outcome) {
    return <SettingsLoadError message={accountErrorText(outcome.error, t)} onRetry={retry} />;
  }
  if (outcome.delete !== "ALLOWED") {
    return (
      <div className="ui-panel" data-state="refused">
        <p className="od-text">{outcome.delete === "OWNER" ? t.delete.owner : t.delete.lastAdmin}</p>
      </div>
    );
  }

  function ask(e: FormEvent) {
    e.preventDefault();
    if (password === "") return;
    setError(null);
    setAsking(true);
  }

  function cancel() {
    if (busy) return;
    setAsking(false);
    setPassword(""); // nothing typed outlives a closed question
  }

  async function confirm() {
    if (running.current) return;
    const sent = sc.value();
    if (sent === "") {
      setError(second.empty); // the code field is open and empty: nothing is sent
      sc.focus();
      return;
    }
    running.current = true;
    setBusy(true);
    setError(null);
    let keep = false; // a refusal that only asks for the code (or says it is wrong) keeps the question open with the password typed
    try {
      await deleteAccount(password, sent);
      clearDraft(); // unsent food input does not outlive the account (ADR 0022 F17.3), as at a logout
      nav.to(DELETED_URL);
      return; // the page is leaving: the form stays as it is
    } catch (err) {
      const refusal = sc.refusal(err);
      keep = refusal !== null;
      if (refusal !== "required") setError(refusal === "invalid" ? second.wrong : accountErrorText(err, t));
      if (refusal === null) sc.clear();
    }
    if (!keep) {
      setPassword("");
      setAsking(false);
    }
    running.current = false;
    setBusy(false);
  }

  return (
    <div className="ui-panel" data-state="ready">
      <form className="od-form" onSubmit={ask} aria-label={t.delete.title}>
        <p className="od-text">{t.delete.intro}</p>
        <p className="od-text od-note">{t.delete.backups}</p>
        <p className="od-text od-note">{t.delete.feedback}</p>
        <Link className="auth-row od-link" href="/settings/downloaden">
          <span>{t.delete.downloadFirst}</span>
          <Chevron />
        </Link>
        <div className="auth-field">
          <label htmlFor="od-password">{t.password}</label>
          <input
            id="od-password"
            name="password"
            type="password"
            autoComplete="current-password"
            required
            disabled={asking}
            value={password}
            onChange={(e) => setPassword(e.target.value)}
          />
        </div>
        <SecondCodeField sc={sc} id="od-code" />
        {error && (
          <p className="auth-notice auth-notice-error od-line" role="alert">
            {error}
          </p>
        )}
        {asking ? (
          <div ref={confirmRef} className="st-confirm" role="alertdialog" aria-label={t.delete.title}>
            <p className="od-consequence">{t.delete.confirm}</p>
            <div className="od-confirm-actions">
              <button type="button" className="ui-btn2" disabled={busy} onClick={cancel}>
                {admin.users.extra.cancel}
              </button>
              <button type="button" className="st-outline" disabled={busy} aria-busy={busy || undefined} onClick={() => void confirm()}>
                {t.delete.confirmVerb}
              </button>
            </div>
          </div>
        ) : (
          <div className="od-actions">
            <button ref={submitRef} type="submit" className="st-outline">
              {t.delete.submit}
            </button>
          </div>
        )}
      </form>
    </div>
  );
}
