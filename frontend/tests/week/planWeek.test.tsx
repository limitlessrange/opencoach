import { act, render, screen } from "@testing-library/react";
import { announceRefresh } from "@/lib/refresh";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { WeightRow } from "@/components/week/WeightRow";
import type { Weight } from "@/lib/api";
import { dictionaries, setActiveLang } from "@/lib/i18n";
import { isoWeekId, ledeOf, mondayOf, proposalLines as rawLines, rangeLabel, stripDomain, weekAfter, weightWords } from "@/lib/planWeek";
import { makeW } from "@/lib/planWords";
import { plain, day, json, nextWeek, NO_WEIGHT, plan, proposal, serve, weekResponse, weight, workout } from "./fixtures";

beforeEach(() => setActiveLang("nl"));
afterEach(() => vi.unstubAllGlobals());
const w = makeW(dictionaries.nl);
const proposalLines = (...args: Parameters<typeof rawLines>) => {
  const r = rawLines(...args);
  return { next: plain(r.next), instead: r.instead === null ? null : plain(r.instead) };
};

describe("ISO weeks", () => {
  it.each([
    ["2026-11-30", "2026-W49"],
    ["2026-12-06", "2026-W49"],
    ["2026-12-07", "2026-W50"],
    ["2027-01-03", "2026-W53"],
    ["2027-01-04", "2027-W01"],
    ["2024-12-30", "2025-W01"],
  ])("%s is in %s", (date, id) => expect(isoWeekId(date)).toBe(id));

  it("round-trips Monday and steps weeks across the year end", () => {
    expect(mondayOf("2026-W49")).toBe("2026-11-30");
    expect(mondayOf("2027-W01")).toBe("2027-01-04");
    expect(weekAfter("2026-W49")).toBe("2026-W50");
    expect(weekAfter("2026-W53")).toBe("2027-W01");
    expect(weekAfter("2026-W49", -1)).toBe("2026-W48");
  });

  it("ranges keep the month on both ends only when they differ", () => {
    expect(plain(rangeLabel("2026-11-30", "2026-12-06"))).toBe("30 nov – 6 dec");
    expect(plain(rangeLabel("2026-12-07", "2026-12-13"))).toBe("7 – 13 dec");
    expect(rangeLabel("2026-12-07", "2026-12-13")).toContain("\u00a0"); // a number and its month never break apart
    expect(rangeLabel("2026-11-30", "2026-12-06")).toContain("–\u2060"); // no break after the en dash either (UAX #14)
  });
});

describe("proposal lines (D39)", () => {
  const p = (change: object) => proposal({ change: { intensity: null, kind: null, start: null, minutes: null, rest: false, ...change } });
  const opts = { showDay: false, today: "2026-12-01" };
  it("shows only the old values that changed, in item order", () => {
    expect(proposalLines(w, p({ start: "20:30" }), opts)).toEqual({ next: "20:30 Basketbal · Zwaar · 90 min", instead: "in plaats van 19:30" });
    expect(proposalLines(w, p({ intensity: "EASY", minutes: 60 }), opts)).toEqual({ next: "19:30 Basketbal · Rustig · 60 min", instead: "in plaats van Zwaar · 90 min" });
  });
  it("a changed kind renames the item and the instead line names the old title", () => {
    expect(proposalLines(w, p({ kind: "WALK" }), opts)).toEqual({ next: "19:30 Wandelen · Zwaar · 90 min", instead: "in plaats van Basketbal" });
  });
  it("rest: the Rust word, instead the whole old item", () => {
    expect(proposalLines(w, p({ rest: true }), opts)).toEqual({ next: "Rust", instead: "in plaats van 19:30 Basketbal · Zwaar · 90 min" });
  });
  it("the day word only outside Week: Vandaag, Morgen, a short date", () => {
    const at = (date: string) => proposalLines(w, proposal({ workout: { ...proposal().workout, date } }), { showDay: true, today: "2026-12-01" }).next;
    expect(at("2026-12-01")).toMatch(/^Vandaag 19:30/);
    expect(at("2026-12-02")).toMatch(/^Morgen 19:30/);
    expect(at("2026-12-05")).toMatch(/^5 dec 19:30/);
  });
  it("no change that differs gives no instead line", () => {
    expect(proposalLines(w, p({ intensity: "HARD" }), opts).instead).toBeNull();
  });
});

