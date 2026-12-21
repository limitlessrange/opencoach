// Calendar-date arithmetic on "YYYY-MM-DD" strings. UTC-based, so the viewer's zone and DST never shift a day.

const ISO = /^(\d{4})-(\d{2})-(\d{2})$/;

/** "YYYY-MM-DD" from a year, a 1-based month and a day. */
const ymd = (y: number, mo: number, da: number) =>
  `${String(y).padStart(4, "0")}-${String(mo).padStart(2, "0")}-${String(da).padStart(2, "0")}`;

const toIso = (d: Date) => ymd(d.getUTCFullYear(), d.getUTCMonth() + 1, d.getUTCDate());

/** Earliest date the backend accepts; earlier dates are 400 INVALID_DATE (ADR 0004 R12). */
export const MIN_DATE = "2000-01-01";

export function isIsoDate(s: string): boolean {
  const m = ISO.exec(s);
  if (!m) return false;
  return toIso(new Date(Date.UTC(Number(m[1]), Number(m[2]) - 1, Number(m[3])))) === s;
}

/** addDays("2026-11-19", -1) -> "2026-11-18". Throws on a malformed date. */
export function addDays(date: string, days: number): string {
  const m = ISO.exec(date);
  if (!m) throw new Error(`Not an ISO date: ${date}`);
  return toIso(new Date(Date.UTC(Number(m[1]), Number(m[2]) - 1, Number(m[3]) + days)));
}

/**
 * The browser's local calendar date. Used as "today" until the server's today is known, and on purpose as the
 * reference for the sync line ("Synced 07:31" only when the sync happened on the viewer's day, R3).
 */
export function localToday(now: Date = new Date()): string {
  return ymd(now.getFullYear(), now.getMonth() + 1, now.getDate());
}
