import { render, screen, within } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { DayBodyRows } from "@/components/dashboard/DayBody";
import { bodyEntries } from "../fixtures/dashboardLevel4";

const renderRows = (entries: Parameters<typeof DayBodyRows>[0]["entries"]) =>
  render(
    <ul>
      <DayBodyRows entries={entries} />
    </ul>,
  );

describe("DayBodyRows", () => {
  it("is one row with the count; the entries open read-only with part names, kind, severity and answer words", () => {
    renderRows(bodyEntries);
    const summary = screen.getByText("Body: 3 spots logged");
    expect(summary.closest("details")).not.toHaveAttribute("open");
    const items = within(document.querySelector(".dayBodyList") as HTMLElement).getAllByRole("listitem");
    expect(items).toHaveLength(3);
    expect(items[0]).toHaveTextContent("Left upper trapezius");
    expect(items[0]).toHaveTextContent("Stiff, mild");
    expect(items[1]).toHaveTextContent("Lower back");
    expect(items[1]).toHaveTextContent("Answered: better");
    expect(items[2]).toHaveTextContent("Right knee");
    expect(items[2]).toHaveTextContent("Pain, moderate · Answered: the same");
    expect(screen.queryByRole("checkbox")).not.toBeInTheDocument();
  });

  it("says so quietly when nothing was logged, and the row links to the body page", () => {
    renderRows([]);
    expect(document.querySelector(".dayBodyList")).toBeNull();
    expect(screen.getByText("Body: nothing logged for this day")).toBeInTheDocument();
    expect(screen.getByRole("link", { name: /Body: nothing logged/ })).toHaveAttribute("href", "/body");
  });
});
