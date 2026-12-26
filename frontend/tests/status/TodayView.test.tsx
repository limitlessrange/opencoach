import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { act, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { openToday } from "../ui/openToday";
import { SpotView } from "@/components/status/SpotView";
import { TodayLoading, TodayView } from "@/components/status/TodayView";
import type { Home, Status } from "@/lib/api";
import { setActiveLang } from "@/lib/i18n";
import { logout } from "@/lib/auth";
import { announceRefresh } from "@/lib/refresh";
import * as f from "../fixtures/status";
import { expectGlobalActions } from "../ui/globalActions";

const replace = vi.fn();
const push = vi.fn();
vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace, push }),
  usePathname: () => "/",
  useSearchParams: () => new URLSearchParams(),
}));

const json = (b: unknown, status = 200) => new Response(JSON.stringify(b), { status, headers: { "content-type": "application/json" } });
beforeEach(openToday);
afterEach(() => {
  vi.unstubAllGlobals();
  vi.useRealTimers();
  localStorage.clear();
});

type Handler = (method: string, path: string, body: unknown) => Response | Error | undefined;

/** Serves /api/status and /api/home from a scenario; `extra` handles writes or overrides. */
function serve(s: Status, home: Home | Error = f.homeFor(s), extra?: Handler) {
  const fn = vi.fn((path: string, init?: RequestInit) => {
    const method = init?.method ?? "GET";
    const r =
      extra?.(method, path, init?.body ? JSON.parse(String(init.body)) : undefined) ??
      (path === "/api/status" ? json(s) : path === "/api/home" ? (home instanceof Error ? home : json(home)) : json({ code: "NOT_MOCKED" }, 404));
    return r instanceof Error ? Promise.reject(r) : Promise.resolve(r);
  });
  vi.stubGlobal("fetch", fn);
  return fn;
}

const ready = async () => {
  await screen.findByRole("heading", { level: 1 });
};
const words = (c: HTMLElement) => Array.from(c.querySelectorAll(".v3-word")).map((w) => w.textContent?.replace(/ /g, " "));

