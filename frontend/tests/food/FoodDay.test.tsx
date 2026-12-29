import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { FoodView } from "@/components/food/FoodView";
import { setActiveLang } from "@/lib/i18n";
import { expectGlobalActions } from "../ui/globalActions";
import { day, emptyDay, entry, json, pageWidth, plain, planned, problem, rx, serve, type Routes } from "./fixtures";

const nav = vi.hoisted(() => ({ push: vi.fn(), params: new URLSearchParams() }));
vi.mock("next/navigation", () => ({
  useRouter: () => ({ push: nav.push, replace: nav.push }),
  usePathname: () => "/food",
  useSearchParams: () => nav.params,
}));

beforeEach(() => {
  setActiveLang("nl");
  nav.params = new URLSearchParams();
  nav.push.mockClear();
  vi.useFakeTimers({ toFake: ["Date"], now: new Date("2026-12-01T12:00:00") });
});
afterEach(() => {
  vi.useRealTimers();
  vi.restoreAllMocks();
});

const page = (extra: Routes = {}, d = day()): Routes => ({ "GET /api/food": json(d), ...extra });
const ready = () => screen.findByRole("heading", { level: 1 });
const body = (fetch: ReturnType<typeof serve>, method: string) => JSON.parse(String((fetch.mock.calls.find((c) => (c[1] as RequestInit | undefined)?.method === method)?.[1] as RequestInit).body));
const garmin = (id: number, over = {}) => entry({ id, source: "GARMIN", name: `Garmin ${id}`, brand: null, productCode: null, per100: null, editable: false, ...over });

