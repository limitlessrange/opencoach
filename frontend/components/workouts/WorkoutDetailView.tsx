"use client";

import { useSearchParams } from "next/navigation";
import { ApiError, getWorkout, WORKOUT_NOT_FOUND, type WorkoutDetail } from "@/lib/api";
import { loadError } from "@/lib/errors";
import { nb } from "@/lib/food";
import { DASH, formatCode, formatDuration, formatNumber } from "@/lib/format";
import { formatPace, formatTypeKey, formatWhen, workoutTitle } from "@/lib/workouts";
import { useT } from "@/components/i18n/LangProvider";
import type { Dict } from "@/lib/i18n";
import { RouteLine } from "@/components/route/RouteLine";
import { PageHeader } from "@/components/ui/PageHeader";
import { ComparisonSection } from "./ComparisonSection";
import { EffortSection } from "./EffortSection";
import { FeelBlock } from "./FeelBlock";
import { useKeyedRead } from "@/components/useKeyedRead";
import { MorningsAfter } from "./MorningResponse";
import { MetricMark } from "@/components/v2/Marks";
import "./workout-detail.css";

type Loaded = { ok: true; detail: WorkoutDetail };

function errorView(error: unknown, t: Dict["workouts"]): { notFound: boolean; message: string } {
  const status = error instanceof ApiError ? error.status : null;
  const code = error instanceof ApiError ? error.code : null;
  if (code === WORKOUT_NOT_FOUND) {
    return { notFound: true, message: t.detail.notFound };
  }
  if (status === 400) return { notFound: false, message: t.detail.invalidId };
  return { notFound: false, message: loadError(error, t.detail.loadError) };
}


/** "Tempo. Aerobic effect 4.3, anaerobic 0.8." from what Garmin reported; null when it reported none of it. */
function effectLine(w: WorkoutDetail["workout"], t: Dict["workouts"]): string | null {
  const label = w.trainingEffectLabel ? formatCode(w.trainingEffectLabel) : null;
  const parts =
    w.aerobicTrainingEffect == null && w.anaerobicTrainingEffect == null
      ? []
      : [t.detail.effect(formatNumber(w.aerobicTrainingEffect, 1), formatNumber(w.anaerobicTrainingEffect, 1))];
  const text = [label, ...parts].filter((x) => x).join(". ");
  return text ? `${text}.` : null;
}

/** /workouts/[id]: stats and route first, then the mornings after, the effort and the comparison (ADR 0007 section 5). */
export function WorkoutDetailView({ id }: { id: string }) {
  const { workouts: t, v2 } = useT();
  const back = { href: "/workouts", label: t.pageTitle };
  const { outcome, retry } = useKeyedRead<Loaded>(id, () => getWorkout(id).then((detail) => ({ ok: true, detail })));
  // D79 section 3: `?feel=1` (the link of a notification whose action could not save) starts focus on the feel block.
  const wantFeel = useSearchParams()?.get("feel") === "1";

  if (outcome === null) {
    return (
      <>
        <PageHeader title={t.detailTitle} back={back} />
        <main className="ui-main wd-main" data-state="loading">
          <p className="ui-sub" role="status">
            {t.detail.loading}
          </p>
        </main>
      </>
    );
  }

  if (!outcome.ok) {
    const { notFound, message } = errorView(outcome.error, t);
    return (
      <>
        <PageHeader title={notFound ? t.notFoundTitle : t.detailTitle} back={back} />
        <main className="ui-main wd-main" data-state={notFound ? "not-found" : "error"}>
          <section className="ui-sec">
            <p className="answerError" role="alert">
              {message}
            </p>
            {!notFound && (
              <div className="wd-actions">
                <button type="button" className="ui-btn2" onClick={retry}>
                  {t.retry}
                </button>
              </div>
            )}
          </section>
        </main>
      </>
    );
  }

  const { detail } = outcome;
  const w = detail.workout;
  const year = Number(w.startTime.slice(0, 4));
  const effect = effectLine(w, t);
  const stats: [string, string][] = [
    [w.distanceMeters == null ? DASH : formatNumber(w.distanceMeters / 1000, 1), t.detail.statKm],
    [formatDuration(w.durationSeconds), t.detail.statTime],
    [formatPace(w.distanceMeters, w.durationSeconds), t.detail.statPerKm],
    [formatNumber(w.averageHeartRate), t.detail.statAvgBpm],
    [formatNumber(w.maxHeartRate), t.detail.statMaxBpm],
    [formatNumber(w.trainingLoad, 0), t.detail.statLoad],
  ];
  return (
    <>
      <PageHeader title={workoutTitle(w)} back={back} />
      {/* v2 §3 Training: recap → stats (+ route or "binnen, geen route") → the mornings after → HR + zones → compare.
          From 1100 px: left = summary and mornings, right = effort and comparison. */}
      <main className="ui-main wd-main" data-state="ready">
        <div className="ui-cols">
          <div className="ui-col">
            <FeelBlock
              key={w.id}
              activityId={w.id}
              localDate={(w.startTimeLocal ?? w.startTime).slice(0, 10)}
              initial={detail.feel ?? null}
              focus={wantFeel}
              onSaved={wantFeel ? () => window.history.replaceState(null, "", window.location.pathname) : undefined}
            />
            <section className="ui-sec wd-summary" aria-label={t.detail.summary}>
              <p className="ui-takeaway wd-recap">
                <MetricMark metric="load" />
                <span>{nb(`${formatTypeKey(w.typeKey)} · ${formatWhen(w.startTimeLocal)} · ${formatDuration(w.durationSeconds)}`)}</span>
              </p>
              <div className="ui-panel ui-flush">
                <dl className="wd-stats">
                  {stats.map(([value, label]) => (
                    <div key={label}>
                      <dt>{label}</dt>
                      <dd className="num">{value}</dd>
                    </div>
                  ))}
                </dl>
                {detail.route !== null ? (
                  <div className="wd-route">
                    <RouteLine route={detail.route} distanceMeters={w.distanceMeters} className="ui-route workoutRoute" direction />
                    {detail.route.points.length >= 2 && <p className="ui-sub wd-routecut">{t.route.cut}</p>} {/* only when a route is drawn (RouteLine draws none under two points) */}
                  </div>
                ) : (
                  <p className="ui-sub wd-noroute">{v2.noRouteLine}</p>
                )}
              </div>
              {effect && <p className="ui-sub ui-effect">{effect}</p>}
            </section>
            <MorningsAfter response={detail.response} year={year} />
          </div>
          <div className="ui-col">
            <EffortSection detail={detail} />
            <ComparisonSection comparison={detail.comparison} />
          </div>
        </div>
      </main>
    </>
  );
}
