"use client";

import { useCallback, useEffect, useRef, useState } from "react";
import { useT } from "@/components/i18n/LangProvider";
import { PageHeader } from "@/components/ui/PageHeader";
import { getEnergyPatterns, type EnergyPatterns } from "@/lib/api";
import { itemIcon, itemNames, momentEffectText, patternSentence, type Words } from "@/lib/energy";
import { fill } from "@/lib/planWords";
import { ConsentAgainSheet } from "./ConsentAgainSheet";
import { EnergyIcon } from "./EnergyIcons";
import { MeasuredPart } from "./MeasuredPart";
import "./day.css";

/** At most this many progress lines (ADR 0034 section 9: the server sends at most 5; the page never shows more). */
export const PROGRESS_CAP = 5;

/**
 * The patterns read (ui-states.md "Reads, writes and polls"): one request counter (an answer applies only when it is the newest
 * one sent), the error shows only while nothing was ever shown, and there is no poll: the page does not change by itself, a retry
 * or an agreement reads once more. Own items carry their name in the body (archived ones too).
 */
function usePatterns() {
  const [data, setData] = useState<EnergyPatterns | null>(null);
  const [failed, setFailed] = useState(false);
  const seq = useRef(0);
  const applied = useRef(0);
  const read = useCallback(() => {
    const mine = ++seq.current;
    void getEnergyPatterns().then(
      (patterns) => {
        if (mine < applied.current) return;
        applied.current = mine;
        setData(patterns);
      },
      () => {
        if (mine === seq.current) setFailed(true);
      },
    );
  }, []);
  useEffect(() => {
    read();
  }, [read]);
  const retry = useCallback(() => {
    setFailed(false);
    read();
  }, [read]);
  return { data, failed: failed && data === null, retry };
}

/** `/energie/gegevens`: "Wat je ziet in je gegevens" (ADR 0034 section 10, design 9.3). The note comes first and is never folded away. */
export function EnergyPatternsView() {
  const { energy } = useT();
  const e = energy.words as Words;
  const { data, failed, retry } = usePatterns();
  return (
    <>
      <PageHeader title={e["energy.patterns.title"]} back={{ href: "/energie", label: e["energy.title"] }} backClass="ed-back" />
      {data ? <Body data={data} onAgreed={retry} /> : failed ? <PatternsError onRetry={retry} /> : <Loading />}
    </>
  );
}

function Loading() {
  return (
    <main className="ui-main ed-main" aria-busy="true" data-state="loading">
      <div className="ed-col">
        <div className="ed-skel" style={{ height: 64, maxWidth: "34rem" }} />
        <div className="ed-skel" style={{ height: 320 }} />
      </div>
      <div className="ed-col">
        <div className="ed-skel" style={{ height: 200 }} />
      </div>
    </main>
  );
}

/** Nothing was ever shown and the read failed (also: the backend is not reachable). */
function PatternsError({ onRetry }: { onRetry: () => void }) {
  const { energy } = useT();
  const e = energy.words as Words;
  return (
    <main className="ui-main ed-narrow" data-state="error">
      <div className="ed-error-box">
        <p className="en-p" role="alert">
          {e["energy.error"]}
        </p>
        <button type="button" className="en-secondary" onClick={onRetry}>
          {e["energy.retry"]}
        </button>
      </div>
    </main>
  );
}

