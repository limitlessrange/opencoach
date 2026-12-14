// ADR 0041 (vitamins and minerals): every decision the screens make about micronutrients, as pure functions (no React, no fetch): which
// nutrients show, in which group and order, the number format (section 8), the lower-bound wording (section 7), the scaling of an item's
// micros when its kcal or amount is edited (section 8, V8) and what the day block says in each state. The server counts the day (V12):
// nothing here sums across entries. Mirrors mobile/shared/.../text/Micros.kt (ADR 0028: the web follows the app).
import type { Dict } from "@/lib/i18n";
import type { FoodDay, FoodUnit, MicroDay, MicroNutrient } from "@/lib/api";
import { num } from "@/lib/food";
import { fill, type Vars } from "@/lib/planWords";

export type MicrosKey = keyof Dict["micros"]["words"];
/** The ADR 0041 words resolved with the same `fill` as the week and food words. */
export type MicrosWords = (key: MicrosKey, vars?: Vars) => string;

export const makeMicrosWords =
  (dict: Dict): MicrosWords =>
  (key, vars) =>
    fill(dict.micros.words[key], vars);

/** U+00A0 as a code, never typed (CLAUDE.md): a number never parts from its unit or its percent sign. */
const NBSP = String.fromCharCode(0xa0);
/** The spoken sentence has plain spaces (the app's FoodText.plain). */
const plainSpaces = (text: string): string => text.split(NBSP).join(" ");
const nb = (text: string): string => text.replace(/(\d) (g|mg|µg|%)(?![\p{L}\p{N}])/gu, `$1${NBSP}$2`);

export type MicroKind = "GOAL" | "MAX";
export type MicroGroup = "FIBRE" | "VITAMINS" | "MINERALS";

/** One nutrient of section 1: wire id, wire unit (`g`, `mg`, `ug`), the reference intake, its kind and the group it is shown in. */
export interface MicroDef {
  id: string;
  unit: string;
  reference: number;
  kind: MicroKind;
  group: MicroGroup;
}

/** Section 1 in display order: the contract. An id the server sends that is not here is ignored in display. */
export const MICRO_SET: readonly MicroDef[] = [
  { id: "fibre", unit: "g", reference: 30, kind: "GOAL", group: "FIBRE" },
  { id: "vitaminA", unit: "ug", reference: 800, kind: "GOAL", group: "VITAMINS" },
  { id: "vitaminB1", unit: "mg", reference: 1.1, kind: "GOAL", group: "VITAMINS" },
  { id: "vitaminB2", unit: "mg", reference: 1.4, kind: "GOAL", group: "VITAMINS" },
  { id: "vitaminB3", unit: "mg", reference: 16, kind: "GOAL", group: "VITAMINS" },
  { id: "vitaminB6", unit: "mg", reference: 1.4, kind: "GOAL", group: "VITAMINS" },
  { id: "vitaminB9", unit: "ug", reference: 200, kind: "GOAL", group: "VITAMINS" },
  { id: "vitaminB12", unit: "ug", reference: 2.5, kind: "GOAL", group: "VITAMINS" },
  { id: "vitaminC", unit: "mg", reference: 80, kind: "GOAL", group: "VITAMINS" },
  { id: "vitaminD", unit: "ug", reference: 5, kind: "GOAL", group: "VITAMINS" },
  { id: "vitaminE", unit: "mg", reference: 12, kind: "GOAL", group: "VITAMINS" },
  { id: "vitaminK", unit: "ug", reference: 75, kind: "GOAL", group: "VITAMINS" },
  { id: "calcium", unit: "mg", reference: 800, kind: "GOAL", group: "MINERALS" },
  { id: "iron", unit: "mg", reference: 14, kind: "GOAL", group: "MINERALS" },
  { id: "magnesium", unit: "mg", reference: 375, kind: "GOAL", group: "MINERALS" },
  { id: "phosphorus", unit: "mg", reference: 700, kind: "GOAL", group: "MINERALS" },
  { id: "potassium", unit: "mg", reference: 2000, kind: "GOAL", group: "MINERALS" },
  { id: "zinc", unit: "mg", reference: 10, kind: "GOAL", group: "MINERALS" },
  { id: "iodine", unit: "ug", reference: 150, kind: "GOAL", group: "MINERALS" },
  { id: "selenium", unit: "ug", reference: 55, kind: "GOAL", group: "MINERALS" },
  { id: "salt", unit: "g", reference: 6, kind: "MAX", group: "MINERALS" },
];

