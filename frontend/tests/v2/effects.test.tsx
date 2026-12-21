import { fireEvent, render, screen } from "@testing-library/react";
import { beforeEach, describe, expect, it } from "vitest";
import { EffectStrip, halfBand } from "@/components/v2/EffectStrip";
import { HowToRead, resetHowToReadForTests } from "@/components/v2/HowToRead";
import { setActiveLang } from "@/lib/i18n";

describe("EffectStrip (v2 §7, as the contract can fill it)", () => {
  it("puts 0 in the middle of a symmetric axis, the band ±0.5 SD around it, and the mean as an ink rule with its pill", () => {
    const { container } = render(<EffectStrip metric="HRV" delta={-7.4} effectSd={-1.2} />);
    const band = container.querySelector<HTMLElement>(".v2-es-band")!;
    const mean = container.querySelector<HTMLElement>(".v2-es-mean")!;
    const left = parseFloat(band.style.left);
    const width = parseFloat(band.style.width);
    expect(left + width / 2).toBeCloseTo(50, 2); // centred on "no difference"
    expect(parseFloat(mean.style.left)).toBeLessThan(left); // −7.4 ms is outside the band, on the lower side
    expect(screen.getByText("avg −7.4 ms")).toBeInTheDocument();
    expect(screen.getByText("← lower")).toBeInTheDocument();
    expect(screen.getByText("no difference")).toBeInTheDocument();
    expect(screen.getByText("higher →")).toBeInTheDocument();
    expect(container.querySelectorAll(".v2-es circle, .v2-es .dot")).toHaveLength(0); // no invented session dots
  });

  it("derives the band from the SD unit, or ADR 0008's fixed margin when the effect is too small to trust", () => {
    expect(halfBand("HRV", -7.4, -1.2)).toBeCloseTo(7.4 / 1.2 / 2, 5);
    expect(halfBand("RESTING_HR", 0.4, 0.2)).toBe(1);
    expect(halfBand("SLEEP_DURATION", 100, 0.1)).toBe(600);
  });

  it("speaks Dutch", () => {
    setActiveLang("nl");
    render(<EffectStrip metric="RESTING_HR" delta={2.1} effectSd={0.8} />);
    expect(screen.getByText("gem. +2,1 bpm")).toBeInTheDocument();
    expect(screen.getByText("je normaal")).toBeInTheDocument();
    expect(screen.getByText("← lager")).toBeInTheDocument();
  });
});

describe("HowToRead (v2 §7)", () => {
  beforeEach(() => {
    window.localStorage.clear();
    resetHowToReadForTests();
  });

  it("is open on the first visit with the guardrail, and a collapsed row on the next", () => {
    const { container, unmount } = render(<HowToRead />);
    expect(container.querySelector("details")).toHaveAttribute("open");
    expect(screen.getByText("A link, not proof. A card only counts from 5 times.")).toBeInTheDocument();
    unmount();
    resetHowToReadForTests(); // a new page load
    const next = render(<HowToRead />);
    expect(next.container.querySelector("details")).not.toHaveAttribute("open");
    fireEvent.click(screen.getByText("How to read a card"));
  });
});
