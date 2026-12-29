// Pure helpers for the "Journal" section of What works (ADR 0010 sections 3 and 7, docs/design/system.md 4.7).
// The backend sends structured fields only; every sentence is built here. The words say "after" / "on ... days" and
// compare with days without; direction is in words, never colour; never "causes".
import type { JournalCard, JournalInsights, JournalItem, JournalMetric, JournalMetricEffect } from "@/lib/api";
import { DASH, formatDayShort } from "@/lib/format";
import { directionWord, formatCount, formatEffectDelta, formatSd, metricChange, metricLabel, sessionWindow } from "@/lib/insights";
import { T } from "@/lib/i18n";
import { itemInfo } from "@/lib/journal";
import { groupPatterns, type PatternAccess } from "@/lib/patterns";

export const journalSectionTitle = (): string => T().insights.journal.sectionTitle;

/** ADR 0010 J3: said once in the footer. */
export const journalUnlogged = (): string => T().insights.journal.unlogged;

export function journalEmptyText(min: number): string {
  return T().insights.journal.empty(min);
}

const SAME_DAY: ReadonlySet<JournalMetric> = new Set<JournalMetric>(["DAY_STRESS", "DAY_RECHARGE"]);
const isSameDayMetric = (metric: JournalMetric) => SAME_DAY.has(metric);

/** The start of a same-day sentence per item, so each reads naturally ("On stressful days", "On days with a late heavy meal"). */
const sameDayPhrase = (item: JournalItem): string => {
  const j = T().insights.journal;
  return (j.sameDayPhrase as Partial<Record<JournalItem, string>>)[item] ?? j.sameDayFallback(itemInfo(item).inline);
};

/**
 * The one sentence of a card with data (OK), in the same shape as the session rows above it ("After Yoga: HRV 6.2 ms
 * higher the next morning"). "Compared with days without" is said once, in the section footer (JOURNAL_COMPARED); the
 * tally carries the count, the disclosure says "N times". null for a card that is still waiting.
 */
export function journalFinding(card: JournalCard): string | null {
  const h = card.headline;
  if (card.status !== "OK" || h === null) return null;
  const j = T().insights.journal;
  if (card.strength !== "CLEAR") return j.noClear(itemInfo(card.item).name);
  if (isSameDayMetric(h.metric)) return j.sameDay(sameDayPhrase(card.item), metricChange(h.metric, h.delta));
  return j.afterNext(itemInfo(card.item).inline, metricChange(h.metric, h.delta));
}

/** The section footer: said once instead of on every row (ADR 0010 section 3: WITH against WITHOUT; J3). */
export const journalCompared = (): string => T().insights.journal.compared;

/** "5 of 6 went the same way" as numbers for the tally: the WITH days of the headline metric; null when absent. */
export function journalTally(card: JournalCard): { on: number; n: number } | null {
  const h = card.headline;
  if (card.status !== "OK" || h === null || card.strength !== "CLEAR") return null; // not clear: no count beside the sentence (as findingTally)
  const e = effectOf(card, "WITH", h.metric);
  return e?.sameDirection != null && e.sampleSize > 0 ? { on: e.sameDirection, n: e.sampleSize } : null;
}

function effectOf(card: JournalCard, key: "WITH" | "WITHOUT", metric: JournalMetric): JournalMetricEffect | undefined {
  return card.groups.find((g) => g.key === key)?.effects.find((e) => e.metric === metric);
}

const journalDayCount = (card: JournalCard, key: "WITH" | "WITHOUT") =>
  card.groups.find((g) => g.key === key)?.dayCount ?? 0;

/** "1.1 SD · 6 times" */
export function journalMeta(card: JournalCard): string {
  const h = card.headline;
  return `${formatSd(h?.effectSd)} · ${formatCount(card.sampleSize, "time")}`;
}

/** "6 days with, 24 days without." */
export function journalDayCounts(card: JournalCard): string {
  const d = T().insights.count.day;
  return T().insights.journal.dayCounts(d(journalDayCount(card, "WITH")), d(journalDayCount(card, "WITHOUT")));
}

export function alsoWorkoutText(card: JournalCard): string | null {
  return card.alsoWorkoutDays > 0 ? T().insights.journal.alsoWorkout(card.alsoWorkoutDays) : null;
}

/** A signed size with unit for the table; null (too few days) is an em dash. */
function formatTableDelta(metric: JournalMetric, delta: number | null | undefined): string {
  if (delta == null || !Number.isFinite(delta)) return DASH;
  const size = formatEffectDelta(metric, delta);
  if (directionWord(metric, delta) === T().insights.direction.same) return size;
  return `${delta > 0 ? "+" : "−"}${size}`;
}

export interface MetricTableRow {
  metric: JournalMetric;
  label: string;
  with: string;
  without: string;
}

/** The 7 metrics in contract order, with and without; every missing value is an em dash. */
export function metricTable(card: JournalCard): MetricTableRow[] {
  const order = new Map<JournalMetric, number>();
  for (const g of card.groups) for (const e of g.effects) if (!order.has(e.metric)) order.set(e.metric, order.size);
  return [...order.keys()].map((metric) => ({
    metric,
    label: metricLabel(metric),
    with: formatTableDelta(metric, effectOf(card, "WITH", metric)?.delta),
    without: formatTableDelta(metric, effectOf(card, "WITHOUT", metric)?.delta),
  }));
}

/** The WITH dates (newest first from the backend), capped; "13 Nov" form. */
export function journalDays(card: JournalCard): { shown: string[]; earlier: number } {
  const { shown, earlier } = sessionWindow(card.days);
  return { shown: shown.map((d) => formatDayShort(d)), earlier };
}

const waitingAccess = (min: number): PatternAccess<JournalCard> => ({
  status: (c) => c.status,
  n: (c) => c.sampleSize,
  min: () => min,
  label: (c) => itemInfo(c.item).inline,
});

/** The cards with data, in API order. */
export const readyCards = (j: JournalInsights) => j.cards.filter((c) => c.status === "OK");

/** ONE line for every waiting card: "3 more need data. Closest: sauna, 2 of 5 days." ("" when none). */
export function journalProgress(j: JournalInsights): string {
  const access = waitingAccess(j.minDays);
  const { waiting, closest } = groupPatterns(j.cards, access);
  if (waiting === 0) return "";
  const t = T().insights.journal;
  const head = waiting === 1 ? t.waitingOne : t.waitingMany(waiting);
  return closest === null ? head : `${head} ${t.closest(access.label(closest), closest.sampleSize, j.minDays)}`;
}
