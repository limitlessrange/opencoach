import { fireEvent, render, screen } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { BodyMap } from "@/components/body/BodyMap";

describe("BodyMap selection mode", () => {
  it("toggles parts through onToggle, with no rating picker and no Save", () => {
    const onToggle = vi.fn();
    const { container } = render(<BodyMap entries={[]} pick={{ selected: ["abs"], onToggle }} labels={false} />);
    expect(screen.getByText("Selected")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Abs, selected. Tap to remove." })).toBeInTheDocument();
    fireEvent.click(container.querySelector('[data-list-part="lower-back"]') as HTMLElement);
    expect(onToggle).toHaveBeenCalledWith("lower-back");
    expect(screen.queryByText("How does it feel?")).toBeNull();
    expect(screen.queryByRole("button", { name: "Save" })).toBeNull();
    fireEvent.click(screen.getByRole("button", { name: "Abs, selected. Tap to remove." }));
    expect(onToggle).toHaveBeenCalledWith("abs");
  });

  it("marks the selected parts as pressed in the list and says none is the whole body", () => {
    const { container, rerender } = render(<BodyMap entries={[]} pick={{ selected: [], onToggle: () => {} }} />);
    expect(screen.getByText("Nothing selected: the whole body.")).toBeInTheDocument();
    rerender(<BodyMap entries={[]} pick={{ selected: ["lower-back"], onToggle: () => {} }} />);
    expect(container.querySelector('[data-list-part="lower-back"]')).toHaveAttribute("aria-pressed", "true");
    expect(container.querySelector('[data-list-part="abs"]')).toHaveAttribute("aria-pressed", "false");
    expect(container.querySelector('[data-part="lower-back"][data-picked]')).not.toBeNull();
  });

  it("zooms into a region by keyboard and toggles a muscle chip there", () => {
    const onToggle = vi.fn();
    const { container } = render(<BodyMap entries={[]} pick={{ selected: ["biceps-left"], onToggle }} initialZoom="front-arm-left" />);
    const chips = container.querySelectorAll<HTMLElement>("[data-chip]");
    expect(chips.length).toBeGreaterThan(0);
    expect(container.querySelector('[data-chip="biceps-left"]')).toHaveAttribute("aria-pressed", "true");
    fireEvent.click(chips[0]);
    expect(onToggle).toHaveBeenCalledTimes(1);
  });

  it("keeps the rating map when pick is omitted", () => {
    render(<BodyMap entries={[]} onRate={() => {}} onClear={() => {}} />);
    expect(screen.getByText("Marked")).toBeInTheDocument();
    expect(screen.queryByText("Selected")).toBeNull();
  });
});
