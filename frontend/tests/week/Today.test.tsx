import { act, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { TodayView } from "@/components/status/TodayView";
import { DomainView } from "@/components/status/DomainView";
import { VerloopView } from "@/components/status/VerloopView";
import { setActiveLang } from "@/lib/i18n";
import { openToday } from "../ui/openToday";
import * as f from "../fixtures/status";
import { plain, json, nextWeek, plan, proposal, serve, weekResponse, weight, workout, NO_WEIGHT, type Routes } from "./fixtures";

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

const today = (extra: Routes = {}): Routes => ({
  "GET /api/status": json(f.morning),
  "GET /api/home": json(f.homeFor(f.morning)),
  "GET /api/week": json(weekResponse()),
  "GET /api/week?week=2026-W50": json(nextWeek()),
  ...extra,
});
const ready = () => screen.findByRole("heading", { level: 1 });
// the plan card holds the row; its term "Gepland" is the h2 of the section around it
const planned = (c: HTMLElement) => (c.querySelector(".v5-plan-sec h2")?.textContent === "Gepland" ? (c.querySelector(".v5-plan") as HTMLElement) : undefined);
const near = (over = {}) => proposal({ workout: { date: f.DATE, start: "19:30", kind: "BASKETBALL", title: "Basketbal", intensity: "HARD", minutes: 90 }, ...over });

describe("Vandaag: the Gepland row (D40)", () => {
  it("lists today's accepted workout as '{start} {name}' over '{intensity} · {minutes}' and navigates to Week", async () => {
    serve(today({ "GET /api/week": json(weekResponse({ acceptedToday: [workout({ id: 82, kind: "BASKETBALL", title: "Basketbal", intensity: "HARD", start: "19:30" })] })) }));
    const { container } = render(<TodayView />);
    await ready();
    await waitFor(() => expect(planned(container)).toBeDefined());
    const row = planned(container) as HTMLElement;
    // ADR 0014 S29: the morning fixture's call is EASY, so a hard session says it is heavier than the advice (the last words of the row)
    expect(plain(row.textContent)).toBe("19:30 Basketbal Zwaar · 45 min Zwaarder dan je advies");
    expect(within(row).getByRole("link")).toHaveAttribute("href", "/week");
    // V5-2 order without a goal: the plan, then the tiles (Eten), then (below Even checken) the why card's Past / Liever niet
    expect(Array.from(container.querySelectorAll("dt, .v5-plan-sec h2")).map((d) => d.textContent)).toEqual(["Gepland", "Eten", "Past", "Liever niet"]);
  });

  it("two workouts are one row each ('{start} {title}' over the intensity line, with the inline status), each its own link", async () => {
    serve(today({ "GET /api/week": json(weekResponse({ acceptedToday: [workout({ id: 1, start: "07:00", kind: "STRENGTH", status: "DONE" }), workout({ id: 2, start: "19:30", kind: "BASKETBALL" })] })) }));
    const { container } = render(<TodayView />);
    await ready();
    await waitFor(() => expect(planned(container)).toBeDefined());
    const rows = within(planned(container) as HTMLElement).getAllByRole("link");
    // NORMAL sessions beside an EASY call: the one still to do is heavier than the advice, the done one carries no sign
    expect(rows.map((r) => plain(r.textContent))).toEqual(["07:00 Kracht bovenlichaam Gewoon · 45 min · ✓ gedaan", "19:30 Kracht bovenlichaam Gewoon · 45 min Zwaarder dan je advies"]);
  });

  it("an accepted plan without a workout today says 'Geen training'", async () => {
    serve(today());
    const { container } = render(<TodayView />);
    await ready();
    await waitFor(() => expect(planned(container)).toBeDefined());
    expect(planned(container)?.textContent).toBe("Geen training");
  });

  it("without an accepted plan (a draft only, or nothing) the row is absent: no nag on the morning page", async () => {
    serve(today({ "GET /api/week": json(weekResponse({ view: "DRAFT", accepted: null, draft: plan({ status: "DRAFT" }) })) }));
    const { container } = render(<TodayView />);
    await ready();
    await screen.findByText(/Je weekvoorstel staat klaar/);
    expect(planned(container)).toBeUndefined();
  });

  it("a failing week read is silent: the page is unchanged", async () => {
    serve(today({ "GET /api/week": new Error("down") }));
    const { container } = render(<TodayView />);
    await ready();
    expect(planned(container)).toBeUndefined();
    expect(screen.queryByRole("alert")).toBeNull();
  });
});

describe("Vandaag: the verdict act for a NORMAL call (ADR 0025 A19)", () => {
  const normal = { ...f.morning, verdict: { ...f.morning.verdict, call: { ...f.morning.verdict.call, level: "NORMAL" as const } } };
  const act = (c: HTMLElement) => c.querySelector(".v3-act")?.textContent;
  const withWeek = (acceptedToday: ReturnType<typeof workout>[]) =>
    serve(today({ "GET /api/status": json(normal), "GET /api/home": json(f.homeFor(normal)), "GET /api/week": json(weekResponse({ acceptedToday })) }));

  it("says 'Train zoals gepland.' when a session is planned today", async () => {
    withWeek([workout({ id: 82, start: "19:30" })]);
    const { container } = render(<TodayView />);
    await ready();
    await waitFor(() => expect(planned(container)).toBeDefined());
    expect(act(container)).toBe("Train zoals gepland.");
  });

  it("says 'Je kunt gewoon trainen.' when nothing is planned today", async () => {
    withWeek([]);
    const { container } = render(<TodayView />);
    await ready();
    await waitFor(() => expect(planned(container)).toBeDefined());
    expect(act(container)).toBe("Je kunt gewoon trainen.");
  });

  it("says 'Je kunt gewoon trainen.' when today's only session is skipped", async () => {
    withWeek([workout({ id: 82, status: "SKIPPED" })]);
    const { container } = render(<TodayView />);
    await ready();
    await waitFor(() => expect(planned(container)).toBeDefined());
    expect(act(container)).toBe("Je kunt gewoon trainen.");
  });

  it("leaves other levels unchanged without a plan", async () => {
    serve(today());
    const { container } = render(<TodayView />);
    await ready();
    await waitFor(() => expect(planned(container)).toBeDefined());
    expect(act(container)).toBe("Beweeg vandaag licht.");
  });
});

describe("Vandaag: proposals and the draft door", () => {
  it("proposal cards sit AFTER the check-in panel, with the day word; max two, then 'Nog 1 voorstel in je week'", async () => {
    serve(today({ "GET /api/week": json(weekResponse({ proposals: [near({ id: 1 }), near({ id: 2, trigger: "T1" }), near({ id: 3, trigger: "T2" })] })) }));
    const { container } = render(<TodayView />);
    await ready();
    const cards = await waitFor(() => {
      const c = container.querySelectorAll(".wk-prop");
      expect(c.length).toBe(2);
      return c;
    });
    const panel = screen.getByRole("heading", { name: "Hoe voel je je?" });
    expect(panel.compareDocumentPosition(cards[0]) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(within(cards[0] as HTMLElement).getByText("Vandaag 19:30 Basketbal · Rustig · 30 min")).toBeInTheDocument();
    expect(screen.getByRole("link", { name: /Nog 1 voorstel in je week/ })).toHaveAttribute("href", "/week");
  });

  it("accepting a proposal on Vandaag replaces the card by the result line", async () => {
    serve(today({ "GET /api/week": json(weekResponse({ proposals: [near()] })), "POST /api/coach/proposals/7/accept": json(weekResponse()) }));
    render(<TodayView />);
    await ready();
    await userEvent.click(await screen.findByRole("button", { name: /^Pas het plan aan/ }));
    expect(await screen.findByText("Je plan is aangepast.")).toBeInTheDocument();
  });

  it("while a DRAFT waits next week, the door list has 'Je weekvoorstel staat klaar · 7 – 13 dec' right after 'Vraag je coach' (BL-265: that one is first)", async () => {
    serve(today({ "GET /api/week?week=2026-W50": json(nextWeek({ view: "DRAFT", draft: plan({ id: 20, status: "DRAFT" }) })) }));
    render(<TodayView />);
    await ready();
    const door = await screen.findByRole("link", { name: /Je weekvoorstel staat klaar/ });
    expect(plain(door.textContent)).toBe("Je weekvoorstel staat klaar · 7 – 13 dec");
    expect(door).toHaveAttribute("href", "/week?week=2026-W50");
    const doors = within(door.closest("nav") as HTMLElement).getAllByRole("link");
    expect(doors[0]).toHaveTextContent("Vraag je coach");
    expect(doors[1]).toBe(door);
  });

  it("no draft, no door", async () => {
    serve(today());
    render(<TodayView />);
    await ready();
    await waitFor(() => expect(screen.getByRole("link", { name: /Wat werkt/ })).toBeInTheDocument());
    expect(screen.queryByText(/Je weekvoorstel staat klaar/)).toBeNull();
  });

  it("after a check-in save the week is re-read at +3 s and +15 s, then it stops", async () => {
    // a fixed hour: the test runs on for 2 minutes, and a new day rightly reads the week once more (the night run crossed midnight)
    vi.useFakeTimers({ shouldAdvanceTime: true, now: new Date("2026-12-07T12:00:00") });
    const fetch = serve(today({ "PUT /api/checkin/today": json({ date: f.DATE, energy: 3, updatedAt: f.morning.now }) }));
    render(<TodayView />);
    await ready();
    const weekReads = () => fetch.calls().filter((c) => c === "GET /api/week").length;
    await waitFor(() => expect(weekReads()).toBe(1));
    const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
    await user.click(screen.getByRole("radio", { name: "Oké" }));
    await act(async () => {
      await vi.advanceTimersByTimeAsync(1300); // the check-in's own re-read
    });
    expect(weekReads()).toBe(1);
    await act(async () => {
      await vi.advanceTimersByTimeAsync(3000);
    });
    await waitFor(() => expect(weekReads()).toBe(2));
    await act(async () => {
      await vi.advanceTimersByTimeAsync(15000);
    });
    await waitFor(() => expect(weekReads()).toBe(3));
    await act(async () => {
      await vi.advanceTimersByTimeAsync(120_000);
    });
    expect(weekReads()).toBe(3);
  });
});

describe("Presteren, Verloop and the weight row (D46)", () => {
  it("Presteren has the weight card before the doors: number, trend and goal sentence, foot with the 90-day window", async () => {
    serve({ "GET /api/status": json(f.morning), "GET /api/weight": json(weight()) });
    const { container } = render(<DomainView domain="PERFORMING" />);
    await waitFor(() => expect(plain(document.querySelector(".wk-weight-sent")?.textContent)).toBe("Je gewicht daalt: 0,4 kg per week. Nog 4,2 kg tot 80,0 kg."));
    const card = container.querySelector(".wk-weight-card") as HTMLElement;
    expect(card.querySelector(".wk-weight-num")?.textContent).toBe("84,2 kg");
    expect(plain(card.querySelector(".wk-weight-foot")?.textContent)).toBe("gewogen 28 nov · laatste 90 dagen");
    expect(card.querySelector(".wk-mini svg")).not.toBeNull();
    const cards = container.querySelector(".v4-cards") as HTMLElement;
    expect(cards.lastElementChild?.matches("nav.v4-doors")).toBe(true);
    expect(card.nextElementSibling?.matches("nav.v4-doors")).toBe(true);
  });

  it("no weigh-ins: only 'Nog geen weegmomenten in Garmin Connect.'; the other domain pages have no weight row", async () => {
    serve({ "GET /api/status": json(f.morning), "GET /api/weight": json(NO_WEIGHT) });
    const { container, unmount } = render(<DomainView domain="PERFORMING" />);
    expect(await screen.findByText("Nog geen weegmomenten in Garmin Connect.")).toBeInTheDocument();
    expect(container.querySelector(".wk-mini")).toBeNull();
    unmount();
    serve({ "GET /api/status": json(f.morning), "GET /api/weight": json(weight()) });
    const r = render(<DomainView domain="RECOVERY" />);
    await r.findAllByRole("heading", { level: 1 });
    expect(r.container.querySelector(".wk-weight")).toBeNull();
  });

  it("Verloop ends with the Wat werkt door", async () => {
    serve({ "GET /api/status": json(f.morning) });
    render(<VerloopView />);
    const door = await screen.findByRole("link", { name: /Wat werkt/ });
    expect(door.getAttribute("href")).toMatch(/^\/insights/);
  });
});
