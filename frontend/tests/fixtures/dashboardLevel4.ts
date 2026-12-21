// Dashboard variants for the Level 4 additive fields (ADR 0008 section 4). Dates: 2026-11-06 .. 2026-11-19.
import type { DashboardDay, TodayEntry } from "@/lib/api";
import { checkinDone, checkinLow } from "./checkin";
import { dashboardOk, youVsGarmin14 } from "./dashboard";
import { cardBackToBack, cardRecoveryMorning2, cardTypeClear } from "./insights";

/** Past date: insights null, check-in null, all strip days empty. (dashboardOk is already this.) */
export const dashboardPast: DashboardDay = { ...dashboardOk, insights: null, checkin: null, youVsGarmin: youVsGarmin14() };

/** Today: no CLEAR card yet -> []. */
export const dashboardInsightsEmpty: DashboardDay = { ...dashboardOk, insights: [] };

/** Rating-only, answer-only and both, in catalogue order. */
export const bodyEntries: TodayEntry[] = [
  { part: "upper-trapezius-left", kind: "STIFF", severity: "MILD", answer: null, ratingTagActivityId: null, answerTagActivityId: null, updatedAt: "2026-11-19T20:10:00Z" },
  { part: "lower-back", kind: null, severity: null, answer: "BETTER", ratingTagActivityId: null, answerTagActivityId: null, updatedAt: "2026-11-19T20:11:00Z" },
  { part: "knee-right", kind: "PAIN", severity: "MODERATE", answer: "SAME", ratingTagActivityId: 1234567890, answerTagActivityId: null, updatedAt: "2026-11-19T20:12:00Z" },
];

/** Today: top 3 cards, check-in done, body entries, strip with every agreement value and every missing combination. */
export const dashboardLevel4Full: DashboardDay = {
  ...dashboardOk,
  insights: [cardTypeClear, cardRecoveryMorning2, cardBackToBack],
  checkin: { ...checkinDone, date: "2026-11-19" },
  body: bodyEntries,
  youVsGarmin: youVsGarmin14([
    // no check-in, readiness present: agreement null
    { readinessScore: 70, readinessBand: "READY" },
    // check-in, readiness INSUFFICIENT_DATA: agreement null
    { energy: 3 },
    // no check-in and no readiness (index 0 default fields)
    {},
    { energy: 4, readinessScore: 78, readinessBand: "READY", agreement: "SAME" },
    { energy: 5, readinessScore: 45, readinessBand: "MODERATE", agreement: "YOU_HIGHER" },
    { energy: 2, readinessScore: 62, readinessBand: "MODERATE", agreement: "YOU_LOWER" },
    { energy: 3, readinessScore: 30, readinessBand: "TAKE_IT_EASY", agreement: "YOU_HIGHER" },
    { energy: 1, readinessScore: 80, readinessBand: "READY", agreement: "YOU_LOWER" },
    { energy: 3, readinessScore: 55, readinessBand: "MODERATE", agreement: "SAME" },
    { energy: 2, readinessScore: 25, readinessBand: "TAKE_IT_EASY", agreement: "SAME" },
    { energy: 4, readinessScore: 72, readinessBand: "READY", agreement: "SAME" },
    {},
    {},
    { energy: 4, readinessScore: 58, readinessBand: "MODERATE", agreement: "YOU_HIGHER" },
  ]),
};

/** Past date with a stored check-in (lowest energy). */
export const dashboardPastCheckin: DashboardDay = {
  ...dashboardPast,
  checkin: { ...checkinLow, date: "2026-11-19" },
};
