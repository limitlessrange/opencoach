// ADR 0043 section 7: what the coach costs per month, as the words of cost.ts. Pure functions; the words are never typed here.
import type { CoachConnection, CoachCost } from "@/lib/api";
import { activeLocale, type Dict } from "@/lib/i18n";
import { fill } from "@/lib/planWords";

type Words = Dict["cost"]["words"];

/** 87 cents -> "0,87" (NL) / "0.87" (EN): always two decimals. */
const money = (n: number): string => n.toLocaleString(activeLocale(), { minimumFractionDigits: 2, maximumFractionDigits: 2 });

/** "2026-12-13" -> "13 december 2026" / "13 December 2026". */
const longDate = (iso: string): string =>
  new Intl.DateTimeFormat(activeLocale(), { day: "numeric", month: "long", year: "numeric", timeZone: "UTC" }).format(new Date(`${iso}T12:00:00Z`));

export interface CostView {
  /** The headline: the amount, "free" or the unknown sentence. */
  amount: string;
  /** The accessible name of the amount (a screen reader never reads the approximately sign); null = the text itself. */
  spoken: string | null;
  /** The lines under it, in order. */
  notes: string[];
}

/**
 * The lines of the summary row and of the form's live estimate. `hint`: the unknown-price sentence points to the form
 * ("Koppeling wijzigen"), so only the summary of a UI-managed connection shows it.
 */
export function costView(cost: CoachCost, words: Words, hint: boolean): CostView {
  const w = (key: keyof Words, vars?: Record<string, string | number>) => fill(words[key], vars);
  if (cost.state === "UNKNOWN_PRICE") return { amount: w("model.cost.unknown"), spoken: null, notes: hint ? [w("model.cost.unknownHint")] : [] };
  const notes: string[] = [];
  if (cost.basis === "MEASURED") {
    const days = cost.days ?? 1;
    notes.push(days === 1 ? w("model.cost.measuredNoteOne") : w("model.cost.measuredNote", { days }));
    if (days < 7) notes.push(w("model.cost.measuredEarly"));
  } else notes.push(w("model.cost.estimateNote"));
  if (cost.state === "LOCAL") return { amount: w("model.cost.free"), spoken: null, notes: [w("model.cost.local"), ...notes] };
  if (cost.priceSource === "USER") notes.push(w("model.cost.userPrice"));
  if (cost.priceSource === "ENV") notes.push(w("model.cost.envPrice"));
  notes.push(w("model.cost.prices", { date: longDate(cost.pricesAsOf), rate: money(cost.usdToEur) }));
  const eur = cost.eurPerMonth ?? 0;
  // #225: only a higher later amount is said (the sentence says "duurder"); equal to "below a cent" now and then is not higher.
  const next = cost.nextPrice;
  if (next && next.eurPerMonth > eur) notes.push(w("model.cost.nextPrice", { date: longDate(next.from), amount: money(next.eurPerMonth) }));
  if (eur === 0) return { amount: w("model.cost.belowCent"), spoken: null, notes };
  return { amount: w("model.cost.amount", { amount: money(eur) }), spoken: w("model.cost.spoken", { amount: money(eur) }), notes };
}

/** A price as the field shows it: the language's decimal separator, no grouping, at most 4 decimals. */
export const priceText = (n: number): string => n.toLocaleString(activeLocale(), { useGrouping: false, maximumFractionDigits: 4 });

export type PriceParse = { kind: "ok"; input: number | null; output: number | null } | { kind: "both" } | { kind: "invalid" };

const AMOUNT = /^\d+(?:[.,]\d{1,4})?$/;

/** ADR 0043 section 7: both empty = no user price; one empty = "both"; not a number with at most 4 decimals, or outside 0..1000 = "invalid". */
export function parsePrices(input: string, output: string): PriceParse {
  const a = input.trim();
  const b = output.trim();
  if (a === "" && b === "") return { kind: "ok", input: null, output: null };
  if (a === "" || b === "") return { kind: "both" };
  if (!AMOUNT.test(a) || !AMOUNT.test(b)) return { kind: "invalid" };
  const x = Number(a.replace(",", "."));
  const y = Number(b.replace(",", "."));
  if (x < 0 || x > 1000 || y < 0 || y > 1000) return { kind: "invalid" };
  return { kind: "ok", input: x, output: y };
}

/** The connection with nothing linked: no price, no cost. */
export const unlinked = (c: CoachConnection): CoachConnection => ({
  ...c, provider: "none", baseUrl: null, model: null, fallbackModel: null, providerName: null, apiKeySet: false, managedBy: null, lastCheck: null, price: null, cost: null,
});
