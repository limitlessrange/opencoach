// ADR 0036 sections 7-9, 12 (web): "Vet en spieren" on Gewicht, read from the committed contract fixtures
// (docs/adr/0036-fixtures/, made by the backend's shape test) and compared string for string.
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { act, render, screen } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { WeightView } from "@/components/weight/WeightView";
import type { Weight, WeightComposition, WeightDirection } from "@/lib/api";
import { setActiveLang } from "@/lib/i18n";
import { day, history, json, pageWidth, serve, type Routes } from "../food/fixtures";
import { plain, profile } from "../week/fixtures";

vi.mock("next/navigation", () => ({ useRouter: () => ({ push: vi.fn() }), usePathname: () => "/gewicht", useSearchParams: () => new URLSearchParams() }));

const DIR = resolve(__dirname, "../../../docs/adr/0036-fixtures");
const fixture = (name: string): Weight => JSON.parse(readFileSync(resolve(DIR, `${name}.json`), "utf8")) as Weight;
const withComp = (name: string, over: Partial<WeightComposition>): Weight => {
  const w = fixture(name);
  return { ...w, composition: { ...(w.composition as WeightComposition), ...over } };
};

beforeEach(() => {
  setActiveLang("nl");
  pageWidth(390);
});
afterEach(() => vi.restoreAllMocks());

async function show(w: Weight, direction: WeightDirection | null = "LOSE") {
  const routes: Routes = {
    "GET /api/weight": json(w),
    "GET /api/coach/profile": json(profile(direction === null ? { weightDirection: null, weightPaceKgPerWeek: 0.5 } : { weightDirection: direction })),
    "GET /api/food": json(day()),
    "GET /api/food/target/history?weeks=8": json(history()),
  };
  serve(routes);
  const view = render(<WeightView />);
  await screen.findByRole("heading", { level: 1, name: /^(Gewicht|Weight)$/ });
  await act(async () => {
    await new Promise((r) => setTimeout(r, 30));
  });
  return view;
}

const block = (c: HTMLElement) => c.querySelector<HTMLElement>(".gw-comp");
const lines = (c: HTMLElement) => [...(block(c)?.querySelectorAll(".gw-sent") ?? [])].map((e) => plain(e.textContent));
const spoken = (c: HTMLElement) => plain(block(c)?.querySelector(".ui-sr")?.textContent);
const foot = (c: HTMLElement) => plain(block(c)?.querySelector(".gw-source")?.textContent);
const NOTE = "Je weegschaal schat spieren via het vocht in je lichaam. Na krachttraining of veel koolhydraten telt extra vocht even als spier mee. Daarom kijken we naar de laatste 4 weken, niet naar één weegmoment.";

const fixture37 = (name: string): Weight => JSON.parse(readFileSync(resolve(__dirname, `../../../docs/adr/0037-fixtures/weight-charts-${name}.json`), "utf8")) as Weight;

describe("Gewicht: Vocht readout (ADR 0037 C13, section 7)", () => {
  it("dense: the water line follows the muscle line, and the spoken text ends with it", async () => {
    const { container } = await show(fixture37("dense"));
    const l = lines(container);
    expect(l.slice(-3)).toEqual(["Vet 18,4 kg (21,9%) · daalt 0,2 kg per week", "Spieren 34,8 kg · blijft gelijk", "Vocht 56,8%"]);
    expect(spoken(container)).toMatch(/ Spieren 34,8 kg, blijft gelijk\. Vocht 56,8%\. Vet −2,5 kg sinds 9 september\. Spieren −0,3 kg sinds 9 september\. Vocht \+1,3 procentpunt sinds 9 september\.$/);
    // the visible water line is a data line like the other two, hidden from screen readers
    expect(container.querySelectorAll(".gw-line")).toHaveLength(3);
    expect(container.querySelectorAll(".gw-line")[2]).toHaveAttribute("aria-hidden", "true");
  });

  it("no-water: neither a water line nor a water sentence", async () => {
    const { container } = await show(fixture37("no-water"));
    expect(lines(container).some((l) => l.startsWith("Vocht"))).toBe(false);
    expect(container.querySelectorAll(".gw-line")).toHaveLength(2);
    expect(spoken(container)).not.toContain("Vocht");
    // #183 (ADR 0036 D10): the steady sentence does not speak of water that nobody measured, on the screen and read aloud
    expect(lines(container)[0]).toMatch(/^Vet en spieren blijven gelijk\./);
    expect(spoken(container)).toMatch(/^Vet en spieren blijven gelijk\./);
    // ADR 0038 section 5: the changes are spoken, `same` as the second half of the sentence, long dates
    expect(spoken(container)).toMatch(/ Vet even hoog als op 20 oktober\. Spieren even hoog als op 20 oktober\.$/);
  });

  it("a steady week with a water measurement keeps the water in its sentence", async () => {
    const w = fixture37("no-water");
    const { container } = await show({ ...w, composition: { ...(w.composition as WeightComposition), waterPct: 55.1 } });
    expect(lines(container)[0]).toMatch(/^Vet, spieren en vocht blijven gelijk\./);
  });

  it("owner-sparse (UNCLEAR): the water line is there with the value only", async () => {
    const { container } = await show(fixture37("owner-sparse"));
    expect(lines(container)).toEqual(["Nog niet te zien hoe vet en spieren veranderen.", "Vet 24,7 kg (25,6%)", "Spieren 38,5 kg", "Vocht 52,5%"]);
    expect(spoken(container)).toBe(
      "Nog niet te zien hoe vet en spieren veranderen. Vet 24,7 kg (25,6%). Spieren 38,5 kg. Vocht 52,5%. Vet +1,1 kg sinds 14 september. Spieren +0,3 kg sinds 14 september. Vocht −0,5 procentpunt sinds 14 september.",
    );
  });

  it("English: 'Water 56.8%'", async () => {
    setActiveLang("en");
    const { container } = await show(fixture37("dense"));
    expect(lines(container).at(-1)).toBe("Water 56.8%");
  });
});