const nameKey = (id: string): MicrosKey => `food.micro.${id}` as MicrosKey;

type Micros = Record<string, number> | null | undefined;

// ---- the micros of an item ----

/** The known values of `micros` that section 1 knows (finite, not negative), in section 1 order; null, unknown ids and junk leave nothing. */
export function knownMicros(micros: Micros): [MicroDef, number][] {
  if (!micros) return [];
  const out: [MicroDef, number][] = [];
  for (const d of MICRO_SET) {
    const v = micros[d.id];
    if (typeof v === "number" && Number.isFinite(v) && v >= 0) out.push([d, v]);
  }
  return out;
}

/** `food.micros.itemToggle`'s number: how many nutrients the item knows. 0 = no row at all. */
export const knownCount = (micros: Micros): number => knownMicros(micros).length;

/** The collapsed row's label, "Vitamines en mineralen · 6 bekend"; null when the item knows none (no row). */
export function itemToggle(micros: Micros, M: MicrosWords): string | null {
  const n = knownCount(micros);
  return n > 0 ? M("food.micros.itemToggle", { n }) : null;
}

/** `micros` with only the usable section 1 values, in section 1 order; null when none (never an empty object: unknown is not 0). */
export function cleanMicros(micros: Micros): Record<string, number> | null {
  const k = knownMicros(micros);
  return k.length === 0 ? null : Object.fromEntries(k.map(([d, v]) => [d.id, v]));
}

// ---- scaling (V8): the one helper of the estimate list and the fixed meal editor ----

const r3 = (v: number): number => Math.round(v * 1000) / 1000;
const positive = (n: number | null | undefined): n is number => typeof n === "number" && Number.isFinite(n) && n > 0;

/**
 * `micros` of an item that was `oldAmount` `oldUnit` and is now `newAmount` `newUnit`: every value times new / old, rounded to 0.001. A unit
 * change drops them (null: 40 g and 1 serving are not a ratio); so does an amount that is not above 0 or an item with no old amount. Only
 * section 1 ids with a usable value stay; none left = null.
 */
export function scaleMicros(micros: Micros, oldAmount: number, oldUnit: FoodUnit, newAmount: number | null | undefined, newUnit: FoodUnit): Record<string, number> | null {
  const clean = cleanMicros(micros);
  if (!clean) return null;
  if (oldUnit !== newUnit) return null;
  if (!positive(newAmount) || !positive(oldAmount)) return null;
  if (newAmount === oldAmount) return clean;
  const f = newAmount / oldAmount;
  return Object.fromEntries(Object.entries(clean).map(([k, v]) => [k, r3(v * f)]));
}

/**
 * ADR 0041 section 8 ("Aanpassen" of an estimate item): the micros follow the KCAL. Scaled by new / old kcal, so an amount edit that leaves the
 * kcal alone leaves the micros alone, and a counted-portion edit (the kcal follows the count) scales them. Opened kcal not above 0 or unknown:
 * new / old amount ({@link scaleMicros}). A unit change drops them, so does a new kcal that is not above 0 or unknown. None left = null.
 */
export function followKcal(
  micros: Micros,
  oldKcal: number | null | undefined,
  newKcal: number | null | undefined,
  oldAmount: number,
  oldUnit: FoodUnit,
  newAmount: number | null | undefined,
  newUnit: FoodUnit,
): Record<string, number> | null {
  if (!positive(oldKcal)) return scaleMicros(micros, oldAmount, oldUnit, newAmount, newUnit);
  const clean = cleanMicros(micros);
  if (!clean) return null;
  if (oldUnit !== newUnit) return null;
  if (!positive(newKcal)) return null;
  if (newKcal === oldKcal) return clean;
  const f = newKcal / oldKcal;
  return Object.fromEntries(Object.entries(clean).map(([k, v]) => [k, r3(v * f)]));
}

// ---- number format (section 8) ----

/** Whole percent of `reference`, half up (the server rounds the day the same way). */
export const percentOf = (amount: number, reference: number): number => (reference <= 0 ? 0 : Math.floor((100 * amount) / reference + 0.5));