describe("Eten: the day page states (food.md 3.3)", () => {
  it("loads with band blocks at their final positions, then shows the lede as the h1", async () => {
    serve(page());
    const { container } = render(<FoodView />);
    expect(container.querySelector("[data-state=loading]")).not.toBeNull();
    expect(container.querySelectorAll(".fd-skel-row").length).toBe(6);
    expect(await ready()).toHaveTextContent("Nog 820 kcal voor vandaag.");
    expect(container.querySelector("[data-state=ready]")).not.toBeNull();
  });

  it("today, nothing logged, with a target: the target is the start, an empty meter with its tick, the protein target, no toggle, no slot heads", async () => {
    serve(page({}, emptyDay()));
    const { container } = render(<FoodView />);
    expect(plain((await ready()).textContent)).toBe("2.250 kcal is je doel voor vandaag.");
    expect(screen.getByRole("img", { name: rx("0 van 2.250 kcal gegeten") })).toBeInTheDocument();
    expect(plain(document.querySelector(".fd-macros")?.textContent)).toBe("Eiwitdoel 144 g");
    expect(screen.queryByRole("checkbox")).toBeNull();
    expect(container.querySelectorAll(".fd-slot")).toHaveLength(0);
  });

  it("today, nothing logged, no target: 'Nog niets bijgehouden.', no meter, no macro line, the door says why", async () => {
    serve(page({}, emptyDay({ target: null, remaining: null })));
    const { container } = render(<FoodView />);
    expect(await ready()).toHaveTextContent("Nog niets bijgehouden.");
    expect(container.querySelector(".fd-meter")).toBeNull();
    expect(container.querySelector(".fd-macros")).toBeNull();
    expect(screen.getByRole("link", { name: /Je dagdoel/ })).toHaveTextContent("nog niet te berekenen");
  });

  it("the day's macro line renders one span per part and no span holds a separator in its middle (F33.3)", async () => {
    serve(page());
    render(<FoodView />);
    await ready();
    const spans = Array.from(document.querySelectorAll(".fd-macros .fd-nw")).map((s) => plain(s.textContent));
    expect(spans).toEqual(["Eiwit 96 van 144 g ·", "koolhydraten 150 g ·", "vet 48 g"]);
    for (const s of spans) expect(s.replace(/·$/, "")).not.toContain("·");
  });

  it("logged with a target: the meter says '1.430 van 2.250 kcal gegeten', the macro line and the door to the target page", async () => {
    serve(page());
    render(<FoodView />);
    await ready();
    expect(screen.getByRole("img", { name: rx("1.430 van 2.250 kcal gegeten") })).toBeInTheDocument();
    expect(plain(document.querySelector(".fd-macros")?.textContent)).toBe("Eiwit 96 van 144 g · koolhydraten 150 g · vet 48 g");
    const door = screen.getByRole("link", { name: /Je dagdoel/ });
    expect(door).toHaveAttribute("href", "/food/target");
    expect(door).toHaveTextContent("op basis van wat je verbrandt volgens Garmin");
  });

  it("over the target: the over lede, no valence mark anywhere", async () => {
    serve(page({}, day({ remaining: { kcal: -190, proteinG: -6 }, totals: { kcal: 2440, proteinG: 150, carbsG: 200, fatG: 80 } })));
    const { container } = render(<FoodView />);
    expect(plain((await ready()).textContent)).toBe("190 kcal boven je doel. Je at 2.440 kcal.");
    expect(container.querySelector("[class*=over], [class*=warn], [class*=good], [class*=bad]")).toBeNull();
  });

  it("logged without a target: 'gegeten', no meter", async () => {
    serve(page({}, day({ target: null, remaining: null })));
    const { container } = render(<FoodView />);
    expect(plain((await ready()).textContent)).toBe("1.430 kcal gegeten.");
    expect(container.querySelector(".fd-meter")).toBeNull();
  });

  it("another day (?date=): the eyebrow names the date, the lede says what was eaten and that day's target, the stepper reaches back and forward", async () => {
    nav.params = new URLSearchParams("date=2026-11-30");
    const fetch = serve({ "GET /api/food?date=2026-11-30": json(day({ date: "2026-11-30", incomplete: true })) });
    render(<FoodView />);
    expect(plain((await ready()).textContent)).toBe("1.430 kcal gegeten. Je doel was 2.250 kcal.");
    expect(fetch.calls()).toContain("GET /api/food?date=2026-11-30");
    // another day's eyebrow is "Eten" alone: the stepper beside it already names the date (S10)
    expect(document.querySelector(".fd-eyebrow")).toHaveTextContent(/^Eten$/);
    expect(document.querySelector(".fd-stepdate")?.textContent).toMatch(/30/);
    expect(screen.getByRole("link", { name: "Vorige dag" })).toHaveAttribute("href", "/food?date=2026-11-29");
    // stepping to today drops the parameter, so a reload keeps today
    expect(screen.getByRole("link", { name: "Volgende dag" })).toHaveAttribute("href", "/food");
    expect(screen.getByRole("checkbox", { name: /Niet alles ingevuld/ })).toBeChecked();
  });

  it("on today the next-day step is hidden (its width stays) and there is no future day", async () => {
    serve(page());
    render(<FoodView />);
    await ready();
    const next = document.querySelector(".fd-step[aria-hidden]") as HTMLElement;
    expect(next).not.toBeNull();
    expect(next.style.visibility).toBe("hidden");
    // the day is its own part, so it can leave the line at 320 while the word stays (#192)
    expect(document.querySelector(".fd-eyebrow")?.textContent).toBe("Eten · vandaag");
  });

  it("an error answer says so and offers a retry; the stepper stays; the retry reads again", async () => {
    const fetch = serve({ "GET /api/food": problem(500, "X") });
    render(<FoodView />);
    expect(await screen.findByRole("alert")).toHaveTextContent("Je eten kon niet geladen worden.");
    expect(screen.getByRole("link", { name: "Vorige dag" })).toBeInTheDocument();
    serve({ "GET /api/food": json(day()) });
    await userEvent.click(screen.getByRole("button", { name: "Probeer opnieuw" }));
    expect(await ready()).toHaveTextContent("Nog 820 kcal");
    void fetch;
  });

  it("an unreachable backend (no answer) is the shared unreachable sentence, not a raw error", async () => {
    serve({ "GET /api/food": new Error("down") });
    render(<FoodView />);
    expect(await screen.findByRole("alert")).toHaveTextContent(/niet bereikbaar|bereiken/i);
  });
});

