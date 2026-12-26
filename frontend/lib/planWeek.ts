// Pure helpers of the week planner screens (ADR 0021, design v4 week-coach.md). The backend decides everything about the
// plan; this file only does calendar arithmetic and picks words.
import type {
  CallLevel,
  CoachProposal,
  FixedSession,
  Integrations,
  PlanIntensity,
  PlannedKind,
  PlannedWorkout,
  ProposalWorkout,
  Weight,
  WeekDay,
  WeekPlanInfo,
  WeekResponse,
  Weekday,
} from "@/lib/api";
import { WEEKDAYS } from "@/lib/api";
import { addDays, localToday } from "@/lib/dates";
import { formatNumber } from "@/lib/format";
import { activeLocale } from "@/lib/i18n";
import { joinUnit, type W, type WordKey } from "@/lib/planWords";
import { wholeRange } from "@/lib/rangeText";
import { shortDate } from "@/lib/status";
import { weekRange } from "@/lib/week";

// ------------------------------------------------------------------ ISO weeks ("2026-W49")

const WEEK_ID = /^(\d{4})-W(\d{2})$/;
export const isWeekId = (s: string | null | undefined): s is string => !!s && WEEK_ID.test(s);

/** The Monday of an ISO week id. */
export function mondayOf(weekId: string): string {
  const m = WEEK_ID.exec(weekId);
  if (!m) throw new Error(`Not an ISO week: ${weekId}`);
  const jan4 = new Date(Date.UTC(Number(m[1]), 0, 4));
  const jan4Monday = (jan4.getUTCDay() + 6) % 7;
  const monday = new Date(Date.UTC(Number(m[1]), 0, 4 - jan4Monday + (Number(m[2]) - 1) * 7));
  return monday.toISOString().slice(0, 10);
}

/** The ISO week id of a calendar date. */
export function isoWeekId(date: string): string {
  const d = new Date(`${date}T00:00:00Z`);
  d.setUTCDate(d.getUTCDate() - ((d.getUTCDay() + 6) % 7) + 3); // the Thursday decides the ISO year
  const year = d.getUTCFullYear();
  const jan4 = new Date(Date.UTC(year, 0, 4));
  const week = 1 + Math.round(((d.getTime() - jan4.getTime()) / 86400000 - 3 + ((jan4.getUTCDay() + 6) % 7)) / 7);
  return `${year}-W${String(week).padStart(2, "0")}`;
}

export const weekAfter = (weekId: string, n = 1): string => isoWeekId(addDays(mondayOf(weekId), 7 * n));
export const weekNumber = (weekId: string): number => Number(WEEK_ID.exec(weekId)?.[2] ?? 0);

/** "30 nov – 6 dec", "7 – 13 dec": one unbreakable span, so a wrapped eyebrow breaks before it, never inside it (design review W11). */
export const rangeLabel = (from: string, to: string): string => wholeRange(weekRange(from, to));

const NBSP = "\u00a0";
/** A number and its unit or month never break apart: "7 dec" -> "7<nbsp>dec" (ADR 0021 section 10 notes, design review #14). */
export const noBreak = (text: string): string => text.replace(/(\d) (?=[\p{L}])/gu, `$1${NBSP}`);

/** "1 dec" with a no-break space: a date's day and month never split. */
export const shortDay = (date: string): string => noBreak(shortDate(date));

// ------------------------------------------------------------------ small mappings

const INTENSITY_STEP: Record<PlanIntensity, number> = { REST: 1, EASY: 2, NORMAL: 3, HARD: 4 };
export const intensityStep = (i: PlanIntensity): number => INTENSITY_STEP[i];
const CALL_STEP: Record<CallLevel, number> = { REST: 1, EASY: 2, NORMAL: 3, GO: 4 };
export const callStep = (l: CallLevel): number => CALL_STEP[l];

export const minutesOf = (hhmm: string): number => {
  const [h, m] = hhmm.split(":").map(Number);
  return (h || 0) * 60 + (m || 0);
};

/** The viewer's today, or the server's when a day carries the call (only today does). */
export const todayOf = (week: WeekResponse | null, local: string): string => week?.days.find((d) => d.callLevel !== null)?.date ?? local;

