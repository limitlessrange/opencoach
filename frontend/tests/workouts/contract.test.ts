import { describe, expect, it, vi } from "vitest";
import { ApiError, getWorkout, getWorkouts, WORKOUT_NOT_FOUND } from "@/lib/api";
import { morningNotYet, morningOk, workoutDetail, workoutDetailSparse, workoutListPage1, summary } from "../fixtures/workouts";
import { dashboardOk } from "../fixtures/dashboard";

const json = (body: unknown, status = 200) => new Response(JSON.stringify(body), { status });

describe("ADR 0007 fixtures", () => {
  it("has exactly two mornings, index 1 then 2", () => {
    expect(workoutDetail.response.mornings.map((m) => m.index)).toEqual([1, 2]);
  });
  it("NOT_YET mornings carry no values but keep overlaps", () => {
    const m = workoutDetail.response.mornings[1];
    expect(m).toMatchObject({ status: "NOT_YET", readiness: null, sleepScore: null, hrvBand: null });
    expect(m.overlaps.length).toBeGreaterThan(0);
  });
  it("has at most 300 points, 5 zones, and the current session once", () => {
    expect(workoutDetail.heartRate.points.length).toBeLessThanOrEqual(300);
    expect(workoutDetail.heartRate.timeInZoneSeconds).toHaveLength(5);
    expect(workoutDetail.comparison.sessions.filter((s) => s.current)).toHaveLength(1);
  });
  it("adds workouts to the dashboard", () => {
    expect(dashboardOk.workouts[0]).toMatchObject({ id: 1234567890, typeKey: "basketball" });
  });
});

const keys = (o: object) => Object.keys(o).sort();
const expectKeys = (o: object, wanted: string[]) => expect(keys(o)).toEqual([...wanted].sort());

describe("fixtures carry every field key of the ADR 0007 section 3 examples", () => {
  const SUMMARY = ["id", "name", "typeKey", "startTime", "startTimeLocal", "durationSeconds", "distanceMeters", "averageHeartRate", "maxHeartRate", "aerobicTrainingEffect", "anaerobicTrainingEffect", "trainingEffectLabel", "trainingLoad", "hasHeartRate", "hasRoute"];
  it("list", () => {
    expectKeys(workoutListPage1, ["workouts", "nextBefore", "types"]);
    expectKeys(summary, SUMMARY);
    expectKeys(workoutListPage1.types[0], ["typeKey", "count"]);
  });
  it("detail top level, workout, heartRate, recovery, response", () => {
    expectKeys(workoutDetail, ["workout", "heartRate", "route", "feel", "recovery", "response", "comparison"]); // `feel`: ADR 0031 section 6
    expectKeys(workoutDetail.workout, [...SUMMARY, "endTime", "calories", "bodyBatteryDifference"]);
    expectKeys(workoutDetail.heartRate, ["points", "sampleCount", "zones", "timeInZoneSeconds"]);
    expectKeys(workoutDetail.heartRate.points[0], ["t", "bpm"]);
    expectKeys(workoutDetail.heartRate.zones!, ["sport", "floors"]);
    expectKeys(workoutDetail.recovery, ["garminRecoveryHeartRate", "drop60s", "drop120s"]);
    expectKeys(workoutDetail.response, ["window", "before", "mornings"]);
    expectKeys(workoutDetail.response.before, ["date", "readiness"]);
    expectKeys(workoutDetail.response.before.readiness!, ["status", "score", "band"]);
    expectKeys(workoutDetail.response.window, ["start", "end"]);
  });
  it("mornings and overlaps", () => {
    const MORNING = ["index", "date", "status", "readiness", "sleepScore", "sleepDuration", "hrv", "hrvBand", "restingHeartRate", "bodyBatteryAtWake", "overlaps"];
    expectKeys(morningOk, MORNING);
    expectKeys(morningNotYet, MORNING);
    expectKeys(morningOk.readiness!, ["status", "score", "band"]);
    expectKeys(morningOk.hrvBand!, ["lowUpper", "balancedLow", "balancedUpper"]);
    expectKeys(morningNotYet.overlaps[0], ["id", "typeKey", "name", "startTime", "startTimeLocal"]);
  });
  it("comparison", () => {
    expectKeys(workoutDetail.comparison, ["typeKey", "sessions", "typical"]);
    expectKeys(workoutDetail.comparison.sessions[0], ["id", "startTimeLocal", "current", "durationSeconds", "averageHeartRate", "maxHeartRate", "timeInZoneSeconds", "aerobicTrainingEffect", "anaerobicTrainingEffect", "trainingLoad", "nextMorning"]);
    expectKeys(workoutDetail.comparison.sessions[0].nextMorning!, ["date", "status", "readinessScore", "readinessBand"]);
    expectKeys(workoutDetail.comparison.typical!, ["durationSeconds", "averageHeartRate", "maxHeartRate", "aerobicTrainingEffect", "anaerobicTrainingEffect", "trainingLoad", "nextMorningReadinessScore"]);
  });
  it("dashboard day link", () => {
    expectKeys(dashboardOk.workouts[0], ["id", "typeKey", "name", "startTimeLocal", "durationSeconds"]);
  });
});

describe("sparse detail fixture (nullable contract fields)", () => {
  it("covers typical null, both mornings NOT_YET with null metrics, zones null, timeInZoneSeconds null and before present", () => {
    expect(workoutDetailSparse.comparison.typical).toBeNull();
    for (const m of workoutDetailSparse.response.mornings) {
      expect(m).toMatchObject({ status: "NOT_YET", readiness: null, sleepScore: null, hrv: null, hrvBand: null });
    }
    expect(workoutDetailSparse.heartRate.zones).toBeNull();
    expect(workoutDetailSparse.heartRate.timeInZoneSeconds).toBeNull();
    expect(workoutDetailSparse.response.before.readiness?.score).toBe(71);
  });
  it("reads a sparse detail through getWorkout", async () => {
    vi.stubGlobal("fetch", vi.fn().mockResolvedValue(json(workoutDetailSparse)));
    const d = await getWorkout(1);
    expect(d.comparison.typical).toBeNull();
    expect(d.workout.startTimeLocal).toBeNull();
  });
});

describe("workout fetch helpers", () => {
  it("builds the list query from type, before and limit", async () => {
    const fetchFn = vi.fn().mockImplementation(() => Promise.resolve(json(workoutListPage1)));
    vi.stubGlobal("fetch", fetchFn);
    await getWorkouts();
    await getWorkouts({ type: "running", before: "2026-10-02T06:30:00Z", limit: 30 });
    expect(fetchFn.mock.calls.map((c) => c[0])).toEqual([
      "/api/workouts",
      "/api/workouts?type=running&before=2026-10-02T06%3A30%3A00Z&limit=30",
    ]);
  });
  it("reads a detail and ignores unknown fields", async () => {
    vi.stubGlobal("fetch", vi.fn().mockResolvedValue(json({ ...workoutDetail, extra: 1 })));
    const d = await getWorkout(1234567890);
    expect(d.workout.id).toBe(1234567890);
  });
  it("carries the ProblemDetail code on errors", async () => {
    vi.stubGlobal("fetch", vi.fn().mockResolvedValue(json({ code: WORKOUT_NOT_FOUND }, 404)));
    await expect(getWorkout(1)).rejects.toMatchObject({ status: 404, code: WORKOUT_NOT_FOUND });
    await expect(getWorkout(1)).rejects.toBeInstanceOf(ApiError);
  });
});
