// ADR 0014 contract fixtures for GET /api/status and GET /api/healing/{part}: one payload per stub scenario T1–T8
// (ADR 0014 §7) plus the null / enum branches its test plan names. SYNTHETIC data only, the design v3 mock story:
// zondag 22 november 2026, basketbal za 21 nov (zwaar), HRV 46 (normaal 52–71), rechterkuit stijf dag 4.
// Self-contained (type imports only) so `scripts/mock-backend.mjs` can serve the same payloads for screenshots.
import type {
  Availability,
  CallReason,
  FactorRange,
  Healing,
  Home,
  InsightCard,
  PerformingDay,
  PerformingWeek,
  VerloopWeek,
  WeekEvidence,
  Spot,
  Status,
  TodaysCall,
} from "@/lib/api";

export const DATE = "2026-11-22";

const day = (offset: number): string => {
  const d = new Date(`${DATE}T00:00:00Z`);
  d.setUTCDate(d.getUTCDate() + offset);
  return d.toISOString().slice(0, 10);
};

const OK: Availability = { status: "OK", have: null, need: null, unit: null };
const range = (status: FactorRange["status"], low: number | null, high: number | null, source: FactorRange["source"] = "SD28"): FactorRange => ({
  status,
  low,
  high,
  source,
  nightsNeeded: status === "WARMING_UP" ? 9 : null,
});

const SIGNS = (hrv: "WORSE" | "IN_LINE", rhr: "WORSE" | "IN_LINE"): TodaysCall["signs"] => [
  { metric: "HRV", verdict: hrv, value: 46, usual: 58, delta: -12 },
  { metric: "RESTING_HR", verdict: rhr, value: 55, usual: 51, delta: 4 },
  { metric: "SLEEP_SCORE", verdict: "IN_LINE", value: 64, usual: 70, delta: -6 },
  { metric: "SLEEP_DURATION", verdict: "IN_LINE", value: 22320, usual: 26000, delta: -3680 },
  { metric: "BODY_BATTERY_AT_WAKE", verdict: "IN_LINE", value: 61, usual: 70, delta: -9 },
];

const R_HRV: CallReason = { code: "SIGN_WORSE", effect: "LIMITS", cap: "EASY", metric: "HRV", value: 46, usual: 58, delta: -12 };
const R_HARD: CallReason = {
  code: "HARD_YESTERDAY",
  effect: "LIMITS",
  cap: "EASY",
  activityId: 9001,
  typeKey: "basketball",
  aerobicTrainingEffect: 3.6,
  anaerobicTrainingEffect: 2.2,
};
const R_READY = (score: number, band: "READY" | "MODERATE" | "TAKE_IT_EASY"): CallReason => ({ code: "READINESS", effect: "LIMITS", cap: null, score, band });

const HRV7 = [61, 58, 63, 57, 60, 58, 46];
const SLEEP7 = [444, 426, 408, 456, 432, 420, 372];
const WEEKS = [455, 470, 430, 470, 510, 455, 488, 492, 540];

/** ADR 0020: the 6 evidence rows of a quiet week (STABLE); scenarios override the rows they care about. */
const weekRow = (signal: WeekEvidence["signal"], unit: string, over: Partial<WeekEvidence> = {}): WeekEvidence => ({
  signal,
  unit,
  now: null,
  then: null,
  of: null,
  direction: null,
  valence: null,
  push: "NONE",
  judged: true,
  strong: false,
  acute7d: null,
  chronic28dWeekly: null,
  ...over,
});
export const quietEvidence = (): WeekEvidence[] => [
  weekRow("VO2_MAX", "ml/kg/min", { now: 47.2, then: 47.0, direction: "STABLE" }),
  weekRow("FITNESS_AGE", "years", { now: 31, judged: false }),
  weekRow("RESTING_HR", "bpm", { now: 52, then: 53.1, direction: "STABLE" }),
  weekRow("HRV", "ms", { now: 58.4, then: 57.2, direction: "STABLE" }),
  weekRow("LOAD", "ratio", { now: 1.1, acute7d: 540, chronic28dWeekly: 492 }),
  weekRow("RECOVERY", "mornings", { now: 5, of: 7 }),
];
export const quietWeek = (over: Partial<PerformingWeek> = {}): PerformingWeek => ({
  verdict: "STABLE",
  availability: { status: "OK", have: null, need: null, unit: null },
  from: day(-13),
  to: day(-7),
  signals: [],
  evidence: quietEvidence(),
  early: null,
  ...over,
});

