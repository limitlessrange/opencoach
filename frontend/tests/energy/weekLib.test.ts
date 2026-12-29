// "Terugkijken" (ADR 0034 section 23): the pure functions of lib/energyWeek.ts and the read of lib/api.ts. Bodies are the backend's contract
// fixtures (docs/adr/0034-fixtures/energy-week-*), read as they are; a case without a fixture is a test value made here.
process.env.TZ = "Europe/Amsterdam";

import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { describe, expect, it } from "vitest";
import { parseEnergyDay, parseEnergyWeek, type EnergyWeekDay, type EnergyWeekSeries, type EnergyWeekTwelve } from "@/lib/api";
import { dictionaries, setActiveLang } from "@/lib/i18n";
import {
  dayIndex,
  daySentence,
  glueDay,
  glueKey,
  glueLimit,
  joinAnd,
  paperLines,
  paperPeriod,
  periodText,
  pictureAlt,
  placeOf,
  pushApart,
  twelveFacts,
  weekFacts,
  weekPath,
  weekRuns,
} from "@/lib/energyWeek";

const DIR = resolve(__dirname, "../../../docs/adr/0034-fixtures");
const raw = (name: string): Record<string, unknown> => JSON.parse(readFileSync(resolve(DIR, `energy-week-${name}.json`), "utf8"));
const fixture = (name: string) => {
  const w = parseEnergyWeek(raw(name));
  if (!w || w.state !== "OK") throw new Error(`${name} is not an OK week`);
  return w;
};
const en = dictionaries.en.energy.words as Record<string, string>;
const nl = dictionaries.nl.energy.words as Record<string, string>;

const H = 3_600_000;
const iso = (ms: number) => new Date(ms).toISOString();
/** A day of `hours` hours from `start` with points at the given hours since its start. */
function day(date: string, start: string, hours: number, points: [number, number][], extra: Partial<EnergyWeekDay> = {}): EnergyWeekDay {
  const s = Date.parse(start);
  const lowest = points.length ? points.reduce((a, b) => (b[1] < a[1] ? b : a)) : null;
  return {
    date,
    start,
    end: iso(s + hours * H),
    measured: points.length ? "FULL" : "NONE",
    lowest: lowest ? { level: lowest[1], at: iso(s + lowest[0] * H) } : null,
    curve: { source: "GARMIN", firstOwnAt: null, points: points.map(([h, level]) => ({ at: iso(s + h * H), level })) },
    moments: [],
    scores: null,
    overLimit: null,
    ...extra,
  };
}
const plain = (date: string, measured: EnergyWeekDay["measured"] = "NONE", extra: Partial<EnergyWeekDay> = {}): EnergyWeekDay => ({
  date,
  start: `${date}T00:00:00Z`,
  end: iso(Date.parse(`${date}T00:00:00Z`) + 24 * H),
  measured,
  lowest: measured === "FULL" ? { level: 30, at: `${date}T12:00:00Z` } : null,
  curve: { source: measured === "NONE" ? null : "GARMIN", firstOwnAt: null, points: measured === "NONE" ? [] : [{ at: `${date}T12:00:00Z`, level: 30 }] },
  moments: [],
  scores: null,
  overLimit: null,
  ...extra,
});
const seven = (f: (k: number) => EnergyWeekDay) => Array.from({ length: 7 }, (_, k) => f(k));
const dateOf = (k: number) => `2026-12-${String(9 + k).padStart(2, "0")}`;

