import Link from "next/link";
import { useId, type ReactNode } from "react";

/**
 * A v2 section (system.md §7, mock `.sec`): a quiet 15 px label (ink2) with an optional link at the right, then ONE
 * panel (surface, 14 px radius, no shadow). `flush` drops the panel padding for hairline lists that run edge to edge;
 * `bare` leaves the children on the canvas (they bring their own panels).
 */
export function Section({
  title,
  children,
  link,
  flush = false,
  bare = false,
  className = "",
  anchor,
}: {
  title: ReactNode;
  children: ReactNode;
  link?: { href: string; label: string };
  flush?: boolean;
  bare?: boolean;
  className?: string;
  /** The id of the section element, for a `#anchor` link (the Garmin key card, ADR 0033 E55). */
  anchor?: string;
}) {
  const id = useId();
  return (
    <section id={anchor} className={`ui-sec ${className}`.trim()} aria-labelledby={id}>
      <div className="ui-sec-h">
        <h2 id={id}>{title}</h2>
        {link && (
          <Link className="ui-sec-link" href={link.href}>
            {link.label}
          </Link>
        )}
      </div>
      {bare ? children : <div className={`ui-panel${flush ? " ui-flush" : ""}`}>{children}</div>}
    </section>
  );
}
