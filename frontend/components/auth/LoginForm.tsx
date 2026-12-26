"use client";

import { useSearchParams } from "next/navigation";
import { useEffect, useRef, useState, type FormEvent } from "react";
import { useT } from "@/components/i18n/LangProvider";
import { AuthBrand } from "./AuthBrand";
import { ApiError } from "@/lib/api";
import { getSession, login } from "@/lib/auth";
import { resetFunctions } from "@/lib/functions";
import { forgetLastStatus } from "@/lib/lastStatus";
import { resetSyncFailure } from "@/lib/syncFailure";
import { nav, passwordUrl, safeNext } from "@/lib/authRedirect";
import type { Dict } from "@/lib/i18n";
import { afterAuthUrl } from "@/lib/onboarding";
import { normalizeCode } from "@/lib/secondFactor";

/** The password is kept in memory this long while the code is asked (ADR 0049 section 3.6). */
export const IDLE_MS = 5 * 60 * 1000;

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
  const { auth, account, common, second } = useT();
  const t = auth.login;
  const params = useSearchParams();
  const next = safeNext(params.get("next"));
  // ADR 0049 section 1.4: a deleted account arrives as /login?deleted=1; the line shows once (the mark leaves the address at once, so a reload is clean)
  const [deleted] = useState(() => params.get("deleted") === "1");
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
  const [step, setStep] = useState<"password" | "code">("password");
  const [recovery, setRecovery] = useState(false);
  const [code, setCode] = useState("");
  const [touch, setTouch] = useState(0); // every tap in the code step restarts the 5 minutes
  const [focusTick, setFocusTick] = useState(0);
  const codeField = useRef<HTMLInputElement>(null);
  const passwordField = useRef<HTMLInputElement>(null);
  const [emptied, setEmptied] = useState(0); // counts the times the page emptied the password: the next thing to do is type it (#200)

  /** Empties the password and puts the cursor in it, after a refusal or a step back. */
  function clearPassword() {
    setPassword("");
    setEmptied((n) => n + 1);
  }

  useEffect(() => {
    if (!deleted) return;
    const url = new URL(window.location.href);
    url.searchParams.delete("deleted");
    window.history.replaceState(null, "", url.pathname + url.search + url.hash);
  }, [deleted]);

  // An expired session ends here without a logout: the last person's function set must not outlive it (E57).
  useEffect(() => {
    resetFunctions();
    resetSyncFailure(); // nor a failed refresh of the last person (ADR 0048 R30)
    forgetLastStatus();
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

  // The second step (ADR 0049 section 3.6, the login step table). The password stays in this component's memory while the code is asked and goes after
  // success, "Terug", leaving, and 5 minutes without a tap.
  useEffect(() => {
    if (step !== "code") return;
    const id = setTimeout(() => {
      if (inFlight.current) return; // an answer is on its way: it ends the step itself (a refusal restarts these minutes, a success leaves the page)
      setStep("password");
      clearPassword();
      setCode("");
      setRecovery(false);
      setError(second.expired);
    }, IDLE_MS);
    return () => clearTimeout(id);
  }, [step, touch, second.expired]);

  useEffect(() => {
    if (step === "code") codeField.current?.focus();
  }, [step, recovery, focusTick]);

  useEffect(() => {
    if (emptied > 0) passwordField.current?.focus();
  }, [emptied]);

  function submit(e: FormEvent) {
    e.preventDefault();
    if (step === "code") return submitCode();
    void attempt(username, password, "form");
  }

  function submitCode() {
    if (inFlight.current) return; // busy: nothing
    setTouch((n) => n + 1);
    const value = normalizeCode(code);
    if (value === "") {
      setError(second.empty);
      setFocusTick((n) => n + 1);
      return;
    }
    void attempt(username, password, "form", value);
  }

  /** "Terug": the first step again, the password gone. While a login is on its way it does nothing. */
  function back() {
    if (inFlight.current) return;
    setStep("password");
    clearPassword();
    setCode("");
    setRecovery(false);
    setError(null);
  }

  function swapField() {
    if (inFlight.current) return;
    setTouch((n) => n + 1);
    setRecovery((r) => !r);
    setCode("");
    setError(null);
  }

  /** The refusals of the form login. `sentCode`: the call carried a code. Returns true when it was handled here. */
  function refused(err: unknown, sentCode: boolean): boolean {
    const c = err instanceof ApiError ? err.code : null;
    if (!sentCode && c === "SECOND_FACTOR_REQUIRED") {
      setStep("code"); // nobody has to know beforehand: the same page asks for the code, name and password stay
      setCode("");
      setError(null);
      setTouch((n) => n + 1);
      return true;
    }
    if (!sentCode && (c === "SECOND_FACTOR_INVALID" || c === "SECRETS_KEY_MISSING")) {
      clearPassword(); // the code was typed behind the password (ADR 0049 section 3.3): the same step, and what was wrong
      setError(c === "SECOND_FACTOR_INVALID" ? second.wrong : second.serverKey);
      return true;
    }
    if (!sentCode) return false;
    setTouch((n) => n + 1);
    if (c === "SECOND_FACTOR_INVALID") {
      setCode("");
      setError(recovery ? second.wrongRecovery : second.wrong);
      setFocusTick((n) => n + 1);
    } else if (c === "INVALID_CREDENTIALS" || c === "SECOND_FACTOR_NOT_STARTED") {
      setStep("password"); // the password changed meanwhile, or the start expired: the first step with today's words
      clearPassword();
      setCode("");
      setRecovery(false);
      setError(c === "INVALID_CREDENTIALS" ? loginErrorText(err, t) : second.expired);
    } else if (c === "SECRETS_KEY_MISSING") {
      setCode("");
      setRecovery(true); // the phone's code cannot be checked: the recovery field opens
      setError(second.serverKey);
      setFocusTick((n) => n + 1);
    } else if (err instanceof ApiError && err.status === null) {
      setCode(""); // no network: everything stays except the code
      setError(loginErrorText(err, t));
    } else {
      setCode(""); // after every attempt the code is gone: it is single-use whatever the answer was
      setError(loginErrorText(err, t)); // 429 and anything else: today's words, the step stays
    }
    return true;
  }

  /** "Probeer de demo" (ADR 0044 D11): the announced account through the same login call; the fields are left as they are. */
  const tryDemo = () => {
    if (demo) void attempt(demo.username, demo.password, "demo");
  };

  async function attempt(name: string, secret: string, from: "form" | "demo", codeValue?: string) {
    if (inFlight.current) return; // a double tap sends one login
    inFlight.current = true;
    setVia(from);
    // The demo's line is its own: a typed-login error above the Primary stays exactly as it was (ADR 0044 D17d).
    setDemoFailed(false);
    if (from === "form") setError(null);
    try {
      await login(name, secret, codeValue);
    } catch (err) {
      // Any failed demo attempt (401, 429, network error ...) is the demo's fault, never a login error the person did not cause.
      if (from === "demo") setDemoFailed(true);
      else if (!refused(err, codeValue !== undefined)) {
        setError(loginErrorText(err, t));
        clearPassword();
      }
      setVia(null);
      inFlight.current = false;
      return;
    }
    setPassword(""); // the password goes after success
    setCode("");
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
        <h1 id="auth-title">{step === "code" ? second.loginTitle : t.title}</h1>
        {step === "password" && <p className="auth-intro">{t.intro}</p>}
        {step === "password" && deleted && (
          <p className="auth-notice auth-notice-ok" role="status">
            {account.delete.done}
          </p>
        )}
        {step === "password" && demo && (
          <p className="auth-demo-note" id="auth-demo-note">
            {auth.demo.note}
          </p>
        )}
        {step === "code" && (
          <div className="auth-field">
            <label htmlFor="auth-code">{recovery ? second.recoveryCode : second.code}</label>
            <input
              id="auth-code"
              ref={codeField}
              name="code"
              type="text"
              inputMode={recovery ? "text" : "numeric"}
              autoComplete={recovery ? "off" : "one-time-code"}
              autoCapitalize={recovery ? "characters" : "none"}
              autoCorrect="off"
              spellCheck={false}
              value={code}
              onChange={(e) => {
                setCode(e.target.value);
                setTouch((n) => n + 1);
              }}
            />
          </div>
        )}
        {step === "password" && (<>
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
            ref={passwordField}
            aria-describedby={error ? "auth-login-error" : undefined}
            name="password"
            type="password"
            autoComplete="current-password"
            required
            value={password}
            onChange={(e) => setPassword(e.target.value)}
          />
        </div>
        </>)}
        {error && (
          <p className="auth-error" role="alert" id="auth-login-error">
            {error}
          </p>
        )}
        {/* aria-disabled, never disabled: the tapped button keeps the focus while busy (a refusal moves it to the emptied field); inFlight stops a second request */}
        <button type="submit" className="ui-btn" aria-disabled={busy || undefined}>
          {via === "form" ? t.submitting : t.submit}
        </button>
        {step === "code" && (
          <>
            <button type="button" className="auth-link" aria-disabled={busy || undefined} onClick={swapField}>
              {recovery ? second.usePhone : second.useRecovery}
            </button>
            <button type="button" className="auth-link" aria-disabled={busy || undefined} onClick={back}>
              {second.back}
            </button>
          </>
        )}
        {step === "password" && demo && (
          <button type="button" className="ui-btn2" aria-disabled={busy || undefined} aria-describedby="auth-demo-note" onClick={tryDemo}>
            {via === "demo" ? t.submitting : auth.demo.try}
          </button>
        )}
        {step === "password" && demo && demoFailed && (
          <p className="auth-error" role="alert">
            {auth.demo.unreachable}
          </p>
        )}
      </form>
    </main>
  );
}
