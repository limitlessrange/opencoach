import { fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { StrengthView } from "@/components/strength/StrengthView";
import type { Strength } from "@/lib/api";
import { ApiError } from "@/lib/api";
import { fixtures, json, stubFetch, writes } from "./helpers";

vi.mock("next/navigation", () => ({ usePathname: () => "/workouts/strength", useRouter: () => ({ push: vi.fn(), replace: vi.fn() }) }));

const BENCH = "UPDATE_WORKOUT:BENCH_PRESS.DUMBBELL_BENCH_PRESS:24801123073";
const GOBLET = "ADD_WEIGHT:SQUAT.GOBLET_SQUAT:24781100000";
const without = (s: Strength, id: string): Strength => ({
  advice: s.advice.filter((a) => a.id !== id),
  exercises: s.exercises.map((e) => (id.includes(e.exerciseKey) ? { ...e, openAdvice: false } : e)),
});

const ready = () => screen.findByRole("heading", { level: 2, name: "Suggestions" });

describe("Strength overview (ADR 0015 fixture)", () => {
  it("renders the advice with the workout name, the exercise and both weights, and the exercises as rows ending in a link", async () => {
    stubFetch(() => json(fixtures.overview));
    render(<StrengthView />);
    await ready();
    expect(screen.getByRole("heading", { level: 1, name: "Strength" })).toBeInTheDocument();
    // The deck is the answer, not a description of the page: 2 exercises, 1 Garmin workout to edit.
    expect(document.querySelector(".ui-head-deck")).toHaveTextContent("2 exercises can go heavier. Edit 1 workout in Garmin Connect.");
    // Three lines per advice, as in the app: what to do, the change, why.
    expect(screen.getByText("Update ‘Kracht Blok 1 - Dag B’")).toBeInTheDocument();
    expect(screen.getByText("Dumbbell bench press 18 → 20 kg")).toBeInTheDocument();
    expect(screen.getByText(/3 × 12 reached · 21 Nov/)).toBeInTheDocument();
    expect(screen.getByText("Go heavier next time")).toBeInTheDocument();
    expect(screen.getByText("Goblet squat 16 → 18 kg")).toBeInTheDocument();
    const rows = within(screen.getByRole("list", { name: "Exercises" })).getAllByRole("link");
    // The bench press is pinned in the real ADR fixture (K16): it is under "Pinned" and not repeated here.
    expect(rows.map((r) => r.getAttribute("href"))).toEqual([
      "/workouts/strength/ROW.DUMBBELL_ROW",
      "/workouts/strength/SQUAT.GOBLET_SQUAT",
      "/workouts/strength/PLANK",
      "/workouts/strength/LUNGE.DUMBBELL_LUNGE",
    ]);
    const pinned = within(screen.getByRole("list", { name: "Pinned" })).getAllByRole("link");
    expect(pinned.map((r) => r.getAttribute("href"))).toEqual(["/workouts/strength/BENCH_PRESS.DUMBBELL_BENCH_PRESS"]);
    expect(pinned[0].querySelector(".kr-pin-recent")?.textContent?.replace(/ /g, " ")).toBe("16 kg × 12 · 16 kg × 12 · 16 kg × 12 · 16 kg × 12 · 18 kg × 12");
    // A null topKg is "Bodyweight", never 0; a null exerciseName falls back to the category.
    expect(rows[2]).toHaveTextContent("Plank");
    expect(rows[2]).toHaveTextContent("Bodyweight");
    expect(rows[2]).not.toHaveTextContent("0 kg");
    expect(rows[1]).toHaveTextContent("suggestion open");
    expect(rows[0]).not.toHaveTextContent("suggestion open");
    expect(rows[0]).toHaveTextContent("22 kg");
  });

  it("says LIFTED_HEAVIER in words: you already lifted more than planned", async () => {
    const s: Strength = { ...fixtures.overview, advice: [{ ...fixtures.overview.advice[0], reason: "LIFTED_HEAVIER", fromKg: 16, toKg: 18 }] };
    stubFetch(() => json(s));
    render(<StrengthView />);
    expect(await screen.findByText(/You lifted 18 kg; your workout says 16 kg/)).toBeInTheDocument();
  });

  it("a tap on Done removes the row at once and sends PUT .../done", async () => {
    let release: (r: Response) => void = () => undefined;
    const fn = stubFetch((method, path) => {
      if (method === "PUT") return undefined as never;
      return path === "/api/strength" ? json(fixtures.overview) : undefined;
    });
    // PUT stays pending until released: the row must already be gone.
    fn.mockImplementation((path: string, init?: RequestInit) =>
      init?.method === "PUT" ? new Promise<Response>((r) => (release = r)) : Promise.resolve(json(fixtures.overview)),
    );
    render(<StrengthView />);
    await ready();
    fireEvent.click(screen.getByRole("button", { name: "Updated: Kracht Blok 1 - Dag B" }));
    expect(screen.queryByText(/Update ‘Kracht Blok 1/)).toBeNull();
    expect(screen.getByText("Goblet squat 16 → 18 kg")).toBeInTheDocument();
    expect(writes(fn)).toEqual([["PUT", `/api/strength/advice/${encodeURIComponent(BENCH)}/done`, undefined]]);
    release(json(without(fixtures.overview, BENCH)));
    await waitFor(() => expect(within(screen.getByRole("list", { name: "Exercises" })).getAllByRole("link")[0]).not.toHaveTextContent("suggestion open"));
    expect(screen.queryByText(/Update ‘Kracht Blok 1/)).toBeNull();
  });

  it("Dismiss is a text button that sends PUT .../dismiss; the last advice gone shows the all-clear line", async () => {
    let state = fixtures.overview;
    const fn = stubFetch((method, path) => {
      if (method === "PUT") {
        const id = decodeURIComponent(path.split("/")[4]);
        state = without(state, id);
        return json(state);
      }
      return json(state);
    });
    render(<StrengthView />);
    await ready();
    fireEvent.click(screen.getByRole("button", { name: "Dismiss: dumbbell bench press" }));
    fireEvent.click(screen.getByRole("button", { name: "Dismiss: goblet squat" }));
    await screen.findByText(/No suggestion open/);
    // With exercises but nothing open, the deck says the weights are right (once both answers are in, #214).
    expect(await screen.findByText("Your weights match your latest sessions.")).toBeInTheDocument();
    expect(writes(fn).map((w) => w[1])).toEqual([
      `/api/strength/advice/${encodeURIComponent(BENCH)}/dismiss`,
      `/api/strength/advice/${encodeURIComponent(GOBLET)}/dismiss`,
    ]);
  });

  it("a failed save brings the row back with 'Not saved · Retry' and the retry sends it again", async () => {
    let fail = true;
    const fn = stubFetch((method) => {
      if (method === "PUT") return fail ? new ApiError("x", null) : json(without(fixtures.overview, BENCH));
      return json(fixtures.overview);
    });
    render(<StrengthView />);
    await ready();
    fireEvent.click(screen.getByRole("button", { name: "Updated: Kracht Blok 1 - Dag B" }));
    const row = (await screen.findByText(/Update ‘Kracht Blok 1/)).closest("li") as HTMLElement;
    expect(row).toHaveTextContent("Not saved · Retry");
    expect(screen.getByRole("status")).toHaveTextContent("Suggestion not saved");
    fail = false;
    fireEvent.click(within(row).getByRole("button", { name: "Retry" }));
    await waitFor(() => expect(screen.queryByText(/Update ‘Kracht Blok 1/)).toBeNull());
    expect(writes(fn)).toHaveLength(2);
    expect(screen.queryByText(/Not saved/)).toBeNull();
  });

  it("shows the empty state explaining that watch sessions appear here", async () => {
    stubFetch(() => json(fixtures.empty));
    const { container } = render(<StrengthView />);
    await screen.findByText(/Sets you record on your watch show up here/);
    expect(container.querySelector("[data-state=empty]")).not.toBeNull();
    expect(screen.queryByRole("button", { name: /Done|Updated/ })).toBeNull();
  });

  it("is loading first (words for assistive tech only), then ready", async () => {
    stubFetch(() => json(fixtures.overview));
    const { container } = render(<StrengthView />);
    expect(container.querySelector("[data-state=loading]")).not.toBeNull();
    expect(screen.getByRole("status")).toHaveTextContent("Loading strength");
    await ready();
    expect(container.querySelector("[data-state=ready]")).not.toBeNull();
  });

  it("an error answer says so with a retry that reads again", async () => {
    let n = 0;
    const fn = stubFetch(() => (n++ === 0 ? json({ code: "BOOM" }, 500) : json(fixtures.overview)));
    render(<StrengthView />);
    expect(await screen.findByRole("alert")).toHaveTextContent("Could not load your strength data");
    expect(screen.queryByRole("link", { name: /Change server/ })).toBeNull();
    fireEvent.click(screen.getByRole("button", { name: "Retry" }));
    await ready();
    expect(fn.mock.calls.filter(([path]) => path === "/api/strength")).toHaveLength(2);
  });

  it("an unreachable backend (no answer, or a 502 from the proxy) says it cannot reach it and offers Settings", async () => {
    stubFetch(() => new Error("down"));
    const { unmount } = render(<StrengthView />);
    expect(await screen.findByRole("alert")).toHaveTextContent(/reach/i);
    expect(screen.getByRole("link", { name: "Change server address" })).toHaveAttribute("href", "/settings");
    unmount();
    stubFetch(() => json({}, 502));
    render(<StrengthView />);
    expect(await screen.findByRole("alert")).toHaveTextContent(/reach/i);
  });
});
