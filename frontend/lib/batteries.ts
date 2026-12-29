// Pure helpers of the daily check of three parts (ADR 0035 section 2; design docs/design/energy/batteries.md). The daily mix is
// the server's: `items` are the date's statements in screen order and nothing here computes or reorders them. No word is typed here.
import type { Batteries } from "@/lib/api";

/** Which screens hold a stored answer, in screen order: the statements, then the over-limit question (the last screen). */
export const tallyOf = (b: Batteries): boolean[] => [...b.items.map((i) => i.answer !== null), b.overLimit !== null];

/** The screen "Verder" opens: the first one without a stored answer; with everything stored, the first (that is "Aanpassen"). 0-based. */
export function firstOpen(b: Batteries): number {
  const open = b.items.findIndex((i) => i.answer === null);
  if (open >= 0) return open;
  // safe fallback: with every statement stored the card is "complete" (it opens at 0), so the over-limit screen is rarely reached from here
  return b.overLimit === null ? b.items.length : 0;
}

/** `new`: nothing stored; `complete`: every part has a score; `partial`: something stored. The over-limit answer alone is "partial". */
export type CardKind = "new" | "partial" | "complete";
export const cardKind = (b: Batteries): CardKind => (b.complete ? "complete" : b.answered === 0 ? "new" : "partial");
