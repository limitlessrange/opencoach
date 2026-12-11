import { readFileSync } from "node:fs";
import { join } from "node:path";
import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { AddPanel } from "@/components/food/AddPanel";
import { clearDraft } from "@/components/food/addDraft";
import { setActiveLang } from "@/lib/i18n";
import { entry, json, onZoeken, problem, serve } from "./fixtures";

vi.mock("next/navigation", () => ({
  useRouter: () => ({ push: vi.fn(), replace: vi.fn() }),
  usePathname: () => "/food",
  useSearchParams: () => new URLSearchParams(),
}));

// ADR 0022 F29 / D87: "Eerder toegevoegd" lists the picked meal's items first, then a group break, then the rest
const item = (name: string, code: string, slots?: string[]) => ({
  name,
  brand: "Huismerk",
  source: "OFF",
  productCode: code,
  recipeId: null,
  amount: 60,
  unit: "g",
  kcal: 100,
  proteinG: 1,
  carbsG: 2,
  fatG: 3,
  per100: null,
  ...(slots ? { slots } : {}),
});
const server = [
  item("Havermout", "1", ["BREAKFAST"]),
  item("Melk", "2", ["BREAKFAST", "DINNER"]),
  item("Brood", "3", ["LUNCH"]),
  item("Yoghurt", "4", ["BREAKFAST", "SNACK"]),
  item("Bol", "5", ["SNACK"]),
  item("Koekje", "6", ["SNACK"]),
];
const RECENT = "GET /api/food/recent?limit=20";
const names = () => Array.from(document.querySelectorAll(".fa-rowname")).map((n) => n.textContent);
const picker = () => screen.getByRole("combobox", { name: /Maaltijd/ });
const plus = (name: string) => screen.getByRole("button", { name: new RegExp(`^${name} toevoegen`) });
const posts = (fetch: ReturnType<typeof serve>) =>
  fetch.mock.calls.filter((c) => (c[1] as RequestInit | undefined)?.method === "POST").map((c) => JSON.parse(String((c[1] as RequestInit).body)));
const panel = (items = server, isToday = true) => {
  const fetch = serve({ [RECENT]: json({ items }), "POST /api/food/entries": () => json(entry({ id: 1, name: "x" }), 201) });
  onZoeken(render(<AddPanel date={isToday ? "2026-12-01" : "2026-11-29"} isToday={isToday} planned={[]} docked={false} onChanged={vi.fn()} onCancel={() => undefined} />));
  return fetch;
};

beforeEach(() => {
  setActiveLang("nl");
  vi.useFakeTimers({ toFake: ["Date"], now: new Date("2026-12-01T08:00:00") });
  clearDraft();
});
afterEach(() => {
  vi.useRealTimers();
  vi.restoreAllMocks();
});