/** `food.micros.unit.<unit>`: `g`, `mg`, `µg`; a unit this client does not know is shown as sent. */
export function unitWord(unit: string, M: MicrosWords): string {
  return unit === "g" || unit === "mg" || unit === "ug" ? M(`food.micros.unit.${unit}`) : unit;
}

/** g one decimal; mg and µg one decimal below 10, else whole. The number never parts from its unit. */
export function microAmount(value: number, unit: string, M: MicrosWords): string {
  const oneDecimal = Math.round(value * 10) / 10;
  const digits = unit === "g" || oneDecimal < 10 ? 1 : 0;
  return `${num(value, digits, digits)}${NBSP}${unitWord(unit, M)}`;
}

/** The maximum a value is "of" ("van max. 6 g"): a whole number stays whole, else the section 8 format. */
const referenceText = (reference: number, unit: string, M: MicrosWords): string =>
  reference === Math.round(reference) ? `${num(reference, 0)}${NBSP}${unitWord(unit, M)}` : microAmount(reference, unit, M);

const say = (M: MicrosWords, key: MicrosKey, vars?: Vars): string => nb(M(key, vars));

/** One line of an opened item block: the name, the amount in its unit and the percent of the reference intake (null for a maximum). */
export interface MicroItemRow {
  id: string;
  name: string;
  amount: string;
  /** The parts of `amount` drawn in the numbers' weight: the quantities only, never "van max." (design review W1 S2). */
  strong: string[];
  percent: string | null;
  spoken: string;
}

/** A maximum (salt) reads "0,2 g van max. 6 g" and has no percent line (review A1 S5: it has no daily value to be a percent of). */
export function itemRows(micros: Micros, M: MicrosWords): MicroItemRow[] {
  return knownMicros(micros).map(([d, v]) => {
    const name = M(nameKey(d.id));
    const plain = microAmount(v, d.unit, M);
    if (d.kind === "MAX") {
      const max = referenceText(d.reference, d.unit, M);
      const amount = say(M, "food.micros.ofMax", { value: plain, max });
      return { id: d.id, name, amount, strong: [plain, max], percent: null, spoken: plainSpaces(`${name}, ${amount}`) };
    }
    const pct = say(M, "food.micros.ofReference", { pct: percentOf(v, d.reference) });
    return { id: d.id, name, amount: plain, strong: [plain], percent: pct, spoken: plainSpaces(`${name}, ${plain}, ${pct}`) };
  });
}

// ---- the day (sections 6 and 7) ----

export type DayState = "NONE" | "PARTIAL" | "FULL";

/**
 * One shown nutrient of the day: `value` is the name's line ("minstens 310 mg", "0,4 g van max. 6 g"); `strong` are the parts of it that
 * are numbers (the rest, "minstens", "van max.", is regular weight); `fraction` (0 to 1) is the bar, drawn to the known value only, with
 * `pct` ("45 %", `food.micros.pct`) at its end; a maximum (salt) has no `pct`. `detail` is the line under the bar (`aboveMax`).
 * `spoken` keeps the whole sentence ("..., 45 % van de dagwaarde").
 */
export interface MicroDayRow {
  id: string;
  name: string;
  value: string;
  strong: string[];
  pct: string | null;
  detail: string | null;
  fraction: number;
  lowerBound: boolean;
  max: boolean;
  aboveMax: boolean;
  spoken: string;
}

export interface MicroDayGroup {
  group: MicroGroup;
  /** null for fibre (no heading). */
  heading: string | null;
  rows: MicroDayRow[];
}

export interface MicroDayView {
  state: DayState;
  title: string;
  none: string | null;
  groups: MicroDayGroup[];
  coverage: string | null;
  unknownList: string | null;
  source: string | null;
}

/** The pieces of `text` in order, each flagged when it is one of `parts` (found in order, so "6 g" in "0,4 g van max. 6 g" is the second quantity). */
export function weightedParts(text: string, parts: readonly string[]): { text: string; strong: boolean }[] {
  const out: { text: string; strong: boolean }[] = [];
  let from = 0;
  for (const p of parts) {
    const at = text.indexOf(p, from);
    if (at < 0) continue;
    if (at > from) out.push({ text: text.slice(from, at), strong: false });
    out.push({ text: p, strong: true });
    from = at + p.length;
  }
  if (from < text.length) out.push({ text: text.slice(from), strong: false });
  return out;
}

