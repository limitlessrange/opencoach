// ADR 0025 A15: one-day changes without a plan. Occurrence items (`occurrenceId`, `id` null) in a NONE week.
import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { TodayView } from "@/components/status/TodayView";
import { WeekView } from "@/components/week/WeekView";
import { setActiveLang } from "@/lib/i18n";
import * as f from "../fixtures/status";
import { day, DATES, integrations, json, nextWeek, plain, profile, serve, TODAY, weekResponse, weight, workout, type Routes } from "./fixtures";

const nav = vi.hoisted(() => ({ replace: vi.fn(), search: new URLSearchParams() }));
vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: nav.replace, push: vi.fn() }),
  usePathname: () => "/week",
  useSearchParams: () => nav.search,
}));
vi.mock("@/components/chat/CoachChat", () => ({ CoachChat: () => <div data-testid="dock-chat" /> }));

beforeEach(() => {
  setActiveLang("nl");
  nav.search = new URLSearchParams();
  vi.useFakeTimers({ toFake: ["Date"], now: new Date(`${TODAY}T10:00:00`) });
});
afterEach(() => {
  vi.useRealTimers();
  vi.unstubAllGlobals();
});

const fixed = (over = {}) => workout({ id: -29935890, occurrenceId: `fx:${TODAY}:19:30`, kind: "BASKETBALL", title: "Basketbal", intensity: "HARD", start: "19:30", minutes: 90, fixed: true, why: null, ...over });
const extra = (over = {}) => workout({ id: -1000000000007, occurrenceId: "ov:7", kind: "RUN", title: "Hardlopen", intensity: "EASY", start: "16:30", minutes: 30, why: null, ...over });

const noneWeek = (items: Record<string, ReturnType<typeof workout>[]>) =>
  weekResponse({
    view: "NONE",
    accepted: null,
    days: DATES.map((d) => day(d, { workouts: items[d] ?? [] })),
  });

const routes = (current: ReturnType<typeof weekResponse>, more: Routes = {}): Routes => ({
  "GET /api/week": json(current),
  "GET /api/week?week=2026-W50": json(nextWeek()),
  "GET /api/integrations": json(integrations()),
  "GET /api/coach/profile": json(profile()),
  "GET /api/weight": json(weight()),
  ...more,
});

