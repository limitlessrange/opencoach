// "Gegeten en verbrand" on Gewicht (design D98 docs/design/v4/burned-eaten.md; ADR 0022 F37): every decision of the section in
// one pure module, so the component only draws. NO client arithmetic on the answer: a difference and a mean are fields of it
// (`balanceKcal`, `meanBalanceKcal`); the only numbers made here are the rounded ones for show and the length of a bar.
import type { TargetHistory, TargetHistoryDay, TargetHistoryWeek } from "@/lib/api";
import { addDays } from "@/lib/dates";
import { type F, kcalN, nb, upperFirst } from "@/lib/food";
import { DASH } from "@/lib/format";
import { activeLocale } from "@/lib/i18n";
import { rangeLabel } from "@/lib/planWeek";

/** food.week.even: a difference under 100 kcal either way is "about equal". */
export const EVEN_BELOW = 100;
const NBSP = String.fromCharCode(0xa0);

/** An absent field (an older server) reads as null. */
const known = (v: number | null | undefined): number | null => v ?? null;
const weeksOf = (h: TargetHistory): TargetHistoryWeek[] => [...(h.weeks ?? [])].sort((a, b) => a.from.localeCompare(b.from));

/**
 * Which of the two sections Gewicht shows (design 1): the answer holds a burned value, an eaten value and a week, and the mode
 * is not known to be without a Garmin (null = not known yet: the answer decides, the server knew it).
 */
export function showsBurned(history: TargetHistory, noGarmin: boolean | null): boolean {
  if (noGarmin === true) return false;
  return history.days.some((d) => known(d.burnedKcal) !== null) && history.days.some((d) => d.intakeKcal !== null) && weeksOf(history).length > 0;
}

/** The Monday of the week a calendar date is in. */
export function mondayOfDate(date: string): string {
  const dow = new Date(`${date}T00:00:00Z`).getUTCDay();
  return addDays(date, -((dow + 6) % 7));
}

/** Design 2: it opens on the week of "yesterday", the last day but one of the answer (on a Monday that is last week). */
export function defaultMonday(days: TargetHistoryDay[]): string | null {
  const yesterday = days.length >= 2 ? days[days.length - 2] : days[days.length - 1];
  return yesterday ? mondayOfDate(yesterday.date) : null;
}

/** The Monday on screen: the picked one while the answer still lists it, else the default week (a week gone from `weeks`). */
export function resolveMonday(picked: string | null, history: TargetHistory): string {
  const weeks = weeksOf(history);
  if (picked !== null && weeks.some((w) => w.from === picked)) return picked;
  const dflt = defaultMonday(history.days);
  if (dflt !== null && weeks.some((w) => w.from === dflt)) return dflt;
  return weeks[weeks.length - 1]?.from ?? dflt ?? "";
}

/** The neighbours of a week in `weeks`; null at an end (that button is hidden and keeps its width). */
export function neighbours(history: TargetHistory, monday: string): { prev: string | null; next: string | null } {
  const weeks = weeksOf(history);
  const i = weeks.findIndex((w) => w.from === monday);
  return { prev: i > 0 ? weeks[i - 1].from : null, next: i >= 0 && i < weeks.length - 1 ? weeks[i + 1].from : null };
}

export const weekOf = (history: TargetHistory, monday: string): TargetHistoryWeek | null => weeksOf(history).find((w) => w.from === monday) ?? null;

/** "Today" for this section only = the last day of the answer. */
export const lastDate = (history: TargetHistory): string | null => history.days[history.days.length - 1]?.date ?? null;

/** The days of a week that have a row: Monday first, up to the last day of the answer (days still to come get none). */
export function weekDays(history: TargetHistory, monday: string): TargetHistoryDay[] {
  const sunday = addDays(monday, 6);
  return history.days.filter((d) => d.date >= monday && d.date <= sunday);
}

/** Design 2 "Week label": the running week (holds the last day) and the one before name themselves; older weeks are the range alone. */
export function weekLabelParts(f: F, w: (key: "week.this") => string, history: TargetHistory, monday: string): { name: string | null; range: string } {
  const range = rangeLabel(monday, addDays(monday, 6));
  const last = lastDate(history);
  const running = last !== null && last >= monday && last <= addDays(monday, 6);
  const before = last !== null && last >= addDays(monday, 7) && last <= addDays(monday, 13);
  return { name: running ? w("week.this") : before ? f("burned.lastWeek") : null, range };
}