function performingDays(): PerformingDay[] {
  const out: PerformingDay[] = [];
  for (let i = 55; i >= 0; i--) {
    const wd = (56 - i) % 7;
    const load = i === 1 ? 264 : i === 0 ? 0 : wd === 2 ? 170 : wd === 5 ? 210 : wd === 0 ? 40 : 0;
    const types = load === 0 ? [] : load > 100 ? ["basketball"] : ["yoga"];
    out.push({ date: day(-i), load, sessions: types.length, typeKeys: types, acute7d: 420 + ((56 - i) % 9) * 14, chronic28dWeekly: 470 + ((56 - i) % 5) * 5 });
  }
  out[55] = { ...out[55], acute7d: 540, chronic28dWeekly: 492 };
  return out;
}

export const calf: Spot = {
  part: "gastrocnemius-right",
  kind: "STIFF",
  severity: "MODERATE",
  onsetSeverity: "MODERATE",
  since: day(-3),
  day: 4,
  lastEntryDate: day(-1),
  trend: "BETTER",
  healingState: "ON_TRACK",
  usual: { low: 5, median: 5, high: 6, episodes: 3 },
  earlierEpisodes: 3,
  answeredToday: false,
  days: [
    { date: day(-3), severity: "MODERATE", answer: null },
    { date: day(-2), severity: "MODERATE", answer: "SAME" },
    { date: day(-1), severity: "MODERATE", answer: "BETTER" },
    { date: day(0), severity: null, answer: null },
  ],
  flags: [],
};

export const knee: Spot = {
  part: "knee-left",
  kind: "SORE",
  severity: "MILD",
  onsetSeverity: "MILD",
  since: day(-1),
  day: 2,
  lastEntryDate: day(-1),
  trend: null,
  healingState: "IMPROVING",
  usual: null,
  earlierEpisodes: 0,
  answeredToday: false,
  days: [
    { date: day(-1), severity: "MILD", answer: null },
    { date: day(0), severity: null, answer: null },
  ],
  flags: [],
};

export const shoulder: Spot = {
  ...knee,
  part: "front-deltoid-right",
  kind: "PAIN",
  since: day(-5),
  day: 6,
  lastEntryDate: day(-2),
  healingState: "UNCHANGED",
  trend: "SAME",
  earlierEpisodes: 1,
};

export const effectCard: InsightCard = {
  id: "TIME_OF_DAY:yoga",
  kind: "TIME_OF_DAY",
  typeKey: "yoga",
  status: "OK",
  strength: "CLEAR",
  sampleSize: 9,
  excludedOverlap: 0,
  headline: { metric: "HRV", delta: 5.4, effectSd: 0.9, valence: "BETTER" },
  recoveredBy: null,
  groups: (["MORNING", "EVENING"] as const).map((key) => ({
    key,
    sessionCount: key === "EVENING" ? 9 : 6,
    effects: (["HRV", "RESTING_HR", "SLEEP_SCORE", "SLEEP_DURATION", "BODY_BATTERY_AT_WAKE"] as const).map((metric) => ({
      metric,
      sampleSize: key === "EVENING" ? 9 : 6,
      delta: metric === "HRV" ? (key === "EVENING" ? 5.4 : 0.8) : 0.5,
      effectSd: metric === "HRV" ? (key === "EVENING" ? 0.9 : 0.1) : 0.1,
      sameDirection: metric === "HRV" ? (key === "EVENING" ? 8 : 3) : 3,
    })),
  })),
  sessions: [{ id: 501, startTimeLocal: "2026-11-19T19:30:00", group: "EVENING" }],
};

