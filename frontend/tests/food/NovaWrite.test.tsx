// ADR 0042 sections 5 (rows 10, 18-22), 6 and 8 on the write side: the NOVA chip on the estimate confirm list, the entry editor's radio group and its PATCH,
// the recent re-add, "Maak dit je vaste", the fixed meal editor (disclosure row per item, pick, pick back) and the estimate-macros body. Every
// request body is asserted; mocked answers are the ADR 0042 fixtures. Mirrors the app's NovaWriteTest.
import { cleanup, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { AddPanel } from "@/components/food/AddPanel";
import { EntryEditor } from "@/components/food/Entries";
import { FoodView } from "@/components/food/FoodView";
import { MakeFixed } from "@/components/food/MakeFixed";
import { CoachSettings } from "@/components/settings/CoachSettings";
import { estimateItemMacros, type FixedMeal, type FixedMealItem, type FoodDay, type FoodEstimate, type FoodRecentItem } from "@/lib/api";
import { itemsOf, withNovaPick } from "@/lib/fixedMeals";
import { recentInput } from "@/lib/food";
import { setActiveLang } from "@/lib/i18n";
import { novaPatch, novaSelected, novaSent, plainNova } from "@/lib/nova";
import { connection, integrations, profile, weight } from "../week/fixtures";
import { entry, json, plain, serve, type Routes } from "./fixtures";

vi.mock("next/navigation", () => ({ useRouter: () => ({ push: vi.fn(), replace: vi.fn() }), usePathname: () => "/food", useSearchParams: () => new URLSearchParams() }));
vi.mock("@/components/chat/CoachChat", () => ({ CoachChat: () => <div data-testid="dock-chat" /> }));

const adr = <T,>(name: string): T => JSON.parse(readFileSync(resolve(__dirname, "../../../docs/adr/0042-fixtures", name), "utf8")) as T;
const css = readFileSync(resolve(__dirname, "../../components/food/food.css"), "utf8");

beforeEach(() => {
  setActiveLang("nl");
  vi.useFakeTimers({ toFake: ["Date"], now: new Date("2026-12-13T12:00:00") });
});
afterEach(() => {
  cleanup();
  vi.useRealTimers();
  vi.unstubAllGlobals();
});

/** The text as drawn, without the no-break spaces and the curated soft hyphens. */
const shown = (el: Element): string => plainNova(plain(el.textContent));
const bodies = (fetch: ReturnType<typeof serve>, method: string, path: string): Record<string, unknown>[] =>
  fetch.mock.calls.filter((c) => c[0] === path && ((c[1] as RequestInit | undefined)?.method ?? "GET") === method).map((c) => JSON.parse(String((c[1] as RequestInit).body)) as Record<string, unknown>);

// ---------------------------------------------------------------------------------------------------------------------------------------
// rows 4 and 19: the estimate confirm list
// ---------------------------------------------------------------------------------------------------------------------------------------

const confirmRoutes = (estimate: FoodEstimate): Routes => ({
  "GET /api/coach/profile": json({ enabled: true, intakeDone: true }),
  "GET /api/coach/connection": json({ provider: "openai-compatible", providerName: "Google Gemini" }),
  "POST /api/food/estimate": json(estimate),
  "POST /api/food/entries": (body) => json({ ...(body as object), id: 1 }),
});
const openList = async (estimate: FoodEstimate = adr<FoodEstimate>("estimate-photo.json")) => {
  const fetch = serve(confirmRoutes(estimate));
  render(<AddPanel date="2026-12-13" isToday planned={[]} docked={false} onChanged={() => undefined} onCancel={() => undefined} />);
  await userEvent.click(screen.getByRole("radio", { name: "Beschrijven" }));
  await userEvent.type(await screen.findByLabelText("Wat heb je gegeten?"), "cola, zalm en aardappelen");
  await userEvent.click(screen.getByRole("button", { name: "Schat in" }));
  await screen.findByRole("heading", { name: "Schatting van de coach" });
  return fetch;
};
const itemLi = (name: string) =>
  within(document.querySelector(".fa-items") as HTMLElement)
    .getAllByRole("listitem")
    .find((li) => li.querySelector(".fa-itemname span")?.textContent === name) as HTMLElement;
const commit = async (fetch: ReturnType<typeof serve>, n = 3) => {
  await userEvent.click(screen.getByRole("button", { name: `${n} toevoegen` }));
  await waitFor(() => expect(bodies(fetch, "POST", "/api/food/entries")).toHaveLength(n));
  return bodies(fetch, "POST", "/api/food/entries");
};

describe("row 19: the estimate confirm list", () => {
  it("shows a read-only chip inline at the end of each item's note line, '±' for the estimate, none for an unknown group", async () => {
    await openList();
    const cola = itemLi("Coca-Cola Original Taste");
    const line = cola.querySelector(".fa-itemline") as HTMLElement;
    expect(line.lastElementChild).toBe(within(line).getByTestId("nova-chip"));
    expect(within(line).getByTestId("nova-chip")).toHaveTextContent("NOVA 4");
    expect(within(itemLi("Zalm")).getByTestId("nova-chip")).toHaveTextContent("± NOVA 1");
    expect(within(itemLi("Aardappelen")).queryByTestId("nova-chip")).toBeNull();
    // read-only: no control for it, not even in Aanpassen
    await userEvent.click(within(itemLi("Zalm")).getByRole("button", { name: "Aanpassen: Zalm" }));
    expect(within(itemLi("Zalm")).queryByRole("radio", { name: /Onbewerkt/ })).toBeNull();
  });

  it("the chip is part of the item's spoken line", async () => {
    await openList();
    expect(itemLi("Zalm").querySelector(".ui-sr")?.textContent).toMatch(/, NOVA-groep 1, Onbewerkt, geschat$/);
    expect(itemLi("Aardappelen").querySelector(".ui-sr")?.textContent).not.toMatch(/NOVA/);
  });

  it("the POST carries {group, source} of each item; an item without one sends no key", async () => {
    const fetch = await openList();
    const [cola, zalm, aardappel] = await commit(fetch);
    expect(cola.nova).toEqual({ group: 4, source: "OFF" });
    expect(zalm.nova).toEqual({ group: 1, source: "ESTIMATE" });
    expect(aardappel).not.toHaveProperty("nova");
  });

  it("Aanpassen of the amount, the kcal and the name keeps the group, in the chip and in the POST", async () => {
    const fetch = await openList();
    await userEvent.click(within(itemLi("Zalm")).getByRole("button", { name: "Aanpassen: Zalm" }));
    const li = itemLi("Zalm");
    const amount = within(li).getByLabelText("Hoeveelheid", { selector: "input" });
    await userEvent.clear(amount);
    await userEvent.type(amount, "250");
    const kcal = within(li).getByLabelText("Calorieën (kcal)");
    await userEvent.clear(kcal);
    // 250 g scales the macros to 50 g protein and 35 g fat (issue 26): a kcal of its own has to fit them (the S1 macro check)
    await userEvent.type(kcal, "546");
    const name = within(li).getByLabelText("Naam");
    await userEvent.clear(name);
    await userEvent.type(name, "Gerookte zalm");
    expect(within(li).getByTestId("nova-chip")).toHaveTextContent("± NOVA 1");
    const posts = await commit(fetch);
    expect(posts[1]).toMatchObject({ name: "Gerookte zalm", amount: 250, kcal: 546, nova: { group: 1, source: "ESTIMATE" } });
  });

  it("a source this client does not know draws no chip and the POST sends nova null (N17)", async () => {
    const estimate = adr<FoodEstimate>("estimate-photo.json");
    estimate.items[1] = { ...estimate.items[1], nova: { group: 2, source: "FUTURE" as "OFF" } };
    const fetch = await openList(estimate);
    expect(within(itemLi("Zalm")).queryByTestId("nova-chip")).toBeNull();
    const posts = await commit(fetch);
    expect(posts[1]).toHaveProperty("nova", null);
  });
});

// ---------------------------------------------------------------------------------------------------------------------------------------
// row 20: the recent re-add
// ---------------------------------------------------------------------------------------------------------------------------------------

const recent = (over: Partial<FoodRecentItem>): FoodRecentItem => ({
  name: "Granola",
  brand: null,
  source: "ESTIMATE",
  productCode: null,
  recipeId: null,
  amount: 40,
  unit: "g",
  kcal: 140,
  proteinG: 3,
  carbsG: 25,
  fatG: 3,
  per100: null,
  ...over,
});

describe("row 20: a recent re-add", () => {
  it("ESTIMATE and QUICK send the item's {group, source} as it is (a USER choice stays USER); OFF, OWN and recipe items none; an unknown source null", () => {
    const at = (r: FoodRecentItem) => recentInput(r, "2026-12-13", "LUNCH");
    expect(at(recent({ nova: { group: 3, source: "USER" } }))).toMatchObject({ source: "ESTIMATE", nova: { group: 3, source: "USER" } });
    expect(at(recent({ source: "QUICK", nova: { group: 1, source: "ESTIMATE" } }))).toMatchObject({ source: "QUICK", nova: { group: 1, source: "ESTIMATE" } });
    expect(at(recent({ source: "OFF", productCode: "871", nova: { group: 3, source: "OFF" } }))).not.toHaveProperty("nova");
    expect(at(recent({ source: "OWN", ownProductId: 5, nova: { group: 2, source: "USER" } }))).not.toHaveProperty("nova");
    expect(at(recent({ source: "MEALIE", recipeId: "r-1", nova: { group: 2, source: "USER" } }))).not.toHaveProperty("nova");
    expect(at(recent({ nova: { group: 4, source: "MAGIC" as "OFF" } }))).toHaveProperty("nova", null);
    expect(at(recent({ nova: null }))).not.toHaveProperty("nova");
  });

  it("a recipe-less PLANNED or MEALIE item is not quick-re-addable (N18 as corrected, as the app's canQuickAdd): no body, nothing is sent", () => {
    expect(recentInput(recent({ source: "PLANNED", nova: { group: 1, source: "USER" } }), "2026-12-13", "LUNCH")).toBeNull();
    expect(recentInput(recent({ source: "MEALIE", recipeId: null, nova: { group: 1, source: "USER" } }), "2026-12-13", "LUNCH")).toBeNull();
  });

  it("the '+' of a recent ESTIMATE item posts its USER group", async () => {
    const fetch = serve({
      "GET /api/food/recent?limit=20": json({ items: [recent({ nova: { group: 3, source: "USER" } })] }),
      "POST /api/food/entries": () => json(entry({ id: 1, name: "Granola" }), 201),
    });
    render(<AddPanel date="2026-12-13" isToday planned={[]} docked={false} onChanged={() => undefined} onCancel={() => undefined} />);
    await userEvent.click(screen.getByRole("radio", { name: /^(Zoeken)$/ }));
    await screen.findByText("Granola");
    await userEvent.selectOptions(screen.getByRole("combobox", { name: /Maaltijd/ }), "LUNCH");
    await userEvent.click(screen.getByRole("button", { name: /^Granola toevoegen/ }));
    await waitFor(() => expect(bodies(fetch, "POST", "/api/food/entries")).toHaveLength(1));
    expect(bodies(fetch, "POST", "/api/food/entries")[0]).toMatchObject({ source: "ESTIMATE", nova: { group: 3, source: "USER" } });
  });
});

// ---------------------------------------------------------------------------------------------------------------------------------------
// rows 10, section 8: the entry editor
// ---------------------------------------------------------------------------------------------------------------------------------------

const dayFixture = (): FoodDay => adr<FoodDay>("food-day-partial.json");
const openEntry = async (name: RegExp, day: FoodDay = dayFixture()) => {
  const fetch = serve({
    "GET /api/food": json(day),
    "PATCH /api/food/entries/51": (body) => json({ ...day.entries[0], ...(body as object) }),
    "PATCH /api/food/entries/55": (body) => json({ ...day.entries[1], ...(body as object) }),
    "PATCH /api/food/entries/52": (body) => json({ ...day.entries[2], ...(body as object) }),
    "PATCH /api/food/entries/54": (body) => json({ ...day.entries[3], ...(body as object) }),
  });
  render(<FoodView />);
  await screen.findByRole("heading", { level: 1 });
  await userEvent.click(screen.getByRole("button", { name }));
  const form = document.querySelector("form.fd-editor") as HTMLElement;
  return { fetch, form };
};
/** Holds the answer of one request (the others go to the `serve` mock): `seen()` once it was sent, `release(res)` answers it. */
const holdRequest = (base: ReturnType<typeof serve>, method: string, path: string) => {
  let sent = false;
  let answer: (r: Response) => void = () => undefined;
  vi.stubGlobal(
    "fetch",
    vi.fn((p: string, init?: RequestInit) => {
      if (p === path && (init?.method ?? "GET") === method) {
        sent = true;
        return new Promise<Response>((res) => (answer = res));
      }
      return base(p, init);
    }),
  );
  return { seen: () => sent, release: (r: Response) => answer(r) };
};
const radio = (form: HTMLElement, name: string) => within(form).getByRole("radio", { name });
const patchOf = async (fetch: ReturnType<typeof serve>, form: HTMLElement, id: number) => {
  await userEvent.click(within(form).getByRole("button", { name: "Opslaan" }));
  await waitFor(() => expect(bodies(fetch, "PATCH", `/api/food/entries/${id}`)).toHaveLength(1));
  return bodies(fetch, "PATCH", `/api/food/entries/${id}`)[0];
};

describe("row 10: the entry editor's NOVA control and its PATCH", () => {
  it("is a labelled radio group of five native radios (1-4, Onbekend) that opens on the stored group", async () => {
    const { form } = await openEntry(/^Zalm/);
    const group = within(form).getByRole("radiogroup", { name: "NOVA-groep" });
    const radios = within(group).getAllByRole("radio");
    expect(radios.map((r) => r.getAttribute("aria-label"))).toEqual(["1, Onbewerkt", "2, Keukeningrediënt", "3, Bewerkt", "4, Ultrabewerkt", "Onbekend"]);
    expect(radios.every((r) => r instanceof HTMLInputElement && r.type === "radio")).toBe(true);
    expect(radios.map((r) => (r as HTMLInputElement).checked)).toEqual([true, false, false, false, false]);
    expect(shown(group.querySelectorAll("label")[3])).toBe("4 · Ultrabewerkt");
  });

  it("an entry without a group opens on Onbekend", async () => {
    const { form } = await openEntry(/^Snel ingevoerd/);
    expect((radio(form, "Onbekend") as HTMLInputElement).checked).toBe(true);
  });

  it("the from-line under it names the stored source: Door jou gekozen, Geschat, Van Open Food Facts; none when no group is stored", async () => {
    let r = await openEntry(/^Zalm/);
    expect(within(r.form).getByTestId("nova-from")).toHaveTextContent("Door jou gekozen");
    cleanup();
    r = await openEntry(/^Cola/);
    expect(within(r.form).getByTestId("nova-from")).toHaveTextContent("Geschat");
    cleanup();
    r = await openEntry(/^Halfvolle melk/);
    expect(within(r.form).getByTestId("nova-from")).toHaveTextContent("Van Open Food Facts");
    cleanup();
    r = await openEntry(/^Snel ingevoerd/);
    expect(within(r.form).queryByTestId("nova-from")).toBeNull();
  });

  it("a save with no pick leaves nova out of the PATCH", async () => {
    const { fetch, form } = await openEntry(/^Zalm/);
    expect(await patchOf(fetch, form, 52)).not.toHaveProperty("nova");
  });

  it("an amount edit alone leaves nova out of the PATCH", async () => {
    const { fetch, form } = await openEntry(/^Zalm/);
    const amount = within(form).getByLabelText("Hoeveelheid", { selector: "input" });
    await userEvent.clear(amount);
    await userEvent.type(amount, "150");
    const sent = await patchOf(fetch, form, 52);
    expect(sent).toMatchObject({ amount: 150 });
    expect(sent).not.toHaveProperty("nova");
  });

  it("a different pick sends {group: n} alone (no source)", async () => {
    const { fetch, form } = await openEntry(/^Zalm/);
    await userEvent.click(radio(form, "3, Bewerkt"));
    expect((await patchOf(fetch, form, 52)).nova).toEqual({ group: 3 });
  });

  it("Onbekend sends {group: null} when a group was stored, and nothing when none was", async () => {
    let r = await openEntry(/^Zalm/);
    await userEvent.click(radio(r.form, "Onbekend"));
    expect((await patchOf(r.fetch, r.form, 52)).nova).toEqual({ group: null });
    cleanup();
    r = await openEntry(/^Snel ingevoerd/);
    await userEvent.click(radio(r.form, "Onbekend"));
    expect(await patchOf(r.fetch, r.form, 54)).not.toHaveProperty("nova");
  });

  it("picking and picking back sends nothing", async () => {
    const { fetch, form } = await openEntry(/^Zalm/);
    await userEvent.click(radio(form, "4, Ultrabewerkt"));
    await userEvent.click(radio(form, "1, Onbewerkt"));
    expect(await patchOf(fetch, form, 52)).not.toHaveProperty("nova");
  });

  it("an OFF entry (amount recompute) takes the pick next to its amount and unit", async () => {
    const { fetch, form } = await openEntry(/^Halfvolle melk/);
    await userEvent.click(radio(form, "4, Ultrabewerkt"));
    const sent = await patchOf(fetch, form, 51);
    expect(sent).toMatchObject({ amount: 200, unit: "ml", nova: { group: 4 } });
  });

  it("a QUICK entry without a group takes a pick", async () => {
    const { fetch, form } = await openEntry(/^Snel ingevoerd/);
    await userEvent.click(radio(form, "2, Keukeningrediënt"));
    expect((await patchOf(fetch, form, 54)).nova).toEqual({ group: 2 });
  });

  it("has no control for a GARMIN entry", () => {
    render(
      <ul>
        <EntryEditor entry={entry({ source: "GARMIN", productCode: null, per100: null, nova: { group: 4, source: "OFF" } })} onClose={() => undefined} onSaved={() => undefined} onDeleted={() => undefined} onGone={() => undefined} />
      </ul>,
    );
    expect(screen.queryByTestId("nova-field")).toBeNull();
    expect(screen.queryByRole("radiogroup")).toBeNull();
  });

  it("sits after the nutrition fields and the meal, before the vitamins and minerals block", () => {
    render(
      <ul>
        <EntryEditor
          entry={entry({ source: "ESTIMATE", productCode: null, per100: null, micros: { vitaminD: 11 }, nova: { group: 4, source: "ESTIMATE" } })}
          onClose={() => undefined}
          onSaved={() => undefined}
          onDeleted={() => undefined}
          onGone={() => undefined}
        />
      </ul>,
    );
    const field = screen.getByTestId("nova-field");
    const before = (a: Element, b: Element) => expect(a.compareDocumentPosition(b) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    before(screen.getByLabelText("Calorieën (kcal)"), field);
    before(document.getElementById("fe-slot") as HTMLElement, field);
    before(field, screen.getByTestId("micros-item"));
  });

  it("N21: the radios are disabled while the save is in flight and come back with the answer", async () => {
    const { fetch, form } = await openEntry(/^Zalm/);
    const gate = holdRequest(fetch, "PATCH", "/api/food/entries/52");
    await userEvent.click(radio(form, "3, Bewerkt"));
    expect(within(form).getAllByRole("radio").every((r) => !(r as HTMLInputElement).disabled)).toBe(true);
    await userEvent.click(within(form).getByRole("button", { name: "Opslaan" }));
    await waitFor(() => expect(gate.seen()).toBe(true));
    const radios = within(form).getAllByRole("radio");
    expect(radios).toHaveLength(5);
    expect(radios.every((r) => (r as HTMLInputElement).disabled)).toBe(true);
    gate.release(json({ ...dayFixture().entries[2], nova: { group: 3, source: "USER" } }));
    await waitFor(() => expect(document.querySelector("form.fd-editor")).toBeNull());
  });

  it("arrow keys move and pick inside the group; a pick keeps the focus on the picked option", async () => {
    const { form } = await openEntry(/^Zalm/);
    const first = radio(form, "1, Onbewerkt");
    await userEvent.click(first);
    expect(first).toHaveFocus();
    await userEvent.keyboard("{ArrowDown}");
    const second = radio(form, "2, Keukeningrediënt") as HTMLInputElement;
    expect(second.checked).toBe(true);
    expect(second).toHaveFocus();
    await userEvent.click(radio(form, "4, Ultrabewerkt"));
    expect(radio(form, "4, Ultrabewerkt")).toHaveFocus();
  });

  it("each option is at least 44 px (the tap token) and the selected one uses the one selection accent for every group", () => {
    expect(css).toMatch(/\.fd-novaopt label \{[^}]*min-height: var\(--tap-min\)/);
    const checked = css.match(/\.fd-novaopt input:checked \+ label::before \{([^}]*)\}/)?.[1] ?? "";
    expect(checked).toContain("border-color: var(--accent-text)");
    expect(checked).toContain("background-clip: content-box"); // the inner dot (no gradient: design-anti-patterns)
    const mark = css.match(/\.fd-novaopt label::before \{([^}]*)\}/)?.[1] ?? "";
    expect(mark).toMatch(/width: calc\(20 \* var\(--gl\)\)/); // grows with the text (#320)
    expect(mark).toContain("1.5px solid var(--ink3)");
    // real radio marks, not a segmented slab
    const group = css.match(/\.fd-novaopts \{([^}]*)\}/)?.[1] ?? "";
    expect(group).not.toMatch(/background|box-shadow|padding/);
    expect(css).not.toMatch(/data-group|fd-novaopt[^{]*\[data-/);
  });

  it("forced colors: the checked dot keeps its own colours (a background-clip dot is otherwise lost)", () => {
    const forced = css.match(/@media \(forced-colors: active\) \{\s*\.fd-novaopt input:checked \+ label::before \{([^}]*)\}\s*\}/)?.[1] ?? "";
    expect(forced).toContain("forced-color-adjust: none");
    expect(forced).toContain("border-color: Highlight");
    expect(forced).toContain("background-color: Highlight");
  });

  it("the explain disclosure sits inside the field block (indented with it), is collapsed, opens with bold leads and keeps the focus on itself", async () => {
    const { form } = await openEntry(/^Zalm/);
    const field = within(form).getByTestId("nova-field");
    const toggle = within(field).getByRole("button", { name: "Wat zijn de NOVA-groepen?" });
    expect(toggle).toHaveAttribute("aria-expanded", "false");
    expect(toggle.querySelector("svg")).not.toBeNull();
    await userEvent.click(toggle);
    expect(toggle).toHaveAttribute("aria-expanded", "true");
    expect(toggle).toHaveFocus();
    const rows = within(within(field).getByTestId("nova-explain")).getAllByRole("listitem");
    expect(rows).toHaveLength(4);
    expect(rows[3].querySelector("b")?.textContent).toMatch(/^4 Ultra.?bewerkt:$/);
    // the radio group stays where it was and keeps its value
    expect((radio(form, "1, Onbewerkt") as HTMLInputElement).checked).toBe(true);
  });
});

