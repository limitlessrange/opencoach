// ADR 0022 F25 / D80: the Week line, the Weegdagen picker in the profile form (and its deep link), older servers.
import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { CoachSettings } from "@/components/settings/CoachSettings";
import { WeekView } from "@/components/week/WeekView";
import { setActiveLang } from "@/lib/i18n";
import { day, integrations, json, nextWeek, plain, profile, serve, TODAY, weekResponse, weight, workout, connection, type Routes } from "../week/fixtures";

const nav = vi.hoisted(() => ({ push: vi.fn(), replace: vi.fn(), search: new URLSearchParams() }));
vi.mock("next/navigation", () => ({
  useRouter: () => ({ push: nav.push, replace: nav.replace }),
  usePathname: () => "/week",
  useSearchParams: () => nav.search,
}));
vi.mock("@/components/chat/CoachChat", () => ({ CoachChat: () => <div data-testid="dock-chat" /> }));

beforeEach(() => {
  setActiveLang("nl");
  nav.search = new URLSearchParams();
  nav.push.mockClear();
  vi.useFakeTimers({ toFake: ["Date"], now: new Date(`${TODAY}T10:00:00`) }); // Tuesday 1 December 2026
});
afterEach(() => {
  vi.useRealTimers();
  vi.unstubAllGlobals();
});

const DATES = ["2026-11-30", "2026-12-01", "2026-12-02", "2026-12-03", "2026-12-04", "2026-12-05", "2026-12-06"];
/** A week whose days carry `weighIn` as given (Mon 30 Nov missed, Tue 1 Dec done, Fri 4 Dec ahead). */
const weekWith = (weighIn: Record<string, "PLANNED" | "DONE">, over: Parameters<typeof weekResponse>[0] = {}) =>
  weekResponse({
    days: DATES.map((d) =>
      day(d, {
        ...(d === TODAY ? { callLevel: "EASY" as const } : {}),
        workouts: d === "2026-12-03" ? [workout({ id: 83, start: "18:00", title: "Wandeling", kind: "WALK", intensity: "EASY" })] : [],
        meals: d === "2026-12-04" ? [{ id: 41, slot: "DINNER", recipeId: "r1", recipeName: "Kip uit de oven", servings: 2, kcalPerServing: null, mealieStatus: "NONE" }] : [],
        ...(weighIn[d] ? { weighIn: weighIn[d] } : {}),
      }),
    ),
    ...over,
  });
const weekRoutes = (current = weekWith({ "2026-11-30": "PLANNED", "2026-12-01": "DONE", "2026-12-04": "PLANNED" }), extra: Routes = {}): Routes => ({
  "GET /api/week": json(current),
  "GET /api/week?week=2026-W50": json(nextWeek()),
  "GET /api/integrations": json(integrations()),
  "GET /api/coach/profile": json(profile({ weighDays: [1, 2, 5] })),
  "GET /api/weight": json(weight()),
  ...extra,
});
const ready = () => screen.findByRole("heading", { level: 1 });
const weighLine = (c: HTMLElement, date: string) => c.querySelector(`[data-date='${date}'] .wk-weigh`);

