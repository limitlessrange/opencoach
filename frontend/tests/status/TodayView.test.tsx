import { act, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { openToday } from "../ui/openToday";
import { TodayView } from "@/components/status/TodayView";
import type { Home, Status } from "@/lib/api";
import { setActiveLang } from "@/lib/i18n";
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

/** ADR 0024 4.3: the open check-in is compact until "Zelf invullen" expands it in place. */
const expand = () => fireEvent.click(screen.getByRole("button", { name: /Zelf invullen|Fill it in yourself/ }));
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
    expect(container.querySelector(".v3-top")).toHaveTextContent(/^Zondag 22 november · /);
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

  it("B17: with no spot 'Er doet iets pijn' is the only row, a list row to the body editor; the old 'Tik het aan in Lichaam' hint is gone", async () => {
    setActiveLang("nl");
    const none: Status = { ...f.morning, recovery: { ...f.morning.recovery, spots: [] } };
    serve(none);
    const { container } = render(<TodayView />);
    await ready();
    const rows = within(container.querySelector(".v4-spots-out .v3-heal") as HTMLElement).getAllByRole("link");
    expect(rows.map((l) => l.getAttribute("href"))).toEqual(["/body?from=today"]);
    expect(rows[0].querySelector("b")?.textContent).toBe("Er doet iets pijn");
    expect(container.textContent).not.toMatch(/Ergens pijn of stijf/);
    expand();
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
    // D81 B17: "Er doet iets pijn" is always the LAST row
    expect(spots.map((l) => l.getAttribute("href"))).toEqual(["/body/gastrocnemius-right", "/body/knee-left", "/body?from=today"]);
    expect(spots[2]).toHaveTextContent(/^Er doet iets pijnOok als iets stijf is of spierpijn heeft\. Kies waar, dan vragen we elke dag hoe het gaat\.$/);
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

  it("is compact while open: title, count, 'Vertel het de coach' (the one ink action) and 'Zelf invullen'; no answer controls", async () => {
    setActiveLang("nl");
    serve(f.morning);
    const { container } = render(<TodayView />);
    await ready();
    const panel = screen.getByRole("region", { name: "Even checken" });
    expect(within(panel).getByText("3 vragen · telt mee in je advies")).toBeInTheDocument();
    expect(within(panel).getByRole("button", { name: "Vertel het de coach" })).toBeInTheDocument();
    expect(within(panel).getByRole("button", { name: "Zelf invullen" })).toBeInTheDocument();
    expect(within(panel).queryAllByRole("radio")).toHaveLength(0);
    expect(container.querySelectorAll(".ui-btn")).toHaveLength(1);
  });

  it("'Vertel het de coach' goes to the coach with the check-in intent", async () => {
    setActiveLang("nl");
    push.mockClear();
    serve(f.morning);
    render(<TodayView />);
    await ready();
    fireEvent.click(screen.getByRole("button", { name: "Vertel het de coach" }));
    expect(push).toHaveBeenCalledWith("/coach?intent=checkin");
  });

  it("re-reads status and home on the refresh tokens checkin, today and body, and the check-in starts over on the new data", async () => {
    setActiveLang("nl");
    for (const token of ["checkin", "today", "body"]) {
      const fetch = serve(f.morning);
      const { unmount } = render(<TodayView />);
      await ready();
      const reads = () => fetch.mock.calls.filter((c) => c[0] === "/api/status").length;
      const before = reads();
      expand();
      expect(screen.queryAllByRole("radio").length).toBeGreaterThan(0);
      act(() => announceRefresh([token]));
      await waitFor(() => expect(reads()).toBe(before + 1));
      // frozen questions were dropped: compact again
      expect(await screen.findByRole("button", { name: "Zelf invullen" })).toBeInTheDocument();
      unmount();
    }
  });

  it("'Zelf invullen' expands the check-in in place: one radio track per question, no Antwoorden / Later / Opslaan", async () => {
    setActiveLang("nl");
    serve(f.morning);
    const { container } = render(<TodayView />);
    await ready();
    expand();
    const panel = screen.getByRole("region", { name: "Even checken" });
    expect(within(panel).queryByRole("button", { name: "Vertel het de coach" })).toBeNull();
    expect(within(panel).getByText("3 vragen · telt mee in je advies")).toBeInTheDocument();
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
    expand();
    const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
    await user.click(screen.getByRole("radio", { name: "Oké" }));
    await waitFor(() => expect(putsOf(fetch)).toEqual([["/api/checkin/today", { energy: 3 }]]));
    expect(screen.getByRole("radio", { name: "Oké" })).toHaveAttribute("aria-checked", "true");
    expect(await screen.findByText("Opgeslagen · telt mee in je advies")).toBeInTheDocument();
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
    expand();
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

  it("a failed save reverts the segment and offers 'Try again' under that track", async () => {
    const fetch = serveCheckin(true);
    render(<TodayView />);
    await ready();
    expand();
    await userEvent.click(screen.getByRole("radio", { name: "OK" }));
    expect(await screen.findByText(/Not saved/)).toBeInTheDocument();
    expect(screen.getByRole("radio", { name: "OK" })).toHaveAttribute("aria-checked", "false");
    await userEvent.click(screen.getByRole("button", { name: "Try again" }));
    await waitFor(() => expect(fetch.mock.calls.filter((c) => c[1]?.method === "PUT")).toHaveLength(2));
    expect(fetch.mock.calls.filter((c) => c[1]?.method === "PUT")).toHaveLength(2);
    expect(JSON.parse(String(fetch.mock.calls.filter((c) => c[1]?.method === "PUT")[1][1]?.body))).toEqual({ energy: 3 });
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
    expand();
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

  it("with three spots: 2 rows + 'en 1 andere' under Herstel; '+1 plek' in the panel opens the third", async () => {
    setActiveLang("nl");
    serve(f.threeSpots);
    const { container } = render(<TodayView />);
    await ready();
    expand();
    expect(container.querySelectorAll(".v3-heal .v3-spot")).toHaveLength(2);
    expect(screen.getByRole("link", { name: /^en 1 andere: rechter voorste schouder/ })).toHaveAttribute("href", "/body/front-deltoid-right");
    expect(screen.getByText("4 vragen · telt mee in je advies")).toBeInTheDocument();
    expect(screen.getAllByRole("radio", { name: "Weg" })).toHaveLength(2);
    await userEvent.click(screen.getByRole("button", { name: "+1 plek" }));
    expect(screen.getAllByRole("radio", { name: "Weg" })).toHaveLength(3);
  });

  it("without /api/home the answers still show; the panel asks only for energy", async () => {
    setActiveLang("nl");
    serve(f.morning, new TypeError("down"));
    render(<TodayView />);
    await ready();
    expect(screen.getByText("1 vraag · telt mee in je advies")).toBeInTheDocument();
    expand();
    expect(screen.getAllByRole("radiogroup")).toHaveLength(1);
  });
});

describe("Today: states (§10), same positions, only the words change", () => {
  it("night not in: outline stair 'Advies volgt', 'Gereedheid volgt', the arrival time, Nu ophalen, the check-in open with 'voorlopig advies'", async () => {
    setActiveLang("nl");
    const fetch = serve(f.nightPending, f.homeFor(f.nightPending), (method, path) => (method === "POST" && path === "/api/sync" ? new Response(null, { status: 202 }) : undefined));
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
    expect(screen.getByText(/vragen? · geeft een voorlopig advies$/)).toBeInTheDocument();
    expect(Array.from(container.querySelectorAll(".v3-btn, .ui-btn")).map((b) => b.textContent)).toEqual(["Nu ophalen"]);
    expect(screen.getByRole("button", { name: "Vertel het de coach" })).toHaveClass("ui-btn2");
    expect(container.querySelector(".v5-why-fits")).toHaveTextContent(/^Al bekend/);
    expect(container.querySelector(".v3-top")).toHaveTextContent(/Laatste sync gisteren/);

    vi.useFakeTimers({ shouldAdvanceTime: true });
    fireEvent.click(screen.getByRole("button", { name: "Nu ophalen" }));
    await waitFor(() => expect(fetch.mock.calls.some((c) => c[0] === "/api/sync" && c[1]?.method === "POST")).toBe(true));
    expect(await screen.findByRole("status")).toHaveTextContent("Bezig met ophalen.");
    await act(async () => {
      await vi.advanceTimersByTimeAsync(4100);
    });
    expect(fetch.mock.calls.filter((c) => c[0] === "/api/status").length).toBeGreaterThanOrEqual(2);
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
