"use client";

import { useRef, type KeyboardEvent } from "react";

export interface TrackOption<V extends string | number> {
  value: V;
  label: string;
}

/**
 * v4 §4/§8 segmented track (D1): ONE object per question, a 1 pt `edge` outline at rest, `hair` dividers, selected =
 * ink fill + ✓ + `surface` text. A radio group: arrow keys move the focus (roving tabindex), Space / Enter / click
 * select; selecting IS the answer (the caller saves it). Re-selecting the selected segment does nothing (D3: no
 * invisible deselect). `size` 56 = energy, 48 = spot questions.
 */
export function Track<V extends string | number>({
  label,
  options,
  value,
  onSelect,
  size = 48,
  className = "",
  describedBy,
}: {
  label: string;
  options: TrackOption<V>[];
  value: V | null;
  onSelect: (value: V) => void;
  size?: 48 | 56;
  className?: string;
  /** The id of the line that describes the group (the all-spots row's line, v5 §13.5 "Spoken"). */
  describedBy?: string;
}) {
  const refs = useRef<(HTMLButtonElement | null)[]>([]);
  const selected = options.findIndex((o) => o.value === value);
  const tabStop = selected >= 0 ? selected : 0;

  const pick = (v: V) => {
    if (v !== value) onSelect(v);
  };

  const onKeyDown = (e: KeyboardEvent<HTMLButtonElement>, i: number) => {
    const n = options.length;
    const to = e.key === "ArrowRight" || e.key === "ArrowDown" ? (i + 1) % n : e.key === "ArrowLeft" || e.key === "ArrowUp" ? (i - 1 + n) % n : e.key === "Home" ? 0 : e.key === "End" ? n - 1 : -1;
    if (to >= 0) {
      e.preventDefault();
      refs.current[to]?.focus();
    }
  };

  return (
    <div className={`ui-track${size === 56 ? " ui-track-56" : ""} ${className}`.trim()} role="radiogroup" aria-label={label} aria-describedby={describedBy}>
      {options.map((o, i) => {
        const on = o.value === value;
        return (
          <button
            key={String(o.value)}
            ref={(el) => {
              refs.current[i] = el;
            }}
            type="button"
            role="radio"
            aria-checked={on}
            tabIndex={i === tabStop ? 0 : -1}
            onClick={() => pick(o.value)}
            onKeyDown={(e) => onKeyDown(e, i)}
          >
            {on && (
              <svg viewBox="0 0 12 12" aria-hidden="true" focusable="false">
                <path d="M2 6.5 5 9.5 10 2.5" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" />
              </svg>
            )}
            {o.label}
          </button>
        );
      })}
    </div>
  );
}