describe("Eten: the log (food.md 3.1)", () => {
  it("slots in fixed order with their totals; each row is one button with name, amount, kcal and the source line", async () => {
    serve(
      page(
        {},
        day({
          entries: [
            entry({ id: 1, slot: "SNACK", source: "QUICK", name: "", amount: 1, unit: "serving", kcal: 150, brand: null, productCode: null, per100: null }),
            entry({ id: 2, slot: "LUNCH", source: "ESTIMATE", name: "Boterham", brand: null, amount: 2, unit: "serving", kcal: 300, productCode: null, per100: null }),
            entry({ id: 3, slot: "BREAKFAST", source: "OFF", name: "Havermout", brand: "Huismerk", amount: 60, unit: "g", kcal: 225 }),
            entry({ id: 4, slot: "BREAKFAST", source: "PLANNED", name: "Linzensoep", brand: null, amount: 1, unit: "serving", kcal: 420, productCode: null, per100: null, plannedMealId: 9 }),
            entry({ id: 5, slot: "LUNCH", source: "MEALIE", name: "Pasta", brand: null, amount: 0.5, unit: "serving", kcal: 300, productCode: null, per100: null, recipeId: "r1" }),
          ],
        }),
      ),
    );
    const { container } = render(<FoodView />);
    await ready();
    expect(Array.from(container.querySelectorAll(".fd-slothead h2 .fd-slotname")).map((h) => h.textContent)).toEqual(["Ontbijt", "Lunch", "Tussendoor"]);
    // the slot total sits inside the heading, so the heading reads "Ontbijt 645 kcal" (food.md 12)
    expect(screen.getByRole("heading", { name: rx("Ontbijt 645 kcal") })).toBeInTheDocument();
    expect(Array.from(container.querySelectorAll(".fd-slottotal")).map((t) => plain(t.textContent))).toEqual(["645 kcal", "600 kcal", "150 kcal"]);
    const havermout = screen.getByRole("button", { name: rx("Havermout, 60 g, 225 kcal. Aanpassen") });
    expect(plain(havermout.textContent)).toBe("Havermout60 g225 kcalHuismerk");
    expect(screen.getByRole("button", { name: rx("Boterham, 2 porties, 300 kcal, schatting.", "start") })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: rx("Linzensoep, 1 portie, 420 kcal, uit je weekplan.", "start") })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: rx("Pasta, 0,5 porties, 300 kcal, recept uit Mealie.", "start") })).toBeInTheDocument();
    // a nameless QUICK says "Snel ingevoerd" and shows no amount (its 1 serving is a placeholder)
    const quick = screen.getByRole("button", { name: rx("Snel ingevoerd, 150 kcal.", "start") });
    expect(plain(quick.textContent)).toBe("Snel ingevoerd150 kcal");
  });

  it("a counted entry without a kcal value reads as an em dash, never 0", async () => {
    serve(page({}, day({ entries: [entry({ kcal: null })] })));
    render(<FoodView />);
    await ready();
    expect(screen.getByRole("button", { name: rx("Havermout, 60 g, —.", "start") })).toBeInTheDocument();
  });

  it("a null macro adds the named foot 'Van Havermout kennen we vet niet...' (F19.3)", async () => {
    serve(page({}, day({ entries: [entry({ fatG: null })] })));
    render(<FoodView />);
    await ready();
    expect(screen.getByText(/^Van Havermout kennen we vet niet/)).toBeInTheDocument();
  });

  it("the attribution shows only when the day has Open Food Facts data, with the licence link", async () => {
    serve(page());
    const { unmount } = render(<FoodView />);
    await ready();
    expect(screen.getByRole("link", { name: "Open Food Facts" })).toHaveAttribute("href", "https://world.openfoodfacts.org");
    expect(screen.getByRole("link", { name: "ODbL" })).toHaveAttribute("href", "https://opendatacommons.org/licenses/odbl/1-0/");
    unmount();
    serve(page({}, day({ offAttribution: false })));
    render(<FoodView />);
    await ready();
    expect(screen.queryByRole("link", { name: "Open Food Facts" })).toBeNull();
  });
});

