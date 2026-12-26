import { render, screen, within, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it, vi } from "vitest";
import { WorkoutDetailView } from "@/components/workouts/WorkoutDetailView";
import type { WorkoutDetail } from "@/lib/api";
import { route } from "../fixtures/home";
import { workoutDetail, workoutDetailSparse } from "../fixtures/workouts";
import { drawn } from "../drawnRange";

// The loading state already has an h1: wait for the data (main[data-state="ready"]), not for any heading.
const ready = () => waitFor(() => expect(document.querySelector('main[data-state="ready"]')).not.toBeNull());

/** A metric row of the mornings-after or effort lists, by its label. */
const rowOf = (name: string) =>
  [...document.querySelectorAll(".mrow-label")].find((l) => l.textContent === name)!.closest("li") as HTMLElement;
const json = (body: unknown, status = 200) => new Response(JSON.stringify(body), { status });
const stub = (...r: (Response | Error)[]) => {
  const fn = vi.fn();
  for (const x of r) {
    if (x instanceof Error) fn.mockRejectedValueOnce(x);
    else fn.mockResolvedValueOnce(x);
  }
  vi.stubGlobal("fetch", fn);
  return fn;
};

describe("WorkoutDetailView route", () => {
  it("draws the route in the summary, with the direction hint, when the workout has one", async () => {
    stub(json({ ...workoutDetail, workout: { ...workoutDetail.workout, hasRoute: true, distanceMeters: 8400 }, route }));
    render(<WorkoutDetailView id="1" />);
    expect(await screen.findByRole("img", { name: "Route, 8.4 km" })).toBeInTheDocument();
    const summary = screen.getByRole("region", { name: "Summary" });
    expect(within(summary).getByRole("img", { name: "Route, 8.4 km" })).toBeInTheDocument();
    expect(summary.querySelectorAll(".rl-arrow").length).toBeGreaterThan(0);
    expect(within(summary).getByText("Direction")).toBeInTheDocument();
    expect(within(summary).getByText("Your route is left out within 200 metres of where you started and finished.")).toBeInTheDocument(); // ADR 0046 section 2.4: route.cut
  });

  it("draws no route.cut caption when no route is drawn (null, or fewer than two points)", async () => {
    stub(json(workoutDetail));
    const first = render(<WorkoutDetailView id="1" />);
    await screen.findByRole("heading", { level: 1, name: "Basketball" });
    expect(screen.queryByText(/200 metres are left out/)).toBeNull();
    first.unmount();
    stub(json({ ...workoutDetail, route: { ...route, points: route.points.slice(0, 1) } }));
    render(<WorkoutDetailView id="1" />);
    await screen.findByRole("heading", { level: 1, name: "Basketball" });
    expect(document.querySelector(".rl")).toBeNull();
    expect(screen.queryByText(/200 metres are left out/)).toBeNull();
  });

  it("shows no route section, and no empty box, when route is null", async () => {
    stub(json(workoutDetail));
    render(<WorkoutDetailView id="1" />);
    await screen.findByRole("heading", { level: 1, name: "Basketball" });
    expect(document.querySelector(".rl")).toBeNull();
  });
});

