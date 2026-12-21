// ADR 0022 F22 / D76 (B5): the fuel block of a long session in the Week workout row.
import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { WeekView } from "@/components/week/WeekView";
import type { PlannedWorkout, WorkoutFuel } from "@/lib/api";
import { setActiveLang } from "@/lib/i18n";
import { day, integrations, json, plain, profile, serve, TODAY, weekResponse, weight, workout } from "./fixtures";

vi.mock("next/navigation", () => ({ useRouter: () => ({ replace: vi.fn(), push: vi.fn() }), usePathname: () => "/week", useSearchParams: () => new URLSearchParams() }));
vi.mock("@/components/chat/CoachChat", () => ({ CoachChat: () => <div data-testid="dock-chat" /> }));

beforeEach(() => {
  setActiveLang("nl");
  vi.useFakeTimers({ toFake: ["Date"], now: new Date(`${TODAY}T10:00:00`) });
});
afterEach(() => {
  vi.useRealTimers();
  vi.unstubAllGlobals();
});

const fuel = (over: Partial<WorkoutFuel> = {}): WorkoutFuel => ({ beforeCarbsG: 70, duringMinGPerHour: 60, duringMaxGPerHour: 90, afterCarbsG: 70, afterProteinG: 20, ...over });
const ride = (over: Partial<PlannedWorkout> = {}): PlannedWorkout => workout({ id: 91, kind: "CYCLING", title: "Lange rit", start: "14:00", minutes: 210, fixed: true, why: "Je vaste rit.", fuel: fuel(), ...over });

/** One ride on `date` (Monday is the past day of the fixture week, Wednesday a future one). */
const open = async (date: string, item: PlannedWorkout) => {
  const days = weekResponse().days.map((d) => (d.date === date ? day(d.date, { workouts: [item] }) : d));
  serve({
    "GET /api/week": json(weekResponse({ days })),
    "GET /api/week?week=2026-W50": json(weekResponse({ week: "2026-W50", from: "2026-12-07", to: "2026-12-13", days: [] })),
    "GET /api/integrations": json(integrations()),
    "GET /api/coach/profile": json(profile()),
    "GET /api/weight": json(weight()),
  });
  const { container } = render(<WeekView />);
  await screen.findByRole("heading", { level: 1 });
  const row = container.querySelector(`[data-workout='${item.id}']`) as HTMLElement | null;
  return { container, row };
};

describe("Week: the fuel block (D76)", () => {
  it("a long ride today: title, before, during with the gut line at 90 g, after, then one foot paragraph with the note and the doctor line", async () => {
    const { row } = await open(TODAY, ride());
    const block = within(row as HTMLElement).getByTestId("fuel");
    expect(Array.from(block.children).map((c) => plain(c.textContent))).toEqual([
      "Eten rond deze training",
      "Ervoor: een maaltijd met ongeveer 70 g koolhydraten, 2 tot 3 uur voor de start.",
      "Tijdens: 60 tot 90 g koolhydraten per uur, te beginnen in het eerste half uur.",
      "Meer dan 60 g per uur alleen als je maag dat gewend is.",
      "Erna: binnen 2 uur een maaltijd met ongeveer 70 g koolhydraten en 20 g eiwit.",
      "Een richtlijn voor sporters, geen voorschrift. Heb je diabetes of gebruik je medicijnen voor je bloedsuiker? Bespreek deze hoeveelheden dan eerst met je arts of diabetesverpleegkundige.",
    ]);
    // after the adjusted line, i.e. inside the expanded block of today's item
    expect(block.closest(".wk-more")).not.toBeNull();
  });

  it("the gut line is left out below 90 g per hour", async () => {
    const { row } = await open(TODAY, ride({ fuel: fuel({ duringMaxGPerHour: 60, duringMinGPerHour: 30 }) }));
    const block = within(row as HTMLElement).getByTestId("fuel");
    expect(plain(block.textContent)).toContain("30 tot 60 g koolhydraten per uur");
    expect(plain(block.textContent)).not.toContain("Meer dan 60 g per uur");
  });

  it("the fuel block follows the adjusted line", async () => {
    const { row } = await open(TODAY, ride({ adjustedBy: ["G1"] }));
    const more = (row as HTMLElement).querySelector(".wk-more") as HTMLElement;
    const kids = Array.from(more.children);
    expect(kids.findIndex((c) => c.classList.contains("wk-fuel"))).toBeGreaterThan(kids.findIndex((c) => c.classList.contains("wk-adjusted")));
  });

  it("a workout without fuel (null or an older server) has no block", async () => {
    const { row } = await open(TODAY, ride({ fuel: null }));
    expect(within(row as HTMLElement).queryByTestId("fuel")).toBeNull();
    const noField = ride({ id: 92 });
    delete (noField as { fuel?: unknown }).fuel;
    const old = await open(TODAY, noField);
    expect(old.container.querySelector("[data-testid=fuel]")).toBeNull();
  });

  it("a SKIPPED item has no fuel block", async () => {
    const { row } = await open(TODAY, ride({ status: "SKIPPED" }));
    expect(row).not.toBeNull();
    expect(row?.querySelector("[data-testid=fuel]")).toBeNull();
  });

  it("a past day has no fuel block even when the server sent one", async () => {
    const { container } = await open("2026-11-30", ride({ status: "DONE", activityId: 5 }));
    await userEvent.click(screen.getByRole("button", { name: /Eerder deze week|ma 30|Ma 30/i }));
    const row = container.querySelector("[data-workout='91']") as HTMLElement;
    await userEvent.click(within(row).getByRole("button", { name: /14:00/ }));
    expect(row.querySelector("[data-testid=fuel]")).toBeNull();
  });

  it("a future day shows the block after expanding the row", async () => {
    const { row } = await open("2026-12-03", ride());
    expect(within(row as HTMLElement).queryByTestId("fuel")).toBeNull();
    await userEvent.click(within(row as HTMLElement).getByRole("button", { name: /14:00/ }));
    expect(within(row as HTMLElement).getByTestId("fuel")).toBeInTheDocument();
  });
});