describe("Eten: planned meals (food.md 3.1)", () => {
  it("'Gegeten' is one tap: POST PLANNED with 1 serving and the planned meal's slot, then the day re-reads and the slot says it was added", async () => {
    let calls = 0;
    const fetch = serve(
      page({
        "GET /api/food": () => json(calls++ === 0 ? day({ plannedMeals: [planned()] }) : day({ plannedMeals: [planned({ logged: true })], entries: [...day().entries, entry({ id: 50, slot: "DINNER", source: "PLANNED", name: "Linzensoep", brand: null, amount: 1, unit: "serving", kcal: 420, productCode: null, per100: null, plannedMealId: 40 })] })),
        "POST /api/food/entries": () => json(entry({ id: 50, slot: "DINNER", name: "Linzensoep" }), 201),
      }),
    );
    render(<FoodView />);
    await ready();
    expect(plain(screen.getByText(/Gepland/).closest("li")?.textContent)).toContain("1 portie · 420 kcal");
    await userEvent.click(screen.getByRole("button", { name: "Gegeten: Linzensoep" }));
    await waitFor(() => expect(fetch.calls()).toContain("POST /api/food/entries"));
    expect(body(fetch, "POST")).toMatchObject({ date: "2026-12-01", slot: "DINNER", source: "PLANNED", plannedMealId: 40, servings: 1 });
    expect(await screen.findByText("Linzensoep toegevoegd bij avondeten.")).toBeInTheDocument();
    // the line stands on the POST's answer; the button goes when the day is read again (#214)
    await waitFor(() => expect(screen.queryByRole("button", { name: "Gegeten: Linzensoep" })).toBeNull());
  });

  it("a planned meal without kcal says so and 'Gegeten' sends no POST: it opens Snel with the recipe name", async () => {
    const fetch = serve(page({}, day({ plannedMeals: [planned({ kcalPerServing: null, proteinPerServingG: null })] })));
    render(<FoodView />);
    await ready();
    expect(screen.getByText(/geen calorieën in Mealie/)).toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: "Gegeten: Linzensoep" }));
    expect(fetch.calls().filter((c) => c.startsWith("POST"))).toEqual([]);
    expect(nav.push).toHaveBeenCalledWith("/food/add?name=Linzensoep");
  });

  it("a failed 'Gegeten' keeps the row and says so", async () => {
    serve(page({ "POST /api/food/entries": problem(500, "X") }, day({ plannedMeals: [planned()] })));
    render(<FoodView />);
    await ready();
    await userEvent.click(screen.getByRole("button", { name: "Gegeten: Linzensoep" }));
    expect(await screen.findByRole("alert")).toHaveTextContent("Niet opgeslagen");
    expect(screen.getByRole("button", { name: "Gegeten: Linzensoep" })).toBeEnabled();
  });

  it("a planned meal the server rejects as INVALID_SOURCE says 'Dit kan hier niet worden toegevoegd.'", async () => {
    serve(page({ "POST /api/food/entries": problem(400, "INVALID_SOURCE") }, day({ plannedMeals: [planned()] })));
    render(<FoodView />);
    await ready();
    await userEvent.click(screen.getByRole("button", { name: "Gegeten: Linzensoep" }));
    expect(await screen.findByRole("alert")).toHaveTextContent("Dit kan hier niet worden toegevoegd.");
  });

  it("logged planned meals are not shown again (their entry is)", async () => {
    serve(page({}, day({ plannedMeals: [planned({ logged: true })] })));
    render(<FoodView />);
    await ready();
    expect(screen.queryByRole("button", { name: /^Gegeten:/ })).toBeNull();
  });
});

