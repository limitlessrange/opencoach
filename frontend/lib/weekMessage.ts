// ADR 0051 sections 3 and 6.3 (help with planning, step 2): the pure rules of the one message about the week on Vandaag.
import type { PlannedWorkout, WeekMessage, WeekPlanInfo, WeekResponse } from "@/lib/api";
import { addDays, localToday } from "@/lib/dates";
import { activeLocale } from "@/lib/i18n";
import { sessionPassed } from "@/lib/planWeek";
import { NBSP } from "@/lib/planning";
import { wholeRange } from "@/lib/rangeText";
import { weekdayLong } from "@/lib/status";

/** What stands on Vandaag: the message itself, or the line after an answer. */
export type MessageFace = "open" | "taken" | "skipped";
/** H22: next week's message stands under the verdict (Sunday), this week's in the next-step place (Monday). */
export type MessagePlace = "sunday" | "monday";
export interface ServedMessage {
  place: MessagePlace;
  face: MessageFace;
  message: WeekMessage;
  week: WeekResponse;
}

const FACES: Readonly<Record<string, MessageFace>> = { OPEN: "open", TAKEN: "taken", SKIPPED: "skipped" };

/** The table of section 6.3: which face a week's message has, null when there is none or one this client does not know. */
export function faceOf(week: WeekResponse | null): MessageFace | null {
  const m = week?.message;
  if (!week || !m) return null;
  if (m.kind === "PROPOSAL") {
    if (typeof m.planId !== "number") return null;
    const face = Object.hasOwn(FACES, m.state) ? FACES[m.state] : null;
    // an OPEN proposal is always about the served draft (I5): without it there are no rows and no text to decide on
    return face === "open" && week.draft?.id !== m.planId ? null : face;
  }
  if (m.state !== "OPEN") return null;
  if (m.kind === "FIXED") return (m.fixedCount ?? 0) >= 1 ? "open" : null;
  return m.kind === "EMPTY" || m.kind === "PAUSE" ? "open" : null;
}

/** The message the server sends now, and its place: next week's on a Sunday, this week's on a Monday. */
export function servedMessage(week: WeekResponse, next: WeekResponse | null): ServedMessage | null {
  for (const [w, place] of [[next, "sunday"], [week, "monday"]] as const) {
    const face = faceOf(w);
    if (w && face) return { place, face, message: w.message as WeekMessage, week: w };
  }
  return null;
}

/** The plan the message is about: the draft while it is open, the accepted one once it is taken. */
export const messagePlan = (week: WeekResponse, message: WeekMessage): WeekPlanInfo | null =>
  message.planId === null ? null : ([week.draft, week.accepted].find((p) => p?.id === message.planId) ?? null);

/** `now` = the browser's clock, `today` = the page's served day. A page still open on a later day counts by the later one. */
export type MessageClock = { now: Date; today: string };
const dayNow = (c: MessageClock): string => {
  const local = localToday(c.now);
  return local > c.today ? local : c.today;
};

export type MessageRow = { date: string; item: PlannedWorkout };

/** H20/H22: the week's sessions, without the ones of today that are over (and of a day that has gone, on a page still open). */
export function messageRows(week: WeekResponse, clock: MessageClock): MessageRow[] {
  const today = dayNow(clock);
  return week.days.flatMap((d) => (d.date < today ? [] : d.workouts.filter((x) => d.date !== today || !sessionPassed(x, { now: clock.now, today })).map((item) => ({ date: d.date, item }))));
}

/** H23: the first session still to do that is not over. */
export const firstAhead = (week: WeekResponse, clock: MessageClock): MessageRow | null => messageRows(week, clock).find((r) => r.item.status === "PLANNED") ?? null;

/** Meals the plan brings (they go to Mealie when it is taken); a fixed meal of the profile is not one of them. */
export const planMeals = (week: WeekResponse): number => week.days.reduce((n, d) => n + d.meals.filter((m) => m.fixed !== true).length, 0);

/** H29: a session was made easier because of an open sore spot. */
export const easedForSpot = (week: WeekResponse): boolean => week.days.some((d) => d.workouts.some((x) => x.adjustedBy.includes("G3")));

/** "vandaag", "morgen", else the full weekday; as it stands inside a sentence. */
export function dayWord(date: string, clock: MessageClock, words: { today: string; tomorrow: string }): string {
  const today = dayNow(clock);
  return date === today ? words.today.toLowerCase() : date === addDays(today, 1) ? words.tomorrow.toLowerCase() : weekdayLong(date);
}

export const capital = (s: string): string => s.charAt(0).toUpperCase() + s.slice(1);

/** "11 – 17 januari" is one whole; "28 december – 3 januari" may break after its dash (it is wider than a small page at a large text). */
export function longRange(from: string, to: string): string {
  const part = (date: string, options: Intl.DateTimeFormatOptions) => new Intl.DateTimeFormat(activeLocale(), { ...options, timeZone: "UTC" }).format(new Date(`${date}T12:00:00Z`)).replaceAll(" ", NBSP);
  const end = part(to, { day: "numeric", month: "long" });
  return from.slice(5, 7) === to.slice(5, 7) ? wholeRange(`${Number(from.slice(8))} – ${end}`) : `${part(from, { day: "numeric", month: "long" })}${NBSP}– ${end}`;
}

/** "maandag 11 januari", for a spoken row. */
export const spokenDate = (date: string): string => new Intl.DateTimeFormat(activeLocale(), { weekday: "long", day: "numeric", month: "long", timeZone: "UTC" }).format(new Date(`${date}T12:00:00Z`));

/**
 * A day and its time, and "om 18:00", never break apart (look section 2: everything may wrap except a day and a time). A dot stays with the
 * word before it, so "Van je coach · 18:05" breaks after the dot and no line starts with one.
 */
export const glueClock = (text: string): string => text.replace(/([^\s·]+) (\d{1,2}:\d{2})/g, `$1${NBSP}$2`).replaceAll(" ·", `${NBSP}·`);

/** The page is at its top (as the coach note, ADR 0027 section 6): only then may something be put in or taken away. */
export const atTop = (): boolean => window.scrollY <= 24;
