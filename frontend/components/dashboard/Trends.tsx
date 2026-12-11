import { useT } from "@/components/i18n/LangProvider";
import { Disclosure } from "@/components/ui/Disclosure";
import type { MetricUnit, Trend, TrendMetric } from "@/lib/api";
import { formatMetricValue } from "@/lib/format";

const UNIT: Record<TrendMetric, MetricUnit> = {
  RESTING_HR: "bpm",
  HRV: "ms",
  SLEEP_SCORE: "score",
  SLEEP_DURATION: "seconds",
  BODY_BATTERY_AT_WAKE: "level",
};
const GLYPH = { UP: "↗", DOWN: "↘", STABLE: "→" } as const;
/** ADR 0011 section 2: below these counts of days there is no trend. */
const MIN_RECENT = 20;
const MIN_LONG = 90;

/**
 * Trends in words (ADR 0011 section 2): the last 30 days against the last 6 months, one line per recovery metric, with an
 * arrow, a word and both numbers. The direction is not a verdict: rising is not "better". Behind a closed disclosure so
 * Day details keeps its budget.
 */
export function Trends({ trends }: { trends: Trend[] }) {
  const { day } = useT();
  const t = day.trends;
  return (
    <Disclosure summary={t.summary} className="day-trends">
      <p className="ui-sub">{t.note}</p>
      <ul className="day-trend-list">
        {trends.map((x) => {
          const unit = UNIT[x.metric];
          return (
            <li key={x.metric} data-metric={x.metric} data-status={x.status}>
              <span className="day-trend-name">{t.label[x.metric]}</span>
              {x.status === "OK" && x.direction !== null ? (
                <>
                  <b>
                    <span aria-hidden="true">{GLYPH[x.direction]} </span>
                    {t.direction[x.direction]}
                  </b>
                  <span className="ui-sub">{t.numbers(formatMetricValue(x.recent.mean, unit), formatMetricValue(x.longTerm.mean, unit))}</span>
                </>
              ) : (
                <span className="ui-sub day-trend-wait">
                  {x.recent.n < MIN_RECENT ? t.notEnough(x.recent.n, MIN_RECENT) : t.notEnough(x.longTerm.n, MIN_LONG)}
                </span>
              )}
            </li>
          );
        })}
      </ul>
    </Disclosure>
  );
}
