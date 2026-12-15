"use client";

import { useEffect, useState, type FormEvent } from "react";
import { useT } from "@/components/i18n/LangProvider";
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
import { T, type Dict } from "@/lib/i18n";

/** `where` puts the line next to the control that caused it: the password form, or the log-out rows. */
type Notice = { kind: "ok" | "error"; text: string; where: "password" | "session" };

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
  if (e.code === "ORIGIN_NOT_ALLOWED" || e.code === "INVALID_LOGIN") return t.refused;
  return t.somethingWrong;
}

/**
 * Settings > Account (ADR 0018 section 7). Only when auth is enabled and there is a session; with auth off (local
 * development) it renders nothing. Passwords live in component state only and are cleared after each attempt.
 */
export function AccountCard() {
  const { auth } = useT();
  const t = auth.account;
  const [session, setSession] = useState<AuthSession | null>(null);
  const [current, setCurrent] = useState("");
  const [next, setNext] = useState("");
  const [repeat, setRepeat] = useState("");
  const [busy, setBusy] = useState(false);
  const [notice, setNotice] = useState<Notice | null>(null);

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

  if (!session || !session.authEnabled || !session.authenticated) return null;

  async function submit(e: FormEvent) {
    e.preventDefault();
    setNotice(null);
    if (next !== repeat) return setNotice({ kind: "error", text: t.mismatch, where: "password" });
    if (next.length < MIN_PASSWORD_LENGTH) return setNotice({ kind: "error", text: t.tooShort(MIN_PASSWORD_LENGTH), where: "password" });
    if (passwordBytes(next) > MAX_PASSWORD_BYTES) return setNotice({ kind: "error", text: t.tooLong, where: "password" });
    setBusy(true);
    try {
      await changePassword(current, next);
      setNotice({ kind: "ok", text: t.changed, where: "password" });
    } catch (err) {
      setNotice({ kind: "error", text: changeErrorText(err, t), where: "password" });
    } finally {
      setCurrent("");
      setNext("");
      setRepeat("");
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
      setNotice({ kind: "error", text: isDemoRefusal(err) ? T().auth.demo.readOnly : t.logoutFailed, where: "session" });
      setBusy(false);
    }
  }

  const noticeLine = (where: Notice["where"]) =>
    notice?.where === where && (
      <p className={`auth-notice auth-notice-${notice.kind}`} role={notice.kind === "error" ? "alert" : "status"}>
        {notice.text}
      </p>
    );

  // v4 §5 Instellingen: rows of 48 between hairlines, actions as ink 600 text rows, no filled buttons at rest. Changing
  // the password is rare, so its form sits behind a row that opens it (as "Sleutel vervangen ›"); the log-out rows come
  // last, "Overal uitloggen" with its consequence under it (D12: verb in ink, last, with a note).
  return (
    <Section title={t.title}>
      {session.user && <p className="auth-who">{t.signedInAs(session.user.username)}</p>}
      <details className="auth-disc">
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
          {noticeLine("password")}
          <div className="auth-formrow">
            <button type="submit" className="ui-btn2" disabled={busy}>
              {busy ? t.saving : t.submit}
            </button>
          </div>
        </form>
      </details>
      <div className="auth-actions">
        <button type="button" className="auth-row" disabled={busy} onClick={() => void leave(logout)}>
          {t.logout}
        </button>
        <button type="button" className="auth-row" disabled={busy} onClick={() => void leave(logoutAll)}>
          {t.logoutAll}
        </button>
        <p className="auth-hint">{t.logoutAllNote}</p>
        {noticeLine("session")}
      </div>
    </Section>
  );
}
