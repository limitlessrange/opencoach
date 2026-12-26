// Pure logic of the food log and daily target screens (ADR 0022, docs/design/v4/food.md). No React, no fetch.
import { ApiError, type FoodDay, type FoodEntry, type FoodEntryInput, type FoodRecentItem, type FoodSlot, type FoodUnit, type FoodProduct, type Nova, type Per100, type TargetHistoryDay, type WeekBalance, type WeightDirection, type WeightPace } from "@/lib/api";
import { addDays } from "@/lib/dates";
import { novaSent } from "@/lib/nova";
import { DASH } from "@/lib/format";
import { activeLocale } from "@/lib/i18n";
import type { Vars } from "@/lib/planWords";
import type { FoodKey } from "@/lib/foodWords";
import { followKcal } from "@/lib/micros";
import { keepRanges } from "@/lib/rangeText";

export type F = (key: FoodKey, vars?: Vars) => string;

export const SLOTS: readonly FoodSlot[] = ["BREAKFAST", "LUNCH", "DINNER", "SNACK"];
const NBSP = " ";

/** food.md section 11: a number never parts from its unit, a sign never from its number; a range never breaks at its dash and "✓" keeps its word (#319). */
export function nb(text: string): string {
  return keepRanges(text)
    .replace(/✓ /g, `✓${NBSP}`)
    .replace(/(\d) (kcal|kg|g|ml|%|portie|porties|serving|servings)(?![\p{L}\p{N}])/gu, `$1${NBSP}$2`)
    .replace(/([−+]) (?=\d)/gu, `$1${NBSP}`)
    // a part's word never parts from its value ("koolhydraten 9 g"), and the dot stays with the part before it,
    // so a line never starts with "· vet 9 g"
    .replace(/(eiwit|koolhydraten|vet|alcohol|protein|carbs|fat) (?=\d)/gu, `$1${NBSP}`)
    .replace(/ · /g, `${NBSP}· `);
}

/** Plain-text view of {@link nb} output (tests, aria): no-break spaces read as spaces. */
export const plainText = (s: string): string => s.replace(/ /g, " ");

export function num(value: number, maxFraction = 0, minFraction = 0): string {
  return value.toLocaleString(activeLocale(), { minimumFractionDigits: minFraction, maximumFractionDigits: maxFraction });
}
export const kcalN = (v: number): string => num(Math.round(v));
export const gramsN = (v: number): string => num(Math.round(v));
/** ADR 0022 F27.6: alcohol keeps one decimal ("alcohol 19,7 g"; a bottle of kombucha has 0,4 g), the other grams are whole. */
export const alcoholN = (v: number): string => num(Math.round(v * 10) / 10, 1);

/** The kcal of an entry or a value that may be unknown; null is a dash, never 0. */
export const kcalOrDash = (f: F, v: number | null): string => (v === null ? DASH : nb(f("food.kcal", { n: kcalN(v) })));

export function amountText(f: F, w: (key: "meal.servings.one" | "meal.servings.other", vars?: Vars) => string, amount: number, unit: FoodUnit): string {
  if (unit === "g") return nb(f("food.grams", { n: num(amount, 1) }));
  if (unit === "ml") return nb(f("food.ml", { n: num(amount, 1) }));
  return nb(amount === 1 ? w("meal.servings.one") : w("meal.servings.other", { n: num(amount, 1) }));
}

/** The date label `{date}` of the words: Intl short weekday + day + short month ("di 1 dec"). */
export function dateLabel(date: string): string {
  const [y, m, d] = date.split("-").map(Number);
  return new Date(Date.UTC(y, m - 1, d)).toLocaleDateString(activeLocale(), { weekday: "short", day: "numeric", month: "short", timeZone: "UTC" });
}

export const upperFirst = (s: string): string => (s ? s[0].toUpperCase() + s.slice(1) : s);
export const lowerFirst = (s: string): string => (s ? s[0].toLowerCase() + s.slice(1) : s);

// ---- the clock default of the slot picker (food.md 4.2) ---------------------------------------------------------------

/** Before 10:30 Ontbijt, 10:30-15:00 Lunch, 15:00-17:00 Tussendoor, 17:00-21:00 Avondeten, after 21:00 Tussendoor. */
export function slotByClock(now: Date): FoodSlot {
  const minutes = now.getHours() * 60 + now.getMinutes();
  if (minutes < 10 * 60 + 30) return "BREAKFAST";
  if (minutes < 15 * 60) return "LUNCH";
  if (minutes < 17 * 60) return "SNACK";
  if (minutes < 21 * 60) return "DINNER";
  return "SNACK";
}

// ---- search input (food.md 4.4) ----------------------------------------------------------------------------------------

