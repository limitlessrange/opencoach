// ADR 0041 section 8 on the Eten day: the vitamins and minerals section (states, placement, look, accessibility) and the entry editor's
// read-only block (hidden while the amount, kcal or unit differ; the PATCH never carries micros). Fixtures: docs/adr/0041-fixtures.
import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { MicrosDay } from "@/components/food/Micros";
import { FoodView } from "@/components/food/FoodView";
import type { FoodDay } from "@/lib/api";
import { setActiveLang } from "@/lib/i18n";
import { json, plain, serve, type Routes } from "./fixtures";

vi.mock("next/navigation", () => ({
  useRouter: () => ({ push: vi.fn(), replace: vi.fn() }),
  usePathname: () => "/food",
  useSearchParams: () => new URLSearchParams(),
}));

const fixture = (name: string): FoodDay => JSON.parse(readFileSync(resolve(__dirname, "../../../docs/adr/0041-fixtures", name), "utf8")) as FoodDay;

beforeEach(() => {
  setActiveLang("nl");
  vi.useFakeTimers({ toFake: ["Date"], now: new Date("2026-12-13T12:00:00") });
});
afterEach(() => {
  vi.useRealTimers();
  vi.restoreAllMocks();
});

const page = (d: FoodDay, extra: Routes = {}): Routes => ({ "GET /api/food": json(d), ...extra });
const ready = () => screen.findByRole("heading", { level: 1 });
const section = () => document.querySelector<HTMLElement>("[data-testid=micros-day]");
const patchBodies = (fetch: ReturnType<typeof serve>) => fetch.mock.calls.filter((c) => (c[1] as RequestInit | undefined)?.method === "PATCH").map((c) => JSON.parse(String((c[1] as RequestInit).body)));

