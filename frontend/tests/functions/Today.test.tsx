// ADR 0033 section 3.3 (D93): Vandaag with parts off. Weekplan off: no Gepland row, no draft door, no proposals, the verdict
// speaks as without a plan. Eten off: no Eten readout. Gewicht off: no Gewicht readout and no door to it. One readout left is
// the one row. The reads themselves do not change (the REST API of an off function keeps answering).
import { render, screen, waitFor } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { TodayView } from "@/components/status/TodayView";
import { dictionaries } from "@/lib/i18n";
import { day } from "../food/fixtures";
import * as s from "../fixtures/status";
import { json, nextWeek, serve, weekResponse, weight, workout, type Routes } from "../week/fixtures";
import { functionsAllOn, loadFunctions, withOff } from "./fixtures";
import type { FunctionsView } from "@/lib/api";

vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), push: vi.fn() }),
  usePathname: () => "/",
  useSearchParams: () => new URLSearchParams(),
}));

const W = () => dictionaries.en.week.words;
const planned = () => W()["today.planned"];
const eten = () => dictionaries.en.food.words["food.title"];
const gewicht = () => W()["weight.title"];

const routes = (functions: FunctionsView, extra: Routes = {}): Routes => ({
  "GET /api/status": json(s.morning),
  "GET /api/home": json(s.homeFor(s.morning)),
  "GET /api/week": json(weekResponse({ acceptedToday: [workout({ id: 82, start: "19:30" })] })),
  "GET /api/week?week=2026-W50": json(nextWeek({ view: "DRAFT", draft: { status: "DRAFT" } as never })),
  "GET /api/food": json(day()),
  "GET /api/weight": json(weight({ latestKg: 84.2 })),
  "GET /api/functions": json(functions),
  ...extra,
});

const open = async (functions: FunctionsView) => {
  const fetch = serve(routes(functions));
  render(<TodayView />);
  await screen.findByRole("heading", { level: 1 });
  await loadFunctions();
  return fetch;
};
const terms = () => Array.from(document.querySelectorAll(".v3-fits dt, .v5-plan-sec h2")).map((d) => d.textContent);
const doors = () => Array.from(document.querySelectorAll("a")).map((a) => a.getAttribute("href"));

beforeEach(() => localStorage.clear());

describe("Vandaag with everything on", () => {
  it("has the Gepland row, the draft door, the Eten and the Gewicht readouts (the baseline of the tests below)", async () => {
    await open(functionsAllOn());
    await waitFor(() => expect(terms()).toEqual(expect.arrayContaining([planned(), eten(), gewicht()])));
    expect(doors()).toContain("/week?week=2026-W50"); // the draft door
    expect(doors()).toContain("/gewicht");
    expect(doors()).toContain("/food");
  });
});

describe("Vandaag with a function off", () => {
  it("Weekplan off: no Gepland row, no draft door; the Eten and Gewicht readouts stay", async () => {
    await open(withOff("week"));
    await waitFor(() => expect(terms()).toEqual(expect.arrayContaining([eten(), gewicht()])));
    expect(terms()).not.toContain(planned());
    expect(doors()).not.toContain("/week?week=2026-W50");
    expect(doors()).not.toContain("/week");
  });

  it("Eten off: no Eten readout and no door to /food", async () => {
    await open(withOff("food"));
    await waitFor(() => expect(terms()).toEqual(expect.arrayContaining([planned(), gewicht()])));
    expect(terms()).not.toContain(eten());
    expect(doors()).not.toContain("/food");
  });

  it("Gewicht off: no Gewicht readout and no door to /gewicht", async () => {
    await open(withOff("weight"));
    await waitFor(() => expect(terms()).toEqual(expect.arrayContaining([planned(), eten()])));
    expect(terms()).not.toContain(gewicht());
    expect(doors()).not.toContain("/gewicht");
  });

  it("Eten and Weekplan off: the Gewicht readout is the one readout left", async () => {
    await open(withOff("week", "food"));
    await waitFor(() => expect(terms()).toContain(gewicht()));
    // the readouts are drawn twice (wide: beside the verdict, phone: after it; CSS shows one), so compare the distinct rows
    expect([...new Set(terms().filter((t) => [planned(), eten(), gewicht()].includes(t)))]).toEqual([gewicht()]);
  });

  it("everything off: none of the three, no gap rows", async () => {
    await open(withOff("week", "food", "weight"));
    await waitFor(() => expect(screen.getByRole("heading", { level: 1 })).toBeInTheDocument());
    expect(terms().filter((t) => [planned(), eten(), gewicht()].includes(t))).toEqual([]);
    expect(doors().filter((h) => h === "/week" || h === "/food" || h === "/gewicht")).toEqual([]);
  });

  it("does not change a data call: the week, food and weight are still read", async () => {
    const fetch = await open(withOff("week", "food", "weight"));
    const calls = fetch.calls();
    expect(calls).toEqual(expect.arrayContaining(["GET /api/week", "GET /api/food", "GET /api/weight"]));
  });

  it("a non-200 of /api/functions hides nothing", async () => {
    const fetch = serve(routes(functionsAllOn(), { "GET /api/functions": json({ code: "X" }, 500) }));
    render(<TodayView />);
    await screen.findByRole("heading", { level: 1 });
    await loadFunctions();
    expect(fetch.calls()).toContain("GET /api/functions");
    await waitFor(() => expect(terms()).toEqual(expect.arrayContaining([planned(), eten(), gewicht()])));
  });
});
