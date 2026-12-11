import { describe, expect, it } from "vitest";
import { buildHrChart, buildTrend, formatTypeKey, formatWhen, formatZoneTime, overlapSentence, zoneRows } from "@/lib/workouts";

describe("overlapSentence", () => {
  it("names the workout and the weekday of startTimeLocal", () => {
    expect(overlapSentence({ name: "Strength", typeKey: "strength_training", startTimeLocal: "2026-11-18T08:00:00" })).toBe(
      "You also did Strength on Wed at 08:00",
    );
  });
  it("falls back to the type, then drops the day when the time is missing", () => {
    expect(overlapSentence({ name: null, typeKey: "strength_training", startTimeLocal: null })).toBe("You also did Strength training");
    expect(overlapSentence({ name: null, typeKey: null, startTimeLocal: "2026-11-19T08:00:00" })).toBe("You also did Other on Thu at 08:00");
  });
});

describe("formatting", () => {
  it("formats zone time in s, min, h", () => {
    expect(formatZoneTime(null)).toBe("—");
    expect(formatZoneTime(45)).toBe("45 s");
    expect(formatZoneTime(1500)).toBe("25 min");
    expect(formatZoneTime(3900)).toBe("1 h 05 min");
  });
  it("renders null typeKey as Other and local times unshifted", () => {
    expect(formatTypeKey(null)).toBe("Other");
    expect(formatWhen("2026-11-18T19:05:00")).toBe("Wed 18 Nov, 19:05");
    expect(formatWhen(null)).toBe("—");
  });
  it("builds zone rows whose bar is the zone's share of the total, null zones stay null", () => {
    const rows = zoneRows([600, null, 1800, 600], [98, 118, null, 157]);
    expect(rows[0]).toMatchObject({ zone: 1, floor: 98, share: 0.2, barFraction: 0.2 });
    expect(rows[1]).toMatchObject({ seconds: null, share: null, barFraction: null });
    expect(rows[2]).toMatchObject({ floor: null, share: 0.6, barFraction: 0.6 });
    for (const r of rows) expect(r.barFraction).toBe(r.share);
    expect(zoneRows([0, 0], null).map((r) => r.barFraction)).toEqual([0, 0]);
    expect(zoneRows(null, null)).toEqual([]);
  });
});

describe("buildHrChart", () => {
  it("returns null without points", () => {
    expect(buildHrChart([], [98])).toBeNull();
  });
  it("scales x over 0..last t and y over the padded range, higher bpm higher up", () => {
    const m = buildHrChart([{ t: 0, bpm: 100 }, { t: 100, bpm: 150 }], [98, 118, 137, 157, 176])!;
    expect(m.yMin).toBe(95);
    expect(m.yMax).toBe(155);
    expect(m.xFor(0)).toBe(m.box.left);
    expect(m.xFor(100)).toBe(m.box.width - m.box.right);
    expect(m.yFor(150)).toBeLessThan(m.yFor(100));
    expect(m.paths).toHaveLength(1);
  });
  it("draws only the floors inside the range, with 1-based zone numbers", () => {
    const m = buildHrChart([{ t: 0, bpm: 100 }, { t: 100, bpm: 150 }], [98, 118, null, 157, 176])!;
    expect(m.floors.map((f) => f.zone)).toEqual([1, 2]);
  });
  it("breaks the line at a gap", () => {
    const pts = [0, 10, 20, 30, 200, 210].map((t) => ({ t, bpm: 120 }));
    expect(buildHrChart(pts, null)!.paths).toHaveLength(2);
  });
  it("copes with one point", () => {
    const m = buildHrChart([{ t: 0, bpm: 90 }], null)!;
    expect(m.paths).toHaveLength(1);
  });
});

describe("buildTrend", () => {
  it("keeps gaps as null and never narrows below the minimum span", () => {
    const t = buildTrend([140, null, 142], 141, 6);
    expect(t.points[1]).toBeNull();
    const flat = buildTrend([140, 141], null, 6);
    expect(Math.abs(flat.points[0]!.y - flat.points[1]!.y)).toBeLessThan(10);
    expect(t.referenceY).not.toBeNull();
  });
  it("is empty when nothing is present", () => {
    expect(buildTrend([null, null], 3, 6)).toEqual({ points: [null, null], referenceY: null });
  });
});