describe("Eten: Garmin items and the day-intake rule (food.md 7)", () => {
  it("GARMIN intake: the Garmin items are the log, read-only, with the source note; Verbergen hides one", async () => {
    let calls = 0;
    const fetch = serve(
      page(
        {
          "GET /api/food": () => json(calls++ === 0 ? day({ intakeSource: "GARMIN", entries: [garmin(7, { name: "Yoghurt" })] }) : day({ intakeSource: "GARMIN", entries: [garmin(7, { name: "Yoghurt", hidden: true })] })),
          "PATCH /api/food/entries/7": json(garmin(7, { hidden: true })),
        },
      ),
    );
    render(<FoodView />);
    await ready();
    expect(screen.getByText(/^Uit Garmin Connect\. Voeg je hier iets toe/)).toBeInTheDocument();
    const item = screen.getByRole("button", { name: /^Yoghurt, .*uit Garmin Connect$/ });
    expect(item).toHaveAttribute("aria-expanded", "false");
    await userEvent.click(item);
    expect(screen.getByText(/^Eiwit 8 g · koolhydraten 38 g · vet 4 g$/)).toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: "Verbergen" }));
    await waitFor(() => expect(body(fetch, "PATCH")).toEqual({ hidden: true }));
    expect(await screen.findByRole("button", { name: "1 verborgen onderdeel" })).toBeInTheDocument();
  });

  it("OpenCoach entries count: Garmin items are one collapsed group 'Ook in Garmin Connect · 2, telt niet mee' with the 'zo tellen we niets dubbel' note", async () => {
    serve(page({}, day({ entries: [entry(), garmin(7), garmin(8)] })));
    const { container } = render(<FoodView />);
    await ready();
    expect(container.querySelectorAll(".fd-slot .fd-garmin")).toHaveLength(0);
    const head = screen.getByRole("button", { name: /^Ook in Garmin Connect · 2, telt niet mee$/ });
    expect(head).toHaveAttribute("aria-expanded", "false");
    await userEvent.click(head);
    expect(screen.getByText(/Zo tellen we niets dubbel\.$/)).toBeInTheDocument();
    expect(screen.getAllByRole("button", { name: /^Garmin \d, .*uit Garmin Connect$/ })).toHaveLength(2);
  });

  it("hidden items are their own group; 'Tonen' unhides, a failed save says 'Niet opgeslagen · Opnieuw' and Opnieuw retries", async () => {
    let fail = true;
    const fetch = serve(
      page({
        "GET /api/food": json(day({ intakeSource: "NONE", entries: [garmin(7, { hidden: true }), garmin(8, { hidden: true })], totals: { kcal: 0, proteinG: null, carbsG: null, fatG: null } })),
        "PATCH /api/food/entries/7": () => (fail ? problem(500, "X") : json(garmin(7))),
      }),
    );
    render(<FoodView />);
    await ready();
    await userEvent.click(screen.getByRole("button", { name: "2 verborgen onderdelen" }));
    expect(screen.getByText("Verborgen onderdelen tellen niet mee.")).toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: /^Garmin 7,/ }));
    await userEvent.click(screen.getByRole("button", { name: "Tonen" }));
    expect(await screen.findByRole("alert")).toHaveTextContent("Niet opgeslagen ·");
    fail = false;
    await userEvent.click(screen.getByRole("button", { name: "Opnieuw" }));
    await waitFor(() => expect(screen.queryByRole("alert")).toBeNull());
    expect(fetch.calls().filter((c) => c.startsWith("PATCH"))).toHaveLength(2);
    expect(body(fetch, "PATCH")).toEqual({ hidden: false });
  });

  it("an item Garmin's S1 marked invalid sits with the hidden ones and has no 'Tonen' (the user never hid it)", async () => {
    serve(page({}, day({ intakeSource: "GARMINCOACH", entries: [entry(), garmin(9, { invalid: true })] })));
    render(<FoodView />);
    await ready();
    await userEvent.click(screen.getByRole("button", { name: "1 verborgen onderdeel" }));
    await userEvent.click(screen.getByRole("button", { name: /^Garmin 9,/ }));
    expect(screen.queryByRole("button", { name: "Tonen" })).toBeNull();
    expect(screen.queryByRole("button", { name: "Verbergen" })).toBeNull();
  });
});

describe("Eten: the incomplete day toggle (food.md 3.4)", () => {
  it("is shown only when the day has intake, never pre-ticked, and saves on tap with PUT /api/food/days/{date}", async () => {
    const fetch = serve(page({ "PUT /api/food/days/2026-12-01": new Response(null, { status: 204 }) }));
    render(<FoodView />);
    await ready();
    const box = screen.getByRole("checkbox", { name: "Niet alles ingevuld" });
    expect(box).not.toBeChecked();
    expect(box).toHaveAccessibleDescription("Kies dit als je niet alles hebt opgeschreven. Dan telt deze dag niet mee als we leren hoeveel je verbrandt.");
    await userEvent.click(box);
    await waitFor(() => expect(body(fetch, "PUT")).toEqual({ incomplete: true }));
    expect(box).toBeChecked();
  });

  it("is absent on a day with nothing logged", async () => {
    serve(page({}, emptyDay()));
    render(<FoodView />);
    await ready();
    expect(screen.queryByRole("checkbox")).toBeNull();
  });

  it("a failed save reverts the box and says 'Niet opgeslagen · Opnieuw'; Opnieuw saves again", async () => {
    let fail = true;
    const fetch = serve(page({ "PUT /api/food/days/2026-12-01": () => (fail ? problem(500, "X") : new Response(null, { status: 204 })) }));
    render(<FoodView />);
    await ready();
    const box = screen.getByRole("checkbox", { name: "Niet alles ingevuld" });
    await userEvent.click(box);
    expect(await screen.findByRole("alert")).toHaveTextContent("Niet opgeslagen");
    expect(box).not.toBeChecked();
    fail = false;
    await userEvent.click(screen.getByRole("button", { name: "Opnieuw" }));
    await waitFor(() => expect(box).toBeChecked());
    expect(fetch.calls().filter((c) => c.startsWith("PUT"))).toHaveLength(2);
  });
});

