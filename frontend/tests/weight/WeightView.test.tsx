import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { act, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { WeightView } from "@/components/weight/WeightView";
import { setActiveLang } from "@/lib/i18n";
import { day, history, json, pageWidth, plain, serve, type Routes } from "../food/fixtures";
import { NO_WEIGHT, profile, weight } from "../week/fixtures";
import { announceRefresh } from "@/lib/refresh";

const adrFixture = (name: string) => JSON.parse(readFileSync(resolve(__dirname, `../../../docs/adr/0048-fixtures/${name}.json`), "utf8"));
const toGoalFixture = adrFixture("weight-to-goal");
const beyondFixture = adrFixture("weight-beyond-goal");

const nav = vi.hoisted(() => ({ params: new URLSearchParams() }));
vi.mock("next/navigation", () => ({ useRouter: () => ({ push: vi.fn() }), usePathname: () => "/gewicht", useSearchParams: () => nav.params }));

beforeEach(() => {
  nav.params = new URLSearchParams();
  setActiveLang("nl");
  pageWidth(390);
});
afterEach(() => vi.restoreAllMocks());

const routes = (extra: Routes = {}): Routes => ({
  "GET /api/weight": json(weight()),
  "GET /api/coach/profile": json(profile()),
  "GET /api/food": json(day()),
  "GET /api/food/target/history?weeks=8": json(history()),
  ...extra,
});
const settle = async () => {
  await screen.findByRole("heading", { level: 1, name: "Gewicht" });
  await act(async () => {
    await new Promise((r) => setTimeout(r, 30));
  });
};

describe("Gewicht (ADR 0028 item 8, redesign 8.2)", () => {
  it("shows the latest weigh-in, the trend, toGoal, the 90-day chart with the goal tick and a way back to Vandaag", async () => {
    serve(routes());
    const { container } = render(<WeightView />);
    await settle();
    expect(plain(container.querySelector(".gw-latest")?.textContent)).toBe("84,2 kg · gewogen 28 nov");
    expect(plain(screen.getByTestId("trend").textContent)).toBe("Je gewicht daalt: 0,4 kg per week.");
    expect(plain(screen.getByTestId("to-goal").textContent)).toBe("Nog 4,2 kg tot 80,0 kg.");
    expect(container.querySelector(".wk-mini-wide .wk-goal")).not.toBeNull(); // the goal tick
    expect(container.querySelectorAll(".wk-mini-wide .wk-dot").length).toBeGreaterThan(0);
    // ADR 0038 F7: the mini's weigh-ins are the composition charts' filled r 1.5 dot
    for (const dot of Array.from(container.querySelectorAll(".wk-mini-wide .wk-dot"))) expect(dot).toHaveAttribute("r", "1.5");
    expect(screen.getByRole("link", { name: /Vandaag/ })).toHaveAttribute("href", "/");
  });

  it("the goal and direction rows open the coach profile form (one door, no second 'Tempo aanpassen' link), the Dagdoel row the target page", async () => {
    serve(routes());
    render(<WeightView />);
    await settle();
    const goal = screen.getByRole("link", { name: /^Streefgewicht/ });
    expect(plain(goal.textContent)).toBe("Streefgewicht80,0 kg vóór 1 mei");
    expect(goal).toHaveAttribute("href", "/settings/coach?edit=pace&from=gewicht");
    const pace = screen.getByRole("link", { name: /^Afvallen of aankomen/ });
    expect(plain(pace.textContent)).toBe("Afvallen of aankomenAfvallen, 0,5 kg per week");
    expect(pace).toHaveAttribute("href", "/settings/coach?edit=pace&from=gewicht");
    expect(screen.queryByRole("link", { name: /^Tempo aanpassen/ })).toBeNull();
    expect(screen.getAllByRole("link").filter((l) => l.getAttribute("href") === "/settings/coach?edit=pace&from=gewicht")).toHaveLength(2);
    const dagdoel = screen.getByRole("link", { name: /^Je dagdoel/ });
    expect(dagdoel).toHaveAttribute("href", "/food/target");
    expect(plain(dagdoel.textContent)).toContain("op basis van wat je verbrandt volgens Garmin");
    expect(screen.getByRole("heading", { level: 2, name: "De laatste 8 weken" })).toBeInTheDocument();
  });

  it("after the pace form saved (?saved=1) the page says 'Opgeslagen.' politely; without it there is no such line (ADR 0028 item 17)", async () => {
    serve(routes());
    const { unmount } = render(<WeightView />);
    await settle();
    expect(screen.queryByText("Opgeslagen.")).toBeNull();
    unmount();
    nav.params = new URLSearchParams("saved=1");
    const replace = vi.spyOn(window.history, "replaceState");
    serve(routes());
    render(<WeightView />);
    await settle();
    expect(screen.getByRole("status")).toHaveTextContent("Opgeslagen.");
    // shown once: the param leaves the URL, so a reload does not repeat the notice
    expect(replace).toHaveBeenCalledWith(null, "", "/gewicht");
    replace.mockRestore();
  });

  it("Vet en spieren (ADR 0036) sits after the source line and before the goal and pace doors; without composition there is no block", async () => {
    nav.params = new URLSearchParams("saved=1"); // the "Opgeslagen." notice follows the block
    serve(routes({ "GET /api/weight": json(weight({ composition: { latestDate: "2026-11-28", fatKg: 20, fatPct: 24, muscleKg: 35, fatChangePerWeekKg: -0.2, muscleChangePerWeekKg: 0, verdict: "LOSS_MOSTLY_FAT", course: "FITS" } })) }));
    const { container, unmount } = render(<WeightView />);
    await settle();
    const comp = container.querySelector(".gw-comp") as HTMLElement;
    const source = screen.getByTestId("weight-source");
    const door = screen.getByRole("link", { name: /^Streefgewicht/ });
    expect(source.compareDocumentPosition(comp) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(comp.compareDocumentPosition(door) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(comp.compareDocumentPosition(screen.getByRole("status")) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    unmount();
    nav.params = new URLSearchParams();
    serve(routes());
    const plainPage = render(<WeightView />);
    await settle();
    expect(plainPage.container.querySelector(".gw-comp")).toBeNull();
  });

  it("ADR 0037 G1: owner-sparse (profile goal 90 beats Garmin's 93): the mini says 'doel 90' and the Streefgewicht door 90,0 kg", async () => {
    const owner = JSON.parse(readFileSync(resolve(__dirname, "../../../docs/adr/0037-fixtures/weight-charts-owner-sparse.json"), "utf8"));
    expect(owner.goalSource).toBe("PROFILE");
    serve(routes({ "GET /api/weight": json(owner), "GET /api/coach/profile": json(profile({ weightGoalKg: 90, weightGoalDate: null })) }));
    const { container } = render(<WeightView />);
    await settle();
    expect(plain(container.querySelector(".wk-mini-wide .wk-goal-l")?.textContent)).toBe("doel 90");
    expect(plain(screen.getByRole("link", { name: /^Streefgewicht/ }).textContent)).toBe("Streefgewicht90,0 kg");
  });

  it("ADR 0040 R4.1: the app's goal wins and Garmin has another: a footnote under Streefgewicht, before the Tempo row", async () => {
    serve(routes({ "GET /api/weight": json(weight({ goalKg: 80, goalSource: "PROFILE", garminGoalKg: 93 })) }));
    render(<WeightView />);
    await settle();
    const note = screen.getByTestId("goal-garmin-differs");
    expect(plain(note.textContent)).toBe("In Garmin staat nog 93,0 kg. Pas je streefgewicht daar ook aan.");
    expect(note.textContent).toContain("93,0" + String.fromCharCode(0xa0) + "kg");
    const goal = screen.getByRole("link", { name: /^Streefgewicht/ });
    expect(plain(goal.textContent)).toBe("Streefgewicht80,0 kg vóór 1 mei");
    expect(goal.compareDocumentPosition(note) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(note.compareDocumentPosition(screen.getByRole("link", { name: /^Afvallen of aankomen/ })) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
  });

  it("ADR 0040 R4.1: equal goals (same tenth) show no footnote", async () => {
    serve(routes({ "GET /api/weight": json(weight({ goalKg: 80, goalSource: "PROFILE", garminGoalKg: 80.04 })) }));
    render(<WeightView />);
    await settle();
    expect(screen.queryByTestId("goal-garmin-differs")).toBeNull();
  });

  it("ADR 0040 R4.1: a Garmin-only goal has no footnote and the row shows Garmin's value", async () => {
    serve(routes({ "GET /api/weight": json(weight({ goalKg: 93, goalSource: "GARMIN", garminGoalKg: 93 })), "GET /api/coach/profile": json(profile({ weightGoalKg: null, weightGoalDate: null })) }));
    render(<WeightView />);
    await settle();
    expect(screen.queryByTestId("goal-garmin-differs")).toBeNull();
    expect(plain(screen.getByRole("link", { name: /^Streefgewicht/ }).textContent)).toBe("Streefgewicht93,0 kg");
  });

  it("the 8-week history is the Dagdoel history chart", async () => {
    serve(routes());
    const { container } = render(<WeightView />);
    await settle();
    expect(within(container.querySelector(".gw-hist") as HTMLElement).queryByRole("alert")).toBeNull();
    expect(container.querySelector(".gw-hist svg")).not.toBeNull();
  });

  it("no weight goal: the goal row and 'Nog ... tot ...' are hidden, the pace row stays", async () => {
    serve(routes({ "GET /api/weight": json(weight({ goalKg: null, goalSource: null })) }));
    render(<WeightView />);
    await settle();
    expect(screen.queryByRole("link", { name: /^Streefgewicht/ })).toBeNull();
    expect(screen.queryByTestId("to-goal")).toBeNull();
    expect(screen.getByRole("link", { name: /^Afvallen of aankomen/ })).toBeInTheDocument();
  });

  it("at the goal the sentence says so instead of 'Nog ... tot'", async () => {
    serve(routes({ "GET /api/weight": json(weight({ goalKg: 84.2, toGoalKg: 0, goalReached: true })) }));
    render(<WeightView />);
    await settle();
    expect(plain(screen.getByTestId("to-goal").textContent)).toBe("Je hebt je streefgewicht van 84,2 kg bereikt.");
  });

  it("ADR fixture weight-to-goal (R35): the distance as the server gives it", async () => {
    serve(routes({ "GET /api/weight": json(toGoalFixture) }));
    render(<WeightView />);
    await settle();
    expect(plain(screen.getByTestId("to-goal").textContent)).toBe("Nog 4,1 kg tot 90,0 kg.");
  });

  it("ADR fixture weight-beyond-goal (R35): below the goal of a person who loses = reached, no 'nog 0,6'", async () => {
    serve(routes({ "GET /api/weight": json(beyondFixture) }));
    render(<WeightView />);
    await settle();
    expect(plain(screen.getByTestId("to-goal").textContent)).toBe("Je hebt je streefgewicht van 90,0 kg bereikt.");
  });

  it("an older server (no toGoalKg, goalReached): no goal sentence, the goal row and the rest stay", async () => {
    const { toGoalKg: _d, goalReached: _r, ...older } = weight();
    serve(routes({ "GET /api/weight": json(older) }));
    render(<WeightView />);
    await settle();
    expect(screen.queryByTestId("to-goal")).toBeNull();
    expect(screen.getByTestId("trend")).toBeInTheDocument();
    expect(screen.getByRole("link", { name: /^Streefgewicht/ })).toBeInTheDocument();
  });

  it("HOLD: the weight page still says the sentence (the server's goalReached, whatever the direction)", async () => {
    serve(routes({ "GET /api/coach/profile": json(profile({ weightDirection: "HOLD" })), "GET /api/weight": json(weight({ toGoalKg: 4.2, goalReached: false })) }));
    render(<WeightView />);
    await settle();
    expect(plain(screen.getByTestId("to-goal").textContent)).toBe("Nog 4,2 kg tot 80,0 kg.");
  });

  it("a saved profile (the 'profile' refresh) re-reads the weight: the sentence follows the new goal without a reload", async () => {
    let body = weight();
    serve(routes({ "GET /api/weight": () => json(body) }));
    render(<WeightView />);
    await settle();
    expect(plain(screen.getByTestId("to-goal").textContent)).toBe("Nog 4,2 kg tot 80,0 kg.");
    body = weight({ goalKg: 90, goalSource: "PROFILE", toGoalKg: 5.8, goalReached: false });
    await act(async () => {
      announceRefresh(["profile"]);
      await new Promise((r) => setTimeout(r, 30));
    });
    expect(plain(screen.getByTestId("to-goal").textContent)).toBe("Nog 5,8 kg tot 90,0 kg.");
  });

  it("the weight source line (weight.source, ADR 0021 R41.3) stands on the page with data", async () => {
    serve(routes());
    render(<WeightView />);
    await settle();
    expect(screen.getByTestId("weight-source")).toHaveTextContent(
      "Je gewicht komt uit Garmin Connect. Geen Garmin-weegschaal? Zet je gewicht in de Garmin Connect-app; het staat hier na de volgende synchronisatie.",
    );
  });

  it("no weigh-ins: 'Nog geen weegmomenten in Garmin Connect.', the source line, no chart, the rows stay", async () => {
    serve(routes({ "GET /api/weight": json(NO_WEIGHT) }));
    const { container } = render(<WeightView />);
    await settle();
    expect(screen.getByText("Nog geen weegmomenten in Garmin Connect.")).toBeInTheDocument();
    expect(screen.getByTestId("weight-source")).toHaveTextContent(/^Je gewicht komt uit Garmin Connect\./);
    expect(container.querySelector(".wk-mini")).toBeNull();
    expect(screen.getByRole("link", { name: /^Afvallen of aankomen/ })).toBeInTheDocument();
    expect(screen.getByRole("link", { name: /^Je dagdoel/ })).toBeInTheDocument();
  });

  it("fewer than 3 points: 'Nog te weinig weegmomenten voor een trend.' and no chart", async () => {
    serve(routes({ "GET /api/weight": json(weight({ changePerWeekKg: -0.35, points: [{ date: "2026-11-28", kg: 84.2, avg7Kg: 84.2 }] })) }));
    const { container } = render(<WeightView />);
    await settle();
    expect(plain(screen.getByTestId("trend").textContent)).toBe("Nog te weinig weegmomenten voor een trend.");
    expect(container.querySelector(".wk-mini")).toBeNull();
  });

  it("ADR 0022 F24.10: enough points over too short a period: the page says that, with the chart", async () => {
    serve(routes({ "GET /api/weight": json(weight({ changePerWeekKg: null, noTrend: "SHORT" })) }));
    const { container } = render(<WeightView />);
    await settle();
    expect(plain(screen.getByTestId("trend").textContent)).toBe("Je weegmomenten beslaan nog een te korte periode voor een trend.");
    expect(container.querySelector(".wk-mini")).not.toBeNull();
  });

  it("a failed history read says so under 'De laatste 8 weken'; the rest of the page stays", async () => {
    serve(routes({ "GET /api/food/target/history?weeks=8": json({ code: "X" }, 500) }));
    render(<WeightView />);
    await settle();
    expect(await screen.findByRole("alert")).toHaveTextContent("De laatste 8 weken konden niet geladen worden.");
    expect(screen.getByTestId("trend")).toBeInTheDocument();
  });

  it("a failed target read says so in the Dagdoel place", async () => {
    serve(routes({ "GET /api/food": json({ code: "X" }, 500) }));
    render(<WeightView />);
    await settle();
    await waitFor(() => expect(screen.getByRole("alert")).toHaveTextContent("Je dagdoel kon niet geladen worden."));
    expect(screen.queryByRole("link", { name: /^Je dagdoel/ })).toBeNull();
  });

  it("an unreachable backend on the weight read: one line and a retry that reads again", async () => {
    const fetch = serve(routes({ "GET /api/weight": new TypeError("down") }));
    render(<WeightView />);
    await settle();
    expect(await screen.findByText("Dit kon niet geladen worden.")).toBeInTheDocument();
    const before = fetch.calls().filter((c) => c === "GET /api/weight").length;
    screen.getByRole("button", { name: "Probeer opnieuw" }).click();
    await waitFor(() => expect(fetch.calls().filter((c) => c === "GET /api/weight").length).toBeGreaterThan(before));
  });

  it("loading shows the bands, not the numbers", () => {
    serve(routes());
    const { container } = render(<WeightView />);
    expect(container.querySelector(".gw-skel-top")).not.toBeNull();
    expect(container.querySelector(".gw-latest")).toBeNull();
  });

  it("a day without a target reads 'nog niet te berekenen'", async () => {
    serve(routes({ "GET /api/food": json(day({ target: null })) }));
    render(<WeightView />);
    await settle();
    await waitFor(() => expect(plain(screen.getByRole("link", { name: /^Je dagdoel/ }).textContent)).toContain("nog niet te berekenen"));
  });
});