const effectPoints = [7.1, 4.2, 9.0, 5.5, -1.2, 6.4, 3.1, 8.2, 5.9].map((delta, i) => ({
  activityId: 500 + i,
  startTimeLocal: `${day(-60 + i * 6)}T19:30:00`,
  morning: day(-59 + i * 6),
  group: "EVENING" as const,
  delta,
  z: Math.round((delta / 6) * 100) / 100,
}));

/** The default scenario: ADR 0009 H7 (EASY, short night) + T4 healing; the design v3 mock morning. */
export const morning: Status = {
  date: DATE,
  now: "2026-11-22T06:12:00Z",
  lastSyncedAt: "2026-11-22T06:12:00Z",
  phase: "MORNING",
  night: { status: "IN", expectedAround: "07:30", expectedBasis: 9 },
  yesterday: { stressAvg: 31, stressLevel: "LOW", bodyBatteryEnd: 28, bodyBatteryEndAt: "2026-11-21T21:40:00Z" },
  learning: { active: false, day: 120, fullAt: 28 },
  verdict: {
    call: { status: "OK", level: "EASY", reasons: [R_HRV, R_HARD, R_READY(66, "MODERATE")], signs: SIGNS("WORSE", "IN_LINE") },
    baseLevel: "NORMAL",
    step: 2,
    readiness: { status: "OK", score: 66, band: "MODERATE" },
    provisional: false,
    lead: { domain: "RECOVERY", state: "IN_PROGRESS", part: null, session: { activityId: 9001, typeKey: "basketball", date: day(-1) } },
    because: [R_HRV, R_HARD],
    checkin: { done: false, energy: null, spotAnswers: [] },
    disagreement: null,
    fits: {
      ok: [{ typeKey: "yoga", intensity: "LIGHT", sessions56d: 7 }],
      avoid: [{ typeKey: "basketball", intensity: "HARD", because: "PATTERN", part: "gastrocnemius-right", kind: "STIFF" }],
    },
  },
  performing: {
    state: "BUILDING",
    availability: OK,
    week: quietWeek(),
    load7d: 540,
    sessions7d: 4,
    sessionsWithoutLoad7d: 1,
    loadWeekAvg28d: 492,
    normalWeek: { low: 400, median: 470, high: 560, weeks: 8 },
    weeks: WEEKS.map((load, i) => ({ end: day(-7 * (8 - i)), load, sessions: 3 + (i % 2) })),
    todaySessions: [],
    days: performingDays(),
    intensityMinutes7d: { total: 95, goal: 150 },
    fitness: {
      vo2max: {
        value: 47,
        sport: "GENERIC",
        asOf: day(-2),
        change12w: 0.2,
        direction: "STABLE",
        series: [47, 46, 47, 47, 46, 47, 47, 47, 47, 47, 47, null, 47].map((value, i) => ({ date: day(-7 * (12 - i)), value })),
      },
      fitnessAge: { value: 31, chronologicalAge: 34, achievable: 29, asOf: day(-2), change12w: -1 },
    },
    mix28d: { labels: [{ label: "TEMPO", sessions: 3 }, { label: "RECOVERY", sessions: 4 }], unlabeled: 1 },
  },
  recovery: {
    state: "IN_PROGRESS",
    availability: OK,
    keyMetric: "HRV",
    metrics: [
      { metric: "HRV", value: 46, unit: "ms", range: range("BELOW", 52, 71, "GARMIN_BALANCED"), sign: "WORSE", off: true, farOff: false, last7: HRV7.map((value, i) => ({ date: day(i - 6), value })) },
      { metric: "RESTING_HR", value: 55, unit: "bpm", range: range("ABOVE", 49, 54), sign: "IN_LINE", off: true, farOff: false, last7: [50, 51, 50, 52, 51, 52, 55].map((value, i) => ({ date: day(i - 6), value })) },
      { metric: "BODY_BATTERY_AT_WAKE", value: 61, unit: "level", range: range("IN_RANGE", 58, 84), sign: "IN_LINE", off: false, farOff: false, last7: [72, 70, 75, 66, 70, 69, 61].map((value, i) => ({ date: day(i - 6), value })) },
    ],
    spots: [calf, knee],
  },
  sleepStress: {
    state: "SHORT",
    availability: OK,
    night: { sleepMinutes: 372, needMinutes: 450, percentOfNeed: 83, awakeMinutes: 31, score: 64, scoreRange: range("BELOW", 70, 86) },
    last7: SLEEP7.map((sleepMinutes, i) => ({ date: day(i - 6), sleepMinutes, needMinutes: 450 })),
    debt7dMinutes: 220,
    needTonightMinutes: 470,
    usualWake: "07:05",
    bedtimeAround: null,
    stress: { avgSoFar: 24, level: "LOW", observedAt: "2026-11-22T06:10:00Z", usual: "IN_LINE", n: 9 },
    bodyBattery: { latest: 61, at: "2026-11-22T06:00:00Z", today: [{ ts: "2026-11-22T05:58:00Z", level: 61 }] },
  },
  effectOfTheDay: { card: effectCard, points: effectPoints },
  thenVsNow: [
    { metric: "RESTING_HR", unit: "bpm", then: 54, now: 52, nThen: 7, nNow: 7, direction: "DOWN", valence: "BETTER" },
    { metric: "HRV", unit: "ms", then: 56, now: 58, nThen: 7, nNow: 7, direction: "STABLE", valence: null },
    { metric: "VO2_MAX", unit: "ml/kg/min", then: 47, now: 47, nThen: 1, nNow: 1, direction: "STABLE", valence: null },
    { metric: "SLEEP_DURATION", unit: "minutes", then: 434, now: 422, nThen: 7, nNow: 7, direction: "STABLE", valence: null },
    { metric: "PAIN_DAYS", unit: "days", then: 9, now: 6, nThen: 28, nNow: 28, direction: "DOWN", valence: "BETTER" },
  ],
  weeks: [
    ["BUILDING", 5, 7, 1, 7],
    ["HOLDING", 6, 7, 0, 7],
    ["LOWER", 7, 7, 2, 7],
    ["HOLDING", 6, 7, 1, 7],
    ["BUILDING", 5, 7, 0, 7],
    ["HOLDING", 6, 7, 1, 7],
    ["HOLDING", 6, 7, 1, 7],
    ["BUILDING", 3, 6, 2, 7],
  ].map(([s, r, j, sh, n], i) => ({
    from: day(-6 - 7 * (7 - i)),
    to: day(-7 * (7 - i)),
    performingState: s as Status["performing"]["state"],
    recoveredMornings: r as number,
    judgedMornings: j as number,
    shortNights: sh as number,
    nights: n as number,
    sports: [],
    fitness: (i < 7 ? "STABLE" : null) as VerloopWeek["fitness"],
  })),
};

