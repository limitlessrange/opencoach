"use client";

import { useEffect, useState } from "react";
import { useT } from "@/components/i18n/LangProvider";

const SEEN = "gc-howto-seen";

/** Decided once per page load (React may run the effect twice in development; the second run must not re-decide). */
let firstVisit: boolean | null = null;
function isFirstVisit(): boolean {
  if (firstVisit === null) {
    try {
      firstVisit = !window.localStorage.getItem(SEEN);
      window.localStorage.setItem(SEEN, "1");
    } catch {
      firstVisit = true; // storage blocked: stay open
    }
  }
  return firstVisit;
}

/** Tests: forget the decision of this page load. */
export function resetHowToReadForTests() {
  firstVisit = null;
}

/**
 * §7 HowToRead "Zo lees je een kaart": the strip's parts with real marks (the mean pill, the "je normaal" band, the
 * axis words) and the guardrail. Open on the first visit, a collapsed row afterwards (remembered on this device).
 */
export function HowToRead() {
  const { v2 } = useT();
  const h = v2.howTo;
  const [open, setOpen] = useState(true);

  useEffect(() => {
    // First visit: open, and remembered so the next visit starts collapsed. Read after hydration (server renders open).
    if (!isFirstVisit()) setOpen(false); // eslint-disable-line react-hooks/set-state-in-effect -- the device's memory, once
  }, []);

  return (
    <details className="ui-panel v2-howto" open={open} onToggle={(e) => setOpen((e.currentTarget as HTMLDetailsElement).open)}>
      <summary>{h.title}</summary>
      <ul>
        <li>
          <span className="v2-howto-key">
            <i className="v2-key-pill" />
          </span>
          {h.mean}
        </li>
        <li>
          <span className="v2-howto-key">
            <i className="v2-key-band" />
          </span>
          {h.band}
        </li>
        <li>
          <span className="v2-howto-key v2-howto-arrows" aria-hidden="true">
            ←→
          </span>
          {h.axis}
        </li>
      </ul>
      <p className="v2-howto-guard">{h.guard}</p>
    </details>
  );
}
