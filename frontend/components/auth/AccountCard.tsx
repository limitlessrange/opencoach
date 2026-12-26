"use client";

import Link from "next/link";
import { useEffect, useRef, useState, type FormEvent } from "react";
import { useT } from "@/components/i18n/LangProvider";
import { Chevron } from "@/components/ui/Chevron";
import { Section } from "@/components/ui/Section";
import { ApiError, isDemoRefusal } from "@/lib/api";
import { clearDraft } from "@/components/food/addDraft";
import {
  changePassword,
  getSession,
  logout,
  logoutAll,
  MAX_PASSWORD_BYTES,
  MIN_PASSWORD_LENGTH,
  passwordBytes,
  type AuthSession,
} from "@/lib/auth";
import { LOGIN_PATH, nav } from "@/lib/authRedirect";
import { DASH } from "@/lib/format";
import { getSecondFactor } from "@/lib/secondFactor";
import { useKeyedRead } from "@/components/useKeyedRead";
import { SecondCodeField, useSecondCode } from "@/components/settings/useSecondCode";
import { T, type Dict } from "@/lib/i18n";

/** What went wrong; `where` puts the line next to the control that caused it: the password form, or the log-out rows. */
type Notice = { text: string; where: "password" | "session" };

/** Whole minutes to wait, rounded up, at least 1 (ADR 0018 R8: wrong current passwords are throttled too). */
const minutes = (seconds: number): number => Math.max(1, Math.ceil(seconds / 60));

export function changeErrorText(e: unknown, t: Dict["auth"]["account"]): string {
  if (!(e instanceof ApiError)) return t.somethingWrong;
  if (e.status === null || e.status === 502) return t.unreachable;
  if (isDemoRefusal(e)) return T().auth.demo.readOnly;
  if (e.code === "PASSWORD_UNCHANGED") return T().admin.err.PASSWORD_UNCHANGED;
  if (e.code === "PASSWORD_TOO_SHORT") return t.tooShort(MIN_PASSWORD_LENGTH);
  if (e.code === "PASSWORD_TOO_LONG") return t.tooLong;
  if (e.code === "TOO_MANY_ATTEMPTS" || e.status === 429)
    return e.retryAfterSeconds === null ? t.tooManyNoTime : t.tooMany(minutes(e.retryAfterSeconds));
  if (e.code === "INVALID_CREDENTIALS") return t.wrongCurrent;
  if (e.code === "SECRETS_KEY_MISSING") return T().second.serverKey;
  if (e.code === "ORIGIN_NOT_ALLOWED" || e.code === "INVALID_LOGIN") return t.refused;
  return t.somethingWrong;
}

/** "Tweede stap" with its state at the right (ADR 0049 section 3.6): empty while it loads, an em dash when the server did not say (an older server). */
function SecondStepRow() {
  const { second } = useT();
  const { outcome } = useKeyedRead("second-row", getSecondFactor);
  const value = outcome === null ? null : "ok" in outcome ? DASH : outcome.on ? second.on : second.off;
  return (
    <Link className="auth-row" href="/settings/tweede-stap">
      <span>{second.title}</span>
      <span className="sf-rowvalue">
        {value}
        <Chevron />
      </span>
    </Link>
  );
}

/**
 * Settings > Account (ADR 0018 section 7). Only when auth is enabled and there is a session; with auth off (local
 * development) it renders nothing. Passwords live in component state only and are cleared after each attempt.
 */
