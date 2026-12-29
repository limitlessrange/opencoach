// ADR 0034 section 21 (#353): "Je horloge en wat jij invulde" on /energie/gegevens. Every row of the table of states, with the `measured`
// of section 21.9 set in the test on top of `energy-patterns-ok` (the backend's own measured fixtures follow with the server test).
process.env.TZ = "Europe/Amsterdam";

import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { EnergyPatternsView } from "@/components/energy/EnergyPatterns";
import { parseMeasured } from "@/lib/api";
import { dictionaries } from "@/lib/i18n";
import { json } from "../week/fixtures";
import { fixture } from "./dayFixtures";

vi.mock("next/navigation", () => ({ usePathname: () => "/energie/gegevens", useRouter: () => ({ push: vi.fn(), refresh: vi.fn() }) }));

const e = dictionaries.en.energy.words as Record<string, string>;
type Body = Record<string, unknown>;
type Card = { value: string; part: string; direction: string; lowDays: number; highDays: number };

const card = (over: Partial<Card> = {}): Card => ({ value: "SLEEP", part: "MIND", direction: "LOWER", lowDays: 31, highDays: 28, ...over });
const measured = (over: Body = {}): Body => ({ neededDays: 30, days: 94, excluded: [], cards: [card()], unclear: ["WAKE", "STRESS", "LOWEST"], ...over });

/** The patterns page on `energy-patterns-ok` with `measured` set (a value that is not an object is set as it is). */
async function page(m: unknown | undefined) {
  const body: Body = { ...(fixture("energy-patterns-ok") as unknown as Body) };
  if (m === undefined) delete body.measured;
  else body.measured = m;
  vi.stubGlobal("fetch", vi.fn(async () => json(body)));
  const view = render(<EnergyPatternsView />);
  await waitFor(() => expect(view.container.querySelector("[aria-busy]")).toBeNull());
  return view;
}
const part = (c: HTMLElement) => c.querySelector("section[aria-labelledby=ms-h]") as HTMLElement | null;
const headings = (c: HTMLElement) => Array.from(c.querySelectorAll("h2")).map((h) => h.textContent);
afterEach(() => vi.unstubAllGlobals());

describe("not there", () => {
  for (const [name, m] of [
    ["absent", undefined],
    ["null", null],
    ["a string", "x"],
    ["a list", []],
    ["days that is not a number", measured({ days: "94" })],
    ["no neededDays", measured({ neededDays: undefined })],
  ] as [string, unknown][]) {
    it(`measured ${name}: no heading, the rest of the page as before`, async () => {
      const { container } = await page(m);
      expect(part(container)).toBeNull();
      expect(screen.queryByText(e["energy.measured.title"])).toBeNull();
      expect(headings(container)).toContain(e["energy.patterns.cards.title"]);
      expect(headings(container)).not.toContain(e["energy.measured.title"]);
    });
  }
});

describe("zero", () => {
  it("title, intro and zero line; no count, no squares", async () => {
    const { container } = await page(measured({ days: 0, cards: [], unclear: [] }));
    const p = within(part(container) as HTMLElement);
    expect(p.getByRole("heading", { name: e["energy.measured.title"] })).toBeInTheDocument();
    expect(p.getByText(e["energy.measured.intro"])).toBeInTheDocument();
    expect(p.getByText(e["energy.measured.zero"])).toBeInTheDocument();
    expect(part(container)?.querySelector(".ms-strip, .ms-row")).toBeNull();
    expect(part(container)?.textContent).not.toContain("of 30");
  });

  it("with STRESS excluded the intro names sleep and energy only", async () => {
    const { container } = await page(measured({ days: 0, excluded: ["STRESS"], cards: [], unclear: [] }));
    const p = within(part(container) as HTMLElement);
    expect(p.getByText(e["energy.measured.intro.noStress"])).toBeInTheDocument();
    expect(p.queryByText(e["energy.measured.intro"])).toBeNull();
  });
});

