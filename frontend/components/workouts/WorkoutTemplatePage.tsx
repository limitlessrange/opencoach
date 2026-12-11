"use client";

import Link from "next/link";
import { useEffect, useState } from "react";
import { onRefresh } from "@/lib/refresh";
import { PageError, PageLoading } from "@/components/home/PageState";
import { useQuiet } from "@/components/week/useQuiet";
import { PageHeader } from "@/components/ui/PageHeader";
import { useKeyedRead } from "@/components/useKeyedRead";
import { ApiError, getWeek, getWorkoutTemplate, patchItemStatus, type PlannedWorkout, type WorkoutStep, type WorkoutTemplate } from "@/lib/api";
import { coachWithText, doseText, scheduleText } from "@/lib/builder";
import { minutesWord } from "@/lib/planWeek";
import { useB } from "./useB";
import "@/components/coach/coach.css";
import "./builder.css";

type Loaded = { ok: true; workout: WorkoutTemplate };

function Step({ step, n }: { step: WorkoutStep; n: number }) {
  const { b, t } = useB();
  const library = step.exerciseId !== null;
  const photos = library ? Array.from({ length: Math.min(step.photos ?? 0, 2) }, (_, i) => `/api/exercises/${encodeURIComponent(step.exerciseId ?? "")}/photos/${i}`) : [];
  const how = library ? (step.instructions ?? []) : [];
  return (
    <li className="wb-step" data-step={n}>
      <div className="wb-stephead">
        <h3>
          {library ? (
            <Link href={`/exercises/${encodeURIComponent(step.exerciseId ?? "")}`}>{step.name}</Link>
          ) : (
            step.name
          )}
        </h3>
        <p className="wb-dose">
          <b>{doseText(b, step)}</b>
          {step.restSeconds > 0 && <span> · {b("workout.rest", { seconds: step.restSeconds })}</span>}
        </p>
        {step.loadsSpot && <p className="wb-spot">{b("workout.loadsSpot", { part: step.loadsSpot })}</p>}
      </div>
      {photos.length > 0 && (
        <div className="wb-photos" data-count={photos.length}>
          {photos.map((src, i) => (
            // eslint-disable-next-line @next/next/no-img-element
            <img key={src} src={src} width={480} height={320} loading="lazy" alt={t.coach.page.photoOf(step.name, i + 1, photos.length)} />
          ))}
        </div>
      )}
      {library && how.length > 0 && (
        <div className="wb-how">
          <h4>{b("workout.how")}</h4>
          <ol>
            {how.map((s, i) => (
              <li key={i}>{s}</li>
            ))}
          </ol>
        </div>
      )}
      {!library && step.how && (
        <div className="wb-how">
          <h4>{b("workout.ownStep")}</h4>
          <p>{step.how}</p>
        </div>
      )}
      <div className="wb-why">
        <h4>{b("workout.why")}</h4>
        <p>{step.why}</p>
      </div>
    </li>
  );
}

/** Gedaan for today's planned workout of this template (ADR 0026 section 4): the existing PATCH status DONE; tapping again undoes it. */
function DoneButton({ item }: { item: PlannedWorkout }) {
  const { b, w } = useB();
  const [status, setStatus] = useState(item.status);
  const [busy, setBusy] = useState(false);
  const [failed, setFailed] = useState(false);
  const done = status === "DONE";
  async function toggle() {
    setBusy(true);
    setFailed(false);
    try {
      const saved = await patchItemStatus(item, done ? "PLANNED" : "DONE");
      setStatus(saved.status);
    } catch {
      setFailed(true);
    } finally {
      setBusy(false);
    }
  }
  return (
    <div className="wh-doneline">
      <button type="button" className="wh-done" aria-pressed={done} disabled={busy} onClick={() => void toggle()}>
        <svg className="wh-check" viewBox="0 0 12 12" aria-hidden="true">
          <path d="M2 6.5 5 9.5 10 3" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round" />
        </svg>
        {b("workout.done")}
      </button>
      {failed && (
        <p className="answerError" role="alert">
          {w("action.notSaved")}
        </p>
      )}
    </div>
  );
}

/** /workouts/template/[id] (ADR 0026 section 4): the person's own workout, step by step. */
export function WorkoutTemplatePage({ id }: { id: number }) {
  const { b, w, t } = useB();
  const back = { href: "/week", label: w("nav.week") };
  const { outcome, retry } = useKeyedRead<Loaded>(`workout-${id}`, () => getWorkoutTemplate(id).then((workout) => ({ ok: true, workout })));
  // ADR 0026 B2: a coach card changed or scheduled this workout: read it again
  useEffect(() => onRefresh("workouts", retry), [retry]);
  const week = useQuiet("workout-week", () => getWeek());

  if (outcome === null) return <PageLoading title={b("workout.title")} back={back} text={t.coach.page.loading} />;
  if (!outcome.ok && outcome.error instanceof ApiError && outcome.error.status === 404) {
    return (
      <>
        <PageHeader title={b("workout.title")} back={back} />
        <main className="ui-main wh-main" data-state="not-found">
          <p className="wh-status">{b("workout.notFound")}</p>
        </main>
      </>
    );
  }
  if (!outcome.ok) return <PageError title={b("workout.title")} back={back} error={outcome.error} onRetry={retry} fallback={t.coach.page.loadError} />;
  const workout = outcome.workout;
  const topic = workout.focus?.topic ?? null;
  const schedule = scheduleText(workout.schedule);
  const today = week.state === "ready" ? (week.data.acceptedToday.find((x) => x.workoutId === workout.id) ?? null) : null;
  return (
    <>
      <PageHeader title={workout.name} sub={[minutesWord(w, workout.minutes), topic ? b("workout.focus", { topic }) : null, schedule || null].filter(Boolean).join(" · ")} back={back} />
      <main className="ui-main wh-main wb-main" data-state="ready">
        {today && <DoneButton key={today.id} item={today} />}
        <ol className="wb-steps">
          {workout.steps.map((s, i) => (
            <Step key={i} step={s} n={i + 1} />
          ))}
        </ol>
        <div className="wh-actions">
          <Link className="ui-btn2" href={coachWithText(b("workout.askCoachText", { name: workout.name }))}>
            {b("workout.askCoach")}
          </Link>
        </div>
      </main>
    </>
  );
}
