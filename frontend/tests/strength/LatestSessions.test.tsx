import { render, screen, within } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { ExerciseView } from "@/components/strength/ExerciseView";
import { setActiveLang } from "@/lib/i18n";
import { fixtures, json, stubFetch } from "./helpers";

vi.mock("next/navigation", () => ({ usePathname: () => "/x", useRouter: () => ({ push: vi.fn(), replace: vi.fn() }) }));
const KEY = "BENCH_PRESS.DUMBBELL_BENCH_PRESS";
const items = () => within(screen.getByRole("region", { name: /Latest sessions|Laatste trainingen/ })).getAllByRole("listitem");

describe("Latest sessions on the exercise page", () => {
  it("lists the latest 5 newest first with weight x reps, the workout name and the reached mark (fixture)", async () => {
    stubFetch(() => json(fixtures.exercise));
    render(<ExerciseView exerciseKey={KEY} />);
    await screen.findByRole("heading", { level: 2, name: "Latest sessions" });
    const rows = items();
    expect(rows).toHaveLength(5);
    expect(rows[0]).toHaveTextContent("21 Nov · 18 kg × 12, 12, 12");
    expect(rows[0]).toHaveTextContent("Kracht Blok 1 - Dag B");
    expect(rows[0]).toHaveTextContent("target reached");
    expect(rows[1]).toHaveTextContent("14 Nov · 18 kg × 12, 12, 11");
    expect(rows[1]).not.toHaveTextContent("target reached");
    expect(rows[4]).toHaveTextContent("24 Oct");
  });

  it("is Dutch with the app's words, omits the workout line without one, and shows bodyweight without a dash", async () => {
    setActiveLang("nl");
    const s = fixtures.exercise.sessions.slice(-2).map((x) => ({ ...x, workoutName: null, e1rmKg: null }));
    stubFetch(() => json({ ...fixtures.exercise, sessions: [{ ...s[0], topKg: null }, s[1]] }));
    render(<ExerciseView exerciseKey={KEY} />);
    await screen.findByRole("heading", { level: 2, name: "Laatste trainingen" });
    const rows = items();
    expect(rows).toHaveLength(2);
    expect(rows[0]).toHaveTextContent(/21 nov · 18 kg × 12, 12, 12\s*doel gehaald/);
    expect(rows[0]).not.toHaveTextContent("Kracht Blok");
    expect(rows[1]).toHaveTextContent(/Eigen gewicht × /);
  });

  it("has no section without sessions", async () => {
    stubFetch(() => json({ ...fixtures.exercise, sessions: [] }));
    render(<ExerciseView exerciseKey={KEY} />);
    await screen.findByRole("heading", { level: 2, name: /Rep|Settings|Herhalingen/ });
    expect(screen.queryByRole("heading", { name: "Latest sessions" })).toBeNull();
  });
});
