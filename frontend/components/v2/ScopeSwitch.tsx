"use client";

import Link from "next/link";
import { useT } from "@/components/i18n/LangProvider";
import { ChipCheck, FilterChips } from "@/components/ui/FilterChips";

/**
 * Dagboek | Lichaam inside Verloop's Dagboek segment (ADR 0024 §4.4, the app's `GcFilterChips` under the one Verloop
 * control). On the web the two are routes (/journal, /body), so the chips are two links with the current one marked
 * (`aria-current`, a check and a heavier label: never colour alone). The same chip style as the Trainingen type
 * filters (ADR 0028 item 10); the group is named by one plain word (Dagboek), not "A | B".
 */
export function ScopeSwitch({ current }: { current: "journal" | "body" }) {
  const { common } = useT();
  const chip = (scope: "journal" | "body", href: string, label: string) => (
    <Link href={href} aria-current={current === scope ? "page" : undefined}>
      {current === scope && <ChipCheck />}
      {label}
    </Link>
  );
  return (
    <FilterChips label={common.nav.journal}>
      {chip("journal", "/journal", common.nav.journal)}
      {chip("body", "/body", common.nav.body)}
    </FilterChips>
  );
}
