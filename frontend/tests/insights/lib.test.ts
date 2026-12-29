import { describe, expect, it } from "vitest";
import {
  cardText,
  detailLines,
  directionWord,
  findingText,
  formatEffectDelta,
  formatSd,
  groupByKind,
  metaText,
  metricChange,
  sdMarkPosition,
  sessionWindow,
  shortGroup,
} from "@/lib/insights";
import * as f from "../fixtures/insights";

describe("formatEffectDelta", () => {
  it("prints each metric in its unit, without a sign", () => {
    expect(formatEffectDelta("HRV", -6.2)).toBe("6.2 ms");
    expect(formatEffectDelta("RESTING_HR", 3.4)).toBe("3.4 bpm");
    expect(formatEffectDelta("SLEEP_SCORE", 8)).toBe("8.0 points");
    expect(formatEffectDelta("BODY_BATTERY_AT_WAKE", -5)).toBe("5.0 points");
    expect(formatEffectDelta("SLEEP_DURATION", 300)).toBe("5 min");
    expect(formatEffectDelta("SLEEP_DURATION", -3900)).toBe("1 h 05 min");
  });
  it("renders null as an em dash", () => {
    expect(formatEffectDelta("HRV", null)).toBe("—");
    expect(formatSd(null)).toBe("—");
  });
});

describe("words", () => {
  it("uses higher/lower, longer/shorter for sleep duration, and about the same at zero", () => {
    expect(metricChange("HRV", 6.2)).toBe("HRV 6.2 ms higher");
    expect(metricChange("RESTING_HR", -1.1)).toBe("resting HR 1.1 bpm lower");
    expect(metricChange("SLEEP_DURATION", 600)).toBe("sleep duration 10 min longer");
    expect(metricChange("SLEEP_DURATION", -600)).toBe("sleep duration 10 min shorter");
    expect(directionWord("SLEEP_SCORE", 0.04)).toBe("about the same");
    expect(metricChange("HRV", 0)).toBe("HRV about the same");
  });
  it("shows the SD size without a sign and clamps the mark at +-2", () => {
    expect(formatSd(-1.6)).toBe("1.6 SD");
    expect(sdMarkPosition(0)).toBe(50);
    expect(sdMarkPosition(-9)).toBe(0);
    expect(sdMarkPosition(9)).toBe(100);
    expect(sdMarkPosition(1)).toBe(75);
  });
});

