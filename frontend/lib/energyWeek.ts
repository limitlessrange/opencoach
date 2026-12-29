// Pure helpers of "Terugkijken" (ADR 0034 section 23, design docs/design/ux/2026-12-28-energy-week.md): the place of a point on the time axis,
// the line over seven days, which sentence hangs on what (design 7), the twelve weeks and the pushing apart of numbers. The clients keep no
// arithmetic of the server's (no mean, no lowest): they place and word what is served. Every word comes from the caller's dictionary.
import type { EnergyWeekDay, EnergyWeekSeries, EnergyWeekTwelve, WeekSeriesKey } from "@/lib/api";
import { GAP_MINUTES, lineRuns, type Pt, type Words } from "@/lib/energy";
import { activeLocale } from "@/lib/i18n";
import { fill } from "@/lib/planWords";

const MS_MIN = 60_000;
const DAY_MS = 86_400_000;
const utc = (date: string): number => Date.parse(`${date}T12:00:00Z`);

// ---------------------------------------------------------------- the time axis (ADR 0034 section 23.2)

/**
 * The place of an instant in its own day, 0 to 1: `(at - start) / (end - start)`, both served per day, so a day of 23 or 25 hours and a phone in
 * another time zone are right without counting. An instant outside the day stays on its edge: no point of the day is dropped.
 */
export function placeOf(at: string, start: string, end: string): number {
  const s = Date.parse(start);
  const e = Date.parse(end);
  if (!(e > s)) return 0;
  return Math.min(1, Math.max(0, (Date.parse(at) - s) / (e - s)));
}

/** A point of the week: `x` is in days from the start of the first day (0 to 7), `level` 0 to 100. */
export interface WeekPoint {
  x: number;
  level: number;
}
interface Timed extends Pt {
  /** The place on the week's axis, in days. */
  w: number;
  /** The instant, ms. */
  t: number;
}

/**
 * The line of the seven days as runs. Per day the rules of the day chart (`lineRuns`: over 60 minutes breaks it, the Garmin part of a mixed
 * line is one stretch up to `firstOwnAt`); then the last run of a day and the first of the next are one line when their two points are at most
 * 60 minutes apart, so midnight does not break it (design 6b). Minutes are real ones (a day of 25 hours has 1500), the place is the axis.
 */
export function weekRuns(days: readonly EnergyWeekDay[]): WeekPoint[][] {
  const runs: Timed[][] = [];
  days.forEach((day, k) => {
    const s = Date.parse(day.start);
    const pts: Timed[] = day.curve.points
      .map((p) => ({ x: (Date.parse(p.at) - s) / MS_MIN, level: p.level, w: k + placeOf(p.at, day.start, day.end), t: Date.parse(p.at) }))
      .sort((a, b) => a.t - b.t);
    const firstOwnX = day.curve.firstOwnAt ? (Date.parse(day.curve.firstOwnAt) - s) / MS_MIN : null;
    // `lineRuns` keeps the very objects it was given, so the extra fields come back with them
    const own = lineRuns(pts, day.curve.source, firstOwnX) as Timed[][];
    own.forEach((run, i) => {
      const last = runs[runs.length - 1];
      const joins = i === 0 && last && (run[0].t - last[last.length - 1].t) / MS_MIN <= GAP_MINUTES;
      if (joins) last.push(...run);
      else runs.push([...run]);
    });
  });
  return runs.map((r) => r.map((p) => ({ x: p.w, level: p.level })));
}

/** Half the length of the stroke of a run of one point, in the 700 x 100 plot (a stroke, never a dot: a dot is a lowest point). */
export const SINGLE_HALF = 1.5;

/** SVG path data in a 700 x 100 plot (x = day * 100, y = 100 - level). A run of one point is a short stroke. */
export function weekPath(run: readonly WeekPoint[]): string {
  const pts = run.length === 1 ? [{ x: run[0].x - SINGLE_HALF / 100, level: run[0].level }, { x: run[0].x + SINGLE_HALF / 100, level: run[0].level }] : run;
  return pts.map((p, i) => `${i ? "L" : "M"}${(p.x * 100).toFixed(2)},${(100 - p.level).toFixed(2)}`).join(" ");
}

