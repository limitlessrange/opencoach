// Fixtures for GET /api/dashboard (ADR 0004 section 4). Every value the ADR example shows is used verbatim;
// the rest is filled in consistently with the ADR formulas and rulings R1-R12 (readiness 78 = 24.6 + 25.0 + 8.8 + 9.6 + 10.0).
// Tests import these instead of writing their own payloads, so a contract change is fixed in one place.
import type { YouVsGarminDay, Baseline, Baseline28d, DashboardDay, DayValue, Metric, MetricUnit, ReadinessFactor } from "@/lib/api";

const DATES = [
  "2026-11-13",
  "2026-11-14",
  "2026-11-15",
  "2026-11-16",
  "2026-11-17",
  "2026-11-18",
  "2026-11-19",
];

export function days(values: (number | null)[]): DayValue[] {
  if (values.length !== 7) throw new Error("last7Days has exactly 7 entries");
  return values.map((value, i) => ({ date: DATES[i], value }));
}

const valid = (mean: number, sampleDays: number): Baseline => ({ mean, sampleDays, valid: true });
const invalid = (sampleDays: number): Baseline => ({ mean: null, sampleDays, valid: false });
const valid28 = (mean: number, sampleDays: number, sd: number): Baseline28d => ({ mean, sampleDays, valid: true, sd });
const invalid28 = (sampleDays: number): Baseline28d => ({ mean: null, sampleDays, valid: false, sd: null });

export function metric(
  unit: MetricUnit,
  value: number | null,
  b7: Baseline,
  b28: Baseline28d,
  deltaVs7d: number | null,
  last7: (number | null)[],
): Metric {
  return { value, unit, baseline7d: b7, baseline28d: b28, deltaVs7d, last7Days: days(last7) };
}

function factor(f: Partial<ReadinessFactor> & Pick<ReadinessFactor, "key" | "unit" | "weight">): ReadinessFactor {
  return {
    status: "OK",
    missingReason: null,
    effectiveWeight: f.weight,
    value: null,
    reference: null,
    subScore: null,
    contribution: null,
    ...f,
  };
}

function missing(
  key: ReadinessFactor["key"],
  unit: MetricUnit,
  weight: number,
  missingReason: NonNullable<ReadinessFactor["missingReason"]>,
): ReadinessFactor {
  return factor({ key, unit, weight, status: "MISSING", missingReason, effectiveWeight: 0 });
}

const YOU_DATES = Array.from({ length: 14 }, (_, i) => `2026-11-${String(6 + i).padStart(2, "0")}`);

/** 14 days, oldest first, ending on 2026-11-19; no check-ins (energy and agreement null), readiness absent. */
export function youVsGarmin14(overrides: Partial<YouVsGarminDay>[] = []): YouVsGarminDay[] {
  return YOU_DATES.map((date, i) => ({
    date,
    energy: null,
    readinessScore: null,
    readinessBand: null,
    agreement: null,
    ...overrides[i],
  }));
}

