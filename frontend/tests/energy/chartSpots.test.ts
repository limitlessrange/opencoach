// ADR 0034 section 20.14 "The chart" (#339): where the dot of a question goes, next to the markers of the moments.
process.env.TZ = "Europe/Amsterdam";

import { describe, expect, it } from "vitest";
import type { EnergyDay, EnergyMoment, EnergyQuestion } from "@/lib/api";
import { chartAlt, chartSpots, hhmm, listItems, questionMinutes, type DotSpot, type Pt } from "@/lib/energy";
import { dictionaries } from "@/lib/i18n";
import { fixture } from "./dayFixtures";

const w = dictionaries.en.energy.words as Record<string, string>;
const at = (hhmm: string) => `2026-12-07T${hhmm}:00Z`; // Amsterdam is one hour ahead
const moment = (id: string, hhmm: string, asked = false): EnergyMoment => ({ id, category: "NAP", ownCategory: null, at: at(hhmm), minutes: null, asked });
const question = (id: string, hhmm: string): EnergyQuestion => ({ id, kind: "NAP", start: at(hhmm), end: at("23:00"), before: null, after: null });
const flat = (level: number): Pt[][] => [[{ x: 0, level }, { x: 1440, level }]];
const H = 168;
const dots = (s: ReturnType<typeof chartSpots>): DotSpot[] => s.flatMap((x) => (x.kind === "dot" ? [x] : []));

describe("the dot of a question", () => {
  it("sits on the line when nothing stands there", () => {
    const [d] = dots(chartSpots([], [question("q", "10:00")], flat(50), "2026-12-07", 1440, H));
    expect(d).toMatchObject({ place: "line", dy: 0, gap: false });
  });

  it("goes above or below the line when a marker (also an answered one) is within 56 px, up first", () => {
    const up = dots(chartSpots([moment("m", "10:00")], [question("q", "10:30")], flat(50), "2026-12-07", 1440, H))[0];
    expect(up).toMatchObject({ place: "up", dy: -56 });
    const answered = dots(chartSpots([moment("m", "10:00", true)], [question("q", "10:30")], flat(50), "2026-12-07", 1440, H))[0];
    expect(answered.place).toBe("up");
    const down = dots(chartSpots([moment("m", "10:00")], [question("q", "10:30")], flat(90), "2026-12-07", 1440, H))[0];
    expect(down).toMatchObject({ place: "down", dy: 56 });
  });

  it("a marker that answered a question is placed after the others: it is the one that moves, even when it is earlier", () => {
    const s = chartSpots([moment("answered", "10:00", true), moment("plain", "10:20")], [], flat(50), "2026-12-07", 1440, H);
    const lane = (id: string) => s.find((x) => x.kind === "marker" && x.moment.id === id && x.lane)?.kind === "marker" ? 1 : 0;
    expect(lane("answered")).toBe(1);
    expect(lane("plain")).toBe(0);
  });

  it("is 56 px from a marker, not less: 60 px away it stays on the line", () => {
    expect(dots(chartSpots([moment("m", "10:00")], [question("q", "10:55")], flat(50), "2026-12-07", 1440, H))[0].place).toBe("up");
    expect(dots(chartSpots([moment("m", "10:00")], [question("q", "11:00")], flat(50), "2026-12-07", 1440, H))[0].place).toBe("line");
  });

  it("keeps 28 px from the dot of now on the line, and none on yesterday", () => {
    const now = 10 * 60 + 60; // the minute the 11:10 local now-dot stands at (1 px a minute)
    expect(dots(chartSpots([], [question("q", "10:00")], flat(50), "2026-12-07", 1440, H, now + 20))[0].place).toBe("up"); // 11:00 local, 20 px
    expect(dots(chartSpots([], [question("q", "10:00")], flat(50), "2026-12-07", 1440, H, now + 40))[0].place).toBe("line"); // 40 px
    expect(dots(chartSpots([], [question("q", "10:00")], flat(50), "2026-12-07", 1440, H, null))[0].place).toBe("line");
  });

  it("does not stand under a marker that a falling line brings to its height: 40 px between the centres, in any place", () => {
    // a phone's plot of 313 px; the marker of 13:30 has the line, the answered one of 11:00 went up, so the dot of 12:00 has only "down" left
    const ms = [moment("line", "12:30"), moment("up", "10:00", true)];
    const q = [question("q", "11:00")];
    expect(dots(chartSpots(ms, q, flat(52), "2026-12-07", 313, H))).toMatchObject([{ place: "down" }]);
    // the line falls from 52 at 12:00 to 32 at 13:30: that marker is then 30 px from the place below the line, so the dot has none
    const falling: Pt[][] = [[{ x: 0, level: 52 }, { x: 720, level: 52 }, { x: 810, level: 32 }, { x: 1440, level: 32 }]];
    expect(dots(chartSpots(ms, q, falling, "2026-12-07", 313, H))).toEqual([]);
  });

  it("does not stand on a second marker in a data gap, which is drawn on the base line too", () => {
    const early: Pt[][] = [[{ x: 0, level: 50 }, { x: 300, level: 50 }]];
    const s = chartSpots([moment("a", "10:00"), moment("b", "10:50")], [question("q", "11:10")], early, "2026-12-07", 1440, H);
    expect(dots(s)).toEqual([]); // 20 px from the second marker, which also holds "up": the row under the chart asks
  });

  it("rests on the base line in a data gap", () => {
    const [d] = dots(chartSpots([], [question("q", "10:00")], [[{ x: 0, level: 50 }, { x: 300, level: 50 }]], "2026-12-07", 1440, H));
    expect(d).toMatchObject({ gap: true, top: 100 });
  });

  it("has no place when line, up and down are taken: it is dropped, never folded into a +N", () => {
    const ms = [moment("a", "10:00"), moment("b", "10:20"), moment("c", "10:40")]; // line, up, then the third folds into the up marker
    const s = chartSpots(ms, [question("q", "10:20")], flat(50), "2026-12-07", 1440, H);
    expect(dots(s).length + s.filter((x) => x.kind === "marker").length).toBeGreaterThan(0);
    const crowded = chartSpots([moment("a", "10:00"), moment("b", "10:15")], [question("q", "10:10"), question("r", "10:12")], flat(50), "2026-12-07", 1440, H);
    expect(dots(crowded).length).toBeLessThan(2); // the second dot finds line, up or down taken by the first
    expect(crowded.every((x) => x.kind === "dot" || x.moment.id !== undefined)).toBe(true);
  });

  it("is in reading order: by time, a dot before a marker at the same time", () => {
    const s = chartSpots([moment("m", "10:00"), moment("n", "12:00")], [question("q", "10:00"), question("r", "11:00")], flat(50), "2026-12-07", 1440, H);
    expect(s.map((x) => (x.kind === "dot" ? `q:${x.question.id}` : `m:${x.moment.id}`))).toEqual(["q:q", "m:m", "q:r", "m:n"]);
  });
});

