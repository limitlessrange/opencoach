// Fixtures for GET /api/insights (ADR 0008 section 4): one payload per null/enum branch.
import type {
  EffectMetric,
  InsightCard,
  InsightGroup,
  InsightGroupKey,
  InsightsResponse,
  InsightSession,
  MetricEffect,
} from "@/lib/api";

export const METRIC_ORDER: EffectMetric[] = [
  "HRV",
  "RESTING_HR",
  "SLEEP_SCORE",
  "SLEEP_DURATION",
  "BODY_BATTERY_AT_WAKE",
];

/** Five effects in contract order. `values` per metric: [sampleSize, delta, effectSd, sameDirection]. */
export function effects(
  values: Partial<Record<EffectMetric, [number, number | null, number | null, number | null]>> = {},
): MetricEffect[] {
  return METRIC_ORDER.map((metric) => {
    const [sampleSize, delta, effectSd, sameDirection] = values[metric] ?? [0, null, null, null];
    return { metric, sampleSize, delta, effectSd, sameDirection };
  });
}

function group(key: InsightGroupKey, sessionCount: number, e: MetricEffect[]): InsightGroup {
  return { key, sessionCount, effects: e };
}

function sessions(n: number, group: InsightGroupKey | null = null): InsightSession[] {
  return Array.from({ length: n }, (_, i) => ({
    id: 1234567890 - i,
    startTimeLocal: `2026-11-${String(16 - i).padStart(2, "0")}T07:30:00`,
    group,
  }));
}

/** TYPE, OK, CLEAR, BETTER; excludedOverlap > 0; effects with and without enough data (nulls). */
export const cardTypeClear: InsightCard = {
  id: "TYPE:yoga",
  kind: "TYPE",
  typeKey: "yoga",
  status: "OK",
  strength: "CLEAR",
  sampleSize: 7,
  excludedOverlap: 1,
  headline: { metric: "HRV", delta: 6.2, effectSd: 0.9, valence: "BETTER" },
  recoveredBy: null,
  groups: [
    group(
      "ALL",
      7,
      effects({
        HRV: [7, 6.2, 0.9, 6],
        RESTING_HR: [7, -1.1, -0.4, 5],
        SLEEP_SCORE: [6, 2.0, 0.3, 4],
        SLEEP_DURATION: [5, 300, 0.2, 3],
        BODY_BATTERY_AT_WAKE: [3, null, null, null],
      }),
    ),
  ],
  sessions: sessions(7),
};

/** TYPE, OK, CLEAR, WORSE (resting HR up), excludedOverlap 0. */
export const cardTypeWorse: InsightCard = {
  id: "TYPE:basketball",
  kind: "TYPE",
  typeKey: "basketball",
  status: "OK",
  strength: "CLEAR",
  sampleSize: 6,
  excludedOverlap: 0,
  headline: { metric: "RESTING_HR", delta: 3.4, effectSd: 1.7, valence: "WORSE" },
  recoveredBy: null,
  groups: [group("ALL", 6, effects({ HRV: [6, -5.0, -0.8, 5], RESTING_HR: [6, 3.4, 1.7, 6] }))],
  sessions: sessions(6),
};

/** TYPE, OK, SMALL: valence null. */
export const cardTypeSmall: InsightCard = {
  id: "TYPE:cycling",
  kind: "TYPE",
  typeKey: "cycling",
  status: "OK",
  strength: "SMALL",
  sampleSize: 9,
  excludedOverlap: 0,
  headline: { metric: "SLEEP_SCORE", delta: 1.0, effectSd: 0.2, valence: null },
  recoveredBy: null,
  groups: [group("ALL", 9, effects({ HRV: [9, 0.4, 0.1, 5], SLEEP_SCORE: [9, 1.0, 0.2, 6] }))],
  sessions: sessions(9),
};

/** TYPE, NOT_ENOUGH_DATA: headline and strength null; every effect null. */
export const cardTypeNotEnough: InsightCard = {
  id: "TYPE:hiking",
  kind: "TYPE",
  typeKey: "hiking",
  status: "NOT_ENOUGH_DATA",
  strength: null,
  sampleSize: 3,
  excludedOverlap: 0,
  headline: null,
  recoveredBy: null,
  groups: [group("ALL", 3, effects({ HRV: [3, null, null, null], RESTING_HR: [3, null, null, null] }))],
  sessions: sessions(3),
};

