"use client";

import { useEffect, useRef, useState, type FormEvent } from "react";
import { useT } from "@/components/i18n/LangProvider";
import { useKeyedRead } from "@/components/useKeyedRead";
import { accountErrorText } from "@/lib/account";
import { ApiError } from "@/lib/api";
import { nav } from "@/lib/authRedirect";
import { fill } from "@/lib/planWords";
import {
  CODES_FILE,
  canCopy,
  codesFileText,
  confirmSecondFactor,
  copyText,
  fileSaver,
  getSecondFactor,
  groupsOfFour,
  newRecoveryCodes,
  normalizeCode,
  setupSecondFactor,
  turnOffSecondFactor,
  type SecondFactor,
} from "@/lib/secondFactor";
import { dateText } from "@/lib/sessions";
import { QrCode } from "./QrCode";
import { SettingsLoadError, SettingsSkeleton } from "./SettingsSkeleton";
import { useStepGate } from "./useStepGate";
import "@/components/auth/auth.css";
import "./own-data.css";

/**
 * Instellingen > Account > Tweede stap (ADR 0049 section 3.6). Off: intro, password, "Tweede stap instellen"; then in the same place the scan step, the
 * code, and the ten recovery codes, shown once. On: since when, how many codes are left, "Nieuwe herstelcodes maken" and "Tweede stap uitzetten", each
 * asking password and code. The secret, the codes and the password live in this component's memory only: not in the address, the title, a store or a log.
 */
export function SecondStepSettings() {
  const gate = useStepGate();
  const { account } = useT();
  if (gate.state === "failed") return <SettingsLoadError message={accountErrorText(gate.error, account)} onRetry={gate.retry} />;
  if (gate.state === "loading") return <SettingsSkeleton rows={3} />;
  if (gate.state === "hidden") return null; // login off, or a password change is due: no page
  return <SecondStepBody />;
}

type Phase = { kind: "idle" } | { kind: "scan"; secret: string; uri: string } | { kind: "codes"; codes: string[] };
type Panel = "newCodes" | "turnOff" | null;

const codeCountText = (n: number, t: ReturnType<typeof useT>["second"]): string =>
  n === 0 ? t.codesNone : n === 1 ? t.codesOne : n <= 3 ? fill(t.codesFew, { n }) : fill(t.codesLeft, { n });

