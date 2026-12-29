import { readFileSync } from "node:fs";
import { join } from "node:path";
import { act, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { BodyMap, nearestShape } from "@/components/body/BodyMap";
import { SHAPES, ZOOM_REGIONS } from "@/components/body/body-parts";
import { painFooter } from "@/lib/painCopy";
import { partName } from "@/components/body/body-parts";
import { body, openEdge, openLowerBack, openTrendSame } from "../fixtures/home";

const ids = (JSON.parse(readFileSync(join(__dirname, "../../../docs/adr/0009-body-parts.json"), "utf8")) as { parts: { id: string }[] }).parts.map((p) => p.id);
const noop = () => {};
/** A part without a rating opens with nothing chosen (BL-262): both questions are answered before Save works. */
const choose = () => {
  fireEvent.click(screen.getByRole("radio", { name: "Sore" }));
  fireEvent.click(screen.getByRole("radio", { name: "Mild" }));
};
const checked = () => screen.queryAllByRole("radio").filter((r) => (r as HTMLInputElement).checked);

describe("BodyMap (controlled)", () => {
  it("lists every catalogue id in the list fallback, each a button that opens the picker", () => {
    const { container } = render(<BodyMap entries={[]} onRate={noop} onClear={noop} />);
    const listed = [...container.querySelectorAll("[data-list-part]")].map((b) => b.getAttribute("data-list-part"));
    expect(listed.sort()).toEqual([...ids].sort());
    fireEvent.click(container.querySelector('[data-list-part="soleus-left"]')!);
    expect(screen.getByRole("group", { name: /left lower calf/i })).toBeInTheDocument();
  });

  it("reaches every id by tapping its drawn muscle (zoom, then the muscle opens the picker)", () => {
    const { container } = render(<BodyMap entries={[]} onRate={noop} onClear={noop} />);
    for (const r of ZOOM_REGIONS) {
      for (const id of r.parts) {
        const shape = container.querySelector(`.bm-fig-${r.view} [data-part="${id}"]`);
        expect(shape, id).not.toBeNull();
        fireEvent.click(shape!);
        if (r.parts.length > 1) {
          const inZoom = container.querySelector(`.bm-zoom [data-part="${id}"]`);
          expect(inZoom, `${id} zoomed`).not.toBeNull();
          fireEvent.click(inZoom!);
        }
        expect(container.querySelector(".bm-picker-title")?.textContent, id).toContain(partName(id));
        fireEvent.click(screen.getByRole("button", { name: /Whole body/ }));
      }
    }
  }, 30_000);

  it("shows an open complaint from an earlier day as marked, and today's rating wins", () => {
    const { container } = render(<BodyMap entries={body.today} open={[openLowerBack, { ...openLowerBack, part: "gastrocnemius-left", kind: "PAIN", severity: "BAD" }]} onRate={noop} onClear={noop} />);
    const back = container.querySelector('.bm-fig-back [data-part="lower-back"]');
    expect(back?.getAttribute("data-kind")).toBe("sore");
    expect(back?.getAttribute("data-severity")).toBe("moderate");
    const calf = container.querySelector('.bm-fig-back [data-part="gastrocnemius-left"]');
    expect(calf?.getAttribute("data-kind")).toBe("stiff"); // today's STIFF MILD over the older PAIN BAD
    expect(calf?.getAttribute("data-severity")).toBe("mild");
    expect(screen.getByText(/sore, moderate · since Thu 19 Nov/)).toBeInTheDocument();
  });

  it("the key of the marks shows only while something is marked (#205)", () => {
    const none = render(<BodyMap entries={[]} onRate={noop} onClear={noop} />);
    expect(none.container.querySelector(".bm-key")).toBeNull();
    none.unmount();
    const one = render(<BodyMap entries={[]} open={[openLowerBack]} onRate={noop} onClear={noop} />);
    expect(one.container.querySelector(".bm-key")).not.toBeNull();
  });

  // #210: the page Vandaag opens for a new spot
  it("shows front and back together, with no switch that hides one", () => {
    const { container } = render(<BodyMap entries={[]} onRate={noop} onClear={noop} />);
    expect(container.querySelectorAll(".bm-figures > figure")).toHaveLength(2);
    expect(screen.queryByRole("button", { name: "Front" })).toBeNull();
    const css = readFileSync(join(__dirname, "../../components/body/body-map.css"), "utf8");
    expect(css).toMatch(/\.bm-figures \{\s*display: grid;\s*grid-template-columns: repeat\(2, minmax\(0, 1fr\)\);/);
    expect(css.match(/\.bm-figure \{[^}]*\}/)?.[0]).not.toContain("display: none");
  });

  it("draws the severity only: a pain and a sore spot of the same severity look the same, on the map and in its sample", () => {
    const look = (kind: "PAIN" | "SORE") => {
      const { container, unmount } = render(<BodyMap entries={[]} open={[{ ...openLowerBack, kind, severity: "BAD" }]} onRate={noop} onClear={noop} />);
      const html = [container.querySelector('.bm-fig-back [data-part="lower-back"]')!, container.querySelector(".bm-marked .bm-swatch")!].map((e) => e.innerHTML);
      unmount();
      return html;
    };
    expect(look("PAIN")).toEqual(look("SORE"));
  });

  it("puts the list of every part right under the figures, above the marked spots", () => {
    const { container } = render(<BodyMap entries={[]} open={[openLowerBack]} onRate={noop} onClear={noop} />);
    const list = container.querySelector(".bm-list")!;
    expect(list.nextElementSibling).toBe(container.querySelector(".bm-marked"));
    expect(container.querySelector(".bm-side")!.childElementCount).toBe(0);
  });

  it("a tap just beside a muscle counts for the nearest one, a tap beside the body for none", () => {
    const { container } = render(<BodyMap entries={[]} onRate={noop} onClear={noop} />);
    const svg = container.querySelector<SVGSVGElement>(".bm-fig-back svg")!;
    svg.getBoundingClientRect = () => ({ left: 0, top: 0, width: 180, height: 434 }) as DOMRect; // 1 px = 1 drawing unit
    fireEvent.click(svg, { clientX: 1, clientY: 1 });
    expect(container.querySelector(".bm-zoomed, .bm-picker")).toBeNull();
    const calf = SHAPES.find((s) => s.view === "back" && s.id === "gastrocnemius-left")!;
    expect(nearestShape("back", calf.box.x - 4, calf.box.y + calf.box.h / 2)?.id).toBe("gastrocnemius-left");
    fireEvent.click(svg, { clientX: calf.box.x - 4 - 10, clientY: calf.box.y + calf.box.h / 2 - 4 });
    expect(container.querySelector('.bm-zoomed [data-chip="gastrocnemius-left"]')).not.toBeNull();
  });

  it("a region's button answers a click (a screen reader's, a switch's) with that region, as Enter does", () => {
    const { container } = render(<BodyMap entries={[]} onRate={noop} onClear={noop} />);
    fireEvent.click(container.querySelector('[data-region-stop$="-back-shoulder-right"]')!);
    expect(screen.getByRole("list", { name: /muscles in right shoulder/i })).toBeInTheDocument();
  });

  it("draws a marked muscle after its neighbours and the open one last, so its outline is whole", () => {
    const { container } = render(<BodyMap entries={[]} open={[openLowerBack]} onRate={noop} onClear={noop} />);
    const drawn = (scope: string) => [...container.querySelectorAll(`${scope} .bm-muscle`)].map((g) => g.getAttribute("data-part"));
    expect(drawn(".bm-fig-back").at(-1)).toBe("lower-back");
    fireEvent.click(container.querySelector('[data-list-part="lats-left"]')!);
    expect(container.querySelector(".bm-zoom .bm-muscle:last-child")).toHaveAttribute("data-open");
  });

  it("in a zoomed region a marked muscle of the neighbouring region stays behind the ones that can be tapped", () => {
    const { container } = render(<BodyMap entries={[]} open={[{ ...openLowerBack, part: "soleus-left" }]} onRate={noop} onClear={noop} />);
    const foot = ZOOM_REGIONS.find((r) => r.view === "back" && r.parts.includes("achilles-left"))!;
    expect(foot.parts).not.toContain("soleus-left");
    fireEvent.click(container.querySelector(`[data-region-stop$="-${foot.id}"]`)!);
    const drawn = [...container.querySelectorAll(".bm-zoom .bm-muscle")].map((g) => g.getAttribute("data-part"));
    expect(drawn).toContain("soleus-left");
    expect(drawn.indexOf("soleus-left")).toBeLessThan(drawn.indexOf("achilles-left"));
  });

  it("the sample beside a marked spot has the line of the map for each severity (the key says a thick outline is mild)", () => {
    const css = readFileSync(join(__dirname, "../../components/body/body-map.css"), "utf8");
    for (const s of ["mild", "moderate", "bad"]) {
      const width = (sel: string) => css.match(new RegExp(`${sel} \\{ stroke-width: ([\\d.]+)`))?.[1];
      expect(width(`\\.bm-swatch-line\\[data-severity="${s}"\\]`), s).toBe(width(`\\.bm-muscle\\[data-severity="${s}"\\] \\.bm-line`));
    }
  });

  it("marks parts with a follow-up due", () => {
    const { container } = render(<BodyMap entries={[]} open={[openLowerBack]} highlight={["lower-back"]} onRate={noop} onClear={noop} />);
    expect(container.querySelector('.bm-fig-back [data-part="lower-back"]')?.getAttribute("data-highlight")).toBe("true");
  });

  it("saves a rating chosen by keyboard path (region Enter, chip, radios) with the API enums", async () => {
    const onRate = vi.fn().mockResolvedValue(true);
    const { container } = render(<BodyMap entries={[]} onRate={onRate} onClear={noop} />);
    const stop = container.querySelector('[data-region-stop$="-back-shoulder-right"]')!;
    fireEvent.keyDown(stop, { key: "Enter" });
    const chips = within(screen.getByRole("list", { name: /muscles in right shoulder/i }));
    fireEvent.click(chips.getByRole("button", { name: /rotator cuff/i }));
    fireEvent.click(screen.getByRole("radio", { name: "Pain" }));
    fireEvent.click(screen.getByRole("radio", { name: "Bad" }));
    fireEvent.click(screen.getByRole("button", { name: "Save" }));
    expect(onRate).toHaveBeenCalledWith("rotator-cuff-right", "PAIN", "BAD");
    await waitFor(() => expect(screen.queryByRole("group", { name: /rotator cuff/i })).not.toBeInTheDocument());
  });

  it("opens an unrated part with nothing chosen: Save waits for both answers, then sends exactly those (BL-262)", () => {
    const onRate = vi.fn().mockResolvedValue(true);
    const { container } = render(<BodyMap entries={[]} onRate={onRate} onClear={noop} />);
    fireEvent.click(container.querySelector('[data-list-part="lower-back"]')!);
    expect(screen.getAllByRole("radio")).toHaveLength(6);
    expect(checked()).toHaveLength(0);
    const save = screen.getByRole("button", { name: "Save" });
    expect(save).toBeDisabled();
    fireEvent.click(save);
    fireEvent.click(screen.getByRole("radio", { name: "Stiff" }));
    expect(screen.getByRole("button", { name: "Save" })).toBeDisabled(); // only one question answered
    fireEvent.click(screen.getByRole("radio", { name: "Bad" }));
    expect(onRate).not.toHaveBeenCalled();
    fireEvent.click(screen.getByRole("button", { name: "Save" }));
    expect(onRate).toHaveBeenCalledTimes(1);
    expect(onRate).toHaveBeenCalledWith("lower-back", "STIFF", "BAD");
  });

  it("opens a rated part (today's or an open spot's) with its own values and Save works at once", () => {
    const onRate = vi.fn().mockResolvedValue(true);
    const { container } = render(<BodyMap entries={[]} open={[openLowerBack]} onRate={onRate} onClear={noop} />);
    fireEvent.click(container.querySelector('[data-list-part="lower-back"]')!);
    expect(checked()).toHaveLength(2);
    expect(screen.getByRole("radio", { name: "Sore" })).toBeChecked();
    expect(screen.getByRole("radio", { name: "Moderate" })).toBeChecked();
    fireEvent.click(screen.getByRole("button", { name: "Save" }));
    expect(onRate).toHaveBeenCalledWith("lower-back", "SORE", "MODERATE");
  });

  it("never carries a choice over from one part to the next", () => {
    const { container } = render(<BodyMap entries={[]} onRate={noop} onClear={noop} />);
    fireEvent.click(container.querySelector('[data-list-part="lower-back"]')!);
    choose();
    expect(checked()).toHaveLength(2);
    fireEvent.click(screen.getByRole("button", { name: "Cancel" }));
    fireEvent.click(container.querySelector('[data-list-part="abs"]')!);
    expect(checked()).toHaveLength(0);
    expect(screen.getByRole("button", { name: "Save" })).toBeDisabled();
  });

  it("keeps the picker and the selection open and shows the error when saving resolves to false", async () => {
    const onRate = vi.fn().mockResolvedValue(false);
    const { container } = render(<BodyMap entries={[]} onRate={onRate} onClear={noop} error="Request failed (500)" />);
    fireEvent.click(container.querySelector('[data-list-part="lower-back"]')!);
    fireEvent.click(screen.getByRole("radio", { name: "Stiff" }));
    fireEvent.click(screen.getByRole("radio", { name: "Moderate" }));
    fireEvent.click(screen.getByRole("button", { name: "Save" }));
    expect(await screen.findByRole("alert")).toHaveTextContent("Request failed (500)");
    expect(screen.getByRole("radio", { name: "Stiff" })).toBeChecked();
    expect(screen.getByRole("radio", { name: "Moderate" })).toBeChecked();
    expect(screen.getByRole("button", { name: "Try again" })).toBeEnabled();
  });

  it("offers 'Not any more' only for a part rated today", () => {
    const { container, rerender } = render(<BodyMap entries={[]} open={[openLowerBack]} onRate={noop} onClear={noop} />);
    fireEvent.click(container.querySelector('[data-list-part="lower-back"]')!);
    expect(screen.queryByRole("button", { name: "Not any more" })).not.toBeInTheDocument();
    rerender(<BodyMap entries={body.today} open={[]} onRate={noop} onClear={noop} />);
    fireEvent.click(container.querySelector('[data-list-part="gastrocnemius-left"]')!);
    expect(screen.getByRole("button", { name: "Not any more" })).toBeInTheDocument();
  });

  it("disables the picker buttons while busy", () => {
    const { container, rerender } = render(<BodyMap entries={[]} onRate={noop} onClear={noop} />);
    fireEvent.click(container.querySelector('[data-list-part="lower-back"]')!);
    rerender(<BodyMap entries={[]} onRate={noop} onClear={noop} busy />);
    expect(screen.getByRole("button", { name: /Saving/ })).toBeDisabled();
  });

  it("ignores opening another part while a save is in flight, so its error stays on the part that was saved", async () => {
    let finish!: (ok: boolean) => void;
    const onRate = vi.fn(() => new Promise<boolean>((r) => (finish = r)));
    const { container, rerender } = render(<BodyMap entries={[]} onRate={onRate} onClear={noop} />);
    fireEvent.click(container.querySelector('[data-list-part="lower-back"]')!);
    choose();
    fireEvent.click(screen.getByRole("button", { name: "Save" }));
    rerender(<BodyMap entries={[]} onRate={onRate} onClear={noop} busy />);
    fireEvent.click(container.querySelector('[data-list-part="abs"]')!);
    expect(container.querySelector(".bm-picker-title")?.textContent).toContain("Lower back");
    finish(false);
    rerender(<BodyMap entries={[]} onRate={onRate} onClear={noop} error="Could not save." />);
    expect(await screen.findByRole("alert")).toHaveTextContent("Could not save.");
    expect(container.querySelector(".bm-picker-title")?.textContent).toContain("Lower back");
  });

  it("does not show a failed save on, or close, another part's picker that was opened meanwhile", async () => {
    let finish!: (ok: boolean) => void;
    const onRate = vi.fn(() => new Promise<boolean>((r) => (finish = r)));
    const { container } = render(<BodyMap entries={[]} onRate={onRate} onClear={noop} />);
    fireEvent.click(container.querySelector('[data-list-part="lower-back"]')!);
    choose();
    fireEvent.click(screen.getByRole("button", { name: "Save" }));
    fireEvent.click(container.querySelector('[data-list-part="abs"]')!); // parent did not mark it busy
    await act(async () => finish(false));
    expect(container.querySelector(".bm-picker-title")?.textContent).toContain("Abs");
    expect(screen.queryByRole("alert")).not.toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Save" })).toBeInTheDocument(); // not "Try again"
  });

  it("does not close another part's picker when an earlier save succeeds", async () => {
    let finish!: (ok: boolean) => void;
    const onRate = vi.fn(() => new Promise<boolean>((r) => (finish = r)));
    const { container } = render(<BodyMap entries={[]} onRate={onRate} onClear={noop} />);
    fireEvent.click(container.querySelector('[data-list-part="lower-back"]')!);
    choose();
    fireEvent.click(screen.getByRole("button", { name: "Save" }));
    fireEvent.click(container.querySelector('[data-list-part="abs"]')!);
    await act(async () => finish(true));
    expect(container.querySelector(".bm-picker-title")?.textContent).toContain("Abs");
  });

  it("shows a gentle physio-or-doctor note for each flagged open part, with the footer, and never a diagnosis", () => {
    render(<BodyMap entries={[]} open={[openEdge, openTrendSame]} onRate={noop} onClear={noop} />);
    const note = screen.getByText(/has been painful, and rated bad, going on for two weeks or more, worse in your last three answers\. Consider a physio or doctor\./);
    expect(note).toHaveTextContent(/^Right rotator cuff has been/);
    expect(screen.getAllByText(/Consider a physio or doctor/)).toHaveLength(1); // the SAME-trend part has no flags
    expect(screen.getByText(painFooter())).toBeInTheDocument();
    expect(screen.getByText(/^Right rotator cuff has been/).textContent).not.toMatch(/diagnos|injur|cause|because/i);
  });

  it("shows no flag note or footer when no open part has a flag, and omits the footer when the page shows it elsewhere", () => {
    const { rerender } = render(<BodyMap entries={[]} open={[openLowerBack, openTrendSame]} onRate={noop} onClear={noop} />);
    expect(screen.queryByText(/physio or doctor/)).not.toBeInTheDocument();
    rerender(<BodyMap entries={[]} open={[openEdge]} flagFooter={false} onRate={noop} onClear={noop} />);
    expect(screen.getByText(/Consider a physio or doctor/)).toBeInTheDocument();
    expect(screen.queryByText(painFooter())).not.toBeInTheDocument();
  });

  it("marks a CHECKIN-sourced open part with no tagged activity name like any other", () => {
    const { container } = render(<BodyMap entries={[]} open={[openEdge]} onRate={noop} onClear={noop} />);
    expect(container.querySelector('.bm-fig-back [data-part="rotator-cuff-right"]')?.getAttribute("data-kind")).toBe("pain");
  });
});