function recovery(recoveredBy: "MORNING_1" | "MORNING_2" | "NOT_WITHIN_2", typeKey: string): InsightCard {
  const dip = recoveredBy !== "MORNING_1";
  return {
    id: `RECOVERY:${typeKey}`,
    kind: "RECOVERY",
    typeKey,
    status: "OK",
    strength: recoveredBy === "MORNING_1" ? "SMALL" : "CLEAR",
    sampleSize: 6,
    excludedOverlap: 2,
    headline: dip
      ? { metric: "HRV", delta: -8.0, effectSd: -1.4, valence: "WORSE" }
      : { metric: "HRV", delta: 0.3, effectSd: 0.1, valence: null },
    recoveredBy,
    groups: [
      group("MORNING_1", 6, effects({ HRV: [6, dip ? -8.0 : 0.3, dip ? -1.4 : 0.1, 5], RESTING_HR: [6, dip ? 3.0 : 0.1, dip ? 1.2 : 0.0, 4] })),
      group(
        "MORNING_2",
        6,
        effects({
          HRV: [6, recoveredBy === "NOT_WITHIN_2" ? -4.0 : 0.5, recoveredBy === "NOT_WITHIN_2" ? -0.9 : 0.1, 4],
          RESTING_HR: [6, 0.2, 0.1, 3],
        }),
      ),
    ],
    sessions: sessions(6),
  };
}

export const cardRecoveryMorning1 = recovery("MORNING_1", "walking");
export const cardRecoveryMorning2 = recovery("MORNING_2", "running");
export const cardRecoveryNotWithin2 = recovery("NOT_WITHIN_2", "cycling");

/** RECOVERY, NOT_ENOUGH_DATA: recoveredBy null. */
export const cardRecoveryNotEnough: InsightCard = {
  id: "RECOVERY:basketball",
  kind: "RECOVERY",
  typeKey: "basketball",
  status: "NOT_ENOUGH_DATA",
  strength: null,
  sampleSize: 2,
  excludedOverlap: 4,
  headline: null,
  recoveredBy: null,
  groups: [
    group("MORNING_1", 2, effects({ HRV: [2, null, null, null] })),
    group("MORNING_2", 2, effects({ HRV: [2, null, null, null] })),
  ],
  sessions: sessions(2),
};

/** TIME_OF_DAY, OK: sessions carry their group. */
export const cardTimeOfDay: InsightCard = {
  id: "TIME_OF_DAY:strength_training",
  kind: "TIME_OF_DAY",
  typeKey: "strength_training",
  status: "OK",
  strength: "CLEAR",
  sampleSize: 5,
  excludedOverlap: 0,
  headline: { metric: "SLEEP_SCORE", delta: -6.0, effectSd: -1.5, valence: "WORSE" },
  recoveredBy: null,
  groups: [
    group("MORNING", 6, effects({ SLEEP_SCORE: [6, 1.0, 0.2, 4], HRV: [6, 1.0, 0.1, 4] })),
    group("EVENING", 5, effects({ SLEEP_SCORE: [5, -5.0, -1.3, 5], HRV: [5, -2.0, -0.3, 3] })),
  ],
  sessions: [
    { id: 11, startTimeLocal: "2026-11-17T19:30:00", group: "EVENING" },
    { id: 10, startTimeLocal: "2026-11-12T07:00:00", group: "MORNING" },
  ],
};

export const cardTimeOfDayNotEnough: InsightCard = {
  ...cardTimeOfDay,
  id: "TIME_OF_DAY:yoga",
  typeKey: "yoga",
  status: "NOT_ENOUGH_DATA",
  strength: null,
  sampleSize: 2,
  headline: null,
  groups: [
    group("MORNING", 6, effects({ HRV: [6, 1.0, 0.1, 4] })),
    group("EVENING", 2, effects({ HRV: [2, null, null, null] })),
  ],
};

