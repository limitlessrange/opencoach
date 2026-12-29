import { act, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { WeekView } from "@/components/week/WeekView";
import { setActiveLang } from "@/lib/i18n";
import { announceRefresh } from "@/lib/refresh";
import { expectGlobalActions } from "../ui/globalActions";
import { byPlain, plain, day, empty, integrations, json, nextWeek, plan, problem, profile, proposal, serve, TODAY, weekResponse, weight, workout, type Routes } from "./fixtures";

const nav = vi.hoisted(() => ({ replace: vi.fn(), search: new URLSearchParams() }));
vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: nav.replace, push: vi.fn() }),
  usePathname: () => "/week",
  useSearchParams: () => nav.search,
}));
// the dock renders the chat; keep it out of these tests (its own tests cover it)
vi.mock("@/components/chat/CoachChat", () => ({ CoachChat: () => <div data-testid="dock-chat" /> }));

beforeEach(() => {
  setActiveLang("nl");
  nav.search = new URLSearchParams();
  vi.useFakeTimers({ toFake: ["Date"], now: new Date(`${TODAY}T10:00:00`) });
});
afterEach(() => {
  vi.useRealTimers();
  vi.unstubAllGlobals();
  nav.replace.mockClear();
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

describe("Week: accepted plan", () => {
  it("has the global actions + and Instellingen in its header, once (ADR 0028 item 7)", async () => {
    serve(base());
    render(<WeekView />);
    await ready();
    expectGlobalActions();
  });

  it("shows the eyebrow, the focus, the days in order and the workout line with intensity as a word", async () => {
    serve(base());
    const { container } = render(<WeekView />);
    expect(container.querySelector("[data-state=loading]")).not.toBeNull();
    expect((await ready()).textContent).toBe("Twee keer kracht, basketbal op dinsdag.");
    expect(screen.getByText(byPlain("Je plan voor 30 nov – 6 dec"))).toBeInTheDocument();
    // phone layout: the past day (Monday) folds into "Eerder deze week", today and later are the day list
    expect(screen.getByRole("heading", { level: 2, name: "Eerder deze week" })).toBeInTheDocument();
    const days = Array.from(container.querySelectorAll(".wk-days > li")).map((li) => li.getAttribute("data-date"));
    expect(days).toEqual(["2026-12-01", "2026-12-02", "2026-12-03", "2026-12-04", "2026-12-05", "2026-12-06"]);
    const line = container.querySelector("[data-workout='82'] .wk-line");
    expect(plain(line?.textContent)).toBe("Zwaar · 90 min · vaste training");
    expect(line?.querySelector("svg")).toHaveAttribute("aria-hidden", "true");
    // no raw enum code anywhere
    expect(container.textContent).not.toMatch(/BASKETBALL|HARD|NORMAL|STRENGTH/);
    expect(screen.getByText("Avondeten")).toBeInTheDocument();
    expect(plain(screen.getByText(/Linzensoep/).textContent)).toBe("Avondeten · Linzensoep · 2 porties");
  });

  it("opens today's workout (why, track) and labels each day for assistive tech: date, call, busy times", async () => {
    serve(base());
    const { container } = render(<WeekView />);
    await ready();
    const row = container.querySelector("[data-workout='82']") as HTMLElement;
    expect(within(row).getByRole("button", { name: /19:30/ })).toHaveAttribute("aria-expanded", "true");
    expect(within(row).getByText("Je vaste training.")).toBeInTheDocument();
    expect(within(row).getByRole("radiogroup", { name: "Hoe ging deze training?" })).toBeInTheDocument();
    const group = container.querySelector("[data-date='2026-12-01'] [role=group]");
    expect(group?.getAttribute("aria-label")).toBe("Dinsdag 1 december, vandaag. Advies: Rustige dag. Bezet 09:00 tot 17:30.");
  });

  it("a tomorrow workout starts collapsed and expands on tap (aria-expanded)", async () => {
    const days = weekResponse().days.map((d) => (d.date === "2026-12-02" ? day(d.date, { workouts: [workout({ id: 90, start: "07:00" })] }) : d));
    serve(base(weekResponse({ days })));
    const { container } = render(<WeekView />);
    await ready();
    const btn = within(container.querySelector("[data-workout='90']") as HTMLElement).getByRole("button", { name: /07:00/ });
    expect(btn).toHaveAttribute("aria-expanded", "false");
    await userEvent.click(btn);
    expect(btn).toHaveAttribute("aria-expanded", "true");
    expect(screen.getByText("Je herstel is goed.")).toBeInTheDocument();
    expect(screen.getByRole("link", { name: /Je gewichten staan in Kracht/ })).toHaveAttribute("href", "/workouts/strength");
  });

  it("an auto-matched DONE item shows 'Bekijk de training' and no status track", async () => {
    serve(base());
    const { container } = render(<WeekView />);
    await ready();
    await userEvent.click(screen.getByRole("button", { name: /Eerder deze week|ma 30|Ma 30/i, hidden: false }));
    const row = container.querySelector("[data-workout='80']") as HTMLElement;
    await userEvent.click(within(row).getByRole("button", { name: /07:00/ }));
    expect(within(row).getByRole("link", { name: /Bekijk de training/ })).toHaveAttribute("href", "/workouts/555");
    expect(within(row).queryByRole("radiogroup")).toBeNull();
  });

  it("adjusted line: first match wins G3 > G2 > G1/G5 > G7, other ids show nothing", async () => {
    const mk = (adjustedBy: string[]) => weekResponse({ days: weekResponse().days.map((d) => (d.date === TODAY ? day(d.date, { workouts: [workout({ id: 82, adjustedBy })] }) : d)) });
    for (const [ids, text] of [
      [["G7", "G3"], "Rustiger gemaakt voor een plek in je lichaam"],
      [["G2", "G1"], "Rustiger gemaakt: pas deze week op jezelf"],
      [["G5"], "Rustiger gemaakt voor je herstel"],
      [["G7"], "Verschoven naar een vrij moment"],
    ] as const) {
      serve(base(mk([...ids])));
      const { unmount } = render(<WeekView />);
      await ready();
      expect(screen.getByText(text)).toBeInTheDocument();
      unmount();
    }
    serve(base(mk(["G9"])));
    render(<WeekView />);
    await ready();
    expect(screen.queryByText(/Rustiger gemaakt|Verschoven/)).toBeNull();
  });

  it("status track: tap saves with PATCH, a failure reverts and says 'Niet opgeslagen'", async () => {
    const routes = base(weekResponse(), nextWeek(), { "PATCH /api/week/workouts/82": json(workout({ id: 82, status: "DONE" })) });
    const fetch = serve(routes);
    render(<WeekView />);
    await ready();
    await userEvent.click(screen.getByRole("radio", { name: "Gedaan" }));
    await waitFor(() => expect(fetch.calls()).toContain("PATCH /api/week/workouts/82"));
    const patch = fetch.mock.calls.find((c) => (c[1] as RequestInit | undefined)?.method === "PATCH");
    expect(JSON.parse(String((patch?.[1] as RequestInit).body))).toEqual({ status: "DONE" });
    expect(screen.getByRole("radio", { name: "Gedaan" })).toHaveAttribute("aria-checked", "true");
    vi.unstubAllGlobals();
    serve({ ...routes, "PATCH /api/week/workouts/82": problem(500, "X") });
    await userEvent.click(screen.getByRole("radio", { name: "Overgeslagen" }));
    expect(await screen.findByRole("alert")).toHaveTextContent("Niet opgeslagen");
    expect(screen.getByRole("radio", { name: "Gedaan" })).toHaveAttribute("aria-checked", "true"); // reverted to the stored state
  });

  it("without a linked calendar: no strips, one line with a Koppelingen link", async () => {
    serve(base(weekResponse(), nextWeek(), { "GET /api/integrations": json(integrations({ calendar: { feeds: [] } })) }));
    const { container } = render(<WeekView />);
    await ready();
    await screen.findByText(/Koppel je agenda/);
    expect(container.querySelector(".wk-strip")).toBeNull();
    expect(screen.getAllByRole("link", { name: /Koppelingen/ })[0]).toHaveAttribute("href", "/settings/koppelingen");
  });

  it("a meal that is not in Mealie says so; kcal null shows no kcal part", async () => {
    const days = weekResponse().days.map((d) => (d.date === TODAY ? day(d.date, { meals: [{ id: 1, slot: "LUNCH", recipeId: "r", recipeName: "Soep", servings: 1, kcalPerServing: 420, mealieStatus: "FAILED" }] }) : d));
    serve(base(weekResponse({ days })));
    const { container } = render(<WeekView />);
    await ready();
    expect(plain(container.querySelector(".wk-meal")?.textContent)).toBe("Lunch · Soep · 1 portie · 420 kcal · niet in Mealie");
  });
});

describe("Week: states", () => {
  it("backend unreachable: the shared unreachable state with a retry that reads again", async () => {
    const fetch = serve({ "GET /api/week": new Error("down") });
    render(<WeekView />);
    expect(await screen.findByRole("alert")).toHaveTextContent(/niet bereikbaar|bereiken/i);
    await userEvent.click(screen.getByRole("button", { name: "Probeer opnieuw" }));
    await waitFor(() => expect(fetch.calls().filter((c) => c === "GET /api/week").length).toBe(2));
  });

  it("a server error: the sentence 'Je week kon niet geladen worden.' with role=alert", async () => {
    serve({ "GET /api/week": problem(500, "BOOM") });
    render(<WeekView />);
    expect(await screen.findByRole("alert")).toHaveTextContent("Je week kon niet geladen worden.");
  });

  it("NONE: eyebrow with week number, lede, coach text, one capsule; days render without plan cells", async () => {
    serve(base(weekResponse({ view: "NONE", accepted: null, days: weekResponse().days.map((d) => day(d.date, { callLevel: d.date === TODAY ? "EASY" : null })) })));
    const { container } = render(<WeekView />);
    expect((await ready()).textContent).toContain("Nog geen plan voor deze week.");
    expect(screen.getByText(byPlain("Week 49 · 30 nov – 6 dec"))).toBeInTheDocument();
    expect(screen.getByText(/De coach plant je trainingen in je vrije tijd/)).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Maak een weekplan" })).toBeInTheDocument();
    expect(container.querySelector(".wk-workout")).toBeNull();
  });

  it("NONE with the coach off says the rules sentence", async () => {
    serve(base(weekResponse({ view: "NONE", accepted: null, days: weekResponse().days.map((d) => day(d.date)), coach: { available: true, enabled: false, providerName: null } })));
    render(<WeekView />);
    expect((await ready()).textContent).toContain("Zonder coach maken we een plan");
  });

  it("'Maak een weekplan' posts the week and the UI language, then reads again", async () => {
    let created = false;
    const fetch = serve(
      base(weekResponse({ view: "NONE", accepted: null }), nextWeek(), {
        "POST /api/week/draft": () => {
          created = true;
          return json({ planId: 1 }, 202);
        },
      }),
    );
    render(<WeekView />);
    await ready();
    await userEvent.click(screen.getByRole("button", { name: "Maak een weekplan" }));
    await waitFor(() => expect(created).toBe(true));
    const post = fetch.mock.calls.find((c) => (c[1] as RequestInit | undefined)?.method === "POST");
    expect(JSON.parse(String((post?.[1] as RequestInit).body))).toEqual({ week: "2026-W49", language: "nl" });
  });

  it("409 DRAFT_EXISTS is not an error: the page re-reads and shows the other draft", async () => {
    const fetch = serve(base(weekResponse({ view: "NONE", accepted: null }), nextWeek(), { "POST /api/week/draft": problem(409, "DRAFT_EXISTS") }));
    render(<WeekView />);
    await ready();
    await userEvent.click(screen.getByRole("button", { name: "Maak een weekplan" }));
    await waitFor(() => expect(fetch.calls().filter((c) => c === "GET /api/week").length).toBe(2));
    expect(screen.queryByRole("alert")).toBeNull();
  });

  it("FAILED: 'Het weekplan lukte niet.' and one 'Probeer opnieuw' that posts a new draft", async () => {
    const fetch = serve(base(weekResponse({ view: "DRAFT", accepted: null, draft: plan({ status: "FAILED" }) }), nextWeek(), { "POST /api/week/draft": json({ planId: 2 }, 202) }));
    render(<WeekView />);
    expect((await ready()).textContent).toContain("Het weekplan lukte niet.");
    await userEvent.click(screen.getByRole("button", { name: "Probeer opnieuw" }));
    await waitFor(() => expect(fetch.calls()).toContain("POST /api/week/draft"));
  });
});

describe("Week: generating polls every 3 s and stops on unmount", () => {
  it("re-reads while draft.status=GENERATING, then shows the draft; no read after unmount", async () => {
    vi.useRealTimers();
    vi.useFakeTimers({ now: new Date(`${TODAY}T10:00:00`), shouldAdvanceTime: true });
    let reads = 0;
    const generating = weekResponse({ view: "DRAFT", accepted: null, draft: plan({ status: "GENERATING" }), days: weekResponse().days.map((d) => day(d.date)) });
    const done = weekResponse({ view: "DRAFT", accepted: null, draft: plan({ status: "DRAFT" }) });
    const fetch = serve(base(generating, nextWeek(), { "GET /api/week": () => json(++reads >= 3 ? done : generating) }));
    const { unmount } = render(<WeekView />);
    expect((await ready()).textContent).toContain("De coach maakt je week…");
    expect(screen.getByText(/Je kunt dit scherm gerust verlaten/)).toBeInTheDocument();
    const before = fetch.calls().filter((c) => c === "GET /api/week").length;
    await act(async () => {
      await vi.advanceTimersByTimeAsync(3000);
    });
    expect(fetch.calls().filter((c) => c === "GET /api/week").length).toBeGreaterThan(before);
    await act(async () => {
      await vi.advanceTimersByTimeAsync(6000);
    });
    await waitFor(() => expect(screen.getByRole("button", { name: "Neem dit plan" })).toBeInTheDocument());
    // #214: the next week's read follows the draft's answer; let it go out before the page leaves
    await act(async () => {
      await vi.advanceTimersByTimeAsync(500);
    });
    unmount();
    const afterUnmount = fetch.calls().length;
    await act(async () => {
      await vi.advanceTimersByTimeAsync(12000);
    });
    expect(fetch.calls().length).toBe(afterUnmount);
  });
});

describe("Week: draft", () => {
  const draftWeek = (over = {}) => weekResponse({ view: "DRAFT", accepted: null, draft: plan({ status: "DRAFT", id: 12 }), proposals: [proposal()], ...over });

  it("MODEL draft: 'Voorstel voor', the model's focus, the bar; no status track and no proposal card", async () => {
    serve(base(draftWeek()));
    const { container } = render(<WeekView />);
    expect((await ready()).textContent).toBe("Twee keer kracht, basketbal op dinsdag.");
    expect(screen.getByText(byPlain("Voorstel voor 30 nov – 6 dec"))).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Neem dit plan" })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Gooi weg" })).toBeInTheDocument();
    expect(container.querySelector("[role=radiogroup]")).toBeNull();
    expect(container.querySelector(".wk-prop")).toBeNull();
  });

  it("with an accepted plan the banner says 'Nieuw voorstel voor'", async () => {
    serve(base(draftWeek({ accepted: plan({ id: 5 }) })));
    render(<WeekView />);
    await ready();
    expect(screen.getByText(byPlain("Nieuw voorstel voor 30 nov – 6 dec"))).toBeInTheDocument();
  });

  it.each([
    ["OFF", "Gemaakt zonder coach, want die staat uit."],
    ["NOT_CONFIGURED", "Gemaakt zonder coach: je hebt nog geen taalmodel gekoppeld."],
    ["FAILED", "Gemaakt zonder coach: hij gaf geen bruikbaar antwoord."],
  ] as const)("FALLBACK (%s): words for lede and tail, the server's focus and workout why are ignored", async (reason, tail) => {
    const days = weekResponse().days.map((d) => (d.date === TODAY ? day(d.date, { workouts: [workout({ id: 82, why: "SERVER WHY TEXT" })] }) : d));
    serve(base(draftWeek({ draft: plan({ status: "DRAFT", source: "FALLBACK", fallbackReason: reason, focus: "SERVER FOCUS TEXT" }), days })));
    const { container } = render(<WeekView />);
    const h1 = (await ready()).textContent;
    expect(h1).toContain("Je vaste trainingen, aangevuld met wat je meestal doet.");
    expect(h1).toContain(tail);
    expect(container.textContent).not.toContain("SERVER FOCUS TEXT");
    expect(container.textContent).not.toContain("SERVER WHY TEXT");
  });

  it("accept: the 200 week replaces the page, 'Je plan staat.' is announced, a pending Mealie sync says so", async () => {
    const accepted = weekResponse({ accepted: plan({ mealieSync: "PENDING" }) });
    serve(base(draftWeek(), nextWeek(), { "POST /api/week/plans/12/accept": json(accepted) }));
    render(<WeekView />);
    await ready();
    await userEvent.click(screen.getByRole("button", { name: "Neem dit plan" }));
    expect(await screen.findByText("Je plan staat.")).toHaveAttribute("role", "status");
    expect(screen.getByText(byPlain("Je plan voor 30 nov – 6 dec"))).toBeInTheDocument();
    expect(screen.getByText(/Je maaltijden gaan naar Mealie/)).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Neem dit plan" })).toBeNull();
  });

  it("accept 409 NOT_A_DRAFT re-reads instead of failing", async () => {
    const fetch = serve(base(draftWeek(), nextWeek(), { "POST /api/week/plans/12/accept": problem(409, "NOT_A_DRAFT") }));
    render(<WeekView />);
    await ready();
    await userEvent.click(screen.getByRole("button", { name: "Neem dit plan" }));
    await waitFor(() => expect(fetch.calls().filter((c) => c === "GET /api/week").length).toBe(2));
    expect(screen.queryByRole("alert")).toBeNull();
  });

  it.each([
    [true, "Je huidige plan blijft staan."],
    [false, "Je hebt dan geen plan voor deze week."],
  ])("discard asks first (Annuleren first), names the consequence (accepted plan exists: %s), then re-reads", async (hasAccepted, note) => {
    const fetch = serve(base(draftWeek({ accepted: hasAccepted ? plan({ id: 5 }) : null }), nextWeek(), { "POST /api/week/plans/12/discard": empty(204) }));
    render(<WeekView />);
    await ready();
    await userEvent.click(screen.getByRole("button", { name: "Gooi weg" }));
    expect(screen.getByText("Voorstel weggooien?")).toBeInTheDocument();
    expect(screen.getByText(new RegExp(note))).toBeInTheDocument();
    const buttons = within(screen.getByText("Voorstel weggooien?").closest("div") as HTMLElement).getAllByRole("button");
    expect(buttons.map((b) => b.textContent)).toEqual(["Annuleren", "Gooi weg"]);
    await userEvent.click(buttons[1]);
    await waitFor(() => expect(fetch.calls()).toContain("POST /api/week/plans/12/discard"));
    await waitFor(() => expect(fetch.calls().filter((c) => c === "GET /api/week").length).toBe(2));
  });
});