// ---------------------------------------------------------------- which sentence hangs on what (design 7)

export const dayHasOwn = (d: EnergyWeekDay): boolean => d.moments.length > 0 || d.scores !== null || d.overLimit !== null;

export interface WeekFacts {
  /** A day is FULL or PART: "Van je horloge", the limit, `explain.energy`, `explain.limit`. */
  worn: boolean;
  /** A day has `lowest`: `key`, `explain.lowest`. */
  lowest: boolean;
  /** A day is PART: `part.list`, `day.part`, `explain.part`. */
  part: boolean;
  noneCount: number;
  /** 1 to 3 days are NONE and not all seven: `none.list`, and the word in the column. */
  noneListed: boolean;
  /** From four unmeasured days on the empty columns say it: no word in the column, no sentence. */
  noneQuiet: boolean;
  /** A day has moments, scores or an answer: "Zelf ingevuld". */
  own: boolean;
  scores: boolean;
  over: boolean;
  /** None of the seven days has anything: `nothing`, and no "Wat is dit?". */
  nothing: boolean;
}

export function weekFacts(days: readonly EnergyWeekDay[]): WeekFacts {
  const noneCount = days.filter((d) => d.measured === "NONE").length;
  // a day of a kind this client does not know counts as measured only when it has a point or a lowest
  const worn = days.some((d) => (d.measured === "UNKNOWN" ? d.lowest !== null || d.curve.points.length > 0 : d.measured !== "NONE"));
  const own = days.some(dayHasOwn);
  return {
    worn,
    lowest: days.some((d) => d.lowest !== null),
    part: days.some((d) => d.measured === "PART"),
    noneCount,
    noneListed: noneCount >= 1 && noneCount <= 3 && noneCount < days.length,
    noneQuiet: noneCount >= 4 && noneCount < days.length,
    own,
    scores: days.some((d) => d.scores !== null),
    over: days.some((d) => d.overLimit !== null),
    nothing: !worn && !own,
  };
}

/** The sentence a screen reader hears for a day under the chart (design 7): "Woensdag: laagste punt 31, rond 17:30." `time` is `at` as the device says it. */
export function daySentence(w: Words, day: EnergyWeekDay, weekday: string, time: string | null): string {
  if ((day.measured === "FULL" || day.measured === "UNKNOWN") && day.lowest && time !== null) return fill(w["energy.week.day.full"], { day: weekday, n: day.lowest.level, time });
  if (day.measured === "PART") return fill(w["energy.week.day.part"], { day: weekday });
  // a kind this client does not know, with no lowest: nothing is said of the day but its name
  if (day.measured === "UNKNOWN") return weekday;
  return fill(w["energy.week.day.none"], { day: weekday });
}

/** "a", "a en b", "a, b en c". */
export const joinAnd = (items: readonly string[], and: string): string => (items.length <= 1 ? items.join("") : `${items.slice(0, -1).join(", ")} ${and} ${items[items.length - 1]}`);

// Never broken over two lines (design 7): "’s ochtends", "energie: 25", "punt 31,", "rond 17:30.". A no-break space made here, never typed in a source file.
const NB = String.fromCharCode(0xa0);
export const glueKey = (t: string): string => t.replace(/(’s) (\S+)/g, `$1${NB}$2`);
export const glueLimit = (t: string): string => t.replace(/(\S+:) (\d+)\s*$/, `$1${NB}$2`);
export const glueDay = (t: string): string => t.replace(/(\p{L}+) (\d+),/u, `$1${NB}$2,`).replace(/(\p{L}+) (\d{1,2}:\d{2}\.)/u, `$1${NB}$2`);

