// #318: "De laatste 8 weken" at a bigger browser text. The labels beside the plot grow with the text, so their gutter does; on a phone they move under the plot.
import { act, cleanup, render } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { HistoryChart } from "@/components/food/HistoryChart";
import { history, pageWidth, plain } from "./fixtures";

const chart = (width: number, rootPx: number) => {
  pageWidth(width);
  document.documentElement.style.fontSize = `${rootPx}px`;
  const { container } = render(<HistoryChart days={history(56, (i) => ({ complete: i % 9 !== 0 })).days} />);
  const base = container.querySelector(".ft-base") as SVGLineElement;
  return {
    plot: Number(base.getAttribute("x2")),
    beside: [...container.querySelectorAll(".ft-end")].map((e) => plain(e.textContent ?? "")),
    key: plain(container.querySelector(".ft-key")?.textContent ?? ""),
    weight: plain(container.querySelector(".ft-weightcap")?.textContent ?? ""),
  };
};

afterEach(() => {
  cleanup();
  document.documentElement.style.fontSize = "";
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
});

describe("HistoryChart and the browser's text size", () => {
  it("at the usual size nothing changes: 96 px beside the plot on a phone, 120 on a wide page", () => {
    expect(chart(320, 16)).toMatchObject({ plot: 224, beside: ["avg. burned 2,600", "not complete", expect.stringMatching(/^avg\. .* kg$/)] });
    cleanup();
    expect(chart(640, 16).plot).toBe(520);
  });
  it("even on the narrowest phone the usual size keeps its labels beside the plot", () => {
    expect(chart(240, 16)).toMatchObject({ plot: 144, beside: { length: 3 } });
  });
  it("a wide page at 200 % keeps the labels beside the plot, in a gutter twice as wide", () => {
    expect(chart(640, 32)).toMatchObject({ plot: 400, beside: { length: 3 } });
  });
  it("a phone at 200 % gives the plot the full width and says the three labels under it", () => {
    const c = chart(320, 32);
    expect(c.plot).toBe(314);
    expect(c.beside).toEqual([]);
    expect(c.key).toMatch(/avg\. burned 2,600.*not complete/);
    expect(c.weight).toMatch(/avg\. .* kg$/);
  });
  it("a text size that changes while the page is open draws the chart again, at the same width", () => {
    let rem = 16;
    const told: (() => void)[] = [];
    vi.stubGlobal(
      "ResizeObserver",
      class {
        constructor(private cb: (e: { contentRect: { width: number } }[]) => void) {}
        observe(el: Element) {
          const tell = () => this.cb([{ contentRect: { width: el.classList.contains("ft-rem") ? rem : 640 } }]);
          told.push(tell);
          tell();
        }
        disconnect() {}
      },
    );
    vi.spyOn(Element.prototype, "getBoundingClientRect").mockImplementation(function (this: Element) {
      return { width: this.classList.contains("ft-rem") ? rem : 640 } as DOMRect;
    });
    const { container } = render(<HistoryChart days={history(56, (i) => ({ complete: i % 9 !== 0 })).days} />);
    const plot = () => container.querySelector(".ft-base")?.getAttribute("x2");
    expect(plot()).toBe("520");
    rem = 32;
    document.documentElement.style.fontSize = "32px";
    act(() => told.forEach((tell) => tell()));
    expect(plot()).toBe("400");
  });
  it("the lane of the open dots is as high as its label, so \"today\" under it keeps clear of \"not complete\" (#319)", () => {
    const lane = (width: number, rootPx: number) => {
      pageWidth(width);
      document.documentElement.style.fontSize = `${rootPx}px`;
      const { container } = render(<HistoryChart days={history(56, (i) => ({ complete: i % 9 !== 0 })).days} />);
      const base = Number(container.querySelector(".ft-base")?.getAttribute("y1"));
      const label = container.querySelector<HTMLElement>(".ft-lanelabel");
      const found = {
        height: parseFloat((container.querySelector(".ft-plot") as HTMLElement).style.height) - base,
        dot: Number(container.querySelector(".ft-hollow")?.getAttribute("cy")) - base,
        label: label === null ? null : parseFloat(label.style.top) - base,
      };
      cleanup();
      return found;
    };
    expect(lane(640, 16)).toEqual({ height: 14, dot: 7, label: 0 });
    expect(lane(640, 32)).toEqual({ height: 28, dot: 14, label: 0 }); // a line of 28 px, from the base line down: the dates start under it
    expect(lane(320, 32)).toEqual({ height: 14, dot: 7, label: null }); // the label stands in the key: nothing to make room for
  });
});
