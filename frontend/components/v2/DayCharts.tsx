"use client";

import { useEffect, useState } from "react";
import { useT } from "@/components/i18n/LangProvider";
import { getHistory, type History } from "@/lib/api";
import { loadError } from "@/lib/errors";
import { Section } from "@/components/ui/Section";
import { ExplainedChart } from "./ExplainedChart";
import { SmallMultiples } from "./SmallMultiples";

type Read = { kind: "loading" } | { kind: "error"; error: unknown } | { kind: "ready"; history: History };

/**
 * Dagen's evidence (v2 §3): the HRV explained chart (with its own range control) and the 14-night small multiples,
 * from ONE /api/history?days=28 read that both share; the chart reads other ranges itself. The focus night is the
 * viewed day when it is in the series, else the server's today.
 */
export function DayCharts({ focusDate, className = "", multiplesClassName = "" }: { focusDate: string | null; className?: string; multiplesClassName?: string }) {
  const { v2, home } = useT();
  const [read, setRead] = useState<Read>({ kind: "loading" });
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    let live = true;
    getHistory(28).then(
      (history) => live && setRead({ kind: "ready", history }),
      (error: unknown) => live && setRead({ kind: "error", error }),
    );
    return () => {
      live = false;
    };
  }, [attempt]);

  return (
    <>
      <Section title={v2.hrvChart.section} className={className}>
        {read.kind === "error" ? (
          <div className="v2-xc-state">
            <div>
              <p role="alert">{loadError(read.error, v2.hrvChart.error)}</p>
              <button type="button" className="ui-btn2" onClick={() => setAttempt((n) => n + 1)}>
                {home.retry}
              </button>
            </div>
          </div>
        ) : read.kind === "loading" ? (
          <div className="v2-xc-state ui-skel" role="status" aria-label={v2.loading} />
        ) : (
          <ExplainedChart initial={read.history} focusDate={focusDate} />
        )}
      </Section>
      {read.kind === "ready" && (
        <Section title={v2.multiples.title} className={multiplesClassName}>
          <SmallMultiples history={read.history} focusDate={focusDate} />
        </Section>
      )}
    </>
  );
}
