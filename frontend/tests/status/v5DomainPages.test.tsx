import { render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { openToday } from "../ui/openToday";
import { AllNumbersView } from "@/components/status/AllNumbersView";
import { LoadMultiples } from "@/components/status/DetailCharts";
import { DomainView } from "@/components/status/DomainView";
import type { PerformingDay, Status } from "@/lib/api";
import { setActiveLang } from "@/lib/i18n";
import * as f from "../fixtures/status";

vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), push: vi.fn() }),
  usePathname: () => "/herstel",
  useSearchParams: () => new URLSearchParams(),
}));

const json = (b: unknown) => new Response(JSON.stringify(b), { status: 200, headers: { "content-type": "application/json" } });
beforeEach(openToday);
afterEach(() => vi.unstubAllGlobals());

function serve(s: Status) {
  vi.stubGlobal(
    "fetch",
    vi.fn((path: string) => {
      if (path === "/api/status") return Promise.resolve(json(s));
      if (path === "/api/home") return Promise.resolve(json(f.homeFor(s)));
      if (path.startsWith("/api/history")) {
        const days = s.performing.days.slice(-7).map((d, i) => ({ date: d.date, readinessScore: 60 + i, readinessBand: "MODERATE", readinessStatus: "OK", sleepScore: null, sleepSeconds: null, hrv: 50 + i, restingHr: 50, bodyBatteryAtWake: 60, loadRatio: null }));
        return Promise.resolve(json({ from: days[0].date, to: s.date, days, bands: {} }));
      }
      return Promise.resolve(json({ code: "NOT_MOCKED" }));
    }),
  );
}

describe("V5-2 §15.3: web Herstel without its repeated range-bar card", () => {
  it("Herstel renders the three metric cards and no RecoveryRows (no value rows, no range strips); Alle cijfers still has them", async () => {
    setActiveLang("nl");
    serve(f.morning);
    const herstel = render(<DomainView domain="RECOVERY" />);
    await waitFor(() => expect(herstel.container.querySelectorAll(".v3-card.m-hrv, .v3-card.m-rhr, .v3-card.m-bb")).toHaveLength(3));
    expect(herstel.container.querySelectorAll(".v3-row")).toHaveLength(0);
    expect(herstel.container.querySelectorAll(".v3-strip")).toHaveLength(0);
    herstel.unmount();

    serve(f.morning);
    const all = render(<AllNumbersView />);
    await waitFor(() => expect(document.querySelector("[data-state=ready]")).not.toBeNull());
    const recovery = all.container.querySelector("[aria-labelledby=v3-rec-h]") as HTMLElement;
    expect(recovery.querySelectorAll(".v3-row").length).toBeGreaterThanOrEqual(3);
    expect(recovery.querySelectorAll(".v3-strip").length).toBeGreaterThanOrEqual(3);
    expect(screen.getByRole("heading", { name: /Herstel\s· / })).toBeInTheDocument();
  });
});

const day = (i: number, load: number, acute: number | null): PerformingDay => ({
  date: `2026-11-${String(10 + i).padStart(2, "0")}`,
  load,
  sessions: load > 0 ? 1 : 0,
  typeKeys: [],
  acute7d: acute,
  chronic28dWeekly: null,
});

describe("V5-2 §15.6: the Presteren chart is one x scale, one caption row", () => {
  const days = [day(0, 40, 200), day(1, 0, 210), day(2, 80, 260), day(3, 55, 300), day(4, 20, 310), day(5, 0, 310), day(6, 90, 380)];

  const geometry = (container: HTMLElement) => {
    const pts = (container.querySelector("polyline[data-line=sum7]")?.getAttribute("points") ?? "").split(" ").map((p) => Number(p.split(",")[0]));
    const bars = [...container.querySelectorAll<SVGRectElement>("rect[data-bar]")].map((r) => ({
      i: Number(r.getAttribute("data-bar")),
      cx: Number(r.getAttribute("x")) + Number(r.getAttribute("width")) / 2,
    }));
    return { pts, bars };
  };

  it("the first and last day have the same x in the line and in the bars, and the bars stay inside the plot edges", () => {
    setActiveLang("nl");
    const { container } = render(<LoadMultiples days={days} normal={{ low: 200, high: 320 }} label="x" span="4 weken" />);
    const { pts, bars } = geometry(container);
    expect(pts).toHaveLength(7);
    const first = bars.find((b) => b.i === 0)!;
    const last = bars.find((b) => b.i === 6)!;
    expect(first.cx).toBeCloseTo(pts[0], 1);
    expect(last.cx).toBeCloseTo(pts[6], 1);
    const bw = Number(container.querySelector("rect[data-bar]")!.getAttribute("width"));
    expect(first.cx - bw / 2).toBeGreaterThanOrEqual(0);
    // a middle day too: the scale, not just the ends
    expect(bars.find((b) => b.i === 3)!.cx).toBeCloseTo(pts[3], 1);
  });

  it("one caption row under the bars ('4 weken' left, the key right); 'Per dag' labels the bars; the last bar carries the ink cap", () => {
    setActiveLang("nl");
    const { container } = render(<LoadMultiples days={days} normal={{ low: 200, high: 320 }} label="x" span="4 weken" />);
    const captions = container.querySelectorAll(".v4-capt");
    expect(captions).toHaveLength(1);
    expect(captions[0]).toHaveTextContent("4 weken");
    expect(captions[0]).toHaveTextContent("je normaal");
    const boxes = container.querySelectorAll(".v4-chart-box");
    expect(boxes).toHaveLength(2);
    expect(boxes[1].compareDocumentPosition(captions[0]) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(boxes[1]).toHaveTextContent("Per dag");
    expect(boxes[0]).toHaveTextContent("380"); // the line ends in its value label
    const cap = container.querySelector("rect[data-now-cap]");
    expect(cap).not.toBeNull();
    expect(cap).toHaveClass("v3-cap");
  });
});
