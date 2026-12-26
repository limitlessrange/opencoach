"use client";

import { useEffect, useRef, useState, type FormEvent } from "react";
import { useT } from "@/components/i18n/LangProvider";
import { Disclosure } from "@/components/ui/Disclosure";
import { Track } from "@/components/ui/Track";
import { answerGarmin, ApiError, GARMIN_CONNECTED, isDemoRefusal, saveKey, triggerSync, type FunctionsView } from "@/lib/api";
import { refreshFunctions } from "@/lib/functions";
import { TOKEN_URL } from "@/components/GarminConnectionCard";

type Answer = "YES" | "NO";

/**
 * Flow step 1 (ADR 0033 section 2.3, D94). The sub-state is derived from the functions view: CONNECTED -> the result line
 * and "Verder"; answer NO -> "Zonder Garmin"; answer YES (PENDING) -> the facts and the key form; no answer -> the track
 * alone. The key lives in this form's state only until the request answers; after a saved key `POST /api/sync` follows
 * without a second tap (202 and 409 are both success), and there is no auto-advance.
 */
export function GarminStep({ view, onNext, onLater, busy: parentBusy }: { view: FunctionsView; onNext: () => void; onLater: () => void; busy: boolean }) {
  const { onboarding, settings, auth } = useT();
  const o = onboarding.words;
  const c = settings.connection;
  const [answerLine, setAnswerLine] = useState<string | null>(null);
  const [keyError, setKeyError] = useState<string | null>(null);
  const [syncNote, setSyncNote] = useState<string | null>(null);
  const [apiKey, setApiKey] = useState("");
  const [expiresOn, setExpiresOn] = useState("");
  const [busy, setBusy] = useState(false);
  // the store's re-read after the key write is asynchronous: the person has just connected, whatever the view still says
  const [saved, setSaved] = useState(false);
  const field = useRef<HTMLInputElement>(null);
  const failedFocus = useRef(false);
  const next = useRef<HTMLButtonElement>(null);

  // W7: the key form unmounts when the key is accepted; focus goes to the new Primary, not to <body>
  useEffect(() => {
    if (saved) next.current?.focus();
  }, [saved]);

  useEffect(() => {
    if (keyError && failedFocus.current) {
      failedFocus.current = false;
      field.current?.focus();
    }
  }, [keyError]);

  const connected = saved || view.garmin === "CONNECTED";
  const answer: Answer | null = connected ? "YES" : view.garminAnswer === "NO" || view.garmin === "NONE" ? "NO" : view.garminAnswer === "YES" ? "YES" : null;

  const errorText = (e: unknown): string => (e instanceof ApiError ? (e.status === null ? settings.unreachable : e.message) : settings.somethingWrong);

  async function pick(a: Answer) {
    setAnswerLine(null);
    try {
      await answerGarmin(a); // the 200 view is in the store
    } catch (e) {
      if (e instanceof ApiError && e.code === GARMIN_CONNECTED) {
        setAnswerLine(o["fn.error.GARMIN_CONNECTED"]);
        await refreshFunctions();
      } else {
        setAnswerLine(isDemoRefusal(e) ? auth.demo.readOnly : o["fn.saveFailed"]);
        void refreshFunctions(); // the server may have stored it
      }
    }
  }

  async function connect(e: FormEvent) {
    e.preventDefault();
    setBusy(true);
    setKeyError(null);
    setSyncNote(null);
    const key = apiKey;
    setApiKey(""); // never kept beyond the request
    try {
      await saveKey(key, expiresOn || undefined);
    } catch (err) {
      failedFocus.current = true;
      setKeyError(errorText(err));
      setBusy(false);
      return;
    }
    setSaved(true);
    setExpiresOn("");
    try {
      const r = await triggerSync(); // once, without a second tap: STARTED and ALREADY_RUNNING are both success
      if (r.result === "DISABLED") setSyncNote(c.syncDisabled(r.reason));
    } catch (err) {
      setSyncNote(errorText(err));
    }
    setBusy(false);
  }

  return (
    <>
      {!connected && <p className="ob-lede">{o["garmin.ask.lede"]}</p>}
      {!connected && (
        <Track<Answer>
          label={o["garmin.title"]}
          value={answer}
          onSelect={(a) => void pick(a)}
          options={[
            { value: "YES", label: o["garmin.yes"] },
            { value: "NO", label: o["garmin.no"] },
          ]}
        />
      )}
      {answerLine && (
        <p className="ob-line" role="alert">
          {answerLine}
        </p>
      )}
      {connected && (
        <>
          <p className="ob-result" role="status">
            {o["garmin.ok"]}
          </p>
          {syncNote && (
            <p className="ob-line" role="alert">
              {syncNote}
            </p>
          )}
          <div className="ob-actions">
            <button ref={next} type="button" className="wk-primary ob-primary" disabled={parentBusy} onClick={onNext}>
              {o["garmin.next"]}
            </button>
          </div>
        </>
      )}
      {!connected && answer === "YES" && (
        <section className="ob-swap" aria-label={o["garmin.name"]}>
          <p className="ob-lede">{o["garmin.lede"]}</p>
          <dl className="ob-facts">
            {(["read", "own", "hidden", "revoke"] as const).map((k) => (
              <div key={k}>
                <dt>{o[`garmin.fact.${k}.label`]}</dt>
                {/* on the web the key has its own card, Garmin-koppeling, and is not under Koppelingen (ADR 0033 §12, the `.web` rows) */}
                <dd>{o[`garmin.fact.${k === "revoke" ? "revoke.web" : k}`]}</dd>
              </div>
            ))}
          </dl>
          <form className="ob-form" onSubmit={(e) => void connect(e)}>
            <div className="cs-field">
              <label htmlFor="ob-key">{c.keyLabel}</label>
              <input
                id="ob-key"
                ref={field}
                name="garminKey"
                type="password"
                autoComplete="new-password"
                spellCheck={false}
                aria-invalid={keyError ? true : undefined}
                aria-describedby={keyError ? "ob-key-err" : undefined}
                value={apiKey}
                onChange={(e) => setApiKey(e.target.value)}
              />
              {keyError && (
                <p id="ob-key-err" className="cs-err" role="alert">
                  {keyError}
                </p>
              )}
            </div>
            <div className="cs-field">
              <label htmlFor="ob-expiry">{c.expiryLabel}</label>
              <input id="ob-expiry" name="expiresOn" type="date" value={expiresOn} onChange={(e) => setExpiresOn(e.target.value)} />
            </div>
            <Disclosure summary={o["garmin.how"]}>
              <p className="ob-lede">
                {c.hintBefore}
                <a href={TOKEN_URL} target="_blank" rel="noopener noreferrer">
                  {c.hintLink}
                </a>
                {c.hintAfter}
              </p>
            </Disclosure>
            <div className="ob-actions">
              <button type="submit" className="wk-primary ob-primary" disabled={busy || apiKey === ""}>
                {o["garmin.connect"]}
              </button>
              <button type="button" className="wk-textbtn ob-plain" disabled={busy || parentBusy} onClick={onLater}>
                {o["garmin.later"]}
              </button>
            </div>
          </form>
        </section>
      )}
      {!connected && answer === "NO" && (
        <section className="ob-swap" aria-labelledby="ob-nogarmin-h">
          <h2 id="ob-nogarmin-h" className="ob-h2">
            {o["nogarmin.title"]}
          </h2>
          <dl className="ob-facts">
            <div>
              <dt>{o["nogarmin.works.label"]}</dt>
              <dd>{o["nogarmin.works"]}</dd>
            </div>
            <div>
              <dt>{o["nogarmin.not.label"]}</dt>
              <dd>{o["nogarmin.not"]}</dd>
            </div>
          </dl>
          <p className="ob-sub">{o["nogarmin.later.web"]}</p>
          <div className="ob-actions">
            <button type="button" className="wk-primary ob-primary" disabled={parentBusy} onClick={onNext}>
              {o["nogarmin.next"]}
            </button>
          </div>
        </section>
      )}
    </>
  );
}