/** The plan the response shows: the draft (any status) while view=DRAFT, the accepted one for ACCEPTED, else none. */
export function shownPlan(week: WeekResponse): WeekPlanInfo | null {
  return week.view === "DRAFT" ? week.draft : week.view === "ACCEPTED" ? week.accepted : null;
}

// ------------------------------------------------------------------ workout words

export const kindWord = (w: W, kind: PlannedKind): string => w(`kind.${kind}`);
export const intensityWord = (w: W, i: PlanIntensity): string => w(`intensity.${i}`);
/**
 * The name of a workout. In a FALLBACK plan (R18/R20.1) only a profile fixed session keeps its user-entered title;
 * every other workout shows its `kind.*` word, so a server-made title is never shown as the coach's words.
 */
export const workoutName = (w: W, item: { title: string; kind: PlannedKind; fixed?: boolean }, fallback = false): string =>
  item.title.trim() && !(fallback && !item.fixed) ? item.title : kindWord(w, item.kind);
export const minutesWord = (w: W, n: number): string => noBreak(w("workout.minutes", { n: formatNumber(n) }));

/**
 * R32 (#96): a planned session of today (not done, skipped or moved) whose start + minutes has passed on the browser's clock.
 * One that ends after midnight has not passed today. `now` is passed in, never read here; `today` is the page's day: a page that
 * shows another day than the browser's says nothing (its clock is not that day's).
 */
export function sessionPassed(item: Pick<PlannedWorkout, "status" | "start" | "minutes">, clock: { now: Date; today: string }): boolean {
  return item.status === "PLANNED" && timeOver(item, clock);
}

/**
 * R37 (#277): start + minutes of a session of today has passed, whatever its status, by the rules of `sessionPassed`. From then
 * on Vandaag gives no advice for beforehand (the sign of its row).
 */
export function timeOver(item: Pick<PlannedWorkout, "start" | "minutes">, clock: { now: Date; today: string }): boolean {
  const { now, today } = clock;
  if (localToday(now) !== today) return false;
  const at = /^(\d{1,2}):(\d{2})$/.exec(item.start);
  if (!at) return false;
  const end = Number(at[1]) * 60 + Number(at[2]) + item.minutes;
  return end < 24 * 60 && now.getHours() * 60 + now.getMinutes() >= end;
}

/** Line 2 of a workout row: `{intensity} · {n} min[ · vaste training][ · {status.inline}]`. `passed`: R32, a planned session of today whose time is over. */
export function workoutLine(w: W, item: PlannedWorkout, passed = false): string {
  const inline = passed ? w("status.inline.PASSED") : item.status === "PLANNED" ? "" : w(`status.inline.${item.status}`);
  return w("workout.line", { intensity: intensityWord(w, item.intensity), minutes: minutesWord(w, item.minutes), fixed: item.fixed ? w("workout.fixed") : "", "status.inline": inline });
}

/** The adjusted line: first match wins G3 > G2 > G1/G5 > G7; other ids show nothing. */
export function adjustedLine(w: W, ids: string[]): string | null {
  if (ids.includes("G3")) return w("adjusted.spot");
  if (ids.includes("G2")) return w("adjusted.week");
  if (ids.includes("G1") || ids.includes("G5")) return w("adjusted.recovery");
  if (ids.includes("G7")) return w("adjusted.calendar");
  return null;
}

/** Weekday + date for a day head: "Di 1 dec" (weekday 640 in the UI, the date follows). */
export function dayHead(date: string): { weekday: string; date: string } {
  const d = new Date(`${date}T12:00:00Z`);
  const weekday = new Intl.DateTimeFormat(activeLocale(), { weekday: "short", timeZone: "UTC" }).format(d).replace(".", "");
  return { weekday: weekday.charAt(0).toUpperCase() + weekday.slice(1), date: shortDay(date) };
}

export function dayLong(date: string): string {
  const d = new Date(`${date}T12:00:00Z`);
  const text = new Intl.DateTimeFormat(activeLocale(), { weekday: "long", day: "numeric", month: "long", timeZone: "UTC" }).format(d);
  return text.charAt(0).toUpperCase() + text.slice(1);
}

