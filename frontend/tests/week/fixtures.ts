import type {
  CoachConnection,
  CoachProfile,
  CoachProposal,
  Integrations,
  PlannedWorkout,
  Weight,
  WeekDay,
  WeekPlanInfo,
  WeekResponse,
} from "@/lib/api";
import { vi } from "vitest";

export const json = (b: unknown, status = 200) => new Response(JSON.stringify(b), { status, headers: { "content-type": "application/json" } });
export const empty = (status: number) => new Response(null, { status });
export const problem = (status: number, code: string) => json({ code }, status);

/** Handler per "METHOD /path": a Response, an Error (network failure) or a function of the parsed body (a promise = an answer that comes later). */
export type Route = Response | Error | ((body: unknown, path: string) => Response | Error | Promise<Response>);
export type Routes = Record<string, Route>;

/** Stubs fetch with a route table; unknown routes are 404 NOT_MOCKED. Returns the mock; `calls()` lists "METHOD path". */
export function serve(routes: Routes) {
  const fn = vi.fn((path: string, init?: RequestInit) => {
    const method = init?.method ?? "GET";
    const body = init?.body ? JSON.parse(String(init.body)) : undefined;
    const hit = routes[`${method} ${path}`];
    const r = typeof hit === "function" ? hit(body, path) : (hit ?? json({ code: "NOT_MOCKED" }, 404));
    // a Response can be read once: hand out a copy
    const out = r instanceof Response ? r.clone() : r;
    return out instanceof Error ? Promise.reject(out) : Promise.resolve(out);
  });
  vi.stubGlobal("fetch", fn);
  return Object.assign(fn, { calls: () => fn.mock.calls.map((c) => `${(c[1] as RequestInit | undefined)?.method ?? "GET"} ${c[0]}`) });
}

export const TODAY = "2026-12-01";
export const DATES = ["2026-11-30", "2026-12-01", "2026-12-02", "2026-12-03", "2026-12-04", "2026-12-05", "2026-12-06"];

export const workout = (over: Partial<PlannedWorkout> = {}): PlannedWorkout => ({
  id: 81,
  occurrenceId: null,
  kind: "STRENGTH",
  title: "Kracht bovenlichaam",
  intensity: "NORMAL",
  start: "07:00",
  minutes: 45,
  why: "Je herstel is goed.",
  status: "PLANNED",
  adjustedBy: [],
  activityId: null,
  fixed: false,
  statusManual: false,
  workoutId: null,
  ...over,
});

export const day = (date: string, over: Partial<WeekDay> = {}): WeekDay => ({
  date,
  busy: [],
  allDayBusy: false,
  workouts: [],
  meals: [],
  checkinEnergy: null,
  callLevel: null,
  ...over,
});

export const plan = (over: Partial<WeekPlanInfo> = {}): WeekPlanInfo => ({
  id: 12,
  status: "ACCEPTED",
  source: "MODEL",
  focus: "Twee keer kracht, basketbal op dinsdag.",
  createdAt: "2026-11-29T17:00:02Z",
  mealieSync: "NONE",
  fallbackReason: null,
  ...over,
});

export const proposal = (over: Partial<CoachProposal> = {}): CoachProposal => ({
  id: 7,
  workoutId: 82,
  trigger: "T3",
  status: "OPEN",
  source: "MODEL",
  change: { intensity: "EASY", kind: null, start: null, minutes: 30, rest: false },
  why: "Je gaf aan weinig energie te hebben.",
  createdAt: "2026-12-01T06:40:00Z",
  workout: { date: TODAY, start: "19:30", kind: "BASKETBALL", title: "Basketbal", intensity: "HARD", minutes: 90 },
  ...over,
});

const baseDays = (): WeekDay[] =>
  DATES.map((d) =>
    d === "2026-11-30"
      ? day(d, { checkinEnergy: 3, workouts: [workout({ id: 80, status: "DONE", activityId: 555, start: "07:00" })] })
      : d === TODAY
        ? day(d, {
            callLevel: "EASY",
            busy: [{ start: "09:00", end: "17:30" }],
            workouts: [workout({ id: 82, kind: "BASKETBALL", title: "Basketbal", intensity: "HARD", start: "19:30", minutes: 90, fixed: true, why: "Je vaste training." })],
            meals: [{ id: 40, slot: "DINNER", recipeId: "r1", recipeName: "Linzensoep", servings: 2, kcalPerServing: null, mealieStatus: "NONE" }],
          })
        : day(d),
  );

export const weekResponse = (over: Partial<WeekResponse> = {}): WeekResponse => ({
  week: "2026-W49",
  from: "2026-11-30",
  to: "2026-12-06",
  view: "ACCEPTED",
  accepted: plan(),
  draft: null,
  days: baseDays(),
  proposals: [],
  acceptedToday: [],
  coach: { available: true, enabled: true, providerName: "Google Gemini" },
  ...over,
});

