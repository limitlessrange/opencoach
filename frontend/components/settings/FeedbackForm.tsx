"use client";

import { useEffect, useId, useRef, useState } from "react";
import { useT } from "@/components/i18n/LangProvider";
import { previewSrc } from "@/components/ui/PhotoAttach";
import { DEMO_READ_ONLY, getFeedback, sendFeedback, type FeedbackInfo, type FeedbackProblem } from "@/lib/api";
import { lastPage } from "@/lib/lastPage";
import { PhotoInvalidError, readPhoto, type PhotoBody } from "@/lib/photo";
import { appVersion } from "@/lib/version";
import "./coach-settings.css";
import "./feedback.css";

/** ADR 0032 section 2: at most 2000 UTF-16 code units, counted the way the server counts them. */
export const MAX_TEXT = 2000;
/** The counter is announced politely only from here (section 9). */
const ANNOUNCE_FROM = 1900;

const fill = (s: string, vars: Record<string, string | number>) => s.replace(/\{(\w+)\}/g, (m, k: string) => (k in vars ? String(vars[k]) : m));

/** What goes to the server: `\r\n` becomes `\n`, control characters other than `\n` and `\t` go, then trimmed (ADR 0032 section 2). */
const clean = (s: string) => s.replace(/\r\n?/g, "\n").replace(/[\u0000-\u0008\u000b\u000c\u000e-\u001f\u007f]/g, "").trim();

/**
 * ADR 0032 section 9 (D88): Instellingen > Feedback geven. The text and the screenshot live in component state only
 * (never web storage); every error keeps both; a 204 replaces the form by the sent line.
 */
export function FeedbackForm() {
  const { feedback, auth } = useT();
  const w = feedback.words;
  const field = useId();
  const [info, setInfo] = useState<FeedbackInfo | null>(null);
  const [text, setText] = useState("");
  const [shot, setShot] = useState<PhotoBody | null>(null);
  const [preparing, setPreparing] = useState(false);
  const [sending, setSending] = useState(false);
  const [sent, setSent] = useState(false);
  const [error, setError] = useState<FeedbackProblem | null>(null);
  const picker = useRef<HTMLInputElement>(null);
  const sentLine = useRef<HTMLParagraphElement>(null);

  useEffect(() => {
    let live = true;
    void getFeedback().then((i) => live && setInfo(i));
    return () => {
      live = false;
    };
  }, []);
  useEffect(() => {
    if (sent) sentLine.current?.focus();
  }, [sent]);

  if (!info) return <div className="ui-skel fb-skel" aria-busy="true" />;

  const busy = sending || preparing;
  const canSend = clean(text).length > 0 && !busy;
  const n = text.length;

  async function pick(file: File | undefined) {
    if (!file) return;
    setPreparing(true);
    setError(null);
    try {
      setShot(await readPhoto(file));
    } catch (e) {
      if (!(e instanceof PhotoInvalidError)) console.error(e);
      setError("PHOTO_INVALID");
    } finally {
      setPreparing(false);
    }
  }

  async function submit() {
    if (!canSend) return;
    setSending(true);
    setError(null);
    const result = await sendFeedback({ text: clean(text), page: lastPage(), appVersion: appVersion(), ...(shot ? { screenshot: shot } : {}) });
    setSending(false);
    if (result === undefined) {
      setSent(true);
      return;
    }
    if (result === "PHOTO_INVALID") setShot(null);
    setError(result);
  }

  function again() {
    setText("");
    setShot(null);
    setError(null);
    setSent(false);
  }

  if (sent) {
    return (
      <div className="cs-page fb-page">
        <p ref={sentLine} className="fb-sent" tabIndex={-1} role="status">
          {w["feedback.sent"]}
        </p>
        <button type="button" className="ui-btn2 fb-again" onClick={again}>
          {w["feedback.again"]}
        </button>
      </div>
    );
  }

  const errorText = (code: FeedbackProblem) =>
    code === DEMO_READ_ONLY ? auth.demo.readOnly : fill(w[`feedback.error.${code}`], { limit: info.dailyLimit });
  const announce = n >= ANNOUNCE_FROM;

  return (
    <form
      className="cs-page fb-page"
      onSubmit={(e) => {
        e.preventDefault();
        void submit();
      }}
    >
      <p className="cs-hint fb-intro">{w["feedback.intro"]}</p>
      <div className="cs-field">
        <label className="cs-lab" htmlFor={field}>
          {w["feedback.text"]}
        </label>
        <textarea
          id={field}
          className="fb-text"
          rows={5}
          maxLength={MAX_TEXT}
          value={text}
          readOnly={sending}
          onChange={(e) => {
            setText(e.target.value);
            setError(null);
          }}
        />
        <p className="fb-count" aria-live={announce ? "polite" : "off"}>
          <span aria-hidden="true">{fill(w["feedback.counter"], { n, max: MAX_TEXT })}</span>
          <span className="ui-sr">{fill(w["feedback.counterSpoken"], { n, max: MAX_TEXT })}</span>
        </p>
      </div>
      {info.screenshots && (
        <div className="fb-shot">
          <input
            ref={picker}
            type="file"
            accept="image/*"
            className="ph-input"
            data-testid="feedback-input"
            tabIndex={-1}
            aria-hidden="true"
            onChange={(e) => {
              const file = e.target.files?.[0];
              e.target.value = ""; // the same image can be picked again
              void pick(file);
            }}
          />
          <div className="fb-shotrow">
            {shot && !preparing ? (
              <>
                {/* eslint-disable-next-line @next/next/no-img-element -- an in-memory data URL, never a network image */}
                <img className="fb-thumb" src={previewSrc(shot)} alt={w["feedback.screenshot.alt"]} />
                <button type="button" className="wk-textbtn wk-del" disabled={sending} onClick={() => setShot(null)}>
                  {w["feedback.screenshot.remove"]}
                </button>
              </>
            ) : (
              <button type="button" className="ui-btn2" disabled={busy} onClick={() => picker.current?.click()}>
                {w["feedback.screenshot.add"]}
              </button>
            )}
            {preparing && (
              <span role="status" className="cs-hint">
                {w["feedback.screenshot.preparing"]}
              </span>
            )}
          </div>
          <p className="cs-hint fb-warning">{w["feedback.screenshot.warning"]}</p>
        </div>
      )}
      <p className="fb-sends">{w["feedback.sends"]}</p>
      <button type="submit" className="ui-btn" disabled={!canSend}>
        {sending ? w["feedback.sending"] : w["feedback.send"]}
      </button>
      {error && (
        <p className="cs-err" role="alert">
          {errorText(error)}
        </p>
      )}
    </form>
  );
}
