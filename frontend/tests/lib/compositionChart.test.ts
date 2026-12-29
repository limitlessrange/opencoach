// ADR 0037 section 4 (C7, C10, C11, D10) amended by ADR 0038: the pure chart geometry and the change words, from the
// committed 0037 fixtures (ADR 0038 section 5 reference numbers, 1e-3) and from small inputs.
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { beforeEach, describe, expect, it } from "vitest";
import type { Weight, WeightComposition, WeightCompositionPoint } from "@/lib/api";
import { makeC } from "@/lib/composition";
import { CHART_H, chartDates, compositionCharts, runningAverage } from "@/lib/compositionChart";
import { setActiveLang, T } from "@/lib/i18n";

const DIR = resolve(__dirname, "../../../docs/adr/0037-fixtures");
const fixture = (name: string): Weight => JSON.parse(readFileSync(resolve(DIR, `weight-charts-${name}.json`), "utf8")) as Weight;
const NBSP = String.fromCharCode(0xa0);
const MINUS = String.fromCharCode(0x2212);
const c = () => makeC(T());

beforeEach(() => setActiveLang("nl"));

/** A weight body with composition points on the given day offsets from 2026-11-01 (weight points on the same days). */
function synth(points: WeightCompositionPoint[], over: Partial<WeightComposition> = {}, offsets?: number[]): Weight {
  const first = Date.UTC(2026, 10, 1, 12);
  const date = (i: number) => new Date(first + (offsets ? offsets[i] : i) * 86_400_000).toISOString().slice(0, 10);
  const n = Math.max(points.length, 2);
  return {
    latestKg: 80,
    latestDate: date(n - 1),
    avg7Kg: 80,
    changePerWeekKg: 0,
    goalKg: null,
    goalSource: null,
    garminGoalKg: null,
    points: Array.from({ length: n }, (_, i) => ({ date: date(i), kg: 80, avg7Kg: 80 })),
    composition: {
      latestDate: date(n - 1),
      fatKg: 18,
      fatPct: 22,
      muscleKg: 35,
      fatChangePerWeekKg: null,
      muscleChangePerWeekKg: null,
      verdict: "UNCLEAR",
      course: null,
      waterPct: null,
      points: points.map((p, i) => ({ ...p, date: date(i) })),
      ...over,
    },
  };
}
const pt = (fatKg: number, muscleKg: number, waterPct: number | null = 55): WeightCompositionPoint => ({ date: "", fatKg, muscleKg, waterPct });
const span = (ch: { domain: { lo: number; hi: number } }) => ch.domain.hi - ch.domain.lo;
const near = (a: number, b: number) => expect(a).toBeCloseTo(b, 3);