/** A complete day: every value present, every baseline valid, readiness OK. */
export const dashboardOk: DashboardDay = {
  date: "2026-11-19",
  lastSyncedAt: "2026-11-19T07:31:02Z",
  readiness: {
    status: "OK",
    score: 78,
    band: "READY",
    coverage: 1.0,
    factors: [
      factor({ key: "SLEEP", unit: "score", weight: 0.3, effectiveWeight: 0.3, value: 82, subScore: 82, contribution: 24.6 }),
      factor({
        key: "HRV", unit: "ms", weight: 0.25, effectiveWeight: 0.25, value: 58,
        reference: { lowUpper: 45, balancedLow: 52, balancedUpper: 71 }, subScore: 100, contribution: 25.0,
      }),
      factor({
        key: "RESTING_HR", unit: "bpm", weight: 0.2, effectiveWeight: 0.2, value: 55,
        reference: { baseline7d: 49.4 }, subScore: 44, contribution: 8.8,
      }),
      factor({ key: "BODY_BATTERY", unit: "level", weight: 0.15, effectiveWeight: 0.15, value: 64, subScore: 64, contribution: 9.6 }),
      factor({
        key: "LOAD", unit: "ratio", weight: 0.1, effectiveWeight: 0.1, value: 1.08,
        reference: { acute7d: 412.0, chronic28dWeekly: 380.5, safeMax: 1.3 }, subScore: 100, contribution: 10.0,
      }),
    ],
  },
  sleep: {
    score: metric("score", 82, valid(78.4, 7), valid28(76.9, 27, 4.2), 3.6, [74, 80, 77, 81, 79, 78, 82]),
    duration: metric("seconds", 26700, valid(25920.0, 7), valid28(26100.0, 28, 1500.0), 780.0, [
      25200, 26400, 24600, 27000, 25800, 26500, 26700,
    ]),
    qualifier: "GOOD",
    stages: { deepSeconds: 5400, lightSeconds: 14400, remSeconds: 6000, awakeSeconds: 900 },
    needMinutes: { actual: 495, baseline: 510 },
  },
  hrv: {
    lastNight: metric("ms", 58, valid(60.1, 7), valid28(61.3, 28, 6.0), -2.1, [62, 59, 61, 60, 63, 56, 58]),
    weeklyAvg: 61,
    status: "BALANCED",
    band: { lowUpper: 45, balancedLow: 52, balancedUpper: 71 },
  },
  bodyBattery: {
    atWake: metric("level", 64, valid(70.3, 6), valid28(68.2, 24, 4.8), -6.3, [72, 75, null, 68, 71, 66, 64]),
    charged: 62,
    drained: 55,
    highest: 88,
    lowest: 21,
  },
  restingHeartRate: metric("bpm", 55, valid(49.4, 7), valid28(50.1, 28, 1.8), 5.6, [49, 48, 50, 49, 50, 50, 55]),
  stress: {
    average: metric("level", 31, valid(27.6, 7), valid28(28.4, 28, 4.0), 3.4, [25, 29, 26, 30, 27, 28, 31]),
    max: 87,
    durations: { restSeconds: 30000, lowSeconds: 12000, mediumSeconds: 4000, highSeconds: 900 },
  },
  activity: {
    steps: metric("steps", 9412, valid(8120.6, 7), valid28(8544.2, 28, 2100.0), 1291.4, [7300, 10200, 6400, 8800, 9100, 7944, 9412]),
    stepGoal: 8000,
    intensityMinutes: metric("minutes", 50, valid(31.4, 7), valid28(35.0, 28, 22.0), 18.6, [20, 45, 0, 30, 62, 33, 50]),
    intensityMinutesBreakdown: { moderate: 20, vigorous: 15, goal: 150 },
  },
  load: { acute7d: 412.0, chronic28dWeekly: 380.5, ratio: 1.08 },
  workouts: [
    { id: 1234567890, typeKey: "basketball", name: "Basketball", startTimeLocal: "2026-11-19T07:05:00", durationSeconds: 5400 },
  ],
  insights: null,
  checkin: null,
  body: [],
  youVsGarmin: youVsGarmin14(),
};

/**
 * Partial data, a new user three days in: SLEEP and BODY_BATTERY present, HRV NO_DATA, RESTING_HR
 * BASELINE_NOT_READY, LOAD NOT_ENOUGH_HISTORY. Coverage 0.45 < 0.60, so readiness is INSUFFICIENT_DATA.
 * Baselines are invalid ("building baseline: 3/4 days"); last7Days has leading nulls.
 */
