import type { ReactNode } from "react";

/** A ruled list: hairlines, rows >= 48 px. `columns={2}` splits it in two from 64rem. */
export function List({ children, columns = 1, className = "" }: { children: ReactNode; columns?: 1 | 2; className?: string }) {
  return <ul className={`ui-list ${columns === 2 ? "ui-list-2" : ""} ${className}`.trim()}>{children}</ul>;
}

export function ListRow({ children, className }: { children: ReactNode; className?: string }) {
  return <li className={className}>{children}</li>;
}
