import type { ComparisonSession, WorkoutDetail } from "@/lib/api";
import { DASH, formatNumber } from "@/lib/format";
import { formatTypeKey, formatWhen } from "@/lib/workouts";
import { Disclosure } from "@/components/ui/Disclosure";
import { Section } from "@/components/ui/Section";
import { useT } from "@/components/i18n/LangProvider";
import "./workout-detail.css";
import { TrendSpark } from "./TrendSpark";

interface Row {
  key: string;
  label: string;
  minSpan: number;
  pick: (s: ComparisonSession) => number | null;
  typical: number | null;
  digits: number;
  unit: string;
}

const anyTypical = (t: WorkoutDetail["comparison"]["typical"]) =>
  t != null && (t.averageHeartRate != null || t.aerobicTrainingEffect != null || t.nextMorningReadinessScore != null);

const SHOWN = 4;
const readinessOf = (x: ComparisonSession) => x.nextMorning?.readinessScore ?? null;

function SessionTable({ rows, typical }: { rows: ComparisonSession[]; typical: WorkoutDetail["comparison"]["typical"] }) {
  const { workouts: t } = useT();
  return (
    <table className="ui-table wd-table">
      <caption className="ui-sr">{t.compare.caption(rows.some((x) => x.current))}</caption>
      <thead>
        <tr>
          <th scope="col">{t.compare.colSession}</th>
          <th scope="col">{t.compare.colAvgBpm}</th>
          <th scope="col">{t.compare.colEffect}</th>
          <th scope="col">{t.compare.colNext}</th>
        </tr>
      </thead>
      <tbody>
        {rows.map((x) => (
          <tr key={x.id} data-current={x.current ? "true" : undefined}>
            <th scope="row">{x.current ? t.compare.thisOne : formatWhen(x.startTimeLocal).split(",")[0]}</th>
            <td>{formatNumber(x.averageHeartRate)}</td>
            <td>{formatNumber(x.aerobicTrainingEffect, 1)}</td>
            <td>{readinessOf(x) == null ? DASH : formatNumber(readinessOf(x))}</td>
          </tr>
        ))}
        {typical != null && (
          <tr className="wd-typical">
            <th scope="row">{t.compare.typical}</th>
            <td>{typical.averageHeartRate == null ? DASH : formatNumber(typical.averageHeartRate, 1)}</td>
            <td>{typical.aerobicTrainingEffect == null ? DASH : formatNumber(typical.aerobicTrainingEffect, 1)}</td>
            <td>{typical.nextMorningReadinessScore == null ? DASH : formatNumber(typical.nextMorningReadinessScore, 1)}</td>
          </tr>
        )}
      </tbody>
    </table>
  );
}

/** The sessions of the same type as small trend rows, "typical" values, and the current session highlighted. */
export function ComparisonSection({ comparison }: { comparison: WorkoutDetail["comparison"] }) {
  const { workouts: t } = useT();
  const { sessions, typical } = comparison;
  const currentIndex = sessions.findIndex((s) => s.current);
  const current = currentIndex >= 0 ? sessions[currentIndex] : null;
  const typeName = comparison.typeKey == null ? null : formatTypeKey(comparison.typeKey).toLowerCase();
  const title = typeName ? t.compare.titleOfType(typeName) : t.compare.titleGeneric;
  const hasTypical = anyTypical(typical);

  const rows: Row[] = [
    { key: "avgHr", label: t.compare.rowAvgHr, minSpan: 6, pick: (s) => s.averageHeartRate, typical: typical?.averageHeartRate ?? null, digits: 0, unit: " bpm" },
    { key: "te", label: t.compare.rowEffect, minSpan: 1, pick: (s) => s.aerobicTrainingEffect, typical: typical?.aerobicTrainingEffect ?? null, digits: 1, unit: "" },
    { key: "readiness", label: t.compare.rowReadiness, minSpan: 10, pick: (s) => s.nextMorning?.readinessScore ?? null, typical: typical?.nextMorningReadinessScore ?? null, digits: 0, unit: "" },
  ];

  const shown = [...sessions].sort((a, b) => Number(b.current) - Number(a.current) || (b.startTimeLocal ?? "").localeCompare(a.startTimeLocal ?? ""));

  return (
    <Section title={title} className="ui-s5 wd-compare">
      {typeName === null ? (
        <p className="ui-sub" data-state="no-type">
          {t.compare.noType}
        </p>
      ) : (
        <>
          {sessions.length < 4 && (
            <p className="ui-sub" data-state="few-sessions">
              {sessions.length <= 1 ? t.compare.first : t.compare.few(sessions.length - 1)}
            </p>
          )}
          {/* a stop for the keyboard: with a big text the table scrolls sideways in its own box (#318) */}
          <div className="wd-tablebox" role="region" tabIndex={0} aria-label={title}>
            <SessionTable rows={shown.slice(0, SHOWN)} typical={typical} />
          </div>
          {shown.length > SHOWN && (
            <Disclosure summary={t.compare.showOther(shown.length - SHOWN)} className="wd-numbers">
              <div className="wd-tablebox" role="region" tabIndex={0} aria-label={t.compare.showOther(shown.length - SHOWN)}>
                <SessionTable rows={shown.slice(SHOWN)} typical={null} />
              </div>
            </Disclosure>
          )}
          <Disclosure summary={t.compare.trend} className="wd-numbers">
            <ul className="trendRows">
              {rows.map((row) => {
                const values = sessions.map(row.pick);
                const now = current ? row.pick(current) : null;
                return (
                  <li key={row.key} className="trendRow" data-row={row.key}>
                    <h3 className="trendLabel">{row.label}</h3>
                    <p className="trendValue">{now == null ? DASH : `${formatNumber(now, row.digits)}${row.unit}`}</p>
                    {typical != null && (
                      <p className="trendTypical">{t.compare.typicalLine(row.typical == null ? DASH : `${formatNumber(row.typical, 1)}${row.unit}`)}</p>
                    )}
                    <TrendSpark
                      values={values}
                      currentIndex={currentIndex}
                      typical={row.typical}
                      minSpan={row.minSpan}
                      label={t.compare.sparkLabel(row.label, sessions.length, values.map((v) => (v == null ? t.compare.noData : formatNumber(v, row.digits))).join(", "))}
                    />
                  </li>
                );
              })}
            </ul>
            <p className="ui-sub">{hasTypical ? t.compare.legendTypical : t.compare.legendThis}</p>
          </Disclosure>
        </>
      )}
    </Section>
  );
}
