import type { ReactNode } from "react";
import type { Metric } from "@/lib/api";
import {
  type DeltaTone,
  formatBaselineMean,
  formatDeltaVsAverage,
  formatHoursMinutes,
  formatMetricValue,
  isZeroDelta,
} from "@/lib/format";
import { useT } from "@/components/i18n/LangProvider";
import type { Dict } from "@/lib/i18n";
import { recoveryVerdict, type RecoveryMetricKey } from "@/lib/verdict";
import { Disclosure } from "@/components/ui/Disclosure";
import { Sparkline } from "./Sparkline";
import "./metrics.css";

/** "Steps" -> "Steps, so far today" for a running total on the current day (ADR 0004 §5). */
function soFarTodayLabel(label: string, soFarToday: boolean, t: Dict): string {
  return soFarToday ? t.day.metric.soFarToday(label) : label;
}

/** `.metric[data-state]`: what the block can say about its value (direction §8.1). Only recovery metrics are "judged". */
export type MetricState = "judged" | "compared" | "sofar" | "building" | "empty";

/**
 * The building-baseline counter (direction §1.5.5): `total` small dots, the first `filled` of them filled. Decorative
 * and aria-hidden: the "n of 4 days" text next to it is what assistive tech reads.
 */
function BaselineDots({ filled, total }: { filled: number; total: number }) {
  const n = Math.max(0, Math.min(total, Math.floor(filled)));
  return (
    <span className="baselineDots" aria-hidden="true">
      {Array.from({ length: total }, (_, i) => (
        <span key={i} className="baselineDot" data-filled={i < n} />
      ))}
    </span>
  );
}

/**
 * What a metric block says (C6, direction §8.1): its state, the 7-day line and the tone of that line.
 * "judged" is only for recovery metrics (`higherIsBetter` set); cumulative ones (`null`) are "compared" when they
 * show a delta and "sofar" on the current day, where they get no delta at all (ADR 0004 §5, U8).
 */
type Band = { low: number | null; high: number | null } | null | undefined;

/**
 * How a metric is judged. A recovery metric always comes with its margin key (P1: its 28-day SD, R16 fixed margin
 * as fallback), so a new recovery metric cannot skip
 * the margin by forgetting a prop; a cumulative metric (`null`) is never judged and has no margin (U8).
 */
export type Judging =
  | { higherIsBetter: boolean; recoveryKey: RecoveryMetricKey }
  | { higherIsBetter: null; recoveryKey?: never };

function describeMetric(
  metric: Metric,
  { higherIsBetter, recoveryKey }: Judging,
  soFarToday: boolean,
  band: Band,
  t: Dict,
): { state: MetricState; text: string; tone: DeltaTone; learnedDays: number | null } {
  const m = t.day.metric;
  const { unit, baseline7d: b7 } = metric;
  const sofar = soFarToday && higherIsBetter === null;
  const state: MetricState =
    metric.value == null ? "empty" : sofar ? "sofar" : !b7.valid ? "building" : higherIsBetter === null ? "compared" : "judged";
  const mean = formatBaselineMean(b7.mean, unit);
  if (!b7.valid)
    return { state, text: m.learning(b7.sampleDays), tone: "neutral", learnedDays: b7.sampleDays };
  if (sofar) return { state, text: m.sofarAverage(mean), tone: "neutral", learnedDays: null };
  const words = metric.value == null ? null : formatDeltaVsAverage(metric.deltaVs7d, b7.mean, unit);
  // P2 (ADR 0004 §5): HRV inside Garmin's balanced band (inclusive) is never judged, whatever its delta. The
  // readiness factor uses the same band (R5), so the row must not contradict it. Only HRV, only with a complete band.
  if (
    words !== null &&
    recoveryKey === "hrv" &&
    metric.value != null &&
    band != null &&
    band.low != null &&
    band.high != null &&
    metric.value >= band.low &&
    metric.value <= band.high
  ) {
    return { state, text: isZeroDelta(metric.deltaVs7d, unit) ? words : m.withinBalanced(words), tone: "neutral", learnedDays: null };
  }
  // The verdict is the shared rule (ADR 0009 section 5.2, lib/verdict.ts), the same one the call uses: a row that says
  // "a strain sign" is exactly a WORSE sign. R16/R22 margins and P2 live there, on the serialized values.
  const verdict =
    recoveryKey === undefined
      ? "NO_DATA"
      : recoveryVerdict({
          key: recoveryKey,
          value: metric.value,
          deltaVs7d: metric.deltaVs7d,
          baseline7dValid: b7.valid,
          sd: metric.baseline28d.sd,
          hrvBand: band ? { balancedLow: band.low, balancedUpper: band.high } : null,
        });
  // R16: below the metric's margin a recovery metric is "in line": neutral, no colour, no valence word.
  if (words !== null && verdict === "IN_LINE")
    return { state, text: t.common.fmt.inLineWith(t.common.fmt.avgLabel, mean), tone: "neutral", learnedDays: null };
  const tone: DeltaTone = words === null ? "neutral" : verdict === "WORSE" ? "worse" : verdict === "BETTER" ? "better" : "neutral";
  // R6 (WCAG 1.4.1): recovery metrics say the valence in words too, so colour is not the only carrier.
  const valence = tone === "better" ? m.goodSign : tone === "worse" ? m.strainSign : "";
  return { state, text: words === null ? m.average(mean) : `${words}${valence}`, tone, learnedDays: null };
}

