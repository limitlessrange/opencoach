// "Which spot is asked" (v5 §13.5, BL-263 / BL-295): the one rule for the card, the link, the spot page and the feel block.
import { describe, expect, it } from "vitest";
import { isAsked, isDue, openBeforeToday } from "@/lib/spotAsk";
import { stripQuestions } from "@/lib/status";
import { dueSpots } from "@/lib/dueSpots";
import * as f from "./fixtures/status";

const TODAY = "2026-12-01";
const spot = (since: string, answeredToday = false, part = "knee-left") => ({ part, since, answeredToday });

describe("spotAsk", () => {
  it("a spot open before today is asked; one reported for the first time today is asked nowhere", () => {
    expect(openBeforeToday("2026-11-30", TODAY)).toBe(true);
    expect(openBeforeToday(TODAY, TODAY)).toBe(false);
    expect(isDue(spot("2026-11-30"), TODAY)).toBe(true);
    expect(isDue(spot(TODAY), TODAY)).toBe(false);
    expect(isAsked(spot(TODAY), TODAY, new Set())).toBe(false);
  });

  it("a spot with an answer of today stays asked: stored, held, and a day-1 spot answered 'Weg' and reported again", () => {
    expect(isAsked(spot("2026-11-30", true), TODAY, new Set())).toBe(true);
    expect(isAsked(spot(TODAY, true), TODAY, new Set())).toBe(true); // stored (the status says so)
    expect(isAsked(spot(TODAY), TODAY, new Set(["knee-left"]))).toBe(true); // held or answered in the queue
    expect(isAsked(spot(TODAY), TODAY, new Set(["other"]))).toBe(false);
    expect(isDue(spot("2026-11-30", true), TODAY)).toBe(false); // answered: not due, but still asked above
  });

  it("the card's questions leave out a day-1 spot, even when an older /api/home lists it", () => {
    const day1 = { ...f.calf, part: "knee-left", since: f.morning.date, day: 1 };
    const s = { ...f.morning, recovery: { ...f.morning.recovery, spots: [f.calf, day1] } };
    const home = f.homeFor(s);
    const withDay1 = { ...home, body: { ...home.body, followUps: [...home.body.followUps, { part: "knee-left", last: { date: s.date, kind: day1.kind, severity: day1.severity }, onsetAfter: [], since: s.date }] } };
    expect(stripQuestions(s, withDay1).map((q) => q.part)).toEqual([f.calf.part]);
  });

  it("the feel block's due rows leave out a day-1 spot", () => {
    const day1 = { ...f.calf, part: "knee-left", since: f.morning.date, day: 1 };
    const s = { ...f.morning, recovery: { ...f.morning.recovery, spots: [f.calf, day1] } };
    expect(dueSpots(s, s.date).map((x) => x.part)).toEqual([f.calf.part]);
  });
});
