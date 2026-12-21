// ADR 0022 F25 / D80: weigh days in the client (words, the value text, the ISO weekday <-> Weekday mapping).
import { WEEKDAYS, type CoachProfile, type Weekday } from "@/lib/api";
import type { FoodWords } from "@/lib/foodWords";
import { daysText } from "@/lib/fixedMeals";
import type { Dict } from "@/lib/i18n";
import { fill, type Vars } from "@/lib/planWords";

export type WeighKey = keyof Dict["weigh"];
export type WeighWords = (key: WeighKey, vars?: Vars) => string;

export const makeV =
  (dict: Dict): WeighWords =>
  (key, vars) =>
    fill(dict.weigh[key], vars);

/** ISO weekday 1 (Monday) to 7 as the contract's `Weekday`. */
export const isoToWeekday = (d: number): Weekday => WEEKDAYS[d - 1];

/** The plan: the ISO weekdays of the profile, [] when none or when an older server sends no field. */
export const weighDaysOf = (p: { weighDays?: number[] } | null | undefined): number[] => p?.weighDays ?? [];

const upperFirst = (s: string): string => s.charAt(0).toUpperCase() + s.slice(1);

/** D80 section 1: "Ma, wo, vr" (the short names as `fixedMeal.line` writes them, capitalised when it opens the value), "Elke dag" for all seven, `profile.weighDays.none` for none. */
export function weighDaysText(v: WeighWords, f: FoodWords, days: readonly number[]): string {
  if (days.length === 0) return v("profile.weighDays.none");
  return upperFirst(daysText(f, days.map(isoToWeekday)));
}

/** True when the server speaks the weigh-days contract (the field is present, possibly empty). */
export const hasWeighDays = (p: Pick<CoachProfile, "weighDays">): boolean => p.weighDays !== undefined;

/** Both lists are sorted and distinct (the contract), so equal means element-wise equal. */
export const sameDays = (a: readonly number[], b: readonly number[]): boolean => a.length === b.length && a.every((d, i) => d === b[i]);

/** Sorted, distinct ISO weekdays after toggling one. */
export const toggleDay = (days: readonly number[], d: number): number[] => (days.includes(d) ? days.filter((x) => x !== d) : [...days, d].sort((a, b) => a - b));
