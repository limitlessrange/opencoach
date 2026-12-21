// The words of ADR 0022 section 10 (lib/i18n/{nl,en}/food.ts, keys exactly as in the ADR table), resolved with the same
// `fill` as the week words: {name} placeholders and [optional parts] that drop out when a placeholder is empty.
import type { Dict } from "@/lib/i18n";
import { fill, type Vars } from "@/lib/planWords";

export type FoodKey = keyof Dict["food"]["words"];
export type FoodWords = (key: FoodKey, vars?: Vars) => string;

export const makeF =
  (dict: Dict): FoodWords =>
  (key, vars) =>
    fill(dict.food.words[key], vars);
