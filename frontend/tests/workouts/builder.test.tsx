import { act, render, screen, waitFor, within } from "@testing-library/react";
import { announceRefresh, onRefresh } from "@/lib/refresh";
import userEvent from "@testing-library/user-event";
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { CoachChat } from "@/components/chat/CoachChat";
import { CoachSettings } from "@/components/settings/CoachSettings";
import { FocusGroup, WorkoutsGroup } from "@/components/settings/WorkoutsGroup";
import { WorkoutRow } from "@/components/week/Day";
import { plannedRow } from "@/components/week/TodayPlan";
import { WorkoutTemplatePage } from "@/components/workouts/WorkoutTemplatePage";
import type { CoachFocus, WorkoutStep, WorkoutTemplate } from "@/lib/api";
import { coachWithText, doseText, makeB, moved } from "@/lib/builder";
import { dictionaries, setActiveLang } from "@/lib/i18n";
import { makeW } from "@/lib/planWords";
import { connection, integrations, json, profile, serve, TODAY, weekResponse, weight, workout } from "../week/fixtures";

vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), push: vi.fn() }),
  usePathname: () => "/",
  useSearchParams: () => new URLSearchParams(),
}));

beforeEach(() => setActiveLang("nl"));
afterEach(() => vi.unstubAllGlobals());

const step = (over: Partial<WorkoutStep> = {}): WorkoutStep => ({
  exerciseId: null,
  name: "Eigen oefening",
  garmin: null,
  sets: 3,
  reps: 10,
  holdSeconds: null,
  durationSeconds: null,
  perSide: false,
  weightKg: null,
  restSeconds: 45,
  how: null,
  why: "Omdat het helpt.",
  ...over,
});

const goblet = step({ exerciseId: "Goblet_Squat", name: "Goblet squat", garmin: "SQUAT.GOBLET_SQUAT", weightKg: 20, why: "Diepe heupen.", photos: 2, instructions: ["Pak het gewicht voor je borst.", "Zak diep."] });
const hold = step({ exerciseId: "Pigeon", name: "Duif", reps: null, holdSeconds: 30, perSide: true, restSeconds: 0, why: "Open heupen.", photos: 1, instructions: ["Leg je been voor je."] });
const own = step({ name: "Schouder-cirkels", reps: null, durationSeconds: 120, how: "Draai langzaam grote cirkels.", why: "Losse schouders.", restSeconds: 0 });

const template = (over: Partial<WorkoutTemplate> = {}): WorkoutTemplate => ({
  id: 7,
  name: "Heupen los",
  kind: "MOBILITY",
  minutes: 30,
  focusId: 3,
  focus: { id: 3, topic: "Stijve schouders en heupen" },
  schedule: [
    { weekday: "WEDNESDAY", start: "18:30" },
    { weekday: "FRIDAY", start: "18:30" },
  ],
  steps: [goblet, hold, own],
  createdAt: "2026-11-30T08:00:00Z",
  updatedAt: "2026-11-30T08:00:00Z",
  ...over,
});
const focusItem = (over: Partial<CoachFocus> = {}): CoachFocus => ({ id: 3, topic: "Stijve schouders en heupen", conclusion: "Meer mobiliteit.", status: "ACTIVE", reviewOn: "2026-12-14", createdAt: "2026-11-30T08:00:00Z", outcome: null, closedAt: null, ...over });
const bodyOf = (fetch: ReturnType<typeof serve>, method: string) => JSON.parse(String((fetch.mock.calls.find((c) => (c[1] as RequestInit | undefined)?.method === method)?.[1] as RequestInit).body));

