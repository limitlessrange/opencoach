"use client";

import { useSearchParams } from "next/navigation";
import { useEffect, useRef, useState, type FormEvent } from "react";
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
  // Busy belongs to the button that was tapped (ADR 0044 D11): which one started the login, or null when idle.
  const [via, setVia] = useState<"form" | "demo" | null>(null);
  const busy = via !== null;
  // The failure shows under the button that was tapped (the demo's under the demo button), keeping role="alert".
  const [error, setError] = useState<string | null>(null);
  const [demoFailed, setDemoFailed] = useState(false); // shows demo.unreachable under the demo button
  // The demo server's shared account (ADR 0044 D3): kept in memory only, used for the login call, never rendered.
  const [demo, setDemo] = useState<{ username: string; password: string } | null>(null);
  const inFlight = useRef(false);

  // An expired session ends here without a logout: the last person's function set must not outlive it (E57).
  useEffect(() => {
    resetFunctions();
  }, []);

  // Nothing to log in to (auth off, or already logged in): go where the user was heading.
  useEffect(() => {
    let cancelled = false;
    getSession().then(
      (s) => {
        if (cancelled) return;
        if (s.authEnabled && !s.authenticated) {
          setDemo(s.demo ?? null);
          return;
        }
        nav.to(s.user?.mustChangePassword ? passwordUrl(next) : next);
      },
      () => {},
    );
    return () => {
      cancelled = true;
    };
  }, [next]);

  function submit(e: FormEvent) {
    e.preventDefault();
    void attempt(username, password, "form");
  }

  /** "Probeer de demo" (ADR 0044 D11): the announced account through the same login call; the fields are left as they are. */
  const tryDemo = () => {
    if (demo) void attempt(demo.username, demo.password, "demo");
  };

  async function attempt(name: string, secret: string, from: "form" | "demo") {
    if (inFlight.current) return; // a double tap sends one login
    inFlight.current = true;
    setVia(from);
    // The demo's line is its own: a typed-login error above the Primary stays exactly as it was (ADR 0044 D17d).
    setDemoFailed(false);
    if (from === "form") setError(null);
    try {
      await login(name, secret);
    } catch (err) {
      // Any failed demo attempt (401, 429, network error ...) is the demo's fault, never a login error the person did not cause.
      if (from === "demo") setDemoFailed(true);
      else setError(loginErrorText(err, t));
      if (from === "form") setPassword(""); // the demo's login leaves what the person typed alone
      setVia(null);
      inFlight.current = false;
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
        {demo && (
          <p className="auth-demo-note" id="auth-demo-note">
            {auth.demo.note}
          </p>
        )}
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
        {/* aria-disabled, never disabled: the tapped button keeps the focus through busy and failure; inFlight stops a second request */}
        <button type="submit" className="ui-btn" aria-disabled={busy || undefined}>
          {via === "form" ? t.submitting : t.submit}
        </button>
        {demo && (
          <button type="button" className="ui-btn2" aria-disabled={busy || undefined} aria-describedby="auth-demo-note" onClick={tryDemo}>
            {via === "demo" ? t.submitting : auth.demo.try}
          </button>
        )}
        {demo && demoFailed && (
          <p className="auth-error" role="alert">
            {auth.demo.unreachable}
          </p>
        )}
      </form>
    </main>
  );
}
