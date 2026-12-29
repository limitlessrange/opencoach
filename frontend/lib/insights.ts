// Pure helpers for "What works for you" (ADR 0008 sections 1, 2, 4; docs/design/level4-direction.md section 5).
// The backend sends structured fields only (ruling I6); every sentence is built here. The words say "after" and
// "in your data", never "causes", and direction is in words ("higher", "lower"), never in colour.
import type {
  EffectMetric,
  InsightCard,
  InsightGroup,
  InsightGroupKey,
  InsightKind,
  JournalCard,
  JournalMetric,
  MetricEffect,
} from "@/lib/api";
import { DASH, formatNumber } from "@/lib/format";
import { getLang, T } from "@/lib/i18n";
import { formatTypeKey, formatZoneTime } from "@/lib/workouts";

/** The minimum sessions per group (ADR 0008 section 1). Callers with a response pass its `minSessions`; this const is for callers without one (the dashboard strip). */
export const MIN_SESSIONS = 5;

/** Kinds in page order. */
const KIND_ORDER: readonly InsightKind[] = ["TYPE", "RECOVERY", "TIME_OF_DAY", "BACK_TO_BACK"];

/** Section heading of a kind, in the active language. */
export const kindHeading = (kind: InsightKind): string => T().insights.kindHeadings[kind];

/** One honest line for a kind with no cards at all. */
export const kindEmpty = (kind: InsightKind): string => T().insights.kindEmpty[kind];

export const guardrail = (): string => T().insights.guardrail;

export function metricLabel(metric: JournalMetric): string {
  return T().insights.metrics[metric];
}

/** The size of a delta with its unit, no sign (the words carry the direction): "6.2 ms", "5 min", "2.0 points". */
export function formatEffectDelta(metric: JournalMetric, delta: number | null | undefined): string {
  if (delta == null || !Number.isFinite(delta)) return DASH;
  const size = Math.abs(delta);
  switch (metric) {
    case "HRV":
      return `${formatNumber(size, 1)} ms`;
    case "RESTING_HR":
      return `${formatNumber(size, 1)} bpm`;
    case "SLEEP_DURATION":
      return formatZoneTime(size);
    default:
      return T().insights.points(formatNumber(size, 1));
  }
}

/** True when the delta shows as zero in the unit it is printed in. */
function isZero(metric: JournalMetric, delta: number): boolean {
  return metric === "SLEEP_DURATION" ? Math.round(Math.abs(delta)) === 0 : Number(Math.abs(delta).toFixed(1)) === 0;
}

/** "higher" / "lower" ("longer" / "shorter" for sleep duration); "about the same" when it rounds to zero. */
export function directionWord(metric: JournalMetric, delta: number): string {
  const d = T().insights.direction;
  if (isZero(metric, delta)) return d.same;
  if (metric === "SLEEP_DURATION") return delta > 0 ? d.longer : d.shorter;
  return delta > 0 ? d.higher : d.lower;
}

/** "HRV 6.2 ms higher" / "sleep score about the same". */
export function metricChange(metric: JournalMetric, delta: number): string {
  const word = directionWord(metric, delta);
  const t = T().insights;
  return isZero(metric, delta)
    ? t.changeSame(metricLabel(metric), word)
    : t.change(metricLabel(metric), formatEffectDelta(metric, delta), word);
}

/** The size in SD, no sign: "0.9 SD". null -> DASH. */
export function formatSd(effectSd: number | null | undefined): string {
  if (effectSd == null || !Number.isFinite(effectSd)) return DASH;
  return `${formatNumber(Math.abs(effectSd), 1)} SD`;
}

/** Position of the SD dot on the common -2..+2 track, 0..100 (percent from the left), clamped. */
export function sdMarkPosition(effectSd: number): number {
  return ((Math.min(2, Math.max(-2, effectSd)) + 2) / 4) * 100;
}

export function formatCount(n: number, unit: "session" | "time"): string {
  const c = T().insights.count;
  return unit === "session" ? c.session(n) : c.time(n);
}

export function groupLabel(key: InsightGroupKey): string {
  return T().insights.groups[key];
}

function group(card: InsightCard, key: InsightGroupKey): InsightGroup | undefined {
  return card.groups.find((g) => g.key === key);
}

function effectOf(card: InsightCard, key: InsightGroupKey, metric: EffectMetric): MetricEffect | undefined {
  return group(card, key)?.effects.find((e) => e.metric === metric);
}

