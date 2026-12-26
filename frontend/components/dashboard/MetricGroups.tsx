import type { DashboardDay } from "@/lib/api";
import {
  DASH,
  formatCode,
  hrvBandNote,
  formatLabel,
  formatMetricValue,
  formatNumber,
  formatSigned,
  minutesToHm,
} from "@/lib/format";
import { keepRanges } from "@/lib/rangeText";
import { sleepFeedbackText } from "@/lib/sleepFeedback";
import { useT } from "@/components/i18n/LangProvider";
import type { Dict } from "@/lib/i18n";
import { List } from "@/components/ui/List";
import { Section } from "@/components/ui/Section";
import { AverageDetails, Facts, FactsRow, MetricRow } from "./Metric";
import { GoalProgress, StackedBar } from "./Bars";

const QUALIFIERS = ["EXCELLENT", "GOOD", "FAIR", "POOR"];

/** True when the day has no value at all, not even a partial one (U10). */
export function hasNoData(day: DashboardDay): boolean {
  const { sleep, hrv, bodyBattery: bb, stress, activity } = day;
  const values = [
    sleep.score.value,
    sleep.duration.value,
    hrv.lastNight.value,
    hrv.weeklyAvg,
    day.restingHeartRate.value,
    bb.atWake.value,
    bb.charged,
    bb.drained,
    bb.highest,
    bb.lowest,
    stress.average.value,
    stress.max,
    activity.steps.value,
    activity.intensityMinutes.value,
    sleep.stages.deepSeconds,
    sleep.stages.lightSeconds,
    sleep.stages.remSeconds,
    sleep.stages.awakeSeconds,
    stress.durations.restSeconds,
    stress.durations.lowSeconds,
    stress.durations.mediumSeconds,
    stress.durations.highSeconds,
  ];
  return day.readiness.status === "INSUFFICIENT_DATA" && values.every((v) => v == null);
}

/**
 * R19: "Sleep need 8:45 (usually 8:00)". The "(usually …)" shows only when the baseline is known and differs as
 * displayed (h:mm); equal or unknown baselines add nothing ("Sleep need 8:00", "Sleep need —").
 */
function sleepNeedText(actual: number | null, baseline: number | null, g: Dict["day"]["groups"]): string {
  const a = minutesToHm(actual);
  const b = minutesToHm(baseline);
  return g.sleepNeed(a, baseline != null && a !== b ? b : null);
}

/**
 * The two metric sections of Day details (U4): "Last night" (complete by morning, judged) and "Today so far"
 * (running totals), as ruled lists whose rows open to the trend. Returned as a fragment: the page grid places them.
 *
 * `soFarToday`: the day is the server's today, so the cumulative metrics (steps, intensity minutes, average stress,
 * Body Battery charged/drained) are running totals without a delta (ADR 0004 section 5). On every day, past or not,
 * those metrics are never judged (U8): sign and neutral words only. A day with no data at all is one sentence (U10).
 */