// ---------------------------------------------------------------------------------------------------------------------------------------
// rows 21 and 22 (and 18): "Maak dit je vaste" and the fixed meal editor
// ---------------------------------------------------------------------------------------------------------------------------------------

const ALL: FixedMeal["weekdays"] = ["MONDAY", "TUESDAY", "WEDNESDAY", "THURSDAY", "FRIDAY", "SATURDAY", "SUNDAY"];
const oats: FixedMealItem = { name: "Havermout", amount: 60, unit: "g", kcal: 225, proteinG: 8, carbsG: 38, fatG: 4, nova: { group: 1, source: "OFF" } };
const milk: FixedMealItem = { name: "Melk", amount: 200, unit: "ml", kcal: 92, proteinG: null, carbsG: null, fatG: null, nova: { group: 1, source: "ESTIMATE" } };
const pils: FixedMealItem = { name: "Pils", amount: 500, unit: "ml", kcal: 215, proteinG: 2.5, carbsG: 18, fatG: 0 };
const meal = (its: FixedMealItem[]): FixedMeal => ({ id: "fm-1", slot: "BREAKFAST", name: "Ontbijt", weekdays: ALL, items: its, since: "2026-11-30", madeFrom: null });
const settings = (meals: FixedMeal[]): Routes => ({
  "GET /api/integrations": json(integrations()),
  "GET /api/coach/profile": json(profile({ fixedMeals: meals })),
  "GET /api/weight": json(weight()),
  "GET /api/coach/connection": json(connection()),
  "PUT /api/coach/profile": (body) => json(body),
  "POST /api/food/estimate-macros": json({ proteinG: 3, carbsG: 4, fatG: 3.5, alcoholG: null, filled: ["proteinG", "carbsG", "fatG"] }),
});
const putItems = (fetch: ReturnType<typeof serve>): FixedMealItem[] => (bodies(fetch, "PUT", "/api/coach/profile")[0] as { fixedMeals: FixedMeal[] }).fixedMeals[0].items;
const openMeal = async (m: FixedMeal) => {
  const fetch = serve(settings([m]));
  render(<CoachSettings />);
  await userEvent.click(await screen.findByRole("button", { name: /Vaste maaltijd: / }));
  return { fetch, form: screen.getByRole("form", { name: "Vaste maaltijd" }) };
};
const itemLis = (form: HTMLElement) => within(within(form).getByRole("region", { name: "Onderdelen" })).getAllByRole("listitem");
const row = (li: HTMLElement) => within(li).getByRole("button", { name: /^NOVA-groep/ });
const pick = async (li: HTMLElement, name: string) => {
  if (row(li).getAttribute("aria-expanded") !== "true") await userEvent.click(row(li));
  await userEvent.click(within(li).getByRole("radio", { name }));
};
const saveMeal = async (fetch: ReturnType<typeof serve>, form: HTMLElement) => {
  await userEvent.click(within(form).getByRole("button", { name: "Opslaan" }));
  await waitFor(() => expect(fetch.calls()).toContain("PUT /api/coach/profile"));
  return putItems(fetch);
};