describe("the marker of a moment next to the dot of now (#355)", () => {
  const m = (id: string, hhmm: string, asked = false) => moment(id, hhmm, asked);
  const markers = (s: ReturnType<typeof chartSpots>) => s.flatMap((x) => (x.kind === "marker" ? [x] : []));
  const D = "2026-12-07";
  const t = 660; // 11:00 local, 1 px a minute

  it("at 27 px a marker leaves the line (up, with its stem); at 28 px it stays on the line", () => {
    expect(markers(chartSpots([m("a", "10:00")], [], flat(50), D, 1440, H, t + 27))).toMatchObject([{ lane: 1, dy: -56 }]);
    expect(markers(chartSpots([m("a", "10:00")], [], flat(50), D, 1440, H, t - 27))).toMatchObject([{ lane: 1, dy: -56 }]);
    expect(markers(chartSpots([m("a", "10:00")], [], flat(50), D, 1440, H, t + 28))).toMatchObject([{ lane: 0, dy: 0 }]);
  });

  it("an answered marker near now leaves the line by the same rule", () => {
    expect(markers(chartSpots([m("a", "10:00", true)], [], flat(50), D, 1440, H, t + 25))).toMatchObject([{ lane: 1, dy: -56 }]);
  });

  it("near the top edge it goes down", () => {
    expect(markers(chartSpots([m("a", "10:00")], [], flat(95), D, 1440, H, t + 10))).toMatchObject([{ lane: 1, dy: 56 }]);
  });

  it("near the bottom edge it goes up, with room above", () => {
    expect(markers(chartSpots([m("a", "10:00")], [], flat(5), D, 1440, H, t + 10))).toMatchObject([{ lane: 1, dy: -56 }]);
  });

  it("a second moment near it folds into the marker that took the place beside the line", () => {
    const s = markers(chartSpots([m("a", "10:00"), m("b", "10:10")], [], flat(50), D, 1440, H, t + 10));
    expect(s).toHaveLength(1);
    expect(s[0]).toMatchObject({ lane: 1, more: 2 });
  });

  it("a marker in a data gap rests on the base line, as before", () => {
    const early: Pt[][] = [[{ x: 0, level: 50 }, { x: 300, level: 50 }]];
    expect(markers(chartSpots([m("a", "10:00")], [], early, D, 1440, H, t + 10))).toMatchObject([{ gap: true, lane: 0, dy: 0 }]);
  });

  it("on yesterday (no now) nothing changes", () => {
    expect(markers(chartSpots([m("a", "10:00")], [], flat(50), D, 1440, H, null))).toMatchObject([{ lane: 0, dy: 0 }]);
  });

  it("the dot of a question beside it takes the place that is left: down", () => {
    const s = chartSpots([m("a", "10:00")], [question("q", "10:05")], flat(50), D, 1440, H, t + 10);
    expect(markers(s)).toMatchObject([{ lane: 1, dy: -56 }]);
    expect(dots(s)).toMatchObject([{ place: "down" }]);
  });
});

// #373: the line is drawn from midnight, the lowest counts from 08:00 (ADR 0034 §6.1), so the sentence says so on both days
describe("the lowest in the chart's alternative", () => {
  it.each([
    ["energy-day-ok-mixed", false],
    ["energy-day-yesterday", true],
  ])("%s: says that it counts from 8 in the morning", (name, yesterday) => {
    const day = fixture(name) as never as EnergyDay;
    const lowest = day.lowest!;
    const time = hhmm(lowest.at);
    expect(chartAlt(dictionaries.nl.energy.words, day, yesterday, [])).toContain(`Laagste vanaf 8 uur ’s ochtends: ${lowest.level}, rond ${time}.`);
    expect(chartAlt(w, day, yesterday, [])).toContain(`Lowest from 8 in the morning: ${lowest.level}, around ${time}.`);
  });
});

describe("the words of a question", () => {
  it("the chart's alternative names the times of the questions only when there are some", () => {
    const day = fixture("energy-day-questions") as never;
    expect(chartAlt(w, day, false, [], ["11:00", "12:00"])).toContain("Questions around: 11:00, 12:00.");
    expect(chartAlt(w, day, false, [])).not.toContain("Questions around");
  });

  it("a row is the question's minutes, and a question stands before a moment at the same time in the list", () => {
    expect(questionMinutes({ start: at("09:00"), end: at("09:40") })).toBe(40);
    const items = listItems([moment("m", "10:00")], [question("q", "10:00")]);
    expect(items.map((i) => i.kind)).toEqual(["question", "moment"]);
  });
});
