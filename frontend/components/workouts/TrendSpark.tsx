import "@/components/dashboard/metrics.css";
import { useT } from "@/components/i18n/LangProvider";
import { buildTrend } from "@/lib/workouts";

const WIDTH = 120;
const HEIGHT = 36;

/**
 * A small trend over the sessions, oldest to newest: ink line, dashed "typical" line, the current session as the
 * emphasised dot. Same drawing vocabulary as the dashboard sparkline (.spark*), so no new colours.
 */
export function TrendSpark({
  values,
  currentIndex,
  typical,
  minSpan,
  label,
}: {
  values: (number | null)[];
  currentIndex: number;
  typical: number | null;
  minSpan: number;
  label: string;
}) {
  const { workouts: t } = useT();
  const model = buildTrend(values, typical, minSpan, WIDTH, HEIGHT);
  const present = model.points.filter((p) => p !== null);
  if (present.length === 0) return <p className="sparkEmpty">{t.compare.nothingRecorded}</p>;

  // Runs of consecutive present points; a missing value breaks the line.
  const runs: { index: number; x: number; y: number }[][] = [];
  let run: { index: number; x: number; y: number }[] = [];
  for (const p of model.points) {
    if (p === null) {
      if (run.length) runs.push(run);
      run = [];
    } else run.push(p);
  }
  if (run.length) runs.push(run);

  return (
    <div className="spark trendSpark">
      <svg className="sparkSvg" viewBox={`0 0 ${WIDTH} ${HEIGHT}`} role="img" aria-label={label} focusable="false">
        {model.referenceY != null && (
          <line className="sparkRef" x1={0} x2={WIDTH} y1={model.referenceY.toFixed(1)} y2={model.referenceY.toFixed(1)} />
        )}
        {runs.map((r) =>
          r.length > 1 ? (
            <path key={r[0].index} className="sparkLine" d={r.map((p, i) => `${i === 0 ? "M" : "L"}${p.x.toFixed(1)} ${p.y.toFixed(1)}`).join(" ")} />
          ) : null,
        )}
        {runs.filter((r) => r.length === 1).map((r) => (
          <circle key={r[0].index} className="sparkDot" cx={r[0].x.toFixed(1)} cy={r[0].y.toFixed(1)} r={2} />
        ))}
        {model.points[currentIndex] && (
          <circle
            className="sparkLast"
            data-current="true"
            cx={model.points[currentIndex].x.toFixed(1)}
            cy={model.points[currentIndex].y.toFixed(1)}
            r={3.5}
          />
        )}
      </svg>
    </div>
  );
}