describe("row 21: 'Maak dit je vaste' keeps each entry's {group, source}", () => {
  const logged = [
    entry({ id: 1, slot: "DINNER", source: "ESTIMATE", name: "Zalm", brand: null, amount: 125, unit: "g", kcal: 260, proteinG: 25, carbsG: 0, fatG: 17.5, productCode: null, per100: null, nova: { group: 1, source: "USER" } }),
    entry({ id: 2, slot: "DINNER", source: "OFF", name: "Cola", amount: 330, unit: "ml", kcal: 139, nova: { group: 4, source: "OFF" } }),
    entry({ id: 3, slot: "DINNER", source: "QUICK", name: "Koekje", brand: null, amount: 1, unit: "serving", kcal: 80, productCode: null, per100: null, nova: null }),
    entry({ id: 4, slot: "DINNER", source: "ESTIMATE", name: "Rijst", brand: null, amount: 100, unit: "g", kcal: 130, productCode: null, per100: null, nova: { group: 2, source: "MAGIC" as "OFF" } }),
  ];
  it("itemsOf carries a known {group, source}, and no key for none or a source not read", () => {
    const its = itemsOf(logged);
    expect(its[0].nova).toEqual({ group: 1, source: "USER" });
    expect(its[1].nova).toEqual({ group: 4, source: "OFF" });
    expect(its[2]).not.toHaveProperty("nova");
    expect(its[3]).not.toHaveProperty("nova");
  });
  it("the PUT of the tap carries the items' nova", async () => {
    const fetch = serve({ "GET /api/coach/profile": json(profile({ fixedMeals: [] })), "PUT /api/coach/profile": (body) => json(body) });
    render(<MakeFixed slot="DINNER" entries={logged} onMade={() => undefined} />);
    await userEvent.click(screen.getByRole("button", { name: /Maak dit je vaste/ }));
    await waitFor(() => expect(fetch.calls()).toContain("PUT /api/coach/profile"));
    const items = putItems(fetch);
    expect(items[0].nova).toEqual({ group: 1, source: "USER" });
    expect(items[1].nova).toEqual({ group: 4, source: "OFF" });
    expect(items[2]).not.toHaveProperty("nova");
  });
});

