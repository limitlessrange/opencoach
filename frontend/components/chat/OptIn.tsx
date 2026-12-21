"use client";

import { useEffect, useState } from "react";
import { useW } from "@/components/week/useW";
import { consentParts } from "@/lib/consent";
import { rereadFunctions, useFunctions } from "@/lib/functions";
import { fill } from "@/lib/planWords";
import "@/components/week/week.css";
import "./chat.css";

/**
 * D42 opt-in: what goes and what never goes as two labelled answers (the Past / Liever niet form), then one deliberate
 * "Zet aan". `onConfirm` does the PUT (enabled: true); a failure shows "Niet opgeslagen" and the panel stays open.
 */
export function OptIn({
  providerName,
  onCancel,
  onConfirm,
  flow,
}: {
  providerName: string | null;
  onCancel: () => void;
  onConfirm: () => Promise<void>;
  /** Flow step 3 (D94): the page's h1 is the title, the cancel is a Plain button with its own words ("Zonder coach verder"). */
  flow?: { label: string };
}) {
  const { w, x, t } = useW();
  const o = t.onboarding.words;
  // ADR 0033 section 3.4: the card is composed from the server's coachSends/coachOff; without the read it is today's text
  const { view, flags } = useFunctions();
  useEffect(() => {
    void rereadFunctions(); // fresh when the card opens (the shell already reads it; idle without a shell)
  }, []);
  const consent = consentParts(o, view, w("optin.sends"));
  const [busy, setBusy] = useState(false);
  const [failed, setFailed] = useState(false);
  const provider = providerName ?? w("provider.unknown");

  async function confirm() {
    setBusy(true);
    setFailed(false);
    try {
      await onConfirm();
    } catch {
      setFailed(true);
    } finally {
      setBusy(false);
    }
  }

  return (
    <section className={flow ? "ch-optin ch-optin-flow" : "ch-optin"} aria-labelledby={flow ? undefined : "ch-optin-h"} aria-label={flow ? w("optin.title") : undefined}>
      {!flow && (
        <h2 id="ch-optin-h" className="ch-optin-h">
          {w("optin.title")}
        </h2>
      )}
      {/* E50: with Weekplan off the lead does not say "om je week te plannen" */}
      <p>{flags.week ? w("optin.lead", { provider }) : fill(o["optin.leadNoPlan"], { provider })}</p>
      <dl className="ch-optin-dl">
        <div>
          <dt>{w("optin.sendsLabel")}</dt>
          <dd>{consent.sends}</dd>
        </div>
        {consent.off && (
          <div>
            <dt>{o["optin.offLabel"]}</dt>
            <dd>{consent.off}</dd>
          </div>
        )}
        <div>
          <dt>{w("optin.neverLabel")}</dt>
          <dd>{w("optin.never")}</dd>
        </div>
      </dl>
      <p className="ch-optin-off">{consent.noPlan ? o["optin.offNoPlan"] : w("optin.off")}</p>
      {failed && (
        <p className="wk-fail" role="alert">
          {w("action.notSaved")}
        </p>
      )}
      {flow ? (
        // D94 / W6: Primary first, then the quiet button, in the flow's own actions row (the same place as on every step)
        <div className="ob-actions">
          <button type="button" id="ob-optin-confirm" className="wk-primary ob-primary" disabled={busy} onClick={() => void confirm()}>
            {w("optin.confirm")}
          </button>
          <button type="button" className="wk-textbtn ob-plain" disabled={busy} onClick={onCancel}>
            {flow.label}
          </button>
        </div>
      ) : (
        <div className="ch-optin-row">
          <button type="button" className="ui-btn2" disabled={busy} onClick={onCancel}>
            {x.cancel}
          </button>
          <button type="button" className="wk-primary" disabled={busy} onClick={() => void confirm()}>
            {w("optin.confirm")}
          </button>
        </div>
      )}
    </section>
  );
}
