// Web fix round 1 (ADR 0021 R16-R20, design D49): what the reviews found, one test per behaviour.
import { act, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { CoachChat } from "@/components/chat/CoachChat";
import { WeekView } from "@/components/week/WeekView";
import { WeightRow } from "@/components/week/WeightRow";
import { TodayView } from "@/components/status/TodayView";
import { setActiveLang } from "@/lib/i18n";
import * as f from "../fixtures/status";
import { day, integrations, json, nextWeek, plain, plan, problem, profile, proposal, serve, TODAY, weekResponse, weight, workout, type Routes } from "./fixtures";

const nav = vi.hoisted(() => ({ replace: vi.fn(), search: new URLSearchParams() }));
vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: nav.replace, push: vi.fn() }),
  usePathname: () => "/week",
  useSearchParams: () => nav.search,
}));

beforeEach(() => {
  setActiveLang("nl");
  nav.search = new URLSearchParams();
  vi.useFakeTimers({ toFake: ["Date"], now: new Date(`${TODAY}T10:00:00`) });
});
afterEach(() => {
  vi.useRealTimers();
  vi.unstubAllGlobals();
  nav.replace.mockClear();
  sessionStorage.clear();
  Object.defineProperty(document, "visibilityState", { value: "visible", configurable: true });
});

const base = (current = weekResponse(), next = nextWeek(), extra: Routes = {}): Routes => ({
  "GET /api/week": json(current),
  "GET /api/week?week=2026-W50": json(next),
  "GET /api/integrations": json(integrations()),
  "GET /api/coach/profile": json(profile()),
  "GET /api/weight": json(weight()),
  ...extra,
});
const ready = () => screen.findByRole("heading", { level: 1 });

describe("R18/R20.1: FALLBACK workouts", () => {
  const fallbackWeek = () =>
    weekResponse({
      accepted: plan({ source: "FALLBACK", fallbackReason: "OFF" }),
      proposals: [proposal({ id: 7, workoutId: 82, trigger: "T1", source: "FALLBACK", workout: { date: TODAY, start: "07:00", kind: "STRENGTH", title: "SERVER TITLE", intensity: "NORMAL", minutes: 45 }, change: { intensity: null, kind: null, start: "08:00", minutes: null, rest: false } })],
      acceptedToday: [workout({ id: 82, title: "SERVER TITLE", why: null })],
      days: weekResponse().days.map((d) =>
        d.date === "2026-11-30"
          ? day(d.date, { workouts: [workout({ id: 80, title: "SERVER TITLE", why: null, status: "DONE", activityId: 9 })] })
          : d.date === TODAY
            ? day(d.date, { callLevel: "EASY", workouts: [workout({ id: 82, title: "SERVER TITLE", why: null }), workout({ id: 83, kind: "BASKETBALL", title: "Basketbal", fixed: true, start: "19:30", why: null })] })
            : d,
      ),
    });

  it("shows the kind word instead of a server title, keeps a fixed session's own title, hides the null why", async () => {
    serve(base(fallbackWeek()));
    const { container } = render(<WeekView />);
    await ready();
    expect(container.textContent).not.toContain("SERVER TITLE");
    const names = Array.from(container.querySelectorAll(".wk-workout .wk-title")).map((t) => t.textContent);
    expect(names).toEqual(["Kracht", "Basketbal"]);
    expect(container.querySelector(".wk-why")).toBeNull();
  });

  it("the past row, the proposal's old item and the Gepland row on Vandaag use the same rule", async () => {
    serve(base(fallbackWeek()));
    const { container, unmount } = render(<WeekView />);
    await ready();
    expect(container.querySelector(".wk-pastn")?.textContent).toBe("Kracht");
    expect(plain(container.querySelector(".wk-prop-new")?.textContent)).toBe("08:00 Kracht · Gewoon · 45 min");
    unmount();
    serve({
      "GET /api/status": json(f.morning),
      "GET /api/home": json(f.homeFor(f.morning)),
      "GET /api/week": json(fallbackWeek()),
      "GET /api/week?week=2026-W50": json(nextWeek()),
    });
    const today = render(<TodayView />);
    await screen.findByRole("heading", { level: 1 });
    await waitFor(() => expect(today.container.querySelector(".v5-plan .v3-fit-link")).not.toBeNull());
    // V5-2: the title over the intensity + minutes subline (ADR 0014 S29: a heavier-than-advice session adds a third line, the sign; not part of this rule)
    const link = today.container.querySelector(".v5-plan .v3-fit-link") as HTMLElement;
    expect(plain(link.querySelector(".v5-plan-title")?.textContent)).toBe("07:00 Kracht");
    expect(plain(link.querySelector(".v5-plan-sub")?.textContent)).toBe("Gewoon · 45 min");
  });
});

