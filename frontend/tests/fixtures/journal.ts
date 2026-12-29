// Fixtures for ADR 0010 section 7: one payload per null/enum branch.
import type { PainPartPatterns, PainPattern } from "@/lib/api";
import { patternBasketball, painLowerBack } from "./home";
import type { Journal, JournalCard, JournalDay, JournalEntry, JournalInsights, JournalItem, JournalMetric, JournalMetricEffect, Moment } from "@/lib/api";

export const JOURNAL_METRIC_ORDER: JournalMetric[] = ["HRV", "RESTING_HR", "SLEEP_SCORE", "SLEEP_DURATION", "BODY_BATTERY_AT_WAKE", "DAY_STRESS", "DAY_RECHARGE"];

export function entry(item: JournalItem, date: string, over: Partial<JournalEntry> = {}): JournalEntry {
  return { date, item, time: null, parts: [], source: "USER", momentId: null, updatedAt: `${date}T15:40:00Z`, ...over };
}

export const emptyDay = (date: string): JournalDay => ({ date, entries: [] });

export const momentRelaxed: Moment = {
  id: "RECOVERY-1763737800",
  date: "2026-11-21",
  kind: "RELAXED",
  eventType: "RECOVERY",
  start: "2026-11-21T15:10:00",
  end: "2026-11-21T16:00:00",
  durationMinutes: 50,
  bodyBatteryImpact: 12,
  heartRate: { mean: 64, usual: 76, delta: -12 },
  labelOptions: ["SPORTS_MASSAGE", "SAUNA", "STRETCHING", "PHYSIO", "FOAM_ROLLING", "COLD_EXPOSURE"],
};
export const momentNap: Moment = { ...momentRelaxed, id: "NAP-1763730000", eventType: "NAP", start: "2026-11-21T13:00:00", end: "2026-11-21T13:20:00", durationMinutes: 20, bodyBatteryImpact: 4, heartRate: { mean: 70, usual: 66, delta: 4 } };
export const momentStress: Moment = {
  id: "STRESS-1763711400",
  date: "2026-11-21",
  kind: "STRESSFUL",
  eventType: "STRESS",
  start: "2026-11-21T09:30:00",
  end: "2026-11-21T10:05:00",
  durationMinutes: 35,
  bodyBatteryImpact: -6,
  heartRate: null,
  labelOptions: ["STRESSFUL_DAY", "TRAVEL", "ILL", "LATE_CAFFEINE"],
};

export const journalEmpty: Journal = { today: emptyDay("2026-11-22"), yesterday: emptyDay("2026-11-21"), moments: [] };
export const journalFull: Journal = {
  today: { date: "2026-11-22", entries: [entry("SAUNA", "2026-11-22", { time: "08:00" })] },
  yesterday: {
    date: "2026-11-21",
    entries: [entry("SPORTS_MASSAGE", "2026-11-21", { time: "15:10", parts: ["lower-back"] }), entry("ALCOHOL", "2026-11-21", { source: "AUTO_CONFIRMED", momentId: "RECOVERY-1" })],
  },
  moments: [momentRelaxed, momentStress],
};

/** Seven effects in contract order; `values` per metric: [sampleSize, delta, effectSd, sameDirection]. */
export function jEffects(values: Partial<Record<JournalMetric, [number, number | null, number | null, number | null]>> = {}): JournalMetricEffect[] {
  return JOURNAL_METRIC_ORDER.map((metric) => {
    const [sampleSize, delta, effectSd, sameDirection] = values[metric] ?? [0, null, null, null];
    return { metric, sampleSize, delta, effectSd, sameDirection };
  });
}

export const cardAlcohol: JournalCard = {
  id: "JOURNAL:ALCOHOL",
  item: "ALCOHOL",
  status: "OK",
  strength: "CLEAR",
  sampleSize: 6,
  alsoWorkoutDays: 2,
  headline: { metric: "HRV", delta: -7.4, effectSd: -1.1, valence: "WORSE" },
  groups: [
    { key: "WITH", dayCount: 6, effects: jEffects({ HRV: [6, -6.9, -1.0, 6], RESTING_HR: [6, 2.1, 0.6, 5], DAY_STRESS: [6, 4.0, 1.0, 5] }) },
    { key: "WITHOUT", dayCount: 24, effects: jEffects({ HRV: [24, 0.5, 0.1, 13], RESTING_HR: [24, -0.2, 0, 12], DAY_STRESS: [24, 0.4, 0.1, 12] }) },
  ],
  days: ["2026-11-15", "2026-11-08"],
};
export const cardMassageSmall: JournalCard = {
  ...cardAlcohol,
  id: "JOURNAL:SPORTS_MASSAGE",
  item: "SPORTS_MASSAGE",
  strength: "SMALL",
  alsoWorkoutDays: 0,
  headline: { metric: "DAY_RECHARGE", delta: 3, effectSd: 0.2, valence: null },
};
export const cardSaunaWaiting: JournalCard = {
  id: "JOURNAL:SAUNA",
  item: "SAUNA",
  status: "NOT_ENOUGH_DATA",
  strength: null,
  sampleSize: 2,
  alsoWorkoutDays: 0,
  headline: null,
  groups: [
    { key: "WITH", dayCount: 2, effects: jEffects() },
    { key: "WITHOUT", dayCount: 28, effects: jEffects({ HRV: [28, 0.1, 0, 14] }) },
  ],
  days: ["2026-11-14", "2026-11-07"],
};

