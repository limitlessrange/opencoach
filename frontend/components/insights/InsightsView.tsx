"use client";

import { useEffect } from "react";
import { getHome, getInsights, type Home, type InsightCard, type InsightsResponse } from "@/lib/api";
import { loadError } from "@/lib/errors";
import { guardrail, groupByKind, kindEmpty, kindHeading, waitingLabel } from "@/lib/insights";
import { groupPatterns, progressText, type PatternAccess } from "@/lib/patterns";
import { PageHeader } from "@/components/ui/PageHeader";
import { HowToRead } from "@/components/v2/HowToRead";
import { Disclosure } from "@/components/ui/Disclosure";
import { List } from "@/components/ui/List";
import { ProgressLine } from "@/components/ui/ProgressLine";
import { Section } from "@/components/ui/Section";
import { useKeyedRead } from "@/components/useKeyedRead";
import { useT } from "@/components/i18n/LangProvider";
import { T } from "@/lib/i18n";
import { BodyLogPatterns } from "./BodyLogPatterns";
import { InsightCardView } from "./InsightCardView";
import { JournalCards } from "./JournalCards";
import "./insights.css";

/** The body log is read alongside; if only it fails, the findings still show and its section says so. */
type Loaded = { ok: true; data: InsightsResponse; pain: Home["painPatterns"] | null };

function readInsights(): Promise<Loaded> {
  const pain = getHome().then(
    (h) => h.painPatterns,
    () => null,
  );
  return Promise.all([getInsights(), pain]).then(([data, painPatterns]) => ({ ok: true, data, pain: painPatterns }));
}

const errorMessage = (error: unknown) => loadError(error, T().insights.loadError);

const accessFor = (min: number): PatternAccess<InsightCard> => ({
  status: (c) => c.status,
  n: (c) => c.sampleSize,
  min: () => min,
  label: waitingLabel,
});

/** /insights: findings with data grouped by kind, ONE progress line for the rest, then the body-log patterns. */
export function InsightsView() {
  const { insights, common } = useT();
  const { outcome, retry } = useKeyedRead("", readInsights);

  // The cards arrive after the page, so the browser's own jump to "#TYPE:yoga" has nothing to land on yet.
  const loaded = outcome?.ok === true;
  useEffect(() => {
    if (!loaded) return;
    try {
      const hash = decodeURIComponent(window.location.hash.slice(1));
      const target = hash ? document.getElementById(hash) : null;
      if (target) {
        target.querySelector("details")?.setAttribute("open", "");
        target.scrollIntoView?.();
      }
    } catch {
      // a malformed fragment: stay at the top
    }
  }, [loaded]);

  let body;
  if (outcome === null) {
    body = (
      <p className="ui-sub wk-loading" role="status">
        {insights.loading}
      </p>
    );
  } else if (!outcome.ok) {
    body = (
      <section className="wk-error">
        <p role="alert">{errorMessage(outcome.error)}</p>
        <button type="button" className="ui-btn2" onClick={retry}>
          {insights.retry}
        </button>
      </section>
    );
  } else if (outcome.data.cards.length === 0) {
    body = (
      <>
        <p className="ui-sub" data-state="empty">
          {insights.emptyNoSessions(outcome.data.minSessions)}
        </p>
        <JournalCards journal={outcome.data.journal} />
        <BodyLogPatterns patterns={outcome.pain} />
      </>
    );
  } else {
    const { minSessions, cards } = outcome.data;
    const access = accessFor(minSessions);
    const progress = progressText(groupPatterns(cards, access), access);
    // A kind with cards that are all still waiting has no section: the progress line speaks for it.
    const sections = groupByKind(cards).filter(({ ready, notEnough }) => ready.length > 0 || notEnough.length === 0);
    body = (
      <>
        <Disclosure tone="explain" summary={common.explain}>
          {insights.explain.map((line) => (
            <p key={line}>{line}</p>
          ))}
        </Disclosure>
        <HowToRead />
        <div className="wk-groups ui-s8">
          <div className="wk-cols">
            {[sections.filter((x) => x.kind === "TYPE"), sections.filter((x) => x.kind !== "TYPE")]
              .filter((col) => col.length > 0)
              // keyed by the column's first kind: kinds are unique across columns
              .map((col) => (
                <div key={col[0].kind} className="wk-col">
                  {col.map(({ kind, ready }) => (
                    <Section key={kind} title={kindHeading(kind)}>
                      {ready.length === 0 ? (
                        <p className="ui-sub">{kindEmpty(kind)}</p>
                      ) : (
                        <List>
                          {ready.map((card) => (
                            <InsightCardView key={card.id} card={card} minSessions={minSessions} />
                          ))}
                        </List>
                      )}
                    </Section>
                  ))}
                </div>
              ))}
          </div>
          {progress && <ProgressLine>{progress}</ProgressLine>}
          {/* One note, two sentences: the method, then the guardrail (one paragraph saves a gap on the phone budget). */}
          <p className="ui-sub wk-intro">
            {insights.intro} <span>{guardrail()}</span>
          </p>
        </div>
        <div className="ui-s4 wk-groups">
          <JournalCards journal={outcome.data.journal} />
          <BodyLogPatterns patterns={outcome.pain} />
        </div>
      </>
    );
  }

  return (
    <>
      <PageHeader title={insights.pageTitle} deck={insights.deck} settings />
      <main className="ui-main">{body}</main>
    </>
  );
}