/** What the label says for speech: name and range joined by " · " (the stacked form shows the two on two lines, design 5). */
export const LABEL_SEP = nb(" · ");

export function weekLabel(f: F, w: (key: "week.this") => string, history: TargetHistory, monday: string): string {
  const { name, range } = weekLabelParts(f, w, history, monday);
  return name === null ? range : nb(`${name} · ${range}`);
}

/** The week in one sentence (design 2 "The week"): a lead with its tail, or only the few-days line. */
export type Mean = { kind: "lead"; lead: string; tail: string } | { kind: "few"; text: string };

const days = (text: string): string => text.replace(/(\d) (dagen|days)/g, `$1${NBSP}$2`).replace(/(\d) (van de 4|of the 4)/g, (_m, n: string, rest: string) => `${n}${NBSP}${rest.replaceAll(" ", NBSP)}`);

export function meanOf(f: F, week: TargetHistoryWeek | null): Mean | null {
  if (week === null) return null;
  const mean = week.meanBalanceKcal;
  if (mean === null) return { kind: "few", text: nb(days(f("burned.mean.few", { n: week.countedDays }))) };
  const n = week.countedDays;
  if (Math.abs(mean) < EVEN_BELOW) return { kind: "lead", lead: f("burned.mean.even"), tail: days(f("burned.mean.evenTail", { n })) };
  const lead = nb(f(mean < 0 ? "burned.mean.under" : "burned.mean.over", { kcal: kcalN(Math.abs(mean)) }));
  return { kind: "lead", lead, tail: days(f("burned.mean.tail", { n })) };
}

export type WordKind = "today" | "none" | "even" | "under" | "over" | "noFood" | "incomplete" | "noGarmin" | "waiting";

/** Design 2 "The word of a day", first match wins. */
export function wordKind(d: TargetHistoryDay, isToday: boolean): WordKind {
  const burned = known(d.burnedKcal);
  const balance = known(d.balanceKcal);
  if (isToday) return "today";
  if (d.intakeKcal === null && burned === null) return "none";
  if (balance !== null && Math.abs(balance) < EVEN_BELOW) return "even";
  if (balance !== null) return balance < 0 ? "under" : "over";
  if (d.intakeKcal === null) return "noFood";
  if (!d.complete) return "incomplete";
  if (burned === null) return "noGarmin";
  return "waiting";
}

/** The highest eaten or burned number of the whole answer: 100 % of a bar, so a length means the same in every week. */
export function barMax(history: TargetHistory): number {
  let max = 0;
  for (const d of history.days) max = Math.max(max, d.intakeKcal ?? 0, known(d.burnedKcal) ?? 0);
  return max;
}
const pct = (v: number | null, max: number): number | null => (v === null ? null : max <= 0 ? 0 : Math.min(100, (v / max) * 100));

/** Design 8: the reason an open day gives (and the button under it); only on a day before today. */
export type LogKind = "low" | "marked" | "confirmed";

/** "Which days": `logStatus` decides, on every day but the last one of the answer. ENOUGH, null and an absent field have no line. */
export function logLine(d: Pick<TargetHistoryDay, "logStatus">, isToday: boolean): LogKind | null {
  if (isToday) return null;
  switch (d.logStatus) {
    case "LOW":
      return "low";
    case "MARKED":
      return "marked";
    case "CONFIRMED":
      return "confirmed";
    default:
      return null;
  }
}

/** What the button of a line sends: "niet volledig" days say complete, a confirmed day takes it back. */
export const sendsOf = (log: LogKind): "complete" | "incomplete" => (log === "confirmed" ? "incomplete" : "complete");

/** Whether the server's answer already says what a failed save tried to send (a later read then ends the failure). */
export const saysSent = (d: Pick<TargetHistoryDay, "logStatus">, sends: "complete" | "incomplete"): boolean => d.logStatus === (sends === "complete" ? "CONFIRMED" : "MARKED");

