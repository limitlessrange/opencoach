import type { Weight } from "@/lib/api";
import type { CompositionW } from "@/lib/composition";
import { CHART_H, CHART_W, chartDates, compositionCharts, type LineRun } from "@/lib/compositionChart";
import "@/components/week/week.css";
import "./weight.css";

const pathOf = (run: LineRun) => run.points.map((p, i) => `${i === 0 ? "M" : "L"}${p.x} ${p.y}`).join(" ");

/**
 * ADR 0037 C7-C14 as amended by ADR 0038: Vet, Spieren, Vocht as three small charts in the `weight` hue (filled dots,
 * the running average with dashed gaps, a solid start level, the now mark). Each has a header row (title left, change
 * right); the dates and the legend come once under the last chart. Everything is HTML or SVG shapes, no SVG text, and
 * the whole group is `aria-hidden`: the changes are spoken by the block's `ui-sr` text (ADR 0038 E9).
 */
export function CompositionCharts({ weight, c }: { weight: Weight; c: CompositionW }) {
  const charts = compositionCharts(weight, c);
  const dates = chartDates(weight);
  if (charts.length === 0 || !dates) return null;
  const hasGap = charts.some((ch) => ch.gaps.length > 0);
  return (
    <div className="gw-comp-charts" aria-hidden="true">
      <div className="gw-chart-list">
        {charts.map((ch) => (
          <div key={ch.key} className="gw-comp-chart" data-chart={ch.key}>
            <div className="gw-chart-head">
              <p className="gw-chart-title">{c(`composition.chart.${ch.key}`)}</p>
              <p className="gw-chart-change">{ch.change}</p>
            </div>
            <svg viewBox={`0 0 ${CHART_W} ${CHART_H}`} width={CHART_W} height={CHART_H}>
              <line x1={5} y1={ch.startY} x2={CHART_W - 5} y2={ch.startY} className="gw-start" />
              {ch.dots.map((d) => (
                <circle key={d.date} cx={d.x} cy={d.y} r="1.5" className="gw-dot" />
              ))}
              {ch.runs.map((run, i) => (
                <path key={i} d={pathOf(run)} className={run.dashed ? "wk-avg gw-gap" : "wk-avg"} />
              ))}
              <circle cx={ch.now.x} cy={ch.now.y} r="5" className="wk-nowmark" />
            </svg>
          </div>
        ))}
      </div>
      <div className="gw-chart-dates">
        <span>{dates.first}</span>
        <span>{dates.last}</span>
      </div>
      <div className="gw-legend">
        <span className="gw-legend-item">
          <svg width="16" height="6" viewBox="0 0 16 6">
            <line x1="0" y1="3" x2="16" y2="3" className="wk-avg" />
          </svg>
          {c("composition.chart.legendLine")}
        </span>
        <span className="gw-legend-item">
          <svg width="6" height="6" viewBox="0 0 6 6">
            <circle cx="3" cy="3" r="1.5" className="gw-dot" />
          </svg>
          {c("composition.chart.legendDot")}
        </span>
        {hasGap && (
          <span className="gw-legend-item">
            <svg width="16" height="6" viewBox="0 0 16 6">
              <line x1="0" y1="3" x2="16" y2="3" className="wk-avg gw-gap" />
            </svg>
            {c("composition.chart.legendGap")}
          </span>
        )}
      </div>
    </div>
  );
}
