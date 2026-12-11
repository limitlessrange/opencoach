/**
 * R16 (ADR 0004 §5): a recovery metric is only judged better or worse when |value - 7-day average| is at least its
 * margin. Keyed by metric, not by unit: sleep score and Body Battery are both bare numbers with different margins.
 * Units are those of the API's `deltaVs7d` (seconds for sleep duration).
 */
export const RECOVERY_MARGINS = {
  sleepScore: 2,
  sleepDuration: 1200, // 20 min, in seconds
  hrv: 3, // ms
  restingHr: 2, // bpm
  bodyBatteryAtWake: 5,
} as const;

export type RecoveryMetricKey = keyof typeof RECOVERY_MARGINS;

/**
 * The margin for a recovery metric (P1, ADR 0004 §5): the metric's personal 28-day SD when it has one, else the fixed
 * R16 margin. A non-positive sd (the backend rounds to 1 decimal, so a tiny real SD arrives as 0.0) would judge every
 * non-zero delta, so it also falls back to the fixed margin (lead's reading, raised with the architect as R22).
 */
export function recoveryMargin(key: RecoveryMetricKey, sd: number | null | undefined): number {
  return sd != null && Number.isFinite(sd) && sd > 0 ? sd : RECOVERY_MARGINS[key];
}

/** True when the delta is too small to judge. `deltaVs7d` is used exactly, no rounding. */
export function isWithinMargin(delta: number, key: RecoveryMetricKey, sd?: number | null): boolean {
  return Math.abs(delta) < recoveryMargin(key, sd);
}

export type RecoveryVerdict = "BETTER" | "IN_LINE" | "WORSE" | "NO_DATA";

export interface RecoveryVerdictInput {
  key: RecoveryMetricKey;
  value: number | null | undefined;
  deltaVs7d: number | null | undefined;
  baseline7dValid: boolean;
  /** The metric's 28-day standard deviation, as serialized. */
  sd?: number | null;
  /** Garmin's HRV balanced band; only used for `hrv` and only when both ends are present. */
  hrvBand?: { balancedLow: number | null; balancedUpper: number | null } | null;
}

/**
 * The recovery verdict of one metric (ADR 0009 §5.2, the same rules as Day details: ADR 0004 P1/P2/R16/R22), from the
 * serialized values. `WORSE` is a "strain sign". Resting heart rate is the only metric where up is the bad way.
 */
export function recoveryVerdict(input: RecoveryVerdictInput): RecoveryVerdict {
  const { key, value, deltaVs7d: delta, baseline7dValid, sd, hrvBand } = input;
  if (value == null || delta == null || !baseline7dValid) return "NO_DATA";
  if (key === "hrv" && hrvBand?.balancedLow != null && hrvBand.balancedUpper != null) {
    if (value >= hrvBand.balancedLow && value <= hrvBand.balancedUpper) return "IN_LINE";
  }
  if (isWithinMargin(delta, key, sd)) return "IN_LINE";
  const up = delta > 0;
  return (key === "restingHr" ? up : !up) ? "WORSE" : "BETTER";
}
