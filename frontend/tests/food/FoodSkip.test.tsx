// ADR 0022 F35 (web): "Niet gegeten" / "Terugzetten" on a planned or fixed meal of the day page.
import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { FoodAddView } from "@/components/food/FoodAddView";
import { FoodView } from "@/components/food/FoodView";
import { setActiveLang } from "@/lib/i18n";
import { day, json, planned, problem, serve, type Routes } from "./fixtures";

const nav = vi.hoisted(() => ({ push: vi.fn(), params: new URLSearchParams() }));
vi.mock("next/navigation", () => ({
  useRouter: () => ({ push: nav.push, replace: nav.push }),
  usePathname: () => "/food",
  useSearchParams: () => nav.params,
}));

beforeEach(() => {
  setActiveLang("nl");
  nav.params = new URLSearchParams();
  vi.useFakeTimers({ toFake: ["Date"], now: new Date("2026-12-01T12:00:00") });
});
afterEach(() => {
  vi.useRealTimers();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

const NO_CONTENT = () => new Response(null, { status: 204 });
const ready = () => screen.findByRole("heading", { level: 1 });
const skipBody = (fetch: ReturnType<typeof serve>) => JSON.parse(String((fetch.mock.calls.find((c) => (c[1] as RequestInit | undefined)?.method === "PUT")?.[1] as RequestInit).body));
/** The day reads `before` until the skip PUT has been answered, then `after`. */
const flipping = (fetchRef: { current: ReturnType<typeof serve> | null }, before: ReturnType<typeof day>, after: ReturnType<typeof day>): Routes => ({
  "GET /api/food": () => json(fetchRef.current?.calls().some((c) => c.startsWith("PUT /api/food/days/")) ? after : before),
});
const SKIP = "PUT /api/food/days/2026-12-01/skips";

describe("Eten: Niet gegeten (ADR 0022 F35)", () => {
  it("Niet gegeten sends the skip PUT and the day re-reads; focus goes to Terugzetten", async () => {
    const ref = { current: null as ReturnType<typeof serve> | null };
    ref.current = serve({ ...flipping(ref, day({ plannedMeals: [planned()] }), day({ plannedMeals: [planned({ skipped: true })] })), [SKIP]: NO_CONTENT });
    render(<FoodView />);
    await ready();
    await userEvent.click(screen.getByRole("button", { name: "Niet gegeten: Linzensoep" }));
    expect(await screen.findByRole("button", { name: "Terugzetten: Linzensoep" })).toBeInTheDocument();
    expect(skipBody(ref.current)).toEqual({ plannedMealId: 40, skipped: true });
    expect(ref.current.calls().filter((c) => c === "GET /api/food").length).toBeGreaterThanOrEqual(2);
    await waitFor(() => expect(screen.getByRole("button", { name: "Terugzetten: Linzensoep" })).toHaveFocus());
  });

  it("a skipped meal shows Niet gegeten with Terugzetten and no Gegeten, no kcal", async () => {
    serve({ "GET /api/food": json(day({ plannedMeals: [planned({ skipped: true })] })) });
    render(<FoodView />);
    await ready();
    const row = screen.getByRole("button", { name: "Terugzetten: Linzensoep" }).closest("li") as HTMLElement;
    expect(row).toHaveTextContent("Niet gegeten");
    expect(row).toHaveTextContent("Linzensoep");
    expect(row).not.toHaveTextContent("Gepland");
    expect(row).not.toHaveTextContent("kcal");
    expect(screen.queryByRole("button", { name: /^Gegeten/ })).toBeNull();
    expect(screen.queryByRole("button", { name: /^Niet gegeten:/ })).toBeNull();
  });

  it("Terugzetten sends skipped false, the row is planned again and focus goes to Gegeten", async () => {
    const ref = { current: null as ReturnType<typeof serve> | null };
    ref.current = serve({ ...flipping(ref, day({ plannedMeals: [planned({ skipped: true })] }), day({ plannedMeals: [planned({ skipped: false })] })), [SKIP]: NO_CONTENT });
    render(<FoodView />);
    await ready();
    await userEvent.click(screen.getByRole("button", { name: "Terugzetten: Linzensoep" }));
    await waitFor(() => expect(screen.getByRole("button", { name: "Gegeten: Linzensoep" })).toHaveFocus());
    expect(skipBody(ref.current)).toEqual({ plannedMealId: 40, skipped: false });
  });

  it("a fixed meal is skipped by its fixedMealId", async () => {
    const fixed = planned({ slot: "BREAKFAST", plannedMealId: null, fixedMealId: "fm-1", recipeName: "Havermout" });
    const fetch = serve({ "GET /api/food": json(day({ plannedMeals: [fixed] })), [SKIP]: NO_CONTENT });
    render(<FoodView />);
    await ready();
    await userEvent.click(screen.getByRole("button", { name: "Niet gegeten: Havermout" }));
    await waitFor(() => expect(skipBody(fetch)).toEqual({ fixedMealId: "fm-1", skipped: true }));
  });

  it("a plan meal without any id sends no PUT and shows the failure line", async () => {
    const fetch = serve({ "GET /api/food": json(day({ plannedMeals: [planned({ plannedMealId: null, fixedMealId: null })] })), [SKIP]: NO_CONTENT });
    render(<FoodView />);
    await ready();
    await userEvent.click(screen.getByRole("button", { name: "Niet gegeten: Linzensoep" }));
    expect(await screen.findByRole("status")).toHaveTextContent("Niet opgeslagen");
    expect(fetch.mock.calls.some((c) => (c[1] as RequestInit | undefined)?.method === "PUT")).toBe(false);
  });

  it("a failed skip keeps the row and says so; focus stays on the link; Opnieuw repeats the same PUT", async () => {
    let fail = true;
    const fetch = serve({ "GET /api/food": json(day({ plannedMeals: [planned()] })), [SKIP]: () => (fail ? problem(500, "X") : NO_CONTENT()) });
    render(<FoodView />);
    await ready();
    const link = screen.getByRole("button", { name: "Niet gegeten: Linzensoep" });
    await userEvent.click(link);
    const line = await screen.findByRole("status");
    expect(line).toHaveTextContent("Niet opgeslagen");
    expect(screen.getByRole("button", { name: "Gegeten: Linzensoep" })).toBeInTheDocument();
    expect(link).toHaveFocus();
    fail = false;
    await userEvent.click(screen.getByRole("button", { name: "Opnieuw" }));
    await waitFor(() => expect(fetch.calls().filter((c) => c === SKIP)).toHaveLength(2));
    expect(skipBody(fetch)).toEqual({ plannedMealId: 40, skipped: true });
  });

  it("a failed Terugzetten keeps the skipped line and says so", async () => {
    serve({ "GET /api/food": json(day({ plannedMeals: [planned({ skipped: true })] })), [SKIP]: problem(500, "X") });
    render(<FoodView />);
    await ready();
    await userEvent.click(screen.getByRole("button", { name: "Terugzetten: Linzensoep" }));
    expect(await screen.findByRole("status")).toHaveTextContent("Niet opgeslagen");
    expect(screen.getByRole("button", { name: "Terugzetten: Linzensoep" })).toBeInTheDocument();
  });

  it("404 MEAL_NOT_FOUND re-reads the day with no failure line; focus goes to the slot heading", async () => {
    const fetch = serve({ "GET /api/food": json(day({ plannedMeals: [planned()] })), [SKIP]: problem(404, "MEAL_NOT_FOUND") });
    render(<FoodView />);
    await ready();
    await userEvent.click(screen.getByRole("button", { name: "Niet gegeten: Linzensoep" }));
    await waitFor(() => expect(document.getElementById("fd-slot-DINNER")).toHaveFocus());
    expect(fetch.calls().filter((c) => c === "GET /api/food").length).toBeGreaterThanOrEqual(2);
    expect(screen.queryByRole("status")).toBeNull();
    expect(screen.queryByRole("alert")).toBeNull();
  });

  it("the row is busy while the PUT runs: a second tap sends nothing", async () => {
    let release: () => void = () => undefined;
    const gate = new Promise<void>((r) => (release = r));
    const fetch = serve({ "GET /api/food": json(day({ plannedMeals: [planned()] })), [SKIP]: NO_CONTENT });
    // the answer to the PUT waits for `release`
    vi.stubGlobal("fetch", async (input: string, init?: RequestInit) => {
      if (init?.method === "PUT") await gate;
      return fetch(input, init);
    });
    render(<FoodView />);
    await ready();
    const link = screen.getByRole("button", { name: "Niet gegeten: Linzensoep" });
    await userEvent.click(link);
    await userEvent.click(link);
    expect(screen.getByRole("button", { name: "Gegeten: Linzensoep" })).toBeDisabled();
    release();
    await waitFor(() => expect(fetch.calls().filter((c) => c === SKIP)).toHaveLength(1));
    await new Promise((r) => setTimeout(r, 30));
    expect(fetch.calls().filter((c) => c === SKIP)).toHaveLength(1);
  });

  it("the add flow's Gepland still lists a skipped meal, without a skip link", async () => {
    serve({ "GET /api/food": json(day({ plannedMeals: [planned({ skipped: true })] })) });
    render(<FoodAddView />);
    expect(await screen.findByRole("button", { name: "Gegeten: Linzensoep" })).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /^Niet gegeten:/ })).toBeNull();
    expect(screen.queryByRole("button", { name: /^Terugzetten:/ })).toBeNull();
  });

  it("an unskipped meal in the add flow's pane has no Niet gegeten link", async () => {
    serve({ "GET /api/food": json(day({ plannedMeals: [planned()] })) });
    render(<FoodAddView />);
    expect(await screen.findByRole("button", { name: "Gegeten: Linzensoep" })).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /^Niet gegeten:/ })).toBeNull();
  });
});