export interface PaperLines {
  /** Energy, scores and scale in one line. */
  first: string;
  /** The two sentences about "Over je grens" in the next. */
  second: string;
}

/** The lines under "Energie" on paper (design 4 and 7): the lines hang on what is on the sheet. */
export function paperLines(w: Words, facts: WeekFacts, twelve: TwelveFacts): PaperLines {
  const energy = facts.worn || twelve.measured !== null;
  const scores = facts.scores || twelve.own.length > 0;
  const first = [energy ? w["energy.week.paper.energy"] : "", scores ? w["energy.week.paper.scores"] : "", energy || scores ? w["energy.week.paper.scale"] : ""].filter(Boolean).join(" ");
  const second = [facts.over ? w["energy.week.paper.over"] : "", facts.over && facts.worn ? w["energy.week.paper.apart"] : ""].filter(Boolean).join(" ");
  return { first, second };
}

// ---------------------------------------------------------------- dates, said in the language of the page

const fmt = (o: Intl.DateTimeFormatOptions, date: string): string => new Intl.DateTimeFormat(activeLocale(), { ...o, timeZone: "UTC" }).format(new Date(`${date}T12:00:00Z`));

/** "2 t/m 8 december": the month once when both days have the same one. */
export function periodText(w: Words, from: string, to: string): string {
  const sameMonth = from.slice(0, 7) === to.slice(0, 7);
  return fill(w["energy.week.period"], { from: fmt(sameMonth ? { day: "numeric" } : { day: "numeric", month: "long" }, from), to: fmt({ day: "numeric", month: "long" }, to) });
}

/** The period on paper, with the year; when the year of `from` is another one it says its own too. */
export function paperPeriod(w: Words, from: string, to: string): string {
  const sameYear = from.slice(0, 4) === to.slice(0, 4);
  const sameMonth = sameYear && from.slice(5, 7) === to.slice(5, 7);
  const f = fmt(sameMonth ? { day: "numeric" } : sameYear ? { day: "numeric", month: "long" } : { day: "numeric", month: "long", year: "numeric" }, from);
  return fill(w["energy.week.paper.period"], { from: f, to: fmt({ day: "numeric", month: "long" }, to), year: to.slice(0, 4) });
}

/** "23 september" and "23 sep". */
export const dayMonthLong = (date: string): string => fmt({ day: "numeric", month: "long" }, date);
export const dayMonthShort = (date: string): string => fmt({ day: "numeric", month: "short" }, date).replace(".", "");
/** "do" / "Thu" without a dot, "9", "woensdag". */
export const weekdayShortOf = (date: string): string => fmt({ weekday: "short" }, date).replace(".", "");
export const weekdayLongOf = (date: string): string => fmt({ weekday: "long" }, date);
export const dayNumberOf = (date: string): string => fmt({ day: "numeric" }, date);
/** "Woensdag 9 december", with a capital: the heading of a day under the chart. */
export const dayHeading = (date: string): string => {
  const s = fmt({ weekday: "long", day: "numeric", month: "long" }, date).replace(/[,.]/g, "");
  return s.charAt(0).toUpperCase() + s.slice(1);
};
export const capital = (s: string): string => s.charAt(0).toUpperCase() + s.slice(1);

// ---------------------------------------------------------------- the twelve weeks (design 3 and 8)

/** A series with this many days or more gets its picture. */
export const PICTURE_DAYS = 5;
/** The days in the twelve weeks. */
export const TWELVE_DAYS = 84;
export const OWN_KEYS: readonly WeekSeriesKey[] = ["BODY", "FEELING", "MIND"];

export interface TwelveFacts {
  /** Series with 5 days or more, in the server's order. */
  drawn: EnergyWeekSeries[];
  /** The answers among them. */
  own: EnergyWeekSeries[];
  /** The measured one, when it is drawn. */
  measured: EnergyWeekSeries | null;
  /** Series with 1 to 4 days, in the server's order: no picture, named. */
  few: EnergyWeekSeries[];
  /** `how` and the half with its heading: a series of that half has 5 days or more. */
  how: boolean;
  /** `how.mean`: a drawn picture has an average. */
  mean: boolean;
  /** `small`: one of the three answers has two or three averages. */
  small: boolean;
  /** Something to say about the twelve weeks at all (all four series empty: the part is not there). */
  any: boolean;
}