describe("D49: rows that cannot say anything", () => {
  it("no plan and no calendar: no day list at all, no 'Rust' claim", async () => {
    serve(base(weekResponse({ view: "NONE", accepted: null, days: weekResponse().days.map((d) => day(d.date)) }), nextWeek(), { "GET /api/integrations": json(integrations({ calendar: { feeds: [] } })) }));
    const { container } = render(<WeekView />);
    await ready();
    await screen.findByText(/Koppel je agenda/);
    expect(container.querySelector(".wk-days")).toBeNull();
    expect(container.querySelector(".wk-past")).toBeNull();
    expect(screen.queryByText("Rust")).toBeNull();
  });

  it("no plan but a calendar: the past row says the energy word, never 'Rust'", async () => {
    serve(base(weekResponse({ view: "NONE", accepted: null, days: weekResponse().days.map((d) => day(d.date, { checkinEnergy: d.date === "2026-11-30" ? 3 : null, callLevel: d.date === TODAY ? "EASY" : null })) })));
    const { container } = render(<WeekView />);
    await ready();
    expect(container.querySelector(".wk-pastn")?.textContent).toBe("energie oké");
    expect(screen.queryByText("Rust")).toBeNull();
  });

  it("a phone day with a calendar but no busy time and no workout draws no strip and says 'Geen afspraken'", async () => {
    serve(base());
    const { container } = render(<WeekView />);
    await ready();
    const friday = container.querySelector("[data-date='2026-12-04']") as HTMLElement;
    expect(friday.querySelector(".wk-strip")).toBeNull();
    expect(friday.querySelector(".wk-annot")?.textContent).toBe("Geen afspraken");
    // a day with a busy block keeps its strip
    expect((container.querySelector("[data-date='2026-12-01']") as HTMLElement).querySelector(".wk-strip")).not.toBeNull();
  });

  it("the day group label says 'Advies:' before the call word", async () => {
    serve(base());
    const { container } = render(<WeekView />);
    await ready();
    expect(container.querySelector("[data-date='2026-12-01'] [role=group]")?.getAttribute("aria-label")).toContain("vandaag. Advies: Rustige dag.");
  });
});

describe("D49: weight row", () => {
  it("draws weigh-in dots only where neighbours are at least 6 px apart (90 days never make a rope)", async () => {
    const points = Array.from({ length: 90 }, (_, n) => ({ date: new Date(Date.UTC(2026, 8, 1 + n)).toISOString().slice(0, 10), kg: 85 - n * 0.03, avg7Kg: 85 - n * 0.03 }));
    serve({ "GET /api/weight": json(weight({ points })) });
    const { container } = render(<WeightRow />);
    await waitFor(() => expect(container.querySelector(".wk-mini")).not.toBeNull());
    const dots = container.querySelectorAll(".wk-dot");
    expect(dots.length).toBeGreaterThan(5);
    expect(dots.length).toBeLessThanOrEqual(20);
    const xs = Array.from(dots).map((d) => Number(d.getAttribute("cx")));
    for (let n = 1; n < xs.length; n++) expect(xs[n] - xs[n - 1]).toBeGreaterThanOrEqual(6);
  });

  it("the 'Gewicht' heading is visible to assistive tech and the sentence's numbers are bold", async () => {
    serve({ "GET /api/weight": json(weight()) });
    const { container } = render(<WeightRow />);
    expect(await screen.findByRole("heading", { level: 2, name: "Gewicht" })).toBeInTheDocument();
    expect(Array.from(container.querySelectorAll(".wk-weight-sent b")).map((b) => b.textContent)).toEqual(["0,4", "4,2", "80,0"]);
  });

  it("wide (the row is 480 px or more) the mini moves under the sentence", async () => {
    vi.stubGlobal(
      "ResizeObserver",
      class {
        constructor(private cb: (e: { contentRect: { width: number } }[]) => void) {}
        observe() {
          this.cb([{ contentRect: { width: 600 } }]);
        }
        disconnect() {}
      },
    );
    serve({ "GET /api/weight": json(weight()) });
    const { container } = render(<WeightRow />);
    await waitFor(() => expect(container.querySelector(".wk-mini-wide")).not.toBeNull());
    expect(container.querySelector(".wk-weight-top .wk-mini")).toBeNull();
  });
});