describe("lede per state (5.1)", () => {
  const opts = { isNext: false, coachOn: true };
  it("covers every row of the table", () => {
    const wk = weekResponse();
    expect(plain(ledeOf(w, wk, opts).eyebrow)).toBe("Je plan voor 30 nov – 6 dec");
    expect(ledeOf(w, wk, opts)).toMatchObject({ head: wk.accepted?.focus, tail: null });
    expect(ledeOf(w, weekResponse({ view: "DRAFT", draft: plan({ status: "GENERATING" }) }), opts)).toMatchObject({ eyebrow: expect.stringMatching(/^Week 49 · 30.nov.–\u2060.6.dec$/), head: "De coach maakt je week…", tail: expect.stringContaining("gerust verlaten") });
    expect(ledeOf(w, weekResponse({ view: "DRAFT", draft: plan({ status: "GENERATING" }) }), { ...opts, coachOn: false }).head).toBe("Je weekplan wordt gemaakt…");
    expect(ledeOf(w, weekResponse({ view: "DRAFT", draft: plan({ status: "FAILED" }) }), opts).head).toBe("Het weekplan lukte niet.");
    expect(ledeOf(w, nextWeek(), { ...opts, isNext: true }).head).toBe("Nog geen plan voor volgende week.");
  });
});

describe("strip domain (D36)", () => {
  it("is 06-22 widened to whole hours for the profile window and the workouts", () => {
    expect(stripDomain([day("2026-12-01")])).toEqual({ from: 360, to: 1320 });
    expect(stripDomain([day("2026-12-01")], { earliest: "05:30", latestEnd: "22:30" })).toEqual({ from: 300, to: 1380 });
    expect(stripDomain([day("2026-12-01", { workouts: [workout({ start: "21:15", minutes: 60 })] })])).toEqual({ from: 360, to: 1380 });
  });
});

describe("weight words (D46)", () => {
  it("down, up, steady below 0.1, no trend", () => {
    expect(weightWords(w, weight({ changePerWeekKg: -0.35 }))?.trend).toBe("Je gewicht daalt: 0,4\u00a0kg per week.");
    expect(weightWords(w, weight({ changePerWeekKg: 0.5 }))?.trend).toBe("Je gewicht stijgt: 0,5\u00a0kg per week.");
    expect(weightWords(w, weight({ changePerWeekKg: 0.09 }))?.trend).toBe("Je gewicht blijft gelijk.");
    expect(weightWords(w, weight({ changePerWeekKg: -0.09 }))?.trend).toBe("Je gewicht blijft gelijk.");
    expect(weightWords(w, weight({ changePerWeekKg: null }))?.trend).toBe("Nog te weinig weegmomenten voor een trend.");
  });
  it("no trend says why (ADR 0022 F24.10); an unknown reason reads as too few, and a trend wins over a reason", () => {
    const trend = (noTrend: unknown, changePerWeekKg: number | null = null) => weightWords(w, weight({ changePerWeekKg, noTrend: noTrend as Weight["noTrend"] }))?.trend;
    expect(trend("FEW")).toBe("Nog te weinig weegmomenten voor een trend.");
    expect(trend("SHORT")).toBe("Je weegmomenten beslaan nog een te korte periode voor een trend.");
    expect(trend("NOISY")).toBe("Je gewicht schommelt nog te veel voor een trend.");
    expect(trend("SOMETHING_NEW")).toBe("Nog te weinig weegmomenten voor een trend.");
    expect(trend(null)).toBe("Nog te weinig weegmomenten voor een trend.");
    expect(trend("SHORT", 0)).toBe("Je gewicht blijft gelijk.");
    expect(weightWords(w, weight({ changePerWeekKg: null, noTrend: "SHORT" }))?.spoken).toContain("Je weegmomenten beslaan nog een te korte periode voor een trend.");
  });
  it("the goal sentence is the server's: toGoalKg as given, 'bereikt' by goalReached (read first), none without them (R35)", () => {
    // the distance is not computed here: the sentence says what toGoalKg holds (owner 2026-12-16: 93,9 and "Nog 3,9 kg tot 90,0 kg")
    expect(weightWords(w, weight({ avg7Kg: 94.1, latestKg: 93.9, goalKg: 90, toGoalKg: 3.9, goalReached: false }))?.goal).toMatch(/^Nog 3,9\skg tot 90,0\skg\.$/);
    expect(weightWords(w, weight())?.goal).toBe("Nog 4,2 kg tot 80,0 kg.");
    expect(weightWords(w, weight({ avg7Kg: null, latestKg: 83, toGoalKg: 3, goalReached: false }))?.goal).toBe("Nog 3,0 kg tot 80,0 kg.");
    expect(weightWords(w, weight({ latestKg: 78, toGoalKg: 2, goalReached: true }))?.goal).toBe("Je hebt je streefgewicht van 80,0 kg bereikt."); // reached wins over the distance the server still sends
    expect(weightWords(w, weight({ goalKg: null, goalSource: null, toGoalKg: null, goalReached: null }))?.goal).toBeNull();
    // an older server (no keys), or one key missing or null: no goal sentence, the rest stands
    const { toGoalKg: _d, goalReached: _r, ...older } = weight();
    expect(weightWords(w, older)?.goal).toBeNull();
    expect(weightWords(w, older)?.trend).toMatch(/^Je gewicht daalt: 0,4\skg per week\.$/);
    expect(weightWords(w, weight({ toGoalKg: null }))?.goal).toBeNull();
    expect(weightWords(w, weight({ goalReached: null }))?.goal).toBeNull();
  });
  it("no weigh-in: null; spoken order is weight, date, trend, goal", () => {
    expect(weightWords(w, NO_WEIGHT)).toBeNull();
    expect(weightWords(w, weight())?.spoken).toBe("Gewicht 84,2 kg, gewogen 28 november. Je gewicht daalt: 0,4 kg per week. Nog 4,2 kg tot 80,0 kg.");
  });
});