describe("the workout page", () => {
  const routes = (extra = {}) => ({
    "GET /api/workouts/templates/7?lang=nl": json(template()),
    "GET /api/week": json(weekResponse()),
    ...extra,
  });

  it("shows the name, minutes, the focus it serves (from the workout itself) and when it is scheduled", async () => {
    const fetch = serve(routes());
    render(<WorkoutTemplatePage id={7} />);
    expect(await screen.findByRole("heading", { level: 1, name: "Heupen los" })).toBeInTheDocument();
    expect(screen.getByText(/Voor: Stijve schouders en heupen/)).toBeInTheDocument();
    expect(screen.getByText(/30 min/)).toBeInTheDocument();
    expect(screen.getByText(/wo 18:30, vr 18:30/)).toBeInTheDocument();
    expect(fetch.calls()).not.toContain("GET /api/coach/focus");
  });

  it("reads the workout again when a coach card announces `workouts`", async () => {
    let name = "Heupen los";
    serve(routes({ "GET /api/workouts/templates/7?lang=nl": () => json(template({ name })) }));
    render(<WorkoutTemplatePage id={7} />);
    await screen.findByRole("heading", { level: 1, name: "Heupen los" });
    name = "Heupen soepel";
    act(() => announceRefresh(["workouts"]));
    expect(await screen.findByRole("heading", { level: 1, name: "Heupen soepel" })).toBeInTheDocument();
  });

  it("renders a library step with its photos and instructions, a held step per side, and an own step with the coach's how and no photos", async () => {
    serve(routes());
    const { container } = render(<WorkoutTemplatePage id={7} />);
    await screen.findByRole("heading", { level: 1, name: "Heupen los" });
    const [a, b, c] = Array.from(container.querySelectorAll<HTMLElement>("[data-step]"));
    // library: reps with weight, both photos from the ADR 0016 endpoint, instructions, rest, why
    expect(within(a).getByText("3 × 10 · 20 kg")).toBeInTheDocument();
    expect(Array.from(a.querySelectorAll("img")).map((i) => i.getAttribute("src"))).toEqual(["/api/exercises/Goblet_Squat/photos/0", "/api/exercises/Goblet_Squat/photos/1"]);
    expect(within(a).getByText("Zak diep.")).toBeInTheDocument();
    expect(within(a).getByText("Zo doe je het")).toBeInTheDocument();
    expect(a.textContent).toContain("45 s rust");
    expect(within(a).getByText("Diepe heupen.")).toBeInTheDocument();
    expect(within(a).getByRole("link", { name: "Goblet squat" })).toHaveAttribute("href", "/exercises/Goblet_Squat");
    // hold per side, no rest line when restSeconds is 0
    expect(within(b).getByText("3 × 30 s per kant")).toBeInTheDocument();
    expect(b.textContent).not.toContain("rust");
    // own step: duration in whole minutes, "Uitleg van de coach" + how, no photos
    expect(within(c).getByText("3 × 2 min")).toBeInTheDocument();
    expect(within(c).getByText("Uitleg van de coach")).toBeInTheDocument();
    expect(within(c).getByText("Draai langzaam grote cirkels.")).toBeInTheDocument();
    expect(c.querySelector("img")).toBeNull();
    expect(c.querySelector("a")).toBeNull();
  });

  it("marks today's planned workout of this workout done with the existing status PATCH", async () => {
    const fetch = serve(
      routes({
        "GET /api/week": json(weekResponse({ acceptedToday: [workout({ id: 81, workoutId: 7 })] })),
        "PATCH /api/week/workouts/81": json(workout({ id: 81, workoutId: 7, status: "DONE" })),
      }),
    );
    render(<WorkoutTemplatePage id={7} />);
    const done = await screen.findByRole("button", { name: "Gedaan" });
    expect(done).toHaveAttribute("aria-pressed", "false");
    await userEvent.click(done);
    await waitFor(() => expect(screen.getByRole("button", { name: "Gedaan" })).toHaveAttribute("aria-pressed", "true"));
    expect(bodyOf(fetch, "PATCH")).toEqual({ status: "DONE" });
  });

  it("has no Gedaan when nothing of this workout is planned today", async () => {
    serve(routes({ "GET /api/week": json(weekResponse({ acceptedToday: [workout({ id: 81, workoutId: 99 })] })) }));
    render(<WorkoutTemplatePage id={7} />);
    await screen.findByRole("heading", { level: 1, name: "Heupen los" });
    await waitFor(() => expect(screen.queryByRole("button", { name: "Gedaan" })).toBeNull());
  });

  it("shows workout.loadsSpot under a step whose loadsSpot is set, and nothing under the others", async () => {
    serve(routes({ "GET /api/workouts/templates/7?lang=nl": json(template({ steps: [{ ...goblet, loadsSpot: "knie" }, hold, own] })) }));
    const { container } = render(<WorkoutTemplatePage id={7} />);
    await screen.findByRole("heading", { level: 1, name: "Heupen los" });
    const [a, b] = Array.from(container.querySelectorAll<HTMLElement>("[data-step]"));
    expect(within(a).getByText("Belast je knie. Vraag de coach om een alternatief.")).toBeInTheDocument();
    expect(b.textContent).not.toContain("Belast je");
  });

  it("opens the coach with the prefilled text and sends nothing", async () => {
    const fetch = serve(routes());
    render(<WorkoutTemplatePage id={7} />);
    const link = await screen.findByRole("link", { name: "Vraag de coach om dit aan te passen" });
    expect(link).toHaveAttribute("href", coachWithText('Kun je mijn workout "Heupen los" aanpassen?'));
    expect(link.getAttribute("href")).toBe(`/coach?text=${encodeURIComponent('Kun je mijn workout "Heupen los" aanpassen?')}`);
    expect(fetch.calls().some((c) => c.startsWith("POST"))).toBe(false);
  });

  it("says the workout does not exist (any more) on a 404, without a retry", async () => {
    serve({ "GET /api/workouts/templates/7?lang=nl": json({ code: "WORKOUT_NOT_FOUND" }, 404) });
    render(<WorkoutTemplatePage id={7} />);
    expect(await screen.findByText("Deze workout bestaat niet (meer).")).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /opnieuw/i })).toBeNull();
  });

  it("says so and offers a retry when the workout cannot be loaded", async () => {
    serve({ "GET /api/workouts/templates/7?lang=nl": new Error("down") });
    render(<WorkoutTemplatePage id={7} />);
    expect(await screen.findByRole("alert")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: /opnieuw/i })).toBeInTheDocument();
  });
});

