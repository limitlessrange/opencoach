// Settings > Coach > Taalmodel (ADR 0021 R16.3, design 10.1): every state and error code.
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { act, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { CoachSettings } from "@/components/settings/CoachSettings";
import { setActiveLang } from "@/lib/i18n";
import { nl } from "@/lib/i18n/nl";
import { fill } from "@/lib/planWords";
import { typeModel } from "./modelForm";
import type { CoachConnection, CoachCost } from "@/lib/api";
import { connection, empty, integrations, json, NO_CONNECTION, plain, problem, profile, serve, weight, type Routes } from "./fixtures";

vi.mock("next/navigation", () => ({ useRouter: () => ({ push: vi.fn() }), usePathname: () => "/settings/coach", useSearchParams: () => new URLSearchParams() }));

beforeEach(() => {
  setActiveLang("nl");
  vi.useFakeTimers({ toFake: ["Date"], now: new Date("2026-12-01T12:00:00") });
});
afterEach(() => {
  vi.useRealTimers();
  vi.unstubAllGlobals();
});

const routes = (conn = connection(), extra: Routes = {}): Routes => ({
  "GET /api/integrations": json(integrations({ coach: { provider: conn.provider, available: conn.provider !== "none", enabled: true, providerName: conn.providerName } })),
  "GET /api/coach/profile": json(profile()),
  "GET /api/weight": json(weight()),
  "GET /api/coach/connection": json(conn),
  "GET /api/auth/session": json({ authEnabled: true, authenticated: true, user: { username: "u", role: "USER", mustChangePassword: false } }),
  "POST /api/coach/connection/models": json({ models: ["gemini-2.5-flash"] }),
  ...extra,
});
const group = async () => within(await screen.findByRole("region", { name: "Taalmodel" }));
const body = (fetch: ReturnType<typeof serve>) => JSON.parse(String((fetch.mock.calls.find((c) => (c[1] as RequestInit | undefined)?.method === "PUT" && String(c[0]).includes("connection"))?.[1] as RequestInit).body));

describe("Taalmodel: read mode", () => {
  it("linked and working: the model row, the status row with a filled square and the check time, 'Koppeling wijzigen'", async () => {
    serve(routes());
    render(<CoachSettings />);
    const g = await group();
    expect(g.getByText("Google Gemini · gemini-2.5-flash")).toBeInTheDocument();
    expect(g.getByText("werkt · gecontroleerd 10:30")).toBeInTheDocument();
    expect(document.querySelector("[data-model=linked] .ls-sq")?.textContent).toBe("■");
    expect(g.getByRole("button", { name: /Koppeling wijzigen/ })).toBeInTheDocument();
    // the destructive verb is the last group of the page, not part of the Taalmodel group (design W4)
    expect(g.queryByRole("button", { name: "Taalmodel ontkoppelen" })).toBeNull();
    expect(screen.getByRole("button", { name: "Taalmodel ontkoppelen" })).toBeInTheDocument();
  });

  it("a failed check shows a hollow square and the error word, never the code", async () => {
    serve(routes(connection({ lastCheck: { ok: false, at: "2026-12-01T10:30:00", errorCode: "COACH_KEY_REJECTED" } })));
    const { container } = render(<CoachSettings />);
    const g = await group();
    expect(g.getByText("Het taalmodel kent deze sleutel niet.")).toBeInTheDocument();
    expect(container.querySelector("[data-model=linked] .ls-sq")?.textContent).toBe("□");
    expect(container.textContent).not.toContain("COACH_KEY_REJECTED");
  });

  it("a model without a display name says 'je taalmodel', never the adapter id", async () => {
    serve(routes(connection({ providerName: null })));
    const { container } = render(<CoachSettings />);
    const g = await group();
    expect(g.getByText("je taalmodel · gemini-2.5-flash")).toBeInTheDocument();
    expect(container.textContent).not.toContain("openai-compatible");
  });

  it("not linked: only 'Taalmodel koppelen', no status rows, no disconnect, the Coach track is hidden and its row says 'Niet gekoppeld'", async () => {
    serve(routes(NO_CONNECTION));
    render(<CoachSettings />);
    const g = await group();
    expect(g.getByRole("button", { name: /Taalmodel koppelen/ })).toBeInTheDocument();
    expect(g.queryByRole("button", { name: "Taalmodel ontkoppelen" })).toBeNull();
    expect(g.queryByText("Status")).toBeNull();
    expect(screen.queryByRole("radio", { name: "Aan" })).toBeNull();
    // W7: the Coach group head, then the sentence as a foot line; no bold floating line
    expect(screen.getByRole("heading", { level: 2, name: "Coach" })).toBeInTheDocument();
    expect(screen.getByText("Je hebt nog geen taalmodel gekoppeld.")).toHaveClass("cs-hint");
    expect(screen.queryByRole("form")).toBeNull(); // the form opens on tap, never by itself
  });

  it("managed by the server configuration (ENV): read-only rows, one foot line, no form row and no verb", async () => {
    serve(routes(connection({ managedBy: "ENV" })));
    render(<CoachSettings />);
    const g = await group();
    expect(g.getByText("Ingesteld in de serverconfiguratie.")).toBeInTheDocument();
    expect(g.getByText("Google Gemini · gemini-2.5-flash")).toBeInTheDocument();
    expect(g.queryByRole("button")).toBeNull();
  });

  it("loading is a band skeleton, a failed read says 'Dit kon niet geladen worden.' with the shared retry", async () => {
    serve(routes(connection(), { "GET /api/coach/profile": problem(500, "X") }));
    const { container } = render(<CoachSettings />);
    expect(container.querySelector(".cs-skel-row")).not.toBeNull();
    expect(container.textContent).not.toContain("Bezig");
    expect(await screen.findByRole("alert")).toHaveTextContent("Dit kon niet geladen worden.");
    expect(screen.getByRole("button", { name: "Probeer opnieuw" })).toBeInTheDocument();
  });
});

describe("Taalmodel: the form", () => {
  const open = async (conn = NO_CONNECTION, extra: Routes = {}) => {
    const fetch = serve(routes(conn, { "PUT /api/coach/connection": (b) => json(connection({ ...(b as object) })), ...extra }));
    render(<CoachSettings />);
    await userEvent.click((await (await group()).findByRole("button", { name: /^(Taalmodel koppelen|Koppeling wijzigen)/ })));
    return fetch;
  };

  it("presets only fill the fields: Gemini fills address and name, Lokaal fills a local address, Anders empties and shows 'Naam'", async () => {
    await open();
    const url = screen.getByLabelText("Adres") as HTMLInputElement;
    expect(url.value).toBe("https://generativelanguage.googleapis.com/v1beta/openai/");
    expect(screen.queryByLabelText("Naam")).toBeNull();
    await userEvent.click(screen.getByRole("radio", { name: "Lokaal (Ollama)" }));
    expect(url.value).toBe("http://localhost:11434/v1/");
    await userEvent.click(screen.getByRole("radio", { name: "Anders" }));
    expect(url.value).toBe("");
    expect(screen.getByLabelText("Naam")).toBeInTheDocument();
    expect(screen.queryByRole("radio", { name: /Claude/ })).toBeNull(); // absent until its adapter exists
  });

  it("the key is a password field, never prefilled; with a stored key the hint says leave empty to keep", async () => {
    await open(connection());
    const key = screen.getByLabelText("API-sleutel");
    expect(key).toHaveAttribute("type", "password");
    expect(key).toHaveValue("");
    expect(screen.getByText("Er staat een sleutel. Leeg laten = houden.")).toBeInTheDocument();
    expect(screen.getByLabelText("Adres")).toHaveValue("https://generativelanguage.googleapis.com/v1beta/openai/"); // the address IS prefilled
  });

  it("saving with an empty key sends apiKey null (keep); with a key sends it once and clears the field; says 'Gekoppeld.'", async () => {
    const fetch = await open(connection());
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    expect(await screen.findByText("Gekoppeld.")).toHaveAttribute("role", "status");
    expect(body(fetch)).toMatchObject({ provider: "openai-compatible", model: "gemini-2.5-flash", apiKey: null, providerName: "Google Gemini", structuredOutput: true });
    vi.unstubAllGlobals();
    const second = serve(routes(connection(), { "PUT /api/coach/connection": problem(422, "COACH_KEY_REJECTED") }));
    await userEvent.click((await (await group()).findByRole("button", { name: /wijzigen/ })));
    await userEvent.type(screen.getByLabelText("API-sleutel"), "sk-secret");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    await screen.findByText("Het taalmodel kent deze sleutel niet.");
    expect(body(second)).toMatchObject({ apiKey: "sk-secret" });
    expect(screen.getByLabelText("API-sleutel")).toHaveValue("");
    expect(document.body.innerHTML).not.toContain("sk-secret");
  });

  it("a new link needs an address and a model name before anything is sent", async () => {
    const fetch = await open();
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    expect(screen.getByText("Vul de naam van het model in.")).toBeInTheDocument();
    await userEvent.clear(screen.getByLabelText("Adres"));
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    const missing = screen.getByText("Vul het adres van de server in."); // #297: not "Dit adres kan niet"
    expect(screen.getByLabelText("Adres")).toHaveAttribute("aria-describedby", missing.id);
    expect(fetch.calls().some((c) => c.startsWith("PUT"))).toBe(false);
  });

  it.each([
    [400, "INVALID_URL", "Adres", "Dit adres kan niet. Gebruik https://, of http:// voor een server thuis, zoals http://localhost:11434/v1/."],
    [502, "COACH_UNREACHABLE", "Adres", "Niet bereikbaar op dit adres."],
    [422, "COACH_KEY_REJECTED", "API-sleutel", "Het taalmodel kent deze sleutel niet."],
  ])("%s %s: the words under the %s field", async (status, code, field, words) => {
    await open(NO_CONNECTION, { "PUT /api/coach/connection": problem(status, code) });
    await typeModel("m");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    const message = await screen.findByText(words);
    expect(message).toHaveAttribute("role", "alert");
    expect(screen.getByLabelText(field)).toHaveAttribute("aria-describedby", message.id);
  });

  it("409 ENV_MANAGED re-reads the connection into the read-only state", async () => {
    let reads = 0;
    await open(NO_CONNECTION, {
      "PUT /api/coach/connection": problem(409, "ENV_MANAGED"),
      "GET /api/coach/connection": () => json(++reads === 1 ? NO_CONNECTION : connection({ managedBy: "ENV" })),
    });
    await typeModel("m");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    expect(await screen.findByText("Ingesteld in de serverconfiguratie.")).toBeInTheDocument();
    expect(screen.queryByLabelText("Adres")).toBeNull();
  });

  it("503 SECRETS_KEY_MISSING: the server-level sentence above the buttons (user wording; the admin sees the key file sentence)", async () => {
    await open(NO_CONNECTION, { "PUT /api/coach/connection": problem(503, "SECRETS_KEY_MISSING") });
    await typeModel("m");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    expect(await screen.findByText("Koppelingen staan nog uit op deze server. Vraag je beheerder ze aan te zetten.")).toBeInTheDocument();
  });

  it("any other failure says 'Niet opgeslagen'", async () => {
    await open(NO_CONNECTION, { "PUT /api/coach/connection": problem(500, "X") });
    await typeModel("m");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    expect(await screen.findByText("Niet opgeslagen.")).toBeInTheDocument();
  });

  it("linking turns the Coach track on offer: it shows after a successful save", async () => {
    await open();
    await typeModel("gemini-2.5-flash");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    expect(await screen.findByRole("radio", { name: "Aan" })).toBeInTheDocument();
  });
});

describe("Taalmodel: unlink", () => {
  it("asks first (Annuleren first, outline verb) with the consequence, then DELETEs and the model is gone", async () => {
    const fetch = serve(routes(connection(), { "DELETE /api/coach/connection": empty(204) }));
    render(<CoachSettings />);
    await userEvent.click(await screen.findByRole("button", { name: "Taalmodel ontkoppelen" }));
    const dialog = screen.getByRole("alertdialog");
    expect(plain(dialog.textContent)).toContain("Daarna plant de coach niet meer");
    expect(within(dialog).getAllByRole("button").map((b) => b.textContent)).toEqual(["Annuleren", "Taalmodel ontkoppelen"]);
    await userEvent.click(within(dialog).getByRole("button", { name: "Taalmodel ontkoppelen" }));
    await waitFor(() => expect(fetch.calls()).toContain("DELETE /api/coach/connection"));
    expect(await screen.findByText("Je hebt nog geen taalmodel gekoppeld.")).toBeInTheDocument();
  });
});

// ---- ADR 0043 W1: what the coach costs per month (summary row, price fields, live estimate); fixtures: docs/adr/0043-fixtures ----
const adr = <T,>(name: string): T => JSON.parse(readFileSync(resolve(__dirname, "../../../docs/adr/0043-fixtures", name), "utf8")) as T;
const ESTIMATE = "POST /api/coach/connection/estimate";
const LIST = "POST /api/coach/connection/models";
const WORDS = nl.cost.words;
const word = (key: keyof typeof WORDS, vars?: Record<string, string | number>) => fill(WORDS[key], vars);
const PRICES_LINE = "Prijzen van 13 december 2026, 1 dollar = 0,92 euro.";
const withCost = (c: CoachConnection, over: Partial<CoachCost>): CoachConnection => ({ ...c, cost: { ...(c.cost as CoachCost), ...over } });
const estimateBodies = (fetch: ReturnType<typeof serve>) =>
  fetch.mock.calls.filter((c) => (c[1] as RequestInit | undefined)?.method === "POST" && String(c[0]).endsWith("/connection/estimate")).map((c) => JSON.parse(String((c[1] as RequestInit).body)));
const costRow = async () => {
  const g = await group();
  return g.getByText("Kosten").closest("div") as HTMLElement;
};
const estimateRegion = () => screen.getByTestId("cost-estimate");

describe("Taalmodel: what the coach costs (summary)", () => {
  it("MEASURED over 18 days: the amount with its spoken name, the day count, the price line; no 'early' sentence", async () => {
    serve(routes(adr<CoachConnection>("connection-measured.json")));
    render(<CoachSettings />);
    const row = within(await costRow());
    expect(row.getByText("≈ € 0,87 per maand")).toHaveAttribute("aria-hidden", "true");
    expect(row.getByText("Ongeveer 0,87 euro per maand")).toHaveClass("ui-sr");
    expect(row.getByText(word("model.cost.measuredNote", { days: 18 }))).toBeInTheDocument();
    expect(row.getByText(PRICES_LINE)).toBeInTheDocument();
    expect(row.queryByText(WORDS["model.cost.measuredEarly"])).toBeNull();
    expect(row.queryByText(WORDS["model.cost.userPrice"])).toBeNull();
    expect(row.queryByText(WORDS["model.cost.estimateNote"])).toBeNull();
  });

  it("MEASURED over 1 day says 'over 1 dag' (singular) and that more use makes it more precise", async () => {
    serve(routes(adr<CoachConnection>("connection-measured-first-day.json")));
    render(<CoachSettings />);
    const row = within(await costRow());
    expect(row.getByText("≈ € 2,41 per maand")).toBeInTheDocument();
    expect(row.getByText(WORDS["model.cost.measuredNoteOne"])).toBeInTheDocument();
    expect(row.queryByText(/over 1 dagen/)).toBeNull();
    expect(row.getByText(WORDS["model.cost.measuredEarly"])).toBeInTheDocument();
  });

  it.each([
    [2, true],
    [6, true],
    [7, false],
    [18, false],
  ])("MEASURED over %i days: the plural note, 'early' sentence %s", async (days, early) => {
    serve(routes(withCost(adr<CoachConnection>("connection-measured.json"), { days })));
    render(<CoachSettings />);
    const row = within(await costRow());
    expect(row.getByText(`Gemeten over ${days} dagen van je gebruik, omgerekend naar een maand.`)).toBeInTheDocument();
    expect(row.queryByText(WORDS["model.cost.measuredEarly"]) !== null).toBe(early);
  });

  it("ESTIMATE with the person's own price: the typical-use note, 'with the price you entered', then the price line", async () => {
    serve(routes(adr<CoachConnection>("connection-estimate.json")));
    render(<CoachSettings />);
    const row = within(await costRow());
    expect(row.getByText("≈ € 1,47 per maand")).toBeInTheDocument();
    const notes = Array.from((await costRow()).querySelectorAll("p")).map((p) => p.textContent);
    expect(notes).toEqual([WORDS["model.cost.estimateNote"], WORDS["model.cost.userPrice"], PRICES_LINE]);
  });

  it("a price from the server configuration says so", async () => {
    serve(routes(withCost(adr<CoachConnection>("connection-estimate.json"), { priceSource: "ENV" })));
    render(<CoachSettings />);
    const row = within(await costRow());
    expect(row.getByText(WORDS["model.cost.envPrice"])).toBeInTheDocument();
    expect(row.queryByText(WORDS["model.cost.userPrice"])).toBeNull();
  });

  it("UNKNOWN_PRICE: the sentence and the hint to the form, no amount and no price line", async () => {
    serve(routes(adr<CoachConnection>("connection-unknown-price.json")));
    render(<CoachSettings />);
    const row = within(await costRow());
    expect(row.getByText(WORDS["model.cost.unknown"])).toBeInTheDocument();
    expect(row.getByText(WORDS["model.cost.unknownHint"])).toBeInTheDocument();
    expect(row.queryByText(/≈/)).toBeNull();
    expect(row.queryByText(PRICES_LINE)).toBeNull();
  });

  it("UNKNOWN_PRICE on the server's own configuration has no hint to a form that is not there", async () => {
    serve(routes({ ...adr<CoachConnection>("connection-unknown-price.json"), managedBy: "ENV" }));
    render(<CoachSettings />);
    const row = within(await costRow());
    expect(row.getByText(WORDS["model.cost.unknown"])).toBeInTheDocument();
    expect(row.queryByText(WORDS["model.cost.unknownHint"])).toBeNull();
  });

  it("LOCAL: 'free', the own-computer sentence and the measured day count; no prices line", async () => {
    serve(routes(adr<CoachConnection>("connection-local.json")));
    render(<CoachSettings />);
    const row = within(await costRow());
    expect(row.getByText("€ 0 per maand")).toBeInTheDocument();
    expect(row.getByText(WORDS["model.cost.local"])).toBeInTheDocument();
    expect(row.getByText(word("model.cost.measuredNote", { days: 10 }))).toBeInTheDocument();
    expect(row.queryByText(PRICES_LINE)).toBeNull();
    expect(row.queryByText(/≈/)).toBeNull();
  });

  it("a priced amount of 0 reads 'minder dan 1 cent', never '€ 0,00'", async () => {
    serve(routes(withCost(adr<CoachConnection>("connection-measured.json"), { eurPerMonth: 0 })));
    render(<CoachSettings />);
    const row = within(await costRow());
    expect(row.getByText(WORDS["model.cost.belowCent"])).toBeInTheDocument();
    expect(row.queryByText(/0,00/)).toBeNull();
  });

  it("English: the amount, the day count and the long date in English", async () => {
    setActiveLang("en");
    serve(routes(adr<CoachConnection>("connection-measured.json")));
    render(<CoachSettings />);
    const cost = await screen.findByTestId("cost-amount");
    expect(cost).toHaveTextContent("≈ €0.87 a month");
    expect(screen.getByText("Prices as of 13 December 2026, 1 dollar = 0.92 euros.")).toBeInTheDocument();
  });

  it("the ENV-managed connection shows its cost and price source read-only: no form button, no price fields", async () => {
    serve(routes({ ...adr<CoachConnection>("connection-estimate.json"), managedBy: "ENV", price: { inputUsdPerMillion: 0.3, outputUsdPerMillion: 2.5 } }));
    render(<CoachSettings />);
    const g = await group();
    expect(await costRow()).toHaveTextContent("≈ € 1,47 per maand");
    expect(g.queryByRole("button")).toBeNull();
    expect(screen.queryByLabelText(WORDS["model.price.input"])).toBeNull();
  });

  const RISE = "Vanaf 1 januari 2027 wordt dit model duurder: dan ongeveer € 5,34 per maand.";
  const rise = () => adr<CoachConnection>("connection-price-rise.json");
  const rowLines = async () => Array.from((await costRow()).querySelectorAll("p")).map((p) => plain(p.textContent));

  it("a known price rise is said right after the price line (#225)", async () => {
    serve(routes(rise()));
    render(<CoachSettings />);
    expect(await costRow()).toHaveTextContent("≈ € 2,67 per maand");
    expect((await rowLines()).slice(-2)).toEqual([PRICES_LINE, RISE]);
  });

  it("the price rise in English", async () => {
    setActiveLang("en");
    serve(routes(rise()));
    render(<CoachSettings />);
    expect(await screen.findByText("This model gets more expensive on 1 January 2027: about €5.34 a month from then on.")).toBeInTheDocument();
  });

  it.each([
    ["a later LOWER price", { from: "2027-01-01", eurPerMonth: 1.2 }],
    ["no later price", null],
    ["an older server without the key", undefined],
  ])("%s: no price-rise line, the rest as before (#225)", async (_, nextPrice) => {
    serve(routes(withCost(rise(), { nextPrice })));
    render(<CoachSettings />);
    expect((await rowLines()).at(-1)).toBe(PRICES_LINE);
    expect(screen.queryByText(/duurder/)).toBeNull();
  });

  it("not linked: no cost row", async () => {
    serve(routes(NO_CONNECTION));
    render(<CoachSettings />);
    const g = await group();
    expect(g.queryByText("Kosten")).toBeNull();
    expect(screen.queryByTestId("cost-amount")).toBeNull();
  });
});

describe("Taalmodel: the price fields", () => {
  const open = async (conn: CoachConnection = connection(), extra: Routes = {}) => {
    const fetch = serve(routes(conn, { "PUT /api/coach/connection": (b) => json(connection({ ...(b as object) })), [ESTIMATE]: json({ cost: null }), ...extra }));
    render(<CoachSettings />);
    await userEvent.click(await (await group()).findByRole("button", { name: /^(Taalmodel koppelen|Koppeling wijzigen)/ }));
    return fetch;
  };
  const input = () => screen.getByLabelText(WORDS["model.price.input"]);
  const output = () => screen.getByLabelText(WORDS["model.price.output"]);
  const fill2 = async (a: string, b: string) => {
    await userEvent.clear(input());
    await userEvent.clear(output());
    if (a) await userEvent.type(input(), a);
    if (b) await userEvent.type(output(), b);
  };
  const save = () => userEvent.click(screen.getByRole("button", { name: "Opslaan" }));

  it("a group after Reservemodel with both fields, the hint and the built-in price as placeholder (the table price of the saved model)", async () => {
    await open(adr<CoachConnection>("connection-measured.json"));
    const fieldset = screen.getByRole("group", { name: WORDS["model.price.title"] });
    expect(screen.getByRole("button", { name: "Reservemodel" }).compareDocumentPosition(fieldset) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(input()).toHaveValue("");
    expect(input()).toHaveAttribute("placeholder", "0,3");
    expect(output()).toHaveAttribute("placeholder", "2,5");
    expect(within(fieldset).getByText(WORDS["model.price.hint"])).toBeInTheDocument();
    expect(input()).toHaveAccessibleDescription(WORDS["model.price.hint"]);
  });

  it("a dollar sign before each field, not part of the value; the accessible name says the whole unit (#173)", async () => {
    await open(adr<CoachConnection>("connection-estimate.json"));
    for (const [field, spoken, value] of [[input(), "Invoer per miljoen tokens, in dollar", "0,35"], [output(), "Uitvoer per miljoen tokens, in dollar", "2,8"]] as const) {
      expect(field).toHaveAccessibleName(spoken);
      // voice control: what the person reads on the screen is in the name
      const label = document.querySelector(`label[for="${field.id}"]`)?.textContent ?? "no label";
      expect(spoken).toContain(label);
      expect(field).toHaveValue(value);
      expect(field.previousElementSibling).toHaveTextContent("$");
      expect(field.previousElementSibling).toHaveAttribute("aria-hidden", "true");
    }
  });

  it("prefilled from the stored price (NL comma)", async () => {
    await open(adr<CoachConnection>("connection-estimate.json"));
    expect(input()).toHaveValue("0,35");
    expect(output()).toHaveValue("2,8");
  });

  it("empty fields save both null, so the form's state is what is stored", async () => {
    const fetch = await open();
    await save();
    await screen.findByText("Gekoppeld.");
    expect(body(fetch)).toMatchObject({ inputUsdPerMillion: null, outputUsdPerMillion: null });
  });

  it.each([
    ["0,35", "2.8", 0.35, 2.8],
    ["0", "1000", 0, 1000],
    ["1000", "0,0001", 1000, 0.0001],
  ])("two prices (%j, %j) are sent as the numbers %d and %d: a comma and a dot both work, 0 and 1000 are inside", async (a, b, x, y) => {
    const fetch = await open();
    await fill2(a, b);
    await save();
    await screen.findByText("Gekoppeld.");
    expect(body(fetch)).toMatchObject({ inputUsdPerMillion: x, outputUsdPerMillion: y });
  });

  it("clearing a stored price sends both null", async () => {
    const fetch = await open(adr<CoachConnection>("connection-estimate.json"));
    await fill2("", "");
    await save();
    await screen.findByText("Gekoppeld.");
    expect(body(fetch)).toMatchObject({ inputUsdPerMillion: null, outputUsdPerMillion: null });
  });

  it.each([
    ["1", ""],
    ["", "2"],
  ])("only one price (%j, %j): 'beide' on the price row, nothing is sent", async (a, b) => {
    const fetch = await open();
    await fill2(a, b);
    await save();
    const message = await screen.findByText(WORDS["model.price.both"]);
    expect(message).toHaveAttribute("role", "alert");
    expect(input()).toHaveAttribute("aria-invalid", "true");
    expect(input()).toHaveAccessibleDescription(`${WORDS["model.price.hint"]} ${WORDS["model.price.both"]}`);
    expect(fetch.calls().some((c) => c.startsWith("PUT"))).toBe(false);
  });

  it.each([["1000.5", "2"], ["1", "1001"], ["-1", "2"], ["abc", "2"], ["1,23456", "2"], ["1e2", "2"]])("an invalid price (%j, %j) says 0 tot 1000 on the price row; nothing is sent", async (a, b) => {
    const fetch = await open();
    await fill2(a, b);
    await save();
    expect(await screen.findByText(WORDS["model.price.invalid"])).toHaveAttribute("role", "alert");
    expect(fetch.calls().some((c) => c.startsWith("PUT"))).toBe(false);
  });

  it("typing in a price field takes its error away", async () => {
    await open();
    await fill2("1", "");
    await save();
    await screen.findByText(WORDS["model.price.both"]);
    await userEvent.type(output(), "2");
    expect(screen.queryByText(WORDS["model.price.both"])).toBeNull();
  });

  it("a 400 the form did not predict shows the generic 'Niet opgeslagen.' (ADR 0043 section 7)", async () => {
    await open(connection(), { "PUT /api/coach/connection": problem(400, "INVALID_FORMAT") });
    await fill2("1", "2");
    await save();
    expect(await screen.findByText("Niet opgeslagen.")).toBeInTheDocument();
    expect(screen.queryByText(WORDS["model.price.invalid"])).toBeNull();
  });

  it("changing Model keeps what is typed: the PUT carries the price with the new model", async () => {
    const fetch = await open(adr<CoachConnection>("connection-estimate.json"), { [LIST]: json({ models: ["gemini-3.1-flash-lite", "gemini-3.5-flash-lite"] }) });
    await userEvent.click(screen.getByRole("button", { name: "Model" }));
    await userEvent.click(await screen.findByRole("option", { name: /^gemini-3\.1-flash-lite/ }));
    await save();
    await screen.findByText("Gekoppeld.");
    expect(body(fetch)).toMatchObject({ model: "gemini-3.1-flash-lite", inputUsdPerMillion: 0.35, outputUsdPerMillion: 2.8 });
  });

  it("switching Soort clears both fields (a price belongs to one model on one server); tapping the same Soort keeps them", async () => {
    await open(adr<CoachConnection>("connection-estimate.json"));
    await userEvent.click(screen.getByRole("radio", { name: "Google Gemini" }));
    expect(input()).toHaveValue("0,35");
    await userEvent.click(screen.getByRole("radio", { name: "Lokaal (Ollama)" }));
    expect(input()).toHaveValue("");
    expect(output()).toHaveValue("");
  });
});

describe("Taalmodel: the live estimate in the form", () => {
  const FLASH_LITE = adr<{ cost: CoachCost }>("estimate-response.json").cost;
  const open = async (conn: CoachConnection = NO_CONNECTION, extra: Routes = {}) => {
    const fetch = serve(routes(conn, { [ESTIMATE]: json({ cost: FLASH_LITE }), ...extra }));
    render(<CoachSettings />);
    await userEvent.click(await (await group()).findByRole("button", { name: /^(Taalmodel koppelen|Koppeling wijzigen)/ }));
    return fetch;
  };
  const shown = () => screen.findByText("≈ € 0,94 per maand");

  it("once Model is filled: ONE call 400 ms after the last keystroke with address, model and no price; no key, no call per keystroke", async () => {
    const fetch = await open();
    expect(estimateBodies(fetch)).toHaveLength(0); // no model yet: nothing to ask
    await userEvent.type(screen.getByLabelText("API-sleutel"), "sk-secret");
    await typeModel("gemini-3.1-flash-lite");
    expect(estimateBodies(fetch)).toHaveLength(0); // not before the pause
    await shown();
    expect(estimateBodies(fetch)).toEqual([
      { baseUrl: "https://generativelanguage.googleapis.com/v1beta/openai/", model: "gemini-3.1-flash-lite", inputUsdPerMillion: null, outputUsdPerMillion: null },
    ]);
    expect(JSON.stringify(fetch.mock.calls.filter((c) => String(c[0]).endsWith("/estimate")))).not.toContain("sk-secret");
  });

  it("shows the same lines as the summary (always ESTIMATE) under the price group, in a polite live region that exists before the answer", async () => {
    await open();
    const region = estimateRegion();
    expect(region).toHaveAttribute("aria-live", "polite");
    expect(region).toBeEmptyDOMElement();
    await typeModel("gemini-3.1-flash-lite");
    await shown();
    expect(region).toHaveTextContent("Ongeveer 0,94 euro per maand");
    expect(within(region).getByText(WORDS["model.cost.estimateNote"])).toBeInTheDocument();
    expect(within(region).getByText(PRICES_LINE)).toBeInTheDocument();
    expect(within(region).queryByText(WORDS["model.cost.measuredNote"])).toBeNull();
    expect(screen.getByRole("group", { name: WORDS["model.price.title"] }).compareDocumentPosition(region) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(screen.getByRole("textbox", { name: "Model" })).toHaveFocus(); // no focus move
  });

  it("the live estimate says a known price rise too (#225)", async () => {
    await open(NO_CONNECTION, { [ESTIMATE]: json({ cost: { ...FLASH_LITE, nextPrice: { from: "2027-01-01", eurPerMonth: 1.88 } } }) });
    await typeModel("gemini-3.1-flash-lite");
    await shown();
    expect(plain(estimateRegion().textContent)).toContain("Vanaf 1 januari 2027 wordt dit model duurder: dan ongeveer € 1,88 per maand.");
  });

  it("the picked model's built-in price is the placeholder of the price fields", async () => {
    await open();
    await typeModel("gemini-3.1-flash-lite");
    await shown();
    expect(screen.getByLabelText(WORDS["model.price.input"])).toHaveAttribute("placeholder", "0,25");
    expect(screen.getByLabelText(WORDS["model.price.output"])).toHaveAttribute("placeholder", "1,5");
  });

  it("an unknown price shows the sentence, without the 'change link' hint that points at this very form", async () => {
    await open(NO_CONNECTION, { [ESTIMATE]: json({ cost: adr<CoachConnection>("connection-unknown-price.json").cost }) });
    await typeModel("sonar");
    expect(await within(estimateRegion()).findByText(WORDS["model.cost.unknown"])).toBeInTheDocument();
    expect(within(estimateRegion()).queryByText(WORDS["model.cost.unknownHint"])).toBeNull();
  });

  it("the typed price goes along (both valid); one price only, or an invalid one, makes no call and hides the lines", async () => {
    const fetch = await open(NO_CONNECTION, { [ESTIMATE]: (b) => json({ cost: { ...FLASH_LITE, eurPerMonth: (b as { inputUsdPerMillion: number | null }).inputUsdPerMillion === null ? 0.94 : 5.55 } }) });
    await typeModel("gemini-3.1-flash-lite");
    await shown();
    await userEvent.type(screen.getByLabelText(WORDS["model.price.input"]), "1,5");
    expect(estimateRegion()).toBeEmptyDOMElement(); // one price only: hidden at once, nothing asked
    await userEvent.type(screen.getByLabelText(WORDS["model.price.output"]), "9");
    expect(await screen.findByText("≈ € 5,55 per maand")).toBeInTheDocument();
    expect(estimateBodies(fetch).at(-1)).toMatchObject({ model: "gemini-3.1-flash-lite", inputUsdPerMillion: 1.5, outputUsdPerMillion: 9 });
    const asked = estimateBodies(fetch).length;
    await userEvent.type(screen.getByLabelText(WORDS["model.price.output"]), "x");
    await new Promise((r) => setTimeout(r, 600));
    expect(estimateBodies(fetch)).toHaveLength(asked);
    expect(estimateRegion()).toBeEmptyDOMElement();
  });

  it("changing the model asks again for the new model", async () => {
    const fetch = await open(adr<CoachConnection>("connection-measured.json"), { [LIST]: json({ models: ["gemini-3.1-flash-lite", "gemini-3.5-flash-lite"] }) });
    await shown();
    expect(estimateBodies(fetch).at(-1)).toMatchObject({ model: "gemini-3.5-flash-lite" });
    await userEvent.click(screen.getByRole("button", { name: "Model" }));
    await userEvent.click(await screen.findByRole("option", { name: /^gemini-3\.1-flash-lite/ }));
    await waitFor(() => expect(estimateBodies(fetch).at(-1)).toMatchObject({ model: "gemini-3.1-flash-lite" }));
  });

  it("an answer for the previous model is gone as soon as the model changes, before the new answer arrives", async () => {
    const fetch = await open(NO_CONNECTION, { [ESTIMATE]: json({ cost: FLASH_LITE }) });
    await typeModel("gemini-3.1-flash-lite");
    await shown();
    const base = fetch.getMockImplementation() as (path: string, init?: RequestInit) => Promise<Response>;
    const later: ((r: Response) => void)[] = [];
    fetch.mockImplementation((path, init) =>
      path === "/api/coach/connection/estimate" ? new Promise<Response>((answer) => later.push(answer)) : base(path, init),
    );
    await userEvent.type(screen.getByRole("textbox", { name: "Model" }), "x");
    expect(estimateRegion()).toBeEmptyDOMElement(); // at once, not after the pause and the round-trip
    await waitFor(() => expect(later).toHaveLength(1));
    await act(async () => later[0](json({ cost: { ...FLASH_LITE, eurPerMonth: 3.33 } })));
    expect(await screen.findByText("≈ € 3,33 per maand")).toBeInTheDocument();
  });

  it("the newest answer wins: a slow answer for an older request never replaces a newer one", async () => {
    const fetch = await open(connection());
    const base = fetch.getMockImplementation() as (path: string, init?: RequestInit) => Promise<Response>;
    const pending: { body: { outputUsdPerMillion: number | null }; answer: (r: Response) => void }[] = [];
    fetch.mockImplementation((path, init) =>
      path === "/api/coach/connection/estimate" ? new Promise<Response>((answer) => pending.push({ body: JSON.parse(String(init?.body)), answer })) : base(path, init),
    );
    const asked = (out: number) => pending.find((p) => p.body.outputUsdPerMillion === out);
    await userEvent.type(screen.getByLabelText(WORDS["model.price.input"]), "1");
    await userEvent.type(screen.getByLabelText(WORDS["model.price.output"]), "2");
    await waitFor(() => expect(asked(2)).toBeDefined()); // request A (1 / 2) is out and unanswered ...
    await userEvent.type(screen.getByLabelText(WORDS["model.price.output"]), "3");
    await waitFor(() => expect(asked(23)).toBeDefined()); // ... when request B (1 / 23) goes out
    const newest = asked(23) as (typeof pending)[number];
    const older = [asked(2) as (typeof pending)[number]];
    await act(async () => newest.answer(json({ cost: { ...FLASH_LITE, eurPerMonth: 2 } })));
    expect(await screen.findByText("≈ € 2,00 per maand")).toBeInTheDocument();
    await act(async () => older.forEach((p) => p.answer(json({ cost: { ...FLASH_LITE, eurPerMonth: 9.99 } }))));
    expect(screen.getByText("≈ € 2,00 per maand")).toBeInTheDocument();
    expect(screen.queryByText("≈ € 9,99 per maand")).toBeNull();
  });

  it.each([
    ["a 400", () => problem(400, "INVALID_FORMAT")],
    ["a network failure", () => new Error("offline")],
    ["a 500", () => problem(500, "X")],
  ])("%s is quiet: no lines, no error text, the form works on", async (_name, answer) => {
    await open(NO_CONNECTION, { [ESTIMATE]: answer() });
    await typeModel("gemini-3.1-flash-lite");
    await waitFor(() => expect(screen.getByRole("form").querySelector("[data-testid=cost-estimate]")).toBeEmptyDOMElement());
    await new Promise((r) => setTimeout(r, 600));
    expect(estimateRegion()).toBeEmptyDOMElement();
    expect(screen.queryByRole("alert")).toBeNull();
    expect(screen.getByRole("button", { name: "Opslaan" })).toBeEnabled();
  });

  it("a failure after an answer hides the lines again", async () => {
    let n = 0;
    await open(NO_CONNECTION, { [ESTIMATE]: () => (++n === 1 ? json({ cost: FLASH_LITE }) : problem(500, "X")) });
    await typeModel("gemini-3.1-flash-lite");
    await shown();
    await userEvent.type(screen.getByRole("textbox", { name: "Model" }), "x");
    await waitFor(() => expect(estimateRegion()).toBeEmptyDOMElement());
  });

  it("cost: null (a blank model on the server) shows nothing", async () => {
    const fetch = await open(NO_CONNECTION, { [ESTIMATE]: json({ cost: null }) });
    await typeModel("m");
    await waitFor(() => expect(estimateBodies(fetch)).toHaveLength(1));
    expect(estimateRegion()).toBeEmptyDOMElement();
  });

  it("a late answer after the form closed is dropped: reopened, nothing stale shows", async () => {
    const fetch = await open(connection());
    const base = fetch.getMockImplementation() as (path: string, init?: RequestInit) => Promise<Response>;
    let answer: (r: Response) => void = () => undefined;
    fetch.mockImplementation((path, init) => (path === "/api/coach/connection/estimate" ? new Promise<Response>((r) => (answer = r)) : base(path, init)));
    await userEvent.type(screen.getByLabelText(WORDS["model.price.input"]), "1");
    await userEvent.type(screen.getByLabelText(WORDS["model.price.output"]), "2");
    await waitFor(() => expect(estimateBodies(fetch).at(-1)).toMatchObject({ inputUsdPerMillion: 1 }));
    await userEvent.click(screen.getByRole("button", { name: "Annuleren" }));
    await act(async () => answer(json({ cost: { ...FLASH_LITE, eurPerMonth: 7.77 } })));
    await userEvent.click(await (await group()).findByRole("button", { name: /^Koppeling wijzigen/ }));
    expect(screen.queryByText("≈ € 7,77 per maand")).toBeNull();
    expect(estimateRegion()).toBeEmptyDOMElement();
  });

  it("a form closed before the pause ends makes no call", async () => {
    const fetch = await open(connection());
    const before = estimateBodies(fetch).length;
    await userEvent.click(screen.getByRole("button", { name: "Annuleren" }));
    await new Promise((r) => setTimeout(r, 600));
    expect(estimateBodies(fetch)).toHaveLength(before);
  });

  it("the ENV-managed connection has no form and makes no estimate call", async () => {
    const fetch = serve(routes(connection({ managedBy: "ENV" })));
    render(<CoachSettings />);
    await group();
    await new Promise((r) => setTimeout(r, 600));
    expect(estimateBodies(fetch)).toHaveLength(0);
  });
});