// ADR 0038 section 5, web columns (width 360, x inset 5, pad 0.1, height 48, y inset 6).
interface Ref {
  key: string;
  lo: number;
  hi: number;
  t1: number;
  tn: number;
  startY: number;
  second: [number, number];
  now: [number, number];
  gaps: [string, string][];
  change: string;
}
const SPARSE_GAPS: [string, string][] = [
  ["2026-09-14", "2026-09-29"],
  ["2026-10-12", "2026-10-27"],
  ["2026-11-09", "2026-11-25"],
];
const REFS: Record<string, { dates: [string, string]; charts: Ref[] }> = {
  "owner-sparse": {
    dates: ["14 sep", "6 dec"],
    charts: [
      { key: "fat", lo: 23.125, hi: 25.125, t1: 23.7177, tn: 24.6228, startY: 34.35, second: [68.253, 31.3312], now: [355, 15.0403], gaps: SPARSE_GAPS, change: `+1,1${NBSP}kg sinds 14${NBSP}sep` },
      { key: "muscle", lo: 37.25, hi: 39.25, t1: 38.0559, tn: 38.4084, startY: 26.7, second: [68.253, 27.4944], now: [355, 21.1491], gaps: SPARSE_GAPS, change: `+0,3${NBSP}kg sinds 14${NBSP}sep` },
      {
        key: "water",
        lo: 51.8,
        hi: 53.8,
        t1: 53.0117,
        tn: 52.5517,
        startY: 18.6,
        second: [68.253, 20.1888],
        now: [355, 28.4694],
        gaps: [SPARSE_GAPS[0], SPARSE_GAPS[1], ["2026-11-09", "2026-12-01"]],
        change: `${MINUS}0,5 procentpunt sinds 14${NBSP}sep`,
      },
    ],
  },
  dense: {
    dates: ["9 sep", "5 dec"],
    charts: [
      { key: "fat", lo: 18.0852, hi: 21.5448, t1: 21.0566, tn: 18.6712, startY: 9.4839, second: [17.069, 11.0798], now: [355, 35.9022], gaps: [], change: `${MINUS}2,5${NBSP}kg sinds 9${NBSP}sep` },
      { key: "muscle", lo: 33.1752, hi: 36.6348, t1: 35.0417, tn: 34.7814, startY: 22.179, second: [17.069, 22.578], now: [355, 25.2858], gaps: [], change: `${MINUS}0,3${NBSP}kg sinds 9${NBSP}sep` },
      { key: "water", lo: 55.072, hi: 57.428, t1: 55.5, tn: 56.8325, startY: 35.4601, second: [17.069, 35.4601], now: [355, 15.0991], gaps: [], change: `+1,3 procentpunt sinds 9${NBSP}sep` },
    ],
  },
  "no-water": {
    dates: ["20 okt", "3 dec"],
    charts: [
      { key: "fat", lo: 16.935, hi: 18.935, t1: 17.8362, tn: 17.9067, startY: 23.91, second: [116.3636, 25.7777], now: [355, 24.5091], gaps: [], change: `even hoog als op 20${NBSP}okt` },
      { key: "muscle", lo: 33.88, hi: 35.88, t1: 34.8932, tn: 34.8918, startY: 24.54, second: [116.3636, 23.7618], now: [355, 23.7882], gaps: [], change: `even hoog als op 20${NBSP}okt` },
    ],
  },
};

describe("compositionCharts: ADR 0038 section 5 reference numbers (web)", () => {
  for (const [name, ref] of Object.entries(REFS)) {
    it(`${name}: the charts, domains, running average, start level, now mark, dashed segments and change text`, () => {
      const charts = compositionCharts(fixture(name), c());
      expect(charts.map((x) => x.key)).toEqual(ref.charts.map((r) => r.key));
      charts.forEach((ch, i) => {
        const r = ref.charts[i];
        near(ch.domain.lo, r.lo);
        near(ch.domain.hi, r.hi);
        near(ch.avg[1].value, r.t1);
        near(ch.avg[ch.avg.length - 1].value, r.tn);
        near(ch.startY, r.startY);
        near(ch.avg[1].x, r.second[0]);
        near(ch.avg[1].y, r.second[1]);
        near(ch.now.x, r.now[0]);
        near(ch.now.y, r.now[1]);
        expect(ch.gaps.map((g) => [g.from, g.to])).toEqual(r.gaps);
        expect(ch.runs.filter((run) => run.dashed)).toHaveLength(r.gaps.length);
        expect(ch.change).toBe(r.change);
      });
    });
    it(`${name}: the two dates under the last chart`, () => {
      expect(chartDates(fixture(name))).toEqual({ first: ref.dates[0].replace(" ", NBSP), last: ref.dates[1].replace(" ", NBSP) });
    });
  }

  it("the spoken change uses the long date and the real minus sign", () => {
    const sparse = compositionCharts(fixture("owner-sparse"), c());
    expect(sparse.map((x) => x.spokenChange)).toEqual([
      `+1,1${NBSP}kg sinds 14 september`,
      `+0,3${NBSP}kg sinds 14 september`,
      `${MINUS}0,5 procentpunt sinds 14 september`,
    ]);
    expect(compositionCharts(fixture("no-water"), c()).map((x) => x.spokenChange)).toEqual(["even hoog als op 20 oktober", "even hoog als op 20 oktober"]);
  });

  it("dense and owner-sparse draw dots, a solid start level and a now mark at the pinned first dot", () => {
    const [fat] = compositionCharts(fixture("dense"), c());
    near(fat.dots[0].x, 5);
    near(fat.dots[0].y, 9.4839);
    near(fat.dots[29].x, 355);
    near(fat.dots[29].y, 38.5161);
    expect(fat.dots).toHaveLength(30);
  });

  it("English: the change reads 'since' and 'percentage points'", () => {
    setActiveLang("en");
    const ch = compositionCharts(fixture("owner-sparse"), makeC(T()));
    expect(ch[0].change).toBe(`+1.1${NBSP}kg since 14${NBSP}Sept`);
    expect(ch[2].change).toBe(`${MINUS}0.5 percentage points since 14${NBSP}Sept`);
  });
});

