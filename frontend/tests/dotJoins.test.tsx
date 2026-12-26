// #281/#312: a visible line never starts with "· " and a dot never stands alone: a no-break space before every dot, the ordinary
// space after it. Each test names one place on Vandaag, Week or Dagen; spoken labels keep their ordinary spaces.
import { readFileSync } from "node:fs";
import { join } from "node:path";
import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { DayBodyRows } from "@/components/dashboard/DayBody";
import { DayWorkoutRows } from "@/components/dashboard/DayWorkouts";
import { YourMorning } from "@/components/dashboard/YourMorning";
import { GarminConnectionCard } from "@/components/GarminConnectionCard";
import { PreviewSyncContext, WeekStrip } from "@/components/onboarding/WeekStrip";
import { AllNumbersView } from "@/components/status/AllNumbersView";
import { Answers, SpotRows } from "@/components/status/Answers";
import { CoachNoteCard } from "@/components/status/CoachNoteCard";
import { SeenCard } from "@/components/status/SeenCard";
import { SpotView } from "@/components/status/SpotView";
import { TopLine } from "@/components/status/SyncControl";
import { TodayView } from "@/components/status/TodayView";
import { VerloopView } from "@/components/status/VerloopView";
import { WeekView as StatusWeekView } from "@/components/status/WeekView";
import { DayCharts } from "@/components/v2/DayCharts";
import { MealLine, WeighLine, WorkoutRow } from "@/components/week/Day";
import { ProposalCard } from "@/components/week/ProposalCard";
import { DraftDoor, plannedRow } from "@/components/week/TodayPlan";
import { WeekView } from "@/components/week/WeekView";
import { WeightRow } from "@/components/week/WeightRow";
import { WorkoutDetailView } from "@/components/workouts/WorkoutDetailView";
import type { Backfill, SyncStatus } from "@/lib/api";
import { setActiveLang } from "@/lib/i18n";
import { fitRows, localTime } from "@/lib/status";
import { T } from "@/lib/i18n";
import { checkinDone } from "./fixtures/checkin";
import { dashboardOk, youVsGarmin14 } from "./fixtures/dashboard";
import { history } from "./fixtures/history";
import * as f from "./fixtures/status";
import { workoutDetail } from "./fixtures/workouts";
import { openToday } from "./ui/openToday";
import { json, plan, proposal, serve, weekResponse, weight, workout, integrations, profile, nextWeek } from "./week/fixtures";

vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), push: vi.fn() }),
  usePathname: () => "/",
  useSearchParams: () => new URLSearchParams(),
}));

beforeEach(() => {
  setActiveLang("nl");
  openToday();
});
afterEach(() => {
  vi.useRealTimers();
  vi.unstubAllGlobals();
});

/** Every " · " of the node: the dot is preceded by a no-break space and followed by an ordinary one; there is at least one. */
function joined(el: Element | null | undefined) {
  const text = el?.textContent ?? "";
  expect(text).toContain("·");
  expect(text).not.toMatch(/ ·/); // an ordinary space before a dot could end the line, and the next would start with "·"
  expect(text.match(/·/g)?.length).toBe(text.match(/\u00a0·( |$)/g)?.length ?? 0);
}

