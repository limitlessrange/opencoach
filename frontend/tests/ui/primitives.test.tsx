import { fireEvent, render, screen, within } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { Disclosure } from "@/components/ui/Disclosure";
import { List, ListRow } from "@/components/ui/List";
import { PageHeader } from "@/components/ui/PageHeader";
import { ProgressLine } from "@/components/ui/ProgressLine";
import { Section } from "@/components/ui/Section";
import { Segmented } from "@/components/ui/Segmented";
import { Tally } from "@/components/ui/Tally";
import { Tile } from "@/components/ui/Tile";

describe("PageHeader", () => {
  it("renders the h1, the meta and a back link to the parent", () => {
    render(<PageHeader title="Workout" meta="synced 08:00" back={{ href: "/workouts", label: "Workouts" }} />);
    expect(screen.getByRole("heading", { level: 1, name: "Workout" })).toBeInTheDocument();
    expect(screen.getByText("synced 08:00")).toBeInTheDocument();
    const back = screen.getByRole("link", { name: /Workouts/ });
    expect(back).toHaveAttribute("href", "/workouts");
    expect(back).toHaveClass("ui-back");
  });

  it("has no link without a back target", () => {
    render(<PageHeader title="Today" />);
    expect(screen.queryByRole("link")).toBeNull();
  });
});

describe("Tile", () => {
  it("is one link with one accessible name and no nested links", () => {
    const { container } = render(
      <Tile href="/body" label="Your body, 3 spots marked. Open">
        <h2>Your body</h2>
        <p>3 spots</p>
      </Tile>,
    );
    expect(screen.getAllByRole("link")).toHaveLength(1);
    expect(screen.getByRole("link", { name: "Your body, 3 spots marked. Open" })).toHaveAttribute("href", "/body");
    expect(container.querySelectorAll("a a")).toHaveLength(0);
    expect(container.querySelector("svg.ui-chev")).toHaveAttribute("aria-hidden", "true");
  });
});

describe("Section, List", () => {
  it("names the section by its title and renders a ruled list of rows", () => {
    render(
      <Section title="What your body log shows">
        <List columns={2}>
          <ListRow>one</ListRow>
          <ListRow>two</ListRow>
        </List>
      </Section>,
    );
    const sec = screen.getByRole("region", { name: "What your body log shows" });
    expect(within(sec).getAllByRole("listitem")).toHaveLength(2);
    expect(within(sec).getByRole("list")).toHaveClass("ui-list-2");
  });
});

describe("Segmented", () => {
  const options = [
    { value: "1", label: "Low" },
    { value: "2", label: "Okay" },
  ];

  it("is a labelled group of native radios; nothing is pre-picked and a pick reports its value", () => {
    const onChange = vi.fn();
    render(<Segmented legend="Energy" options={options} value={null} onChange={onChange} />);
    const group = screen.getByRole("group", { name: "Energy" });
    const radios = within(group).getAllByRole("radio");
    expect(radios).toHaveLength(2);
    expect(radios.some((r) => (r as HTMLInputElement).checked)).toBe(false);
    fireEvent.click(screen.getByLabelText("Okay"));
    expect(onChange).toHaveBeenCalledWith("2");
  });

  it("checks the selected option", () => {
    render(<Segmented legend="Energy" options={options} value="1" onChange={() => {}} />);
    expect(screen.getByLabelText("Low")).toBeChecked();
    expect(screen.getByLabelText("Okay")).not.toBeChecked();
  });
});

describe("ProgressLine, Tally", () => {
  it("renders the progress text in one paragraph", () => {
    render(<ProgressLine>4 more need data. Closest: calf, 2 of 5.</ProgressLine>);
    expect(screen.getByText("4 more need data. Closest: calf, 2 of 5.").tagName).toBe("P");
  });

  it("says 'N of M times' in words and draws M squares with N filled", () => {
    const { container } = render(<Tally on={5} n={7} />);
    expect(screen.getByText("5 of 7 times")).toBeInTheDocument();
    expect(container.querySelectorAll("i")).toHaveLength(7);
    expect(container.querySelectorAll("i[data-on]")).toHaveLength(5);
  });
});

describe("Disclosure", () => {
  it("is a closed <details> by default and opens on request", () => {
    const { container, rerender } = render(<Disclosure summary="Show all">body</Disclosure>);
    const details = container.querySelector("details") as HTMLDetailsElement;
    expect(details.open).toBe(false);
    expect(screen.getByText("Show all").tagName).toBe("SUMMARY");
    rerender(<Disclosure summary="Show all" defaultOpen>body</Disclosure>);
    expect((container.querySelector("details") as HTMLDetailsElement).open).toBe(true);
  });
});
