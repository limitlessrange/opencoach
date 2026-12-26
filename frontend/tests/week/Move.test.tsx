// Batch 5 / B11: ADR 0021 R44 + design D85. "Verplaats naar…" on a planned session opens "Naar welke dag?"; the pick becomes a
// USER proposal shown as the existing card "Verplaatsen?". Words: ADR 0021 section 10 (parsed by weekWordsParity too).
import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { WeekView } from "@/components/week/WeekView";
import type { CoachProposal, WeekResponse } from "@/lib/api";
import { dictionaries, setActiveLang } from "@/lib/i18n";
import { makeW } from "@/lib/planWords";
import { moveTargets, proposalLines, proposalTitle, proposalWhy } from "@/lib/planWeek";
import { day, integrations, json, nextWeek, plain, problem, profile, proposal, serve, TODAY, weekResponse, weight, workout, type Routes } from "./fixtures";

const nav = vi.hoisted(() => ({ replace: vi.fn(), search: new URLSearchParams() }));
vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: nav.replace, push: vi.fn() }),
  usePathname: () => "/week",
  useSearchParams: () => nav.search,
}));
vi.mock("@/components/chat/CoachChat", () => ({ CoachChat: () => <div data-testid="dock-chat" /> }));

const NOW = new Date(`${TODAY}T10:00:00`); // Tuesday 10:00, the plan week runs 30 Nov - 6 Dec
beforeEach(() => {
  setActiveLang("nl");
  nav.search = new URLSearchParams();
  vi.useFakeTimers({ toFake: ["Date"], now: NOW });
});
afterEach(() => {
  vi.useRealTimers();
  vi.unstubAllGlobals();
});

const w = makeW(dictionaries.nl);

/** Tuesday: basketball 19:30 (id 82, fixed). Thursday: strength 12:00 (id 83). Wednesday: a REST item (id 84). */
const week = (over: Partial<WeekResponse> = {}): WeekResponse =>
  weekResponse({
    days: weekResponse().days.map((d) =>
      d.date === "2026-12-03"
        ? day(d.date, { workouts: [workout({ id: 83, kind: "STRENGTH", title: "Kracht onderlichaam", start: "12:00", minutes: 45, why: "Een rustige kracht-dag." })] })
        : d.date === "2026-12-02"
          ? day(d.date, { workouts: [workout({ id: 84, kind: "OTHER", title: "Rust", intensity: "REST", start: "08:00", minutes: 0, why: null })] })
          : d,
    ),
    ...over,
  });

const userProposal = (over: Partial<CoachProposal> = {}): CoachProposal =>
  proposal({
    id: 9,
    workoutId: 82,
    trigger: "USER",
    source: "FALLBACK",
    why: "",
    change: { intensity: null, kind: null, start: null, minutes: null, rest: false, date: "2026-12-03" },
    ...over,
  });

const base = (current: WeekResponse, extra: Routes = {}): Routes => ({
  "GET /api/week": json(current),
  "GET /api/week?week=2026-W50": json(nextWeek()),
  "GET /api/integrations": json(integrations()),
  "GET /api/coach/profile": json(profile()),
  "GET /api/weight": json(weight()),
  ...extra,
});

const user = () => userEvent.setup({ advanceTimers: () => {} });
const row = (id: number) => document.querySelector(`[data-workout='${id}']`) as HTMLElement;

/** The move flow runs on Thursday's strength (id 83, a plan row): the fixed basketball (82) cannot be moved (R44.10). */
const move83 = (over: Partial<CoachProposal> = {}): CoachProposal =>
  userProposal({
    workoutId: 83,
    workout: { ...proposal().workout, date: "2026-12-03", start: "12:00", kind: "STRENGTH", title: "Kracht onderlichaam", intensity: "NORMAL", minutes: 45 },
    change: { intensity: null, kind: null, start: null, minutes: null, rest: false, date: "2026-12-04" },
    ...over,
  });
const opener83 = async (u: ReturnType<typeof user>) => {
  await u.click(within(row(83)).getByRole("button", { expanded: false }));
  return within(row(83)).getByRole("button", { name: /Verplaats Kracht onderlichaam/ });
};

