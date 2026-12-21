import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import type { TargetHistory, TargetHistoryDay } from "@/lib/api";

/** ADR 0022 fixtures (backend contract output). Its today is Wednesday 2026-12-09, 8 weeks, every case. */
export const ADR_BURNED = resolve(__dirname, "../../../docs/adr/0022-fixtures/food-target-history-burned.json");
export const ADR_WAITING = resolve(__dirname, "../../../docs/adr/0022-fixtures/food-target-history-waiting.json");
export const TOOLS_BURNED = resolve(__dirname, "../../../tools/fixtures/burned-eaten/GET_food_target_history.json");

/** ADR 0022 F38: the server-made answer of the pictures of design section 8 (a LOW and a CONFIRMED day in the running week). */
export const ADR_SAID = resolve(__dirname, "../../../docs/adr/0022-fixtures/food-target-history-said.json");
export const TOOLS_SAID = resolve(__dirname, "../../../tools/fixtures/burned-eaten-said/GET_food_target_history.json");
export const saidAnswer = (): TargetHistory => JSON.parse(readFileSync(TOOLS_SAID, "utf8"));

export const burnedAnswer =(): TargetHistory => JSON.parse(readFileSync(TOOLS_BURNED, "utf8"));
export const waitingAnswer = (): TargetHistory => JSON.parse(readFileSync(ADR_WAITING, "utf8"));

/** The answer as the server would give it on an earlier day: days after `last` and weeks that start after it are gone. */
export function endingOn(h: TargetHistory, last: string): TargetHistory {
  return { days: h.days.filter((d) => d.date <= last), weeks: (h.weeks ?? []).filter((w) => w.from <= last) };
}

export function patchDay(h: TargetHistory, date: string, over: Partial<TargetHistoryDay>): TargetHistory {
  return { ...h, days: h.days.map((d) => (d.date === date ? { ...d, ...over } : d)) };
}

/** One day of a hand-made answer. */
export const aDay = (date: string, over: Partial<TargetHistoryDay> = {}): TargetHistoryDay => ({
  date,
  intakeKcal: 2000,
  complete: true,
  weightAvg7Kg: null,
  expenditureKcal: null,
  source: "GARMIN",
  targetKcal: null,
  burnedKcal: 2400,
  burnedRestingKcal: 1700,
  burnedActiveKcal: 700,
  balanceKcal: -400,
  ...over,
});