describe("the place of a point on the time axis", () => {
  it("is (at - start) / (end - start) of its own day", () => {
    expect(placeOf("2026-12-09T12:00:00Z", "2026-12-09T00:00:00Z", "2026-12-10T00:00:00Z")).toBe(0.5);
    expect(placeOf("2026-12-09T00:00:00Z", "2026-12-09T00:00:00Z", "2026-12-10T00:00:00Z")).toBe(0);
  });

  it("a day of 25 hours places its last point inside its own column", () => {
    // the night the clock goes back: 2026-10-25 in Amsterdam, from 22:00Z to 23:00Z the next evening
    const d = day("2026-10-25", "2026-10-24T22:00:00Z", 25, [[1, 50], [1.5, 49], [24.25, 44], [24.75, 45]]);
    const last = d.curve.points[3].at;
    expect(placeOf(last, d.start, d.end)).toBeCloseTo(24.75 / 25, 6);
    expect(placeOf(last, d.start, d.end)).toBeLessThan(1);
    // counted as 24 hours the 25th would fall out of its column (the day chart's fault, #372): that is what the served end prevents
    expect((Date.parse(last) - Date.parse(d.start)) / H / 24).toBeGreaterThan(1);
    const runs = weekRuns([...seven((k) => plain(dateOf(k))).slice(0, 2), d, ...seven((k) => plain(dateOf(k))).slice(3)]);
    const xs = runs.flat().map((p) => p.x);
    expect(xs).toHaveLength(4); // none of the four points is dropped, the one in the 25th hour included
    expect(xs.every((x) => x >= 2 && x < 3)).toBe(true);
    expect(xs[3]).toBeCloseTo(2 + 24.75 / 25, 6);
  });

  it("a day of 23 hours places its last point inside its own column", () => {
    const d = day("2026-03-29", "2026-03-28T23:00:00Z", 23, [[1, 50], [22.5, 40]]);
    expect(placeOf(d.curve.points[1].at, d.start, d.end)).toBeCloseTo(22.5 / 23, 6);
  });

  it("the 25-hour day of the server's own fixture keeps every point inside its column, in order", () => {
    const w = fixture("clock");
    const long = w.days.findIndex((d) => Date.parse(d.end) - Date.parse(d.start) === 25 * H);
    expect(long).toBeGreaterThanOrEqual(0);
    const d = w.days[long];
    const places = d.curve.points.map((p) => placeOf(p.at, d.start, d.end));
    expect(Math.max(...places)).toBeLessThanOrEqual(1);
    expect(places).toEqual([...places].sort((a, b) => a - b));
    // and the last point is not squeezed onto the edge: it is where its time says
    const last = d.curve.points[d.curve.points.length - 1];
    expect(placeOf(last.at, d.start, d.end)).toBeCloseTo((Date.parse(last.at) - Date.parse(d.start)) / (25 * H), 9);
  });

  it("an instant outside its day stays on the edge, not dropped", () => {
    expect(placeOf("2026-12-08T23:00:00Z", "2026-12-09T00:00:00Z", "2026-12-10T00:00:00Z")).toBe(0);
    expect(placeOf("2026-12-10T01:00:00Z", "2026-12-09T00:00:00Z", "2026-12-10T00:00:00Z")).toBe(1);
  });
});

describe("the line over seven days", () => {
  const two = (gapMinutes: number) => {
    const a = day("2026-12-09", "2026-12-09T00:00:00Z", 24, [[23, 40], [23.5, 30]]);
    const b0 = (Date.parse(a.curve.points[1].at) + gapMinutes * 60_000 - Date.parse("2026-12-10T00:00:00Z")) / H;
    const b = day("2026-12-10", "2026-12-10T00:00:00Z", 24, [[b0, 35], [b0 + 0.5, 36]]);
    return [a, b];
  };

  it("joins over midnight when the two points are 60 minutes apart or less", () => {
    expect(weekRuns(two(60))).toHaveLength(1);
    expect(weekRuns(two(30))).toHaveLength(1);
  });

  it("breaks over midnight when they are more than 60 minutes apart", () => {
    expect(weekRuns(two(61))).toHaveLength(2);
  });

  it("breaks inside a day at more than 60 minutes", () => {
    const d = day("2026-12-09", "2026-12-09T00:00:00Z", 24, [[1, 50], [1.5, 51], [3, 52]]);
    expect(weekRuns([d])).toHaveLength(2);
  });

  it("a mixed line connects its Garmin part whatever the spacing and breaks from the first own sample on", () => {
    const d = day("2026-12-09", "2026-12-09T00:00:00Z", 24, [[0, 60], [4, 55], [8, 50], [12, 40], [14, 38]], {
      curve: {
        source: "MIXED",
        firstOwnAt: "2026-12-09T12:00:00Z",
        points: [0, 4, 8, 12, 14].map((h, i) => ({ at: iso(Date.parse("2026-12-09T00:00:00Z") + h * H), level: [60, 55, 50, 40, 38][i] })),
      },
    });
    const runs = weekRuns([d]);
    expect(runs.map((r) => r.length)).toEqual([4, 1]); // 0, 4, 8 and 12 are one stretch; 14 is 120 minutes after the first own sample
  });

  it("a run of one point is a stroke with two ends, not a dot", () => {
    const run = weekRuns([day("2026-12-09", "2026-12-09T00:00:00Z", 24, [[6, 50]])])[0];
    expect(run).toHaveLength(1);
    const d = weekPath(run);
    expect(d.match(/[ML]/g)).toHaveLength(2);
    const [a, b] = d.split(" L");
    expect(a.replace("M", "").split(",")[0]).not.toBe(b.split(",")[0]);
  });

  it("every point of the answer is in the runs, from the fixture", () => {
    const w = fixture("ok");
    const n = w.days.reduce((s, d) => s + d.curve.points.length, 0);
    expect(weekRuns(w.days).reduce((s, r) => s + r.length, 0)).toBe(n);
  });
});

