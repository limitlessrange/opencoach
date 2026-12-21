// ADR 0029 P6: the confirm step says which product an item is, or that there are products to choose from, and the person picks another one. The
// body is the contract fixture (the backend's PhotoEndToEndTest holds it equal to the server's answer).
import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { AddPanel } from "@/components/food/AddPanel";
import type { FoodEstimate } from "@/lib/api";
import { setActiveLang } from "@/lib/i18n";
import { json, plain, serve } from "./fixtures";

vi.mock("next/navigation", () => ({ useRouter: () => ({ push: vi.fn() }), usePathname: () => "/food", useSearchParams: () => new URLSearchParams() }));

const fixture = (): FoodEstimate => JSON.parse(readFileSync(resolve(__dirname, "../../../docs/adr/0029-fixtures/estimate-options.json"), "utf8")) as FoodEstimate;

beforeEach(() => {
  setActiveLang("nl");
  vi.useFakeTimers({ toFake: ["Date"], now: new Date("2026-12-16T08:00:00") });
});
afterEach(() => {
  vi.useRealTimers();
  vi.unstubAllGlobals();
});

async function confirm(result: FoodEstimate = fixture()) {
  const fetch = serve({
    "GET /api/coach/profile": json({ enabled: true, intakeDone: true }),
    "GET /api/coach/connection": json({ provider: "openai-compatible", providerName: "Google Gemini" }),
    "POST /api/food/estimate": json(result),
    "POST /api/food/entries": (body) => json({ ...(body as object), id: 1 }),
  });
  render(<AddPanel date="2026-12-16" isToday planned={[]} docked={false} onChanged={() => undefined} onCancel={() => undefined} />);
  await userEvent.click(screen.getByRole("radio", { name: "Beschrijven" }));
  await userEvent.type(await screen.findByLabelText("Wat heb je gegeten?"), "kipfilet");
  await userEvent.click(screen.getByRole("button", { name: "Schat in" }));
  await screen.findByRole("heading", { name: "Schatting van de coach" });
  return fetch;
}
const items = () => Array.from(document.querySelectorAll<HTMLElement>(".fa-item"));
const rows = (item: HTMLElement) => within(within(item).getByRole("group", { name: "Welk product is het?" })).getAllByRole("button");
const productLine = (item: HTMLElement) => plain(item.querySelector(".fa-productline")?.textContent ?? "");
const choose = async (item: HTMLElement, index: number) => {
  await userEvent.click(within(item).getByRole("button", { name: /^(Ander|Kies) product/ }));
  await userEvent.click(rows(item)[index]);
};
const posted = (fetch: ReturnType<typeof serve>) => fetch.mock.calls.filter((c) => String(c[0]) === "/api/food/entries").map((c) => JSON.parse(String((c[1] as RequestInit).body)) as Record<string, unknown>);

