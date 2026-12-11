// "Your body log" on What works (ADR 0009 section 4, docs/design/system.md 4.7): only patterns with data are listed
// (one line each, direction in words, the tally of occasions); everything still waiting for data collapses into ONE
// progress line via lib/patterns.ts. Pure helpers; lib/api.ts stays the contract.
import type { PainPartPatterns, PainPattern } from "@/lib/api";
import { T } from "@/lib/i18n";
import { partLabel, partPhrase } from "@/lib/bodyParts";
import { keepHint, patternKey, patternWhat } from "@/lib/painCopy";
import { groupPatterns, progressText, type PatternAccess } from "@/lib/patterns";

/** The empty state, in the active language. */
export const bodyLogEmpty = (): string => T().home.pain.empty;

export interface PainItem {
  part: string;
  pattern: PainPattern;
}

export interface PainRow {
  key: string;
  /** "Lower back worse the day after basketball". */
  text: string;
  /** Occasions that went the way the text says, of n. */
  on: number;
  n: number;
  /** Arithmetic for the disclosure. */
  detail: string[];
}

export interface BodyLog {
  rows: PainRow[];
  /** Patterns with enough data and no clear direction. */
  quiet: number;
  /** "4 more need data. Closest: left calf after running, 2 of 5." or "". */
  progress: string;
}

const what = patternWhat;
/** A tag may sit on the day itself or up to two days before, so "the day after" is said only for automatic matches. */
const after = (p: PainPattern) => (p.tagged === 0 ? T().home.pain.dayAfter(what(p)) : T().home.pain.after(what(p)));

const accessFor = (min: number): PatternAccess<PainItem> => ({
  status: (i) => i.pattern.status,
  n: (i) => i.pattern.n,
  min: () => min,
  label: (i) => T().home.pain.labelAfter(partPhrase(i.part), what(i.pattern)),
});

function row({ part, pattern: p }: PainItem): PainRow | null {
  if (p.direction !== "WORSE" && p.direction !== "BETTER") return null;
  const t = T().home.pain;
  const worse = p.direction === "WORSE";
  const count = worse ? p.worse : p.better;
  const other = p.otherDays;
  const otherCount = worse ? other.worse : other.better;
  const word = worse ? t.worse : t.better;
  const opposite = worse ? t.better : t.worse;
  return {
    key: patternKey(part, p),
    text: t.rowText(partLabel(part), word, after(p)),
    on: count,
    n: p.n,
    detail: [
      t.detailTimes(word, count, p.n, p.same, opposite, worse ? p.better : p.worse),
      t.detailTagged(p.tagged, p.n, p.auto),
      ...(other.n > 0 ? [t.detailOther(word, otherCount, other.n)] : []),
      ...(!worse && keepHint(p) ? [keepHint(p) as string] : []),
    ],
  };
}

export function bodyLog(parts: readonly PainPartPatterns[], minObservations: number): BodyLog {
  const access = accessFor(minObservations);
  const items = parts.flatMap((p) => p.patterns.map((pattern) => ({ part: p.part, pattern })));
  const group = groupPatterns(items, access);
  const rows = group.ready.flatMap((i) => row(i) ?? []);
  return { rows, quiet: group.ready.length - rows.length, progress: progressText(group, access) };
}