export interface DayView {
  date: string;
  kind: WordKind;
  word: string;
  /** The two words with a difference are 15/21 640 ink; the rest 13/18 400 ink2. */
  strong: boolean;
  eaten: string;
  burned: string;
  eatenPct: number | null;
  burnedPct: number | null;
  eatenOpen: boolean;
  burnedOpen: boolean;
  /** A day opens with a `burnedKcal` or with a line of design 8; else it is plain text. */
  canOpen: boolean;
  /** The "Verbrand ..." lines (or noParts) only exist with a `burnedKcal`. */
  showParts: boolean;
  log: LogKind | null;
  /** The first line of an open day: only with a difference (0 = "Evenveel"). */
  first: string | null;
  /** The two lines of an open day, or null = the noParts line. */
  parts: { resting: string; active: string } | null;
  spoken: string;
}

/** "Maandag 7 december" (a part that starts a spoken sentence gets its capital). */
export const longDate = (date: string): string => upperFirst(new Date(`${date}T00:00:00Z`).toLocaleDateString(activeLocale(), { weekday: "long", day: "numeric", month: "long", timeZone: "UTC" }));
/** "ma 7": the date column. */
export const shortDate = (date: string): string => {
  const d = new Date(`${date}T00:00:00Z`);
  const opts = { timeZone: "UTC" } as const;
  return `${d.toLocaleDateString(activeLocale(), { ...opts, weekday: "short" }).replace(/\.$/, "")} ${d.getUTCDate()}`;
};

export function dayView(f: F, d: TargetHistoryDay, isToday: boolean, max: number): DayView {
  const burned = known(d.burnedKcal);
  const balance = known(d.balanceKcal);
  const resting = known(d.burnedRestingKcal);
  const active = known(d.burnedActiveKcal);
  const kind = wordKind(d, isToday);
  const log = logLine(d, isToday);
  const kcal = (v: number) => nb(f("food.kcal", { n: kcalN(v) }));
  const word =
    kind === "under" || kind === "over"
      ? nb(f(kind === "under" ? "burned.row.under" : "burned.row.over", { kcal: kcalN(Math.abs(balance as number)) }))
      : f(kind === "incomplete" ? "target.history.lane" : (`burned.row.${kind}` as "burned.row.today"));
  const first =
    balance === null
      ? null
      : balance === 0
        ? f("burned.day.equal")
        : nb(f(balance < 0 ? "burned.day.under" : "burned.day.over", { kcal: kcalN(Math.abs(balance)) }));
  const eatenPart = d.intakeKcal === null ? null : upperFirst(nb(f("burned.eaten", { kcal: kcalN(d.intakeKcal) })));
  const burnedPart = burned === null ? null : nb(f("burned.burned", { kcal: kcalN(burned) }));
  const figures = [eatenPart, burnedPart].filter((p): p is string => p !== null).join(", ");
  const tail = first ?? `${upperFirst(word)}.`;
  return {
    date: d.date,
    kind,
    word,
    strong: kind === "even" || kind === "under" || kind === "over",
    eaten: d.intakeKcal === null ? DASH : kcalN(d.intakeKcal),
    burned: burned === null ? DASH : kcalN(burned),
    eatenPct: pct(d.intakeKcal, max),
    burnedPct: pct(burned, max),
    eatenOpen: kind === "today" || kind === "incomplete",
    burnedOpen: kind === "today" || kind === "waiting",
    canOpen: burned !== null || log !== null,
    showParts: burned !== null,
    log,
    first,
    parts: resting !== null && active !== null ? { resting: kcal(resting), active: kcal(active) } : null,
    spoken: [`${longDate(d.date)}.`, figures ? `${figures}.` : "", tail].filter(Boolean).join(" "),
  };
}

/**
 * Design 5: stacked rows below 18rem of the section's own width, and with "Grote letters" below 26rem. `rem` is the root font size
 * in px (a person's browser setting scales it with the text); an unmeasured width (0) is not stacked.
 */
export function isStacked(width: number, rem: number, large: boolean): boolean {
  if (width <= 0) return false;
  return width < (large ? 26 : 18) * rem;
}
