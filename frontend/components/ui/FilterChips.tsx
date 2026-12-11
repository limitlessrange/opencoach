import type { ReactNode } from "react";

/** The chosen chip's check: the state is never colour alone (weight, outline and ✓). */
export function ChipCheck() {
  return (
    <svg viewBox="0 0 16 16" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true" focusable="false">
      <path d="M3.5 8.5l3 3 6-7" />
    </svg>
  );
}

/**
 * The ONE chip style under Verloop (ADR 0028 item 10, the app's `GcFilterChips`): used by Dagboek | Lichaam (links,
 * `aria-current`) and the Trainingen type filters (buttons, `aria-pressed`). Children are the chips themselves.
 */
export function FilterChips({ label, children }: { label: string; children: ReactNode }) {
  return (
    <div className="ui-fchips" role="group" aria-label={label}>
      {children}
    </div>
  );
}