/** Shallow scenario helper: `with(base, { verdict: {...} })` merges one level deep per top-level key. */
function vary(base: Status, change: { [K in keyof Status]?: Partial<Status[K]> }): Status {
  const out: Record<string, unknown> = { ...base };
  for (const [k, v] of Object.entries(change)) {
    const old = (base as unknown as Record<string, unknown>)[k];
    out[k] = v !== null && typeof v === "object" && !Array.isArray(v) && old !== null && typeof old === "object" && !Array.isArray(old) ? { ...old, ...v } : v;
  }
  return out as unknown as Status;
}

/** T1 good day: GO, everything in range, slept 7 h 50 against 7 h 30; no hard session (lead RECOVERY RECOVERED). */
export const goodDay: Status = vary(morning, {
  verdict: {
    call: { status: "OK", level: "GO", reasons: [R_READY(82, "READY"), { code: "ALL_IN_LINE", effect: "SUPPORTS", cap: null }], signs: SIGNS("IN_LINE", "IN_LINE") },
    baseLevel: "GO",
    step: 4,
    readiness: { status: "OK", score: 82, band: "READY" },
    lead: { domain: "RECOVERY", state: "RECOVERED", part: null, session: null },
    because: [],
    fits: { ok: [{ typeKey: "basketball", intensity: "HARD", sessions56d: 12 }, { typeKey: "yoga", intensity: "LIGHT", sessions56d: 7 }], avoid: [] },
  },
  performing: { state: "HOLDING", sessions7d: 3, load7d: 470 },
  recovery: { state: "RECOVERED", spots: [] },
  sleepStress: { state: "GOOD", night: { sleepMinutes: 470, needMinutes: 450, percentOfNeed: 104, awakeMinutes: 12, score: 84, scoreRange: range("IN_RANGE", 70, 86) }, debt7dMinutes: 0 },
});

