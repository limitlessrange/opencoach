"use client";

import Link from "next/link";
import { useT, useLang } from "@/components/i18n/LangProvider";
import { PageHeader } from "@/components/ui/PageHeader";
import { useKeyedRead } from "@/components/useKeyedRead";
import { ApiError, getExercise, getPartSuggestions, UNKNOWN_EXERCISE, type Exercise } from "@/lib/api";
import { partLabel } from "@/lib/bodyParts";
import { equipmentWord, garminName, muscleLine, roleWord, spotHref } from "@/lib/coach";
import { loadError, plainError, UNREACHABLE } from "@/lib/errors";
import { DoneToggle } from "./DoneToggle";
import { useExerciseDone } from "./useExerciseDone";
import "./coach.css";

type Loaded = { ok: true; exercise: Exercise };
type Known = { ok: true; doneToday: boolean };

/**
 * /exercises/[id]?part=<ADR 0009 id> (ADR 0016 section 7): both photos, the steps in the UI language, muscles in the
 * body map's words, equipment (hidden when the library does not state it), "In Garmin" when there is a match. Gedaan,
 * right under the photos so it is in the first screen, is for the part the page was opened from; without `part` there
 * is no Gedaan. One toggle, tap = saved (useExerciseDone).
 */
export function ExerciseDetail({ id, part }: { id: string; part: string | null }) {
  const { coach: t } = useT();
  const { lang } = useLang();
  const back = part ? { href: spotHref(part), label: partLabel(part) } : { href: "/", label: t.page.back };
  const { outcome, retry } = useKeyedRead<Loaded>(id, () => getExercise(id).then((exercise) => ({ ok: true, exercise })));
  // Whether it is already done today for this part (only the part's suggestions know); unknown reads as not done.
  const known = useKeyedRead<Known>(`${id}@${part ?? ""}`, async () => {
    const data = part ? await getPartSuggestions(part).catch(() => null) : null;
    return { ok: true, doneToday: data?.spot?.exercises.some((e) => e.id === id && e.doneToday) ?? false };
  });
  const { marks, set, retry: retryDone } = useExerciseDone(part ?? "");

  if (outcome === null) {
    return (
      <>
        <PageHeader title={t.page.title} back={back} />
        <main className="ui-main wh-main" data-state="loading" aria-busy="true">
          <p className="ui-sr" role="status">
            {t.page.loading}
          </p>
          <div className="ui-skel wh-skel-photos" />
          <div className="ui-skel wh-skel" />
        </main>
      </>
    );
  }
  if (!outcome.ok) {
    if (outcome.error instanceof ApiError && outcome.error.code === UNKNOWN_EXERCISE) {
      return (
        <>
          <PageHeader title={t.page.notFoundTitle} back={back} />
          <main className="ui-main wh-main" data-state="not-found">
            <p className="wh-status">{t.page.notFound}</p>
          </main>
        </>
      );
    }
    const unreachable = plainError(outcome.error, t.page.loadError) === UNREACHABLE;
    return (
      <>
        <PageHeader title={t.page.title} back={back} />
        <main className="ui-main wh-main" data-state="error">
          <section className="wh-status">
            <p className="answerError" role="alert">
              {loadError(outcome.error, t.page.loadError)}
            </p>
            <div className="wh-actions">
              <button type="button" className="ui-btn2" onClick={retry}>
                {t.page.retry}
              </button>
              {unreachable && (
                <Link className="ui-btn2" href="/settings">
                  {t.page.changeServer}
                </Link>
              )}
            </div>
          </section>
        </main>
      </>
    );
  }
  const e = outcome.exercise;
  const steps = lang === "nl" ? e.instructions.nl : e.instructions.en;
  const server = known.outcome?.ok === true && known.outcome.doneToday;
  const equipment = equipmentWord(t, e.equipment);
  return (
    <>
      <PageHeader title={e.name} sub={roleWord(t, e.role)} back={back} />
      <main className="ui-main wh-main" data-state="ready">
        {e.photos.length > 0 && (
          <div className="wh-photos" data-count={Math.min(e.photos.length, 2)}>
            {e.photos.map((src, i) => (
              // eslint-disable-next-line @next/next/no-img-element
              <img key={src} src={src} width={480} height={320} loading="lazy" alt={t.page.photoOf(e.name, i + 1, e.photos.length)} />
            ))}
          </div>
        )}
        {part && (
          <div className="wh-doneline">
            <DoneToggle name={e.name} mark={marks[e.id]} server={server} onSet={(want) => void set(e.id, want)} onRetry={() => retryDone(e.id)} />
          </div>
        )}
        {steps.length > 0 && (
          <section className="ui-sec" aria-labelledby="wh-steps-h">
            <div className="ui-sec-h">
              <h2 id="wh-steps-h">{t.page.steps}</h2>
            </div>
            <ol className="wh-steps">
              {steps.map((s, i) => (
                <li key={i}>{s}</li>
              ))}
            </ol>
          </section>
        )}
        <dl className="wh-facts">
          <div>
            <dt>{t.page.muscles}</dt>
            <dd>{muscleLine(t, e.primaryMuscles, e.secondaryMuscles)}</dd>
          </div>
          {equipment && (
            <div>
              <dt>{t.page.equipment}</dt>
              <dd>{equipment}</dd>
            </div>
          )}
          {e.garmin && (
            <div>
              <dt>{t.page.garmin}</dt>
              <dd>{garminName(e.garmin)}</dd>
            </div>
          )}
        </dl>
      </main>
    </>
  );
}
