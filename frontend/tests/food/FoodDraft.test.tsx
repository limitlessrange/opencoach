// ADR 0022 F17: UX3 (dropped items named, "zelf invullen"), UX5 (unsent add input kept in memory) and UX6 ("Foto" from the
// day) on the web.
import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { AddPanel } from "@/components/food/AddPanel";
import { DRAFT_TTL_MS, setDraftOwner } from "@/components/food/addDraft";
import { FoodAddView } from "@/components/food/FoodAddView";
import { FoodView } from "@/components/food/FoodView";
import { setActiveLang } from "@/lib/i18n";
import { day, entry, json, pageWidth, serve, type Routes } from "./fixtures";

const nav = vi.hoisted(() => ({ push: vi.fn(), params: new URLSearchParams() }));
vi.mock("next/navigation", () => ({
  useRouter: () => ({ push: nav.push, replace: nav.push }),
  usePathname: () => "/food",
  useSearchParams: () => nav.params,
}));
const read = vi.hoisted(() => vi.fn());
vi.mock("@/lib/photo", async (orig) => ({ ...(await orig<typeof import("@/lib/photo")>()), readPhoto: read }));

const NOW = new Date("2026-12-01T08:00:00");
beforeEach(() => {
  setActiveLang("nl");
  nav.params = new URLSearchParams();
  read.mockReset();
  read.mockResolvedValue({ mimeType: "image/jpeg", data: "QUJD" });
  vi.useFakeTimers({ toFake: ["Date"], now: NOW }); // 08:00: the clock suggests Ontbijt
});
afterEach(() => {
  vi.useRealTimers();
  vi.restoreAllMocks();
});

const base = (extra: Routes = {}): Routes => ({
  "GET /api/coach/profile": json({ enabled: true, intakeDone: true }),
  "GET /api/coach/connection": json({ provider: "openai-compatible", providerName: "Google Gemini" }),
  ...extra,
});
const estimate = (over = {}) => ({
  items: [
    { name: "Volkoren boterham", amount: 2, unit: "serving", kcal: 220, proteinG: 9, carbsG: 38, fatG: 3 },
    { name: "Jonge kaas", amount: 40, unit: "g", kcal: 145, proteinG: 10, carbsG: 0, fatG: 11 },
    { name: "Appel", amount: 1, unit: "serving", kcal: 95, proteinG: 0.5, carbsG: 21, fatG: 0.3 },
  ],
  dropped: 0,
  droppedNames: [],
  ...over,
});
const panel = (date = "2026-12-01") => render(<AddPanel date={date} isToday={date === "2026-12-01"} planned={[]} docked={false} onChanged={() => undefined} onCancel={() => undefined} />);
const method = (name: string) => screen.getByRole("radio", { name });
const calls = (fetch: ReturnType<typeof serve>, prefix: string) => fetch.calls().filter((c) => c.startsWith(prefix));
const describeIt = async (text = "twee boterhammen met kaas en een appel") => {
  await userEvent.click(method("Beschrijven"));
  await userEvent.type(await screen.findByLabelText("Wat heb je gegeten?"), text);
};
const estimateIt = async () => {
  await userEvent.click(screen.getByRole("button", { name: "Schat in" }));
  await screen.findByRole("heading", { name: "Schatting van de coach" });
};
const reopen = async (view: { unmount: () => void }, date?: string) => {
  view.unmount();
  return panel(date);
};

describe("UX3: a dropped item is named and can be added by hand (ADR 0022 F17.1)", () => {
  it("one name: the line names it, one 'zelf invullen' link opens Snel with the name and the chosen meal kept", async () => {
    serve(base({ "POST /api/food/estimate": json(estimate({ dropped: 1, droppedNames: ["wijn"] })) }));
    panel();
    await describeIt();
    await estimateIt();
    expect(screen.getByText("wijn kon de coach niet schatten; het staat er niet bij.")).toBeInTheDocument();
    expect(screen.queryByText(/niet goed schatten/)).toBeNull();
    await userEvent.selectOptions(screen.getByLabelText("Maaltijd"), "DINNER");
    await userEvent.click(screen.getByRole("button", { name: "wijn zelf invullen" }));
    expect(method("Snel")).toBeChecked();
    expect(screen.getByLabelText(/^Naam/)).toHaveValue("wijn");
    expect(screen.getByLabelText("Maaltijd")).toHaveValue("DINNER");
  });

  it("several names: joined with ', ' and 'en' before the last; at most three links", async () => {
    serve(base({ "POST /api/food/estimate": json(estimate({ dropped: 4, droppedNames: ["wijn", "bier", "cola", "thee"] })) }));
    panel();
    await describeIt();
    await estimateIt();
    expect(screen.getByText("wijn, bier, cola en thee kon de coach niet schatten; die staan er niet bij.")).toBeInTheDocument();
    expect(screen.getAllByRole("button", { name: /zelf invullen$/ }).map((b) => b.textContent)).toEqual(["wijn zelf invullen", "bier zelf invullen", "cola zelf invullen"]);
  });

  it("without names the old line stays, plus one 'Zelf invullen' link to an empty Snel", async () => {
    serve(base({ "POST /api/food/estimate": json(estimate({ dropped: 1, droppedNames: [] })) }));
    panel();
    await describeIt();
    await estimateIt();
    expect(screen.getByText("1 onderdeel kon de coach niet goed schatten; dat is weggelaten.")).toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: "Zelf invullen" }));
    expect(method("Snel")).toBeChecked();
    expect(screen.getByLabelText(/^Naam/)).toHaveValue("");
  });
});