function Body({ data: patterns, onAgreed }: { data: EnergyPatterns; onAgreed: () => void }) {
  const { energy, journal, batteries } = useT();
  const e = energy.words as Words;
  const b = batteries.words as Words;
  const [consent, setConsent] = useState(false);

  if (patterns.state === "CONSENT_MISSING") {
    return (
      <main className="ui-main ed-narrow" data-state="consent-missing">
        <section className="ed-now">
          <p className="en-p">{e["energy.consentMissing"]}</p>
          <button type="button" className="en-primary" aria-haspopup="dialog" onClick={() => setConsent(true)}>
            {e["energy.consentMissing.read"]}
          </button>
          <p className="en-p2">{e["energy.consentMissing.kept"]}</p>
        </section>
        {consent && (
          <ConsentAgainSheet
            onAgreed={() => {
              setConsent(false);
              onAgreed();
            }}
            onClose={() => setConsent(false)}
          />
        )}
      </main>
    );
  }

  const names = (item: Parameters<typeof itemNames>[2]) => itemNames(e, journal.items, item);
  const { cards, momentEffects: effects } = patterns;
  const progress = patterns.progress.filter((p) => p.sampleSize >= 1).slice(0, PROGRESS_CAP);
  const unclearNames = patterns.unclear.map((u) => names(u.item).label).filter((l) => l.trim() !== "");
  return (
    <main className="ui-main ed-main" data-state="OK">
      <p className="ed-pnote">{e["energy.patterns.note"]}</p>
      <div className="ed-col">
        {patterns.lookback.loggingDays > 0 && (
          <p className="en-p2">{fill(e["energy.patterns.since"], { weeks: patterns.lookback.weeks, n: patterns.lookback.loggingDays })}</p>
        )}
        <section className="ed-sec" aria-labelledby="ed-cards-h">
          <h2 id="ed-cards-h" className="ed-h2">
            {e["energy.patterns.cards.title"]}
          </h2>
          {cards.length === 0 ? (
            // somebody with items that show no clear link already logs: never "log what you do" (ADR 0034 19.6)
            <p className="en-p">{unclearNames.length > 0 ? e["energy.patterns.none"] : b["battery.patterns.empty"]}</p>
          ) : (
            <ul className="ed-finds">
              {cards.map((c, i) => {
                const n = names(c.item);
                const icon = itemIcon(c.item);
                return (
                  <li key={i} className="ed-find">
                    <span className="ed-lab">
                      {icon && <EnergyIcon name={icon} />}
                      {n.label}
                    </span>
                    <p>{fill(patternSentence(e, b, c.metric, c.valence) ?? "", { item: n.inline })}</p>
                    <span className="ed-n">{fill(e["energy.patterns.count"], { with: c.withDays, without: c.withoutDays })}</span>
                  </li>
                );
              })}
            </ul>
          )}
        </section>
        {patterns.measured && <MeasuredPart measured={patterns.measured} />}
      </div>
      <div className="ed-col">
        {effects.length > 0 && (
          <section className="ed-sec" aria-labelledby="ed-fx-list-h">
            <h2 id="ed-fx-list-h" className="ed-h2">
              {e["energy.patterns.effects.title"]}
            </h2>
            <ul className="ed-finds">
              {effects.map((m, i) => (
                <li key={i} className="ed-find">
                  <p>{momentEffectText(e, names(m.item).inline, m.extraMean, m.n)}</p>
                </li>
              ))}
            </ul>
          </section>
        )}
        {unclearNames.length > 0 && (
          <section className="ed-sec" aria-labelledby="ed-unclear-h">
            <h2 id="ed-unclear-h" className="ed-h2">
              {e["energy.patterns.unclear.title"]}
            </h2>
            <p className="en-p ed-unclear">{unclearNames.join(", ")}</p>
            {progress.length === 0 && <p className="en-p2">{e["energy.patterns.how"]}</p>}
          </section>
        )}
        {progress.length > 0 && (
          <section className="ed-sec" aria-labelledby="ed-prog-h">
            <h2 id="ed-prog-h" className="ed-h2">
              {e["energy.patterns.progress.title"]}
            </h2>
            <ul className="ed-progs">
              {progress.map((p, i) => {
                const n = Math.max(0, Math.min(PROGRESS_CAP, p.sampleSize));
                return (
                  <li key={i} className="ed-prog">
                    <span aria-hidden="true">{names(p.item).label}</span>
                    <span className="ed-tally" aria-hidden="true">
                      {[1, 2, 3, 4, 5].map((k) => (
                        <i key={k} data-on={k <= n ? "" : undefined} />
                      ))}
                    </span>
                    <span className="ed-c" aria-hidden="true">
                      {fill(e["energy.patterns.progress.row"], { n })}
                    </span>
                    <span className="ed-sr">{fill(e["energy.patterns.progress"], { item: names(p.item).inline, n })}</span>
                  </li>
                );
              })}
            </ul>
            <p className="en-p2">{e["energy.patterns.how"]}</p>
          </section>
        )}
      </div>
    </main>
  );
}
