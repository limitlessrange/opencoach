// Pure wording for the morning check-in (ADR 0009 section 7 FollowUp): the question, the tag options, the answer words.
import { partName } from "@/components/body/body-parts";
import type { BodyAnswer, FollowUp, OnsetActivity, TagOption } from "@/lib/api";
import { addDays, localToday } from "@/lib/dates";
import { formatDayShort, formatWeekdayShort } from "@/lib/format";
import { activeLocale, T } from "@/lib/i18n";

export const ANSWERS: BodyAnswer[] = ["BETTER", "SAME", "WORSE", "GONE"];
/** The answer words in the active language (read on access, so a language switch needs no rebuild). */
export const ANSWER_WORD: Record<BodyAnswer, string> = {
  get BETTER() {
    return T().home.checkIn.answer.BETTER;
  },
  get SAME() {
    return T().home.checkIn.answer.SAME;
  },
  get WORSE() {
    return T().home.checkIn.answer.WORSE;
  },
  get GONE() {
    return T().home.checkIn.answer.GONE;
  },
};

const lowerFirst = (s: string) => s.charAt(0).toLowerCase() + s.slice(1);
const WEEKDAY = (iso: string) => new Date(`${iso}T12:00:00`).toLocaleDateString(activeLocale(), { weekday: "long" });

/** "after basketball" from the first onset activity, or null when none or it has neither name nor type. */
function cause(onset: OnsetActivity[]): string | null {
  const a = onset[0];
  const raw = a?.name ?? a?.typeKey;
  return raw ? raw.replace(/_/g, " ").toLowerCase() : null;
}

/** "Yesterday your lower back was sore (after basketball). Today?" */
export function followUpQuestion(f: FollowUp, today: string = localToday()): string {
  const t = T().home.followUps;
  const day = f.last.date === addDays(today, -1) ? t.yesterday : t.onDay(WEEKDAY(f.last.date));
  return t.question(day, lowerFirst(partName(f.part)), f.last.kind, cause(f.onsetAfter));
}

/** "Basketball, Wed 19:05" for a tag option. */
export const tagLabel = (t: TagOption) => {
  const when = `${formatWeekdayShort(t.startTimeLocal.slice(0, 10))} ${t.startTimeLocal.slice(11, 16)}`;
  const what = t.name ?? (t.typeKey ? t.typeKey.replace(/_/g, " ") : T().home.followUps.tagWorkout);
  return `${what.charAt(0).toUpperCase()}${what.slice(1)}, ${when}`;
};

/** Which activity, and how the words read: the direction follows from the answer (ADR 0009 ruling B3). */
export const TAG_LABEL: Record<BodyAnswer, string> = {
  get WORSE() {
    return T().home.checkIn.tag.WORSE;
  },
  get BETTER() {
    return T().home.checkIn.tag.BETTER;
  },
  get GONE() {
    return T().home.checkIn.tag.GONE;
  },
  get SAME() {
    return T().home.checkIn.tag.SAME;
  },
};

const dayDiff = (a: string, b: string) =>
  Math.round((Date.UTC(+a.slice(0, 4), +a.slice(5, 7) - 1, +a.slice(8, 10)) - Date.UTC(+b.slice(0, 4), +b.slice(5, 7) - 1, +b.slice(8, 10))) / 86_400_000);

/** "since Thu" (this week), "since 5 Nov" (older), "today". */
function sinceWord(since: string, today: string): string {
  const t = T().home.followUps;
  if (since === today) return t.sinceToday;
  return t.since(dayDiff(today, since) > 6 ? formatDayShort(since) : formatWeekdayShort(since));
}

/** The row's second line: "sore, moderate, since Thu". */
export function spotState(f: FollowUp, today: string): string {
  const h = T().home;
  return `${h.kind[f.last.kind]}, ${h.severity[f.last.severity]}, ${sinceWord(f.since, today)}`;
}