describe("findingText", () => {
  it("TYPE CLEAR and SMALL", () => {
    expect(findingText(f.cardTypeClear)).toBe("After Yoga: HRV 6.2 ms higher the next morning");
    expect(findingText(f.cardTypeWorse)).toBe("After Basketball: resting HR 3.4 bpm higher the next morning");
    expect(findingText(f.cardTypeSmall)).toBe("After Cycling: sleep score not clearly different the next morning");
  });
  it("RECOVERY names the metric that recovered or is still below", () => {
    expect(findingText(f.cardRecoveryMorning1)).toBe("After Walking: no clear dip the day after");
    expect(findingText(f.cardRecoveryMorning2)).toBe("After Running: HRV back to your normal after 2 days");
    expect(findingText(f.cardRecoveryNotWithin2)).toBe("After Cycling: some measures still below your normal two days after");
  });
  it("MORNING_2 names the headline metric even when an earlier-ordered metric also dips", () => {
    const card = {
      ...f.cardRecoveryMorning2,
      headline: { metric: "RESTING_HR" as const, delta: 3.0, effectSd: 1.2, valence: "WORSE" as const },
    };
    // HRV (earlier in contract order) has a dip in MORNING_1 too, but the headline decides.
    expect(card.groups[0].effects[0].effectSd).toBeLessThan(-0.5);
    expect(findingText(card)).toBe("After Running: resting HR back to your normal after 2 days");
  });
  it("NOT_WITHIN_2 names no metric", () => {
    const text = findingText(f.cardRecoveryNotWithin2);
    expect(text).toBe("After Cycling: some measures still below your normal two days after");
    expect(text).not.toMatch(/HRV|resting|sleep|Body Battery/);
  });
  it("TIME_OF_DAY and BACK_TO_BACK", () => {
    expect(findingText(f.cardTimeOfDay)).toBe(
      "Strength training in the evening: sleep score 6.0 points lower the next morning compared with morning sessions",
    );
    expect(findingText(f.cardBackToBack)).toBe("Two Basketball days in a row: HRV 9.5 ms lower the next morning");
  });
  it("a card that is not clear names no number and no direction, for every kind (also at a large shown size)", () => {
    expect(findingText(f.cardTypeUnclearBig)).toBe("After Cycling: sleep score not clearly different the next morning");
    expect(findingText(f.cardTimeOfDayUnclear)).toBe("Cycling in the evening or the morning: sleep score not clearly different the next morning");
    expect(findingText(f.cardBackToBackUnclear)).toBe("Two Cycling days in a row: HRV not clearly different the next morning");
    expect(findingText(f.cardRecoveryMorning1)).toBe("After Walking: no clear dip the day after");
    for (const card of [f.cardTypeUnclearBig, f.cardTimeOfDayUnclear, f.cardBackToBackUnclear, f.cardRecoveryMorning1]) {
      expect(findingText(card)).not.toMatch(/\d|higher|lower|longer|shorter/);
    }
  });
  it("RECOVERY that is not clear says no clear dip, whatever recoveredBy a server would send", () => {
    expect(findingText({ ...f.cardRecoveryMorning2, strength: "SMALL" })).toBe("After Running: no clear dip the day after");
  });
  it("NOT_ENOUGH_DATA says n of min and names the short group of two-group kinds", () => {
    expect(findingText(f.cardTypeNotEnough)).toBe("Hiking: not enough data yet (3 of 5)");
    expect(findingText(f.cardRecoveryNotEnough)).toBe("Basketball, first morning: not enough data yet (2 of 5)");
    expect(findingText(f.cardTimeOfDayNotEnough)).toBe("Yoga, evening sessions: not enough data yet (2 of 5)");
    expect(findingText(f.cardBackToBackNotEnough)).toBe("Yoga, back-to-back days: not enough data yet (1 of 5)");
    expect(findingText(f.cardTypeNotEnough, 8)).toContain("(3 of 8)");
  });
  it("names the morning-time group as short when it has fewer sessions", () => {
    expect(shortGroup(f.cardTimeOfDayNotEnough)).toBe("EVENING");
    const morningShort = {
      ...f.cardTimeOfDayNotEnough,
      groups: [...f.cardTimeOfDayNotEnough.groups].reverse().map((g) => ({ ...g, key: g.key === "EVENING" ? "MORNING" as const : "EVENING" as const })),
    };
    expect(shortGroup(morningShort)).toBe("MORNING");
    expect(shortGroup(f.cardTypeNotEnough)).toBeNull();
  });
});

describe("metaText and detailLines", () => {
  it("always carries N", () => {
    expect(metaText(f.cardTypeClear)).toBe("0.9 SD · 7 sessions");
    expect(metaText(f.cardBackToBack)).toBe("1.6 SD · 6 times");
    expect(metaText(f.cardTimeOfDay)).toBe("1.5 SD · evening 5, morning 6 sessions");
    expect(metaText(f.cardTypeNotEnough)).toBe("3 of 5 sessions so far");
  });
  it("shows consistency, the single-day comparison, the first morning and the left-out count", () => {
    expect(detailLines(f.cardTypeClear)).toEqual([
      "6 of 7 went the same way.",
      "1 session left out: another session followed before the next morning.",
    ]);
    expect(detailLines(f.cardBackToBack)).toEqual([
      "6 of 6 went the same way.",
      "After a single day: HRV 2.0 ms lower.",
    ]);
    expect(detailLines(f.cardRecoveryMorning2)).toEqual([
      "First morning: HRV 8.0 ms lower (1.4 SD).",
      "2 sessions left out: another session followed before the next morning.",
    ]);
    expect(detailLines(f.cardTypeWorse)).toEqual(["6 of 6 went the same way."]);
    expect(detailLines(f.cardTypeNotEnough)).toEqual([]);
  });
  it("leaves out the single-day line when SINGLE has no value for the headline metric (null effect)", () => {
    const card = {
      ...f.cardBackToBack,
      groups: f.cardBackToBack.groups.map((g) =>
        g.key === "SINGLE" ? { ...g, effects: f.effects({ HRV: [2, null, null, null] }) } : g,
      ),
    };
    expect(detailLines(card).some((l) => l.startsWith("After a single day"))).toBe(false);
  });
  it("skips the consistency line when sameDirection is null", () => {
    const card = {
      ...f.cardTypeWorse,
      groups: [{ ...f.cardTypeWorse.groups[0], effects: f.effects({ RESTING_HR: [6, 3.4, 1.7, null] }) }],
    };
    expect(detailLines(card)).toEqual([]);
  });
  it("never says cause in any fixture card", () => {
    for (const card of f.allCards) expect(cardText(card).toLowerCase()).not.toContain("cause");
  });
});