describe("Week: the weigh line (D80 section 3)", () => {
  it("planned: 'Wegen · 's ochtends'; done: 'Wegen · ✓ gewogen'; the line is the last line of the plan cell, after workouts and meals", async () => {
    serve(weekRoutes());
    const { container } = render(<WeekView />);
    await ready();
    expect(plain(weighLine(container, "2026-12-04")?.textContent)).toBe("Wegen · 's ochtends");
    expect(plain(weighLine(container, "2026-12-01")?.textContent)).toContain("Wegen · ✓ gewogen");
    expect(weighLine(container, "2026-12-04")?.getAttribute("data-weigh")).toBe("PLANNED");
    const cell = container.querySelector("[data-date='2026-12-04'] .wk-plan");
    expect(cell?.lastElementChild).toBe(weighLine(container, "2026-12-04")); // after the Avondeten line
    expect(cell?.children.length).toBeGreaterThan(1);
    // the check and "gewogen" never break apart: no-break space after the check
    expect(weighLine(container, "2026-12-01")?.textContent).toContain("✓ gewogen");
    // never a number or a weight on the line
    expect(weighLine(container, "2026-12-04")?.textContent).not.toMatch(/\d|kg/);
  });

  it("a day that is not a weigh day has no line (a weigh-in there is not shown)", async () => {
    serve(weekRoutes());
    const { container } = render(<WeekView />);
    await ready();
    expect(weighLine(container, "2026-12-02")).toBeNull();
    expect(weighLine(container, "2026-12-03")).toBeNull(); // has a workout, still no weigh line
    expect(container.querySelectorAll(".wk-weigh")).toHaveLength(2); // Tue (done) and Fri; Monday is folded into Eerder deze week
  });

  it("a missed past day reads exactly like a planned one (no 'gemist', no status)", async () => {
    serve(weekRoutes());
    const { container } = render(<WeekView />);
    await ready();
    await userEvent.setup({ advanceTimers: vi.advanceTimersByTime }).click(screen.getByRole("button", { name: /^Ma.30.nov/ }));
    const past = weighLine(container, "2026-11-30");
    expect(past).not.toBeNull();
    expect(plain(past?.textContent)).toBe("Wegen · 's ochtends");
    expect(past?.className).toBe(weighLine(container, "2026-12-04")?.className);
    expect(container.textContent).not.toMatch(/gemist|overgeslagen/i);
  });

  it("done is spoken as 'Wegen: gewogen' (not as 'vinkje')", async () => {
    serve(weekRoutes());
    const { container } = render(<WeekView />);
    await ready();
    const line = weighLine(container, "2026-12-01") as HTMLElement;
    expect(within(line).getByText("Wegen: gewogen")).toHaveClass("ui-sr");
    expect(line.querySelector("[aria-hidden='true']")?.textContent).toContain("✓");
  });

  it("an older server (no weighIn on the days) draws no weigh line at all", async () => {
    serve(weekRoutes(weekResponse()));
    const { container } = render(<WeekView />);
    await ready();
    expect(container.querySelector(".wk-weigh")).toBeNull();
  });

  it("English words", async () => {
    setActiveLang("en");
    serve(weekRoutes());
    const { container } = render(<WeekView />);
    await ready();
    expect(plain(weighLine(container, "2026-12-04")?.textContent)).toBe("Weigh-in · in the morning");
    expect(plain(weighLine(container, "2026-12-01")?.textContent)).toContain("Weigh-in · ✓ done");
  });

  it("no plan and no calendar: only the weigh days are drawn (date head + line)", async () => {
    const empty = weekResponse({
      view: "NONE",
      accepted: null,
      days: DATES.map((d) => day(d, d === "2026-12-02" || d === "2026-12-04" ? { weighIn: "PLANNED" } : {})),
    });
    serve(weekRoutes(empty, { "GET /api/integrations": json(integrations({ calendar: { feeds: [] } })) }));
    const { container } = render(<WeekView />);
    await ready();
    const dates = Array.from(container.querySelectorAll(".wk-days > li")).map((li) => li.getAttribute("data-date"));
    expect(dates).toEqual(["2026-12-02", "2026-12-04"]);
    expect(container.querySelectorAll(".wk-weigh")).toHaveLength(2);
  });

  it("no plan, no calendar and no weigh days: no day list, as before (D49)", async () => {
    const empty = weekResponse({ view: "NONE", accepted: null, days: DATES.map((d) => day(d)) });
    serve(weekRoutes(empty, { "GET /api/integrations": json(integrations({ calendar: { feeds: [] } })) }));
    const { container } = render(<WeekView />);
    await ready();
    expect(container.querySelector(".wk-days")).toBeNull();
  });
});

const coachRoutes = (p = profile({ weighDays: [1, 3, 5] }), extra: Routes = {}): Routes => ({
  "GET /api/integrations": json(integrations()),
  "GET /api/coach/profile": json(p),
  "GET /api/weight": json(weight()),
  "GET /api/coach/connection": json(connection()),
  ...extra,
});
const putBody = (fetch: ReturnType<typeof serve>) => JSON.parse(String((fetch.mock.calls.find((c) => (c[1] as RequestInit | undefined)?.method === "PUT")?.[1] as RequestInit).body));
const pickerOf = () => screen.getByRole("group", { name: "Weegdagen" });

