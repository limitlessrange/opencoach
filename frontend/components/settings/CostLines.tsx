"use client";

import { useT } from "@/components/i18n/LangProvider";
import type { CoachCost } from "@/lib/api";
import { costView } from "@/lib/coachCost";

/**
 * ADR 0043 section 7: the amount and its notes. The amount is read out as "about 0,87 euros a month" (the approximately
 * sign is hidden from screen readers); the notes are hint lines under it. Used by the summary row and the form's estimate.
 */
export function CostLines({ cost, hint }: { cost: CoachCost; hint: boolean }) {
  const t = useT();
  const view = costView(cost, t.cost.words, hint);
  return (
    <>
      <span className="cs-cost" data-testid="cost-amount" data-state={cost.state} data-basis={cost.basis}>
        {view.spoken === null ? (
          view.amount
        ) : (
          <>
            <span aria-hidden="true">{view.amount}</span>
            <span className="ui-sr">{view.spoken}</span>
          </>
        )}
      </span>
      {view.notes.map((n) => (
        <p key={n} className="cs-hint">
          {n}
        </p>
      ))}
    </>
  );
}