describe("R20.2: a turn that timed out may have been stored", () => {
  const history = (messages: object[]) => json({ messages, hasMore: false });
  const msg = (id: number, role: string, text: string, createdAt: string, kind = "TEXT") => ({ id, role, text, createdAt, proposalIds: [], kind });
  const chat = (extra: Routes = {}) => ({
    "GET /api/coach/messages?limit=30": history([]),
    "GET /api/coach/profile": json(profile()),
    "GET /api/week": json(weekResponse()),
    ...extra,
  });

  it("without a status the client looks first: a stored turn replaces the temporary message and no retry is offered", async () => {
    let gets = 0;
    const fetch = serve(
      chat({
        "GET /api/coach/messages?limit=30": () => {
          gets++;
          const now = new Date().toISOString();
          return gets === 1 ? history([]) : history([msg(11, "USER", "Hoi coach", now), msg(12, "COACH", "Hallo, stored.", now)]);
        },
        "POST /api/coach/messages": new Error("timeout"),
      }),
    );
    render(<CoachChat />);
    await userEvent.type(await screen.findByRole("textbox", { name: "Bericht aan je coach" }), "Hoi coach");
    await userEvent.click(screen.getByRole("button", { name: "Stuur" }));
    expect(await screen.findByText("Hallo, stored.")).toBeInTheDocument();
    expect(screen.getAllByText("Hoi coach")).toHaveLength(1);
    expect(screen.queryByRole("button", { name: "Opnieuw" })).toBeNull();
    expect(fetch.calls().filter((c) => c === "POST /api/coach/messages")).toHaveLength(1);
  });

  it("when the turn was not stored the retry is offered and resends the text", async () => {
    const fetch = serve(chat({ "POST /api/coach/messages": new Error("timeout") }));
    render(<CoachChat />);
    await userEvent.type(await screen.findByRole("textbox", { name: "Bericht aan je coach" }), "Hoi coach");
    await userEvent.click(screen.getByRole("button", { name: "Stuur" }));
    expect(await screen.findByRole("alert")).toHaveTextContent("De coach gaf geen antwoord.");
    expect(screen.getByRole("button", { name: "Opnieuw" })).toBeInTheDocument();
    expect(fetch.calls().filter((c) => c === "GET /api/coach/messages?limit=30").length).toBe(2); // the look
  });

  it("a status error (502) does not look: R8 says nothing was stored", async () => {
    const fetch = serve(chat({ "POST /api/coach/messages": problem(502, "COACH_FAILED") }));
    render(<CoachChat />);
    await userEvent.type(await screen.findByRole("textbox", { name: "Bericht aan je coach" }), "Hoi");
    await userEvent.click(screen.getByRole("button", { name: "Stuur" }));
    await screen.findByRole("alert");
    expect(fetch.calls().filter((c) => c === "GET /api/coach/messages?limit=30").length).toBe(1);
  });
});

describe("R20.3: kind on stored messages", () => {
  it("a stored TOOL_LIMIT reply comes back from GET and renders the words, not the server text", async () => {
    serve({
      "GET /api/coach/messages?limit=30": json({ messages: [{ id: 3, role: "COACH", text: "SERVER APOLOGY", createdAt: `${TODAY}T08:00:00`, proposalIds: [], kind: "TOOL_LIMIT" }], hasMore: false }),
      "GET /api/coach/profile": json(profile()),
      "GET /api/week": json(weekResponse()),
    });
    const { container } = render(<CoachChat />);
    expect(await screen.findByText("Dat werd te veel tegelijk. Vraag je het in stukjes?")).toBeInTheDocument();
    expect(container.textContent).not.toContain("SERVER APOLOGY");
  });
});

