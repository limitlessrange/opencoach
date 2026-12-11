import { fireEvent, render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { BandRow, bandPosition } from "@/components/ui/BandRow";
import { Disclosure } from "@/components/ui/Disclosure";
import { setActiveLang } from "@/lib/i18n";

describe("bandPosition", () => {
  it("puts the band in the middle of a scale that reaches 0.75 band widths past each edge", () => {
    // band 52..72 (width 20): scale 37..87
    expect(bandPosition(62, 52, 72)).toEqual({ lowPct: 30, highPct: 70, dotPct: 50 });
    expect(bandPosition(52, 52, 72).dotPct).toBe(30);
    expect(bandPosition(37, 52, 72).dotPct).toBe(0);
  });

  it("clamps a value past the scale to its end and says which end", () => {
    expect(bandPosition(20, 52, 72)).toEqual({ lowPct: 30, highPct: 70, dotPct: 0, out: "low" });
    expect(bandPosition(200, 52, 72)).toEqual({ lowPct: 30, highPct: 70, dotPct: 100, out: "high" });
  });

  it("still draws a band and a dot when the band has no width or comes in reversed", () => {
    const flat = bandPosition(60, 60, 60);
    expect(flat.dotPct).toBe(50);
    expect(flat.highPct).toBeGreaterThan(flat.lowPct);
    expect(bandPosition(62, 72, 52)).toEqual(bandPosition(62, 52, 72));
  });
});

describe("BandRow", () => {
  it("shows label, value and word as text, hides the scale and states the band for screen readers", () => {
    const { container } = render(
      <BandRow label="HRV" valueText="48 ms" value={48} low={52} high={71} word="below your usual" />,
    );
    expect(screen.getByText("HRV")).toBeInTheDocument();
    expect(screen.getByText("48 ms")).toBeInTheDocument();
    expect(screen.getByText(/below your usual/)).toBeInTheDocument();
    expect(screen.getByText(/Your usual over 28 days: 52 to 71\. Now 48 ms\./)).toHaveClass("ui-sr");
    expect(container.querySelector(".ui-band-scale")).toHaveAttribute("aria-hidden", "true");
    expect(container.querySelector("[role=img]")).toBeNull();
    expect(container.querySelector("details")).toBeNull();
  });

  it("marks the dot as an edge marker when today is far outside the band", () => {
    const { container } = render(
      <BandRow label="Resting HR" valueText="80 bpm" value={80} low={50} high={54} word="higher than usual" />,
    );
    const dot = container.querySelector(".ui-band-dot");
    expect(dot).toHaveAttribute("data-out", "high");
    expect(dot).toHaveStyle({ left: "100%" });
  });

  it("makes the whole row the summary of the arithmetic when children are given", () => {
    const { container } = render(
      <BandRow as="li" label="Sleep" valueText="7:10" value={430} low={400} high={470} word="within your usual">
        <p>7-day 7:05, 28-day 7:15 ± 0:35</p>
      </BandRow>,
    );
    expect(container.querySelector("li.ui-band > details.ui-band-d > summary .ui-band-label")).toHaveTextContent("Sleep");
    expect(screen.getByText(/How is this worked out\?/)).toHaveClass("ui-sr");
    const details = container.querySelector("details") as HTMLDetailsElement;
    expect(details.open).toBe(false);
    fireEvent.click(screen.getByText("Sleep"));
    expect(details.open).toBe(true);
  });

  it("speaks Dutch with the active language", () => {
    setActiveLang("nl");
    render(<BandRow label="HRV" valueText="48 ms" value={48} low={52} high={71} word="lager dan normaal" />);
    expect(screen.getByText(/Je normaal over 28 dagen: 52 tot 71\. Nu 48 ms\./)).toBeInTheDocument();
  });
});

describe("Disclosure explain", () => {
  it("wraps the explainer sentences in a marginal note", () => {
    const { container } = render(
      <Disclosure tone="explain" summary="What is this?">
        <p>One.</p>
        <p>Two.</p>
      </Disclosure>,
    );
    expect(container.querySelector("details.ui-explain > .ui-explain-body")?.children).toHaveLength(2);
    expect(screen.getByText("What is this?").tagName).toBe("SUMMARY");
  });
});