/** "{day} " prefix words for a proposal outside Week: Vandaag / Morgen / "2 dec". */
export function relativeDay(w: W, date: string, today: string): string {
  return date === today ? w("day.today") : date === addDays(today, 1) ? w("day.tomorrow") : shortDay(date);
}

// ------------------------------------------------------------------ proposals (D39)

export interface ProposalLines {
  /** The new item, `[{day} ]{start} {name} · {intensity} · {n} min` (rest: the Rust word). */
  next: string;
  /** "in plaats van {old}" with only the changed old values, null when nothing is known to differ. */
  instead: string | null;
}

/** R44: "Vandaag" / "Morgen" / "do 3 dec" (weekday + date, no-break inside the date): the move list and the move card name days the same way. */
export function moveDay(w: W, date: string, today: string): string {
  return date === today || date === addDays(today, 1) ? relativeDay(w, date, today) : weekdayDate(date);
}

/** Inside a sentence only the relative words are lower-case ("in plaats van vandaag"); a weekday date keeps its case ("fri 4 Dec"). */
function lowerRelative(w: W, date: string, today: string): string {
  const s = moveDay(w, date, today);
  return date === today || date === addDays(today, 1) ? s.charAt(0).toLowerCase() + s.slice(1) : s;
}

/** "do 3 dec": weekday and date, the date's day and month never split. */
function weekdayDate(date: string): string {
  const d = new Date(`${date}T12:00:00Z`);
  const weekday = new Intl.DateTimeFormat(activeLocale(), { weekday: "short", timeZone: "UTC" }).format(d).replace(".", "");
  return `${weekday}${NBSP}${shortDay(date)}`;
}

/** One row of the day list: the label and, behind a relative word, the date ("Morgen" · "wo 2 dec"). */
export function moveRow(w: W, date: string, today: string): { date: string; label: string; sub: string | null } {
  const relative = date === today || date === addDays(today, 1);
  // the list's rows start with a capital like "Vandaag" and the page's day heads ("Do 3 dec"); the card's item line stays lower case
  const label = moveDay(w, date, today);
  return { date, label: relative ? label : label.charAt(0).toUpperCase() + label.slice(1), sub: relative ? weekdayDate(date) : null };
}

export function proposalLines(w: W, p: CoachProposal, opts: { showDay: boolean; today: string; fallback?: boolean; fixed?: boolean }): ProposalLines {
  const old: ProposalWorkout = p.workout;
  const c = p.change;
  const moved = c.date != null && c.date !== old.date;
  // R44: a move always names its new day (the card sits under the row of the OLD day), then "in plaats van" the old day
  const day = moved ? moveDay(w, c.date as string, opts.today) : opts.showDay ? relativeDay(w, old.date, opts.today) : "";
  const oldName = workoutName(w, { ...old, fixed: opts.fixed }, opts.fallback);
  const item = (start: string, name: string, intensity: string, minutes: string) => w("proposal.item", { day, start, name, intensity, minutes });
  if (c.rest) {
    const next = intensityWord(w, "REST");
    const oldItem = w("proposal.item", { start: old.start, name: oldName, intensity: intensityWord(w, old.intensity), minutes: minutesWord(w, old.minutes) });
    return { next: day ? `${day} ${next}` : next, instead: w("proposal.instead", { old: oldItem }) };
  }
  const kind = c.kind ?? old.kind;
  const kindChanged = kind !== old.kind;
  const start = c.start ?? old.start;
  const intensity = c.intensity ?? old.intensity;
  const minutes = c.minutes ?? old.minutes;
  const next = item(start, kindChanged ? kindWord(w, kind) : oldName, intensityWord(w, intensity), minutesWord(w, minutes));
  const changed: string[] = [];
  // inside a sentence the relative words are lower-case ("in plaats van vandaag"); "di 1 dec" already is
  if (moved) changed.push(lowerRelative(w, old.date, opts.today));
  if (start !== old.start) changed.push(old.start);
  if (kindChanged) changed.push(oldName);
  if (intensity !== old.intensity) changed.push(intensityWord(w, old.intensity));
  if (minutes !== old.minutes) changed.push(minutesWord(w, old.minutes));
  return { next, instead: changed.length ? w("proposal.instead", { old: changed.join(" · ") }) : null };
}

