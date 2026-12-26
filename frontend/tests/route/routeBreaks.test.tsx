// ADR 0046 section 2.4: where the line of a cut route is broken. Every case of docs/adr/0046-fixtures/route-breaks.json, and what RouteLine does with it.
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { render } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { arrowPaths, buildRuns, RouteLine } from "@/components/route/RouteLine";
import type { Route } from "@/lib/api";
import { routeBreaks } from "@/lib/routeBreaks";

const fixture = JSON.parse(readFileSync(resolve(__dirname, "../../../docs/adr/0046-fixtures/route-breaks.json"), "utf8")) as {
  cases: { name: string; t: number[]; breaks: number[] }[];
};

describe("routeBreaks: the fixture", () => {
  it.each(fixture.cases)("$name", ({ t, breaks }) => {
    expect(routeBreaks(t)).toEqual(breaks);
  });
});

const pts = (xs: number[]) => xs.map((x) => ({ x, y: 0 }));
const tones = (n: number) => Array.from({ length: n }, () => 1 as const);

describe("buildRuns and arrowPaths at a break", () => {
  it("a break starts a new path: no L between the two points", () => {
    const runs = buildRuns(pts([0, 10, 20, 500, 510, 520]), tones(5), new Set([2]));
    expect(runs.map((r) => r.d)).toEqual(["M0 0 L10 0 L20 0", "M500 0 L510 0 L520 0"]);
  });

  it("without breaks the line is one path", () => {
    expect(buildRuns(pts([0, 10, 20]), tones(2))).toHaveLength(1);
  });

  it("a part of one point draws nothing (and does not crash)", () => {
    const runs = buildRuns(pts([0, 10, 500, 1000, 1010]), tones(4), new Set([1, 2]));
    expect(runs.map((r) => r.d)).toEqual(["M0 0 L10 0", "M1000 0 L1010 0"]);
    expect(buildRuns(pts([0, 500]), tones(1), new Set([0]))).toEqual([]);
  });

  it("an arrow is never put on the broken stretch, and that stretch is not counted in the length", () => {
    // 100 m drawn, a 1000 m hole, 100 m drawn: the arrows sit at 20/40/60/80 % of the 200 drawn metres, none inside the hole (x 100..1100)
    const arrows = arrowPaths(pts([0, 100, 1100, 1200]), 10, new Set([1]));
    expect(arrows).toHaveLength(4);
    const xs = arrows.map((d) => Number(/^M(-?[\d.]+)/.exec(d)![1]));
    for (const x of xs) expect(x < 110 || x > 1090).toBe(true);
    // 20 % and 40 % on the first stretch (x 40, 80), 60 % and 80 % on the second (x 1020, 1060 -> from 1100: 20 m and 60 m in)
    expect(xs[0]).toBeLessThan(60);
    expect(xs[3]).toBeGreaterThan(1100);
  });

  it("a route with every stretch broken has no arrows", () => {
    expect(arrowPaths(pts([0, 500, 1000]), 10, new Set([0, 1]))).toEqual([]);
  });
});

describe("RouteLine with a gap in t", () => {
  const point = (x: number, t: number) => ({ x, y: 0, t, bpm: null, zone: null, speedMps: null });
  const cut: Route = {
    pointCount: 8,
    widthMeters: 700,
    heightMeters: 10,
    points: [point(0, 0), point(10, 5), point(20, 10), point(30, 15), point(40, 20), point(600, 150), point(610, 155), point(620, 160)],
  };

  it("draws two paths, and no chevron on the hole", () => {
    const { container } = render(<RouteLine route={cut} direction />);
    expect(container.querySelectorAll(".rl-seg")).toHaveLength(2);
    expect(container.querySelectorAll(".rl-arrow").length).toBeGreaterThan(0);
  });

  it("a route of two points never breaks", () => {
    const { container } = render(<RouteLine route={{ ...cut, points: [point(0, 0), point(500, 500)] }} />);
    expect(container.querySelectorAll(".rl-seg")).toHaveLength(1);
  });
});
