"use client";

import Link from "next/link";
import { useEffect, useRef, useState } from "react";
import { Chevron } from "@/components/ui/Chevron";
import { useW } from "@/components/week/useW";
import { ACTION_CLOSED, ACTION_INVALID, ACTION_NOT_FOUND, acceptAction, ApiError, dismissAction, type ActionCard, type CoachLink } from "@/lib/api";
import { coachRoutePath } from "@/lib/coachRoutes";
import { announceRefresh } from "@/lib/refresh";

/** ADR 0025 section 7: the reply's link buttons (quiet, like "Opnieuw"); a route this client does not know has no button. */
export function CoachLinks({ links }: { links: CoachLink[] }) {
  const shown = links.flatMap((l) => {
    const href = coachRoutePath(l.route);
    return href ? [{ ...l, href }] : [];
  });
  if (shown.length === 0) return null;
  return (
    <div className="ch-links">
      {shown.map((l) => (
        <Link key={l.route} className="wk-link" href={l.href}>
          {l.label}
          <Chevron />
        </Link>
      ))}
    </div>
  );
}

/**
 * One prepared change as a card the person taps (ADR 0025). Texts come from the server. DONE/DISMISSED/FAILED show `doneText`
 * and no buttons, and focus moves to that line. 409 (closed elsewhere) re-reads the card's own message through `reread`; 422
 * brings the FAILED card in the problem (A2); 404 means the card is gone: the buttons just go. Only a network error or a 5xx
 * shows the generic save line with a retry.
 */
export function ActionCardView({ card: initial, reread }: { card: ActionCard; reread: (card: ActionCard) => Promise<ActionCard | null> }) {
  const { w } = useW();
  const [card, setCard] = useState(initial);
  const [gone, setGone] = useState(false);
  const [busy, setBusy] = useState(false);
  const [failed, setFailed] = useState<"accept" | "dismiss" | null>(null);
  const status = useRef<HTMLParagraphElement>(null);
  const wasOpen = useRef(initial.status === "OPEN");
  // a re-read of the message may bring a newer state down (prop changes are rare: ids are stable)
  const [seen, setSeen] = useState(initial);
  if (seen !== initial) {
    setSeen(initial);
    setCard(initial);
  }
  const open = card.status === "OPEN" && !gone;

  // a card that closes under the person's hands: focus goes to the line that replaced the buttons
  useEffect(() => {
    if (open) {
      wasOpen.current = true;
    } else if (wasOpen.current) {
      wasOpen.current = false;
      status.current?.focus();
    }
  }, [open]);

  function settle(next: ActionCard) {
    setCard(next);
    if (next.status === "DONE") announceRefresh(next.refresh);
  }

  async function run(verb: "accept" | "dismiss") {
    setBusy(true);
    setFailed(null);
    try {
      const { action } = await (verb === "accept" ? acceptAction(card.id) : dismissAction(card.id));
      settle(action);
    } catch (e) {
      const code = e instanceof ApiError ? e.code : null;
      if (code === ACTION_INVALID && e instanceof ApiError && e.action) {
        settle(e.action);
      } else if (code === ACTION_NOT_FOUND) {
        setGone(true);
      } else if (code === ACTION_CLOSED || code === ACTION_INVALID) {
        try {
          const fresh = await reread(card);
          if (fresh && fresh.status !== "OPEN") settle(fresh);
          else setGone(true);
        } catch {
          setFailed(verb);
        }
      } else setFailed(verb);
    } finally {
      setBusy(false);
    }
  }

  return (
    <section className="wk-prop ch-action" role="group" aria-label={card.title} data-action={card.id} data-status={gone ? "GONE" : card.status}>
      <h3 className="wk-prop-title">{card.title}</h3>
      {card.lines.map((l, i) => (
        <p key={i} className="wk-prop-instead ch-action-line">
          {l}
        </p>
      ))}
      {open ? (
        <div className="wk-prop-actions">
          <button type="button" className="wk-outline" disabled={busy} onClick={() => void run("accept")}>
            {card.confirmLabel}
          </button>
          <button type="button" className="wk-textbtn" disabled={busy} onClick={() => void run("dismiss")}>
            {card.dismissLabel}
          </button>
        </div>
      ) : (
        <p ref={status} tabIndex={-1} className="wk-result ch-action-done" role="status">
          {card.status === "DONE" && <span aria-hidden="true">✓ </span>}
          {card.doneText}
        </p>
      )}
      {open && failed && (
        <p className="wk-fail" role="alert">
          {w("action.notSaved")}{" "}
          <button type="button" className="wk-textbtn wk-flushr" disabled={busy} onClick={() => void run(failed)}>
            {w("chat.retry")}
          </button>
        </p>
      )}
    </section>
  );
}
