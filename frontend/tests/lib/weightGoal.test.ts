import { describe, expect, it } from "vitest";
import { goalDiffersInGarmin } from "@/lib/weightGoal";

const g = (goalKg: number | null, garminGoalKg: number | null, goalSource: "GARMIN" | "PROFILE" | null = "PROFILE") => ({ goalKg, goalSource, garminGoalKg });

describe("goalDiffersInGarmin (ADR 0040 R2)", () => {
  it.each([
    ["80.0 against 93.0 differs", g(80, 93), true],
    ["80.04 against 80.0 does not differ (both 800 tenths)", g(80.04, 80), false],
    ["80.05 against 80.1 does not differ (both 801 tenths)", g(80.05, 80.1), false],
    ["80.05 against 80.0 differs (801 against 800 tenths)", g(80.05, 80), true],
    ["a Garmin goal source never differs", g(93, 80, "GARMIN"), false],
    ["a null Garmin goal does not differ", g(80, null), false],
    ["no goal at all does not differ", g(null, 93, null), false],
  ])("%s", (_name, weight, expected) => {
    expect(goalDiffersInGarmin(weight)).toBe(expected);
  });

  it("a missing key (older server) does not differ", () => {
    expect(goalDiffersInGarmin({ goalKg: 80, goalSource: "PROFILE" })).toBe(false);
  });
});
