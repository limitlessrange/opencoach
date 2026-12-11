"use client";

import { isoToWeekday } from "@/lib/weigh";
import { weekdayLabel } from "@/lib/planWeek";

/**
 * D80 section 2 / D81 section 5 (N8): seven independent day toggles in an equal-width grid, shared by the Weegdagen picker
 * and the fixed-meal Dagen picker. 4 + 3 below 38rem, one row of 7 from it, one checkbox row per day with the long names
 * when very narrow (AX sizes, 200 % zoom); never a flowing row (a widening check must not move the next day under the
 * thumb). Selected = the answer look (knob, `edge` ring, check, 640), not an ink fill. Days are ISO numbers 1 (Monday) to 7.
 * The checkbox is named with the long weekday, so a screen reader and a test find "Vrijdag".
 */
export function DayGrid({ selected, onToggle, name }: { selected: number[]; onToggle: (isoDay: number) => void; name: string }) {
  return (
    <div className="cs-daysbox">
      <div className="cs-days">
        {[1, 2, 3, 4, 5, 6, 7].map((d) => {
          const day = isoToWeekday(d);
          const on = selected.includes(d);
          return (
            <label key={d} className="cs-day" data-on={on || undefined}>
              <input type="checkbox" name={name} value={d} checked={on} aria-label={weekdayLabel(day, "long")} onChange={() => onToggle(d)} />
              <span className="cs-day-tick" aria-hidden="true">
                {on ? "✓" : ""}
              </span>
              <span className="cs-day-short" aria-hidden="true">
                {weekdayLabel(day)}
              </span>
              <span className="cs-day-long" aria-hidden="true">
                {weekdayLabel(day, "long")}
              </span>
            </label>
          );
        })}
      </div>
    </div>
  );
}