describe("Today (design v3 §3.1): morning, data in", () => {
  it("has the global actions + and Instellingen in its top line, once (ADR 0028 item 7)", async () => {
    setActiveLang("nl");
    serve(f.morning);
    render(<TodayView />);
    await ready();
    expectGlobalActions();
  });

  it("reads /api/status and /api/home in parallel and opens with the verdict, not a score", async () => {
    setActiveLang("nl");
    const fetch = serve(f.morning);
    const { container } = render(<TodayView />);
    expect(container.querySelector("[data-state=loading]")).not.toBeNull();
    // /api/status and /api/home start with the page; /api/strength is fetched by StrengthLine's passive effect, which
    // mounts with the ready view and may run after the heading is found. Wait for it instead of racing it.
    await waitFor(() => expect(fetch.mock.calls.map((c) => c[0]).sort()).toEqual(["/api/coach/note", "/api/coach/profile", "/api/food", "/api/home", "/api/status", "/api/strength", "/api/sync/status", "/api/week", "/api/weight"]));
    await ready();
    const h1 = screen.getByRole("heading", { level: 1 });
    expect(h1).toHaveTextContent("Je lijf is nog bezig met zaterdag. Beweeg vandaag licht.");
    expect(h1.getAttribute("aria-describedby")).toBe("v3-spoken");
    expect(document.getElementById("v3-spoken")?.textContent).toMatch(/^Rustige dag, stap 2 van 4\. .* Slaap en stress: Korte slaap\.$/);
    expect(screen.getByRole("img", { name: "Advies: Rustige dag, stap 2 van 4" })).toHaveAttribute("data-step", "2");
    expect(screen.getByRole("link", { name: /^Gereedheid 66/ })).toHaveAttribute("href", "/cijfers");
    expect(container.querySelector(".v3-top")).toHaveTextContent(/^Zondag 22 november.* · /); // between them the phone's short date (#175)
    expect(screen.getAllByRole("heading", { level: 1 })).toHaveLength(1);
  });

  it("answers in the fixed order Presteren · Herstel · Slaap & stress, each row one link to its domain page", async () => {
    setActiveLang("nl");
    serve(f.morning);
    const { container } = render(<TodayView />);
    await ready();
    expect(words(container)).toEqual(["Je bouwt op", "Nog bezig", "Korte slaap"]);
    expect(Array.from(container.querySelectorAll(".v3-answer")).map((a) => a.getAttribute("data-domain"))).toEqual(["PERFORMING", "RECOVERY", "SLEEP_STRESS"]);
    const links = Array.from(container.querySelectorAll<HTMLAnchorElement>(".v3-answer-link"));
    expect(links.map((l) => l.getAttribute("href"))).toEqual(["/presteren", "/herstel", "/slaap"]);
    expect(links[1].getAttribute("aria-label")?.replace(/\u00a0/g, " ")).toMatch(/^Herstel: nog bezig\. HRV 46 ms .*onder je normaal\. Rechter .*kuit stijf, dag 4, op schema\.$/);
    // The answers heading is there for assistive tech; the fold budget hides it on a phone (CSS).
    expect(screen.getByRole("heading", { level: 2, name: "Hoe het met je gaat" })).toBeInTheDocument();
  });

  it("B17 / BL-265: with no spot there is no Je lijf card and no gap; 'Er doet iets pijn' stands once, in the check-in card, a list row to the body editor; the old 'Tik het aan in Lichaam' hint is gone", async () => {
    setActiveLang("nl");
    const none: Status = { ...f.morning, recovery: { ...f.morning.recovery, spots: [] } };
    serve(none);
    const { container } = render(<TodayView />);
    await ready();
    expect(container.querySelector(".v4-spots-out")).toBeNull();
    expect(container.querySelector(".v5-body")).toBeNull();
    const rows = container.querySelectorAll<HTMLAnchorElement>(".v5-new");
    expect(rows).toHaveLength(1);
    expect(rows[0].closest(".v4-check")).not.toBeNull();
    expect(rows[0].getAttribute("href")).toBe("/body?from=today");
    expect(rows[0].querySelector("b")?.textContent).toBe("Er doet iets pijn");
    expect(rows[0].querySelector("small")?.textContent).toBe("Een nieuwe plek, ook stijf of met spierpijn");
    expect(container.textContent).not.toMatch(/Ergens pijn of stijf/);
    expect(container.textContent).not.toMatch(/Tik het aan in Lichaam/);
  });

  it("puts each spot on its own row under Herstel (v4 D7): its own target, outside the Herstel link, no nested links", async () => {
    setActiveLang("nl");
    serve(f.morning);
    const { container } = render(<TodayView />);
    await ready();
    // ADR 0024 4.5: the open spots sit under Past, outside the disclosure (visible while it is closed)
    const heal = container.querySelector(".v4-spots-out .v3-heal") as HTMLElement;
    expect(container.querySelector(".v3-answer[data-domain=RECOVERY] .v3-heal")).toBeNull();
    const spots = within(heal).getAllByRole("link");
    // BL-265: "Er doet iets pijn" left this card for the check-in card; Je lijf is the open spots only
    expect(spots.map((l) => l.getAttribute("href"))).toEqual(["/body/gastrocnemius-right", "/body/knee-left"]);
    expect(within(heal).queryByText("Er doet iets pijn")).toBeNull();
    expect(spots[0]).toHaveTextContent(/dag 4 · Op schema/);
    expect(spots[1]).toHaveTextContent(/Gaat beter/);
    expect(heal.closest("a")).toBeNull();
    expect(container.querySelectorAll("a a")).toHaveLength(0);
    // D78 section 2: the wide "N plekken, hieronder" pointer is gone (the spots sit under Past)
    expect(container.querySelector(".v4-pointer")).toBeNull();
  });

  it("shows Past / Liever niet once, in the why card (V5-2), and the door with a preview", async () => {
    setActiveLang("nl");
    serve(f.morning);
    const { container } = render(<TodayView />);
    await ready();
    expect(container.querySelectorAll(".v5-why-fits")).toHaveLength(1);
    expect(container.querySelector(".v3-verdict .v3-fits")).toBeNull();
    expect(container.querySelector(".v5-why .v5-why-fits")).toHaveTextContent(/PastYoga en een wandelingLiever nietBasketbal, zolang je rechter/);
    const door = screen.getByRole("link", { name: /Alle cijfers en de methode/ });
    expect(door).toHaveAttribute("href", "/cijfers");
    expect(door).toHaveTextContent("Gereedheid 66, HRV");
    // Behind the disclosure: Wat werkt, then Alle cijfers (D9); Kracht and the draft door stay in the visible list.
    const doors = within(screen.getByRole("navigation", { name: "Training, herstel en slaap" })).getAllByRole("link");
    expect(doors).toHaveLength(2);
    expect(doors[1]).toBe(door);
  });

  it("Bij jou gezien: the served effect with one dot per session, linking to its card", async () => {
    setActiveLang("nl");
    serve(f.morning);
    const { container } = render(<TodayView />);
    await ready();
    expect(screen.getByRole("heading", { name: "Bij jou gezien" })).toBeInTheDocument();
    const evening = f.morning.effectOfTheDay!.points.filter((p) => p.group === "EVENING").length;
    expect(container.querySelectorAll(".v3-dot")).toHaveLength(evening);
    expect(container.querySelectorAll(".v4-dot-other")).toHaveLength(f.morning.effectOfTheDay!.points.length - evening);
    // Flat on the canvas (no panel); the door to its card is the first door below.
    expect(container.querySelector(".v4-seen .v3-panel")).toBeNull();
    // #223: the number of sessions, not the size in "SD" (that word is explained on Wat werkt only)
    expect(container.querySelector(".v3-seen-meta")).toHaveTextContent(/ · avond \d+, ochtend \d+ sessies$/);
    expect(container.querySelector(".v4-seen")).not.toHaveTextContent("SD");
    expect(screen.getByRole("link", { name: /^Wat werkt/ }).getAttribute("href")).toMatch(/^\/insights#/);
  });

  it("is absent when no effect qualifies (no empty state)", async () => {
    serve({ ...f.morning, effectOfTheDay: null });
    render(<TodayView />);
    await ready();
    expect(screen.queryByRole("heading", { name: "Seen in your data" })).toBeNull();
  });
});

describe("Today: Even checken is always open and a tap saves (v4 D1-D6)", () => {
  /** The morning check-in after the three answers: energy 3, calf SAME, knee BETTER. */
  const after: Status = {
    ...f.morning,
    verdict: {
      ...f.morning.verdict,
      checkin: { done: true, energy: 3, spotAnswers: [{ part: "gastrocnemius-right", answer: "SAME" }, { part: "knee-left", answer: "BETTER" }] },
    },
  };

  /** Serves the morning, records PUTs, and serves `after` once every PUT landed (`failPuts` makes them 500). */
  function serveCheckin(failPuts = false) {
    let puts = 0;
    return serve(f.morning, f.homeFor(f.morning), (method, path, body) => {
      if (method === "PUT") {
        if (failPuts) return json({}, 500);
        puts++;
        return json(path.includes("checkin") ? { date: f.DATE, energy: (body as { energy: number }).energy, updatedAt: f.morning.now } : f.homeFor(after).body);
      }
      if (puts >= 3 && path === "/api/status") return json(after);
      if (puts >= 3 && path === "/api/home") return json(f.homeFor(after));
      return undefined;
    });
  }
  const putsOf = (fetch: ReturnType<typeof serve>) => fetch.mock.calls.filter((c) => c[1]?.method === "PUT").map((c) => [c[0], JSON.parse(String(c[1]?.body))]);
  const reads = (fetch: ReturnType<typeof serve>, path: string) => fetch.mock.calls.filter((c) => c[0] === path).length;

  it("first view (§13.5): the five words stand open, none selected, the status line counts, no Primary, the spots wait behind a link", async () => {
    setActiveLang("nl");
    serve(f.morning);
    const { container } = render(<TodayView />);
    await ready();
    // §13.5 "Spoken": the title is the track's name, so it is not read twice more as a region name
    expect(screen.queryByRole("region", { name: "Hoe voel je je?" })).toBeNull();
    const panel = screen.getByRole("heading", { name: "Hoe voel je je?" }).closest("section") as HTMLElement;
    const energy = within(panel).getByRole("radiogroup", { name: "Hoe voel je je?" });
    expect(within(energy).getAllByRole("radio").map((r) => r.textContent)).toEqual(["Leeg", "Moe", "Oké", "Fris", "Vol"]);
    expect(within(panel).queryAllByRole("radio", { checked: true })).toHaveLength(0);
    expect(panel.querySelector(".v5-feel-st")).toHaveTextContent("Telt mee in je advies");
    expect(within(panel).getByRole("button", { name: "Nog 2 zere plekken" })).toBeInTheDocument();
    expect(within(panel).queryAllByRole("radiogroup")).toHaveLength(1); // the spots are not open yet
    expect(panel.querySelector(".ui-btn, .ui-btn2, .v3-btn")).toBeNull();
    expect(container.querySelectorAll(".v3-btn, .ui-btn")).toHaveLength(0);
    expect(screen.queryByRole("button", { name: "Zelf invullen" })).toBeNull();
  });

  it("'Vertel het de coach' is a quiet link in the title row, to the coach with the check-in intent", async () => {
    setActiveLang("nl");
    serve(f.morning);
    render(<TodayView />);
    await ready();
    const link = screen.getByRole("link", { name: "Vertel het de coach" });
    expect(link).toHaveAttribute("href", "/coach?intent=checkin");
    expect(link.closest(".v5-feel-h")).not.toBeNull();
    expect(screen.queryByRole("button", { name: "Vertel het de coach" })).toBeNull();
  });

  it("re-reads status and home on the refresh tokens checkin, today and body, and the check-in starts over on the new data", async () => {
    setActiveLang("nl");
    for (const token of ["checkin", "today", "body"]) {
      const fetch = serve(f.morning);
      const { unmount } = render(<TodayView />);
      await ready();
      const reads = () => fetch.mock.calls.filter((c) => c[0] === "/api/status").length;
      const before = reads();
      await userEvent.click(screen.getByRole("button", { name: "Nog 2 zere plekken" }));
      expect(screen.getAllByRole("radiogroup")).toHaveLength(3);
      act(() => announceRefresh([token]));
      await waitFor(() => expect(reads()).toBe(before + 1));
      // frozen questions were dropped: the card is new, the spots wait behind their link again
      expect(await screen.findByRole("button", { name: "Nog 2 zere plekken" })).toBeInTheDocument();
      expect(screen.getAllByRole("radiogroup")).toHaveLength(1);
      unmount();
    }
  });

  it("'Nog 2 zere plekken' opens all due spots at once under the status line, the link goes, focus moves to the first track: one radio track per question, no Antwoorden / Later / Opslaan", async () => {
    setActiveLang("nl");
    serve(f.morning);
    const { container } = render(<TodayView />);
    await ready();
    await userEvent.click(screen.getByRole("button", { name: "Nog 2 zere plekken" }));
    const panel = screen.getByRole("heading", { name: "Hoe voel je je?" }).closest("section") as HTMLElement;
    expect(within(panel).queryByRole("button", { name: /^Nog \d zere plek/ })).toBeNull();
    expect(within(panel).getAllByRole("radiogroup")).toHaveLength(3);
    const first = within(within(panel).getByRole("radiogroup", { name: "Rechter bovenste kuit vergeleken met gisteren" })).getAllByRole("radio")[0];
    expect(first).toHaveFocus();
    expect(panel.querySelector(".v5-feel-st")).toHaveTextContent("Telt mee in je advies");
    const energy = within(panel).getByRole("radiogroup", { name: "Hoe voel je je?" });
    expect(within(energy).getAllByRole("radio").map((r) => r.textContent)).toEqual(["Leeg", "Moe", "Oké", "Fris", "Vol"]);
    expect(within(panel).getByRole("radiogroup", { name: "Rechter bovenste kuit vergeleken met gisteren" })).toBeInTheDocument();
    expect(within(panel).getAllByRole("radio", { name: "Beter" })).toHaveLength(2);
    expect(within(panel).queryAllByRole("radio", { checked: true })).toHaveLength(0);
    for (const gone of ["Antwoorden", "Later", "Opslaan"]) expect(screen.queryByRole("button", { name: gone })).toBeNull();
    // D6: Today at rest has no ink-filled button (selected segments are state, not buttons).
    expect(container.querySelectorAll(".v3-btn, .ui-btn")).toHaveLength(0);
    // The spot's name is the only link on its line; the track sits on the next line (a chip never shares a line with ›).
    expect(within(panel).getByRole("link", { name: /^Rechter bovenste kuit/ })).toHaveAttribute("href", "/body/gastrocnemius-right");
  });

  it("a tap saves at once through the existing PUT; the re-read waits 1.2 s after the LAST tap and runs once", async () => {
    setActiveLang("nl");
    vi.useFakeTimers({ shouldAdvanceTime: true });
    const fetch = serveCheckin();
    render(<TodayView />);
    await ready();
    const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
    await user.click(screen.getByRole("radio", { name: "Oké" }));
    await waitFor(() => expect(putsOf(fetch)).toEqual([["/api/checkin/today", { energy: 3 }]]));
    expect(screen.getByRole("radio", { name: "Oké" })).toHaveAttribute("aria-checked", "true");
    // the spots link stands beside the status line: the short form
    expect(await screen.findByText("Opgeslagen")).toBeInTheDocument();
    expect(document.querySelector(".v5-feel-st")).toHaveTextContent(/^Opgeslagen$/);
    await user.click(screen.getByRole("button", { name: "Nog 2 zere plekken" }));
    await user.click(screen.getAllByRole("radio", { name: "Zelfde" })[0]);
    await user.click(screen.getAllByRole("radio", { name: "Beter" })[1]);
    await waitFor(() => expect(putsOf(fetch)).toHaveLength(3));
    expect(putsOf(fetch).slice(1)).toEqual([
      ["/api/body/today/gastrocnemius-right/follow-up", { answer: "SAME", tagActivityId: null }],
      ["/api/body/today/knee-left/follow-up", { answer: "BETTER", tagActivityId: null }],
    ]);
    expect(reads(fetch, "/api/status")).toBe(1);
    await act(async () => {
      await vi.advanceTimersByTimeAsync(1300);
    });
    await waitFor(() => expect(reads(fetch, "/api/status")).toBe(2));
    expect(reads(fetch, "/api/home")).toBe(2);
    // Complete: the head line says so, the panel keeps its tracks (same height, no collapse under the thumb).
    expect(await screen.findByText("Meegenomen · je advies blijft Rustige dag")).toBeInTheDocument();
    expect(screen.getAllByRole("radiogroup")).toHaveLength(3);
  });

  it("re-tapping the selected segment does nothing; another segment changes the answer; there is no undo timer", async () => {
    setActiveLang("nl");
    vi.useFakeTimers({ shouldAdvanceTime: true });
    const fetch = serveCheckin();
    render(<TodayView />);
    await ready();
    const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
    await user.click(screen.getByRole("radio", { name: "Oké" }));
    await user.click(screen.getByRole("radio", { name: "Oké" }));
    await waitFor(() => expect(putsOf(fetch)).toHaveLength(1));
    await user.click(screen.getByRole("radio", { name: "Fris" }));
    await waitFor(() => expect(putsOf(fetch)).toEqual([["/api/checkin/today", { energy: 3 }], ["/api/checkin/today", { energy: 4 }]]));
    await act(async () => {
      await vi.advanceTimersByTimeAsync(8000);
    });
    expect(screen.getByRole("radio", { name: "Fris" })).toHaveAttribute("aria-checked", "true");
    expect(screen.queryByRole("button", { name: /ongedaan/i })).toBeNull();
  });

  it("a failed energy save (500) goes back to no word, names the tapped word in the status line (the spots link stays) and Opnieuw sends the same value", async () => {
    setActiveLang("nl");
    const fetch = serveCheckin(true);
    render(<TodayView />);
    await ready();
    await userEvent.click(screen.getByRole("radio", { name: "Moe" }));
    const line = document.querySelector(".v5-feel-st") as HTMLElement;
    await waitFor(() => expect(line).toHaveTextContent("‘Moe’ is niet opgeslagen · Opnieuw"));
    expect(line.textContent).toContain(`opgeslagen${String.fromCharCode(0xa0)}· Opnieuw`); // S2: the dot never starts a line
    expect(screen.getByRole("radio", { name: "Moe" })).toHaveAttribute("aria-checked", "false");
    expect(screen.queryAllByRole("radio", { checked: true })).toHaveLength(0);
    expect(screen.getByRole("button", { name: "Nog 2 zere plekken" })).toBeInTheDocument();
    expect(line).not.toHaveTextContent("Opgeslagen");
    await userEvent.click(within(line).getByRole("button", { name: "Opnieuw" }));
    await waitFor(() => expect(putsOf(fetch)).toHaveLength(2));
    expect(putsOf(fetch)).toEqual([["/api/checkin/today", { energy: 2 }], ["/api/checkin/today", { energy: 2 }]]);
  });

  it("without a connection the lines name the cause, for the energy and for a spot (#211)", async () => {
    setActiveLang("nl");
    const base = serveCheckin().getMockImplementation() as (p: string, i?: RequestInit) => Promise<Response>;
    let online = false;
    vi.stubGlobal("fetch", vi.fn((p: string, i?: RequestInit) => (i?.method === "PUT" && !online ? Promise.reject(new TypeError("Failed to fetch")) : base(p, i))));
    render(<TodayView />);
    await ready();
    await userEvent.click(screen.getByRole("radio", { name: "Moe" }));
    const line = document.querySelector(".v5-feel-st") as HTMLElement;
    await waitFor(() => expect(line).toHaveTextContent("‘Moe’ is niet opgeslagen: geen verbinding · Opnieuw"));
    await userEvent.click(screen.getByRole("button", { name: "Nog 2 zere plekken" }));
    await userEvent.click(screen.getAllByRole("radio", { name: "Zelfde" })[0]);
    const row = document.querySelector('[data-q="gastrocnemius-right"]') as HTMLElement;
    await waitFor(() => expect(row.querySelector(".v4-saved")).toHaveTextContent("‘Zelfde’ is niet opgeslagen: geen verbinding · Opnieuw"));
    online = true;
    await userEvent.click(within(line).getByRole("button", { name: "Opnieuw" }));
    await waitFor(() => expect(line).not.toHaveTextContent("niet opgeslagen"));
  });

  it("a failed spot save says it under that spot's own track, not in the status line", async () => {
    setActiveLang("nl");
    const fetch = serveCheckin(true);
    render(<TodayView />);
    await ready();
    await userEvent.click(screen.getByRole("button", { name: "Nog 2 zere plekken" }));
    await userEvent.click(screen.getAllByRole("radio", { name: "Zelfde" })[0]);
    const row = document.querySelector('[data-q="gastrocnemius-right"]') as HTMLElement;
    await waitFor(() => expect(row.querySelector(".v4-saved")).toHaveTextContent("‘Zelfde’ is niet opgeslagen · Opnieuw"));
    expect(row.querySelector(".v4-saved")?.textContent).toContain(`opgeslagen${String.fromCharCode(0xa0)}· Opnieuw`); // S2
    expect(within(row).getByRole("radio", { name: "Zelfde" })).toHaveAttribute("aria-checked", "false");
    expect(document.querySelector(".v5-feel-st")).toHaveTextContent("Telt mee in je advies");
    await userEvent.click(within(row).getByRole("button", { name: "Opnieuw" }));
    await waitFor(() => expect(putsOf(fetch)).toHaveLength(2));
    expect(putsOf(fetch)[1]).toEqual(["/api/body/today/gastrocnemius-right/follow-up", { answer: "SAME", tagActivityId: null }]);
  });

  it("after a tap with no spots due the line says '✓ Opgeslagen · telt mee in je advies' (provisional: 'je advies is voorlopig'), under the words", async () => {
    setActiveLang("nl");
    const noSpots: Status = { ...f.morning, recovery: { ...f.morning.recovery, spots: [] } };
    const home = f.homeFor(noSpots);
    serve(noSpots, { ...home, body: { ...home.body, followUps: [] } }, (method, path) => (method === "PUT" && path.includes("checkin") ? json({ date: f.DATE, energy: 2, updatedAt: f.morning.now }) : undefined));
    const { unmount } = render(<TodayView />);
    await ready();
    expect(screen.queryByRole("button", { name: /^Nog \d zere plek/ })).toBeNull();
    await userEvent.click(screen.getByRole("radio", { name: "Moe" }));
    const line = document.querySelector(".v5-feel-st") as HTMLElement;
    await waitFor(() => expect(line).toHaveTextContent("Opgeslagen · telt mee in je advies"));
    expect(line.querySelector("svg.v4-tick")).not.toBeNull();
    expect(line.querySelector("svg")?.classList.contains("v4-check")).toBe(false);
    unmount();
    const pending: Status = { ...f.nightPending, recovery: { ...f.nightPending.recovery, spots: [] } };
    const pHome = f.homeFor(pending);
    serve(pending, { ...pHome, body: { ...pHome.body, followUps: [] } }, (method, path) => (method === "PUT" && path.includes("checkin") ? json({ date: f.DATE, energy: 2, updatedAt: f.morning.now }) : undefined));
    render(<TodayView />);
    await ready();
    await userEvent.click(screen.getByRole("radio", { name: "Moe" }));
    await waitFor(() => expect(document.querySelector(".v5-feel-st")).toHaveTextContent("Opgeslagen · je advies is voorlopig"));
  });

  it.each([
    ["PENDING", f.nightPending],
    ["MISSING", f.nightMissing],
  ])("night %s: the provisional words follow the served verdict.provisional (first view and after a tap)", async (_n, s) => {
    setActiveLang("nl");
    const noSpots: Status = { ...s, recovery: { ...s.recovery, spots: [] } };
    const home = f.homeFor(noSpots);
    serve(noSpots, { ...home, body: { ...home.body, followUps: [] } }, (method, path) => (method === "PUT" && path.includes("checkin") ? json({ date: f.DATE, energy: 2, updatedAt: s.now }) : undefined));
    render(<TodayView />);
    await ready();
    expect(document.querySelector(".v5-feel-st")).toHaveTextContent("Geeft een voorlopig advies");
    await userEvent.click(screen.getByRole("radio", { name: "Moe" }));
    await waitFor(() => expect(document.querySelector(".v5-feel-st")).toHaveTextContent("Opgeslagen · je advies is voorlopig"));
  });

  it("the words follow the served field, not the night: provisional false with a PENDING night says the normal words", async () => {
    setActiveLang("nl");
    const s: Status = { ...f.nightPending, verdict: { ...f.nightPending.verdict, provisional: false } };
    serve(s);
    render(<TodayView />);
    await ready();
    expect(document.querySelector(".v5-feel-st")).toHaveTextContent("Telt mee in je advies");
  });

  it("evening: the same card, 'Er doet iets pijn' under the status line and the journal row LAST (after it, with a hairline) in the open state and with the spots open", async () => {
    setActiveLang("nl");
    const open: Status = { ...f.evening, verdict: { ...f.evening.verdict, checkin: { done: false, energy: null, spotAnswers: [] } } };
    serve(open);
    const { container } = render(<TodayView />);
    await ready();
    const card = container.querySelector(".v4-check") as HTMLElement;
    const journal = within(card).getByRole("link", { name: /Iets dat je dag kleurde/ });
    const pain = within(card).getByRole("link", { name: /^Er doet iets pijn/ });
    expect(journal).toHaveAttribute("href", "/journal?from=check-in");
    expect(journal.querySelector(".ui-chev")).not.toBeNull(); // N2: the grey chevron of the other rows, not a bold "›"
    expect(journal.querySelector("b[aria-hidden]")).toBeNull();
    expect(pain.nextElementSibling).toBe(journal);
    expect(journal.nextElementSibling).toBeNull();
    expect(card.querySelector(".v5-feel-foot")?.nextElementSibling).toBe(pain);
    expect(card.querySelectorAll(".v5-new")).toHaveLength(1);
    await userEvent.click(within(card).getByRole("button", { name: /^Nog \d zere plek/ }));
    const painOpen = within(card).getByRole("link", { name: /^Er doet iets pijn/ });
    expect(painOpen.previousElementSibling).toBe(card.querySelectorAll(".v4-q")[card.querySelectorAll(".v4-q").length - 1]);
    expect(painOpen.nextElementSibling).toBe(within(card).getByRole("link", { name: /Iets dat je dag kleurde/ }));
    expect(card.querySelectorAll(".v5-new")).toHaveLength(1);
  });

  it("Wijzig opens the words and today's answered spots, all selected, with '✓ Opgeslagen'", async () => {
    setActiveLang("nl");
    serve(after);
    render(<TodayView />);
    await ready();
    await userEvent.click(screen.getByRole("button", { name: "Wijzig" }));
    expect(screen.getByRole("radio", { name: "Oké" })).toHaveAttribute("aria-checked", "true");
    expect(screen.getAllByRole("radio", { checked: true })).toHaveLength(3);
    expect(document.querySelector(".v5-feel-st")).toHaveTextContent(/^Opgeslagen$/);
    expect(screen.queryByRole("button", { name: /^Nog \d zere plek/ })).toBeNull();
  });

  it("a spot answered gets its own line under its track, and after Opnieuw succeeded the focus is on the selected word", async () => {
    setActiveLang("nl");
    let fail = true;
    const fetch = serve(f.morning, f.homeFor(f.morning), (method, path) => {
      if (method !== "PUT") return undefined;
      if (fail) return json({}, 500);
      return json(path.includes("checkin") ? { date: f.DATE, energy: 2, updatedAt: f.morning.now } : f.homeFor(after).body);
    });
    render(<TodayView />);
    await ready();
    await userEvent.click(screen.getByRole("button", { name: "Nog 2 zere plekken" }));
    const row = document.querySelector('[data-q="gastrocnemius-right"]') as HTMLElement;
    await userEvent.click(within(row).getByRole("radio", { name: "Zelfde" }));
    await waitFor(() => expect(row.querySelector(".v4-saved")).toHaveTextContent("niet opgeslagen"));
    fail = false;
    await userEvent.click(within(row).getByRole("button", { name: "Opnieuw" }));
    await waitFor(() => expect(row.querySelector(".v4-saved")).toHaveTextContent("Opgeslagen · telt mee in je advies"));
    expect(within(row).getByRole("radio", { name: "Zelfde" })).toHaveFocus();
    expect(putsOf(fetch)).toHaveLength(2);
  });

  /**
   * A server whose check-in and follow-up PUTs wait until the test answers them, in the order they ARRIVE. `sent` lists what the
   * server received; `answer(i, response)` settles the i-th request. Reads are served from the morning.
   */
  function slowPuts(spots = false, extra?: Handler, status: Status | null = null) {
    const s = status ?? (spots ? f.morning : noSpots());
    const home = f.homeFor(s);
    const base = serve(s, spots ? home : { ...home, body: { ...home.body, followUps: [] } }, extra).getMockImplementation() as (p: string, i?: RequestInit) => Promise<Response>;
    const sent: { path: string; body: unknown }[] = [];
    const waiting: ((r: Response) => void)[] = [];
    vi.stubGlobal(
      "fetch",
      vi.fn((path: string, init?: RequestInit) => {
        if (init?.method !== "PUT") return base(path, init);
        sent.push({ path, body: JSON.parse(String(init.body)) });
        return new Promise<Response>((res) => waiting.push(res));
      }),
    );
    const stored = (body: unknown) => json({ date: f.DATE, energy: (body as { energy?: number }).energy ?? 3, updatedAt: f.morning.now });
    return {
      sent,
      ok: (i: number) => act(async () => waiting[i](stored(sent[i].body))),
      fail: (i: number) => act(async () => waiting[i](json({}, 500))),
      /** 409 NO_FOLLOW_UP: the spot was removed elsewhere meanwhile (refused for good). */
      refuse: (i: number) => act(async () => waiting[i](json({ code: "NO_FOLLOW_UP" }, 409))),
    };
  }
  const noSpots = (s: Status = f.morning): Status => ({ ...s, recovery: { ...s.recovery, spots: [] } });
  const line = () => document.querySelector(".v5-feel-st") as HTMLElement;
  const word = (name: string) => screen.getByRole("radio", { name });
  const selected = (name: string) => expect(word(name)).toHaveAttribute("aria-checked", "true");
  const notSelected = (name: string) => expect(word(name)).toHaveAttribute("aria-checked", "false");

  it("§13.5 saving: one request per track at a time; a tap while one is under way waits and only the LAST waiting tap is sent (the server never ends on an older answer)", async () => {
    setActiveLang("nl");
    const server = slowPuts();
    render(<TodayView />);
    await ready();
    await userEvent.click(word("Moe"));
    await userEvent.click(word("Oké"));
    await userEvent.click(word("Fris"));
    expect(server.sent.map((x) => x.body)).toEqual([{ energy: 2 }]); // Oké and Fris wait
    selected("Fris"); // the card shows the word tapped last
    await server.ok(0);
    await waitFor(() => expect(server.sent.map((x) => x.body)).toEqual([{ energy: 2 }, { energy: 4 }])); // Oké was never sent
    await server.ok(1);
    await waitFor(() => expect(line()).toHaveTextContent(/^Opgeslagen · telt mee in je advies$/));
    selected("Fris");
  });

  it("§13.5 saving: the older answer fails, the newer tap is then sent and decides the selection and the line", async () => {
    setActiveLang("nl");
    const server = slowPuts();
    render(<TodayView />);
    await ready();
    await userEvent.click(word("Moe"));
    await userEvent.click(word("Oké"));
    await server.fail(0);
    await waitFor(() => expect(server.sent).toHaveLength(2));
    selected("Oké");
    notSelected("Moe");
    expect(line()).not.toHaveTextContent("niet opgeslagen"); // nothing failed that the card still shows
    await server.ok(1);
    await waitFor(() => expect(line()).toHaveTextContent(/^Opgeslagen/));
    selected("Oké");
  });

  it("§13.5 saving: the older answer lands, the newer one then fails: the selection is the answer the server STORED, and the line names the failed word", async () => {
    setActiveLang("nl");
    const server = slowPuts();
    render(<TodayView />);
    await ready();
    await userEvent.click(word("Moe"));
    await userEvent.click(word("Oké"));
    await server.ok(0);
    await waitFor(() => expect(server.sent).toHaveLength(2));
    selected("Oké"); // under way: the word tapped last
    expect(line()).toHaveTextContent(/^Telt mee in je advies$/);
    await server.fail(1);
    await waitFor(() => expect(line()).toHaveTextContent("‘Oké’ is niet opgeslagen · Opnieuw"));
    selected("Moe");
    notSelected("Oké");
  });

  it("§13.5 saving: a stored energy that fails goes back to the stored word (no race, one tap)", async () => {
    setActiveLang("nl");
    const server = slowPuts();
    render(<TodayView />);
    await ready();
    await userEvent.click(word("Moe"));
    await server.ok(0);
    await waitFor(() => expect(line()).toHaveTextContent(/^Opgeslagen/));
    await userEvent.click(word("Fris"));
    await server.fail(1);
    await waitFor(() => expect(line()).toHaveTextContent("‘Fris’ is niet opgeslagen · Opnieuw"));
    selected("Moe");
    notSelected("Fris");
  });

  const flush = (ms: number) =>
    act(async () => {
      await vi.advanceTimersByTimeAsync(ms);
    });

  it("§13.5 'Meegenomen': a tap after it takes the line away at once, a failed save then says so with Opnieuw, a stored one says Opgeslagen", async () => {
    setActiveLang("nl");
    vi.useFakeTimers({ shouldAdvanceTime: true });
    const server = slowPuts();
    render(<TodayView />);
    await ready();
    const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
    await user.click(word("Moe"));
    await server.ok(0);
    await flush(1300);
    await waitFor(() => expect(line()).toHaveTextContent("Meegenomen · je advies blijft Rustige dag"));
    await user.click(word("Fris"));
    expect(line()).not.toHaveTextContent("Meegenomen");
    await server.fail(1);
    await waitFor(() => expect(line()).toHaveTextContent("‘Fris’ is niet opgeslagen · Opnieuw"));
    expect(line()).not.toHaveTextContent("Meegenomen");
    selected("Moe");
    await user.click(within(line()).getByRole("button", { name: "Opnieuw" }));
    await server.ok(2);
    await waitFor(() => expect(line()).toHaveTextContent(/^Opgeslagen · telt mee in je advies$/));
    selected("Fris");
  });

  it("§13.5 'Meegenomen': a save that lands late and one that fails never end in 'Meegenomen' above a failed line (spot fails after the others are stored)", async () => {
    setActiveLang("nl");
    vi.useFakeTimers({ shouldAdvanceTime: true });
    const server = slowPuts(true);
    render(<TodayView />);
    await ready();
    const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
    await user.click(word("Moe"));
    await server.ok(0);
    await user.click(screen.getByRole("button", { name: "Nog 2 zere plekken" }));
    await user.click(screen.getAllByRole("radio", { name: "Zelfde" })[0]); // slow
    await user.click(screen.getAllByRole("radio", { name: "Beter" })[1]); // fast
    await server.ok(2);
    await flush(1300); // the wait is over, a save is still under way: no re-read yet
    expect(screen.queryByText(/Meegenomen/)).toBeNull();
    await server.fail(1);
    await flush(100);
    const row = document.querySelector('[data-q="gastrocnemius-right"]') as HTMLElement;
    await waitFor(() => expect(row.querySelector(".v4-saved")).toHaveTextContent("‘Zelfde’ is niet opgeslagen · Opnieuw"));
    await flush(2000);
    expect(screen.queryByText(/Meegenomen/)).toBeNull();
    expect(line()).not.toHaveTextContent("Meegenomen");
  });

  it("§13.5 'Meegenomen': a tap a second after the first save restarts the wait; the line says it only once the last answer is stored", async () => {
    setActiveLang("nl");
    vi.useFakeTimers({ shouldAdvanceTime: true });
    const server = slowPuts();
    const fetch = vi.mocked(globalThis.fetch);
    render(<TodayView />);
    await ready();
    const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
    await user.click(word("Moe"));
    await server.ok(0);
    await flush(1000);
    await user.click(word("Oké")); // slow line
    await flush(1500); // the first wait would have run out here
    expect(fetch.mock.calls.filter((c) => c[0] === "/api/status")).toHaveLength(1); // no re-read while "Oké" is open
    expect(screen.queryByText(/Meegenomen/)).toBeNull();
    await server.ok(1);
    await flush(1300);
    await waitFor(() => expect(line()).toHaveTextContent("Meegenomen · je advies blijft Rustige dag"));
    selected("Oké");
  });

  describe("§13.5 the queue belongs to the day, not to the card", () => {
    it("'Moe' then 'Oké' on a slow line, the person leaves before 'Moe' lands: 'Oké' is sent, and coming back shows it as stored", async () => {
      setActiveLang("nl");
      const server = slowPuts();
      const first = render(<TodayView />);
      await ready();
      await userEvent.click(word("Moe"));
      await userEvent.click(word("Oké")); // waits behind "Moe"
      first.unmount(); // another page
      await server.ok(0);
      await waitFor(() => expect(server.sent.map((x) => x.body)).toEqual([{ energy: 2 }, { energy: 3 }])); // the last answer is not lost
      await server.ok(1);
      render(<TodayView />); // back on Vandaag (the status says nothing yet: it was read before the answers landed)
      await ready();
      selected("Oké");
      expect(line()).toHaveTextContent(/^Opgeslagen/);
    });

    it("the same, and the last answer fails: coming back shows the stored word and the failed line", async () => {
      setActiveLang("nl");
      const server = slowPuts();
      const first = render(<TodayView />);
      await ready();
      await userEvent.click(word("Moe"));
      await userEvent.click(word("Oké"));
      first.unmount();
      await server.ok(0);
      await waitFor(() => expect(server.sent).toHaveLength(2));
      await server.fail(1);
      render(<TodayView />);
      await ready();
      selected("Moe");
      expect(line()).toHaveTextContent("‘Oké’ is niet opgeslagen · Opnieuw");
    });

    it("leave and come back while a request runs, then tap again: never two requests for one track at the same time", async () => {
      setActiveLang("nl");
      const server = slowPuts();
      const first = render(<TodayView />);
      await ready();
      await userEvent.click(word("Moe"));
      first.unmount();
      render(<TodayView />);
      await ready();
      selected("Moe"); // the running request is the card's again
      await userEvent.click(word("Oké"));
      expect(server.sent.map((x) => x.body)).toEqual([{ energy: 2 }]); // "Oké" waits
      await server.ok(0);
      await waitFor(() => expect(server.sent.map((x) => x.body)).toEqual([{ energy: 2 }, { energy: 3 }]));
    });

    it("leaving within 1.2 s after a tap: the re-read stays due while no card is there, and runs once when the card is back", async () => {
      setActiveLang("nl");
      vi.useFakeTimers({ shouldAdvanceTime: true });
      const server = slowPuts();
      const fetch = vi.mocked(globalThis.fetch);
      const statusReads = () => fetch.mock.calls.filter((c) => c[0] === "/api/status").length;
      const first = render(<TodayView />);
      await ready();
      const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
      await user.click(word("Moe"));
      await server.ok(0);
      first.unmount();
      expect(statusReads()).toBe(1);
      await flush(6000);
      expect(statusReads()).toBe(1); // nobody to show it to: still due
      render(<TodayView />);
      await ready();
      selected("Moe");
      // the new page's own read, and the due re-read, once; the heading can be there before the card's effect starts that re-read (slow CI)
      await waitFor(() => expect(statusReads()).toBe(3));
      await flush(5000);
      expect(statusReads()).toBe(3);
    });

    /** The status with the energy answered (`done` as the server says it); no spots. */
    const checkinOf = (energy: number | null, done = false): Status => {
      const s = noSpots();
      return { ...s, verdict: { ...s.verdict, checkin: { done, energy, spotAnswers: [] } } };
    };
    /** A status GET that is held until the test lets it land (it STARTS when asked): for a read that started before an answer was stored. */
    function heldStatus() {
      let release: (r: Response) => void = () => undefined;
      let armed = false;
      let promise: Promise<Response> | null = null;
      return {
        arm: () => {
          armed = true;
          promise = new Promise<Response>((r) => (release = r));
        },
        release: (s: Status) => release(json(s)),
        handler: ((method: string, path: string) => {
          if (method !== "GET" || path !== "/api/status" || !armed) return undefined;
          armed = false; // the read that follows is the server's own answer
          return promise as unknown as Response; // adopted as a promise by the mock
        }) as Handler,
      };
    }
    const statusReads = () => vi.mocked(globalThis.fetch).mock.calls.filter((c) => c[0] === "/api/status").length;

    it("own save 'Moe', another page, the coach stores 'Fris', back on Vandaag: 'Fris' is selected", async () => {
      setActiveLang("nl");
      let coach = false;
      const server = slowPuts(false, (method, path) => (method === "GET" && path === "/api/status" && coach ? json(checkinOf(4)) : undefined));
      const first = render(<TodayView />);
      await ready();
      await userEvent.click(word("Moe"));
      await server.ok(0);
      first.unmount();
      coach = true; // the coach's card stored "Fris" while Vandaag was not on screen
      render(<TodayView />);
      await ready();
      selected("Fris");
      notSelected("Moe");
    });

    it("'Oké' stored, then a status whose read STARTED before arrives with 'Moe': 'Oké' stays", async () => {
      setActiveLang("nl");
      const held = heldStatus();
      const server = slowPuts(false, held.handler);
      const first = render(<TodayView />);
      await ready();
      await userEvent.click(word("Oké")); // slow line
      first.unmount();
      held.arm();
      render(<TodayView />); // its status read starts now ...
      await server.ok(0); // ... "Oké" is stored ...
      held.release(checkinOf(2)); // ... and the older read lands with "Moe"
      await screen.findByRole("radio", { name: "Oké" });
      selected("Oké");
      notSelected("Moe");
      expect(line()).toHaveTextContent(/^Opgeslagen/);
    });

    it("'Moe' stored; 'Oké' then 'Fris' on a slow line, leave, come back: the card is open, 'Fris' is sent and shown", async () => {
      setActiveLang("nl");
      const server = slowPuts(false, undefined, checkinOf(2, true));
      const first = render(<TodayView />);
      await ready();
      await userEvent.click(screen.getByRole("button", { name: "Wijzig" }));
      await userEvent.click(word("Oké")); // slow
      await userEvent.click(word("Fris")); // waits
      first.unmount();
      render(<TodayView />); // the status still says "Moe": the card would be collapsed, but a save is under way
      await screen.findByRole("radio", { name: "Fris" });
      selected("Fris");
      await server.ok(0);
      await waitFor(() => expect(server.sent.map((x) => x.body)).toEqual([{ energy: 3 }, { energy: 4 }]));
      await server.ok(1);
      selected("Fris");
      expect(line()).toHaveTextContent(/^Opgeslagen/);
    });

    it("'Wijzig' on a status older than a stored answer opens the tracks and leaves the queue alone: 'Oké' stays", async () => {
      setActiveLang("nl");
      const held = heldStatus();
      const server = slowPuts(false, held.handler, checkinOf(2, true));
      const first = render(<TodayView />);
      await ready();
      await userEvent.click(screen.getByRole("button", { name: "Wijzig" }));
      await userEvent.click(word("Oké"));
      first.unmount();
      held.arm();
      render(<TodayView />); // reads "Moe" (started before the answer was stored)
      await server.ok(0);
      held.release(checkinOf(2, true));
      await userEvent.click(await screen.findByRole("button", { name: "Wijzig" })); // collapsed: nothing is running any more
      selected("Oké");
      notSelected("Moe");
    });

    it("'Moe' stored, 'Oké' slow, leave, come back, it fails: the card is open and names 'Oké' with Opnieuw", async () => {
      setActiveLang("nl");
      const server = slowPuts(false, undefined, checkinOf(2, true));
      const first = render(<TodayView />);
      await ready();
      await userEvent.click(screen.getByRole("button", { name: "Wijzig" }));
      await userEvent.click(word("Oké"));
      first.unmount();
      render(<TodayView />);
      await screen.findByRole("radio", { name: "Oké" });
      await server.fail(0);
      expect(line()).toHaveTextContent("‘Oké’ is niet opgeslagen · Opnieuw");
      selected("Moe");
      expect(within(line()).getByRole("button", { name: "Opnieuw" })).toBeInTheDocument();
    });

    it("card 'Zelfde' (slow), 'Slechter' (waits), spot page 'Beter': the server ends on 'Beter' and both pages show it", async () => {
      setActiveLang("nl");
      const server = slowPuts(true, (method, path) => (method === "GET" && path === "/api/healing/gastrocnemius-right" ? json(f.healingCalf) : undefined));
      const card = render(<TodayView />);
      await ready();
      await userEvent.click(screen.getByRole("button", { name: "Nog 2 zere plekken" }));
      const row = () => document.querySelector('[data-q="gastrocnemius-right"]') as HTMLElement;
      await userEvent.click(within(row()).getByRole("radio", { name: "Zelfde" }));
      await userEvent.click(within(row()).getByRole("radio", { name: "Slechter" }));
      card.unmount();
      const page = render(<SpotView part="gastrocnemius-right" />);
      await userEvent.click(await screen.findByRole("radio", { name: "Beter" }));
      await server.ok(0);
      await waitFor(() => expect(server.sent.map((x) => (x.body as { answer: string }).answer)).toEqual(["SAME", "BETTER"])); // "Slechter" never goes
      await server.ok(1);
      expect(screen.getByRole("radio", { name: "Beter" })).toHaveAttribute("aria-checked", "true");
      page.unmount();
      render(<TodayView />);
      await ready();
      await userEvent.click(screen.getByRole("button", { name: "Nog 2 zere plekken" }));
      expect(within(row()).getByRole("radio", { name: "Beter" })).toHaveAttribute("aria-checked", "true");
    });

    it("a spot that failed on the card and was answered on its page: the failure is gone and 'Meegenomen' can come", async () => {
      setActiveLang("nl");
      const oneSpot: Status = { ...f.morning, recovery: { ...f.morning.recovery, spots: [f.calf] } };
      const server = slowPuts(true, (method, path) => (method === "GET" && path === "/api/healing/gastrocnemius-right" ? json(f.healingCalf) : undefined), oneSpot);
      const first = render(<TodayView />);
      await ready();
      await userEvent.click(word("Moe"));
      await server.ok(0);
      await userEvent.click(screen.getByRole("button", { name: /^Nog 1 zere plek/ }));
      const row = () => document.querySelector('[data-q="gastrocnemius-right"]') as HTMLElement;
      await userEvent.click(within(row()).getByRole("radio", { name: "Zelfde" }));
      await server.fail(1);
      await waitFor(() => expect(row().querySelector(".v4-saved")).toHaveTextContent("niet opgeslagen"));
      first.unmount();
      const page = render(<SpotView part="gastrocnemius-right" />);
      await userEvent.click(await screen.findByRole("radio", { name: "Beter" }));
      await server.ok(2);
      page.unmount();
      render(<TodayView />);
      await ready();
      expect(await screen.findByText(/Meegenomen · je advies/, undefined, { timeout: 4000 })).toBeInTheDocument();
      await userEvent.click(screen.getByRole("button", { name: /^Nog 1 zere plek/ }));
      expect(row().querySelector(".v4-saved")).not.toHaveTextContent("niet opgeslagen");
      expect(within(row()).getByRole("radio", { name: "Beter" })).toHaveAttribute("aria-checked", "true");
    });

    it("BL-233: 'Wijzig' asks a spot answered 'Weg' today with its name only, also when an older /api/home still lists its follow-up", async () => {
      setActiveLang("nl");
      const checkin = { done: true, energy: 2, spotAnswers: [{ part: "gastrocnemius-right", answer: "GONE" as const }] };
      const s: Status = { ...noSpots(), verdict: { ...f.morning.verdict, checkin } };
      const open = f.homeFor(f.morning);
      // answered, and a follow-up of the same part: /api/home and /api/status are two reads, so one can be older
      const today = [{ ...open.body.followUps[0].last, part: "gastrocnemius-right", answer: "GONE" }];
      slowPuts(false, (method, path) => (method === "GET" && path === "/api/home" ? json({ ...open, body: { ...open.body, followUps: open.body.followUps.slice(0, 1), today } }) : undefined), s);
      render(<TodayView />);
      await ready();
      await userEvent.click(screen.getByRole("button", { name: "Wijzig" }));
      const row = document.querySelector('[data-q="gastrocnemius-right"]') as HTMLElement;
      expect(within(row).getByRole("radio", { name: "Weg" })).toHaveAttribute("aria-checked", "true");
      expect(row.querySelector(".sev")).toBeNull();
      expect(row.querySelector(".v4-q-d")).toHaveTextContent(/^$/);
    });

    it("BL-233: a spot that failed and is not listed any more (no follow-up, no answer, not open) keeps its row with Opnieuw; no mark, kind or day", async () => {
      setActiveLang("nl");
      let gone = false;
      const closed: Status = { ...noSpots(), verdict: { ...f.morning.verdict, checkin: { done: true, energy: 2, spotAnswers: [] } } };
      const home = f.homeFor(closed);
      const server = slowPuts(true, (method, path) => {
        if (method !== "GET" || !gone) return undefined;
        if (path === "/api/status") return json(closed);
        return path === "/api/home" ? json({ ...home, body: { ...home.body, followUps: [] } }) : undefined;
      });
      const first = render(<TodayView />);
      await ready();
      await userEvent.click(screen.getByRole("button", { name: "Nog 2 zere plekken" }));
      const row = () => document.querySelector('[data-q="gastrocnemius-right"]') as HTMLElement;
      await userEvent.click(within(row()).getByRole("radio", { name: "Slechter" }));
      first.unmount();
      await server.fail(0);
      gone = true;
      render(<TodayView />);
      await ready();
      expect(row()).toHaveTextContent("‘Slechter’ is niet opgeslagen · Opnieuw");
      expect(row().querySelector(".sev")).toBeNull();
      expect(row().querySelector(".v4-q-d")).toHaveTextContent(/^$/);
      expect(document.querySelectorAll("[data-q]")).toHaveLength(2); // the energy word and this spot; the other one is not asked any more
      await userEvent.click(within(row()).getByRole("button", { name: "Opnieuw" }));
      expect(server.sent).toHaveLength(2);
      expect(server.sent[1]).toEqual(server.sent[0]); // the same answer again
    });

    it("§13.5 refused for good: the spot's line says so with no Opnieuw, the track goes back, the tap that waited behind it is dropped; the next visit of the card is without it", async () => {
      setActiveLang("nl");
      const server = slowPuts(true);
      const first = render(<TodayView />);
      await ready();
      await userEvent.click(screen.getByRole("button", { name: "Nog 2 zere plekken" }));
      const row = () => document.querySelector('[data-q="gastrocnemius-right"]') as HTMLElement;
      await userEvent.click(within(row()).getByRole("radio", { name: "Slechter" }));
      await userEvent.click(within(row()).getByRole("radio", { name: "Beter" })); // waits behind it
      await server.refuse(0);
      expect(row().querySelector(".v4-saved")).toHaveTextContent("Deze plek staat niet meer open, je antwoord is niet opgeslagen.");
      expect(within(row()).queryByRole("button", { name: "Opnieuw" })).toBeNull();
      expect(within(row()).getByRole("radio", { name: "Slechter" })).toHaveAttribute("aria-checked", "false");
      expect(within(row()).getByRole("radio", { name: "Beter" })).toHaveAttribute("aria-checked", "false");
      expect(server.sent).toHaveLength(1); // the waiting tap was dropped, not sent
      first.unmount();
      render(<TodayView />);
      await ready();
      // not held: the card does not open itself for it, and the refusal is gone
      expect(screen.getByRole("button", { name: "Nog 2 zere plekken" })).toBeInTheDocument();
      expect(document.querySelector('[data-q="gastrocnemius-right"]')).toBeNull();
    });

    it("BL-295: a spot reported for the first time today is not counted in the link, even when an older /api/home still lists its follow-up", async () => {
      setActiveLang("nl");
      const day1 = { ...f.calf, part: "wrist-left", since: f.morning.date, day: 1 };
      const s: Status = { ...f.morning, recovery: { ...f.morning.recovery, spots: [...f.morning.recovery.spots, day1] } };
      const home = f.homeFor(s);
      const listed = { ...home, body: { ...home.body, followUps: [...home.body.followUps, { part: "wrist-left", last: { date: s.date, kind: day1.kind, severity: day1.severity }, onsetAfter: [], since: s.date }] } };
      slowPuts(true, (method, path) => (method === "GET" && path === "/api/home" ? json(listed) : undefined), s);
      render(<TodayView />);
      await ready();
      expect(screen.getByRole("button", { name: "Nog 2 zere plekken" })).toBeInTheDocument();
      await userEvent.click(screen.getByRole("button", { name: "Nog 2 zere plekken" }));
      expect(document.querySelector('[data-q="wrist-left"]')).toBeNull();
    });

    it("the re-read comes due while the page is still loading: it is not spent there, it runs once when the card is back", async () => {
      setActiveLang("nl");
      vi.useFakeTimers({ shouldAdvanceTime: true });
      const held = heldStatus();
      const server = slowPuts(false, held.handler);
      const first = render(<TodayView />);
      await ready();
      const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
      await user.click(word("Moe"));
      await server.ok(0);
      first.unmount();
      held.arm();
      render(<TodayView />); // loading: the status read is held
      await flush(3000); // the 1.2 s wait is over while no card is on screen
      expect(statusReads()).toBe(2); // the first page's read and this page's own, no re-read yet
      held.release(checkinOf(null));
      await screen.findByRole("radio", { name: "Moe" });
      await waitFor(() => expect(statusReads()).toBe(3)); // the card is back: the planned re-read runs
      await flush(5000);
      expect(statusReads()).toBe(3); // once
    });

    it("a newer status fills in: an answer given on the spot page (or another device) shows as selected, and 'Meegenomen' can still come", async () => {
      setActiveLang("nl");
      vi.useFakeTimers({ shouldAdvanceTime: true });
      const elsewhere: Status = { ...f.morning, verdict: { ...f.morning.verdict, checkin: { done: false, energy: 2, spotAnswers: [{ part: "knee-left", answer: "BETTER" }] } } };
      let stored = false;
      // the spot's question stays in this visit's card (home still lists it); the re-read after the energy tap serves the newer status
      serve(f.morning, f.homeFor(f.morning), (method, path) => {
        if (method === "PUT") {
          stored = true;
          return json({ date: f.DATE, energy: 2, updatedAt: f.morning.now });
        }
        return stored && path === "/api/status" ? json(elsewhere) : undefined;
      });
      render(<TodayView />);
      await ready();
      const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
      await user.click(screen.getByRole("button", { name: "Nog 2 zere plekken" }));
      const knee = document.querySelector('[data-q="knee-left"]') as HTMLElement;
      expect(within(knee).queryAllByRole("radio", { checked: true })).toHaveLength(0);
      await user.click(within(document.querySelector('[data-q="gastrocnemius-right"]') as HTMLElement).getByRole("radio", { name: "Zelfde" }));
      await flush(1300);
      await waitFor(() => expect(within(knee).getByRole("radio", { name: "Beter" })).toHaveAttribute("aria-checked", "true"));
      expect(knee.querySelector(".v4-saved")).toBeEmptyDOMElement(); // no own save, no line of its own
    });

    it("the date changes with the page open: a fresh card, nothing selected, no 'Meegenomen' from yesterday", async () => {
      setActiveLang("nl");
      vi.useFakeTimers({ shouldAdvanceTime: true });
      const tomorrow: Status = { ...noSpots(), date: "2026-11-23", verdict: { ...noSpots().verdict, checkin: { done: false, energy: null, spotAnswers: [] } } };
      let stored = false;
      const home = f.homeFor(noSpots());
      serve(noSpots(), { ...home, body: { ...home.body, followUps: [] } }, (method, path) => {
        if (method === "PUT") {
          stored = true;
          return json({ date: f.DATE, energy: 2, updatedAt: f.morning.now });
        }
        return stored && path === "/api/status" ? json(tomorrow) : undefined;
      });
      render(<TodayView />);
      await ready();
      const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
      await user.click(word("Moe"));
      await flush(1300);
      await waitFor(() => expect(document.querySelector(".v3-date")).toHaveTextContent("Maandag 23 november"));
      expect(screen.getAllByRole("radio")).toHaveLength(5);
      expect(screen.queryAllByRole("radio", { checked: true })).toHaveLength(0);
      expect(line()).toHaveTextContent(/^Telt mee in je advies$/);
    });

    it("log out with a tap waiting: no request follows, and the next account sees nothing of the queue", async () => {
      setActiveLang("nl");
      const server = slowPuts(false, (method, path) => (method === "POST" && path === "/api/auth/logout" ? new Response(null, { status: 204 }) : undefined));
      const first = render(<TodayView />);
      await ready();
      await userEvent.click(word("Moe"));
      await userEvent.click(word("Oké")); // waits
      await logout();
      await server.ok(0); // the first answer lands after the log-out
      await new Promise((r) => setTimeout(r, 30));
      expect(server.sent.map((x) => x.body)).toEqual([{ energy: 2 }]); // "Oké" is never sent
      first.unmount();
      render(<TodayView />); // the next account
      await ready();
      expect(screen.queryAllByRole("radio", { checked: true })).toHaveLength(0);
    });
  });

  it("§13.5 'Meegenomen': the re-read is a changed advice: 'je advies is nu …'", async () => {
    setActiveLang("nl");
    vi.useFakeTimers({ shouldAdvanceTime: true });
    const s = noSpots();
    const easier: Status = { ...s, verdict: { ...s.verdict, call: { ...s.verdict.call, level: "REST" } } };
    let stored = false;
    serve(s, { ...f.homeFor(s), body: { ...f.homeFor(s).body, followUps: [] } }, (method, path) => {
      if (method === "PUT") {
        stored = true;
        return json({ date: f.DATE, energy: 2, updatedAt: f.morning.now });
      }
      return stored && path === "/api/status" ? json(easier) : undefined;
    });
    render(<TodayView />);
    await ready();
    const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
    await user.click(word("Moe"));
    await flush(1500);
    await waitFor(() => expect(line()).toHaveTextContent(/Meegenomen · je advies is nu \S/));
  });

  it("§13.5 a spot answered says it in its own line with the provisional words while the night is pending", async () => {
    setActiveLang("nl");
    serve(f.nightPending, f.homeFor(f.nightPending), (method, path) => (method === "PUT" && path.includes("follow-up") ? json(f.homeFor(after).body) : undefined));
    render(<TodayView />);
    await ready();
    await userEvent.click(screen.getByRole("button", { name: /^Nog \d zere plek/ }));
    const row = document.querySelector('[data-q="gastrocnemius-right"]') as HTMLElement;
    expect(row.querySelector(".v4-saved")).toBeEmptyDOMElement(); // there from the moment its track is open
    await userEvent.click(within(row).getByRole("radio", { name: "Zelfde" }));
    await waitFor(() => expect(row.querySelector(".v4-saved")).toHaveTextContent("Opgeslagen · je advies is voorlopig"));
  });

  it("§13.5 Opnieuw: it stays in place and cannot be used while it sends; failed again = it keeps the focus; stored = the focus goes to the selected word", async () => {
    setActiveLang("nl");
    const server = slowPuts();
    render(<TodayView />);
    await ready();
    await userEvent.click(word("Moe"));
    await server.fail(0);
    const retry = await within(line()).findByRole("button", { name: "Opnieuw" });
    retry.focus();
    await userEvent.click(retry);
    expect(server.sent).toHaveLength(2);
    const sending = within(line()).getByRole("button", { name: "Opnieuw" });
    expect(sending).toBe(retry); // still the same button, in place
    expect(sending).toHaveAttribute("aria-disabled", "true");
    await userEvent.click(sending); // not usable while it sends
    expect(server.sent).toHaveLength(2);
    await server.fail(1);
    await waitFor(() => expect(within(line()).getByRole("button", { name: "Opnieuw" })).not.toHaveAttribute("aria-disabled"));
    expect(within(line()).getByRole("button", { name: "Opnieuw" })).toHaveFocus();
    await userEvent.click(within(line()).getByRole("button", { name: "Opnieuw" }));
    await server.ok(2);
    await waitFor(() => expect(line()).toHaveTextContent(/^Opgeslagen/));
    expect(word("Moe")).toHaveFocus();
  });

  it("§13.5 Opnieuw: the focus is not pulled back when it moved to another control while the retry was under way", async () => {
    setActiveLang("nl");
    const server = slowPuts();
    render(<TodayView />);
    await ready();
    await userEvent.click(word("Moe"));
    await server.fail(0);
    const retry = await within(line()).findByRole("button", { name: "Opnieuw" });
    await userEvent.click(retry);
    word("Vol").focus(); // the person went on to another word of the track without tapping it
    await server.ok(1);
    await waitFor(() => expect(line()).toHaveTextContent(/^Opgeslagen/));
    expect(word("Vol")).toHaveFocus();
  });

  it("the next visit renders collapsed: 'Meegenomen: …' + Wijzig, no tracks", async () => {
    setActiveLang("nl");
    serve(after);
    const { container } = render(<TodayView />);
    await ready();
    expect(container.querySelector("[data-collapsed]")).toHaveTextContent(/^✓Meegenomen: je voelt je oké/);
    expect(screen.getByText(/je voelt je oké/)).toHaveTextContent(/Je advies: Rustige dag\./);
    expect(screen.queryAllByRole("radiogroup")).toHaveLength(0);
    expect(screen.getByRole("button", { name: "Wijzig" })).toBeInTheDocument();
  });

  it("keyboard: arrow keys move the focus inside a track, Space selects (= saves)", async () => {
    setActiveLang("nl");
    const fetch = serveCheckin();
    render(<TodayView />);
    await ready();
    const energy = screen.getByRole("radiogroup", { name: "Hoe voel je je?" });
    const radios = within(energy).getAllByRole("radio");
    expect(radios.map((r) => r.tabIndex)).toEqual([0, -1, -1, -1, -1]);
    radios[0].focus();
    await userEvent.keyboard("{ArrowRight}{ArrowRight}");
    expect(radios[2]).toHaveFocus();
    expect(putsOf(fetch)).toHaveLength(0);
    await userEvent.keyboard(" ");
    await waitFor(() => expect(putsOf(fetch)).toEqual([["/api/checkin/today", { energy: 3 }]]));
    expect(radios[2]).toHaveAttribute("aria-checked", "true");
  });

  it("with three spots: 2 rows + 'en 1 andere' under Herstel; 'Nog 3 zere plekken' opens all three at once, focus on the first track; 'Nog 1 plek' for one", async () => {
    setActiveLang("nl");
    serve(f.threeSpots);
    const { container, unmount } = render(<TodayView />);
    await ready();
    expect(container.querySelectorAll(".v3-heal .v3-spot")).toHaveLength(2);
    expect(screen.getByRole("link", { name: /^en 1 andere: rechter voorste schouder/ })).toHaveAttribute("href", "/body/front-deltoid-right");
    expect(screen.getByText("Telt mee in je advies")).toBeInTheDocument();
    expect(screen.queryAllByRole("radio", { name: "Weg" })).toHaveLength(0);
    await userEvent.click(screen.getByRole("button", { name: "Nog 3 zere plekken" }));
    expect(screen.getAllByRole("radio", { name: "Weg" })).toHaveLength(4); // the three spots and the all-spots row above them (BL-264)
    expect(screen.queryByRole("button", { name: /^Nog \d zere plek/ })).toBeNull();
    expect(within(screen.getAllByRole("radiogroup")[1]).getAllByRole("radio")[0]).toHaveFocus(); // the all-spots row's first answer (the energy track is [0]); with fewer than three spots the first spot's
    unmount();
    const one: Status = { ...f.morning, recovery: { ...f.morning.recovery, spots: [f.calf] } };
    const home = f.homeFor(one);
    serve(one, { ...home, body: { ...home.body, followUps: home.body.followUps.slice(0, 1) } });
    render(<TodayView />);
    await ready();
    expect(await screen.findByRole("button", { name: "Nog 1 zere plek" })).toBeInTheDocument();
  });

  it("energy stored earlier, spots due: the five words stand there with the stored word selected and '✓ Opgeslagen' beside the spots link", async () => {
    setActiveLang("nl");
    const stored: Status = { ...f.morning, verdict: { ...f.morning.verdict, checkin: { done: true, energy: 4, spotAnswers: [] } } };
    serve(stored);
    render(<TodayView />);
    await ready();
    expect(screen.getByRole("radio", { name: "Fris" })).toHaveAttribute("aria-checked", "true");
    expect(document.querySelector(".v5-feel-st")).toHaveTextContent(/^Opgeslagen$/);
    expect(screen.getByRole("button", { name: "Nog 2 zere plekken" })).toBeInTheDocument();
  });

  it("without /api/home the answers still show; the panel asks only for energy", async () => {
    setActiveLang("nl");
    serve(f.morning, new TypeError("down"));
    render(<TodayView />);
    await ready();
    expect(screen.getByText("Telt mee in je advies")).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /^Nog \d zere plek/ })).toBeNull();
    expect(screen.getAllByRole("radiogroup")).toHaveLength(1);
  });
});