export const MIN_QUERY = 3;
export const MAX_QUERY = 80;
export const MAX_ESTIMATE_TEXT = 500;
export const codePoints = (s: string): number => Array.from(s).length;
export const capCodePoints = (s: string, max: number): string => Array.from(s).slice(0, max).join("");
/** A typed 6-14 digit query goes to the barcode lookup instead of the search (F28.2: an own barcode never reaches Open Food Facts). */
export const isBarcodeQuery = (q: string): boolean => /^\d{6,14}$/.test(q.trim());

// ---- S1 limits, checked before a POST (the server stays the authority) -----------------------------------------------

export type FoodField = "name" | "amount" | "kcal" | "protein" | "carbs" | "fat" | "alcohol" | "macros";
export const FIELD_ORDER: readonly FoodField[] = ["name", "amount", "kcal", "protein", "carbs", "fat", "alcohol", "macros"];

/** "1,5" or "1.5" -> 1.5; "" -> null; anything else NaN. */
export function parseDecimal(text: string): number | null {
  const t = text.trim().replace(",", ".");
  if (t === "") return null;
  return /^\d*\.?\d+$|^\d+\.$/.test(t) ? Number(t) : Number.NaN;
}

export interface NutritionInput {
  name: string;
  amount: number | null;
  unit: FoodUnit;
  kcal: number | null;
  protein: number | null;
  carbs: number | null;
  fat: number | null;
  /** ADR 0022 F27: grams of alcohol; absent or null = none. */
  alcohol?: number | null;
}

/** S1 (ADR 0022 section 2): the fields that fail, by the server's `field` names. Control characters count as a bad name. */
export function validateNutrition(v: NutritionInput): Partial<Record<FoodField, true>> {
  const bad: Partial<Record<FoodField, true>> = {};
  if (codePoints(v.name) > 120 || /[\u0000-\u001f\u007f]/.test(v.name)) bad.name = true;
  const max = v.unit === "serving" ? 20 : 3000;
  if (v.amount === null || !Number.isFinite(v.amount) || v.amount <= 0 || v.amount > max) bad.amount = true;
  if (v.kcal === null || !Number.isFinite(v.kcal) || v.kcal < 0 || v.kcal > 3000) bad.kcal = true;
  for (const [k, x] of [["protein", v.protein], ["carbs", v.carbs], ["fat", v.fat]] as const) if (x !== null && (!Number.isFinite(x) || x < 0)) bad[k] = true;
  const alcohol = v.alcohol ?? null;
  // F27.2: finite, not negative, and 7 kcal a gram may not exceed the calories by more than the balance's tolerance
  if (alcohol !== null && (!Number.isFinite(alcohol) || alcohol < 0 || (!bad.kcal && v.kcal !== null && 7 * alcohol > v.kcal + Math.max(20, 0.15 * v.kcal)))) bad.alcohol = true;
  if (!bad.kcal && v.kcal !== null && v.protein !== null && v.carbs !== null && v.fat !== null && !bad.protein && !bad.carbs && !bad.fat && !bad.alcohol) {
    if (Math.abs(4 * v.protein + 4 * v.carbs + 9 * v.fat + 7 * (alcohol ?? 0) - v.kcal) > Math.max(20, 0.15 * v.kcal)) bad.macros = true;
  }
  return bad;
}

/** The server's `field` value (F1.3, plus the `proteinG` style of food.md) as a form field; null = not a known field. */
export function fieldOf(code: string | null): FoodField | null {
  if (!code) return null;
  const c = code.replace(/G$/, "");
  return (FIELD_ORDER as readonly string[]).includes(c) ? (c as FoodField) : null;
}

/** The word key of an INVALID_NUTRITION line under a field (food.md section 11). */
export function fieldErrorKey(field: FoodField, unit: FoodUnit): FoodKey {
  switch (field) {
    case "kcal":
      return "error.INVALID_NUTRITION.kcal";
    case "protein":
    case "carbs":
    case "fat":
      return "error.INVALID_NUTRITION.macro";
    case "alcohol":
      return "error.INVALID_NUTRITION.alcohol";
    case "macros":
      return "error.INVALID_NUTRITION.macros";
    case "amount":
      return unit === "serving" ? "error.INVALID_NUTRITION.amountServing" : "error.INVALID_NUTRITION.amount";
    case "name":
      return "error.INVALID_NUTRITION.name";
  }
}

// ---- OFF product amounts (food.md 4.5) ---------------------------------------------------------------------------------

/** Nutrition of `amount` of a product: per100 x amount / 100 (servings x servingG). Null where per-100 is unknown. */
export function productNutrition(per100: Per100, amount: number, unit: FoodUnit, servingG: number | null): { kcal: number | null; protein: number | null; carbs: number | null; fat: number | null; alcohol: number | null } {
  const base = unit === "serving" ? amount * (servingG ?? 0) : amount;
  const scale = (v: number | null | undefined) => (v === null || v === undefined ? null : (v * base) / 100);
  return { kcal: scale(per100.kcal), protein: scale(per100.proteinG), carbs: scale(per100.carbsG), fat: scale(per100.fatG), alcohol: scale(per100.alcoholG) };
}

