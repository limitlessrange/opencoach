import { meter, nb, rowParts } from "@/lib/food";
import type { FoodWords } from "@/lib/foodWords";
import type { FitRow } from "@/lib/status";
import type { FoodState } from "./useFoodDay";

const NBSP = " ";
/** "nog 210 g" stays one run: the no-break space also sits between "nog" and the number (D76). */
const keep = (part: string): string => nb(part).replace(/^(nog) (?=\d)/i, `$1${NBSP}`);

/**
 * The Vandaag "Eten" row (food.md 2, D54, D76): always there, a door to /food; loading = a band block, a failed read = a
 * dash. The value is its parts, each an inline-block with " · " at its end except the last; spoken joins them with ", ".
 */
export function foodFitRow(f: FoodWords, state: FoodState): FitRow {
  const term = f("food.title");
  if (state.kind === "loading") return { term, rich: [], href: "/food", pending: "loading" };
  if (state.kind === "error") return { term, rich: [], href: "/food", pending: { unavailable: f("food.row.unavailable") } };
  const parts = rowParts(f, state.day);
  const rich = parts.map((p, i) => ({ ib: keep(p) + (i < parts.length - 1 ? ` ·${NBSP}` : "") }));
  // V5-2 (the app's tile): the kcal meter under the lines, the same fill rule as the Eten page (scale 0..max(target, eaten)); none without a target
  const m = meter(state.day);
  return { term, rich, href: "/food", spoken: parts.length > 1 ? parts.join(", ") : undefined, chart: m ? { kind: "meter", fill: m.fill, tick: m.tick } : undefined };
}