describe("F17.6: 'zelf invullen' keeps the estimate; names and a remainder", () => {
  const named = () => serve(base({ "POST /api/food/estimate": json(estimate({ dropped: 2, droppedNames: ["wijn", "bier"] })), "POST /api/food/entries": json(entry({ name: "wijn" }), 201) }));

  it("a Snel add returns to the kept estimate, with that name out of the dropped line and the items as they were", async () => {
    const fetch = named();
    panel();
    await describeIt();
    await estimateIt();
    await userEvent.click(screen.getByRole("button", { name: "Weglaten: Appel" }));
    await userEvent.click(screen.getByRole("button", { name: "wijn zelf invullen" }));
    expect(screen.getByLabelText(/^Naam/)).toHaveValue("wijn");
    await userEvent.type(screen.getByLabelText("Calorieën (kcal)"), "120");
    await userEvent.click(screen.getByRole("button", { name: "Toevoegen" }));
    expect(await screen.findByRole("heading", { name: "Schatting van de coach" })).toBeInTheDocument();
    expect(screen.getByText("bier kon de coach niet schatten; het staat er niet bij.")).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "wijn zelf invullen" })).toBeNull();
    expect(screen.getByRole("button", { name: "2 toevoegen" })).toBeInTheDocument();
    expect(calls(fetch, "POST /api/food/estimate")).toHaveLength(1);
  });

  it("Annuleren in Snel returns to the kept estimate too, with that name out of the line", async () => {
    named();
    panel();
    await describeIt();
    await estimateIt();
    await userEvent.click(screen.getByRole("button", { name: "wijn zelf invullen" }));
    await userEvent.click(screen.getByRole("button", { name: "Annuleren" }));
    expect(await screen.findByRole("heading", { name: "Schatting van de coach" })).toBeInTheDocument();
    expect(screen.getByText("bier kon de coach niet schatten; het staat er niet bij.")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "3 toevoegen" })).toBeInTheDocument();
  });

  it("dropped beyond the names: the named line AND the count line for the rest", async () => {
    serve(base({ "POST /api/food/estimate": json(estimate({ dropped: 3, droppedNames: ["wijn"] })) }));
    panel();
    await describeIt();
    await estimateIt();
    expect(screen.getByText("wijn kon de coach niet schatten; het staat er niet bij.")).toBeInTheDocument();
    expect(screen.getByText("2 onderdelen kon de coach niet goed schatten; die zijn weggelaten.")).toBeInTheDocument();
  });
});

describe("F17.6: 'Foto' starts on Beschrijven, never over a kept estimate", () => {
  it("a kept unconfirmed estimate is dropped and the picker opens on Beschrijven; the kept text stays", async () => {
    serve(base({ "POST /api/food/estimate": json(estimate()) }));
    const view = panel();
    await describeIt();
    await estimateIt();
    view.unmount();
    const click = vi.spyOn(HTMLInputElement.prototype, "click").mockImplementation(() => undefined);
    render(<AddPanel date="2026-12-01" isToday planned={[]} docked={false} onChanged={() => undefined} onCancel={() => undefined} photoRequest={{ n: 1 }} />);
    expect(await screen.findByLabelText("Wat heb je gegeten?")).toHaveValue("twee boterhammen met kaas en een appel");
    expect(screen.queryByRole("heading", { name: "Schatting van de coach" })).toBeNull();
    expect(click).toHaveBeenCalledTimes(1);
  });
});

