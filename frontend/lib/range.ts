import type { FactorKey, FactorRange } from "@/lib/api";
import { T } from "@/lib/i18n";

/** The one plain word for where a value sits against its range. Neutral: position only, never good or bad. */
export function rangeWord(key: FactorKey, range: FactorRange): string | null {
  const w = T().day.bands;
  const safe = range.source === "SAFE_RANGE";
  switch (range.status) {
    case "IN_RANGE":
      return safe ? w.loadWithin : w.within;
    case "BELOW":
      return safe ? w.loadBelow : w.lower;
    case "ABOVE":
      return safe ? w.loadAbove : w.higher;
    case "WARMING_UP":
      return w.warming(range.nightsNeeded ?? 1);
    case "NO_DATA":
      return key === "LOAD" ? null : null;
  }
}