describe("count", () => {
  it("12 days: intro, the row, 30 squares with the first 12 filled, the wait line", async () => {
    const { container } = await page(measured({ days: 12, cards: [], unclear: [] }));
    const sec = part(container) as HTMLElement;
    const p = within(sec);
    expect(p.getByText(e["energy.measured.intro"])).toBeInTheDocument();
    expect(p.getByText(e["energy.measured.days"])).toBeInTheDocument();
    expect(p.getByText("12 of 30")).toBeInTheDocument();
    const squares = Array.from(sec.querySelectorAll(".ms-strip i"));
    expect(squares).toHaveLength(30);
    expect(squares.map((s) => s.hasAttribute("data-on"))).toEqual(Array.from({ length: 30 }, (_, k) => k < 12));
    expect(p.getByText(e["energy.measured.wait"])).toBeInTheDocument();
    expect(p.queryByText(e["energy.measured.none.long"])).toBeNull();
  });

  it("the row and the squares are silent; days.spoken says the number once", async () => {
    const { container } = await page(measured({ days: 12, cards: [], unclear: [] }));
    const sec = part(container) as HTMLElement;
    expect(sec.querySelector(".ms-row")?.getAttribute("aria-hidden")).toBe("true");
    expect(sec.querySelector(".ms-strip")?.getAttribute("aria-hidden")).toBe("true");
    const spoken = e["energy.measured.days.spoken"].replace("{n}", "12");
    expect(within(sec).getAllByText(spoken)).toHaveLength(1);
    expect(sec.querySelector(".ed-sr")?.textContent).toBe(spoken);
  });

  it("one heading more than before, and the intro without stress with medicine", async () => {
    const before = await page(undefined);
    const base = headings(before.container);
    before.unmount();
    const { container } = await page(measured({ days: 5, excluded: ["STRESS"], cards: [], unclear: [] }));
    expect(headings(container)).toEqual([...base.slice(0, 1), e["energy.measured.title"], ...base.slice(1)]);
    expect(within(part(container) as HTMLElement).getByText(e["energy.measured.intro.noStress"])).toBeInTheDocument();
  });

  it("29 days is still the count, 30 is not (the border)", async () => {
    const at29 = await page(measured({ days: 29, cards: [], unclear: ["SLEEP"] }));
    expect(part(at29.container)?.querySelector(".ms-strip")).not.toBeNull();
    expect(within(part(at29.container) as HTMLElement).queryByText(e["energy.measured.none.long"])).toBeNull();
    at29.unmount();
    const at30 = await page(measured({ days: 30, cards: [], unclear: ["SLEEP"] }));
    expect(part(at30.container)?.querySelector(".ms-strip")).toBeNull();
    expect(within(part(at30.container) as HTMLElement).getByText(e["energy.measured.none.long"])).toBeInTheDocument();
  });
});

describe("no link", () => {
  const none = (names: string) => e["energy.measured.none"].replace("{names}", names);

  it("the names in the server's order, the long line, no usual line, no intro", async () => {
    const { container } = await page(measured({ cards: [] }));
    const p = within(part(container) as HTMLElement);
    expect(p.getByText(none("energy at waking, stress and lowest energy"))).toBeInTheDocument();
    expect(p.getByText(e["energy.measured.none.long"])).toBeInTheDocument();
    expect(p.queryByText(e["energy.measured.usual"])).toBeNull();
    expect(p.queryByText(e["energy.measured.intro"])).toBeNull();
    expect(p.queryByText(e["energy.measured.excluded"])).toBeNull();
  });

  it("one name and two names", async () => {
    const one = await page(measured({ cards: [], unclear: ["SLEEP"] }));
    expect(within(part(one.container) as HTMLElement).getByText(none("sleep"))).toBeInTheDocument();
    one.unmount();
    const two = await page(measured({ cards: [], unclear: ["SLEEP", "LOWEST"] }));
    expect(within(part(two.container) as HTMLElement).getByText(none("sleep and lowest energy"))).toBeInTheDocument();
  });

  it("the Dutch words join with 'en' and no comma before it", () => {
    // the joiner is the one of the consent card: its word comes from the dictionary of the language
    expect(dictionaries.nl.onboarding.words["list.and"]).toBe("en");
    expect(dictionaries.en.onboarding.words["list.and"]).toBe("and");
  });

  it("with medicine the excluded line stands last, so 'that' in the long line is about the names", async () => {
    const { container } = await page(measured({ cards: [], excluded: ["STRESS"], unclear: ["SLEEP", "WAKE", "LOWEST"] }));
    const lines = Array.from((part(container) as HTMLElement).querySelectorAll("p")).map((x) => x.textContent);
    expect(lines).toEqual([none("sleep, energy at waking and lowest energy"), e["energy.measured.none.long"], e["energy.measured.excluded"]]);
  });

  it("no names left: the none line is left out, the rest stays", async () => {
    const { container } = await page(measured({ cards: [], unclear: ["NOISE"], excluded: ["STRESS"] }));
    const lines = Array.from((part(container) as HTMLElement).querySelectorAll("p")).map((x) => x.textContent);
    expect(lines).toEqual([e["energy.measured.none.long"], e["energy.measured.excluded"]]);
  });

  it("cards that are not a list count as no card", async () => {
    const { container } = await page(measured({ cards: "SLEEP" }));
    expect(within(part(container) as HTMLElement).getByText(e["energy.measured.none.long"])).toBeInTheDocument();
  });

  it("a card the client does not know leaves no card: the no-link state", async () => {
    const { container } = await page(measured({ cards: [card({ value: "STEPS" })], unclear: ["SLEEP"] }));
    const p = within(part(container) as HTMLElement);
    expect(p.getByText(none("sleep"))).toBeInTheDocument();
    expect(p.getByText(e["energy.measured.none.long"])).toBeInTheDocument();
    expect(p.queryByText(e["energy.measured.usual"])).toBeNull();
  });
});

