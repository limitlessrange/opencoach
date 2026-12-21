"use client";

import { Tally } from "@/components/ui/Tally";
import { useT } from "@/components/i18n/LangProvider";

/** Squares for up to this many occasions; beyond that the count in words (squares would overflow a phone). */
export const MAX_SQUARES = 12;

/** `on` of `n` as squares, or "on of n" text when there are too many for a 360 px row. */
export function FindingTally({ on, n }: { on: number; n: number }) {
  const { insights } = useT();
  return n <= MAX_SQUARES ? <Tally on={on} n={n} /> : <>{insights.card.tally(on, n)}</>;
}
