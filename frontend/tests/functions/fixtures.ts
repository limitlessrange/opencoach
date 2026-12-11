// ADR 0033 contract fixtures for the function switches (docs/adr/0033-fixtures/, produced by the backend's strict shape tests).
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import type { FunctionsView, NotificationSettings } from "@/lib/api";
import { act } from "@testing-library/react";
import { refreshFunctions } from "@/lib/functions";

const read = <T>(name: string): T => JSON.parse(readFileSync(resolve(__dirname, "../../../docs/adr/0033-fixtures", name), "utf8")) as T;

export const functionsOff = (): FunctionsView => read<FunctionsView>("functions-off.json"); // Weekplan + Eten off, Gewicht on, coach off
export const functionsFound = (): FunctionsView => read<FunctionsView>("functions-found.json"); // Eten off (FOUND 12), Gewicht off (WEIGHT_NONE)
export const functionsEvidence = (): FunctionsView => read<FunctionsView>("functions-connected-evidence.json"); // Gewicht off (WAITING)
export const functionsNoneKnown = (): FunctionsView => read<FunctionsView>("functions-none-known.json");
export const functionsNone = (): FunctionsView => read<FunctionsView>("functions-none.json");
export const functionsPending = (): FunctionsView => read<FunctionsView>("functions-pending.json");
export const notificationsHidden = (): NotificationSettings => read<NotificationSettings>("notifications-hidden.json");
export const notificationsHiddenNone = (): NotificationSettings => read<NotificationSettings>("notifications-hidden-none.json");

const ALL_SENDS: FunctionsView["coachSends"] = ["RECOVERY", "FEEL", "WORKOUTS", "WEIGHT", "SPOTS", "JOURNAL", "GOALS", "FREE_TIME", "RECIPES", "FOOD", "ESTIMATES", "CHAT"];

/** Everything on, CONNECTED, coach on (what `_base` of the fixture server answers). */
export const functionsAllOn = (over: Partial<FunctionsView> = {}): FunctionsView => ({
  garmin: "CONNECTED",
  garminAnswer: "YES",
  fixed: true,
  week: { on: true, why: null },
  food: { on: true, why: null },
  weight: { on: true, why: null },
  energy: { on: false, why: null, consent: "NONE" },
  coach: { on: true },
  onCount: 4,
  onCountAll: 4,
  coachSends: ALL_SENDS,
  coachOff: [],
  ...over,
});

/** `view` with one function switched off the way the server would answer. */
export const withOff = (...off: ("week" | "food" | "weight")[]): FunctionsView => {
  const row = { on: false, why: null };
  const v = functionsAllOn({ onCount: 4 - off.length });
  for (const fn of off) v[fn] = row;
  v.coachOff = (["WEEK", "FOOD", "WEIGHT"] as const).filter((x) => off.includes(x.toLowerCase() as "week"));
  // section 3.3 "Consent 'Gaat mee' loses"
  const loses: Record<"week" | "food" | "weight", FunctionsView["coachSends"]> = { week: ["FREE_TIME"], food: ["RECIPES", "FOOD", "ESTIMATES"], weight: ["WEIGHT"] };
  v.coachSends = ALL_SENDS.filter((p) => !off.some((fn) => loses[fn].includes(p)));
  return v;
};

/** Read /api/functions through the shared store (the shell does this when it mounts), so screens without a shell have it. */
export const loadFunctions = async (): Promise<void> => {
  await act(async () => {
    await refreshFunctions();
  });
};