describe("Eten: the entry editor (food.md 6)", () => {
  it("an OFF entry edits its amount: the preview follows, Opslaan sends only amount, unit and slot (the server recomputes)", async () => {
    let calls = 0;
    const fetch = serve(
      page({
        "GET /api/food": () => json(calls++ === 0 ? day() : day({ entries: [entry({ amount: 100, kcal: 375 })] })),
        "PATCH /api/food/entries/31": json(entry({ amount: 100 })),
      }),
    );
    render(<FoodView />);
    await ready();
    await userEvent.click(screen.getByRole("button", { name: rx("Havermout, 60 g", "start") }));
    const field = screen.getByLabelText("Hoeveelheid");
    await userEvent.clear(field);
    await userEvent.type(field, "100");
    expect(plain(document.querySelector(".fa-preview")?.textContent)).toBe("375 kcal · eiwit 13 g · koolhydraten 63 g · vet 7 g");
    // the editor's attribution links this product's page; the page foot links the site
    expect(screen.getAllByRole("link", { name: "Open Food Facts" }).map((a) => a.getAttribute("href"))).toEqual(["https://world.openfoodfacts.org/product/8710400000001", "https://world.openfoodfacts.org"]);
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    await waitFor(() => expect(body(fetch, "PATCH")).toEqual({ amount: 100, unit: "g", slot: "BREAKFAST" }));
    await waitFor(() => expect(screen.queryByRole("form", { name: /Aanpassen/ })).toBeNull());
  });

  it("an estimate edits name, amount, kcal and macros; PLANNED edits servings in 0,5 steps and sends servings and slot only", async () => {
    const fetch = serve(page({ "PATCH /api/food/entries/33": json(entry({ id: 33 })), "PATCH /api/food/entries/60": json(entry({ id: 60 })) }, day({
      entries: [
        entry({ id: 33, slot: "LUNCH", source: "ESTIMATE", name: "Boterham", brand: null, amount: 2, unit: "serving", kcal: 300, productCode: null, per100: null }),
        entry({ id: 60, slot: "DINNER", source: "PLANNED", name: "Soep", brand: null, amount: 1, unit: "serving", kcal: 420, productCode: null, per100: null, plannedMealId: 4 }),
      ],
    })));
    render(<FoodView />);
    await ready();
    await userEvent.click(screen.getByRole("button", { name: /^Boterham/ }));
    const name = screen.getByLabelText(/^Naam/);
    await userEvent.clear(name);
    await userEvent.type(name, "Brood");
    const kcal = screen.getByLabelText("Calorieën (kcal)");
    await userEvent.clear(kcal);
    await userEvent.type(kcal, "250");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    await waitFor(() => expect(body(fetch, "PATCH")).toMatchObject({ name: "Brood", amount: 2, unit: "serving", kcal: 250, proteinG: 8, slot: "LUNCH" }));

    await userEvent.click(await screen.findByRole("button", { name: /^Soep/ }));
    expect(screen.getByText("De calorieën komen uit het recept in Mealie.")).toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: "Porties: Meer" }));
    expect(screen.getByLabelText("Porties")).toHaveValue("1,5");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    await waitFor(() => expect(fetch.calls().filter((c) => c.startsWith("PATCH"))).toHaveLength(2));
    const second = JSON.parse(String((fetch.mock.calls.filter((c) => (c[1] as RequestInit | undefined)?.method === "PATCH")[1][1] as RequestInit).body));
    expect(second).toEqual({ servings: 1.5, slot: "DINNER" });
  });

  it("only one editor is open at a time; Annuleren closes it without a request", async () => {
    const fetch = serve(page());
    render(<FoodView />);
    await ready();
    await userEvent.click(screen.getByRole("button", { name: /^Havermout/ }));
    await userEvent.click(screen.getByRole("button", { name: /^Halfvolle melk/ }));
    expect(screen.getAllByRole("form")).toHaveLength(1);
    await userEvent.click(screen.getByRole("button", { name: "Annuleren" }));
    expect(screen.queryByRole("form")).toBeNull();
    expect(fetch.calls().filter((c) => !c.startsWith("GET"))).toEqual([]);
  });

  it("an open editor keeps 'Eten toevoegen' the page's one ink button: its Opslaan is the outline capsule, Annuleren the plain verb (ADR 0028 item 12)", async () => {
    serve(page());
    const { container } = render(<FoodView />);
    await ready();
    await userEvent.click(screen.getByRole("button", { name: /^Havermout/ }));
    const form = screen.getByRole("form");
    expect(within(form).getByRole("button", { name: "Opslaan" })).toHaveClass("wk-outline");
    expect(within(form).getByRole("button", { name: "Annuleren" })).toHaveClass("wk-textbtn");
    expect(Array.from(container.querySelectorAll(".ui-btn, .wk-primary, .v3-btn, .bm-primary")).map((b) => b.textContent)).toEqual(["Eten toevoegen"]);
  });

  it("INVALID_NUTRITION with field kcal lands under Calorieën; macros under the macro row; an unknown field above the commit", async () => {
    let answer = problem(400, "INVALID_NUTRITION");
    const bad = (field: string) => json({ code: "INVALID_NUTRITION", field }, 400);
    const fetch = serve(
      page({ "PATCH /api/food/entries/33": () => answer }, day({ entries: [entry({ id: 33, source: "ESTIMATE", name: "Boterham", brand: null, amount: 2, unit: "serving", kcal: 220, proteinG: 8, carbsG: 38, fatG: 4, productCode: null, per100: null })] })),
    );
    render(<FoodView />);
    await ready();
    await userEvent.click(screen.getByRole("button", { name: /^Boterham/ }));
    answer = bad("kcal");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    expect(await screen.findByText("Tussen 0 en 3.000 kcal per onderdeel.")).toBeInTheDocument();
    answer = bad("macros");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    expect(await screen.findByText("De calorieën passen niet bij eiwit, koolhydraten en vet.")).toBeInTheDocument();
    answer = bad("amount");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    expect(await screen.findByText("Meer dan 0 en hoogstens 20 porties.")).toBeInTheDocument();
    answer = bad("whatever");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    expect(await screen.findByText("Dit klopt niet helemaal. Kijk de waarden na.")).toBeInTheDocument();
    answer = problem(400, "INVALID_SOURCE");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    expect(await screen.findByText("Dit kan hier niet worden toegevoegd.")).toBeInTheDocument();
    void fetch;
  });

  it("ENTRY_NOT_FOUND closes the editor, says so under the slot head and re-reads", async () => {
    let calls = 0;
    serve(page({ "GET /api/food": () => json(calls++ === 0 ? day() : day({ entries: [] })), "PATCH /api/food/entries/31": problem(404, "ENTRY_NOT_FOUND") }));
    render(<FoodView />);
    await ready();
    await userEvent.click(screen.getByRole("button", { name: /^Havermout/ }));
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    await waitFor(() => expect(calls).toBeGreaterThan(1));
    expect(screen.queryByRole("form")).toBeNull();
  });

  it("Verwijderen asks first (name and consequence), then DELETE, then the slot says '{name} verwijderd.'", async () => {
    let calls = 0;
    const fetch = serve(
      page({
        "GET /api/food": () => json(calls++ === 0 ? day() : day({ entries: day().entries.filter((e) => e.id !== 31) })),
        "DELETE /api/food/entries/31": new Response(null, { status: 204 }),
      }),
    );
    render(<FoodView />);
    await ready();
    await userEvent.click(screen.getByRole("button", { name: /^Havermout/ }));
    await userEvent.click(screen.getByRole("button", { name: "Verwijderen" }));
    expect(screen.getByText("Havermout verwijderen?")).toBeInTheDocument();
    expect(screen.getByText("Het telt dan niet meer mee voor deze dag.")).toBeInTheDocument();
    expect(fetch.calls().filter((c) => c.startsWith("DELETE"))).toEqual([]);
    const confirm = within(screen.getByRole("group", { name: "Havermout verwijderen?" }));
    await userEvent.click(confirm.getByRole("button", { name: "Verwijderen" }));
    expect(await screen.findByText("Havermout verwijderd.")).toBeInTheDocument();
    expect(fetch.calls()).toContain("DELETE /api/food/entries/31");
  });

  it("Annuleren inside the delete confirm goes back to the form", async () => {
    serve(page());
    render(<FoodView />);
    await ready();
    await userEvent.click(screen.getByRole("button", { name: /^Havermout/ }));
    await userEvent.click(screen.getByRole("button", { name: "Verwijderen" }));
    const confirm = within(screen.getByRole("group", { name: "Havermout verwijderen?" }));
    await userEvent.click(confirm.getByRole("button", { name: "Annuleren" }));
    expect(screen.queryByRole("group", { name: "Havermout verwijderen?" })).toBeNull();
    expect(screen.getByRole("form", { name: /Aanpassen/ })).toBeInTheDocument();
  });
});

