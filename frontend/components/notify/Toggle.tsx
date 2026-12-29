"use client";

import { useId } from "react";

/**
 * D79: the toggle row is a checkbox with `role="switch"`. The headline names it, the line under it describes it. The text
 * and the switch wrap (flex-wrap), so at 200 % text or 320 px the switch drops under the text instead of breaking a word.
 *
 * D93 (Instellingen › Functies): `consequence` is the line that names the price of each state. Both texts sit in the one
 * grid cell, so the row has the height of the longer one and a tap crossfades them (150 ms, cut under Reduce Motion)
 * without moving anything below. On it reads ink2, off it reads ink: an off row is never dimmer than an on row. `reason`
 * is the third line (ink3), a second `aria-describedby` id; it is absent when null. `describedBy` is the id of a line outside
 * the label that describes the switch as well, or in place of `consequence`.
 */
export function Toggle({
  label,
  sub,
  consequence,
  reason,
  describedBy,
  checked,
  onChange,
  disabled,
}: {
  disabled?: boolean;
  label: string;
  sub?: string;
  consequence?: { on: string; off: string };
  reason?: string | null;
  describedBy?: string;
  checked: boolean;
  onChange: (next: boolean) => void;
}) {
  const id = useId();
  const head = `${id}-h`;
  const line = `${id}-s`;
  const why = `${id}-r`;
  const described = [consequence || sub ? line : null, reason ? why : null, describedBy].filter(Boolean).join(" ");
  return (
    <label className="nf-toggle">
      <span className="nf-toggle-text">
        <span id={head} className="nf-toggle-h">
          {label}
        </span>
        {consequence ? (
          <span id={line} className="nf-sub nf-cons">
            <span className="nf-cons-t nf-cons-on" data-shown={checked} aria-hidden={!checked}>
              {consequence.on}
            </span>
            <span className="nf-cons-t nf-cons-off" data-shown={!checked} aria-hidden={checked}>
              {consequence.off}
            </span>
          </span>
        ) : (
          sub && (
            <span id={line} className="nf-sub">
              {sub}
            </span>
          )
        )}
        {reason && (
          <span id={why} className="nf-sub nf-reason">
            {reason}
          </span>
        )}
      </span>
      <input type="checkbox" role="switch" className="nf-switch" checked={checked} disabled={disabled} aria-busy={disabled || undefined} aria-labelledby={head} aria-describedby={described || undefined} onChange={(e) => onChange(e.target.checked)} />
    </label>
  );
}
