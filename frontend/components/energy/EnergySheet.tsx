"use client";

import { useEffect, useRef, useState, type KeyboardEvent } from "react";
import { createPortal } from "react-dom";
import { useT } from "@/components/i18n/LangProvider";
import {
  ApiError,
  CONSENT_VERSION_MISMATCH,
  ENERGY_CONSENT_REQUIRED,
  isDemoRefusal,
  postEnergyConsent,
  putEnergySettings,
  putFunction,
  type FunctionsView,
} from "@/lib/api";
import { refreshFunctions } from "@/lib/functions";
import "./energy.css";

/** The consent text this client was built for (ADR 0034 section 2.1). Every consent POST sends this version, never the server's (ADR 0035 4.1). */
export const CONSENT_VERSION = "energie-2";

const RELOADED = "garmincoach.consentReload";

/**
 * CONSENT_VERSION_MISMATCH: the server's text is newer than this bundle, so the person must not agree to a text he has not seen.
 * Reload the page once so the PWA fetches the new bundle. One `sessionStorage` flag stops a loop; when it is set already (or storage
 * is not available) this returns false and the caller says `energy.consent.changed` with its failure line.
 */
export function reloadForNewBundle(): boolean {
  try {
    if (sessionStorage.getItem(RELOADED)) return false;
    sessionStorage.setItem(RELOADED, "1");
  } catch {
    return false;
  }
  location.reload();
  return true;
}

/** The consent was recorded: a later newer text may reload again. */
export function consentRecorded(): void {
  try {
    sessionStorage.removeItem(RELOADED);
  } catch {
    // nothing to clear
  }
}

type Step = "consent" | "med" | "unsure";

const FACTS = ["medical", "what", "where", "none", "stop"] as const;

/** The five consent texts as the scannable definition list (design §5.1): a short label and the fixed `energie-2` text (ADR 0035 §4.1: "what" is `battery.consent.what`). */
export function ConsentFacts() {
  const { energy, batteries } = useT();
  const e = energy.words;
  const b = batteries.words as Record<string, string>;
  return (
    <dl className="en-facts">
      {FACTS.map((k) => (
        <div key={k}>
          <dt>{e[`energy.consent.h.${k}`]}</dt>
          <dd>{k === "what" ? b["battery.consent.what"] : e[`energy.consent.${k}`]}</dd>
        </div>
      ))}
    </dl>
  );
}

/**
 * The modal frame of the Energie sheets (design §4.1): the whole screen on `bg` on a phone, a 38rem panel from 700 px. Focus
 * starts on the title and stays inside; Escape asks to close; the opener gets the focus back.
 */
export function Sheet({ title, labelId, bar, onEscape, children }: { title: string; labelId: string; bar?: React.ReactNode; onEscape: () => void; children: React.ReactNode }) {
  const panel = useRef<HTMLDivElement>(null);
  const heading = useRef<HTMLHeadingElement>(null);
  useEffect(() => {
    const from = document.activeElement instanceof HTMLElement ? document.activeElement : null;
    return () => {
      if (from?.isConnected) from.focus();
    };
  }, []);
  // A step that changes the title (consent → medication) moves focus to the new heading: the button that was pressed is gone.
  useEffect(() => {
    heading.current?.focus({ preventScroll: true });
  }, [title]);
  function onKeyDown(e: KeyboardEvent<HTMLDivElement>) {
    if (e.key === "Escape") {
      e.stopPropagation();
      onEscape();
      return;
    }
    if (e.key !== "Tab") return;
    const items = Array.from(panel.current?.querySelectorAll<HTMLElement>("button:not(:disabled), a[href], [tabindex]:not([tabindex='-1'])") ?? []);
    const first = items[0];
    const last = items[items.length - 1];
    if (!first || !last) return;
    if (e.shiftKey && (document.activeElement === first || document.activeElement === heading.current)) {
      e.preventDefault();
      last.focus();
    } else if (!e.shiftKey && document.activeElement === last) {
      e.preventDefault();
      first.focus();
    }
  }
  return createPortal(
    <div className="en-scrim">
      <div ref={panel} className="en-sheet" role="dialog" aria-modal="true" aria-labelledby={labelId} onKeyDown={onKeyDown}>
        <div className="en-sheet-in">
          <div className="en-sheet-bar">
            <h1 id={labelId} ref={heading} tabIndex={-1}>
              {title}
            </h1>
            {bar}
          </div>
          {children}
        </div>
      </div>
    </div>,
    document.body,
  );
}

/**
 * Switching Energie on (ADR 0034 section 2, design §5): the consent sheet, then the medication question, in the same sheet.
 * "Ik ga akkoord" posts the version; Ja / Nee saves the answer and switches Energie on; "Weet ik niet" saves `null` (D8),
 * says where to change it and offers "Verder". "Niet nu" and Escape close and leave Energie off. A stale text
 * (CONSENT_VERSION_MISMATCH) or a refused write (409 ENERGY_CONSENT_REQUIRED) re-reads and shows the consent again.
 * `onEnabled` gets the view the switch answered with (it is already in the functions store).
 */
