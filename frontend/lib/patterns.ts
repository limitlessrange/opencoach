// Pure helpers behind "not enough data collapses into ONE progress line" (docs/design/system.md 4.7). Generic over
// the body-log patterns (PainPattern: status, n; min = PainPatternsResponse.minObservations; label = part + type)
// and the insight cards (InsightCard: status, sampleSize; min = InsightsResponse.minSessions; label = the type), via
// accessor functions, so lib/api.ts stays the contract and nothing here knows its shapes.

import { T } from "@/lib/i18n";

export interface PatternAccess<T> {
  /** "OK" = has a finding; anything else (NOT_ENOUGH_DATA, ...) is waiting for data. */
  status: (item: T) => string;
  /** Observations so far. */
  n: (item: T) => number | null | undefined;
  /** Observations needed. */
  min: (item: T) => number | null | undefined;
  label: (item: T) => string;
}

/** Items shaped `{ status, n?, min?, label }` need no accessors. */
export interface PatternLike {
  status: string;
  n?: number | null;
  min?: number | null;
  label: string;
}

const plain: PatternAccess<PatternLike> = {
  status: (i) => i.status,
  n: (i) => i.n,
  min: (i) => i.min,
  label: (i) => i.label,
};

export interface PatternGroup<T> {
  /** Items with status OK, in the input order. */
  ready: T[];
  /** How many items are still waiting for data. */
  waiting: number;
  /** The waiting item nearest to its minimum (highest n / min), or null when none has a usable n and min. */
  closest: T | null;
}

export function groupPatterns<T extends PatternLike>(items: readonly T[]): PatternGroup<T>;
export function groupPatterns<T>(items: readonly T[], access: PatternAccess<T>): PatternGroup<T>;
export function groupPatterns<T>(items: readonly T[], access?: PatternAccess<T>): PatternGroup<T> {
  const a = (access ?? plain) as PatternAccess<T>;
  const ready: T[] = [];
  let waiting = 0;
  let closest: T | null = null;
  let best = -1;
  for (const item of items) {
    if (a.status(item) === "OK") {
      ready.push(item);
      continue;
    }
    waiting += 1;
    const n = a.n(item);
    const min = a.min(item);
    if (n == null || min == null || min <= 0) continue;
    const progress = n / min;
    if (progress > best) {
      best = progress;
      closest = item;
    }
  }
  return { ready, waiting, closest };
}

/** "4 more need data. Closest: left calf after running, 2 of 5." ("" when nothing is waiting.) */
export function progressText<T extends PatternLike>(group: PatternGroup<T>): string;
export function progressText<T>(group: PatternGroup<T>, access: PatternAccess<T>): string;
export function progressText<T>(group: PatternGroup<T>, access?: PatternAccess<T>): string {
  if (group.waiting === 0) return "";
  const a = (access ?? plain) as PatternAccess<T>;
  const t = T().home.patterns;
  const head = group.waiting === 1 ? t.needOne : t.needMany(group.waiting);
  const c = group.closest;
  if (c == null) return head;
  return t.closest(head, a.label(c), a.n(c) ?? 0, a.min(c));
}
