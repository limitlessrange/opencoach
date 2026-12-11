// Batch 5 / B10: ADR 0014 S16c, design D84. Trainingen rows gain the duration and, for run/walk types inside the bounds,
// the pace ("5:45 /km"; spoken "tempo 5:45 per kilometer"). Never a speed for a ride.
import { render, screen } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { WorkoutList } from "@/components/workouts/WorkoutList";
import type { WorkoutSummary } from "@/lib/api";
import { dictionaries, setActiveLang } from "@/lib/i18n";
import { PACE_MAX_SECONDS_PER_KM, PACE_MIN_METERS, PACE_TYPES, rowPace } from "@/lib/workouts";
import { summary, workoutListPage1 } from "../fixtures/workouts";

const n = (s: string) => s.replace(/ /g, " ");
const json = (body: unknown) => new Response(JSON.stringify(body), { status: 200 });
const w = (typeKey: string | null, distanceMeters: number | null, durationSeconds: number | null) => ({ typeKey, distanceMeters, durationSeconds });

function serve(...workouts: Partial<WorkoutSummary>[]) {
  const page = { ...workoutListPage1, workouts: workouts.map((x, i) => ({ ...summary, id: 100 + i, ...x })), nextBefore: null };
  vi.stubGlobal("fetch", (path: string) => Promise.resolve(path === "/api/strength" ? json({ advice: [], exercises: [] }) : path === "/api/workouts/manual" ? json({ workouts: [] }) : json(page)));
}

describe("rowPace (D84)", () => {
  it("is minutes:seconds per km for a run", () => {
    expect(rowPace(w("running", 7500, 43 * 60 + 5))).toBe("5:45"); // 2585 s / 7.5 km = 344.7 s
    expect(rowPace(w("running", 10000, 3000))).toBe("5:00");
  });

  it("shows for exactly the run and walk family, never for a ride or strength", () => {
    for (const t of ["running", "treadmill_running", "trail_running", "walking", "hiking"]) expect(rowPace(w(t, 5000, 1800)), t).toBe("6:00");
    for (const t of ["cycling", "indoor_cycling", "swimming", "strength_training", "yoga", null]) expect(rowPace(w(t, 5000, 1800)), String(t)).toBeNull();
    expect([...PACE_TYPES].sort()).toEqual(["hiking", "running", "trail_running", "treadmill_running", "walking"]);
  });

  it("needs at least 100 m", () => {
    expect(PACE_MIN_METERS).toBe(100);
    expect(rowPace(w("walking", 99, 60))).toBeNull();
    expect(rowPace(w("walking", 100, 60))).toBe("10:00");
    expect(rowPace(w("walking", 0, 60))).toBeNull();
    expect(rowPace(w("walking", null, 60))).toBeNull();
  });

  it("stops at 30:00 per km", () => {
    expect(PACE_MAX_SECONDS_PER_KM).toBe(1800);
    expect(rowPace(w("hiking", 1000, 1800))).toBe("30:00");
    expect(rowPace(w("hiking", 1000, 1801))).toBeNull();
    expect(rowPace(w("hiking", 1000, 3600))).toBeNull();
  });

  it("needs a duration", () => {
    expect(rowPace(w("running", 5000, null))).toBeNull();
    expect(rowPace(w("running", 5000, 0))).toBeNull();
  });
});

describe("Trainingen rows (D84)", () => {
  it("a run row shows duration, distance and pace; spoken as tempo per kilometer (NL)", async () => {
    setActiveLang("nl");
    serve({ name: "Ochtendrun", typeKey: "running", durationSeconds: 43 * 60 + 5, distanceMeters: 7500, startTimeLocal: "2026-11-21T07:30:00" });
    render(<WorkoutList />);
    const row = await screen.findByRole("link", { name: /Ochtendrun/ });
    expect(n(row.querySelector(".ui-sub")?.textContent ?? "")).toBe("za 21 nov · 0:43"); // no start time on the row (the app's rowMeta); the detail page has it
    expect(n(row.querySelector(".wl-pace [aria-hidden]")?.textContent ?? "")).toBe("5:45 /km");
    expect(row.querySelector(".wl-pace .ui-sr")).toHaveTextContent("tempo 5:45 per kilometer");
    expect(row).toHaveTextContent("7,5 km");
  });

  it("English: pace per kilometre", async () => {
    setActiveLang("en");
    serve({ name: "Morning run", typeKey: "running", durationSeconds: 2585, distanceMeters: 7500 });
    render(<WorkoutList />);
    const row = await screen.findByRole("link", { name: /Morning run/ });
    expect(row.querySelector(".wl-pace .ui-sr")).toHaveTextContent("pace 5:45 per kilometre");
  });

  it("a ride has duration and distance but no pace; a walk under 100 m has none either", async () => {
    setActiveLang("nl");
    serve({ name: "Fietsrit", typeKey: "cycling", durationSeconds: 3600, distanceMeters: 25000 }, { name: "Rondje", typeKey: "walking", durationSeconds: 120, distanceMeters: 60 });
    render(<WorkoutList />);
    const ride = await screen.findByRole("link", { name: /Fietsrit/ });
    expect(ride).toHaveTextContent("1:00");
    expect(ride).toHaveTextContent("25,0 km");
    expect(ride.querySelector(".wl-pace")).toBeNull();
    expect(screen.getByRole("link", { name: /Rondje/ }).querySelector(".wl-pace")).toBeNull();
  });

  it("without a duration the when line is as before", async () => {
    setActiveLang("nl");
    serve({ name: "Zonder duur", typeKey: "running", durationSeconds: null, distanceMeters: 5000, startTimeLocal: "2026-11-21T07:30:00" });
    render(<WorkoutList />);
    const row = await screen.findByRole("link", { name: /Zonder duur/ });
    expect(n(row.querySelector(".ui-sub")?.textContent ?? "")).toBe("za 21 nov");
    expect(row.querySelector(".wl-pace")).toBeNull();
  });

  it("keeps the dot with the part before it and the unit with its number (no-break spaces)", async () => {
    setActiveLang("nl");
    serve({ name: "Run", typeKey: "running", durationSeconds: 2585, distanceMeters: 7500, startTimeLocal: "2026-11-21T07:30:00" });
    render(<WorkoutList />);
    const row = await screen.findByRole("link", { name: /Run/ });
    expect(row.querySelector(".ui-sub")?.textContent).toBe("za 21 nov · 0:43");
    expect(row.querySelector(".wl-pace [aria-hidden]")?.textContent).toBe("5:45 /km");
  });

  it("copy: the new words verbatim", () => {
    const nl = dictionaries.nl.workouts.list;
    const en = dictionaries.en.workouts.list;
    expect(n(nl.pace("5:45"))).toBe("5:45 /km");
    expect(nl.paceSpoken("5:45")).toBe("tempo 5:45 per kilometer");
    expect(n(en.pace("5:45"))).toBe("5:45 /km");
    expect(en.paceSpoken("5:45")).toBe("pace 5:45 per kilometre");
  });
});
