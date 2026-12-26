import { useId } from "react";
import type { Route, RoutePoint } from "@/lib/api";
import { formatDuration, formatNumber } from "@/lib/format";
import { routeBreaks } from "@/lib/routeBreaks";
import { useT } from "@/components/i18n/LangProvider";
import "./route.css";

/** What colours the line: the heart-rate zone of each point (default) or its speed (shown as pace). */
export type RouteColorBy = "zone" | "pace";

/** A tone: 0 = below zone 1 / slowest bucket, 1..5 = ordered ramp, "none" = no value for that segment. */
type Tone = "none" | 0 | 1 | 2 | 3 | 4 | 5;

const PACE_STEPS = 5;

const fix = (n: number) => (Math.round(n * 10) / 10).toString();

/** Length of the drawn line in metres (planar: the API already projected to metres). */
export function routeLengthMeters(points: readonly { x: number; y: number }[]): number {
  let total = 0;
  for (let i = 1; i < points.length; i++) total += Math.hypot(points[i].x - points[i - 1].x, points[i].y - points[i - 1].y);
  return total;
}

/** "8.4 km" from 1 km, "640 m" below it. */
export function formatRouteDistance(meters: number): string {
  return meters >= 1000 ? `${formatNumber(meters / 1000, 1)} km` : `${formatNumber(Math.round(meters / 10) * 10)} m`;
}

function zoneTone(p: RoutePoint): Tone {
  const z = p.zone;
  return z == null || z < 0 ? "none" : (Math.min(Math.round(z), 5) as Tone);
}

interface Run {
  tone: Tone;
  d: string;
}

/** Consecutive segments of the same tone become one path, so 500 points are a handful of elements, not 500. */
export function buildRuns(pts: readonly { x: number; y: number }[], tones: readonly Tone[], breaks: ReadonlySet<number> = new Set()): Run[] {
  const runs: Run[] = [];
  let current: { tone: Tone; coords: string[] } | null = null;
  for (let i = 0; i < pts.length - 1; i++) {
    if (breaks.has(i)) {
      // no line over the hole: the path ends here and the next one starts afresh
      if (current) runs.push({ tone: current.tone, d: current.coords.join(" ") });
      current = null;
      continue;
    }
    const tone = tones[i];
    if (current === null || current.tone !== tone) {
      if (current) runs.push({ tone: current.tone, d: current.coords.join(" ") });
      current = { tone, coords: [`M${fix(pts[i].x)} ${fix(pts[i].y)}`] };
    }
    current.coords.push(`L${fix(pts[i + 1].x)} ${fix(pts[i + 1].y)}`);
  }
  if (current) runs.push({ tone: current.tone, d: current.coords.join(" ") });
  return runs;
}

/** Chevrons at 20/40/60/80 % of the drawn length, pointing along the way travelled (the direction hint). */
export function arrowPaths(pts: readonly { x: number; y: number }[], size: number, breaks: ReadonlySet<number> = new Set()): string[] {
  // a broken stretch is neither counted nor given an arrow
  const drawn = (i: number) => !breaks.has(i - 1);
  let total = 0;
  for (let i = 1; i < pts.length; i++) if (drawn(i)) total += Math.hypot(pts[i].x - pts[i - 1].x, pts[i].y - pts[i - 1].y);
  if (total <= 0) return [];
  const out: string[] = [];
  let next = 0;
  const marks = [0.2, 0.4, 0.6, 0.8].map((f) => f * total);
  let walked = 0;
  for (let i = 1; i < pts.length && next < marks.length; i++) {
    if (!drawn(i)) continue;
    const dx = pts[i].x - pts[i - 1].x;
    const dy = pts[i].y - pts[i - 1].y;
    const seg = Math.hypot(dx, dy);
    while (next < marks.length && seg > 0 && walked + seg >= marks[next]) {
      const t = (marks[next] - walked) / seg;
      const ux = dx / seg;
      const uy = dy / seg;
      const cx = pts[i - 1].x + dx * t;
      const cy = pts[i - 1].y + dy * t;
      // tip ahead of the point, the two wings behind it, spread to either side
      const tip = { x: cx + ux * size * 0.6, y: cy + uy * size * 0.6 };
      const l = { x: cx - ux * size * 0.4 - uy * size * 0.6, y: cy - uy * size * 0.4 + ux * size * 0.6 };
      const r = { x: cx - ux * size * 0.4 + uy * size * 0.6, y: cy - uy * size * 0.4 - ux * size * 0.6 };
      out.push(`M${fix(l.x)} ${fix(l.y)}L${fix(tip.x)} ${fix(tip.y)}L${fix(r.x)} ${fix(r.y)}`);
      next++;
    }
    walked += seg;
  }
  return out;
}