describe("which sentence hangs on what (design 7)", () => {
  const nones = (n: number) => seven((k) => plain(dateOf(k), k < n ? "NONE" : "FULL"));

  it("worn: a day FULL or PART, not when all seven are NONE", () => {
    expect(weekFacts(nones(6)).worn).toBe(true);
    expect(weekFacts(seven((k) => plain(dateOf(k), k === 2 ? "PART" : "NONE"))).worn).toBe(true);
    expect(weekFacts(nones(7)).worn).toBe(false);
  });

  it("lowest: a day has `lowest`; PART days alone have none", () => {
    expect(weekFacts(nones(3)).lowest).toBe(true);
    expect(weekFacts(seven((k) => plain(dateOf(k), k < 3 ? "PART" : "NONE"))).lowest).toBe(false);
  });

  it("part: a day is PART", () => {
    expect(weekFacts(seven((k) => plain(dateOf(k), k === 1 ? "PART" : "FULL"))).part).toBe(true);
    expect(weekFacts(nones(2)).part).toBe(false);
  });

  it("none.list and day.none: 1 to 3 NONE days and not all seven; 4 or more are quiet in the list but each has its sentence", () => {
    expect(weekFacts(nones(1)).noneListed).toBe(true);
    expect(weekFacts(nones(3)).noneListed).toBe(true);
    expect(weekFacts(nones(0)).noneListed).toBe(false);
    expect(weekFacts(nones(4)).noneListed).toBe(false);
    expect(weekFacts(nones(4)).noneQuiet).toBe(true);
    expect(weekFacts(nones(3)).noneQuiet).toBe(false);
    expect(weekFacts(nones(7)).noneListed).toBe(false);
    expect(weekFacts(nones(7)).noneQuiet).toBe(false);
  });

  it("own: moments, scores or an answer on a day; not when none has", () => {
    const m = { category: "VISIT" as const, ownCategory: null, at: "2026-12-09T10:00:00Z", minutes: null };
    expect(weekFacts(seven((k) => plain(dateOf(k), "FULL", k === 4 ? { moments: [m] } : {}))).own).toBe(true);
    expect(weekFacts(seven((k) => plain(dateOf(k), "FULL", k === 4 ? { scores: { BODY: 50, FEELING: null, MIND: null } } : {}))).own).toBe(true);
    expect(weekFacts(seven((k) => plain(dateOf(k), "FULL", k === 4 ? { overLimit: false } : {}))).own).toBe(true);
    expect(weekFacts(nones(2)).own).toBe(false);
  });

  it("scores and over: only when a day has them; an answer of `false` is an answer", () => {
    const f = weekFacts(seven((k) => plain(dateOf(k), "FULL", k === 4 ? { overLimit: false } : {})));
    expect(f.over).toBe(true);
    expect(f.scores).toBe(false);
    const g = weekFacts(seven((k) => plain(dateOf(k), "FULL", k === 4 ? { scores: { BODY: 50, FEELING: null, MIND: null } } : {})));
    expect(g.scores).toBe(true);
    expect(g.over).toBe(false);
  });

  it("a day of a kind this client does not know counts as measured only with a point or a lowest: seven empty ones are 'nothing'", () => {
    const empty = (k: number) => plain(dateOf(k), "UNKNOWN", { lowest: null, curve: { source: null, firstOwnAt: null, points: [] } });
    const facts = weekFacts(seven(empty));
    expect(facts.worn).toBe(false);
    expect(facts.nothing).toBe(true);
    expect(weekFacts(seven((k) => (k === 3 ? plain(dateOf(k), "UNKNOWN", { lowest: null }) : empty(k)))).worn).toBe(true); // one point
    expect(weekFacts(seven((k) => (k === 3 ? plain(dateOf(k), "UNKNOWN", { curve: { source: null, firstOwnAt: null, points: [] }, lowest: { level: 30, at: `${dateOf(k)}T12:00:00Z` } }) : empty(k)))).worn).toBe(true); // a lowest
  });

  it("nothing: none of the seven days has anything", () => {
    expect(weekFacts(nones(7)).nothing).toBe(true);
    expect(weekFacts(seven((k) => plain(dateOf(k), "NONE", k === 6 ? { overLimit: true } : {}))).nothing).toBe(false);
    expect(weekFacts(nones(6)).nothing).toBe(false);
  });

  it("the sentence of a day names its number and its time, or its part or none", () => {
    const full = plain("2026-12-09", "FULL");
    expect(daySentence(en, full, "Wednesday", "17:30")).toBe("Wednesday: lowest point 30, around 17:30.");
    expect(daySentence(nl, full, "Woensdag", "17:30")).toBe("Woensdag: laagste punt 30, rond 17:30.");
    expect(daySentence(nl, plain("2026-12-09", "PART"), "Vrijdag", null)).toBe("Vrijdag: deels gemeten.");
    expect(daySentence(nl, plain("2026-12-09", "NONE"), "Vrijdag", null)).toBe("Vrijdag: niet gemeten.");
  });

  it("two words that must not be broken are glued, with a no-break space made at run time", () => {
    const nb = String.fromCharCode(0xa0);
    expect(glueKey(nl["energy.week.key"])).toContain(`’s${nb}ochtends`);
    expect(glueLimit("Jouw grens voor energie: 25")).toBe(`Jouw grens voor energie:${nb}25`);
    expect(glueDay("Woensdag: laagste punt 31, rond 17:30.")).toBe(`Woensdag: laagste punt${nb}31, rond${nb}17:30.`);
  });

  it("joins names with the language's own 'and'", () => {
    expect(joinAnd(["vrijdag"], "en")).toBe("vrijdag");
    expect(joinAnd(["vrijdag", "zondag"], "en")).toBe("vrijdag en zondag");
    expect(joinAnd(["a", "b", "c"], "and")).toBe("a, b and c");
  });
});

