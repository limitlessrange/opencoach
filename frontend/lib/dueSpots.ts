// N6 (notifications.md section 3.1, D82): which open spots are due for a follow-up question, and for which workouts the
// workout page shows them. Pure; the rule is the backend's `followUpDue`, applied to the status Vandaag already reads.
import { addDays } from "@/lib/dates";
import { isDue } from "@/lib/spotAsk";
import type { Spot, Status } from "@/lib/api";

/** Rule 1: not answered today and started before the status date (the sync zone's today). Served order is kept (S13). */
export function dueSpots(status: Pick<Status, "date" | "recovery">, workoutDate: string): Spot[] {
  // Rule 2: only a workout of today or yesterday in the sync zone (the T1 window)
  if (workoutDate !== status.date && workoutDate !== addDays(status.date, -1)) return [];
  return status.recovery.spots.filter((s) => isDue(s, status.date));
}
