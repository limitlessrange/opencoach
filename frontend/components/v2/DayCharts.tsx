"use client";

import { useEffect, useState } from "react";
import { useT } from "@/components/i18n/LangProvider";
import { getHistory, type History } from "@/lib/api";
import { loadError } from "@/lib/errors";
import { nb } from "@/lib/food";
import { Section } from "@/components/ui/Section";
import { ExplainedChart } from "./ExplainedChart";
import { SmallMultiples } from "./SmallMultiples";

type Read = { kind: "loading" } | { kind: "error"; error: unknown } | { kind: "ready"; history: History };

/**
 * Dagen's evidence (v2 §3): the HRV explained chart (with its own range control) and the 14-night small multiples,
 * from ONE /api/history?days=28 read that both share; the chart reads other ranges itself. The focus night is the
 * viewed day when it is in the series, else the server's today.
 */
export interface DayHistory {
  read: Read;
  retry: () => void;
}

/**
 * The one 28-day read of the charts. A page that redraws its blocks (Dagen crosses 1100 px: one or two columns) holds it above them and
 * passes it as `source`, so the charts come back from the page's copy and read nothing again; `enabled` false = the page holds none.
 */
export function useDayHistory(enabled = true): DayHistory {
  const [read, setRead] = useState<Read>({ kind: "loading" });
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    if (!enabled) return;
    let live = true;
    getHistory(28).then(
      (history) => live && setRead({ kind: "ready", history }),
      (error: unknown) => live && setRead({ kind: "error", error }),
    );
    return () => {
      live = false;
    };
  }, [attempt, enabled]);
  return { read, retry: () => setAttempt((n) => n + 1) };
}

export function DayCharts({
  focusDate,
  className = "",
  multiplesClassName = "",
  source,
}: {
  focusDate: string | null;
  className?: string;
  multiplesClassName?: string;
  source?: DayHistory;
}) {
  const { v2, home } = useT();
  const own = useDayHistory(source === undefined);
  const { read, retry } = source ?? own;

  return (
    <>
      <Section title={nb(v2.hrvChart.section)} className={className}>
        {read.kind === "error" ? (
          <div className="v2-xc-state">
            <div>
              <p role="alert">{loadError(read.error, v2.hrvChart.error)}</p>
              <button type="button" className="ui-btn2" onClick={retry}>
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
        <Section title={nb(v2.multiples.title)} className={multiplesClassName}>
          <SmallMultiples history={read.history} focusDate={focusDate} />
        </Section>
      )}
    </>
  );
}