export function EnergyEnableSheet({ outdated, onClose, onEnabled }: { outdated: boolean; onClose: () => void; onEnabled: (view: FunctionsView) => void }) {
  const { energy, onboarding, auth } = useT();
  const e = energy.words;
  const [step, setStep] = useState<Step>("consent");
  const [changed, setChanged] = useState(outdated);
  const [busy, setBusy] = useState(false);
  const [failed, setFailed] = useState<(() => void) | null>(null);
  const [demoRefused, setDemoRefused] = useState(false); // ADR 0044 D12: the demo refuses the switch
  const live = useRef(true);
  useEffect(() => {
    live.current = true;
    return () => {
      live.current = false;
    };
  }, []);

  /** A 409 ENERGY_CONSENT_REQUIRED: the stored consent is not the current one: back to the text, the functions re-read. */
  function showConsentAgain() {
    void refreshFunctions();
    setChanged(true);
    setStep("consent");
  }

  async function guard(run: () => Promise<void>, again: () => void) {
    setBusy(true);
    setFailed(null);
    setDemoRefused(false);
    try {
      await run();
    } catch (err) {
      if (!live.current) return;
      if (err instanceof ApiError && err.code === ENERGY_CONSENT_REQUIRED) showConsentAgain();
      else if (err instanceof ApiError && err.code === CONSENT_VERSION_MISMATCH) {
        // the server's text is newer than this bundle: a new bundle first; the second time, the words and the failure line
        if (reloadForNewBundle()) return;
        setChanged(true);
        setStep("consent");
        setFailed(() => again);
      } else if (isDemoRefusal(err)) setDemoRefused(true);
      else setFailed(() => again);
    } finally {
      if (live.current) setBusy(false);
    }
  }

  const agree = () =>
    guard(async () => {
      await postEnergyConsent(CONSENT_VERSION);
      consentRecorded();
      if (live.current) {
        setChanged(false);
        setStep("med");
      }
    }, () => void agree());

  /** The answer (null = "Weet ik niet"), then the switch. For null the sheet waits for "Verder". */
  const answer = (value: boolean | null) =>
    guard(async () => {
      await putEnergySettings({ heartRateMedication: value });
      if (value === null) {
        if (live.current) setStep("unsure");
        return;
      }
      onEnabled(await putFunction("energy", true));
    }, () => void answer(value));

  const enable = () =>
    guard(async () => {
      onEnabled(await putFunction("energy", true));
    }, () => void enable());

  // "Weet ik niet" is removed by the step change: focus goes to "Verder" (the note above it is a status line).
  const next = useRef<HTMLButtonElement>(null);
  useEffect(() => {
    if (step === "unsure") next.current?.focus();
  }, [step]);
  // A busy button stays in the page and keeps focus (aria-disabled, never `disabled`): the press is ignored meanwhile.
  const idle = (run: () => void) => {
    if (!busy) run();
  };

  const title = step === "consent" ? e["energy.consent.title"] : e["energy.med.question"];
  return (
    <Sheet title={title} labelId="en-sheet-title" onEscape={onClose}>
      {step === "consent" ? (
        <>
          {changed && (
            <p className="en-p en-rule" role="status">
              {e["energy.consent.changed"]}
            </p>
          )}
          <ConsentFacts />
          <div className="en-actions">
            <button type="button" className="en-primary" aria-disabled={busy || undefined} onClick={() => idle(() => void agree())}>
              {e["energy.consent.agree"]}
            </button>
            <button type="button" className="en-secondary" aria-disabled={busy || undefined} onClick={() => idle(onClose)}>
              {e["energy.consent.later"]}
            </button>
          </div>
        </>
      ) : (
        <>
          <p className="en-p">{e["energy.med.why"]}</p>
          <div className="en-opts" role="group" aria-labelledby="en-sheet-title">
            <button type="button" className="en-opt" aria-disabled={busy || undefined} onClick={() => idle(() => void answer(true))}>
              {e["energy.med.yes"]}
            </button>
            <button type="button" className="en-opt" aria-disabled={busy || undefined} onClick={() => idle(() => void answer(false))}>
              {e["energy.med.no"]}
            </button>
          </div>
          {step === "med" ? (
            <button type="button" className="en-textbtn" aria-disabled={busy || undefined} onClick={() => idle(() => void answer(null))}>
              {e["energy.med.unsure"]}
            </button>
          ) : (
            <>
              <p className="en-p en-rule" role="status">
                {e["energy.med.unsure.note"]}
              </p>
              <button ref={next} type="button" className="en-primary" aria-disabled={busy || undefined} onClick={() => idle(() => void enable())}>
                {e["energy.next"]}
              </button>
            </>
          )}
        </>
      )}
      {demoRefused && (
        <p className="en-result" role="alert">
          {auth.demo.readOnly}
        </p>
      )}
      {failed && (
        <p className="en-result" role="alert">
          {onboarding.words["fn.saveFailed"]}{" "}
          <button type="button" className="en-textbtn" onClick={failed}>
            {onboarding.words["fn.retry"]}
          </button>
        </p>
      )}
    </Sheet>
  );
}

/** Instellingen › Energie › Afspraken: the accepted text, read only: no buttons but "Sluiten" (design §6). */
export function EnergyConsentRead({ onClose }: { onClose: () => void }) {
  const { energy } = useT();
  const e = energy.words;
  return (
    <Sheet
      title={e["energy.consent.title"]}
      labelId="en-read-title"
      onEscape={onClose}
      bar={
        <button type="button" className="en-textbtn" onClick={onClose}>
          {e["energy.close"]}
        </button>
      }
    >
      <ConsentFacts />
    </Sheet>
  );
}
