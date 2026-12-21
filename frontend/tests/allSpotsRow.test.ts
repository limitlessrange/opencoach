// Design v5 §13.5 "All sore spots in one tap" (BL-264): when the row stands, who is one of "all", and one test per row of the state table
// (what is selected in the row, which line it says). The twin of the app's AllSpotsRowTest. The card has its own tests (CheckInAllSpots.test.tsx).
import { describe, expect, it } from "vitest";
import { allMembers, allReserve, allSpotsStands, allSpotsState, allTargets, bindNumber, isSilent, leavingAt, scrollDelta } from "@/lib/allSpotsRow";
import type { BodyAnswer } from "@/lib/api";
import type { SaverView, TrackState } from "@/lib/checkinSaver";

const a = "knee-left";
const b = "calf-right";
const c = "hip-left";
const members = [a, b, c];

const saved: TrackState = { kind: "saved" };
const pending: TrackState = { kind: "pending" };
const failed = (value: BodyAnswer = "SAME", retrying = false): TrackState => ({ kind: "failed", value, retrying });
const refused = (value: BodyAnswer = "SAME"): TrackState => ({ kind: "refused", value });
const view = (picked: Record<string, BodyAnswer> = {}, tracks: Record<string, TrackState> = {}): SaverView => ({ picked, tracks, complete: false });
const every = <T,>(x: T): Record<string, T> => Object.fromEntries(members.map((m) => [m, x]));

describe("allSpotsRow: when the row stands", () => {
  it("stands for three due spots and not for two", () => {
    expect(allSpotsStands(3, false)).toBe(true);
    expect(allSpotsStands(5, false)).toBe(true);
    expect(allSpotsStands(2, false)).toBe(false);
    expect(allSpotsStands(1, false)).toBe(false);
    expect(allSpotsStands(0, false)).toBe(false);
  });
  it("is not there under Wijzig on an answered day", () => {
    expect(allSpotsStands(4, true)).toBe(false);
  });
});

describe("allSpotsRow: who is one of all", () => {
  it("all is every spot with its mark and day and no name-only row", () => {
    expect(allMembers([[a, true], [b, false], [c, true]], new Set())).toEqual([a, c]);
  });
  it("a spot refused before the last tap in the row is no longer one of all", () => {
    expect(allMembers([[a, true], [b, true], [c, true]], new Set([b]))).toEqual([a, c]);
  });
  it("the row leaves a refused spot only from its next tap: leavingAt names who refused now", () => {
    expect(leavingAt(view({}, { [b]: refused() }))).toEqual(new Set([b]));
    expect(leavingAt(view())).toEqual(new Set());
  });
  it("a spot held in the visit joins all, the number goes up, and the next tap in the row answers it", () => {
    const d = "shin-left";
    const four = allMembers([[a, true], [b, true], [c, true], [d, true]], new Set());
    expect(four).toEqual([a, b, c, d]);
    expect(allSpotsState(four, view()).line).toEqual({ kind: "once", n: 4 });
    // d was answered Beter on its own page (still under way): a tap on Zelfde in the row answers it too
    expect(allTargets(four, view({ [d]: "BETTER" }, { [d]: pending }), "SAME")).toEqual(four);
  });
});

