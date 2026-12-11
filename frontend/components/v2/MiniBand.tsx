import type { FactorRange } from "@/lib/api";
import { runs, yScale, type MetricId, SHAPE } from "@/lib/v2";

const W = 100;
const H = 40;
const PAD_X = 4;

/**
 * §7 ReadoutPanel mini band chart: the 28-day band (fill + dashed edges, solid in increased contrast), the last nights
 * as a thin line in the metric colour, and today as the metric's shape. The SVG stretches to the quadrant (strokes do
 * not scale); the today mark is an HTML element at the last point, so it stays its true shape at every width.
 * Decorative: the readout's own text carries the value and the word. Warming up = no band (§10).
 */
export function MiniBand({ metric, values, range }: { metric: MetricId; values: (number | null)[]; range: FactorRange | null | undefined }) {
  const band = range && range.status !== "WARMING_UP" && range.low !== null && range.high !== null ? range : null;
  const s = yScale(values, band, 6, H - 6);
  const n = values.length;
  const x = (i: number) => PAD_X + (n <= 1 ? (W - 2 * PAD_X) : (i * (W - 2 * PAD_X)) / (n - 1));
  const last = values[n - 1];
  return (
    <span className={`v2-mini m-${metric}`} aria-hidden="true">
      <svg className="ui-chart" viewBox={`0 0 ${W} ${H}`} preserveAspectRatio="none" focusable="false">
        {band && (
          <>
            <rect className="bandr" x="0" width={W} y={s.y(band.high!)} height={Math.max(0, s.y(band.low!) - s.y(band.high!))} />
            <line className="edge" x1="0" x2={W} y1={s.y(band.high!)} y2={s.y(band.high!)} />
            <line className="edge" x1="0" x2={W} y1={s.y(band.low!)} y2={s.y(band.low!)} />
          </>
        )}
        {runs(values, x, s.y).map((pts) => (
          <polyline key={pts} className="thin" points={pts} />
        ))}
      </svg>
      {last != null && (
        <i
          className={`mk ${SHAPE[metric]} v2-mini-today`}
          style={{ left: `${(x(n - 1) / W) * 100}%`, top: `${(s.y(last) / H) * 100}%` }}
        />
      )}
    </span>
  );
}