describe("UX5: unsent add input is kept in memory (ADR 0022 F17.3)", () => {
  it("(a) the typed text and the method are still there after closing and reopening on the same date", async () => {
    serve(base());
    const view = panel();
    await describeIt("een bord pasta");
    await reopen(view);
    expect(method("Beschrijven")).toBeChecked();
    expect(await screen.findByLabelText("Wat heb je gegeten?")).toHaveValue("een bord pasta");
  });

  it("(b) an unconfirmed estimate comes back with the same items and no second model call; edits and the meal stay", async () => {
    const fetch = serve(base({ "POST /api/food/estimate": json(estimate()) }));
    const view = panel();
    await describeIt();
    await estimateIt();
    await userEvent.selectOptions(screen.getByLabelText("Maaltijd"), "LUNCH");
    await userEvent.click(screen.getByRole("button", { name: "Weglaten: Appel" }));
    await reopen(view);
    expect(await screen.findByRole("heading", { name: "Schatting van de coach" })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "2 toevoegen" })).toBeInTheDocument();
    expect(screen.queryByText("Appel")).toBeNull();
    expect(screen.getByLabelText("Maaltijd")).toHaveValue("LUNCH");
    expect(calls(fetch, "POST /api/food/estimate")).toHaveLength(1);
  });

  it("the photo is kept too (never persisted: it lives in the module, not in storage), until it is removed", async () => {
    serve(base());
    const view = panel();
    await userEvent.click(method("Beschrijven"));
    await userEvent.upload(await screen.findByTestId("photo-input"), new File(["x"], "a.jpg", { type: "image/jpeg" }));
    await screen.findByRole("button", { name: "Foto weghalen" });
    const again = await reopen(view);
    expect(await screen.findByRole("button", { name: "Foto weghalen" })).toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: "Foto weghalen" }));
    await reopen(again);
    await userEvent.click(method("Beschrijven")); // nothing kept: the meal and method are not kept either (F17.6)
    await screen.findByLabelText("Wat heb je gegeten?");
    expect(screen.queryByRole("button", { name: "Foto weghalen" })).toBeNull();
    expect(window.localStorage.length).toBe(0);
  });

  it("F17.6 the photo leaves memory once its estimate is answered: a reopen has none and a second 'Schat in' sends no image", async () => {
    const bodies: unknown[] = [];
    serve(base({ "POST /api/food/estimate": (b: unknown) => (bodies.push(b), json(estimate())) }));
    const view = panel();
    await userEvent.click(method("Beschrijven"));
    await userEvent.upload(await screen.findByTestId("photo-input"), new File(["x"], "a.jpg", { type: "image/jpeg" }));
    await screen.findByRole("button", { name: "Foto weghalen" });
    await estimateIt();
    expect(bodies[0]).toMatchObject({ photo: { mimeType: "image/jpeg", data: "QUJD" } });
    await reopen(view);
    await screen.findByRole("heading", { name: "Schatting van de coach" });
    await userEvent.click(screen.getByRole("button", { name: /Beschrijven$/ })); // back / "Opnieuw beschrijven"
    await userEvent.type(await screen.findByLabelText("Wat heb je gegeten?"), "een appel");
    expect(screen.queryByRole("button", { name: "Foto weghalen" })).toBeNull();
    await estimateIt();
    expect(bodies).toHaveLength(2);
    expect(bodies[1]).not.toHaveProperty("photo");
  });

  it("(c) another date opens clean, and the text is back on its own date (F26.9)", async () => {
    serve(base());
    const view = panel();
    await describeIt("een bord pasta");
    const other = await reopen(view, "2026-11-30");
    expect(method("Beschrijven")).toBeChecked(); // the default (F31.2), not a kept method
    expect(await screen.findByLabelText("Wat heb je gegeten?")).toHaveValue("");
    await reopen(other);
    expect(await screen.findByLabelText("Wat heb je gegeten?")).toHaveValue("een bord pasta");
  });

  it("older than 3 hours opens clean", async () => {
    serve(base());
    const view = panel();
    await describeIt("een bord pasta");
    vi.setSystemTime(new Date(NOW.getTime() + DRAFT_TTL_MS + 60_000));
    await reopen(view);
    await userEvent.click(method("Beschrijven"));
    expect(await screen.findByLabelText("Wat heb je gegeten?")).toHaveValue("");
  });

  it("(d) after a successful add the text, the photo and the estimate are gone", async () => {
    serve(base({ "POST /api/food/estimate": json(estimate()), "POST /api/food/entries": json(entry(), 201) }));
    const view = panel();
    await describeIt();
    await estimateIt();
    await userEvent.click(screen.getByRole("button", { name: "3 toevoegen" }));
    expect(await screen.findByText("3 onderdelen toegevoegd bij ontbijt.")).toBeInTheDocument();
    await reopen(view);
    expect(screen.queryByRole("heading", { name: "Schatting van de coach" })).toBeNull();
    await userEvent.click(method("Beschrijven"));
    expect(await screen.findByLabelText("Wat heb je gegeten?")).toHaveValue("");
  });

  it("F17.6 a successful add clears the meal and the method too: reopen starts on the clock meal and the default method", async () => {
    serve(base({ "POST /api/food/entries": json(entry(), 201) }));
    const view = panel();
    await userEvent.click(method("Snel"));
    await userEvent.type(await screen.findByLabelText(/^Naam/), "Chips");
    await userEvent.type(screen.getByLabelText("Calorieën (kcal)"), "150");
    await userEvent.selectOptions(screen.getByLabelText("Maaltijd"), "SNACK");
    await userEvent.click(screen.getByRole("button", { name: "Toevoegen" }));
    expect(await screen.findByText(/toegevoegd bij tussendoor/)).toBeInTheDocument();
    await reopen(view);
    expect(method("Beschrijven")).toBeChecked(); // the default method (F31.2)
    await userEvent.click(method("Snel"));
    expect(await screen.findByLabelText("Maaltijd")).toHaveValue("BREAKFAST");
  });

  it("F17.6 the meal and method come back with kept text", async () => {
    serve(base());
    const view = panel();
    await describeIt("een bord pasta");
    await reopen(view);
    expect(method("Beschrijven")).toBeChecked();
  });

  it("going back from the estimate drops the estimate (a new 'Schat in' is a new call) but keeps the text", async () => {
    const fetch = serve(base({ "POST /api/food/estimate": json(estimate()) }));
    const view = panel();
    await describeIt();
    await estimateIt();
    await userEvent.click(screen.getByRole("button", { name: /Beschrijven$/ }));
    await reopen(view);
    expect(screen.queryByRole("heading", { name: "Schatting van de coach" })).toBeNull();
    expect(await screen.findByLabelText("Wat heb je gegeten?")).toHaveValue("twee boterhammen met kaas en een appel");
    expect(calls(fetch, "POST /api/food/estimate")).toHaveLength(1);
  });
});

