// Batch 5 / B10 + B20: ADR 0014 S16c, design D84. Verloop's week rows carry one line per sport (words: system.md §7 WeekRow).
import { render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { openToday } from "../ui/openToday";
import { VerloopView } from "@/components/status/VerloopView";
import type { Status, VerloopSport, VerloopWeek } from "@/lib/api";
import { dictionaries, setActiveLang } from "@/lib/i18n";
import { sportLines } from "@/lib/status";
import * as f from "../fixtures/status";

vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), push: vi.fn() }),
  usePathname: () => "/verloop",
  useSearchParams: () => new URLSearchParams(),
}));

const nl = dictionaries.nl.status;
const en = dictionaries.en.status;
const n = (s: string) => s.replace(/ /g, " ");
const sp = (typeKey: string | null, sessions: number, distanceMeters: number | null, load: number | null): VerloopSport => ({ typeKey, sessions, distanceMeters, load });
const week = (...sports: VerloopSport[]): Pick<VerloopWeek, "sports"> => ({ sports });

const json = (b: unknown, status = 200) => new Response(JSON.stringify(b), { status, headers: { "content-type": "application/json" } });
beforeEach(openToday);
afterEach(() => vi.unstubAllGlobals());

describe("B10 / B20 sport lines (S16c, D84)", () => {
  it("one line per sport: name, times, km with one decimal, load whole, each part only when served", () => {
    setActiveLang("nl");
    const lines = sportLines(nl, week(sp("running", 3, 21400, 312.0), sp("walking", 3, 5200, null), sp("strength_training", 1, null, 45.0)));
    expect(lines.map(n)).toEqual(["Hardlopen 3 keer · 21,4 km · belasting 312", "Wandelen 3 keer · 5,2 km", "Krachttraining 1 keer · belasting 45"]);
  });

  it("a sport with neither distance nor load is only its name and count, never zeros", () => {
    setActiveLang("nl");
    expect(sportLines(nl, week(sp("yoga", 2, null, null))).map(n)).toEqual(["Yoga 2 keer"]);
  });

  it("English: times, once and load", () => {
    setActiveLang("en");
    const lines = sportLines(en, week(sp("running", 3, 21400, 312.4), sp("yoga", 1, null, null)));
    expect(lines.map(n)).toEqual(["Running 3 times · 21.4 km · load 312", "Yoga once"]);
  });

  it("shows at most three sports in the served order, then '+n andere' / '+n more'", () => {
    const four = week(sp("walking", 4, 7100, null), sp("running", 2, 9800, 160), sp("strength_training", 1, null, 38), sp("yoga", 1, null, 12));
    setActiveLang("nl");
    expect(sportLines(nl, four).map(n)).toEqual(["Wandelen 4 keer · 7,1 km", "Hardlopen 2 keer · 9,8 km · belasting 160", "Krachttraining 1 keer · belasting 38", "+1 andere"]);
    setActiveLang("en");
    expect(sportLines(en, four).at(-1)).toBe("+1 more");
    const five = week(sp("running", 5, 1, 1), sp("walking", 4, 1, 1), sp("yoga", 3, 1, 1), sp("cycling", 2, 1, 1), sp("hiking", 1, 1, 1));
    expect(sportLines(nl, five).at(-1)).toBe("+2 andere");
    expect(sportLines(nl, week(sp("running", 1, 1, 1), sp("yoga", 1, 1, 1), sp("cycling", 1, 1, 1)))).toHaveLength(3); // exactly three: no "+0"
  });

  it("a week without sports, or without the field (an older server), has no line", () => {
    expect(sportLines(nl, week())).toEqual([]);
    expect(sportLines(nl, {} as Pick<VerloopWeek, "sports">)).toEqual([]);
  });

  it("a null type key is its own line, 'Overig'", () => {
    setActiveLang("nl");
    expect(sportLines(nl, week(sp(null, 1, null, 12))).map(n)).toEqual(["Overig 1 keer · belasting 12"]);
  });

  it("keeps the unit with its number and the dot with the part before it (no-break spaces)", () => {
    setActiveLang("nl");
    const [line] = sportLines(nl, week(sp("running", 3, 21400, 312)));
    expect(line).toBe("Hardlopen 3 keer · 21,4 km · belasting 312");
    expect(line).not.toMatch(/ ·/); // no plain space before a dot: a wrapped line would start with "·"
  });

  it("copy: the new words verbatim in NL and EN", () => {
    expect(n(nl.verloop.sport("Hardlopen", 3, "21,4", "312"))).toBe("Hardlopen 3 keer · 21,4 km · belasting 312");
    expect(nl.verloop.moreSports(2)).toBe("+2 andere");
    expect(n(en.verloop.sport("Running", 3, "21.4", "312"))).toBe("Running 3 times · 21.4 km · load 312");
    expect(n(en.verloop.sport("Running", 1, null, null))).toBe("Running once");
    expect(en.verloop.moreSports(2)).toBe("+2 more");
  });
});

