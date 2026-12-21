import { describe, expect, it } from "vitest";
import {
  DASH,
  deltaTone,
  formatDayHeading,
  formatDayHeadingShort,
  formatDeltaVsAverage,
  formatSynced,
  formatWeekdayShort,
  minSparkSpan,
  minutesToHm,
  formatBaselineMean,
  formatDayShort,
  formatCode,
  formatLabel,
  formatMetricDelta,
  formatMetricValue,
  formatCoverage,
  formatDateTime,
  formatTime,
  formatDuration,
  formatHoursMinutes,
  formatNumber,
  formatSigned,
  formatPercent,
  formatText,
} from "@/lib/format";

describe("formatHoursMinutes", () => {
  it("formats seconds as h:mm", () => {
    expect(formatHoursMinutes(27000)).toBe("7:30");
    expect(formatHoursMinutes(3600 * 8 + 5 * 60)).toBe("8:05");
    expect(formatHoursMinutes(0)).toBe("0:00");
  });
  it("rounds to the nearest minute", () => {
    expect(formatHoursMinutes(3599)).toBe("1:00");
  });
  it("shows a dash for null, undefined, NaN and negatives", () => {
    expect(formatHoursMinutes(null)).toBe(DASH);
    expect(formatHoursMinutes(undefined)).toBe(DASH);
    expect(formatHoursMinutes(NaN)).toBe(DASH);
    expect(formatHoursMinutes(-1)).toBe(DASH);
  });
});

describe("formatDuration", () => {
  it("uses m:ss under an hour and h:mm:ss above", () => {
    expect(formatDuration(65)).toBe("1:05");
    expect(formatDuration(3725)).toBe("1:02:05");
    expect(formatDuration(null)).toBe(DASH);
  });
});

describe("formatNumber", () => {
  it("formats with thousands separators", () => {
    expect(formatNumber(12345)).toBe("12,345");
    expect(formatNumber(1.234, 1)).toBe("1.2");
  });
  it("keeps zero and dashes null", () => {
    expect(formatNumber(0)).toBe("0");
    expect(formatNumber(null)).toBe(DASH);
    expect(formatNumber(Infinity)).toBe(DASH);
  });
});

describe("formatText", () => {
  it("dashes null and empty strings", () => {
    expect(formatText(null)).toBe(DASH);
    expect(formatText("")).toBe(DASH);
    expect(formatText("BALANCED")).toBe("BALANCED");
  });
});

describe("formatTime", () => {
  it("reads a local date-time as-is and falls back to a dash", () => {
    expect(formatTime("2026-11-18T07:30:00")).toBe("07:30");
    expect(formatTime(null)).toBe(DASH);
    expect(formatTime("garbage")).toBe(DASH);
  });
});

describe("formatDateTime", () => {
  it("shows local date-times without shifting them", () => {
    expect(formatDateTime("2026-11-18T07:30:00")).toBe("2026-11-18 07:30");
  });
  it("converts instants to the viewer's zone", () => {
    const iso = "2026-11-18T07:30:00Z";
    const d = new Date(iso);
    const expectedHour = String(d.getHours()).padStart(2, "0");
    expect(formatDateTime(iso)).toMatch(new RegExp(` ${expectedHour}:30$`));
  });
  it("dashes null and passes through garbage", () => {
    expect(formatDateTime(null)).toBe(DASH);
    expect(formatDateTime("not a date Z")).toBe("not a date Z");
  });
});

describe("formatSynced (C10)", () => {
  it("shows only the time when the sync happened on today", () => {
    expect(formatSynced("2026-11-19T07:31:02", "2026-11-19")).toBe("Synced 07:31");
  });
  it("adds the date when the sync did not happen on the viewer's current local day (R3)", () => {
    expect(formatSynced("2026-11-18T21:10:00", "2026-11-19")).toBe("Synced 18 Nov, 21:10");
    expect(formatSynced("2026-11-19T07:31:02", null)).toBe("Synced 19 Nov, 07:31");
  });
  it("reads an instant in the viewer's zone", () => {
    const d = new Date("2026-11-19T07:31:00Z");
    const pad = (n: number) => String(n).padStart(2, "0");
    const local = `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`;
    expect(formatSynced("2026-11-19T07:31:00Z", local)).toBe(`Synced ${pad(d.getHours())}:${pad(d.getMinutes())}`);
  });
  it("dashes null and keeps unparsable text visible", () => {
    expect(formatSynced(null, "2026-11-19")).toBe(DASH);
    expect(formatSynced("garbage", null)).toBe("Synced garbage");
  });
});

