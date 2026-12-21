import { render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { DayWorkoutRows } from "@/components/dashboard/DayWorkouts";
import { dashboardOk } from "../fixtures/dashboard";

const renderRows = (workouts: Parameters<typeof DayWorkoutRows>[0]["workouts"]) =>
  render(
    <ul>
      <DayWorkoutRows workouts={workouts} />
    </ul>,
  );

describe("DayWorkoutRows", () => {
  it("links each workout of the day", () => {
    renderRows(dashboardOk.workouts);
    expect(screen.getByRole("link", { name: /Basketball/ })).toHaveAttribute("href", "/workouts/1234567890");
  });
  it("leaves out the type when the title already says it", () => {
    renderRows(dashboardOk.workouts);
    expect(document.querySelector(".dayWorkoutText .ui-sub")!.textContent).not.toMatch(/Basketball/);
  });
  it("renders nothing without workouts", () => {
    const { container } = renderRows([]);
    expect(container.querySelectorAll("li")).toHaveLength(0);
  });
});