/**
 * The section of the Eten day (not on Vandaag, Week, Dagdoel or the coach cards): null (no section at all) unless the intake is GarminCoach's
 * own entries, the server sent a block, and something counted (an empty day). "NONE" (no entry knows a value): the sentence only. Else the
 * rows of the nutrients at least one entry knows (a lower bound while `known < counted`), the coverage line, the one line naming the
 * nutrients nobody knows, and the source footnote.
 */
export function dayViewOf(day: Pick<FoodDay, "intakeSource" | "micros">, M: MicrosWords): MicroDayView | null {
  return day.intakeSource === "GARMINCOACH" ? dayView(day.micros, M) : null;
}

export function dayView(block: MicroDay | null | undefined, M: MicrosWords): MicroDayView | null {
  if (!block || block.counted <= 0) return null;
  const title = M("food.micros.title");
  if (block.withAny <= 0) return { state: "NONE", title, none: M("food.micros.none"), groups: [], coverage: null, unknownList: null, source: null };
  const byId = new Map(block.nutrients.map((n) => [n.id, n]));
  const shown = MICRO_SET.flatMap((d): [MicroDef, MicroNutrient][] => {
    const n = byId.get(d.id);
    return n ? [[d, n]] : [];
  });
  const hasValue = (n: MicroNutrient): n is MicroNutrient & { amount: number } => n.known > 0 && typeof n.amount === "number" && Number.isFinite(n.amount);
  const rows = shown.flatMap(([d, n]): [MicroDef, MicroDayRow][] => (hasValue(n) ? [[d, dayRow(d, n, block.counted, M)]] : []));
  const unknown = shown.filter(([, n]) => !hasValue(n)).map(([d]) => M(nameKey(d.id)));
  const groups: MicroDayGroup[] = (["FIBRE", "VITAMINS", "MINERALS"] as const).flatMap((g) => {
    const inGroup = rows.filter(([d]) => d.group === g).map(([, r]) => r);
    if (inGroup.length === 0) return [];
    const heading = g === "FIBRE" ? null : M(g === "VITAMINS" ? "food.micros.group.vitamins" : "food.micros.group.minerals");
    return [{ group: g, heading, rows: inGroup }];
  });
  const full = block.withAny >= block.counted;
  return {
    state: full ? "FULL" : "PARTIAL",
    title,
    none: null,
    groups,
    coverage: full ? say(M, "food.micros.coverageAll", { total: block.counted }) : say(M, "food.micros.coverage", { known: block.withAny, total: block.counted }),
    unknownList: unknown.length === 0 ? null : M("food.micros.unknownList", { names: unknown.join(", ") }),
    source: M("food.micros.source"),
  };
}

function dayRow(d: MicroDef, n: MicroNutrient & { amount: number }, counted: number, M: MicrosWords): MicroDayRow {
  const amount = n.amount;
  const unit = n.unit || d.unit;
  const reference = n.reference > 0 ? n.reference : d.reference;
  const lower = n.known < counted;
  const plain = microAmount(amount, unit, M);
  const value = lower ? say(M, "food.micros.atLeast", { value: plain }) : plain;
  const max = (n.kind ?? d.kind) === "MAX";
  const above = max && amount > reference;
  const pct = Math.floor((n.percent ?? percentOf(amount, reference)) + 0.5);
  const name = M(nameKey(d.id));
  // GOAL: "310 mg" + "39 %" at the bar's end. MAX (salt): one phrase "0,4 g van max. 6 g"; above the maximum the line adds aboveMax, in the
  // neutral text colour (the stylesheet decides the colour: there is none to choose here).
  const shownValue = max ? say(M, "food.micros.ofMax", { value, max: referenceText(reference, unit, M) }) : value;
  const detail = max && above ? M("food.micros.aboveMax") : null;
  const pctText = max ? null : say(M, "food.micros.pct", { pct });
  // The spoken sentence keeps the full words ("45 % van de dagwaarde"); the row shows the short "45 %".
  const spokenPct = max ? null : say(M, "food.micros.ofReference", { pct });
  const strong = max ? [plain, referenceText(reference, unit, M)] : [plain];
  const fraction = reference > 0 ? Math.min(1, amount / reference) : 0;
  return { id: d.id, name, value: shownValue, strong, pct: pctText, detail, fraction, lowerBound: lower, max, aboveMax: above, spoken: plainSpaces([name, shownValue, spokenPct, detail].filter(Boolean).join(", ")) };
}