describe("anchors, grouping, sessions", () => {
  it("groups by kind in order and keeps API order, ready before not enough", () => {
    const sections = groupByKind([f.cardBackToBack, f.cardTypeNotEnough, f.cardTypeWorse, f.cardTypeClear, f.cardRecoveryMorning2]);
    expect(sections.map((s) => s.kind)).toEqual(["TYPE", "RECOVERY", "TIME_OF_DAY", "BACK_TO_BACK"]);
    expect(sections[0].ready.map((c) => c.id)).toEqual(["TYPE:basketball", "TYPE:yoga"]);
    expect(sections[0].notEnough.map((c) => c.id)).toEqual(["TYPE:hiking"]);
    expect(sections[2].ready).toEqual([]);
  });
  it("lists at most 20 sessions and counts the earlier ones", () => {
    expect(sessionWindow(Array.from({ length: 26 }, (_, i) => i))).toMatchObject({ earlier: 6 });
    expect(sessionWindow([1, 2]).earlier).toBe(0);
  });
});

describe("effectWord", () => {
  const card = (strength: "CLEAR" | "SMALL" | null, effectSd: number, status: "OK" | "NOT_ENOUGH_DATA" = "OK") =>
    ({ status, strength, headline: status === "OK" ? { metric: "HRV", delta: 1, effectSd, valence: null } : null }) as never;
  it("names clear and not clear in the active language, whatever the size, and nothing while data is missing", async () => {
    const { effectWord } = await import("@/lib/insights");
    const { setActiveLang } = await import("@/lib/i18n");
    expect(effectWord(card("CLEAR", 1.1))).toBe("Clear effect");
    expect(effectWord(card("SMALL", 0.4))).toBe("No clear effect");
    expect(effectWord(card("SMALL", 0.1))).toBe("No clear effect");
    expect(effectWord(card("SMALL", 0.9))).toBe("No clear effect");
    expect(effectWord(card(null, 0, "NOT_ENOUGH_DATA"))).toBeNull();
    setActiveLang("nl");
    expect(effectWord(card("CLEAR", 1.1))).toBe("Duidelijk effect");
    expect(effectWord(card("SMALL", 0.1))).toBe("Geen duidelijk effect");
    expect(effectWord(card("SMALL", 0.9))).toBe("Geen duidelijk effect");
  });
});

describe("fixedDaysText", () => {
  it("is the sentence only for fixedDays true; false, missing and a waiting card say nothing", async () => {
    const { fixedDaysText } = await import("@/lib/insights");
    const { setActiveLang } = await import("@/lib/i18n");
    expect(fixedDaysText({ fixedDays: true, strength: "CLEAR" })).toBe("This nearly always falls on fixed days of the week. It may also be those days.");
    expect(fixedDaysText({ fixedDays: false, strength: "CLEAR" })).toBeNull();
    expect(fixedDaysText({ fixedDays: true, strength: "SMALL" })).toBeNull();
    expect(fixedDaysText(f.cardTypeClear)).toBeNull(); // an answer without the field
    setActiveLang("nl");
    expect(fixedDaysText({ fixedDays: true, strength: "CLEAR" })).toBe("Dit valt bijna altijd op vaste dagen in de week. Het kan ook aan die dagen liggen.");
  });
});
