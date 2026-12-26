"use client";

import Link from "next/link";
import { useCallback, useState } from "react";
import { Chevron } from "@/components/ui/Chevron";
import { acceptProposal, ApiError, dismissProposal, PROPOSAL_CLOSED, type CoachProposal, type WeekResponse } from "@/lib/api";
import { nb } from "@/lib/food";
import { proposalLines, proposalTitle, proposalWhy } from "@/lib/planWeek";
import { useW } from "./useW";
import "./week.css";

export type Decision = "accepted" | "kept" | "closed";
export interface ProposalEntry {
  proposal: CoachProposal;
  /** null while the proposal is OPEN; a decision turns the card into one line for the rest of the visit (D39). */
  result: Decision | null;
}

/**
 * D39: a decided card becomes one result line in place, so the rows above never jump. `merge` lists the OPEN proposals
 * of the latest read plus every one decided this visit (even after the next read no longer lists it).
 */
export function useDecisions() {
  const [decided, setDecided] = useState<Record<number, ProposalEntry>>({});
  const decide = useCallback((proposal: CoachProposal, result: Decision) => setDecided((d) => ({ ...d, [proposal.id]: { proposal, result } })), []);
  const merge = useCallback((open: CoachProposal[]): ProposalEntry[] => [...open.filter((p) => !decided[p.id]).map((proposal) => ({ proposal, result: null })), ...Object.values(decided)], [decided]);
  return { decide, merge };
}

/**
 * The proposal card (week-coach.md 6): title, the new item, "in plaats van" the changed old values, the why, "Pas het
 * plan aan" (outline) and "Hou het plan". A FALLBACK proposal shows words for its trigger and never the server's text (R5).
 * `onWeek` gets the week response an accept returns, or null to ask for a re-read (closed).
 */
export function ProposalCard({
  entry,
  today,
  showDay = false,
  coachOn = false,
  talk = true,
  fallback = false,
  fixed,
  onDecide,
  onWeek,
}: {
  entry: ProposalEntry;
  today: string;
  showDay?: boolean;
  coachOn?: boolean;
  /** The "Bespreek het met de coach" link; off inside the chat itself. */
  talk?: boolean;
  /** The accepted plan is a FALLBACK: a server-made workout title is shown as its kind word (R18). */
  fallback?: boolean;
  /** The workout comes from a profile fixed session: its user-entered title stays (R20.1). */
  fixed?: boolean;
  onDecide: (p: CoachProposal, result: Decision) => void;
  onWeek: (week: WeekResponse | null) => void;
}) {
  const { w } = useW();
  const { proposal: p, result } = entry;
  const [busy, setBusy] = useState(false);
  const [failed, setFailed] = useState(false);

  if (result) {
    return (
      <p className="wk-result" role="status">
        {result === "accepted" ? w("proposal.accepted") : result === "kept" ? w("proposal.kept") : w("proposal.closed")}
      </p>
    );
  }

  const lines = proposalLines(w, p, { showDay, today, fallback, fixed });
  const title = proposalTitle(w, p);
  const why = proposalWhy(w, p);

  async function accept() {
    setBusy(true);
    setFailed(false);
    try {
      const week = await acceptProposal(p.id);
      onDecide(p, "accepted");
      onWeek(week);
    } catch (e) {
      if (e instanceof ApiError && e.code === PROPOSAL_CLOSED) {
        onDecide(p, "closed");
        onWeek(null);
      } else {
        setFailed(true);
      }
    } finally {
      setBusy(false);
    }
  }

  async function keep() {
    setBusy(true);
    setFailed(false);
    try {
      await dismissProposal(p.id);
      onDecide(p, "kept");
    } catch (e) {
      if (e instanceof ApiError && e.code === PROPOSAL_CLOSED) {
        onDecide(p, "closed");
        onWeek(null);
      } else {
        setFailed(true);
      }
    } finally {
      setBusy(false);
    }
  }

  return (
    <section className="wk-prop" role="group" aria-label={title} data-proposal={p.id} tabIndex={-1}>
      <h3 className="wk-prop-title">{title}</h3>
      <p className="wk-prop-new">{nb(lines.next)}</p>
      {lines.instead && <p className="wk-prop-instead">{nb(lines.instead)}</p>}
      {why && <p className="wk-prop-why">{why}</p>}
      <div className="wk-prop-actions">
        <button type="button" className="wk-outline" disabled={busy} onClick={() => void accept()} aria-label={`${w("proposal.accept")}: ${lines.next}`}>
          {w("proposal.accept")}
        </button>
        <button type="button" className="wk-textbtn" disabled={busy} onClick={() => void keep()}>
          {w("proposal.keep")}
        </button>
      </div>
      {failed && (
        <p className="wk-fail" role="alert">
          {w("action.notSaved")}
        </p>
      )}
      {coachOn && talk && (
        <Link className="wk-link" href="/coach">
          {w("proposal.ask")}
          <Chevron />
        </Link>
      )}
    </section>
  );
}