describe("the dates, said in the language of the page", () => {
  it("the month once when both days have the same one", () => {
    setActiveLang("nl");
    expect(periodText(nl, "2026-12-02", "2026-12-08")).toBe("2 t/m 8 december");
    expect(periodText(nl, "2026-11-29", "2026-12-05")).toBe("29 november t/m 5 december");
    setActiveLang("en");
    expect(periodText(en, "2026-12-02", "2026-12-08")).toBe("2 to 8 December");
  });

  it("on paper the year follows; a period over New Year says its own year too", () => {
    setActiveLang("nl");
    expect(paperPeriod(nl, "2026-12-09", "2026-12-15")).toBe("9 t/m 15 december 2026");
    expect(paperPeriod(nl, "2026-12-29", "2027-01-04")).toBe("29 december 2026 t/m 4 januari 2027");
  });
});

describe("the twelve weeks", () => {
  const series = (key: EnergyWeekSeries["key"], n: number, averages: (number | null)[] = [null, null, null]): EnergyWeekSeries => ({
    key,
    days: Array.from({ length: n }, (_, i) => ({ date: `2026-10-${String(i + 1).padStart(2, "0")}`, value: 50 })),
    averages,
  });
  const weeks = (s: EnergyWeekSeries[]): EnergyWeekTwelve => ({ from: "2026-09-23", to: "2026-12-15", blocks: ["2026-09-23", "2026-10-21", "2026-11-18"], series: s });

  it("a series of 5 days or more is drawn, 1 to 4 is named, 0 is neither", () => {
    const t = twelveFacts(weeks([series("BODY", 5), series("FEELING", 4), series("MIND", 1), series("LOWEST", 0)]));
    expect(t.drawn.map((s) => s.key)).toEqual(["BODY"]);
    expect(t.few.map((s) => s.key)).toEqual(["FEELING", "MIND"]);
    expect(t.any).toBe(true);
    expect(twelveFacts(weeks([series("BODY", 0), series("FEELING", 0), series("MIND", 0), series("LOWEST", 0)])).any).toBe(false);
    expect(twelveFacts(null).any).toBe(false);
  });

  it("`how` needs a drawn picture; `how.mean` an average; `small` two or three averages of an answer", () => {
    const none = twelveFacts(weeks([series("BODY", 3)]));
    expect([none.how, none.mean, none.small]).toEqual([false, false, false]);
    const dots = twelveFacts(weeks([series("BODY", 6)]));
    expect([dots.how, dots.mean, dots.small]).toEqual([true, false, false]);
    const one = twelveFacts(weeks([series("BODY", 6, [50, null, null])]));
    expect([one.how, one.mean, one.small]).toEqual([true, true, false]);
    const two = twelveFacts(weeks([series("BODY", 6, [50, null, 40])]));
    expect(two.small).toBe(true);
    // the measured one alone never says `small`
    expect(twelveFacts(weeks([series("LOWEST", 30, [30, 31, 32])])).small).toBe(false);
  });

  it("places a day of the twelve weeks by its date, 0 to 83", () => {
    expect(dayIndex("2026-09-23", "2026-09-23")).toBe(0);
    expect(dayIndex("2026-09-23", "2026-12-15")).toBe(83);
    expect(dayIndex("2026-09-23", "2026-12-16")).toBeNull();
    expect(dayIndex("2026-09-23", "2026-09-22")).toBeNull();
  });

  it("says a picture aloud: its average per block, or too few days", () => {
    setActiveLang("en");
    const s = series("BODY", 6, [66, null, 43]);
    expect(pictureAlt(en, s, ["2026-09-23", "2026-10-21", "2026-11-18"])).toBe("Average of 4 weeks. From 23 September: 66. From 21 October: too few days. From 18 November: 43.");
  });

  it("the paper's lines hang on what is on the sheet", () => {
    const worn = weekFacts(seven((k) => plain(dateOf(k), "FULL", k === 1 ? { overLimit: true } : {})));
    const t = twelveFacts(null);
    expect(paperLines(en, worn, t)).toEqual({
      first: `${en["energy.week.paper.energy"]} ${en["energy.week.paper.scale"]}`,
      second: `${en["energy.week.paper.over"]} ${en["energy.week.paper.apart"]}`,
    });
    const ownOnly = weekFacts(seven((k) => plain(dateOf(k), "NONE", k === 1 ? { overLimit: true, scores: { BODY: 40, FEELING: null, MIND: null } } : {})));
    expect(paperLines(en, ownOnly, t)).toEqual({
      first: `${en["energy.week.paper.scores"]} ${en["energy.week.paper.scale"]}`,
      second: en["energy.week.paper.over"], // no watch: no `apart`
    });
    const empty = weekFacts(seven((k) => plain(dateOf(k))));
    expect(paperLines(en, empty, t)).toEqual({ first: "", second: "" });
  });
});