describe("Week: Mealie sync and next week", () => {
  it("FAILED says so, links to Koppelingen and 'Probeer opnieuw' posts mealie-sync", async () => {
    const fetch = serve(base(weekResponse({ accepted: plan({ mealieSync: "FAILED" }) }), nextWeek(), { "POST /api/week/plans/12/mealie-sync": json({}, 202) }));
    render(<WeekView />);
    await ready();
    expect(screen.getByText(/Je maaltijden staan niet in Mealie/)).toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: "Probeer opnieuw" }));
    await waitFor(() => expect(fetch.calls()).toContain("POST /api/week/plans/12/mealie-sync"));
  });

  it("DONE sync says nothing", async () => {
    serve(base(weekResponse({ accepted: plan({ mealieSync: "DONE" }) })));
    render(<WeekView />);
    await ready();
    expect(screen.queryByText(/Je maaltijden/)).toBeNull();
  });

  it("next week's DRAFT shows a row on 'Deze week'; the switch selects next week and writes ?week=", async () => {
    serve(base(weekResponse(), nextWeek({ view: "DRAFT", draft: plan({ id: 20, status: "DRAFT", focus: "Rustige week." }) })));
    render(<WeekView />);
    await ready();
    await userEvent.click(screen.getByRole("button", { name: /Je voorstel voor volgende week staat klaar/ }));
    expect((await ready()).textContent).toBe("Rustige week.");
    expect(nav.replace).toHaveBeenCalledWith("/week?week=2026-W50", { scroll: false });
    expect(screen.getByRole("radio", { name: "Volgende week" })).toBeChecked();
  });

  it("?week= of next week opens it directly; a next week without plan says 'volgende week'", async () => {
    nav.search = new URLSearchParams("week=2026-W50");
    serve(base());
    render(<WeekView />);
    expect((await ready()).textContent).toContain("Nog geen plan voor volgende week.");
    expect(screen.queryByRole("heading", { name: "Eerder deze week" })).toBeNull();
  });
});