describe("the coach composer prefill", () => {
  it("shows the prefilled text in the composer", async () => {
    serve({
      "GET /api/coach/messages?limit=30": json({ messages: [], hasMore: false }),
      "GET /api/coach/profile": json(profile()),
      "GET /api/week": json(weekResponse()),
    });
    render(<CoachChat initialText={'Kun je mijn workout "Heupen los" aanpassen?'} />);
    expect(await screen.findByDisplayValue('Kun je mijn workout "Heupen los" aanpassen?')).toBeInTheDocument();
  });
});

describe("Settings > Coach > Workouts", () => {
  const routes = (extra = {}) => ({
    "GET /api/workouts/templates?lang=nl": json({ workouts: [template(), template({ id: 8, name: "Rug", steps: [own] })] }),
    "GET /api/workouts/templates/7?lang=nl": json(template()),
    ...extra,
  });

  it("offers a retry on a failed load and shows the workouts after it (B18)", async () => {
    let up = false;
    serve(routes({ "GET /api/workouts/templates?lang=nl": () => (up ? json({ workouts: [template()] }) : json({ code: "X" }, 500)) }));
    render(<WorkoutsGroup />);
    expect(await screen.findByText(/Dit kon niet geladen worden/)).toBeInTheDocument();
    up = true;
    await userEvent.click(screen.getByRole("button", { name: "Probeer opnieuw" }));
    expect(await screen.findByRole("link", { name: "Heupen los" })).toBeInTheDocument();
    expect(screen.queryByText(/Dit kon niet geladen worden/)).not.toBeInTheDocument();
  });

  it("lists the workouts as links to their page and says so when there are none", async () => {
    serve(routes());
    const { unmount } = render(<WorkoutsGroup />);
    expect(await screen.findByRole("link", { name: "Heupen los" })).toHaveAttribute("href", "/workouts/template/7");
    unmount();
    serve({ "GET /api/workouts/templates?lang=nl": json({ workouts: [] }) });
    render(<WorkoutsGroup />);
    expect(await screen.findByText(/Nog geen eigen workouts/)).toBeInTheDocument();
  });

  it("renames a workout and changes a step's dose with one PATCH carrying the whole steps without the read-only fields", async () => {
    const fetch = serve(routes({ "PATCH /api/workouts/templates/7": json(template({ name: "Heupen soepel" })) }));
    render(<WorkoutsGroup />);
    await userEvent.click(await screen.findByRole("button", { name: "Bewerken: Heupen los" }));
    const name = screen.getByRole("textbox", { name: "Naam wijzigen" });
    await userEvent.clear(name);
    await userEvent.type(name, "Heupen soepel");
    const reps = screen.getByLabelText("Goblet squat: Herhalingen");
    await userEvent.clear(reps);
    await userEvent.type(reps, "12");
    expect(screen.getByLabelText("Duif: Seconden")).toBeInTheDocument();
    expect(screen.getAllByLabelText(/: Sets$/)).toHaveLength(3);
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    await waitFor(() => expect(fetch.calls()).toContain("PATCH /api/workouts/templates/7"));
    const body = bodyOf(fetch, "PATCH");
    expect(body.name).toBe("Heupen soepel");
    expect(body.steps).toHaveLength(3);
    expect(body.steps[0]).toMatchObject({ exerciseId: "Goblet_Squat", sets: 3, reps: 12, weightKg: 20 });
    expect(body.steps[0]).not.toHaveProperty("photos");
    expect(body.steps[0]).not.toHaveProperty("instructions");
    expect(await screen.findByRole("link", { name: "Heupen soepel" })).toBeInTheDocument();
  });

  it("removes a step and reorders steps in the PATCH", async () => {
    const fetch = serve(routes({ "PATCH /api/workouts/templates/7": json(template()) }));
    render(<WorkoutsGroup />);
    await userEvent.click(await screen.findByRole("button", { name: "Bewerken: Heupen los" }));
    await userEvent.click(screen.getByRole("button", { name: "Oefening verwijderen: Goblet squat" }));
    await userEvent.click(screen.getByRole("button", { name: "Volgorde wijzigen: Duif ↓" }));
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    await waitFor(() => expect(fetch.calls()).toContain("PATCH /api/workouts/templates/7"));
    expect(bodyOf(fetch, "PATCH").steps.map((s: WorkoutStep) => s.name)).toEqual(["Schouder-cirkels", "Duif"]);
  });

  it("names the loaded part for an open spot (400 INVALID_WORKOUT on a step's exerciseId) and never shows a raw field path", async () => {
    serve(
      routes({
        "GET /api/workouts/templates/7?lang=nl": json(template({ steps: [{ ...goblet, loadsSpot: "knie" }, hold, own] })),
        "PATCH /api/workouts/templates/7": json({ code: "INVALID_WORKOUT", field: "steps[0].exerciseId" }, 400),
      }),
    );
    render(<WorkoutsGroup />);
    await userEvent.click(await screen.findByRole("button", { name: "Bewerken: Heupen los" }));
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    const alert = await screen.findByRole("alert");
    expect(alert).toHaveTextContent("Belast je knie. Vraag de coach om een alternatief.");
    expect(alert.textContent).not.toContain("steps[");
  });

  it("shows the generic save error for any other INVALID_WORKOUT field", async () => {
    serve(routes({ "PATCH /api/workouts/templates/7": json({ code: "INVALID_WORKOUT", field: "steps[0].sets" }, 400) }));
    render(<WorkoutsGroup />);
    await userEvent.click(await screen.findByRole("button", { name: "Bewerken: Heupen los" }));
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    expect((await screen.findByRole("alert")).textContent).toBe("Niet opgeslagen.");
  });

  it("re-reads the list when a coach card announces `workouts`, replacing what was edited locally", async () => {
    let list = [template()];
    serve(routes({ "GET /api/workouts/templates?lang=nl": () => json({ workouts: list }) }));
    render(<WorkoutsGroup />);
    await screen.findByRole("link", { name: "Heupen los" });
    list = [template(), template({ id: 9, name: "Nieuw van de coach" })];
    act(() => announceRefresh(["workouts"]));
    expect(await screen.findByRole("link", { name: "Nieuw van de coach" })).toBeInTheDocument();
  });

  it("will not save an invalid dose", async () => {
    serve(routes());
    render(<WorkoutsGroup />);
    await userEvent.click(await screen.findByRole("button", { name: "Bewerken: Heupen los" }));
    const reps = screen.getByLabelText("Goblet squat: Herhalingen");
    await userEvent.clear(reps);
    await userEvent.type(reps, "500");
    expect(screen.getByRole("button", { name: "Opslaan" })).toBeDisabled();
  });

  it("removes a workout with a DELETE and says it also leaves the fixed sessions", async () => {
    const fetch = serve(routes({ "DELETE /api/workouts/templates/7": new Response(null, { status: 204 }) }));
    render(<WorkoutsGroup />);
    await userEvent.click(await screen.findByRole("button", { name: "Bewerken: Heupen los" }));
    expect(screen.getByText("Hij verdwijnt ook uit je vaste trainingen.")).toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: "Workout verwijderen" }));
    await waitFor(() => expect(screen.queryByRole("link", { name: "Heupen los" })).toBeNull());
    expect(fetch.calls()).toContain("DELETE /api/workouts/templates/7");
    expect(screen.getByRole("link", { name: "Rug" })).toBeInTheDocument();
  });

  it("announces `profile` after a delete so the page re-reads the fixed sessions' links", async () => {
    serve(routes({ "DELETE /api/workouts/templates/7": new Response(null, { status: 204 }) }));
    const seen = vi.fn();
    const off = onRefresh("profile", seen);
    render(<WorkoutsGroup />);
    await userEvent.click(await screen.findByRole("button", { name: "Bewerken: Heupen los" }));
    await userEvent.click(screen.getByRole("button", { name: "Workout verwijderen" }));
    await waitFor(() => expect(seen).toHaveBeenCalledTimes(1));
    off();
  });

  it("Settings > Coach re-reads the profile after a workout is deleted, so the next save carries no dead workoutId", async () => {
    let stored = profile({ fixedSessions: [{ weekday: "WEDNESDAY", start: "18:30", minutes: 30, kind: "MOBILITY", intensity: "NORMAL", title: "Heupen los", workoutId: 7 }] });
    const fetch = serve({
      "GET /api/integrations": json(integrations()),
      "GET /api/coach/profile": () => json(stored),
      "GET /api/weight": json(weight()),
      "GET /api/coach/connection": json(connection()),
      ...routes({ "DELETE /api/workouts/templates/7": new Response(null, { status: 204 }) }),
      "PUT /api/coach/profile": (body) => json(body),
    });
    render(<CoachSettings />);
    await userEvent.click(await screen.findByRole("button", { name: "Bewerken: Heupen los" }));
    stored = profile({ fixedSessions: [{ weekday: "WEDNESDAY", start: "18:30", minutes: 30, kind: "MOBILITY", intensity: "NORMAL", title: "Heupen los", workoutId: null }] });
    await userEvent.click(screen.getByRole("button", { name: "Workout verwijderen" }));
    await userEvent.click(await screen.findByRole("button", { name: "Aanpassen" }));
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    await waitFor(() => expect(fetch.calls()).toContain("PUT /api/coach/profile"));
    expect(bodyOf(fetch, "PUT").fixedSessions[0].workoutId).toBeNull();
  });
});