describe("Week: the day's lines", () => {
  const meal = { id: 1, slot: "DINNER" as const, recipeId: "r", recipeName: "Soep", servings: 2, kcalPerServing: 540, mealieStatus: "FAILED" as const };

  it("MealLine, a planned meal, the failed part too", () => {
    const { container } = render(<MealLine meal={meal} />);
    joined(container.querySelector(".wk-meal"));
    joined(container.querySelector(".wk-meal-bad"));
  });

  it("MealLine, a fixed meal and its note", () => {
    const { container } = render(<MealLine meal={{ id: null, fixed: true, fixedMealId: "1", slot: "LUNCH", recipeId: null, recipeName: "Kwark", kcal: 300 }} />);
    joined(container.querySelector(".wk-meal"));
    joined(container.querySelector(".wk-meal-fixed"));
  });

  it("WeighLine", () => {
    const { container } = render(<WeighLine state="PLANNED" />);
    joined(container.querySelector(".wk-weigh"));
  });

  it("the 'not saved · Opnieuw' line of the status track", async () => {
    serve({ "PATCH /api/week/items/7": json({ code: "X" }, 500) });
    const item = workout({ id: 7, occurrenceId: null, activityId: null });
    const { container } = render(<WorkoutRow item={item} fallback={false} accepted today={f.DATE} date={f.DATE} startOpen onChanged={() => {}} />);
    await userEvent.click(screen.getByRole("radio", { name: "Overgeslagen" }));
    await waitFor(() => expect(container.querySelector(".wk-fail")).not.toBeNull());
    expect(container.querySelector(".wk-fail")?.firstChild?.textContent).toMatch(/\u00a0· $/);
  });

  it("the Week page: eyebrow, the two doors", async () => {
    serve({
      "GET /api/week": json(weekResponse({ view: "NONE", accepted: null })),
      "GET /api/week?week=2026-W50": json(nextWeek()),
      "GET /api/coach/profile": json(profile({ sessionsPerWeek: 4 })),
      "GET /api/integrations": json(integrations({ calendar: { ...integrations().calendar }, mealie: { ...integrations().mealie, configured: false } })),
    });
    const { container } = render(<WeekView />);
    await waitFor(() => expect(container.querySelectorAll(".v4-door small")).toHaveLength(2));
    joined(container.querySelector(".wk-eyebrow"));
    const [coach, links] = Array.from(container.querySelectorAll(".v4-door small"));
    joined(coach);
    joined(links);
  });

  it("the weight row's foot", async () => {
    serve({ "GET /api/weight": json(weight()) });
    const { container } = render(<WeightRow />);
    await waitFor(() => expect(container.querySelector(".wk-weight-foot")).not.toBeNull());
    joined(container.querySelector(".wk-weight-foot"));
  });

  it("the proposal card's new and old lines", () => {
    const near = proposal({ workout: { date: f.DATE, start: "19:30", kind: "BASKETBALL", title: "Basketbal", intensity: "HARD", minutes: 90 }, change: { intensity: "NORMAL", minutes: 60, kind: null, start: null, rest: false } });
    const { container } = render(<ProposalCard entry={{ proposal: near, result: null }} today={f.DATE} showDay onDecide={() => {}} onWeek={() => {}} />);
    joined(container.querySelector(".wk-prop-new"));
    joined(container.querySelector(".wk-prop-instead"));
  });
});

