// #204: the workout type filter lives in the address (`?type=`): a reload and Back keep it, an unknown one reads as "all".
import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { WorkoutList } from "@/components/workouts/WorkoutList";
import { summary, workoutListPage1 } from "../fixtures/workouts";

vi.mock("next/navigation", () => ({ useSearchParams: () => new URLSearchParams(window.location.search) }));

const json = (body: unknown, status = 200) => new Response(JSON.stringify(body), { status });
const run = { ...workoutListPage1, workouts: [{ ...summary, id: 42, name: "Morning run", typeKey: "running" }], nextBefore: null };
let asked: string[];

beforeEach(() => {
  asked = [];
  window.history.replaceState(null, "", "/workouts");
  vi.stubGlobal("fetch", (path: string) => {
    if (path === "/api/strength") return Promise.resolve(json({ advice: [], exercises: [] }));
    if (path === "/api/functions") return Promise.resolve(json({}, 404));
    if (path === "/api/workouts/manual") return Promise.resolve(json({ workouts: [] }));
    asked.push(path);
    if (path.includes("type=running")) return Promise.resolve(json(run));
    if (path.includes("type=")) return Promise.resolve(json({ ...workoutListPage1, workouts: [], nextBefore: null }));
    return Promise.resolve(json(workoutListPage1));
  });
});

describe("WorkoutList: the type in the address", () => {
  it("writes a chosen type into the address, takes it out again for all, and reads it back on the next visit", async () => {
    const first = render(<WorkoutList />);
    await screen.findByRole("link", { name: /Basketball/ });
    await userEvent.click(screen.getByRole("button", { name: "Run" }));
    await screen.findByRole("link", { name: /Morning run/ });
    expect(window.location.search).toBe("?type=running");
    first.unmount();

    render(<WorkoutList />); // Back from a workout
    await screen.findByRole("link", { name: /Morning run/ });
    expect(screen.getByRole("button", { name: "Run", pressed: true })).toBeInTheDocument();
    expect(asked.at(-1)).toBe("/api/workouts?type=running");

    await userEvent.click(screen.getByRole("button", { name: "All" }));
    await screen.findByRole("link", { name: /Basketball/ });
    expect(window.location.search).toBe("");
  });

  it("reads a type nobody has as all, and takes it out of the address", async () => {
    window.history.replaceState(null, "", "/workouts?type=curling");
    render(<WorkoutList />);
    await screen.findByRole("link", { name: /Basketball/ });
    await waitFor(() => expect(window.location.search).toBe(""));
    expect(screen.getByRole("button", { name: "All", pressed: true })).toBeInTheDocument();
    expect(asked).toEqual(["/api/workouts?type=curling", "/api/workouts"]);
  });
});
