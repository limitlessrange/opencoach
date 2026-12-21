"use client";

import { useEffect, useRef, useState } from "react";
import { useT } from "@/components/i18n/LangProvider";
import { ApiError, CONSENT_VERSION_MISMATCH, getEnergyConsent, postEnergyConsent } from "@/lib/api";
import { CONSENT_VERSION, consentRecorded, ConsentFacts, reloadForNewBundle, Sheet } from "./EnergySheet";
import "./day.css";

/**
 * CONSENT_MISSING on the day (design section 3.8): the agreements again. "Ik ga akkoord" posts this bundle's own `CONSENT_VERSION`
 * (never the server's; ADR 0035 4.1) and the day is read again; "Niet nu" and Escape close and change nothing. A text that is newer
 * than this bundle (CONSENT_VERSION_MISMATCH) reloads the page once for the new bundle; the second time it says the terms changed.
 */
export function ConsentAgainSheet({ onAgreed, onClose }: { onAgreed: () => void; onClose: () => void }) {
  const { energy, onboarding } = useT();
  const e = energy.words;
  const [changed, setChanged] = useState(false);
  const [busy, setBusy] = useState(false);
  const [failed, setFailed] = useState(false);
  const live = useRef(true);
  useEffect(() => {
    live.current = true;
    // ADR 0035 7.9 B3: he agreed to an earlier text (OUTDATED): say the terms changed, not only after a version mismatch
    getEnergyConsent().then(
      (c) => {
        if (live.current && c.acceptedVersion !== null && c.acceptedVersion !== c.version) setChanged(true);
      },
      () => undefined,
    );
    return () => {
      live.current = false;
    };
  }, []);

  async function agree() {
    if (busy) return;
    setBusy(true);
    setFailed(false);
    try {
      await postEnergyConsent(CONSENT_VERSION);
      consentRecorded();
      onAgreed();
    } catch (err) {
      if (err instanceof ApiError && err.code === CONSENT_VERSION_MISMATCH) {
        if (reloadForNewBundle()) return;
        if (live.current) {
          setChanged(true);
          setFailed(true);
        }
      } else if (live.current) setFailed(true);
    } finally {
      if (live.current) setBusy(false);
    }
  }
  return (
    <Sheet title={e["energy.consent.title"]} labelId="ed-consent-title" onEscape={onClose}>
      {changed && (
        <p className="en-p en-rule" role="status">
          {e["energy.consent.changed"]}
        </p>
      )}
      <ConsentFacts />
      <div className="en-actions">
        <button type="button" className="en-primary" aria-disabled={busy || undefined} onClick={() => void agree()}>
          {e["energy.consent.agree"]}
        </button>
        <button type="button" className="en-secondary" aria-disabled={busy || undefined} onClick={() => !busy && onClose()}>
          {e["energy.consent.later"]}
        </button>
      </div>
      {failed && (
        <p className="en-result" role="alert">
          {onboarding.words["fn.saveFailed"]}
        </p>
      )}
    </Sheet>
  );
}
