import { render, screen, within } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { Trends } from "@/components/dashboard/Trends";
import type { CallReason, FactorKey, FactorRange, Trend } from "@/lib/api";
import { setActiveLang } from "@/lib/i18n";
import { rangeLine, type RangeEntry } from "@/lib/range";
import { sleepFeedbackText } from "@/lib/sleepFeedback";
import { reasonText } from "@/lib/call";

const r = (key: FactorKey, status: FactorRange["status"], over: Partial<FactorRange> = {}): RangeEntry => ({
  key,
  status,
  low: status === "WARMING_UP" ? null : 1,
  high: status === "WARMING_UP" ? null : 2,
  source: status === "WARMING_UP" ? null : "SD28",
  nightsNeeded: status === "WARMING_UP" ? 5 : null,
  ...over,
});
const all = (s: FactorRange["status"]) => (["SLEEP", "HRV", "RESTING_HR", "BODY_BATTERY", "LOAD"] as FactorKey[]).map((k) => r(k, s));

describe("range line under the call (idea 1, idea 10)", () => {
  it("names out-of-range contributors first, then the ones in range", () => {
    const line = rangeLine([r("SLEEP", "IN_RANGE"), r("HRV", "BELOW"), r("RESTING_HR", "IN_RANGE")], []);
    expect(line).toBe("HRV lower than usual, sleep within your usual, resting heart rate within your usual");
  });
  it("leaves out a metric the call's own reasons already name", () => {
    const named: CallReason[] = [{ code: "SIGN_WORSE", effect: "LIMITS", cap: null, metric: "HRV" }];
    expect(rangeLine([r("SLEEP", "IN_RANGE"), r("HRV", "BELOW"), r("RESTING_HR", "ABOVE")], named)).toBe("Resting heart rate higher than usual, sleep within your usual");
  });
  it("says everything is within the usual, and how many nights are missing while warming up", () => {
    expect(rangeLine(all("IN_RANGE"), [])).toBe("Everything within your usual");
    expect(rangeLine(all("WARMING_UP"), [])).toBe("Your usual needs 5 more days");
    expect(rangeLine(undefined, [])).toBeNull();
  });
  it("uses the safe-range words for load and speaks Dutch", () => {
    setActiveLang("nl");
    expect(rangeLine([r("LOAD", "ABOVE", { source: "SAFE_RANGE" }), r("SLEEP", "IN_RANGE")], [])).toBe("Belasting boven het veilige bereik, slaap binnen je normaal");
    expect(rangeLine(all("WARMING_UP"), [])).toBe("Je normaal heeft nog 5 dagen nodig");
  });
});

describe("rest paid off (idea 8)", () => {
  const reason: CallReason = { code: "REST_PAID_OFF", effect: "SUPPORTS", cap: null, yesterdayBand: "TAKE_IT_EASY", score: 74, band: "MODERATE" };
  it("is one plain line, never a streak, in both languages", () => {
    expect(reasonText(reason, { level: "NORMAL" })).toBe("Rest paid off: you are back on form (readiness 74)");
    setActiveLang("nl");
    expect(reasonText(reason, { level: "NORMAL" })).toBe("Rust nemen heeft gewerkt: je bent weer op niveau (gereedheid 74)");
  });
});

describe("sleep feedback in words (idea 13)", () => {
  it("maps score and insight codes to sentences, and ignores codes without copy", () => {
    expect(sleepFeedbackText({ score: "NEGATIVE_LONG_BUT_LIGHT", insight: "NEGATIVE_LATE_BED_TIME" })).toBe("Long sleep, but mostly light sleep. Going to bed late weighed on your sleep.");
    expect(sleepFeedbackText({ score: "POSITIVE_REFRESHING", insight: null })).toBe("Your sleep: refreshing.");
    expect(sleepFeedbackText({ score: "SOMETHING_NEW", insight: "ALSO_NEW" })).toBeNull();
    expect(sleepFeedbackText(null)).toBeNull();
    setActiveLang("nl");
    expect(sleepFeedbackText({ score: "NEGATIVE_LONG_BUT_LIGHT", insight: null })).toBe("Lange slaap, maar vooral lichte slaap.");
  });
});

describe("trends in words (idea 5)", () => {
  const trends: Trend[] = [
    { metric: "RESTING_HR", status: "OK", recent: { mean: 49.8, n: 29 }, longTerm: { mean: 51.9, n: 171 }, delta: -2.1, direction: "DOWN", threshold: 1.4 },
    { metric: "HRV", status: "NOT_ENOUGH_DATA", recent: { mean: null, n: 12 }, longTerm: { mean: null, n: 40 }, delta: null, direction: null, threshold: null },
  ];
  it("shows an arrow, a word and both numbers; below the minimum N it says it needs more data", () => {
    const { container } = render(<Trends trends={trends} />);
    expect((container.querySelector("details") as HTMLDetailsElement).open).toBe(false);
    const hr = within(container.querySelector('[data-metric="RESTING_HR"]') as HTMLElement);
    expect(hr.getByText(/falling/)).toBeInTheDocument();
    expect(hr.getByText("50 bpm against 52 bpm")).toBeInTheDocument();
    expect(within(container.querySelector('[data-metric="HRV"]') as HTMLElement).getByText("not enough data yet (12 of 20 days)")).toBeInTheDocument();
  });
  it("speaks Dutch", () => {
    setActiveLang("nl");
    const { container } = render(<Trends trends={trends} />);
    expect(screen.getByText("Trends in woorden")).toBeInTheDocument();
    expect(container.querySelector('[data-metric="RESTING_HR"] b')).toHaveTextContent("↘ dalend");
    expect(screen.getByText("50 bpm tegen 52 bpm")).toBeInTheDocument();
  });
});