function SecondStepBody() {
  const { second: t, account, admin } = useT();
  const { outcome, retry } = useKeyedRead("second", getSecondFactor);
  const [fresh, setFresh] = useState<SecondFactor | null>(null);
  const [phase, setPhase] = useState<Phase>({ kind: "idle" });
  const [panel, setPanel] = useState<Panel>(null);
  const [password, setPassword] = useState("");
  const [code, setCode] = useState("");
  const [busy, setBusy] = useState(false);
  const [line, setLine] = useState<string | null>(null);
  const [unseen, setUnseen] = useState(false); // codes were made that this page never showed (ADR 0049 section 3.6): second.codesUnseen
  const [copied, setCopied] = useState<"key" | "codes" | null>(null);
  const [noApp, setNoApp] = useState<string | null>(null); // the scan step (its uri) whose link opened no app
  const [linkTaps, setLinkTaps] = useState(0);
  const [leave, setLeave] = useState<{ href: string | null } | null>(null);
  const alive = useRef(true);
  const running = useRef(false);
  const reads = useRef(0);
  const guardPushed = useRef(false);
  const leaving = useRef(false); // "Ik heb ze bewaard" was chosen in the question: the guard must not ask a second time
  const codeField = useRef<HTMLInputElement>(null);
  const stepRef = useRef<HTMLDivElement>(null);
  const statusRef = useRef<HTMLParagraphElement>(null); // the state's own line: where the focus goes when a step ends (never to body)
  const [focusTick, setFocusTick] = useState(0);
  const leaveRef = useRef<HTMLDivElement>(null);
  const kind = phase.kind;

  useEffect(() => {
    alive.current = true;
    return () => {
      alive.current = false;
    };
  }, []);

  useEffect(() => {
    // a new step takes the focus (the scan step and the codes), so a screen reader starts at its words
    if (kind !== "idle") stepRef.current?.focus();
  }, [kind]);

  useEffect(() => {
    // a step that ended (codes saved, turned off) leaves its focused element behind: the focus goes to the state's line
    if (focusTick > 0) statusRef.current?.focus();
  }, [focusTick]);

  useEffect(() => {
    // second.noApp is for the person whose phone opened no app: the tap on the link left the page visible for 1.5 s
    if (phase.kind !== "scan" || linkTaps === 0) return;
    const uri = phase.uri;
    const timer = window.setTimeout(() => {
      if (document.visibilityState === "visible") setNoApp(uri);
    }, 1500);
    return () => window.clearTimeout(timer);
  }, [phase, linkTaps]);

  useEffect(() => {
    if (leave) leaveRef.current?.querySelector<HTMLElement>("button")?.focus(); // "Terug naar de codes" first
  }, [leave]);

  useEffect(() => {
    // The codes are shown once: leaving asks first (ADR 0049 section 3.6). A reload or closing the tab gets the browser's own question, the back button
    // and a link of the page get ours. Nothing of this stays after the codes are done.
    if (kind !== "codes") return;
    leaving.current = false;
    if (!guardPushed.current) {
      window.history.pushState(null, "", window.location.href);
      guardPushed.current = true;
    }
    const onUnload = (e: BeforeUnloadEvent) => {
      if (leaving.current) return; // the clean-up of this effect runs after the navigation below has begun
      e.preventDefault();
      e.returnValue = "";
    };
    const onPop = () => {
      if (leaving.current) return;
      window.history.pushState(null, "", window.location.href);
      setLeave({ href: null });
    };
    const onClick = (e: MouseEvent) => {
      const a = e.target instanceof Element ? e.target.closest("a[href]") : null;
      if (!a || a.hasAttribute("download") || a.getAttribute("target") === "_blank" || e.metaKey || e.ctrlKey || e.shiftKey || e.button !== 0) return;
      e.preventDefault();
      e.stopPropagation();
      setLeave({ href: a.getAttribute("href") });
    };
    window.addEventListener("beforeunload", onUnload);
    window.addEventListener("popstate", onPop);
    document.addEventListener("click", onClick, true);
    return () => {
      window.removeEventListener("beforeunload", onUnload);
      window.removeEventListener("popstate", onPop);
      document.removeEventListener("click", onClick, true);
    };
  }, [kind]);

  const view: SecondFactor | null = fresh ?? (outcome !== null && !("ok" in outcome) ? outcome : null);
  if (outcome === null) return <SettingsSkeleton rows={3} />;
  if (view === null) return <SettingsLoadError message={accountErrorText((outcome as { error: unknown }).error, account)} onRetry={retry} />;

  /** The state of the server again; the newest read wins and a read after leaving the page is dropped. */
  async function reread(quiet = false): Promise<SecondFactor | null> {
    if (!alive.current) return null;
    const mine = ++reads.current;
    try {
      const next = await getSecondFactor();
      if (alive.current && reads.current === mine) {
        setFresh(next);
        if (!next.on) setUnseen(false); // off: there are no codes to miss
        return next;
      }
    } catch (err) {
      if (!quiet && alive.current && reads.current === mine) setLine(accountErrorText(err, account));
    }
    return null;
  }

  /** The answer of a write that made codes is unclear: no answer, a 5xx, or a 200 without codes. A refusal (401, 429, any 4xx) made none. */
  const unclear = (err: unknown) => !(err instanceof ApiError) || err.status === null || err.status < 300 || (err.status >= 500 && err.code === null);

  /** `confirm` got no usable answer: read the state. On: the step is on and its codes were never seen. Still off (or unreadable): the scan step stays. */
  async function lostConfirm(err: unknown) {
    const next = await reread(true);
    if (!alive.current) return;
    if (next?.on) {
      setPhase({ kind: "idle" });
      setPanel(null);
      forget();
      setUnseen(true);
    } else setLine(accountErrorText(err, account));
  }

  const forget = () => {
    setPassword("");
    setCode("");
  };
  const wrongCode = () => {
    setCode("");
    setLine(t.wrong);
    codeField.current?.focus();
  };

  /** One write at a time; `run` returns when the answer was handled, and the password is gone after every attempt. */
  async function write(run: () => Promise<void>, onError: (err: unknown) => void | Promise<void>) {
    if (running.current) return;
    running.current = true;
    setBusy(true);
    setLine(null);
    try {
      await run();
    } catch (err) {
      if (alive.current) await onError(err); // the button stays busy while a re-read in the handler runs
    } finally {
      running.current = false;
      if (alive.current) {
        setPassword("");
        setBusy(false);
      }
    }
  }
  const codeOf = (err: unknown) => (err instanceof ApiError ? err.code : null);
  /** The refusals every form shares: the state moved on (409 ON or OFF): read it again; a wrong code empties the field. */
  function common(err: unknown, fallback: (e: unknown) => void) {
    const c = codeOf(err);
    if (c === "SECOND_FACTOR_ON" || c === "SECOND_FACTOR_OFF") {
      setPhase({ kind: "idle" });
      setPanel(null);
      forget();
      void reread();
    } else if (c === "SECOND_FACTOR_INVALID") wrongCode();
    else fallback(err);
  }

  function start(e: FormEvent) {
    e.preventDefault();
    if (password === "") return;
    void write(
      async () => {
        const s = await setupSecondFactor(password);
        if (alive.current) {
          setCopied(null);
          setPhase({ kind: "scan", secret: s.secret, uri: s.otpauthUri });
        }
      },
      (err) => common(err, (x) => setLine(codeOf(x) === "SECRETS_KEY_MISSING" ? t.noKey : accountErrorText(x, account))),
    );
  }

  function turnOn(e: FormEvent) {
    e.preventDefault();
    const value = normalizeCode(code);
    if (value === "") {
      setLine(t.empty);
      codeField.current?.focus();
      return;
    }
    void write(
      async () => {
        const codes = await confirmSecondFactor(value);
        if (alive.current) {
          setCode("");
          setCopied(null);
          // the step is on from this moment: the view says so at once (the re-read after "Ik heb ze bewaard" only confirms it), so the setup form never flashes back
          setFresh({ on: true, since: new Date().toISOString(), recoveryCodesLeft: codes.length });
          setPhase({ kind: "codes", codes });
        }
      },
      (err) => {
        if (codeOf(err) === "SECOND_FACTOR_ON") {
          // the step is on and this page never showed its codes; say so even when the re-read below fails (since and the count unknown: -1 draws no count)
          setUnseen(true);
          setFresh({ on: true, since: null, recoveryCodesLeft: -1 });
        } else if (unclear(err)) return lostConfirm(err);
        common(err, (x) => {
          if (codeOf(x) === "SECOND_FACTOR_NOT_STARTED") {
            setPhase({ kind: "idle" }); // the secret expired: start again
            forget();
          }
          setLine(codeOf(x) === "SECRETS_KEY_MISSING" ? t.noKey : accountErrorText(x, account));
        });
      },
    );
  }

  function submitPanel(e: FormEvent, which: "newCodes" | "turnOff") {
    e.preventDefault();
    const value = normalizeCode(code);
    if (password === "") return;
    if (value === "") {
      setLine(t.empty);
      codeField.current?.focus();
      return;
    }
    void write(
      async () => {
        if (which === "newCodes") {
          const codes = await newRecoveryCodes(password, value);
          if (alive.current) {
            setCode("");
            setPanel(null);
            setCopied(null);
            setUnseen(false); // new codes are shown now
            if (view !== null) setFresh({ ...view, recoveryCodesLeft: codes.length });
            setPhase({ kind: "codes", codes });
          }
        } else {
          await turnOffSecondFactor(password, value);
          forget();
          setPanel(null);
          await reread(); // drops itself when the page was left meanwhile
          if (alive.current) setFocusTick((n) => n + 1);
        }
      },
      (err) =>
        common(err, (x) => {
          if (which === "newCodes" && unclear(x)) setUnseen(true); // the old codes may be dead, the new ones never arrived
          setLine(accountErrorText(x, account));
        }),
    );
  }

  async function copy(what: "key" | "codes", text: string) {
    if (await copyText(text)) if (alive.current) setCopied(what);
  }

  function done() {
    setPhase({ kind: "idle" });
    setLeave(null);
    guardPushed.current = false;
    setFocusTick((n) => n + 1);
    void reread();
  }

  const codeInput = (id: string) => (
    <div className="auth-field">
      <label htmlFor={id}>{t.code}</label>
      <input
        id={id}
        ref={codeField}
        name="code"
        type="text"
        inputMode="numeric"
        autoComplete="one-time-code"
        autoCapitalize="characters"
        autoCorrect="off"
        spellCheck={false}
        value={code}
        onChange={(e) => setCode(e.target.value)}
      />
    </div>
  );
  const passwordInput = (id: string) => (
    <div className="auth-field">
      <label htmlFor={id}>{account.password}</label>
      <input id={id} name="password" type="password" autoComplete="current-password" required value={password} onChange={(e) => setPassword(e.target.value)} />
    </div>
  );
  const lineEl = line && (
    <p className="auth-notice auth-notice-error od-line" role="alert">
      {line}
    </p>
  );

  let body;
  if (phase.kind === "scan") {
    body = (
      <div ref={stepRef} tabIndex={-1} role="group" className="sf-step" aria-label={t.scan}>
        <p className="od-text">{t.scan}</p>
        <QrCode text={phase.uri} alt={t.qrAlt} />
        <p className="od-text">
          <a className="sf-open" href={phase.uri} onClick={() => setLinkTaps((n) => n + 1)}>
            {t.openApp}
          </a>
        </p>
        {noApp === phase.uri && (
          <p className="od-text od-note" role="status">
            {t.noApp}
          </p>
        )}
        <div className="sf-keybox">
          <p className="od-text od-note">{t.keyLabel}</p>
          <p className="sf-key" data-testid="second-key">
            {groupsOfFour(phase.secret).map((g, i) => (
              <span key={i} className="sf-group">
                {g}
              </span>
            ))}
          </p>
          {canCopy() && (
            <button type="button" className="st-outline" onClick={() => void copy("key", phase.secret)}>
              {t.copy}
            </button>
          )}
          {copied === "key" && (
            <span className="od-note" role="status">
              {t.copied}
            </span>
          )}
        </div>
        <form className="od-form" onSubmit={turnOn} aria-label={t.turnOn}>
          {codeInput("sf-code")}
          {lineEl}
          {line === t.wrong && <p className="od-text od-note">{t.clock}</p>}
          <div className="od-actions">
            <button type="submit" className="ui-btn2" disabled={busy} aria-busy={busy || undefined}>
              {t.turnOn}
            </button>
          </div>
        </form>
      </div>
    );
  } else if (phase.kind === "codes") {
    body = (
      <div ref={stepRef} tabIndex={-1} role="group" className="sf-step" aria-labelledby="sf-codes-h">
        <h2 id="sf-codes-h" className="sf-h">
          {t.codesTitle}
        </h2>
        <p className="od-text">{t.codesIntro}</p>
        <ol className="sf-codes">
          {phase.codes.map((c) => (
            <li key={c}>{c}</li>
          ))}
        </ol>
        <div className="od-actions">
          {canCopy() && (
            <button type="button" className="st-outline" onClick={() => void copy("codes", codesFileText(phase.codes))}>
              {t.copy}
            </button>
          )}
          <button type="button" className="st-outline" onClick={() => fileSaver.save(CODES_FILE, codesFileText(phase.codes))}>
            {t.saveFile}
          </button>
          <button type="button" className="ui-btn2" onClick={done}>
            {t.codesDone}
          </button>
        </div>
        {copied === "codes" && (
          <p className="od-note" role="status">
            {t.copied}
          </p>
        )}
      </div>
    );
  } else if (!view.on) {
    body = (
      <form className="od-form" onSubmit={start} aria-label={t.start}>
        <p ref={statusRef} tabIndex={-1} className="od-text">
          {t.intro}
        </p>
        <p className="od-text od-note">{t.oldApps}</p>
        {passwordInput("sf-password")}
        {lineEl}
        <div className="od-actions">
          <button type="submit" className="ui-btn2" disabled={busy} aria-busy={busy || undefined}>
            {t.start}
          </button>
        </div>
      </form>
    );
  } else {
    body = (
      <div className="od-form">
        <p className="od-text">{view.since === null ? "" : fill(t.onSince, { date: dateText(view.since) })}</p>
        <p ref={statusRef} tabIndex={-1} className="od-text">
          {view.recoveryCodesLeft < 0 ? "" : codeCountText(view.recoveryCodesLeft, t)}
        </p>
        {unseen && (
          <p className="auth-notice auth-notice-error od-line" role="status">
            {t.codesUnseen}
          </p>
        )}
        {panel === null && lineEl}
        <button type="button" className="auth-row sf-row" aria-expanded={panel === "newCodes"} onClick={() => { forget(); setLine(null); setPanel(panel === "newCodes" ? null : "newCodes"); }}>
          {t.newCodes}
        </button>
        {panel === "newCodes" && (
          <form className="od-form" onSubmit={(e) => submitPanel(e, "newCodes")} aria-label={t.newCodes}>
            <p className="od-text od-note">{t.newCodesNote}</p>
            {passwordInput("sf-password")}
            {codeInput("sf-code")}
            {lineEl}
            <div className="od-actions">
              <button type="submit" className="ui-btn2" disabled={busy} aria-busy={busy || undefined}>
                {t.newCodes}
              </button>
            </div>
          </form>
        )}
        <button type="button" className="auth-row sf-row" aria-expanded={panel === "turnOff"} onClick={() => { forget(); setLine(null); setPanel(panel === "turnOff" ? null : "turnOff"); }}>
          {t.turnOff}
        </button>
        {panel === "turnOff" && (
          <form className="st-confirm od-form" onSubmit={(e) => submitPanel(e, "turnOff")} aria-label={t.turnOff} role="alertdialog">
            <p className="od-consequence">{t.turnOffConfirm}</p>
            {passwordInput("sf-password")}
            {codeInput("sf-code")}
            {lineEl}
            <div className="od-confirm-actions">
              <button type="button" className="ui-btn2" disabled={busy} onClick={() => { forget(); setLine(null); setPanel(null); }}>
                {admin.users.extra.cancel}
              </button>
              <button type="submit" className="st-outline" disabled={busy} aria-busy={busy || undefined}>
                {t.turnOffVerb}
              </button>
            </div>
          </form>
        )}
      </div>
    );
  }

  return (
    <div className="ui-panel sf-page" data-state="ready">
      {leave && (
        <div ref={leaveRef} className="st-confirm" role="alertdialog" aria-label={t.codesTitle}>
          <p className="od-consequence">{t.codesLeave}</p>
          <div className="od-confirm-actions">
            <button type="button" className="ui-btn2" onClick={() => setLeave(null)}>
              {t.codesStay}
            </button>
            <button
              type="button"
              className="st-outline"
              onClick={() => {
                const href = leave.href;
                leaving.current = true;
                done();
                if (href === null) window.history.go(-2);
                else nav.to(href);
              }}
            >
              {t.codesDone}
            </button>
          </div>
        </div>
      )}
      {body}
    </div>
  );
}
