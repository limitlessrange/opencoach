import type { Weight } from "@/lib/api";

/** Half-up tenths with the app's nudge (ADR 0038 F9: floor(x*10 + 0.5 + 1e-9)), so two goals that print the same never differ. */
function tenths(x: number): number {
  return Math.floor(x * 10 + 0.5 + 1e-9);
}

type GoalParts = Pick<Weight, "goalKg" | "goalSource" | "garminGoalKg">;

/**
 * ADR 0040 R2: the app's goal wins and Garmin still holds another one (different tenth). A missing key (older server) counts
 * as no Garmin goal. Narrows `garminGoalKg` to a number for the caller.
 */
export function goalDiffersInGarmin<W extends GoalParts>(weight: W): weight is W & { garminGoalKg: number } {
  const garmin = weight.garminGoalKg;
  if (weight.goalSource !== "PROFILE" || weight.goalKg == null || garmin == null) return false;
  return tenths(weight.goalKg) !== tenths(garmin);
}
