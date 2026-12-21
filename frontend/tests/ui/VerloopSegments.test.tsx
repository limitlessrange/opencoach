// ADR 0028 section 2: the Verloop segments (Overzicht · Trainingen · Dagboek) are links with aria-current at the top of
// /verloop, /workouts and /journal, and nowhere on the pages pushed from them (a workout, a day).
import { render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { BodyView } from "@/components/home/BodyView";
import { JournalView } from "@/components/journal/JournalView";
import { VerloopView } from "@/components/status/VerloopView";
import { VerloopSegments } from "@/components/ui/VerloopSegments";
import { WorkoutDetailView } from "@/components/workouts/WorkoutDetailView";
import { WorkoutList } from "@/components/workouts/WorkoutList";
import { setActiveLang } from "@/lib/i18n";
import { home } from "../fixtures/home";
import { journalEmpty } from "../fixtures/journal";
import * as f from "../fixtures/status";
import { workoutDetail, workoutListPage1 } from "../fixtures/workouts";
import { expectGlobalActions } from "./globalActions";

vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), push: vi.fn() }),
  usePathname: () => "/",
  useSearchParams: () => new URLSearchParams(),
}));

const json = (b: unknown, status = 200) => new Response(JSON.stringify(b), { status, headers: { "content-type": "application/json" } });
afterEach(() => vi.unstubAllGlobals());

const group = () => screen.queryByRole("group", { name: /^(Over time|Verloop)$/ });
const links = (g: HTMLElement) => within(g).getAllByRole("link").map((a) => [a.textContent, a.getAttribute("href"), a.getAttribute("aria-current")]);

function stubAll() {
  vi.stubGlobal(
    "fetch",
    vi.fn((path: string) => {
      if (path === "/api/status") return Promise.resolve(json(f.morning));
      if (path === "/api/home") return Promise.resolve(json({ ...home, journal: journalEmpty }));
      if (path.startsWith("/api/history")) return Promise.resolve(json({ from: f.morning.date, to: f.morning.date, days: [], bands: {} }));
      if (path === "/api/strength") return Promise.resolve(json({ advice: [], exercises: [] }));
      if (path === "/api/workouts/manual") return Promise.resolve(json({ workouts: [] })); // the group "Zelf ingevoerd" (ADR 0033)
      if (path === "/api/workouts" || path.startsWith("/api/workouts?"))return Promise.resolve(json(workoutListPage1));
      if (path.startsWith("/api/workouts/")) return Promise.resolve(json(workoutDetail));
      return Promise.resolve(json({ code: "NOT_MOCKED" }, 404));
    }),
  );
}

describe("VerloopSegments", () => {
  it.each([
    ["overview", "Overview"],
    ["workouts", "Workouts"],
    ["journal", "Journal"],
  ] as const)("renders the three links in order and marks only %s as current", (current, label) => {
    setActiveLang("en");
    render(<VerloopSegments current={current} />);
    const g = screen.getByRole("group", { name: "Over time" });
    expect(links(g).map((l) => [l[0], l[1]])).toEqual([
      ["Overview", "/verloop"],
      ["Workouts", "/workouts"],
      ["Journal", "/journal"],
    ]);
    expect(links(g).filter((l) => l[2] === "page").map((l) => l[0])).toEqual([label]);
  });

  it("speaks Dutch with the app's words", () => {
    setActiveLang("nl");
    render(<VerloopSegments current="overview" />);
    expect(links(screen.getByRole("group", { name: "Verloop" })).map((l) => l[0])).toEqual(["Overzicht", "Trainingen", "Dagboek"]);
    setActiveLang("en");
  });
});

