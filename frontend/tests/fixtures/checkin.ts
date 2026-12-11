// Fixtures for the check-in contract (ADR 0009 section 7: energy only).
import type { CheckIn, CheckInToday } from "@/lib/api";

export const checkinDone: CheckIn = { date: "2026-11-20", energy: 4, updatedAt: "2026-11-20T06:41:00Z" };

/** Lowest energy. */
export const checkinLow: CheckIn = { ...checkinDone, energy: 1 };

export const checkinTodayDone: CheckInToday = { date: "2026-11-20", checkin: checkinDone };
export const checkinTodayNull: CheckInToday = { date: "2026-11-20", checkin: null };