/** Default amount: the serving when the product has one, else 100 g/ml. */
export const defaultAmount = (p: Pick<FoodProduct, "servingG" | "unit">): { amount: number; unit: FoodUnit } =>
  p.servingG !== null ? { amount: 1, unit: "serving" } : { amount: 100, unit: p.unit };

export const productUrl = (code?: string): string => (code ? `https://world.openfoodfacts.org/product/${encodeURIComponent(code)}` : "https://world.openfoodfacts.org");
export const LICENSE_URL = "https://opendatacommons.org/licenses/odbl/1-0/";

// ---- the day (food.md 2, 3) ----------------------------------------------------------------------------------------------

const counted = (e: FoodEntry): boolean => !e.hidden && !e.invalid;

/** What the day's total counts (ADR 0022 section 1) as entries: OpenCoach entries, else the visible Garmin items. */
export function countedEntries(day: FoodDay): FoodEntry[] {
  if (day.intakeSource === "GARMINCOACH") return day.entries.filter((e) => e.source !== "GARMIN" && counted(e));
  if (day.intakeSource === "GARMIN") return day.entries.filter((e) => e.source === "GARMIN" && counted(e));
  return [];
}

export interface SlotGroup {
  slot: FoodSlot;
  entries: FoodEntry[];
  planned: FoodDay["plannedMeals"];
  total: number | null;
}

/** ADR 0022 F35.5d: a planned meal that still waits to be eaten (not logged, not marked "Niet gegeten"). */
export const pendingPlanned = (p: FoodDay["plannedMeals"][number]): boolean => !p.logged && !p.skipped;

/** food.md 3.1: slots in fixed order, only where there is an entry or an unlogged planned meal (skipped ones too, F35.5b); invalid/hidden Garmin never here. */
export function slotGroups(day: FoodDay): SlotGroup[] {
  const shown = (e: FoodEntry) => (day.intakeSource === "GARMINCOACH" ? e.source !== "GARMIN" : e.source !== "GARMIN" || counted(e));
  return SLOTS.map((slot) => {
    const entries = day.entries.filter((e) => e.slot === slot && shown(e));
    const planned = day.plannedMeals.filter((p) => p.slot === slot && !p.logged);
    const total = entries.length === 0 ? null : entries.reduce((s, e) => s + (e.kcal ?? 0), 0);
    return { slot, entries, planned, total };
  }).filter((g) => g.entries.length > 0 || g.planned.length > 0);
}

/** food.md 7: GARMIN items that sit outside the total (visible while OpenCoach entries count) and the hidden/invalid ones. */
export function garminGroups(day: FoodDay): { notCounted: FoodEntry[]; hidden: FoodEntry[] } {
  const garmin = day.entries.filter((e) => e.source === "GARMIN");
  return {
    notCounted: day.intakeSource === "GARMINCOACH" ? garmin.filter(counted) : [],
    hidden: garmin.filter((e) => !counted(e)),
  };
}

// ---- F20 (D75): "Gisteren ... Ook vandaag" and the one-tap "+" -----------------------------------------------------------

/** Minutes after midnight from which a slot has started (food.md 4.2): Ontbijt always, Lunch 10:30, Tussendoor 15:00, Avondeten 17:00. */
const SLOT_START: Record<FoodSlot, number> = { BREAKFAST: 0, LUNCH: 10 * 60 + 30, SNACK: 15 * 60, DINNER: 17 * 60 };
export const slotStarted = (slot: FoodSlot, now: Date): boolean => now.getHours() * 60 + now.getMinutes() >= SLOT_START[slot];

/** A copyable entry (D75 section 5): not GARMIN, not hidden, not invalid. */
export const copyable = (e: FoodEntry): boolean => e.source !== "GARMIN" && !e.hidden && !e.invalid;

/** Today's slots that may offer "Ook vandaag": nothing shown in them, no unlogged planned or fixed meal, and the slot has started. */
export function sameCandidates(day: FoodDay, now: Date): FoodSlot[] {
  // F35.5d: a skipped planned meal is not pending, so it does not hold the slot
  const held = new Set(slotGroups(day).filter((g) => g.entries.length > 0 || g.planned.some(pendingPlanned)).map((g) => g.slot));
  for (const e of day.entries) if (!e.hidden && !e.invalid) held.add(e.slot);
  return SLOTS.filter((s) => !held.has(s) && slotStarted(s, now));
}

/** Names of a meal for the row and the result line: row order, a repeated name once, 3 at most then "... en n andere". */
export function mealNames(f: F, entries: readonly { name: string }[]): string {
  const names = [...new Set(entries.map((e) => e.name.trim() || f("food.entry.unnamed")))];
  return names.length <= 3 ? joinList(names, f("estimate.namesAnd")) : f("food.macros.namesMore", { names: names.slice(0, 3).join(", "), n: names.length - 3 });
}

