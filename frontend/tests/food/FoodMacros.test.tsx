// F19 / D74: macros per meal, the entry notes and the named "kan meer zijn" line (docs/design/v4/food-macros.md).
import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { FoodView } from "@/components/food/FoodView";
import { dictionaries, setActiveLang } from "@/lib/i18n";
import { makeF } from "@/lib/foodWords";
import { entryMacroNote, plainText, slotMacroParts, unknownMacrosLine } from "@/lib/food";
import { day, entry, json, plain, serve } from "./fixtures";

vi.mock("next/navigation", () => ({
  useRouter: () => ({ push: vi.fn(), replace: vi.fn() }),
  usePathname: () => "/food",
  useSearchParams: () => new URLSearchParams(),
}));

beforeEach(() => {
  setActiveLang("nl");
  vi.useFakeTimers({ toFake: ["Date"], now: new Date("2026-12-01T12:00:00") });
});
afterEach(() => {
  vi.useRealTimers();
  vi.restoreAllMocks();
});

const nl = makeF(dictionaries.nl);
const en = makeF(dictionaries.en);
const none = { proteinG: null, carbsG: null, fatG: null };
const quick = (id: number, name: string, over = {}) => entry({ id, source: "QUICK", name, brand: null, productCode: null, per100: null, ...none, ...over });

describe("slot macro parts (F19.1)", () => {
  it("sums the raw values and rounds once, never the rounded rows", () => {
    const d = day({ entries: [entry({ id: 1, proteinG: 0.4, carbsG: 10.4, fatG: 1.5 }), entry({ id: 2, proteinG: 0.4, carbsG: 10.4, fatG: 1.5 })] });
    expect(slotMacroParts(nl, d, d.entries).map(plainText)).toEqual(["Eiwit 1 g", "koolhydraten 21 g", "vet 3 g"]);
  });

  it("leaves out a part no entry knows and keeps a known zero", () => {
    const d = day({ entries: [entry({ id: 1, proteinG: 0, carbsG: null, fatG: 5 }), entry({ id: 2, proteinG: null, carbsG: null, fatG: 4 })] });
    expect(slotMacroParts(nl, d, d.entries).map(plainText)).toEqual(["Eiwit 0 g", "vet 9 g"]);
  });

  it("an entry that does not know a macro adds nothing to it, the others still count", () => {
    const d = day({ entries: [entry({ id: 1, proteinG: 8, carbsG: 38, fatG: 4 }), quick(2, "Snel")] });
    expect(slotMacroParts(nl, d, d.entries).map(plainText)).toEqual(["Eiwit 8 g", "koolhydraten 38 g", "vet 4 g"]);
  });

  it("is empty when nothing is known, and ignores entries that do not count (hidden, Garmin beside coach entries)", () => {
    const d = day({ entries: [quick(1, "Snel")] });
    expect(slotMacroParts(nl, d, d.entries)).toEqual([]);
    const mixed = day({ entries: [entry({ id: 1, proteinG: 8, carbsG: 38, fatG: 4 }), entry({ id: 2, source: "GARMIN", proteinG: 50, carbsG: 50, fatG: 50 })] });
    expect(slotMacroParts(nl, mixed, mixed.entries).map(plainText)).toEqual(["Eiwit 8 g", "koolhydraten 38 g", "vet 4 g"]);
  });

  it("speaks English words, and joins the units with a no-break space", () => {
    const NB = String.fromCharCode(0xa0);
    const d = day({ entries: [entry({ id: 1, proteinG: 8, carbsG: 38, fatG: 4 })] });
    expect(slotMacroParts(en, d, d.entries).every((p) => p.startsWith("Protein" + NB) || p.startsWith("carbs" + NB) || p.startsWith("fat" + NB))).toBe(true); // S2: the word never parts from its value
    expect(slotMacroParts(en, d, d.entries).map((p) => p.replace(/^(\w+) /, "$1 "))).toEqual(["Protein 8 g", "carbs 38 g", "fat 4 g"]);
  });
});

describe("the entry marker (F19.2)", () => {
  it("all three unknown: calories only; one or two: named in the order eiwit, koolhydraten, vet", () => {
    expect(entryMacroNote(nl, quick(1, "x"))).toBe("alleen calorieën");
    expect(entryMacroNote(nl, entry({ fatG: null }))).toBe("vet onbekend");
    expect(entryMacroNote(nl, entry({ carbsG: null, fatG: null }))).toBe("koolhydraten en vet onbekend");
    expect(entryMacroNote(nl, entry({ proteinG: null, fatG: null }))).toBe("eiwit en vet onbekend");
    expect(entryMacroNote(en, entry({ carbsG: null, fatG: null }))).toBe("carbs and fat unknown");
    expect(entryMacroNote(en, quick(1, "x"))).toBe("calories only");
    expect(entryMacroNote(nl, entry())).toBeNull();
  });

  it("hidden and invalid entries get no marker", () => {
    expect(entryMacroNote(nl, entry({ source: "GARMIN", hidden: true, fatG: null }))).toBeNull();
    expect(entryMacroNote(nl, entry({ source: "GARMIN", invalid: true, fatG: null }))).toBeNull();
  });
});