describe("Settings > Coach > Focus", () => {
  it("lists active focus with the review date and closed ones apart, and closes one with the close endpoint", async () => {
    const fetch = serve({
      "GET /api/coach/focus": json({ focus: [focusItem(), focusItem({ id: 4, topic: "Slechte nachten", status: "CLOSED", outcome: "Beter geslapen." })] }),
      "POST /api/coach/focus/3/close": json(focusItem({ status: "CLOSED" })),
    });
    render(<FocusGroup />);
    expect(await screen.findByText("Waar je nu aan werkt")).toBeInTheDocument();
    expect(screen.getByText("Terugkijken op 14 dec")).toBeInTheDocument();
    expect(screen.getByText("Afgerond")).toBeInTheDocument();
    expect(screen.getByText("Beter geslapen.")).toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: "Afsluiten: Stijve schouders en heupen" }));
    await waitFor(() => expect(fetch.calls()).toContain("POST /api/coach/focus/3/close"));
    await waitFor(() => expect(screen.queryByRole("button", { name: /Afsluiten/ })).toBeNull());
    expect(screen.queryByText("Waar je nu aan werkt")).toBeNull();
  });

  it("re-reads the focus when a coach card announces `focus`", async () => {
    let focus = [focusItem()];
    serve({ "GET /api/coach/focus": () => json({ focus }) });
    render(<FocusGroup />);
    await screen.findByText("Stijve schouders en heupen");
    focus = [focusItem(), focusItem({ id: 5, topic: "Zere rug" })];
    act(() => announceRefresh(["focus"]));
    expect(await screen.findByText("Zere rug")).toBeInTheDocument();
  });

  it("says so when there is no focus", async () => {
    serve({ "GET /api/coach/focus": json({ focus: [] }) });
    render(<FocusGroup />);
    expect(await screen.findByText(/Nog geen focus/)).toBeInTheDocument();
  });
});

