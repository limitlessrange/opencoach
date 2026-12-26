import Link from "next/link";
import type { MorningResponse as Morning, WorkoutDetail } from "@/lib/api";
import { DASH, formatDayHeadingShort, hrvBandNote } from "@/lib/format";
import { keepRanges } from "@/lib/rangeText";
import "./workout-detail.css";
import { overlapSentence } from "@/lib/workouts";
import { useT } from "@/components/i18n/LangProvider";
import { T } from "@/lib/i18n";
import { MetricRow } from "@/components/dashboard/Metric";
import { Disclosure } from "@/components/ui/Disclosure";
import { List } from "@/components/ui/List";
import { Section } from "@/components/ui/Section";

/** The readiness band as words (the day page's wording, in the active language). */
const bandLabel = (band: string) => T().workouts.after.bands[band] ?? band;

/** "Before the session: readiness 71, Moderate"; null when there was no scored readiness to start from (W8). */
function beforeSentence(before: WorkoutDetail["response"]["before"] | undefined): string | null {
  // Defensive: readiness is null only if the date is after today, but a missing or unscored one must never render a half sentence.
  const r = before?.readiness;
  if (r == null || r.status !== "OK" || r.score == null) return null;
  return T().workouts.after.before(r.score, r.band ? bandLabel(r.band) : null);
}

/** The overlap notes of a morning: other sessions in its window qualify every number, so they come before the metrics. */
export function OverlapNotes({ overlaps }: { overlaps: Morning["overlaps"] }) {
  if (overlaps.length === 0) return null;
  return (
    <ul className="overlapNotes">
      {overlaps.map((o) => (
        <li key={o.id}>
          <Link href={`/workouts/${o.id}`}>{overlapSentence(o)}</Link>
        </li>
      ))}
    </ul>
  );
}

const morningLabel = (index: number) => (index === 2 ? T().workouts.after.morning2 : T().workouts.after.morning1);

/** One row of the answer: what the morning's readiness was (or why there is none yet). */
function MorningRow({ morning, year }: { morning: Morning; year: number }) {
  const { workouts: t } = useT();
  const label = morningLabel(morning.index);
  const dateText = formatDayHeadingShort(morning.date, year);
  const readiness = morning.readiness;
  const bandKey = readiness?.status === "OK" && readiness.score != null ? readiness.band : null;
  return (
    <li className="wd-morning" data-state={morning.status === "NOT_YET" ? "not-yet" : bandKey ? "ok" : "insufficient"} data-band={bandKey ?? undefined}>
      <span>
        {label} <span className="ui-sub">{dateText}</span>
      </span>
      {morning.status === "NOT_YET" ? (
        <span className="ui-sub">{t.after.appearsAfterSync}</span>
      ) : bandKey ? (
        <span className="ui-val wd-read">
          <b data-testid={`morning-${morning.index}-score`}>{readiness?.score}</b>
          <span className="wd-band">{bandLabel(bandKey)}</span>
        </span>
      ) : (
        <span className="ui-sub">{t.after.noCall}</span>
      )}
      <OverlapNotes overlaps={morning.overlaps} />
    </li>
  );
}

/** The five recovery metrics of one morning as the day page's rows, so the verdict wording and margins are shared. */
function MorningMetrics({ morning, year }: { morning: Morning; year: number }) {
  const { workouts: t } = useT();
  const band = morning.hrvBand;
  const has = morning.sleepScore || morning.sleepDuration || morning.hrv || morning.restingHeartRate || morning.bodyBatteryAtWake;
  const label = t.after.numbers(morningLabel(morning.index), formatDayHeadingShort(morning.date, year));
  return (
    <Disclosure summary={label} className="wd-numbers">
      {has ? (
        <List>
          {morning.sleepScore && <MetricRow label={t.after.sleepScore} metric={morning.sleepScore} higherIsBetter recoveryKey="sleepScore" />}
          {morning.sleepDuration && <MetricRow label={t.after.sleepDuration} metric={morning.sleepDuration} higherIsBetter recoveryKey="sleepDuration" />}
          {morning.hrv && (
            <MetricRow
              label={t.after.hrv}
              metric={morning.hrv}
              higherIsBetter
              recoveryKey="hrv"
              band={{ low: band?.balancedLow ?? null, high: band?.balancedUpper ?? null }}
            >
              <p className="metricNote">{keepRanges(hrvBandNote(band))}</p>
            </MetricRow>
          )}
          {morning.restingHeartRate && (
            <MetricRow label={t.after.restingHr} metric={morning.restingHeartRate} higherIsBetter={false} recoveryKey="restingHr" />
          )}
          {morning.bodyBatteryAtWake && (
            <MetricRow label={t.after.bodyBatteryAtWake} metric={morning.bodyBatteryAtWake} higherIsBetter recoveryKey="bodyBatteryAtWake" />
          )}
        </List>
      ) : (
        <p className="ui-sub">{DASH} {t.after.noRecovery}</p>
      )}
    </Disclosure>
  );
}

/**
 * "The mornings after" (ADR 0007 section 5): the starting point and the two mornings as three ruled rows (readiness
 * first); the five recovery metrics of each morning one tap deeper. Both NOT_YET is one quiet line.
 */
export function MorningsAfter({ response, year }: { response: WorkoutDetail["response"]; year: number }) {
  const { workouts: t } = useT();
  const mornings = response.mornings;
  const bothNotYet = mornings.length > 0 && mornings.every((m) => m.status === "NOT_YET");
  const before = response.before?.readiness;
  const beforeScored = before != null && before.status === "OK" && before.score != null;
  return (
    <Section title={t.after.title} className="ui-s7 wd-after">
      <p className="ui-sub">{t.after.intro}</p>
      {/* The "Before the session" row is the approved look's starting point; the old page showed it only when both mornings were NOT_YET. */}
      {bothNotYet ? (
        <>
          <p className="morningQuiet">{t.after.notYet(formatDayHeadingShort(mornings[0].date, year))}</p>
          {beforeSentence(response.before) && <p className="ui-sub">{beforeSentence(response.before)}</p>}
          <OverlapNotes overlaps={mornings.flatMap((m) => m.overlaps)} />
        </>
      ) : (
        <>
          {(beforeScored || mornings.length > 0) && (
          <List>
            {beforeScored && (
              <li className="wd-morning">
                <span>{t.after.beforeRow}</span>
                <span className="ui-val wd-read">
                  <b>{before.score}</b>
                  <span className="wd-band">{before.band ? bandLabel(before.band) : ""}</span>
                </span>
              </li>
            )}
            {mornings.map((m) => (
              <MorningRow key={m.index} morning={m} year={year} />
            ))}
          </List>
          )}
          {mornings
            .filter((m) => m.status !== "NOT_YET")
            .map((m) => (
              <MorningMetrics key={m.index} morning={m} year={year} />
            ))}
        </>
      )}
    </Section>
  );
}
