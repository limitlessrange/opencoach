// ADR 0042 (2026-12-26): the NOVA group on a product before it is added (search rows, "Eerder toegevoegd", the amount step).
import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { AddPanel } from "@/components/food/AddPanel";
import { clearDraft } from "@/components/food/addDraft";
import type { FoodProduct } from "@/lib/api";
import { setActiveLang } from "@/lib/i18n";
import answer from "../fixtures/adr0042/product.json";
import { json, onZoeken, serve } from "./fixtures";

vi.mock("next/navigation", () => ({ useRouter: () => ({ push: vi.fn(), replace: vi.fn() }), usePathname: () => "/food", useSearchParams: () => new URLSearchParams() }));

beforeEach(() => {
  setActiveLang("nl");
  clearDraft();
});

const products = answer.products as unknown as FoodProduct[];
const recent = (name: string, nova: { group: number; source: string } | null) => ({
  name,
  brand: null,
  source: "OFF",
  productCode: name,
  recipeId: null,
  amount: 60,
  unit: "g",
  kcal: 100,
  proteinG: 1,
  carbsG: 2,
  fatG: 3,
  per100: { kcal: 100, proteinG: 1, carbsG: 2, fatG: 3 },
  nova,
});
const panel = (items: ReturnType<typeof recent>[] = []) => {
  serve({
    "GET /api/food/recent?limit=20": json({ items }),
    "GET /api/food/products?q=yoghurt": json({ products }),
    "GET /api/food/recipes?q=yoghurt": json({ recipes: [] }),
  });
  onZoeken(render(<AddPanel date="2026-12-01" isToday planned={[]} docked={false} onChanged={() => undefined} onCancel={() => undefined} />));
};
const search = async () => {
  await userEvent.type(screen.getByRole("textbox", { name: "Zoek een product of typ een barcode" }), "yoghurt");
  await userEvent.click(screen.getByRole("button", { name: "Zoek" }));
};
const step = (name: string) => screen.getByRole("heading", { name }).closest("form") as HTMLElement;
const row = async (name: string) => (await screen.findByText(name)).closest("button") as HTMLButtonElement;

describe("NOVA on a product before it is added", () => {
  it("a search result with a group shows the chip and says the group last; one without shows none", async () => {
    panel();
    await search();

    const drink = await row("Yoghurtdrink aardbei");
    expect(within(drink).getByTestId("nova-chip")).toHaveTextContent("NOVA 4");
    expect(within(drink).getByTestId("nova-chip").parentElement).toHaveAttribute("aria-hidden", "true");
    expect(drink).toHaveAccessibleName(/\S, NOVA-groep 4, Ultrabewerkt$/);
    const quark = await row("Kwark");
    expect(within(quark).queryByTestId("nova-chip")).not.toBeInTheDocument();
    expect(quark.textContent).not.toContain("NOVA");
  });

  it("a recent item with an estimated group shows the chip with ±, one without a group none", async () => {
    panel([recent("Soep", { group: 4, source: "ESTIMATE" }), recent("Appel", null)]);

    const soup = await row("Soep");
    expect(within(soup).getByTestId("nova-chip")).toHaveTextContent("± NOVA 4");
    expect(soup).toHaveAccessibleName(/NOVA-groep 4, Ultrabewerkt, geschat$/);
    expect(within(await row("Appel")).queryByTestId("nova-chip")).not.toBeInTheDocument();
  });

  it.each(["OWN", "MEALIE"])("a recent %s entry shows no chip, also when a person set its group", async (source) => {
    panel([{ ...recent("Granola", { group: 3, source: "USER" }), source }, recent("Kaas", { group: 3, source: "USER" })]);

    expect(within(await row("Kaas")).getByTestId("nova-chip")).toHaveTextContent("NOVA 3");
    expect((await row("Granola")).textContent).not.toContain("NOVA");
  });

  it("the amount step of a product shows the chip on its own line under name and brand", async () => {
    panel();
    await search();
    await userEvent.click(await row("Yoghurtdrink aardbei"));

    const chip = within(step("Yoghurtdrink aardbei")).getByTestId("nova-chip");
    expect(chip).toHaveTextContent("NOVA 4");
    const line = chip.closest("p") as HTMLElement;
    expect(line.textContent).toBe("NOVA 4NOVA-groep 4, Ultrabewerkt");
    expect(line.previousElementSibling).toHaveTextContent("Optimel");
  });

  it("a recent re-add keeps Open Food Facts' group in the amount step", async () => {
    panel([recent("Yoghurt", { group: 1, source: "OFF" })]);
    await userEvent.click(await row("Yoghurt"));
    expect(within(step("Yoghurt")).getByTestId("nova-chip")).toHaveTextContent("NOVA 1");
  });

  it("a recent re-add of an estimated group shows none in the amount step", async () => {
    panel([recent("Soep", { group: 4, source: "ESTIMATE" })]);
    await userEvent.click(await row("Soep"));
    expect(within(step("Soep")).queryByTestId("nova-chip")).not.toBeInTheDocument();
  });
});
