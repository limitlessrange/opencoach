"use client";

import Link from "next/link";
import type { InsightCard } from "@/lib/api";
import {
  cardAnchor,
  detailLines,
  effectWord,
  findingText,
  findingTally,
  fixedDaysText,
  groupLabel,
  metaText,
  MIN_SESSIONS,
  sdMarkPosition,
  sessionWindow,
} from "@/lib/insights";
import { formatWhen } from "@/lib/workouts";
import { useT } from "@/components/i18n/LangProvider";
import { Disclosure } from "@/components/ui/Disclosure";
import { FindingLine } from "./FindingLine";
import { FindingTally } from "./FindingTally";
import { MetricMark } from "@/components/v2/Marks";
import { EffectStrip } from "@/components/v2/EffectStrip";
import { effectMetricId } from "@/lib/v2";
import "./insights.css";

/** The SD mark on the common -2..+2 track, with its two ends named. In the disclosure: arithmetic, not first read. */
function SdMark({ effectSd }: { effectSd: number }) {
  const { insights } = useT();
  return (
    <span className="wk-mark" aria-hidden="true">
      <span className="wk-track">
        <span className="wk-dot" style={{ left: `${sdMarkPosition(effectSd)}%` }} />
      </span>
      <span className="wk-scale">
        <span>{insights.card.lower}</span>
        <span>{insights.card.higher}</span>
      </span>
    </span>
  );
}

/**
 * One finding as ONE ruled row (system.md 4.7): the sentence and the tally of how often it went that way. The size
 * (SD, N), the sessions behind it and what was left out are one tap deeper. Only cards with data come here: the ones
 * still waiting collapse into one progress line (InsightsView).
 */
export function InsightCardView({ card, minSessions = MIN_SESSIONS }: { card: InsightCard; minSessions?: number }) {
  const { insights } = useT();
  const { shown, earlier } = sessionWindow(card.sessions);
  const n = card.sessions.length;
  const tally = findingTally(card);
  return (
    <li id={cardAnchor(card.id)} className="wk-item" data-status={card.status} data-kind={card.kind}>
      <Disclosure
        tone="row"
        summary={
          <>
            <FindingLine note={fixedDaysText(card)}>
              {card.headline && <MetricMark metric={effectMetricId(card.headline.metric)} />}
              <span>{findingText(card, minSessions)}</span>
            </FindingLine>
            {tally && (
              <span className="wk-sum-end">
                <FindingTally on={tally.on} n={tally.n} />
              </span>
            )}
          </>
        }
      >
        <div className="wk-detail">
          <div className="wk-stat ui-sub">
            {card.status === "OK" && card.strength === "CLEAR" && card.headline && <SdMark effectSd={card.headline.effectSd} />}
            <span>
              {effectWord(card) !== null && <b>{effectWord(card)} · </b>}
              {metaText(card, minSessions)}
            </span>
          </div>
          {card.status === "OK" && <p className="ui-sub">{insights.effect.nRule(minSessions)}</p>}
          {detailLines(card, minSessions).map((line) => (
            <p key={line} className="ui-sub">
              {line}
            </p>
          ))}
          {n > 0 && (
            <>
              <h3>{n === 1 ? insights.card.eligibleOne : insights.card.eligibleAll(n)}</h3>
              <ul className="wk-sessions">
                {shown.map((s) => (
                  <li key={s.id}>
                    <Link href={`/workouts/${s.id}`}>{formatWhen(s.startTimeLocal)}</Link>
                    {s.group !== null && <span className="wk-group-tag">{groupLabel(s.group)}</span>}
                  </li>
                ))}
              </ul>
              {earlier > 0 && <p className="ui-sub">{insights.card.earlier(earlier)}</p>}
            </>
          )}
        </div>
      </Disclosure>
      {card.status === "OK" && card.strength === "CLEAR" && card.headline && (
        <EffectStrip metric={card.headline.metric} delta={card.headline.delta} effectSd={card.headline.effectSd} />
      )}
    </li>
  );
}
