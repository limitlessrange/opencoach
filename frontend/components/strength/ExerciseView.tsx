"use client";

import Link from "next/link";
import { useState } from "react";
import { ApiError, getStrengthExercise, STRENGTH_RANGE_DAYS, UNKNOWN_EXERCISE, type StrengthExercise, type StrengthRangeDays } from "@/lib/api";
import { loadError, plainError, UNREACHABLE } from "@/lib/errors";
import { exerciseLabel } from "@/lib/strength";
import { useT } from "@/components/i18n/LangProvider";
import { PageHeader } from "@/components/ui/PageHeader";
import { RangeControl } from "@/components/ui/RangeControl";
import { useKeyedRead } from "@/components/useKeyedRead";
import { AdviceList } from "./AdviceList";
import { LatestSessions } from "./LatestSessions";
import { PinRow } from "./PinRow";
import { SettingsForm } from "./SettingsForm";
import { StrengthCharts } from "./StrengthCharts";
import "./strength.css";

type Loaded = { ok: true; exercise: StrengthExercise };

/** /workouts/strength/[key]: top weight and volume over the chosen range, the open advice and the settings. */
export function ExerciseView({ exerciseKey }: { exerciseKey: string }) {
  const { strength: t, status } = useT();
  const back = { href: "/workouts/strength", label: t.exercisePage.back };
  const [days, setDays] = useState<StrengthRangeDays>(182);
  // The last answer stays on screen while a new range loads (the page never goes back to loading), and a settings
  // write lands on top of it until the re-read arrives.
  const [last, setLast] = useState<StrengthExercise | null>(null);
  const [written, setWritten] = useState<Pick<StrengthExercise, "settings" | "advice"> | null>(null);
  const { outcome, retry } = useKeyedRead<Loaded>(
    `${exerciseKey}@${days}`,
    () => getStrengthExercise(exerciseKey, days).then((exercise) => ({ ok: true, exercise })),
    ({ exercise }) => {
      setLast(exercise);
      setWritten(null);
    },
  );

  const title = exerciseLabel(t, exerciseKey.split(".")[0] ?? exerciseKey, exerciseKey.includes(".") ? exerciseKey.slice(exerciseKey.indexOf(".") + 1) : null);

  if (outcome !== null && !outcome.ok) {
    const code = outcome.error instanceof ApiError ? outcome.error.code : null;
    if (code === UNKNOWN_EXERCISE) {
      return (
        <>
          <PageHeader title={t.exercisePage.notFoundTitle} back={back} />
          <main className="ui-main kr-main" data-state="not-found">
            <p className="kr-status">{t.exercisePage.notFound}</p>
          </main>
        </>
      );
    }
    const unreachable = plainError(outcome.error, t.exercisePage.loadError) === UNREACHABLE;
    return (
      <>
        <PageHeader title={title} back={back} />
        <main className="ui-main kr-main" data-state="error">
          <section className="ui-sec kr-status">
            <p className="answerError" role="alert">
              {loadError(outcome.error, t.exercisePage.loadError)}
            </p>
            <div className="kr-actions">
              <button type="button" className="ui-btn2" onClick={retry}>
                {t.retry}
              </button>
              {unreachable && (
                <Link className="ui-btn2" href="/settings">
                  {t.changeServer}
                </Link>
              )}
            </div>
          </section>
        </main>
      </>
    );
  }

  const base = outcome?.ok ? outcome.exercise : last;
  if (base === null) {
    return (
      <>
        <PageHeader title={title} back={back} />
        <main className="ui-main kr-main" data-state="loading" aria-busy="true">
          <p className="ui-sr" role="status">
            {t.exercisePage.loading}
          </p>
          <div className="ui-skel kr-skel-a" />
          <div className="ui-skel kr-skel-b" />
        </main>
      </>
    );
  }
  const exercise: StrengthExercise = written ? { ...base, ...written } : base;
  const name = exerciseLabel(t, exercise.category, exercise.exerciseName);
  const latest = exercise.sessions[exercise.sessions.length - 1];
  const loadingRange = outcome === null;
  // Under the title: the Garmin workout this exercise was last done in (the one an advice asks to edit), as in the app.
  const sub = latest ? (latest.workoutName ?? t.exercisePage.noWorkout) : undefined;
  return (
    <>
      <PageHeader title={name} sub={sub} back={back} />
      <main className="ui-main kr-main kr-exercise" data-state="ready" data-days={days}>
        {exercise.advice.length > 0 && (
          <section className="ui-sec" aria-labelledby="kr-ex-advice">
            <div className="ui-sec-h">
              <h2 id="kr-ex-advice">{t.exercisePage.advice}</h2>
            </div>
            <AdviceList advice={exercise.advice} />
          </section>
        )}
        <PinRow exerciseKey={exercise.exerciseKey} pinned={exercise.pinned} />
        {/* D24: the range sits right above the charts it drives (the advice is the page's answer and comes first). */}
        <RangeControl options={STRENGTH_RANGE_DAYS} value={days} onChange={(d) => setDays(d as StrengthRangeDays)} />
        <StrengthCharts exercise={exercise} span={status.detail.rangeSpoken[days]} busy={loadingRange} />
        <LatestSessions sessions={exercise.sessions} />
        <SettingsForm
          exercise={exercise}
          onChanged={(next) => {
            setWritten({ settings: next.settings, advice: next.advice });
            retry();
          }}
        />
      </main>
    </>
  );
}
