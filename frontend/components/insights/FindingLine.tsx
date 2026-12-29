import type { ReactNode } from "react";
import "./insights.css";

/**
 * The finding of a row. With a `note` (the fixed-days sentence, ADR 0008 amendment 2026-12-28 point 5) it stands under the
 * finding inside the same summary: visible without a tap, and a screen reader reads it right after the finding.
 */
export function FindingLine({ note, children }: { note: string | null; children: ReactNode }) {
  const finding = <span className="wk-finding">{children}</span>;
  if (!note) return finding;
  return (
    <span className="wk-main">
      {finding}{" "}
      <span className="wk-fixed">{note}</span>
    </span>
  );
}