/** BACK_TO_BACK, OK: SINGLE has enough data for one metric only. */
export const cardBackToBack: InsightCard = {
  id: "BACK_TO_BACK:basketball",
  kind: "BACK_TO_BACK",
  typeKey: "basketball",
  status: "OK",
  strength: "CLEAR",
  sampleSize: 6,
  excludedOverlap: 0,
  headline: { metric: "HRV", delta: -9.5, effectSd: -1.6, valence: "WORSE" },
  recoveredBy: null,
  groups: [
    group("BACK_TO_BACK", 6, effects({ HRV: [6, -9.5, -1.6, 6], RESTING_HR: [6, 4.0, 1.5, 5] })),
    group("SINGLE", 5, effects({ HRV: [5, -2.0, -0.4, 3], RESTING_HR: [2, null, null, null] })),
  ],
  sessions: [
    { id: 21, startTimeLocal: "2026-11-16T18:00:00", group: "BACK_TO_BACK" },
    { id: 20, startTimeLocal: "2026-11-14T18:00:00", group: "SINGLE" },
  ],
};

export const cardBackToBackNotEnough: InsightCard = {
  ...cardBackToBack,
  id: "BACK_TO_BACK:yoga",
  typeKey: "yoga",
  status: "NOT_ENOUGH_DATA",
  strength: null,
  sampleSize: 1,
  headline: null,
  groups: [
    group("BACK_TO_BACK", 1, effects({ HRV: [1, null, null, null] })),
    group("SINGLE", 8, effects({ HRV: [8, 0.5, 0.1, 5] })),
  ],
  sessions: [{ id: 30, startTimeLocal: "2026-11-16T07:30:00", group: "BACK_TO_BACK" }],
};

/**
 * ADR 0008 amendment 2026-12-28: a card that is not clear (SMALL) claims nothing, also when the size it shows is large
 * (0.9 SD: the server judges by chance, not by size). One per kind; RECOVERY is `cardRecoveryMorning1`.
 */
export const cardTypeUnclearBig: InsightCard = {
  ...cardTypeSmall,
  headline: { metric: "SLEEP_SCORE", delta: 4.6, effectSd: 0.9, valence: null },
};
export const cardTimeOfDayUnclear: InsightCard = {
  ...cardTimeOfDay,
  id: "TIME_OF_DAY:cycling",
  typeKey: "cycling",
  strength: "SMALL",
  headline: { metric: "SLEEP_SCORE", delta: -5.0, effectSd: -1.3, valence: null },
};
export const cardBackToBackUnclear: InsightCard = {
  ...cardBackToBack,
  id: "BACK_TO_BACK:cycling",
  typeKey: "cycling",
  strength: "SMALL",
  headline: { metric: "HRV", delta: -9.5, effectSd: -1.6, valence: null },
};
/** A CLEAR card of every kind on fixed days of the week: the sentence stands under the finding. */
export const cardsFixedDays: InsightCard[] = [
  { ...cardTypeClear, id: "TYPE:rowing", typeKey: "rowing", fixedDays: true },
  { ...cardRecoveryMorning2, id: "RECOVERY:rowing", typeKey: "rowing", fixedDays: true },
  { ...cardTimeOfDay, id: "TIME_OF_DAY:rowing", typeKey: "rowing", fixedDays: true },
  { ...cardBackToBack, id: "BACK_TO_BACK:rowing", typeKey: "rowing", fixedDays: true },
];

/** Every card above, in no particular rank order (ranking is the backend's, not tested). */
export const allCards: InsightCard[] = [
  cardTypeClear,
  cardTypeWorse,
  cardTypeSmall,
  cardTypeNotEnough,
  cardRecoveryMorning1,
  cardRecoveryMorning2,
  cardRecoveryNotWithin2,
  cardRecoveryNotEnough,
  cardTimeOfDay,
  cardTimeOfDayNotEnough,
  cardBackToBack,
  cardBackToBackNotEnough,
];

export const insightsAll: InsightsResponse = { asOf: "2026-11-20", minSessions: 5, cards: allCards, journal: { minDays: 5, startedOn: null, cards: [] } };
export const insightsEmpty: InsightsResponse = { asOf: "2026-11-20", minSessions: 5, cards: [], journal: { minDays: 5, startedOn: null, cards: [] } };
