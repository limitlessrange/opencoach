"use client";

import { useT } from "@/components/i18n/LangProvider";
import type { JournalMetric } from "@/lib/api";
import { formatEffectDelta } from "@/lib/insights";

/** ADR 0008 fixed margins per metric (metric units), used when the effect size is too small to derive the SD unit. */
const FIXED_MARGIN: Record<JournalMetric, number> = {
  HRV: 3,
  RESTING_HR: 2,
  SLEEP_SCORE: 2,
  SLEEP_DURATION: 1200,
  BODY_BATTERY_AT_WAKE: 5,
  DAY_STRESS: 3,
  DAY_RECHARGE: 5,
};

/**
 * Half the "geen verschil" band in real units. CLEAR means |mean z| ≥ 0.5, so the band is ±0.5 × the margin; the margin
 * is |delta / effectSd| (the SD unit) unless effectSd is too small to trust, then ADR 0008's fixed margin.
 */
export function halfBand(metric: JournalMetric, delta: number, effectSd: number): number {
  const margin = Math.abs(effectSd) >= 0.5 && delta !== 0 ? Math.abs(delta / effectSd) : (FIXED_MARGIN[metric] ?? 1);
  return margin * 0.5;
}

/**
 * §7 EffectStrip as the contract can fill it: real units on a symmetric axis, the `band` around 0 labelled "je normaal",
 * the mean as a 3 px ink rule with an ink pill ("gem. −7,4 ms"), and "← lager · geen verschil · hoger →" under it.
 * The API sends one aggregate per metric, not per-session values, so there are no session dots (same as the iOS app);
 * the axis is sized so the mean sits well inside. Decorative for assistive tech: the card's sentence says it.
 */
export function EffectStrip({ metric, delta, effectSd }: { metric: JournalMetric; delta: number; effectSd: number }) {
  const { v2 } = useT();
  const half = halfBand(metric, delta, effectSd);
  const extent = Math.max(Math.abs(delta) * 1.6, half * 2.2, 1e-6);
  const x = (v: number) => ((v + extent) / (2 * extent)) * 100;
  const meanPct = x(delta);
  return (
    <div className="v2-es" aria-hidden="true">
      <div className="v2-es-plot">
        <span className="v2-es-band" style={{ left: `${x(-half)}%`, width: `${x(half) - x(-half)}%` }}>
          <span className="v2-es-normal">{v2.normalLabel}</span>
        </span>
        <span className="v2-es-axis" />
        <span className="v2-es-zero" />
        <span className="v2-es-mean" style={{ left: `${meanPct}%` }} />
        <span
          className="v2-es-pill"
          style={meanPct < 25 ? { left: 0 } : meanPct > 75 ? { right: 0 } : { left: `${meanPct}%`, transform: "translateX(-50%)" }}
        >
          {v2.meanPill(`${delta < 0 ? "−" : delta > 0 ? "+" : ""}${formatEffectDelta(metric, delta)}`)}
        </span>
      </div>
      <div className="v2-es-words">
        <span>{v2.axisLower}</span>
        <span>{v2.axisNone}</span>
        <span>{v2.axisHigher}</span>
      </div>
    </div>
  );
}
