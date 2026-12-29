// ADR 0037 sections 4, 7, 8 (web): the three composition charts on Gewicht, from the committed 0037 contract fixtures.
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { act, render, screen } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { WeightView } from "@/components/weight/WeightView";
import type { Weight } from "@/lib/api";
import { setActiveLang } from "@/lib/i18n";
import { day, history, json, pageWidth, serve, type Routes } from "../food/fixtures";
import { plain, profile } from "../week/fixtures";

vi.mock("next/navigation", () => ({ useRouter: () => ({ push: vi.fn() }), usePathname: () => "/gewicht", useSearchParams: () => new URLSearchParams() }));

const DIR = resolve(__dirname, "../../../docs/adr/0037-fixtures");
const fixture = (name: string): Weight => JSON.parse(readFileSync(resolve(DIR, `weight-charts-${name}.json`), "utf8")) as Weight;

beforeEach(() => {
  setActiveLang("nl");
  pageWidth(390);
});
afterEach(() => vi.restoreAllMocks());

async function show(w: Weight) {
  const routes: Routes = {
    "GET /api/weight": json(w),
    "GET /api/coach/profile": json(profile({ weightDirection: "LOSE" })),
    "GET /api/food": json(day()),
    "GET /api/food/target/history?weeks=8": json(history()),
  };
  serve(routes);
  const view = render(<WeightView />);
  await screen.findByRole("heading", { level: 1, name: /^(Gewicht|Weight)$/ });
  await act(async () => {
    await new Promise((r) => setTimeout(r, 30));
  });
  return view;
}

const block = (c: HTMLElement) => c.querySelector<HTMLElement>("section.gw-comp");
const group = (c: HTMLElement) => block(c)?.querySelector<HTMLElement>(".gw-comp-charts") ?? null;
const charts = (c: HTMLElement) => [...(group(c)?.querySelectorAll<HTMLElement>(".gw-comp-chart") ?? [])];
const MINUS = String.fromCharCode(0x2212);
const summary = (c: HTMLElement) =>
  charts(c).map((ch) => ({
    chart: ch.dataset.chart,
    title: plain(ch.querySelector(".gw-chart-head .gw-chart-title")?.textContent),
    change: plain(ch.querySelector(".gw-chart-head .gw-chart-change")?.textContent),
    dots: ch.querySelectorAll("circle.gw-dot").length,
    solid: ch.querySelectorAll("path.wk-avg:not(.gw-gap)").length,
    dashed: ch.querySelectorAll("path.wk-avg.gw-gap").length,
    start: ch.querySelectorAll("line.gw-start").length,
    now: ch.querySelectorAll("circle.wk-nowmark").length,
  }));
const legend = (c: HTMLElement) => [...(group(c)?.querySelectorAll(".gw-legend .gw-legend-item") ?? [])].map((e) => plain(e.textContent));
const dates = (c: HTMLElement) => [...(group(c)?.querySelectorAll(".gw-chart-dates span") ?? [])].map((e) => plain(e.textContent));
const css = (file: string) => readFileSync(resolve(__dirname, file), "utf8");

