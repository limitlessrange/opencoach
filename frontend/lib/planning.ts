// ADR 0051 (help with planning), step 1: the small pure rules the setup question, the card on Vandaag and the switch share.
import type { FunctionsView, PlanningView } from "@/lib/api";
import { addDays, isIsoDate } from "@/lib/dates";

/** 0 = Sunday ... 6 = Saturday, of a calendar date (no zone involved). */
export function weekdayOf(date: string): number {
  const [y, m, d] = date.split("-").map(Number);
  return new Date(Date.UTC(y, m - 1, d)).getUTCDay();
}

/** H8: the Friday of the weekend `today` is in (Friday, Saturday or Sunday), else null. */
export function weekendFriday(today: string): string | null {
  const dow = weekdayOf(today);
  if (dow === 5) return today;
  if (dow === 6) return addDays(today, -1);
  if (dow === 0) return addDays(today, -2);
  return null;
}

export type NextOn = "sunday" | "tonight" | "next";

/**
 * H12 / look M5: which words name the first proposal. `nextOn` is today = tonight; today is Sunday and `nextOn` is not today
 * (after 18:00) = next Sunday; else Sunday.
 */
export function nextWords(nextOn: string, today: string): NextOn {
  if (nextOn === today) return "tonight";
  return weekdayOf(today) === 0 ? "next" : "sunday";
}

/** The no-break space the clients set themselves (ADR 0051 section 9: "rond 18:00" never breaks apart). */
export const NBSP = String.fromCharCode(0xa0);

/** "rond 18:00" / "around 18:00" stay on one line; the day before it may stand on the line above. */
export const glueTime = (text: string): string => text.replace(/(rond|around) (\d{1,2}:\d{2})/g, `$1${NBSP}$2`);

/** H3 / H5: help is on = the stored yes and Weekplan on. An older server (no `planning`) is never on. */
export const helpIsOn = (view: FunctionsView | null): boolean => !!view?.planning?.on && view.week.on;

/** The part of the view the questions and the row read, or null when there is none to show (older server, Weekplan off). */
export const planningOf = (view: FunctionsView | null): PlanningView | null => (view && view.planning && view.week.on ? view.planning : null);

// H9: the Friday of the weekend in which the question was on a screen, kept on the device BEFORE it is sent
const ASKED_KEY = "gc-planning-asked";

export function keptFriday(): string | null {
  try {
    const v = window.localStorage.getItem(ASKED_KEY);
    return v !== null && isIsoDate(v) ? v : null;
  } catch {
    return null;
  }
}

export function keepFriday(friday: string): void {
  try {
    window.localStorage.setItem(ASKED_KEY, friday);
  } catch {
    // no storage: the server's own report is what is left
  }
}

/** Cleared with the account's other local data (sign-out, change of user). */
export function forgetKeptFriday(): void {
  try {
    window.localStorage.removeItem(ASKED_KEY);
  } catch {
    // ignore
  }
}