describe("the product of an estimated item (ADR 0029 P6)", () => {
  it("a clear product shows its brand and kcal per 100 g with 'Ander product'; a doubt says so with 'Kies product'; an item without options has neither", async () => {
    await confirm();
    const [jumbo, ah, apple] = items();

    expect(plain(jumbo.querySelector(".fa-productline")?.textContent ?? "")).toBe("Jumbo · 110 kcal per 100 g");
    expect(within(jumbo).getByRole("button", { name: "Ander product: Kipfilet Jumbo" })).toHaveAttribute("aria-expanded", "false");
    expect(ah.querySelector(".fa-productline")).toHaveTextContent("Meerdere producten gevonden");
    expect(within(ah).getByRole("button", { name: "Kies product: AH kipfilet" })).toBeInTheDocument();
    expect(ah.textContent).not.toContain("uit Open Food Facts");
    expect(apple.querySelector(".fa-productline")).toBeNull();
    expect(within(apple).queryByRole("button", { name: /product/ })).toBeNull();
  });

  it("the list has every product with brand and kcal per 100 g and the coach's estimate last, and marks the current one", async () => {
    await confirm();
    const [jumbo] = items();
    await userEvent.click(within(jumbo).getByRole("button", { name: /^Ander product/ }));

    expect(rows(jumbo).map((r) => plain(r.textContent ?? ""))).toEqual([
      "Kipfilet JumboJumbo · 110 kcal per 100 g",
      "Gerookte Kipfilet JumboJumbo · 105 kcal per 100 g",
      "Jumbo Scharrel Kipfilet Gerookt 135 gJumbo · 124 kcal per 100 g",
      "Schatting van de coach113 kcal per 100 g",
    ]);
    expect(rows(jumbo).map((r) => r.getAttribute("aria-current"))).toEqual(["true", null, null, null]);
  });

  it("a pick replaces the whole item, closes the list, keeps the focus on the verb, and is what gets saved", async () => {
    const fetch = await confirm();
    await choose(items()[0], 1);

    const [jumbo] = items();
    expect(jumbo.querySelector(".fa-itemname")?.textContent).toContain("Gerookte Kipfilet Jumbo");
    expect(within(jumbo).queryByRole("group", { name: "Welk product is het?" })).toBeNull();
    expect(within(jumbo).getByRole("button", { name: "Ander product: Gerookte Kipfilet Jumbo" })).toHaveFocus();
    await userEvent.click(screen.getByRole("button", { name: "3 toevoegen" }));
    await waitFor(() => expect(posted(fetch)).toHaveLength(3));
    expect(posted(fetch)[0]).toMatchObject({ name: "Gerookte Kipfilet Jumbo", amount: 150, unit: "g", kcal: 157.5, proteinG: 33.6, nova: { group: 4, source: "OFF" } });
  });

  it("back to the coach's own estimate, and from there to a product again", async () => {
    await confirm();
    await choose(items()[0], 3);
    expect(productLine(items()[0])).toBe("Schatting van de coach · 113 kcal per 100 g");
    expect(items()[0].textContent).not.toContain("uit Open Food Facts");
    await choose(items()[0], 0);
    expect(items()[0].querySelector(".fa-itemname")?.textContent).toContain("Kipfilet Jumbo");
  });

  it("a doubt stands out until it is answered, also with the coach's own estimate", async () => {
    await confirm();
    expect(items()[1].querySelector(".fa-productline")).toHaveAttribute("data-unsure");
    expect(items()[0].querySelector(".fa-productline")).not.toHaveAttribute("data-unsure");

    await choose(items()[1], 2); // the current row
    expect(productLine(items()[1])).toBe("Schatting van de coach · 110 kcal per 100 g");
    expect(items()[1].querySelector(".fa-productline")).not.toHaveAttribute("data-unsure");
    expect(within(items()[1]).getByRole("button", { name: "Ander product: AH kipfilet" })).toHaveFocus();
  });

  it("the open list says where the products come from and comes before the fields of Aanpassen", async () => {
    await confirm();
    await userEvent.click(within(items()[0]).getByRole("button", { name: /^Aanpassen/ }));
    await userEvent.click(within(items()[0]).getByRole("button", { name: /^Ander product/ }));
    const list = within(items()[0]).getByRole("group", { name: "Welk product is het?" });
    expect(within(list).getByRole("link", { name: /Open Food Facts/ })).toBeInTheDocument();
    expect(list.compareDocumentPosition(within(items()[0]).getByLabelText("Naam")) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
  });

  it("the portion the person set stays: its kind and its size, and the micros follow the amount", async () => {
    const fetch = await confirm();
    await userEvent.click(within(items()[1]).getByRole("button", { name: /^Aanpassen/ }));
    await userEvent.selectOptions(within(items()[1]).getByRole("combobox", { name: /portie/i }), "stuk");
    const size = within(items()[1]).getByLabelText("Gewicht of inhoud per portie", { selector: "input" });
    await userEvent.clear(size);
    await userEvent.type(size, "20");
    await choose(items()[1], 0);

    await userEvent.click(screen.getByRole("button", { name: "3 toevoegen" }));
    await waitFor(() => expect(posted(fetch)).toHaveLength(3));
    expect(posted(fetch)[1]).toMatchObject({ name: "AH bio Kipfilet", amount: 80, kcal: 100.8, count: 4, portion: { name: "stuk", grams: 20, ml: null }, micros: { vitaminB3: 8, vitaminB6: 0.4 } });
  });

  it("only the kind of the portion changed stays too", async () => {
    await confirm();
    await userEvent.click(within(items()[1]).getByRole("button", { name: /^Aanpassen/ }));
    await userEvent.selectOptions(within(items()[1]).getByRole("combobox", { name: /portie/i }), "stuk");
    await choose(items()[1], 0);
    expect(within(items()[1]).getByRole("combobox", { name: /portie/i })).toHaveValue("stuk");
  });

  it("an amount typed in another unit does not go along", async () => {
    await confirm();
    await userEvent.click(within(items()[0]).getByRole("button", { name: /^Aanpassen/ }));
    const amount = () => within(items()[0]).getByLabelText("Hoeveelheid", { selector: "input" });
    await userEvent.clear(amount());
    await userEvent.type(amount(), "2");
    await userEvent.selectOptions(within(items()[0]).getAllByRole("combobox")[0], "serving");
    await choose(items()[0], 1);
    expect(amount()).toHaveValue("150");
  });

  it("nothing can be chosen while the items are being saved", async () => {
    let release = () => {};
    const gate = new Promise<void>((r) => (release = r));
    const fetch = await confirm();
    await userEvent.click(within(items()[1]).getByRole("button", { name: /^Kies product/ }));
    const answer = fetch.getMockImplementation()!;
    fetch.mockImplementation(async (...args: Parameters<typeof answer>) => {
      if (String(args[0]) === "/api/food/entries") await gate;
      return answer(...args);
    });
    await userEvent.click(screen.getByRole("button", { name: "3 toevoegen" }));
    await waitFor(() => expect(rows(items()[1])[0]).toHaveAttribute("aria-disabled", "true"));
    await userEvent.click(rows(items()[1])[0]);
    await userEvent.click(within(items()[0]).getByRole("button", { name: /^Ander product/ }));
    expect(items()[1].querySelector(".fa-itemname")?.textContent).toContain("AH kipfilet");
    expect(within(items()[0]).queryByRole("group", { name: "Welk product is het?" })).toBeNull();
    release();
    await waitFor(() => expect(posted(fetch)).toHaveLength(3));
    expect(posted(fetch)[1]).toMatchObject({ name: "AH kipfilet", kcal: 44 });
  });

  it("the count the person set stays and the nutrition of the chosen product follows it", async () => {
    const fetch = await confirm();
    await userEvent.click(within(items()[1]).getByRole("button", { name: /Meer|\+|meer/ }));
    await choose(items()[1], 0);

    expect(within(items()[1]).getByRole("spinbutton")).toHaveValue("5");
    await userEvent.click(screen.getByRole("button", { name: "3 toevoegen" }));
    await waitFor(() => expect(posted(fetch)).toHaveLength(3));
    expect(posted(fetch)[1]).toMatchObject({ name: "AH bio Kipfilet", amount: 50, kcal: 63, proteinG: 13, count: 5, portion: { name: "plakje", grams: 10, ml: null } });
  });

  it("a typed amount stays over two picks, a typed kcal does not", async () => {
    await confirm();
    await userEvent.click(within(items()[0]).getByRole("button", { name: /^Aanpassen/ }));
    const field = (label: string) => within(items()[0]).getByLabelText(label, { selector: "input" });
    await userEvent.clear(field("Hoeveelheid"));
    await userEvent.type(field("Hoeveelheid"), "300");
    await userEvent.clear(field("Calorieën (kcal)"));
    await userEvent.type(field("Calorieën (kcal)"), "999");

    await choose(items()[0], 1);
    expect(field("Hoeveelheid")).toHaveValue("300");
    expect(field("Calorieën (kcal)")).toHaveValue("315");
    await choose(items()[0], 0);
    expect(field("Hoeveelheid")).toHaveValue("300");
    expect(field("Calorieën (kcal)")).toHaveValue("330");
  });

  it("a tap on the current product only closes the list: typed values stay", async () => {
    await confirm();
    await userEvent.click(within(items()[0]).getByRole("button", { name: /^Aanpassen/ }));
    const name = within(items()[0]).getByLabelText("Naam");
    await userEvent.clear(name);
    await userEvent.type(name, "Kip");
    await choose(items()[0], 0);
    expect(within(items()[0]).getByLabelText("Naam")).toHaveValue("Kip");
    expect(within(items()[0]).queryByRole("group", { name: "Welk product is het?" })).toBeNull();
  });

  it("one possible product reads in the singular, and an answer of an older server without options has no choice", async () => {
    const one = fixture();
    const ah = one.items[1];
    one.items = [{ ...ah, options: [ah.options![0], ah.options![2]] }, { ...one.items[0], options: undefined }];
    await confirm(one);
    expect(items()[0].querySelector(".fa-productline")).toHaveTextContent("1 mogelijk product gevonden");
    expect(plain(items()[1].querySelector(".fa-productline")?.textContent ?? "")).toBe("Jumbo · 110 kcal per 100 g");
    expect(within(items()[1]).queryByRole("button", { name: /product/ })).toBeNull();
  });
});