describe("row 22 (N20): the fixed meal editor", () => {
  it("shows per item one disclosure row 'NOVA-groep' + the chosen option (Onbekend for none), collapsed, with a chevron", async () => {
    const { form } = await openMeal(meal([oats, milk, pils]));
    const lis = itemLis(form);
    expect(lis.map((li) => shown(within(li).getByTestId("nova-value")))).toEqual(["1 · Onbewerkt", "1 · Onbewerkt", "Onbekend"]);
    for (const li of lis) {
      expect(row(li)).toHaveAttribute("aria-expanded", "false");
      expect(row(li).querySelector("svg")).not.toBeNull();
      expect(within(li).queryByRole("radiogroup")).toBeNull();
    }
    expect(row(lis[0])).toHaveAccessibleName("NOVA-groep, 1, Onbewerkt, Havermout");
  });

  it("opens the same radio group and the explain disclosure is there once per page, after the item list", async () => {
    const { form } = await openMeal(meal([oats, milk, pils]));
    const lis = itemLis(form);
    await userEvent.click(row(lis[1]));
    expect(row(lis[1])).toHaveAttribute("aria-expanded", "true");
    const group = within(lis[1]).getByRole("radiogroup", { name: "NOVA-groep, Melk" });
    expect(within(group).getAllByRole("radio")).toHaveLength(5);
    expect(within(form).getAllByRole("button", { name: "Wat zijn de NOVA-groepen?" })).toHaveLength(1);
    const list = lis[0].parentElement as HTMLElement;
    const explain = within(form).getByRole("button", { name: "Wat zijn de NOVA-groepen?" });
    expect(list.compareDocumentPosition(explain) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(list.contains(explain)).toBe(false);
  });

  it("N21: the disclosure rows and an open radio group are disabled while the save is in flight", async () => {
    const { fetch, form } = await openMeal(meal([oats, milk]));
    const lis = itemLis(form);
    await userEvent.click(row(lis[0]));
    expect(within(lis[0]).getAllByRole("radio").every((r) => !(r as HTMLInputElement).disabled)).toBe(true);
    const gate = holdRequest(fetch, "PUT", "/api/coach/profile");
    await userEvent.click(within(form).getByRole("button", { name: "Opslaan" }));
    await waitFor(() => expect(gate.seen()).toBe(true));
    expect(row(lis[0])).toBeDisabled();
    expect(row(lis[1])).toBeDisabled();
    expect(within(lis[0]).getAllByRole("radio").every((r) => (r as HTMLInputElement).disabled)).toBe(true);
    gate.release(json(profile({ fixedMeals: [meal([oats, milk])] })));
    await waitFor(() => expect(screen.queryByRole("form", { name: "Vaste maaltijd" })).toBeNull());
  });

  it("Opslaan with nothing touched sends every item's nova exactly as it was", async () => {
    const { fetch, form } = await openMeal(meal([oats, milk, pils]));
    const sent = await saveMeal(fetch, form);
    expect(sent.map((i) => i.nova)).toEqual([{ group: 1, source: "OFF" }, { group: 1, source: "ESTIMATE" }, undefined]);
    expect(sent[2]).not.toHaveProperty("nova");
  });

  it("a pick sets {group, USER}, Onbekend sets none, and each item is its own", async () => {
    const { fetch, form } = await openMeal(meal([oats, milk, pils]));
    const lis = itemLis(form);
    await pick(lis[0], "4, Ultrabewerkt");
    await pick(lis[1], "Onbekend");
    await pick(lis[2], "2, Keukeningrediënt");
    expect(lis.map((li) => shown(within(li).getByTestId("nova-value")))).toEqual(["4 · Ultrabewerkt", "Onbekend", "2 · Keukeningrediënt"]);
    const sent = await saveMeal(fetch, form);
    expect(sent[0].nova).toEqual({ group: 4, source: "USER" });
    expect(sent[1]).not.toHaveProperty("nova");
    expect(sent[2].nova).toEqual({ group: 2, source: "USER" });
  });

  it("an amount edit keeps a pick and keeps an untouched group", async () => {
    const { fetch, form } = await openMeal(meal([oats, milk]));
    const lis = itemLis(form);
    await pick(lis[0], "4, Ultrabewerkt");
    for (const [i, value] of [["Havermout", "90"], ["Melk", "300"]] as const) {
      const box = within(form).getByRole("textbox", { name: `${i}, Hoeveelheid (${i === "Melk" ? "ml" : "g"})` });
      await userEvent.clear(box);
      await userEvent.type(box, value);
    }
    const sent = await saveMeal(fetch, form);
    expect(sent[0]).toMatchObject({ amount: 90, nova: { group: 4, source: "USER" } });
    expect(sent[1]).toMatchObject({ amount: 300, nova: { group: 1, source: "ESTIMATE" } });
  });

  it("picking another group and picking the opening group again restores the original: an OFF item is not marked USER", async () => {
    const { fetch, form } = await openMeal(meal([oats, milk, pils]));
    const lis = itemLis(form);
    await pick(lis[0], "4, Ultrabewerkt");
    await pick(lis[0], "1, Onbewerkt");
    await pick(lis[1], "3, Bewerkt");
    await pick(lis[1], "1, Onbewerkt");
    await pick(lis[2], "3, Bewerkt");
    await pick(lis[2], "Onbekend");
    const sent = await saveMeal(fetch, form);
    expect(sent[0].nova).toEqual({ group: 1, source: "OFF" });
    expect(sent[1].nova).toEqual({ group: 1, source: "ESTIMATE" });
    expect(sent[2]).not.toHaveProperty("nova");
  });

  it("a pick keeps the focus on the picked option, the disclosure row keeps it on itself", async () => {
    const { form } = await openMeal(meal([oats]));
    const li = itemLis(form)[0];
    await userEvent.click(row(li));
    expect(row(li)).toHaveFocus();
    await userEvent.click(within(li).getByRole("radio", { name: "3, Bewerkt" }));
    expect(within(li).getByRole("radio", { name: "3, Bewerkt" })).toHaveFocus();
    expect(row(li)).toHaveAttribute("aria-expanded", "true");
    await userEvent.click(row(li));
    expect(row(li)).toHaveFocus();
    expect(within(li).queryByRole("radiogroup")).toBeNull();
  });

  it("row 18: the estimate-macros body sends nova null while the item keeps its own for the save", async () => {
    const { fetch, form } = await openMeal(meal([milk, oats]));
    await userEvent.click(await within(form).findByRole("button", { name: "Melk, Laat de coach schatten" }));
    await waitFor(() => expect(bodies(fetch, "POST", "/api/food/estimate-macros")).toHaveLength(1));
    const body = bodies(fetch, "POST", "/api/food/estimate-macros")[0] as { item: FixedMealItem };
    expect(body.item).toHaveProperty("nova", null);
    expect(body.item).toMatchObject({ name: "Melk", amount: 200 });
    await within(form).findByText(/^De coach vulde aan/);
    const sent = await saveMeal(fetch, form);
    expect(sent[0]).toMatchObject({ name: "Melk", proteinG: 3, nova: { group: 1, source: "ESTIMATE" } });
  });

  it("estimateItemMacros itself never puts the item's nova in the body", async () => {
    const fetch = serve({ "POST /api/food/estimate-macros": json({ proteinG: null, carbsG: null, fatG: null, alcoholG: null, filled: [] }) });
    await estimateItemMacros({ ...milk, nova: { group: 4, source: "USER" } }, "nl");
    const sent = bodies(fetch, "POST", "/api/food/estimate-macros")[0] as { item: FixedMealItem };
    expect(sent.item.nova).toBeNull();
  });

  it("an item whose source this client does not read shows Onbekend and is never sent back", async () => {
    const { fetch, form } = await openMeal(meal([{ ...oats, nova: { group: 2, source: "FUTURE" as "OFF" } }]));
    expect(shown(within(itemLis(form)[0]).getByTestId("nova-value"))).toBe("Onbekend");
    expect((await saveMeal(fetch, form))[0]).not.toHaveProperty("nova");
  });
});

// ---------------------------------------------------------------------------------------------------------------------------------------
// the pure rules both editors share
// ---------------------------------------------------------------------------------------------------------------------------------------

describe("the write rules", () => {
  it("the PATCH key is the choice against the stored group", () => {
    expect(novaPatch({ group: 1, source: "USER" }, 1)).toBeNull();
    expect(novaPatch({ group: 1, source: "USER" }, 4)).toEqual({ group: 4 });
    expect(novaPatch({ group: 1, source: "USER" }, null)).toEqual({ group: null });
    expect(novaPatch(null, null)).toBeNull();
    expect(novaPatch(undefined, 2)).toEqual({ group: 2 });
    expect(novaPatch({ group: 2, source: "FUTURE" as "OFF" }, null)).toBeNull();
  });

  it("sent keeps a known source and drops the rest; selected reads the same", () => {
    expect(novaSent({ group: 3, source: "OFF" })).toEqual({ group: 3, source: "OFF" });
    expect(novaSent({ group: 3, source: "MAGIC" as "OFF" })).toBeNull();
    expect(novaSent({ group: 7, source: "USER" })).toBeNull();
    expect(novaSent(null)).toBeNull();
    expect(novaSelected({ group: 3, source: "MAGIC" as "OFF" })).toBeNull();
    expect(novaSelected({ group: 3, source: "USER" })).toBe(3);
  });

  it("withNovaPick: a group is USER, Onbekend none, the original group restores the original", () => {
    const opened = oats;
    expect(withNovaPick(opened, opened.nova, 4).nova).toEqual({ group: 4, source: "USER" });
    expect(withNovaPick(opened, opened.nova, null)).not.toHaveProperty("nova");
    expect(withNovaPick(withNovaPick(opened, opened.nova, 4), opened.nova, 1).nova).toEqual({ group: 1, source: "OFF" });
    expect(withNovaPick(withNovaPick(pils, undefined, 3), undefined, null)).not.toHaveProperty("nova");
  });
});