/**
 * One metric as a row of a ruled list (system.md 4.4): the label, the value and the one sentence about it in the
 * summary; the 7-day line (and the extras that belong to the metric) behind the row's disclosure.
 *
 * `higherIsBetter` decides the verdict WORDS, for recovery metrics only. `null` means the metric is cumulative
 * (steps, intensity minutes, average stress): it is NEVER judged, on any day (ADR 0004 section 5, U8). On the current
 * day (`soFarToday`) it also gets no delta at all, a hollow sparkline point and the label "so far today".
 * Colour never carries the verdict (system.md section 3): the words do.
 */
export function MetricRow({
  label,
  metric,
  higherIsBetter,
  recoveryKey,
  soFarToday = false,
  band = null,
  children,
}: Judging & {
  label: string;
  metric: Metric;
  soFarToday?: boolean;
  /** HRV's balanced range, drawn behind the sparkline. */
  band?: { low: number | null; high: number | null } | null;
  /** Extras that belong to this metric (stages, goal, facts), shown with the trend. */
  children?: ReactNode;
}) {
  const t = useT();
  const { unit, baseline7d: b7 } = metric;
  const { state, text, tone, learnedDays } = describeMetric(
    metric,
    higherIsBetter === null ? { higherIsBetter } : { higherIsBetter, recoveryKey: recoveryKey as RecoveryMetricKey },
    soFarToday,
    band,
    t,
  );
  const sofar = soFarToday && higherIsBetter === null;
  const bandOk = band && band.low != null && band.high != null ? { low: band.low, high: band.high } : null;
  return (
    <li className="mrow" data-state={state}>
      <Disclosure
        tone="row"
        summary={
          <>
            <span className="mrow-name">
              <span className="mrow-label">{soFarTodayLabel(label, sofar, t)}</span>
              <span className="ui-sub mrow-note" data-tone={tone}>
                {text}
                {learnedDays !== null && <BaselineDots filled={learnedDays} total={4} />}
              </span>
            </span>
            <b className="mrow-value">{formatMetricValue(metric.value, unit)}</b>
          </>
        }
      >
        <div className="mrow-body">
          <Sparkline
            days={metric.last7Days}
            unit={unit}
            format={unit === "seconds" ? formatHoursMinutes : undefined}
            reference={b7.valid ? b7.mean : null}
            band={bandOk}
            partial={sofar}
          />
          {children}
        </div>
      </Disclosure>
    </li>
  );
}

/** A row without a baseline or sparkline, just labelled facts (Body Battery charged/drained). One line, no disclosure. */
export function FactsRow({ label, state, value, note }: { label: string; state: MetricState; value: string; note: string }) {
  return (
    <li className="mrow mrow-plain" data-state={state}>
      <span className="mrow-name">
        <span className="mrow-label">{label}</span>
        <span className="ui-sub mrow-note">{note}</span>
      </span>
      <b className="mrow-value">{value}</b>
    </li>
  );
}

/** Label/value pairs. Values are already formatted (null -> DASH). */
export function Facts({ items }: { items: [string, string][] }) {
  return (
    <dl className="metricFacts">
      {items.map(([k, v]) => (
        <div key={k}>
          <dt>{k}</dt>
          <dd>{v}</dd>
        </div>
      ))}
    </dl>
  );
}

/** The 28-day averages of a group, behind a disclosure (U7). */
export function AverageDetails({ items }: { items: { label: string; metric: Metric }[] }) {
  const { metric: m } = useT().day;
  return (
    <li className="mrow-more">
      <Disclosure summary={m.averages28}>
        <dl className="metricFacts">
          {items.map(({ label, metric }) => {
            const b28 = metric.baseline28d;
            return (
              <div key={label}>
                <dt>{label}</dt>
                <dd>
                  {b28.valid ? (
                    m.average28(formatBaselineMean(b28.mean, metric.unit))
                  ) : (
                    <>
                      {m.learning28(b28.sampleDays)}
                      <BaselineDots filled={b28.sampleDays} total={14} />
                    </>
                  )}
                </dd>
              </div>
            );
          })}
        </dl>
      </Disclosure>
    </li>
  );
}
