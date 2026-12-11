// ADR 0022 F18: results without kcal go below the others in a collapsed group; the coach can estimate instead.
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { AddPanel } from "@/components/food/AddPanel";
import { clearDraft } from "@/components/food/addDraft";
import { ProductStep } from "@/components/food/AmountStep";
import type { AddContext } from "@/components/food/addContext";
import type { FoodProduct } from "@/lib/api";
import { setActiveLang } from "@/lib/i18n";
import { json, product, serve, type Routes } from "./fixtures";

vi.mock("next/navigation", () => ({ useRouter: () => ({ push: vi.fn() }), usePathname: () => "/food", useSearchParams: () => new URLSearchParams() }));

beforeEach(() => {
  setActiveLang("nl");
  clearDraft();
  vi.useFakeTimers({ toFake: ["Date"], now: new Date("2026-12-01T08:00:00") });
});
afterEach(() => {
  vi.useRealTimers();
});

const FIXTURE = resolve(__dirname, "../../../tools/fixtures/_base/GET_food_products.json");
const fromFixture = (): { products: FoodProduct[] } => JSON.parse(readFileSync(FIXTURE, "utf8")) as { products: FoodProduct[] };
const NOKCAL = "Yoghurt Grieks met honing";
const NONE: Per = { kcal: null, proteinG: null, carbsG: null, fatG: null };
type Per = FoodProduct["per100"];

const coach = (enabled = true): Routes => ({
  "GET /api/coach/profile": json({ enabled, intakeDone: true }),
  "GET /api/coach/connection": json({ provider: "openai-compatible", providerName: "Google Gemini" }),
});
const panel = () => render(<AddPanel date="2026-12-01" isToday planned={[]} docked={false} onChanged={() => undefined} onCancel={() => undefined} />);
const search = async (q: string) => {
  // F31: with describing available the panel opens on Beschrijven; these tests are about Zoeken
  await userEvent.click(screen.getByRole("radio", { name: "Zoeken" }));
  await userEvent.type(screen.getByRole("textbox", { name: "Zoek een product of typ een barcode" }), q);
  await userEvent.click(screen.getByRole("button", { name: "Zoek" }));
};
const run = async (products: FoodProduct[], routes: Routes = coach()) => {
  serve({ ...routes, "GET /api/food/products?q=yoghurt": json({ products }), "GET /api/food/recipes?q=yoghurt": json({ recipes: [] }) });
  panel();
  await search("yoghurt");
};
const group = () => screen.queryByRole("button", { name: /^Zonder calorieën/ });

describe("Search: results without kcal (F18)", () => {
  it("mixed: known first, the unknown one in a group closed by default that opens on tap and closes again", async () => {
    await run(fromFixture().products);
    await screen.findByText("Skyr naturel");
    const toggle = group();
    expect(toggle).toHaveTextContent("Zonder calorieën (1)");
    expect(toggle).toHaveAttribute("aria-expanded", "false");
    expect(screen.queryByText(NOKCAL)).not.toBeInTheDocument();
    expect(screen.queryByText("Van deze producten kent Open Food Facts de calorieën niet.")).not.toBeInTheDocument();
    // the group sits below the known results
    const list = screen.getByRole("list", { name: "Zoeken" });
    expect(toggle!.compareDocumentPosition(list) & Node.DOCUMENT_POSITION_PRECEDING).toBeTruthy();

    await userEvent.click(toggle!);
    expect(toggle).toHaveAttribute("aria-expanded", "true");
    expect(screen.getByText(NOKCAL)).toBeInTheDocument();
    await userEvent.click(toggle!);
    expect(toggle).toHaveAttribute("aria-expanded", "false");
    expect(screen.queryByText(NOKCAL)).not.toBeInTheDocument();
  });

  it("all unknown: shown open with the line above and no group", async () => {
    const all = fromFixture().products.slice(0, 3).map((p) => ({ ...p, per100: NONE }));
    await run(all);
    expect(await screen.findByText("Van deze producten kent Open Food Facts de calorieën niet.")).toBeInTheDocument();
    expect(group()).not.toBeInTheDocument();
    expect(within(screen.getByRole("list", { name: "Zoeken" })).getAllByRole("button")).toHaveLength(3);
  });

  it("none unknown: no group, no line, no estimate link", async () => {
    await run(fromFixture().products.filter((p) => p.per100.kcal !== null));
    await screen.findByText("Skyr naturel");
    expect(group()).not.toBeInTheDocument();
    expect(screen.queryByText("Van deze producten kent Open Food Facts de calorieën niet.")).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Laat de coach schatten" })).not.toBeInTheDocument();
  });

  it("the estimate link opens Beschrijven with the search words filled in and the chosen meal kept", async () => {
    await run(fromFixture().products);
    await userEvent.click(await screen.findByRole("button", { name: "Laat de coach schatten" }));
    expect(await screen.findByLabelText("Wat heb je gegeten?")).toHaveValue("yoghurt");
    expect(screen.getByRole("radio", { name: "Beschrijven" })).toBeChecked();
  });

  it("the estimate link is hidden while describing is unavailable (coach off)", async () => {
    await run(fromFixture().products, coach(false));
    await screen.findByText("Skyr naturel");
    await waitFor(() => expect(screen.getByRole("button", { name: /^Zonder calorieën/ })).toBeInTheDocument());
    expect(screen.queryByRole("button", { name: "Laat de coach schatten" })).not.toBeInTheDocument();
  });
});

describe("Amount view of a product without kcal (F18.3)", () => {
  const ctx: AddContext = { date: "2026-12-01", defaultSlot: "BREAKFAST", chosenSlot: null, onSlot: () => undefined, onAdded: () => undefined, onChanged: () => undefined, onCancel: () => undefined };
  const unknown = product({ name: NOKCAL, per100: NONE });
  const step = (onEstimate?: (t: string) => void, p = unknown) => {
    serve({});
    return render(<ProductStep ctx={ctx} product={p} initial={{ amount: 100, unit: "g" }} backLabel="Zoeken" onBack={() => undefined} onEstimate={onEstimate} />);
  };

  it("shows the kcal-missing note and the estimate link with the product name", async () => {
    const onEstimate = vi.fn();
    step(onEstimate);
    expect(screen.getByText(/kent de calorieën van dit product niet/)).toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: "Laat de coach schatten" }));
    expect(onEstimate).toHaveBeenCalledWith(NOKCAL);
  });

  it("hides the link when describing is unavailable, and shows nothing for a product with kcal", () => {
    const { unmount } = step(undefined);
    expect(screen.getByText(/kent de calorieën van dit product niet/)).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Laat de coach schatten" })).not.toBeInTheDocument();
    unmount();
    step(vi.fn(), product());
    expect(screen.queryByText(/kent de calorieën van dit product niet/)).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Laat de coach schatten" })).not.toBeInTheDocument();
  });
});