describe("formatDayHeadingShort (C1 at 360, R4)", () => {
  it("is weekday, day and month abbreviated, with the year only outside the current year", () => {
    expect(formatDayHeadingShort("2026-11-19", 2026)).toBe("Thu 19 Nov");
    expect(formatDayHeadingShort("2025-11-19", 2026)).toBe("Wed 19 Nov 2025");
    expect(formatDayHeadingShort("2026-01-01", 2026)).toBe("Thu 1 Jan");
  });
  it("null is a dash, garbage passes through", () => {
    expect(formatDayHeadingShort(null)).toBe(DASH);
    expect(formatDayHeadingShort("garbage")).toBe("garbage");
  });
});

describe("formatDayHeading (C1) and formatWeekdayShort", () => {
  it("writes the long weekday and month, unshifted", () => {
    expect(formatDayHeading("2026-11-19")).toBe("Thursday 19 November");
    expect(formatDayHeading("2026-01-01")).toBe("Thursday 1 January");
    expect(formatDayHeading("2026-12-31")).toBe("Thursday 31 December");
  });
  it("adds the year when it is not the current year (R4), and leaves it out in the current year", () => {
    expect(formatDayHeading("2025-11-19", 2026)).toBe("Wednesday 19 November 2025");
    expect(formatDayHeading("2026-11-19", 2026)).toBe("Thursday 19 November");
    expect(formatDayHeading("2027-01-01", 2026)).toBe("Friday 1 January 2027");
  });
  it("takes the browser's year when no current year is given", () => {
    const y = new Date().getFullYear();
    expect(formatDayHeading(`${y}-06-01`)).not.toMatch(/\d{4}/);
    expect(formatDayHeading(`${y - 1}-06-01`)).toMatch(new RegExp(` ${y - 1}$`));
  });
  it("passes other strings through and dashes null", () => {
    expect(formatDayHeading(null)).toBe(DASH);
    expect(formatDayHeading("garbage")).toBe("garbage");
  });
  it("gives the short weekday", () => {
    expect(formatWeekdayShort("2026-11-13")).toBe("Fri");
    expect(formatWeekdayShort("2026-11-19")).toBe("Thu");
    expect(formatWeekdayShort(null)).toBe(DASH);
  });
});

describe("formatDeltaVsAverage (C8, U8)", () => {
  it("gives the size without a sign (R2) and neutral words, never better or worse", () => {
    expect(formatDeltaVsAverage(5.6, 49.4, "bpm")).toBe("5.6 above your 7-day average (49.4)");
    expect(formatDeltaVsAverage(-2.1, 60.1, "ms")).toBe("2.1 below your 7-day average (60.1)");
    expect(formatDeltaVsAverage(1291.4, 8120.6, "steps")).toBe("1,291 above your 7-day average (8,121)");
    expect(formatDeltaVsAverage(780, 25920, "seconds")).toBe("0:13 above your 7-day average (7:12)");
    expect(formatDeltaVsAverage(-780, 25920, "seconds")).toBe("0:13 below your 7-day average (7:12)");
  });
  it("says 'In line with' for a delta that rounds to zero", () => {
    expect(formatDeltaVsAverage(0.02, 49.4, "bpm")).toBe("In line with your 7-day average (49.4)");
    expect(formatDeltaVsAverage(20, 25920, "seconds")).toBe("In line with your 7-day average (7:12)");
  });
  it("gives null without a delta", () => {
    expect(formatDeltaVsAverage(null, 49.4, "bpm")).toBeNull();
    expect(formatDeltaVsAverage(Number.NaN, 49.4, "bpm")).toBeNull();
  });
});

describe("minSparkSpan", () => {
  it("has the direction's minimum span per unit", () => {
    expect(minSparkSpan("score")).toBe(10);
    expect(minSparkSpan("level")).toBe(10);
    expect(minSparkSpan("bpm")).toBe(6);
    expect(minSparkSpan("ms")).toBe(10);
    expect(minSparkSpan("minutes")).toBe(30);
    expect(minSparkSpan("steps")).toBe(2000);
    expect(minSparkSpan("seconds")).toBe(1800);
  });
});

describe("formatCoverage", () => {
  it("joins oldest and newest", () => {
    expect(formatCoverage("2026-10-01", "2026-11-18")).toBe(
      "2026-10-01 → 2026-11-18",
    );
  });
  it("dashes when nothing is synced", () => {
    expect(formatCoverage(null, null)).toBe(DASH);
  });
});

