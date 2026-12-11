// ADR 0034 section 1.2: with six tabs (Energie, Eten and Week on) Week leaves the phone's tab bar, so Vandaag's Gepland row is
// always there and always opens Week. Below six tabs it keeps its old behaviour.
import { render, screen, waitFor } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { TodayView } from "@/components/status/TodayView";
import { dictionaries } from "@/lib/i18n";
import { day } from "../food/fixtures";
import * as s from "../fixtures/status";
import { json, serve, weekResponse, weight, workout } from "../week/fixtures";
import { functionsAllOn, loadFunctions } from "../functions/fixtures";
import type { FunctionsView } from "@/lib/api";

vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), push: vi.fn() }),
  usePathname: () => "/",
  useSearchParams: () => new URLSearchParams(),
}));

const planned = () => dictionaries.en.week.words["today.planned"];
const geplandLink = () => document.querySelector(".v5-plan .v3-fit-link")?.getAttribute("href");

const open = async (functions: FunctionsView, today = weekResponse({ acceptedToday: [workout({ id: 82, start: "19:30", workoutId: 9 })] })) => {
  serve({
    "GET /api/status": json(s.morning),
    "GET /api/home": json(s.homeFor(s.morning)),
    "GET /api/week": json(today),
    "GET /api/food": json(day()),
    "GET /api/weight": json(weight({ latestKg: 84.2 })),
    "GET /api/functions": json(functions),
  });
  render(<TodayView />);
  await screen.findByRole("heading", { level: 1 });
  await loadFunctions();
};

beforeEach(() => localStorage.clear());

describe("the Gepland row as Week's door", () => {
  it("six tabs: the Gepland row opens Week, even when today's planned workout has its own page", async () => {
    await open(functionsAllOn({ energy: { on: true, why: null, consent: "CURRENT" }, onCountAll: 5 }));
    await waitFor(() => expect(Array.from(document.querySelectorAll(".v5-plan-sec h2")).map((d) => d.textContent)).toContain(planned()));
    const link = document.querySelector(".v5-plan a");
    expect(link?.getAttribute("href")).toBe("/week");
  });

  it("without Energie (five tabs) the row keeps pointing at the workout", async () => {
    await open(functionsAllOn());
    await waitFor(() => expect(Array.from(document.querySelectorAll(".v5-plan-sec h2")).map((d) => d.textContent)).toContain(planned()));
    const link = document.querySelector(".v5-plan a");
    expect(link?.getAttribute("href")).not.toBe("/week");
    expect(geplandLink()).toBeTruthy();
  });
});