describe("links to the workout page", () => {
  it("the Vandaag plan row opens the workout when a planned workout has a workoutId, and the week otherwise", () => {
    const w = makeW(dictionaries.nl);
    const week = (items: ReturnType<typeof workout>[]) => weekResponse({ acceptedToday: items });
    expect(plannedRow(w, week([workout({ workoutId: 7 })]))?.href).toBe("/workouts/template/7");
    expect(plannedRow(w, week([workout({ workoutId: null })]))?.href).toBe("/week");
    expect(plannedRow(w, week([workout()]))?.href).toBe("/week");
  });

  it("the Week day row links to the workout when the planned workout has a workoutId", () => {
    const item = workout({ id: 81, workoutId: 7 });
    render(<WorkoutRow item={item} fallback={false} accepted today={TODAY} date={TODAY} startOpen onChanged={() => undefined} />);
    expect(screen.getByRole("link", { name: /Workout/ })).toHaveAttribute("href", "/workouts/template/7");
  });

  it("the Week day row has no workout link without a workoutId", () => {
    render(<WorkoutRow item={workout({ id: 81 })} fallback={false} accepted today={TODAY} date={TODAY} startOpen onChanged={() => undefined} />);
    expect(screen.queryByRole("link", { name: /^Workout/ })).toBeNull();
  });
});

