"use client";

import { useT } from "@/components/i18n/LangProvider";
import type { StrengthSession } from "@/lib/api";
import { shortDate } from "@/lib/status";
import { formatKg } from "@/lib/strength";

/** How many sessions the list shows, as in the app. */
export const LATEST = 5;

/** "Laatste trainingen": the latest 5, newest first: date · weight × reps per set, the workout name, "doel gehaald" in words. */
export function LatestSessions({ sessions }: { sessions: StrengthSession[] }) {
  const { strength: t } = useT();
  if (sessions.length === 0) return null;
  const rows = sessions.slice(-LATEST).reverse();
  return (
    <section className="ui-sec" aria-labelledby="kr-latest-h">
      <div className="ui-sec-h">
        <h2 id="kr-latest-h">{t.exercisePage.sessionsHeading}</h2>
      </div>
      {/* K17: one line says what "geschat max" is, only when a row below shows one */}
      {rows.some((s) => s.e1rmKg != null) && <p className="ui-sub kr-e1rm-explain">{t.e1rm.explain}</p>}
      <ul className="kr-latest">
        {rows.map((s) => (
          <li key={s.activityId}>
            <span>
              {t.exercisePage.sessionRow(shortDate(s.date), s.topKg === null ? null : formatKg(s.topKg), s.repsPerSet)}
              {s.e1rmKg != null && ` · ${t.e1rm.value(formatKg(s.e1rmKg))}`}
            </span>
            {s.workoutName && <small>{s.workoutName}</small>}
            {s.targetReached && <small>{t.exercisePage.reachedMark}</small>}
          </li>
        ))}
      </ul>
    </section>
  );
}