export interface SameRow {
  slot: FoodSlot;
  entries: FoodEntry[];
  /** Sum of the known kcal; null when none is known. */
  kcal: number | null;
}

/** The copy rows: for each candidate slot, yesterday's copyable entries of that slot (none = no row). */
export function sameRows(today: FoodDay, yesterday: FoodDay | null, now: Date): SameRow[] {
  if (yesterday === null) return [];
  return sameCandidates(today, now).flatMap((slot) => {
    const entries = yesterday.entries.filter((e) => e.slot === slot && copyable(e));
    if (entries.length === 0) return [];
    const known = entries.map((e) => e.kcal).filter((k): k is number => k !== null);
    return [{ slot, entries, kcal: known.length === 0 ? null : known.reduce((a, b) => a + b, 0) }];
  });
}

/** The `nova` key of a POST: absent when the item has none; `{group, source}` as read (N16); null when it has one this client does not read (N17). */
const novaPart = (nova: FoodRecentItem["nova"]): { nova?: Nova | null } => (nova == null ? {} : { nova: novaSent(nova) });

/** The POST body that adds a recent item again with its last amount, or null when that needs a screen (no kcal, F12.1 / F1.6). */
export function recentInput(r: FoodRecentItem, date: string, slot: FoodSlot): FoodEntryInput | null {
  if (r.kcal === null) return null;
  const base = { date, slot, name: capCodePoints(r.name, 120), amount: r.amount, unit: r.unit, kcal: r.kcal, proteinG: r.proteinG, carbsG: r.carbsG, fatG: r.fatG };
  if (r.source === "OFF") {
    if (r.productCode === null) return null;
    return { ...base, source: "OFF", productCode: r.productCode, ...(r.portion && r.count ? { portion: r.portion, count: r.count } : {}) };
  }
  if (r.source === "OWN") {
    // F28.3: the "+" logs through the live own product; its numbers are the server's (the values here are ignored)
    if (r.ownProductId == null || (r.unit !== "g" && r.unit !== "ml")) return null;
    return { ...base, source: "OWN", ownProductId: r.ownProductId, ...(r.portion && r.count ? { portion: r.portion, count: r.count } : {}) };
  }
  if (r.source === "MEALIE") {
    if (r.recipeId === null) return null;
    return { ...base, source: "MEALIE", unit: "serving", proteinG: null, carbsG: null, fatG: null, recipeId: r.recipeId, servings: r.amount };
  }
  if (r.source === "ESTIMATE") {
    // ADR 0041 (review W1): the item's micros for the amount it is added with, following the kcal (same kcal and amount: as they are)
    const micros = followKcal(r.micros, r.kcal, r.kcal, r.amount, r.unit, r.amount, r.unit);
    // ADR 0042 N16/N18: the item's `{group, source}` as it is (a USER choice stays USER); a source this client does not know goes as null
    return { ...base, source: "ESTIMATE", ...(micros ? { micros } : {}), ...novaPart(r.nova), ...(r.portion && r.count ? { portion: r.portion, count: r.count } : {}) };
  }
  if (r.source === "QUICK") return { ...base, source: "QUICK", amount: 1, unit: "serving", ...novaPart(r.nova) };
  return null;
}

/**
 * F29 "meal first": items whose `slots` contain the picked meal come first, then the rest; both groups keep the
 * server's order. `index` is the position in the server's list. `label` (ADR 0022 F29.6/7 as superseded: "Andere
 * maaltijden") is true when a meal is picked, the rest has items and at least one item carries meals (an older
 * server never labels); with an empty `mine` the label sits at the top. No meal picked, or no `slots` anywhere: one
 * group in the server's order (`rest` empty), no label.
 */
export type MealRow = { item: FoodRecentItem; index: number };
export function mealFirst(items: FoodRecentItem[], slot: FoodSlot | null): { mine: MealRow[]; rest: MealRow[]; label: boolean } {
  const rows = items.map((item, index) => ({ item, index }));
  const meals = items.some((r) => (r.slots ?? []).length > 0);
  if (slot === null || !meals) return { mine: rows, rest: [], label: false };
  const mine = rows.filter((r) => (r.item.slots ?? []).includes(slot));
  const rest = rows.filter((r) => !(r.item.slots ?? []).includes(slot));
  return { mine, rest, label: rest.length > 0 };
}

/** True when a counted entry lacks protein, carbs or fat (the named foot line, F19.3). */
export const hasUnknownMacros = (day: FoodDay): boolean => countedEntries(day).some((e) => e.proteinG === null || e.carbsG === null || e.fatG === null);

export type MacroName = "protein" | "carbs" | "fat";

/** The macros an entry does not know, in the order eiwit, koolhydraten, vet. */
export function missingMacros(e: { proteinG: number | null; carbsG: number | null; fatG: number | null }): MacroName[] {
  const out: MacroName[] = [];
  if (e.proteinG === null) out.push("protein");
  if (e.carbsG === null) out.push("carbs");
  if (e.fatG === null) out.push("fat");
  return out;
}