describe("B24: Eerder toegevoegd, meal first", () => {
  it("lists the picked meal's items first, then the label 'Andere maaltijden', then the rest, both in the server's order", async () => {
    panel();
    await screen.findByText("Havermout");
    expect(names()).toEqual(["Havermout", "Melk", "Yoghurt", "Brood", "Bol", "Koekje"]);
    const lists = document.querySelectorAll(".fa-rows");
    expect(Array.from(lists).map((l) => l.className)).toEqual(["fa-rows", "fa-rows fa-rows-after"]);
    expect(screen.getAllByText("Andere maaltijden")).toHaveLength(1);
  });

  it("picking another meal re-sorts at once with no request and the focus stays on the picker", async () => {
    const fetch = panel();
    await screen.findByText("Havermout");
    await userEvent.selectOptions(picker(), "DINNER");
    expect(names()).toEqual(["Melk", "Havermout", "Brood", "Yoghurt", "Bol", "Koekje"]);
    expect(screen.getAllByText("Andere maaltijden")).toHaveLength(1);
    expect(fetch.calls().filter((c) => c.startsWith("GET /api/food/recent"))).toHaveLength(1);
    expect(picker()).toHaveFocus();
    await userEvent.selectOptions(picker(), "LUNCH");
    expect(names()).toEqual(["Brood", "Havermout", "Melk", "Yoghurt", "Bol", "Koekje"]);
  });

  it("another day with no meal picked: the server's order and no break", async () => {
    panel(server, false);
    await screen.findByText("Havermout");
    expect(names()).toEqual(["Havermout", "Melk", "Brood", "Yoghurt", "Bol", "Koekje"]);
    expect(screen.queryByText("Andere maaltijden")).toBeNull();
    expect(document.querySelectorAll(".fa-rows")).toHaveLength(1);
  });

  it("an older answer without slots renders as before: the server's order, no label", async () => {
    panel(server.map(({ ...r }) => Object.fromEntries(Object.entries(r).filter(([k]) => k !== "slots")) as typeof r));
    await screen.findByText("Havermout");
    expect(names()).toEqual(["Havermout", "Melk", "Brood", "Yoghurt", "Bol", "Koekje"]);
    expect(screen.queryByText("Andere maaltijden")).toBeNull();
  });

  it("the '+' after a re-sort posts the item it sits on with the picked meal, and never re-sorts", async () => {
    const fetch = panel();
    await screen.findByText("Havermout");
    await userEvent.selectOptions(picker(), "SNACK");
    expect(names()).toEqual(["Yoghurt", "Bol", "Koekje", "Havermout", "Melk", "Brood"]);
    await userEvent.click(plus("Havermout"));
    await waitFor(() => expect(posts(fetch)).toHaveLength(1));
    expect(posts(fetch)[0]).toMatchObject({ slot: "SNACK", name: "Havermout", productCode: "1" });
    expect(names()).toEqual(["Yoghurt", "Bol", "Koekje", "Havermout", "Melk", "Brood"]);
    expect(picker()).toHaveValue("SNACK");
  });

  it("the spinner stays on its item through a re-sort, the other '+' are disabled", async () => {
    let release: (r: Response) => void = () => undefined;
    serve({ [RECENT]: json({ items: server }), "POST /api/food/entries": () => new Promise<Response>((res) => (release = res)) as unknown as Response });
    onZoeken(render(<AddPanel date="2026-12-01" isToday planned={[]} docked={false} onChanged={vi.fn()} onCancel={() => undefined} />));
    await screen.findByText("Havermout");
    await userEvent.click(plus("Havermout"));
    const busy = () => plus("Havermout").closest("li");
    expect(busy()?.querySelector(".wk-spin")).not.toBeNull();
    await userEvent.selectOptions(picker(), "SNACK");
    expect(names()[3]).toBe("Havermout");
    expect(busy()?.querySelector(".wk-spin")).not.toBeNull();
    expect(document.querySelectorAll(".wk-spin")).toHaveLength(1);
    expect(plus("Melk")).toBeDisabled();
    release(json(entry({ id: 1, name: "Havermout" }), 201));
    await waitFor(() => expect(document.querySelectorAll(".wk-spin")).toHaveLength(0));
  });

  it("the failure line stays under the item that failed through a re-sort", async () => {
    serve({ [RECENT]: json({ items: server }), "POST /api/food/entries": () => problem(500, "X") });
    onZoeken(render(<AddPanel date="2026-12-01" isToday planned={[]} docked={false} onChanged={vi.fn()} onCancel={() => undefined} />));
    await screen.findByText("Havermout");
    await userEvent.click(plus("Melk"));
    const alert = await screen.findByRole("alert");
    expect(alert.closest("li")?.querySelector(".fa-rowname")?.textContent).toBe("Melk");
    await userEvent.selectOptions(picker(), "LUNCH");
    expect(screen.getByRole("alert").closest("li")?.querySelector(".fa-rowname")?.textContent).toBe("Melk");
    expect(screen.getAllByRole("alert")).toHaveLength(1);
  });

  it("the label is plain text between two lists, read in order, not focusable and not a list item", async () => {
    panel();
    await screen.findByText("Havermout");
    const label = screen.getByText("Andere maaltijden");
    expect(label.tagName).toBe("P");
    expect(label.matches("[tabindex], [role], [aria-label], a, button")).toBe(false);
    expect(label.getAttribute("aria-hidden")).toBeNull();
    expect(label.closest("li")).toBeNull();
    const lists = Array.from(document.querySelectorAll(".fa-rows"));
    expect(lists).toHaveLength(2);
    // DOM order = spoken order = visual order: list A, the label, list B
    expect(lists[0].compareDocumentPosition(label) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(label.compareDocumentPosition(lists[1]) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(lists[0].nextElementSibling).toBe(label);
    expect(label.nextElementSibling).toBe(lists[1]);
    expect(Array.from(lists[0].querySelectorAll(".fa-rowname")).map((n) => n.textContent)).toEqual(["Havermout", "Melk", "Yoghurt"]);
    expect(Array.from(lists[1].querySelectorAll(".fa-rowname")).map((n) => n.textContent)).toEqual(["Brood", "Bol", "Koekje"]);
    for (const list of lists) {
      expect(list.querySelectorAll("[role=separator], hr, [tabindex]")).toHaveLength(0);
      expect(list.querySelectorAll(":scope > li")).toHaveLength(3);
      expect(list.children).toHaveLength(3);
      expect(list.querySelectorAll("button")).toHaveLength(6); // 3 rows x (row button + '+')
    }
  });

  it("group A empty: the label sits at the top of the list and group B follows without a leading hair line", async () => {
    panel([item("Brood", "3", ["LUNCH"]), item("Bol", "5", ["SNACK"])]);
    await screen.findByText("Brood");
    await userEvent.selectOptions(picker(), "DINNER");
    const label = screen.getByText("Andere maaltijden");
    const lists = document.querySelectorAll(".fa-rows");
    expect(lists).toHaveLength(1);
    expect(lists[0].className).toBe("fa-rows");
    expect(label.nextElementSibling).toBe(lists[0]);
    expect(label.previousElementSibling?.className).toContain("fa-slot");
    expect(names()).toEqual(["Brood", "Bol"]);
  });

  it("group B empty: no label and one list", async () => {
    panel([item("Melk", "2", ["DINNER"]), item("Havermout", "1", ["BREAKFAST", "DINNER"])]);
    await screen.findByText("Melk");
    await userEvent.selectOptions(picker(), "DINNER");
    expect(screen.queryByText("Andere maaltijden")).toBeNull();
    expect(document.querySelectorAll(".fa-rows")).toHaveLength(1);
  });

  it("no item carries meals (older server): no label, one list in the server's order", async () => {
    panel(server.map(({ ...r }) => Object.fromEntries(Object.entries(r).filter(([k]) => k !== "slots")) as typeof r));
    await screen.findByText("Havermout");
    expect(screen.queryByText("Andere maaltijden")).toBeNull();
    expect(document.querySelectorAll(".fa-rows")).toHaveLength(1);
    await userEvent.selectOptions(picker(), "DINNER");
    expect(screen.queryByText("Andere maaltijden")).toBeNull();
    expect(names()).toEqual(["Havermout", "Melk", "Brood", "Yoghurt", "Bol", "Koekje"]);
  });

  it("the label shows the English words in English", async () => {
    setActiveLang("en");
    panel();
    await screen.findByText("Havermout");
    expect(screen.getByText("Other meals")).toBeInTheDocument();
  });

  it("the CSS gives the label 12 px above and 4 px below at footnote size, the second list keeps the hair line, the picker 8 px", () => {
    const css = readFileSync(join(process.cwd(), "components/food/food.css"), "utf8");
    expect(css).toMatch(/\.fa-restlabel \{ margin: 12px 0 4px; font-size: var\(--fs-foot\); line-height: 1.4; font-weight: 500; color: var\(--ink2\); \}/);
    expect(css).toMatch(/\.fa-rows-after > li:first-child \{ border-top: 1px solid var\(--hair\); \}/);
    expect(css).toMatch(/\.fa-search section > \.fa-slot \{ margin-bottom: 8px; \}/);
    expect(css).toMatch(/\.fa-rows > li \+ li \{ border-top: 1px solid var\(--hair\); \}/);
  });
});