/** T2 night not in yet: PENDING with an expected arrival; Presteren and spots still answered. */
export const nightPending: Status = vary(morning, {
  now: "2026-11-22T05:48:00Z",
  lastSyncedAt: "2026-11-21T22:05:00Z",
  night: { status: "PENDING", expectedAround: "07:30", expectedBasis: 9 },
  verdict: {
    call: { status: "INSUFFICIENT_DATA", level: null, reasons: [R_HARD], signs: SIGNS("IN_LINE", "IN_LINE") },
    baseLevel: null,
    step: null,
    readiness: { status: "INSUFFICIENT_DATA", score: null, band: null },
    provisional: true,
    lead: { domain: "NIGHT_PENDING", state: null, part: null, session: null },
    because: [R_HARD],
    fits: { ok: [], avoid: [] },
  },
  recovery: { state: null, availability: { status: "NOT_IN_YET", have: null, need: null, unit: null }, keyMetric: null },
  sleepStress: { state: null, availability: { status: "NOT_IN_YET", have: null, need: null, unit: null }, night: null, stress: null, bodyBattery: null },
});

/** T2 branch: pending without an expected arrival (fewer than 5 arrivals seen). */
export const nightPendingNoTime: Status = vary(nightPending, { night: { status: "PENDING", expectedAround: null, expectedBasis: 0 }, yesterday: null });

/** Night missing (≥ 12:00): NO_DATA for recovery and sleep. */
export const nightMissing: Status = vary(nightPending, {
  now: "2026-11-22T13:00:00Z",
  night: { status: "MISSING", expectedAround: "07:30", expectedBasis: 9 },
  verdict: { provisional: true, lead: { domain: "NONE", state: null, part: null, session: null }, because: [] },
  recovery: { availability: { status: "NO_DATA", have: null, need: null, unit: null } },
  sleepStress: { availability: { status: "NO_DATA", have: null, need: null, unit: null } },
});

/** T3 warming up (`new`): day 5, recovery 5/14 nights, performing 5/28 days, sleep from Garmin's need. */
export const learning: Status = vary(morning, {
  yesterday: null,
  learning: { active: true, day: 5, fullAt: 28 },
  verdict: {
    call: { status: "INSUFFICIENT_DATA", level: null, reasons: [], signs: SIGNS("IN_LINE", "IN_LINE") },
    baseLevel: null,
    step: null,
    readiness: { status: "INSUFFICIENT_DATA", score: null, band: null },
    lead: { domain: "LEARNING", state: null, part: null, session: null },
    because: [],
    fits: { ok: [], avoid: [] },
  },
  performing: {
    state: null,
    availability: { status: "LEARNING", have: 5, need: 28, unit: "DAYS" },
    sessions7d: 2,
    normalWeek: null,
    loadWeekAvg28d: null,
    fitness: { vo2max: null, fitnessAge: null },
    mix28d: { labels: [], unlabeled: 0 },
  },
  recovery: {
    state: null,
    availability: { status: "LEARNING", have: 5, need: 14, unit: "NIGHTS" },
    keyMetric: null,
    metrics: morning.recovery.metrics.map((m) => ({ ...m, value: m.metric === "HRV" ? 49 : m.value, range: range("WARMING_UP", null, null, null), off: false, sign: "NO_DATA" as const })),
    spots: [],
  },
  sleepStress: { state: "GOOD", night: { sleepMinutes: 445, needMinutes: 450, percentOfNeed: 99, awakeMinutes: 20, score: 78, scoreRange: range("WARMING_UP", null, null, null) }, debt7dMinutes: null },
  effectOfTheDay: null,
});