describe("B10 / B20 Verloop week rows", () => {
  function serve(s: Status) {
    vi.stubGlobal(
      "fetch",
      vi.fn((path: string) => {
        if (path === "/api/status") return Promise.resolve(json(s));
        if (path.startsWith("/api/history")) return Promise.resolve(json({ from: f.DATE, to: f.DATE, days: [], bands: {} }));
        return Promise.resolve(json({ code: "NOT_MOCKED" }, 404));
      }),
    );
  }
  const withSports = (...perWeek: VerloopSport[][]): Status => ({
    ...f.morning,
    weeks: f.morning.weeks.map((w, i) => ({ ...w, sports: perWeek[perWeek.length - (f.morning.weeks.length - i)] ?? [] })),
  });

  it("each week row lists its sports under the counts, a week without sessions has none, four sports end with '+1 andere'", async () => {
    setActiveLang("nl");
    serve(
      withSports(
        [sp("walking", 4, 7100, null), sp("running", 2, 9800, 160), sp("strength_training", 1, null, 38), sp("yoga", 1, null, 12)],
        [],
        [sp("running", 3, 21400, 312), sp("walking", 3, 5200, null)],
        [sp("walking", 3, 5200, null), sp("running", 2, 14200, 210), sp("strength_training", 1, null, 45)],
      ),
    );
    const { container } = render(<VerloopView />);
    await waitFor(() => expect(container.querySelector(".v3-weeks")).not.toBeNull());
    const rows = within(container.querySelector(".v3-weeks") as HTMLElement).getAllByRole("listitem").filter((li) => li.closest("ul")?.classList.contains("v3-weeks"));
    const sportsOf = (row: HTMLElement) => Array.from(row.querySelectorAll(".v3-sports li")).map((li) => n(li.textContent ?? ""));
    // newest first: this week, last week, two weeks ago, three weeks ago
    expect(sportsOf(rows[0])).toEqual(["Wandelen 3 keer · 5,2 km", "Hardlopen 2 keer · 14,2 km · belasting 210", "Krachttraining 1 keer · belasting 45"]);
    expect(sportsOf(rows[1])).toEqual(["Hardlopen 3 keer · 21,4 km · belasting 312", "Wandelen 3 keer · 5,2 km"]);
    expect(sportsOf(rows[2])).toEqual([]);
    expect(rows[2].querySelector(".v3-sports")).toBeNull();
    expect(sportsOf(rows[3]).at(-1)).toBe("+1 andere");
    expect(sportsOf(rows[3])).toHaveLength(4);
    // the counts stay as they were
    expect(rows[0]).toHaveTextContent(/3 van 6 ochtenden hersteld/);
  });

  it("a server without `sports` draws the rows as before", async () => {
    setActiveLang("nl");
    const old = { ...f.morning, weeks: f.morning.weeks.map((w) => ({ ...w, sports: undefined })) } as unknown as Status;
    serve(old);
    const { container } = render(<VerloopView />);
    await waitFor(() => expect(container.querySelector(".v3-weeks")).not.toBeNull());
    expect(container.querySelectorAll(".v3-sports")).toHaveLength(0);
    expect(screen.getAllByText(/ochtenden hersteld/).length).toBeGreaterThan(0);
  });
});