/** "a", "a en b", "a, b en c" (`word` = estimate.namesAnd, or food.macros.or). */
export const joinList = (items: string[], word: string): string => (items.length < 2 ? items.join("") : `${items.slice(0, -1).join(", ")} ${word} ${items[items.length - 1]}`);

const macroWords = (f: F, macros: MacroName[], word: string): string => joinList(macros.map((m) => f(`food.macro.${m}`)), word);

/** F19.2: the marker on line 2 of a counted entry with an unknown macro; null when all are known or the entry does not count. */
export function entryMacroNote(f: F, e: FoodEntry): string | null {
  if (!counted(e)) return null;
  const missing = missingMacros(e);
  if (missing.length === 0) return null;
  if (missing.length === 3) return f("food.entry.note.kcalOnly");
  return f("food.entry.note.unknown", { macros: macroWords(f, missing, f("estimate.namesAnd")) });
}

type MacroValues = { proteinG: number | null; carbsG: number | null; fatG: number | null };

/** F34.6a: the item variant of {@link entryMacroNote} (a fixed-meal item counts always); null when all three macros are known. */
export function itemMacroNote(f: F, item: MacroValues): string | null {
  const missing = missingMacros(item);
  if (missing.length === 0) return null;
  if (missing.length === 3) return f("food.entry.note.kcalOnly");
  return f("food.entry.note.unknown", { macros: macroWords(f, missing, f("estimate.namesAnd")) });
}

/** F19.1: the slot's protein, carbs and fat parts ("Eiwit 18 g", "koolhydraten 62 g", ...): raw sums of the counted entries, rounded once. */
export function slotMacroParts(f: F, day: FoodDay, entries: FoodEntry[]): string[] {
  const countedIds = new Set(countedEntries(day).map((e) => e.id));
  const mine = entries.filter((e) => countedIds.has(e.id));
  const sum = (pick: (e: FoodEntry) => number | null): number | null => {
    const known = mine.map(pick).filter((v): v is number => v !== null);
    return known.length === 0 ? null : known.reduce((a, b) => a + b, 0);
  };
  const parts = [
    ["food.part.protein", sum((e) => e.proteinG)],
    ["food.part.carbs", sum((e) => e.carbsG)],
    ["food.part.fat", sum((e) => e.fatG)],
    ["food.part.alcohol", sum((e) => e.alcoholG ?? null)],
  ] as const;
  // F27.6: alcohol only above 0 (null alcohol means none; it is never an unknown macro)
  const out = parts.flatMap(([key, v]) => (v === null || (key === "food.part.alcohol" && !(v > 0)) ? [] : [nb(f(key, { g: key === "food.part.alcohol" ? alcoholN(v) : gramsN(v) }))]));
  return out.length === 0 ? [] : [upperFirst(out[0]), ...out.slice(1)];
}

/** F19.3: "Van A en B kennen we eiwit of vet niet, ..."; null when every counted entry knows its macros. Names in page order, once each. */
export function unknownMacrosLine(f: F, day: FoodDay): string | null {
  const countedIds = new Set(countedEntries(day).map((e) => e.id));
  const missing = slotGroups(day).flatMap((g) => g.entries).filter((e) => countedIds.has(e.id) && missingMacros(e).length > 0);
  if (missing.length === 0) return null;
  const names = [...new Set(missing.map((e) => e.name.trim() || f("food.entry.unnamed")))];
  const union = (["protein", "carbs", "fat"] as const).filter((m) => missing.some((e) => missingMacros(e).includes(m)));
  const and = f("estimate.namesAnd");
  const joined = names.length <= 3 ? joinList(names, and) : f("food.macros.namesMore", { names: names.slice(0, 3).join(", "), n: names.length - 3 });
  if (names.length === 1) return f("food.macros.unknownNamed.one", { name: joined, macros: macroWords(f, union, and) });
  return f("food.macros.unknownNamed.other", { names: joined, macros: macroWords(f, union, f("food.macros.or")) });
}

export interface Lede {
  head: string;
  tail: string | null;
}

/** food.md 3.3: the day page's lede per state. */
export function dayLede(f: F, day: FoodDay, isToday: boolean): Lede {
  const hasIntake = day.intakeSource !== "NONE";
  const eaten = kcalN(day.totals.kcal);
  const target = day.target?.kcal ?? null;
  if (!isToday) {
    const tail = target === null ? null : f("food.lede.pastTail", { target: kcalN(target) });
    return { head: hasIntake ? f("food.lede.eaten", { kcal: eaten }) : f("food.lede.nothingPast"), tail };
  }
  if (target === null) return { head: hasIntake ? f("food.lede.eaten", { kcal: eaten }) : f("food.lede.nothing"), tail: null };
  if (!hasIntake || day.remaining === null) return { head: f("food.lede.start", { kcal: kcalN(target) }), tail: f("food.lede.startTail") };
  const left = Math.round(day.remaining.kcal);
  if (left > 0) return { head: f("food.lede.left", { kcal: kcalN(left) }), tail: f("food.lede.leftTail") };
  const tail = f("food.lede.eatenTail", { eaten });
  return left < 0 ? { head: f("food.lede.over", { kcal: kcalN(-left) }), tail } : { head: f("food.lede.atTarget"), tail };
}

