import type { ReactNode } from "react";

/** The one line that stands in for every list item that cannot say anything yet (system.md 4.7). */
export function ProgressLine({ children, className = "" }: { children: ReactNode; className?: string }) {
  return <p className={`ui-sub ui-wait ${className}`.trim()}>{children}</p>;
}
