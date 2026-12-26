// ADR 0048 R28: the last GET /api/status the browser was served, kept in memory so a page that only needs to know whether
// that day's verdict is provisional (the spot page) does not ask again. Every read of the status leaves it here (getStatus).
import type { Status } from "@/lib/api";

let last: { date: string; provisional: boolean } | null = null;

export function rememberStatus(s: Pick<Status, "date" | "verdict">): void {
  if (typeof s?.date !== "string" || typeof s.verdict?.provisional !== "boolean") return; // not a status we can read a flag from
  last = { date: s.date, provisional: s.verdict.provisional };
}

/** `provisional` of the last status served for `day`; null = none known for that day. */
export const knownProvisional = (day: string): boolean | null => (last !== null && last.date === day ? last.provisional : null);

/** Sign-out and a change of user: nothing of the previous person's verdict is kept. */
export function forgetLastStatus(): void {
  last = null;
}
