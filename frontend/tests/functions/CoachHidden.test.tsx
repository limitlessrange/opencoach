// ADR 0033 E50 (the sentences that promise a week plan, with Weekplan off) and E51 (Instellingen > Coach hides the rows and form
// fields of an off function and sends their stored values back unchanged). Dutch, the product default.
import { act, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { CoachChat } from "@/components/chat/CoachChat";
import { CoachSettings } from "@/components/settings/CoachSettings";
import { SetupView } from "@/components/setup/SetupView";
import { dictionaries, setActiveLang } from "@/lib/i18n";
import { connection, integrations, json, profile, serve, weekResponse, weight, TODAY, type Routes } from "../week/fixtures";
import { functionsAllOn, loadFunctions, withOff } from "./fixtures";
import type { FunctionsView } from "@/lib/api";

vi.mock("next/navigation", () => ({ useRouter: () => ({ push: vi.fn(), replace: vi.fn() }), usePathname: () => "/settings/coach", useSearchParams: () => new URLSearchParams() }));

const W = () => dictionaries.nl.week.words;
const F = () => dictionaries.nl.food.words;
const O = () => dictionaries.nl.onboarding.words;
const V = () => dictionaries.nl.weigh;

beforeEach(() => {
  setActiveLang("nl");
  vi.useFakeTimers({ toFake: ["Date"], now: new Date(`${TODAY}T10:00:00`) });
});
afterEach(() => vi.useRealTimers());

const coachRoutes = (view: FunctionsView, extra: Routes = {}): Routes => ({
  "GET /api/functions": json(view),
  "GET /api/integrations": json(integrations()),
  "GET /api/coach/profile": json(profile({ enabled: false })),
  "GET /api/weight": json(weight()),
  "GET /api/coach/connection": json(connection()),
  ...extra,
});
const dts = () => Array.from(document.querySelectorAll(".cs-dl dt")).map((d) => d.textContent);

describe("E50: Weekplan off, no sentence promises a plan", () => {
  it("Instellingen > Coach: settings.coachNote.offNoPlan replaces settings.coachNote.off, and the unlink note is model.removeNoteNoPlan", async () => {
    serve(coachRoutes(withOff("week")));
    await loadFunctions();
    render(<CoachSettings />);
    expect(await screen.findByText(O()["settings.coachNote.offNoPlan"])).toBeInTheDocument();
    expect(screen.queryByText(W()["settings.coachNote.off"])).not.toBeInTheDocument();
    expect(screen.getByText(O()["model.removeNoteNoPlan"])).toBeInTheDocument();
    expect(screen.queryByText(W()["model.removeNote"])).not.toBeInTheDocument();
  });

  it("the same page with Weekplan on keeps the original sentences", async () => {
    serve(coachRoutes(functionsAllOn()));
    await loadFunctions();
    render(<CoachSettings />);
    expect(await screen.findByText(W()["settings.coachNote.off"])).toBeInTheDocument();
    expect(screen.getByText(W()["model.removeNote"])).toBeInTheDocument();
  });

  it.each([
    ["Weekplan off", withOff("week"), () => O()["settings.coachNote.offNoPlan"]],
    ["Weekplan on", functionsAllOn(), () => W()["settings.coachNote.off"]],
  ])("%s: while the consent card is open the note under Uit | Aan is not drawn; it returns when the card closes", async (_n, view, note) => {
    serve(coachRoutes(view));
    await loadFunctions();
    render(<CoachSettings />);
    expect(await screen.findByText(note())).toBeInTheDocument();
    await userEvent.click(screen.getByRole("radio", { name: W()["coach.on"] }));
    expect(document.querySelector(".ch-optin")).not.toBeNull();
    expect(screen.queryByText(note())).not.toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: dictionaries.nl.week.extra.cancel }));
    expect(screen.getByText(note())).toBeInTheDocument();
  });

  it("the unlink confirm says model.removeNoteNoPlan too", async () => {
    serve(coachRoutes(withOff("week")));
    await loadFunctions();
    render(<CoachSettings />);
    await userEvent.click(await screen.findByRole("button", { name: W()["model.remove"] }));
    expect(screen.getAllByText(O()["model.removeNoteNoPlan"]).length).toBeGreaterThan(0);
    expect(screen.queryByText(W()["model.removeNote"])).not.toBeInTheDocument();
  });

  it("the chat's off state leaves out the plan row (chat.off.week) and the old body", async () => {
    serve({
      ...coachRoutes(withOff("week")),
      "GET /api/coach/messages?limit=30": json({ messages: [], hasMore: false }),
      "GET /api/week": json(weekResponse({ coach: { available: true, enabled: false, providerName: "Google Gemini" } })),
    });
    await loadFunctions();
    render(<CoachChat />);
    expect(await screen.findByText(W()["chat.off.answers"])).toBeInTheDocument();
    expect(screen.queryByText(W()["chat.off.week"])).not.toBeInTheDocument();
    expect(screen.queryByText(W()["chat.offBody"])).not.toBeInTheDocument();
  });

  it("Aan de slag: setup.ledeNoPlan, and the way out is coach.toToday to Vandaag instead of 'Naar je week'", async () => {
    serve({
      ...coachRoutes(withOff("week")),
      "GET /api/setup": json({ steps: [{ id: "COACH_ON", done: false }], show: true }),
      "GET /api/auth/session": json({ authEnabled: true, authenticated: true, user: { username: "u", role: "USER", mustChangePassword: false } }),
    });
    await loadFunctions();
    render(<SetupView />);
    expect(await screen.findByText(O()["setup.ledeNoPlan"])).toBeInTheDocument();
    const out = screen.getByRole("link", { name: O()["coach.toToday"] });
    expect(out).toHaveAttribute("href", "/");
    expect(screen.queryByRole("link", { name: W()["setup.continue"] })).not.toBeInTheDocument();
  });

  it("Aan de slag with Weekplan on keeps 'Naar je week' to /week", async () => {
    serve({
      ...coachRoutes(functionsAllOn()),
      "GET /api/setup": json({ steps: [{ id: "COACH_ON", done: false }], show: true }),
      "GET /api/auth/session": json({ authEnabled: true, authenticated: true, user: { username: "u", role: "USER", mustChangePassword: false } }),
    });
    await loadFunctions();
    render(<SetupView />);
    expect(await screen.findByRole("link", { name: W()["setup.continue"] })).toHaveAttribute("href", "/week");
  });
});