export function twelveFacts(weeks: EnergyWeekTwelve | null): TwelveFacts {
  const series = weeks?.series ?? [];
  const drawn = series.filter((s) => s.days.length >= PICTURE_DAYS);
  const own = drawn.filter((s) => OWN_KEYS.includes(s.key));
  return {
    drawn,
    own,
    measured: drawn.find((s) => s.key === "LOWEST") ?? null,
    few: series.filter((s) => s.days.length >= 1 && s.days.length < PICTURE_DAYS),
    how: drawn.length > 0,
    mean: drawn.some((s) => s.averages.some((a) => a !== null)),
    small: own.some((s) => s.averages.filter((a) => a !== null).length >= 2),
    any: series.some((s) => s.days.length > 0),
  };
}

/** The index (0 to 83) of a day in the twelve weeks, null outside them. */
export function dayIndex(from: string, date: string): number | null {
  const i = Math.round((utc(date) - utc(from)) / DAY_MS);
  return i >= 0 && i < TWELVE_DAYS ? i : null;
}

/** "Gemiddelde van 4 weken. Vanaf 23 september: 66. Vanaf 21 oktober: te weinig dagen. ..." (design 9: what a small picture says aloud). */
export function pictureAlt(w: Words, series: EnergyWeekSeries, blocks: readonly string[]): string {
  const list = blocks
    .map((b, i) => {
      const avg = series.averages[i] ?? null;
      return avg === null ? fill(w["energy.week.alt.none"], { from: dayMonthLong(b) }) : fill(w["energy.week.alt.part"], { from: dayMonthLong(b), n: avg });
    })
    .join(" ");
  return fill(w["energy.week.alt"], { list });
}

// ---------------------------------------------------------------- numbers that would touch (design 6b)

export interface NumBox {
  /** Left edge and width in px, in the plot; `t` and `b` the top and bottom. */
  l: number;
  w: number;
  t: number;
  b: number;
}

/** The space between two numbers that stand beside each other (px). */
export const NUM_GAP = 4;

/**
 * Sideways shifts (px) for numbers in the order of their days: none leaves the plot (at an edge it moves inward), two that stand at the same height
 * and would touch move apart until `gap` px are between them. Numbers at another height never touch and stay where they are.
 */
export function pushApart(boxes: readonly NumBox[], plotWidth: number, gap = NUM_GAP): number[] {
  const dx = boxes.map((n) => Math.max(-n.l, Math.min(0, plotWidth - n.l - n.w)));
  const clampTo = (i: number) => {
    const n = boxes[i];
    dx[i] = Math.max(-n.l, Math.min(plotWidth - n.l - n.w, dx[i]));
  };
  for (let pass = 0; pass < 60; pass++) {
    let moved = false;
    for (let i = 1; i < boxes.length; i++) {
      const [p, n] = [boxes[i - 1], boxes[i]];
      if (n.t >= p.b || p.t >= n.b) continue;
      const over = p.l + dx[i - 1] + p.w + gap - (n.l + dx[i]);
      if (over <= 0) continue;
      // both give way by half; what one cannot give (the edge of the plot) the other takes
      const roomRight = Math.max(0, plotWidth - (n.l + dx[i] + n.w));
      const roomLeft = Math.max(0, p.l + dx[i - 1]);
      let right = Math.min(roomRight, over / 2);
      const left = Math.min(roomLeft, over - right);
      right = Math.min(roomRight, over - left);
      dx[i] += right;
      dx[i - 1] -= left;
      clampTo(i);
      clampTo(i - 1);
      moved = true;
    }
    if (!moved) break;
  }
  return dx;
}