describe("Today: states (§10), same positions, only the words change", () => {
  it("night not in: outline stair 'Advies volgt', 'Gereedheid volgt', the arrival time, Nu ophalen, the check-in open with 'voorlopig advies'", async () => {
    setActiveLang("nl");
    // ADR 0048 R29: the run is followed on GET /api/sync/status (the run that had ended before the tap is run 1; ours is run 2)
    let posted = false;
    const run = (id: number) => ({ id, trigger: "MANUAL", status: "SUCCEEDED", startedAt: "2026-12-08T05:00:00Z", finishedAt: "2026-12-08T05:01:00Z", error: null });
    const fetch = serve(f.nightPending, f.homeFor(f.nightPending), (method, path) => {
      if (method === "POST" && path === "/api/sync") {
        posted = true;
        return new Response(null, { status: 202 });
      }
      if (path === "/api/sync/status") return json({ enabled: true, disabledReason: null, running: false, lastRun: run(posted ? 2 : 1), streams: [] });
      return undefined;
    });
    const { container } = render(<TodayView />);
    await ready();
    expect(screen.getByRole("img", { name: "Advies: Advies volgt" })).toHaveAttribute("data-step", "0");
    expect(container.querySelector(".v3-score")).toHaveTextContent("Gereedheid volgt");
    expect(screen.getByRole("heading", { level: 1 })).toHaveTextContent("Je slaap is nog niet binnen. Begin rustig: zaterdag was zwaar.");
    expect(container.querySelector(".v3-because")).toHaveTextContent("Je slaap komt hier meestal binnen rond 07:30.");
    expect(words(container)).toEqual(["Je bouwt op", "Komt met je slaap", "Komt met je slaap"]);
    expect(container.querySelectorAll(".v3-word.v3-wait")).toHaveLength(2);
    expect(container.querySelector(".v3-heal")).not.toBeNull();
    // The check-in is open; Nu ophalen is the ONE ink button on the screen (D6, ADR 0028 item 12): the ask steps down
    // to the outline capsule while the night is pending.
    expect(document.querySelector(".v5-feel-st")).toHaveTextContent("Geeft een voorlopig advies");
    expect(Array.from(container.querySelectorAll(".v3-btn, .ui-btn")).map((b) => b.textContent)).toEqual(["Nu ophalen"]);
    expect(container.querySelector(".v4-check .ui-btn2")).toBeNull();
    expect(container.querySelector(".v5-why-fits")).toHaveTextContent(/^Al bekend/);
    expect(container.querySelector(".v3-top")).toHaveTextContent(/Laatste sync gisteren/);

    vi.useFakeTimers({ shouldAdvanceTime: true });
    fireEvent.click(screen.getByRole("button", { name: "Nu ophalen" }));
    await waitFor(() => expect(fetch.mock.calls.some((c) => c[0] === "/api/sync" && c[1]?.method === "POST")).toBe(true));
    expect(await screen.findByRole("status")).toHaveTextContent("Bezig met ophalen.");
    const statusReads = () => fetch.mock.calls.filter((c) => c[0] === "/api/status").length;
    const before = statusReads();
    await act(async () => {
      await vi.advanceTimersByTimeAsync(3100); // one beat: the run is over, the page is read once
    });
    await waitFor(() => expect(statusReads()).toBe(before + 1));
  });

  it("night missing: 'Geen slaap ontvangen' in Herstel and Slaap, no pending mark", async () => {
    setActiveLang("nl");
    serve(f.nightMissing);
    const { container } = render(<TodayView />);
    await ready();
    expect(words(container)).toEqual(["Je bouwt op", "Geen slaap ontvangen", "Geen slaap ontvangen"]);
    expect(container.querySelector(".v3-mini .v3-pending")).toBeNull();
    expect(screen.queryByRole("button", { name: "Nu ophalen" })).toBeNull();
  });

  it("learning: outline stair 'We leren je kennen', learning rows per domain, raw values as words", async () => {
    setActiveLang("nl");
    serve(f.learning);
    const { container } = render(<TodayView />);
    await ready();
    expect(screen.getByRole("img", { name: "Advies: We leren je kennen" })).toBeInTheDocument();
    const rows = within(screen.getByRole("list", { name: "Wat we al kennen" })).getAllByRole("listitem");
    expect(rows.map((r) => r.textContent)).toEqual(["Slaapwerkt al", "Herstel5 van 14 dagen", "Presteren5 van 28 dagen"]);
    expect(words(container)).toEqual(["2 trainingen", "HRV 49 ms", "Goed geslapen"]);
    expect(screen.queryByRole("link", { name: /Gereedheid/ })).toBeNull();
    expect(container.querySelector(".v3-answer[data-domain=RECOVERY] .v3-line")).toHaveTextContent(/soepel/);
  });

  it("evening: bedtime, the day's Body Battery, Meegenomen and the journal row", async () => {
    setActiveLang("nl");
    serve(f.evening);
    const { container } = render(<TodayView />);
    await ready();
    expect(screen.getByRole("heading", { level: 1 })).toHaveTextContent("Je hield het licht, zoals je lijf vroeg. Ga rond 22:45 slapen.");
    expect(container.querySelector(".m-bb")).not.toBeNull();
    expect(screen.getByText(/Meegenomen:/)).toBeInTheDocument();
    expect(screen.getByRole("link", { name: /Iets dat je dag kleurde\?/ })).toHaveAttribute("href", "/journal?from=check-in");
    expect(container.querySelector(".v5-why-fits")).toHaveTextContent(/^Slaap/);
    expect(container.querySelector("[data-phase=EVENING]")).not.toBeNull();
  });

  it("'Wijzig' re-opens the panel with the saved energy selected", async () => {
    setActiveLang("nl");
    serve(f.evening);
    render(<TodayView />);
    await ready();
    await userEvent.click(screen.getByRole("button", { name: "Wijzig" }));
    expect(screen.getByRole("radio", { name: "Oké" })).toHaveAttribute("aria-checked", "true");
  });

  it("after a session: today's session in the because line and in Presteren", async () => {
    setActiveLang("nl");
    serve(f.afterSession);
    const { container } = render(<TodayView />);
    await ready();
    expect(screen.getByRole("heading", { level: 1 })).toHaveTextContent("Je bewoog licht, zoals gevraagd. Rust nu verder.");
    expect(container.querySelector(".v3-because")).toHaveTextContent("Vandaag yoga 0:45, licht.");
    expect(container.querySelector(".v3-answer[data-domain=PERFORMING] .v3-line")).toHaveTextContent(/^Vandaag: yoga 0:45, licht\./);
  });

  it("rest day: stair step 1 and the rest Note", async () => {
    setActiveLang("nl");
    serve(f.restDay);
    render(<TodayView />);
    await ready();
    expect(screen.getByRole("img", { name: "Advies: Rustdag, stap 1 van 4" })).toBeInTheDocument();
    expect(screen.getByText("Rust telt mee: daar word je sterker van. Geen reeks om vol te houden.")).toBeInTheDocument();
  });

  it("no workouts in 28 days: Presteren says what counts, no band", async () => {
    setActiveLang("nl");
    serve(f.noTraining);
    const { container } = render(<TodayView />);
    await ready();
    expect(words(container)[0]).toBe("Nog geen trainingen");
    expect(container.querySelector(".v3-answer[data-domain=PERFORMING] .v3-band")).toBeNull();
  });

  it("feel vs data: the Note when the feeling is higher; the feeling leads when lower", async () => {
    setActiveLang("nl");
    serve(f.feelHigher);
    const { unmount } = render(<TodayView />);
    await ready();
    expect(screen.getByText("Jij voelt je fris")).toBeInTheDocument();
    unmount();
    serve(f.feelLower);
    render(<TodayView />);
    await ready();
    expect(screen.getByRole("heading", { level: 1 })).toHaveTextContent("Je voelt je leeg. Beweeg vandaag licht.");
    expect(screen.getByText("Je cijfers zien er goed uit, maar je gevoel telt mee. Daarom een stap lager.")).toBeInTheDocument();
  });

  it("drops the jargon one-liner after 14 days on this device, keeps it while learning", async () => {
    setActiveLang("nl");
    localStorage.setItem("gc-jargon-first", JSON.stringify({ hrv: "2026-11-01", load: "2026-11-01" }));
    serve(f.morning);
    const { container, unmount } = render(<TodayView />);
    await ready();
    expect(container.querySelector(".v3-answer[data-domain=RECOVERY] .v3-line")?.textContent).not.toMatch(/soepel/);
    unmount();
    serve(f.learning);
    const second = render(<TodayView />);
    await screen.findByRole("heading", { level: 1 });
    expect(second.container.querySelector(".v3-answer[data-domain=RECOVERY] .v3-line")?.textContent).toMatch(/soepel/);
  });

  it("before the first sync a connected person gets no 'connect Garmin' note (O5 V2: that is for a missing key), but the fetch control", async () => {
    serve({ ...f.learning, lastSyncedAt: null });
    render(<TodayView />);
    await ready();
    expect(document.querySelector(".v3-notes")).toBeNull();
    expect(screen.getByRole("button", { name: "Not fetched yet. Fetch now" })).toBeInTheDocument();
  });
});

