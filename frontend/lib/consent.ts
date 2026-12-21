// The coach consent card is composed from the server's `coachSends` and `coachOff` (ADR 0033 section 3.4): the part words
// of section 12.4 joined with ", " and the last one with " en " / " and " (`list.and`). With all twelve parts the text equals
// ADR 0021's `optin.sends` exactly (tests/onboardingWordsParity.test.ts asserts it in both languages).
import type { CoachOff, CoachSend, FunctionsView } from "@/lib/api";
import type { Dict } from "@/lib/i18n";
import { fill } from "@/lib/planWords";

type Words = Dict["onboarding"]["words"];

/** "a", "a en b", "a, b en c". */
export function joinList(items: string[], and: string): string {
  if (items.length <= 1) return items.join("");
  return `${items.slice(0, -1).join(", ")} ${and} ${items[items.length - 1]}`;
}

/** E54: GOALS directly before the last part reads "je doelen, wat je over jezelf schreef" (no second "en" in a row). */
export const sendsText = (o: Words, sends: CoachSend[]): string =>
  joinList(
    sends.map((s, i) => (s === "GOALS" && i === sends.length - 2 ? o["optin.part.GOALS.beforeLast"] : o[`optin.part.${s}`])),
    o["list.and"],
  );

/** E60: a part this client has no word for. */
const hasWord = (o: Words, s: string): boolean => `optin.part.${s}` in o;

const NAME: Record<CoachOff, "fn.week" | "fn.food" | "fn.weight"> = { WEEK: "fn.week", FOOD: "fn.food", WEIGHT: "fn.weight" };

/** `optin.offList` for two or more, `optin.offList.one` for exactly one; null when nothing is off. */
export function offText(o: Words, off: CoachOff[]): string | null {
  if (off.length === 0) return null;
  const list = joinList(off.map((x) => o[NAME[x]]), o["list.and"]);
  return fill(off.length === 1 ? o["optin.offList.one"] : o["optin.offList"], { list });
}

/** What the card says: the sends, the "Staat uit" text (null when nothing is off) and whether the week plan is off. */
export function consentParts(o: Words, view: FunctionsView | null, fallbackSends: string): { sends: string; off: string | null; noPlan: boolean } {
  if (!view) return { sends: fallbackSends, off: null, noPlan: false };
  // E60: never under-disclose: an unknown part means the full ADR 0021 text
  const known = view.coachSends.every((s) => hasWord(o, s));
  return { sends: known ? sendsText(o, view.coachSends) : fallbackSends, off: offText(o, view.coachOff), noPlan: view.coachOff.includes("WEEK") };
}