describe("allSpotsRow: the state table, one test per row", () => {
  it("table: just opened -> nothing selected, 'one tap for all 3'", () => {
    expect(allSpotsState(members, view())).toEqual({ selected: null, line: { kind: "once", n: 3 } });
  });

  it("table: tap on Zelfde -> selected at once, the line stays 'one tap for all 3' until every answer is in", () => {
    const picked = every<BodyAnswer>("SAME");
    expect(allSpotsState(members, view(picked, every(pending)))).toEqual({ selected: "SAME", line: { kind: "once", n: 3 } });
    // two are in, one still under way
    expect(allSpotsState(members, view(picked, { [a]: saved, [b]: saved, [c]: pending })).line).toEqual({ kind: "once", n: 3 });
  });

  it("table: all are stored -> 'Zelfde', 'Alle 3 opgeslagen'", () => {
    expect(allSpotsState(members, view(every<BodyAnswer>("SAME"), every(saved)))).toEqual({ selected: "SAME", line: { kind: "saved", n: 3 } });
  });

  it("table: one is not stored -> nothing selected, 'Bij 1 plek niet opgeslagen'", () => {
    const s = allSpotsState(members, view({ [a]: "SAME", [b]: "SAME" }, { [a]: saved, [b]: saved, [c]: failed() }));
    expect(s).toEqual({ selected: null, line: { kind: "failed", n: 1 } });
  });

  it("table: none is stored (no connection) -> 'Bij 3 plekken niet opgeslagen', nothing selected", () => {
    expect(allSpotsState(members, view({}, every(failed())))).toEqual({ selected: null, line: { kind: "failed", n: 3 } });
  });

  it("table: then a word in the row again -> that word selected, back to 'one tap for all 3'", () => {
    expect(allSpotsState(members, view(every<BodyAnswer>("BETTER"), every(pending)))).toEqual({ selected: "BETTER", line: { kind: "once", n: 3 } });
  });

  it("table: a spot that already had this word stored is not sent again; the others are (also one with another answer, and a failed one)", () => {
    const v = view({ [a]: "SAME", [b]: "WORSE", [c]: "SAME" }, { [a]: saved, [b]: saved, [c]: failed() });
    expect(allTargets(members, v, "SAME")).toEqual([b, c]);
    expect(allTargets(members, view(), "SAME")).toEqual(members);
    // under way with the same word: not sent twice
    expect(allTargets(members, view({ [a]: "SAME" }, { [a]: pending }), "SAME")).toEqual([b, c]);
  });

  it("table: Opnieuw under one spot -> the word is selected as soon as that spot shows it, the line stays 'Bij 1 plek' until it is in, then 'Alle 3 opgeslagen'", () => {
    const picked = every<BodyAnswer>("SAME");
    const retrying = allSpotsState(members, view(picked, { [a]: saved, [b]: saved, [c]: failed("SAME", true) }));
    expect(retrying).toEqual({ selected: "SAME", line: { kind: "failed", n: 1 } });
    expect(allSpotsState(members, view(picked, every(saved))).line).toEqual({ kind: "saved", n: 3 });
  });

  it("table: one spot changed by itself -> nothing selected, 'one tap for all 3'", () => {
    const s = allSpotsState(members, view({ [a]: "SAME", [b]: "WORSE", [c]: "SAME" }, every(saved)));
    expect(s).toEqual({ selected: null, line: { kind: "once", n: 3 } });
  });

  it("table: three spots answered one by one with the same word -> that word, 'Alle 3 opgeslagen'", () => {
    expect(allSpotsState(members, view(every<BodyAnswer>("GONE"), every(saved)))).toEqual({ selected: "GONE", line: { kind: "saved", n: 3 } });
  });

  it("table: one is refused for good -> nothing selected, 'Bij 1 plek niet opgeslagen'", () => {
    const s = allSpotsState(members, view({ [a]: "SAME", [c]: "SAME" }, { [a]: saved, [b]: refused(), [c]: saved }));
    expect(s).toEqual({ selected: null, line: { kind: "failed", n: 1 } });
  });

  it("table: from the next tap a refused spot is not one of all and the number goes down", () => {
    const refusedNow = view({ [a]: "SAME", [c]: "SAME" }, { [a]: saved, [b]: refused(), [c]: saved });
    const left = allMembers(members.map((m) => [m, true] as const), leavingAt(refusedNow));
    expect(left).toEqual([a, c]);
    expect(allSpotsState(left, view({ [a]: "SAME" }, { [a]: saved, [b]: refused() })).line).toEqual({ kind: "once", n: 2 });
    const done = allSpotsState(left, view({ [a]: "BETTER", [c]: "BETTER" }, { [a]: saved, [c]: saved, [b]: refused() }));
    expect(done).toEqual({ selected: "BETTER", line: { kind: "saved", n: 2 } });
  });

  it("table: to a spot page and back -> the row holds no state of its own: the same view gives the same row", () => {
    const v = view(every<BodyAnswer>("SAME"), every(saved));
    expect(allSpotsState(members, v)).toEqual(allSpotsState(members, v));
    expect(allSpotsState(members, v).line).toEqual({ kind: "saved", n: 3 });
  });
});