export const nextWeek = (over: Partial<WeekResponse> = {}): WeekResponse =>
  weekResponse({
    week: "2026-W50",
    from: "2026-12-07",
    to: "2026-12-13",
    view: "NONE",
    accepted: null,
    days: ["2026-12-07", "2026-12-08", "2026-12-09", "2026-12-10", "2026-12-11", "2026-12-12", "2026-12-13"].map((d) => day(d)),
    ...over,
  });

/** The ADR 0023 fields of an ICS feed (spread into a feed literal). */
export const ICS = { kind: "ICS", stale: false, installId: null } as const;

export const integrations = (over: Partial<Integrations> = {}): Integrations => ({
  secretsReady: true,
  calendar: { feeds: [{ ...ICS, id: 3, label: "Werk", status: "OK", errorCode: null, lastFetchedAt: "2026-11-29T09:30:00" }] },
  mealie: { configured: true, baseUrl: "http://mealie:9000", status: "OK", errorCode: null, recipeCount: 124, lastFetchedAt: "2026-11-29T06:00:00" },
  coach: { provider: "openai-compatible", available: true, enabled: true, providerName: "Google Gemini" },
  ...over,
});

export const weight = (over: Partial<Weight> = {}): Weight => ({
  latestKg: 84.2,
  latestDate: "2026-11-28",
  avg7Kg: 84.5,
  changePerWeekKg: -0.35,
  goalKg: 80,
  goalSource: "GARMIN",
  garminGoalKg: 80,
  // R35: the server's two keys, for the numbers above; a test that changes latestKg or goalKg states its own (nothing is derived here)
  toGoalKg: 4.2,
  goalReached: false,
  points: [
    { date: "2026-11-20", kg: 85.1, avg7Kg: 85.0 },
    { date: "2026-11-24", kg: 84.8, avg7Kg: 84.8 },
    { date: "2026-11-28", kg: 84.2, avg7Kg: 84.5 },
  ],
  ...over,
});

export const profile = (over: Partial<CoachProfile> = {}): CoachProfile => ({
  enabled: true,
  intakeDone: true,
  goalText: "Fitter worden",
  weightGoalKg: 80,
  weightGoalDate: "2027-05-01",
  sessionsPerWeek: 4,
  fixedSessions: [{ weekday: "TUESDAY", start: "19:30", minutes: 90, kind: "BASKETBALL", intensity: "HARD", title: "Basketbal", workoutId: null }],
  earliest: "06:30",
  latestEnd: "21:30",
  bufferMinutes: 30,
  mealSlots: ["DINNER"],
  dislikes: "Champignons",
  notes: "",
  language: "nl",
  setupDismissedAt: null,
  weightDirection: "LOSE",
  weightPaceKgPerWeek: 0.5,
  fixedMeals: [],
  ...over,
});

export const NO_WEIGHT: Weight = { latestKg: null, latestDate: null, avg7Kg: null, changePerWeekKg: null, goalKg: null, goalSource: null, garminGoalKg: null, toGoalKg: null, goalReached: null, points: [] };

/** textContent with no-break spaces read as plain spaces (units and ranges never break, ADR 0021 section 10 notes). */
/** A getByText matcher on the plain text of a leaf element (the range keeps a word joiner that the default normalizer keeps). */
export const byPlain = (text: string) => (_: string, el: Element | null): boolean => !!el && el.children.length === 0 && plain(el.textContent) === text;

export const plain = (s: string | null | undefined): string => (s ?? "").replace(/⁠/g, "").replace(/ /g, " ");

export const connection = (over: Partial<CoachConnection> = {}): CoachConnection => ({
  provider: "openai-compatible",
  baseUrl: "https://generativelanguage.googleapis.com/v1beta/openai/",
  model: "gemini-2.5-flash",
  fallbackModel: null,
  providerName: "Google Gemini",
  apiKeySet: true,
  structuredOutput: true,
  managedBy: "UI",
  lastCheck: { ok: true, at: "2026-12-01T10:30:00", errorCode: null },
  // ADR 0043 section 5: gemini-2.5-flash is not in the price table, so a linked connection without a recorded call is an estimate with no price
  price: null,
  cost: { basis: "ESTIMATE", state: "UNKNOWN_PRICE", eurPerMonth: null, days: null, calls: null, priceSource: null, inputUsdPerMillion: null, outputUsdPerMillion: null, pricesAsOf: "2026-12-13", usdToEur: 0.9242 },
  ...over,
});
export const NO_CONNECTION: CoachConnection = { provider: "none", baseUrl: null, model: null, fallbackModel: null, providerName: null, apiKeySet: false, structuredOutput: true, managedBy: null, lastCheck: null, price: null, cost: null };