describe("moveTargets (R44.7 day list)", () => {
  const wk = week();
  const item = (id: number) => wk.days.flatMap((d) => d.workouts).find((x) => x.id === id)!;

  it("lists the plan week's days from today, never the item's own day", () => {
    expect(moveTargets(wk, { ...item(82), fixed: false }, NOW)).toEqual(["2026-12-02", "2026-12-03", "2026-12-04", "2026-12-05", "2026-12-06"]);
    expect(moveTargets(wk, item(83), NOW)).not.toContain("2026-12-03");
  });

  it("includes today only while the item's start is still ahead", () => {
    // Thursday 12:00 moved to today: 12:00 is after 10:00
    expect(moveTargets(wk, item(83), NOW)[0]).toBe("2026-12-01");
    // at 12:30 the start has passed: today is no target
    expect(moveTargets(wk, item(83), new Date(`${TODAY}T12:30:00`))).not.toContain("2026-12-01");
    expect(moveTargets(wk, item(83), new Date(`${TODAY}T12:00:00`))).not.toContain("2026-12-01"); // equal is not after
  });

  it("never lists a day before today or past the plan week", () => {
    const dates = moveTargets(wk, item(83), NOW);
    expect(dates.every((d) => d >= TODAY && d <= "2026-12-06")).toBe(true);
    expect(dates).not.toContain("2026-11-30");
    // on Friday morning only Fri (before the start) and the weekend are left; Thursday is past
    expect(moveTargets(wk, { ...item(83), start: "12:00" }, new Date("2026-12-03T07:00:00"))).toEqual(["2026-12-04", "2026-12-05", "2026-12-06"]);
  });

  it("a fixed session cannot be moved (R44.10)", () => {
    expect(item(82).fixed).toBe(true);
    expect(moveTargets(wk, item(82), NOW)).toEqual([]);
    expect(moveTargets(wk, { ...item(83), fixed: true }, NOW)).toEqual([]);
    expect(moveTargets(wk, { ...item(82), fixed: false }, NOW)).not.toEqual([]);
  });

  it("is empty for a row that is not movable", () => {
    const base82 = { ...item(82), fixed: false };
    expect(moveTargets(wk, { ...base82, status: "DONE" }, NOW)).toEqual([]);
    expect(moveTargets(wk, { ...base82, status: "SKIPPED" }, NOW)).toEqual([]);
    expect(moveTargets(wk, { ...base82, status: "MOVED" }, NOW)).not.toEqual([]);
    expect(moveTargets(wk, item(84), NOW)).toEqual([]); // REST
    expect(moveTargets(wk, { ...base82, occurrenceId: "ov:7", id: -3 }, NOW)).toEqual([]);
    expect(moveTargets(wk, { ...base82, id: -5 }, NOW)).toEqual([]);
    expect(moveTargets({ ...wk, view: "DRAFT" }, base82, NOW)).toEqual([]);
    expect(moveTargets(week({ proposals: [proposal({ workoutId: 82 })] }), base82, NOW)).toEqual([]); // an OPEN proposal sits on it
    expect(moveTargets(week({ proposals: [proposal({ workoutId: 82, status: "DISMISSED" })] }), base82, NOW)).not.toEqual([]);
    // today's item whose start has passed
    expect(moveTargets(wk, base82, new Date(`${TODAY}T19:30:00`))).toEqual([]);
  });

  it("counts from the page's today (the server's day) when one is given", () => {
    // the device date is Saturday, the server's today is Wednesday 2 Dec (clock 09:00, the start 12:00 is ahead)
    expect(moveTargets(wk, item(83), new Date("2026-12-05T09:00:00"), "2026-12-02")).toEqual(["2026-12-02", "2026-12-04", "2026-12-05", "2026-12-06"]);
  });

  it("is empty on the last day of the week (nothing past the plan week)", () => {
    const sunday = week({ days: weekResponse().days.map((d) => (d.date === "2026-12-06" ? day(d.date, { workouts: [workout({ id: 90, start: "09:00" })] }) : d)) });
    expect(moveTargets(sunday, sunday.days[6].workouts[0], new Date("2026-12-06T07:00:00"))).toEqual([]);
  });
});

