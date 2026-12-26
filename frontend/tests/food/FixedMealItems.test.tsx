// ADR 0022 F28.7: the fixed-meal editor lists the items with an editable amount (kcal, macros and alcohol scale with it, the total
// follows), removes an item unless it is the only one, and Opslaan sends the changed items through the profile PUT.
import { cleanup, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { CoachSettings } from "@/components/settings/CoachSettings";
import type { FixedMeal, FixedMealItem } from "@/lib/api";
import { itemAmountOk, itemsTotal, roundItem, scaleItem } from "@/lib/fixedMeals";
import { setActiveLang } from "@/lib/i18n";
import { connection, integrations, profile, weight } from "../week/fixtures";
import { json, plain, problem, serve, type Routes } from "./fixtures";

vi.mock("next/navigation", () => ({
  useRouter: () => ({ push: vi.fn(), replace: vi.fn() }),
  usePathname: () => "/settings/coach",
  useSearchParams: () => new URLSearchParams(),
}));
vi.mock("@/components/chat/CoachChat", () => ({ CoachChat: () => <div data-testid="dock-chat" /> }));

beforeEach(() => {
  setActiveLang("nl");
  vi.useFakeTimers({ toFake: ["Date"], now: new Date("2026-12-01T12:00:00") });
});
afterEach(() => {
  vi.useRealTimers();
  vi.unstubAllGlobals();
});

const ALL: FixedMeal["weekdays"] = ["MONDAY", "TUESDAY", "WEDNESDAY", "THURSDAY", "FRIDAY", "SATURDAY", "SUNDAY"];
const oats: FixedMealItem = { name: "Havermout", amount: 60, unit: "g", kcal: 225, proteinG: 8, carbsG: 38, fatG: 4 };
const milk: FixedMealItem = { name: "Melk", amount: 200, unit: "ml", kcal: 92, proteinG: null, carbsG: null, fatG: null };
const beer: FixedMealItem = { name: "Pils", amount: 500, unit: "ml", kcal: 215, proteinG: 2.5, carbsG: 18, fatG: 0, alcoholG: 19.7 };
const meal = (items: FixedMealItem[], over: Partial<FixedMeal> = {}): FixedMeal => ({ id: "fm-1", slot: "BREAKFAST", name: "Havermout + melk", weekdays: ALL, items, since: "2026-11-30", madeFrom: null, ...over });

const settings = (meals: FixedMeal[]): Routes => ({
  "GET /api/integrations": json(integrations()),
  "GET /api/coach/profile": json(profile({ fixedMeals: meals })),
  "GET /api/weight": json(weight()),
  "GET /api/coach/connection": json(connection()),
  "PUT /api/coach/profile": (body) => json(body),
});
const put = (fetch: ReturnType<typeof serve>) => JSON.parse(String((fetch.mock.calls.find((c) => (c[1] as RequestInit | undefined)?.method === "PUT")?.[1] as RequestInit).body));
const open = async (m: FixedMeal) => {
  const fetch = serve(settings([m]));
  render(<CoachSettings />);
  await userEvent.click(await screen.findByRole("button", { name: /Vaste maaltijd: / }));
  return { fetch, form: screen.getByRole("form", { name: "Vaste maaltijd" }) };
};

describe("the items in the fixed-meal editor (F28.7a)", () => {
  it("lists each item with its amount box and line, in order, and one total line", async () => {
    const { form } = await open(meal([oats, milk]));
    const section = within(form).getByRole("region", { name: "Onderdelen" });
    const items = within(section).getAllByRole("listitem");
    expect(items).toHaveLength(2);
    expect(plain(items[0].textContent)).toContain("Havermout");
    expect(within(items[0]).getByRole("textbox", { name: "Havermout, Hoeveelheid (g)" })).toHaveValue("60");
    // M3: the unit is the box's tail; the line starts at the kcal
    expect(plain(items[0].textContent)).toContain("g225 kcal · eiwit 8 g · koolhydraten 38 g · vet 4 g");
    expect(plain(within(items[0]).getByText(/^225 kcal/).textContent)).toBe("225 kcal · eiwit 8 g · koolhydraten 38 g · vet 4 g");
    const unit = within(items[0]).getByText("g", { selector: "span[aria-hidden]" });
    expect(unit.previousElementSibling).toBe(within(items[0]).getByRole("textbox"));
    // S2: the dot stays with the part before it
    expect(items[0].textContent).toContain(String.fromCharCode(0xa0) + "· vet" + String.fromCharCode(0xa0) + "4");
    expect(within(items[1]).getByRole("textbox", { name: "Melk, Hoeveelheid (ml)" })).toHaveValue("200");
    expect(plain(items[1].textContent)).toContain("ml92 kcal"); // unknown macros are left out
    // a macro counts in the total only when every item knows it (Melk knows none)
    expect(plain(within(section).getByText(/^Samen:/).textContent)).toBe("Samen: 317 kcal");
  });

  it("an item with alcohol shows it, and the total adds it", async () => {
    const { form } = await open(meal([beer], { name: "Een pils", slot: "DINNER" }));
    expect(plain(within(form).getByRole("listitem").textContent)).toContain("alcohol 19,7 g");
    expect(plain(within(form).getByText(/^Samen:/).textContent)).toBe("Samen: 215 kcal · eiwit 3 g · koolhydraten 18 g · vet 0 g · alcohol 19,7 g");
  });
});

describe("amounts scale their item (F28.7b)", () => {
  it("a changed amount scales the line and the total at once, from the opened values", async () => {
    const { form } = await open(meal([oats, milk]));
    const box = within(form).getByRole("textbox", { name: "Havermout, Hoeveelheid (g)" });
    await userEvent.clear(box);
    await userEvent.type(box, "120");
    const line = plain(within(form).getAllByRole("listitem")[0].textContent);
    expect(line).toContain("g450 kcal · eiwit 16 g · koolhydraten 76 g · vet 8 g");
    expect(plain(within(form).getByText(/^Samen:/).textContent)).toBe("Samen: 542 kcal");
    // back to the opened amount: the opened values, not a compounded scale
    await userEvent.clear(box);
    await userEvent.type(box, "60");
    expect(plain(within(form).getByText(/^Samen:/).textContent)).toBe("Samen: 317 kcal");
  });

  it("Opslaan sends the changed item scaled and rounded to 0.1, the untouched item exactly as it was", async () => {
    const { fetch, form } = await open(meal([beer, milk], { slot: "DINNER" }));
    const box = within(form).getByRole("textbox", { name: "Pils, Hoeveelheid (ml)" });
    await userEvent.clear(box);
    await userEvent.type(box, "250");
    await userEvent.click(within(form).getByRole("button", { name: "Opslaan" }));
    await waitFor(() => expect(fetch.calls()).toContain("PUT /api/coach/profile"));
    const items = put(fetch).fixedMeals[0].items;
    expect(items[0]).toEqual({ name: "Pils", amount: 250, unit: "ml", kcal: 107.5, proteinG: 1.3, carbsG: 9, fatG: 0, alcoholG: 9.9 });
    expect(items[1]).toEqual(milk);
  });

  it("an amount outside S1's bounds says so, blocks Opslaan and sends nothing", async () => {
    const { fetch, form } = await open(meal([oats, milk]));
    const box = within(form).getByRole("textbox", { name: "Havermout, Hoeveelheid (g)" });
    await userEvent.clear(box);
    await userEvent.type(box, "3500");
    expect(within(form).getByText("Meer dan 0 en hoogstens 3.000 g of ml.")).toBeInTheDocument();
    expect(within(form).getByRole("button", { name: "Opslaan" })).toBeDisabled();
    expect(fetch.calls()).not.toContain("PUT /api/coach/profile");
    await userEvent.clear(box);
    expect(within(form).getByRole("button", { name: "Opslaan" })).toBeDisabled();
  });

  it("servings are bounded at 20 and read in the serving words", async () => {
    const bread: FixedMealItem = { name: "Brood", amount: 2, unit: "serving", kcal: 300, proteinG: null, carbsG: null, fatG: null };
    const { form } = await open(meal([bread], { slot: "LUNCH" }));
    const box = within(form).getByRole("textbox", { name: "Brood, Hoeveelheid (porties)" });
    await userEvent.clear(box);
    await userEvent.type(box, "21");
    expect(within(form).getByText("Meer dan 0 en hoogstens 20 porties.")).toBeInTheDocument();
  });
});

describe("remove an item (F28.7c)", () => {
  it("is hidden while the meal has one item", async () => {
    const { form } = await open(meal([oats]));
    expect(within(form).queryByRole("button", { name: /weghalen$/ })).toBeNull();
    expect(within(form).getByRole("button", { name: "Vaste maaltijd verwijderen" })).toBeInTheDocument();
  });

  it("takes the item and its part of the total away, and Opslaan sends the rest", async () => {
    const { fetch, form } = await open(meal([oats, milk]));
    await userEvent.click(within(form).getByRole("button", { name: "Melk weghalen" }));
    expect(within(form).getAllByRole("listitem")).toHaveLength(1);
    expect(plain(within(form).getByText(/^Samen:/).textContent)).toBe("Samen: 225 kcal · eiwit 8 g · koolhydraten 38 g · vet 4 g");
    expect(within(form).queryByRole("button", { name: /weghalen$/ })).toBeNull(); // one item left
    await userEvent.click(within(form).getByRole("button", { name: "Opslaan" }));
    await waitFor(() => expect(fetch.calls()).toContain("PUT /api/coach/profile"));
    expect(put(fetch).fixedMeals[0].items).toEqual([oats]);
  });
});

// ADR 0022 F34: "Laat de coach schatten" under a fixed-meal item with an unknown protein, carbs or fat
const banana: FixedMealItem = { name: "Banaan", amount: 1, unit: "serving", kcal: 105, proteinG: null, carbsG: null, fatG: null };
const FILL = { proteinG: 1.2, carbsG: 24.3, fatG: 0.4, alcoholG: null, filled: ["proteinG", "carbsG", "fatG"] };
const ESTIMATE = "POST /api/food/estimate-macros";
const LINK = "Banaan, Laat de coach schatten";
const WORKING = "Banaan, De coach schat in…";
const gapMeal = (items: FixedMealItem[] = [oats, banana]) => meal(items, { name: "Havermout en banaan" });
const posts = (fetch: ReturnType<typeof serve>) => fetch.mock.calls.filter((c) => c[0] === "/api/food/estimate-macros").map((c) => JSON.parse(String((c[1] as RequestInit).body)));
/** The estimate POST waits until the test answers it; everything else goes to the route table. */
function deferred(routes: Routes) {
  const base = serve(routes);
  let answer: (r: Response) => void = () => undefined;
  vi.stubGlobal("fetch", (path: string, init?: RequestInit) => (path === "/api/food/estimate-macros" ? (base(path, init), new Promise<Response>((res) => (answer = res))) : base(path, init)));
  return { fetch: base, answer: (r: Response) => answer(r) };
}
const openWith = async (m: FixedMeal, routes: Routes) => {
  const fetch = serve({ ...settings([m]), ...routes });
  render(<CoachSettings />);
  await userEvent.click(await screen.findByRole("button", { name: /Vaste maaltijd: / }));
  return { fetch, form: screen.getByRole("form", { name: "Vaste maaltijd" }) };
};

describe("the coach fills a fixed-meal item's macros (F34.6)", () => {
  it("the marker and the link show for an item with an unknown macro when describing is available", async () => {
    const { form } = await openWith(gapMeal([oats, banana, { ...milk, proteinG: 3, carbsG: 4, fatG: null }]), {});
    const items = within(form).getAllByRole("listitem");
    // the marker joins the item's line: " · " with a no-break space before the dot, never its own line
    expect(items[1].textContent).toContain("kcal" + String.fromCharCode(0xa0) + "· alleen calorieën");
    expect(plain(items[2].textContent)).toContain("92 kcal · eiwit 3 g · koolhydraten 4 g · vet onbekend");
    expect(within(items[0]).queryByRole("button", { name: /Laat de coach schatten/ })).toBeNull();
    expect(within(items[0]).queryByText(/onbekend|alleen calorieën/)).toBeNull();
    expect(await within(items[1]).findByRole("button", { name: LINK })).toBeInTheDocument();
    expect(within(items[2]).getByRole("button", { name: "Melk, Laat de coach schatten" })).toBeInTheDocument();
    // item order: name, amount and line, the NOVA row (ADR 0042 N20), link, estimated-or-error line, remove last
    const kids = Array.from(items[1].children).map((c) => c.tagName + (c.className.includes("cs-fitemlink") ? ".link" : ""));
    expect(kids).toEqual(["P", "DIV", "DIV", "BUTTON.link", "P", "BUTTON"]);
  });

  it("no link while describing is unknown or unavailable or the amount is invalid, the marker stays", async () => {
    // unavailable: coach off, then no model linked
    const unavailable: Routes[] = [{"GET /api/coach/profile": json(profile({ enabled: false, fixedMeals: [gapMeal()] })) }, { "GET /api/coach/connection": json(connection({ provider: "none" })) }];
    for (const routes of unavailable) {
      const { form } = await openWith(gapMeal(), routes);
      await new Promise((r) => setTimeout(r, 10));
      expect(within(form).queryByRole("button", { name: /Laat de coach schatten/ })).toBeNull();
      expect(plain(within(form).getAllByRole("listitem")[1].textContent)).toContain("alleen calorieën");
      cleanup();
    }
    // unknown: the describe probe's read of the profile never answers (the page's own read did), so the link stays hidden
    {
      const base = serve(settings([gapMeal()]));
      let reads = 0;
      vi.stubGlobal("fetch", (path: string, init?: RequestInit) => (path === "/api/coach/profile" && (init?.method ?? "GET") === "GET" && ++reads > 1 ? new Promise<Response>(() => undefined) : base(path, init)));
      render(<CoachSettings />);
      await userEvent.click(await screen.findByRole("button", { name: /Vaste maaltijd: / }));
      const unknown = screen.getByRole("form", { name: "Vaste maaltijd" });
      await new Promise((r) => setTimeout(r, 20));
      expect(within(unknown).queryByRole("button", { name: /Laat de coach schatten/ })).toBeNull();
      expect(plain(within(unknown).getAllByRole("listitem")[1].textContent)).toContain("alleen calorieën");
      cleanup();
    }
    // an invalid amount
    const { form } = await openWith(gapMeal(), {});
    await within(form).findByRole("button", { name: LINK });
    const box = within(form).getByRole("textbox", { name: "Banaan, Hoeveelheid (portie)" });
    await userEvent.clear(box);
    expect(within(form).queryByRole("button", { name: LINK })).toBeNull();
    expect(plain(within(form).getAllByRole("listitem")[1].textContent)).toContain("alleen calorieën");
  });

  it("a tap sends the item as it reads now, scaled and rounded", async () => {
    const { fetch, form } = await openWith(gapMeal([oats, banana, milk]), { [ESTIMATE]: json(FILL) });
    // an untouched item is sent as it was opened
    await userEvent.click(await within(form).findByRole("button", { name: LINK }));
    await waitFor(() => expect(posts(fetch)).toHaveLength(1));
    expect(posts(fetch)[0]).toEqual({ language: "nl", item: { ...banana, micros: null, nova: null } }); // ADR 0041 V10 and ADR 0042 row 18: the body never carries micros or nova
    // a changed amount: scaled from the opened values and rounded to 0.1
    const box = within(form).getByRole("textbox", { name: "Melk, Hoeveelheid (ml)" });
    await userEvent.clear(box);
    await userEvent.type(box, "125");
    await userEvent.click(within(form).getByRole("button", { name: "Melk, Laat de coach schatten" }));
    await waitFor(() => expect(posts(fetch)).toHaveLength(2));
    expect(posts(fetch)[1]).toEqual({ language: "nl", item: { name: "Melk", amount: 125, unit: "ml", kcal: 57.5, proteinG: null, carbsG: null, fatG: null, micros: null, nova: null } });
  });

  it("a fill sets only the filled fields and updates the line, the total and the estimated line", async () => {
    const half = { ...banana, proteinG: 1.3 };
    // the answer names carbs and fat; its protein (99) is not in `filled` and must not replace the known 1.3
    const { form } = await openWith(gapMeal([oats, half]), { [ESTIMATE]: json({ proteinG: 99, carbsG: 24.3, fatG: 0.4, alcoholG: null, filled: ["carbsG", "fatG"] }) });
    expect(plain(within(form).getAllByRole("listitem")[1].textContent)).toContain("105 kcal · eiwit 1 g · koolhydraten en vet onbekend");
    await userEvent.click(await within(form).findByRole("button", { name: LINK }));
    expect(await within(form).findByText("De coach vulde aan wat ontbrak. Kijk het na en sla op.")).toBeInTheDocument();
    const line = plain(within(form).getAllByRole("listitem")[1].textContent);
    expect(line).toContain("105 kcal · eiwit 1 g · koolhydraten 24 g · vet 0 g");
    expect(line).not.toContain("onbekend");
    expect(within(form).queryByRole("button", { name: /Laat de coach schatten/ })).toBeNull(); // the link goes for this item
    expect(plain(within(form).getByText(/^Samen:/).textContent)).toBe("Samen: 330 kcal · eiwit 9 g · koolhydraten 62 g · vet 4 g");
  });

  it("a filled item scales with a later amount change", async () => {
    const { fetch, form } = await openWith(gapMeal([oats, banana]), { [ESTIMATE]: json(FILL) });
    await userEvent.click(await within(form).findByRole("button", { name: LINK }));
    await within(form).findByText(/^De coach vulde aan/);
    const box = within(form).getByRole("textbox", { name: "Banaan, Hoeveelheid (portie)" });
    await userEvent.clear(box);
    await userEvent.type(box, "2");
    expect(plain(within(form).getAllByRole("listitem")[1].textContent)).toContain("210 kcal · eiwit 2 g · koolhydraten 49 g · vet 1 g");
    await userEvent.click(within(form).getByRole("button", { name: "Opslaan" }));
    await waitFor(() => expect(fetch.calls()).toContain("PUT /api/coach/profile"));
    expect(put(fetch).fixedMeals[0].items[1]).toEqual({ name: "Banaan", amount: 2, unit: "serving", kcal: 210, proteinG: 2.4, carbsG: 48.6, fatG: 0.8 });
  });

  it("Opslaan sends the filled item in the profile PUT and Annuleren sends nothing", async () => {
    const { fetch, form } = await openWith(gapMeal([oats, banana]), { [ESTIMATE]: json(FILL) });
    await userEvent.click(await within(form).findByRole("button", { name: LINK }));
    await within(form).findByText(/^De coach vulde aan/);
    expect(fetch.calls()).not.toContain("PUT /api/coach/profile"); // nothing is stored until Opslaan
    await userEvent.click(within(form).getByRole("button", { name: "Annuleren" }));
    expect(fetch.calls()).not.toContain("PUT /api/coach/profile");
    // the profile still holds the gap: the editor opens with the marker and the link again
    await userEvent.click(await screen.findByRole("button", { name: /Vaste maaltijd: / }));
    const again = screen.getByRole("form", { name: "Vaste maaltijd" });
    expect(await within(again).findByRole("button", { name: LINK })).toBeInTheDocument();
    await userEvent.click(within(again).getByRole("button", { name: LINK }));
    await within(again).findByText(/^De coach vulde aan/);
    await userEvent.click(within(again).getByRole("button", { name: "Opslaan" }));
    await waitFor(() => expect(fetch.calls()).toContain("PUT /api/coach/profile"));
    expect(put(fetch).fixedMeals[0].items).toEqual([oats, { name: "Banaan", amount: 1, unit: "serving", kcal: 105, proteinG: 1.2, carbsG: 24.3, fatG: 0.4 }]);
  });

  it("an answer after the item was removed or the editor closed is dropped", async () => {
    // removed: the other item and the total stay as they were
    const first = deferred(settings([gapMeal([banana, milk])]));
    render(<CoachSettings />);
    await userEvent.click(await screen.findByRole("button", { name: /Vaste maaltijd: / }));
    let form = screen.getByRole("form", { name: "Vaste maaltijd" });
    await userEvent.click(await within(form).findByRole("button", { name: LINK }));
    await userEvent.click(within(form).getByRole("button", { name: "Banaan weghalen" }));
    first.answer(json(FILL));
    await waitFor(() => expect(within(form).getByRole("button", { name: "Melk, Laat de coach schatten" })).not.toHaveAttribute("aria-disabled"));
    expect(within(form).queryByText(/^De coach vulde aan/)).toBeNull();
    expect(plain(within(form).getByText(/^Samen:/).textContent)).toBe("Samen: 92 kcal");
    cleanup();
    // Opslaan that failed: the editor stays open, the late answer does not change the item
    const second = deferred({ ...settings([gapMeal([oats, banana])]), "PUT /api/coach/profile": json({ code: "X" }, 500) });
    render(<CoachSettings />);
    await userEvent.click(await screen.findByRole("button", { name: /Vaste maaltijd: / }));
    form = screen.getByRole("form", { name: "Vaste maaltijd" });
    await userEvent.click(await within(form).findByRole("button", { name: LINK }));
    await userEvent.click(within(form).getByRole("button", { name: "Opslaan" }));
    await within(form).findByRole("alert");
    second.answer(json(FILL));
    await new Promise((r) => setTimeout(r, 20));
    expect(within(form).queryByText(/^De coach vulde aan/)).toBeNull();
    expect(plain(within(form).getAllByRole("listitem")[1].textContent)).toContain("alleen calorieën");
    expect(second.fetch.calls().filter((c) => c === "PUT /api/coach/profile")).toHaveLength(1);
    cleanup();
    // closed with Annuleren: a new editor of the same meal is untouched by the late answer
    const third = deferred(settings([gapMeal([oats, banana])]));
    render(<CoachSettings />);
    await userEvent.click(await screen.findByRole("button", { name: /Vaste maaltijd: / }));
    form = screen.getByRole("form", { name: "Vaste maaltijd" });
    await userEvent.click(await within(form).findByRole("button", { name: LINK }));
    await userEvent.click(within(form).getByRole("button", { name: "Annuleren" }));
    await userEvent.click(await screen.findByRole("button", { name: /Vaste maaltijd: / }));
    third.answer(json(FILL));
    await new Promise((r) => setTimeout(r, 20));
    form = screen.getByRole("form", { name: "Vaste maaltijd" });
    expect(within(form).queryByText(/^De coach vulde aan/)).toBeNull();
    expect(await within(form).findByRole("button", { name: LINK })).not.toHaveAttribute("aria-disabled");
  });

  it("a request pending when the editor unmounts or Opslaan succeeds drops its answer without a warning", async () => {
    const errors = vi.spyOn(console, "error").mockImplementation(() => undefined);
    // unmounted with the request pending
    const first = deferred(settings([gapMeal([oats, banana])]));
    const { unmount } = render(<CoachSettings />);
    await userEvent.click(await screen.findByRole("button", { name: /Vaste maaltijd: / }));
    await userEvent.click(await within(screen.getByRole("form", { name: "Vaste maaltijd" })).findByRole("button", { name: LINK }));
    unmount();
    first.answer(json(FILL));
    await new Promise((r) => setTimeout(r, 20));
    expect(errors).not.toHaveBeenCalled();
    cleanup();
    // a successful Opslaan with the request pending: the PUT carries the item as it was, the late answer fills nothing
    const second = deferred(settings([gapMeal([oats, banana])]));
    render(<CoachSettings />);
    await userEvent.click(await screen.findByRole("button", { name: /Vaste maaltijd: / }));
    const form = screen.getByRole("form", { name: "Vaste maaltijd" });
    await userEvent.click(await within(form).findByRole("button", { name: LINK }));
    await userEvent.click(within(form).getByRole("button", { name: "Opslaan" }));
    await waitFor(() => expect(second.fetch.calls()).toContain("PUT /api/coach/profile"));
    expect(put(second.fetch).fixedMeals[0].items[1]).toEqual(banana);
    second.answer(json(FILL));
    await new Promise((r) => setTimeout(r, 20));
    expect(screen.queryByText(/^De coach vulde aan/)).toBeNull();
    expect(errors).not.toHaveBeenCalled();
    errors.mockRestore();
  });

  it("one request at a time", async () => {
    const two = gapMeal([banana, milk]);
    const d = deferred(settings([two]));
    render(<CoachSettings />);
    await userEvent.click(await screen.findByRole("button", { name: /Vaste maaltijd: / }));
    const form = screen.getByRole("form", { name: "Vaste maaltijd" });
    await userEvent.click(await within(form).findByRole("button", { name: LINK }));
    // the busy link stays mounted and focusable, reads the working words and ignores taps; so does the other item's link
    const busy = within(form).getByRole("button", { name: WORKING });
    expect(busy).toHaveAttribute("aria-disabled", "true");
    expect(busy).toHaveFocus();
    const other = within(form).getByRole("button", { name: "Melk, Laat de coach schatten" });
    expect(other).toHaveAttribute("aria-disabled", "true");
    await userEvent.click(other);
    await userEvent.click(busy);
    expect(d.fetch.mock.calls.filter((c) => c[0] === "/api/food/estimate-macros")).toHaveLength(1);
    // amounts and remove stay usable meanwhile
    await userEvent.type(within(form).getByRole("textbox", { name: "Melk, Hoeveelheid (ml)" }), "0");
    d.answer(json(FILL));
    await within(form).findByText(/^De coach vulde aan/);
    expect(within(form).getByRole("button", { name: "Melk, Laat de coach schatten" })).not.toHaveAttribute("aria-disabled");
  });
});

// F34.6f: one case per error group; an error never changes an amount or a value, and its line goes with the next tap or a success
describe("a refused fill (F34.6f)", () => {
  const unchanged = (form: HTMLElement) => {
    expect(plain(within(form).getAllByRole("listitem")[1].textContent)).toContain("105 kcal · alleen calorieën");
    expect(within(form).getByRole("textbox", { name: "Banaan, Hoeveelheid (portie)" })).toHaveValue("1");
    expect(plain(within(form).getByText(/^Samen:/).textContent)).toBe("Samen: 330 kcal");
  };
  const tap = async (route: Response | Error) => {
    const { fetch, form } = await openWith(gapMeal(), { [ESTIMATE]: route });
    await userEvent.click(await within(form).findByRole("button", { name: LINK }));
    return { fetch, form };
  };

  it("(a) ESTIMATE_FAILED, a network error and an unknown code keep the link with the estimateFailed words, and the retry clears the line", async () => {
    for (const route of [problem(502, "ESTIMATE_FAILED"), new Error("network"), problem(500, "SOMETHING_ELSE"), problem(400, "INVALID_PARAMETER")]) {
      const { form } = await tap(route);
      expect(await within(form).findByText("De coach kon dit nu niet schatten. Probeer het opnieuw.")).toBeInTheDocument();
      expect(within(form).getByRole("button", { name: LINK })).toBeInTheDocument();
      unchanged(form);
      cleanup();
    }
    // the retry: the error line goes with the next tap, here a success
    const answers: Response[] = [problem(502, "ESTIMATE_FAILED"), json(FILL)];
    const { form } = await openWith(gapMeal(), { [ESTIMATE]: () => answers.shift() as Response });
    await userEvent.click(await within(form).findByRole("button", { name: LINK }));
    await within(form).findByText(/^De coach kon dit nu niet/);
    await userEvent.click(within(form).getByRole("button", { name: LINK }));
    await within(form).findByText(/^De coach vulde aan/);
    expect(within(form).queryByText(/^De coach kon dit nu niet/)).toBeNull();
  });

  it("(b) MODEL_BUSY keeps the link with the overloaded-model words", async () => {
    const { form } = await tap(problem(503, "MODEL_BUSY"));
    expect(await within(form).findByText(/^Het taalmodel is even overbelast/)).toBeInTheDocument();
    expect(within(form).getByRole("button", { name: LINK })).toBeInTheDocument();
    unchanged(form);
  });

  it("(c) MACROS_KNOWN, COACH_DISABLED, COACH_UNAVAILABLE and ESTIMATE_DAILY_LIMIT remove the link with their own words", async () => {
    const words: [string, number, string][] = [
      ["MACROS_KNOWN", 409, "Eiwit, koolhydraten en vet van dit onderdeel zijn al bekend."],
      ["COACH_DISABLED", 409, "Schatten doet de coach, en die staat uit."],
      ["COACH_UNAVAILABLE", 503, "Schatten doet de coach, en je hebt nog geen taalmodel gekoppeld."],
      ["ESTIMATE_DAILY_LIMIT", 429, "Je hebt vandaag het maximum aantal schattingen gehad."],
    ];
    for (const [code, status, text] of words) {
      const { form } = await tap(problem(status, code));
      expect(await within(form).findByText(new RegExp(`^${text.replace(/[.,]/g, "\\$&")}`))).toBeInTheDocument();
      expect(within(form).queryByRole("button", { name: /Laat de coach schatten/ })).toBeNull();
      unchanged(form);
      cleanup();
    }
  });

  it("(c2) MACROS_NOT_ESTIMATED removes the link and says the editor's own words, not 'fill it in yourself'", async () => {
    const { form } = await tap(problem(422, "MACROS_NOT_ESTIMATED"));
    expect(await within(form).findByText("De coach kon dit niet goed schatten.")).toBeInTheDocument();
    expect(within(form).queryByText(/Vul het zelf in/i)).toBeNull();
    expect(within(form).queryByRole("button", { name: /Laat de coach schatten/ })).toBeNull();
    unchanged(form);
  });

  it("(d) INVALID_NUTRITION removes the link and says error.INVALID_NUTRITION", async () => {
    const { form } = await tap(json({ code: "INVALID_NUTRITION", field: "amount" }, 400));
    expect(await within(form).findByText("Dit klopt niet helemaal. Kijk de waarden na.")).toBeInTheDocument();
    expect(within(form).queryByRole("button", { name: /Laat de coach schatten/ })).toBeNull();
    unchanged(form);
  });

  it("a 200 whose filled is empty removes the link silently, with no estimated line, and focuses the amount field", async () => {
    const { form } = await tap(json({ proteinG: null, carbsG: null, fatG: null, alcoholG: null, filled: [] }));
    await waitFor(() => expect(within(form).queryByRole("button", { name: /Laat de coach schatten/ })).toBeNull());
    expect(within(form).queryByText(/^De coach vulde aan/)).toBeNull();
    unchanged(form);
    await waitFor(() => expect(within(form).getByRole("textbox", { name: "Banaan, Hoeveelheid (portie)" })).toHaveFocus());
  });

  it("(e) a 404 without a code (an older server) removes the link silently and keeps the marker", async () => {
    const { form } = await tap(new Response(null, { status: 404 }));
    await waitFor(() => expect(within(form).queryByRole("button", { name: /Laat de coach schatten/ })).toBeNull());
    await waitFor(() => expect(within(form).getByRole("textbox", { name: "Banaan, Hoeveelheid (portie)" })).toHaveFocus());
    expect(within(form).queryByText(/niet|nu niet schatten|Probeer/)).toBeNull();
    expect(within(form).queryAllByRole("status").every((s) => s.textContent === "")).toBe(true);
    unchanged(form);
  });
});

// F34.6e (F33.1 adapted): the focus follows the answer
describe("the focus after an answer (F34.6e)", () => {
  it("busy: the link keeps the focus", async () => {
    const d = deferred(settings([gapMeal()]));
    render(<CoachSettings />);
    await userEvent.click(await screen.findByRole("button", { name: /Vaste maaltijd: / }));
    const form = screen.getByRole("form", { name: "Vaste maaltijd" });
    await userEvent.click(await within(form).findByRole("button", { name: LINK }));
    expect(within(form).getByRole("button", { name: WORKING })).toHaveFocus();
    d.answer(json(FILL));
    await within(form).findByText(/^De coach vulde aan/);
  });

  it("success: the focus moves to the item's estimated line", async () => {
    const { form } = await openWith(gapMeal(), { [ESTIMATE]: json(FILL) });
    await userEvent.click(await within(form).findByRole("button", { name: LINK }));
    const line = await within(form).findByText(/^De coach vulde aan/);
    await waitFor(() => expect(line).toHaveFocus());
    expect(line).not.toHaveAttribute("aria-live");
  });

  it("an error that keeps the link: the focus stays on the link and the error line is polite", async () => {
    const { form } = await openWith(gapMeal(), { [ESTIMATE]: problem(502, "ESTIMATE_FAILED") });
    await userEvent.click(await within(form).findByRole("button", { name: LINK }));
    const line = await within(form).findByText(/^De coach kon dit nu niet/);
    expect(line).toHaveAttribute("role", "status");
    expect(within(form).getByRole("button", { name: LINK })).toHaveFocus();
  });

  it("an error that removes the link: the focus moves to the item's error line", async () => {
    const { form } = await openWith(gapMeal(), { [ESTIMATE]: problem(422, "MACROS_NOT_ESTIMATED") });
    await userEvent.click(await within(form).findByRole("button", { name: LINK }));
    const line = await within(form).findByText("De coach kon dit niet goed schatten.");
    await waitFor(() => expect(line).toHaveFocus());
    expect(line).not.toHaveAttribute("role"); // read by the focus, not a second time as a live region (#191)
  });
});

describe("the item helpers (lib/fixedMeals)", () => {
  it("scaleItem is linear from the opened values and keeps unknown values unknown", () => {
    expect(scaleItem(milk, 100)).toEqual({ ...milk, amount: 100, kcal: 46, proteinG: null, carbsG: null, fatG: null });
    expect(scaleItem(beer, 250).alcoholG).toBeCloseTo(9.85, 10);
    expect(scaleItem(oats, 60)).toEqual(oats);
    expect(scaleItem({ ...oats, amount: 0 }, 5).kcal).toBe(225); // cannot scale from nothing
  });
  it("roundItem rounds the five values to 0.1", () => {
    expect(roundItem({ ...oats, kcal: 107.46, proteinG: 1.25, carbsG: null, fatG: 0.04, alcoholG: 9.85 })).toEqual({ ...oats, kcal: 107.5, proteinG: 1.3, carbsG: null, fatG: 0, alcoholG: 9.9 });
  });
  it("itemsTotal counts a macro only when every item knows it, alcohol as a sum", () => {
    expect(itemsTotal([oats, milk])).toEqual({ kcal: 317, protein: null, carbs: null, fat: null, alcohol: 0 });
    expect(itemsTotal([oats, beer])).toEqual({ kcal: 440, protein: 10.5, carbs: 56, fat: 4, alcohol: 19.7 });
  });
  it("itemAmountOk: above 0 and at most 3000 g or ml or 20 servings", () => {
    expect([itemAmountOk("g", 3000), itemAmountOk("g", 3000.1), itemAmountOk("g", 0), itemAmountOk("g", null), itemAmountOk("serving", 20), itemAmountOk("serving", 20.5)]).toEqual([true, false, false, false, true, false]);
  });
});
