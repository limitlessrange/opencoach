import { render, screen } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { formatRouteDistance, RouteLine, routeLengthMeters } from "@/components/route/RouteLine";
import type { Route } from "@/lib/api";
import { route, routeNoData } from "../fixtures/home";

const tones = (c: HTMLElement) => [...new Set([...c.querySelectorAll(".rl-seg")].map((e) => e.getAttribute("data-tone")))];

describe("RouteLine", () => {
  it("draws the line with an accessible name from the given distance, a description and start/finish markers", () => {
    const { container } = render(<RouteLine route={route} distanceMeters={8400} />);
    const svg = screen.getByRole("img", { name: "Route, 8.4 km" });
    expect(svg.querySelector("title")).toHaveTextContent("Route, 8.4 km");
    expect(svg.querySelector("desc")).toHaveTextContent(/coloured by heart rate zone/);
    expect(container.querySelector('[data-role="start"]')).toBeInTheDocument();
    expect(container.querySelector('[data-role="finish"]')).toBeInTheDocument();
    expect(screen.getByText("Start")).toBeInTheDocument();
    expect(screen.getByText("Finish")).toBeInTheDocument();
  });

  it("falls back to the length of the drawn line when no distance is given", () => {
    render(<RouteLine route={route} />);
    expect(screen.getByRole("img").getAttribute("aria-label")).toBe(`Route, ${formatRouteDistance(routeLengthMeters(route.points))}`);
  });

  it("uses the route's aspect ratio and flips y (north up)", () => {
    const r: Route = { pointCount: 2, widthMeters: 100, heightMeters: 50, points: [
      { x: 0, y: 0, t: 0, bpm: null, zone: null, speedMps: null },
      { x: 100, y: 50, t: 10, bpm: null, zone: null, speedMps: null },
    ] };
    const { container } = render(<RouteLine route={r} />);
    expect(container.querySelector("svg")!.getAttribute("viewBox")).toBe("-5 -5 110 60");
    // start (0, 0 north) is at the bottom of the drawing: y = height
    expect(container.querySelector('[data-role="start"]')!.getAttribute("d")).toMatch(/^M0 50/);
    expect(container.querySelector('[data-role="finish"]')!.getAttribute("d")).toMatch(/^M100 0/);
  });

  it("colours segments by zone with the ordered ramp and lists the zones present", () => {
    const { container } = render(<RouteLine route={route} />);
    expect(tones(container).sort()).toEqual(["1", "2", "3", "4", "5"]);
    expect(screen.getByRole("list", { name: "Heart rate zones on the line" })).toHaveTextContent("Zone 1");
    expect(screen.getByRole("list", { name: "Heart rate zones on the line" })).toHaveTextContent("Zone 5");
  });

  it("colours by pace when asked, with a slowest-to-fastest legend", () => {
    const { container } = render(<RouteLine route={route} colorBy="pace" />);
    expect(container.querySelector("figure")).toHaveAttribute("data-color-by", "pace");
    expect(tones(container).length).toBeGreaterThan(1);
    expect(screen.getByRole("list", { name: "Pace on the line" })).toHaveTextContent(/Slowest .* \/km/);
    expect(screen.getByRole("list", { name: "Pace on the line" })).toHaveTextContent(/Fastest .* \/km/);
    expect(screen.getByRole("img").querySelector("desc")).toHaveTextContent(/coloured by pace/);
  });

  it("is one tone, with no zone legend, when every bpm, zone and speed is null", () => {
    for (const by of ["zone", "pace"] as const) {
      const { container, unmount } = render(<RouteLine route={routeNoData} colorBy={by} />);
      expect(tones(container)).toEqual(["flat"]);
      expect(container.querySelector(".rl-seg")).toBeInTheDocument();
      expect(screen.queryByLabelText(/on the line/)).not.toBeInTheDocument();
      expect(screen.getByRole("img").querySelector("desc")).toHaveTextContent(/one tone/);
      unmount();
    }
  });

  it("treats a null zone on single points as neutral, not as zone 0", () => {
    const pts = route.points.map((p, i) => (i < 10 ? { ...p, zone: null } : p));
    const { container } = render(<RouteLine route={{ ...route, points: pts }} />);
    expect(tones(container)).toContain("1");
  });

  it("renders nothing for a null route or fewer than two points (no empty box)", () => {
    const { container } = render(<RouteLine route={null} />);
    expect(container).toBeEmptyDOMElement();
    const one = render(<RouteLine route={{ ...route, points: route.points.slice(0, 1) }} />);
    expect(one.container).toBeEmptyDOMElement();
  });

  it("makes no network call and draws no image or tile", () => {
    const fetchSpy = vi.fn();
    vi.stubGlobal("fetch", fetchSpy);
    const { container } = render(<RouteLine route={route} />);
    expect(fetchSpy).not.toHaveBeenCalled();
    expect(container.querySelector("image, img, iframe, foreignObject, [href], [src], use")).toBeNull();
    expect(container.innerHTML).not.toMatch(/https?:|url\(/);
  });

  it("survives a straight, zero-width route", () => {
    const r: Route = { pointCount: 2, widthMeters: 0, heightMeters: 300, points: [
      { x: 0, y: 0, t: 0, bpm: 120, zone: 2, speedMps: 3 },
      { x: 0, y: 300, t: 100, bpm: 130, zone: 2, speedMps: 3 },
    ] };
    const { container } = render(<RouteLine route={r} colorBy="pace" />);
    expect(container.querySelector("svg")).toBeInTheDocument();
    expect(formatRouteDistance(640)).toBe("640 m");
  });
});

describe("RouteLine direction hint", () => {
  it("draws 4 chevrons, a Direction legend entry and says so in the description when asked", () => {
    const { container } = render(<RouteLine route={route} direction />);
    expect(container.querySelectorAll(".rl-arrow")).toHaveLength(4);
    expect(screen.getByText("Direction")).toBeInTheDocument();
    expect(screen.getByRole("img").querySelector("desc")).toHaveTextContent(/arrows pointing the way travelled/);
  });

  it("draws none by default, so thumbnails stay as they were", () => {
    const { container } = render(<RouteLine route={route} />);
    expect(container.querySelectorAll(".rl-arrow")).toHaveLength(0);
    expect(screen.queryByText("Direction")).not.toBeInTheDocument();
  });

  it("draws none for a route of zero length", () => {
    const p = { x: 5, y: 5, t: 0, bpm: null, zone: null, speedMps: null };
    const r: Route = { pointCount: 2, widthMeters: 10, heightMeters: 10, points: [p, { ...p, t: 1 }] };
    const { container } = render(<RouteLine route={r} direction />);
    expect(container.querySelectorAll(".rl-arrow")).toHaveLength(0);
    expect(screen.queryByText("Direction")).not.toBeInTheDocument();
  });
});