describe("numbers that would touch", () => {
  const box = (l: number, w = 20, t = 100): { l: number; w: number; t: number; b: number } => ({ l, w, t, b: t + 18 });

  it("two numbers at the same height move apart until 4 px are between them", () => {
    const boxes = [box(100), box(112)];
    const dx = pushApart(boxes, 700);
    const gap = boxes[1].l + dx[1] - (boxes[0].l + dx[0] + boxes[0].w);
    expect(gap).toBeGreaterThanOrEqual(4 - 1e-9);
    expect(dx[0]).toBeLessThan(0);
    expect(dx[1]).toBeGreaterThan(0);
  });

  it("numbers at another height stay where they are", () => {
    expect(pushApart([box(100, 20, 10), box(105, 20, 120)], 700)).toEqual([0, 0]);
  });

  it("two that are 4 px apart already do not move", () => {
    expect(pushApart([box(100), box(124)], 700)).toEqual([0, 0]);
  });

  it("none leaves the chart: at the edges it moves inward", () => {
    expect(pushApart([box(-6)], 700)).toEqual([6]);
    expect(pushApart([box(690)], 700)).toEqual([-10]);
    // two numbers at the left edge: both stay inside after they are pushed apart
    const boxes = [box(-3), box(10)];
    const dx = pushApart(boxes, 700);
    expect(boxes[0].l + dx[0]).toBeGreaterThanOrEqual(0);
    expect(boxes[1].l + dx[1] - (boxes[0].l + dx[0] + boxes[0].w)).toBeGreaterThanOrEqual(4 - 1e-9);
    const right = [box(670), box(682)];
    const dr = pushApart(right, 700);
    expect(right[1].l + dr[1] + right[1].w).toBeLessThanOrEqual(700 + 1e-9);
    expect(right[1].l + dr[1] - (right[0].l + dr[0] + right[0].w)).toBeGreaterThanOrEqual(4 - 1e-9);
  });

  it("three that touch in a row all end up apart", () => {
    const boxes = [box(100), box(112), box(124)];
    const dx = pushApart(boxes, 700);
    for (let i = 1; i < 3; i++) expect(boxes[i].l + dx[i] - (boxes[i - 1].l + dx[i - 1] + boxes[i - 1].w)).toBeGreaterThanOrEqual(4 - 1e-6);
  });
});