export function AccountCard() {
  const { auth, account, admin, devices, second } = useT();
  const sc = useSecondCode();
  const t = auth.account;
  const [session, setSession] = useState<AuthSession | null>(null);
  const [current, setCurrent] = useState("");
  const [next, setNext] = useState("");
  const [repeat, setRepeat] = useState("");
  const [busy, setBusy] = useState(false);
  const [notice, setNotice] = useState<Notice | null>(null);
  const [changed, setChanged] = useState(false); // the password was changed: the line under its row, until the form is opened again
  const passwordRow = useRef<HTMLDetailsElement>(null);
  // "Overal uitloggen" asks first (#200): every device has to log in again, and the row sits right under "Uitloggen".
  const [asking, setAsking] = useState(false);
  const keepRef = useRef<HTMLButtonElement>(null);
  const everywhereRef = useRef<HTMLButtonElement>(null);

  useEffect(() => {
    let cancelled = false;
    getSession().then(
      (s) => !cancelled && setSession(s),
      () => {},
    );
    return () => {
      cancelled = true;
    };
  }, []);

  // Focus moves into the opened question (Annuleren, the safe answer).
  useEffect(() => {
    if (asking) keepRef.current?.focus();
  }, [asking]);

  if (!session || !session.authEnabled || !session.authenticated) return null;

  function keepLoggedIn() {
    setAsking(false);
    setNotice(null);
    everywhereRef.current?.focus();
  }

  async function submit(e: FormEvent) {
    e.preventDefault();
    setNotice(null);
    setChanged(false);
    if (next !== repeat) return setNotice({ text: t.mismatch, where: "password" });
    if (next.length < MIN_PASSWORD_LENGTH) return setNotice({ text: t.tooShort(MIN_PASSWORD_LENGTH), where: "password" });
    if (passwordBytes(next) > MAX_PASSWORD_BYTES) return setNotice({ text: t.tooLong, where: "password" });
    const sent = sc.value();
    if (sent === "") {
      setNotice({ text: second.empty, where: "password" }); // the code field is open and empty: nothing is sent
      return sc.focus();
    }
    setBusy(true);
    let keep = false; // a refusal that only asks for the code (or says it is wrong) keeps the typed passwords, so the code can be added
    try {
      await changePassword(current, next, sent);
      sc.reset();
      setChanged(true);
      // done: the form closes and the line stands under its row, so no empty form asks for the passwords again (#200)
      const row = passwordRow.current;
      if (row) {
        const inForm = row.contains(document.activeElement) || document.activeElement === document.body; // the busy button lost it
        row.open = false;
        if (inForm) row.querySelector("summary")?.focus(); // not out of the question below, when that was opened meanwhile
      }
    } catch (err) {
      const refusal = sc.refusal(err);
      keep = refusal !== null;
      if (refusal !== "required") setNotice({ text: refusal === "invalid" ? second.wrong : changeErrorText(err, t), where: "password" });
      if (refusal === null) sc.clear();
    } finally {
      if (!keep) {
        setCurrent("");
        setNext("");
        setRepeat("");
      }
      setBusy(false);
    }
  }

  async function leave(action: () => Promise<void>) {
    setNotice(null);
    setBusy(true);
    try {
      await action();
      clearDraft(); // ADR 0022 F17.3: unsent food input does not outlive the session
      nav.to(LOGIN_PATH);
    } catch (err) {
      setNotice({ text: isDemoRefusal(err) ? T().auth.demo.readOnly : t.logoutFailed, where: "session" });
      setBusy(false);
    }
  }

  const noticeLine = (where: Notice["where"]) =>
    notice?.where === where && (
      <p className="auth-notice auth-notice-error" role="alert">
        {notice.text}
      </p>
    );

  // v4 §5 Instellingen: rows of 48 between hairlines, actions as ink 600 text rows, no filled buttons at rest. Changing
  // the password is rare, so its form sits behind a row that opens it (as "Sleutel vervangen ›"); the log-out rows come
  // last, "Overal uitloggen" with its consequence under it (D12: verb in ink, last, with a note).
  return (
    <Section title={t.title}>
      {session.user && <p className="auth-who">{t.signedInAs(session.user.username)}</p>}
      <details className="auth-disc" ref={passwordRow} onToggle={(e) => e.currentTarget.open && setChanged(false)}>
        <summary>
          <span id="auth-change-title">{t.changeTitle}</span>
        </summary>
        <form className="auth-form" onSubmit={submit} aria-labelledby="auth-change-title">
          <div className="auth-field">
            <label htmlFor="auth-current">{t.current}</label>
            <input
              id="auth-current"
              type="password"
              autoComplete="current-password"
              required
              value={current}
              onChange={(e) => setCurrent(e.target.value)}
            />
          </div>
          <div className="auth-field">
            <label htmlFor="auth-new">{t.newPassword}</label>
            <input
              id="auth-new"
              type="password"
              autoComplete="new-password"
              required
              aria-describedby="auth-new-hint"
              value={next}
              onChange={(e) => setNext(e.target.value)}
            />
            <p id="auth-new-hint" className="auth-hint">
              {t.hint(MIN_PASSWORD_LENGTH)}
            </p>
          </div>
          <div className="auth-field">
            <label htmlFor="auth-repeat">{t.repeat}</label>
            <input
              id="auth-repeat"
              type="password"
              autoComplete="new-password"
              required
              value={repeat}
              onChange={(e) => setRepeat(e.target.value)}
            />
          </div>
          <SecondCodeField sc={sc} id="auth-code" />
          {noticeLine("password")}
          <div className="auth-formrow">
            <button type="submit" className="ui-btn2" disabled={busy}>
              {busy ? t.saving : t.submit}
            </button>
          </div>
        </form>
      </details>
      <div className="auth-actions">
        {/* always there, so a screen reader hears the line when it arrives (a status that comes with its text is often not read) */}
        <div role="status">{changed && <p className="auth-notice auth-notice-ok">{t.changed}</p>}</div>
        {/* ADR 0049 section 3.6: rows after "Wachtwoord wijzigen"; none while a password change is due (no row, no page) */}
        {!session.user?.mustChangePassword && <SecondStepRow />}
        {!session.user?.mustChangePassword && (
          <Link className="auth-row" href="/settings/apparaten">
            <span>{devices.title}</span>
            <Chevron />
          </Link>
        )}
        <button type="button" className="auth-row" disabled={busy} onClick={() => void leave(logout)}>
          {t.logout}
        </button>
        <button ref={everywhereRef} type="button" className="auth-row" disabled={busy} aria-expanded={asking} onClick={() => (asking ? keepLoggedIn() : setAsking(true))}>
          {t.logoutAll}
        </button>
        {asking ? (
          <div className="auth-confirm" role="group" aria-label={t.logoutAll}>
            <p>{t.logoutAllNote}</p>
            <div className="auth-confirm-row">
              <button ref={keepRef} type="button" className="ui-btn2" disabled={busy} onClick={keepLoggedIn}>
                {admin.users.extra.cancel}
              </button>
              <button type="button" className="ui-btn2" disabled={busy} onClick={() => void leave(logoutAll)}>
                {t.logoutAll}
              </button>
            </div>
          </div>
        ) : (
          <p className="auth-hint">{t.logoutAllNote}</p>
        )}
        {noticeLine("session")}
        {/* ADR 0049 section 1.4: the last row, below "Overal uitloggen" */}
        <Link className="auth-row" href="/settings/account-verwijderen">
          <span>{account.delete.title}</span>
          <Chevron />
        </Link>
      </div>
    </Section>
  );
}