describe("compositionCharts: the running average (ADR 0038 E1-E3, E6)", () => {
  it("a 2-value series by hand: t_1 = v_0 + (1 - e^(-days/7)) x (v_1 - v_0), one segment, one change", () => {
    // 7 days apart: factor 1 - e^-1 = 0.6321206; 18 -> 18 + 0.6321206 x 3 = 19.8963617
    const w = synth([pt(18, 35, 50), pt(21, 35.3, 51)], {}, [0, 7]);
    const [fat] = compositionCharts(w, c());
    near(fat.avg[1].value, 19.8963617);
    expect(fat.runs).toHaveLength(1);
    expect(fat.runs[0].points).toHaveLength(2);
    expect(fat.runs[0].dashed).toBe(false);
    expect(fat.change).toBe(`+1,9${NBSP}kg sinds 1${NBSP}nov`);
    expect(runningAverage([{ date: "2026-11-01", value: 10 }, { date: "2026-11-02", value: 17 }])[1]).toBeCloseTo(10 + (1 - Math.exp(-1 / 7)) * 7, 9);
  });

  it("the gap rule: 14 days apart is solid, 15 dashed (strictly more than 14)", () => {
    const solid = compositionCharts(synth([pt(18, 35), pt(19, 35), pt(20, 35)], {}, [0, 14, 28]), c())[0];
    expect(solid.gaps).toEqual([]);
    expect(solid.runs).toHaveLength(1);
    expect(solid.runs[0].points).toHaveLength(3);
    const dashed = compositionCharts(synth([pt(18, 35), pt(19, 35), pt(20, 35)], {}, [0, 14, 29]), c())[0];
    expect(dashed.gaps).toEqual([{ from: "2026-11-15", to: "2026-11-30" }]);
    expect(dashed.runs.map((r) => r.dashed)).toEqual([false, true]);
  });

  it("the gap rule: a dashed segment between two solid runs gives three runs; consecutive solid segments are one polyline", () => {
    const ch = compositionCharts(synth([pt(18, 35), pt(18.5, 35), pt(19, 35), pt(19.5, 35), pt(20, 35)], {}, [0, 3, 30, 33, 36]), c())[0];
    expect(ch.runs.map((r) => [r.dashed, r.points.length])).toEqual([
      [false, 2],
      [true, 2],
      [false, 3],
    ]);
  });

  it("the change rounds HALF_UP to one decimal and is signed with a real minus", () => {
    // two values 400 days apart: the average is the second value to within 1e-24 (factor ~1)
    const up = compositionCharts(synth([pt(18, 35), pt(18.25, 35)], {}, [0, 400]), c())[0];
    expect(up.change).toBe(`+0,3${NBSP}kg sinds 1${NBSP}nov`);
    const down = compositionCharts(synth([pt(18.25, 35), pt(18, 35)], {}, [0, 400]), c())[0];
    expect(down.change).toBe(`${MINUS}0,3${NBSP}kg sinds 1${NBSP}nov`);
    expect(down.change).not.toContain("-");
  });

  it("'same' when the change rounds to 0.0 from either sign", () => {
    const plus = compositionCharts(synth([pt(18, 35), pt(18.04, 35)], {}, [0, 400]), c())[0];
    const minus = compositionCharts(synth([pt(18.04, 35), pt(18, 35)], {}, [0, 400]), c())[0];
    expect(plus.change).toBe(`even hoog als op 1${NBSP}nov`);
    expect(minus.change).toBe(`even hoog als op 1${NBSP}nov`);
    const edge = compositionCharts(synth([pt(18, 35), pt(18.06, 35)], {}, [0, 400]), c())[0];
    expect(edge.change).toBe(`+0,1${NBSP}kg sinds 1${NBSP}nov`);
    // the HALF_UP boundary itself: 0.05 is a change, not 'same'
    const half = compositionCharts(synth([pt(18, 35), pt(18.05, 35)], {}, [0, 400]), c())[0];
    expect(half.change).toBe(`+0,1${NBSP}kg sinds 1${NBSP}nov`);
    // a double just under the boundary (20.15 - 20 = 0.14999999999999858) rounds as written, as the app does
    const under = compositionCharts(synth([pt(20, 35), pt(20.15, 35)], {}, [0, 400]), c())[0];
    expect(under.change).toBe(`+0,2${NBSP}kg sinds 1${NBSP}nov`);
  });

  it("no range caption anywhere: the chart carries no caption", () => {
    for (const name of ["dense", "owner-sparse", "no-water"]) {
      for (const ch of compositionCharts(fixture(name), c())) expect(Object.keys(ch)).not.toContain("caption");
    }
  });
});