/** food.md 3.1 macro line: "Eiwit 96 van 144 g · koolhydraten 150 g · vet 48 g"; null parts drop out; null = no line. */
export function macroLine(f: F, day: FoodDay): string | null {
  const t = day.totals;
  const targetProtein = day.target?.proteinG ?? null;
  const targetCarbs = day.target?.carbs?.g ?? null;
  if (day.intakeSource === "NONE") {
    const none: string[] = [];
    if (targetProtein !== null) none.push(f("food.macros.proteinTarget", { g: gramsN(targetProtein) }));
    if (targetCarbs !== null) none.push(f("food.macros.carbsTarget", { g: gramsN(targetCarbs) }));
    return none.length === 0 ? null : upperFirst(f("food.macros.line", { protein: none[0], carbs: none[1] }));
  }
  const parts: string[] = [];
  if (t.proteinG !== null) parts.push(targetProtein !== null ? f("food.macros.proteinOfTarget", { g: gramsN(t.proteinG), target: gramsN(targetProtein) }) : f("food.part.protein", { g: gramsN(t.proteinG) }));
  if (t.carbsG !== null) parts.push(targetCarbs !== null ? f("food.macros.carbsOfTarget", { g: gramsN(t.carbsG), target: gramsN(targetCarbs) }) : f("food.part.carbs", { g: gramsN(t.carbsG) }));
  if (t.fatG !== null) parts.push(f("food.part.fat", { g: gramsN(t.fatG) }));
  if ((t.alcoholG ?? 0) > 0) parts.push(f("food.part.alcohol", { g: alcoholN(t.alcoholG ?? 0) })); // F27.6: only above 0
  if (parts.length === 0) return null;
  return upperFirst(f("food.macros.line", { protein: parts[0], carbs: parts[1], fat: parts[2], alcohol: parts[3] }));
}

/** food.md 2: the Vandaag row value; null when the day is not loaded. */
export function rowValue(f: F, day: FoodDay): string {
  const parts = rowParts(f, day);
  if (day.target === null && day.intakeSource === "NONE") return parts[0];
  return f("food.row.line", { kcal: parts[0], protein: parts[1], carbs: parts[2] });
}

/**
 * D76: the Vandaag row value as its parts (kcal, then protein and carbs where known), never a split string. Carbs live
 * inside the kcal budget, so the carb part is left out once `remaining.kcal` is 0 or below ("nog 90 g koolhydraten" next to
 * "boven je doel" would ask for more food).
 */
export function rowParts(f: F, day: FoodDay): string[] {
  const t = day.totals;
  const some = (...parts: (string | null)[]): string[] => parts.filter((p): p is string => p !== null);
  if (day.target === null) {
    if (day.intakeSource === "NONE") return [f("food.row.nothing")];
    return some(f("food.row.eaten", { kcal: kcalN(t.kcal) }), t.proteinG === null ? null : f("food.row.protein", { g: gramsN(t.proteinG) }));
  }
  if (day.intakeSource === "NONE" || day.remaining === null) {
    const p = day.target.proteinG;
    const c = day.target.carbs?.g ?? null;
    return some(f("food.row.target", { kcal: kcalN(day.target.kcal) }), p === null ? null : f("food.row.protein", { g: gramsN(p) }), c === null ? null : f("food.row.carbs", { g: gramsN(c) }));
  }
  const left = Math.round(day.remaining.kcal);
  const kcal = left > 0 ? f("food.row.left", { kcal: kcalN(left) }) : left === 0 ? f("food.row.atTarget") : f("food.row.over", { kcal: kcalN(-left) });
  const rp = day.remaining.proteinG;
  // The rounded grams decide, like the app: 0.3 g left is "genoeg", never "nog 0 g".
  const protein = rp === null ? null : Math.round(rp) > 0 ? f("food.row.proteinLeft", { g: gramsN(rp) }) : f("food.row.proteinDone");
  const rc = day.remaining.carbsG ?? null;
  const carbs = left <= 0 || rc === null ? null : Math.round(rc) > 0 ? f("food.row.carbsLeft", { g: gramsN(rc) }) : f("food.row.carbsDone");
  return some(kcal, protein, carbs);
}

/** Meter geometry (food.md 3.1): scale 0..max(target, eaten); null without a target. */
export function meter(day: FoodDay): { fill: number; tick: number } | null {
  if (day.target === null) return null;
  const max = Math.max(day.target.kcal, day.totals.kcal, 1);
  return { fill: Math.min(1, day.totals.kcal / max), tick: day.target.kcal / max };
}