describe("Week: proposal cards", () => {
  const withProposal = (p = proposal()) => weekResponse({ proposals: [p] });

  it("sits under its workout: title, new line, 'in plaats van' the changed values, the why, two verbs, the coach link", async () => {
    serve(base(withProposal()));
    const { container } = render(<WeekView />);
    await ready();
    const card = container.querySelector("[data-workout='82'] .wk-prop, [data-workout='82'] ~ .wk-prop") as HTMLElement;
    expect(card).not.toBeNull();
    const c = within(card);
    expect(c.getByText("De coach stelt voor")).toBeInTheDocument();
    expect(c.getByText("19:30 Basketbal · Rustig · 30 min")).toBeInTheDocument();
    expect(c.getByText("in plaats van Zwaar · 90 min")).toBeInTheDocument();
    expect(c.getByText("Je gaf aan weinig energie te hebben.")).toBeInTheDocument();
    expect(c.getByRole("button", { name: /^Pas het plan aan/ })).toBeInTheDocument();
    expect(c.getByRole("button", { name: "Hou het plan" })).toBeInTheDocument();
    expect(c.getByRole("link", { name: /Bespreek het met de coach/ })).toHaveAttribute("href", "/coach");
  });

  it("FALLBACK proposal: the fallback title and the trigger's words, never the server's why", async () => {
    serve(base(withProposal(proposal({ source: "FALLBACK", trigger: "T1", why: "SERVER WHY" }))));
    const { container } = render(<WeekView />);
    await ready();
    expect(screen.getByText("Voorstel voor je plan")).toBeInTheDocument();
    expect(screen.getByText("Je advies vandaag is rustiger dan wat er gepland stond.")).toBeInTheDocument();
    expect(container.textContent).not.toContain("SERVER WHY");
  });

  it("CHAT MODEL proposal: shows its why", async () => {
    serve(base(withProposal(proposal({ source: "MODEL", trigger: "CHAT", why: "Zoals besproken in de chat." }))));
    render(<WeekView />);
    await ready();
    expect(screen.getByText("De coach stelt voor")).toBeInTheDocument();
    expect(screen.getByText("Zoals besproken in de chat.")).toBeInTheDocument();
  });

  it("FALLBACK proposal with an unknown trigger: fallback title, no reason line, no raw code", async () => {
    serve(base(withProposal(proposal({ source: "FALLBACK", trigger: "T9" as never, why: "SERVER WHY" }))));
    const { container } = render(<WeekView />);
    await ready();
    expect(screen.getByText("Voorstel voor je plan")).toBeInTheDocument();
    expect(container.querySelector(".wk-prop-why")).toBeNull();
    expect(container.textContent).not.toContain("SERVER WHY");
    expect(container.textContent).not.toContain("proposal.fallback");
    expect(container.textContent).not.toContain("T9");
  });

  it("rest: the new line is the Rust word and 'in plaats van' the whole old item", async () => {
    serve(base(withProposal(proposal({ change: { intensity: null, kind: null, start: null, minutes: null, rest: true } }))));
    render(<WeekView />);
    await ready();
    expect(document.querySelector(".wk-prop-new")?.textContent).toBe("Rust");
    expect(screen.getByText("in plaats van 19:30 Basketbal · Zwaar · 90 min")).toBeInTheDocument();
  });

  it("accept: one result line replaces the card, the 200 week re-renders", async () => {
    const after = weekResponse({ days: weekResponse().days.map((d) => (d.date === TODAY ? day(d.date, { callLevel: "EASY", workouts: [workout({ id: 82, kind: "BASKETBALL", title: "Basketbal", intensity: "EASY", minutes: 30, start: "19:30", status: "MOVED" })] }) : d)) });
    serve(base(withProposal(), nextWeek(), { "POST /api/coach/proposals/7/accept": json(after) }));
    const { container } = render(<WeekView />);
    await ready();
    await userEvent.click(screen.getByRole("button", { name: /^Pas het plan aan/ }));
    expect(await screen.findByText("Je plan is aangepast.")).toHaveAttribute("role", "status");
    expect(container.querySelector(".wk-prop")).toBeNull();
    expect(plain(container.querySelector("[data-workout='82'] .wk-line")?.textContent)).toBe("Rustig · 30 min · verplaatst");
  });

  it("keep: dismiss, then 'Je plan blijft zoals het was.'", async () => {
    const fetch = serve(base(withProposal(), nextWeek(), { "POST /api/coach/proposals/7/dismiss": empty(204) }));
    render(<WeekView />);
    await ready();
    await userEvent.click(screen.getByRole("button", { name: "Hou het plan" }));
    expect(await screen.findByText("Je plan blijft zoals het was.")).toBeInTheDocument();
    expect(fetch.calls()).toContain("POST /api/coach/proposals/7/dismiss");
  });

  it("409 PROPOSAL_CLOSED: 'Dit voorstel is niet meer nodig.' and a re-read", async () => {
    const fetch = serve(base(withProposal(), nextWeek(), { "POST /api/coach/proposals/7/accept": problem(409, "PROPOSAL_CLOSED") }));
    render(<WeekView />);
    await ready();
    await userEvent.click(screen.getByRole("button", { name: /^Pas het plan aan/ }));
    expect(await screen.findByText("Dit voorstel is niet meer nodig.")).toBeInTheDocument();
    await waitFor(() => expect(fetch.calls().filter((c) => c === "GET /api/week").length).toBe(2));
    // the line stays for the visit although the re-read no longer lists the proposal
    expect(screen.getByText("Dit voorstel is niet meer nodig.")).toBeInTheDocument();
  });

  it("an accept that fails keeps the card and says 'Niet opgeslagen'", async () => {
    serve(base(withProposal(), nextWeek(), { "POST /api/coach/proposals/7/accept": problem(500, "X") }));
    render(<WeekView />);
    await ready();
    await userEvent.click(screen.getByRole("button", { name: /^Pas het plan aan/ }));
    expect(await screen.findByRole("alert")).toHaveTextContent("Niet opgeslagen");
    expect(screen.getByRole("button", { name: /^Pas het plan aan/ })).toBeInTheDocument();
  });
});

