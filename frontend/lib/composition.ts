// "Vet en spieren" on Gewicht (ADR 0036 sections 7-9): code to words. Every word is a row of `composition.words`
// (lib/i18n/{nl,en}/composition.ts, generated); nothing here types a word. Only the separators are code.
import type { Weight, WeightDirection } from "@/lib/api";
import type { Dict } from "@/lib/i18n";
import { compositionCharts } from "@/lib/compositionChart";
import { formatNumber } from "@/lib/format";
import { shortDay } from "@/lib/planWeek";
import { fill, joinUnit, type Vars } from "@/lib/planWords";

export type CompositionKey = keyof Dict["composition"]["words"];
export type CompositionW = ((key: CompositionKey, vars?: Vars) => string) & { has: (key: string) => key is CompositionKey };

export const makeC = (dict: Dict): CompositionW =>
  Object.assign((key: CompositionKey, vars?: Vars) => fill(dict.composition.words[key], vars), {
    has: (key: string): key is CompositionKey => Object.hasOwn(dict.composition.words, key),
  });

export interface CompositionView {
  /** `{verdict}[ {course}]` */
  sentence: string;
  /** `{fat}` NBSP `· ` `{change}`, or `{fat}` alone */
  fat: string;
  muscle: string;
  /** `{water}` alone (ADR 0037 C13), null when the latest composition day had no body water */
  water: string | null;
  /** `[{measured} ]{note}` */
  foot: string;
  /** What a screen reader hears: sentence and the values (water included), not the heading and not the foot. */
  spoken: string;
}

const KNOWN_COURSES: readonly string[] = ["FITS", "PARTLY", "DIFFERS"];
const DOT = `${String.fromCharCode(0xa0)}· `;

/** null -> no part; |x| < 0.1 -> steady; x < 0 -> down with |x|; else up (ADR 0036 section 8). */
function changeWord(c: CompositionW, x: number | null | undefined): string | null {
  if (x == null) return null;
  if (Math.abs(x) < 0.1) return c("composition.change.steady");
  return x < 0 ? c("composition.change.down", { kg: formatNumber(Math.abs(x), 1) }) : c("composition.change.up", { kg: formatNumber(x, 1) });
}

/** The §9 lines of the block, or null: no composition, or a verdict/course code this client does not know (no block). */
export function compositionWords(c: CompositionW, weight: Weight, direction: WeightDirection | null): CompositionView | null {
  const m = weight.composition;
  if (m == null) return null;
  const verdictKey = `composition.verdict.${m.verdict}`;
  if (!c.has(verdictKey)) return null;
  let course = "";
  if (m.course != null) {
    // an unknown course code draws no block, even when the direction is unknown (section 5); the known codes are the
    // contract's own list, so the answer does not depend on which direction rows the dictionary happens to hold
    if (!KNOWN_COURSES.includes(m.course)) return null;
    const courseKey = `composition.course.${m.course}.${direction}`;
    if (direction !== null && c.has(courseKey)) course = ` ${c(courseKey)}`;
  }
  // ADR 0036 D10: with nothing measured of the water, the steady sentence does not say that it holds steady
  const sentence = `${c(m.verdict === "STEADY" && m.waterPct == null ? "composition.verdict.STEADY_NO_WATER" : verdictKey)}${course}`;
  const fat = joinUnit(c("composition.fat", { kg: formatNumber(m.fatKg, 1), pct: formatNumber(m.fatPct, 1) }));
  const muscle = joinUnit(c("composition.muscle", { kg: formatNumber(m.muscleKg, 1) }));
  const fatChange = changeWord(c, m.fatChangePerWeekKg);
  const muscleChange = changeWord(c, m.muscleChangePerWeekKg);
  const part = (v: string, ch: string | null) => (ch === null ? v : `${v}${DOT}${joinUnit(ch)}`);
  const spokenPart = (v: string, ch: string | null) => (ch === null ? `${v}.` : `${v}, ${joinUnit(ch)}.`);
  const measured = m.latestDate !== weight.latestDate ? c("composition.measured", { date: shortDay(m.latestDate) }) : "";
  const water = m.waterPct == null ? null : c("composition.water", { pct: formatNumber(m.waterPct, 1) });
  return {
    sentence,
    fat: part(fat, fatChange),
    muscle: part(muscle, muscleChange),
    water,
    foot: `${measured ? `${measured} ` : ""}${c("composition.note")}`,
    // ADR 0038 E9: the charts are hidden, so each drawn chart's change is spoken, with the long date
    spoken: `${sentence} ${spokenPart(fat, fatChange)} ${spokenPart(muscle, muscleChange)}${water === null ? "" : ` ${water}.`}${compositionCharts(weight, c)
      .map((ch) => ` ${c(`composition.chart.${ch.key}`)} ${ch.spokenChange}.`)
      .join("")}`,
  };
}
