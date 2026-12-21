// The `gc-fn` cookie of ADR 0033 E57: the last known function set, three `1`/`0` characters (week, food, weight), plus a
// fourth `1` ONLY while Energie is on (ADR 0034 section 1.2, so the Energie tab draws on the first paint; the three-character
// value of before is still valid and means Energie off). Pure, so the root layout (a server component) can read it too.
// Nothing else is in it.
export type FnFlags = { week: boolean; food: boolean; weight: boolean; energy: boolean };

export const FN_COOKIE = "gc-fn";

/** `101` is Eten off, `1011` is Eten off with Energie on. Missing or malformed is null (all of the old five tabs, no Energie). */
export function parseFnCookie(value: string | undefined | null): FnFlags | null {
  if (!value || !/^[01]{3}1?$/.test(value)) return null;
  return { week: value[0] === "1", food: value[1] === "1", weight: value[2] === "1", energy: value[3] === "1" };
}

export const fnCookieValue = (f: FnFlags): string => `${f.week ? 1 : 0}${f.food ? 1 : 0}${f.weight ? 1 : 0}${f.energy ? "1" : ""}`;