/** The most sessions any metric reached in a group: the "n of 5" of that group. */
function reached(g: InsightGroup): number {
  return g.effects.reduce((max, e) => Math.max(max, e.sampleSize), 0);
}

/** The group that holds a NOT_ENOUGH_DATA card back (the smaller one); null for one-group kinds. */
export function shortGroup(card: InsightCard): InsightGroupKey | null {
  switch (card.kind) {
    case "TYPE":
      return null;
    case "BACK_TO_BACK":
      return "BACK_TO_BACK"; // SINGLE does not decide status (ADR 0008 section 1)
    default: {
      const groups = card.groups.filter((g) => g.key !== "ALL");
      if (groups.length === 0) return null;
      return groups.reduce((a, b) => (reached(b) < reached(a) ? b : a)).key;
    }
  }
}

/** Type name as words in the active language (the workout type labels, W9). */
export function typeName(card: Pick<InsightCard, "typeKey">): string {
  return formatTypeKey(card.typeKey);
}

/** The type inside a sentence: Dutch type names are common nouns, so "na krachttraining", not "na Krachttraining". */
function typeInSentence(card: Pick<InsightCard, "typeKey">): string {
  const name = typeName(card);
  return getLang() === "nl" ? name.toLowerCase() : name;
}

/** The headline of a card in words (ADR 0008 section 2, designer copy). A NOT_ENOUGH_DATA card says so with n of min. */
export function findingText(card: InsightCard, min: number = MIN_SESSIONS): string {
  const type = typeInSentence(card);
  const h = card.headline;
  if (card.status !== "OK" || h === null) {
    const short = shortGroup(card);
    const subject = short === null ? type : `${type}, ${groupLabel(short)}`;
    return T().insights.finding.notEnough(subject, card.sampleSize, min);
  }
  const f = T().insights.finding;
  // A card that is not clear claims nothing: no number and no direction in its sentence, for every kind (ADR 0008 amendment 2026-12-28 point 2).
  const clear = card.strength === "CLEAR";
  switch (card.kind) {
    case "TYPE":
      return clear ? f.typeClear(type, metricChange(h.metric, h.delta)) : f.typeUnclear(type, metricLabel(h.metric));
    case "RECOVERY": {
      if (!clear || card.recoveredBy === "MORNING_1") return f.recovery1(type);
      // The headline is the worst metric at MORNING_1 (ADR 0008 section 1). The "below normal" threshold is the
      // backend's: the frontend does not re-derive it from the rounded effectSd.
      if (card.recoveredBy === "MORNING_2") return f.recovery2(type, metricLabel(h.metric));
      return f.recovery3(type);
    }
    case "TIME_OF_DAY":
      return clear ? f.timeOfDay(type, metricChange(h.metric, h.delta)) : f.timeOfDayUnclear(type, metricLabel(h.metric));
    case "BACK_TO_BACK":
      return clear ? f.backToBack(type, metricChange(h.metric, h.delta)) : f.backToBackUnclear(type, metricLabel(h.metric));
  }
}

/** The sentence under a CLEAR finding that falls on fixed days of the week; null when the card does not say so (a missing field reads false). */
export function fixedDaysText(card: Pick<InsightCard, "fixedDays" | "strength"> | Pick<JournalCard, "fixedDays" | "strength">): string | null {
  return card.fixedDays === true && card.strength === "CLEAR" ? T().insights.fixedDays : null;
}

/** "yoga" / "yoga, evening sessions": what a card is about, for the one progress line ("Closest: Hiking, 3 of 5"). */
export function waitingLabel(card: InsightCard): string {
  const short = shortGroup(card);
  return short === null ? typeName(card) : `${typeName(card)}, ${groupLabel(short)}`;
}

/** "6 of 7 went the same way" as numbers, for the tally on a finding row; null when the card does not carry it. */
export function findingTally(card: InsightCard): { on: number; n: number } | null {
  const h = card.headline;
  if (card.status !== "OK" || h === null) return null;
  // beside "not clearly different" a count in one direction would claim what the sentence takes back; it stays behind the tap (ADR 0008 amendment 2026-12-28 point 6)
  if (card.strength !== "CLEAR" || (card.kind !== "TYPE" && card.kind !== "BACK_TO_BACK")) return null;
  const e = effectOf(card, card.kind === "TYPE" ? "ALL" : "BACK_TO_BACK", h.metric);
  return e?.sameDirection != null && e.sampleSize > 0 ? { on: e.sameDirection, n: e.sampleSize } : null;
}