describe("Vandaag", () => {
  it("Je lijf: a spot row breaks only after a dot", () => {
    const { container } = render(<SpotRows spots={[f.knee]} />);
    joined(container.querySelector(".v3-spot-t"));
  });

  it("the check-in's spot question", async () => {
    serve({ "GET /api/status": json(f.morning), "GET /api/home": json(f.homeFor(f.morning)), "GET /api/week": json(weekResponse()) });
    const { container } = render(<TodayView />);
    await screen.findByRole("heading", { level: 1 });
    const more = container.querySelector(".v5-feel-spots") as HTMLElement | null;
    if (more) await userEvent.click(more);
    await waitFor(() => expect(container.querySelector(".v4-q-d")).not.toBeNull());
    joined(container.querySelector(".v4-q-d"));
  });

  it("the check-in's saved line", async () => {
    // without an open spot the long saved line is drawn (with one it is the short "Opgeslagen")
    const s = { ...f.morning, recovery: { ...f.morning.recovery, spots: [] } };
    serve({ "GET /api/status": json(s), "GET /api/home": json(f.homeFor(s)), "GET /api/week": json(weekResponse()), "PUT /api/checkin/today": json({ date: f.DATE, energy: 4, updatedAt: "2026-11-22T07:00:00Z" }) });
    const { container } = render(<TodayView />);
    await screen.findByRole("heading", { level: 1 });
    await userEvent.click(within(container.querySelector(".v4-check") as HTMLElement).getByRole("radio", { name: "Fris" }));
    await waitFor(() => expect(container.querySelector(".v5-feel-st .v4-saved-in")?.textContent).toContain("·"));
    joined(container.querySelector(".v5-feel-st"));
  });

  it("the answered check-in line 'Meegenomen · …'", async () => {
    const s = { ...f.morning, recovery: { ...f.morning.recovery, spots: [] } };
    serve({ "GET /api/status": json(s), "GET /api/home": json(f.homeFor(s)), "GET /api/week": json(weekResponse()), "PUT /api/checkin/today": json({ date: f.DATE, energy: 3, updatedAt: "2026-11-22T07:00:00Z" }) });
    const { container } = render(<TodayView />);
    await screen.findByRole("heading", { level: 1 });
    await userEvent.click(within(container.querySelector(".v4-check") as HTMLElement).getByRole("radio", { name: "Oké" }));
    // "Meegenomen" comes with the re-read, 1,2 s after the last tap
    await waitFor(() => expect(container.querySelector(".v4-taken")).not.toBeNull(), { timeout: 4000 });
    joined(container.querySelector(".v4-taken"));
  });

  it("wide: the other recovery numbers under Herstel", () => {
    const { container } = render(<Answers s={f.morning} />);
    joined(container.querySelector('.v4-group[data-domain="RECOVERY"] .v4-extra'));
  });

  it("the flow's preview: the example plan row", async () => {
    serve({ "GET /api/status": json(f.morning), "GET /api/home": json(f.homeFor(f.morning)), "GET /api/week": json(weekResponse({ accepted: null, acceptedToday: [] })) });
    const { container } = render(
      <PreviewSyncContext.Provider value={{ status: null }}>
        <TodayView />
      </PreviewSyncContext.Provider>,
    );
    await waitFor(() => expect(container.querySelector(".v5-plan")).not.toBeNull());
    joined(container.querySelector(".v5-plan"));
  });

  it("the plan row's stair line and the draft door", () => {
    const week = weekResponse({ accepted: plan(), acceptedToday: [workout({ fixed: true })] });
    const w = ((key: string, vars?: Record<string, string>) => (key === "workout.line" ? `${vars?.intensity} · ${vars?.minutes} · vast` : key)) as Parameters<typeof plannedRow>[0];
    const rest = plannedRow(w, week)?.workouts?.[0]?.rest ?? "";
    expect(rest).toContain("·");
    expect(rest).not.toMatch(/ ·/);
    const draft = weekResponse({ view: "DRAFT", draft: plan({ status: "DRAFT" }) });
    const { container } = render(<DraftDoor week={draft} next={null} />);
    joined(container.querySelector("b"));
  });

  it("'Al bekend' of a night that is not in yet", () => {
    const rows = fitRows(T().status, f.nightPending);
    const parts = rows[0].rich.filter((p): p is string => typeof p === "string" && p.includes("·"));
    expect(parts).toEqual(["\u00a0· "]);
  });

  it("the coach note's eyebrow", () => {
    const { container } = render(<CoachNoteCard text="x" writtenAt="2026-12-01T06:40:00Z" />);
    joined(container.querySelector(".cn-eyebrow"));
  });

  it("Bij jou gezien: the meta line", () => {
    const { container } = render(<SeenCard effect={f.morning.effectOfTheDay!} />);
    joined(container.querySelector(".v3-seen-meta"));
  });

  it("the first-sync strip", () => {
    const backfill: Backfill = { active: true, complete: false, daysIn: 40, daysPlanned: 180, daysWithData: 20, normalNeeds: 14 } as Backfill;
    const status: SyncStatus = { enabled: true, disabledReason: null, running: true, lastRun: null, streams: [], backfill };
    const { container } = render(<WeekStrip mode="CONNECTED" where="flow" status={status} />);
    joined(container.querySelector(".ob-strip-line"));
  });

  it("a failed refresh: the age stays one unit on the next line, the labels keep their text", async () => {
    vi.stubGlobal("fetch", vi.fn(() => Promise.resolve(json({ code: "X" }, 500))));
    const at = "2026-12-08T06:12:00Z";
    const { container } = render(<TopLine s={{ date: "2026-12-08", lastSyncedAt: at }} onSynced={async () => true} />);
    await userEvent.click(screen.getByRole("button", { name: /Nu ophalen/ }));
    await waitFor(() => expect(container.querySelector(".v4-sync-when")).not.toBeNull());
    expect(container.querySelector(".v4-sync-when")?.textContent).toBe(`Bijgewerkt ${localTime(at)}`);
    joined(container.querySelector(".v4-sync span"));
    expect(screen.getByRole("button", { name: /Nu ophalen/ }).getAttribute("aria-label")).toBe(`Ophalen lukte niet · Bijgewerkt ${localTime(at)}. Nu ophalen`);
    const css = readFileSync(join(__dirname, "../components/status/status.css"), "utf8");
    expect(css).toMatch(/\.v4-sync-when \{ display: inline-block; \}/);
  });
});