// ---- target page (food.md 8, 9) -----------------------------------------------------------------------------------------

export const paceText = (pace: number): string => num(pace, 2, 1);

/** The floor row: what the floor added to the sum of expenditure - deficit + training (food.md 8.1). */
export const floorExtra = (t: { kcal: number; expenditureKcal: number; deficitKcal: number; trainingAdjustKcal: number; longSpreadKcal?: number; surplusKcal?: number }): number =>
  Math.round(t.kcal - (t.expenditureKcal - t.deficitKcal - (t.longSpreadKcal ?? 0) + (t.surplusKcal ?? 0) + t.trainingAdjustKcal));

/** F23: a profile of an older server has no direction: pace 0 was "hold", anything else was losing. null = not chosen. */
export const directionOf = (p: { weightDirection?: WeightDirection | null; weightPaceKgPerWeek: number }): WeightDirection | null =>
  p.weightDirection === undefined ? (p.weightPaceKgPerWeek === 0 ? "HOLD" : "LOSE") : p.weightDirection;

/** F23: the allowed paces per direction and the default a switch pre-selects (the server's rule). */
export const PACES_BY_DIRECTION: Record<WeightDirection, readonly WeightPace[]> = { LOSE: [0.25, 0.5, 0.75], HOLD: [0], GAIN: [0.25, 0.5] };
export const DEFAULT_PACE: Record<WeightDirection, WeightPace> = { LOSE: 0.5, HOLD: 0, GAIN: 0.25 };

/** F23 (D77 section 3): LOSE reached when avg7 <= goal, GAIN when avg7 >= goal; a goal on the far side counts as reached. */
export function goalReached(direction: WeightDirection | null, avg7: number | null, goal: number | null): boolean {
  if (avg7 === null || goal === null) return false;
  return direction === "LOSE" ? avg7 <= goal : direction === "GAIN" ? avg7 >= goal : false;
}

/** F23: the direction word with its pace ("Aankomen, 0,5 kg per week"), "Gewicht houden", or "Nog niet gekozen" (null). */
export function directionValue(f: F, direction: WeightDirection | null, pace: number): string {
  if (direction === null) return f("profile.direction.unset");
  return direction === "HOLD" ? f("profile.direction.HOLD") : nb(f(`profile.direction.${direction}`, { kg: paceText(pace) }));
}

/** F23 (D77 section 4): the 7-day sentence; the server decides whether it shows. |kcal| < 100 is "about even"; fewer than 7 counted days adds the tail. */
export function weekLine(f: F, wb: WeekBalance): string {
  const abs = Math.abs(wb.kcal);
  const head = abs < 100 ? f("food.week.even") : wb.kcal < 0 ? f("food.week.under", { kcal: kcalN(abs) }) : f("food.week.over", { kcal: kcalN(abs) });
  return nb(`${head}${wb.countedDays < 7 ? ` ${f("food.week.days", { n: wb.countedDays })}` : ""}.`);
}

/**
 * ADR 0033 section 5.4: the target's source when this client has words for it, else null. An unknown source (a newer
 * server) reads as NONE: a missing word is never shown.
 */
export function knownSource(target: { source: string } | null | undefined): "GARMIN" | "ADAPTIVE" | "BODY" | null {
  const s = target?.source;
  return s === "GARMIN" || s === "ADAPTIVE" || s === "BODY" ? s : null;
}

/** Complete days within the 28 days that end on the newest history day. */
export function completeDays28(days: TargetHistoryDay[]): number {
  if (days.length === 0) return 0;
  const from = addDays(days[days.length - 1].date, -27);
  return days.filter((d) => d.complete && d.date >= from).length;
}

/** ISO week number of a calendar date. */
export function isoWeekNumber(date: string): number {
  const [y, m, d] = date.split("-").map(Number);
  const t = Date.UTC(y, m - 1, d);
  const thursday = t + (3 - ((new Date(t).getUTCDay() + 6) % 7)) * 86_400_000;
  const jan1 = Date.UTC(new Date(thursday).getUTCFullYear(), 0, 1);
  return Math.floor((thursday - jan1) / 86_400_000 / 7) + 1;
}

const isoWeekKey = (date: string): string => {
  const [y, m, d] = date.split("-").map(Number);
  const t = Date.UTC(y, m - 1, d);
  const thursday = t + (3 - ((new Date(t).getUTCDay() + 6) % 7)) * 86_400_000;
  return `${new Date(thursday).getUTCFullYear()}-${isoWeekNumber(date)}`;
};

export interface WeekSummary {
  week: number;
  complete: number;
  meanIntake: number | null;
  meanTarget: number | null;
}