export const dashboardInsufficient: DashboardDay = {
  date: "2026-11-19",
  lastSyncedAt: "2026-11-19T07:31:02Z",
  readiness: {
    status: "INSUFFICIENT_DATA",
    score: null,
    band: null,
    coverage: 0.45,
    factors: [
      factor({ key: "SLEEP", unit: "score", weight: 0.3, effectiveWeight: 0.67, value: 70, subScore: 70, contribution: 46.7 }),
      missing("HRV", "ms", 0.25, "NO_DATA"),
      missing("RESTING_HR", "bpm", 0.2, "BASELINE_NOT_READY"),
      factor({ key: "BODY_BATTERY", unit: "level", weight: 0.15, effectiveWeight: 0.33, value: 52, subScore: 52, contribution: 17.3 }),
      missing("LOAD", "ratio", 0.1, "NOT_ENOUGH_HISTORY"),
    ],
  },
  sleep: {
    score: metric("score", 70, invalid(3), invalid28(3), null, [null, null, null, 74, 68, 72, 70]),
    duration: metric("seconds", 24000, invalid(3), invalid28(3), null, [null, null, null, 25000, 23500, 26000, 24000]),
    qualifier: "FAIR",
    stages: { deepSeconds: 4200, lightSeconds: null, remSeconds: 5100, awakeSeconds: 600 },
    needMinutes: { actual: 480, baseline: null },
  },
  hrv: {
    lastNight: metric("ms", null, invalid(0), invalid28(0), null, [null, null, null, null, null, null, null]),
    weeklyAvg: null,
    status: null,
    band: { lowUpper: null, balancedLow: null, balancedUpper: null },
  },
  bodyBattery: {
    atWake: metric("level", 52, invalid(2), invalid28(2), null, [null, null, null, null, 60, 58, 52]),
    charged: 40,
    drained: null,
    highest: 77,
    lowest: null,
  },
  restingHeartRate: metric("bpm", 52, invalid(3), invalid28(3), null, [null, null, null, 51, 53, 52, 52]),
  stress: {
    average: metric("level", 35, invalid(3), invalid28(3), null, [null, null, null, 33, 30, 38, 35]),
    max: 79,
    durations: { restSeconds: 25000, lowSeconds: null, mediumSeconds: 3000, highSeconds: null },
  },
  activity: {
    steps: metric("steps", 6000, invalid(3), invalid28(3), null, [null, null, null, 5400, 7100, 8000, 6000]),
    stepGoal: 8000,
    intensityMinutes: metric("minutes", 0, invalid(3), invalid28(3), null, [null, null, null, 10, 0, 22, 0]),
    intensityMinutesBreakdown: { moderate: 0, vigorous: 0, goal: 150 },
  },
  load: { acute7d: 0.0, chronic28dWeekly: 0.0, ratio: null },
  workouts: [],
  insights: null,
  checkin: null,
  body: [],
  youVsGarmin: youVsGarmin14(),
};

/** A day with no data at all (ADR: still 200, values null, INSUFFICIENT_DATA, coverage 0). */
export const dashboardNoData: DashboardDay = {
  date: "2026-11-19",
  lastSyncedAt: null,
  readiness: {
    status: "INSUFFICIENT_DATA",
    score: null,
    band: null,
    coverage: 0,
    factors: [
      missing("SLEEP", "score", 0.3, "NO_DATA"),
      missing("HRV", "ms", 0.25, "NO_DATA"),
      missing("RESTING_HR", "bpm", 0.2, "NO_DATA"),
      missing("BODY_BATTERY", "level", 0.15, "NO_DATA"),
      missing("LOAD", "ratio", 0.1, "NOT_ENOUGH_HISTORY"),
    ],
  },
  sleep: {
    score: metric("score", null, invalid(0), invalid28(0), null, [null, null, null, null, null, null, null]),
    duration: metric("seconds", null, invalid(0), invalid28(0), null, [null, null, null, null, null, null, null]),
    qualifier: null,
    stages: { deepSeconds: null, lightSeconds: null, remSeconds: null, awakeSeconds: null },
    needMinutes: { actual: null, baseline: null },
  },
  hrv: {
    lastNight: metric("ms", null, invalid(0), invalid28(0), null, [null, null, null, null, null, null, null]),
    weeklyAvg: null,
    status: null,
    band: { lowUpper: null, balancedLow: null, balancedUpper: null },
  },
  bodyBattery: {
    atWake: metric("level", null, invalid(0), invalid28(0), null, [null, null, null, null, null, null, null]),
    charged: null,
    drained: null,
    highest: null,
    lowest: null,
  },
  restingHeartRate: metric("bpm", null, invalid(0), invalid28(0), null, [null, null, null, null, null, null, null]),
  stress: {
    average: metric("level", null, invalid(0), invalid28(0), null, [null, null, null, null, null, null, null]),
    max: null,
    durations: { restSeconds: null, lowSeconds: null, mediumSeconds: null, highSeconds: null },
  },
  activity: {
    steps: metric("steps", null, invalid(0), invalid28(0), null, [null, null, null, null, null, null, null]),
    stepGoal: null,
    intensityMinutes: metric("minutes", null, invalid(0), invalid28(0), null, [null, null, null, null, null, null, null]),
    intensityMinutesBreakdown: { moderate: null, vigorous: null, goal: null },
  },
  load: { acute7d: 0.0, chronic28dWeekly: 0.0, ratio: null },
  workouts: [],
  insights: null,
  checkin: null,
  body: [],
  youVsGarmin: youVsGarmin14(),
};