describe("Settings > Coach: Weegdagen (D80 sections 1 and 2)", () => {
  it("the read row sits directly after 'Afvallen of aankomen' and shows the short names, capitalised", async () => {
    serve(coachRoutes());
    const { container } = render(<CoachSettings />);
    await screen.findByText("Weegdagen");
    const terms = Array.from(container.querySelectorAll("dt")).map((d) => d.textContent);
    expect(terms[terms.indexOf("Afvallen of aankomen") + 1]).toBe("Weegdagen");
    expect(plain(screen.getByText("Weegdagen").nextElementSibling?.textContent)).toBe("Ma, wo, vr");
  });

  it("no days reads 'Geen vaste dagen'; all seven read 'Elke dag'", async () => {
    serve(coachRoutes(profile({ weighDays: [] })));
    const first = render(<CoachSettings />);
    await first.findByText("Geen vaste dagen");
    first.unmount();
    serve(coachRoutes(profile({ weighDays: [1, 2, 3, 4, 5, 6, 7] })));
    render(<CoachSettings />);
    expect(await screen.findByText("Elke dag")).toBeInTheDocument();
  });

  it("the picker is seven independent checkboxes with the long weekday names, the stored days checked, and the note", async () => {
    serve(coachRoutes());
    render(<CoachSettings />);
    const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
    await user.click(await screen.findByRole("button", { name: "Aanpassen" }));
    const boxes = within(pickerOf()).getAllByRole("checkbox") as HTMLInputElement[];
    expect(boxes.map((b) => b.getAttribute("aria-label"))).toEqual(["Maandag", "Dinsdag", "Woensdag", "Donderdag", "Vrijdag", "Zaterdag", "Zondag"]);
    expect(boxes.map((b) => b.checked)).toEqual([true, false, true, false, true, false, false]);
    expect(screen.getByText("Op deze dagen staat Wegen in je week. Een weging telt zodra hij in Garmin Connect staat.")).toBeInTheDocument();
    expect(pickerOf()).toHaveAccessibleDescription(/Op deze dagen staat Wegen/);
  });

  it("toggling days and Opslaan sends weighDays (sorted); unchecking all sends []", async () => {
    const f = serve(coachRoutes(profile({ weighDays: [1, 3, 5] }), { "PUT /api/coach/profile": (b) => json(b) }));
    render(<CoachSettings />);
    const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
    await user.click(await screen.findByRole("button", { name: "Aanpassen" }));
    await user.click(within(pickerOf()).getByRole("checkbox", { name: "Dinsdag" }));
    await user.click(screen.getByRole("button", { name: "Opslaan" }));
    await waitFor(() => expect(putBody(f).weighDays).toEqual([1, 2, 3, 5]));
    expect(putBody(f)).not.toHaveProperty("weighDay");
  });

  it("clearing every day saves an empty plan", async () => {
    const f = serve(coachRoutes(profile({ weighDays: [2] }), { "PUT /api/coach/profile": (b) => json(b) }));
    render(<CoachSettings />);
    const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
    await user.click(await screen.findByRole("button", { name: "Aanpassen" }));
    await user.click(within(pickerOf()).getByRole("checkbox", { name: "Dinsdag" }));
    await user.click(screen.getByRole("button", { name: "Opslaan" }));
    await waitFor(() => expect(putBody(f).weighDays).toEqual([]));
  });

  it("?edit=weighDays opens the form with the picker focused; ?from=meldingen returns to Meldingen after Opslaan", async () => {
    nav.search = new URLSearchParams("edit=weighDays&from=meldingen");
    serve(coachRoutes(profile({ weighDays: [3] }), { "PUT /api/coach/profile": (b) => json(b) }));
    render(<CoachSettings />);
    const field = await screen.findByRole("group", { name: "Weegdagen" });
    await waitFor(() => expect(within(field).getByRole("checkbox", { name: "Woensdag" })).toHaveFocus());
    await userEvent.setup({ advanceTimers: vi.advanceTimersByTime }).click(screen.getByRole("button", { name: "Opslaan" }));
    await waitFor(() => expect(nav.push).toHaveBeenCalledWith("/settings/meldingen"));
  });

  it("?from=gewicht returns to Gewicht after Opslaan", async () => {
    nav.search = new URLSearchParams("edit=weighDays&from=gewicht");
    serve(coachRoutes(profile({ weighDays: [] }), { "PUT /api/coach/profile": (b) => json(b) }));
    render(<CoachSettings />);
    const field = await screen.findByRole("group", { name: "Weegdagen" });
    await waitFor(() => expect(within(field).getAllByRole("checkbox")[0]).toHaveFocus()); // nothing stored: the first day
    await userEvent.setup({ advanceTimers: vi.advanceTimersByTime }).click(screen.getByRole("button", { name: "Opslaan" }));
    await waitFor(() => expect(nav.push).toHaveBeenCalledWith("/gewicht?saved=1"));
  });

  it("the days are sent only when changed (ADR 0031 A7.6: absent keeps the stored days)", async () => {
    const f = serve(coachRoutes(profile({ weighDays: [1, 3, 5] }), { "PUT /api/coach/profile": (b) => json(b) }));
    render(<CoachSettings />);
    const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
    await user.click(await screen.findByRole("button", { name: "Aanpassen" }));
    await user.click(screen.getByRole("button", { name: "Opslaan" }));
    await waitFor(() => expect(putBody(f)).toBeDefined());
    expect(putBody(f)).not.toHaveProperty("weighDays");
  });

  it("an older server (no weighDays): no row, no picker, and the PUT does not send the field", async () => {
    const f = serve(coachRoutes(profile(), { "PUT /api/coach/profile": (b) => json(b) }));
    const { container } = render(<CoachSettings />);
    const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
    await user.click(await screen.findByRole("button", { name: "Aanpassen" }));
    expect(screen.queryByText("Weegdagen")).toBeNull();
    expect(container.querySelector(".cs-weigh")).toBeNull();
    await user.click(screen.getByRole("button", { name: "Opslaan" }));
    await waitFor(() => expect(putBody(f)).toBeDefined());
    expect(putBody(f)).not.toHaveProperty("weighDays");
  });
});
