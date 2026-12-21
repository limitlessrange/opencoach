import { useId } from "react";
import { useT } from "@/components/i18n/LangProvider";
import { formatHoursMinutes, formatNumber } from "@/lib/format";

export interface BarSegment {
  key: string;
  label: string;
  seconds: number | null;
  /** Position in the one ordered ramp, 1 (darkest) to 4 (lightest). Order, not meaning: never a verdict colour. */
  rank: 1 | 2 | 3 | 4;
}

/**
 * Stacked bar over the present (non-null) segments (direction §1.5.3): one ordered ramp, 2 px gaps (CSS), and direct
 * labels with h:mm for every segment (null -> DASH). With no present time there is no bar, only the labels.
 */
export function StackedBar({ label, segments }: { label: string; segments: BarSegment[] }) {
  const captionId = useId();
  const present = segments.filter((s) => s.seconds != null && s.seconds > 0);
  const total = present.reduce((sum, s) => sum + (s.seconds ?? 0), 0);
  return (
    <div className="stack">
      {total > 0 && (
        <div className="stackBar" aria-hidden="true">
          {present.map((s) => (
            <span
              key={s.key}
              className="stackSeg"
              data-seg={s.key}
              data-rank={s.rank}
              style={{ flexGrow: (s.seconds ?? 0) / total, flexBasis: 0 }}
            />
          ))}
        </div>
      )}
      <p id={captionId} className="stackCaption">
        {label}
      </p>
      <ul className="stackLabels" aria-labelledby={captionId}>
        {segments.map((s) => (
          <li key={s.key} data-seg={s.key}>
            <span className="stackKey" data-rank={s.rank} aria-hidden="true" />
            <span className="stackName">{s.label}</span> <span className="stackValue">{formatHoursMinutes(s.seconds)}</span>
          </li>
        ))}
      </ul>
    </div>
  );
}

/** Steps toward the goal: a progress bar (capped at 100%) and "9,412 of 8,000". */
export function GoalProgress({
  value,
  goal,
  label,
}: {
  value: number | null;
  goal: number | null;
  label: string;
}) {
  const { day } = useT();
  const showBar = value != null && goal != null && goal > 0;
  const pct = showBar ? Math.min(100, (value / goal) * 100) : 0;
  return (
    <div className="goal">
      {showBar && (
        <div
          className="goalTrack"
          role="progressbar"
          aria-label={label}
          aria-valuemin={0}
          aria-valuemax={goal}
          aria-valuenow={Math.min(value, goal)}
          aria-valuetext={day.goal.valueText(formatNumber(value), formatNumber(goal))}
        >
          <span className="goalFill" style={{ width: `${pct}%` }} />
        </div>
      )}
      <p className="goalText">{day.goal.text(formatNumber(value), formatNumber(goal))}</p>
    </div>
  );
}