/** T4 with a third spot: 2 shown + "en 1 andere". */
export const threeSpots: Status = vary(morning, { recovery: { spots: [calf, knee, shoulder] } });

/** T5 evening: bedtime, Body Battery through the day, today's yoga; stress IN_LINE so the morning word stays. */
export const evening: Status = vary(morning, {
  now: "2026-11-22T20:40:00Z",
  lastSyncedAt: "2026-11-22T20:38:00Z",
  phase: "EVENING",
  performing: {
    todaySessions: [{ activityId: 321, typeKey: "yoga", start: "2026-11-22T16:10:00Z", end: "2026-11-22T16:55:00Z", durationMinutes: 45, load: 22, intensity: "LIGHT", label: "RECOVERY" }],
    sessions7d: 5,
  },
  sleepStress: {
    bedtimeAround: "22:45",
    stress: { avgSoFar: 27, level: "LOW", observedAt: "2026-11-22T20:30:00Z", usual: "IN_LINE", n: 11 },
    bodyBattery: {
      latest: 31,
      at: "2026-11-22T20:30:00Z",
      today: [
        [6, 61], [7, 58], [8, 55], [9, 54], [10, 50], [11, 48], [12, 47], [13, 45], [14, 44], [15, 42], [16, 40], [16.5, 37], [17.3, 39], [18, 36], [19, 34], [20, 32], [20.5, 31],
      ].map(([h, level]) => ({ ts: new Date(Date.UTC(2026, 10, 22, Math.floor(h), (h % 1) * 60)).toISOString(), level })),
    },
  },
  verdict: { checkin: { done: true, energy: 3, spotAnswers: [{ part: "gastrocnemius-right", answer: "SAME" }, { part: "knee-left", answer: "BETTER" }] } },
});

/** T5 in `good-day`: today's stress high -> BUSY (evening only). */
export const eveningBusy: Status = vary(evening, {
  sleepStress: { ...evening.sleepStress, state: "BUSY", stress: { avgSoFar: 58, level: "MEDIUM", observedAt: "2026-11-22T20:30:00Z", usual: "ABOVE", n: 11 } },
});

/** T6 after a session: a light yoga session ended this morning under an EASY call. */
export const afterSession: Status = vary(morning, {
  now: "2026-11-22T13:30:00Z",
  phase: "AFTER_SESSION",
  performing: {
    todaySessions: [{ activityId: 321, typeKey: "yoga", start: "2026-11-22T09:40:00Z", end: "2026-11-22T10:25:00Z", durationMinutes: 45, load: 22, intensity: "LIGHT", label: null }],
    sessions7d: 5,
  },
});

/** T7 no training in 28 days. */
export const noTraining: Status = vary(goodDay, {
  verdict: { fits: { ok: [], avoid: [] } },
  performing: {
    state: "NO_TRAINING",
    sessions7d: 0,
    load7d: 0,
    sessionsWithoutLoad7d: 0,
    weeks: WEEKS.map((_, i) => ({ end: day(-7 * (8 - i)), load: 0, sessions: 0 })),
    days: performingDays().map((d) => ({ ...d, load: 0, sessions: 0, typeKeys: [], acute7d: 0, chronic28dWeekly: 0 })),
    normalWeek: null,
    todaySessions: [],
    mix28d: { labels: [], unlabeled: 0 },
  },
  effectOfTheDay: null,
});

