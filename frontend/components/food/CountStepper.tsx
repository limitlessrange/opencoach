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
}: {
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
      <button type="button" aria-label={`${label}: ${t.week.extra.less}`} onClick={() => onStep(-1)}>
        <span aria-hidden="true">−</span>
      </button>
      <input
        id={id}
        role="spinbutton"
        aria-label={label}
        inputMode="decimal"
        value={value}
        aria-valuemin={MIN_COUNT}
        aria-valuemax={max}
        aria-valuenow={count ?? undefined}
        aria-valuetext={count === null ? undefined : valueText}
        aria-invalid={count === null || count > max || undefined}
        onChange={(e) => onText(e.target.value)}
        onKeyDown={(e) => {
          if (e.key === "ArrowUp" || e.key === "ArrowDown") {
            e.preventDefault();
            onStep(e.key === "ArrowUp" ? 1 : -1);
          }
        }}
      />
      <button type="button" aria-label={`${label}: ${t.week.extra.more}`} onClick={() => onStep(1)}>
        <span aria-hidden="true">+</span>
      </button>
      {word && <span className="fa-countword">{word}</span>}
    </span>
  );
}