describe("Week: layout by the page's own width", () => {
  const widths = (map: Record<string, number>) =>
    vi.stubGlobal(
      "ResizeObserver",
      class {
        constructor(private cb: (e: { contentRect: { width: number } }[]) => void) {}
        observe(el: Element) {
          const key = Object.keys(map).find((k) => el.classList.contains(k));
          if (key) this.cb([{ contentRect: { width: map[key] } }]);
        }
        disconnect() {}
      },
    );

  it("from 860 px the days are a ledger with all seven rows and no 'Eerder deze week'", async () => {
    widths({ "wk-page": 1000, "wk-root": 1000 });
    serve(base());
    const { container } = render(<WeekView />);
    await ready();
    expect(container.querySelector("[data-wide]")).not.toBeNull();
    expect(container.querySelectorAll(".wk-days > li")).toHaveLength(7);
    expect(screen.queryByRole("heading", { name: "Eerder deze week" })).toBeNull();
  });

  it("above the tab bar the page keeps its phone layout however wide it is (#314)", async () => {
    vi.stubGlobal("matchMedia", (q: string) => ({ matches: false, media: q, addEventListener: () => {}, removeEventListener: () => {} }));
    widths({ "wk-page": 1240, "wk-root": 1700 });
    serve(base());
    const { container } = render(<WeekView />);
    await ready();
    expect(container.querySelector("[data-wide]")).toBeNull();
    expect(screen.queryByTestId("dock-chat")).toBeNull();
  });

  it("from 1560 px the chat is docked beside the plan and the 'Coach ›' link is gone", async () => {
    widths({ "wk-page": 1240, "wk-root": 1700 });
    serve(base());
    render(<WeekView />);
    await ready();
    expect(screen.getByTestId("dock-chat")).toBeInTheDocument();
    expect(screen.queryByRole("link", { name: "Gesprek met je coach" })).toBeNull();
  });

  it("below that there is no 'Coach ›' link and no dock (Coach is a nav tab, ADR 0028 item 16)", async () => {
    serve(base());
    const { container } = render(<WeekView />);
    await ready();
    expect(screen.queryByRole("link", { name: "Gesprek met je coach" })).toBeNull();
    expect(container.querySelector(".wk-coachlink")).toBeNull();
    expect(screen.queryByTestId("dock-chat")).toBeNull();
  });

  it("Week renders neither the Gewicht foot nor the Coach link, and never reads the weight (ADR 0028 item 16)", async () => {
    const fetch = serve(base());
    const { container } = render(<WeekView />);
    await ready();
    await waitFor(() => expect(screen.getByRole("link", { name: /Koppelingen/ })).toHaveTextContent("1 agenda"));
    expect(screen.queryByRole("heading", { name: "Gewicht" })).toBeNull();
    expect(container.querySelector(".wk-weight")).toBeNull();
    expect(container.querySelector(".wk-coachlink")).toBeNull();
    expect(screen.queryByRole("link", { name: "Gesprek met je coach" })).toBeNull();
    expect(fetch.calls()).not.toContain("GET /api/weight");
  });
});