describe("Eten: the vitamins and minerals section", () => {
  it("partial: title, coverage line, groups, lower bounds, unknown list and source, in that order", async () => {
    serve(page(fixture("food-day-partial.json")));
    render(<FoodView />);
    await ready();
    const s = section() as HTMLElement;
    expect(within(s).getByRole("heading", { level: 2, name: "Vitamines en mineralen" })).toBeInTheDocument();
    expect(plain(within(s).getByTestId("micros-coverage").textContent)).toBe("Bekend van 3 van 4 items");
    expect(within(s).getByRole("heading", { name: "Vitamines" })).toBeInTheDocument();
    expect(within(s).getByRole("heading", { name: "Mineralen" })).toBeInTheDocument();
    // fibre has no heading; salt is the last row of the minerals
    const ids = Array.from(s.querySelectorAll("[data-testid^=micro-]")).map((e) => e.getAttribute("data-testid"));
    expect(ids[0]).toBe("micro-fibre");
    expect(ids.at(-1)).toBe("micro-salt");
    expect(ids).not.toContain("micro-vitaminA"); // unknown nutrients are not rows ...
    expect(plain(within(s).getByTestId("micros-unknown").textContent)).toContain("Nog onbekend: Vitamine A, Vitamine B1");
    expect(plain(within(s).getByTestId("micros-source").textContent)).toBe("Dagwaarden: EU-referentie-inname van etiketten, vezels: Gezondheidsraad. Het zijn schattingen.");
    // ... and the foot comes last: unknown list, then source
    expect(s.lastElementChild).toBe(within(s).getByTestId("micros-source"));
    expect(s.lastElementChild?.previousElementSibling).toBe(within(s).getByTestId("micros-unknown"));
  });

  it("a nutrient not every entry knows is 'minstens' with the number bold and 'minstens' regular; a short percent is at the bar's end", async () => {
    serve(page(fixture("food-day-partial.json")));
    render(<FoodView />);
    await ready();
    const calcium = screen.getByTestId("micro-calcium");
    const value = calcium.querySelector(".fd-micro-value") as HTMLElement;
    expect(plain(value.textContent)).toBe("minstens 310 mg");
    expect(value.querySelector("b")?.textContent && plain(value.querySelector("b")?.textContent)).toBe("310 mg");
    expect(plain(calcium.querySelector(".fd-micro-pct")?.textContent)).toBe("39 %");
    expect(calcium.querySelector<HTMLElement>(".fd-micro-fill")?.style.width).toBe("39%");
    expect(calcium.querySelector(".fd-micro-detail")).toBeNull();
  });

  it("each row is read as one sentence with the full 'van de dagwaarde'; the bars are hidden from assistive tech", async () => {
    serve(page(fixture("food-day-partial.json")));
    render(<FoodView />);
    await ready();
    const calcium = screen.getByTestId("micro-calcium");
    expect(plain(calcium.querySelector(".ui-sr")?.textContent)).toBe("Calcium, minstens 310 mg, 39 % van de dagwaarde");
    expect(calcium.querySelector(".fd-micro-line")).toHaveAttribute("aria-hidden", "true");
    expect(calcium.querySelector(".fd-micro-barrow")).toHaveAttribute("aria-hidden", "true");
    expect(screen.queryAllByText(/van de dagwaarde/).filter((e) => !e.classList.contains("ui-sr"))).toEqual([]); // the repeated phrase is not on screen
  });

  it("salt is a maximum: 'van max.', no percent, a neutral bar (data-max), never an alarm", async () => {
    serve(page(fixture("food-day-partial.json")));
    render(<FoodView />);
    await ready();
    const salt = screen.getByTestId("micro-salt");
    expect(salt).toHaveAttribute("data-max");
    expect(plain(salt.querySelector(".fd-micro-value")?.textContent)).toBe("minstens 0,4 g van max. 6 g");
    expect(salt.querySelector(".fd-micro-pct")).toBeNull();
    expect(salt.querySelector(".fd-micro-detail")).toBeNull();
    expect(screen.getByTestId("micro-calcium")).not.toHaveAttribute("data-max");
  });

  it("salt above its maximum adds 'boven de richtwaarde' (plain text, not an alert)", async () => {
    const d = fixture("food-day-partial.json");
    const block = { ...d.micros!, nutrients: d.micros!.nutrients.map((n) => (n.id === "salt" ? { ...n, amount: 7.5, known: 4, percent: 125 } : n)) };
    serve(page({ ...d, micros: block }));
    render(<FoodView />);
    await ready();
    const salt = screen.getByTestId("micro-salt");
    expect(plain(salt.querySelector(".fd-micro-value")?.textContent)).toBe("7,5 g van max. 6 g");
    expect(within(salt).getByText("boven de richtwaarde")).toBeInTheDocument();
    expect(within(salt).queryByRole("alert")).toBeNull();
    expect(salt.querySelector<HTMLElement>(".fd-micro-fill")?.style.width).toBe("100%");
  });

  it("full: every counted entry knows a value: 'Bekend van alle 3 items'", async () => {
    const d = fixture("food-day-partial.json");
    serve(page({ ...d, micros: { ...d.micros!, counted: 3, withAny: 3 } }));
    render(<FoodView />);
    await ready();
    expect(section()).toHaveAttribute("data-state", "FULL");
    expect(plain(screen.getByTestId("micros-coverage").textContent)).toBe("Bekend van alle 3 items");
  });

  it("none known: only the sentence; no bars, no coverage line, no source", async () => {
    serve(page(fixture("food-day-none-known.json")));
    render(<FoodView />);
    await ready();
    const s = section() as HTMLElement;
    expect(s).toHaveAttribute("data-state", "NONE");
    expect(screen.getByTestId("micros-none")).toHaveTextContent("Nog geen vitamines en mineralen bekend voor deze dag.");
    expect(s.querySelector(".fd-micro")).toBeNull();
    expect(screen.queryByTestId("micros-coverage")).toBeNull();
    expect(screen.queryByTestId("micros-source")).toBeNull();
  });

  it("nothing of the person's own counted (counted 0): no section at all", async () => {
    const d = fixture("food-day-partial.json");
    serve(page({ ...d, micros: { ...d.micros!, counted: 0, withAny: 0 } }));
    render(<FoodView />);
    await ready();
    expect(section()).toBeNull();
    expect(screen.queryByText("Vitamines en mineralen")).toBeNull();
  });

  it("a Garmin intake day has no section, whatever the server sent", async () => {
    serve(page({ ...fixture("food-day-partial.json"), intakeSource: "GARMIN" }));
    render(<FoodView />);
    await ready();
    expect(section()).toBeNull();
  });

  it("an older server without a micros block shows no section; a null block neither", async () => {
    const { micros, ...old } = fixture("food-day-partial.json");
    void micros;
    serve(page(old as FoodDay));
    const first = render(<FoodView />);
    await ready();
    expect(section()).toBeNull();
    first.unmount();
    serve(page({ ...fixture("food-day-partial.json"), micros: null }));
    render(<FoodView />);
    await ready();
    expect(section()).toBeNull();
  });

  it("sits after the meal list and before the Open Food Facts credit, never between the meter and the add row", async () => {
    serve(page(fixture("food-day-partial.json")));
    const { container } = render(<FoodView />);
    await ready();
    const s = section() as HTMLElement;
    const follows = (a: Element, b: Element) => !!(a.compareDocumentPosition(b) & Node.DOCUMENT_POSITION_FOLLOWING);
    const slots = container.querySelectorAll(".fd-slot");
    expect(slots.length).toBeGreaterThan(0);
    expect(follows(slots[slots.length - 1], s)).toBe(true);
    expect(follows(container.querySelector(".fd-meter") as Element, s)).toBe(true);
    expect(follows(container.querySelector(".fd-door") as Element, s)).toBe(true);
    expect(follows(container.querySelector(".fd-addrow") as Element, s)).toBe(true);
    expect(follows(s, container.querySelector(".fd-attr") as Element)).toBe(true);
  });

  it("two columns (Vitamines | Mineralen) only in the two-column Eten layout", () => {
    const { rerender } = render(<MicrosDay day={fixture("food-day-partial.json")} />);
    expect(document.querySelector(".fd-micro-cols")).not.toHaveAttribute("data-columns");
    rerender(<MicrosDay day={fixture("food-day-partial.json")} wide />);
    const cols = document.querySelector(".fd-micro-cols") as HTMLElement;
    expect(cols).toHaveAttribute("data-columns");
    expect(Array.from(cols.children).map((c) => c.getAttribute("data-group"))).toEqual(["VITAMINS", "MINERALS"]);
  });

  it("is not on a day without entries of the person's own (an empty NONE day)", async () => {
    serve(page({ ...fixture("food-day-none-known.json"), intakeSource: "NONE", entries: [], micros: null }));
    render(<FoodView />);
    await ready();
    expect(section()).toBeNull();
  });
});

