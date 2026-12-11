import type { BodySeverity } from "@/lib/api";
import { SHAPE, type MetricId } from "@/lib/v2";

/** §7 MetricMark: the metric's shape in its colour, 10 px. Decorative: the label next to it carries the name. */
export function MetricMark({ metric }: { metric: MetricId }) {
  return <i className={`mk ${SHAPE[metric]} m-${metric}`} aria-hidden="true" data-metric={metric} />;
}

const SEV_CLASS: Record<BodySeverity, string> = { MILD: "", MODERATE: "half", BAD: "full" };

/** §7 SeverityMark (body only, ink): ring = licht, half = matig, full = ernstig. Never a metric colour. */
export function SeverityMark({ severity }: { severity: BodySeverity | null }) {
  return <i className={`sev ${severity ? SEV_CLASS[severity] : ""}`.trim()} aria-hidden="true" data-severity={severity ?? undefined} />;
}
