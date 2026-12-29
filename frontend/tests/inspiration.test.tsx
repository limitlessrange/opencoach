import { render, screen, within } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { Trends } from "@/components/dashboard/Trends";
import type { Trend } from "@/lib/api";
import { setActiveLang } from "@/lib/i18n";
import { sleepFeedbackText } from "@/lib/sleepFeedback";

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
