// Fixtures for GET /api/workouts and /api/workouts/{id} (ADR 0007 section 3). Values from the ADR examples are verbatim.
import type { Metric, MorningResponse, WorkoutDetail, WorkoutList, WorkoutSummary } from "@/lib/api";
import { metric } from "./dashboard";

export const summary: WorkoutSummary = {
  id: 1234567890,
  name: "Basketball",
  typeKey: "basketball",
  startTime: "2026-11-18T18:05:00Z",
  startTimeLocal: "2026-11-18T19:05:00",
  durationSeconds: 5400,
  distanceMeters: null,
  averageHeartRate: 142,
  maxHeartRate: 181,
  aerobicTrainingEffect: 3.4,
  anaerobicTrainingEffect: 1.9,
  trainingEffectLabel: "TEMPO",
  trainingLoad: 168.0,
  hasHeartRate: true,
  hasRoute: false,
};

const older: WorkoutSummary = {
  ...summary,
  id: 1234567001,
  name: null,
  typeKey: null,
  startTime: "2026-10-02T06:30:00Z",
  startTimeLocal: "2026-10-02T08:30:00",
  averageHeartRate: null,
  aerobicTrainingEffect: null,
  trainingLoad: null,
};

export const workoutListPage1: WorkoutList = {
  workouts: [summary],
  nextBefore: "2026-11-18T18:05:00Z_1234567890",
  types: [
    { typeKey: "running", count: 33 },
    { typeKey: "strength_training", count: 28 },
  ],
};

export const workoutListPage2: WorkoutList = { workouts: [older], nextBefore: null, types: workoutListPage1.types };

export const workoutListEmpty: WorkoutList = { workouts: [], nextBefore: null, types: [] };

const v = (m: Metric) => m;

export const morningOk: MorningResponse = {
  index: 1,
  date: "2026-11-19",
  status: "OK",
  readiness: { status: "OK", score: 71, band: "MODERATE" },
  sleepScore: v(metric("score", 82, { mean: 78.4, sampleDays: 7, valid: true }, { mean: 76.9, sampleDays: 27, valid: true, sd: 4.2 }, 3.6, [74, 80, 77, 81, 79, 78, 82])),
  sleepDuration: metric("seconds", 26700, { mean: 25920, sampleDays: 7, valid: true }, { mean: 26100, sampleDays: 28, valid: true, sd: 1500 }, 780, [25200, 26400, 24600, 27000, 25800, 26500, 26700]),
  hrv: metric("ms", 58, { mean: 60.1, sampleDays: 7, valid: true }, { mean: 61.3, sampleDays: 28, valid: true, sd: 6 }, -2.1, [62, 59, 61, 60, 63, 56, 58]),
  hrvBand: { lowUpper: 45, balancedLow: 52, balancedUpper: 71 },
  restingHeartRate: metric("bpm", 55, { mean: 49.4, sampleDays: 7, valid: true }, { mean: 50.1, sampleDays: 28, valid: true, sd: 1.8 }, 5.6, [49, 48, 50, 49, 50, 50, 55]),
  bodyBatteryAtWake: metric("level", 64, { mean: 70.3, sampleDays: 6, valid: true }, { mean: 68.2, sampleDays: 24, valid: true, sd: 4.8 }, -6.3, [72, 75, null, 68, 71, 66, 64]),
  overlaps: [],
};

export const morningNotYet: MorningResponse = {
  index: 2,
  date: "2026-11-20",
  status: "NOT_YET",
  readiness: null,
  sleepScore: null,
  sleepDuration: null,
  hrv: null,
  hrvBand: null,
  restingHeartRate: null,
  bodyBatteryAtWake: null,
  overlaps: [
    { id: 1234567999, typeKey: "strength_training", name: "Strength", startTime: "2026-11-19T07:00:00Z", startTimeLocal: "2026-11-19T08:00:00" },
  ],
};

export const workoutDetail: WorkoutDetail = {
  workout: { ...summary, endTime: "2026-11-18T19:35:00Z", calories: 820, bodyBatteryDifference: -18 },
  route: null,
  feel: null,
  heartRate: {
    points: [
      { t: 0, bpm: 96 },
      { t: 18, bpm: 104 },
      { t: 36, bpm: 130 },
      { t: 54, bpm: 150 },
      { t: 72, bpm: 181 },
    ],
    sampleCount: 5312,
    zones: { sport: "DEFAULT", floors: [98, 118, 137, 157, 176] },
    timeInZoneSeconds: [600, 1500, 1800, 1200, 300],
  },
  recovery: { garminRecoveryHeartRate: 31, drop60s: null, drop120s: null },
  response: {
    window: { start: "2026-11-18T19:35:00Z", end: "2026-11-20T06:12:00Z" },
    before: { date: "2026-11-18", readiness: { status: "OK", score: 68, band: "MODERATE" } },
    mornings: [morningOk, morningNotYet],
  },
  comparison: {
    typeKey: "basketball",
    sessions: [
      { id: 1234567001, startTimeLocal: "2026-09-02T19:00:00", current: false, durationSeconds: 5100, averageHeartRate: 139, maxHeartRate: 178, timeInZoneSeconds: [700, 1400, 1700, 1000, 300], aerobicTrainingEffect: 3.1, anaerobicTrainingEffect: 1.6, trainingLoad: 150.0, nextMorning: { date: "2026-09-03", status: "OK", readinessScore: 74, readinessBand: "MODERATE" } },
      { id: 1234567002, startTimeLocal: "2026-09-20T19:00:00", current: false, durationSeconds: 5000, averageHeartRate: 141, maxHeartRate: 180, timeInZoneSeconds: null, aerobicTrainingEffect: 3.3, anaerobicTrainingEffect: 1.8, trainingLoad: 158.0, nextMorning: { date: "2026-09-21", status: "OK", readinessScore: 73, readinessBand: "MODERATE" } },
      { id: 1234567890, startTimeLocal: "2026-11-18T19:05:00", current: true, durationSeconds: 5400, averageHeartRate: 142, maxHeartRate: 181, timeInZoneSeconds: [600, 1500, 1800, 1200, 300], aerobicTrainingEffect: 3.4, anaerobicTrainingEffect: 1.9, trainingLoad: 168.0, nextMorning: { date: "2026-11-19", status: "OK", readinessScore: 71, readinessBand: "MODERATE" } },
    ],
    typical: { durationSeconds: 5000.0, averageHeartRate: 140.2, maxHeartRate: 179.0, aerobicTrainingEffect: 3.2, anaerobicTrainingEffect: 1.7, trainingLoad: 155.3, nextMorningReadinessScore: 73.5 },
  },
};

/** Both mornings in the future: the workout was today (W8). Metrics are null, the second morning still lists an overlap. */
export const morningOneNotYet: MorningResponse = { ...morningNotYet, index: 1, date: "2026-11-21", overlaps: [] };
export const morningTwoNotYet: MorningResponse = { ...morningNotYet, index: 2, date: "2026-11-22" };

/** A workout without a type, HR zones or time in zones, with both mornings NOT_YET (contract nullability, W10). */
export const workoutDetailSparse: WorkoutDetail = {
  ...workoutDetail,
  workout: { ...workoutDetail.workout, typeKey: null, name: null, startTimeLocal: null },
  heartRate: { points: [], sampleCount: 0, zones: null, timeInZoneSeconds: null },
  response: {
    window: workoutDetail.response.window,
    before: { date: "2026-11-20", readiness: { status: "OK", score: 71, band: "MODERATE" } },
    mornings: [morningOneNotYet, morningTwoNotYet],
  },
  comparison: { typeKey: null, sessions: [], typical: null },
};
