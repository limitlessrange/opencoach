import type { ReactNode } from "react";
import type { ActivitySummary, DaySummary, StreamStatus } from "@/lib/api";
import {
  formatDateTime,
  formatCoverage,
  DASH,
  formatDuration,
  formatHoursMinutes,
  formatNumber,
  formatText,
} from "@/lib/format";
import { useT } from "@/components/i18n/LangProvider";
import { codeLabel, formatTypeKey } from "@/lib/workouts";
import { Note } from "./Note";

/** Remote data as the page sees it: loading, failed, or loaded. */
export type Remote<T> =
  | { state: "loading" }
  | { state: "error"; message: string }
  | { state: "ready"; data: T };

function Section<T extends unknown[]>({
  title,
  remote,
  emptyText,
  children,
}: {
  title: string;
  remote: Remote<T>;
  emptyText: string;
  children: (data: T) => ReactNode;
}) {
  const { settings: t } = useT();
  let body: ReactNode;
  if (remote.state === "loading") body = <p className="settingsEmpty">{t.loading}</p>;
  else if (remote.state === "error") {
    body = (
      <Note kind="error" role="alert">
        {remote.message}
      </Note>
    );
  } else if (remote.data.length === 0) body = <p className="settingsEmpty">{emptyText}</p>;
  else body = <div className="tableWrap settingsTableWrap">{children(remote.data)}</div>;

  return (
    <div className="settingsBlock">
      <h3>{title}</h3>
      {body}
    </div>
  );
}

export function StreamsTable({ remote }: { remote: Remote<StreamStatus[]> }) {
  const { settings: t } = useT();
  return (
    <Section title={t.tables.streams} remote={remote} emptyText={t.tables.streamsEmpty}>
      {(rows) => (
        <table className="settingsTable">
          <thead>
            <tr>
              <th>{t.tables.colStream}</th>
              <th>{t.tables.colCoverage}</th>
              <th>{t.tables.colBackfill}</th>
              <th>{t.tables.colLastSuccess}</th>
              <th>{t.tables.colLastError}</th>
            </tr>
          </thead>
          <tbody>
            {rows.map((s) => (
              <tr key={s.stream}>
                <td>{codeLabel(t.codes.stream, s.stream)}</td>
                <td>{formatCoverage(s.oldestSyncedDate, s.newestSyncedDate)}</td>
                <td>{s.backfillComplete ? t.tables.done : t.tables.inProgress}</td>
                <td>{formatDateTime(s.lastSuccessAt)}</td>
                <td className={s.lastError ? "settingsErrorText" : undefined}>{formatText(s.lastError)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
    </Section>
  );
}

export function DaysTable({ remote }: { remote: Remote<DaySummary[]> }) {
  const { settings: t } = useT();
  return (
    <Section title={t.tables.days} remote={remote} emptyText={t.tables.daysEmpty}>
      {(rows) => (
        <table className="settingsTable">
          <thead>
            <tr>
              <th>{t.tables.colDate}</th>
              <th className="settingsNum">{t.tables.colSleepScore}</th>
              <th className="settingsNum">{t.tables.colSleep}</th>
              <th className="settingsNum">{t.tables.colHrv}</th>
              <th>{t.tables.colHrvStatus}</th>
              <th className="settingsNum">{t.tables.colRestingHr}</th>
              <th className="settingsNum">{t.tables.colBatteryMax}</th>
              <th className="settingsNum">{t.tables.colBatteryMin}</th>
              <th className="settingsNum">{t.tables.colStress}</th>
              <th className="settingsNum">{t.tables.colSteps}</th>
            </tr>
          </thead>
          <tbody>
            {rows.map((d) => (
              <tr key={d.date}>
                <td>{d.date}</td>
                <td className="settingsNum">{formatNumber(d.sleepScore)}</td>
                <td className="settingsNum">{formatHoursMinutes(d.sleepSeconds)}</td>
                <td className="settingsNum">{formatNumber(d.hrvLastNightAvg)}</td>
                <td>{codeLabel(t.codes.hrvStatus, d.hrvStatus)}</td>
                <td className="settingsNum">{formatNumber(d.restingHeartRate)}</td>
                <td className="settingsNum">{formatNumber(d.bodyBatteryMax)}</td>
                <td className="settingsNum">{formatNumber(d.bodyBatteryMin)}</td>
                <td className="settingsNum">{formatNumber(d.stressAvg)}</td>
                <td className="settingsNum">{formatNumber(d.steps)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
    </Section>
  );
}

export function ActivitiesTable({ remote }: { remote: Remote<ActivitySummary[]> }) {
  const { settings: t } = useT();
  return (
    <Section title={t.tables.activities} remote={remote} emptyText={t.tables.activitiesEmpty}>
      {(rows) => (
        <table className="settingsTable">
          <thead>
            <tr>
              <th>{t.tables.colStart}</th>
              <th>{t.tables.colName}</th>
              <th>{t.tables.colType}</th>
              <th className="settingsNum">{t.tables.colDuration}</th>
              <th className="settingsNum">{t.tables.colAvgHr}</th>
              <th className="settingsNum">{t.tables.colMaxHr}</th>
              <th className="settingsNum">{t.tables.colLoad}</th>
              <th>{t.tables.colFile}</th>
              <th className="settingsNum">{t.tables.colSamples}</th>
            </tr>
          </thead>
          <tbody>
            {rows.map((a) => (
              <tr key={a.activityId}>
                <td>{formatDateTime(a.startTimeLocal)}</td>
                <td>{formatText(a.name)}</td>
                <td>{a.typeKey ? formatTypeKey(a.typeKey) : DASH}</td>
                <td className="settingsNum">{formatDuration(a.durationSeconds)}</td>
                <td className="settingsNum">{formatNumber(a.averageHeartRate)}</td>
                <td className="settingsNum">{formatNumber(a.maxHeartRate)}</td>
                <td className="settingsNum">{formatNumber(a.trainingLoad)}</td>
                <td>{codeLabel(t.codes.fileStatus, a.fileStatus)}</td>
                <td className="settingsNum">{formatNumber(a.heartRateSampleCount)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
    </Section>
  );
}