describe("Eten: layout by the page's own width (food.md 3.2)", () => {
  it.each([700, 1200])("has the global actions + and Instellingen in its header, once, at %i px (ADR 0028 item 7)", async (width) => {
    pageWidth(width);
    serve(page());
    render(<FoodView />);
    await ready();
    expectGlobalActions();
  });

  it("below 940 the add flow is a page: one ink 'Eten toevoegen' link, no docked panel", async () => {
    pageWidth(700);
    serve(page());
    const { container } = render(<FoodView />);
    await ready();
    // the page's ink add button and the header's `+` (ADR 0028 item 7) both lead to today's add flow
    expect(container.querySelector("a.fd-addbtn")).toHaveAttribute("href", "/food/add");
    expect(screen.getAllByRole("link", { name: "Eten toevoegen" })).toHaveLength(2);
    expect(container.querySelector(".fd-dock")).toBeNull();
  });

  it("above the tab bar the add flow stays a page however wide it is (#314)", async () => {
    vi.stubGlobal("matchMedia", (q: string) => ({ matches: false, media: q, addEventListener: () => {}, removeEventListener: () => {} }));
    pageWidth(1200);
    serve(page());
    const { container } = render(<FoodView />);
    await ready();
    expect(container.querySelector("a.fd-addbtn")).toHaveAttribute("href", "/food/add");
    expect(container.querySelector(".fd-dock")).toBeNull();
  });

  it("another day's add link carries the date", async () => {
    pageWidth(700);
    nav.params = new URLSearchParams("date=2026-11-30");
    serve({ "GET /api/food?date=2026-11-30": json(day({ date: "2026-11-30" })) });
    const { container } = render(<FoodView />);
    await ready();
    expect(container.querySelector("a.fd-addbtn")).toHaveAttribute("href", "/food/add?date=2026-11-30");
  });

  it("from 940 the add flow is docked in the right column as its own landmark and the page has no add link", async () => {
    pageWidth(1200);
    serve(page({ "GET /api/food/recent?limit=20": json({ items: [] }) }, day({ plannedMeals: [planned()] })));
    const { container } = render(<FoodView />);
    await ready();
    const dock = screen.getByRole("complementary", { name: "Eten toevoegen" });
    expect(container.querySelector(".fd-cols")).not.toBeNull();
    expect(within(dock).getByRole("heading", { name: "Toevoegen" })).toBeInTheDocument();
    expect(within(dock).getByRole("radio", { name: "Gepland" })).toBeChecked();
    expect(container.querySelector("a.fd-addbtn")).toBeNull();
    // the header's `+` stays on a wide screen (ADR 0028 item 7), once
    expect(screen.getAllByRole("link", { name: "Eten toevoegen" })).toHaveLength(1);
  });

  it("docked: 'Gegeten' on a planned meal without kcal opens Snel in the panel with the recipe name", async () => {
    pageWidth(1200);
    serve(page({}, day({ plannedMeals: [planned({ kcalPerServing: null, proteinPerServingG: null })] })));
    render(<FoodView />);
    await ready();
    const dock = within(screen.getByRole("complementary", { name: "Eten toevoegen" }));
    expect(dock.queryByLabelText(/^Naam/)).toBeNull();
    await userEvent.click(screen.getAllByRole("button", { name: "Gegeten: Linzensoep" })[0]);
    expect(dock.getByRole("radio", { name: "Snel" })).toBeChecked();
    expect(dock.getByLabelText(/^Naam/)).toHaveValue("Linzensoep");
  });

  it("the entry rows keep one shared column set (no row sizes its own columns)", async () => {
    serve(page());
    const { container } = render(<FoodView />);
    await ready();
    expect(container.querySelectorAll(".fd-log")).toHaveLength(1);
    expect(container.querySelectorAll(".fd-slot")).toHaveLength(2);
  });
});
