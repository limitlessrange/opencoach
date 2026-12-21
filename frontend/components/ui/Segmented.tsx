"use client";

import { useId } from "react";

export interface SegmentedOption {
  value: string;
  label: string;
  /** The spoken name when the visible label is only a number ("0,25 kg per week"); sighted users keep `label`. */
  spoken?: string;
}

/**
 * A segmented control of native radios (keyboard and screen readers for free) in a fieldset with a legend.
 * `value` null = unanswered (nothing pre-picked). `hideLegend` keeps the legend for assistive tech only.
 */
export function Segmented({
  legend,
  options,
  value,
  onChange,
  name,
  hideLegend = false,
  className = "",
  spokenLegend,
  describedBy,
}: {
  legend: string;
  options: SegmentedOption[];
  value: string | null;
  onChange: (value: string) => void;
  name?: string;
  hideLegend?: boolean;
  className?: string;
  /** The group's accessible name when it carries more than the visible legend ("Hoe snel, kg per week"). */
  spokenLegend?: string;
  /** The id of the note that describes the group. */
  describedBy?: string;
}) {
  const auto = useId();
  const group = name ?? auto;
  return (
    <fieldset className={`ui-seg ${className}`.trim()} aria-label={spokenLegend} aria-describedby={describedBy}>
      <legend className={hideLegend ? "ui-sr" : undefined}>{legend}</legend>
      <div>
        {options.map((o) => {
          const id = `${group}-${o.value}`;
          return (
            <span key={o.value}>
              <input type="radio" id={id} name={group} value={o.value} checked={value === o.value} aria-label={o.spoken} onChange={() => onChange(o.value)} />
              <label htmlFor={id}>{o.label}</label>
            </span>
          );
        })}
      </div>
    </fieldset>
  );
}
