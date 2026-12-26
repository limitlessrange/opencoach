import { act, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { TargetView } from "@/components/food/TargetView";
import { setActiveLang } from "@/lib/i18n";
import { profile, weight } from "../week/fixtures";
import { day, emptyDay, history, json, pageWidth, plain, problem, serve, target, TODAY, type Routes } from "./fixtures";

vi.mock("next/navigation", () => ({ useRouter: () => ({ push: vi.fn() }), usePathname: () => "/food/target", useSearchParams: () => new URLSearchParams() }));

beforeEach(() => setActiveLang("nl"));
afterEach(() => vi.restoreAllMocks());

const HISTORY = "GET /api/food/target/history?weeks=8";
const routes = (extra: Routes = {}, d = day()): Routes => ({
  "GET /api/food": json(d),
  [HISTORY]: json(history()),
  "GET /api/coach/profile": json(profile()),
  "GET /api/weight": json(weight({ goalKg: 80, goalSource: "PROFILE" })),
  ...extra,
});
/** The lede is there AND the quiet reads (profile, weight, history) have landed: they are separate requests. */
const ready = async () => {
  const lede = await screen.findByRole("heading", { level: 1 });
  await act(async () => {
    await new Promise((r) => setTimeout(r, 30));
  });
  return lede;
};
const rows = () => Array.from(document.querySelectorAll(".ft-row")).map((r) => Array.from(r.children).map((c) => plain(c.textContent)));
const WEIGHT_LINE = "Daarvoor is ook je gewicht nodig, van je weegschaal of zelf ingevuld in Garmin Connect. Schommelt het veel, dan vragen we soms een extra weging.";
const KEPT_LINE = "Geleerd uit eerdere weken. Het blijft zo tot je gewicht weer genoeg houvast geeft.";
const SPARSE_LINE = "Nog te weinig wegingen om van te leren. Weeg je een keer per week.";
const SHORT_LINE = "Je weegt nog te kort om van te leren. Weeg je een keer per week.";
const NOISY_LINE = "Je gewicht schommelt nu te veel om van te leren. Een paar keer extra wegen deze week helpt.";
const learned = async () => {
  await screen.findByRole("heading", { name: "Zo leert het" });
  await waitFor(() => expect(document.querySelector(".ft-learn p")).not.toBeNull());
};

describe("Dagdoel: the ledger (food.md 8.1)", () => {
  it("GARMIN: the lede names the target; the ledger adds up expenditure, deficit with the pace, training, the target and protein", async () => {
    serve(routes());
    render(<TargetView />);
    expect(plain((await ready()).textContent)).toBe("2.250 kcal is je doel voor vandaag.");
    expect(screen.getByText("Dagdoel", { selector: ".ft-eyebrow" })).toBeInTheDocument();
    expect(screen.getByText("Wat je verbrandt, min wat je wilt afvallen, plus je training.")).toBeInTheDocument();
    await waitFor(() => expect(rows()[1][0]).toBe("Afvallen, 0,5 kg per week"));
    expect(rows()).toEqual([
      ["Wat je verbrandt", "2.600 kcal", "gemiddelde van je laatste 7 dagen in Garmin"],
      ["Afvallen, 0,5 kg per week", "− 550 kcal"],
      ["Je training vandaag", "+ 200 kcal", "uit je weekplan"],
      ["Dagdoel", "2.250 kcal", "afgerond op 10 kcal"],
      ["Eiwit", "144 g", "1,8 g per kilo van je streefgewicht"],
    ]);
  });

  it("ADAPTIVE: the expenditure says it was estimated from what you ate and how your weight changed", async () => {
    serve(routes({}, day({ target: target({ source: "ADAPTIVE", expenditureKcal: 2560, deficitKcal: 550, trainingAdjustKcal: 300, kcal: 2310 }) })));
    render(<TargetView />);
    await ready();
    expect(rows()[0]).toEqual(["Wat je verbrandt", "2.560 kcal", "geschat uit wat je at en hoe je gewicht veranderde"]);
    expect(plain(screen.getByText(/^Geleerd uit /).textContent)).toMatch(/^Geleerd uit \d+ volledig bijgehouden dagen in de laatste 4 weken\. Het past zich elke dag een beetje aan\.$/);
  });

  it("no training planned: '+0'-free: the row says 0 kcal and 'niets gepland, of rust'", async () => {
    serve(routes({}, day({ target: target({ trainingAdjustKcal: 0, kcal: 2050 }) })));
    render(<TargetView />);
    await ready();
    expect(rows()[2]).toEqual(["Je training vandaag", "0 kcal", "niets gepland, of rust"]);
  });

  it("the safety floor: an extra row with what was added, its note, and the rule in words", async () => {
    serve(routes({}, day({ target: target({ expenditureKcal: 1700, deficitKcal: 550, trainingAdjustKcal: 0, floorApplied: true, kcal: 1450 }) })));
    render(<TargetView />);
    await ready();
    expect(rows().map((r) => r[0])).toEqual(["Wat je verbrandt", "Afvallen, 0,5 kg per week", "Je training vandaag", "Ondergrens", "Dagdoel", "Eiwit"]);
    expect(rows()[3]).toEqual(["Ondergrens", "+ 300 kcal", "je dagdoel is opgehoogd tot je ondergrens"]);
    expect(screen.getByText("Lager dan je ondergrens gaat je dagdoel nooit: niet onder wat je in rust verbrandt volgens Garmin en nooit onder 1.200 kcal.")).toBeInTheDocument();
  });

  it("without the floor applied there is no Ondergrens row", async () => {
    serve(routes());
    render(<TargetView />);
    await ready();
    expect(rows().map((r) => r[0])).not.toContain("Ondergrens");
  });

  const how = () => document.querySelector(".ft-how")?.textContent;
  const GAIN = target({ kcal: 3340, expenditureKcal: 2700, deficitKcal: 0, surplusKcal: 440, direction: "GAIN", paceKgPerWeek: 0.5, paceCap: "WEIGHT", proteinG: 162 });

  it("LOSE: the how-line and the row come from the target (no profile read needed); 0,25 and 0,75 keep their decimals", async () => {
    serve(routes({ "GET /api/coach/profile": problem(500, "X") }, day({ target: target({ paceKgPerWeek: 0.25 }) })));
    render(<TargetView />);
    await ready();
    expect(how()).toBe("Wat je verbrandt, min wat je wilt afvallen, plus je training.");
    expect(rows()[1]).toEqual(["Afvallen, 0,25 kg per week", "− 550 kcal"]);
  });

  it("GAIN: how.GAIN, the surplus row '+ 440 kcal' in the ledger's place, the weight cap note, the GAIN doctor line", async () => {
    serve(routes({ "GET /api/coach/profile": json(profile({ weightDirection: "GAIN", weightPaceKgPerWeek: 0.5 })) }, day({ target: GAIN })));
    render(<TargetView />);
    await ready();
    expect(how()).toBe("Wat je verbrandt, plus wat je wilt aankomen, plus je training.");
    expect(rows()[1]).toEqual(["Aankomen, 0,5 kg per week", "+ 440 kcal", "begrensd op 0,5 % van je gewicht per week"]);
    expect(screen.getByTestId("target-medical")).toHaveTextContent("Overleg dan eerst met je huisarts hoe snel je aankomt.");
    await waitFor(() => expect(plain(screen.getByRole("link", { name: /Afvallen of aankomen/ }).textContent)).toBe("Afvallen of aankomenAankomen, 0,5 kg per week"));
  });

  it("a LOSE cap is a note under the row: KCAL 'begrensd op 1.000 kcal per dag', WEIGHT 'begrensd op 1 % van je gewicht per week'", async () => {
    serve(routes({}, day({ target: target({ paceKgPerWeek: 0.75, deficitKcal: 1000, paceCap: "KCAL" }) })));
    const { unmount } = render(<TargetView />);
    await ready();
    expect(rows()[1]).toEqual(["Afvallen, 0,75 kg per week", "− 1.000 kcal", "begrensd op 1.000 kcal per dag"]);
    unmount();
    serve(routes({}, day({ target: target({ paceKgPerWeek: 0.75, deficitKcal: 770, paceCap: "WEIGHT" }) })));
    render(<TargetView />);
    await ready();
    expect(rows()[1][2]).toBe("begrensd op 1 % van je gewicht per week");
    expect(Array.from(document.querySelectorAll(".ft-row")).map((r) => r.textContent).join("")).toContain("1 %"); // no break inside "1 %"
  });

  it("a GAIN cap by kcal says 500 kcal per day", async () => {
    serve(routes({}, day({ target: { ...GAIN, paceCap: "KCAL", surplusKcal: 500 } })));
    render(<TargetView />);
    await ready();
    expect(rows()[1]).toEqual(["Aankomen, 0,5 kg per week", "+ 500 kcal", "begrensd op 500 kcal per dag"]);
  });

  it("HOLD: how.HOLD, 'Gewicht houden', 0 kcal, no note and no doctor line", async () => {
    serve(routes({}, day({ target: target({ direction: "HOLD", paceKgPerWeek: 0, deficitKcal: 0, kcal: 2800 }) })));
    render(<TargetView />);
    await ready();
    expect(how()).toBe("Wat je verbrandt, plus je training.");
    expect(rows()[1]).toEqual(["Gewicht houden", "0 kcal"]);
    expect(screen.queryByTestId("target-medical")).toBeNull();
  });

  it("not chosen (direction null): the HOLD row plus 'tot je kiest: afvallen, houden of aankomen'; the door says 'Nog niet gekozen'", async () => {
    serve(routes({ "GET /api/coach/profile": json(profile({ weightDirection: null, weightPaceKgPerWeek: 0 })) }, day({ target: target({ direction: null, paceKgPerWeek: 0, deficitKcal: 0, kcal: 2800 }) })));
    render(<TargetView />);
    await ready();
    expect(how()).toBe("Wat je verbrandt, plus je training.");
    expect(rows()[1]).toEqual(["Gewicht houden", "0 kcal", "tot je kiest: afvallen, houden of aankomen"]);
    await waitFor(() => expect(plain(screen.getByRole("link", { name: /Afvallen of aankomen/ }).textContent)).toBe("Afvallen of aankomenNog niet gekozen"));
  });

  it("goal reached (LOSE or GAIN with no deficit and no surplus): 'Streefgewicht bereikt', 0 kcal, the HOLD how-line", async () => {
    for (const direction of ["LOSE", "GAIN"] as const) {
      serve(routes({}, day({ target: target({ direction, deficitKcal: 0, surplusKcal: 0, kcal: 2800 }) })));
      const { unmount } = render(<TargetView />);
      await ready();
      expect(rows()[1]).toEqual(["Streefgewicht bereikt", "0 kcal"]);
      expect(how()).toBe("Wat je verbrandt, plus je training.");
      unmount();
    }
  });

  it("an older server without the F23 fields: a deficit reads as LOSE with the profile pace, the ledger adds up; none reads as HOLD", async () => {
    const old = target();
    delete old.direction;
    delete old.paceKgPerWeek;
    delete old.surplusKcal;
    delete old.paceCap;
    serve(routes({ "GET /api/coach/profile": json(profile({ weightPaceKgPerWeek: 0.75 })) }, day({ target: old })));
    const { unmount } = render(<TargetView />);
    await ready();
    await waitFor(() => expect(rows()[1]).toEqual(["Afvallen, 0,75 kg per week", "− 550 kcal"]));
    expect(rows().map((r) => r[1]).slice(0, 5)).toEqual(["2.600 kcal", "− 550 kcal", "+ 200 kcal", "2.250 kcal", "144 g"]);
    unmount();
    serve(routes({}, day({ target: { ...old, deficitKcal: 0, kcal: 2800 } })));
    render(<TargetView />);
    await ready();
    expect(rows()[1]).toEqual(["Gewicht houden", "0 kcal"]);
  });

  it("the floor row counts the surplus: kcal - (E - deficit - spread + surplus + training)", async () => {
    serve(routes({}, day({ target: { ...GAIN, expenditureKcal: 1700, trainingAdjustKcal: 0, surplusKcal: 440, floorApplied: true, paceCap: null, kcal: 2200 } })));
    render(<TargetView />);
    await ready();
    expect(rows().find((r) => r[0] === "Ondergrens")?.[1]).toBe("+ 60 kcal");
  });

  it("while the profile has not answered (or fails) the door shows no value; the ledger is complete", async () => {
    serve(routes({ "GET /api/coach/profile": problem(500, "X") }));
    render(<TargetView />);
    await ready();
    await waitFor(() => expect(screen.getByRole("link", { name: /Afvallen of aankomen/ })).toBeInTheDocument());
    expect(rows()[1][0]).toBe("Afvallen, 0,5 kg per week");
    expect(plain(screen.getByRole("link", { name: /Afvallen of aankomen/ }).textContent)).toBe("Afvallen of aankomen");
  });

  it("without a goal weight the protein note speaks of your weight; with a Garmin goal it speaks of the goal", async () => {
    serve(routes({ "GET /api/coach/profile": json(profile({ weightGoalKg: null })), "GET /api/weight": json(weight({ goalKg: null, goalSource: null })) }));
    const { unmount } = render(<TargetView />);
    await ready();
    await waitFor(() => expect(rows()[4][2]).toBe("1,8 g per kilo van je gewicht"));
    unmount();
    serve(routes({ "GET /api/coach/profile": json(profile({ weightGoalKg: null })), "GET /api/weight": json(weight({ goalKg: 78, goalSource: "GARMIN" })) }));
    render(<TargetView />);
    await ready();
    await waitFor(() => expect(rows()[4][2]).toBe("1,8 g per kilo van je streefgewicht"));
  });

  it("target.medical (ADR 0022 F17.2) stands under the ledger when the target has a deficit, and is gone at 'Gewicht houden'", async () => {
    serve(routes());
    const { unmount } = render(<TargetView />);
    await ready();
    expect(screen.getByTestId("target-medical")).toHaveTextContent(
      "Heb je een aandoening of gebruik je medicijnen, bijvoorbeeld voor diabetes? Overleg dan eerst met je huisarts hoe snel je afvalt.",
    );
    unmount();
    serve(routes({ "GET /api/coach/profile": json(profile({ weightPaceKgPerWeek: 0 })) }, day({ target: target({ deficitKcal: 0, direction: "HOLD", paceKgPerWeek: 0 }) })));
    render(<TargetView />);
    await ready();
    expect(screen.getByRole("list", { name: "Dagdoel" })).toHaveTextContent("Gewicht houden");
    expect(screen.queryByTestId("target-medical")).toBeNull();
  });

  it("protein null (no goal and no weigh-in, F7.3) is an em dash, never 0", async () => {
    serve(routes({}, day({ target: target({ proteinG: null }) })));
    render(<TargetView />);
    await ready();
    expect(rows()[4][1]).toBe("—");
  });

  it("NONE: the lede says there is no target yet and why, there is no ledger and no invented number, the history still shows", async () => {
    serve(routes({ [HISTORY]: json(history(56, (i) => ({ complete: i >= 51, weightAvg7Kg: i === 28 ? null : 86 }))) }, emptyDay({ target: null, remaining: null })));
    const { container } = render(<TargetView />);
    expect((await ready()).textContent).toBe("Nog geen dagdoel.");
    expect(screen.getByText(/^Daarvoor moeten we weten wat je verbrandt:/)).toBeInTheDocument();
    expect(container.querySelector(".ft-ledger")).toBeNull();
    await learned();
    expect(screen.getByText("Na 14 volledig bijgehouden dagen in 4 weken leren we hoeveel je echt verbrandt uit wat je eet en hoe je gewicht verandert. Nu: 5 van 14.")).toBeInTheDocument();
    expect(screen.getByText(/^Een dag telt als volledig als je minstens de helft hebt opgeschreven van wat je die dag verbrandde of meestal verbrandt, of als je zelf aangeeft dat alles erin staat\. Geef je aan dat er iets ontbreekt, dan telt hij niet mee\.$/)).toBeInTheDocument();
    expect(screen.queryByText(WEIGHT_LINE)).toBeNull();
    expect(screen.queryByText(/^Lager dan je ondergrens/)).toBeNull();
    expect(container.querySelector(".ft-dot")).not.toBeNull();
  });

  it.each([
    ["OK", { state: "OK", weighIns: 5 } as const, false],
    ["a missing field (older server)", undefined, false],
    ["SPARSE", { state: "SPARSE", weighIns: 1 } as const, true],
    ["NOISY", { state: "NOISY", weighIns: 9 } as const, true],
  ])("the weight line follows the grip, not the history ends: %s", async (_name, weightGrip, shown) => {
    // the history lacks a weight at the window end on purpose: the old trigger must not matter any more
    serve(routes({ [HISTORY]: json(history(56, (i) => (i === 55 ? { weightAvg7Kg: null } : {}))) }, day({ target: target({ weightGrip }) })));
    render(<TargetView />);
    await learned();
    if (shown) expect(await screen.findByText(WEIGHT_LINE)).toBeInTheDocument();
    else expect(screen.queryByText(WEIGHT_LINE)).toBeNull();
  });

  it("ADAPTIVE with a grip that is not OK: 'Geleerd uit eerdere weken' replaces the n-days line, the weight line and grip line show", async () => {
    serve(routes({}, day({ target: target({ source: "ADAPTIVE", weightGrip: { state: "SPARSE", weighIns: 3 } }) })));
    render(<TargetView />);
    await learned();
    expect(await screen.findByText(KEPT_LINE)).toBeInTheDocument();
    expect(screen.queryByText(/^Geleerd uit \d+ volledig/)).toBeNull();
    expect(screen.getByText(WEIGHT_LINE)).toBeInTheDocument();
    expect(screen.getByText(SPARSE_LINE)).toBeInTheDocument();
    expect(document.body.textContent?.match(/een keer per week/g)).toHaveLength(1); // #281: the advice is said once
  });

  it.each([
    ["OK", { state: "OK", weighIns: 5 } as const],
    ["a missing field", undefined],
  ])("ADAPTIVE with grip %s keeps the n-days line and has no KEPT line", async (_name, weightGrip) => {
    serve(routes({}, day({ target: target({ source: "ADAPTIVE", weightGrip }) })));
    render(<TargetView />);
    await learned();
    expect(await screen.findByText(/^Geleerd uit \d+ volledig bijgehouden dagen/)).toBeInTheDocument();
    expect(screen.queryByText(KEPT_LINE)).toBeNull();
  });

  it("GARMIN source with a grip that is not OK never says KEPT", async () => {
    serve(routes({}, day({ target: target({ source: "GARMIN", weightGrip: { state: "NOISY", weighIns: 9 } }) })));
    render(<TargetView />);
    await learned();
    expect(screen.queryByText(KEPT_LINE)).toBeNull();
    expect(await screen.findByText(NOISY_LINE)).toBeInTheDocument();
  });

  it("an unknown grip state from a newer server shows no grip line, no KEPT and no weight line", async () => {
    serve(routes({}, day({ target: target({ source: "ADAPTIVE", weightGrip: { state: "WOBBLY" as "NOISY", weighIns: 2 } }) })));
    render(<TargetView />);
    await learned();
    expect(await screen.findByText(/^Geleerd uit \d+ volledig bijgehouden dagen/)).toBeInTheDocument();
    expect(document.querySelector(".ft-grip")).toBeNull();
    expect(screen.queryByText(KEPT_LINE)).toBeNull();
    expect(screen.queryByText(WEIGHT_LINE)).toBeNull();
  });

  it.each([
    ["SPARSE", { state: "SPARSE", weighIns: 1 } as const, SPARSE_LINE, NOISY_LINE],
    ["NOISY", { state: "NOISY", weighIns: 9 } as const, NOISY_LINE, SPARSE_LINE],
  ])("weight grip %s: its one line shows in 'Zo leert het', the other does not", async (_name, weightGrip, shown, hidden) => {
    serve(routes({}, day({ target: target({ weightGrip }) })));
    render(<TargetView />);
    await learned();
    expect(await screen.findByText(shown)).toBeInTheDocument();
    expect(screen.queryByText(hidden)).toBeNull();
    expect(document.querySelectorAll(".ft-grip")).toHaveLength(1);
  });

  it.each([
    ["SHORT", { state: "SPARSE", weighIns: 6, reason: "SHORT" } as const, SHORT_LINE, SPARSE_LINE],
    ["FEW", { state: "SPARSE", weighIns: 1, reason: "FEW" } as const, SPARSE_LINE, SHORT_LINE],
    ["no reason (older server)", { state: "SPARSE", weighIns: 1 } as const, SPARSE_LINE, SHORT_LINE],
    ["null", { state: "SPARSE", weighIns: 1, reason: null } as const, SPARSE_LINE, SHORT_LINE],
    ["a word the client does not know", { state: "SPARSE", weighIns: 1, reason: "LATER" } as const, SPARSE_LINE, SHORT_LINE],
  ])("ADR 0048 R16: SPARSE with reason %s says why", async (_name, weightGrip, shown, hidden) => {
    serve(routes({}, day({ target: target({ weightGrip }) })));
    render(<TargetView />);
    await learned();
    expect(await screen.findByText(shown)).toBeInTheDocument();
    expect(screen.queryByText(hidden)).toBeNull();
    expect(document.querySelectorAll(".ft-grip")).toHaveLength(1);
  });

  it("a reason on a grip that is not SPARSE changes nothing", async () => {
    serve(routes({}, day({ target: target({ weightGrip: { state: "NOISY", weighIns: 9, reason: "SHORT" } }) })));
    render(<TargetView />);
    await learned();
    expect(await screen.findByText(NOISY_LINE)).toBeInTheDocument();
    expect(screen.queryByText(SHORT_LINE)).toBeNull();
  });

  it.each([
    ["OK", { weightGrip: { state: "OK", weighIns: 5 } } as const],
    ["a missing field (older server)", {}],
  ])("weight grip %s: no grip line", async (_name, over) => {
    serve(routes({}, day({ target: target(over) })));
    render(<TargetView />);
    await learned();
    expect(screen.queryByText(SPARSE_LINE)).toBeNull();
    expect(screen.queryByText(NOISY_LINE)).toBeNull();
    expect(document.querySelector(".ft-grip")).toBeNull();
  });

  it("the door 'Afvallen of aankomen' shows the direction with its pace and opens Settings > Coach at the direction control; the disclaimer comes last", async () => {
    serve(routes({ "GET /api/coach/profile": json(profile({ weightDirection: "LOSE", weightPaceKgPerWeek: 0.5 })) }));
    render(<TargetView />);
    await ready();
    const door = await screen.findByRole("link", { name: /Afvallen of aankomen/ });
    expect(door).toHaveAttribute("href", "/settings/coach?edit=pace");
    await waitFor(() => expect(plain(door.textContent)).toBe("Afvallen of aankomenAfvallen, 0,5 kg per week"));
    expect(screen.getByText("Je dagdoel is een schatting om op te sturen, geen voorschrift.")).toBeInTheDocument();
    expect(document.querySelector(".ft-page")?.lastElementChild).toHaveTextContent("Je dagdoel is een schatting");
  });
});

describe("Dagdoel: states", () => {
  it("loads with band blocks (lede, ledger rows, chart 132, weight 72) and the eyebrow already there", async () => {
    serve(routes());
    const { container } = render(<TargetView />);
    expect(container.querySelector("[data-state=loading]")).not.toBeNull();
    expect(screen.getByText("Dagdoel")).toBeInTheDocument();
    expect(container.querySelectorAll(".ft-skel-row")).toHaveLength(5);
    await ready();
  });

  it("an error answer says 'Je dagdoel kon niet geladen worden.' with a retry that reads again", async () => {
    serve({ "GET /api/food": problem(500, "X") });
    render(<TargetView />);
    expect(await screen.findByRole("alert")).toHaveTextContent("Je dagdoel kon niet geladen worden.");
    serve(routes());
    await userEvent.click(screen.getByRole("button", { name: "Probeer opnieuw" }));
    expect(await ready()).toHaveTextContent("2.250");
  });

  it("an unreachable backend is the shared unreachable sentence", async () => {
    serve({ "GET /api/food": new Error("down") });
    render(<TargetView />);
    expect(await screen.findByRole("alert")).toHaveTextContent(/niet bereikbaar|bereiken/i);
  });

  it("a failed history read says so in the chart area only; the ledger stays", async () => {
    serve(routes({ [HISTORY]: problem(500, "X") }));
    const { container } = render(<TargetView />);
    await ready();
    expect(await screen.findByText("De laatste 8 weken konden niet geladen worden.")).toBeInTheDocument();
    expect(container.querySelector(".ft-ledger")).not.toBeNull();
  });

  it("from 940 the page is two columns: ledger and history left, 'Zo leert het', the door and the disclaimer right", async () => {
    pageWidth(1200);
    serve(routes());
    const { container } = render(<TargetView />);
    await ready();
    const left = container.querySelector(".fd-left") as HTMLElement;
    const right = container.querySelector(".ft-right") as HTMLElement;
    expect(left.querySelector(".ft-ledger")).not.toBeNull();
    expect(left.querySelector(".ft-history")).not.toBeNull();
    expect(right.querySelector(".ft-learn")).not.toBeNull();
    expect(right.querySelector(".ft-door")).not.toBeNull();
  });
});

describe("Dagdoel: the 8-week history (food.md 9)", () => {
  const chart = () => document.querySelector(".ft-chart") as HTMLElement;

  it("complete days are ink dots on the day's target dash, incomplete days sit hollow in the lane under the baseline, never at their value", async () => {
    serve(routes());
    render(<TargetView />);
    await ready();
    await waitFor(() => expect(document.querySelector(".ft-dot")).not.toBeNull());
    // history(56): every 6th day (10) is incomplete, the other 46 are complete
    expect(chart().querySelectorAll(".ft-dot")).toHaveLength(46);
    expect(chart().querySelectorAll(".ft-hollow")).toHaveLength(10);
    expect(chart().querySelectorAll(".ft-dash")).toHaveLength(56);
    const baseline = Number(chart().querySelector(".ft-base")?.getAttribute("y1"));
    for (const c of Array.from(chart().querySelectorAll(".ft-hollow"))) expect(Number(c.getAttribute("cy"))).toBeGreaterThan(baseline);
    for (const c of Array.from(chart().querySelectorAll(".ft-dot"))) expect(Number(c.getAttribute("cy"))).toBeLessThan(baseline);
    expect(chart().querySelector(".ft-exp")).not.toBeNull();
  });

  it("an incomplete day's intake is never drawn as a dot at its value", async () => {
    serve(routes({ [HISTORY]: json(history(56, (i) => (i === 40 ? { complete: false, intakeKcal: 600 } : {}))) }));
    render(<TargetView />);
    await ready();
    await waitFor(() => expect(document.querySelector(".ft-dot")).not.toBeNull());
    // 600 kcal would be far below every dot; no dot sits below the plot
    const baseline = Number(chart().querySelector(".ft-base")?.getAttribute("y1"));
    for (const c of Array.from(chart().querySelectorAll(".ft-dot"))) expect(Number(c.getAttribute("cy"))).toBeLessThan(baseline);
  });

  it("today is not plotted (it is still running)", async () => {
    const h = history(56);
    serve(routes({ [HISTORY]: json({ days: [...h.days, { ...h.days[55], date: TODAY, complete: true }] }) }));
    render(<TargetView />);
    await ready();
    await waitFor(() => expect(document.querySelector(".ft-dot")).not.toBeNull());
    expect(chart().querySelectorAll(".ft-dash")).toHaveLength(56);
  });

  it("ONE end label, the expenditure ('verbruik 2.560', HTML at the last value) plus the lane label; no 'doel' label; the chart text is never SVG <text> (M5)", async () => {
    serve(routes());
    render(<TargetView />);
    await ready();
    await waitFor(() => expect(document.querySelector(".ft-end")).not.toBeNull());
    expect(Array.from(chart().querySelectorAll(":scope > .ft-plot .ft-end")).map((e) => plain(e.textContent))).toEqual(["gem. verbrand 2.600", "niet volledig"]);
    // B21 (D81 §2): an average is labelled as one, and the label wraps between name and number instead of being cut
    const end = chart().querySelector(":scope > .ft-plot .ft-end") as HTMLElement;
    expect(Array.from(end.querySelectorAll(".ft-end-part")).map((p) => plain(p.textContent))).toEqual(["gem. verbrand", "2.600"]);
    expect(chart().querySelector("svg text")).toBeNull();
    const tops = Array.from(chart().querySelectorAll(".ft-end")).map((e) => parseFloat((e as HTMLElement).style.top)).sort((a, b) => a - b);
    for (let i = 1; i < tops.length; i++) expect(tops[i] - tops[i - 1]).toBeGreaterThanOrEqual(14);
  });

  it("axis: first date, middle date, 'vandaag'; key: gegeten, volledige dag / doel / verbruik", async () => {
    serve(routes());
    render(<TargetView />);
    await ready();
    await waitFor(() => expect(document.querySelector(".ft-axis")).not.toBeNull());
    const axis = Array.from(document.querySelectorAll(".ft-axis span")).map((s) => s.textContent);
    expect(axis).toHaveLength(3);
    expect(axis[2]).toBe("vandaag");
    expect(plain(document.querySelector(".ft-key")?.textContent).trim().replace(/\s+/g, " ")).toBe("gegeten, volledige dag dagdoel verbrand (gemiddelde)");
  });

  it("M5: the expenditure is ONE continuous step line (no dash pattern), the target is a dash per day; the key glyphs have their own classes", async () => {
    serve(routes());
    render(<TargetView />);
    await ready();
    await waitFor(() => expect(document.querySelector(".ft-exp")).not.toBeNull());
    const exp = chart().querySelector(".ft-exp") as SVGPathElement;
    expect(exp.getAttribute("stroke-dasharray")).toBeNull();
    expect(exp.getAttribute("d")).toMatch(/^M[\d.]+,[\d.]+ H[\d.]+ V/);
    expect(chart().querySelectorAll(".ft-dash")).toHaveLength(56);
    expect(chart().querySelector(".ft-k-dash")).not.toBeNull();
    expect(chart().querySelector(".ft-k-exp")).not.toBeNull();
  });

  it("M5: the key lists only the series that are drawn (no target in the 56 days: no 'doel')", async () => {
    serve(routes({ [HISTORY]: json(history(56, () => ({ targetKcal: null }))) }));
    render(<TargetView />);
    await ready();
    await waitFor(() => expect(document.querySelector(".ft-key")).not.toBeNull());
    expect(plain(document.querySelector(".ft-key")?.textContent).trim().replace(/\s+/g, " ")).toBe("gegeten, volledige dag verbrand (gemiddelde)");
    expect(chart().querySelectorAll(".ft-dash")).toHaveLength(0);
  });

  it("M5: no reference series in the 56 days (no target, no expenditure): no plot 1 and no key, the weight plot stays", async () => {
    serve(routes({ [HISTORY]: json(history(56, () => ({ targetKcal: null, expenditureKcal: null, source: "NONE" }))) }));
    render(<TargetView />);
    await ready();
    await waitFor(() => expect(document.querySelector(".ft-weight")).not.toBeNull());
    expect(chart().querySelector(".ft-dot")).toBeNull();
    expect(chart().querySelector(".ft-key")).toBeNull();
    expect(screen.queryByText("Te weinig volledige dagen voor een grafiek.")).toBeNull();
  });

  it("M5: no reference series AND no weight plot: the section says 'Te weinig volledige dagen voor een grafiek.'", async () => {
    serve(routes({ [HISTORY]: json(history(56, () => ({ targetKcal: null, expenditureKcal: null, weightAvg7Kg: null, source: "NONE" }))) }));
    render(<TargetView />);
    await ready();
    expect(await screen.findByText("Te weinig volledige dagen voor een grafiek.")).toBeInTheDocument();
  });

  it("the weekly spoken list never reads a dash: weeks without a target are left out", async () => {
    serve(routes({ [HISTORY]: json(history(56, () => ({ targetKcal: null }))) }));
    render(<TargetView />);
    await ready();
    await waitFor(() => expect(document.querySelector(".ft-chart")).not.toBeNull());
    expect(chart().querySelector("ul.ui-sr")?.textContent).not.toMatch(/—/);
  });

  it("weight is a second plot on the same x positions with its end label; the plots are aria-hidden and a hidden list names each of the 8 weeks", async () => {
    serve(routes());
    render(<TargetView />);
    await ready();
    await waitFor(() => expect(document.querySelector(".ft-weight")).not.toBeNull());
    expect(plain(document.querySelector(".ft-weight .ft-end")?.textContent)).toMatch(/^gem\. 84,\d kg$/);
    expect(plain(document.querySelector(".ft-weightcap")?.textContent)).toBe("gewicht (7-daggemiddelde)");
    // ADR 0038 F7: the key is the line's own stroke, not a dash character
    expect(document.querySelector(".ft-weightcap svg line")).toHaveClass("wk-avg");
    for (const svg of Array.from(chart().querySelectorAll("svg"))) expect(svg).toHaveAttribute("aria-hidden", "true");
    const list = Array.from(chart().querySelectorAll("ul.ui-sr > li")).map((li) => plain(li.textContent));
    expect(list.length).toBeGreaterThanOrEqual(8);
    expect(list[1]).toMatch(/^Week \d+: gemiddeld \d[\d.]* kcal gegeten, volledige dagen: \d, dagdoel gemiddeld 2\.250 kcal\.$/);
  });

  it("a week without a complete day is spoken as such", async () => {
    serve(routes({ [HISTORY]: json(history(56, (i) => (i >= 7 && i < 14 ? { complete: false } : {}))) }));
    render(<TargetView />);
    await ready();
    await waitFor(() => expect(document.querySelector("ul.ui-sr")).not.toBeNull());
    expect(Array.from(document.querySelectorAll(".ft-chart ul.ui-sr > li")).map((li) => li.textContent).some((t) => /^Week \d+: geen volledige dagen\.$/.test(t ?? ""))).toBe(true);
  });

  it("fewer than 3 complete days: the words instead of a plot (weight can still show)", async () => {
    serve(routes({ [HISTORY]: json(history(56, (i) => ({ complete: i >= 54 }))) }));
    render(<TargetView />);
    await ready();
    expect(await screen.findByText("Te weinig volledige dagen voor een grafiek.")).toBeInTheDocument();
    expect(chart().querySelector(".ft-dot")).toBeNull();
    expect(chart().querySelector(".ft-weight")).not.toBeNull();
  });

  it("fewer than 3 weight points: no weight plot", async () => {
    serve(routes({ [HISTORY]: json(history(56, (i) => ({ weightAvg7Kg: i >= 54 ? 85 : null }))) }));
    render(<TargetView />);
    await ready();
    await waitFor(() => expect(document.querySelector(".ft-dot")).not.toBeNull());
    expect(chart().querySelector(".ft-weight")).toBeNull();
  });

  it("no hue and no verdict marks: the chart's classes carry no state colour", async () => {
    serve(routes());
    render(<TargetView />);
    await ready();
    await waitFor(() => expect(document.querySelector(".ft-dot")).not.toBeNull());
    expect(chart().querySelector("[class*=over], [class*=under], [class*=good], [class*=bad], [stroke], [fill]")).toBeNull();
  });
});