/** R5/D39: a FALLBACK proposal shows words for its trigger and ignores the server's `why`. */
const FALLBACK_TRIGGERS = ["T1", "T2", "T3", "T4"] as const;
/** R28.1: a FALLBACK proposal with a trigger without words (CHAT, or a future one) shows no reason line. */
export const proposalWhy = (w: W, p: CoachProposal): string => {
  if (p.trigger === "USER") return ""; // R44: the person's own move has no reason line
  if (p.source !== "FALLBACK") return p.why;
  const t = FALLBACK_TRIGGERS.find((x) => x === p.trigger);
  return t ? w(`proposal.fallback.${t}`) : "";
};
export const proposalTitle = (w: W, p: CoachProposal): string =>
  p.trigger === "USER" ? w("proposal.moveTitle") : p.source === "FALLBACK" ? w("proposal.titleFallback") : w("proposal.title");

// ------------------------------------------------------------------ move (R44.7)

/**
 * The days a planned session can move to (ADR 0021 R44.3/R44.7), as ISO dates in week order; `[]` = the row is not movable.
 * Movable: a plan row (`id > 0`, no occurrence, not a FIXED session: R44.10) of the ACCEPTED plan, PLANNED or MOVED, not REST, not yet started, with no
 * OPEN proposal on it. Targets: the plan week's days from today, never the item's own day, today only while the start is
 * still ahead, nothing past the plan week.
 */
export function moveTargets(week: WeekResponse, item: PlannedWorkout, now: Date, today: string = localToday(now)): string[] {
  if (week.view !== "ACCEPTED" || item.id <= 0 || item.occurrenceId != null || item.fixed) return [];
  if (item.status !== "PLANNED" && item.status !== "MOVED") return [];
  if (item.intensity === "REST") return [];
  const own = week.days.find((d) => d.workouts.some((x) => x.id === item.id));
  if (!own) return [];
  const clock = now.getHours() * 60 + now.getMinutes();
  const startAhead = minutesOf(item.start) > clock;
  if (own.date < today || (own.date === today && !startAhead)) return []; // started (or past)
  if (week.proposals.some((p) => p.workoutId === item.id && p.status === "OPEN")) return [];
  return week.days.map((d) => d.date).filter((date) => date !== own.date && date >= today && date <= week.to && (date !== today || startAhead));
}

// ------------------------------------------------------------------ eyebrow and lede (5.1)

export interface Lede {
  eyebrow: string;
  head: string;
  tail: string | null;
}

export function ledeOf(w: W, week: WeekResponse, opts: { isNext: boolean; coachOn: boolean }): Lede {
  const range = rangeLabel(week.from, week.to);
  const none = w("week.eyebrow.none", { n: weekNumber(week.week), range });
  const plan = shownPlan(week);
  if (week.view === "NONE" || plan === null) {
    // ADR 0025 A15: the empty line ("make a plan...") only when no day has items (fixed sessions, extras)
    const empty = !week.days.some((d) => d.workouts.length > 0);
    return { eyebrow: none, head: opts.isNext ? w("week.noneNext") : w("week.none"), tail: !empty ? null : opts.coachOn ? w("week.noneBody.coach") : w("week.noneBody.rules") };
  }
  if (week.view === "DRAFT") {
    if (plan.status === "GENERATING") return { eyebrow: none, head: opts.coachOn ? w("week.generating") : w("week.generatingRules"), tail: w("week.generatingNote") };
    if (plan.status === "FAILED") return { eyebrow: none, head: w("week.failed"), tail: null };
    const banner = week.accepted ? w("draft.bannerNew", { range }) : w("draft.banner", { range });
    if (plan.source === "FALLBACK") return { eyebrow: banner, head: w("fallback.focus"), tail: fallbackWhy(w, plan.fallbackReason) };
    return { eyebrow: banner, head: plan.focus, tail: null };
  }
  return { eyebrow: w("week.eyebrow.accepted", { range }), head: plan.source === "FALLBACK" ? w("fallback.focus") : plan.focus, tail: null };
}