describe("Gewicht: Vet en spieren (ADR 0036)", () => {
  it("gain-mixed with LOSE: the sentence, the two lines, the spoken text and the foot", async () => {
    const { container } = await show(fixture("weight-composition-gain-mixed"));
    expect(screen.getByRole("heading", { level: 2, name: "Vet en spieren" })).toBeInTheDocument();
    expect(lines(container)).toEqual([
      "Wat je aankomt, is deels vet en deels spieren en vocht. Dat past niet bij afvallen.",
      "Vet 24,7 kg (25,6%) · stijgt 0,2 kg per week",
      "Spieren 38,4 kg · stijgt 0,1 kg per week",
    ]);
    expect(spoken(container)).toBe(
      "Wat je aankomt, is deels vet en deels spieren en vocht. Dat past niet bij afvallen. Vet 24,7 kg (25,6%), stijgt 0,2 kg per week. Spieren 38,4 kg, stijgt 0,1 kg per week. Vet +0,5 kg sinds 12 november. Spieren +0,4 kg sinds 12 november.",
    );
    // measured on the weigh-in's own day: the foot is the note alone
    expect(foot(container)).toBe(NOTE);
  });

  it("the dot is joined as no-break space, dot, plain space; kg stays with its number", async () => {
    const { container } = await show(fixture("weight-composition-gain-mixed"));
    const fat = container.querySelectorAll(".gw-line")[0]?.textContent ?? "";
    expect(fat).toContain(`${String.fromCharCode(0xa0)}· stijgt`);
    expect(fat).toContain(`24,7${String.fromCharCode(0xa0)}kg`);
  });

  it("the visible copies are hidden from screen readers; the heading and the foot are not, and the heading is not spoken", async () => {
    const { container } = await show(fixture("weight-composition-gain-mixed"));
    const b = block(container) as HTMLElement;
    for (const e of b.querySelectorAll(".gw-sent")) expect(e).toHaveAttribute("aria-hidden", "true");
    expect(b.querySelector("h2")).not.toHaveAttribute("aria-hidden");
    expect(b.querySelector(".gw-source")).not.toHaveAttribute("aria-hidden");
    expect(spoken(container)).not.toContain("Vet en spieren");
    expect(spoken(container)).not.toContain("weegschaal");
    expect(b).toHaveAttribute("aria-labelledby", "gw-comp-h");
  });

  it("gain-lean: a 0.0 change reads 'blijft gelijk', 0.15 rounds half up to 0,2", async () => {
    const { container } = await show(fixture("weight-composition-gain-lean"), "GAIN");
    expect(lines(container)).toEqual([
      "Wat je aankomt, is vooral spieren en vocht. Dat past bij aankomen.",
      "Vet 12,1 kg (16,5%) · blijft gelijk",
      "Spieren 33,5 kg · stijgt 0,2 kg per week",
    ]);
    expect(spoken(container)).toBe(
      "Wat je aankomt, is vooral spieren en vocht. Dat past bij aankomen. Vet 12,1 kg (16,5%), blijft gelijk. Spieren 33,5 kg, stijgt 0,2 kg per week. Vet even hoog als op 12 november. Spieren +0,5 kg sinds 12 november.",
    );
  });

  it("steady-fat-up with a falling muscle line uses 'daalt' with the absolute value", async () => {
    const { container } = await show(fixture("weight-composition-steady-fat-up"), "HOLD");
    expect(lines(container)).toEqual([
      "Je gewicht blijft gelijk, maar vet stijgt en spieren en vocht dalen. Dat past deels bij gewicht houden.",
      "Vet 18,7 kg (23,3%) · stijgt 0,2 kg per week",
      "Spieren 34,6 kg · daalt 0,1 kg per week",
    ]);
  });

  it("UNCLEAR: value-only lines, no change part and no course", async () => {
    const { container } = await show(fixture("weight-composition-unclear"));
    expect(lines(container)).toEqual(["Nog niet te zien hoe vet en spieren veranderen.", "Vet 24,4 kg (27,5%)", "Spieren 35,1 kg"]);
    expect(spoken(container)).toBe("Nog niet te zien hoe vet en spieren veranderen. Vet 24,4 kg (27,5%). Spieren 35,1 kg. Vet +0,1 kg sinds 25 november. Spieren even hoog als op 25 november.");
  });

  it("composition null: no block, no heading", async () => {
    const { container } = await show(fixture("weight-composition-none"));
    expect(block(container)).toBeNull();
    expect(screen.queryByRole("heading", { level: 2, name: "Vet en spieren" })).toBeNull();
  });

  it("composition absent (an older server): no block", async () => {
    const w = fixture("weight-composition-none");
    delete w.composition;
    const { container } = await show(w);
    expect(block(container)).toBeNull();
  });

  it("no known direction: the course sentence is left out although `course` is set", async () => {
    const { container } = await show(fixture("weight-composition-gain-mixed"), null);
    expect(lines(container)[0]).toBe("Wat je aankomt, is deels vet en deels spieren en vocht.");
    expect(spoken(container)).toMatch(/^Wat je aankomt, is deels vet en deels spieren en vocht\. Vet /);
  });

  it("the profile read has not answered yet or failed: no course either", async () => {
    serve({
      "GET /api/weight": json(fixture("weight-composition-gain-mixed")),
      "GET /api/coach/profile": json({ code: "X" }, 500),
      "GET /api/food": json(day()),
      "GET /api/food/target/history?weeks=8": json(history()),
    });
    const { container } = render(<WeightView />);
    await screen.findByRole("heading", { level: 1, name: "Gewicht" });
    await act(async () => {
      await new Promise((r) => setTimeout(r, 30));
    });
    expect(lines(container)[0]).toBe("Wat je aankomt, is deels vet en deels spieren en vocht.");
  });

  it("an unknown verdict code draws no block", async () => {
    const err = vi.spyOn(console, "error").mockImplementation(() => undefined);
    const w = fixture("weight-composition-gain-mixed");
    const { container } = await show({ ...w, composition: { ...(w.composition as WeightComposition), verdict: "SOMETHING_NEW" as never } });
    expect(err).not.toHaveBeenCalled(); // nothing threw while drawing
    expect(block(container)).toBeNull();
    expect(screen.queryByRole("heading", { level: 2, name: "Vet en spieren" })).toBeNull();
  });

  it("an unknown course code draws no block", async () => {
    const err = vi.spyOn(console, "error").mockImplementation(() => undefined);
    const { container } = await show(withComp("weight-composition-gain-mixed", { course: "SOMETIMES" as never }), null);
    expect(err).not.toHaveBeenCalled();
    expect(block(container)).toBeNull();
  });

  it("measured on an older day than the weigh-in: the foot starts with the date, which is not spoken", async () => {
    const { container } = await show(withComp("weight-composition-gain-mixed", { latestDate: "2026-12-02" }));
    expect(foot(container)).toBe(`Vet en spieren gemeten 2 dec. ${NOTE}`);
    expect(spoken(container)).not.toContain("gemeten");
  });

  it("English: the same lines in English", async () => {
    setActiveLang("en");
    const { container } = await show(fixture("weight-composition-gain-mixed"));
    expect(screen.getByRole("heading", { level: 2, name: "Fat and muscle" })).toBeInTheDocument();
    expect(lines(container).slice(1)).toEqual(["Fat 24.7 kg (25.6%) · up 0.2 kg per week", "Muscle 38.4 kg · up 0.1 kg per week"]);
    expect(lines(container)[0]).toBe("What you're gaining is partly fat, partly muscle and water. That doesn't fit losing weight.");
  });
});