describe("D49/review: the chat on screen", () => {
  const withCard = (extra: Routes = {}) => {
    const week = weekResponse({ proposals: [proposal({ id: 7 })] });
    return {
      "GET /api/coach/messages?limit=30": json({ messages: [{ id: 2, role: "COACH", text: "Zal ik dat voorstellen?", createdAt: `${TODAY}T08:00:00`, proposalIds: [7], kind: "TEXT" }], hasMore: false }),
      "GET /api/coach/profile": json(profile()),
      "GET /api/week": json(week),
      ...extra,
    } as Routes;
  };

  it("docked, when the Week column shows the proposal's workout the chat points at it instead of a second card", async () => {
    serve(withCard());
    const planWeek = weekResponse({ proposals: [proposal({ id: 7 })] });
    const { container } = render(<CoachChat embedded planWeek={planWeek} />);
    expect(await screen.findByText("Dit voorstel staat hiernaast in je plan.")).toBeInTheDocument();
    expect(container.querySelector(".wk-prop")).toBeNull();
  });

  it("docked, a proposal the Week column does not show keeps its card", async () => {
    serve(withCard());
    const planWeek = weekResponse({ view: "NONE", accepted: null, proposals: [proposal({ id: 7 })] });
    const { container } = render(<CoachChat embedded planWeek={planWeek} />);
    await waitFor(() => expect(container.querySelector(".wk-prop")).not.toBeNull());
  });

  it("a proposal the Week column closed disappears from the docked chat (the page's week is the truth)", async () => {
    serve(withCard());
    const open = weekResponse({ view: "NONE", accepted: null, proposals: [proposal({ id: 7 })] });
    const { container, rerender } = render(<CoachChat embedded planWeek={open} />);
    await waitFor(() => expect(container.querySelector(".wk-prop")).not.toBeNull());
    rerender(<CoachChat embedded planWeek={{ ...open, proposals: [] }} />);
    expect(container.querySelector(".wk-prop")).toBeNull();
  });

  it("the chat's own proposal day word agrees with the week's today ('Vandaag', not a short date)", async () => {
    serve(withCard());
    const { container } = render(<CoachChat />);
    await waitFor(() => expect(container.querySelector(".wk-prop-new")).not.toBeNull());
    expect(container.querySelector(".wk-prop-new")?.textContent).toMatch(/^Vandaag 19:30/);
  });

  it("the failed line sits outside your panel", async () => {
    serve({ "GET /api/coach/messages?limit=30": json({ messages: [], hasMore: false }), "GET /api/coach/profile": json(profile()), "GET /api/week": json(weekResponse()), "POST /api/coach/messages": problem(502, "COACH_FAILED") });
    const { container } = render(<CoachChat />);
    await userEvent.type(await screen.findByRole("textbox", { name: "Bericht aan je coach" }), "Hoi");
    await userEvent.click(screen.getByRole("button", { name: "Stuur" }));
    const fail = await screen.findByRole("alert");
    expect(fail.closest(".ch-bubble")).toBeNull();
    expect(container.querySelector(".ch-me .ch-bubble")?.contains(fail)).toBe(false);
  });

  it("your messages carry 'Jij:' for screen readers only, and no day heading is ever empty", async () => {
    const tomorrow = new Date(new Date(`${TODAY}T10:00:00`).getTime() + 86400000).toISOString();
    serve({ "GET /api/coach/messages?limit=30": json({ messages: [{ id: 1, role: "USER", text: "Hoi", createdAt: tomorrow, proposalIds: [], kind: "TEXT" }], hasMore: false }), "GET /api/coach/profile": json(profile()), "GET /api/week": json(weekResponse()) });
    const { container } = render(<CoachChat />);
    await screen.findByRole("log");
    expect(container.querySelector("[data-role=USER] .ui-sr")?.textContent).toBe("Jij:");
    for (const h of Array.from(container.querySelectorAll("h2.ch-day"))) expect((h.textContent ?? "").trim()).not.toBe("");
  });

  it("focus stays in the field after a send", async () => {
    serve({ "GET /api/coach/messages?limit=30": json({ messages: [], hasMore: false }), "GET /api/coach/profile": json(profile()), "GET /api/week": json(weekResponse()), "POST /api/coach/messages": json({ reply: { id: 9, role: "COACH", text: "Ja.", createdAt: `${TODAY}T10:00:00`, proposalIds: [], kind: "TEXT" }, proposals: [] }) });
    render(<CoachChat />);
    const field = await screen.findByRole("textbox", { name: "Bericht aan je coach" });
    await userEvent.type(field, "Hoi");
    await userEvent.click(screen.getByRole("button", { name: "Stuur" }));
    await screen.findByText("Ja.");
    expect(field).toHaveFocus();
  });

  it("'Eerdere berichten' moves focus to the first newly loaded message", async () => {
    serve({
      "GET /api/coach/messages?limit=30": json({ messages: [{ id: 5, role: "COACH", text: "Nieuw", createdAt: `${TODAY}T09:00:00`, proposalIds: [], kind: "TEXT" }], hasMore: true }),
      "GET /api/coach/messages?before=5&limit=30": json({ messages: [{ id: 3, role: "COACH", text: "Oud", createdAt: `${TODAY}T08:00:00`, proposalIds: [], kind: "TEXT" }], hasMore: false }),
      "GET /api/coach/profile": json(profile()),
      "GET /api/week": json(weekResponse()),
    });
    render(<CoachChat />);
    await userEvent.click(await screen.findByRole("button", { name: "Eerdere berichten" }));
    await waitFor(() => expect(document.getElementById("ch-msg-3")).toHaveFocus());
  });
});

