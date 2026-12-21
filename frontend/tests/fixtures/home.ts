import type { Body, Home, OpenPart, PainPartPatterns, PainPattern, Route, RoutePoint, TodaysCall } from "@/lib/api";
import { workoutDetail } from "./workouts";

/** ADR 0009 §7 example payloads, one per nullability branch. Synthetic: the route is an arbitrary loop, not a real place. */

export const openLowerBack: OpenPart = {
  part: "lower-back",
  kind: "SORE",
  severity: "MODERATE",
  since: "2026-11-19",
  lastEntryDate: "2026-11-19",
  trend: null,
  source: "USER",
  flags: [],
  onsetAfter: [
    { activityId: 1234567890, typeKey: "basketball", name: "Basketball", startTimeLocal: "2026-11-18T19:05:00", source: "AUTO" },
  ],
};
/** Each flag, source CHECKIN, a TAGGED entry with name null, onsetAfter []: the nullability branches of OpenPart. */
export const openEdge: OpenPart = {
  part: "rotator-cuff-right",
  kind: "PAIN",
  severity: "BAD",
  since: "2026-11-15",
  lastEntryDate: "2026-11-19",
  trend: "WORSE",
  source: "CHECKIN",
  flags: ["BAD_PAIN", "PERSISTENT", "WORSENING"],
  onsetAfter: [{ activityId: 42, typeKey: null, name: null, startTimeLocal: "2026-11-14T08:00:00", source: "TAGGED" }],
};
/** trend "SAME" (ADR 0009 section 7: trend null and each value). */
export const openTrendSame: OpenPart = { ...openLowerBack, part: "hip-flexor-left", trend: "SAME" };
export const openNoOnset: OpenPart = { ...openEdge, part: "upper-trapezius-right", kind: "STIFF", severity: "MILD", trend: "BETTER", flags: [], onsetAfter: [] };

export const bodyEmpty: Body = { open: [], today: [], followUps: [], tagOptions: [] };

export const body: Body = {
  open: [openLowerBack, { ...openNoOnset, part: "gastrocnemius-left", since: "2026-11-20", lastEntryDate: "2026-11-20", trend: null, source: "USER" }],
  today: [
    {
      part: "gastrocnemius-left",
      kind: "STIFF",
      severity: "MILD",
      answer: null,
      ratingTagActivityId: null,
      answerTagActivityId: null,
      updatedAt: "2026-11-20T06:41:00Z",
    },
  ],
  followUps: [
    {
      part: "lower-back",
      last: { date: "2026-11-19", kind: "SORE", severity: "MODERATE" },
      onsetAfter: openLowerBack.onsetAfter,
      since: "2026-11-19",
    },
  ],
  tagOptions: [
    { activityId: 1234567890, typeKey: "basketball", name: "Basketball", startTimeLocal: "2026-11-18T19:05:00" },
    { activityId: 42, typeKey: null, name: null, startTimeLocal: "2026-11-17T08:00:00" },
  ],
};
/** TodayEntry branches: answer-only (kind and severity null). */
export const bodyAnswerOnly: Body = {
  ...body,
  today: [{ part: "lower-back", kind: null, severity: null, answer: "BETTER", ratingTagActivityId: null, answerTagActivityId: 1234567890, updatedAt: "2026-11-20T06:50:00Z" }],
  followUps: [],
};

function point(i: number, withData: boolean): RoutePoint {
  const a = (i / 59) * Math.PI * 2;
  return {
    x: Math.round((1000 + 1000 * Math.cos(a)) * 10) / 10,
    y: Math.round((700 + 700 * Math.sin(a)) * 10) / 10,
    t: i * 30,
    bpm: withData ? 110 + (i % 60) : null,
    zone: withData ? 1 + Math.floor((i % 60) / 13) : null,
    speedMps: withData ? 2.6 + (i % 7) / 10 : null,
  };
}
export const route: Route = { pointCount: 60, widthMeters: 2000, heightMeters: 1400, points: Array.from({ length: 60 }, (_, i) => point(i, true)) };
/** bpm, zone and speedMps all null: colour falls back to a single tone. */
export const routeNoData: Route = { ...route, points: Array.from({ length: 60 }, (_, i) => point(i, false)) };

const sign = (metric: TodaysCall["signs"][number]["metric"], verdict: TodaysCall["signs"][number]["verdict"], value: number | null, usual: number | null, delta: number | null) => ({ metric, verdict, value, usual, delta });