describe("the USER card words (R44.7)", () => {
  it("is titled Verplaatsen? with no reason line, the new day first and the old day as 'in plaats van'", () => {
    const p = userProposal();
    expect(proposalTitle(w, p)).toBe("Verplaatsen?");
    expect(proposalWhy(w, p)).toBe("");
    const lines = proposalLines(w, p, { showDay: false, today: TODAY, fallback: false, fixed: true });
    expect(plain(lines.next)).toBe("do 3 dec 19:30 Basketbal · Zwaar · 90 min");
    expect(plain(lines.instead)).toBe("in plaats van vandaag");
  });

  it("names tomorrow as Morgen and an earlier weekday by its date", () => {
    expect(plain(proposalLines(w, userProposal({ change: { ...userProposal().change, date: "2026-12-02" } }), { showDay: false, today: TODAY }).next)).toMatch(/^Morgen 19:30/);
    const later = userProposal({ workout: { ...proposal().workout, date: "2026-12-04" } });
    expect(plain(proposalLines(w, later, { showDay: false, today: TODAY }).instead)).toBe("in plaats van vr 4 dec");
  });

  it("a coach proposal is unchanged (title, why, no day)", () => {
    expect(proposalTitle(w, proposal())).toBe("De coach stelt voor");
    expect(proposalWhy(w, proposal())).toBe("Je gaf aan weinig energie te hebben.");
    expect(plain(proposalLines(w, proposal(), { showDay: false, today: TODAY }).next)).toBe("19:30 Basketbal · Gewoon · 30 min".replace("Gewoon", "Rustig"));
  });

  it("the five ADR words verbatim, NL and EN", () => {
    const en = makeW(dictionaries.en);
    expect([w("item.move"), w("item.moveSpoken", { name: "Basketbal" }), w("move.title"), w("proposal.moveTitle"), w("error.MOVE_NOT_VALID")]).toEqual([
      "Verplaats naar…",
      "Verplaats Basketbal naar een andere dag",
      "Naar welke dag?",
      "Verplaatsen?",
      "Dat past niet in je week. Kies een andere dag.",
    ]);
    expect([en("item.move"), en("item.moveSpoken", { name: "Basketball" }), en("move.title"), en("proposal.moveTitle"), en("error.MOVE_NOT_VALID")]).toEqual([
      "Move to…",
      "Move Basketball to another day",
      "To which day?",
      "Move it?",
      "That doesn't fit your week. Pick another day.",
    ]);
  });
});

