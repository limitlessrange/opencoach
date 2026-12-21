import Link from "next/link";
import type { ReactNode } from "react";
import { Chevron } from "./Chevron";

/**
 * A flat summary tile: the WHOLE tile is one link with one accessible name (`label`, which replaces the content for
 * assistive tech). Children must not contain links or buttons (nested interactive content is invalid).
 */
export function Tile({ href, label, children, className = "" }: { href: string; label: string; children: ReactNode; className?: string }) {
  return (
    <Link href={href} className={`ui-tile ${className}`.trim()} aria-label={label}>
      {children}
      <Chevron />
    </Link>
  );
}
