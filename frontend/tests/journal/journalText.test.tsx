import { describe, expect, it } from "vitest";
import type { Moment } from "@/lib/api";
import { heartRateClause, momentQuestion } from "@/lib/journalText";
import { momentNap, momentRelaxed, momentStress } from "../fixtures/journal";

const withDelta = (delta: number | null): Moment => ({ ...momentRelaxed, heartRate: delta === null ? null : { mean: 64, usual: 64 - delta, delta } });

describe("moment question text", () => {
  it("RELAXED: times, Body Battery and the heart-rate clause", () => {
    expect(momentQuestion(momentRelaxed)).toBe("Very relaxed 15:10–16:00 (+12 Body Battery). Heart rate 12 bpm below your usual for that time. What was it?");
  });

  it("STRESSFUL: one time and the negative impact", () => {
    expect(momentQuestion(momentStress)).toBe("A stressful moment at 09:30 (−6 Body Battery). What was it?");
  });

  it("heart-rate clause: none under 3 bpm, none without a baseline, below and above from 3", () => {
    expect(heartRateClause(withDelta(null))).toBeNull();
    expect(heartRateClause(withDelta(2.9))).toBeNull();
    expect(heartRateClause(withDelta(-2.9))).toBeNull();
    expect(heartRateClause(withDelta(-3))).toBe("Heart rate 3 bpm below your usual for that time.");
    expect(heartRateClause(withDelta(3.4))).toBe("Heart rate 3.4 bpm above your usual for that time.");
    expect(momentQuestion(momentNap)).toContain("Heart rate 4 bpm above your usual");
    expect(momentQuestion(withDelta(1))).toBe("Very relaxed 15:10–16:00 (+12 Body Battery). What was it?");
  });
});