/** T8 feel-higher: energy 5 under the EASY call. */
export const feelHigher: Status = vary(morning, {
  verdict: { checkin: { done: true, energy: 4, spotAnswers: [] }, disagreement: "FEEL_HIGHER", because: [R_HRV] },
});

/** T8 feel-lower: energy 1, ENERGY_LOW lowered the call and leads. */
export const feelLower: Status = vary(goodDay, {
  verdict: {
    call: { status: "OK", level: "EASY", reasons: [{ code: "ENERGY_LOW", effect: "LIMITS", cap: "EASY", energy: 1 }, R_READY(82, "READY")], signs: SIGNS("IN_LINE", "IN_LINE") },
    baseLevel: "GO",
    step: 2,
    lead: { domain: "FEEL", state: "LOW", part: null, session: null },
    because: [{ code: "ENERGY_LOW", effect: "LIMITS", cap: "EASY", energy: 1 }],
    checkin: { done: true, energy: 1, spotAnswers: [] },
    disagreement: "FEEL_LOWER",
    fits: { ok: [{ typeKey: "yoga", intensity: "LIGHT", sessions56d: 7 }], avoid: [{ typeKey: "basketball", intensity: "HARD", because: "LEVEL", part: null, kind: null }] },
  },
});

/** Rest day: REST, recovery BEHIND (all three off). */
export const restDay: Status = vary(morning, {
  verdict: {
    call: { status: "OK", level: "REST", reasons: [R_HRV, R_READY(41, "TAKE_IT_EASY")], signs: SIGNS("WORSE", "WORSE") },
    baseLevel: "EASY",
    step: 1,
    readiness: { status: "OK", score: 41, band: "TAKE_IT_EASY" },
    lead: { domain: "RECOVERY", state: "BEHIND", part: null, session: null },
    because: [R_HRV, { code: "SIGN_WORSE", effect: "LIMITS", cap: "REST", metric: "RESTING_HR", value: 58, usual: 51, delta: 7 }],
    fits: { ok: [], avoid: [{ typeKey: "basketball", intensity: "HARD", because: "LEVEL", part: null, kind: null }] },
  },
  recovery: {
    state: "BEHIND",
    metrics: morning.recovery.metrics.map((m) => ({ ...m, off: true, value: m.metric === "HRV" ? 41 : m.metric === "RESTING_HR" ? 58 : 34 })),
  },
});

/** ADR 0014 S8c (B23): BEHIND under a NORMAL call (readiness 83); HRV is far below the range, RHR and Body Battery are in range. */
export const behindNormal: Status = vary(morning, {
  verdict: {
    call: { status: "OK", level: "NORMAL", reasons: [R_HRV, R_READY(83, "READY")], signs: SIGNS("WORSE", "IN_LINE") },
    baseLevel: "NORMAL",
    step: 3,
    readiness: { status: "OK", score: 83, band: "READY" },
    lead: { domain: "RECOVERY", state: "BEHIND", part: null, session: null },
    because: [R_HRV],
    fits: { ok: [{ typeKey: "yoga", intensity: "LIGHT", sessions56d: 7 }], avoid: [] },
  },
  recovery: {
    state: "BEHIND",
    metrics: morning.recovery.metrics.map((m) =>
      m.metric === "HRV"
        ? { ...m, value: 38, range: range("BELOW", 52, 71, "GARMIN_BALANCED"), off: true, farOff: true }
        : { ...m, off: false, farOff: false, range: range("IN_RANGE", m.range.low, m.range.high) },
    ),
  },
});

/** BODY leads (COMPLAINT first): "Je rechterkuit is stijf, dag 4: op schema." */
export const bodyLeads: Status = vary(morning, {
  verdict: { lead: { domain: "BODY", state: "ON_TRACK", part: "gastrocnemius-right", session: null } },
});