describe("the segments on the three Verloop pages", () => {
  it("/verloop: Overview is current", async () => {
    setActiveLang("en");
    stubAll();
    render(<VerloopView />);
    await waitFor(() => expect(document.querySelector("main[data-state=ready]")).not.toBeNull());
    expect(links(group() as HTMLElement).filter((l) => l[2] === "page").map((l) => l[0])).toEqual(["Overview"]);
  });

  it("/workouts: Workouts is current", async () => {
    setActiveLang("en");
    stubAll();
    render(<WorkoutList />);
    await screen.findByRole("link", { name: /Basketball/ });
    expect(links(group() as HTMLElement).filter((l) => l[2] === "page").map((l) => l[0])).toEqual(["Workouts"]);
  });

  it("/journal: Journal is current and the smaller Journal | Body scope stays below it", async () => {
    setActiveLang("en");
    stubAll();
    render(<JournalView />);
    await screen.findByRole("group", { name: "Day" });
    const segments = group() as HTMLElement;
    expect(links(segments).filter((l) => l[2] === "page").map((l) => l[0])).toEqual(["Journal"]);
    const scope = screen.getByRole("group", { name: "Journal" });
    expect(segments.compareDocumentPosition(scope) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
  });

  it("/body: Lichaam lives in the Journal segment, its chip current", async () => {
    setActiveLang("en");
    stubAll();
    render(<BodyView />);
    await waitFor(() => expect(document.querySelector("main[data-state=ready]")).not.toBeNull());
    expect(links(group() as HTMLElement).filter((l) => l[2] === "page").map((l) => l[0])).toEqual(["Journal"]);
    expect(links(screen.getByRole("group", { name: "Journal" })).filter((l) => l[2] === "page").map((l) => l[0])).toEqual(["Body"]);
  });
});

// Design review 2026-11-30 (ADR 0024 §4.4 on the web): one segmented control per page; the segment names the page, so no
// large title repeats it; the phone's Instellingen button is in the bar, once.
describe("one segmented control, no repeated title", () => {
  const segmentedBars = () => document.querySelectorAll(".ui-switch, .ui-switch4, .ui-seg:not(.ui-seg-text), .ui-track").length;

  it("/journal: the scope is chips, the day a text switch (still radios), the h1 for assistive tech only", async () => {
    setActiveLang("en");
    stubAll();
    render(<JournalView />);
    const day = await screen.findByRole("group", { name: "Day" });
    expect(segmentedBars()).toBe(1);
    expect(day).toHaveClass("ui-seg-text");
    expect(within(day).getAllByRole("radio")).toHaveLength(2);
    expect(screen.getByRole("group", { name: "Journal" })).toHaveClass("ui-fchips");
    expect(screen.getByRole("heading", { level: 1, name: "Journal" })).toHaveClass("ui-sr");
  });

  it("/workouts: no large Workouts title, the deck as the quiet line", async () => {
    setActiveLang("en");
    stubAll();
    render(<WorkoutList />);
    await screen.findByRole("link", { name: /Basketball/ });
    expect(segmentedBars()).toBe(1);
    expect(screen.getByRole("heading", { level: 1, name: "Workouts" })).toHaveClass("ui-sr");
  });

  it.each([
    ["/verloop", () => render(<VerloopView />)],
    ["/journal", () => render(<JournalView />)],
    ["/workouts", () => render(<WorkoutList />)],
  ] as const)("%s has the global actions (+ then Instellingen) once", async (_route, draw) => {
    setActiveLang("nl");
    stubAll();
    draw();
    await waitFor(() => expect(document.querySelector("main[data-state=ready], .wl-main .ui-wlist")).not.toBeNull());
    expectGlobalActions();
    setActiveLang("en");
  });
});

// ADR 0028 item 10: ONE chip style under Verloop: the Dagboek | Lichaam links and the Trainingen type filters share it.
describe("one chip style under Verloop", () => {
  it("/workouts type filters and /journal scope chips carry the same chip group class, chosen = check", async () => {
    setActiveLang("en");
    stubAll();
    const workouts = render(<WorkoutList />);
    const filters = await screen.findByRole("group", { name: /filter|type/i });
    expect(filters).toHaveClass("ui-fchips");
    const all = within(filters).getByRole("button", { name: "All" });
    expect(all).toHaveAttribute("aria-pressed", "true");
    expect(all.querySelector("svg")).not.toBeNull();
    workouts.unmount();
    render(<JournalView />);
    const scope = await screen.findByRole("group", { name: "Journal" });
    expect(scope).toHaveClass("ui-fchips");
    expect(within(scope).getByRole("link", { name: "Journal" }).querySelector("svg")).not.toBeNull();
    expect(within(scope).getByRole("link", { name: "Body" }).querySelector("svg")).toBeNull();
  });
});

describe("Overzicht keeps one h1 while it loads or fails (review)", () => {
  it("a failed read still has the page's h1 and the segments", async () => {
    setActiveLang("en");
    vi.stubGlobal("fetch", vi.fn(() => Promise.resolve(json({ code: "BOOM" }, 500))));
    render(<VerloopView />);
    await waitFor(() => expect(document.querySelector("main[data-state=error]")).not.toBeNull());
    expect(screen.getAllByRole("heading", { level: 1 })).toHaveLength(1);
    expect(group()).not.toBeNull();
  });
});

describe("pages pushed from a segment show no segments", () => {
  it("a workout (/workouts/[id])", async () => {
    setActiveLang("en");
    stubAll();
    render(<WorkoutDetailView id="1" />);
    await screen.findByRole("heading", { level: 1, name: "Basketball" });
    expect(group()).toBeNull();
  });
});