describe("Week: Verplaats naar…", () => {
  it("the action shows only for a movable row", async () => {
    serve(base(week()));
    render(<WeekView />);
    await screen.findByRole("heading", { level: 1 });
    // today's basketball is a FIXED session: it opens at once and has no action (R44.10)
    expect(within(row(82)).queryByRole("button", { name: /Verplaats/ })).toBeNull();
    // Thursday's strength: expandable (movable), the action appears after opening; its spoken label names the session
    expect(within(row(83)).queryByRole("button", { name: /Verplaats/ })).toBeNull();
    await user().click(within(row(83)).getByRole("button", { expanded: false }));
    expect(within(row(83)).getByRole("button", { name: "Verplaats Kracht onderlichaam naar een andere dag" })).toHaveTextContent("Verplaats naar…");
    // a rest item has nothing to move: no action, no chevron button
    expect(within(row(84)).queryByRole("button")).toBeNull();
  });

  it("a row with an open proposal, a done row and a draft week have no action", async () => {
    serve(base(week({ proposals: [proposal({ workoutId: 83 })] })));
    render(<WeekView />);
    await screen.findByRole("heading", { level: 1 });
    expect(within(row(83)).queryByRole("button", { name: /Verplaats/ })).toBeNull(); // its row is open (it holds the card) and has no action
    expect(screen.queryByRole("button", { name: /Verplaats Kracht/ })).toBeNull();
  });

  it("a draft has no action (the plan is not accepted)", async () => {
    serve(base(week({ view: "DRAFT", accepted: null, draft: { ...weekResponse().accepted!, status: "DRAFT" } })));
    render(<WeekView />);
    await screen.findByRole("heading", { level: 1 });
    expect(screen.queryByRole("button", { name: /Verplaats/ })).toBeNull();
  });

  it("opens 'Naar welke dag?' with the days, a 200 closes it and shows the 'Verplaatsen?' card; accept as before", async () => {
    const moved = week({ proposals: [move83()] });
    const fetch = serve(
      base(week(), {
        "POST /api/week/workouts/83/move": (body) => {
          expect(body).toEqual({ date: "2026-12-04" });
          return json(moved);
        },
        "POST /api/coach/proposals/9/accept": json(week()),
      }),
    );
    render(<WeekView />);
    await screen.findByRole("heading", { level: 1 });
    const u = user();
    await opener83(u);
    await u.click(within(row(83)).getByRole("button", { name: /Verplaats Kracht/ }));
    const dialog = await screen.findByRole("dialog", { name: "Naar welke dag?" });
    const days = within(dialog).getAllByRole("button").filter((b) => b.hasAttribute("data-move-day"));
    expect(days.map((b) => plain(b.textContent))).toEqual(["Vandaagdi 1 dec", "Morgenwo 2 dec", "Vr 4 dec", "Za 5 dec", "Zo 6 dec"]); // R44 ruling 3: a weekday-date row starts with a capital; the card's item line stays lower case (below)
    expect(days[1].getAttribute("data-move-day")).toBe("2026-12-02");
    await u.click(within(dialog).getByRole("button", { name: /Vr\s4\sdec/ }));
    await waitFor(() => expect(screen.queryByRole("dialog")).toBeNull());
    const card = await screen.findByRole("group", { name: "Verplaatsen?" });
    expect(within(card).getByRole("heading", { level: 3 })).toHaveTextContent("Verplaatsen?");
    expect(plain(card.querySelector(".wk-prop-new")?.textContent)).toBe("vr 4 dec 12:00 Kracht onderlichaam · Gewoon · 45 min");
    expect(plain(card.querySelector(".wk-prop-instead")?.textContent)).toBe("in plaats van do 3 dec");
    expect(card.querySelector(".wk-prop-why")).toBeNull();
    // after a 200 focus lands on the new card
    await waitFor(() => expect(document.activeElement).toBe(card)); // focus moves in an effect after the 200
    // no second move on a row that has a card
    expect(within(row(83)).queryByRole("button", { name: /Verplaats Kracht/ })).toBeNull();
    // Pas het plan aan accepts as for every card
    await u.click(within(card).getByRole("button", { name: /Pas het plan aan/ }));
    await waitFor(() => expect(fetch.calls()).toContain("POST /api/coach/proposals/9/accept"));
    expect(await screen.findByText("Je plan is aangepast.")).toBeInTheDocument();
  });

  it("a refused day keeps the list open with the line; another day can still be picked", async () => {
    let calls = 0;
    serve(
      base(week(), {
        "POST /api/week/workouts/83/move": () => (++calls === 1 ? problem(422, "MOVE_NOT_VALID") : json(week({ proposals: [move83({ change: { ...move83().change, date: "2026-12-05" } })] }))),
      }),
    );
    render(<WeekView />);
    await screen.findByRole("heading", { level: 1 });
    const u = user();
    await (await opener83(u)).click();
    const dialog = await screen.findByRole("dialog");
    await u.click(within(dialog).getByRole("button", { name: /Vr\s4\sdec/ }));
    expect(await within(dialog).findByRole("alert")).toHaveTextContent("Dat past niet in je week. Kies een andere dag.");
    expect(screen.getByRole("dialog", { name: "Naar welke dag?" })).toBeInTheDocument();
    expect(within(dialog).getAllByRole("button", { name: /dec|Morgen/ })).toHaveLength(5);
    await u.click(within(dialog).getByRole("button", { name: /Za\s5\sdec/ }));
    await waitFor(() => expect(screen.queryByRole("dialog")).toBeNull());
    expect(await screen.findByRole("group", { name: "Verplaatsen?" })).toBeInTheDocument();
  });

  it("409 PROPOSAL_OPEN closes the list and reads the week again", async () => {
    let reads = 0;
    const fetch = serve(
      base(week(), {
        "GET /api/week": () => {
          reads++;
          return json(reads === 1 ? week() : week({ proposals: [move83()] }));
        },
        "POST /api/week/workouts/83/move": problem(409, "PROPOSAL_OPEN"),
      }),
    );
    render(<WeekView />);
    await screen.findByRole("heading", { level: 1 });
    const u = user();
    await (await opener83(u)).click();
    await u.click(within(await screen.findByRole("dialog")).getByRole("button", { name: /Vr\s4\sdec/ }));
    await waitFor(() => expect(screen.queryByRole("dialog")).toBeNull());
    expect(await screen.findByRole("group", { name: "Verplaatsen?" })).toBeInTheDocument();
    expect(fetch.calls().filter((c) => c === "GET /api/week").length).toBeGreaterThanOrEqual(2);
  });

  it("a network failure says it was not saved and keeps the list", async () => {
    serve(base(week(), { "POST /api/week/workouts/83/move": new Error("offline") }));
    render(<WeekView />);
    await screen.findByRole("heading", { level: 1 });
    const u = user();
    await (await opener83(u)).click();
    const dialog = await screen.findByRole("dialog");
    await u.click(within(dialog).getByRole("button", { name: /Vr\s4\sdec/ }));
    expect(await within(dialog).findByRole("alert")).toHaveTextContent("Niet opgeslagen.");
    expect(screen.getByRole("dialog")).toBeInTheDocument();
  });

  it("Esc closes the list and focus returns to the row's button", async () => {
    serve(base(week()));
    render(<WeekView />);
    await screen.findByRole("heading", { level: 1 });
    const u = user();
    const opener = await opener83(u);
    await u.click(opener);
    const dialog = await screen.findByRole("dialog");
    // focus moved into the dialog, onto the first day
    expect(dialog.contains(document.activeElement)).toBe(true);
    await u.keyboard("{Escape}");
    await waitFor(() => expect(screen.queryByRole("dialog")).toBeNull());
    expect(document.activeElement).toBe(opener);
  });

  it("Annuleren closes it too, and Tab stays inside the dialog", async () => {
    serve(base(week()));
    render(<WeekView />);
    await screen.findByRole("heading", { level: 1 });
    const u = user();
    const opener = await opener83(u);
    await u.click(opener);
    const dialog = await screen.findByRole("dialog");
    await u.click(dialog); // a click on the panel itself keeps Esc and the Tab trap working
    expect(document.activeElement).toBe(dialog);
    await u.keyboard("{Shift>}{Tab}{/Shift}"); // from the first day back to the last control: Annuleren
    expect(document.activeElement).toBe(within(dialog).getByRole("button", { name: "Annuleren" }));
    await u.keyboard("{Tab}");
    expect(dialog.contains(document.activeElement)).toBe(true);
    await u.click(within(dialog).getByRole("button", { name: "Annuleren" }));
    await waitFor(() => expect(screen.queryByRole("dialog")).toBeNull());
    expect(document.activeElement).toBe(opener);
  });

  it("English words", async () => {
    setActiveLang("en");
    serve(base(week()));
    render(<WeekView />);
    await screen.findByRole("heading", { level: 1 });
    const u = user();
    await u.click(within(row(83)).getByRole("button", { expanded: false }));
    await u.click(within(row(83)).getByRole("button", { name: /^Move .* to another day$/ }));
    const dialog = await screen.findByRole("dialog", { name: "To which day?" });
    // weekday dates keep their case in the English card ("instead of Fri 4 Dec"), only Today/Tomorrow go lower-case
    const en = makeW(dictionaries.en);
    const lines = proposalLines(en, move83({ workout: { ...move83().workout, date: "2026-12-04" }, change: { ...move83().change, date: "2026-12-05" } }), { showDay: false, today: TODAY });
    expect(plain(lines.instead)).toBe("instead of Fri 4 Dec");
    expect(plain(proposalLines(en, move83({ change: { ...move83().change, date: "2026-12-04" } }), { showDay: false, today: "2026-12-03" }).instead)).toBe("instead of today");
    expect(dialog).toBeInTheDocument();
  });

  it("after a 200 the moved row that stops being expandable still hands focus to the new card (FALLBACK plan, plain future run)", async () => {
    const plainRun = workout({ id: 87, kind: "RUN", title: "Duurloop", intensity: "EASY", start: "08:00", minutes: 40, why: null });
    const days = weekResponse().days.map((d) => (d.date === "2026-12-04" ? day(d.date, { workouts: [plainRun] }) : d));
    const wk = (proposals: CoachProposal[]) => weekResponse({ days, proposals, accepted: { ...weekResponse().accepted!, source: "FALLBACK" } });
    const fallbackCard = userProposal({
      workoutId: 87,
      workout: { ...proposal().workout, date: "2026-12-04", start: "08:00", kind: "RUN", title: "Duurloop", intensity: "EASY", minutes: 40 },
      change: { intensity: null, kind: null, start: null, minutes: null, rest: false, date: "2026-12-06" },
    });
    serve(base(wk([]), { "POST /api/week/workouts/87/move": json(wk([fallbackCard])) }));
    render(<WeekView />);
    await screen.findByRole("heading", { level: 1 });
    const u = user();
    await u.click(within(row(87)).getByRole("button", { expanded: false }));
    await u.click(within(row(87)).getByRole("button", { name: /Verplaats .* naar een andere dag/ }));
    await u.click(within(await screen.findByRole("dialog")).getByRole("button", { name: /Zo\s6\sdec/ }));
    await waitFor(() => expect(screen.queryByRole("dialog")).toBeNull());
    const card = await screen.findByRole("group", { name: "Verplaatsen?" });
    expect(row(87).querySelector("button[aria-expanded]")).toBeNull(); // no head button left: the old fallback target is gone
    await waitFor(() => expect(document.activeElement).toBe(card)); // focus moves in an effect after the 200
  });
});
