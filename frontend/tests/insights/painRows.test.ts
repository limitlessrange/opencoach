import { describe, expect, it } from "vitest";
import { bodyLog } from "@/lib/painRows";
import { findingTally, waitingLabel } from "@/lib/insights";
import { painCalf, painLowerBack, patternNoWorkout, patternNotEnough } from "../fixtures/home";
import * as f from "../fixtures/insights";

describe("bodyLog", () => {
  it("lists directional patterns with the tally of occasions, direction in words", () => {
    const log = bodyLog([painLowerBack], 5);
    expect(log.rows.map((r) => [r.text, r.on, r.n])).toEqual([
      ["Lower back worse after basketball", 4, 5],
      ["Lower back better the day after strength training", 4, 5],
    ]);
    expect(log.rows[0].detail).toEqual([
      "Worse 4 of 5 times; the same 1, better 0.",
      "2 of 5 tagged by you, 3 matched automatically.",
      "On other days: worse 1 of 7.",
    ]);
    expect(log.progress).toBe("");
  });

  it("collapses the waiting ones into ONE line and counts enough-data-no-direction ones apart", () => {
    const log = bodyLog([{ ...painLowerBack, patterns: [...painLowerBack.patterns, patternNoWorkout] }, painCalf], 5);
    expect(log.rows).toHaveLength(2);
    expect(log.quiet).toBe(1);
    expect(log.progress).toBe("1 more needs data. Closest: left upper calf after running, 2 of 5.");
  });

  it("no parts: nothing", () => {
    expect(bodyLog([], 5)).toEqual({ rows: [], quiet: 0, progress: "" });
    expect(patternNotEnough.status).toBe("NOT_ENOUGH_DATA");
  });
});

describe("insight helpers for the row", () => {
  it("findingTally: only TYPE and BACK_TO_BACK carry same-direction counts", () => {
    expect(findingTally(f.cardTypeClear)).toEqual({ on: 6, n: 7 });
    expect(findingTally({ ...f.cardTypeClear, strength: "SMALL" })).toBeNull(); // no count beside "not clearly different" (#337)
    expect(findingTally(f.cardRecoveryMorning1)).toBeNull();
    expect(findingTally(f.cardTypeNotEnough)).toBeNull();
  });
  it("waitingLabel names the type and the short group", () => {
    expect(waitingLabel(f.cardTypeNotEnough)).toBe("Hiking");
    expect(waitingLabel(f.cardTimeOfDayNotEnough)).toBe("Yoga, evening sessions");
  });
});