describe("week view without a plan", () => {
  it("renders the days with their items, keeps the week.none lede and drops the empty line", async () => {
    // no calendar and no plan: before A15 this showed no day list at all
    serve(routes(noneWeek({ [TODAY]: [fixed()] }), { "GET /api/integrations": json(integrations({ calendar: { feeds: [] } })) }));
    const { container } = render(<WeekView />);
    await screen.findByRole("heading", { level: 1 });
    expect(container.querySelector(".wk-lede")?.textContent).toContain("Nog geen plan");
    expect(container.querySelector(".wk-tail")).toBeNull();
    await waitFor(() => expect(container.querySelectorAll(".wk-day").length).toBeGreaterThan(0));
    expect(Array.from(container.querySelectorAll(".wk-workout .wk-title")).map((t) => t.textContent)).toEqual(["Basketbal"]);
    expect(container.querySelector(".wk-restday")).toBeNull(); // no plan, no "Rust" claim
  });

  it("without any item the empty line stays", async () => {
    serve(routes(noneWeek({})));
    const { container } = render(<WeekView />);
    await screen.findByRole("heading", { level: 1 });
    expect(container.querySelector(".wk-tail")).not.toBeNull();
  });

  it("an occurrence status tap PATCHes /api/week/occurrences/{encoded id}", async () => {
    const id = `fx:${TODAY}:19:30`;
    const url = `/api/week/occurrences/${encodeURIComponent(id)}`;
    expect(url).toBe("/api/week/occurrences/fx%3A2026-12-01%3A19%3A30");
    const fetch = serve(routes(noneWeek({ [TODAY]: [fixed()] }), { [`PATCH ${url}`]: json(fixed({ status: "SKIPPED" })) }));
    render(<WeekView />);
    await screen.findByRole("heading", { level: 1 });
    await userEvent.click(screen.getByRole("radio", { name: "Overgeslagen" }));
    await waitFor(() => expect(fetch.calls()).toContain(`PATCH ${url}`));
    const patch = fetch.mock.calls.find((c) => (c[1] as RequestInit | undefined)?.method === "PATCH");
    expect(JSON.parse(String((patch?.[1] as RequestInit).body))).toEqual({ status: "SKIPPED" });
    expect(fetch.calls().some((c) => c.startsWith("PATCH /api/week/workouts/"))).toBe(false);
  });

  it("a plan row still uses /api/week/workouts/{id}", async () => {
    const fetch = serve(routes(weekResponse(), { "PATCH /api/week/workouts/82": json(workout({ id: 82, status: "DONE" })) }));
    render(<WeekView />);
    await screen.findByRole("heading", { level: 1 });
    await userEvent.click(screen.getByRole("radio", { name: "Gedaan" }));
    await waitFor(() => expect(fetch.calls()).toContain("PATCH /api/week/workouts/82"));
  });

  it("an extra and a fixed session on the same day are separate rows, each with its own key", async () => {
    const errors = vi.spyOn(console, "error").mockImplementation(() => undefined);
    serve(routes(noneWeek({ [TODAY]: [fixed(), extra(), extra({ id: -1000000000008, occurrenceId: "ov:8", start: "08:00" })] })));
    const { container } = render(<WeekView />);
    await screen.findByRole("heading", { level: 1 });
    expect(Array.from(container.querySelectorAll("[data-workout]")).map((e) => e.getAttribute("data-workout"))).toEqual(["-29935890", "-1000000000007", "-1000000000008"]);
    expect(errors.mock.calls.some((c) => String(c[0]).includes('unique "key"'))).toBe(false);
    errors.mockRestore();
  });

  it("a future occurrence offers Gepland | Overgeslagen only; today's offers Gedaan too; a plan row keeps its rule", async () => {
    const thu = "2026-12-03";
    serve(routes(noneWeek({ [TODAY]: [fixed()], [thu]: [fixed({ id: -29938680, occurrenceId: `fx:${thu}:19:30` })] })));
    const { container } = render(<WeekView />);
    await screen.findByRole("heading", { level: 1 });
    const radios = (date: string) => Array.from(container.querySelectorAll(`[data-date="${date}"] [role=radio]`)).map((r) => r.textContent?.replace("✓", "").trim());
    expect(radios(TODAY)).toEqual(["Gepland", "Gedaan", "Overgeslagen"]);
    // a future row is collapsed: open it
    await userEvent.click(container.querySelector(`[data-date="${thu}"] .wk-wbtn`) as HTMLElement);
    expect(radios(thu)).toEqual(["Gepland", "Overgeslagen"]);
  });

  it("the second line never starts with a separator: every ' · ' is preceded by a no-break space", async () => {
    serve(routes(noneWeek({ [TODAY]: [fixed({ status: "SKIPPED", intensity: "NORMAL" })] })));
    const { container } = render(<WeekView />);
    await screen.findByRole("heading", { level: 1 });
    const text = container.querySelector(".wk-workout .wk-line")?.textContent ?? "";
    expect(text).toContain(" · ");
    expect(text).not.toMatch(/ · /);
  });

  it("a draft view with an extra: the extra still gets the occurrences route, not the negative-id workouts route", async () => {
    const week = weekResponse({ days: DATES.map((d) => day(d, { workouts: d === TODAY ? [extra()] : [] })) });
    const fetch = serve(routes(week, { "PATCH /api/week/occurrences/ov%3A7": json(extra({ status: "DONE" })) }));
    render(<WeekView />);
    await screen.findByRole("heading", { level: 1 });
    await userEvent.click(screen.getByRole("radio", { name: "Gedaan" }));
    await waitFor(() => expect(fetch.calls()).toContain("PATCH /api/week/occurrences/ov%3A7"));
  });
});

describe("Vandaag without a plan", () => {
  it("shows a skipped fixed session in the Gepland row", async () => {
    const week = noneWeek({ [TODAY]: [fixed({ status: "SKIPPED" })] });
    serve({
      "GET /api/status": json(f.morning),
      "GET /api/home": json(f.homeFor(f.morning)),
      "GET /api/week": json({ ...week, acceptedToday: [fixed({ status: "SKIPPED" })] }),
      "GET /api/week?week=2026-W50": json(nextWeek()),
    });
    const { container } = render(<TodayView />);
    await screen.findByRole("heading", { level: 1 });
    const row = () => container.querySelector(".v5-plan") as HTMLElement | null;
    await waitFor(() => expect(row()).not.toBeNull());
    expect(plain((row() as HTMLElement).textContent)).toMatch(/^19:30 Basketbal Zwaar · .* min · /);
    expect(within(row() as HTMLElement).getByRole("link")).toHaveAttribute("href", "/week");
  });

  it("no plan and no items: no Gepland row", async () => {
    serve({
      "GET /api/status": json(f.morning),
      "GET /api/home": json(f.homeFor(f.morning)),
      "GET /api/week": json(noneWeek({})),
      "GET /api/week?week=2026-W50": json(nextWeek()),
    });
    const { container } = render(<TodayView />);
    await screen.findByRole("heading", { level: 1 });
    await new Promise((r) => setTimeout(r, 20));
    expect(Array.from(container.querySelectorAll("dt")).map((d) => d.textContent)).not.toContain("Gepland");
  });
});