describe("the read is lenient where the neighbour is: a value that is not the contract is dropped, not the page", () => {
  const ok = () => raw("ok") as { days: Record<string, unknown>[]; weeks: { series: Record<string, unknown>[]; blocks: unknown[] } } & Record<string, unknown>;

  it("CONSENT_MISSING is only its state", () => {
    expect(parseEnergyWeek(raw("consent-missing"))).toEqual({ state: "CONSENT_MISSING" });
  });

  it("every fixture parses, and each field that may be null has a fixture with null", () => {
    const all = ["ok", "earlier", "little", "no-garmin", "empty", "quiet", "clock"].map(fixture);
    const days = all.flatMap((w) => w.days);
    expect(all.some((w) => w.earlier === null)).toBe(true);
    expect(all.some((w) => w.later === null)).toBe(true);
    expect(days.some((d) => d.lowest === null)).toBe(true);
    expect(days.some((d) => d.curve.source === null)).toBe(true);
    expect(days.some((d) => d.curve.firstOwnAt === null)).toBe(true);
    expect(days.some((d) => d.curve.source === "MIXED")).toBe(true);
    expect(days.some((d) => d.scores === null)).toBe(true);
    expect(days.some((d) => d.scores !== null && d.scores.BODY === null)).toBe(true);
    expect(days.some((d) => d.overLimit === null)).toBe(true);
    expect(days.some((d) => d.moments.some((m) => m.minutes === null))).toBe(true);
    expect(days.some((d) => d.moments.some((m) => m.category === null && m.ownCategory !== null))).toBe(true);
    expect(all.some((w) => w.weeks?.series.some((s) => s.averages.includes(null)))).toBe(true);
  });

  it("a moment with both a category and an own one, or neither, is dropped; the day stays", () => {
    const body = ok();
    body.days[0].moments = [
      { category: "VISIT", ownCategory: 3, at: "2026-12-09T10:00:00Z", minutes: 30 },
      { category: null, ownCategory: null, at: "2026-12-09T11:00:00Z", minutes: 30 },
      { category: "VISIT", ownCategory: null, at: "2026-12-09T12:00:00Z", minutes: 0 },
      { category: "VISIT", ownCategory: null, at: "nonsense", minutes: 5 },
      { category: "WALK", ownCategory: null, at: "2026-12-09T13:00:00Z", minutes: 5 },
    ];
    const w = parseEnergyWeek(body);
    expect(w && w.state === "OK" && w.days[0].moments).toEqual([{ category: "VISIT", ownCategory: null, at: "2026-12-09T12:00:00Z", minutes: null }]);
  });

  it("a day that is not seven, or cannot be placed, is not an answer; a word it does not know is a kind of its own, with the line and the lowest as served", () => {
    const body = ok();
    expect(parseEnergyWeek({ ...body, days: body.days.slice(0, 6) })).toBeNull();
    expect(parseEnergyWeek({ ...body, days: [{ ...body.days[0], end: body.days[0].start }, ...body.days.slice(1)] })).toBeNull();
    const odd = parseEnergyWeek({ ...body, days: [{ ...body.days[0], measured: "WHATEVER" }, ...body.days.slice(1)] });
    const day = odd && odd.state === "OK" ? odd.days[0] : null;
    expect(day?.measured).toBe("UNKNOWN");
    expect(day?.lowest).toEqual(body.days[0].lowest);
    expect(day?.curve.points.length).toBe((body.days[0].curve as { points: unknown[] }).points.length);
    // and nothing is said of that day but its name, when it has no lowest
    expect(daySentence(en, { ...day!, lowest: null }, "Wednesday", null)).toBe("Wednesday");
    expect(daySentence(en, day!, "Wednesday", "17:30")).toBe(`Wednesday: lowest point ${day!.lowest!.level}, around 17:30.`);
    const noLowest = parseEnergyWeek({ ...body, days: [{ ...body.days[0], lowest: null }, ...body.days.slice(1)] });
    expect(noLowest && noLowest.state === "OK" && [noLowest.days[0].measured, noLowest.days[0].lowest]).toEqual(["PART", null]);
  });

  it("an own activity with an icon this client does not know (a newer server) keeps its name, with the star: in the week and in the day", () => {
    const body = ok();
    const own = [{ id: 7, name: "Wandelen", icon: "NEW_ICON", archived: false }];
    const w = parseEnergyWeek({ ...body, ownCategories: own });
    expect(w && w.state === "OK" && w.ownCategories).toEqual([{ id: 7, name: "Wandelen", icon: "STAR", archived: false }]);
    const day = JSON.parse(readFileSync(resolve(DIR, "energy-day-ok-mixed.json"), "utf8")) as Record<string, unknown>;
    expect(parseEnergyDay({ ...day, ownCategories: own })?.ownCategories).toEqual([{ id: 7, name: "Wandelen", icon: "STAR", archived: false }]);
  });

  it("a point out of 0 to 100, a series it does not know and an average that is not a number are dropped; three averages always", () => {
    const body = ok();
    body.days[1].curve = { source: "GARMIN", firstOwnAt: null, points: [{ at: "2026-12-10T10:00:00Z", level: 140 }, { at: "2026-12-10T11:00:00Z", level: 40 }] };
    body.weeks.series = [{ key: "BODY", days: [{ date: "2026-12-01", value: 50 }, { date: "bad", value: 50 }], averages: ["x"] }, { key: "STRESS", days: [], averages: [] }, { key: "BODY", days: [], averages: [] }];
    const w = parseEnergyWeek(body);
    expect(w && w.state === "OK" && w.days[1].curve.points).toEqual([{ at: "2026-12-10T11:00:00Z", level: 40 }]);
    expect(w && w.state === "OK" && w.weeks?.series).toEqual([{ key: "BODY", days: [{ date: "2026-12-01", value: 50 }], averages: [null, null, null] }]);
  });

  it("a weeks block that is not usable leaves the days; the page has no twelve weeks", () => {
    const body = ok();
    const w = parseEnergyWeek({ ...body, weeks: { ...body.weeks, blocks: ["2026-09-23"] } });
    expect(w && w.state === "OK" && w.weeks).toBeNull();
    expect(w && w.state === "OK" && w.days).toHaveLength(7);
  });

  it("anything that is not an answer is null", () => {
    expect(parseEnergyWeek(null)).toBeNull();
    expect(parseEnergyWeek({ state: "OK" })).toBeNull();
    expect(parseEnergyWeek({ state: "SOMETHING" })).toBeNull();
  });
});