describe("WorkoutDetailView", () => {
  it("shows loading, then the response first, in order", async () => {
    stub(json(workoutDetail));
    render(<WorkoutDetailView id="1234567890" />);
    expect(screen.getByRole("status")).toHaveTextContent("Reading the workout");
    expect(await screen.findByRole("heading", { level: 1, name: "Basketball" })).toBeInTheDocument();
    const h2 = screen.getAllByRole("heading", { level: 2 }).map((h) => h.textContent ?? "");
    expect(h2).toEqual(["The mornings after", "How hard it was", "Compared with your other basketball sessions"]);
    expect(screen.getByRole("link", { name: "Workouts" })).toHaveAttribute("href", "/workouts");
    expect(screen.getByTestId("morning-1-score")).toHaveTextContent("71");
    expect(rowOf("Sleep score")).toHaveTextContent("82");
    expect(screen.getByText(drawn("Balanced 52–71 ms, low below 45 ms"))).toBeInTheDocument();
  });

  it("uses the dashboard verdict rules: a resting HR above its margin is a strain sign", async () => {
    stub(json(workoutDetail));
    render(<WorkoutDetailView id="1" />);
    await ready();
    const rhr = rowOf("Resting heart rate");
    expect(rhr).toHaveTextContent("a strain sign");
  });

  it("shows the intro line and, when only morning 2 is NOT_YET, morning 2 as one line with its date and the overlap", async () => {
    stub(json(workoutDetail));
    render(<WorkoutDetailView id="1" />);
    expect(await screen.findByText("How your body responds in the two mornings after this session.")).toBeInTheDocument();
    expect(screen.getByText("appears after your watch syncs")).toBeInTheDocument();
    expect(screen.getAllByText("Two mornings after", { exact: false }).length).toBeGreaterThan(0);
    expect(screen.queryByText(/Your recovery appears here/)).not.toBeInTheDocument();
    const link = screen.getByRole("link", { name: "You also did Strength on Thu at 08:00" });
    expect(link).toHaveAttribute("href", "/workouts/1234567999");
  });

  it("shows zone floors, time in zones and em dashes for null recovery values", async () => {
    stub(json(workoutDetail));
    render(<WorkoutDetailView id="1" />);
    await ready();
    expect(screen.getByRole("img", { name: /Heart rate over/ })).toBeInTheDocument();
    const z3 = document.querySelector('.zoneRow[data-zone="3"]') as HTMLElement;
    expect(z3).toHaveTextContent("Zone 3 from 137 bpm"); // the floor is announced, not drawn twice
    expect(z3).toHaveTextContent("30 min");
    const intensity = screen.getByRole("region", { name: "How hard it was" });
    expect(within(intensity).getByText("HR drop after 1 min").nextElementSibling).toHaveTextContent("—");
    expect(within(intensity).getByText("Recovery HR (Garmin)").nextElementSibling).toHaveTextContent("31 bpm");
    expect(within(intensity).getByText("Training effect label").nextElementSibling).toHaveTextContent("Tempo");
    expect(within(intensity).getByText("Body Battery change").nextElementSibling).toHaveTextContent("−18");
  });

  it("handles no HR series with a sentence, not a chart", async () => {
    const d: WorkoutDetail = { ...workoutDetail, heartRate: { points: [], sampleCount: 0, zones: null, timeInZoneSeconds: null } };
    stub(json(d));
    render(<WorkoutDetailView id="1" />);
    expect(await screen.findByText("No heart rate series was recorded for this workout.")).toBeInTheDocument();
    expect(screen.queryByRole("img", { name: /Heart rate over/ })).not.toBeInTheDocument();
    expect(screen.getByText(/No time in zones was recorded/)).toBeInTheDocument();
  });

  it("shows nulls as em dashes and invalid baselines as learning text", async () => {
    const m = workoutDetail.response.mornings[0];
    const d: WorkoutDetail = {
      ...workoutDetail,
      workout: { ...workoutDetail.workout, name: null, typeKey: null, averageHeartRate: null, calories: null, trainingEffectLabel: null },
      response: {
        ...workoutDetail.response,
        mornings: [
          { ...m, hrv: { ...m.hrv!, value: null }, hrvBand: { lowUpper: null, balancedLow: null, balancedUpper: null },
            sleepScore: { ...m.sleepScore!, baseline7d: { mean: null, sampleDays: 2, valid: false }, deltaVs7d: null } },
          workoutDetail.response.mornings[1],
        ],
      },
      comparison: { ...workoutDetail.comparison, typeKey: null, sessions: [{ ...workoutDetail.comparison.sessions[2] }], typical: {
        durationSeconds: null, averageHeartRate: null, maxHeartRate: null, aerobicTrainingEffect: null, anaerobicTrainingEffect: null, trainingLoad: null, nextMorningReadinessScore: null } },
    };
    stub(json(d));
    render(<WorkoutDetailView id="1" />);
    expect(await screen.findByRole("heading", { level: 1, name: "Other" })).toBeInTheDocument();
    expect(screen.getByText("Learning your normal: 2 of 4 days", { exact: false })).toBeInTheDocument();
    expect(screen.getByText("Garmin hasn't set your range yet.")).toBeInTheDocument();
    expect(screen.getByText("Calories").nextElementSibling).toHaveTextContent("—");
    expect(screen.getByText(/nothing to compare it with/)).toBeInTheDocument();
  });

  it("shows a 404 as its own state", async () => {
    stub(json({ code: "WORKOUT_NOT_FOUND" }, 404));
    render(<WorkoutDetailView id="999" />);
    expect(await screen.findByRole("heading", { level: 1, name: "Workout not found" })).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Retry" })).not.toBeInTheDocument();
  });

  it("treats a 404 without the WORKOUT_NOT_FOUND code as a generic error with Retry", async () => {
    stub(json({ message: "nope" }, 404));
    render(<WorkoutDetailView id="1" />);
    expect(await screen.findByRole("alert")).toHaveTextContent("Could not load the workout");
    expect(screen.getByRole("button", { name: "Retry" })).toBeInTheDocument();
    expect(screen.queryByRole("heading", { name: "Workout not found" })).not.toBeInTheDocument();
  });

  it("shows the unreachable card for a network error and retries", async () => {
    const fn = stub(new TypeError("down"), json(workoutDetail));
    render(<WorkoutDetailView id="1" />);
    expect(await screen.findByRole("alert")).toHaveTextContent("Can't reach the server");
    await userEvent.click(screen.getByRole("button", { name: "Retry" }));
    expect(await screen.findByRole("heading", { level: 1, name: "Basketball" })).toBeInTheDocument();
    expect(fn).toHaveBeenCalledTimes(2);
  });

  it("shows a 400 as an invalid id", async () => {
    stub(json({ code: "INVALID_PARAMETER" }, 400));
    render(<WorkoutDetailView id="abc" />);
    expect(await screen.findByRole("alert")).toHaveTextContent("isn't valid");
  });

  it("hides the typical-line caption when there is no typical value", async () => {
    const t = workoutDetail.comparison.typical!;
    const d: WorkoutDetail = { ...workoutDetail, comparison: { ...workoutDetail.comparison, typical: { ...t, averageHeartRate: null, aerobicTrainingEffect: null, nextMorningReadinessScore: null } } };
    stub(json(d));
    render(<WorkoutDetailView id="1" />);
    await ready();
    expect(screen.queryByText(/Dashed line: your typical value/)).not.toBeInTheDocument();
    expect(screen.getByText("Large dot: this session.")).toBeInTheDocument(); // inside the trend disclosure
  });

  it("marks the current session in the comparison and shows typical values", async () => {
    stub(json(workoutDetail));
    render(<WorkoutDetailView id="1" />);
    await ready();
    const row = document.querySelector('[data-row="avgHr"]') as HTMLElement;
    expect(row).toHaveTextContent("142 bpm");
    expect(row).toHaveTextContent("Typical 140.2 bpm");
    expect(row.querySelector('[data-current="true"]')).not.toBeNull();
    const table = screen.getByRole("table");
    expect(within(table).getAllByRole("row")[1]).toHaveTextContent("This one"); // this session first
    expect(within(table).getByText("Typical").closest("tr")).toHaveTextContent("140.2");
  });
});

