"use client";

import { useSearchParams } from "next/navigation";
import { useEffect, useRef, useState, type FormEvent } from "react";
import { useT } from "@/components/i18n/LangProvider";
import { AuthBrand } from "./AuthBrand";
import { ApiError } from "@/lib/api";
import { changePassword, getSession, logout, MAX_PASSWORD_BYTES, MIN_PASSWORD_LENGTH, passwordBytes } from "@/lib/auth";
import { LOGIN_PATH, nav, safeNext } from "@/lib/authRedirect";
import { afterAuthUrl } from "@/lib/onboarding";
import { clearDraft } from "@/components/food/addDraft";
import { changeErrorText } from "./AccountCard";

/**
 * ADR 0019 U9: the first-login password change, outside the app shell (/password?next=). The "current" password is the
 * initial one the admin gave. Success goes to `next` (same-origin relative paths only, else /). Passwords live in
 * component state only and are cleared after each failed attempt; focus moves to the error line.
 */
export function PasswordForm() {
  const { auth, common, admin } = useT();
  const t = admin.password;
  const a = auth.account;
  const next = safeNext(useSearchParams().get("next"));
  const [current, setCurrent] = useState("");
  const [fresh, setFresh] = useState("");
  const [repeat, setRepeat] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [bad, setBad] = useState<"current" | "new" | "repeat" | null>(null);
  const [who, setWho] = useState("");
  const errorRef = useRef<HTMLParagraphElement>(null);

  // The username goes into a hidden field so a password manager saves the new password under the right account.
  useEffect(() => {
    let cancelled = false;
    getSession().then(
      (sess) => !cancelled && setWho(sess.user?.username ?? ""),
      () => {},
    );
    return () => {
      cancelled = true;
    };
  }, []);

  useEffect(() => {
    if (error) errorRef.current?.focus();
  }, [error]);

  const fail = (text: string, field: typeof bad) => {
    setError(text);
    setBad(field);
  };

  async function submit(e: FormEvent) {
    e.preventDefault();
    setError(null);
    setBad(null);
    if (fresh !== repeat) return fail(t.mismatch, "repeat");
    if (fresh.length < MIN_PASSWORD_LENGTH) return fail(a.tooShort(MIN_PASSWORD_LENGTH), "new");
    if (passwordBytes(fresh) > MAX_PASSWORD_BYTES) return fail(a.tooLong, "new");
    setBusy(true);
    try {
      await changePassword(current, fresh);
      nav.to(await afterAuthUrl(next)); // ADR 0033 section 2.5: /welkom when the person is in the first-login flow
    } catch (err) {
      const code = err instanceof ApiError ? err.code : null;
      if (code === "INVALID_CREDENTIALS") {
        // The rejected initial password is cleared; the new pair the person typed is kept.
        fail(t.wrongInitial, "current");
        setCurrent("");
      } else if (code === "PASSWORD_UNCHANGED" || code === "PASSWORD_TOO_SHORT" || code === "PASSWORD_TOO_LONG") {
        // The initial password was right: keep it, clear only the new pair.
        fail(changeErrorText(err, a), "new");
        setFresh("");
        setRepeat("");
      } else {
        fail(changeErrorText(err, a), null);
      }
      setBusy(false);
    }
  }

  async function leave() {
    setBusy(true);
    try {
      await logout();
    } catch {
      // the session may already be gone; the login page decides what happens next
    }
    clearDraft(); // ADR 0022 F26.4: unsent food input does not outlive the session
    nav.to(LOGIN_PATH);
  }

  return (
    <main className="auth-main">
      <AuthBrand name={common.brand} />
      <form className="auth-card" onSubmit={submit} aria-labelledby="pw-title">
        <input type="text" name="username" autoComplete="username" value={who} readOnly hidden />
        <h1 id="pw-title">{t.title}</h1>
        <p className="auth-intro">{t.intro}</p>
        <div className="auth-field">
          <label htmlFor="pw-current">{t.current}</label>
          <input id="pw-current" aria-invalid={bad === "current" || undefined} type="password" autoComplete="current-password" required value={current} onChange={(e) => setCurrent(e.target.value)} />
        </div>
        <div className="auth-field">
          <label htmlFor="pw-new">{t.new}</label>
          <input id="pw-new" aria-invalid={bad === "new" || undefined} type="password" autoComplete="new-password" required aria-describedby="pw-hint" value={fresh} onChange={(e) => setFresh(e.target.value)} />
          <p id="pw-hint" className="auth-hint">
            {a.hint(MIN_PASSWORD_LENGTH)}
          </p>
        </div>
        <div className="auth-field">
          <label htmlFor="pw-repeat">{t.repeat}</label>
          <input id="pw-repeat" aria-invalid={bad === "repeat" || undefined} type="password" autoComplete="new-password" required value={repeat} onChange={(e) => setRepeat(e.target.value)} />
        </div>
        {error && (
          <p ref={errorRef} tabIndex={-1} className="auth-error" role="alert">
            {error}
          </p>
        )}
        <button type="submit" className="ui-btn" disabled={busy}>
          {busy ? a.saving : a.submit}
        </button>
      </form>
      <button type="button" className="auth-row pw-leave" disabled={busy} onClick={() => void leave()}>
        {a.logout}
      </button>
    </main>
  );
}
