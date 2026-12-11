"use client";

import type { Home } from "@/lib/api";
import { useT } from "@/components/i18n/LangProvider";
import { painFooter } from "@/lib/painCopy";
import { bodyLog, bodyLogEmpty } from "@/lib/painRows";
import { Disclosure } from "@/components/ui/Disclosure";
import { List, ListRow } from "@/components/ui/List";
import { ProgressLine } from "@/components/ui/ProgressLine";
import { Section } from "@/components/ui/Section";
import { FindingTally } from "./FindingTally";
import "./insights.css";

/**
 * "Your body log" (ADR 0009 section 4): the patterns with data, one line each with the tally of occasions and the
 * direction in words; everything still waiting for data is ONE progress line. `null` = the body log could not be read.
 */
export function BodyLogPatterns({ patterns, className }: { patterns: Home["painPatterns"] | null; className?: string }) {
  const { insights } = useT();
  if (patterns === null) {
    return (
      <Section title={insights.body.title} className={className}>
        <p className="ui-sub" role="status">
          {insights.body.loadError}
        </p>
      </Section>
    );
  }
  const log = bodyLog(patterns.parts, patterns.minObservations);
  const empty = patterns.parts.length === 0;
  return (
    <Section title={insights.body.title} className={className}>
      {empty ? (
        <p className="ui-sub">{bodyLogEmpty()}</p>
      ) : (
        <>
          {log.rows.length > 0 && (
            <List>
              {log.rows.map((r) => (
                <ListRow key={r.key}>
                  <Disclosure
                    tone="row"
                    summary={
                      <>
                        <span className="wk-finding">{r.text}</span>
                        <span className="wk-sum-end">
                          <FindingTally on={r.on} n={r.n} />
                        </span>
                      </>
                    }
                  >
                    <div className="wk-detail">
                      {r.detail.map((d) => (
                        <p key={d} className="ui-sub">
                          {d}
                        </p>
                      ))}
                    </div>
                  </Disclosure>
                </ListRow>
              ))}
            </List>
          )}
          {log.rows.length === 0 && <p className="ui-sub">{insights.body.noClear}</p>}
          {log.quiet > 0 && (
            <p className="ui-sub">{insights.body.quiet(log.quiet)}</p>
          )}
          {log.progress && <ProgressLine>{log.progress}</ProgressLine>}
          <p className="ui-sub">{painFooter()}</p>
        </>
      )}
    </Section>
  );
}
