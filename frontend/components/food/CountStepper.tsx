"use client";

import { MIN_COUNT } from "@/lib/portions";
import { useF } from "./useF";

/**
 * ADR 0030 (PO2): a count with - / + steppers (D71: 44 px round edge outline) as ONE accessible control: the input is a
 * spinbutton that speaks its value ("4 plakjes"); the buttons carry the existing stepper words (Minder / Meer), not the glyphs.
 * Steps of 0.5 up to 1, then 1; the text stays editable. `label` names the count; `word` is the portion word shown beside it.
 */
export function CountStepper({
  id,
  label,
  value,
  count,
  max,
  valueText,
  word,
  onText,
  onStep,
  describedBy,
  invalid,
  readOnly,
  untouched,
}: {
  /** The text still is the stored count: above the largest the client allows it is not marked (it is sent as stored). */
  untouched?: boolean;
  /** A write is on its way: the text and the buttons do nothing (the focus stays where it is). */
  readOnly?: boolean;
  /** The id of the error line that belongs to this count (a screen reader hears why). */
  describedBy?: string;
  /** An error from outside (a server answer) marks the count invalid as well. */
  invalid?: boolean;
  id: string;
  label: string;
  value: string;
  /** The parsed count; null when the text is not a count above 0. */
  count: number | null;
  max: number;
  /** What a screen reader says for the value, "4 plakjes". */
  valueText: string;
  word?: string;
  onText: (text: string) => void;
  onStep: (dir: 1 | -1) => void;
}) {
  const { t } = useF();
  return (
    <span className="fa-stepper fa-countstep" role="group" aria-label={label}>
      <button type="button" aria-label={`${label}: ${t.week.extra.less}`} aria-disabled={readOnly || undefined} onClick={() => !readOnly && onStep(-1)}>
        <span aria-hidden="true">−</span>
      </button>
      <input
        id={id}
        role="spinbutton"
        aria-label={label}
        inputMode="decimal"
        value={value}
        readOnly={readOnly}
        aria-valuemin={MIN_COUNT}
        aria-valuemax={max}
        aria-valuenow={count ?? undefined}
        aria-valuetext={count === null ? undefined : valueText}
        aria-invalid={count === null || (count > max && !untouched) || invalid || undefined}
        aria-describedby={describedBy}
        onChange={(e) => onText(e.target.value)}
        onKeyDown={(e) => {
          if (e.key === "ArrowUp" || e.key === "ArrowDown") {
            e.preventDefault();
            if (!readOnly) onStep(e.key === "ArrowUp" ? 1 : -1);
          }
        }}
      />
      <button type="button" aria-label={`${label}: ${t.week.extra.more}`} aria-disabled={readOnly || undefined} onClick={() => !readOnly && onStep(1)}>
        <span aria-hidden="true">+</span>
      </button>
      {word && <span className="fa-countword">{word}</span>}
    </span>
  );
}