describe("UX6: 'Foto' on the food day (ADR 0022 F17.4)", () => {
  const dayRoutes = (enabled = true, extra: Routes = {}): Routes =>
    base({ "GET /api/food": json(day()), "GET /api/coach/profile": json({ enabled, intakeDone: true }), "GET /api/food/recent?limit=20": json({ items: [] }), ...extra });

  it("F17.6 docked (wide): there is no 'Foto' button, the add panel is already there with its own Foto", async () => {
    pageWidth(1200);
    serve(dayRoutes());
    render(<FoodView />);
    const dock = await screen.findByRole("complementary", { name: "Eten toevoegen" });
    await userEvent.click(within(dock).getByRole("radio", { name: "Beschrijven" }));
    await waitFor(() => expect(within(dock).getByRole("button", { name: "Foto" })).toBeInTheDocument());
    await new Promise((r) => setTimeout(r, 30));
    expect(screen.queryByRole("button", { name: "Eten toevoegen met een foto" })).toBeNull();
    expect(screen.queryByRole("link", { name: "Eten toevoegen met een foto" })).toBeNull();
  });

  it("below 940: 'Foto' is a Secondary link beside the ink 'Eten toevoegen' to the add page with photo=1", async () => {
    pageWidth(700);
    serve(dayRoutes());
    const { container } = render(<FoodView />);
    const photo = await screen.findByRole("link", { name: "Eten toevoegen met een foto" });
    expect(photo).toHaveAttribute("href", "/food/add?photo=1");
    expect(photo).toHaveClass("wk-outline");
    expect(container.querySelectorAll(".fd-page .wk-primary")).toHaveLength(1); // D71: one Primary per view
    expect(container.querySelector("a.fd-addbtn")).toHaveAttribute("href", "/food/add");
  });

  it("the add page with ?photo=1 opens Beschrijven and asks for the picture", async () => {
    nav.params = new URLSearchParams("photo=1");
    serve(dayRoutes());
    const click = vi.spyOn(HTMLInputElement.prototype, "click").mockImplementation(() => undefined);
    render(<FoodAddView />);
    expect(await screen.findByLabelText("Wat heb je gegeten?")).toBeInTheDocument();
    expect(screen.getByRole("radio", { name: "Beschrijven" })).toBeChecked();
    // The picker opens from an effect once the pane is ready; under CI load that can land after the label shows.
    await waitFor(() => expect(click).toHaveBeenCalledTimes(1));
  });

  it("is absent when the coach is off, wide or narrow", async () => {
    pageWidth(1200);
    serve(dayRoutes(false));
    const first = render(<FoodView />);
    await screen.findByRole("heading", { level: 1 });
    await waitFor(() => expect(screen.getByRole("complementary", { name: "Eten toevoegen" })).toBeInTheDocument());
    await new Promise((r) => setTimeout(r, 30));
    expect(screen.queryByRole("button", { name: "Eten toevoegen met een foto" })).toBeNull();
    first.unmount();
    pageWidth(700);
    serve(dayRoutes(false));
    render(<FoodView />);
    await screen.findByRole("heading", { level: 1 });
    await new Promise((r) => setTimeout(r, 30));
    expect(screen.queryByRole("link", { name: "Eten toevoegen met een foto" })).toBeNull();
  });

  it("is absent when no model is linked", async () => {
    pageWidth(700);
    serve(dayRoutes(true, { "GET /api/coach/connection": json({ provider: "none", providerName: null }) }));
    render(<FoodView />);
    await screen.findByRole("heading", { level: 1 });
    await new Promise((r) => setTimeout(r, 30));
    expect(screen.queryByRole("link", { name: "Eten toevoegen met een foto" })).toBeNull();
  });
});