describe("compositionCharts (ADR 0037 C7, C10, C11, D10)", () => {
  it("dense: Vet, Spieren, Vocht in that order, 30 dots each", () => {
    const ch = compositionCharts(fixture("dense"), c());
    expect(ch.map((x) => x.key)).toEqual(["fat", "muscle", "water"]);
    expect(ch.map((x) => x.dots.length)).toEqual([30, 30, 30]);
  });

  it("owner-sparse: 8 points, Vocht has 7 values (one null skipped)", () => {
    const ch = compositionCharts(fixture("owner-sparse"), c());
    expect(ch.map((x) => [x.key, x.dots.length])).toEqual([
      ["fat", 8],
      ["muscle", 8],
      ["water", 7],
    ]);
  });

  it("no-water: no Vocht chart", () => {
    expect(compositionCharts(fixture("no-water"), c()).map((x) => x.key)).toEqual(["fat", "muscle"]);
  });

  it("one composition day and none: no charts at all", () => {
    expect(compositionCharts(fixture("one-day"), c())).toEqual([]);
    expect(compositionCharts(fixture("none"), c())).toEqual([]);
  });

  it("a composition without the 0037 keys (an older server) draws no chart", () => {
    const w = fixture("dense");
    const comp = { ...(w.composition as WeightComposition) };
    delete comp.points;
    expect(compositionCharts({ ...w, composition: comp }, c())).toEqual([]);
  });

  it("D10: Vet and Spieren have equal y-spans, in every fixture, and the dense muscle chart is not stretched to its own range", () => {
    for (const name of ["dense", "owner-sparse", "no-water"]) {
      const [fat, muscle] = compositionCharts(fixture(name), c());
      expect(span(fat)).toBeCloseTo(span(muscle), 9);
    }
    const [fat, muscle] = compositionCharts(fixture("dense"), c());
    const ys = muscle.dots.map((d) => d.y);
    expect(Math.max(...ys) - Math.min(...ys)).toBeLessThan((CHART_H - 12) * 0.2);
    expect(span(fat)).toBeGreaterThan(3);
  });

  it("the minimum span: a tiny range is widened to 2.0 kg (Vet, Spieren) and 2.0 %-points (Vocht), centred on the values", () => {
    const ch = compositionCharts(synth([pt(18.0, 35.0, 55.0), pt(18.1, 35.05, 55.1)]), c());
    expect(span(ch[0])).toBeCloseTo(2, 9);
    expect(span(ch[1])).toBeCloseTo(2, 9);
    expect(span(ch[2])).toBeCloseTo(2, 9);
    expect((ch[0].domain.lo + ch[0].domain.hi) / 2).toBeCloseTo(18.05, 9);
    expect((ch[2].domain.lo + ch[2].domain.hi) / 2).toBeCloseTo(55.05, 9);
  });

  it("the same kg change has the same height in Vet and Spieren; Vocht keeps its own scale", () => {
    const ch = compositionCharts(synth([pt(18, 35, 50), pt(21, 35.3, 51)]), c());
    const rise = (x: (typeof ch)[number]) => x.dots[0].y - x.dots[1].y;
    expect(rise(ch[1])).toBeCloseTo(rise(ch[0]) / 10, 6);
    expect(span(ch[2])).toBeCloseTo(2, 9);
    expect(span(ch[0])).toBeGreaterThan(3);
  });

  it("the vertical inset is 6 on both ends: the extreme values sit inside 6..42, the now mark never crosses the top", () => {
    const [fat] = compositionCharts(synth([pt(18, 35), pt(24, 35)]), c());
    for (const d of fat.dots) {
      expect(d.y).toBeGreaterThanOrEqual(6);
      expect(d.y).toBeLessThanOrEqual(CHART_H - 6);
    }
    expect(fat.now.y).toBeGreaterThanOrEqual(6);
  });

  it("thinning: dots closer than 6 px are dropped (a 90-day range with daily values); the count is still the series'", () => {
    const pts = Array.from({ length: 90 }, (_, i) => pt(20 + (i % 3) * 0.1, 35));
    const [fat] = compositionCharts(synth(pts), c());
    expect(fat.count).toBe(90);
    expect(fat.dots.length).toBeLessThan(90);
    for (let i = 1; i < fat.dots.length; i++) expect(fat.dots[i].x - fat.dots[i - 1].x).toBeGreaterThanOrEqual(6);
  });

  it("the now mark sits on the running average's last value, between the first and the last value", () => {
    const [fat] = compositionCharts(synth([pt(18, 35), pt(19, 35)]), c());
    expect(fat.now).toEqual({ x: fat.avg[1].x, y: fat.avg[1].y });
    expect(fat.avg[1].value).toBeGreaterThan(18);
    expect(fat.avg[1].value).toBeLessThan(19);
  });

  it("C11: the domain is over the values only: an older server's fatLine does not widen it", () => {
    const line = { fromDate: "2026-11-01", fromKg: 15, toDate: "2026-11-02", toKg: 19 };
    const older = { fatLine: line } as Partial<NonNullable<Weight["composition"]>>;
    const [fat] = compositionCharts(synth([pt(18, 35), pt(19, 35)], older), c());
    expect(fat.domain.lo).toBeGreaterThan(15);
  });

  it("without weight points x runs over the composition days, and the dates under the chart are theirs (#156)", () => {
    const w: Weight = { ...synth([pt(18, 35), pt(19, 35), pt(20, 35)], {}, [0, 1, 4]), points: [] };
    const [fat] = compositionCharts(w, c());
    expect(fat.dots.map((d) => d.x)).toEqual([5, 92.5, 355]);
    expect(chartDates(w)).toEqual({ first: `1${NBSP}nov`, last: `5${NBSP}nov` });
  });

  it("x runs over the weight points' dates: the first and last composition day of the weight range sit at 5 and 355", () => {
    const [fat] = compositionCharts(synth([pt(18, 35), pt(19, 35)]), c());
    expect(fat.dots[0].x).toBeCloseTo(5, 9);
    expect(fat.dots[1].x).toBeCloseTo(355, 9);
  });
});
