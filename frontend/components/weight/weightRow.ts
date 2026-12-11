import type { Weight } from "@/lib/api";
import { formatNumber } from "@/lib/format";
import type { FitRow } from "@/lib/status";
import type { W } from "@/lib/planWords";
import type { Quiet } from "@/components/week/useQuiet";

/**
 * The Vandaag "Gewicht" readout (redesign 8.1, ADR 0028 item 8): the latest weigh-in, a door to /gewicht. Loading = a band
 * block; no weigh-in = a dash (the page says why); a failed read hides the row (8.1: weight readout hidden on a section error).
 * `goal` (ADR 0024 4.5, goal order only): the goal line joins the value with " · " like the Eten row.
 */
export function weightFitRow(w: W, q: Quiet<Weight>, goal: string | null = null): FitRow | null {
  const term = w("weight.title");
  if (q.state === "failed") return null;
  if (q.state === "loading") return { term, rich: [], href: "/gewicht", pending: "loading" };
  if (q.data.latestKg === null) return { term, rich: [], href: "/gewicht", pending: { unavailable: w("weight.none") } };
  const kg = `${formatNumber(q.data.latestKg, 1)} kg`;
  // V5-2 (the app's tile): the sparkline of the data the tile already read (needs 3 points, as the app)
  const chart = q.data.points.length >= 3 ? ({ kind: "weight", weight: q.data } as const) : undefined;
  if (goal === null) return { term, rich: [{ b: kg }], href: "/gewicht", chart };
  return { term, rich: [{ b: kg }, " · ", { ib: goal }], href: "/gewicht", spoken: `${kg}, ${goal}`, chart };
}