describe("WorkoutDetailView nullable contract fields", () => {
  it("renders without crashing when comparison.typical is null, with no typical row", async () => {
    stub(json({ ...workoutDetail, comparison: { ...workoutDetail.comparison, typical: null } }));
    render(<WorkoutDetailView id="1" />);
    await ready();
    expect(document.querySelector(".trendTypical")).toBeNull();
    expect(screen.queryByText(/Dashed line: your typical/)).not.toBeInTheDocument();
  });

  it("shows one line and the starting point when both mornings are NOT_YET", async () => {
    stub(json(workoutDetailSparse));
    render(<WorkoutDetailView id="1" />);
    expect(await screen.findByText("Your recovery appears here after your watch syncs on Sat 21 Nov.")).toBeInTheDocument();
    expect(screen.getByText("Before the session: readiness 71, Moderate")).toBeInTheDocument();
    expect(screen.getByRole("heading", { level: 2, name: "The mornings after" })).toBeInTheDocument();
    expect(screen.getByRole("region", { name: "The mornings after" })).toBeInTheDocument();
    expect(document.body.textContent).not.toMatch(/tomorrow/i);
    expect(document.querySelectorAll(".morning")).toHaveLength(0);
    expect(screen.getByText(/nothing to compare it with/)).toBeInTheDocument();
  });

  it.each([
    ["null", null],
    ["insufficient data", { status: "INSUFFICIENT_DATA" as const, score: null, band: null }],
  ])("omits the starting point when before.readiness is %s", async (_n, readiness) => {
    stub(json({ ...workoutDetailSparse, response: { ...workoutDetailSparse.response, before: { date: "2026-11-20", readiness } } }));
    render(<WorkoutDetailView id="1" />);
    await screen.findByText("Your recovery appears here after your watch syncs on Sat 21 Nov.");
    expect(screen.queryByText(/Before the session/)).not.toBeInTheDocument();
  });

  it("titles both mornings with weekday and date when both are available", async () => {
    const ok2 = { ...workoutDetail.response.mornings[0], index: 2, date: "2026-11-20" };
    stub(json({ ...workoutDetail, response: { ...workoutDetail.response, mornings: [workoutDetail.response.mornings[0], ok2] } }));
    render(<WorkoutDetailView id="1" />);
    await screen.findByRole("heading", { level: 2, name: "The mornings after" });
    const rows = [...document.querySelectorAll(".wd-morning")].map((r) => r.textContent ?? "");
    expect(rows.some((t) => /Morning after\s*Thu 19 Nov/.test(t))).toBe(true);
    expect(rows.some((t) => /Two mornings after\s*Fri 20 Nov/.test(t))).toBe(true);
    expect(screen.getByText(/Two mornings after \(Fri 20 Nov\): recovery numbers/)).toBeInTheDocument();
    expect(screen.queryByText(/Sat 21 Nov/)).not.toBeInTheDocument();
  });
});