describe("formatSigned", () => {
  it("prefixes + and a real minus, keeps the digits", () => {
    expect(formatSigned(3.6)).toBe("+3.6");
    expect(formatSigned(-2.1)).toBe("−2.1");
    expect(formatSigned(1291.4)).toBe("+1,291.4");
    expect(formatSigned(5, 0)).toBe("+5");
  });
  it("shows zero, including values that round to zero, without a sign", () => {
    expect(formatSigned(0)).toBe("0.0");
    expect(formatSigned(-0.01)).toBe("0.0");
  });
  it("renders null and non-finite as a dash", () => {
    expect(formatSigned(null)).toBe(DASH);
    expect(formatSigned(Number.NaN)).toBe(DASH);
  });
});

describe("calendar-date formatters on out-of-range and empty dates (pinned)", () => {
  it("headings and weekday roll an impossible date over, the day-month label does not", () => {
    expect(formatDayHeading("2026-02-30", 2026)).toBe("Monday 2 March");
    expect(formatDayHeadingShort("2026-02-30", 2026)).toBe("Mon 2 Mar");
    expect(formatWeekdayShort("2026-02-30")).toBe("Mon");
    expect(formatDayShort("2026-02-30")).toBe("30 Feb");
    expect(formatDayShort("2026-13-01")).toBe("1 13");
  });
  it("an empty string is a dash in every one", () => {
    for (const f of [formatDayHeading, formatDayHeadingShort, formatWeekdayShort, formatDayShort]) {
      expect(f("")).toBe(DASH);
    }
  });
});

describe("formatDayShort", () => {
  it("formats a calendar date as day and month, unshifted", () => {
    expect(formatDayShort("2026-11-13")).toBe("13 Nov");
    expect(formatDayShort("2026-01-05")).toBe("5 Jan");
  });
  it("passes other strings through and dashes null", () => {
    expect(formatDayShort(null)).toBe(DASH);
    expect(formatDayShort("garbage")).toBe("garbage");
  });
});


describe("formatMetricValue", () => {
  it("formats by unit", () => {
    expect(formatMetricValue(26700, "seconds")).toBe("7:25");
    expect(formatMetricValue(58, "ms")).toBe("58 ms");
    expect(formatMetricValue(55, "bpm")).toBe("55 bpm");
    expect(formatMetricValue(9412, "steps")).toBe("9,412");
    expect(formatMetricValue(50, "minutes")).toBe("50 min");
    expect(formatMetricValue(82, "score")).toBe("82");
    expect(formatMetricValue(31, "level")).toBe("31");
    expect(formatMetricValue(1.08, "ratio")).toBe("1.08");
  });
  it("keeps a real zero but dashes null for every unit", () => {
    expect(formatMetricValue(0, "minutes")).toBe("0 min");
    for (const unit of [
      "score",
      "ms",
      "bpm",
      "level",
      "ratio",
      "seconds",
      "steps",
      "minutes",
    ] as const) {
      expect(formatMetricValue(null, unit)).toBe(DASH);
    }
  });
});

describe("formatMetricDelta and formatBaselineMean", () => {
  it("gives the size without a sign (R2): h:mm for seconds and one decimal otherwise", () => {
    expect(formatMetricDelta(780, "seconds")).toBe("0:13");
    expect(formatMetricDelta(3.6, "score")).toBe("3.6");
    expect(formatMetricDelta(-2.1, "ms")).toBe("2.1");
    expect(formatMetricDelta(null, "bpm")).toBe(DASH);
    expect(formatBaselineMean(25920, "seconds")).toBe("7:12");
    expect(formatBaselineMean(78.4, "score")).toBe("78.4");
    expect(formatBaselineMean(null, "score")).toBe(DASH);
    expect(formatMetricDelta(1291.4, "steps")).toBe("1,291");
    expect(formatMetricDelta(-18.6, "minutes")).toBe("19");
    expect(formatBaselineMean(8120.6, "steps")).toBe("8,121");
    expect(formatBaselineMean(31.4, "minutes")).toBe("31");
  });
});

describe("deltaTone", () => {
  it("higher is better: positive is better, negative worse", () => {
    expect(deltaTone(3.6, true, "score")).toBe("better");
    expect(deltaTone(-2.1, true, "ms")).toBe("worse");
  });
  it("lower is better: positive is worse, negative better", () => {
    expect(deltaTone(5.6, false, "bpm")).toBe("worse");
    expect(deltaTone(-1, false, "level")).toBe("better");
  });
  it("is neutral for null, zero and deltas that round to zero", () => {
    expect(deltaTone(null, true, "score")).toBe("neutral");
    expect(deltaTone(0, false, "bpm")).toBe("neutral");
    expect(deltaTone(0.04, true, "score")).toBe("neutral");
    expect(deltaTone(20, true, "seconds")).toBe("neutral");
    expect(deltaTone(60, true, "seconds")).toBe("better");
  });
  it("seconds: neutral iff it rounds to zero minutes, in both directions", () => {
    expect(deltaTone(-29, true, "seconds")).toBe("neutral");
    expect(deltaTone(29, true, "seconds")).toBe("neutral");
    // +-30 s round to 1 minute (Math.round(0.5) === 1) and display as 0:01 above/below, so not neutral either.
    expect(deltaTone(-30, true, "seconds")).toBe("worse");
    expect(deltaTone(30, true, "seconds")).toBe("better");
  });
  it("counts: neutral iff it rounds to zero as an integer; others to 0.1", () => {
    expect(deltaTone(0.4, true, "steps")).toBe("neutral");
    expect(deltaTone(-0.4, true, "minutes")).toBe("neutral");
    expect(deltaTone(0.6, true, "steps")).toBe("better");
    expect(deltaTone(-0.6, true, "minutes")).toBe("worse");
    expect(deltaTone(0.04, false, "ratio")).toBe("neutral");
    expect(deltaTone(0.06, false, "ratio")).toBe("worse");
  });
});