export const journalInsights: JournalInsights = { minDays: 5, startedOn: "2026-10-22", cards: [cardAlcohol, cardMassageSmall, cardSaunaWaiting] };
export const journalInsightsEmpty: JournalInsights = { minDays: 5, startedOn: null, cards: [] };

// ---- Journal insights: one fixture per sentence branch (appended; additive) ----
const groups = (withE: JournalMetricEffect[], withoutE: JournalMetricEffect[], withDays = 6, withoutDays = 24): JournalCard["groups"] => [
  { key: "WITH", dayCount: withDays, effects: withE },
  { key: "WITHOUT", dayCount: withoutDays, effects: withoutE },
];
/** Next-morning CLEAR BETTER: sauna, sleep score up. */
export const cardSaunaBetter: JournalCard = {
  id: "JOURNAL:SAUNA",
  item: "SAUNA",
  status: "OK",
  strength: "CLEAR",
  sampleSize: 7,
  alsoWorkoutDays: 0,
  headline: { metric: "SLEEP_SCORE", delta: 5.3, effectSd: 0.8, valence: "BETTER" },
  groups: groups(jEffects({ SLEEP_SCORE: [7, 5.0, 0.8, 6] }), jEffects({ SLEEP_SCORE: [23, -0.3, 0, 11] }), 7, 23),
  days: ["2026-11-20", "2026-11-13"],
};
/** Same-day CLEAR, DAY_STRESS, an item with an article ("a stressful day"). */
export const cardStressfulDayStress: JournalCard = {
  ...cardAlcohol,
  id: "JOURNAL:STRESSFUL_DAY",
  item: "STRESSFUL_DAY",
  headline: { metric: "DAY_STRESS", delta: 6.2, effectSd: 1.4, valence: "WORSE" },
};
/** Same-day CLEAR, DAY_RECHARGE, with the WITH group's SD null for one metric. */
export const cardMassageRecharge: JournalCard = {
  ...cardSaunaBetter,
  id: "JOURNAL:SPORTS_MASSAGE",
  item: "SPORTS_MASSAGE",
  alsoWorkoutDays: 3,
  headline: { metric: "DAY_RECHARGE", delta: 11, effectSd: 1.6, valence: "BETTER" },
  groups: groups(jEffects({ DAY_RECHARGE: [7, 12, 1.7, 7] }), jEffects({ DAY_RECHARGE: [23, 1, 0.1, 12] }), 7, 23),
};
/** Sleep duration (seconds) drops: "shorter by". */
export const cardAlcoholSleep: JournalCard = {
  ...cardAlcohol,
  headline: { metric: "SLEEP_DURATION", delta: -1500, effectSd: -0.9, valence: "WORSE" },
  groups: groups(jEffects({ SLEEP_DURATION: [6, -1500, -0.9, 5] }), jEffects({ SLEEP_DURATION: [24, 0, 0, 12] })),
};
/** Twenty-five WITH days: the date list is capped at 20 with "and 5 earlier". */
export const cardAlcoholManyDays: JournalCard = {
  ...cardAlcohol,
  sampleSize: 25,
  days: Array.from({ length: 25 }, (_, i) => `2026-10-${String(31 - i).padStart(2, "0")}`),
};

/** CLEAR on fixed days of the week (ADR 0008 amendment 2026-12-28 point 3): the card says so under its finding. */
export const cardAlcoholFixedDays: JournalCard = { ...cardAlcohol, id: "JOURNAL:ALCOHOL", fixedDays: true };
/** Not clear with a shown size far outside the band (0.9 SD): the sentence still names no number. */
export const cardMassageUnclearBig: JournalCard = {
  ...cardMassageSmall,
  headline: { metric: "DAY_RECHARGE", delta: 9, effectSd: 0.9, valence: null },
};

export const journalInsightsOk: JournalInsights = { minDays: 5, startedOn: "2026-10-22", cards: [cardAlcohol] };
export const journalInsightsOnlyWaiting: JournalInsights = { minDays: 5, startedOn: "2026-11-10", cards: [cardSaunaWaiting, { ...cardSaunaWaiting, id: "JOURNAL:TRAVEL", item: "TRAVEL", sampleSize: 4 }] };

/** ADR 0010 section 6: journal pattern, typeKey null, journalItem set. BETTER 5 of 6 after a sports massage. */
export const patternMassageBetter: PainPattern = {
  ...patternBasketball,
  typeKey: null,
  journalItem: "SPORTS_MASSAGE",
  direction: "BETTER",
  n: 6,
  worse: 0,
  same: 1,
  better: 5,
  tagged: 0,
  auto: 6,
  otherDays: { n: 8, worse: 3, same: 2, better: 3 },
};
export const patternSaunaWorse: PainPattern = { ...patternMassageBetter, journalItem: "SAUNA", direction: "WORSE", worse: 5, same: 1, better: 0 };
export const patternPhysioWaiting: PainPattern = { ...patternMassageBetter, journalItem: "PHYSIO", status: "NOT_ENOUGH_DATA", direction: null, n: 3 };
export const painJournalHeadline: PainPartPatterns = {
  ...painLowerBack,
  headline: { worse: "JOURNAL:SAUNA", better: "JOURNAL:SPORTS_MASSAGE" },
  patterns: [patternBasketball, patternMassageBetter, patternSaunaWorse],
};
