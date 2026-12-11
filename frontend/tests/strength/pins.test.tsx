// Batch 5 / B19: ADR 0015 K14-K17 + design D86. Pinned lifts first on Kracht with the estimated max and the best set of the last
// five sessions; the exercise page has the pin switch and "geschat max" per session. Words: ADR 0015 K17 (verbatim, no parity table).
import { fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { ExerciseView } from "@/components/strength/ExerciseView";
import { StrengthView } from "@/components/strength/StrengthView";
import type { Strength, StrengthExercise, StrengthExerciseSummary, StrengthRecentSet } from "@/lib/api";
import { dictionaries, setActiveLang } from "@/lib/i18n";
import { recentLine, recentSpoken, splitPinned } from "@/lib/strength";
import { fixtures, json, problem, stubFetch, writes } from "./helpers";

vi.mock("next/navigation", () => ({ usePathname: () => "/workouts/strength", useRouter: () => ({ push: vi.fn(), replace: vi.fn() }) }));
afterEach(() => setActiveLang("en"));

const KEY = "BENCH_PRESS.DUMBBELL_BENCH_PRESS";
const PIN = `/api/strength/exercises/${KEY}/pin`;
const nl = dictionaries.nl.strength;
const en = dictionaries.en.strength;
const n = (s: string | null | undefined) => (s ?? "").replace(/ /g, " ");

const set = (date: string, kg: number | null, reps: number, e1rmKg: number | null, id = 1): StrengthRecentSet => ({ date, activityId: id, kg, reps, e1rmKg });
const BENCH_RECENT = [
  set("2026-10-24", 18, 9, 23.5, 1),
  set("2026-10-31", 18, 10, 24, 2),
  set("2026-11-07", 20, 6, 24, 3),
  set("2026-11-14", 17.5, 12, 24.5, 4),
  set("2026-11-21", 18, 12, 25, 5),
];
const summary = (over: Partial<StrengthExerciseSummary>): StrengthExerciseSummary => ({ ...fixtures.overview.exercises[0], pinned: false, e1rmKg: null, recent: [], ...over });
const overview = (exercises: StrengthExerciseSummary[]): Strength => ({ advice: [], exercises });
/** What an older server sends: the real fixture without the B19 fields. */
const oldOverview = (): Strength => ({
  ...fixtures.overview,
  exercises: fixtures.overview.exercises.map((e) => ({ ...e, pinned: undefined, e1rmKg: undefined, recent: undefined }) as unknown as StrengthExerciseSummary),
});
const bench = summary({ pinned: true, e1rmKg: 25, recent: BENCH_RECENT });
const pushUp = summary({ exerciseKey: "PUSH_UP", category: "PUSH_UP", exerciseName: null, topKg: null, pinned: true, recent: [set("2026-11-16", null, 18, null, 6), set("2026-11-19", null, 20, null, 7)] });
const row = summary({ exerciseKey: "ROW.DUMBBELL_ROW", category: "ROW", exerciseName: "DUMBBELL_ROW", e1rmKg: 31 });
const plank = summary({ exerciseKey: "PLANK", category: "PLANK", exerciseName: null, topKg: null });

describe("recent line and estimate (K17)", () => {
  it("each best set as 'kg × reps', oldest to newest, with the unit kept to its number and the dot to the part before it", () => {
    setActiveLang("nl");
    const line = recentLine(nl, BENCH_RECENT);
    expect(n(line)).toBe("18 kg × 9 · 18 kg × 10 · 20 kg × 6 · 17,5 kg × 12 · 18 kg × 12");
    expect(line).toBe("18 kg × 9 · 18 kg × 10 · 20 kg × 6 · 17,5 kg × 12 · 18 kg × 12");
    expect(line).not.toMatch(/ ·/);
  });

  it("a bodyweight set is 'Eigen gewicht × reps', never 0 kg", () => {
    setActiveLang("nl");
    expect(n(recentLine(nl, [set("2026-11-16", null, 18, null), set("2026-11-19", null, 20, null)]))).toBe("Eigen gewicht × 18 · Eigen gewicht × 20");
    expect(n(recentLine(en, [set("2026-11-16", null, 18, null)]))).toBe("Bodyweight × 18");
  });

  it("is spoken as 'Laatste n trainingen: …' with commas, a single training with the row recent.spokenOne", () => {
    setActiveLang("nl");
    expect(n(recentSpoken(nl, BENCH_RECENT))).toBe("Laatste 5 trainingen: 18 kg × 9, 18 kg × 10, 20 kg × 6, 17,5 kg × 12, 18 kg × 12.");
    expect(n(recentSpoken(en, BENCH_RECENT.slice(0, 2)))).toBe("Last 2 workouts: 18 kg × 9, 18 kg × 10.");
    expect(n(recentSpoken(nl, [BENCH_RECENT[0]]))).toBe("Laatste training: 18 kg × 9.");
    expect(n(recentSpoken(en, [BENCH_RECENT[0]]))).toBe("Last workout: 18 kg × 9.");
    expect(recentSpoken(nl, [])).toBe("");
    expect(recentLine(nl, undefined)).toBe("");
  });

  it("the words, verbatim in Dutch and English", () => {
    expect([nl.pinned.title, nl.pin.toggle, nl.pin.limit, n(nl.e1rm.value("92,5")), nl.e1rm.explain, nl.recent.spoken(3, "A, B, C")]).toEqual([
      "Vastgezet",
      "Vastzetten bovenaan Kracht",
      "Je kunt 5 oefeningen vastzetten. Maak er eerst een los.",
      "geschat max 92,5 kg",
      "Geschat max: wat je volgens je beste set één keer zou kunnen tillen.",
      "Laatste 3 trainingen: A, B, C.",
    ]);
    expect([en.pinned.title, en.pin.toggle, en.pin.limit, n(en.e1rm.value("92.5")), en.e1rm.explain, en.recent.spoken(3, "A, B, C")]).toEqual([
      "Pinned",
      "Pin to the top of Strength",
      "You can pin 5 exercises. Unpin one first.",
      "est. max 92.5 kg",
      "Estimated max: what your best set suggests you could lift once.",
      "Last 3 workouts: A, B, C.",
    ]);
  });

  it("splits pinned from the rest in the served order; an older server (no field) has nothing pinned", () => {
    const { pinned, rest } = splitPinned([bench, row, pushUp, plank]);
    expect(pinned.map((e) => e.exerciseKey)).toEqual([KEY, "PUSH_UP"]);
    expect(rest.map((e) => e.exerciseKey)).toEqual(["ROW.DUMBBELL_ROW", "PLANK"]);
    expect(splitPinned(oldOverview().exercises).pinned).toEqual([]);
  });
});

describe("Kracht: Vastgezet", () => {
  it("shows the pinned lifts first with the estimate and the recent line, and does not repeat them under Oefeningen", async () => {
    setActiveLang("nl");
    stubFetch(() => json(overview([bench, pushUp, row, plank])));
    render(<StrengthView />);
    const pins = await screen.findByRole("list", { name: "Vastgezet" });
    expect(screen.getByRole("heading", { level: 2, name: "Vastgezet" })).toBeInTheDocument();
    const rows = within(pins).getAllByRole("link");
    expect(rows.map((r) => r.getAttribute("href"))).toEqual([`/workouts/strength/${KEY}`, "/workouts/strength/PUSH_UP"]);
    expect(n(rows[0].querySelector(".kr-pin-max")?.textContent)).toBe("geschat max 25 kg");
    expect(n(rows[0].querySelector(".kr-pin-recent")?.textContent)).toBe("18 kg × 9 · 18 kg × 10 · 20 kg × 6 · 17,5 kg × 12 · 18 kg × 12");
    expect(n(rows[0].getAttribute("aria-label"))).toBe("Dumbbell bench press, geschat max 25 kg. Laatste 5 trainingen: 18 kg × 9, 18 kg × 10, 20 kg × 6, 17,5 kg × 12, 18 kg × 12.");
    // a bodyweight lift has no estimate, fewer than five sessions read as many as there are
    expect(rows[1].querySelector(".kr-pin-max")).toBeNull();
    expect(n(rows[1].querySelector(".kr-pin-recent")?.textContent)).toBe("Eigen gewicht × 18 · Eigen gewicht × 20");
    expect(n(rows[1].getAttribute("aria-label"))).toBe("Push-up. Laatste 2 trainingen: Eigen gewicht × 18, Eigen gewicht × 20.");
    // the list below holds only the others
    const list = within(screen.getByRole("list", { name: "Oefeningen" })).getAllByRole("link");
    expect(list.map((r) => r.getAttribute("href"))).toEqual(["/workouts/strength/ROW.DUMBBELL_ROW", "/workouts/strength/PLANK"]);
    // above the exercise list
    expect(pins.compareDocumentPosition(screen.getByRole("list", { name: "Oefeningen" })) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
  });

  it("has no Vastgezet section when nothing is pinned, and no empty Oefeningen when everything is", async () => {
    setActiveLang("nl");
    stubFetch(() => json(oldOverview()));
    const first = render(<StrengthView />);
    await screen.findByRole("list", { name: "Oefeningen" });
    expect(screen.queryByRole("heading", { name: "Vastgezet" })).toBeNull();
    first.unmount();
    stubFetch(() => json(overview([bench])));
    render(<StrengthView />);
    await screen.findByRole("list", { name: "Vastgezet" });
    expect(screen.queryByRole("list", { name: "Oefeningen" })).toBeNull();
  });
});

describe("exercise page: the pin switch and the estimate", () => {
  const exercise = (over: Partial<StrengthExercise> = {}): StrengthExercise => ({
    ...fixtures.exercise,
    pinned: false,
    sessions: fixtures.exercise.sessions.map((s, i) => ({ ...s, e1rmKg: i === fixtures.exercise.sessions.length - 1 ? 25 : i === fixtures.exercise.sessions.length - 2 ? 24.5 : null })),
    ...over,
  });
  const toggle = () => screen.findByRole("switch", { name: "Vastzetten bovenaan Kracht" });

  it("shows the switch (off), a tap saves with PUT .../pin and a second tap with DELETE", async () => {
    setActiveLang("nl");
    const fn = stubFetch((method) => (method === "PUT" ? json(exercise({ pinned: true })) : method === "DELETE" ? json(exercise({ pinned: false })) : json(exercise())));
    render(<ExerciseView exerciseKey={KEY} />);
    const sw = await toggle();
    expect(sw).not.toBeChecked();
    fireEvent.click(sw);
    expect(sw).toBeChecked(); // saved on tap: it moves at once
    await waitFor(() => expect(writes(fn)).toEqual([["PUT", PIN, undefined]]));
    fireEvent.click(sw);
    expect(sw).not.toBeChecked();
    await waitFor(() => expect(writes(fn)).toEqual([["PUT", PIN, undefined], ["DELETE", PIN, undefined]]));
  });

  it("the last tap wins: a late answer to an earlier tap does not move the switch back", async () => {
    setActiveLang("nl");
    const fn = stubFetch((method) => (method === "DELETE" ? json(exercise({ pinned: false })) : json(exercise())));
    const base = fn.getMockImplementation()!;
    let release: () => void = () => {};
    const slow = vi.fn((path: string, init?: RequestInit) =>
      init?.method === "PUT" ? new Promise<Response>((res) => { release = () => res(json(exercise({ pinned: true }))); }) : base(path, init),
    );
    vi.stubGlobal("fetch", slow);
    render(<ExerciseView exerciseKey={KEY} />);
    const sw = await toggle();
    fireEvent.click(sw); // PUT, held
    fireEvent.click(sw); // DELETE, answers at once
    await waitFor(() => expect(slow.mock.calls.some(([, i]) => i?.method === "DELETE")).toBe(true));
    expect(sw).not.toBeChecked();
    release(); // the PUT answers late, pinned: true
    await new Promise((r) => setTimeout(r, 20));
    expect(sw).not.toBeChecked();
  });

  it("starts on when the exercise is pinned", async () => {
    setActiveLang("nl");
    stubFetch(() => json(exercise({ pinned: true })));
    render(<ExerciseView exerciseKey={KEY} />);
    expect(await toggle()).toBeChecked();
  });

  it("a failed save puts the switch back and says 'Niet opgeslagen · Opnieuw'; Opnieuw tries again", async () => {
    setActiveLang("nl");
    let fail = true;
    const fn = stubFetch((method) => (method === "PUT" ? (fail ? new Error("offline") : json(exercise({ pinned: true }))) : json(exercise())));
    render(<ExerciseView exerciseKey={KEY} />);
    const sw = await toggle();
    fireEvent.click(sw);
    expect(await screen.findByText(/Niet opgeslagen/)).toBeInTheDocument();
    expect(sw).not.toBeChecked();
    fail = false;
    fireEvent.click(screen.getByRole("button", { name: "Opnieuw" }));
    await waitFor(() => expect(sw).toBeChecked());
    expect(screen.queryByText(/Niet opgeslagen/)).toBeNull();
    expect(writes(fn).map((w) => w[0])).toEqual(["PUT", "PUT"]);
  });

  it("a sixth pin (409 PIN_LIMIT) leaves the switch off and says why under the row", async () => {
    setActiveLang("nl");
    stubFetch((method) => (method === "PUT" ? problem(409, "PIN_LIMIT") : json(exercise())));
    render(<ExerciseView exerciseKey={KEY} />);
    const sw = await toggle();
    fireEvent.click(sw);
    expect(await screen.findByText("Je kunt 5 oefeningen vastzetten. Maak er eerst een los.")).toBeInTheDocument();
    expect(sw).not.toBeChecked();
    expect(screen.queryByText(/Niet opgeslagen/)).toBeNull();
    // another tap asks again (the server refuses again): the switch ends off and the line stays
    fireEvent.click(sw);
    await waitFor(() => expect(sw).not.toBeChecked());
    expect(await screen.findByText("Je kunt 5 oefeningen vastzetten. Maak er eerst een los.")).toBeInTheDocument();
  });

  it("session rows append 'geschat max …' when a session has one, with the explanation once under the heading", async () => {
    setActiveLang("nl");
    stubFetch(() => json(exercise()));
    render(<ExerciseView exerciseKey={KEY} />);
    await toggle();
    const rows = within(document.querySelector(".kr-latest") as HTMLElement).getAllByRole("listitem");
    expect(n(rows[0].textContent)).toMatch(/· geschat max 25 kg/);
    expect(n(rows[1].textContent)).toMatch(/· geschat max 24,5 kg/);
    expect(n(rows[2].textContent)).not.toMatch(/geschat max/);
    expect(screen.getAllByText("Geschat max: wat je volgens je beste set één keer zou kunnen tillen.")).toHaveLength(1);
    // the dot stays with the part before it
    expect(rows[0].querySelector("span")?.textContent).toMatch(/ · geschat\smax/);
  });

  it("no explanation when no session has an estimate (bodyweight)", async () => {
    setActiveLang("nl");
    stubFetch(() => json(exercise({ sessions: fixtures.exercise.sessions.map((s) => ({ ...s, e1rmKg: null })) })));
    render(<ExerciseView exerciseKey={KEY} />);
    await toggle();
    expect(screen.queryByText(/Geschat max:/)).toBeNull();
  });

  it("an older server without the new fields draws the page as before", async () => {
    setActiveLang("nl");
    stubFetch(() => json({ ...fixtures.exercise, pinned: undefined, sessions: fixtures.exercise.sessions.map((s) => ({ ...s, e1rmKg: undefined })) }));
    render(<ExerciseView exerciseKey={KEY} />);
    expect(await toggle()).not.toBeChecked();
    expect(screen.queryByText(/geschat max/)).toBeNull();
  });
});
