// ADR 0042 section 8 on the Eten day: the NOVA section (states, placement before the vitamins and minerals, explain disclosure, no section
// for a null or unknown block) and the chip at the end of each non-Garmin row's note line (part of the accessible name).
// Fixtures: docs/adr/0042-fixtures.
import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { FoodView } from "@/components/food/FoodView";
import type { FoodDay, FoodEntry, NovaDay } from "@/lib/api";
import { setActiveLang } from "@/lib/i18n";
import { plainNova } from "@/lib/nova";
import { json, plain, serve, type Routes } from "./fixtures";

vi.mock("next/navigation", () => ({
  useRouter: () => ({ push: vi.fn(), replace: vi.fn() }),
  usePathname: () => "/food",
  useSearchParams: () => new URLSearchParams(),
}));

const fixture = (name: string): FoodDay => JSON.parse(readFileSync(resolve(__dirname, "../../../docs/adr/0042-fixtures", name), "utf8")) as FoodDay;
const text = (el: Element | null | undefined): string => plain(plainNova(el?.textContent ?? ""));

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
const section = () => document.querySelector<HTMLElement>("[data-testid=nova-day]");
const withNova = (nova: Partial<NovaDay> | null | { state: string }): FoodDay => ({ ...fixture("food-day-partial.json"), nova: nova as NovaDay | null });
const rowButton = (name: RegExp) => screen.getByRole("button", { name });