describe("the entry editor's micros block", () => {
  const withEntry = () => fixture("food-day-partial.json");
  const openZalm = async () => {
    const fetch = serve(page(withEntry(), { "PATCH /api/food/entries/52": json({}) }));
    render(<FoodView />);
    await ready();
    await userEvent.click(screen.getByRole("button", { name: /^Zalm/ }));
    return fetch;
  };

  it("a collapsed block after the slot picker; opened it lists the entry's nutrients, salt as 'van max.'", async () => {
    await openZalm();
    const form = screen.getByRole("form", { name: /Aanpassen: Zalm/ });
    const toggle = within(form).getByRole("button", { name: "Vitamines en mineralen · 6 bekend" });
    expect(toggle).toHaveAttribute("aria-expanded", "false");
    expect(toggle.querySelector("svg")).not.toBeNull(); // the icon set's chevron, not a typed character
    expect(toggle.textContent).not.toMatch(/[⌄⌃›]/);
    const picker = within(form).getByRole("combobox", { name: "Maaltijd" });
    expect(picker.compareDocumentPosition(toggle) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    await userEvent.click(toggle);
    expect(toggle).toHaveAttribute("aria-expanded", "true");
    expect(plain(screen.getByTestId("micro-item-vitaminD").textContent)).toContain("11 µg");
    expect(plain(screen.getByTestId("micro-item-vitaminD").textContent)).toContain("220 % van de dagwaarde");
    expect(plain(screen.getByTestId("micro-item-salt").textContent)).toContain("0,2 g van max. 6 g");
    expect(screen.getByTestId("micro-item-salt").textContent).not.toContain("% van de dagwaarde");
    await userEvent.click(toggle);
    expect(toggle).toHaveAttribute("aria-expanded", "false");
    expect(screen.queryByTestId("micro-item-vitaminD")).toBeNull();
  });

  it("an entry without micros (QUICK) has no block", async () => {
    serve(page(withEntry()));
    render(<FoodView />);
    await ready();
    await userEvent.click(screen.getByRole("button", { name: /Snack|\bSnel\b|80 kcal/ }));
    expect(screen.queryByTestId("micros-item")).toBeNull();
  });

  it("the block is hidden while the amount, the kcal or the unit differ from the stored entry, and back when they match again", async () => {
    await openZalm();
    expect(screen.getByTestId("micros-item")).toBeInTheDocument();
    const amount = screen.getByLabelText("Hoeveelheid", { selector: "input" });
    await userEvent.clear(amount);
    await userEvent.type(amount, "250");
    expect(screen.queryByTestId("micros-item")).toBeNull();
    await userEvent.clear(amount);
    await userEvent.type(amount, "125");
    expect(screen.getByTestId("micros-item")).toBeInTheDocument();
    const kcal = screen.getByLabelText("Calorieën (kcal)");
    await userEvent.clear(kcal);
    await userEvent.type(kcal, "300");
    expect(screen.queryByTestId("micros-item")).toBeNull();
    await userEvent.clear(kcal);
    await userEvent.type(kcal, "260");
    expect(screen.getByTestId("micros-item")).toBeInTheDocument();
    await userEvent.selectOptions(screen.getByRole("combobox", { name: "Hoeveelheid" }), "ml");
    expect(screen.queryByTestId("micros-item")).toBeNull();
  });

  it("Opslaan sends a PATCH without micros (the server scales them), also with the block shown", async () => {
    const fetch = await openZalm();
    const amount = screen.getByLabelText("Hoeveelheid", { selector: "input" });
    await userEvent.clear(amount);
    await userEvent.type(amount, "250");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    await waitFor(() => expect(patchBodies(fetch)).toHaveLength(1));
    expect(patchBodies(fetch)[0]).not.toHaveProperty("micros");
    expect(patchBodies(fetch)[0]).toMatchObject({ amount: 250, name: "Zalm" });
  });
});
