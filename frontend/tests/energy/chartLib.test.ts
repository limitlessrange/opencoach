// E8b review: the chart's marker lanes, the marker in a data gap, and two CSS facts jsdom cannot see.
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { describe, expect, it } from "vitest";
import type { EnergyMoment } from "@/lib/api";
import { LANE_PX, MARKER_CLEAR_PX, MARKER_PX, levelAt, markerSpots, type Pt } from "@/lib/energy";

process.env.TZ = "Europe/Amsterdam";

const HIT_PX = 56; // a marker's tap area (36 px circle + 10 px each side, day.css .ed-marker::after)
const at = (hhmm: string) => `2026-12-07T${hhmm}:00Z`;
const moment = (id: string, hhmm: string): EnergyMoment => ({ id, category: "NAP", ownCategory: null, at: at(hhmm), minutes: null, asked: false });
const flat = (level: number): Pt[][] => [[{ x: 0, level }, { x: 1440, level }]];
const H = 168; // the plot's height in px (the phone's --en-chart-h)

describe("the marker lanes", () => {
  it("markers closer than a tap area go into lane 1, a tap area apart", () => {
    expect(MARKER_CLEAR_PX).toBeGreaterThanOrEqual(HIT_PX);
    expect(LANE_PX).toBeGreaterThanOrEqual(HIT_PX);
    // a 1440 px wide plot is 1 px a minute: a and b are 15 px apart, c is 65 px after a and 50 px after b
    const spots = markerSpots([moment("a", "11:00"), moment("b", "11:15"), moment("c", "12:05")], flat(50), "2026-12-07", 1440, H);
    const lanes = Object.fromEntries(spots.map((s) => [s.moment.id, s.lane]));
    expect(lanes).toEqual({ a: 0, b: 1, c: 0 }); // b is moved; c is clear of a (65 px)
    expect(Math.abs(spots[1].dy)).toBe(LANE_PX);
  });

  it("a marker 50 px from another moves, one 60 px away does not", () => {
    const near = markerSpots([moment("a", "11:00"), moment("b", "11:50")], flat(50), "2026-12-07", 1440, H);
    expect(near.map((s) => s.lane)).toEqual([0, 1]);
    const far = markerSpots([moment("a", "11:00"), moment("b", "12:00")], flat(50), "2026-12-07", 1440, H);
    expect(far.map((s) => s.lane)).toEqual([0, 0]);
  });

  it("the second marker goes up where there is room above the line, down where there is none", () => {
    const [, low] = markerSpots([moment("a", "07:00"), moment("b", "08:30")], flat(30), "2026-12-07", 318, H); // line at 70 % of the height
    expect(low.dy).toBe(-LANE_PX);
    const [, high] = markerSpots([moment("a", "07:00"), moment("b", "08:30")], flat(90), "2026-12-07", 318, H); // line near the top
    expect(high.dy).toBe(LANE_PX);
    const centre = ((100 - 90) / 100) * H;
    expect(centre + high.dy + MARKER_PX / 2).toBeLessThanOrEqual(H); // inside the plot box, so the limit key above is never covered
  });

  it("three moments within four hours at levels above 75: two lanes at most, the third is folded into a count", () => {
    const spots = markerSpots([moment("a", "07:00"), moment("b", "08:30"), moment("c", "10:00")], flat(90), "2026-12-07", 318, H); // 08:00, 09:30, 11:00: 53 px apart in all
    expect(spots).toHaveLength(2); // one marker on the line, one stem-and-count marker: never a tower
    expect(spots.map((s) => [s.lane, s.more])).toEqual([[0, 1], [1, 2]]);
    for (const s of spots) {
      const centre = ((100 - 90) / 100) * H + s.dy;
      if (s.lane === 1) expect(centre - MARKER_PX / 2).toBeGreaterThanOrEqual(0); // the raised marker stays inside the plot box
    }
  });
});

describe("a marker in a data gap", () => {
  const runs: Pt[][] = [[{ x: 0, level: 60 }, { x: 120, level: 62 }], [{ x: 900, level: 40 }, { x: 960, level: 41 }]];

  it("has no level: between two runs, or more than an hour after the line", () => {
    expect(levelAt(runs, 300)).toBeNull(); // never the next point's 40
    expect(levelAt(runs, 1200)).toBeNull();
    expect(levelAt(runs, 960 + 45)).toBe(41); // within an hour of the end: that end
    expect(levelAt(runs, 60)).toBe(61); // inside a run: interpolated
  });

  it("rests on the base line, with no stem and its own lane-0 place", () => {
    const [spot] = markerSpots([moment("g", "13:00")], runs, "2026-12-07", 318, H); // 14:00 = minute 840, between the two runs
    expect(spot.gap).toBe(true);
    expect(spot.lane).toBe(0);
  });
});

describe("day.css", () => {
  const css = readFileSync(resolve(__dirname, "../../components/energy/day.css"), "utf8");

  it("the moment rows have square borders, so the hairline between rows is straight", () => {
    const rule = css.split("\n").find((l) => l.startsWith(".ed-mrow {")) ?? "";
    expect(rule).toContain("border-radius: 0");
  });

  it("a lone point is drawn as a visible dot, not a hairline", () => {
    const rule = css.split("\n").find((l) => l.startsWith(".ed-dot {")) ?? "";
    expect(rule).toMatch(/width: [4-9]px|width: 1\d px/);
    expect(rule).toContain("border-radius: 50%");
  });
});