describe("the named unknown-macros line (F19.3)", () => {
  const line = (entries: ReturnType<typeof entry>[], f = nl) => unknownMacrosLine(f, day({ entries }));

  it("null when every counted entry knows its macros", () => expect(line([entry()])).toBeNull());

  it("one item: .one with the exact missing set joined with 'en'", () => {
    expect(line([entry({ fatG: null })])).toBe("Van Havermout kennen we vet niet, dus je totalen kunnen hoger zijn.");
    expect(line([entry({ carbsG: null, fatG: null })])).toBe("Van Havermout kennen we koolhydraten en vet niet, dus je totalen kunnen hoger zijn.");
    expect(line([entry({ fatG: null })], en)).toBe("We don't know the fat of Havermout, so your totals may be higher.");
  });

  it("several items: .other, names in page order joined with 'en', the union of the macros joined with 'of'", () => {
    const l = line([quick(1, "Snel ingevoerd"), entry({ id: 2, slot: "LUNCH", name: "Energiebol", fatG: null })]);
    expect(l).toBe("Van Snel ingevoerd en Energiebol kennen we eiwit, koolhydraten of vet niet, dus je totalen kunnen hoger zijn.");
    expect(line([entry({ id: 1, fatG: null }), entry({ id: 2, name: "Appel", carbsG: null })], en)).toBe("We don't know the carbs or fat of Havermout and Appel, so your totals may be higher.");
  });

  it("page order is slot order, then row order, a repeated name once, a nameless QUICK is 'Snel ingevoerd'", () => {
    const l = line([
      entry({ id: 1, slot: "DINNER", name: "Pasta", fatG: null }),
      entry({ id: 2, slot: "BREAKFAST", name: "Kwark", fatG: null }),
      quick(3, "  ", { slot: "BREAKFAST" }),
      entry({ id: 4, slot: "BREAKFAST", name: "Kwark", fatG: null }),
    ]);
    expect(l).toBe("Van Kwark, Snel ingevoerd en Pasta kennen we eiwit, koolhydraten of vet niet, dus je totalen kunnen hoger zijn.");
  });

  it("counts unique names: two entries with the same name give the .one form", () => {
    expect(line([entry({ id: 1, name: "Kaas", fatG: null }), entry({ id: 2, name: "Kaas", fatG: null })])).toBe("Van Kaas kennen we vet niet, dus je totalen kunnen hoger zijn.");
  });

  it("three names: all joined; four or more: the first three and 'en n andere'", () => {
    const e = (id: number, name: string) => entry({ id, name, fatG: null });
    expect(line([e(1, "A"), e(2, "B"), e(3, "C")])).toContain("Van A, B en C kennen we vet niet");
    expect(line([e(1, "A"), e(2, "B"), e(3, "C"), e(4, "D")])).toContain("Van A, B, C en 1 andere kennen we vet niet");
    expect(line([e(1, "A"), e(2, "B"), e(3, "C"), e(4, "D"), e(5, "E")], en)).toContain("We don't know the fat of A, B, C and 2 more,");
  });
});