describe("the dose format (ADR 0026 section 6)", () => {
  const b = (lang: "nl" | "en") => makeB(dictionaries[lang]);
  it.each([
    [step({ sets: 3, reps: 10 }), "3 × 10", "3 × 10"],
    [step({ sets: 2, reps: null, holdSeconds: 45 }), "2 × 45 s", "2 × 45 s"],
    [step({ sets: 3, reps: null, holdSeconds: 30, perSide: true }), "3 × 30 s per kant", "3 × 30 s per side"],
    [step({ sets: 1, reps: null, durationSeconds: 600 }), "10 min", "10 min"],
    [step({ sets: 1, reps: null, durationSeconds: 90 }), "90 s", "90 s"],
    [step({ sets: 3, reps: null, durationSeconds: 120 }), "3 × 2 min", "3 × 2 min"],
    [step({ sets: 2, reps: null, durationSeconds: 90, perSide: true }), "2 × 90 s per kant", "2 × 90 s per side"],
    [step({ sets: 4, reps: 8, weightKg: 20 }), "4 × 8 · 20 kg", "4 × 8 · 20 kg"],
    [step({ sets: 3, reps: 10, weightKg: 12.5 }), "3 × 10 · 12,5 kg", "3 × 10 · 12.5 kg"],
    [step({ sets: 3, reps: 10, weightKg: 2.25 }), "3 × 10 · 2,25 kg", "3 × 10 · 2.25 kg"],
  ])("formats %#", (s, nl, en) => {
    setActiveLang("nl");
    expect(doseText(b("nl"), s)).toBe(nl);
    setActiveLang("en");
    expect(doseText(b("en"), s)).toBe(en);
  });

  it("moves an item and clamps at the ends", () => {
    expect(moved([1, 2, 3], 0, 1)).toEqual([2, 1, 3]);
    expect(moved([1, 2, 3], 0, -1)).toEqual([1, 2, 3]);
    expect(moved([1, 2, 3], 2, -1)).toEqual([1, 3, 2]);
  });
});

describe("ADR 0026 section 6 client words parity (web)", () => {
  const ADR = resolve(__dirname, "../../../docs/adr/0026-coach-consults-and-workout-builder.md");
  /** The SECOND table of section 6: "Client words (both clients; verbatim + parity test)". */
  function clientRows() {
    const text = readFileSync(ADR, "utf8"); // throws (the test fails) when the file is missing
    const start = text.indexOf("Client words (both clients");
    const end = text.indexOf("Dose format (both sides)");
    expect(start, "client words table in the ADR").toBeGreaterThanOrEqual(0);
    expect(end).toBeGreaterThan(start);
    const rows: { key: string; nl: string; en: string }[] = [];
    for (const line of text.slice(start, end).split("\n")) {
      if (!line.startsWith("|")) continue;
      const c = line.replace(/^\| /, "").replace(/ \|$/, "").split(" | ");
      if (c.length !== 3 || c[0] === "Key" || /^-+$/.test(c[0].trim())) continue;
      rows.push({ key: c[0], nl: c[1], en: c[2] });
    }
    return rows;
  }

  it("reads the 29 client rows, first and last included", () => {
    const rows = clientRows();
    expect(rows).toHaveLength(29);
    expect(rows[0].key).toBe("workout.title");
    expect(rows[28].key).toBe("focus.empty");
  });

  it("has exactly those keys and the verbatim NL and EN text", () => {
    const rows = clientRows();
    for (const lang of ["nl", "en"] as const) {
      const words = dictionaries[lang].builder.words as Record<string, string>;
      expect(Object.keys(words)).toEqual(rows.map((r) => r.key));
      for (const r of rows) expect(words[r.key], `${lang} ${r.key}`).toBe(r[lang]);
    }
  });
});
