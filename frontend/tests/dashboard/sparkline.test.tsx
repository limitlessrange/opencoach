import { render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { Sparkline } from "@/components/dashboard/Sparkline";
import { days } from "../fixtures/dashboard";

const paths = (c: HTMLElement) => c.querySelectorAll("path.sparkLine");
const circles = (c: HTMLElement) => c.querySelectorAll("circle");
const ys = (d: string) => [...d.matchAll(/[ML][\d.]+ ([\d.]+)/g)].map((m) => Number(m[1]));

describe("Sparkline", () => {
  it("draws one path through a full series and emphasises the last point", () => {
    const { container } = render(<Sparkline days={days([1, 2, 3, 4, 5, 6, 7])} />);
    expect(paths(container)).toHaveLength(1);
    expect(paths(container)[0].getAttribute("d")?.match(/[ML]/g)).toHaveLength(7);
    expect(circles(container)).toHaveLength(1);
    expect(circles(container)[0]).toHaveClass("sparkLast");
    expect(container.querySelector(".sparkPartial, .sparkPartialLine")).toBeNull();
  });

  it("splits the path at a gap", () => {
    const { container } = render(<Sparkline days={days([1, 2, null, 4, 5, 6, 7])} />);
    expect(paths(container)).toHaveLength(2);
    expect(paths(container)[0].getAttribute("d")?.match(/M/g)).toHaveLength(1);
    expect(paths(container)[0].getAttribute("d")?.match(/L/g)).toHaveLength(1);
  });

  it("draws an isolated point as a dot, not a path", () => {
    const { container } = render(<Sparkline days={days([1, null, 3, 4, null, 6, null])} />);
    expect(paths(container)).toHaveLength(1); // only the 3-4 run
    expect(container.querySelectorAll("circle.sparkDot")).toHaveLength(2); // days 1 and 6
    expect(container.querySelector("circle.sparkLast")).toBeNull(); // last value is null
  });

  it("renders a single point as one emphasised dot and no path", () => {
    const { container } = render(<Sparkline days={days([null, null, null, null, null, null, 5])} />);
    expect(paths(container)).toHaveLength(0);
    expect(circles(container)).toHaveLength(1);
    expect(circles(container)[0]).toHaveClass("sparkDot", "sparkLast");
  });

  it("draws a flat line for a constant series without NaN", () => {
    const { container } = render(<Sparkline days={days([5, 5, 5, 5, 5, 5, 5])} />);
    const d = paths(container)[0].getAttribute("d") ?? "";
    expect(d).not.toMatch(/NaN|Infinity/);
    expect(ys(d)).toHaveLength(7);
    expect(new Set(ys(d)).size).toBe(1);
    expect(circles(container)[0].getAttribute("cy")).not.toBe("NaN");
  });

  it("shows text (C12) and no SVG when every value is null", () => {
    const { container } = render(<Sparkline days={days([null, null, null, null, null, null, null])} />);
    expect(screen.getByText("Nothing recorded in the last 7 days")).toBeInTheDocument();
    expect(container.querySelector("svg")).toBeNull();
  });

  it("lists every value with its date in the aria-label, no data for nulls", () => {
    render(<Sparkline days={days([74, 80, null, 81, 79, 78, 82])} />);
    expect(screen.getByRole("img")).toHaveAttribute(
      "aria-label",
      "Last 7 days: 13 Nov 74, 14 Nov 80, 15 Nov no data, 16 Nov 81, 17 Nov 79, 18 Nov 78, 19 Nov 82",
    );
  });

  it("uses the supplied value formatter in the aria-label", () => {
    render(<Sparkline days={days([3600, 5400, 3600, 3600, 3600, 3600, 3600])} format={(v) => `${v / 3600}h`} />);
    expect(screen.getByRole("img").getAttribute("aria-label")).toContain("13 Nov 1h, 14 Nov 1.5h");
  });

  it("labels the first and last day of the window under the line", () => {
    const { container } = render(<Sparkline days={days([1, 2, 3, 4, 5, 6, 7])} />);
    const axis = container.querySelector(".sparkAxis") as HTMLElement;
    expect([...axis.children].map((c) => c.textContent)).toEqual(["Fri", "Thu"]);
    expect(axis).toHaveAttribute("aria-hidden", "true");
  });
});

describe("Sparkline reference and band (§1.5.1)", () => {
  it("draws a dashed reference line at the 7-day average, only when given", () => {
    const { container, rerender } = render(<Sparkline days={days([1, 2, 3, 4, 5, 6, 7])} reference={4} />);
    const line = container.querySelector("line.sparkRef") as SVGLineElement;
    expect(line).not.toBeNull();
    // The mean of a symmetric series sits at mid height.
    expect(Number(line.getAttribute("y1"))).toBeCloseTo(18, 0);
    expect(line.getAttribute("y1")).toBe(line.getAttribute("y2"));
    rerender(<Sparkline days={days([1, 2, 3, 4, 5, 6, 7])} />);
    expect(container.querySelector(".sparkRef")).toBeNull();
  });

  it("the reference is part of the y-domain, so it is never drawn outside the graphic", () => {
    const { container } = render(<Sparkline days={days([50, 51, 50, 52, 51, 50, 51])} reference={80} unit="score" />);
    const y = Number(container.querySelector(".sparkRef")?.getAttribute("y1"));
    expect(y).toBeGreaterThanOrEqual(0);
    expect(y).toBeLessThanOrEqual(36);
  });

  it("draws the HRV band behind the line and clips it to the domain", () => {
    const { container } = render(<Sparkline days={days([56, 59, 61, 60, 63, 56, 58])} unit="ms" band={{ low: 52, high: 71 }} />);
    const band = container.querySelector("rect.sparkBand") as SVGRectElement;
    expect(band).not.toBeNull();
    expect(Number(band.getAttribute("height"))).toBeGreaterThan(0);
    expect(Number(band.getAttribute("y"))).toBeGreaterThanOrEqual(0);
    expect(Number(band.getAttribute("y")) + Number(band.getAttribute("height"))).toBeLessThanOrEqual(36);
  });
});

describe("Sparkline minimum span (honest scale)", () => {
  it("a tiny wobble in bpm stays well inside the graphic instead of filling its height", () => {
    const { container } = render(<Sparkline days={days([49, 50, 49, 50, 49, 50, 49])} unit="bpm" />);
    const values = ys(paths(container)[0].getAttribute("d") ?? "");
    // 1 bpm of noise on a 6 bpm minimum span: less than a quarter of the 28 px plot height.
    expect(Math.max(...values) - Math.min(...values)).toBeLessThan(7);
  });

  it("a real change uses the height", () => {
    const { container } = render(<Sparkline days={days([40, 50, 60, 70, 60, 50, 40])} unit="bpm" />);
    const values = ys(paths(container)[0].getAttribute("d") ?? "");
    expect(Math.max(...values) - Math.min(...values)).toBeGreaterThan(20);
  });
});

describe("Sparkline partial point (U9)", () => {
  const series = days([7300, 10200, 6400, 8800, 9100, 7944, 3000]);

  it("draws today's point hollow and joins it with a dotted segment, not the solid line", () => {
    const { container } = render(<Sparkline days={series} unit="steps" partial />);
    const hollow = container.querySelector("circle.sparkPartial") as SVGCircleElement;
    expect(hollow).not.toBeNull();
    expect(hollow).toHaveAttribute("data-hollow", "true");
    expect(container.querySelector("circle.sparkLast")).toBeNull();
    // The solid line stops at day 6; the dotted segment runs from day 6 to today.
    expect(paths(container)).toHaveLength(1);
    expect(paths(container)[0].getAttribute("d")?.match(/[ML]/g)).toHaveLength(6);
    const dotted = container.querySelector("path.sparkPartialLine") as SVGPathElement;
    expect(dotted.getAttribute("d")?.match(/[ML]/g)).toHaveLength(2);
    expect(container.querySelector(".spark")).toHaveAttribute("data-partial", "true");
    expect(screen.getByRole("img").getAttribute("aria-label")).toContain("19 Nov 3,000 so far today");
  });

  it("without `partial` the same series ends in a filled point on the solid line", () => {
    const { container } = render(<Sparkline days={series} unit="steps" />);
    expect(container.querySelector(".sparkPartial, .sparkPartialLine")).toBeNull();
    expect(container.querySelector("circle.sparkLast")).not.toBeNull();
    expect(paths(container)[0].getAttribute("d")?.match(/[ML]/g)).toHaveLength(7);
    expect(container.querySelector(".spark")).not.toHaveAttribute("data-partial");
  });

  it("a partial series whose last value is null has no hollow point", () => {
    const { container } = render(<Sparkline days={days([1, 2, 3, 4, 5, 6, null])} partial />);
    expect(container.querySelector(".sparkPartial")).toBeNull();
  });

  it("a lone partial point (no day before it) is hollow with no dotted segment", () => {
    const { container } = render(<Sparkline days={days([null, null, null, null, null, null, 5])} partial />);
    expect(container.querySelector("circle.sparkPartial")).not.toBeNull();
    expect(container.querySelector(".sparkPartialLine")).toBeNull();
  });
});