describe("Gewicht: composition charts (ADR 0037, ADR 0038)", () => {
  it("dense: Vet, Spieren, Vocht with 30 dots, one solid line each, no dashed segment, the change in the header, the start level, one now mark", async () => {
    const { container } = await show(fixture("dense"));
    expect(summary(container)).toEqual([
      { chart: "fat", title: "Vet", change: `${MINUS}2,5 kg sinds 9 sep`, dots: 30, solid: 1, dashed: 0, start: 1, now: 1 },
      { chart: "muscle", title: "Spieren", change: `${MINUS}0,3 kg sinds 9 sep`, dots: 30, solid: 1, dashed: 0, start: 1, now: 1 },
      { chart: "water", title: "Vocht", change: "+1,3 procentpunt sinds 9 sep", dots: 30, solid: 1, dashed: 0, start: 1, now: 1 },
    ]);
    expect(dates(container)).toEqual(["9 sep", "5 dec"]);
    expect(legend(container)).toEqual(["lopend gemiddelde", "weegmoment"]);
  });

  it("owner-sparse (UNCLEAR): a line for every chart anyway, with three dashed segments each; the legend names the gap", async () => {
    const { container } = await show(fixture("owner-sparse"));
    const s = summary(container);
    expect(s.map((x) => [x.chart, x.change, x.dots, x.dashed, x.now])).toEqual([
      ["fat", `+1,1 kg sinds 14 sep`, 8, 3, 1],
      ["muscle", `+0,3 kg sinds 14 sep`, 8, 3, 1],
      ["water", `${MINUS}0,5 procentpunt sinds 14 sep`, 7, 3, 1],
    ]);
    expect(s.every((x) => x.solid >= 1 && x.start === 1)).toBe(true);
    expect(dates(container)).toEqual(["14 sep", "6 dec"]);
    expect(legend(container)).toEqual(["lopend gemiddelde", "weegmoment", "niet gemeten"]);
  });

  it("no-water: no Vocht chart; Vet and Spieren say 'even hoog als op 20 okt'; no gap item in the legend", async () => {
    const { container } = await show(fixture("no-water"));
    expect(summary(container)).toEqual([
      { chart: "fat", title: "Vet", change: "even hoog als op 20 okt", dots: 6, solid: 1, dashed: 0, start: 1, now: 1 },
      { chart: "muscle", title: "Spieren", change: "even hoog als op 20 okt", dots: 6, solid: 1, dashed: 0, start: 1, now: 1 },
    ]);
    expect(dates(container)).toEqual(["20 okt", "3 dec"]);
    expect(legend(container)).toEqual(["lopend gemiddelde", "weegmoment"]);
  });

  it("the dashed segments carry the gap class whose rule has butt caps and a 4 3 dash; the solid line has round caps", async () => {
    const { container } = await show(fixture("owner-sparse"));
    expect(container.querySelectorAll(".gw-comp-charts .wk-avg.gw-gap").length).toBe(9 + 1); // 9 in the plots, 1 legend swatch
    const rule = /\.gw-comp-charts \.wk-avg\.gw-gap\s*\{([^}]*)\}/.exec(css("../../components/weight/weight.css"))?.[1] ?? "";
    expect(rule).toContain("stroke-linecap: butt");
    expect(rule).toContain("stroke-dasharray: 4 3");
    expect(/\.wk-avg\s*\{([^}]*)\}/.exec(css("../../components/week/week.css"))?.[1]).toContain("stroke-linecap: round");
  });

  it("the line is in the weight hue (the .wk-avg rule shared with WeightMini, F7)", () => {
    expect(/\.wk-avg\s*\{([^}]*)\}/.exec(css("../../components/week/week.css"))?.[1]).toContain("stroke: var(--weight)");
  });

  it("the now mark is weight-filled with an ink ring (the .wk-nowmark rule shared with WeightMini, F7); the start level is edge and solid", async () => {
    const wk = css("../../components/week/week.css");
    const mark = /\.wk-nowmark\s*\{([^}]*)\}/.exec(wk)?.[1] ?? "";
    expect(mark).toContain("fill: var(--weight)");
    expect(mark).toContain("stroke: var(--ink)");
    const start = /\.gw-start\s*\{([^}]*)\}/.exec(css("../../components/weight/weight.css"))?.[1] ?? "";
    expect(start).toContain("stroke: var(--edge)");
    expect(start).not.toContain("dasharray");
  });

  it("the dates and the legend are written once, under the last chart, in DOM order: charts, dates, legend, then the foot", async () => {
    const { container } = await show(fixture("owner-sparse"));
    expect(container.querySelectorAll(".gw-chart-dates")).toHaveLength(1);
    expect(container.querySelectorAll(".gw-legend")).toHaveLength(1);
    const g = group(container) as HTMLElement;
    expect(g.querySelector(".gw-comp-chart .gw-chart-dates")).toBeNull();
    const kids = [...g.children].map((e) => e.className);
    expect(kids).toEqual(["gw-chart-list", "gw-chart-dates", "gw-legend"]);
    const sec = block(container) as HTMLElement;
    const order = [...sec.children].map((e) => e.tagName === "H2" ? "heading" : e.classList.contains("gw-line") ? "line" : e.classList.contains("gw-comp-charts") ? "charts" : e.classList.contains("gw-source") ? "foot" : e.className);
    expect(order.indexOf("heading")).toBeLessThan(order.indexOf("line"));
    expect(order.lastIndexOf("line")).toBeLessThan(order.indexOf("charts"));
    expect(order.indexOf("charts")).toBe(order.indexOf("foot") - 1);
    // the header row: the change follows the title in the same row
    const head = g.querySelector(".gw-chart-head") as HTMLElement;
    expect([...head.children].map((e) => e.className)).toEqual(["gw-chart-title", "gw-chart-change"]);
  });

  it("no range caption anywhere: no text with an en dash range, no caption element, and the dictionary has no range keys", async () => {
    const { container } = await show(fixture("dense"));
    expect(container.querySelector(".gw-chart-range")).toBeNull();
    expect(plain(group(container)?.textContent)).not.toMatch(/\d–\d/);
    expect(css("../../components/weight/weight.css")).not.toContain("gw-chart-range");
  });

  it("the foot sits 16 above the legend (the charts' key is not the note's first line) and the header row is a flex row (reads the CSS text)", () => {
    const w = css("../../components/weight/weight.css");
    expect(/\.gw-comp \.gw-comp-charts \+ \.gw-source\s*\{([^}]*)\}/.exec(w)?.[1]).toContain("margin-top: var(--sp-4)");
    const head = /\.gw-chart-head\s*\{([^}]*)\}/.exec(w)?.[1] ?? "";
    expect(head).toContain("display: flex");
    expect(head).toContain("max-width: 360px");
    expect(/\.gw-chart-change\s*\{([^}]*)\}/.exec(w)?.[1]).toContain("text-align: right");
    expect(/\.gw-legend-item\s*\{([^}]*)\}/.exec(w)?.[1]).toContain("white-space: nowrap");
  });

  it("one composition day: the block without charts (and no empty group); composition null: no block", async () => {
    const one = await show(fixture("one-day"));
    expect(block(one.container)).not.toBeNull();
    expect(group(one.container)).toBeNull();
    one.unmount();
    const none = await show(fixture("none"));
    expect(block(none.container)).toBeNull();
    expect(none.container.querySelector(".gw-comp-charts")).toBeNull();
  });

  it("an older server without the 0037 keys: the block as before, no charts", async () => {
    const w = fixture("dense");
    const comp = { ...w.composition! };
    delete comp.points;
    delete comp.waterPct;
    const { container } = await show({ ...w, composition: comp });
    expect(block(container)).not.toBeNull();
    expect(group(container)).toBeNull();
  });

  it("an older server that still sends the trend lines (#244): the block and its charts as without them", async () => {
    const w = fixture("dense");
    const line = { fromDate: "2026-11-11", fromKg: 19.19, toDate: "2026-12-05", toKg: 18.47 };
    const { container } = await show({ ...w, composition: { ...w.composition!, ...{ fatLine: line, muscleLine: line } } });
    expect(block(container)).not.toBeNull();
    expect(group(container)).not.toBeNull();
  });

  it("the charts sit in section.gw-comp after the last readout line and before the foot", async () => {
    const { container } = await show(fixture("dense"));
    const sec = block(container) as HTMLElement;
    const kids = [...sec.children];
    const lineEls = kids.filter((e) => e.classList.contains("gw-line"));
    const g = kids.indexOf(group(container) as HTMLElement);
    const foot = kids.findIndex((e) => e.classList.contains("gw-source"));
    expect(g).toBeGreaterThan(kids.indexOf(lineEls[lineEls.length - 1]));
    expect(foot).toBe(g + 1);
    // not left in the page after the section or in some other place
    expect(container.querySelectorAll(".gw-comp-charts")).toHaveLength(1);
  });

  it("the group is aria-hidden and has no words for a screen reader; the title and the caption are HTML, not SVG text", async () => {
    const { container } = await show(fixture("dense"));
    expect(group(container)).toHaveAttribute("aria-hidden", "true");
    expect(group(container)?.querySelector("svg text")).toBeNull();
    expect(group(container)?.querySelector("svg title")).toBeNull();
    const spoken = plain(block(container)?.querySelector(".ui-sr")?.textContent);
    expect(spoken).not.toContain("lopend gemiddelde");
    expect(spoken).not.toContain("weegmoment");
    expect(spoken).not.toContain("9 sep ");
  });

  it("the three charts are 360 by 48 and every dot and mark stays inside the 6 px vertical inset", async () => {
    const { container } = await show(fixture("dense"));
    for (const svg of group(container)?.querySelectorAll(".gw-comp-chart svg") ?? []) {
      expect(svg).toHaveAttribute("viewBox", "0 0 360 48");
      for (const circle of svg.querySelectorAll("circle")) {
        const cy = Number(circle.getAttribute("cy"));
        expect(cy).toBeGreaterThanOrEqual(6);
        expect(cy).toBeLessThanOrEqual(42);
      }
    }
  });

  it("English: the titles, the change, the legend", async () => {
    setActiveLang("en");
    const { container } = await show(fixture("owner-sparse"));
    expect(summary(container).map((s) => s.title)).toEqual(["Fat", "Muscle", "Water"]);
    expect(summary(container)[0].change).toBe("+1.1 kg since 14 Sept");
    expect(legend(container)).toEqual(["running average", "weigh-in", "not measured"]);
  });
});