describe("Today: loading, error, unreachable", () => {
  // #223: the bands alone say nothing when the read takes long; the words are drawn once and spoken once.
  it("a long load says in words what it waits for, after a delay and without a second spoken line", () => {
    const { container } = render(<TodayLoading />);
    const line = container.querySelector(".v3-top .v3-loading") as HTMLElement;
    expect(line).toHaveTextContent("Loading today…");
    expect(line).toHaveAttribute("aria-hidden", "true");
    expect(screen.getByRole("status")).toHaveTextContent("Loading today…");
    const css = readFileSync(resolve(__dirname, "../../components/status/status.css"), "utf8");
    expect(css).toMatch(/\.v3-loading \{[^}]*animation: v4-fade 200ms ease-out 1500ms both;/);
  });

  it("an error answer shows the problem and a retry that reads again", async () => {
    const fetch = serve(f.morning, f.homeFor(f.morning), (_m, path) => (path === "/api/status" ? json({}, 500) : undefined));
    render(<TodayView />);
    expect(await screen.findByRole("alert")).toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: "Retry" }));
    expect(fetch.mock.calls.filter((c) => c[0] === "/api/status").length).toBe(2);
  });

  it("an unreachable backend (proxy 502) offers to change the server address", async () => {
    serve(f.morning, f.homeFor(f.morning), (_m, path) => (path === "/api/status" ? json({}, 502) : undefined));
    render(<TodayView />);
    expect(await screen.findByRole("link", { name: /server/i })).toHaveAttribute("href", "/settings");
  });
});
