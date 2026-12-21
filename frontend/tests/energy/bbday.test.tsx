// ADR 0034 (E3/E8b): with chunked reports the Body Battery day has up to 192 points (two per quarter hour). The Slaap chart must draw
// all of them as one line inside its box.
import { render } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { BbDay } from "@/components/status/Glyphs";

describe("the Slaap chart", () => {
  it("renders a 192-point day as one polyline inside the chart", () => {
    const start = Date.parse("2026-12-07T00:00:00Z");
    const points = Array.from({ length: 192 }, (_, i) => ({ ts: new Date(start + i * 450_000).toISOString(), level: 20 + (i % 60) }));
    const { container } = render(<BbDay points={points} blocks={[{ start: points[10].ts, end: points[40].ts }]} w={300} h={80} />);
    const line = container.querySelector("polyline") as SVGPolylineElement;
    const coords = (line.getAttribute("points") as string).split(" ").map((p) => p.split(",").map(Number));
    expect(container.querySelectorAll("polyline")).toHaveLength(1);
    expect(coords).toHaveLength(192);
    for (const [x, y] of coords) {
      expect(x).toBeGreaterThanOrEqual(0);
      expect(x).toBeLessThanOrEqual(300);
      expect(y).toBeGreaterThanOrEqual(0);
      expect(y).toBeLessThanOrEqual(80);
    }
    expect(container.querySelectorAll("rect")).toHaveLength(1);
  });
});