describe("Eten: the NOVA section", () => {
  it("partial: title, the 'minstens' line, the bar, the coverage line, the explain toggle and the source, in that order", async () => {
    serve(page(fixture("food-day-partial.json")));
    render(<FoodView />);
    await ready();
    const s = section() as HTMLElement;
    expect(within(s).getByRole("heading", { level: 2 })).toHaveTextContent(/Ultra.?bewerkt eten/);
    expect(s).toHaveAttribute("data-state", "PARTIAL");
    expect(text(within(s).getByTestId("nova-main"))).toBe("Minstens 24 % van je kcal kwam uit ultrabewerkt eten");
    expect(text(within(s).getByTestId("nova-coverage"))).toBe("NOVA-groep bekend voor 86 % van je kcal");
    expect(text(within(s).getByTestId("nova-source"))).toBe("NOVA-indeling volgens Monteiro e.a., van Open Food Facts of geschat.");
    const order = Array.from(s.children).map((e) => e.getAttribute("data-testid") ?? e.tagName.toLowerCase());
    expect(order).toEqual(["h2", "nova-main", "nova-bar", "nova-coverage", "div", "nova-source"]);
  });

  it("the bar is drawn to the server's percent and hidden from screen readers", async () => {
    serve(page(fixture("food-day-partial.json")));
    render(<FoodView />);
    await ready();
    const bar = screen.getByTestId("nova-bar");
    expect(bar).toHaveAttribute("aria-hidden", "true");
    expect((bar.firstElementChild as HTMLElement).style.width).toBe("24%");
  });

  it("full: the share and 'voor al je kcal' (35 %)", async () => {
    serve(page(fixture("food-day-full.json")));
    render(<FoodView />);
    await ready();
    expect(text(screen.getByTestId("nova-main"))).toBe("35 % van je kcal kwam uit ultrabewerkt eten");
    expect(text(screen.getByTestId("nova-coverage"))).toBe("NOVA-groep bekend voor al je kcal");
  });

  it("none: only the explanation sentence, no bar, no coverage line; the foot stays", async () => {
    serve(page(fixture("food-day-none-known.json")));
    render(<FoodView />);
    await ready();
    expect(text(screen.getByTestId("nova-main"))).toMatch(/^Nog geen NOVA-groep bekend voor deze dag\./);
    expect(screen.queryByTestId("nova-bar")).toBeNull();
    expect(screen.queryByTestId("nova-coverage")).toBeNull();
    expect(screen.getByTestId("nova-source")).toBeInTheDocument();
  });

  it("N13: a block of 0 kcal (NONE, percent null) reads the same sentence", async () => {
    serve(page(withNova({ state: "NONE", counted: 1, kcal: 0, knownKcal: 0, upfKcal: 0, percent: null, knownPercent: 0 })));
    render(<FoodView />);
    await ready();
    expect(text(screen.getByTestId("nova-main"))).toMatch(/^Nog geen NOVA-groep bekend/);
  });

  it("no section for a null block, a missing block or a state this client does not know (N17)", async () => {
    for (const day of [withNova(null), (({ nova: _n, ...rest }) => rest as FoodDay)(fixture("food-day-partial.json")), withNova({ state: "SOMETHING_NEW" })]) {
      serve(page(day));
      const { unmount } = render(<FoodView />);
      await ready();
      expect(section()).toBeNull();
      expect(screen.queryByText(/Ultra.?bewerkt eten/)).toBeNull();
      unmount();
    }
  });

  it("stands directly before 'Vitamines en mineralen', after the meal list", async () => {
    const day = fixture("food-day-partial.json");
    day.micros = { counted: 4, withAny: 1, nutrients: [{ id: "fibre", unit: "g", amount: 3, known: 1, reference: 30, kind: "GOAL", percent: 10 }] };
    serve(page(day));
    render(<FoodView />);
    await ready();
    const nova = section() as HTMLElement;
    const micros = document.querySelector("[data-testid=micros-day]") as HTMLElement;
    expect(micros).not.toBeNull();
    expect(nova.nextElementSibling).toBe(micros);
    const lastSlot = Array.from(document.querySelectorAll(".fd-slot")).at(-1) as HTMLElement;
    expect(lastSlot.compareDocumentPosition(nova) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
  });

  it("S2: the share's number is the weighted part of the main line (a bold .num); NONE has none and reads in the foot style (S3)", async () => {
    serve(page(fixture("food-day-partial.json")));
    const first = render(<FoodView />);
    await ready();
    const b = screen.getByTestId("nova-main").querySelector("b.num");
    expect(text(b)).toBe("24 %");
    expect(screen.getByTestId("nova-main")).toHaveClass("fd-nova-main");
    first.unmount();
    serve(page(fixture("food-day-none-known.json")));
    render(<FoodView />);
    await ready();
    expect(screen.getByTestId("nova-main").querySelector("b")).toBeNull();
    expect(screen.getByTestId("nova-main")).toHaveClass("fa-foot2");
  });

  it("M1: the bar fill is neutral (ink3), never the food tone", () => {
    const css = readFileSync(resolve(__dirname, "../../components/food/food.css"), "utf8");
    const fill = css.match(/\.fd-nova-fill \{([^}]*)\}/)?.[1] ?? "";
    expect(fill).toContain("background: var(--ink3)");
    expect(fill).not.toContain("--food");
  });

  it("placement: 'Niet alles ingevuld' comes before the section and the section before the Attribution of an off-product day", async () => {
    const day = fixture("food-day-partial.json");
    expect(day.offAttribution).toBe(true);
    serve(page(day));
    render(<FoodView />);
    await ready();
    const nova = section() as HTMLElement;
    const before = (a: Element, b: Element) => expect(a.compareDocumentPosition(b) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    const toggle = screen.getByText("Niet alles ingevuld");
    const attribution = document.querySelector(".fd-attr") as HTMLElement;
    expect(attribution).not.toBeNull();
    before(toggle, nova);
    before(nova, attribution);
  });

  it("the explain disclosure is a closed button with aria-expanded and a chevron icon; it opens the intro and four rows with the lead in bold; focus stays", async () => {
    const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
    serve(page(fixture("food-day-partial.json")));
    render(<FoodView />);
    await ready();
    const toggle = within(section() as HTMLElement).getByRole("button", { name: "Wat zijn de NOVA-groepen?" });
    expect(toggle).toHaveAttribute("aria-expanded", "false");
    expect(toggle.querySelector("svg")).not.toBeNull();
    expect(screen.queryByTestId("nova-explain")).toBeNull();
    await user.click(toggle);
    expect(toggle).toHaveAttribute("aria-expanded", "true");
    expect(toggle).toHaveFocus();
    const box = screen.getByTestId("nova-explain");
    expect(text(box)).toContain("NOVA deelt eten in vier groepen in");
    const items = within(box).getAllByRole("listitem");
    expect(items).toHaveLength(4);
    expect(items.map((li) => text(li.querySelector("b")))).toEqual(["1 Onbewerkt of weinig bewerkt:", "2 Keukeningrediënten:", "3 Bewerkt:", "4 Ultrabewerkt:"]);
    await user.click(toggle);
    expect(toggle).toHaveAttribute("aria-expanded", "false");
    expect(screen.queryByTestId("nova-explain")).toBeNull();
  });
});

describe("Eten: the chip on a day row", () => {
  it("OFF and USER read 'NOVA n', ESTIMATE '± NOVA n', an unknown group has none", async () => {
    serve(page(fixture("food-day-partial.json")));
    render(<FoodView />);
    await ready();
    const chips = screen.getAllByTestId("nova-chip").map((c) => c.textContent);
    expect(chips).toEqual(["NOVA 1", "± NOVA 4", "NOVA 1"]); // melk (OFF), cola (ESTIMATE), zalm (USER); the QUICK row has null
  });

  it("the chip ends the note line of its row and is part of the row's accessible name", async () => {
    serve(page(fixture("food-day-partial.json")));
    render(<FoodView />);
    await ready();
    const cola = rowButton(/^Cola/);
    expect(cola).toHaveAccessibleName(/NOVA-groep 4, Ultrabewerkt, geschat\. /);
    const line = cola.querySelector(".fd-eline") as HTMLElement;
    expect(line.lastElementChild).toBe(within(line).getByTestId("nova-chip"));
    expect(text(line)).toBe("schatting ± NOVA 4");
    expect(rowButton(/^Halfvolle melk/)).toHaveAccessibleName(/NOVA-groep 1, Onbewerkt\. /);
    expect(rowButton(/^Zalm/)).toHaveAccessibleName(/NOVA-groep 1, Onbewerkt\. /);
  });

  it("a row without nova has no chip and no mention in its name", async () => {
    serve(page(fixture("food-day-partial.json")));
    render(<FoodView />);
    await ready();
    const quick = Array.from(document.querySelectorAll<HTMLElement>(".fd-entrybtn")).find((b) => !b.querySelector("[data-testid=nova-chip]") && /80/.test(b.textContent ?? "")) as HTMLElement;
    expect(quick).toBeDefined();
    expect(quick.getAttribute("aria-label")).not.toMatch(/NOVA/);
  });

  it("a Garmin row never shows a chip, even with a nova on the wire", async () => {
    const day = fixture("food-day-partial.json");
    const garmin: FoodEntry = { ...day.entries[0], id: 99, source: "GARMIN", name: "Garmin eten", brand: null, nova: { group: 4, source: "OFF" } };
    day.entries = [...day.entries, garmin];
    serve(page(day));
    render(<FoodView />);
    await ready();
    await waitFor(() => expect(screen.getAllByTestId("nova-chip")).toHaveLength(3));
    for (const b of Array.from(document.querySelectorAll("button")).filter((b) => /Garmin eten/.test(b.textContent ?? ""))) expect(b.querySelector("[data-testid=nova-chip]")).toBeNull();
  });

  it("an entry with a source this client does not know draws no chip (N17)", async () => {
    const day = fixture("food-day-partial.json");
    day.entries = day.entries.map((e) => (e.id === 52 ? { ...e, nova: { group: 1, source: "FUTURE" as "USER" } } : e));
    serve(page(day));
    render(<FoodView />);
    await ready();
    expect(screen.getAllByTestId("nova-chip").map((c) => c.textContent)).toEqual(["NOVA 1", "± NOVA 4"]);
    expect(rowButton(/^Zalm/).getAttribute("aria-label")).not.toMatch(/NOVA/);
  });

  it("English: 'NOVA group 4, Ultra-processed, estimated'", async () => {
    setActiveLang("en");
    serve(page(fixture("food-day-partial.json")));
    render(<FoodView />);
    await ready();
    expect(rowButton(/^Cola/)).toHaveAccessibleName(/NOVA group 4, Ultra-processed, estimated\./);
  });
});