/**
 * The route as a line (ADR 0009 sections 6 and 7): x east, y north (flipped here), the box has the route's own aspect.
 * Drawn from the relative metres of the API only: no map tiles, no geocoding, no request of any kind. Segments take
 * the ordered ramp by HR zone (or by speed): the harder, the heavier the ink and the thicker the line, so the order
 * never relies on colour alone. When no point carries the chosen value the whole line is one tone. Renders nothing
 * for a null route or fewer than two points: the caller decides, there is never an empty box.
 */
export function RouteLine({
  route,
  colorBy = "zone",
  distanceMeters,
  className = "",
  direction = false,
}: {
  route: Route | null;
  colorBy?: RouteColorBy;
  /** The workout's own distance when known; else the length of the drawn line. */
  distanceMeters?: number | null;
  className?: string;
  /** Chevrons along the line pointing the way travelled, and "Direction" in the legend. Off for thumbnails. */
  direction?: boolean;
}) {
  const descId = useId();
  const { workouts: { route: t } } = useT();
  if (route === null || route.points.length < 2) return null;

  const { points } = route;
  const W = Math.max(route.widthMeters, 1);
  const H = Math.max(route.heightMeters, 1);
  const pad = Math.max(W, H) * 0.05;
  const flipped = points.map((p) => ({ x: p.x, y: H - p.y }));
  const first = flipped[0];
  const last = flipped[flipped.length - 1];

  // Per-point tone, then per-segment (the segment takes its start point's tone, else its end point's).
  let pointTones: Tone[];
  let paceRange: { slow: number; fast: number } | null = null;
  if (colorBy === "pace") {
    const speeds = points.map((p) => p.speedMps).filter((s): s is number => s != null && Number.isFinite(s) && s > 0);
    if (speeds.length === 0) {
      pointTones = points.map(() => "none");
    } else {
      const lo = Math.min(...speeds);
      const hi = Math.max(...speeds);
      paceRange = { slow: lo, fast: hi };
      pointTones = points.map((p) => {
        const s = p.speedMps;
        if (s == null || !Number.isFinite(s) || s <= 0) return "none";
        const step = hi === lo ? 2 : Math.min(PACE_STEPS - 1, Math.floor(((s - lo) / (hi - lo)) * PACE_STEPS));
        return (step + 1) as Tone;
      });
    }
  } else {
    pointTones = points.map(zoneTone);
  }
  const hasData = pointTones.some((t) => t !== "none");
  const segTones: Tone[] = hasData
    ? pointTones.slice(0, -1).map((t, i) => (t !== "none" ? t : pointTones[i + 1]))
    : points.slice(0, -1).map(() => "none");
  const breaks = new Set(routeBreaks(points.map((p) => p.t)));
  const runs = buildRuns(flipped, segTones, breaks);
  const present = new Set(segTones.filter((t) => t !== "none"));

  const length = distanceMeters != null && distanceMeters > 0 ? distanceMeters : routeLengthMeters(points);
  const label = t.label(formatRouteDistance(length));
  const by = !hasData ? t.byNone : colorBy === "pace" ? t.byPace : t.byZone;
  const arrows = direction ? arrowPaths(flipped, Math.max(W, H) * 0.03, breaks) : [];
  const desc = t.desc(arrows.length > 0, by, formatRouteDistance(route.widthMeters), formatRouteDistance(route.heightMeters));

  return (
    <figure className={`rl ${className}`.trim()} data-color-by={hasData ? colorBy : "none"}>
      <svg
        className="rl-svg"
        viewBox={`${fix(-pad)} ${fix(-pad)} ${fix(W + 2 * pad)} ${fix(H + 2 * pad)}`}
        preserveAspectRatio="xMidYMid meet"
        role="img"
        aria-label={label}
        aria-describedby={descId}
        style={{ aspectRatio: `${fix(W + 2 * pad)} / ${fix(H + 2 * pad)}` }}
      >
        <title>{label}</title>
        <desc id={descId}>{desc}</desc>
        <g className="rl-line" fill="none">
          {runs.map((r, i) => (
            <path key={i} className="rl-seg" data-tone={hasData ? r.tone : "flat"} d={r.d} />
          ))}
        </g>
        {arrows.length > 0 && (
          <g className="rl-arrows" fill="none" aria-hidden="true">
            {arrows.map((d, i) => (
              <path key={`h${i}`} className="rl-arrow-halo" d={d} />
            ))}
            {arrows.map((d, i) => (
              <path key={i} className="rl-arrow" d={d} />
            ))}
          </g>
        )}
        {/* Finish (large square) under start (small dot with a paper ring): on a loop, where both sit on one spot,
            this reads as a dot inside a square, so neither marker hides the other. */}
        <path className="rl-mark rl-mark-halo" d={`M${fix(last.x)} ${fix(last.y)}h0.01`} />
        <path className="rl-mark rl-mark-finish" data-role="finish" d={`M${fix(last.x)} ${fix(last.y)}h0.01`} />
        <path className="rl-mark rl-mark-halo rl-mark-round" d={`M${fix(first.x)} ${fix(first.y)}h0.01`} />
        <path className="rl-mark rl-mark-start" data-role="start" d={`M${fix(first.x)} ${fix(first.y)}h0.01`} />
      </svg>
      <figcaption className="rl-legend">
        <ul className="rl-keys">
          <li>
            <span className="rl-swatch rl-swatch-start" aria-hidden="true" />
            {t.start}
          </li>
          <li>
            <span className="rl-swatch rl-swatch-finish" aria-hidden="true" />
            {t.finish}
          </li>
          {arrows.length > 0 && (
            <li>
              <span className="rl-swatch rl-swatch-arrow" aria-hidden="true">
                ›
              </span>
              {t.direction}
            </li>
          )}
        </ul>
        {hasData && colorBy === "zone" && (
          <div className="rl-scale">
            {/* "Heart rate zone" once, then the steps as numbers: a scale reads in one line at 360 instead of
                five repeated "Zone n" keys that wrap. Screen readers still hear "Zone 1" ... per item. */}
            <span className="rl-scale-label" aria-hidden="true">
              {t.zoneLegend}
            </span>
            <ul className="rl-keys" aria-label={t.zonesAria}>
              {([0, 1, 2, 3, 4, 5] as const)
                .filter((z) => present.has(z))
                .map((z) => (
                  <li key={z}>
                    <span className="rl-swatch rl-swatch-line" data-tone={z} aria-hidden="true" />
                    {z === 0 ? (
                      t.belowZone1
                    ) : (
                      <>
                        <span className="rl-sr">{t.zone}</span>
                        {z}
                      </>
                    )}
                  </li>
                ))}
            </ul>
          </div>
        )}
        {hasData && colorBy === "pace" && paceRange && (
          <ul className="rl-keys" aria-label={t.paceAria}>
            <li>
              {t.slowest(formatDuration(1000 / paceRange.slow))}
            </li>
            {([1, 2, 3, 4, 5] as const).map((t) => (
              <li key={t} className="rl-pace-step">
                <span className="rl-swatch rl-swatch-line" data-tone={t} aria-hidden="true" />
              </li>
            ))}
            <li>{t.fastest(formatDuration(1000 / paceRange.fast))}</li>
          </ul>
        )}
      </figcaption>
    </figure>
  );
}
