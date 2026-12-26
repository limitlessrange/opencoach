// ADR 0024 section 4.5 (B6, design D78): Vandaag by the person's goal. One rule decides the order (the weight direction),
// one function writes the goal line, and two device-local keys remember the last direction seen and the disclosure.
import type { Weight, WeightDirection } from "@/lib/api";
import { directionOf } from "@/lib/food";
import { formatNumber } from "@/lib/format";
import { fill, joinUnit } from "@/lib/planWords";

export const MORE_KEY = "gc-today-more";
export const DIRECTION_KEY = "gc-today-direction";

export interface GoalWords {
  toGo: string;
  reached: string;
}

/** The profile's direction (a profile of an older server: pace > 0 reads as LOSE); null = not chosen. */
export const directionOfProfile = (p: { weightDirection?: WeightDirection | null; weightPaceKgPerWeek: number }): WeightDirection | null => directionOf(p);

/** Goal order = LOSE or GAIN; HOLD, not chosen and unknown keep the day order. */
export const isGoalOrder = (d: WeightDirection | null): boolean => d === "LOSE" || d === "GAIN";

/**
 * D78 section 3: "nog 4,5 kg tot 80,0 kg" / "streefgewicht bereikt", only for LOSE and GAIN with a goal weight and a weigh-in.
 * ADR 0048 R35: the server judges and measures (`goalReached`, then `toGoalKg`, on the two numbers the screen shows);
 * this only shows them. A missing or null key (no goal, no weigh-in, an older server) = no sentence.
 * Never compares with the pace and never judges.
 */
export function goalLine(g: GoalWords, wt: Weight, direction: WeightDirection | null): string | null {
  if (!isGoalOrder(direction) || wt.goalKg == null) return null;
  const { toGoalKg, goalReached } = wt;
  if (toGoalKg == null || goalReached == null) return null;
  if (goalReached) return g.reached;
  return joinUnit(fill(g.toGo, { kg: formatNumber(toGoalKg, 1), goal: formatNumber(wt.goalKg, 1) }));
}

/** localStorage with try/catch: private mode and blocked storage behave as "nothing stored". */
export function readStored(key: string): string | null {
  try {
    return typeof window === "undefined" ? null : window.localStorage.getItem(key);
  } catch {
    return null;
  }
}

export function writeStored(key: string, value: string): void {
  try {
    window.localStorage.setItem(key, value);
  } catch {
    // no storage: the choice lasts for this visit only
  }
}

export const storedDirection = (): WeightDirection | null => {
  const v = readStored(DIRECTION_KEY);
  return v === "LOSE" || v === "GAIN" || v === "HOLD" ? v : null;
};
