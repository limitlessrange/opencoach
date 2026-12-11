import type { WorkoutDetail } from "@/lib/api";
import { DASH, formatCode, formatDuration, formatMetricValue, formatNumber, formatPercent, formatSigned } from "@/lib/format";
import { buildHrChart, formatTypeKey, formatZoneTime, zoneRows, type ChartBox } from "@/lib/workouts";
import { useT } from "@/components/i18n/LangProvider";
import { Disclosure } from "@/components/ui/Disclosure";
import { Facts } from "@/components/dashboard/Metric";
import { Section } from "@/components/ui/Section";
import "./workout-detail.css";

/** Plot area only: the axis and zone labels are HTML around it (see .hrPlotArea), so no margins for text here. */
const PLOT_BOX: ChartBox = { width: 1000, height: 300, left: 0, right: 0, top: 6, bottom: 6 };

const withUnit = (v: number | null, unit: string) => (v == null ? DASH : `${formatNumber(v)} ${unit}`);

/** Time in each zone as the ordered ramp, lightest to heaviest (never a verdict colour), time and share at the right. */
function ZoneList({ heartRate }: { heartRate: WorkoutDetail["heartRate"] }) {
  const { workouts: t } = useT();
  const rows = zoneRows(heartRate.timeInZoneSeconds, heartRate.zones?.floors);
  return (
    <div className="zoneBars">
      <h3>{t.effort.zonesTitle}</h3>
      {rows.length === 0 ? (
        <p className="ui-sub" data-state="no-zones">
          {DASH} {t.effort.noZones}
        </p>
      ) : (
        <ul className="ui-zones wd-zones">
          {rows.map((r) => (
            <li key={r.zone} className="zoneRow" data-zone={r.zone}>
              <span>
                {t.effort.zone(r.zone)}
                <span className="ui-sr">{r.floor == null ? "" : t.effort.zoneFrom(r.floor)}</span>
              </span>
              <span className="ui-track" aria-hidden="true">
                {r.barFraction != null && <i data-z={r.zone} style={{ width: `${(r.barFraction * 100).toFixed(1)}%` }} />}
              </span>
              <b>
                {formatZoneTime(r.seconds)} <span className="ui-sub">{r.share == null ? DASH : formatPercent(r.share)}</span>
              </b>
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}

/** Heart rate over time with the zone floors as dashed reference lines. */
function HeartRateChart({ heartRate }: { heartRate: WorkoutDetail["heartRate"] }) {
  const { workouts: t } = useT();
  const chart = buildHrChart(heartRate.points, heartRate.zones?.floors, PLOT_BOX);
  const bpms = heartRate.points.map((p) => p.bpm);
  return (
    <div className="hrBlock">
      <h3>{t.effort.heartRate}</h3>
      {chart === null ? (
        <p className="ui-sub" data-state="no-series">
          {t.effort.noSeries}
        </p>
      ) : (
        <figure className="hrChart">
          {/* The plot is drawn edge to edge and stretched to its box (non-scaling strokes); every label is HTML text
              placed by percentage, so it stays at the type scale (13 px and up) at 360 as well as at 3440. */}
          <div className="hrPlotArea">
            <span className="hrAxis hrAxisY" data-edge="max" aria-hidden="true">
              {chart.yMax}
            </span>
            <span className="hrAxis hrAxisY" data-edge="min" aria-hidden="true">
              {chart.yMin}
            </span>
            <div className="hrPlot">
              <svg
                className="hrChartSvg"
                viewBox={`0 0 ${chart.box.width} ${chart.box.height}`}
                preserveAspectRatio="none"
                role="img"
                aria-label={t.effort.chartLabel(formatDuration(chart.xMax), Math.min(...bpms), Math.max(...bpms))}
                focusable="false"
              >
                {chart.floors.map((f) => (
                  <line key={f.zone} className="hrFloor" data-zone={f.zone} x1={0} x2={chart.box.width} y1={f.y} y2={f.y} vectorEffect="non-scaling-stroke" />
                ))}
                {chart.paths.map((d, i) => (
                  <path key={i} className="hrLine" d={d} vectorEffect="non-scaling-stroke" />
                ))}
              </svg>
            </div>
            <ul className="hrZoneLabels" aria-hidden="true">
              {chart.floors.map((f) => (
                <li key={f.zone} style={{ top: `${((f.y / chart.box.height) * 100).toFixed(1)}%` }}>
                  {`Z${f.zone} ${f.bpm}`}
                </li>
              ))}
            </ul>
            <span className="hrAxis hrAxisX" data-edge="start" aria-hidden="true">
              0:00
            </span>
            <span className="hrAxis hrAxisX" data-edge="end" aria-hidden="true">
              {formatDuration(chart.xMax)}
            </span>
          </div>
          <figcaption className="ui-sub">
            {heartRate.zones
              ? t.effort.caption(
                  heartRate.zones.sport === "DEFAULT"
                    ? t.effort.zonesDefault
                    : t.effort.zonesSport(formatTypeKey(heartRate.zones.sport.toLowerCase()).toLowerCase()),
                  formatNumber(heartRate.sampleCount),
                  chart.paths.length === 1 ? t.effort.runsOne : t.effort.runsMany,
                )
              : t.effort.noZoneSet}
          </figcaption>
        </figure>
      )}
    </div>
  );
}

/** "How hard it was": zones and the heart rate line first; every other number (training effect, load, recovery HR) one tap deeper. */
export function EffortSection({ detail }: { detail: WorkoutDetail }) {
  const { workouts: t } = useT();
  const { workout: w, recovery: r } = detail;
  return (
    <Section title={t.effort.title} className="ui-s7 wd-effort">
      <ZoneList heartRate={detail.heartRate} />
      <HeartRateChart heartRate={detail.heartRate} />
      <Disclosure summary={t.effort.allNumbers} className="wd-numbers">
        <div className="wd-facts">
          <Facts
            items={[
              [t.effort.avgHr, formatMetricValue(w.averageHeartRate, "bpm")],
              [t.effort.maxHr, formatMetricValue(w.maxHeartRate, "bpm")],
              [t.effort.aerobic, formatNumber(w.aerobicTrainingEffect, 1)],
              [t.effort.anaerobic, formatNumber(w.anaerobicTrainingEffect, 1)],
              [t.effort.effectLabel, formatCode(w.trainingEffectLabel)],
              [t.effort.load, formatNumber(w.trainingLoad, 0)],
              [t.effort.bodyBatteryChange, formatSigned(w.bodyBatteryDifference, 0)],
              [t.effort.calories, withUnit(w.calories, "kcal")],
            ]}
          />
          <h3>{t.effort.recoveryTitle}</h3>
          <Facts
            items={[
              [t.effort.recoveryGarmin, formatMetricValue(r.garminRecoveryHeartRate, "bpm")],
              [t.effort.drop1, formatMetricValue(r.drop60s, "bpm")],
              [t.effort.drop2, formatMetricValue(r.drop120s, "bpm")],
            ]}
          />
        </div>
      </Disclosure>
    </Section>
  );
}
