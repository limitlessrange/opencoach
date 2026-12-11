// ADR 0022 F22 / design D76 (B5): the carb parts on Vandaag, the Eten day line and the Dagdoel ledger, per state.
import { act, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { TargetView } from "@/components/food/TargetView";
import { foodFitRow } from "@/components/food/foodRow";
import { TodayView } from "@/components/status/TodayView";
import type { CarbTarget, FoodTarget } from "@/lib/api";
import { macroLine, plainText, rowParts, rowValue } from "@/lib/food";
import { makeF } from "@/lib/foodWords";
import { dictionaries, setActiveLang } from "@/lib/i18n";
import * as s from "../fixtures/status";
import { profile, weight } from "../week/fixtures";
import { json, nextWeek, serve, weekResponse, type Routes } from "../week/fixtures";
import { day, emptyDay, history, plain, target } from "./fixtures";

vi.mock("next/navigation", () => ({ useRouter: () => ({ replace: vi.fn(), push: vi.fn() }), usePathname: () => "/", useSearchParams: () => new URLSearchParams() }));

beforeEach(() => setActiveLang("nl"));
afterEach(() => vi.restoreAllMocks());

const f = makeF(dictionaries.nl);
const carbs = (over: Partial<CarbTarget> = {}): CarbTarget => ({ g: 345, gPerKg: 7, guideG: 630, capped: false, dayClass: "LONG", refKg: "WEIGHT", ...over });
const on = (over: Partial<FoodTarget> = {}): FoodTarget => target({ carbGuide: "ON", carbs: carbs(), carbsNone: null, trainingMinutes: 210, longSpreadKcal: 0, ...over });
const carbDay = (over = {}) => day({ target: on(), remaining: { kcal: 820, proteinG: 48, carbsG: 210 }, ...over });

describe("the Vandaag row parts (D76)", () => {
  it("ON, kcal left: kcal, protein and carbs parts, the carb part 'nog 210 g koolhydraten'", () => {
    expect(rowParts(f, carbDay()).map(plainText)).toEqual(["Nog 820 kcal", "nog 48 g eiwit", "nog 210 g koolhydraten"]);
    expect(plainText(rowValue(f, carbDay()))).toBe("Nog 820 kcal · nog 48 g eiwit · nog 210 g koolhydraten");
  });
  it("carbs eaten up (remaining.carbsG <= 0) says 'genoeg koolhydraten'", () => {
    expect(rowParts(f, carbDay({ remaining: { kcal: 820, proteinG: 48, carbsG: 0 } })).map(plainText)).toEqual(["Nog 820 kcal", "nog 48 g eiwit", "genoeg koolhydraten"]);
  });
  it("a rounded 0 g left (0.3 g) says 'genoeg', never 'nog 0 g'", () => {
    expect(rowParts(f, carbDay({ remaining: { kcal: 820, proteinG: 0.3, carbsG: 0.3 } })).map(plainText)).toEqual(["Nog 820 kcal", "genoeg eiwit", "genoeg koolhydraten"]);
    expect(rowParts(f, carbDay({ remaining: { kcal: 820, proteinG: 0.6, carbsG: 0.6 } })).map(plainText)).toEqual(["Nog 820 kcal", "nog 1 g eiwit", "nog 1 g koolhydraten"]);
  });
  it("remaining.kcal <= 0 leaves the carb part out, however many carbs remain", () => {
    expect(rowParts(f, carbDay({ remaining: { kcal: -190, proteinG: -2, carbsG: 90 } })).map(plainText)).toEqual(["190 kcal boven je doel", "genoeg eiwit"]);
    expect(rowParts(f, carbDay({ remaining: { kcal: 0, proteinG: 4, carbsG: 90 } })).map(plainText)).toEqual(["Op je dagdoel", "nog 4 g eiwit"]);
  });
  it("nothing logged: the carb target '345 g koolhydraten'", () => {
    expect(rowParts(f, emptyDay({ target: on() })).map(plainText)).toEqual(["Doel 2.250 kcal", "144 g eiwit", "345 g koolhydraten"]);
  });
  it("a null remaining.carbsG (intake states no carbs), OFF, OFFER and an older server (no field) all have no carb part", () => {
    expect(rowParts(f, carbDay({ remaining: { kcal: 820, proteinG: 48, carbsG: null } }))).toHaveLength(2);
    expect(rowParts(f, day({ target: target({ carbGuide: "OFF", carbs: null }), remaining: { kcal: 820, proteinG: 48, carbsG: null } }))).toHaveLength(2);
    expect(rowParts(f, day({ target: target({ carbGuide: "OFFER", carbs: null }) }))).toHaveLength(2);
    expect(rowParts(f, day())).toHaveLength(2);
  });
  it("English", () => {
    setActiveLang("en");
    expect(plainText(rowValue(makeF(dictionaries.en), carbDay()))).toBe("820 kcal left · 48 g protein to go · 210 g carbs to go");
  });
  it("the row is inline-block parts with the separator at the end of the part before it, 'nog 210 g' on no-break spaces, and a spoken form joined with commas", () => {
    const row = foodFitRow(f, { kind: "ready", day: carbDay() } as never);
    expect(row.rich).toEqual([{ ib: "Nog 820 kcal · " }, { ib: "nog 48 g eiwit · " }, { ib: "nog 210 g koolhydraten" }]);
    expect(row.spoken).toBe("Nog 820 kcal, nog 48 g eiwit, nog 210 g koolhydraten");
  });
});

describe("the Vandaag row in the page", () => {
  const today = (extra: Routes = {}): Routes => ({
    "GET /api/status": json(s.morning),
    "GET /api/home": json(s.homeFor(s.morning)),
    "GET /api/week": json(weekResponse()),
    "GET /api/week?week=2026-W50": json(nextWeek()),
    ...extra,
  });
  it("renders each part as an inline-block and names the link with the spoken form", async () => {
    serve(today({ "GET /api/food": json(carbDay()) }));
    const { container } = render(<TodayView />);
    await screen.findByRole("heading", { level: 1 });
    await waitFor(() => expect(container.querySelectorAll(".v5-tiles .v3-ib")).toHaveLength(3));
    const link = within(container.querySelector(".v5-tiles") as HTMLElement).getByRole("link", { name: "Nog 820 kcal, nog 48 g eiwit, nog 210 g koolhydraten" });
    expect(link).toHaveAttribute("href", "/food");
    expect(plain(link.textContent)).toBe("Nog 820 kcal · nog 48 g eiwit · nog 210 g koolhydraten");
  });
});

describe("the Eten day line (D76)", () => {
  it("'x van y g' for carbs with a carb target, protein stays first", () => {
    expect(macroLine(f, carbDay())).toBe("Eiwit 96 van 144 g · koolhydraten 150 van 345 g · vet 48 g");
  });
  it("without a carb target the carbs are 'koolhydraten x g' as before", () => {
    expect(macroLine(f, day())).toBe("Eiwit 96 van 144 g · koolhydraten 150 g · vet 48 g");
  });
  it("nothing logged: 'Eiwitdoel y g · koolhydratendoel y g'", () => {
    expect(macroLine(f, emptyDay({ target: on() }))).toBe("Eiwitdoel 144 g · koolhydratendoel 345 g");
    expect(macroLine(f, emptyDay())).toBe("Eiwitdoel 144 g");
  });
});

describe("Dagdoel: the carb rows (D76)", () => {
  const HISTORY = "GET /api/food/target/history?weeks=8";
  const open = async (d = carbDay(), extra: Routes = {}) => {
    serve({ "GET /api/food": json(d), [HISTORY]: json(history()), "GET /api/coach/profile": json(profile()), "GET /api/weight": json(weight({ goalKg: 80, goalSource: "PROFILE" })), ...extra });
    render(<TargetView />);
    await screen.findByRole("heading", { level: 1 });
    await act(async () => {
      await new Promise((r) => setTimeout(r, 30));
    });
  };
  const rows = () => Array.from(document.querySelectorAll(".ft-row")).map((r) => Array.from(r.children).map((c) => plain(c.textContent)));

  it("ON: a carb row after Eiwit with the g-per-kilo note and the training minutes note; the doctor line sits under the panel", async () => {
    await open();
    const r = rows();
    expect(r[r.length - 2][0]).toBe("Eiwit");
    expect(r[r.length - 1]).toEqual(["Koolhydraten", "345 g", "7 g per kilo van je gewicht op een dag met een lange training"]);
    expect(r.find((x) => x[0] === "Je training vandaag")).toEqual(["Je training vandaag", "+ 200 kcal", "210 min, gepland of gedaan"]);
    expect(screen.getByTestId("carbs-medical")).toHaveTextContent("Heb je diabetes of gebruik je medicijnen voor je bloedsuiker? Bespreek deze hoeveelheden dan eerst met je arts of diabetesverpleegkundige.");
  });
  it("ON, goal weight as the reference: the streefgewicht note and a g-per-kilo with a decimal", async () => {
    await open(carbDay({ target: on({ carbs: carbs({ refKg: "GOAL", gPerKg: 5.5, dayClass: "MODERATE" }) }) }));
    expect(rows()[rows().length - 1][2]).toBe("5,5 g per kilo van je streefgewicht op een gewone trainingsdag");
  });
  it("ON, capped: the second foot line names the uncapped grams", async () => {
    await open(carbDay({ target: on({ carbs: carbs({ capped: true }) }) }));
    expect(rows()[rows().length - 1]).toEqual(["Koolhydraten", "345 g", "7 g per kilo van je gewicht op een dag met een lange training", "minder dan de 630 g voor deze dag, zodat het binnen je dagdoel past"]);
  });
  it("ON, not capped: no capped line", async () => {
    await open();
    expect(rows()[rows().length - 1]).toHaveLength(3);
  });
  it.each([
    ["NO_WEIGHT", "Daarvoor is je gewicht nodig."],
    ["NO_ROOM", "Je dagdoel laat vandaag te weinig ruimte voor een richtlijn."],
  ] as const)("ON with %s: an empty value and the note says why; no doctor line without an amount", async (none, note) => {
    await open(carbDay({ target: on({ carbs: null, carbsNone: none }) }));
    expect(rows()[rows().length - 1]).toEqual(["Koolhydraten", "", note]);
    expect(screen.queryByTestId("carbs-medical")).toBeNull();
  });
  it("OFFER: no carb row, no doctor line; a door after 'Afvallen of aankomen' opens the coach form at the switch, value 'Uit'", async () => {
    await open(carbDay({ target: target({ carbGuide: "OFFER", carbs: null, trainingMinutes: 45 }) }));
    expect(rows().find((x) => x[0] === "Koolhydraten")).toBeUndefined();
    expect(screen.queryByTestId("carbs-medical")).toBeNull();
    const pace = await screen.findByRole("link", { name: /Afvallen of aankomen/ });
    const door = screen.getByRole("link", { name: /Koolhydraten voor je training/ });
    expect(door).toHaveAttribute("href", "/settings/coach?edit=carbs");
    expect(pace.compareDocumentPosition(door) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(plain(door.textContent)).toBe("Koolhydraten voor je trainingGrammen per dag en rond lange trainingenUit");
  });
  it("OFF and an older server: nothing of the carbs, no door", async () => {
    await open(day({ target: target({ carbGuide: "OFF", carbs: null }) }));
    expect(rows().find((x) => x[0] === "Koolhydraten")).toBeUndefined();
    expect(screen.queryByRole("link", { name: /Koolhydraten voor je training/ })).toBeNull();
    expect(screen.queryByTestId("carbs-medical")).toBeNull();
  });
  it("a spread row before the rule: '− 43 kcal', and the floor row subtracts it", async () => {
    await open(carbDay({ target: on({ expenditureKcal: 2600, deficitKcal: 550, longSpreadKcal: 43, trainingAdjustKcal: 983, kcal: 2990, floorApplied: false }) }));
    const names = rows().map((x) => x[0]);
    expect(names.indexOf("Lange trainingen, over de week verdeeld")).toBe(names.indexOf("Dagdoel") - 1);
    expect(rows()[names.indexOf("Dagdoel") - 1]).toEqual(["Lange trainingen, over de week verdeeld", "− 43 kcal", "zo klopt het over de hele week"]);
  });
  it("no spread row when longSpreadKcal is 0 or absent", async () => {
    await open();
    expect(rows().map((x) => x[0])).not.toContain("Lange trainingen, over de week verdeeld");
  });
});
