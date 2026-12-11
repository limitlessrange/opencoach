"use client";

import { useSearchParams } from "next/navigation";
import { useEffect, useState, type FormEvent } from "react";
import { useT } from "@/components/i18n/LangProvider";
import { AuthBrand } from "./AuthBrand";
import { ApiError } from "@/lib/api";
import { getSession, login } from "@/lib/auth";
import { resetFunctions } from "@/lib/functions";
import { nav, passwordUrl, safeNext } from "@/lib/authRedirect";
import type { Dict } from "@/lib/i18n";
import { afterAuthUrl } from "@/lib/onboarding";

/** One sentence per failure. Unknown user and wrong password share INVALID_CREDENTIALS and so the same words. */
export function loginErrorText(e: unknown, t: Dict["auth"]["login"]): string {
  if (!(e instanceof ApiError)) return t.somethingWrong;
  if (e.status === null || e.status === 502) return t.unreachable;
  if (e.code === "INVALID_CREDENTIALS") return t.invalidCredentials;
  if (e.code === "ORIGIN_NOT_ALLOWED" || e.code === "INVALID_LOGIN") return t.refused;
  if (e.code === "TOO_MANY_ATTEMPTS" || e.status === 429) {
    return e.retryAfterSeconds === null ? t.tooManyAttemptsNoTime : t.tooManyAttempts(Math.max(1, Math.ceil(e.retryAfterSeconds / 60)));
  }
  return t.somethingWrong;
}

export function LoginForm() {
  const { auth, common } = useT();
  const t = auth.login;
  const next = safeNext(useSearchParams().get("next"));
  const [username, setUsername] = useState("");
  const [password, setPassword] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  // An expired session ends here without a logout: the last person's function set must not outlive it (E57).
  useEffect(() => {
    resetFunctions();
  }, []);

  // Nothing to log in to (auth off, or already logged in): go where the user was heading.
  useEffect(() => {
    let cancelled = false;
    getSession().then(
      (s) => {
        if (cancelled || (s.authEnabled && !s.authenticated)) return;
        nav.to(s.user?.mustChangePassword ? passwordUrl(next) : next);
      },
      () => {},
    );
    return () => {
      cancelled = true;
    };
  }, [next]);

  async function submit(e: FormEvent) {
    e.preventDefault();
    setBusy(true);
    setError(null);
    try {
      await login(username, password);
    } catch (err) {
      setError(loginErrorText(err, t));
      setPassword("");
      setBusy(false);
      return;
    }
    // ADR 0019 U9: an initial password (admin create or reset) must be changed before anything else works.
    const mustChange = await getSession().then(
      (s) => s.user?.mustChangePassword === true,
      () => false,
    );
    // ADR 0033 section 2.5: a person still in the first-login flow goes to /welkom, everyone else where they were heading
    // (the after-login /setup offer is gone; "Aan de slag" stays as the list of what is still open).
    nav.to(mustChange ? passwordUrl(next) : await afterAuthUrl(next));
  }

  return (
    <main className="auth-main">
      {/* Outside the app shell: the one-colour wordmark (as in the sidebar) says where you are, then the page title in
          the lede type of the tab roots. Flat on the canvas, no card: one column, fields carry their own edge. */}
      <AuthBrand name={common.brand} />
      <form className="auth-card" onSubmit={submit} aria-labelledby="auth-title">
        <h1 id="auth-title">{t.title}</h1>
        <p className="auth-intro">{t.intro}</p>
        <div className="auth-field">
          <label htmlFor="auth-username">{t.username}</label>
          <input
            id="auth-username"
            name="username"
            type="text"
            autoComplete="username"
            autoCapitalize="none"
            autoCorrect="off"
            spellCheck={false}
            required
            value={username}
            onChange={(e) => setUsername(e.target.value)}
          />
        </div>
        <div className="auth-field">
          <label htmlFor="auth-password">{t.password}</label>
          <input
            id="auth-password"
            name="password"
            type="password"
            autoComplete="current-password"
            required
            value={password}
            onChange={(e) => setPassword(e.target.value)}
          />
        </div>
        {error && (
          <p className="auth-error" role="alert">
            {error}
          </p>
        )}
        <button type="submit" className="ui-btn" disabled={busy}>
          {busy ? t.submitting : t.submit}
        </button>
      </form>
    </main>
  );
}