/** The (up to) 8 ISO weeks of the history for the visually hidden list: mean intake over complete days, mean target. */
export function weekSummaries(days: TargetHistoryDay[], weeks = 8): WeekSummary[] {
  const groups = new Map<string, TargetHistoryDay[]>();
  for (const d of days) {
    const k = isoWeekKey(d.date);
    groups.set(k, [...(groups.get(k) ?? []), d]);
  }
  const mean = (xs: number[]) => (xs.length === 0 ? null : xs.reduce((a, b) => a + b, 0) / xs.length);
  return [...groups.values()]
    .slice(-weeks)
    .map((g) => {
      const done = g.filter((d) => d.complete && d.intakeKcal !== null);
      const targets = (done.length > 0 ? done : g).flatMap((d) => (d.targetKcal === null ? [] : [d.targetKcal]));
      return { week: isoWeekNumber(g[0].date), complete: done.length, meanIntake: mean(done.map((d) => d.intakeKcal as number)), meanTarget: mean(targets) };
    });
}

/** The history chart's days: today (the newest, still running) is not plotted. */
export const chartDays = (days: TargetHistoryDay[], today: string | null): TargetHistoryDay[] => (today ? days.filter((d) => d.date < today) : days);

// ---- write errors (food.md 11, ADR 0022 section 7) ---------------------------------------------------------------------

export interface WriteError {
  /** One line above the commit (INVALID_SOURCE, an unknown field, "Niet opgeslagen"). */
  general: string | null;
  /** INVALID_NUTRITION lines under the field the server named. */
  fields: Partial<Record<FoodField, string>>;
  /** ENTRY_NOT_FOUND: the editor closes and the day is read again. */
  gone?: true;
}

/** Maps a failed POST/PATCH to the words of food.md section 11; any other failure is "Niet opgeslagen". */
export function writeError(e: unknown, f: F, unit: FoodUnit): WriteError {
  if (e instanceof ApiError && e.status === 400 && e.code === "INVALID_NUTRITION") {
    const field = fieldOf(e.field);
    return field ? { general: null, fields: { [field]: f(fieldErrorKey(field, unit)) } } : { general: f("error.INVALID_NUTRITION"), fields: {} };
  }
  if (e instanceof ApiError && e.code === "INVALID_SOURCE") return { general: f("error.INVALID_SOURCE"), fields: {} };
  if (e instanceof ApiError && e.code === "ENTRY_NOT_FOUND") return { general: f("error.ENTRY_NOT_FOUND"), fields: {}, gone: true };
  return { general: f("food.saveFailed"), fields: {} };
}

/** Client-side S1 result as the same shape of lines (nothing was sent). */
export function validationLines(bad: Partial<Record<FoodField, true>>, f: F, unit: FoodUnit): Partial<Record<FoodField, string>> {
  return Object.fromEntries((Object.keys(bad) as FoodField[]).map((k) => [k, f(fieldErrorKey(k, unit))]));
}

/** A number as text for an input: locale decimal comma, no grouping, at most one decimal. */
export const numField = (n: number | null): string => (n === null ? "" : n.toLocaleString(activeLocale(), { useGrouping: false, maximumFractionDigits: 1 }));

/** A logged count as text: a saved meal at 0,125 portions can leave a count of up to 4 decimals; it shows at most 2 (0,13). */
export const countField = (n: number): string => n.toLocaleString(activeLocale(), { useGrouping: false, maximumFractionDigits: 2 });

/** food.amount.preview: "180 kcal · eiwit 9 g · koolhydraten 6 g · vet 15 g"; unknown parts drop out and the rest move up. */
export function previewText(f: F, n: { kcal: number | null; protein: number | null; carbs: number | null; fat: number | null; alcohol?: number | null }): string {
  const parts = [
    n.kcal === null ? null : f("food.kcal", { n: kcalN(n.kcal) }),
    n.protein === null ? null : f("food.part.protein", { g: gramsN(n.protein) }),
    n.carbs === null ? null : f("food.part.carbs", { g: gramsN(n.carbs) }),
    n.fat === null ? null : f("food.part.fat", { g: gramsN(n.fat) }),
    (n.alcohol ?? 0) > 0 ? f("food.part.alcohol", { g: alcoholN(n.alcohol ?? 0) }) : null, // F27.6: only above 0
  ].filter((p): p is string => p !== null);
  return nb(f("food.amount.preview", { kcal: parts[0], protein: parts[1], carbs: parts[2], fat: parts[3], alcohol: parts[4] }));
}

/** The line for a failed Open Food Facts product read (food.md 4.4), also when the amount editor loads a product (F12.2). */
export function offErrorKey(e: unknown): FoodKey {
  if (e instanceof ApiError && e.code === "PRODUCT_NOT_FOUND") return "error.PRODUCT_NOT_FOUND";
  if (e instanceof ApiError && (e.code === "FOOD_RATE_LIMIT" || e.status === 429)) return "error.FOOD_RATE_LIMIT";
  return "error.FOOD_SOURCE_UNAVAILABLE";
}
