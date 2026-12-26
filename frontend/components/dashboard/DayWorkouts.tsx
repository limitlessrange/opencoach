import Link from "next/link";
import type { DayWorkout } from "@/lib/api";
import { nb } from "@/lib/food";
import { formatDuration } from "@/lib/format";
import { Chevron } from "@/components/ui/Chevron";
import { ListRow } from "@/components/ui/List";
import { formatClock, formatTypeKey, workoutTitle } from "@/lib/workouts";

/** The day's workouts as link rows of "That day" (ADR 0007 section 3, day link). Nothing when there are none. */
export function DayWorkoutRows({ workouts }: { workouts: DayWorkout[] | undefined }) {
  if (!workouts || workouts.length === 0) return null;
  return (
    <>
      {workouts.map((w) => (
        <ListRow key={w.id}>
          <Link href={`/workouts/${w.id}`} className="ui-rowlink dayWorkout">
            <span className="dayWorkoutText">
              <span className="dayWorkoutTitle">{workoutTitle(w)}</span>
              <span className="ui-sub">
                {/* The type only when the title doesn't already say it ("Basketball / Basketball"). */}
                {nb(`${workoutTitle(w) !== formatTypeKey(w.typeKey) ? `${formatTypeKey(w.typeKey)} · ` : ""}${formatClock(w.startTimeLocal)} · ${formatDuration(w.durationSeconds)}`)}
              </span>
            </span>
            <Chevron />
          </Link>
        </ListRow>
      ))}
    </>
  );
}