describe("E51: Wat de coach van je weet shows only what the coach still gets", () => {
  const open = async (view: FunctionsView) => {
    serve(coachRoutes(view, { "GET /api/coach/profile": json(profile({ enabled: true, carbGuide: true, weighDays: [1, 3] } as never)) }));
    await loadFunctions();
    render(<CoachSettings />);
    await screen.findByText("Fitter worden");
  };
  const WEEK_ROWS = () => [W()["profile.sessionsPerWeek"], W()["profile.fixedSessions"], W()["profile.times"]];
  const FOOD_ROWS = () => [W()["profile.mealSlots"], W()["profile.dislikes"], F()["profile.carbGuide"]];
  const WEIGHT_ROWS = () => [W()["profile.weightGoal"], V()["profile.weighDays"]];

  it("all on: every row is there", async () => {
    await open(functionsAllOn());
    for (const k of [...WEEK_ROWS(), W()["profile.mealSlots"], W()["profile.dislikes"], W()["profile.weightGoal"], F()["profile.pace"], W()["profile.goal"], W()["profile.notes"]]) expect(dts()).toContain(k);
  });

  it("all on: the rows tested below as 'gone' are really drawn (a missing label would make them pass for nothing)", async () => {
    await open(functionsAllOn());
    for (const k of [...WEEK_ROWS(), ...FOOD_ROWS(), ...WEIGHT_ROWS()]) {
      expect(k, "label word").toBeTruthy();
      expect(dts(), String(k)).toContain(k);
    }
  });

  it("Weekplan off: Trainingen per week, Vaste trainingen and Tijden go", async () => {
    await open(withOff("week"));
    for (const k of WEEK_ROWS()) expect(dts()).not.toContain(k);
    expect(dts()).toContain(W()["profile.mealSlots"]);
  });

  it("Eten off: Maaltijden, Liever niet eten, the carb guide and the Vaste maaltijden group go; the pace row shows the direction only", async () => {
    await open(withOff("food"));
    for (const k of FOOD_ROWS()) expect(dts()).not.toContain(k);
    expect(screen.queryByText(F()["fixedMeal.title"])).not.toBeInTheDocument();
    const pace = Array.from(document.querySelectorAll(".cs-dl > div")).find((d) => d.querySelector("dt")?.textContent === F()["profile.pace"]);
    expect(pace?.querySelector("dd")?.textContent).toBe(F()["profile.direction.short.LOSE"]);
  });

  it("Gewicht off: Streefgewicht and Weegdagen go", async () => {
    await open(withOff("weight"));
    for (const k of WEIGHT_ROWS()) expect(dts()).not.toContain(k);
    expect(dts()).toContain(F()["profile.pace"]); // Eten is on
  });

  it("Eten and Gewicht off: the pace row goes too; Wat je wilt bereiken and Verder nog always stay", async () => {
    await open(withOff("food", "weight"));
    expect(dts()).not.toContain(F()["profile.pace"]);
    expect(dts()).toContain(W()["profile.goal"]);
    expect(dts()).toContain(W()["profile.notes"]);
  });

  it("the form has no field of an off function, and its save sends their stored values unchanged", async () => {
    const stored = profile({ enabled: true, dislikes: "  Champignons ", fixedSessions: [], weightGoalKg: 80.25, mealSlots: ["LUNCH", "DINNER"] });
    const put = vi.fn((b: unknown) => json(b));
    const fetch = serve(coachRoutes(withOff("week", "food", "weight"), { "GET /api/coach/profile": json(stored), "PUT /api/coach/profile": put }));
    await loadFunctions();
    render(<CoachSettings />);
    await userEvent.click(await screen.findByRole("button", { name: "Aanpassen" }));
    expect(screen.queryByLabelText(W()["profile.weightGoal"])).not.toBeInTheDocument();
    expect(screen.queryByLabelText(W()["profile.sessionsPerWeek"])).not.toBeInTheDocument();
    expect(screen.queryByLabelText(W()["profile.earliest"])).not.toBeInTheDocument();
    expect(screen.queryByText(W()["profile.mealSlots"])).not.toBeInTheDocument();
    expect(screen.queryByLabelText(W()["profile.dislikes"], { selector: "textarea" })).not.toBeInTheDocument();
    const notes = screen.getByLabelText(W()["profile.notes"]);
    await userEvent.type(notes, "Nieuw");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    await act(async () => undefined);
    const body = JSON.parse(String((fetch.mock.calls.find((c) => (c[1] as RequestInit | undefined)?.method === "PUT")?.[1] as RequestInit).body));
    expect(body).toMatchObject({ notes: "Nieuw", dislikes: "  Champignons ", weightGoalKg: 80.25, weightGoalDate: "2027-05-01", sessionsPerWeek: 4, earliest: "06:30", latestEnd: "21:30", bufferMinutes: 30, mealSlots: ["LUNCH", "DINNER"] });
    expect("weighDays" in body).toBe(false); // absent keeps
    expect(put).toHaveBeenCalledTimes(1);
  });
});