describe("links", () => {
  const b = dictionaries.en.batteries.words as Record<string, string>;

  it("a card: label, sentence with the part, the counts; then the names and the usual line", async () => {
    const { container } = await page(measured());
    const sec = part(container) as HTMLElement;
    const p = within(sec);
    expect(sec.querySelectorAll(".ed-find")).toHaveLength(1);
    expect(p.getByText(e["energy.measured.label.SLEEP"])).toBeInTheDocument();
    expect(p.getByText(e["energy.measured.SLEEP.LOWER"].replace("{part}", b["battery.name.MIND"]))).toBeInTheDocument();
    expect(p.getByText("Compared: 31 short and 28 long nights.")).toBeInTheDocument();
    expect(p.getByText("No clear link yet: energy at waking, stress and lowest energy.")).toBeInTheDocument();
    expect(p.getByText(e["energy.measured.usual"])).toBeInTheDocument();
    expect(p.queryByText(e["energy.measured.none.long"])).toBeNull();
    expect(p.queryByText(e["energy.measured.intro"])).toBeNull();
  });

  it("HIGHER, the order of the server and the part's name", async () => {
    const { container } = await page(
      measured({ cards: [card({ value: "WAKE", part: "BODY", direction: "HIGHER", lowDays: 12, highDays: 15 }), card({ value: "STRESS", part: "FEELING", direction: "LOWER", lowDays: 9, highDays: 14 })], unclear: ["LOWEST"] }),
    );
    const sec = part(container) as HTMLElement;
    const rows = Array.from(sec.querySelectorAll(".ed-find")).map((li) => li.querySelector("p")?.textContent);
    expect(rows).toEqual([
      e["energy.measured.WAKE.HIGHER"].replace("{part}", b["battery.name.BODY"]),
      e["energy.measured.STRESS.LOWER"].replace("{part}", b["battery.name.FEELING"]),
    ]);
    expect(within(sec).getByText("Compared: 12 days with little, 15 with much.")).toBeInTheDocument();
    expect(within(sec).getByText("Compared: 14 days with high stress, 9 with low.")).toBeInTheDocument();
  });

  it("with medicine and a link: the excluded line stays, the stress card is whatever the server sent", async () => {
    const { container } = await page(measured({ excluded: ["STRESS"], unclear: [] }));
    const p = within(part(container) as HTMLElement);
    expect(p.getByText(e["energy.measured.excluded"])).toBeInTheDocument();
    expect(p.getByText(e["energy.measured.usual"])).toBeInTheDocument();
    expect(p.queryByText(/No clear link yet/)).toBeNull();
  });

  it("no names: the none line is left out, the usual line stays", async () => {
    const { container } = await page(measured({ unclear: [] }));
    const p = within(part(container) as HTMLElement);
    expect(p.queryByText(/No clear link yet/)).toBeNull();
    expect(p.getByText(e["energy.measured.usual"])).toBeInTheDocument();
  });

  it("a card, a part, a direction and a name the client does not know are dropped; the others stay", async () => {
    const { container } = await page(
      measured({
        cards: [card({ value: "HRV" }), card({ value: "WAKE", part: "SOUL" }), card({ value: "STRESS", direction: "SIDEWAYS" }), card({ value: "LOWEST", part: "BODY", lowDays: 10, highDays: 11 })],
        unclear: ["SLEEP", "HRV", "WAKE"],
        excluded: ["STRESS", "HEART"],
      }),
    );
    const sec = part(container) as HTMLElement;
    expect(sec.querySelectorAll(".ed-find")).toHaveLength(1);
    expect(within(sec).getByText(e["energy.measured.LOWEST.LOWER"].replace("{part}", b["battery.name.BODY"]))).toBeInTheDocument();
    expect(within(sec).getByText("No clear link yet: sleep and energy at waking.")).toBeInTheDocument();
    expect(headings(container)).toContain(e["energy.patterns.cards.title"]);
  });

  it("a card is one stop for a screen reader: 'label. sentence count'", async () => {
    const { container } = await page(measured());
    const li = (part(container) as HTMLElement).querySelector(".ed-find") as HTMLElement;
    const spoken = `${e["energy.measured.label.SLEEP"]}. ${e["energy.measured.SLEEP.LOWER"].replace("{part}", b["battery.name.MIND"])} Compared: 31 short and 28 long nights.`;
    expect(li.querySelector(".ed-sr")?.textContent).toBe(spoken);
    expect(Array.from(li.children).filter((c) => !c.classList.contains("ed-sr")).every((c) => c.getAttribute("aria-hidden") === "true")).toBe(true);
    expect(screen.getByRole("heading", { name: e["energy.measured.title"] })).toBeInTheDocument();
  });

  it("the part stands in the first column, directly under 'what often occurs together'", async () => {
    const { container } = await page(measured());
    const first = container.querySelector(".ed-col") as HTMLElement;
    const heads = Array.from(first.querySelectorAll("h2")).map((h) => h.textContent);
    expect(heads).toEqual([e["energy.patterns.cards.title"], e["energy.measured.title"]]);
    expect(first.querySelector("section[aria-labelledby=ms-h]")?.previousElementSibling?.getAttribute("aria-labelledby")).toBe("ed-cards-h");
  });
});

