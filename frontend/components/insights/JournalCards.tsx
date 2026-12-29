"use client";

import { useState } from "react";
import type { JournalCard, JournalInsights } from "@/lib/api";
import { useT } from "@/components/i18n/LangProvider";
import { itemInfo } from "@/lib/journal";
import {
  alsoWorkoutText,
  journalCompared,
  journalSectionTitle,
  journalUnlogged,
  journalDayCounts,
  journalDays,
  journalEmptyText,
  journalFinding,
  journalMeta,
  journalProgress,
  journalTally,
  metricTable,
  readyCards,
} from "@/lib/journalInsights";
import { Disclosure } from "@/components/ui/Disclosure";
import { List } from "@/components/ui/List";
import { ProgressLine } from "@/components/ui/ProgressLine";
import { Section } from "@/components/ui/Section";
import { fixedDaysText } from "@/lib/insights";
import { FindingLine } from "./FindingLine";
import { FindingTally } from "./FindingTally";
import "./insights.css";

const MAX_ROWS = 5;

/** One journal finding as ONE ruled row: the sentence and the tally; the arithmetic is one tap deeper. */
function JournalCardRow({ card }: { card: JournalCard }) {
  const { insights } = useT();
  const j = insights.journal;
  const tally = journalTally(card);
  const name = itemInfo(card.item).inline;
  const { shown, earlier } = journalDays(card);
  const also = alsoWorkoutText(card);
  return (
    <li id={card.id} className="wk-item" data-status={card.status} data-item={card.item}>
      <Disclosure
        tone="row"
        summary={
          <>
            <FindingLine note={fixedDaysText(card)}>{journalFinding(card)}</FindingLine>
            {tally && (
              <span className="wk-sum-end">
                <FindingTally on={tally.on} n={tally.n} />
              </span>
            )}
          </>
        }
      >
        <div className="wk-detail">
          <p className="ui-sub">{journalMeta(card)}</p>
          <p className="ui-sub">{journalDayCounts(card)}</p>
          <table className="jw-table">
            <caption className="jw-cap">{j.tableCaption}</caption>
            <thead>
              <tr>
                <th scope="col">{j.colMetric}</th>
                <th scope="col">{j.colWith}</th>
                <th scope="col">{j.colWithout}</th>
              </tr>
            </thead>
            <tbody>
              {metricTable(card).map((r) => (
                <tr key={r.metric} data-metric={r.metric}>
                  <th scope="row">{r.label}</th>
                  <td>{r.with}</td>
                  <td>{r.without}</td>
                </tr>
              ))}
            </tbody>
          </table>
          {also && <p className="ui-sub">{also}</p>}
          <p className="ui-sub">{journalUnlogged()}</p>
          {shown.length > 0 && (
            <>
              <h3>{j.daysWith(name)}</h3>
              <p className="ui-sub jw-days">{shown.join(", ")}</p>
              {earlier > 0 && <p className="ui-sub">{insights.card.earlier(earlier)}</p>}
            </>
          )}
        </div>
      </Disclosure>
    </li>
  );
}

/** "Journal" on What works. */
export function JournalCards({ journal, className }: { journal: JournalInsights; className?: string }) {
  const { insights } = useT();
  const [showAll, setShowAll] = useState(false);
  const ready = readyCards(journal);
  const progress = journalProgress(journal);
  const empty = journal.cards.length === 0 || journal.startedOn === null;
  return (
    <Section title={journalSectionTitle()} className={className}>
      {empty ? (
        <p className="ui-sub" data-state="empty">
          {journalEmptyText(journal.minDays)}
        </p>
      ) : (
        <>
          {ready.length > 0 && (
            <List>
              {(showAll ? ready : ready.slice(0, MAX_ROWS)).map((card) => (
                <JournalCardRow key={card.id} card={card} />
              ))}
            </List>
          )}
          {!showAll && ready.length > MAX_ROWS && (
            <button type="button" className="ui-btn2" onClick={() => setShowAll(true)}>
              {insights.journal.showAll(ready.length)}
            </button>
          )}
          {(progress || ready.length > 0) && <ProgressLine>{[progress, ready.length > 0 ? journalCompared() : ""].filter(Boolean).join(" ")}</ProgressLine>}
        </>
      )}
    </Section>
  );
}