export const callEasy: TodaysCall = {
  status: "OK",
  level: "EASY",
  reasons: [
    { code: "SIGN_WORSE", effect: "LIMITS", cap: "EASY", metric: "SLEEP_DURATION", value: 22320, usual: 28800, delta: -6480 },
    { code: "COMPLAINT", effect: "LIMITS", cap: "NORMAL", part: "lower-back", kind: "SORE", severity: "MODERATE", since: "2026-11-19", trend: null },
    { code: "READINESS", effect: "SUPPORTS", cap: null, score: 85, band: "READY" },
  ],
  signs: [
    sign("HRV", "IN_LINE", 58, 58, 0),
    sign("RESTING_HR", "BETTER", 46, 48, -2),
    sign("SLEEP_SCORE", "IN_LINE", 80, 80, 0),
    sign("SLEEP_DURATION", "WORSE", 22320, 28800, -6480),
    sign("BODY_BATTERY_AT_WAKE", "NO_DATA", null, null, null),
  ],
};
export const callInsufficient: TodaysCall = {
  status: "INSUFFICIENT_DATA",
  level: null,
  reasons: [],
  signs: callEasy.signs.map((s) => sign(s.metric, "NO_DATA", null, null, null)),
};
/** GO with only SUPPORTS reasons (ALL_IN_LINE, READINESS), cap null. */
export const callGo: TodaysCall = {
  status: "OK",
  level: "GO",
  reasons: [
    { code: "ALL_IN_LINE", effect: "SUPPORTS", cap: null },
    { code: "READINESS", effect: "SUPPORTS", cap: null, score: 85, band: "READY" },
  ],
  signs: callEasy.signs.map((s) => sign(s.metric, "IN_LINE", s.value ?? 1, s.usual ?? 1, 0)),
};

const obs = (date: string, outcome: "WORSE" | "SAME" | "BETTER", source: "AUTO" | "TAGGED" = "AUTO", activityId: number | null = null) => ({ date, outcome, source, activityId });

export const patternBasketball: PainPattern = {
  typeKey: "basketball",
  journalItem: null,
  status: "OK",
  direction: "WORSE",
  n: 5,
  worse: 4,
  same: 1,
  better: 0,
  tagged: 2,
  auto: 3,
  otherDays: { n: 7, worse: 1, same: 2, better: 4 },
  observations: [obs("2026-11-06", "WORSE"), obs("2026-11-09", "SAME"), obs("2026-11-11", "WORSE", "TAGGED", 1234567890), obs("2026-11-13", "WORSE"), obs("2026-11-18", "WORSE", "TAGGED", 1234567891)],
};
export const patternStrength: PainPattern = {
  ...patternBasketball,
  typeKey: "strength_training",
  direction: "BETTER",
  worse: 0,
  same: 1,
  better: 4,
  tagged: 0,
  auto: 5,
  otherDays: { n: 7, worse: 3, same: 2, better: 2 },
  observations: patternBasketball.observations.map((o, i) => ({ ...o, outcome: i === 1 ? ("SAME" as const) : ("BETTER" as const), source: "AUTO" as const, activityId: null })),
};
export const patternNoWorkout: PainPattern = { ...patternBasketball, typeKey: null, direction: "NO_PATTERN", worse: 2, same: 2, better: 1 };
export const patternNotEnough: PainPattern = {
  typeKey: "running",
  journalItem: null,
  status: "NOT_ENOUGH_DATA",
  direction: null,
  n: 2,
  worse: 1,
  same: 1,
  better: 0,
  tagged: 0,
  auto: 2,
  otherDays: { n: 3, worse: 0, same: 1, better: 2 },
  observations: [obs("2026-11-10", "WORSE"), obs("2026-11-17", "SAME")],
};

export const painLowerBack: PainPartPatterns = {
  part: "lower-back",
  open: true,
  observations: 12,
  headline: { worse: "basketball", better: "strength_training" },
  patterns: [patternBasketball, patternStrength],
};
export const painCalf: PainPartPatterns = {
  part: "gastrocnemius-left",
  open: true,
  observations: 2,
  headline: { worse: null, better: null },
  patterns: [patternNotEnough],
};
/** headline.worse = "NO_WORKOUT" (the null-type pattern, B10): a real WORSE pattern with typeKey null, as the backend produces it. */
export const patternNoWorkoutWorse: PainPattern = { ...patternBasketball, typeKey: null, direction: "WORSE", worse: 4, same: 0, better: 1 };
export const painNoWorkoutHeadline: PainPartPatterns = { ...painLowerBack, headline: { worse: "NO_WORKOUT", better: null }, patterns: [patternNoWorkoutWorse] };

export const home: Home = {
  date: "2026-11-20",
  lastSyncedAt: "2026-11-20T06:30:12Z",
  checkin: null,
  body,
  call: callEasy,
  lastWorkout: { workout: workoutDetail.workout, response: workoutDetail.response, route },
  painPatterns: { minObservations: 5, parts: [painLowerBack, painCalf] },
  journal: { today: { date: "2026-11-20", entries: [] }, yesterday: { date: "2026-11-19", entries: [] }, moments: [] },
};

/** Every null branch at once: never synced, no check-in, no workout, call INSUFFICIENT_DATA, nothing logged. */
export const homeEmpty: Home = {
  date: "2026-11-20",
  lastSyncedAt: null,
  checkin: null,
  body: bodyEmpty,
  call: callInsufficient,
  lastWorkout: null,
  painPatterns: { minObservations: 5, parts: [] },
  journal: { today: { date: "2026-11-20", entries: [] }, yesterday: { date: "2026-11-19", entries: [] }, moments: [] },
};
export const homeWithCheckin: Home = { ...home, checkin: { date: "2026-11-20", energy: 4, updatedAt: "2026-11-20T06:41:00Z" } };
export const homeIndoorWorkout: Home = { ...home, lastWorkout: { ...home.lastWorkout!, route: null } };
export const homeGo: Home = { ...home, call: callGo };