describe("the day page (F19)", () => {
  it("shows the macro line under each slot head, outside the heading, and the heading stays 'Ontbijt 422 kcal'", async () => {
    serve({ "GET /api/food": json(day()) });
    const { container } = render(<FoodView />);
    await screen.findByRole("heading", { level: 1 });
    const lines = [...container.querySelectorAll(".fd-slotmacros")];
    // spoken (the dot is aria-hidden, a visually hidden comma is read) and seen (the comma is not drawn)
    const without = (el: Element, selector: string) => {
      const copy = el.cloneNode(true) as Element;
      copy.querySelectorAll(selector).forEach((n) => n.remove());
      return plain(copy.textContent);
    };
    expect(lines.map((l) => without(l, "[aria-hidden=true]"))).toEqual(["Eiwit 16 g, koolhydraten 76 g, vet 8 g", "Eiwit 8 g, koolhydraten 38 g, vet 4 g"]);
    expect(lines.map((l) => without(l, ".ui-sr"))).toEqual(["Eiwit 16 g · koolhydraten 76 g · vet 8 g", "Eiwit 8 g · koolhydraten 38 g · vet 4 g"]);
    const head = screen.getByRole("heading", { name: /Ontbijt/ });
    expect(head.querySelector(".fd-slotmacros")).toBeNull();
    expect(plain(head.textContent)).toBe("Ontbijt 317 kcal");
    expect(head.nextElementSibling).toBe(lines[0]);
    // each part is its own inline-block; the dot is hidden from readers
    expect(lines[0].querySelectorAll(".fd-part")).toHaveLength(3);
    expect(lines[0].querySelectorAll("[aria-hidden=true]")).toHaveLength(2);
  });

  it("a slot without any known macro has no line; a Snel entry says 'alleen calorieën' on line 2 and in its spoken name", async () => {
    serve({ "GET /api/food": json(day({ entries: [quick(1, "")] })) });
    const { container } = render(<FoodView />);
    await screen.findByRole("heading", { level: 1 });
    expect(container.querySelector(".fd-slotmacros")).toBeNull();
    const row = screen.getByRole("button", { name: /^Snel ingevoerd/ });
    expect(plain(row.getAttribute("aria-label"))).toBe("Snel ingevoerd, 225 kcal, alleen calorieën. Aanpassen");
    expect(within(row).getByText("alleen calorieën")).toBeInTheDocument();
  });

  it("joins the marker to the source note and names it after the brand-less spoken name", async () => {
    serve({ "GET /api/food": json(day({ entries: [entry({ id: 1, source: "ESTIMATE", name: "Banaan", brand: null, amount: 1, unit: "serving", kcal: 105, carbsG: null, fatG: null, productCode: null, per100: null })] })) });
    render(<FoodView />);
    await screen.findByRole("heading", { level: 1 });
    expect(plain(screen.getByRole("button", { name: /^Banaan/ }).getAttribute("aria-label"))).toBe("Banaan, 1 portie, 105 kcal, schatting, koolhydraten en vet onbekend. Aanpassen");
    expect(screen.getByText("schatting · koolhydraten en vet onbekend")).toBeInTheDocument();
  });

  it("an OFF item shows 'Huismerk · vet onbekend'", async () => {
    serve({ "GET /api/food": json(day({ entries: [entry({ fatG: null })] })) });
    render(<FoodView />);
    await screen.findByRole("heading", { level: 1 });
    expect(screen.getByText("Huismerk · vet onbekend")).toBeInTheDocument();
  });

  it("the day's foot line is the named one, under the day macro line; the old anonymous words are gone", async () => {
    serve({ "GET /api/food": json(day({ entries: [entry({ fatG: null })] })) });
    render(<FoodView />);
    await screen.findByRole("heading", { level: 1 });
    expect(screen.getByText("Van Havermout kennen we vet niet, dus je totalen kunnen hoger zijn.")).toBeInTheDocument();
    expect(screen.queryByText(/Van sommige onderdelen/)).toBeNull();
  });

  it("the recipe editor shows the preview line scaled by the servings, above the recipe note, kcal only when macros are unknown", async () => {
    const soup = entry({ id: 60, slot: "DINNER", source: "PLANNED", name: "Soep", brand: null, amount: 1, unit: "serving", kcal: 205, proteinG: 8, carbsG: 24, fatG: 9, productCode: null, per100: null, plannedMealId: 4 });
    serve({ "GET /api/food": json(day({ entries: [soup] })) });
    const { container } = render(<FoodView />);
    await screen.findByRole("heading", { level: 1 });
    await userEvent.click(screen.getByRole("button", { name: /^Soep/ }));
    const preview = () => plain(container.querySelector(".fa-preview")?.textContent);
    expect(preview()).toBe("205 kcal · eiwit 8 g · koolhydraten 24 g · vet 9 g");
    await userEvent.click(screen.getByRole("button", { name: "Porties: Meer" }));
    expect(preview()).toBe("308 kcal · eiwit 12 g · koolhydraten 36 g · vet 14 g");
    expect(container.querySelector(".fa-preview")?.nextElementSibling).toHaveTextContent("De calorieën komen uit het recept in Mealie.");
  });

  it("the recipe preview scales and shows alcohol when the entry has some", async () => {
    const wine = entry({ id: 61, slot: "DINNER", source: "PLANNED", name: "Soep", brand: null, amount: 1, unit: "serving", kcal: 205, proteinG: 8, carbsG: 24, fatG: 9, alcoholG: 10, productCode: null, per100: null, plannedMealId: 4 });
    serve({ "GET /api/food": json(day({ entries: [wine] })) });
    const { container } = render(<FoodView />);
    await screen.findByRole("heading", { level: 1 });
    await userEvent.click(screen.getByRole("button", { name: /^Soep/ }));
    const preview = () => plain(container.querySelector(".fa-preview")?.textContent);
    expect(preview()).toMatch(/vet 9 g · alcohol 10 g$/);
    await userEvent.click(screen.getByRole("button", { name: "Porties: Meer" }));
    expect(preview()).toMatch(/vet 14 g · alcohol 15 g$/);
  });

  it("a recipe without macros previews kcal only", async () => {
    const soup = entry({ id: 60, slot: "DINNER", source: "MEALIE", name: "Soep", brand: null, amount: 1, unit: "serving", kcal: 200, ...none, productCode: null, per100: null, recipeId: "r1" });
    serve({ "GET /api/food": json(day({ entries: [soup] })) });
    const { container } = render(<FoodView />);
    await screen.findByRole("heading", { level: 1 });
    await userEvent.click(screen.getByRole("button", { name: /^Soep/ }));
    expect(plain(container.querySelector(".fa-preview")?.textContent)).toBe("200 kcal");
  });
});