describe("F26: the kept describe text after a reload", () => {
  it("the add flow opens on Beschrijven with the stored text, and emptying the field removes the record", async () => {
    window.localStorage.setItem("gc.food.draft", JSON.stringify({ v: 1, owner: "anna", date: "2026-12-01", at: NOW.getTime() - 60_000, text: "twee boterhammen met kaas" }));
    setDraftOwner("anna");
    serve(base());
    panel();
    expect(method("Beschrijven")).toBeChecked();
    expect(screen.getByLabelText("Wat heb je gegeten?")).toHaveValue("twee boterhammen met kaas");
    await userEvent.clear(screen.getByLabelText("Wat heb je gegeten?"));
    expect(window.localStorage.getItem("gc.food.draft")).toBeNull();
  });
});

describe("F27: a beer estimate keeps its carbs and alcohol (B15)", () => {
  const beer = { name: "Pils", amount: 500, unit: "ml", kcal: 215, proteinG: 2.5, carbsG: 18, fatG: 0, alcoholG: 19.7 };

  it("the row names alcohol, the fields only exist for the item with alcohol, and Toevoegen sends alcoholG with the four values", async () => {
    const fetch = serve(base({ "POST /api/food/estimate": json(estimate({ items: [beer, { name: "Chips", amount: 30, unit: "g", kcal: 160, proteinG: 2, carbsG: 15, fatG: 10, alcoholG: null }], dropped: 0 })), "POST /api/food/entries": json(entry({ id: 99 }), 201) }));
    panel();
    await describeIt("een halve liter bier en chips");
    await estimateIt();
    const rows = screen.getAllByRole("listitem");
    expect(rows[0].textContent?.replace(/ /g, " ")).toContain("500 ml · eiwit 3 g · alcohol 19,7 g");
    expect(rows[1].textContent).not.toContain("alcohol");
    await userEvent.click(screen.getByRole("button", { name: "Aanpassen: Chips" }));
    expect(screen.queryByLabelText("Alcohol (g)")).toBeNull();
    await userEvent.click(screen.getByRole("button", { name: "Aanpassen: Pils" }));
    expect(screen.getByLabelText("Alcohol (g)")).toHaveValue("19,7");
    await userEvent.click(screen.getByRole("button", { name: "2 toevoegen" }));
    await waitFor(() => expect(calls(fetch, "POST /api/food/entries")).toHaveLength(2));
    const bodies = fetch.mock.calls.filter((c) => c[0] === "/api/food/entries").map((c) => JSON.parse(String((c[1] as RequestInit).body)));
    expect(bodies[0]).toMatchObject({ name: "Pils", kcal: 215, proteinG: 2.5, carbsG: 18, fatG: 0, alcoholG: 19.7 });
    expect(bodies[1]).toMatchObject({ name: "Chips", alcoholG: null });
  });
});