export function fallbackWhy(w: W, reason: WeekPlanInfo["fallbackReason"]): string | null {
  return reason === "OFF" ? w("draft.fallback.off") : reason === "NOT_CONFIGURED" ? w("draft.fallback.notConfigured") : reason === "FAILED" ? w("draft.fallback.failed") : null;
}

// ------------------------------------------------------------------ the day strip (D36)

/** The shared time domain of the week's strips: 06:00-22:00 widened to whole hours for the profile window and workouts. */
export function stripDomain(days: WeekDay[], profile?: { earliest: string; latestEnd: string } | null): { from: number; to: number } {
  let from = 6 * 60;
  let to = 22 * 60;
  if (profile) {
    from = Math.min(from, minutesOf(profile.earliest));
    to = Math.max(to, minutesOf(profile.latestEnd));
  }
  for (const d of days)
    for (const x of d.workouts) {
      from = Math.min(from, minutesOf(x.start));
      to = Math.max(to, minutesOf(x.start) + x.minutes);
    }
  return { from: Math.floor(from / 60) * 60, to: Math.min(24 * 60, Math.ceil(to / 60) * 60) };
}

// ------------------------------------------------------------------ weight (D46)

export interface WeightWords {
  trend: string;
  goal: string | null;
  spoken: string;
}

/** `weight.steady` below 0.1 kg per week; `weight.atGoal` by the server's `goalReached`, else `weight.toGoal` with its `toGoalKg` (R35; none without them). */
export function weightWords(w: W, wt: Weight): WeightWords | null {
  if (wt.latestKg === null) return null;
  const kg = (n: number) => formatNumber(n, 1);
  const c = wt.changePerWeekKg;
  const trend = c === null ? w(noTrendKey(wt.noTrend)) : Math.abs(c) < 0.1 ? w("weight.steady") : c < 0 ? w("weight.down", { kg: kg(Math.abs(c)) }) : w("weight.up", { kg: kg(c) });
  let goal: string | null = null;
  if (wt.goalKg != null && wt.toGoalKg != null && wt.goalReached != null) {
    goal = wt.goalReached ? w("weight.atGoal", { goal: kg(wt.goalKg) }) : w("weight.toGoal", { kg: kg(wt.toGoalKg), goal: kg(wt.goalKg) });
  }
  const date = wt.latestDate ? longDay(wt.latestDate) : "";
  const spoken = [w("weight.spoken", { kg: kg(wt.latestKg), date }), trend, goal].filter(Boolean).join(" ");
  return { trend: joinUnit(trend), goal: goal ? joinUnit(goal) : null, spoken: joinUnit(spoken) };
}

/** ADR 0022 F24.10: the reason's own sentence; FEW, an unknown reason and an older server (none) keep `weight.noTrend`. */
function noTrendKey(reason: Weight["noTrend"]): WordKey {
  return reason === "SHORT" || reason === "NOISY" ? `weight.noTrend.${reason}` : "weight.noTrend";
}

function longDay(date: string): string {
  return new Intl.DateTimeFormat(activeLocale(), { day: "numeric", month: "long", timeZone: "UTC" }).format(new Date(`${date}T12:00:00Z`));
}

// ------------------------------------------------------------------ integrations

/** "10:30" for today, "28 nov, 10:30" for an earlier day (viewer's zone). */
export function updatedWhen(iso: string | null, now: Date = new Date()): string {
  if (!iso) return "—";
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return "—";
  const pad = (n: number) => String(n).padStart(2, "0");
  const time = `${pad(d.getHours())}:${pad(d.getMinutes())}`;
  const sameDay = d.getFullYear() === now.getFullYear() && d.getMonth() === now.getMonth() && d.getDate() === now.getDate();
  if (sameDay) return time;
  const day = new Intl.DateTimeFormat(activeLocale(), { day: "numeric", month: "short" }).format(d).replace(".", "");
  return `${noBreak(day)}, ${time}`;
}

