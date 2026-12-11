import { useT } from "@/components/i18n/LangProvider";
import type { DayValue, MetricUnit } from "@/lib/api";
import { formatDayShort, formatNumber, formatWeekdayShort, minSparkSpan } from "@/lib/format";
import { fix } from "@/lib/workouts";

const WIDTH = 120;
const HEIGHT = 36;
const PAD = 4;

interface Point {
  index: number;
  x: number;
  y: number;
}

const defaultFormat = (v: number) => formatNumber(v, Number.isInteger(v) ? 0 : 1);

/**
 * 7-point sparkline as a plain inline SVG (direction §1.5.1). Nulls are gaps that break the line, an isolated point
 * is a dot, the last point is emphasised. The y-domain is the 7 values plus the reference, padded by 10 % and never
 * narrower than the unit's minimum span. Colour and stroke styles come from CSS (`.spark*`).
 *
 * - `reference`: the 7-day average, drawn as a dashed line (`.sparkRef`). Omit it when the baseline is not valid.
 * - `band`: HRV's balanced range, drawn as a filled band (`.sparkBand`), clipped to the domain.
 * - `partial`: the last point is a running total (today so far). It is drawn hollow (`.sparkPartial`) and joined to
 *   the line by a dotted segment (`.sparkPartialLine`), so it doesn't read as a collapse.
 */
export function Sparkline({
  days,
  unit = "score",
  format = defaultFormat,
  reference = null,
  band = null,
  partial = false,
}: {
  days: DayValue[];
  unit?: MetricUnit;
  format?: (value: number) => string;
  reference?: number | null;
  band?: { low: number; high: number } | null;
  partial?: boolean;
}) {
  const { spark } = useT().day;
  const present = days.flatMap((d) => (d.value == null ? [] : [d.value]));
  if (present.length === 0) return <p className="sparkEmpty">{spark.empty}</p>;

  const domainValues = reference == null ? present : [...present, reference];
  let lo = Math.min(...domainValues);
  let hi = Math.max(...domainValues);
  const span = Math.max(hi - lo, minSparkSpan(unit));
  const mid = (lo + hi) / 2;
  const pad = span * 0.1;
  lo = mid - span / 2 - pad;
  hi = mid + span / 2 + pad;

  const n = days.length;
  const x = (i: number) => (n === 1 ? WIDTH / 2 : PAD + (i * (WIDTH - 2 * PAD)) / (n - 1));
  const y = (v: number) => HEIGHT - PAD - ((v - lo) / (hi - lo)) * (HEIGHT - 2 * PAD);
  const clampY = (v: number) => Math.min(HEIGHT - PAD, Math.max(PAD, y(v)));

  const lastIndex = n - 1;
  const lastValue = days[lastIndex]?.value ?? null;
  // The partial point leaves the solid line: it is drawn separately, hollow, and joined by a dotted segment.
  const partialIndex = partial && lastValue != null ? lastIndex : -1;

  const isolatedIndexes = new Set<number>();
  const segments: Point[][] = [];
  let current: Point[] = [];
  const flush = () => {
    if (current.length) segments.push(current);
    if (current.length === 1) isolatedIndexes.add(current[0].index);
    current = [];
  };
  days.forEach((d, index) => {
    if (d.value == null || index === partialIndex) flush();
    else current.push({ index, x: x(index), y: y(d.value) });
  });
  flush();

  const prev = partialIndex > 0 ? days[partialIndex - 1]?.value : null;
  const partialLine =
    partialIndex > 0 && prev != null
      ? `M${fix(x(partialIndex - 1))} ${fix(y(prev))} L${fix(x(partialIndex))} ${fix(y(lastValue as number))}`
      : null;

  const label = spark.label(
    days
      .map((d, i) => {
        const text = d.value == null ? spark.noData : format(d.value);
        return `${formatDayShort(d.date)} ${i === partialIndex ? spark.soFar(text) : text}`;
      })
      .join(", "),
  );

  return (
    <div className="spark" data-partial={partialIndex >= 0 ? "true" : undefined}>
      <svg
        className="sparkSvg"
        viewBox={`0 0 ${WIDTH} ${HEIGHT}`}
        role="img"
        aria-label={label}
        focusable="false"
      >
        {band && (
          <rect
            className="sparkBand"
            x={0}
            width={WIDTH}
            y={fix(clampY(band.high))}
            height={fix(Math.max(0, clampY(band.low) - clampY(band.high)))}
          />
        )}
        {reference != null && (
          <line className="sparkRef" x1={0} x2={WIDTH} y1={fix(y(reference))} y2={fix(y(reference))} />
        )}
        {segments.map((seg) =>
          seg.length > 1 ? (
            <path
              key={seg[0].index}
              className="sparkLine"
              d={seg.map((p, i) => `${i === 0 ? "M" : "L"}${fix(p.x)} ${fix(p.y)}`).join(" ")}
            />
          ) : null,
        )}
        {partialLine && <path className="sparkPartialLine" d={partialLine} />}
        {segments.flat().map((p) => {
          const isolated = isolatedIndexes.has(p.index);
          const last = p.index === lastIndex;
          if (!isolated && !last) return null;
          return (
            <circle
              key={p.index}
              className={`${isolated ? "sparkDot" : ""} ${last ? "sparkLast" : ""}`.trim()}
              cx={fix(p.x)}
              cy={fix(p.y)}
              r={last ? 3.5 : 2}
            />
          );
        })}
        {partialIndex >= 0 && (
          <circle
            className="sparkPartial"
            data-hollow="true"
            cx={fix(x(partialIndex))}
            cy={fix(y(lastValue as number))}
            r={3.5}
          />
        )}
      </svg>
      <p className="sparkAxis" aria-hidden="true">
        <span>{formatWeekdayShort(days[0]?.date)}</span>
        <span>{formatWeekdayShort(days[lastIndex]?.date)}</span>
      </p>
    </div>
  );
}