/** The two stat texts of an OK card: the size in SD and N ("0.9 SD", "7 sessions"). null for NOT_ENOUGH_DATA. */
function statParts(card: InsightCard): { sd: string; n: string } | null {
  const h = card.headline;
  if (card.status !== "OK" || h === null) return null;
  const sd = formatSd(h.effectSd);
  if (card.kind === "TIME_OF_DAY") {
    const n = (key: InsightGroupKey) => effectOf(card, key, h.metric)?.sampleSize ?? group(card, key)?.sessionCount ?? 0;
    return { sd, n: T().insights.meta.timeOfDayN(n("EVENING"), n("MORNING")) };
  }
  return { sd, n: formatCount(card.sampleSize, card.kind === "BACK_TO_BACK" ? "time" : "session") };
}

/** N alone ("7 sessies"), for Vandaag: the size in SD means nothing there without the page that explains it (#223). */
export function countText(card: InsightCard): string | null {
  return statParts(card)?.n ?? null;
}

/** The meta line: SD and N, always with N (designer section 5). NOT_ENOUGH_DATA: "3 of 5 sessions so far". */
export function metaText(card: InsightCard, min: number = MIN_SESSIONS): string {
  const parts = statParts(card);
  return parts ? `${parts.sd} · ${parts.n}` : T().insights.meta.soFar(card.sampleSize, min);
}

/** Secondary lines under a card's finding (OK cards only). Never prose from the backend: all built from fields. */
export function detailLines(card: InsightCard, min: number = MIN_SESSIONS): string[] {
  const h = card.headline;
  const lines: string[] = [];
  if (card.status === "OK" && h !== null) {
    if (card.kind === "TYPE" || card.kind === "BACK_TO_BACK") {
      const key: InsightGroupKey = card.kind === "TYPE" ? "ALL" : "BACK_TO_BACK";
      const e = effectOf(card, key, h.metric);
      if (e?.sameDirection != null && e.sampleSize > 0) {
        lines.push(T().insights.detail.sameWay(e.sameDirection, e.sampleSize));
      }
    }
    if (card.kind === "BACK_TO_BACK") {
      const single = effectOf(card, "SINGLE", h.metric);
      if (single && single.sampleSize >= min && single.delta !== null) {
        lines.push(T().insights.detail.afterSingle(metricChange(h.metric, single.delta)));
      }
    }
    if (card.kind === "RECOVERY") {
      lines.push(T().insights.detail.firstMorning(metricChange(h.metric, h.delta), formatSd(h.effectSd)));
    }
  }
  if (card.excludedOverlap > 0) {
    lines.push(T().insights.detail.leftOut(formatCount(card.excludedOverlap, "session")));
  }
  return lines;
}

/** The text of a card as shown (finding, meta, detail lines); for tests. */
export function cardText(card: InsightCard, min: number = MIN_SESSIONS): string {
  return [findingText(card, min), metaText(card, min), ...detailLines(card, min)].join(" ");
}

/** The DOM id of a card: the contract id, whitespace made safe. */
export function cardAnchor(id: string): string {
  return id.replace(/\s+/g, "_");
}

export interface KindSection {
  kind: InsightKind;
  ready: InsightCard[];
  notEnough: InsightCard[];
}

/** Cards grouped by kind in KIND_ORDER; API order kept within a group; every kind is present (maybe empty). */
export function groupByKind(cards: InsightCard[]): KindSection[] {
  return KIND_ORDER.map((kind) => {
    const ofKind = cards.filter((c) => c.kind === kind);
    return {
      kind,
      ready: ofKind.filter((c) => c.status === "OK"),
      notEnough: ofKind.filter((c) => c.status !== "OK"),
    };
  });
}

const MAX_SESSIONS_SHOWN = 20;

/** The sessions to list (newest first, at most 20) and how many earlier ones are not listed. */
export function sessionWindow<T>(sessions: T[]): { shown: T[]; earlier: number } {
  return { shown: sessions.slice(0, MAX_SESSIONS_SHOWN), earlier: Math.max(0, sessions.length - MAX_SESSIONS_SHOWN) };
}

/** The size of a finding in one phrase: clear or not clear (OK cards only; null while still waiting for data). "Not proven" is not "no effect": there is no split by size (ADR 0008 amendment 2026-12-28 point 6). */
export function effectWord(card: Pick<InsightCard, "status" | "strength" | "headline">): string | null {
  const t = T().insights.effect;
  if (card.status !== "OK" || card.headline === null) return null;
  return card.strength === "CLEAR" ? t.CLEAR : t.NOT_CLEAR;
}