export function feedErrorWord(w: W, code: string | null): string {
  if (code === "UNREACHABLE" || code === "NOT_ICS" || code === "TOO_LARGE") return w(`feed.error.${code}`);
  if (code === "HTTP_404" || code === "HTTP_401" || code === "HTTP_403") return w(`feed.error.${code}`);
  // R22: the stored link no longer decrypts; the host was never contacted and a retry will not help
  if (code === "RELINK") return w("feed.error.RELINK");
  // ADR 0023 R5/R7: the server refused the phone's push; not "niet bereikbaar"
  if (code === "PUSH_REJECTED") return w("feed.error.PUSH_REJECTED");
  const http = code ? /^HTTP_(\d+)$/.exec(code) : null;
  if (http) return w("feed.error.HTTP", { status: http[1] });
  return w("feed.error.UNREACHABLE");
}

/** The Koppelingen row value: "2 agenda's · Mealie", "Niet gekoppeld". */
export function linksValue(w: W, i: Integrations): string {
  const n = i.calendar.feeds.length;
  const calendars = n === 0 ? "" : n === 1 ? w("settings.linksValue.calendars.one") : w("settings.linksValue.calendars.other", { n });
  const mealie = i.mealie.configured ? w("settings.linksValue.mealie") : "";
  return calendars || mealie ? [calendars, mealie].filter(Boolean).join(" · ") : w("settings.linksValue.none");
}

/** "Di" / "Tue" for a fixed session's weekday (java.time names; the contract does not fix the encoding). */
export function weekdayLabel(day: Weekday, style: "short" | "long" = "short"): string {
  const monday = "2026-11-30";
  const date = new Date(`${addDays(monday, WEEKDAYS.indexOf(day))}T12:00:00Z`);
  const text = new Intl.DateTimeFormat(activeLocale(), { weekday: style, timeZone: "UTC" }).format(date).replace(".", "");
  return text.charAt(0).toUpperCase() + text.slice(1);
}

/** The sentence for `secretsReady=false`: a user can only ask the admin; the admin gets the words of the reason (R24.8). */
export function secretsMissingWords(w: W, reason: Integrations["secretsReason"], admin: boolean): string {
  if (!admin) return w("settings.secretsMissingUser");
  return reason === "INVALID_KEY_FILE" ? w("settings.secretsMissing.INVALID_KEY_FILE") : reason === "INVALID_ENV_KEY" ? w("settings.secretsMissing.INVALID_ENV_KEY") : w("settings.secretsMissing");
}

/** ADR 0022 F22 / D76: a fixed session of these kinds may last up to 300 min, every other kind up to 120. */
const LONG_KINDS: readonly string[] = ["RUN", "CYCLING", "SWIM", "WALK"];
export const MIN_SESSION_MINUTES = 10;
export const maxSessionMinutes = (kind: string): number => (LONG_KINDS.includes(kind) ? 300 : 120);

/**
 * The minutes stepper: 5 up to 120, 15 from 120 to 300 (D76); the result stays within 10 and the kind's maximum. An
 * off-step value (from a linked workout) snaps to the next step of the grid, as the app does: 118 → 120, 121 → 135.
 */
export function stepSessionMinutes(minutes: number, direction: 1 | -1, kind: string): number {
  const next =
    direction > 0
      ? minutes < 120
        ? Math.min(120, Math.floor(minutes / 5) * 5 + 5)
        : 120 + Math.floor((minutes - 120) / 15) * 15 + 15
      : minutes > 120
        ? Math.max(120, 120 + Math.ceil((minutes - 120) / 15) * 15 - 15)
        : Math.ceil(minutes / 5) * 5 - 5;
  return Math.min(maxSessionMinutes(kind), Math.max(MIN_SESSION_MINUTES, next));
}

/** One fixed session as `profile.fixedLine`. */
export const fixedLine = (w: W, s: FixedSession): string =>
  w("profile.fixedLine", { weekday: weekdayLabel(s.weekday), start: s.start, kind: kindWord(w, s.kind), intensity: intensityWord(w, s.intensity), minutes: minutesWord(w, s.minutes) });