describe("review: polling", () => {
  const generating = () => weekResponse({ view: "DRAFT", accepted: null, draft: plan({ status: "GENERATING" }), days: weekResponse().days.map((d) => day(d.date)) });
  const done = () => weekResponse({ view: "DRAFT", accepted: null, draft: plan({ status: "DRAFT" }) });

  it("stops polling once the draft is ready, while still mounted", async () => {
    vi.useRealTimers();
    vi.useFakeTimers({ now: new Date(`${TODAY}T10:00:00`), shouldAdvanceTime: true });
    let reads = 0;
    const fetch = serve(base(generating(), nextWeek(), { "GET /api/week": () => json(++reads >= 2 ? done() : generating()) }));
    render(<WeekView />);
    await ready();
    await act(async () => {
      await vi.advanceTimersByTimeAsync(3000);
    });
    await waitFor(() => expect(screen.getByRole("button", { name: "Neem dit plan" })).toBeInTheDocument());
    const count = fetch.calls().filter((c) => c === "GET /api/week").length;
    await act(async () => {
      await vi.advanceTimersByTimeAsync(12000);
    });
    expect(fetch.calls().filter((c) => c === "GET /api/week").length).toBe(count);
  });

  it("skips ticks while the tab is hidden and catches up when it is visible again", async () => {
    vi.useRealTimers();
    vi.useFakeTimers({ now: new Date(`${TODAY}T10:00:00`), shouldAdvanceTime: true });
    const fetch = serve(base(generating()));
    render(<WeekView />);
    await ready();
    Object.defineProperty(document, "visibilityState", { value: "hidden", configurable: true });
    const count = fetch.calls().filter((c) => c === "GET /api/week").length;
    await act(async () => {
      await vi.advanceTimersByTimeAsync(9000);
    });
    expect(fetch.calls().filter((c) => c === "GET /api/week").length).toBe(count);
    Object.defineProperty(document, "visibilityState", { value: "visible", configurable: true });
    await act(async () => {
      document.dispatchEvent(new Event("visibilitychange"));
    });
    await waitFor(() => expect(fetch.calls().filter((c) => c === "GET /api/week").length).toBeGreaterThan(count));
  });
});
