import { describe, expect, it } from "vitest";
import { formatEffectDelta, metricLabel } from "@/lib/insights";
import {
  alsoWorkoutText,
  journalDays,
  journalEmptyText,
  journalFinding,
  journalProgress,
  journalTally,
  metricTable,
  journalCompared,
} from "@/lib/journalInsights";
import { keepHint, patternKey, patternWhat } from "@/lib/painCopy";
import { bodyLog } from "@/lib/painRows";
import * as j from "../fixtures/journal";

describe("journalFinding", () => {
  it("next-morning CLEAR WORSE: after {item}, size and direction in words, like the session rows", () => {
    expect(journalFinding(j.cardAlcohol)).toBe("After alcohol: HRV 7.4 ms lower the next morning");
  });
  it("next-morning CLEAR BETTER", () => {
    expect(journalFinding(j.cardSaunaBetter)).toBe("After sauna: sleep score 5.3 points higher the next morning");
  });
  it("sleep duration reads shorter, in minutes", () => {
    expect(journalFinding(j.cardAlcoholSleep)).toBe("After alcohol: sleep duration 25 min shorter the next morning");
  });
  it("same-day DAY_STRESS: 'On {item} days' without a doubled article", () => {
    expect(journalFinding(j.cardStressfulDayStress)).toBe("On stressful days: average stress 6.2 points higher");
  });
  it("same-day DAY_RECHARGE", () => {
    expect(journalFinding(j.cardMassageRecharge)).toBe("On sports massage days: Body Battery recharge 11.0 points higher");
  });
  it("same-day sentences read naturally for every item", () => {
    const say = (item: (typeof j.cardStressfulDayStress)["item"]) => journalFinding({ ...j.cardStressfulDayStress, item })?.split(":")[0];
    expect(say("SCREEN_IN_BED")).toBe("On days with screen time in bed");
    expect(say("LATE_MEAL")).toBe("On days with a late heavy meal");
    expect(say("ILL")).toBe("On days you felt ill");
    expect(say("TRAVEL")).toBe("On travel days");
    expect(say("ALCOHOL")).toBe("On days with alcohol");
    expect(say("COLD_EXPOSURE")).toBe("On days with a cold shower or ice bath");
  });
  it("SMALL: no clear difference yet", () => {
    expect(journalFinding(j.cardMassageSmall)).toBe("Sports massage: no clear difference yet");
  });
  it("a waiting card has no sentence; never causal words", () => {
    expect(journalFinding(j.cardSaunaWaiting)).toBeNull();
    for (const c of [j.cardAlcohol, j.cardSaunaBetter, j.cardStressfulDayStress, j.cardMassageSmall]) {
      expect(journalFinding(c)).not.toMatch(/caus|because|cure/i);
    }
  });
  it("says 'compared with days without' once, in the section footer, not on every row", () => {
    expect(journalFinding(j.cardAlcohol)).not.toMatch(/compared|times\)/);
    expect(journalCompared()).toBe("Each compared with the days you did not log it.");
  });
});

describe("metric labels and sizes for the new metrics", () => {
  it("labels", () => {
    expect(metricLabel("DAY_STRESS")).toBe("average stress");
    expect(metricLabel("DAY_RECHARGE")).toBe("Body Battery recharge");
    expect(metricLabel("HRV")).toBe("HRV");
  });
  it("points", () => {
    expect(formatEffectDelta("DAY_STRESS", -4)).toBe("4.0 points");
    expect(formatEffectDelta("DAY_RECHARGE", null)).toBe("—");
  });
});

describe("tally, details, table", () => {
  it("tally = the WITH days that went the headline's way", () => {
    expect(journalTally(j.cardAlcohol)).toEqual({ on: 6, n: 6 });
    expect(journalTally({ ...j.cardAlcohol, strength: "SMALL" })).toBeNull(); // no count beside "no clear difference yet" (#337)
    expect(journalTally(j.cardSaunaWaiting)).toBeNull();
  });
  it("metric table: 7 rows in order, signed, null as an em dash", () => {
    const rows = metricTable(j.cardAlcohol);
    expect(rows.map((r) => r.metric)).toEqual(j.JOURNAL_METRIC_ORDER);
    expect(rows[0]).toMatchObject({ label: "HRV", with: "−6.9 ms", without: "+0.5 ms" });
    expect(rows[2]).toMatchObject({ label: "sleep score", with: "—", without: "—" });
    expect(rows[1].without).toBe("−0.2 bpm");
  });
  it("also-workout line only when > 0", () => {
    expect(alsoWorkoutText(j.cardAlcohol)).toBe("2 of these days also had a workout.");
    expect(alsoWorkoutText(j.cardMassageSmall)).toBeNull();
  });
  it("dates: short form, newest first as given, capped at 20 with 'earlier'", () => {
    expect(journalDays(j.cardAlcohol)).toEqual({ shown: ["15 Nov", "8 Nov"], earlier: 0 });
    const many = journalDays(j.cardAlcoholManyDays);
    expect(many.shown).toHaveLength(20);
    expect(many.earlier).toBe(5);
  });
});

describe("journalProgress", () => {
  it("ONE line for all waiting cards, closest by n of min", () => {
    expect(journalProgress(j.journalInsights)).toBe("1 more needs data. Closest: sauna, 2 of 5 days.");
    expect(journalProgress(j.journalInsightsOnlyWaiting)).toBe("2 more need data. Closest: travel, 4 of 5 days.");
  });
  it("nothing waiting: empty string", () => {
    expect(journalProgress(j.journalInsightsOk)).toBe("");
  });
  it("empty text names the minimum", () => {
    expect(journalEmptyText(5)).toBe(
      "Nothing logged yet. Log what you did with the Journal row on Today; effects show after about 5 days with and 5 days without.",
    );
  });
});

describe("pain patterns with a journal item", () => {
  it("wording and keys", () => {
    expect(patternWhat(j.patternMassageBetter)).toBe("sports massage");
    expect(patternWhat({ typeKey: null, journalItem: null })).toBe("a day without a workout");
    expect(patternWhat({ typeKey: "basketball", journalItem: null })).toBe("basketball");
    expect(patternKey("lower-back", j.patternMassageBetter)).not.toBe(patternKey("lower-back", { typeKey: null, journalItem: null }));
  });
  it("keep hint only for journal patterns", () => {
    expect(keepHint(j.patternMassageBetter)).toBe("It may be worth keeping sports massage in your week.");
    expect(keepHint({ journalItem: null })).toBeNull();
  });
  it("rows read 'after {item}'; workout rows unchanged; BETTER carries the hint", () => {
    const log = bodyLog([j.painJournalHeadline], 5);
    expect(log.rows.map((r) => [r.text, r.on, r.n])).toEqual([
      ["Lower back worse after basketball", 4, 5],
      ["Lower back better the day after sports massage", 5, 6],
      ["Lower back worse the day after sauna", 5, 6],
    ]);
    expect(log.rows[1].detail).toContain("It may be worth keeping sports massage in your week.");
    expect(log.rows[2].detail.join(" ")).not.toContain("worth keeping");
    expect(JSON.stringify(log)).not.toContain("JOURNAL:");
  });
  it("a waiting journal pattern joins the one progress line by its item", () => {
    const part = { ...j.painJournalHeadline, patterns: [j.patternPhysioWaiting] };
    expect(bodyLog([part], 5).progress).toBe("1 more needs data. Closest: lower back after physio, 3 of 5.");
  });
});