describe("allSpotsRow: rulings after the reviews", () => {
  it("the line waits for every save: 'not saved' comes only when no spot is still under way", () => {
    const picked = every<BodyAnswer>("SAME");
    expect(allSpotsState(members, view(picked, { [a]: failed(), [b]: pending, [c]: pending })).line).toEqual({ kind: "once", n: 3 });
    expect(allSpotsState(members, view(picked, { [a]: failed(), [b]: saved, [c]: pending })).line).toEqual({ kind: "once", n: 3 });
    expect(allSpotsState(members, view(picked, { [a]: failed(), [b]: saved, [c]: saved })).line).toEqual({ kind: "failed", n: 1 });
  });

  it("the room of the line is that of the tallest of its four lines", () => {
    expect(allReserve(4)).toEqual([
      { kind: "once", n: 4 },
      { kind: "saved", n: 4 },
      { kind: "failed", n: 4 },
      { kind: "failed", n: 1 },
    ]);
  });

  it("the number is bound to one neighbour only: the word before it, or the word after it when it starts the line", () => {
    const nb = String.fromCharCode(0xa0);
    expect(bindNumber("Eén tik voor alle 3", 3)).toBe(`Eén tik voor alle${nb}3`);
    expect(bindNumber("Alle 3 opgeslagen", 3)).toBe(`Alle${nb}3 opgeslagen`);
    expect(bindNumber("Bij 3 plekken niet opgeslagen", 3)).toBe(`Bij${nb}3 plekken niet opgeslagen`);
    expect(bindNumber("3 spots were not saved", 3)).toBe(`3${nb}spots were not saved`);
    expect(bindNumber("1 spot was not saved", 1)).toBe(`1${nb}spot was not saved`);
    expect(bindNumber("Bij 1 plek niet opgeslagen", 1)).toBe(`Bij${nb}1 plek niet opgeslagen`);
    // never bound on both sides
    expect(bindNumber("Eén tik voor alle 3", 3).split(nb)).toHaveLength(2);
    expect(bindNumber("Alle 3 opgeslagen", 3).split(nb)).toHaveLength(2);
  });

  it("a spot tapped from the row keeps its own line silent, a spot tapped by itself speaks", () => {
    expect(isSilent(a, new Set([a, b]))).toBe(true);
    expect(isSilent(c, new Set([a, b]))).toBe(false);
  });
});

describe("allSpotsRow: when it opens", () => {
  it("a row too low moves up to stand 8 above the bar", () => {
    // viewport 800, dock 88: the row ends at 900 -> bottom limit 800 - 88 - 8 = 704, so 196 up
    expect(scrollDelta(700, 900, 800, 88, 8, false)).toBe(196);
  });
  it("a row that already stands clear of the bar does not move", () => {
    expect(scrollDelta(300, 500, 800, 88, 8, false)).toBe(0);
  });
  it("a row taller than the room never pushes its top out of the page", () => {
    expect(scrollDelta(300, 1500, 800, 88, 8, false)).toBe(292);
  });
  it("with no bar at the bottom (wide) only the viewport counts", () => {
    expect(scrollDelta(700, 900, 800, 0, 8, false)).toBe(108);
  });
  it("at large text the title comes to the top", () => {
    expect(scrollDelta(600, 2600, 800, 88, 8, true)).toBe(592);
  });
  it("at large text the title comes to the top even when the row already fits above the bar", () => {
    expect(scrollDelta(300, 500, 800, 88, 8, true)).toBe(292);
    expect(scrollDelta(300, 500, 800, 88, 8, false)).toBe(0);
  });
  it("never scrolls down", () => {
    expect(scrollDelta(4, 200, 800, 88, 8, true)).toBe(0);
  });
});