describe("Week: foot", () => {
  it("shows the two doors with previews and the re-plan verb on an accepted plan", async () => {
    const fetch = serve(base(weekResponse(), nextWeek(), { "POST /api/week/draft": json({ planId: 3 }, 202) }));
    render(<WeekView />);
    await ready();
    const coachDoor = screen.getByRole("link", { name: /Wat de coach van je weet/ });
    expect(coachDoor).toHaveAttribute("href", "/settings/coach");
    expect(coachDoor).toHaveTextContent("4 trainingen per week · basketbal di 19:30");
    await waitFor(() => expect(screen.getByRole("link", { name: /Koppelingen/ })).toHaveTextContent("1 agenda · Mealie"));
    await userEvent.click(screen.getByRole("button", { name: "Maak een nieuw voorstel" }));
    await waitFor(() => expect(fetch.calls()).toContain("POST /api/week/draft"));
  });

  it("Mealie not linked: the Koppelingen door says so", async () => {
    serve(base(weekResponse(), nextWeek(), { "GET /api/integrations": json(integrations({ mealie: { configured: false, baseUrl: null, status: null, errorCode: null, recipeCount: null, lastFetchedAt: null } })) }));
    render(<WeekView />);
    await ready();
    expect(await screen.findByText(/Koppel Mealie, dan komen er ook maaltijden/)).toBeInTheDocument();
  });
});

describe("Week: the coach changed the profile (ADR 0025)", () => {
  it("re-reads the profile when a profile card was accepted in the chat", async () => {
    let profileReads = 0;
    const fetch = serve(
      base(weekResponse(), nextWeek(), {
        "GET /api/coach/profile": () => json(profile({ sessionsPerWeek: ++profileReads === 1 ? 4 : 3 })),
      }),
    );
    const { container } = render(<WeekView />);
    await ready();
    const preview = () => container.querySelector(".wk-doors small")?.textContent ?? "";
    await waitFor(() => expect(preview()).toMatch(/^4 /));
    act(() => announceRefresh(["profile"]));
    await waitFor(() => expect(preview()).toMatch(/^3 /));
    expect(fetch.calls().filter((c) => c === "GET /api/coach/profile")).toHaveLength(2);
  });
});
