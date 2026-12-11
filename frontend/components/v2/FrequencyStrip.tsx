"use client";

import Link from "next/link";
import { useT } from "@/components/i18n/LangProvider";
import type { JournalInsights } from "@/lib/api";
import { addDays } from "@/lib/dates";
import { itemName } from "@/lib/journal";

const DAYS = 35;

/**
 * §7 FrequencyStrip "Hoe vaak · laatste 5 weken": per logged item 35 squares (5 weeks, today right), ink = logged,
 * `band` + hair = not, then "15× · → Wat werkt" once the card has data, or "nog 2 keer" while it waits. Items come from
 * /api/insights `journal.cards` (their WITH days); most logged first; items never logged are left out.
 */
export function FrequencyStrip({ journal, today }: { journal: JournalInsights; today: string }) {
  const { v2 } = useT();
  const f = v2.frequency;
  const first = addDays(today, -(DAYS - 1));
  const rows = journal.cards
    .map((c) => ({ card: c, inWindow: new Set(c.days.filter((d) => d >= first && d <= today)) }))
    .filter((r) => r.card.days.length > 0)
    .sort((a, b) => b.card.days.length - a.card.days.length);
  if (rows.length === 0) return <p className="ui-sub">{f.empty}</p>;
  return (
    <>
      <ul className="v2-freq">
        {rows.map(({ card, inWindow }) => {
          const name = itemName(card.item);
          const left = Math.max(0, journal.minDays - card.sampleSize);
          return (
            <li key={card.id}>
              <span className="v2-freq-name">{name}</span>
              <span className="v2-freq-r">
                {f.times(card.days.length)}
                {" · "}
                {card.status === "OK" ? <Link href={`/insights#${encodeURIComponent(card.id)}`}>{f.toWhatWorks}</Link> : f.more(left || 1)}
              </span>
              <span className="v2-freq-sq" role="img" aria-label={f.a11y(name, inWindow.size)}>
                {Array.from({ length: DAYS }, (_, i) => {
                  const d = addDays(first, i);
                  return <i key={d} data-on={inWindow.has(d) ? "" : undefined} />;
                })}
              </span>
            </li>
          );
        })}
      </ul>
      <p className="ui-foot v2-freq-foot">{f.foot}</p>
    </>
  );
}