/** SLEEP_STRESS and PERFORMING leads, and INSUFFICIENT_DATA without learning. */
export const sleepLeads: Status = vary(morning, { verdict: { lead: { domain: "SLEEP_STRESS", state: "SHORT", part: null, session: null } } });
export const performingLeads: Status = vary(morning, {
  performing: { state: "MUCH_MORE" },
  verdict: { lead: { domain: "PERFORMING", state: "MUCH_MORE", part: null, session: null } },
});

export const SCENARIOS = {
  morning,
  goodDay,
  nightPending,
  nightPendingNoTime,
  nightMissing,
  learning,
  threeSpots,
  evening,
  eveningBusy,
  afterSession,
  noTraining,
  feelHigher,
  feelLower,
  restDay,
  behindNormal,
  bodyLeads,
} as const;
export type ScenarioName = keyof typeof SCENARIOS;

// ------------------------------------------------------------------ /api/healing/{part}

export const healingCalf: Healing = {
  part: "gastrocnemius-right",
  open: calf,
  reports: [
    { date: day(-3), kind: "STIFF", severity: "MODERATE", answer: null, sessionsThatDay: [] },
    { date: day(-2), kind: null, severity: null, answer: "SAME", sessionsThatDay: [] },
    { date: day(-1), kind: "STIFF", severity: "MODERATE", answer: "BETTER", sessionsThatDay: [{ activityId: 9001, typeKey: "basketball", name: null }] },
  ],
  past: [
    { since: "2026-10-14", until: "2026-10-18", days: 5, kind: "STIFF", closedBy: "GONE" },
    { since: "2026-09-09", until: "2026-09-14", days: 6, kind: "STIFF", closedBy: "GONE" },
    { since: "2026-08-12", until: "2026-08-16", days: 5, kind: "STIFF", closedBy: "GONE" },
  ],
  usual: { low: 5, median: 5, high: 6, episodes: 3 },
  patterns: {
    part: "gastrocnemius-right",
    open: true,
    observations: 9,
    headline: { worse: "basketball", better: "yoga" },
    patterns: [
      { typeKey: "basketball", status: "OK", direction: "WORSE", n: 4, worse: 3, same: 1, better: 0, tagged: 1, auto: 3, otherDays: { n: 5, worse: 0, same: 2, better: 3 }, journalItem: null, observations: [] },
      { typeKey: "yoga", status: "OK", direction: "BETTER", n: 5, worse: 0, same: 1, better: 4, tagged: 0, auto: 5, otherDays: { n: 4, worse: 3, same: 1, better: 0 }, journalItem: null, observations: [] },
    ],
  },
};

/** A part with no open episode and no observations: open null, patterns null. */
export const healingClosed: Healing = { part: "knee-left", open: null, reports: [], past: [], usual: null, patterns: null };

// ------------------------------------------------------------------ /api/home (the chores Today needs)

export function homeFor(s: Status): Home {
  const followUps = s.recovery.spots
    .filter((x) => x.since < s.date)
    .map((x) => ({ part: x.part, last: { date: x.lastEntryDate, kind: x.kind, severity: x.severity }, onsetAfter: [], since: x.since }));
  const answered = s.verdict.checkin.spotAnswers;
  return {
    date: s.date,
    lastSyncedAt: s.lastSyncedAt,
    checkin: s.verdict.checkin.energy == null ? null : { date: s.date, energy: s.verdict.checkin.energy, updatedAt: s.now },
    body: {
      open: s.recovery.spots.map((x) => ({ part: x.part, kind: x.kind, severity: x.severity, since: x.since, lastEntryDate: x.lastEntryDate, trend: x.trend, source: "USER", flags: [], onsetAfter: [] })),
      today: answered.map((a) => ({ part: a.part, kind: null, severity: null, answer: a.answer, ratingTagActivityId: null, answerTagActivityId: null, updatedAt: s.now })),
      followUps,
      tagOptions: [],
    },
    call: s.verdict.call,
    lastWorkout: null,
    painPatterns: { minObservations: 3, parts: [] },
    journal: { today: { date: s.date, entries: [] }, yesterday: { date: day(-1), entries: [] }, moments: [] },
  };
}
