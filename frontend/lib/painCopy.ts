import type { BodyFlag, PainPattern } from "@/lib/api";
import { T } from "@/lib/i18n";
import { itemInfo } from "@/lib/journal";
import { formatTypeKey } from "@/lib/workouts";

/** ADR 0009 section 4: the footer, once wherever patterns or flags show. Language-aware: call, do not cache. */
export const painFooter = (): string => T().home.pain.footer;

export const painEmpty = (): string => T().home.pain.empty;


/** The gentle note for a flagged open part (ADR 0009 section 2): what it has been like, then "consider a physio or doctor". Never a diagnosis. */
export function flagNote(part: string, flags: readonly BodyFlag[]): string {
  const p = T().home.pain;
  return p.flagNote(part, flags.map((f) => p.flag[f]).join(", "));
}

/** What a pattern follows, as words inside a sentence: a journal item ("sports massage"), a workout type, or no workout. */
export function patternWhat(p: Pick<PainPattern, "typeKey" | "journalItem">): string {
  if (p.journalItem) return itemInfo(p.journalItem).inline;
  return p.typeKey === null ? T().home.pain.noWorkout : formatTypeKey(p.typeKey).toLowerCase();
}

/** A stable list key: journal patterns have typeKey null too. */
export const patternKey = (part: string, p: Pick<PainPattern, "typeKey" | "journalItem">) =>
  `${part}:${p.journalItem ? `journal-${p.journalItem}` : (p.typeKey ?? "none")}`;

/** A BETTER journal pattern may suggest keeping the item (ADR 0010 section 6). */
export const keepHint = (p: Pick<PainPattern, "journalItem">) =>
  p.journalItem ? T().home.pain.keepHint(itemInfo(p.journalItem).inline) : null;
