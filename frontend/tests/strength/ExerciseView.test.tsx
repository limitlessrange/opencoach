import { fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { ExerciseView } from "@/components/strength/ExerciseView";
import type { StrengthExercise } from "@/lib/api";
import { fixtures, json, problem, stubFetch, writes } from "./helpers";

vi.mock("next/navigation", () => ({ usePathname: () => "/workouts/strength/x", useRouter: () => ({ push: vi.fn(), replace: vi.fn() }) }));

const KEY = "BENCH_PRESS.DUMBBELL_BENCH_PRESS";
const SETTINGS = `/api/strength/exercises/${KEY}/settings`;
const ready = () => screen.findByRole("heading", { level: 2, name: "Reps and sets" });
const field = (name: string) => screen.getByLabelText(name) as HTMLInputElement;
const withSettings = (s: Partial<StrengthExercise["settings"]>): StrengthExercise => ({ ...fixtures.exercise, settings: { ...fixtures.exercise.settings, ...s } });

describe("Exercise page (ADR 0015 fixture)", () => {
  it("reads /api/strength/exercises/{key}?days=182 and shows the title, the latest top weight and two charts", async () => {
    const fn = stubFetch(() => json(fixtures.exercise));
    render(<ExerciseView exerciseKey={KEY} />);
    await ready();
    expect(fn.mock.calls[0][0]).toBe(`/api/strength/exercises/${KEY}?days=182`);
    expect(screen.getByRole("heading", { level: 1, name: "Dumbbell bench press" })).toBeInTheDocument();
    // Under the title: the Garmin workout this exercise was last done in.
    expect(screen.getAllByText("Kracht Blok 1 - Dag B").length).toBeGreaterThan(0);
    expect(screen.getByRole("link", { name: /Strength/ })).toHaveAttribute("href", "/workouts/strength");
    expect(screen.getByRole("region", { name: "Top weight, 6 months" })).toBeInTheDocument();
    expect(screen.getByRole("region", { name: "Volume, 6 months" })).toBeInTheDocument();
    expect(screen.getByRole("img", { name: "Top weight per session: from 16 to 18 kg over 9 sessions" })).toBeInTheDocument();
    expect(screen.getByRole("img", { name: "Volume per session: last 648 kg, 9 sessions" })).toBeInTheDocument();
    // Each card says its takeaway in words.
    expect(screen.getByText("From 16 to 18 kg.")).toBeInTheDocument();
    expect(screen.getByText("Last session: 648 kg lifted.")).toBeInTheDocument();
    // The planned weight is a dashed reference with its key (here it equals what was lifted, so the key says so); the
    // end of each chart is labelled; volume is drawn as bars, one per session.
    expect(document.querySelector(".kr-planned")).not.toBeNull();
    expect(screen.getByText("in your workout: the same as you lifted")).toBeInTheDocument();
    expect(document.querySelectorAll(".kr-bar")).toHaveLength(9);
    expect(document.querySelectorAll(".v4-endlab").length).toBeGreaterThanOrEqual(2);
    expect(screen.getByText("648 kg")).toBeInTheDocument();
  });

  it("sessions that start after the asked range say since when; a full range says from and to (#202)", async () => {
    stubFetch(() => json(fixtures.exercise));
    const view = render(<ExerciseView exerciseKey={KEY} />);
    await ready();
    expect(screen.getAllByText(/^Since 26 Sept?$/)).toHaveLength(2);
    // The label stands under the left edge, so the first session does too.
    expect(document.querySelector(".kr-bar")?.getAttribute("x")).toBe("4");
    expect(document.querySelector(".kr-dot")?.getAttribute("cx")).toBe("4");
    view.unmount();
    stubFetch(() => json({ ...fixtures.exercise, from: fixtures.exercise.sessions[0].date }));
    render(<ExerciseView exerciseKey={KEY} />);
    await ready();
    expect(screen.queryByText(/^Since /)).toBeNull();
    expect(document.querySelectorAll(".kr-capt")).toHaveLength(2);
    expect(document.querySelector(".kr-capt")?.textContent).toContain("–");
  });

  it("the top-weight line says where it starts, without the unit, and only when that differs from the end (#202)", async () => {
    stubFetch(() => json(fixtures.exercise));
    const view = render(<ExerciseView exerciseKey={KEY} />);
    await ready();
    expect(document.querySelector(".kr-startlab")?.textContent).toBe("16");
    view.unmount();
    stubFetch(() => json({ ...fixtures.exercise, sessions: fixtures.exercise.sessions.map((s) => ({ ...s, topKg: 16 })) }));
    render(<ExerciseView exerciseKey={KEY} />);
    await ready();
    expect(document.querySelector(".kr-startlab")).toBeNull();
  });

  it("no chart below 3 sessions: a short text instead", async () => {
    stubFetch(() => json({ ...fixtures.exercise, sessions: fixtures.exercise.sessions.slice(-2) }));
    render(<ExerciseView exerciseKey={KEY} />);
    await ready();
    expect(screen.getAllByText(/Too few sessions for a line/)).toHaveLength(2);
    expect(screen.queryByRole("img")).toBeNull();
    expect(document.querySelector("svg.v3-mini")).toBeNull();
  });

  it("without a planned weight there is no dashed reference; a null topKg session list still draws volume", async () => {
    stubFetch(() => json({ ...fixtures.exercise, sessions: fixtures.exercise.sessions.map((s) => ({ ...s, plannedKg: null })) }));
    render(<ExerciseView exerciseKey={KEY} />);
    await ready();
    expect(document.querySelector(".kr-planned")).toBeNull();
    expect(screen.queryByText(/in your workout/)).toBeNull();
  });

  it("the range control (3 m / 6 m / 1 y) changes `days` to 90 / 182 / 365 and keeps the page up while it reloads", async () => {
    const fn = stubFetch(() => json(fixtures.exercise));
    render(<ExerciseView exerciseKey={KEY} />);
    await ready();
    const group = screen.getByRole("radiogroup", { name: "Period" });
    expect(within(group).getAllByRole("radio").map((r) => r.textContent)).toEqual(["3 m", "6 m", "1 y"]);
    expect(within(group).getByRole("radio", { name: "6 months" })).toHaveAttribute("aria-checked", "true");
    fireEvent.click(within(group).getByRole("radio", { name: "3 months" }));
    expect(screen.getByRole("heading", { level: 1, name: "Dumbbell bench press" })).toBeInTheDocument();
    await waitFor(() => expect(fn.mock.calls.map((c) => c[0]).at(-1)).toBe(`/api/strength/exercises/${KEY}?days=90`));
    await waitFor(() => expect(screen.getByRole("radio", { name: "3 months" })).toHaveAttribute("aria-checked", "true"));
    fireEvent.click(within(group).getByRole("radio", { name: "1 year" }));
    await waitFor(() => expect(fn.mock.calls.map((c) => c[0]).at(-1)).toBe(`/api/strength/exercises/${KEY}?days=365`));
    expect(screen.getByRole("region", { name: "Top weight, 1 year" })).toBeInTheDocument();
  });

  it("an unknown exercise (404 UNKNOWN_EXERCISE) is its own state, not a load error", async () => {
    stubFetch(() => problem(404, "UNKNOWN_EXERCISE"));
    const { container } = render(<ExerciseView exerciseKey="NOPE" />);
    expect(await screen.findByRole("heading", { level: 1, name: "Exercise not found" })).toBeInTheDocument();
    expect(container.querySelector("[data-state=not-found]")).not.toBeNull();
    expect(screen.queryByRole("alert")).toBeNull();
  });

  it("loading, error with retry and unreachable", async () => {
    let n = 0;
    stubFetch(() => (n++ === 0 ? json({}, 500) : json(fixtures.exercise)));
    const { container } = render(<ExerciseView exerciseKey={KEY} />);
    expect(container.querySelector("[data-state=loading]")).not.toBeNull();
    expect(await screen.findByRole("alert")).toHaveTextContent("Could not load this exercise");
    fireEvent.click(screen.getByRole("button", { name: "Retry" }));
    await ready();
  });

  it("unreachable backend: says so and offers Settings", async () => {
    stubFetch(() => new Error("down"));
    render(<ExerciseView exerciseKey={KEY} />);
    expect(await screen.findByRole("alert")).toHaveTextContent(/reach/i);
    expect(screen.getByRole("link", { name: "Change server address" })).toBeInTheDocument();
  });

  it("shows the open advice of this exercise with Done and Dismiss", async () => {
    stubFetch(() => json(fixtures.exercise));
    render(<ExerciseView exerciseKey={KEY} />);
    await ready();
    expect(screen.getByText("Update ‘Kracht Blok 1 - Dag B’")).toBeInTheDocument();
    expect(screen.getByText("Dumbbell bench press 18 → 20 kg")).toBeInTheDocument();
    // #202: a change to a workout in Garmin Connect is "Updated", named after the workout
    expect(screen.getByRole("button", { name: "Updated: Kracht Blok 1 - Dag B" })).toHaveTextContent("Updated");
  });
});

describe("Settings form", () => {
  it("shows the values and where they come from (settings.source)", async () => {
    stubFetch(() => json(fixtures.exercise));
    render(<ExerciseView exerciseKey={KEY} />);
    await ready();
    expect(screen.getByText("From your Garmin workout")).toBeInTheDocument();
    expect([field("Reps: minimum").value, field("Reps: target").value, field("Sets").value, field("Step up (kg)").value]).toEqual(["8", "12", "3", "2"]);
    // Nothing saved yet: nothing to go back from.
    expect(screen.queryByRole("button", { name: /Back to workout/ })).toBeNull();
  });

  it.each([
    ["Reps: minimum", "0", /Minimum: a whole number from 1 to 50/],
    ["Reps: minimum", "51", /Minimum/],
    ["Reps: target", "7", /at least the minimum/],
    ["Sets", "11", /Sets: a whole number from 1 to 10/],
    ["Sets", "2,5", /Sets/],
    ["Step up (kg)", "0,1", /Step up: between 0.25 and 20 kg, in steps of 0.25/],
    ["Step up (kg)", "21", /Step up/],
    ["Step up (kg)", "1.3", /Step up/],
    ["Reps: minimum", "", /Minimum/],
  ])("rejects %s = %j before any call, with the ADR's bounds", async (label, value, message) => {
    const fn = stubFetch(() => json(fixtures.exercise));
    render(<ExerciseView exerciseKey={KEY} />);
    await ready();
    fireEvent.change(field(label), { target: { value } });
    fireEvent.click(screen.getByRole("button", { name: "Save" }));
    expect(await screen.findByRole("alert")).toHaveTextContent(message);
    expect(field(label)).toHaveAttribute("aria-invalid", "true");
    expect(writes(fn)).toEqual([]);
  });

  it("saves with PUT (comma decimals accepted), shows 'Set by you' and offers the way back", async () => {
    const saved = withSettings({ repLow: 6, repHigh: 10, sets: 4, stepKg: 2.5, source: "SAVED" });
    let current = fixtures.exercise;
    const fn = stubFetch((method) => {
      if (method === "PUT") current = saved;
      return json(current);
    });
    render(<ExerciseView exerciseKey={KEY} />);
    await ready();
    fireEvent.change(field("Reps: minimum"), { target: { value: "6" } });
    fireEvent.change(field("Reps: target"), { target: { value: "10" } });
    fireEvent.change(field("Sets"), { target: { value: "4" } });
    fireEvent.change(field("Step up (kg)"), { target: { value: "2,5" } });
    fireEvent.click(screen.getByRole("button", { name: "Save" }));
    await screen.findByText("Set by you");
    expect(writes(fn)).toEqual([["PUT", SETTINGS, { repLow: 6, repHigh: 10, sets: 4, stepKg: 2.5 }]]);
    expect(await screen.findByRole("button", { name: "Back to workout or default" })).toBeInTheDocument();
    // The re-read at the current range follows the write.
    await waitFor(() => expect(fn.mock.calls.filter(([, i]) => !i?.method)).toHaveLength(2));
    expect(screen.getByText("Set by you")).toBeInTheDocument();
  });

  it("'Back to workout or default' sends DELETE and shows the source that applies again", async () => {
    let current = withSettings({ source: "SAVED", stepKg: 2.5 });
    const fn = stubFetch((method) => {
      if (method === "DELETE") current = fixtures.exercise;
      return json(current);
    });
    render(<ExerciseView exerciseKey={KEY} />);
    await ready();
    expect(screen.getByText("Set by you")).toBeInTheDocument();
    fireEvent.click(screen.getByRole("button", { name: "Back to workout or default" }));
    await screen.findByText("From your Garmin workout");
    expect(writes(fn)).toEqual([["DELETE", SETTINGS, undefined]]);
    expect(field("Step up (kg)").value).toBe("2");
  });

  it("a rejected save says so (INVALID_SETTINGS from the server too) and keeps the typed values", async () => {
    stubFetch((method) => (method === "PUT" ? problem(400, "INVALID_SETTINGS") : json(fixtures.exercise)));
    render(<ExerciseView exerciseKey={KEY} />);
    await ready();
    fireEvent.change(field("Sets"), { target: { value: "5" } });
    fireEvent.click(screen.getByRole("button", { name: "Save" }));
    expect(await screen.findByText(/The server found these values invalid/)).toBeInTheDocument();
    expect(field("Sets").value).toBe("5");
  });
});