describe("large text at 320 (#353 point 5)", () => {
  // jsdom lays nothing out: this only keeps the rule in the file, the look itself was checked in pictures at 320, 390, 1100 and 1440
  it("the style sheet still has the rule that gives a name its own row in a narrow list", () => {
    const css = readFileSync(resolve(__dirname, "../../components/energy/day.css"), "utf8");
    expect(css).toMatch(/\.ed-progs \{ container-type: inline-size; \}\s*@container \(max-width: 336px\) \{[^@]*:root\[data-display="large"\] \.ed-prog > span:first-child \{[^}]*grid-column: 1 \/ -1/);
  });
});

describe("the parser", () => {
  it("a card with a count below zero is dropped, as in the app", () => {
    const card = { value: "SLEEP", part: "BODY", direction: "LOWER", lowDays: -1, highDays: 30 };
    expect(parseMeasured({ neededDays: 30, days: 40, excluded: [], cards: [card, { ...card, value: "WAKE", lowDays: 3, highDays: -2 }], unclear: [] })?.cards).toEqual([]);
  });

  it("two cards with one value: only the first is kept", () => {
    const sleep = { value: "SLEEP", part: "BODY", direction: "LOWER", lowDays: 12, highDays: 30 };
    const m = parseMeasured({ neededDays: 30, days: 40, excluded: [], cards: [sleep, { ...sleep, direction: "HIGHER" }, { ...sleep, value: "WAKE" }], unclear: [] });
    expect(m?.cards.map((c) => [c.value, c.direction])).toEqual([["SLEEP", "LOWER"], ["WAKE", "LOWER"]]);
  });

  it("a value that would break the page is dropped, not thrown on", () => {
    const m = parseMeasured({ neededDays: 30, days: 40, excluded: [], cards: [{ value: "constructor", part: "toString", direction: "LOWER", lowDays: 1, highDays: 1 }, null, 7], unclear: ["__proto__", "SLEEP", null] });
    expect(m).toEqual({ neededDays: 30, days: 40, excluded: [], cards: [], unclear: ["SLEEP"] });
  });
});