describe("the pages behind Vandaag and Verloop, whole", () => {
  const ready = () => waitFor(() => expect(document.querySelector("[data-state=ready]")).not.toBeNull());
  const status = { "GET /api/status": json(f.morning), "GET /api/home": json(f.homeFor(f.morning)) };

  it("Alle cijfers", async () => {
    serve(status);
    const { container } = render(<AllNumbersView />);
    await ready();
    expect(container.querySelector(".v3-row-nt")?.textContent).toMatch(/\u00a0· \d/);
    joined(container);
  });

  it("the weekly verdict", async () => {
    serve(status);
    const { container } = render(<StatusWeekView />);
    await ready();
    container.querySelectorAll(".ui-sr").forEach((e) => e.remove()); // spoken, never drawn
    joined(container);
  });

  it("the spot page; its mark and its text are two parts, so the mark never stands alone above the text", async () => {
    serve({ ...status, "GET /api/healing/gastrocnemius-right": json(f.healingCalf) });
    const { container } = render(<SpotView part="gastrocnemius-right" />);
    await ready();
    joined(container.querySelector(".v3-eyebrow2"));
    expect(container.querySelector(".v3-eyebrow2")?.childNodes).toHaveLength(2);
    joined(container);
  });

  it("a workout's page: the line under its name", async () => {
    vi.stubGlobal("fetch", vi.fn(() => Promise.resolve(new Response(JSON.stringify(workoutDetail)))));
    const { container } = render(<WorkoutDetailView id="1" />);
    await ready();
    joined(container.querySelector(".wd-recap"));
    expect(container.querySelector(".wd-recap")?.childNodes).toHaveLength(2);
  });

  it("Verloop: the two section titles and the weeks", async () => {
    serve({ ...status, "GET /api/history?days=28": json(history(28)) });
    const { container } = render(<VerloopView />);
    await ready();
    const titles = Array.from(container.querySelectorAll("h2")).filter((h) => h.textContent?.includes("·"));
    expect(titles.length).toBeGreaterThan(1);
    titles.forEach(joined);
    const weeks = container.querySelectorAll(".v3-wk");
    expect(weeks.length).toBeGreaterThan(1);
    weeks.forEach(joined);
  });

  it("Instellingen: the line of the Garmin link", async () => {
    const conn = { state: "CONNECTED", source: "KEY_FILE", managedByEnvironment: false, keySetAt: "2026-11-01T10:00:00Z", expiresOn: "2027-02-01", daysUntilExpiry: 75, rejectedAt: null, rejectedReason: null };
    vi.stubGlobal("fetch", vi.fn(() => Promise.resolve(new Response(JSON.stringify(conn)))));
    const { container } = render(<GarminConnectionCard onChanged={() => {}} />);
    await waitFor(() => expect(container.querySelector(".settingsStatusLine")).not.toBeNull());
    joined(container.querySelector(".settingsStatusLine"));
  });
});

describe("Dagen", () => {
  it("a workout row of that day", () => {
    const workouts = [{ id: 1, name: "Stub walk", typeKey: "walking", startTimeLocal: "2026-11-22T07:40:00", durationSeconds: 1200 }];
    const { container } = render(<ul>{<DayWorkoutRows workouts={workouts as never} />}</ul>);
    joined(container.querySelector(".ui-sub"));
  });

  it("a body entry of that day", () => {
    const entries = [{ part: "knee-left", kind: "SORE", severity: "MODERATE", answer: "SAME" }];
    const { container } = render(<ul><DayBodyRows entries={entries as never} /></ul>);
    joined(container.querySelector(".dayBodyList .ui-sub"));
  });

  it("Jouw ochtend: the energy and the saved time", () => {
    const { container } = render(<YourMorning day={{ ...dashboardOk, checkin: { ...checkinDone, date: "2026-11-19" }, youVsGarmin: youVsGarmin14() }} isToday />);
    const line = container.querySelector(".ciResult .ui-sub");
    expect(line?.textContent).toMatch(/\u00a0· /);
    expect(line?.textContent).not.toMatch(/ ·/);
  });

  it("the two section titles of the charts", async () => {
    vi.stubGlobal("fetch", vi.fn(() => Promise.resolve(json(history(28)))));
    const { container } = render(<DayCharts focusDate={null} />);
    await waitFor(() => expect(container.querySelectorAll("h2").length).toBeGreaterThan(1));
    const titles = Array.from(container.querySelectorAll("h2")).filter((h) => h.textContent?.includes("·"));
    expect(titles).toHaveLength(2);
    titles.forEach(joined);
  });

  it("the 'last synced' readout may take two lines in the header instead of running over the next-day circle", () => {
    const css = readFileSync(join(__dirname, "../components/dashboard/day.css"), "utf8");
    expect(css).toMatch(/\.dp-meta \.syncLine \{ white-space: normal; text-align: right; text-wrap: balance; \}/);
  });
});