describe("weight row states", () => {
  it("loading is a static band block, a failed read is silent", async () => {
    serve({ "GET /api/weight": new Error("down") });
    const { container } = render(<WeightRow />);
    expect(container.querySelector(".wk-weight-skel")).not.toBeNull();
    await new Promise((r) => setTimeout(r, 20));
    expect(container.querySelector(".wk-weight")).toBeNull();
    expect(container.textContent).toBe("");
  });

  it("fewer than 3 points: the number and sentence, no mini; with a goal the mini labels it 'doel 80'", async () => {
    serve({ "GET /api/weight": json(weight({ points: weight().points.slice(0, 2) })) });
    const first = render(<WeightRow />);
    await screen.findAllByText(/Je gewicht daalt/);
    expect(first.container.querySelector(".wk-mini")).toBeNull();
    first.unmount();
    serve({ "GET /api/weight": json(weight()) });
    const second = render(<WeightRow />);
    await screen.findAllByText(/Je gewicht daalt/);
    expect(second.container.querySelector(".wk-goal-l")?.textContent).toBe("doel 80");
    expect(second.container.querySelector(".wk-mini")).toHaveAttribute("aria-hidden", "true");
    expect(second.container.querySelectorAll(".wk-dot")).toHaveLength(3);
  });

  it("a saved goal (the 'profile' refresh) re-reads the weight: the row's sentence follows without a reload (R35)", async () => {
    let body = weight();
    serve({ "GET /api/weight": () => json(body) });
    const { container } = render(<WeightRow />);
    await screen.findAllByText(/Je gewicht daalt/);
    expect(plain(container.querySelector(".wk-weight-sent")?.textContent)).toBe("Je gewicht daalt: 0,4 kg per week. Nog 4,2 kg tot 80,0 kg.");
    body = weight({ goalKg: 90, goalSource: "PROFILE", toGoalKg: 5.8, goalReached: true });
    await act(async () => {
      announceRefresh(["profile"]);
      await new Promise((r) => setTimeout(r, 20));
    });
    expect(plain(container.querySelector(".wk-weight-sent")?.textContent)).toBe("Je gewicht daalt: 0,4 kg per week. Je hebt je streefgewicht van 90,0 kg bereikt.");
  });

  it("the spoken line carries the whole row for assistive tech", async () => {
    serve({ "GET /api/weight": json(weight()) });
    const { container } = render(<WeightRow />);
    await screen.findAllByText(/Je gewicht daalt/);
    expect(container.querySelector(".ui-sr")?.textContent).toMatch(/^Gewicht 84,2.kg, gewogen 28 november\./);
  });
});