export function MetricGroups({ day, soFarToday = false }: { day: DashboardDay; soFarToday?: boolean }) {
  const g = useT().day.groups;
  const todayTitle = soFarToday ? g.todaySoFar : g.duringDay;
  if (hasNoData(day)) {
    // R21: both headings stay, each with the one sentence.
    return (
      <>
        <Section title={g.lastNight} className="ui-s7">
          <p className="dayEmpty">{g.noSleep}</p>
        </Section>
        <Section title={todayTitle} className="ui-s5">
          <p className="dayEmpty">{g.noActivity}</p>
        </Section>
      </>
    );
  }

  const { sleep, hrv, bodyBattery, stress, activity } = day;
  const feedback = sleepFeedbackText(sleep.feedback);
  const band = hrv.band;
  const hrvStatusSet = hrv.status != null && hrv.status !== "" && hrv.status !== "NONE";
  const chargedState = bodyBattery.charged == null && bodyBattery.drained == null ? "empty" : soFarToday ? "sofar" : "compared";
  const charged = formatSigned(bodyBattery.charged, 0);
  const drained = bodyBattery.drained == null ? DASH : formatSigned(-bodyBattery.drained, 0);

  return (
    <>
      <Section title={g.lastNight} className="ui-s7">
        {feedback !== null && (
          <p className="ui-sub day-feedback" data-testid="sleep-feedback">
            {feedback}
          </p>
        )}
        <List>
          <MetricRow label={g.sleepScore} metric={sleep.score} higherIsBetter recoveryKey="sleepScore">
            <p className="ui-sub">{g.dashedLine}</p>
            <p className="metricNote">{g.quality(formatLabel(sleep.qualifier, QUALIFIERS))}</p>
          </MetricRow>
          <MetricRow label={g.sleepDuration} metric={sleep.duration} higherIsBetter recoveryKey="sleepDuration">
            <StackedBar
              label={g.sleepStages}
              segments={[
                { key: "deep", label: g.deep, seconds: sleep.stages.deepSeconds, rank: 1 },
                { key: "light", label: g.light, seconds: sleep.stages.lightSeconds, rank: 2 },
                { key: "rem", label: g.rem, seconds: sleep.stages.remSeconds, rank: 3 },
                { key: "awake", label: g.awake, seconds: sleep.stages.awakeSeconds, rank: 4 },
              ]}
            />
            <p className="metricNote">{sleepNeedText(sleep.needMinutes.actual, sleep.needMinutes.baseline, g)}</p>
          </MetricRow>
          <MetricRow
            label={g.hrv}
            metric={hrv.lastNight}
            higherIsBetter
            recoveryKey="hrv"
            band={{ low: band.balancedLow, high: band.balancedUpper }}
          >
            <Facts
              items={[
                [g.weeklyAverage, formatMetricValue(hrv.weeklyAvg, "ms")],
                ...(hrvStatusSet ? [[g.status, formatCode(hrv.status)] as [string, string]] : []),
              ]}
            />
            <p className="metricNote">{keepRanges(hrvBandNote(band))}</p>
          </MetricRow>
          <MetricRow label={g.restingHr} metric={day.restingHeartRate} higherIsBetter={false} recoveryKey="restingHr" />
          <MetricRow label={g.bodyBatteryAtWake} metric={bodyBattery.atWake} higherIsBetter recoveryKey="bodyBatteryAtWake">
            <Facts
              items={[
                [g.highest, formatNumber(bodyBattery.highest)],
                [g.lowest, formatNumber(bodyBattery.lowest)],
              ]}
            />
          </MetricRow>
          <AverageDetails
            items={[
              { label: g.sleepScore, metric: sleep.score },
              { label: g.sleepDuration, metric: sleep.duration },
              { label: g.hrv, metric: hrv.lastNight },
              { label: g.restingHr, metric: day.restingHeartRate },
              { label: g.bodyBatteryAtWake, metric: bodyBattery.atWake },
            ]}
          />
        </List>
      </Section>

      <Section title={todayTitle} className="ui-s5">
        <List>
          <MetricRow label={g.steps} metric={activity.steps} higherIsBetter={null} soFarToday={soFarToday}>
            {soFarToday && <p className="ui-sub">{g.runningTotals}</p>}
            <p className="ui-sub">
              {soFarToday ? g.dashedLineHollow : g.dashedLine}
            </p>
            <GoalProgress value={activity.steps.value} goal={activity.stepGoal} label={g.stepsTowardGoal} />
          </MetricRow>
          <MetricRow label={g.intensityMinutes} metric={activity.intensityMinutes} higherIsBetter={null} soFarToday={soFarToday}>
            <p className="metricNote">
              {g.intensityBreakdown(formatNumber(activity.intensityMinutesBreakdown.moderate), formatNumber(activity.intensityMinutesBreakdown.vigorous))}
            </p>
            <p className="metricNote">{g.weeklyGoal(formatNumber(activity.intensityMinutesBreakdown.goal))}</p>
          </MetricRow>
          <MetricRow label={g.averageStress} metric={stress.average} higherIsBetter={null} soFarToday={soFarToday}>
            <Facts items={[[g.max, formatNumber(stress.max)]]} />
            <StackedBar
              label={g.stressLevels}
              segments={[
                { key: "rest", label: g.stressRest, seconds: stress.durations.restSeconds, rank: 4 },
                { key: "low", label: g.stressLow, seconds: stress.durations.lowSeconds, rank: 3 },
                { key: "medium", label: g.stressMedium, seconds: stress.durations.mediumSeconds, rank: 2 },
                { key: "high", label: g.stressHigh, seconds: stress.durations.highSeconds, rank: 1 },
              ]}
            />
          </MetricRow>
          <FactsRow
            label={g.bodyBattery}
            state={chargedState}
            value={bodyBattery.charged == null && bodyBattery.drained == null ? DASH : `${charged} / ${drained}`}
            note={soFarToday ? g.chargedDrainedSoFar : g.chargedDrained}
          />
          <AverageDetails
            items={[
              { label: g.steps, metric: activity.steps },
              { label: g.intensityMinutes, metric: activity.intensityMinutes },
              { label: g.averageStress, metric: stress.average },
            ]}
          />
        </List>
      </Section>
    </>
  );
}