describe("formatLabel", () => {
  const known = ["BALANCED", "LOW"];
  it("capitalises known values, keeps unknown ones raw, dashes null", () => {
    expect(formatLabel("BALANCED", known)).toBe("Balanced");
    expect(formatLabel("SUPERB", known)).toBe("SUPERB");
    expect(formatLabel(null, known)).toBe(DASH);
    expect(formatLabel("", known)).toBe(DASH);
  });
});

describe("minutesToHm", () => {
  it("formats minutes as h:mm and null as DASH", () => {
    expect(minutesToHm(495)).toBe("8:15");
    expect(minutesToHm(0)).toBe("0:00");
    expect(minutesToHm(null)).toBe(DASH);
  });
});

describe("formatPercent", () => {
  it("rounds a fraction to a whole percent", () => {
    expect(formatPercent(0.45)).toBe("45%");
    expect(formatPercent(0)).toBe("0%");
    expect(formatPercent(1)).toBe("100%");
    expect(formatPercent(0.4549)).toBe("45%");
  });
  it("null, undefined and NaN are a dash", () => {
    expect(formatPercent(null)).toBe(DASH);
    expect(formatPercent(undefined)).toBe(DASH);
    expect(formatPercent(Number.NaN)).toBe(DASH);
  });
});

describe("formatCode (R9)", () => {
  it.each([
    ["HRV", "HRV"], ["VO2_MAX", "VO2 max"], ["VO2MAX", "VO2 max"], ["Vo2max", "VO2 max"], ["BODY_BATTERY", "Body Battery"],
  ])("name %s keeps its casing: %s", (code, word) => expect(formatCode(code)).toBe(word));
  it.each([
    ["STARTUP", "Startup"], ["SUCCEEDED", "Succeeded"], ["DAILY_SUMMARY", "Daily summary"],
    ["DAILY_HEART_RATE", "Daily heart rate"], ["HEART_RATE_ZONES", "Heart rate zones"], ["FITNESS_AGE", "Fitness age"],
    ["UNBALANCED", "Unbalanced"],
  ])("other code %s is humanised: %s", (code, word) => expect(formatCode(code)).toBe(word));
  it("never returns an Object.prototype member for a code that names one", () => {
    expect(formatCode("constructor")).toBe("Constructor");
    expect(formatCode("toString")).toBe("Tostring");
    expect(formatCode("__proto__")).toBe("Proto");
  });
  it("humanises an unknown code: split on _, lowercase, capitalise the first word", () => {
    expect(formatCode("strength_training")).toBe("Strength training");
    expect(formatCode("SLEEP")).toBe("Sleep");
    expect(formatCode("NEW_STREAM_KIND")).toBe("New stream kind");
  });
  it("null, undefined and empty are a dash", () => {
    expect(formatCode(null)).toBe(DASH);
    expect(formatCode(undefined)).toBe(DASH);
    expect(formatCode("")).toBe(DASH);
  });
});

describe("hrvBandNote", () => {
  it("states the balanced range and the low limit", async () => {
    const { hrvBandNote } = await import("@/lib/format");
    expect(hrvBandNote({ lowUpper: 45, balancedLow: 52, balancedUpper: 71 })).toBe("Balanced 52–71 ms, low below 45 ms");
  });
  it("says Garmin has not set the range for an empty or missing band", async () => {
    const { hrvBandNote, isHrvBandEmpty } = await import("@/lib/format");
    expect(hrvBandNote({ lowUpper: null, balancedLow: null, balancedUpper: null })).toBe("Garmin hasn't set your range yet.");
    expect(hrvBandNote(null)).toBe("Garmin hasn't set your range yet.");
    expect(isHrvBandEmpty({ lowUpper: 45, balancedLow: null, balancedUpper: null })).toBe(false);
  });
});
